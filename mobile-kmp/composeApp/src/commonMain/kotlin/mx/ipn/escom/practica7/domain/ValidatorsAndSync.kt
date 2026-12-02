package mx.ipn.escom.practica7.domain

object NotificationValidators {
    private val idRegex = Regex("^[A-Za-z0-9_-]{8,64}$")
    private val sensitivePatterns = listOf(
        Regex("(Bearer\\s+[A-Za-z0-9\\-._~+/]+=*|eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,})", RegexOption.IGNORE_CASE),
        Regex("\\b(password|contraseñ?a|passwd|secret_key|api_key|private_key)\\s*[:=]", RegexOption.IGNORE_CASE),
        Regex("\\b(?:\\d[ -]*?){13,16}\\b"),
    )

    fun isValidNotificationId(id: String): Boolean = idRegex.matches(id.trim())

    fun containsSensitiveData(text: String): Boolean =
        sensitivePatterns.any { it.containsMatchIn(text) }

    fun validateAdminDraft(
        notificationId: String,
        targetType: TargetType,
        selectedUids: Set<String>,
        title: String,
        body: String,
    ): String? {
        if (!isValidNotificationId(notificationId)) {
            return "El ID de notificación debe tener entre 8 y 64 caracteres alfanuméricos, '-' o '_'."
        }
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        if (cleanTitle.isEmpty() || cleanTitle.length > 100) {
            return "El título es obligatorio (máximo 100 caracteres)."
        }
        if (cleanBody.isEmpty() || cleanBody.length > 240) {
            return "El cuerpo es obligatorio (máximo 240 caracteres)."
        }
        if (containsSensitiveData(cleanTitle) || containsSensitiveData(cleanBody)) {
            return "No incluyas contraseñas, tokens ni datos sensibles en la carga visible de la notificación."
        }
        return when (targetType) {
            TargetType.SINGLE -> if (selectedUids.size != 1) "Selecciona exactamente 1 destinatario." else null
            TargetType.MULTIPLE -> if (selectedUids.isEmpty()) "Selecciona al menos 1 destinatario." else null
            TargetType.ALL -> null
        }
    }
}

/**
 * Validates deep-link navigation from a push notification tap.
 * Prevents unauthorized access on invalid IDs, expired sessions, or account switches.
 */
class DeepLinkSecurityGuard {
    suspend fun validateNavigation(
        rawNotificationId: String,
        session: AuthSession?,
        fetchAuthorizedItem: suspend (String) -> Result<NotificationItem>,
    ): DeepLinkValidationResult {
        val cleanId = rawNotificationId.trim()
        if (!NotificationValidators.isValidNotificationId(cleanId)) {
            return DeepLinkValidationResult.Blocked(
                reason = "ID de recurso inválido en la notificación.",
                requiresLogin = session == null,
            )
        }
        if (session == null || session.uid.isBlank() || session.idToken.isBlank()) {
            return DeepLinkValidationResult.Blocked(
                reason = "Sesión inactiva o inválida. Inicia sesión para consultar esta notificación.",
                requiresLogin = true,
            )
        }

        val itemResult = fetchAuthorizedItem(cleanId)
        val item = itemResult.getOrElse { err ->
            return DeepLinkValidationResult.Blocked(
                reason = err.message ?: "No tienes autorización para abrir esta notificación con la cuenta actual.",
                requiresLogin = false,
            )
        }

        if (item.recipientUid.isNotBlank() && item.recipientUid != session.uid) {
            return DeepLinkValidationResult.Blocked(
                reason = "Esta notificación pertenece a otra cuenta. Acceso bloqueado.",
                requiresLogin = false,
            )
        }
        return DeepLinkValidationResult.Allowed(item)
    }
}

data class SyncOutcome(
    val items: List<NotificationItem>,
    val fromOfflineCache: Boolean,
    val lastSyncedEpochMs: Long?,
    val pendingReadsFlushed: Int,
)

/**
 * Offline-first inbox synchronization engine.
 * - Serves cached history scoped to the active UID when offline.
 * - Queues user-read confirmations offline and flushes them automatically upon reconnection.
 * - Deduplicates notifications by stable notificationId.
 */
class NotificationSyncEngine(
    private val cacheStore: LocalCacheStore,
) {
    suspend fun syncInbox(
        uid: String,
        isOnline: Boolean,
        remoteFetch: suspend () -> Result<List<NotificationItem>>,
        remoteMarkRead: suspend (String) -> Result<NotificationItem>,
        nowEpochMs: Long = currentEpochMillis(),
    ): SyncOutcome {
        val (cachedItems, lastSync) = cacheStore.loadInboxCache(uid)
        val pendingReads = cacheStore.loadPendingReadIds(uid).toMutableSet()

        if (!isOnline) {
            val locallyMerged = applyLocalPendingReads(cachedItems, pendingReads)
            return SyncOutcome(
                items = locallyMerged,
                fromOfflineCache = true,
                lastSyncedEpochMs = lastSync,
                pendingReadsFlushed = 0,
            )
        }

        // Flush queued offline read confirmations first
        var flushed = 0
        val remainingPending = mutableSetOf<String>()
        for (pendingId in pendingReads) {
            val res = remoteMarkRead(pendingId)
            if (res.isSuccess) {
                flushed++
            } else {
                remainingPending.add(pendingId)
            }
        }
        cacheStore.savePendingReadIds(uid, remainingPending)

        val remoteResult = remoteFetch()
        return remoteResult.fold(
            onSuccess = { remoteItems ->
                val merged = mergeByNotificationId(
                    remoteItems = remoteItems,
                    pendingReadIds = remainingPending,
                )
                cacheStore.saveInboxCache(uid, merged, nowEpochMs)
                SyncOutcome(
                    items = merged,
                    fromOfflineCache = false,
                    lastSyncedEpochMs = nowEpochMs,
                    pendingReadsFlushed = flushed,
                )
            },
            onFailure = {
                val locallyMerged = applyLocalPendingReads(cachedItems, remainingPending)
                SyncOutcome(
                    items = locallyMerged,
                    fromOfflineCache = true,
                    lastSyncedEpochMs = lastSync,
                    pendingReadsFlushed = flushed,
                )
            },
        )
    }

    suspend fun markReadOfflineCapable(
        uid: String,
        notificationId: String,
        isOnline: Boolean,
        remoteMarkRead: suspend (String) -> Result<NotificationItem>,
        nowEpochMs: Long = currentEpochMillis(),
    ): List<NotificationItem> {
        val (cached, lastSync) = cacheStore.loadInboxCache(uid)
        val updatedLocal = cached.map { item ->
            if (item.notificationId == notificationId) {
                item.copy(isRead = true, readStatus = "READ", readAt = item.readAt ?: "local:$nowEpochMs")
            } else {
                item
            }
        }
        cacheStore.saveInboxCache(uid, updatedLocal, lastSync ?: nowEpochMs)

        if (isOnline) {
            val remote = remoteMarkRead(notificationId)
            if (remote.isSuccess) {
                val remoteItem = remote.getOrThrow()
                val synced = updatedLocal.map { if (it.notificationId == notificationId) remoteItem else it }
                cacheStore.saveInboxCache(uid, synced, nowEpochMs)
                return synced
            }
        }

        val pending = cacheStore.loadPendingReadIds(uid) + notificationId
        cacheStore.savePendingReadIds(uid, pending)
        return updatedLocal
    }

    private fun mergeByNotificationId(
        remoteItems: List<NotificationItem>,
        pendingReadIds: Set<String>,
    ): List<NotificationItem> {
        val map = linkedMapOf<String, NotificationItem>()
        for (item in remoteItems) {
            val adjusted = if (item.notificationId in pendingReadIds && !item.isRead) {
                item.copy(isRead = true, readStatus = "READ")
            } else {
                item
            }
            map[item.notificationId] = adjusted
        }
        return map.values.sortedByDescending { it.createdAt }
    }

    private fun applyLocalPendingReads(
        items: List<NotificationItem>,
        pendingReadIds: Set<String>,
    ): List<NotificationItem> = items
        .distinctBy { it.notificationId }
        .map { item ->
            if (item.notificationId in pendingReadIds && !item.isRead) {
                item.copy(isRead = true, readStatus = "READ")
            } else {
                item
            }
        }
        .sortedByDescending { it.createdAt }
}
