package io.github.eduferro26.hrv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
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

/** Dibuja la configuración a la escala del Karoo 3 y guarda las imágenes en build/capturas. */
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
        val band = Band("AA:BB:CC:00:11:22", "Banda de ejemplo", Band.BLUETOOTH)
        // 31 de diciembre de 2026 a las 19:49 en UTC, la zona horaria de los tests.
        val read = Battery(band.id, 100, 1_798_746_540_000)
        settings("bien", band, read, fresh = true)
        settings("pila_baja", band, read.copy(percent = 40), fresh = true)
        settings("sin_ponerse", band, read.copy(percent = 60), fresh = false)
        settings("ant_por_nombre", Band("ejemplo", "Banda de ejemplo", Band.ANT))
        settings("falta", null, allowed = false)
    }

    private fun settings(
        name: String,
        band: Band?,
        battery: Battery? = null,
        fresh: Boolean = false,
        allowed: Boolean = true,
    ) {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        activity.setContent { SettingsScreen(loading = false, band, battery, fresh, allowed, onAllow = {}, onClose = {}) }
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
