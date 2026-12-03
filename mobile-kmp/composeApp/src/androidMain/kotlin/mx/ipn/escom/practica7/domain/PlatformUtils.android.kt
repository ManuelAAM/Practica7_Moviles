package mx.ipn.escom.practica7.domain

import mx.ipn.escom.practica7.BuildConfig
import java.util.UUID

actual fun generateStableNotificationId(): String =
    "notif_${UUID.randomUUID().toString().replace("-", "").take(16)}"

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun defaultBackendBaseUrl(): String = BuildConfig.DEFAULT_BACKEND_URL
