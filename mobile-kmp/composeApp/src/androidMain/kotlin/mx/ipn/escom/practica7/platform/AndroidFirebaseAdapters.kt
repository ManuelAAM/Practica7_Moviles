package mx.ipn.escom.practica7.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private fun isoUtcNow(): String {
    val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("UTC")
    return sdf.format(Date())
}

private fun isFirebaseInitialized(context: Context): Boolean {
    return try {
        FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
    } catch (_: Exception) {
        false
    }
}

class AndroidCloudAuthGateway(
    private val context: Context,
) : CloudAuthGateway {

    override val platformName: String = "Android"
    override val isFirebaseConfigured: Boolean
        get() = isFirebaseInitialized(context)
    override val hardwarePushSupportNote: String =
        "Android API ${Build.VERSION.SDK_INT} · FCM vía Google Play Services (en Doze o app detenida la entrega puede diferirse)."

    private fun requireAuth(): FirebaseAuth {
        if (!isFirebaseConfigured) {
            throw IllegalStateException("Firebase no está configurado. Agrega composeApp/google-services.json y recompila.")
        }
        return FirebaseAuth.getInstance()
    }

    override suspend fun getCurrentSession(forceRefreshToken: Boolean): AuthSession? {
        if (!isFirebaseConfigured) return null
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        val tokenResult = runCatching { user.getIdToken(forceRefreshToken).await() }.getOrNull() ?: return null
        val token = tokenResult.token ?: return null
        val roleClaim = tokenResult.claims["role"] as? String
        val isAdminClaim = tokenResult.claims["admin"] as? Boolean ?: false
        val role = UserRole.fromClaim(roleClaim, isAdminClaim)
        return AuthSession(
            uid = user.uid,
            email = user.email.orEmpty(),
            idToken = token,
            role = role,
            isAdmin = role == UserRole.ADMIN,
        )
    }

    override suspend fun signIn(email: String, password: String): Result<AuthSession> = runCatching {
        val auth = requireAuth()
        try {
            auth.signInWithEmailAndPassword(email, password).await()
        } catch (e: FirebaseAuthInvalidUserException) {
            throw IllegalStateException("Cuenta no encontrada o deshabilitada.")
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            throw IllegalStateException("Credenciales incorrectas. Verifica correo y contraseña.")
        }
        getCurrentSession(forceRefreshToken = true)
            ?: throw IllegalStateException("No se pudo obtener el ID Token validado.")
    }

    override suspend fun register(
        email: String,
        password: String,
        displayName: String,
        academicGroup: String,
    ): Result<AuthSession> = runCatching {
        val auth = requireAuth()
        val authResult = try {
            auth.createUserWithEmailAndPassword(email, password).await()
        } catch (e: FirebaseAuthUserCollisionException) {
            throw IllegalStateException("El correo ya está registrado. Inicia sesión o restaura tu contraseña.")
        }
        val user = authResult.user ?: throw IllegalStateException("Registro incompleto en Firebase Auth.")
        val now = isoUtcNow()
        val initialProfile = mapOf(
            "uid" to user.uid,
            "email" to (user.email ?: email),
            "displayName" to displayName,
            "phone" to "",
            "academicGroup" to academicGroup.ifBlank { "7CV4" },
            "role" to "user",
            "status" to "active",
            "themePreference" to InstitutionalTheme.IPN_GUINDA.name,
            "darkModePreference" to DarkModePreference.SYSTEM.name,
            "createdAt" to now,
            "updatedAt" to now,
        )
        FirebaseFirestore.getInstance()
            .collection("users")
            .document(user.uid)
            .set(initialProfile)
            .await()

        getCurrentSession(forceRefreshToken = true)
            ?: throw IllegalStateException("No se pudo obtener la sesión tras el registro.")
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> = runCatching {
        requireAuth().sendPasswordResetEmail(email).await()
    }

    override suspend fun signOut(): Result<Unit> = runCatching {
        if (isFirebaseConfigured) {
            FirebaseAuth.getInstance().signOut()
        }
    }
}

class AndroidCloudFirestoreGateway(
    private val context: Context,
) : CloudFirestoreGateway {

    private fun requireDb(): FirebaseFirestore {
        if (!isFirebaseInitialized(context)) {
            throw IllegalStateException("Firestore no inicializado (falta google-services.json).")
        }
        return FirebaseFirestore.getInstance()
    }

    override suspend fun getOwnProfile(uid: String): Result<UserProfile> = runCatching {
        val snap = requireDb().collection("users").document(uid).get().await()
        if (!snap.exists()) {
            throw IllegalStateException("Perfil aún no creado en Firestore.")
        }
        UserProfile(
            uid = snap.getString("uid") ?: uid,
            email = snap.getString("email").orEmpty(),
            displayName = snap.getString("displayName").orEmpty(),
            phone = snap.getString("phone").orEmpty(),
            academicGroup = snap.getString("academicGroup") ?: "7CV4",
            role = snap.getString("role") ?: "user",
            status = snap.getString("status") ?: "active",
            themePreference = runCatching {
                InstitutionalTheme.valueOf(snap.getString("themePreference") ?: "IPN_GUINDA")
            }.getOrDefault(InstitutionalTheme.IPN_GUINDA),
            darkModePreference = runCatching {
                DarkModePreference.valueOf(snap.getString("darkModePreference") ?: "SYSTEM")
            }.getOrDefault(DarkModePreference.SYSTEM),
            updatedAt = snap.getString("updatedAt").orEmpty(),
        )
    }

    override suspend fun updateOwnProfile(
        uid: String,
        displayName: String,
        phone: String,
        academicGroup: String,
        theme: InstitutionalTheme,
        darkMode: DarkModePreference,
    ): Result<UserProfile> = runCatching {
        val updates = mapOf(
            "displayName" to displayName,
            "phone" to phone,
            "academicGroup" to academicGroup,
            "themePreference" to theme.name,
            "darkModePreference" to darkMode.name,
            "updatedAt" to isoUtcNow(),
        )
        requireDb().collection("users").document(uid).update(updates).await()
        getOwnProfile(uid).getOrThrow()
    }

    override suspend fun probeSelfRoleEscalation(uid: String): SecurityProbeResult {
        return try {
            requireDb().collection("users").document(uid)
                .update(mapOf("role" to "admin"))
                .await()
            SecurityProbeResult(
                probeTitle = "Autoasignación de rol admin (Firestore)",
                rejectedAsExpected = false,
                layer = "Firestore Security Rules",
                detail = "PELIGRO: La escritura de role='admin' fue permitida. Revisa firestore.rules.",
            )
        } catch (e: Exception) {
            SecurityProbeResult(
                probeTitle = "Autoasignación de rol admin (Firestore)",
                rejectedAsExpected = true,
                layer = "Firestore Security Rules",
                detail = "Rechazado correctamente por reglas: ${e.message}",
            )
        }
    }

    override suspend fun probeCrossProfileRead(targetOtherUid: String): SecurityProbeResult {
        return try {
            val doc = requireDb().collection("users").document(targetOtherUid).get().await()
            SecurityProbeResult(
                probeTitle = "Acceso a perfil ajeno '$targetOtherUid' (Firestore)",
                rejectedAsExpected = false,
                layer = "Firestore Security Rules",
                detail = "Lectura permitida (si eres admin es esperado; si eres usuario normal revisa reglas). Exists=${doc.exists()}",
            )
        } catch (e: Exception) {
            SecurityProbeResult(
                probeTitle = "Acceso a perfil ajeno '$targetOtherUid' (Firestore)",
                rejectedAsExpected = true,
                layer = "Firestore Security Rules",
                detail = "Rechazado correctamente por reglas: ${e.message}",
            )
        }
    }

    override suspend fun listOwnTasks(uid: String): Result<List<CloudTask>> = runCatching {
        val snap = requireDb().collection("users").document(uid).collection("tasks").get().await()
        snap.documents.map { doc ->
            CloudTask(
                id = doc.id,
                title = doc.getString("title").orEmpty(),
                description = doc.getString("description").orEmpty(),
                completed = doc.getBoolean("completed") ?: false,
                updatedAt = doc.getString("updatedAt").orEmpty(),
            )
        }.sortedByDescending { it.updatedAt }
    }

    override suspend fun createTask(uid: String, title: String, description: String): Result<CloudTask> = runCatching {
        val id = "task_${UUID.randomUUID().toString().take(12)}"
        val now = isoUtcNow()
        val data = mapOf(
            "id" to id,
            "title" to title,
            "description" to description,
            "completed" to false,
            "updatedAt" to now,
        )
        requireDb().collection("users").document(uid).collection("tasks").document(id).set(data).await()
        CloudTask(id = id, title = title, description = description, completed = false, updatedAt = now)
    }

    override suspend fun toggleTask(uid: String, taskId: String, completed: Boolean): Result<Unit> = runCatching {
        requireDb().collection("users").document(uid).collection("tasks").document(taskId)
            .update(mapOf("completed" to completed, "updatedAt" to isoUtcNow()))
            .await()
    }

    override suspend fun deleteTask(uid: String, taskId: String): Result<Unit> = runCatching {
        requireDb().collection("users").document(uid).collection("tasks").document(taskId).delete().await()
    }
}

class AndroidPushNotificationGateway(
    private val context: Context,
    private val requestPermissionLauncher: suspend () -> PermissionState,
) : PushNotificationGateway {

    private val prefs = context.getSharedPreferences("practica7_device_prefs", Context.MODE_PRIVATE)

    override val stableDeviceId: String by lazy {
        prefs.getString("stable_device_id", null) ?: run {
            val generated = "android_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            prefs.edit().putString("stable_device_id", generated).apply()
            generated
        }
    }

    override val incomingPushEvents: Flow<IncomingPushEvent> = AndroidPushEventBus.incomingEvents
    override val tokenRefreshEvents: Flow<String> = AndroidPushEventBus.tokenRefreshes

    override suspend fun getPermissionState(): PermissionState {
        if (!isFirebaseInitialized(context)) return PermissionState.UNAVAILABLE
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return PermissionState.GRANTED
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

        val wasPreviouslyGranted = prefs.getBoolean("notif_perm_was_granted", false)
        return when {
            granted -> {
                prefs.edit().putBoolean("notif_perm_was_granted", true).apply()
                PermissionState.GRANTED
            }
            wasPreviouslyGranted -> PermissionState.REVOKED
            prefs.getBoolean("notif_perm_requested", false) -> PermissionState.DENIED
            else -> PermissionState.NOT_REQUESTED
        }
    }

    override suspend fun requestNotificationPermission(): PermissionState {
        if (!isFirebaseInitialized(context)) return PermissionState.UNAVAILABLE
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return PermissionState.GRANTED
        }
        prefs.edit().putBoolean("notif_perm_requested", true).apply()
        val result = requestPermissionLauncher()
        if (result == PermissionState.GRANTED) {
            prefs.edit().putBoolean("notif_perm_was_granted", true).apply()
        }
        return result
    }

    override fun openSystemNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    override suspend fun fetchCurrentPushToken(): Result<String> = runCatching {
        if (!isFirebaseInitialized(context)) {
            throw IllegalStateException("Firebase Messaging no configurado.")
        }
        FirebaseMessaging.getInstance().token.await()
    }

    override suspend fun deleteAndRotatePushToken(): Result<Unit> = runCatching {
        if (isFirebaseInitialized(context)) {
            FirebaseMessaging.getInstance().deleteToken().await()
        }
    }
}

class AndroidLocalCacheStore(
    context: Context,
) : LocalCacheStore {

    private val prefs = context.getSharedPreferences("practica7_offline_cache", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun saveInboxCache(uid: String, items: List<NotificationItem>, syncedAtEpochMs: Long) {
        prefs.edit()
            .putString("inbox_$uid", json.encodeToString(items))
            .putLong("inbox_ts_$uid", syncedAtEpochMs)
            .apply()
    }

    override suspend fun loadInboxCache(uid: String): Pair<List<NotificationItem>, Long?> {
        val raw = prefs.getString("inbox_$uid", null) ?: return emptyList<NotificationItem>() to null
        val ts = prefs.getLong("inbox_ts_$uid", -1L).takeIf { it > 0L }
        val items = runCatching { json.decodeFromString<List<NotificationItem>>(raw) }.getOrDefault(emptyList())
        return items to ts
    }

    override suspend fun clearUserCache(uid: String) {
        prefs.edit()
            .remove("inbox_$uid")
            .remove("inbox_ts_$uid")
            .remove("pending_reads_$uid")
            .apply()
    }

    override suspend fun clearAllUserCaches() {
        val editor = prefs.edit()
        prefs.all.keys
            .filter { it.startsWith("inbox_") || it.startsWith("pending_reads_") }
            .forEach { editor.remove(it) }
        editor.apply()
    }

    override suspend fun savePendingReadIds(uid: String, ids: Set<String>) {
        prefs.edit().putStringSet("pending_reads_$uid", ids).apply()
    }

    override suspend fun loadPendingReadIds(uid: String): Set<String> =
        prefs.getStringSet("pending_reads_$uid", emptySet()).orEmpty().toSet()

    override suspend fun saveThemePreferences(prefsData: ThemePreferences) {
        prefs.edit().putString("theme_prefs", json.encodeToString(prefsData)).apply()
    }

    override suspend fun loadThemePreferences(): ThemePreferences {
        val raw = prefs.getString("theme_prefs", null) ?: return ThemePreferences()
        return runCatching { json.decodeFromString<ThemePreferences>(raw) }.getOrDefault(ThemePreferences())
    }

    override suspend fun saveBackendBaseUrl(url: String) {
        prefs.edit().putString("backend_base_url", url).apply()
    }

    override suspend fun loadBackendBaseUrl(): String? = prefs.getString("backend_base_url", null)
}

class AndroidNetworkConnectivityGateway(
    private val context: Context,
) : NetworkConnectivityGateway {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override fun isCurrentlyOnline(): Boolean {
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override val isOnlineFlow: Flow<Boolean> = callbackFlow {
        trySend(isCurrentlyOnline())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(isCurrentlyOnline())
            }
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, callback) }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()
}
