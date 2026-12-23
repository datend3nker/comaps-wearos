package app.comaps.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat

/**
 * Keeps positions coming while the watch screen is off or another app is in front. The navigation itself
 * stays in [Standalone]; this only tells the system that the process is busy with it.
 */
class NavigationKeepAlive : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.navigation), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(app.organicmaps.sdk.R.drawable.ic_turn_straight)
            .setContentTitle(getString(R.string.navigation))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            ServiceCompat.startForeground(this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: RuntimeException) {
            // Not allowed from the background. Navigation then only runs while on screen.
            Log.e("NavigationKeepAlive", "Cannot run in the foreground", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "navigation"

        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, NavigationKeepAlive::class.java))
            } catch (e: IllegalStateException) {
                Log.e("NavigationKeepAlive", "Cannot start", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NavigationKeepAlive::class.java))
        }
    }
}
