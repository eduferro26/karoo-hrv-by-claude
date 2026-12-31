package io.github.eduferro26.hrv

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.os.Looper
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.FitEffect
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.SavedDevices
import io.hammerhead.karooext.models.WriteToRecordMesg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Una banda fingida, con dirección inventada, que el Karoo ya tiene conectada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class ConnectionTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(BluetoothManager::class.java)
    private val band = Band("AA:BB:CC:00:11:22", "Banda de ejemplo", Band.BLUETOOTH)
    private val device: BluetoothDevice = manager.adapter.getRemoteDevice("AA:BB:CC:00:11:22")
    private val engine = HrvEngine(app, KarooSystemService(app))

    @Before
    fun ready() {
        shadowOf(app).grantPermissions(*BLUETOOTH_PERMISSIONS)
        shadowOf(manager.adapter).setEnabled(true)
        shadowOf(manager).addDevice(BluetoothProfile.GATT, BluetoothProfile.STATE_CONNECTED, device)
    }

    private fun advance(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private val gatts: List<BluetoothGatt> get() = shadowOf(device).bluetoothGatts

    /** La banda acepta la última conexión y ofrece su servicio de pulso. */
    private fun accept(): BluetoothGattCharacteristic {
        val gatt = gatts.last()
        val pulse = BluetoothGattCharacteristic(BandConnection.HEART_RATE_MEASUREMENT, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
        pulse.addDescriptor(BluetoothGattDescriptor(BandConnection.NOTIFICATIONS, BluetoothGattDescriptor.PERMISSION_WRITE))
        val service = BluetoothGattService(BandConnection.HEART_RATE_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(pulse)
        shadowOf(gatt).addDiscoverableService(service)
        shadowOf(gatt).notifyConnection(device.address)
        advance(1)
        return pulse
    }

    @Suppress("DEPRECATION")
    private fun BluetoothGattCharacteristic.beat(vararg rr: Int) {
        value = byteArrayOf(0x10, 80) + rr.flatMap { listOf(it.toByte(), (it shr 8).toByte()) }
        shadowOf(gatts.last()).gattCallback.onCharacteristicChanged(gatts.last(), this)
        advance(0)
    }

    private class Fit : Emitter<FitEffect> {
        val records = mutableListOf<List<Double>>()

        override fun onNext(t: FitEffect) {
            records += (t as WriteToRecordMesg).values.map { it.value }
        }

        override fun onError(t: Throwable) = Unit

        override fun onComplete() = Unit

        override fun setCancellable(cancellable: () -> Unit) = Unit

        override fun cancel() = Unit
    }

    @Test
    fun `de la banda al FIT, con pausa, corte y fin`() {
        val fit = Fit()
        engine.onBand(band)
        assertEquals(Status.WAITING, engine.state().status)
        assertTrue("antes de la actividad no se conecta", gatts.isEmpty())

        engine.onRide(RideState.Recording)
        advance(1)
        assertEquals(Status.SEARCHING, engine.state().status)
        var pulse = accept()
        pulse.beat(760, 761)
        engine.write(fit)
        assertEquals(HrvState(Status.READING, rr = 743, saved = 2), engine.state())

        engine.onRide(RideState.Paused(auto = true))
        pulse.beat(762)
        engine.onRide(RideState.Recording)
        assertEquals("la pausa no corta la conexión", 1, gatts.size)

        shadowOf(gatts.last()).gattCallback.onConnectionStateChange(gatts.last(), 8, BluetoothProfile.STATE_DISCONNECTED)
        advance(4)
        assertEquals("se reconecta sola", 2, gatts.size)
        pulse = accept()
        pulse.beat(763)
        engine.write(fit)
        engine.write(fit)

        assertEquals(
            listOf(
                listOf(0.0, 2.0, 760.0, 761.0, 0.0, 0.0, 0.0),
                // Faltan el 2 (en pausa) y el 3 (el corte).
                listOf(4.0, 1.0, 763.0, 0.0, 0.0, 0.0, 0.0),
                listOf(5.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            ),
            fit.records,
        )

        engine.onRide(RideState.Idle)
        advance(60)
        assertEquals("al terminar no vuelve a conectar", 2, gatts.size)
        assertEquals(Status.WAITING, engine.state().status)
    }

    @Test
    fun `si la banda calla, empieza de nuevo`() {
        engine.onBand(band)
        engine.onRide(RideState.Recording)
        advance(1)
        accept().beat(760)
        advance(10)
        assertEquals("no enseña un dato viejo", Status.SEARCHING, engine.state().status)
        advance(15)
        assertEquals(2, gatts.size)
    }

    @Test
    fun `dice lo que falta antes de empezar`() {
        engine.onBand(null)
        assertEquals(Status.NO_BAND, engine.state().status)
        shadowOf(app).denyPermissions(*BLUETOOTH_PERMISSIONS)
        assertEquals(Status.NO_PERMISSION, engine.state().status)
    }

    @Test
    fun `elige la banda activa y prefiere Bluetooth`() {
        fun saved(
            id: String,
            connection: String,
            enabled: Boolean = true,
            type: String = DataType.Type.HEART_RATE,
        ) = SavedDevices.SavedDevice(
            id = id,
            connectionType = connection,
            name = id,
            enabled = enabled,
            details = SavedDevices.SavedDevice.DeviceDetail(null, null, null, null),
            components = null,
            supportedDataTypes = listOf(type),
            gearInfo = null,
        )
        val devices =
            listOf(
                saved("potencia", Band.BLUETOOTH, type = DataType.Type.POWER),
                saved("apagada", Band.BLUETOOTH, enabled = false),
                saved("ant", Band.ANT),
                saved("ble", Band.BLUETOOTH),
            )
        assertEquals("ble", Band.from(SavedDevices(devices))?.id)
        assertEquals("ant", Band.from(SavedDevices(devices.dropLast(1)))?.id)
        assertNull(Band.from(SavedDevices(devices.take(2))))
    }

    @Test
    fun `reconoce la banda por direccion o por nombre`() {
        val withPrefix = Band("ble-aa:bb:cc:00:11:22-x", "Otra", Band.BLUETOOTH)
        assertEquals("AA:BB:CC:00:11:22", withPrefix.address)
        assertTrue(withPrefix.matches("AA:BB:CC:00:11:22", null))
        assertTrue(!withPrefix.matches("AA:BB:CC:00:11:23", "Otra"))
        val named = Band("1234", "Banda de ejemplo", Band.BLUETOOTH)
        assertNull(named.address)
        assertTrue(named.matches("AA:BB:CC:00:11:23", "banda de ejemplo "))
        assertTrue(!named.matches("AA:BB:CC:00:11:23", null))
    }
}
