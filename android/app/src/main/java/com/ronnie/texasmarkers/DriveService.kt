package com.ronnie.texasmarkers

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Phone-only drive mode, for cars without Android Auto on the phone.
 * Runs as a foreground service with an ongoing notification while you drive, reading
 * markers through whatever the phone's audio is connected to (the car's Bluetooth).
 * Started and stopped by [CarBluetoothReceiver], or by hand from the phone screen.
 */
class DriveService : Service() {
    private var lastTitle: String? = "none"
    private var lastUiUpdate = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_SKIP -> { tracker?.stopReading(); return START_NOT_STICKY }
        }
        if (tracker != null) return START_NOT_STICKY

        ensureChannel(this)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            // Android refused to start location tracking from the background (usually because
            // location isn't set to "Allow all the time"). Offer a one-tap start instead.
            Log.w(TAG, "Couldn't start drive mode in the background", e)
            postTapToStart(this)
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        tracker = MarkerTracker(this) { important ->
            updateNotification()
            // The phone screen redraws when speech starts or stops, and every few seconds as distances change.
            val now = System.currentTimeMillis()
            if (important || now - lastUiUpdate > 3_000) {
                lastUiUpdate = now
                onChange?.invoke()
            }
        }.also { it.start() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tracker?.stop()
        tracker = null
        running = false
        onChange?.invoke()
        super.onDestroy()
    }

    private fun updateNotification() {
        val title = tracker?.speakingTitle
        if (title == lastTitle) return // only redraw when what's being read changes
        lastTitle = title
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun notification(): Notification {
        val speaking = tracker?.speakingTitle
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_marker)
            .setContentTitle(if (speaking != null) "Reading: $speaking" else "Texas Markers is on")
            .setContentText(
                when {
                    speaking == null -> tracker?.county?.let { "In ${it.name}. Listening for markers." } ?: "Listening for historical markers as you drive"
                    tracker?.speakingLabel == "County line" -> "Crossed a county line"
                    else -> "${tracker?.speakingLabel ?: "Historical marker"} ahead"
                },
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(activityIntent(this))
            .addAction(0, "Turn off", serviceIntent(this, ACTION_STOP))
        if (speaking != null) builder.addAction(0, "Skip", serviceIntent(this, ACTION_SKIP))
        return builder.build()
    }

    companion object {
        private const val TAG = "DriveService"
        private const val CHANNEL_ID = "drive_mode"
        private const val NOTIFICATION_ID = 1
        private const val TAP_TO_START_ID = 2
        private const val ACTION_STOP = "com.ronnie.texasmarkers.STOP"
        private const val ACTION_SKIP = "com.ronnie.texasmarkers.SKIP"
        const val ACTION_START_FROM_NOTIFICATION = "com.ronnie.texasmarkers.START"

        @Volatile var running = false
            private set

        /** The tracker while drive mode is on, so the phone screen can show what's nearby. */
        @Volatile var tracker: MarkerTracker? = null
            private set

        /** Set by the phone screen while it's showing; called on the main thread. */
        var onChange: (() -> Unit)? = null

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DriveService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, DriveService::class.java))
            context.getSystemService(NotificationManager::class.java).cancel(TAP_TO_START_ID)
        }

        private fun ensureChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, "Drive mode", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Shows while Texas Markers is listening for markers"
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        private fun postTapToStart(context: Context) {
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_marker)
                .setContentTitle("Tap to start Texas Markers")
                .setContentText("Connected to your car. Tap to start reading markers.")
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, 1,
                        Intent(context, MainActivity::class.java).setAction(ACTION_START_FROM_NOTIFICATION),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
                .build()
            context.getSystemService(NotificationManager::class.java).notify(TAP_TO_START_ID, n)
        }

        private fun activityIntent(context: Context) = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )

        private fun serviceIntent(context: Context, action: String) = PendingIntent.getService(
            context, action.hashCode(), Intent(context, DriveService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
