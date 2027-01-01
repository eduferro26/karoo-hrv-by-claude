package io.github.eduferro26.hrv

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import java.util.UUID

/** Una lectura de la batería de la banda [bandId]. [at] es la hora, en ms. */
data class Battery(
    val bandId: String,
    val percent: Int,
    val at: Long,
) {
    /** El porcentaje de la banda es orientativo, así que se avisa pronto. */
    val low: Boolean get() = percent <= LOW_PERCENT

    fun save(context: Context) =
        context.batteryPrefs().edit {
            putString("band", bandId)
            putInt("percent", percent)
            putLong("at", at)
        }

    companion object {
        const val LOW_PERCENT = 40

        /** La última lectura guardada, si es de alguna de estas bandas. */
        fun last(
            context: Context,
            bands: List<Band>,
        ): Battery? {
            val prefs = context.batteryPrefs()
            val id = prefs.getString("band", null) ?: return null
            if (bands.none { it.id == id }) return null
            return Battery(id, prefs.getInt("percent", 0), prefs.getLong("at", 0))
        }

        private fun Context.batteryPrefs() = getSharedPreferences("battery", Context.MODE_PRIVATE)
    }
}

/**
 * Lee una vez la batería de la banda y se suelta. Va aparte de [BandConnection] para no tocar la
 * lectura de los latidos. Si la banda aún no está, la espera hasta [TIMEOUT_MS].
 */
@SuppressLint("MissingPermission")
class BatteryReader(
    private val context: Context,
    private val bands: List<Band>,
    private val onRead: (Battery) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val gatts = mutableMapOf<BluetoothGatt, Band>()

    fun start() {
        val bluetooth = context.getSystemService(BluetoothManager::class.java)
        if (!context.hasBluetoothPermission() || bluetooth?.adapter?.isEnabled != true) return
        val connected = bluetooth.connectedBand(bands)
        if (connected != null) {
            open(connected.first, connected.second, wait = false)
        } else {
            bands.forEach { band -> band.address?.let { open(bluetooth.adapter.getRemoteDevice(it), band, wait = true) } }
        }
        handler.postDelayed(::stop, TIMEOUT_MS)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        gatts.keys.forEach {
            it.disconnect()
            it.close()
        }
        gatts.clear()
    }

    private fun open(
        device: BluetoothDevice,
        band: Band,
        wait: Boolean,
    ) {
        device.connectGatt(context, wait, callback, BluetoothDevice.TRANSPORT_LE)?.let { gatts[it] = band }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private val callback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                if (newState == BluetoothProfile.STATE_CONNECTED) gatt.discoverServices()
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) {
                gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)?.let(gatt::readCharacteristic)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                val percent = characteristic.value?.firstOrNull()?.toInt()
                if (status != BluetoothGatt.GATT_SUCCESS || percent == null || percent !in 0..100) return
                handler.post {
                    // Si ya se ha soltado, la lectura llega tarde y no cuenta.
                    val band = gatts[gatt] ?: return@post
                    stop()
                    Log.i(TAG, "Batería de la banda: $percent %")
                    onRead(Battery(band.id, percent, System.currentTimeMillis()).also { it.save(context) })
                }
            }
        }

    companion object {
        private const val TAG = "HRV"
        const val TIMEOUT_MS = 60_000L
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    }
}
