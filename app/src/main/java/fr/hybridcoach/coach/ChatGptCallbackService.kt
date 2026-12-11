package fr.hybridcoach.coach

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.ResultReceiver
import androidx.core.content.IntentCompat
import fr.hybridcoach.MainActivity
import fr.hybridcoach.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal class ChatGptCallbackService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(channel, "Connexion ChatGPT", NotificationManager.IMPORTANCE_LOW),
        )
        val returnToApp = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this, 0, returnToApp, PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Connexion à ChatGPT")
            .setContentText("Revenez dans HybridCoach après l’autorisation.")
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(notificationId, notification)
        }
        intent?.let { IntentCompat.getParcelableExtra(it, readyKey, ResultReceiver::class.java) }
            ?.send(0, null)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf(startId)
    }

    companion object {
        private const val channel = "chatgpt-sign-in"
        private const val readyKey = "chatgpt-ready"
        private const val notificationId = 4100

        suspend fun start(context: Context) {
            val ready = CompletableDeferred<Unit>()
            val receiver = object : ResultReceiver(null) {
                override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                    ready.complete(Unit)
                }
            }
            val intent = Intent(context, ChatGptCallbackService::class.java).putExtra(readyKey, receiver)
            context.startForegroundService(intent)
            checkNotNull(withTimeoutOrNull(5_000L) { ready.await() }) {
                "La connexion à ChatGPT n’a pas pu démarrer."
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ChatGptCallbackService::class.java))
        }
    }
}
