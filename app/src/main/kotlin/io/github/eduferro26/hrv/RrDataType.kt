package io.github.eduferro26.hrv

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.RemoteViews
import io.hammerhead.karooext.extension.DataTypeImpl
import io.hammerhead.karooext.internal.ViewEmitter
import io.hammerhead.karooext.models.UpdateGraphicConfig
import io.hammerhead.karooext.models.ViewConfig
import java.text.NumberFormat
import java.util.Locale

/** Campo para ver en marcha si se están guardando latidos. Solo mira; no controla la conexión. */
class RrDataType(
    private val state: () -> HrvState,
    extension: String,
) : DataTypeImpl(extension, "rr") {
    override fun startView(
        context: Context,
        config: ViewConfig,
        emitter: ViewEmitter,
    ) {
        emitter.onNext(UpdateGraphicConfig(showHeader = false))
        val handler = Handler(Looper.getMainLooper())
        var drawn: Pair<HrvState, Boolean>? = null
        val refresh =
            object : Runnable {
                override fun run() {
                    val next = (if (config.preview) PREVIEW else state()) to isNight(context)
                    if (next != drawn) {
                        emitter.updateView(render(context, next.first, next.second))
                        drawn = next
                    }
                    handler.postDelayed(this, 1_000)
                }
            }
        handler.post(refresh)
        emitter.setCancellable { handler.removeCallbacksAndMessages(null) }
    }

    private fun isNight(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    companion object {
        val PREVIEW = HrvState(Status.READING, rr = 742, saved = 1284)

        fun render(
            context: Context,
            state: HrvState,
            night: Boolean,
        ): RemoteViews {
            val text = if (night) Color.WHITE else Color.BLACK
            return RemoteViews(context.packageName, R.layout.field).apply {
                setInt(R.id.root, "setBackgroundColor", if (night) Color.BLACK else Color.WHITE)
                listOf(R.id.label, R.id.value, R.id.status).forEach { setTextColor(it, text) }
                setTextViewText(R.id.value, value(context, state.rr))
                setTextViewText(R.id.status, status(context, state))
            }
        }

        private fun value(
            context: Context,
            rr: Int?,
        ): CharSequence {
            if (rr == null) return context.getString(R.string.no_value)
            return SpannableStringBuilder(rr.toString())
                .append(context.getString(R.string.ms), RelativeSizeSpan(0.4f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        private fun status(
            context: Context,
            state: HrvState,
        ): String =
            when (state.status) {
                Status.WAITING -> context.getString(R.string.status_waiting)
                Status.SEARCHING -> context.getString(R.string.status_searching)
                Status.NO_BAND -> context.getString(R.string.status_no_band)
                Status.NO_PERMISSION -> context.getString(R.string.status_no_permission)
                Status.READING -> context.getString(R.string.status_reading, NumberFormat.getInstance(Locale.GERMANY).format(state.saved))
            }
    }
}
