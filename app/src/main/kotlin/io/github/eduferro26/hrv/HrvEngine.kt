package io.github.eduferro26.hrv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.FitEffect
import io.hammerhead.karooext.models.OnStreamState
import io.hammerhead.karooext.models.ReleaseBluetooth
import io.hammerhead.karooext.models.RequestBluetooth
import io.hammerhead.karooext.models.RideState
import io.hammerhead.karooext.models.SavedDevices
import io.hammerhead.karooext.models.StreamState

enum class Status { WAITING, SEARCHING, READING, NO_BAND, NO_PERMISSION }

/** Lo que enseña el campo. */
data class HrvState(
    val status: Status,
    val rr: Int? = null,
    val saved: Long = 0,
)

/**
 * Une la banda con el FIT mientras hay una actividad. La conexión depende solo de la actividad: el
 * campo consulta [state], pero no arranca ni para nada.
 */
class HrvEngine(
    private val context: Context,
    private val karoo: KarooSystemService,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val queue = RrQueue()
    private val consumers = mutableListOf<String>()

    private var ride: RideState = RideState.Idle
    private var band: Band? = null
    private var bandsKnown = false
    private var connection: BandConnection? = null
    private var lastRr = 0
    private var lastRrAt: Long? = null

    fun start() {
        // El Karoo responde por otros hilos; todo se lleva al principal, donde está la conexión.
        consumers += karoo.addConsumer { ride: RideState -> handler.post { onRide(ride) } }
        consumers += karoo.addConsumer { saved: SavedDevices -> handler.post { onBand(Band.from(saved)) } }
    }

    fun stop() {
        consumers.forEach(karoo::removeConsumer)
        consumers.clear()
        handler.removeCallbacksAndMessages(null)
        disconnect()
    }

    fun onRide(new: RideState) {
        val started = ride is RideState.Idle && new !is RideState.Idle
        ride = new
        if (started) {
            queue.reset()
            connect()
        } else if (new is RideState.Idle) {
            disconnect()
        }
    }

    fun onBand(new: Band?) {
        bandsKnown = true
        // El Karoo repite la lista cuando cambia cualquier sensor, por ejemplo una batería.
        if (new == band) return
        band = new
        disconnect()
        if (ride !is RideState.Idle) connect()
    }

    private fun connect() {
        val band = band ?: return
        karoo.dispatch(RequestBluetooth(BLUETOOTH_ID))
        connection = BandConnection(context, band, ::onRr, queue::markGap).also { it.start() }
    }

    private fun disconnect() {
        connection?.stop() ?: return
        connection = null
        lastRrAt = null
        karoo.dispatch(ReleaseBluetooth(BLUETOOTH_ID))
    }

    fun onRr(rr: List<Int>) {
        if (rr.isEmpty()) return
        queue.add(rr, recording = ride is RideState.Recording)
        lastRr = rr.last()
        lastRrAt = SystemClock.elapsedRealtime()
    }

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

    fun state(): HrvState {
        val at = lastRrAt
        // Lo que falta se dice también antes de empezar, cuando aún se pueden abrir los ajustes.
        return when {
            !context.hasBluetoothPermission() -> HrvState(Status.NO_PERMISSION)
            bandsKnown && band == null -> HrvState(Status.NO_BAND)
            ride is RideState.Idle -> HrvState(Status.WAITING)
            at == null || SystemClock.elapsedRealtime() - at > FRESH_MS -> HrvState(Status.SEARCHING)
            else -> HrvState(Status.READING, rrToMs(lastRr), queue.saved)
        }
    }

    private companion object {
        const val BLUETOOTH_ID = "hrv"

        /** Pasado este tiempo sin latidos, el campo deja de enseñar el último. */
        const val FRESH_MS = 5_000L
    }
}

/** Solo para enseñarlo: en el FIT se guarda sin convertir. */
fun rrToMs(rr: Int): Int = Math.round(rr * 1000 / 1024f)
