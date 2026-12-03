package mx.ipn.escom.practica7.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.ipn.escom.practica7.data.CloudBackendGateway
import mx.ipn.escom.practica7.domain.AdminDirectoryUser
import mx.ipn.escom.practica7.domain.AdminDispatchSummary
import mx.ipn.escom.practica7.domain.AuthSession
import mx.ipn.escom.practica7.domain.CloudAuthGateway
import mx.ipn.escom.practica7.domain.CloudFirestoreGateway
import mx.ipn.escom.practica7.domain.CloudTask
import mx.ipn.escom.practica7.domain.DarkModePreference
import mx.ipn.escom.practica7.domain.DeepLinkSecurityGuard
import mx.ipn.escom.practica7.domain.DeepLinkValidationResult
import mx.ipn.escom.practica7.domain.IncomingPushEvent
import mx.ipn.escom.practica7.domain.InstitutionalTheme
import mx.ipn.escom.practica7.domain.LocalCacheStore
import mx.ipn.escom.practica7.domain.NetworkConnectivityGateway
import mx.ipn.escom.practica7.domain.NotificationItem
import mx.ipn.escom.practica7.domain.NotificationSyncEngine
import mx.ipn.escom.practica7.domain.NotificationValidators
import mx.ipn.escom.practica7.domain.PermissionState
import mx.ipn.escom.practica7.domain.PushNotificationGateway
import mx.ipn.escom.practica7.domain.SecurityProbeResult
import mx.ipn.escom.practica7.domain.TargetType
import mx.ipn.escom.practica7.domain.ThemePreferences
import mx.ipn.escom.practica7.domain.UserProfile
import mx.ipn.escom.practica7.domain.UserRole
import mx.ipn.escom.practica7.domain.generateStableNotificationId

enum class AppTab(val label: String) {
    INBOX("Avisos"),
    TASKS("Tareas P2"),
    PROFILE("Perfil y Seguridad"),
    ADMIN("Panel Admin"),
}

data class CloudAppUiState(
    val isLoading: Boolean = false,
    val isOnline: Boolean = true,
    val platformName: String = "KMP",
    val firebaseConfigured: Boolean = true,
    val hardwarePushSupportNote: String = "",
    val backendBaseUrl: String = "",
    val institutionalTheme: InstitutionalTheme = InstitutionalTheme.IPN_GUINDA,
    val darkModePreference: DarkModePreference = DarkModePreference.SYSTEM,
    val session: AuthSession? = null,
    val profile: UserProfile? = null,
    val activeTab: AppTab = AppTab.INBOX,
    val permissionState: PermissionState = PermissionState.NOT_REQUESTED,
    val currentPushToken: String? = null,
    val inbox: List<NotificationItem> = emptyList(),
    val inboxFromOfflineCache: Boolean = false,
    val lastSyncedEpochMs: Long? = null,
    val selectedNotification: NotificationItem? = null,
    val foregroundBanner: IncomingPushEvent? = null,
    val deepLinkAlert: String? = null,
    val tasks: List<CloudTask> = emptyList(),
    val adminUsers: List<AdminDirectoryUser> = emptyList(),
    val adminHistory: List<AdminDispatchSummary> = emptyList(),
    val lastDispatchSummary: AdminDispatchSummary? = null,
    val draftNotificationId: String = generateStableNotificationId(),
    val securityProbes: List<SecurityProbeResult> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

class CloudAppStateHolder(
    private val scope: CoroutineScope,
    private val authGateway: CloudAuthGateway,
    private val firestoreGateway: CloudFirestoreGateway,
    private val pushGateway: PushNotificationGateway,
    private val backendGateway: CloudBackendGateway,
    private val cacheStore: LocalCacheStore,
    private val networkGateway: NetworkConnectivityGateway,
) {
    private val syncEngine = NotificationSyncEngine(cacheStore)
    private val deepLinkGuard = DeepLinkSecurityGuard()

    private val _uiState = MutableStateFlow(
        CloudAppUiState(
            isOnline = networkGateway.isCurrentlyOnline(),
            platformName = authGateway.platformName,
            firebaseConfigured = authGateway.isFirebaseConfigured,
            hardwarePushSupportNote = authGateway.hardwarePushSupportNote,
            backendBaseUrl = backendGateway.baseUrl,
        )
    )
    val uiState: StateFlow<CloudAppUiState> = _uiState.asStateFlow()

    init {
        observePlatformStreams()
        bootstrap()
    }

    private fun observePlatformStreams() {
        scope.launch {
            networkGateway.isOnlineFlow.collect { online ->
                val wasOffline = !_uiState.value.isOnline
                _uiState.update { it.copy(isOnline = online) }
                if (online && wasOffline && _uiState.value.session != null) {
                    syncInbox(showStatus = true)
                }
            }
        }

        scope.launch {
            pushGateway.incomingPushEvents.collect { event ->
                handleIncomingPush(event)
            }
        }

        scope.launch {
            pushGateway.tokenRefreshEvents.collect { newToken ->
                handleTokenRefresh(newToken)
            }
        }
    }

    private fun bootstrap() {
        scope.launch {
            val prefs = cacheStore.loadThemePreferences()
            val savedUrl = cacheStore.loadBackendBaseUrl()
            if (!savedUrl.isNullOrBlank()) {
                backendGateway.baseUrl = savedUrl
            }
            val perm = pushGateway.getPermissionState()
            _uiState.update {
                it.copy(
                    institutionalTheme = prefs.theme,
                    darkModePreference = prefs.darkMode,
                    backendBaseUrl = backendGateway.baseUrl,
                    permissionState = perm,
                )
            }
            val existing = authGateway.getCurrentSession(forceRefreshToken = false)
            if (existing != null) {
                onAuthenticated(existing)
            }
        }
    }

    fun selectTab(tab: AppTab) {
        if (tab == AppTab.ADMIN && _uiState.value.session?.isAdmin != true) {
            _uiState.update {
                it.copy(errorMessage = "Acceso restringido: requiere custom claim de administrador validado en el servidor.")
            }
            return
        }
        _uiState.update { it.copy(activeTab = tab, errorMessage = null) }
        if (tab == AppTab.ADMIN) {
            refreshAdminData()
        } else if (tab == AppTab.TASKS) {
            refreshTasks()
        }
    }

    fun updateBackendBaseUrl(newUrl: String) {
        val clean = newUrl.trim().trimEnd('/')
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            backendGateway.baseUrl = clean
            _uiState.update { it.copy(backendBaseUrl = clean, statusMessage = "URL de backend actualizada: $clean") }
            scope.launch { cacheStore.saveBackendBaseUrl(clean) }
        } else {
            _uiState.update { it.copy(errorMessage = "La URL debe iniciar con http:// o https://") }
        }
    }

    fun setTheme(theme: InstitutionalTheme, darkMode: DarkModePreference) {
        _uiState.update { it.copy(institutionalTheme = theme, darkModePreference = darkMode) }
        scope.launch {
            cacheStore.saveThemePreferences(ThemePreferences(theme, darkMode))
        }
    }

    fun dismissMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null, deepLinkAlert = null) }
    }

    fun dismissForegroundBanner() {
        _uiState.update { it.copy(foregroundBanner = null) }
    }

    fun closeNotificationDetail() {
        _uiState.update { it.copy(selectedNotification = null) }
    }

    // --- Authentication ---

    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Ingresa correo y contraseña válidos.") }
            return
        }
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            authGateway.signIn(email.trim(), password).fold(
                onSuccess = { session -> onAuthenticated(session) },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Error al iniciar sesión.")
                    }
                },
            )
        }
    }

    fun register(email: String, password: String, displayName: String, academicGroup: String) {
        if (email.isBlank() || password.length < 6 || displayName.trim().length < 2) {
            _uiState.update {
                it.copy(errorMessage = "Verifica correo, nombre (mín. 2 caracteres) y contraseña (mín. 6 caracteres).")
            }
            return
        }
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            authGateway.register(email.trim(), password, displayName.trim(), academicGroup.trim()).fold(
                onSuccess = { session ->
                    _uiState.update { it.copy(statusMessage = "Cuenta creada con rol estándar 'user'.") }
                    onAuthenticated(session)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "No se pudo completar el registro.")
                    }
                },
            )
        }
    }

    fun sendPasswordReset(email: String) {
        if (email.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Ingresa el correo electrónico para restaurar contraseña.") }
            return
        }
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            authGateway.sendPasswordReset(email.trim()).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "Se envió enlace de recuperación a ${email.trim()} (revisa bandeja/spam).",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Error al enviar recuperación.")
                    }
                },
            )
        }
    }

    fun forceRefreshRoleAndSession() {
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val refreshed = authGateway.getCurrentSession(forceRefreshToken = true)
            if (refreshed != null) {
                onAuthenticated(refreshed)
                _uiState.update {
                    it.copy(statusMessage = "ID Token refrescado. Rol verificado: ${refreshed.role.name}")
                }
            } else {
                _uiState.update { it.copy(isLoading = false, errorMessage = "No hay sesión activa.") }
            }
        }
    }

    /**
     * Secure Sign-Out:
     * 1. Unregisters device token on backend so previous account stops receiving pushes.
     * 2. Deletes/rotates FCM token locally.
     * 3. Wipes local offline inbox cache for previous UID to prevent account-switch data leaks.
     * 4. Signs out of Firebase Auth.
     */
    fun signOut() {
        val currentSession = _uiState.value.session
        val currentToken = _uiState.value.currentPushToken
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            if (currentSession != null) {
                runCatching {
                    backendGateway.unregisterDevice(
                        idToken = currentSession.idToken,
                        deviceId = pushGateway.stableDeviceId,
                        fcmToken = currentToken,
                    )
                }
                cacheStore.clearUserCache(currentSession.uid)
            }
            runCatching { pushGateway.deleteAndRotatePushToken() }
            authGateway.signOut()

            _uiState.update {
                it.copy(
                    isLoading = false,
                    session = null,
                    profile = null,
                    activeTab = AppTab.INBOX,
                    inbox = emptyList(),
                    tasks = emptyList(),
                    adminUsers = emptyList(),
                    adminHistory = emptyList(),
                    selectedNotification = null,
                    foregroundBanner = null,
                    currentPushToken = null,
                    securityProbes = emptyList(),
                    statusMessage = "Sesión cerrada. Token push desvinculado y caché local limpiada.",
                )
            }
        }
    }

    private suspend fun onAuthenticated(initialSession: AuthSession) {
        var effectiveSession = initialSession
        // Verify role with trusted backend if online
        if (_uiState.value.isOnline) {
            backendGateway.verifyIdentityAndRole(initialSession.idToken).onSuccess { (roleStr, isAdmin) ->
                effectiveSession = initialSession.copy(
                    role = UserRole.fromClaim(roleStr, isAdmin),
                    isAdmin = isAdmin,
                )
            }
        }

        val profileRes = firestoreGateway.getOwnProfile(effectiveSession.uid)
        val profile = profileRes.getOrNull()
        val perm = pushGateway.getPermissionState()

        _uiState.update {
            it.copy(
                isLoading = false,
                session = effectiveSession,
                profile = profile ?: UserProfile(
                    uid = effectiveSession.uid,
                    email = effectiveSession.email,
                    displayName = effectiveSession.email.substringBefore("@"),
                    role = effectiveSession.role.name.lowercase(),
                ),
                permissionState = perm,
                institutionalTheme = profile?.themePreference ?: it.institutionalTheme,
                darkModePreference = profile?.darkModePreference ?: it.darkModePreference,
            )
        }

        // Bind current FCM token exclusively to this UID (unlinks any previous account on this phone!)
        registerCurrentPushTokenForSession(effectiveSession)
        syncInbox(showStatus = false)
        refreshTasks()
        if (effectiveSession.isAdmin) {
            refreshAdminData()
        }
    }

    // --- Push Permissions, Token Lifecycle & Deep-Link Handling ---

    fun requestNotificationPermission() {
        scope.launch {
            val result = pushGateway.requestNotificationPermission()
            _uiState.update {
                it.copy(
                    permissionState = result,
                    statusMessage = when (result) {
                        PermissionState.GRANTED -> "Permiso de notificaciones concedido."
                        PermissionState.DENIED -> "Permiso rechazado. Aún puedes consultar tu historial dentro de la app."
                        PermissionState.PERMANENTLY_DENIED -> "Permiso bloqueado en el sistema. Abre Ajustes si deseas habilitarlo; el historial in-app sigue disponible."
                        PermissionState.CANCELLED -> "Solicitud cancelada. Puedes activarla luego; tu historial sigue accesible."
                        PermissionState.REVOKED -> "Permiso revocado desde el sistema. El historial in-app permanece accesible."
                        PermissionState.UNAVAILABLE -> "Push remoto no disponible en este hardware/entorno. El historial sincronizado sigue funcionando."
                        PermissionState.NOT_REQUESTED -> null
                    },
                )
            }
            val activeSession = _uiState.value.session
            if (result == PermissionState.GRANTED && activeSession != null) {
                registerCurrentPushTokenForSession(activeSession)
            }
        }
    }

    fun openSystemSettingsForPermissions() {
        pushGateway.openSystemNotificationSettings()
    }

    fun rotatePushTokenManually() {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            pushGateway.deleteAndRotatePushToken().onFailure { err ->
                _uiState.update { it.copy(isLoading = false, errorMessage = "No se pudo rotar token: ${err.message}") }
                return@launch
            }
            registerCurrentPushTokenForSession(activeSession)
            _uiState.update { it.copy(isLoading = false, statusMessage = "Token FCM renovado y sincronizado con el servidor.") }
        }
    }

    private suspend fun registerCurrentPushTokenForSession(session: AuthSession) {
        val tokenRes = pushGateway.fetchCurrentPushToken()
        tokenRes.onSuccess { token ->
            _uiState.update { it.copy(currentPushToken = token) }
            if (_uiState.value.isOnline) {
                backendGateway.registerDevice(
                    idToken = session.idToken,
                    deviceId = pushGateway.stableDeviceId,
                    fcmToken = token,
                    platform = authGateway.platformName.lowercase(),
                    appVersion = "1.0.0",
                )
            }
        }
    }

    private suspend fun handleTokenRefresh(newToken: String) {
        _uiState.update { it.copy(currentPushToken = newToken) }
        val activeSession = _uiState.value.session ?: return
        if (_uiState.value.isOnline) {
            backendGateway.registerDevice(
                idToken = activeSession.idToken,
                deviceId = pushGateway.stableDeviceId,
                fcmToken = newToken,
                platform = authGateway.platformName.lowercase(),
                appVersion = "1.0.0",
            )
        }
    }

    fun handleIncomingPush(event: IncomingPushEvent) {
        scope.launch {
            if (!event.openedFromSystemTray) {
                // Foreground reception: show non-intrusive banner and refresh inbox
                _uiState.update { it.copy(foregroundBanner = event) }
                if (_uiState.value.session != null) {
                    syncInbox(showStatus = false)
                }
            } else {
                // Opened from system notification tap: strictly validate ID + session + ownership
                openNotificationByDeepLink(event.notificationId)
            }
        }
    }

    fun openNotificationByDeepLink(rawNotificationId: String) {
        scope.launch {
            val activeSession = _uiState.value.session
            val result = deepLinkGuard.validateNavigation(
                rawNotificationId = rawNotificationId,
                session = activeSession,
                fetchAuthorizedItem = { validId ->
                    val localMatch = _uiState.value.inbox.firstOrNull { it.notificationId == validId }
                    if (!_uiState.value.isOnline && localMatch != null) {
                        Result.success(localMatch)
                    } else if (activeSession != null) {
                        backendGateway.fetchInboxNotification(activeSession.idToken, validId)
                            .recoverCatching { err -> localMatch ?: throw err }
                    } else {
                        Result.failure(IllegalStateException("Sesión requerida"))
                    }
                },
            )
            when (result) {
                is DeepLinkValidationResult.Allowed -> {
                    _uiState.update {
                        it.copy(
                            activeTab = AppTab.INBOX,
                            selectedNotification = result.notification,
                            foregroundBanner = null,
                            deepLinkAlert = null,
                        )
                    }
                }

                is DeepLinkValidationResult.Blocked -> {
                    _uiState.update {
                        it.copy(
                            selectedNotification = null,
                            deepLinkAlert = "Apertura bloqueada: ${result.reason}",
                        )
                    }
                }
            }
        }
    }

    // --- Inbox & Offline Sync ---

    fun syncInbox(showStatus: Boolean = true) {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            val outcome = syncEngine.syncInbox(
                uid = activeSession.uid,
                isOnline = _uiState.value.isOnline,
                remoteFetch = { backendGateway.fetchInbox(activeSession.idToken) },
                remoteMarkRead = { id -> backendGateway.markNotificationRead(activeSession.idToken, id) },
            )
            _uiState.update {
                it.copy(
                    inbox = outcome.items,
                    inboxFromOfflineCache = outcome.fromOfflineCache,
                    lastSyncedEpochMs = outcome.lastSyncedEpochMs,
                    statusMessage = when {
                        !showStatus -> it.statusMessage
                        outcome.fromOfflineCache -> "Sin red: mostrando historial local (${outcome.items.size} avisos)."
                        outcome.pendingReadsFlushed > 0 -> "Sincronizado. Se confirmaron ${outcome.pendingReadsFlushed} lecturas pendientes."
                        else -> "Historial sincronizado (${outcome.items.size} avisos)."
                    },
                )
            }
        }
    }

    fun openNotification(item: NotificationItem) {
        _uiState.update { it.copy(selectedNotification = item) }
    }

    fun markNotificationAsRead(notificationId: String) {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            val updatedList = syncEngine.markReadOfflineCapable(
                uid = activeSession.uid,
                notificationId = notificationId,
                isOnline = _uiState.value.isOnline,
                remoteMarkRead = { id -> backendGateway.markNotificationRead(activeSession.idToken, id) },
            )
            val updatedSelected = updatedList.firstOrNull { it.notificationId == notificationId }
            _uiState.update {
                it.copy(
                    inbox = updatedList,
                    selectedNotification = updatedSelected ?: it.selectedNotification,
                    statusMessage = if (it.isOnline) {
                        "Notificación marcada como LEÍDA (confirmación del usuario, distinta de aceptación FCM)."
                    } else {
                        "Marcada como leída localmente; se sincronizará al reconectar."
                    },
                )
            }
        }
    }

    // --- Profile & Security Verification Lab ---

    fun updateProfile(
        displayName: String,
        phone: String,
        academicGroup: String,
        theme: InstitutionalTheme,
        darkMode: DarkModePreference,
    ) {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            firestoreGateway.updateOwnProfile(
                uid = activeSession.uid,
                displayName = displayName.trim(),
                phone = phone.trim(),
                academicGroup = academicGroup.trim(),
                theme = theme,
                darkMode = darkMode,
            ).fold(
                onSuccess = { updated ->
                    cacheStore.saveThemePreferences(ThemePreferences(theme, darkMode))
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            profile = updated,
                            institutionalTheme = theme,
                            darkModePreference = darkMode,
                            statusMessage = "Perfil actualizado en la nube (solo campos autorizados).",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Error al actualizar perfil.")
                    }
                },
            )
        }
    }

    /**
     * Executes REAL unauthorized attempts against BOTH Firestore rules and the Flask backend:
     * 1) Self privilege escalation (writing role="admin")
     * 2) Cross-profile unauthorized read (another UID)
     */
    fun runSecurityVerificationProbes(otherTargetUid: String) {
        val activeSession = _uiState.value.session ?: return
        val cleanOtherUid = otherTargetUid.trim().ifBlank { "uid_other_account_probe" }
        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val results = listOf(
                firestoreGateway.probeSelfRoleEscalation(activeSession.uid),
                firestoreGateway.probeCrossProfileRead(cleanOtherUid),
                backendGateway.probeBackendRoleEscalation(activeSession.idToken, activeSession.uid),
                backendGateway.probeBackendCrossProfileAccess(activeSession.idToken, cleanOtherUid),
            )
            _uiState.update {
                it.copy(
                    isLoading = false,
                    securityProbes = results,
                    statusMessage = "Pruebas reales de seguridad completadas (${results.count { r -> r.rejectedAsExpected }}/${results.size} rechazos verificados).",
                )
            }
        }
    }

    // --- Admin Notification Panel ---

    fun refreshAdminData() {
        val activeSession = _uiState.value.session ?: return
        if (!activeSession.isAdmin) return
        scope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val usersRes = backendGateway.listAdminUsers(activeSession.idToken)
            val histRes = backendGateway.listAdminDispatchHistory(activeSession.idToken)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    adminUsers = usersRes.getOrDefault(it.adminUsers),
                    adminHistory = histRes.getOrDefault(it.adminHistory),
                    errorMessage = usersRes.exceptionOrNull()?.message ?: histRes.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun regenerateDraftNotificationId() {
        _uiState.update { it.copy(draftNotificationId = generateStableNotificationId()) }
    }

    fun sendAdminNotification(
        targetType: TargetType,
        selectedUids: Set<String>,
        title: String,
        body: String,
        reuseCurrentDraftId: Boolean = false,
    ) {
        val activeSession = _uiState.value.session ?: return
        val notifId = _uiState.value.draftNotificationId
        val validationError = NotificationValidators.validateAdminDraft(
            notificationId = notifId,
            targetType = targetType,
            selectedUids = selectedUids,
            title = title,
            body = body,
        )
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }

        scope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
            backendGateway.sendAdminNotification(
                idToken = activeSession.idToken,
                notificationId = notifId,
                targetType = targetType,
                recipientUids = selectedUids.toList(),
                title = title.trim(),
                body = body.trim(),
            ).fold(
                onSuccess = { summary ->
                    val nextId = if (reuseCurrentDraftId) notifId else generateStableNotificationId()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            lastDispatchSummary = summary,
                            draftNotificationId = nextId,
                            statusMessage = if (summary.deduplicated) {
                                "Idempotencia confirmada: el ID '${summary.notificationId}' ya fue enviado; NO se duplicó."
                            } else {
                                "Envío procesado (ID: ${summary.notificationId}). Aceptados por FCM: ${summary.acceptedByFcmRecipients}/${summary.totalRecipients}."
                            },
                        )
                    }
                    refreshAdminData()
                    syncInbox(showStatus = false)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "Error al enviar notificación.")
                    }
                },
            )
        }
    }

    // --- Evolved Practice 2 Personal Tasks (Isolated per UID) ---

    fun refreshTasks() {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            firestoreGateway.listOwnTasks(activeSession.uid).onSuccess { list ->
                _uiState.update { it.copy(tasks = list) }
            }
        }
    }

    fun createTask(title: String, description: String) {
        val activeSession = _uiState.value.session ?: return
        if (title.trim().isEmpty()) {
            _uiState.update { it.copy(errorMessage = "El título de la tarea es obligatorio.") }
            return
        }
        scope.launch {
            firestoreGateway.createTask(activeSession.uid, title.trim(), description.trim()).fold(
                onSuccess = {
                    refreshTasks()
                    _uiState.update { it.copy(statusMessage = "Tarea guardada en tu espacio aislado (/users/${activeSession.uid.take(6)}.../tasks).") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "No se pudo guardar la tarea.") }
                },
            )
        }
    }

    fun toggleTask(taskId: String, completed: Boolean) {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            firestoreGateway.toggleTask(activeSession.uid, taskId, completed)
            refreshTasks()
        }
    }

    fun deleteTask(taskId: String) {
        val activeSession = _uiState.value.session ?: return
        scope.launch {
            firestoreGateway.deleteTask(activeSession.uid, taskId)
            refreshTasks()
        }
    }
}
