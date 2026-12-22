package app.skydive.device.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * Android lets an app listen over other apps only while a visible service like this one runs.
 * It records nothing itself.
 */
class MicrophoneService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val channel =
            NotificationChannel(CHANNEL, getString(R.string.microphone_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification =
            Notification
                .Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(getString(R.string.microphone_title))
                .setContentText(getString(R.string.microphone_text))
                .setOngoing(true)
                .build()
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "task"

        fun control(context: Context): Microphone =
            object : Microphone {
                private val intent = Intent(context, MicrophoneService::class.java)

                override fun open() {
                    val allowed = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    if (allowed == PackageManager.PERMISSION_GRANTED) context.startForegroundService(intent)
                }

                override fun close() {
                    context.stopService(intent)
                }
            }
    }
}
