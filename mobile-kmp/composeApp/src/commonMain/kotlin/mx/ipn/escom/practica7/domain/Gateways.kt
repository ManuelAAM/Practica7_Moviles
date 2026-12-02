package mx.ipn.escom.practica7.domain

import kotlinx.coroutines.flow.Flow

/**
 * Platform-native Firebase Authentication gateway.
 * Implemented in androidMain (Firebase Android SDK) and iosMain (Firebase iOS SDK Swift bridge).
 */
interface CloudAuthGateway {
    val platformName: String
    val isFirebaseConfigured: Boolean
    val hardwarePushSupportNote: String

    suspend fun getCurrentSession(forceRefreshToken: Boolean = false): AuthSession?
    suspend fun signIn(email: String, password: String): Result<AuthSession>
    suspend fun register(email: String, password: String, displayName: String, academicGroup: String): Result<AuthSession>
    suspend fun sendPasswordReset(email: String): Result<Unit>
    suspend fun signOut(): Result<Unit>
}

/**
 * Platform-native Cloud Firestore gateway enforcing UID isolation & security rules.
 */
interface CloudFirestoreGateway {
    suspend fun getOwnProfile(uid: String): Result<UserProfile>
    suspend fun updateOwnProfile(
        uid: String,
        displayName: String,
        phone: String,
        academicGroup: String,
        theme: InstitutionalTheme,
        darkMode: DarkModePreference,
    ): Result<UserProfile>

    /** Real negative test against Firestore rules: attempts to set role="admin" on own document. */
    suspend fun probeSelfRoleEscalation(uid: String): SecurityProbeResult

    /** Real negative test against Firestore rules: attempts to read another UID's profile. */
    suspend fun probeCrossProfileRead(targetOtherUid: String): SecurityProbeResult

    /** Evolved from Practice 2: personal CRUD tasks isolated by validated UID. */
    suspend fun listOwnTasks(uid: String): Result<List<CloudTask>>
    suspend fun createTask(uid: String, title: String, description: String): Result<CloudTask>
    suspend fun toggleTask(uid: String, taskId: String, completed: Boolean): Result<Unit>
    suspend fun deleteTask(uid: String, taskId: String): Result<Unit>
}

/**
 * Platform-native Push Notification gateway (FCM on Android, FCM + APNs on iOS).
 */
interface PushNotificationGateway {
    val stableDeviceId: String
    val incomingPushEvents: Flow<IncomingPushEvent>
    val tokenRefreshEvents: Flow<String>

    suspend fun getPermissionState(): PermissionState
    suspend fun requestNotificationPermission(): PermissionState
    fun openSystemNotificationSettings()

    suspend fun fetchCurrentPushToken(): Result<String>
    suspend fun deleteAndRotatePushToken(): Result<Unit>
}

/**
 * Local persistent storage scoped per UID for offline-consultable notification history & settings.
 */
interface LocalCacheStore {
    suspend fun saveInboxCache(uid: String, items: List<NotificationItem>, syncedAtEpochMs: Long)
    suspend fun loadInboxCache(uid: String): Pair<List<NotificationItem>, Long?>
    suspend fun clearUserCache(uid: String)
    suspend fun clearAllUserCaches()

    suspend fun savePendingReadIds(uid: String, ids: Set<String>)
    suspend fun loadPendingReadIds(uid: String): Set<String>

    suspend fun saveThemePreferences(prefs: ThemePreferences)
    suspend fun loadThemePreferences(): ThemePreferences

    suspend fun saveBackendBaseUrl(url: String)
    suspend fun loadBackendBaseUrl(): String?
}

interface NetworkConnectivityGateway {
    val isOnlineFlow: Flow<Boolean>
    fun isCurrentlyOnline(): Boolean
}

expect fun generateStableNotificationId(): String
expect fun currentEpochMillis(): Long
expect fun defaultBackendBaseUrl(): String
