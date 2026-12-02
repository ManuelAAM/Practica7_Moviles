package mx.ipn.escom.practica7.domain

import kotlinx.serialization.Serializable

@Serializable
enum class InstitutionalTheme(val displayName: String) {
    IPN_GUINDA("Tema Guinda IPN"),
    ESCOM_AZUL("Tema Azul ESCOM"),
}

@Serializable
enum class DarkModePreference(val displayName: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro"),
    DARK("Oscuro"),
}

@Serializable
enum class UserRole {
    USER,
    ADMIN;

    companion object {
        fun fromClaim(raw: String?, isAdminClaim: Boolean = false): UserRole =
            if (isAdminClaim || raw.equals("admin", ignoreCase = true)) ADMIN else USER
    }
}

@Serializable
enum class TargetType(val wireValue: String, val label: String) {
    SINGLE("single", "Un usuario"),
    MULTIPLE("multiple", "Varios usuarios"),
    ALL("all", "Todos los autorizados"),
}

@Serializable
enum class PermissionState(val label: String) {
    NOT_REQUESTED("Sin solicitar"),
    GRANTED("Concedido"),
    DENIED("Rechazado"),
    PERMANENTLY_DENIED("Rechazado permanentemente"),
    CANCELLED("Cancelado por el usuario"),
    REVOKED("Revocado desde ajustes"),
    UNAVAILABLE("No disponible en este hardware/entorno"),
}

@Serializable
data class AuthSession(
    val uid: String,
    val email: String,
    val idToken: String,
    val role: UserRole = UserRole.USER,
    val isAdmin: Boolean = false,
)

@Serializable
data class UserProfile(
    val uid: String,
    val email: String,
    val displayName: String,
    val phone: String = "",
    val academicGroup: String = "7CV4",
    val role: String = "user",
    val status: String = "active",
    val themePreference: InstitutionalTheme = InstitutionalTheme.IPN_GUINDA,
    val darkModePreference: DarkModePreference = DarkModePreference.SYSTEM,
    val updatedAt: String = "",
)

@Serializable
data class AdminDirectoryUser(
    val uid: String,
    val displayName: String,
    val email: String,
    val role: String = "user",
    val status: String = "active",
    val activeDeviceCount: Int = 0,
)

@Serializable
data class NotificationItem(
    val notificationId: String,
    val recipientUid: String,
    val title: String,
    val body: String,
    val createdAt: String,
    val createdByUid: String = "",
    val deliveryStatus: String = "ACCEPTED_BY_FCM",
    val readStatus: String = "UNREAD",
    val isRead: Boolean = false,
    val readAt: String? = null,
    val deepLink: String = "",
)

@Serializable
data class RecipientDeliveryOutcome(
    val uid: String,
    val deliveryStatus: String,
    val readStatus: String = "UNREAD",
    val acceptedTokens: Int = 0,
    val invalidTokensCleaned: Int = 0,
    val failedTokens: Int = 0,
)

@Serializable
data class AdminDispatchSummary(
    val notificationId: String,
    val targetType: String,
    val title: String,
    val body: String,
    val createdAt: String,
    val deduplicated: Boolean = false,
    val totalRecipients: Int = 0,
    val acceptedByFcmRecipients: Int = 0,
    val invalidTokensCleaned: Int = 0,
    val recipientOutcomes: List<RecipientDeliveryOutcome> = emptyList(),
)

@Serializable
data class CloudTask(
    val id: String,
    val title: String,
    val description: String = "",
    val completed: Boolean = false,
    val updatedAt: String = "",
)

@Serializable
data class IncomingPushEvent(
    val notificationId: String,
    val title: String,
    val body: String,
    val openedFromSystemTray: Boolean,
    val receivedAtEpochMs: Long,
)

@Serializable
data class ThemePreferences(
    val theme: InstitutionalTheme = InstitutionalTheme.IPN_GUINDA,
    val darkMode: DarkModePreference = DarkModePreference.SYSTEM,
)

data class SecurityProbeResult(
    val probeTitle: String,
    val rejectedAsExpected: Boolean,
    val layer: String,
    val detail: String,
)

sealed class DeepLinkValidationResult {
    data class Allowed(val notification: NotificationItem) : DeepLinkValidationResult()
    data class Blocked(val reason: String, val requiresLogin: Boolean) : DeepLinkValidationResult()
}
