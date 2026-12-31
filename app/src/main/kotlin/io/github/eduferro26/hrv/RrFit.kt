package io.github.eduferro26.hrv

import io.hammerhead.karooext.models.DeveloperField
import io.hammerhead.karooext.models.FieldValue
import io.hammerhead.karooext.models.WriteToRecordMesg

// Tipos del formato FIT.
private const val UINT8: Short = 0x02
private const val UINT16: Short = 0x84
private const val UINT32: Short = 0x86

private val FIRST = DeveloperField(0, UINT32, "hrv_orden", "latidos")
private val COUNT = DeveloperField(1, UINT8, "hrv_latidos", "latidos")
private val RR = List(RrQueue.BATCH_SIZE) { DeveloperField((2 + it).toShort(), UINT16, "hrv_rr${it + 1}", "1/1024 s") }

/**
 * Un registro del FIT. Se escriben siempre todos los campos, también sin latidos, para que el Karoo
 * no pueda repetir los del segundo anterior. Los huecos sin usar van a 0; manda «hrv_latidos».
 */
fun Batch.toRecord() =
    WriteToRecordMesg(
        listOf(FieldValue(FIRST, first.toDouble()), FieldValue(COUNT, rr.size.toDouble())) +
            RR.mapIndexed { i, field -> FieldValue(field, (rr.getOrNull(i) ?: 0).toDouble()) },
    )
