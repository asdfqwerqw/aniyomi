package eu.kanade.tachiyomi.data.api

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class LocalApiForegroundService : Service() {

    private val preferences: LocalApiPreferences by lazy { Injekt.get() }
    private val serverManager: LocalApiServerManager by lazy { Injekt.get() }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            preferences.enabled().set(false)
            serviceScope.launch { serverManager.stop() }
            stopSelf()
            return START_NOT_STICKY
        }

        val port = preferences.parsedPort()
        val notification = buildNotification(port)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(
                this,
                Notifications.ID_LOCAL_API,
                notification,
                serviceType,
            )
        } catch (e: IllegalStateException) {
            logcat(LogPriority.WARN, e) { "Failed to promote LocalApiForegroundService to foreground" }
            stopSelf()
            return START_NOT_STICKY
        }

        serviceScope.launch {
            serverManager.ensureStarted(port)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        val manager = serverManager
        CoroutineScope(Dispatchers.IO).launch { manager.stop() }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(port: Int) = NotificationCompat.Builder(this, Notifications.CHANNEL_LOCAL_API)
        .setContentTitle("Aniyomi Local API (MCP)")
        .setContentText("Listening on port $port")
        .setSmallIcon(R.drawable.ic_tachi_splash)
        .setOngoing(true)
        .setSilent(true)
        .addAction(
            R.drawable.ic_close_24dp,
            "Stop",
            PendingIntent.getService(
                this,
                0,
                Intent(this, LocalApiForegroundService::class.java).apply { action = ACTION_STOP },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val ACTION_STOP = "eu.kanade.tachiyomi.data.api.ACTION_STOP_LOCAL_API"

        fun start(context: Context): Boolean {
            return try {
                val intent = Intent(context, LocalApiForegroundService::class.java)
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: IllegalStateException) {
                logcat(LogPriority.WARN, e) { "Cannot start LocalApiForegroundService from background" }
                false
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocalApiForegroundService::class.java))
        }
    }
}
