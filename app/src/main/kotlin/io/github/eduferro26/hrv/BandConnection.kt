package io.github.eduferro26.hrv

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

val BLUETOOTH_PERMISSIONS = arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)

fun Context.hasBluetoothPermission() = BLUETOOTH_PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/**
 * Conexión Bluetooth con la banda, que se rehace sola hasta que se llama a [stop].
 *
 * El Karoo puede estar usando la misma banda a la vez. Por eso nunca se le ordena dejar de enviar
 * datos: al terminar solo se suelta nuestra parte de la conexión.
 *
 * Con varias bandas activas usa la que ya está conectada al Karoo; si no, la que aparezca.
 *
 * Todo ocurre en el hilo principal; los avisos del Bluetooth llegan por otros y se pasan a él.
 */
@SuppressLint("MissingPermission")
class BandConnection(
    private val context: Context,
    private val bands: List<Band>,
    private val onRr: (List<Int>) -> Unit,
    private val onLost: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)
    private var running = false
    private var gatt: BluetoothGatt? = null
    private var scanner: BluetoothLeScanner? = null
    private var receiving = false
    private var directTries = 0

    private val connectRunnable = Runnable { connect() }
    private val scanTimeout = Runnable { scanEnded() }
    private val silence = Runnable { retry("sin datos") }

    fun start() {
        running = true
        connect()
    }

    fun stop() {
        running = false
        release()
    }

    private fun connect() {
        if (!running) return
        if (!context.hasBluetoothPermission() || bluetooth?.adapter?.isEnabled != true) {
            retry("Bluetooth no disponible")
            return
        }
        // Si el Karoo ya está conectado a la banda, Android la conoce y no hace falta buscarla.
        val known = bluetooth.connectedBand(bands)?.first
        if (known != null) open(known) else scan()
    }

    private fun scan() {
        val scanner = bluetooth.adapter.bluetoothLeScanner ?: return retry("sin buscador")
        this.scanner = scanner
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(HEART_RATE_SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        handler.postDelayed(scanTimeout, SCAN_MS)
        scanner.startScan(listOf(filter), settings, scanCallback)
    }

    private fun stopScan() {
        handler.removeCallbacks(scanTimeout)
        // Con el Bluetooth recién apagado, Android lanza una excepción al parar.
        runCatching { scanner?.stopScan(scanCallback) }
        scanner = null
    }

    private fun scanEnded() {
        stopScan()
        // No se ha visto, pero con la dirección aún se puede intentar directamente.
        val addresses = bands.mapNotNull { it.address }
        if (addresses.isEmpty()) return retry("no se ve la banda")
        open(bluetooth.adapter.getRemoteDevice(addresses[directTries++ % addresses.size]))
    }

    private val scanCallback =
        object : ScanCallback() {
            override fun onScanResult(
                callbackType: Int,
                result: ScanResult,
            ) {
                handler.post {
                    val name = result.scanRecord?.deviceName ?: result.device.name
                    if (scanner != null && bands.any { it.matches(result.device.address, name) }) {
                        stopScan()
                        open(result.device)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                handler.post { if (scanner != null) retry("búsqueda fallida ($errorCode)") }
            }
        }

    @Suppress("DEPRECATION")
    private fun open(device: BluetoothDevice) {
        handler.postDelayed(silence, SILENCE_MS)
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private val gattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                gatt: BluetoothGatt,
                status: Int,
                newState: Int,
            ) = ifCurrent(gatt) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    retry("desconectada ($status)")
                }
            }

            override fun onServicesDiscovered(
                gatt: BluetoothGatt,
                status: Int,
            ) = ifCurrent(gatt) {
                val pulse = gatt.getService(HEART_RATE_SERVICE)?.getCharacteristic(HEART_RATE_MEASUREMENT)
                val switch = pulse?.getDescriptor(NOTIFICATIONS)
                if (switch == null) {
                    retry("sin servicio de pulso ($status)")
                } else {
                    gatt.setCharacteristicNotification(pulse, true)
                    switch.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(switch)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                if (characteristic.uuid != HEART_RATE_MEASUREMENT) return
                // Se lee aquí mismo: el siguiente aviso reescribe el valor.
                val rr = parseRr(characteristic.value ?: return)
                ifCurrent(gatt) {
                    receiving = true
                    handler.removeCallbacks(silence)
                    handler.postDelayed(silence, SILENCE_MS)
                    onRr(rr)
                }
            }
        }

    /** Descarta los avisos que lleguen tarde de una conexión ya soltada. */
    private fun ifCurrent(
        from: BluetoothGatt,
        action: () -> Unit,
    ) {
        handler.post { if (running && from === gatt) action() }
    }

    private fun retry(reason: String) {
        Log.i(TAG, "Nuevo intento: $reason")
        release()
        handler.postDelayed(connectRunnable, RETRY_MS)
    }

    private fun release() {
        handler.removeCallbacks(connectRunnable)
        handler.removeCallbacks(silence)
        stopScan()
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        if (receiving) {
            receiving = false
            onLost()
        }
    }

    companion object {
        private const val TAG = "HRV"
        private const val RETRY_MS = 3_000L

        /** Android solo deja empezar 5 búsquedas cada 30 s; con esta duración no se llega. */
        private const val SCAN_MS = 12_000L

        /** Sin conectar o sin recibir nada en este tiempo, se empieza de nuevo. */
        private const val SILENCE_MS = 20_000L

        val HEART_RATE_SERVICE: UUID = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb")
        val HEART_RATE_MEASUREMENT: UUID = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
        val NOTIFICATIONS: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
