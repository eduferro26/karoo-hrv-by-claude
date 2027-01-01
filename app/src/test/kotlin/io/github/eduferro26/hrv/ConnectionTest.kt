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
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.KarooEffect
import io.hammerhead.karooext.models.PlayBeepPattern
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.SavedDevices
import io.hammerhead.karooext.models.SystemNotification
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
    private val sent = mutableListOf<KarooEffect>()
    private val engine = HrvEngine(app, KarooSystemService(app)) { sent += it }
    private val alerts get() = sent.filter { it is InRideAlert || it is SystemNotification || it is PlayBeepPattern }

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

    /** La última conexión abierta lee la batería de la banda. */
    @Suppress("DEPRECATION")
    private fun battery(
        percent: Int,
        from: BluetoothDevice = device,
    ) {
        val gatt = shadowOf(from).bluetoothGatts.last()
        val level = BluetoothGattCharacteristic(BatteryReader.BATTERY_LEVEL, BluetoothGattCharacteristic.PROPERTY_READ, 0)
        level.value = byteArrayOf(percent.toByte())
        shadowOf(gatt).gattCallback.onCharacteristicRead(gatt, level, BluetoothGatt.GATT_SUCCESS)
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
        engine.onBands(listOf(band))
        assertTrue("antes de la actividad no se conecta", gatts.isEmpty())

        engine.onRide(RideState.Recording)
        advance(1)
        var pulse = accept()
        pulse.beat(760, 761)
        engine.write(fit)

        pulse.beat(765)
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
                // Faltan el 2 (sin escribir al entrar en pausa), el 3 (en pausa) y el 4 (el corte).
                listOf(5.0, 1.0, 763.0, 0.0, 0.0, 0.0, 0.0),
                listOf(6.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            ),
            fit.records,
        )

        engine.onRide(RideState.Idle)
        advance(120)
        assertEquals("al terminar solo conecta para leer la batería", 3, gatts.size)
    }

    @Test
    fun `si la banda calla, empieza de nuevo`() {
        engine.onBands(listOf(band))
        engine.onRide(RideState.Recording)
        advance(1)
        accept().beat(760)
        advance(25)
        assertEquals(2, gatts.size)
    }

    @Test
    fun `al abrir un perfil avisa una vez si la pila esta baja`() {
        engine.onBands(listOf(band))
        engine.onPage()
        battery(40)
        assertEquals(listOf("Pila al 40 %", "Cambia la pila de la banda"), (alerts[0] as InRideAlert).run { listOf(title, detail) })
        assertEquals(DOUBLE_BEEP, alerts[1])
        assertEquals(40, Battery.last(app, listOf(band))?.percent)
        assertNull("no enseña la de otra banda", Battery.last(app, listOf(band.copy(id = "otra"))))

        engine.onPage()
        assertEquals("cambiar de página no repite", 1, gatts.size)
        advance(61)
        engine.onPage()
        battery(40)
        assertEquals("al volver a entrar, sí", 4, alerts.size)
    }

    @Test
    fun `con la pila bien no dice nada`() {
        engine.onBands(listOf(band))
        engine.onPage()
        battery(41)
        engine.onRide(RideState.Recording)
        engine.onRide(RideState.Idle)
        battery(100)
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `al terminar deja la tarjeta, y en marcha nunca avisa`() {
        engine.onBands(listOf(band))
        engine.onPage()
        engine.onRide(RideState.Recording)
        shadowOf(device).bluetoothGatts.first().let { late ->
            val level = BluetoothGattCharacteristic(BatteryReader.BATTERY_LEVEL, 0, 0)
            @Suppress("DEPRECATION")
            level.value = byteArrayOf(10)
            shadowOf(late).gattCallback.onCharacteristicRead(late, level, BluetoothGatt.GATT_SUCCESS)
        }
        engine.onPage()
        engine.onRide(RideState.Paused(auto = false))
        engine.onPage()
        advance(1)
        assertEquals("solo la del perfil y la de los latidos", 2, gatts.size)
        assertTrue("iniciada la actividad ya es tarde", alerts.isEmpty())

        engine.onRide(RideState.Idle)
        engine.onPage()
        battery(35)
        val card = alerts[0] as SystemNotification
        assertEquals(listOf("HRV", "Pila de la banda al 35 %", "Cambia la pila"), listOf(card.header, card.message, card.subText))
        assertEquals(SystemNotification.Style.ERROR, card.style)
        assertEquals(listOf(DOUBLE_BEEP), alerts.drop(1))
    }

    @Test
    fun `con varias activas usa la que esta conectada al Karoo`() {
        val other = Band("AA:BB:CC:00:11:33", "Otra banda", Band.BLUETOOTH)
        val otherDevice = manager.adapter.getRemoteDevice("AA:BB:CC:00:11:33")
        engine.onBands(listOf(other, band))
        engine.onPage()
        battery(30)
        assertEquals(band.id, Battery.last(app, listOf(other, band))?.bandId)
        engine.onRide(RideState.Recording)
        advance(1)
        assertEquals(2, gatts.size)
        assertTrue(shadowOf(otherDevice).bluetoothGatts.isEmpty())
    }

    @Test
    fun `sin banda o sin permiso no hace nada`() {
        engine.onPage()
        engine.onBands(listOf(band))
        shadowOf(app).denyPermissions(*BLUETOOTH_PERMISSIONS)
        engine.onPage()
        advance(1)
        assertTrue(gatts.isEmpty())
    }

    @Test
    fun `solo cuenta las bandas activas y prefiere Bluetooth`() {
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
        assertEquals(listOf("ble", "ant"), Band.from(SavedDevices(devices)).map { it.id })
        assertTrue(Band.from(SavedDevices(devices.take(2))).isEmpty())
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
