package mx.ipn.escom.practica7.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import mx.ipn.escom.practica7.MainActivity
import mx.ipn.escom.practica7.domain.IncomingPushEvent

object AndroidPushEventBus {
    private val _incomingEvents = MutableSharedFlow<IncomingPushEvent>(extraBufferCapacity = 16)
    val incomingEvents: SharedFlow<IncomingPushEvent> = _incomingEvents.asSharedFlow()

    private val _tokenRefreshes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val tokenRefreshes: SharedFlow<String> = _tokenRefreshes.asSharedFlow()

    fun emitPush(event: IncomingPushEvent) {
        _incomingEvents.tryEmit(event)
    }

    fun emitTokenRefresh(token: String) {
        _tokenRefreshes.tryEmit(token)
    }
}

class AppFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        AndroidPushEventBus.emitTokenRefresh(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val notificationId = message.data["notificationId"] ?: return
        val title = message.notification?.title ?: message.data["title"] ?: "Aviso ESCOM"
        val body = message.notification?.body ?: message.data["body"] ?: "Tienes una nueva notificación."

        // Notify active foreground UI
        AndroidPushEventBus.emitPush(
            IncomingPushEvent(
                notificationId = notificationId,
                title = title,
                body = body,
                openedFromSystemTray = false,
                receivedAtEpochMs = System.currentTimeMillis(),
            )
        )

        // Also show system tray notification when permission allows
        showSystemNotification(notificationId, title, body)
    }

    private fun showSystemNotification(notificationId: String, title: String, body: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel(manager)

        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = "ESCOM_NOTIFICATION_OPEN"
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("notificationId", notificationId)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            manager.notify(notificationId.hashCode(), notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "escom_cloud_alerts"

        fun ensureNotificationChannel(manager: NotificationManager) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Alertas ESCOM Cloud",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Notificaciones administrativas verificadas de Práctica 7"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}
