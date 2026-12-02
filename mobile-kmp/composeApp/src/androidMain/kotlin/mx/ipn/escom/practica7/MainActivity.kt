package mx.ipn.escom.practica7

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import mx.ipn.escom.practica7.data.KtorCloudBackendGateway
import mx.ipn.escom.practica7.domain.IncomingPushEvent
import mx.ipn.escom.practica7.domain.PermissionState
import mx.ipn.escom.practica7.domain.defaultBackendBaseUrl
import mx.ipn.escom.practica7.platform.AndroidCloudAuthGateway
import mx.ipn.escom.practica7.platform.AndroidCloudFirestoreGateway
import mx.ipn.escom.practica7.platform.AndroidLocalCacheStore
import mx.ipn.escom.practica7.platform.AndroidNetworkConnectivityGateway
import mx.ipn.escom.practica7.platform.AndroidPushEventBus
import mx.ipn.escom.practica7.platform.AndroidPushNotificationGateway
import mx.ipn.escom.practica7.platform.AppFirebaseMessagingService
import mx.ipn.escom.practica7.presentation.CloudAppStateHolder
import mx.ipn.escom.practica7.presentation.Practica7AppRoot

class MainActivity : ComponentActivity() {

    private var pendingPermissionDeferred: CompletableDeferred<PermissionState>? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val state = when {
            granted -> PermissionState.GRANTED
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) -> {
                PermissionState.PERMANENTLY_DENIED
            }
            else -> PermissionState.DENIED
        }
        pendingPermissionDeferred?.complete(state)
        pendingPermissionDeferred = null
    }

    private lateinit var stateHolder: CloudAppStateHolder

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        AppFirebaseMessagingService.ensureNotificationChannel(nm)

        val authGateway = AndroidCloudAuthGateway(applicationContext)
        val firestoreGateway = AndroidCloudFirestoreGateway(applicationContext)
        val pushGateway = AndroidPushNotificationGateway(
            context = applicationContext,
            requestPermissionLauncher = { requestRuntimeNotificationPermission() },
        )
        val backendGateway = KtorCloudBackendGateway(defaultBackendBaseUrl())
        val cacheStore = AndroidLocalCacheStore(applicationContext)
        val networkGateway = AndroidNetworkConnectivityGateway(applicationContext)

        stateHolder = CloudAppStateHolder(
            scope = lifecycleScope,
            authGateway = authGateway,
            firestoreGateway = firestoreGateway,
            pushGateway = pushGateway,
            backendGateway = backendGateway,
            cacheStore = cacheStore,
            networkGateway = networkGateway,
        )

        handleLaunchOrNotificationIntent(intent)

        setContent {
            Practica7AppRoot(stateHolder = stateHolder)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchOrNotificationIntent(intent)
    }

    private fun handleLaunchOrNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val fromExtra = intent.getStringExtra("notificationId")
        val fromUri = intent.data?.lastPathSegment
        val notificationId = fromExtra ?: fromUri ?: return
        AndroidPushEventBus.emitPush(
            IncomingPushEvent(
                notificationId = notificationId,
                title = intent.getStringExtra("title").orEmpty(),
                body = intent.getStringExtra("body").orEmpty(),
                openedFromSystemTray = true,
                receivedAtEpochMs = System.currentTimeMillis(),
            )
        )
    }

    private suspend fun requestRuntimeNotificationPermission(): PermissionState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return PermissionState.GRANTED
        }
        val deferred = CompletableDeferred<PermissionState>()
        pendingPermissionDeferred = deferred
        return try {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            deferred.await()
        } catch (_: Exception) {
            PermissionState.CANCELLED
        }
    }
}
