package io.github.eduferro26.hrv

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tramas inventadas de la característica 0x2A37. */
class RrTest {
    private fun frame(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun `sin intervalos`() {
        assertEquals(emptyList<Int>(), parseRr(frame()))
        assertEquals(emptyList<Int>(), parseRr(frame(0x00, 120)))
        assertEquals(emptyList<Int>(), parseRr(frame(0x10, 120)))
    }

    @Test
    fun `uno, dos, tres y mas intervalos en orden`() {
        assertEquals(listOf(512), parseRr(frame(0x10, 120, 0x00, 0x02)))
        assertEquals(listOf(512, 513), parseRr(frame(0x10, 120, 0x00, 0x02, 0x01, 0x02)))
        assertEquals(listOf(512, 513, 1023), parseRr(frame(0x10, 120, 0x00, 0x02, 0x01, 0x02, 0xFF, 0x03)))
        assertEquals(List(6) { 512 }, parseRr(frame(0x10, 120, *IntArray(12) { if (it % 2 == 0) 0x00 else 0x02 })))
    }

    @Test
    fun `los bytes altos no salen negativos`() = assertEquals(listOf(0xFFFE), parseRr(frame(0x10, 30, 0xFE, 0xFF)))

    @Test
    fun `salta el pulso de dos bytes y la energia`() {
        assertEquals(listOf(512), parseRr(frame(0x11, 120, 0, 0x00, 0x02)))
        assertEquals(listOf(512), parseRr(frame(0x18, 120, 9, 9, 0x00, 0x02)))
        assertEquals(listOf(512), parseRr(frame(0x19, 120, 0, 9, 9, 0x00, 0x02)))
        // Bits de contacto con la piel: no cambian la posición de los datos.
        assertEquals(listOf(512), parseRr(frame(0x16, 120, 0x00, 0x02)))
        assertEquals(emptyList<Int>(), parseRr(frame(0x08, 120, 9, 9)))
    }

    @Test
    fun `una trama cortada no inventa intervalos`() {
        assertEquals(listOf(512), parseRr(frame(0x10, 120, 0x00, 0x02, 0x01)))
        assertEquals(emptyList<Int>(), parseRr(frame(0x19, 120)))
    }

    private fun RrQueue.takeBatch() = peek().also(::confirm)

    @Test
    fun `numera los latidos y cuenta los guardados`() {
        val queue = RrQueue()
        queue.add(listOf(500, 501), recording = true)
        assertEquals(0, queue.saved)
        assertEquals(Batch(0, listOf(500, 501)), queue.takeBatch())
        assertEquals(2, queue.saved)
        assertEquals(Batch(2, emptyList()), queue.takeBatch())
        queue.add(listOf(502), recording = true)
        assertEquals(Batch(2, listOf(502)), queue.takeBatch())
        assertEquals(3, queue.saved)
    }

    @Test
    fun `si el Karoo no acepta el registro, los latidos siguen en la cola`() {
        val queue = RrQueue()
        queue.add(listOf(500), recording = true)
        assertEquals(queue.peek(), queue.peek())
        assertEquals(0, queue.saved)
    }

    @Test
    fun `mas de cinco esperan al registro siguiente`() {
        val queue = RrQueue()
        queue.add((1..7).toList(), recording = true)
        assertEquals(Batch(0, listOf(1, 2, 3, 4, 5)), queue.takeBatch())
        assertEquals(Batch(5, listOf(6, 7)), queue.takeBatch())
    }

    @Test
    fun `en pausa se numeran pero no se guardan`() {
        val queue = RrQueue()
        queue.add(listOf(1), recording = true)
        queue.add(listOf(2, 3), recording = false)
        queue.add(listOf(4), recording = true)
        // Nunca se mezclan en un registro los de antes y los de después del hueco.
        assertEquals(Batch(0, listOf(1)), queue.takeBatch())
        assertEquals(Batch(3, listOf(4)), queue.takeBatch())
        assertEquals(2, queue.saved)
    }

    @Test
    fun `una desconexion deja un hueco en la numeracion`() {
        val queue = RrQueue()
        queue.add(listOf(1), recording = true)
        queue.markGap()
        queue.add(listOf(2), recording = true)
        assertEquals(Batch(0, listOf(1)), queue.takeBatch())
        assertEquals(Batch(2, listOf(2)), queue.takeBatch())
    }

    @Test
    fun `una actividad nueva empieza de cero`() {
        val queue = RrQueue()
        queue.add(listOf(1, 2), recording = true)
        queue.takeBatch()
        queue.add(listOf(3), recording = true)
        queue.reset()
        assertEquals(Batch(0, emptyList()), queue.peek())
        assertEquals(0, queue.saved)
    }

    @Test
    fun `una hora a 190 ppm con avisos a rafagas no pierde ni un latido`() {
        val queue = RrQueue()
        val read = mutableListOf<Int>()
        var sent = 0
        repeat(3_600) { second ->
            // La banda se retrasa hasta 4 s y luego lo envía todo junto.
            val due = (second + 1) * 190 / 60
            if (second % 5 != 1 && second % 5 != 2 && second % 5 != 3) {
                queue.add((sent until due).toList(), recording = true)
                sent = due
            }
            val batch = queue.takeBatch()
            batch.rr.forEachIndexed { i, rr -> assertEquals(batch.first + i, rr.toLong()) }
            read += batch.rr
        }
        while (queue.peek().rr.isNotEmpty()) read += queue.takeBatch().rr
        assertEquals((0 until sent).toList(), read)
        assertEquals(sent.toLong(), queue.saved)
    }

    @Test
    fun `el registro lleva siempre los siete campos y el valor sin convertir`() {
        val full = Batch(70_000, listOf(761, 65_535)).toRecord().values
        assertEquals(listOf(70_000.0, 2.0, 761.0, 65_535.0, 0.0, 0.0, 0.0), full.map { it.value })
        assertEquals((0..6).toList(), full.map { it.developerField!!.fieldDefinitionNumber.toInt() })
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), Batch(0, emptyList()).toRecord().values.map { it.value })
    }

    @Test
    fun `en pantalla se ve en milisegundos`() {
        assertEquals(1000, rrToMs(1024))
        assertEquals(742, rrToMs(760))
    }
}
