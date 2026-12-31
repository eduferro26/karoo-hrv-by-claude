package io.github.eduferro26.hrv

/**
 * Intervalos RR de un aviso de la característica 0x2A37, en 1/1024 s y en el orden en que llegan.
 * Puede traer ninguno, uno o varios. El primer byte dice qué lleva el resto.
 */
fun parseRr(data: ByteArray): List<Int> {
    if (data.isEmpty()) return emptyList()
    val flags = data[0].toInt()
    if (flags and 0x10 == 0) return emptyList()
    val pulseBytes = if (flags and 0x01 == 0) 1 else 2
    val energyBytes = if (flags and 0x08 == 0) 0 else 2
    val start = 1 + pulseBytes + energyBytes
    return (start until data.size - 1 step 2).map { i ->
        (data[i].toInt() and 0xFF) or ((data[i + 1].toInt() and 0xFF) shl 8)
    }
}

/** Latidos seguidos que caben en un registro del FIT. [first] es el número de orden del primero. */
data class Batch(
    val first: Long,
    val rr: List<Int>,
)

/**
 * Cola entre la banda, que avisa cuando quiere, y el FIT, que admite un registro por segundo.
 *
 * Todos los latidos recibidos se numeran, también los que no se guardan por estar en pausa. Así, un
 * salto en la numeración del FIT siempre quiere decir que ahí faltan latidos.
 */
class RrQueue {
    private val pending = ArrayDeque<Pair<Long, Int>>()
    private var next = 0L

    /** Latidos ya entregados al Karoo para el FIT. */
    @get:Synchronized
    var saved = 0L
        private set

    @Synchronized
    fun reset() {
        pending.clear()
        next = 0
        saved = 0
    }

    @Synchronized
    fun add(
        rr: List<Int>,
        recording: Boolean,
    ) = rr.forEach {
        if (recording) pending.addLast(next to it)
        next++
    }

    /** Conexión perdida: no se sabe cuántos latidos faltan, así que se salta un número para marcarlo. */
    @Synchronized
    fun markGap() {
        next++
    }

    /** Los siguientes latidos, sin sacarlos. Nunca junta los de antes y después de un salto. */
    @Synchronized
    fun peek(): Batch {
        val first = pending.firstOrNull()?.first ?: next
        val run = pending.take(BATCH_SIZE).filterIndexed { i, (number, _) -> number == first + i }
        return Batch(first, run.map { it.second })
    }

    /** El Karoo ha aceptado [batch]: sus latidos salen de la cola. */
    @Synchronized
    fun confirm(batch: Batch) {
        while (pending.isNotEmpty() && pending.first().first < batch.first + batch.rr.size) pending.removeFirst()
        saved += batch.rr.size
    }

    companion object {
        /** 5 por segundo son 300 ppm: de sobra para 190 y para vaciar la cola tras un retraso. */
        const val BATCH_SIZE = 5
    }
}
