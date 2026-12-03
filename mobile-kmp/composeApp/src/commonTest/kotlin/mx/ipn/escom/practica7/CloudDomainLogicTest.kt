package mx.ipn.escom.practica7

import kotlinx.coroutines.test.runTest
import mx.ipn.escom.practica7.domain.AuthSession
import mx.ipn.escom.practica7.domain.DeepLinkSecurityGuard
import mx.ipn.escom.practica7.domain.DeepLinkValidationResult
import mx.ipn.escom.practica7.domain.LocalCacheStore
import mx.ipn.escom.practica7.domain.NotificationItem
import mx.ipn.escom.practica7.domain.NotificationSyncEngine
import mx.ipn.escom.practica7.domain.NotificationValidators
import mx.ipn.escom.practica7.domain.TargetType
import mx.ipn.escom.practica7.domain.ThemePreferences
import mx.ipn.escom.practica7.domain.UserRole
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeLocalCacheStore : LocalCacheStore {
    val inboxByUid = mutableMapOf<String, Pair<List<NotificationItem>, Long>>()
    val pendingByUid = mutableMapOf<String, Set<String>>()
    var themePrefs = ThemePreferences()
    var backendUrl: String? = null

    override suspend fun saveInboxCache(uid: String, items: List<NotificationItem>, syncedAtEpochMs: Long) {
        inboxByUid[uid] = items to syncedAtEpochMs
    }

    override suspend fun loadInboxCache(uid: String): Pair<List<NotificationItem>, Long?> {
        val pair = inboxByUid[uid]
        return if (pair == null) emptyList<NotificationItem>() to null else pair.first to pair.second
    }

    override suspend fun clearUserCache(uid: String) {
        inboxByUid.remove(uid)
        pendingByUid.remove(uid)
    }

    override suspend fun clearAllUserCaches() {
        inboxByUid.clear()
        pendingByUid.clear()
    }

    override suspend fun savePendingReadIds(uid: String, ids: Set<String>) {
        pendingByUid[uid] = ids
    }

    override suspend fun loadPendingReadIds(uid: String): Set<String> = pendingByUid[uid].orEmpty()
    override suspend fun saveThemePreferences(prefs: ThemePreferences) { themePrefs = prefs }
    override suspend fun loadThemePreferences(): ThemePreferences = themePrefs
    override suspend fun saveBackendBaseUrl(url: String) { backendUrl = url }
    override suspend fun loadBackendBaseUrl(): String? = backendUrl
}

class CloudDomainLogicTest {

    @Test
    fun validatorAcceptsValidDraftsAndBlocksSensitivePayloads() {
        assertNull(
            NotificationValidators.validateAdminDraft(
                notificationId = "notif_escom_0001",
                targetType = TargetType.SINGLE,
                selectedUids = setOf("uid_user_a"),
                title = "Aviso 7CV4",
                body = "Revisión en laboratorio de cómputo móvil.",
            )
        )

        val secretErr = NotificationValidators.validateAdminDraft(
            notificationId = "notif_escom_0002",
            targetType = TargetType.ALL,
            selectedUids = emptySet(),
            title = "Clave",
            body = "Tu password: SecretPassword123",
        )
        assertNotNull(secretErr)

        val singleErr = NotificationValidators.validateAdminDraft(
            notificationId = "notif_escom_0003",
            targetType = TargetType.SINGLE,
            selectedUids = setOf("uid_a", "uid_b"),
            title = "Aviso",
            body = "Mensaje válido",
        )
        assertNotNull(singleErr)

        val badIdErr = NotificationValidators.validateAdminDraft(
            notificationId = "../etc/passwd",
            targetType = TargetType.ALL,
            selectedUids = emptySet(),
            title = "Aviso",
            body = "Mensaje válido",
        )
        assertNotNull(badIdErr)
    }

    @Test
    fun deepLinkGuardBlocksInvalidIdInvalidSessionAndCrossAccountAccess() = runTest {
        val guard = DeepLinkSecurityGuard()
        val sessionA = AuthSession("uid_a", "a@ipn.mx", "tok_a", UserRole.USER, isAdmin = false)
        val itemForA = NotificationItem(
            notificationId = "notif_valid_0001",
            recipientUid = "uid_a",
            title = "Privado A",
            body = "Detalle autorizado",
            createdAt = "2026-12-01T10:00:00Z",
        )

        // 1. Invalid ID format
        val invalidId = guard.validateNavigation("bad id!", sessionA) { Result.success(itemForA) }
        assertIs<DeepLinkValidationResult.Blocked>(invalidId)

        // 2. Missing / invalid session
        val noSession = guard.validateNavigation("notif_valid_0001", null) { Result.success(itemForA) }
        assertIs<DeepLinkValidationResult.Blocked>(noSession)
        assertTrue(noSession.requiresLogin)

        // 3. Cross-account ownership mismatch (User B trying to open User A's notification)
        val sessionB = AuthSession("uid_b", "b@ipn.mx", "tok_b", UserRole.USER, isAdmin = false)
        val crossAccount = guard.validateNavigation("notif_valid_0001", sessionB) { Result.success(itemForA) }
        assertIs<DeepLinkValidationResult.Blocked>(crossAccount)

        // 4. Authorized valid owner
        val allowed = guard.validateNavigation("notif_valid_0001", sessionA) { Result.success(itemForA) }
        assertIs<DeepLinkValidationResult.Allowed>(allowed)
        assertEquals("notif_valid_0001", allowed.notification.notificationId)
    }

    @Test
    fun syncEngineSupportsOfflineReadQueueReconnectionFlushAndAccountIsolation() = runTest {
        val cache = FakeLocalCacheStore()
        val engine = NotificationSyncEngine(cache)

        val remoteItem = NotificationItem(
            notificationId = "notif_sync_0001",
            recipientUid = "uid_a",
            title = "Comunicado",
            body = "Contenido inicial",
            createdAt = "2026-12-01T12:00:00Z",
            deliveryStatus = "ACCEPTED_BY_FCM",
            readStatus = "UNREAD",
            isRead = false,
        )

        // Step 1: Online sync populates cache (deduplicating duplicates)
        val online1 = engine.syncInbox(
            uid = "uid_a",
            isOnline = true,
            remoteFetch = { Result.success(listOf(remoteItem, remoteItem)) },
            remoteMarkRead = { Result.success(remoteItem) },
            nowEpochMs = 1000L,
        )
        assertFalse(online1.fromOfflineCache)
        assertEquals(1, online1.items.size)
        assertFalse(online1.items.first().isRead)

        // Step 2: Go offline and mark notification read locally -> queued for reconnection
        val afterOfflineRead = engine.markReadOfflineCapable(
            uid = "uid_a",
            notificationId = "notif_sync_0001",
            isOnline = false,
            remoteMarkRead = { error("Should not call network while offline") },
            nowEpochMs = 2000L,
        )
        assertTrue(afterOfflineRead.first().isRead)
        assertEquals(setOf("notif_sync_0001"), cache.loadPendingReadIds("uid_a"))

        // Step 3: Offline inbox fetch still serves local copy with READ status
        val offlineRead = engine.syncInbox(
            uid = "uid_a",
            isOnline = false,
            remoteFetch = { error("Should not fetch while offline") },
            remoteMarkRead = { error("Should not call network while offline") },
            nowEpochMs = 2500L,
        )
        assertTrue(offlineRead.fromOfflineCache)
        assertTrue(offlineRead.items.first().isRead)

        // Step 4: Reconnect -> flushes pending read to server and clears pending queue
        val flushedIds = mutableListOf<String>()
        val syncedReadItem = remoteItem.copy(isRead = true, readStatus = "READ", readAt = "2026-12-01T12:05:00Z")
        val reconnected = engine.syncInbox(
            uid = "uid_a",
            isOnline = true,
            remoteFetch = { Result.success(listOf(syncedReadItem)) },
            remoteMarkRead = { id ->
                flushedIds.add(id)
                Result.success(syncedReadItem)
            },
            nowEpochMs = 3000L,
        )
        assertEquals(listOf("notif_sync_0001"), flushedIds)
        assertEquals(1, reconnected.pendingReadsFlushed)
        assertTrue(cache.loadPendingReadIds("uid_a").isEmpty())

        // Step 5: Account switch isolation -> User B cannot see User A's cached items
        val userBOffline = engine.syncInbox(
            uid = "uid_b",
            isOnline = false,
            remoteFetch = { Result.success(emptyList()) },
            remoteMarkRead = { Result.failure(IllegalStateException()) },
        )
        assertTrue(userBOffline.items.isEmpty())
    }
}
