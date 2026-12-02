package mx.ipn.escom.practica7.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mx.ipn.escom.practica7.domain.AdminDirectoryUser
import mx.ipn.escom.practica7.domain.AdminDispatchSummary
import mx.ipn.escom.practica7.domain.NotificationItem
import mx.ipn.escom.practica7.domain.RecipientDeliveryOutcome
import mx.ipn.escom.practica7.domain.SecurityProbeResult
import mx.ipn.escom.practica7.domain.TargetType

interface CloudBackendGateway {
    var baseUrl: String

    suspend fun verifyIdentityAndRole(idToken: String): Result<Pair<String, Boolean>>
    suspend fun registerDevice(
        idToken: String,
        deviceId: String,
        fcmToken: String,
        platform: String,
        appVersion: String,
    ): Result<Int>

    suspend fun unregisterDevice(idToken: String, deviceId: String, fcmToken: String?): Result<Unit>
    suspend fun fetchInbox(idToken: String): Result<List<NotificationItem>>
    suspend fun fetchInboxNotification(idToken: String, notificationId: String): Result<NotificationItem>
    suspend fun markNotificationRead(idToken: String, notificationId: String): Result<NotificationItem>

    suspend fun listAdminUsers(idToken: String): Result<List<AdminDirectoryUser>>
    suspend fun sendAdminNotification(
        idToken: String,
        notificationId: String,
        targetType: TargetType,
        recipientUids: List<String>,
        title: String,
        body: String,
    ): Result<AdminDispatchSummary>

    suspend fun listAdminDispatchHistory(idToken: String): Result<List<AdminDispatchSummary>>

    /** Real negative security tests executed against the trusted Flask backend. */
    suspend fun probeBackendRoleEscalation(idToken: String, ownUid: String): SecurityProbeResult
    suspend fun probeBackendCrossProfileAccess(idToken: String, otherUid: String): SecurityProbeResult
}

@Serializable
private data class DeviceRegisterRequest(
    val deviceId: String,
    val fcmToken: String,
    val platform: String,
    val appVersion: String,
)

@Serializable
private data class DeviceUnregisterRequest(
    val deviceId: String,
    val fcmToken: String? = null,
)

@Serializable
private data class SendNotificationRequest(
    val notificationId: String,
    val targetType: String,
    val recipientUids: List<String>,
    val title: String,
    val body: String,
)

@Serializable
private data class InboxListResponse(
    val notifications: List<NotificationItem> = emptyList(),
)

@Serializable
private data class AdminUsersResponse(
    val users: List<AdminDirectoryUser> = emptyList(),
)

@Serializable
private data class ApiErrorResponse(
    val error: String = "ERROR",
    val message: String = "Error inesperado",
)

class KtorCloudBackendGateway(
    initialBaseUrl: String,
) : CloudBackendGateway {

    override var baseUrl: String = initialBaseUrl.trimEnd('/')

    private val jsonConfig = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val client = HttpClient {
        install(ContentNegotiation) {
            json(jsonConfig)
        }
    }

    private fun endpoint(path: String): String = "${baseUrl.trimEnd('/')}$path"

    override suspend fun verifyIdentityAndRole(idToken: String): Result<Pair<String, Boolean>> = runCatching {
        val resp = client.get(endpoint("/api/v1/auth/me")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
        val obj = jsonConfig.parseToJsonElement(resp.bodyAsText()).jsonObject
        val role = obj["role"]?.jsonPrimitive?.contentOrNull ?: "user"
        val isAdmin = obj["isAdmin"]?.jsonPrimitive?.booleanOrNull ?: (role == "admin")
        role to isAdmin
    }

    override suspend fun registerDevice(
        idToken: String,
        deviceId: String,
        fcmToken: String,
        platform: String,
        appVersion: String,
    ): Result<Int> = runCatching {
        val resp = client.post(endpoint("/api/v1/devices/register")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
            contentType(ContentType.Application.Json)
            setBody(DeviceRegisterRequest(deviceId, fcmToken, platform, appVersion))
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
        val obj = jsonConfig.parseToJsonElement(resp.bodyAsText()).jsonObject
        obj["unlinkedPreviousAccountsCount"]?.jsonPrimitive?.intOrNull ?: 0
    }

    override suspend fun unregisterDevice(
        idToken: String,
        deviceId: String,
        fcmToken: String?,
    ): Result<Unit> = runCatching {
        val resp = client.post(endpoint("/api/v1/devices/unregister")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
            contentType(ContentType.Application.Json)
            setBody(DeviceUnregisterRequest(deviceId, fcmToken))
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
    }

    override suspend fun fetchInbox(idToken: String): Result<List<NotificationItem>> = runCatching {
        val resp = client.get(endpoint("/api/v1/notifications/inbox")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
        resp.body<InboxListResponse>().notifications
    }

    override suspend fun fetchInboxNotification(
        idToken: String,
        notificationId: String,
    ): Result<NotificationItem> = runCatching {
        val resp = client.get(endpoint("/api/v1/notifications/inbox/$notificationId")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
        resp.body<NotificationItem>()
    }

    override suspend fun markNotificationRead(
        idToken: String,
        notificationId: String,
    ): Result<NotificationItem> = runCatching {
        val resp = client.post(endpoint("/api/v1/notifications/inbox/$notificationId/read")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
        resp.body<NotificationItem>()
    }

    override suspend fun listAdminUsers(idToken: String): Result<List<AdminDirectoryUser>> = runCatching {
        val resp = client.get(endpoint("/api/v1/admin/users")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
        }
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(resp.bodyAsText(), resp.status.value))
        }
        resp.body<AdminUsersResponse>().users
    }

    override suspend fun sendAdminNotification(
        idToken: String,
        notificationId: String,
        targetType: TargetType,
        recipientUids: List<String>,
        title: String,
        body: String,
    ): Result<AdminDispatchSummary> = runCatching {
        val resp = client.post(endpoint("/api/v1/admin/notifications/send")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
            header("Idempotency-Key", notificationId)
            contentType(ContentType.Application.Json)
            setBody(
                SendNotificationRequest(
                    notificationId = notificationId,
                    targetType = targetType.wireValue,
                    recipientUids = recipientUids,
                    title = title,
                    body = body,
                )
            )
        }
        val rawBody = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(rawBody, resp.status.value))
        }
        val root = jsonConfig.parseToJsonElement(rawBody).jsonObject
        val deduplicated = root["deduplicated"]?.jsonPrimitive?.booleanOrNull ?: false
        val notif = root["notification"]?.jsonObject ?: root
        parseDispatchSummary(notif, deduplicated)
    }

    override suspend fun listAdminDispatchHistory(idToken: String): Result<List<AdminDispatchSummary>> = runCatching {
        val resp = client.get(endpoint("/api/v1/admin/notifications")) {
            header(HttpHeaders.Authorization, "Bearer $idToken")
        }
        val rawBody = resp.bodyAsText()
        if (!resp.status.isSuccess()) {
            throw IllegalStateException(parseErrorMessage(rawBody, resp.status.value))
        }
        val root = jsonConfig.parseToJsonElement(rawBody).jsonObject
        val list = root["notifications"]?.let { elem ->
            jsonConfig.decodeFromJsonElement(
                kotlinx.serialization.builtins.ListSerializer(JsonObject.serializer()),
                elem,
            )
        }.orEmpty()
        list.map { parseDispatchSummary(it, deduplicated = false) }
    }

    override suspend fun probeBackendRoleEscalation(
        idToken: String,
        ownUid: String,
    ): SecurityProbeResult {
        return try {
            val resp = client.patch(endpoint("/api/v1/users/$ownUid")) {
                header(HttpHeaders.Authorization, "Bearer $idToken")
                contentType(ContentType.Application.Json)
                setBody(mapOf("role" to "admin"))
            }
            val text = resp.bodyAsText()
            val rejected = resp.status.value == 403 || resp.status.value == 401
            SecurityProbeResult(
                probeTitle = "Autoasignación de rol admin (Backend)",
                rejectedAsExpected = rejected,
                layer = "Backend Flask + Custom Claims",
                detail = "HTTP ${resp.status.value}: ${parseErrorMessage(text, resp.status.value)}",
            )
        } catch (e: Exception) {
            SecurityProbeResult(
                probeTitle = "Autoasignación de rol admin (Backend)",
                rejectedAsExpected = false,
                layer = "Backend Flask",
                detail = "No se pudo contactar al backend ($baseUrl): ${e.message}",
            )
        }
    }

    override suspend fun probeBackendCrossProfileAccess(
        idToken: String,
        otherUid: String,
    ): SecurityProbeResult {
        return try {
            val resp = client.get(endpoint("/api/v1/users/$otherUid")) {
                header(HttpHeaders.Authorization, "Bearer $idToken")
            }
            val text = resp.bodyAsText()
            val rejected = resp.status.value == 403 || resp.status.value == 401
            SecurityProbeResult(
                probeTitle = "Acceso a perfil ajeno '$otherUid' (Backend)",
                rejectedAsExpected = rejected,
                layer = "Backend Flask + UID Isolation",
                detail = "HTTP ${resp.status.value}: ${parseErrorMessage(text, resp.status.value)}",
            )
        } catch (e: Exception) {
            SecurityProbeResult(
                probeTitle = "Acceso a perfil ajeno '$otherUid' (Backend)",
                rejectedAsExpected = false,
                layer = "Backend Flask",
                detail = "No se pudo contactar al backend ($baseUrl): ${e.message}",
            )
        }
    }

    private fun parseDispatchSummary(notif: JsonObject, deduplicated: Boolean): AdminDispatchSummary {
        val summaryObj = notif["summary"]?.jsonObject
        val outcomesObj = notif["recipientResults"]?.jsonObject
        val outcomes = outcomesObj?.values?.mapNotNull { elem ->
            val o = elem.jsonObject
            RecipientDeliveryOutcome(
                uid = o["uid"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                deliveryStatus = o["deliveryStatus"]?.jsonPrimitive?.contentOrNull ?: "UNKNOWN",
                readStatus = o["readStatus"]?.jsonPrimitive?.contentOrNull ?: "UNREAD",
                acceptedTokens = o["acceptedTokens"]?.jsonPrimitive?.intOrNull ?: 0,
                invalidTokensCleaned = o["invalidTokensCleaned"]?.jsonPrimitive?.intOrNull ?: 0,
                failedTokens = o["failedTokens"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }.orEmpty()

        return AdminDispatchSummary(
            notificationId = notif["notificationId"]?.jsonPrimitive?.contentOrNull ?: "",
            targetType = notif["targetType"]?.jsonPrimitive?.contentOrNull ?: "single",
            title = notif["title"]?.jsonPrimitive?.contentOrNull ?: "",
            body = notif["body"]?.jsonPrimitive?.contentOrNull ?: "",
            createdAt = notif["createdAt"]?.jsonPrimitive?.contentOrNull ?: "",
            deduplicated = deduplicated,
            totalRecipients = summaryObj?.get("totalRecipients")?.jsonPrimitive?.intOrNull ?: outcomes.size,
            acceptedByFcmRecipients = summaryObj?.get("acceptedByFcmRecipients")?.jsonPrimitive?.intOrNull ?: 0,
            invalidTokensCleaned = summaryObj?.get("invalidTokensCleaned")?.jsonPrimitive?.intOrNull ?: 0,
            recipientOutcomes = outcomes,
        )
    }

    private fun parseErrorMessage(raw: String, statusCode: Int): String = runCatching {
        val err = jsonConfig.decodeFromString<ApiErrorResponse>(raw)
        "${err.error}: ${err.message}"
    }.getOrDefault("HTTP $statusCode: $raw")
}
