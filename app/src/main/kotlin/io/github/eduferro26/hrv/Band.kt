package io.github.eduferro26.hrv

import io.hammerhead.karooext.models.DataType
import io.hammerhead.karooext.models.SavedDevices

/** La banda de pulso guardada en Sensores del Karoo. */
data class Band(
    val id: String,
    val name: String,
    val connection: String,
) {
    /** Dirección Bluetooth, si el Karoo la incluye en el identificador (el SDK no lo aclara). */
    val address: String?
        get() = ADDRESS.find(id)?.value?.uppercase()

    fun matches(
        deviceAddress: String,
        deviceName: String?,
    ): Boolean = address?.equals(deviceAddress, ignoreCase = true) ?: (deviceName?.trim().equals(name.trim(), ignoreCase = true))

    companion object {
        const val BLUETOOTH = "BLE"
        const val ANT = "ANT_PLUS"
        private val ADDRESS = Regex("(?<![0-9A-Fa-f])(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}(?![0-9A-Fa-f])")

        /** La banda activa; si hay varias, primero la que está por Bluetooth. */
        fun from(saved: SavedDevices): Band? =
            saved.devices
                .filter { it.enabled && DataType.Type.HEART_RATE in it.supportedDataTypes }
                .sortedByDescending { it.connectionType == BLUETOOTH }
                .firstOrNull()
                ?.let { Band(it.id, it.name, it.connectionType) }
    }
}
