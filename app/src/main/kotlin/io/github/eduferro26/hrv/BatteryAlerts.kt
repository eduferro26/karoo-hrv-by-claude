package io.github.eduferro26.hrv

import android.content.Context
import io.hammerhead.karooext.models.InRideAlert
import io.hammerhead.karooext.models.PlayBeepPattern
import io.hammerhead.karooext.models.SystemNotification

// Aspecto y límites de texto: Libro de estilo Karoo, «Aviso en ruta» y «Tarjeta de notificación».

/** Con el perfil abierto y sin iniciar: salta sobre la página. El título se corta hacia los 17 caracteres. */
fun Battery.popup(context: Context) =
    InRideAlert(
        id = "battery",
        icon = R.drawable.ic_battery,
        title = context.getString(R.string.alert_title, percent),
        detail = context.getString(R.string.alert_detail),
        autoDismissMs = 10_000,
        backgroundColor = R.color.alert_background,
        textColor = R.color.alert_text,
    )

/** Al terminar: no salta, pero se queda en las notificaciones hasta que se descarta. */
fun Battery.card(context: Context) =
    SystemNotification(
        id = "battery",
        header = context.getString(R.string.app_name),
        message = context.getString(R.string.card_message, percent),
        subText = context.getString(R.string.card_detail),
        style = SystemNotification.Style.ERROR,
    )

val DOUBLE_BEEP =
    PlayBeepPattern(
        listOf(PlayBeepPattern.Tone(2_000, 200), PlayBeepPattern.Tone(null, 100), PlayBeepPattern.Tone(2_000, 200)),
    )
