package mx.ipn.escom.practica7.domain

import platform.Foundation.NSDate
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970

actual fun generateStableNotificationId(): String =
    "notif_${NSUUID().UUIDString.replace("-", "").lowercase().take(16)}"

actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun defaultBackendBaseUrl(): String = "http://127.0.0.1:5000"
