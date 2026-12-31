package io.github.eduferro26.hrv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Dibuja la configuración y el campo a la escala del Karoo 3 y guarda las imágenes en build/capturas. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "es-w256dp-h426dp-300dpi")
class ScreensTest {
    private val app = RuntimeEnvironment.getApplication()

    /** Fuera del Karoo no existe su servicio; sin esto Robolectric finge una conexión vacía. */
    @Before
    fun withoutKaroo() {
        shadowOf(app).declareActionUnbindable("KarooSystem")
    }

    @Test
    fun `la app se puede abrir desde el menu`() {
        assertNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName))
    }

    @Test
    fun configuracion() {
        settings("bien", Band("AA:BB:CC:00:11:22", "Banda de ejemplo", Band.BLUETOOTH), allowed = true)
        settings("ant_por_nombre", Band("ejemplo", "Banda de ejemplo", Band.ANT), allowed = true)
        settings("falta", null, allowed = false)
    }

    @Test
    fun campo() {
        for (night in listOf(false, true)) {
            for (state in Status.entries.map { if (it == Status.READING) RrDataType.PREVIEW else HrvState(it) }) {
                field("${state.status}", state, night, 480, 160)
            }
            field("medio", RrDataType.PREVIEW.copy(saved = 31_284), night, 240, 160)
            field("grande", RrDataType.PREVIEW, night, 480, 640)
        }
    }

    private fun field(
        name: String,
        state: HrvState,
        night: Boolean,
        width: Int,
        height: Int,
    ) {
        val parent = FrameLayout(app)
        val view = RrDataType.render(app, state, night).apply(app, parent)
        repeat(2) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
        }
        save("campo_${name.lowercase()}_${if (night) "noche" else "dia"}", view)
    }

    private fun settings(
        name: String,
        band: Band?,
        allowed: Boolean,
    ) {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        activity.setContent { SettingsScreen(loading = false, band, allowed, onAllow = {}, onClose = {}) }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        save("ajustes_$name", activity.window.decorView.findViewById(android.R.id.content))
    }

    private fun save(
        name: String,
        view: View,
    ) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/capturas/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
