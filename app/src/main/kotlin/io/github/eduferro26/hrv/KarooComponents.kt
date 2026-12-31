package io.github.eduferro26.hrv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Piezas de las pantallas del Karoo, copiadas de karoo-tempoguard. Se midieron en karoo-lightcontrol
// con capturas del Karoo y se comprobaron en el aparato. Los valores no se tocan aquí sin medir antes.

/**
 * Colors measured from Karoo OS screenshots (480x800, density 1.875), so the extension looks like
 * a native Karoo screen.
 */
object KarooColors {
    val Background = Color(0xFFFFFFFF)

    /** Grey band behind section headers, menu cards, segmented control and slider track. */
    val Band = Color(0xFFF4F4F4)

    /** 1 dp separators under the title bar and between rows; also progress-bar track. */
    val Divider = Color(0xFFDDDDDD)

    /** Slate blue-grey: back button, list icons, selected segment, slider thumb. */
    val Accent = Color(0xFFA0B4BE)

    val Text = Color(0xFF000000)

    /** Secondary / description text. */
    val TextSecondary = Color(0xFF7D7D7D)

    /** "Actual" style hint text. */
    val TextHint = Color(0xFF979797)

    /** Errors. */
    val Error = Color(0xFFFF5252)
}

// Sizes measured from Karoo OS screenshots (480x800 px, 1.875 px per dp).

/** Horizontal inset of headers and rows (text starts ~22 px from the edge). */
private val EdgePadding = 12.dp

/** Space to leave under scrolling content so the last row clears the back button. */
val KarooBackButtonClearance = 72.dp

/** Screen title: centred, upper case, with a 1 dp grey line under it ("PANTALLA", "LUZ 22603"). */
@Composable
fun KarooTitleBar(title: String) {
    Column(modifier = Modifier.fillMaxWidth().background(KarooColors.Background)) {
        Text(
            title.uppercase(),
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 2.dp, start = 8.dp, end = 8.dp),
            textAlign = TextAlign.Center,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            color = KarooColors.Text,
            maxLines = 1,
        )
        KarooDivider()
    }
}

@Composable
fun KarooDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(KarooColors.Divider))
}

/** Grey band with an upper-case label ("CONFIGURACIÓN DEL SENSOR", "GESTIONAR SENSOR"). */
@Composable
fun KarooSectionHeader(title: String) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(KarooColors.Band)
                .padding(start = 10.dp, end = EdgePadding, top = 22.dp, bottom = 14.dp),
    ) {
        Text(title.uppercase(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = KarooColors.Text)
    }
    KarooDivider()
}

/**
 * A list row: optional slate icon, label (and optional sub-label), optional upper-case value on the
 * right ("Control automático   ENCENDIDO"). Followed by a divider.
 */
@Composable
fun KarooRow(
    label: String,
    icon: ImageVector? = null,
    subLabel: String? = null,
    value: String? = null,
    valueColor: Color = KarooColors.Text,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .background(KarooColors.Background)
                .let { if (onClick != null) it.clickable(onClick = onClick) else it }
                .padding(start = EdgePadding, end = 10.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = KarooColors.Accent, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 16.sp, color = KarooColors.Text, lineHeight = 20.sp)
            if (subLabel != null) {
                Text(subLabel, fontSize = 13.sp, color = KarooColors.TextSecondary, lineHeight = 16.sp)
            }
        }
        if (value != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(value.uppercase(), fontSize = 13.sp, letterSpacing = 0.3.sp, color = valueColor)
        }
    }
    KarooDivider()
}

/**
 * Karoo's back control: a 54 dp half-pill flush with the left edge, 9 dp above the bottom, level
 * with the lower-left hardware button, black arrow. Karoo hides Android's navigation bar.
 */
@Composable
fun KarooBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(bottom = 9.dp)
                .size(54.dp)
                .background(
                    KarooColors.Accent,
                    RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 27.dp, bottomEnd = 27.dp),
                ).clickable(onClick = onClick)
                .padding(start = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Atrás",
            tint = KarooColors.Text,
            modifier = Modifier.size(18.dp),
        )
    }
}
