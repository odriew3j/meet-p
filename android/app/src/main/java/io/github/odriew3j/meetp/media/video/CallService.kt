package io.github.odriew3j.meetp.media.video

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.odriew3j.meetp.R
import javax.inject.Inject
import javax.inject.Singleton

/** Starts, retypes and stops [CallService] so it declares only what is in use. */
@Singleton
class CallServiceController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun update(mic: Boolean, camera: Boolean, projection: Boolean) {
        val intent = Intent(context, CallService::class.java)
            .putExtra(CallService.EXTRA_MIC, mic)
            .putExtra(CallService.EXTRA_CAMERA, camera)
            .putExtra(CallService.EXTRA_PROJECTION, projection)
        runCatching {
            if (mic || camera || projection) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.stopService(intent)
            }
        }
    }
}

/** Keeps capture alive while the app is in the background. */
@AndroidEntryPoint
class CallService : Service() {

    @Inject
    lateinit var screenShare: ScreenShareEngine

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        var types = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (intent.getBooleanExtra(EXTRA_MIC, false)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (intent.getBooleanExtra(EXTRA_CAMERA, false)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            intent.getBooleanExtra(EXTRA_PROJECTION, false)
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), types) }
            .onSuccess { screenShare.onForegroundReady() }
            .onFailure {
                screenShare.stop()
                stopSelf()
            }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        screenShare.stop()
        stopSelf()
    }

    private fun notification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.call_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(getString(R.string.call_notification_title))
            .setContentText(getString(R.string.call_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val EXTRA_MIC = "mic"
        const val EXTRA_CAMERA = "camera"
        const val EXTRA_PROJECTION = "projection"
        private const val CHANNEL_ID = "call"
        private const val NOTIFICATION_ID = 1
    }
}
