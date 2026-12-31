package io.github.eduferro26.hrv

import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.extension.KarooExtension
import io.hammerhead.karooext.internal.Emitter
import io.hammerhead.karooext.models.FitEffect

/** Servicio que arranca el Karoo: mantiene vivo el [HrvEngine] y ofrece el campo y el FIT. */
class HrvExtension : KarooExtension("hrv", BuildConfig.VERSION_NAME) {
    private val karoo by lazy { KarooSystemService(applicationContext) }
    private val engine by lazy { HrvEngine(applicationContext, karoo) }

    override val types by lazy { listOf(RrDataType(engine::state, extension)) }

    override fun onCreate() {
        super.onCreate()
        karoo.connect()
        engine.start()
    }

    override fun startFit(emitter: Emitter<FitEffect>) = engine.startFit(emitter)

    override fun onDestroy() {
        engine.stop()
        karoo.disconnect()
        super.onDestroy()
    }
}
