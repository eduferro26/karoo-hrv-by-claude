package io.github.eduferro26.hrv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.hammerhead.karooext.KarooSystemService
import io.hammerhead.karooext.models.SavedDevices
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Página de configuración: qué banda se va a leer su batería y si hay permiso. */
class SettingsActivity : ComponentActivity() {
    private val karoo by lazy { KarooSystemService(this) }
    private var loading by mutableStateOf(true)
    private var bands by mutableStateOf(emptyList<Band>())
    private var battery by mutableStateOf<Battery?>(null)
    private var fresh by mutableStateOf(false)
    private var reader: BatteryReader? = null
    private var allowed by mutableStateOf(false)

    private val askPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            // Tras dos negativas Android ya no pregunta: queda la ficha de la app.
            if (result.values.any { !it } && BLUETOOTH_PERMISSIONS.none(::shouldShowRequestPermissionRationale)) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Como las pantallas del Karoo: sin la barra de estado de Android.
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            SettingsScreen(loading, shownBand(), battery, fresh, allowed, onAllow = { askPermission.launch(BLUETOOTH_PERMISSIONS) }, onClose = ::finish)
        }
        karoo.connect()
        karoo.addConsumer { saved: SavedDevices ->
            runOnUiThread {
                val new = Band.from(saved)
                loading = false
                if (new != bands) {
                    bands = new
                    battery = Battery.last(this, bands)
                    readBattery()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        allowed = hasBluetoothPermission()
        readBattery()
    }

    override fun onPause() {
        reader?.stop()
        super.onPause()
    }

    private fun readBattery() {
        reader?.stop()
        fresh = false
        reader =
            BatteryReader(this, bands) {
                battery = it
                fresh = true
            }.also { it.start() }
    }

    /** Con varias activas, la de la última lectura: es la que se ha encontrado. */
    private fun shownBand() = bands.firstOrNull { it.id == battery?.bandId } ?: bands.firstOrNull()

    override fun onDestroy() {
        // Fuera del Karoo no hay servicio al que conectarse y desconectar falla.
        runCatching { karoo.disconnect() }
        super.onDestroy()
    }
}

@Composable
fun SettingsScreen(
    loading: Boolean,
    band: Band?,
    battery: Battery?,
    fresh: Boolean,
    allowed: Boolean,
    onAllow: () -> Unit,
    onClose: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize().background(KarooColors.Background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            KarooTitleBar(stringResource(R.string.app_name))
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = KarooBackButtonClearance)) {
                KarooSectionHeader(stringResource(R.string.section_band))
                BandRows(loading, band, battery, fresh)
                KarooSectionHeader(stringResource(R.string.section_permissions))
                KarooRow(
                    label = stringResource(R.string.bluetooth),
                    icon = Icons.Outlined.Bluetooth,
                    subLabel = if (allowed) null else stringResource(R.string.allow_hint),
                    value = stringResource(if (allowed) R.string.allowed else R.string.not_allowed),
                    valueColor = if (allowed) KarooColors.Text else KarooColors.Error,
                    onClick = if (allowed) null else onAllow,
                )
                Text(
                    stringResource(R.string.version, BuildConfig.VERSION_NAME),
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    color = KarooColors.TextHint,
                )
            }
        }
        KarooBackButton(onClick = onClose, modifier = Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun BandRows(
    loading: Boolean,
    band: Band?,
    battery: Battery?,
    fresh: Boolean,
) {
    val icon = Icons.Outlined.FavoriteBorder
    if (loading) {
        KarooRow(label = stringResource(R.string.loading), icon = icon)
        return
    }
    if (band == null) {
        KarooRow(label = stringResource(R.string.no_band), icon = icon, subLabel = stringResource(R.string.no_band_desc))
        return
    }
    KarooRow(
        label = band.name,
        icon = icon,
        subLabel = stringResource(if (band.address != null) R.string.band_by_address else R.string.band_by_name),
    )
    val connection =
        when (band.connection) {
            Band.BLUETOOTH -> R.string.connection_ble
            Band.ANT -> R.string.connection_ant
            else -> R.string.connection_other
        }
    KarooRow(label = stringResource(R.string.connection), icon = Icons.Outlined.Link, value = stringResource(connection))
    KarooRow(
        label = stringResource(R.string.battery),
        icon = Icons.Outlined.BatteryStd,
        subLabel =
            when {
                battery == null -> stringResource(R.string.battery_never)
                fresh -> stringResource(R.string.battery_now)
                else -> SimpleDateFormat("d MMM, H:mm", Locale.forLanguageTag("es-ES")).format(Date(battery.at))
            },
        value = battery?.let { stringResource(R.string.percent, it.percent) } ?: stringResource(R.string.no_value),
        valueColor = if (battery?.low == true) KarooColors.Error else KarooColors.Text,
    )
}
