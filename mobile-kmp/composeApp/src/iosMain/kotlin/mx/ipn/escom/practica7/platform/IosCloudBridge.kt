package mx.ipn.escom.practica7.platform

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mx.ipn.escom.practica7.data.KtorCloudBackendGateway
import mx.ipn.escom.practica7.domain.AuthSession
import mx.ipn.escom.practica7.domain.CloudAuthGateway
import mx.ipn.escom.practica7.domain.CloudFirestoreGateway
import mx.ipn.escom.practica7.domain.CloudTask
import mx.ipn.escom.practica7.domain.DarkModePreference
import mx.ipn.escom.practica7.domain.IncomingPushEvent
import mx.ipn.escom.practica7.domain.InstitutionalTheme
import mx.ipn.escom.practica7.domain.LocalCacheStore
import mx.ipn.escom.practica7.domain.NetworkConnectivityGateway
import mx.ipn.escom.practica7.domain.NotificationItem
import mx.ipn.escom.practica7.domain.PermissionState
import mx.ipn.escom.practica7.domain.PushNotificationGateway
import mx.ipn.escom.practica7.domain.SecurityProbeResult
import mx.ipn.escom.practica7.domain.ThemePreferences
import mx.ipn.escom.practica7.domain.UserProfile
import mx.ipn.escom.practica7.domain.UserRole
import mx.ipn.escom.practica7.domain.currentEpochMillis
import mx.ipn.escom.practica7.domain.defaultBackendBaseUrl
import mx.ipn.escom.practica7.presentation.CloudAppStateHolder
import mx.ipn.escom.practica7.presentation.Practica7AppRoot
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController
import kotlin.coroutines.resume

/**
 * Callback-based Swift bridge protocol exported to iOS (`iosApp/IosFirebaseNativeAdapter.swift`).
 * Keeps official Firebase iOS SDK (Auth, Firestore, Messaging + APNs) cleanly isolated from shared logic.
 */
interface IosFirebaseNativeBridge {
    val isFirebaseConfigured: Boolean
    val hardwarePushSupportNote: String

    fun getCurrentSession(
        forceRefresh: Boolean,
        completion: (uid: String?, email: String?, idToken: String?, role: String?, isAdmin: Boolean) -> Unit,
    )

    fun signIn(
        email: String,
        password: String,
        completion: (error: String?) -> Unit,
    )

    fun register(
        email: String,
        password: String,
        displayName: String,
        academicGroup: String,
        completion: (error: String?) -> Unit,
    )

    fun sendPasswordReset(email: String, completion: (error: String?) -> Unit)
    fun signOut(completion: (error: String?) -> Unit)

    fun getOwnProfileJson(uid: String, completion: (json: String?, error: String?) -> Unit)
    fun updateOwnProfile(
        uid: String,
        displayName: String,
        phone: String,
        academicGroup: String,
        themePreference: String,
        darkModePreference: String,
        completion: (error: String?) -> Unit,
    )

    fun probeSelfRoleEscalation(uid: String, completion: (rejected: Boolean, detail: String) -> Unit)
    fun probeCrossProfileRead(otherUid: String, completion: (rejected: Boolean, detail: String) -> Unit)

    fun listOwnTasksJson(uid: String, completion: (json: String?, error: String?) -> Unit)
    fun createTask(uid: String, title: String, description: String, completion: (json: String?, error: String?) -> Unit)
    fun toggleTask(uid: String, taskId: String, completed: Boolean, completion: (error: String?) -> Unit)
    fun deleteTask(uid: String, taskId: String, completion: (error: String?) -> Unit)

    fun getNotificationPermissionState(completion: (stateName: String) -> Unit)
    fun requestNotificationPermission(completion: (stateName: String) -> Unit)
    fun openSystemNotificationSettings()
    fun fetchCurrentFcmToken(completion: (token: String?, error: String?) -> Unit)
    fun deleteAndRotateFcmToken(completion: (error: String?) -> Unit)
}

object IosPushEventBus {
    private val _incomingEvents = MutableSharedFlow<IncomingPushEvent>(extraBufferCapacity = 16)
    val incomingEvents: Flow<IncomingPushEvent> = _incomingEvents.asSharedFlow()

    private val _tokenRefreshes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val tokenRefreshes: Flow<String> = _tokenRefreshes.asSharedFlow()

    private val _isOnline = MutableStateFlow(true)
    val isOnline: Flow<Boolean> = _isOnline.asStateFlow()
    fun currentOnline(): Boolean = _isOnline.value

    fun onPushReceived(notificationId: String, title: String, body: String, openedFromSystemTray: Boolean) {
        _incomingEvents.tryEmit(
            IncomingPushEvent(
                notificationId = notificationId,
                title = title,
                body = body,
                openedFromSystemTray = openedFromSystemTray,
                receivedAtEpochMs = currentEpochMillis(),
            )
        )
    }

    fun onTokenRefreshed(token: String) {
        _tokenRefreshes.tryEmit(token)
    }

    fun onConnectivityChanged(isOnline: Boolean) {
        _isOnline.value = isOnline
    }
}

private class IosCloudAuthGateway(
    private val bridge: IosFirebaseNativeBridge,
) : CloudAuthGateway {
    override val platformName: String = "iOS"
    override val isFirebaseConfigured: Boolean get() = bridge.isFirebaseConfigured
    override val hardwarePushSupportNote: String get() = bridge.hardwarePushSupportNote

    override suspend fun getCurrentSession(forceRefreshToken: Boolean): AuthSession? =
        suspendCancellableCoroutine { cont ->
            bridge.getCurrentSession(forceRefreshToken) { uid, email, token, role, isAdmin ->
                if (!uid.isNullOrBlank() && !token.isNullOrBlank()) {
                    val resolvedRole = UserRole.fromClaim(role, isAdmin)
                    cont.resume(
                        AuthSession(
                            uid = uid,
                            email = email.orEmpty(),
                            idToken = token,
                            role = resolvedRole,
                            isAdmin = resolvedRole == UserRole.ADMIN,
                        )
                    )
                } else {
                    cont.resume(null)
                }
            }
        }

    override suspend fun signIn(email: String, password: String): Result<AuthSession> {
        val error = suspendCancellableCoroutine<String?> { cont ->
            bridge.signIn(email, password) { err -> cont.resume(err) }
        }
        if (error != null) return Result.failure(IllegalStateException(error))
        val session = getCurrentSession(forceRefreshToken = true)
        return if (session != null) Result.success(session) else Result.failure(IllegalStateException("Sesión no disponible tras login."))
    }

    override suspend fun register(
        email: String,
        password: String,
        displayName: String,
        academicGroup: String,
    ): Result<AuthSession> {
        val error = suspendCancellableCoroutine<String?> { cont ->
            bridge.register(email, password, displayName, academicGroup) { err -> cont.resume(err) }
        }
        if (error != null) return Result.failure(IllegalStateException(error))
        val session = getCurrentSession(forceRefreshToken = true)
        return if (session != null) Result.success(session) else Result.failure(IllegalStateException("Sesión no disponible tras registro."))
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> {
        val err = suspendCancellableCoroutine<String?> { cont ->
            bridge.sendPasswordReset(email) { e -> cont.resume(e) }
        }
        return if (err == null) Result.success(Unit) else Result.failure(IllegalStateException(err))
    }

    override suspend fun signOut(): Result<Unit> {
        val err = suspendCancellableCoroutine<String?> { cont ->
            bridge.signOut { e -> cont.resume(e) }
        }
        return if (err == null) Result.success(Unit) else Result.failure(IllegalStateException(err))
    }
}

private class IosCloudFirestoreGateway(
    private val bridge: IosFirebaseNativeBridge,
) : CloudFirestoreGateway {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun getOwnProfile(uid: String): Result<UserProfile> =
        suspendCancellableCoroutine { cont ->
            bridge.getOwnProfileJson(uid) { raw, err ->
                if (err != null || raw.isNullOrBlank()) {
                    cont.resume(Result.failure(IllegalStateException(err ?: "Perfil no encontrado")))
                } else {
                    cont.resume(runCatching { json.decodeFromString<UserProfile>(raw) })
                }
            }
        }

    override suspend fun updateOwnProfile(
        uid: String,
        displayName: String,
        phone: String,
        academicGroup: String,
        theme: InstitutionalTheme,
        darkMode: DarkModePreference,
    ): Result<UserProfile> {
        val err = suspendCancellableCoroutine<String?> { cont ->
            bridge.updateOwnProfile(uid, displayName, phone, academicGroup, theme.name, darkMode.name) { e ->
                cont.resume(e)
            }
        }
        if (err != null) return Result.failure(IllegalStateException(err))
        return getOwnProfile(uid)
    }

    override suspend fun probeSelfRoleEscalation(uid: String): SecurityProbeResult =
        suspendCancellableCoroutine { cont ->
            bridge.probeSelfRoleEscalation(uid) { rejected, detail ->
                cont.resume(
                    SecurityProbeResult(
                        probeTitle = "Autoasignación de rol admin (Firestore iOS)",
                        rejectedAsExpected = rejected,
                        layer = "Firestore Security Rules",
                        detail = detail,
                    )
                )
            }
        }

    override suspend fun probeCrossProfileRead(targetOtherUid: String): SecurityProbeResult =
        suspendCancellableCoroutine { cont ->
            bridge.probeCrossProfileRead(targetOtherUid) { rejected, detail ->
                cont.resume(
                    SecurityProbeResult(
                        probeTitle = "Acceso a perfil ajeno '$targetOtherUid' (Firestore iOS)",
                        rejectedAsExpected = rejected,
                        layer = "Firestore Security Rules",
                        detail = detail,
                    )
                )
            }
        }

    override suspend fun listOwnTasks(uid: String): Result<List<CloudTask>> =
        suspendCancellableCoroutine { cont ->
            bridge.listOwnTasksJson(uid) { raw, err ->
                if (err != null) {
                    cont.resume(Result.failure(IllegalStateException(err)))
                } else {
                    cont.resume(runCatching { json.decodeFromString<List<CloudTask>>(raw ?: "[]") })
                }
            }
        }

    override suspend fun createTask(uid: String, title: String, description: String): Result<CloudTask> =
        suspendCancellableCoroutine { cont ->
            bridge.createTask(uid, title, description) { raw, err ->
                if (err != null || raw.isNullOrBlank()) {
                    cont.resume(Result.failure(IllegalStateException(err ?: "No se pudo crear tarea")))
                } else {
                    cont.resume(runCatching { json.decodeFromString<CloudTask>(raw) })
                }
            }
        }

    override suspend fun toggleTask(uid: String, taskId: String, completed: Boolean): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            bridge.toggleTask(uid, taskId, completed) { err ->
                cont.resume(if (err == null) Result.success(Unit) else Result.failure(IllegalStateException(err)))
            }
        }

    override suspend fun deleteTask(uid: String, taskId: String): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            bridge.deleteTask(uid, taskId) { err ->
                cont.resume(if (err == null) Result.success(Unit) else Result.failure(IllegalStateException(err)))
            }
        }
}

private class IosPushNotificationGateway(
    private val bridge: IosFirebaseNativeBridge,
) : PushNotificationGateway {
    private val defaults = NSUserDefaults.standardUserDefaults

    override val stableDeviceId: String by lazy {
        defaults.stringForKey("p7_ios_device_id") ?: run {
            val id = "ios_${NSUUID().UUIDString.replace("-", "").lowercase().take(16)}"
            defaults.setObject(id, forKey = "p7_ios_device_id")
            id
        }
    }

    override val incomingPushEvents: Flow<IncomingPushEvent> = IosPushEventBus.incomingEvents
    override val tokenRefreshEvents: Flow<String> = IosPushEventBus.tokenRefreshes

    override suspend fun getPermissionState(): PermissionState =
        suspendCancellableCoroutine { cont ->
            bridge.getNotificationPermissionState { raw ->
                cont.resume(runCatching { PermissionState.valueOf(raw) }.getOrDefault(PermissionState.UNAVAILABLE))
            }
        }

    override suspend fun requestNotificationPermission(): PermissionState =
        suspendCancellableCoroutine { cont ->
            bridge.requestNotificationPermission { raw ->
                cont.resume(runCatching { PermissionState.valueOf(raw) }.getOrDefault(PermissionState.CANCELLED))
            }
        }

    override fun openSystemNotificationSettings() {
        bridge.openSystemNotificationSettings()
    }

    override suspend fun fetchCurrentPushToken(): Result<String> =
        suspendCancellableCoroutine { cont ->
            bridge.fetchCurrentFcmToken { token, err ->
                if (!token.isNullOrBlank()) {
                    cont.resume(Result.success(token))
                } else {
                    cont.resume(Result.failure(IllegalStateException(err ?: "Token FCM/APNs no disponible")))
                }
            }
        }

    override suspend fun deleteAndRotatePushToken(): Result<Unit> =
        suspendCancellableCoroutine { cont ->
            bridge.deleteAndRotateFcmToken { err ->
                cont.resume(if (err == null) Result.success(Unit) else Result.failure(IllegalStateException(err)))
            }
        }
}

private class IosLocalCacheStore : LocalCacheStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun saveInboxCache(uid: String, items: List<NotificationItem>, syncedAtEpochMs: Long) {
        defaults.setObject(json.encodeToString(items), forKey = "p7_inbox_$uid")
        defaults.setDouble(syncedAtEpochMs.toDouble(), forKey = "p7_inbox_ts_$uid")
        val tracked = (defaults.stringForKey("p7_tracked_uids") ?: "").split(",").filter { it.isNotBlank() }.toMutableSet()
        tracked.add(uid)
        defaults.setObject(tracked.joinToString(","), forKey = "p7_tracked_uids")
    }

    override suspend fun loadInboxCache(uid: String): Pair<List<NotificationItem>, Long?> {
        val raw = defaults.stringForKey("p7_inbox_$uid") ?: return emptyList<NotificationItem>() to null
        val ts = defaults.doubleForKey("p7_inbox_ts_$uid").toLong().takeIf { it > 0L }
        val items = runCatching { json.decodeFromString<List<NotificationItem>>(raw) }.getOrDefault(emptyList())
        return items to ts
    }

    override suspend fun clearUserCache(uid: String) {
        defaults.removeObjectForKey("p7_inbox_$uid")
        defaults.removeObjectForKey("p7_inbox_ts_$uid")
        defaults.removeObjectForKey("p7_pending_reads_$uid")
    }

    override suspend fun clearAllUserCaches() {
        val tracked = (defaults.stringForKey("p7_tracked_uids") ?: "").split(",").filter { it.isNotBlank() }
        tracked.forEach { clearUserCache(it) }
        defaults.removeObjectForKey("p7_tracked_uids")
    }

    override suspend fun savePendingReadIds(uid: String, ids: Set<String>) {
        defaults.setObject(json.encodeToString(ids.toList()), forKey = "p7_pending_reads_$uid")
    }

    override suspend fun loadPendingReadIds(uid: String): Set<String> {
        val raw = defaults.stringForKey("p7_pending_reads_$uid") ?: return emptySet()
        return runCatching { json.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

    override suspend fun saveThemePreferences(prefs: ThemePreferences) {
        defaults.setObject(json.encodeToString(prefs), forKey = "p7_theme_prefs")
    }

    override suspend fun loadThemePreferences(): ThemePreferences {
        val raw = defaults.stringForKey("p7_theme_prefs") ?: return ThemePreferences()
        return runCatching { json.decodeFromString<ThemePreferences>(raw) }.getOrDefault(ThemePreferences())
    }

    override suspend fun saveBackendBaseUrl(url: String) {
        defaults.setObject(url, forKey = "p7_backend_url")
    }

    override suspend fun loadBackendBaseUrl(): String? = defaults.stringForKey("p7_backend_url")
}

private class IosNetworkConnectivityGateway : NetworkConnectivityGateway {
    override val isOnlineFlow: Flow<Boolean> = IosPushEventBus.isOnline
    override fun isCurrentlyOnline(): Boolean = IosPushEventBus.currentOnline()
}

fun MainViewController(bridge: IosFirebaseNativeBridge): UIViewController {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val stateHolder = CloudAppStateHolder(
        scope = scope,
        authGateway = IosCloudAuthGateway(bridge),
        firestoreGateway = IosCloudFirestoreGateway(bridge),
        pushGateway = IosPushNotificationGateway(bridge),
        backendGateway = KtorCloudBackendGateway(defaultBackendBaseUrl()),
        cacheStore = IosLocalCacheStore(),
        networkGateway = IosNetworkConnectivityGateway(),
    )
    return ComposeUIViewController {
        Practica7AppRoot(stateHolder = stateHolder)
    }
}
