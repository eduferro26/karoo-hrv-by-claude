package io.github.eduferro26.hrv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.ActiveRidePage
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.FitEffect
import io.hammerhead.karooext.models.KarooEffect
import io.hammerhead.karooext.models.OnStreamState
import io.hammerhead.karooext.models.ReleaseBluetooth
import io.hammerhead.karooext.models.RequestBluetooth
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.SavedDevices
import io.hammerhead.karooext.models.StreamState

/**
 * Une la banda con el FIT mientras hay una actividad. Fuera de ella solo mira la batería: al abrir un
 * perfil y al terminar, que es cuando se puede cambiar la pila.
 */
class HrvEngine(
    private val context: Context,
    private val karoo: KarooSystemService,
    private val send: (KarooEffect) -> Unit = { karoo.dispatch(it) },
) {
    private val handler = Handler(Looper.getMainLooper())
    private val queue = RrQueue()
    private val consumers = mutableListOf<String>()

    private var ride: RideState = RideState.Idle
    private var bands = emptyList<Band>()
    private var connection: BandConnection? = null
    private var battery: BatteryReader? = null
    private var batteryAskedAt: Long? = null

    fun start() {
        // El Karoo responde por otros hilos; todo se lleva al principal, donde está la conexión.
        consumers += karoo.addConsumer { ride: RideState -> handler.post { onRide(ride) } }
        consumers += karoo.addConsumer { saved: SavedDevices -> handler.post { onBands(Band.from(saved)) } }
        consumers += karoo.addConsumer { _: ActiveRidePage -> handler.post(::onPage) }
    }

    fun stop() {
        consumers.forEach(karoo::removeConsumer)
        consumers.clear()
        handler.removeCallbacksAndMessages(null)
        battery?.stop()
        disconnect()
    }

    fun onRide(new: RideState) {
        val wasIdle = ride is RideState.Idle
        ride = new
        if (new is RideState.Idle) {
            if (!wasIdle) askBattery { listOf(it.card(context), DOUBLE_BEEP) }
            disconnect()
        } else if (wasIdle) {
            battery?.stop()
            queue.reset()
            connect()
        }
        if (new is RideState.Paused) queue.dropPending()
    }

    fun onBands(new: List<Band>) {
        // El Karoo repite la lista cuando cambia cualquier sensor, por ejemplo una batería.
        if (new == bands) return
        bands = new
        disconnect()
        if (ride !is RideState.Idle) connect()
    }

    /** Se ve una página de un perfil. Solo interesa antes de iniciar y una vez, no en cada página. */
    fun onPage() {
        Log.i(TAG, "Página visible; actividad: $ride")
        if (ride !is RideState.Idle) return
        val asked = batteryAskedAt
        if (asked != null && SystemClock.elapsedRealtime() - asked < BatteryReader.TIMEOUT_MS) return
        askBattery { listOf(it.popup(context), DOUBLE_BEEP) }
    }

    private fun askBattery(alert: (Battery) -> List<KarooEffect>) {
        if (bands.isEmpty()) return
        batteryAskedAt = SystemClock.elapsedRealtime()
        battery?.stop()
        battery = BatteryReader(context, bands) { if (it.low) alert(it).forEach(send) }.also { it.start() }
    }

    private fun connect() {
        if (bands.isEmpty()) return
        send(RequestBluetooth(BLUETOOTH_ID))
        connection = BandConnection(context, bands, ::onRr, queue::markGap).also { it.start() }
    }

    private fun disconnect() {
        connection?.stop() ?: return
        connection = null
        send(ReleaseBluetooth(BLUETOOTH_ID))
    }

    fun onRr(rr: List<Int>) = queue.add(rr, recording = ride is RideState.Recording)

    /** Un registro por cada segundo de actividad grabada, que es cuando el Karoo escribe el FIT. */
    fun startFit(emitter: Emitter<FitEffect>) {
        var second = -1L
        val id =
            karoo.addConsumer(OnStreamState.StartStreaming(DataType.Type.ELAPSED_TIME)) { event: OnStreamState ->
                val elapsed = (event.state as? StreamState.Streaming)?.dataPoint?.singleValue
                if (elapsed != null) {
                    handler.post {
                        val now = (elapsed / 1000).toLong()
                        if (now != second && ride is RideState.Recording) {
                            second = now
                            write(emitter)
                        }
                    }
                }
            }
        emitter.setCancellable { karoo.removeConsumer(id) }
    }

    /** Los latidos solo salen de la cola si el Karoo acepta el registro. */
    fun write(emitter: Emitter<FitEffect>) {
        val batch = queue.peek()
        runCatching { emitter.onNext(batch.toRecord()) }.onSuccess { queue.confirm(batch) }
    }

    private companion object {
        const val TAG = "HRV"
        const val BLUETOOTH_ID = "hrv"
    }
}
