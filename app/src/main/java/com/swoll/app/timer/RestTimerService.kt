package com.swoll.app.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.IBinder
import android.os.VibrationEffect
import android.os.VibratorManager
import com.swoll.app.MainActivity
import com.swoll.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the rest countdown alive on the lock screen. The notification uses a counting-down
 * chronometer, so it only needs reposting when the end time changes.
 */
class RestTimerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var alarm: Job? = null
    private lateinit var nm: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_COUNTDOWN, "Rest timer", NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Rest finished", NotificationManager.IMPORTANCE_HIGH).apply {
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build(),
            )
            enableVibration(true)
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = RestTimer.state.value
        if (state == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, countdown(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        scope.coroutineContext[Job]?.children?.forEach { it.cancel() }
        scope.launch {
            RestTimer.state.collect { s ->
                when {
                    s == null -> {
                        alarm?.cancel()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    !s.finished -> {
                        nm.notify(NOTIFICATION_ID, countdown(s))
                        alarm?.cancel()
                        alarm = launch {
                            delay((s.endsAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
                            finish(s)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun finish(s: RestTimerState) {
        RestTimer.markFinished()
        vibrate()
        nm.notify(NOTIFICATION_ID, done(s))
        // Leave the "rest over" alert up briefly, then clear it.
        delay(30_000)
        if (RestTimer.state.value?.finished == true) RestTimer.stop()
    }

    private fun vibrate() {
        val vm = getSystemService(VibratorManager::class.java) ?: return
        vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300, 150, 500), -1))
    }

    private fun countdown(s: RestTimerState): Notification =
        Notification.Builder(this, CH_COUNTDOWN)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Rest")
            .setContentText(s.label)
            .setWhen(s.endsAtMillis)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp())
            .addAction(action("-15s", RestTimerReceiver.ACTION_MINUS, 1))
            .addAction(action("+15s", RestTimerReceiver.ACTION_PLUS, 2))
            .addAction(action("Skip", RestTimerReceiver.ACTION_SKIP, 3))
            .build()

    private fun done(s: RestTimerState): Notification =
        Notification.Builder(this, CH_DONE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Rest over")
            .setContentText("Next set: ${s.label}")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(title: String, action: String, code: Int): Notification.Action = Notification.Action.Builder(
        null, title,
        PendingIntent.getBroadcast(this, code, Intent(this, RestTimerReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE),
    ).build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CH_COUNTDOWN = "rest_countdown"
        const val CH_DONE = "rest_done"
        const val NOTIFICATION_ID = 41
    }
}
