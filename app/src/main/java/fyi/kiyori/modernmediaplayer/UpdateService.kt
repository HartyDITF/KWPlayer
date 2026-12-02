package fyi.kiyori.modernmediaplayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.util.Locale

/** Downloads the APK in the background and shows the progress in the notification shade. */
class UpdateService : Service() {
    private val notifications by lazy { getSystemService(NOTIFICATION_SERVICE) as NotificationManager }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            UpdateManager.pause()
            if (UpdateManager.handle == null) stopSelf()
            return START_NOT_STICKY
        }
        val release = UpdateManager.state.value.release
        createChannel()
        // startForegroundService() requires startForeground() within seconds, on every path.
        ServiceCompat.startForeground(
            this, PROGRESS_ID, progressNotification(release, null),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        if (UpdateManager.handle != null) return START_NOT_STICKY
        if (release == null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        UpdateManager.update { it.copy(downloading = true, message = "Загрузка…") }
        var lastNotify = 0L
        UpdateManager.handle = AppUpdater.download(
            applicationContext, release,
            onProgress = { progress ->
                UpdateManager.update { it.copy(progress = progress) }
                val now = SystemClock.elapsedRealtime()
                if (now - lastNotify >= 600L) {
                    lastNotify = now
                    notifications.notify(PROGRESS_ID, progressNotification(release, progress))
                }
            },
            onResult = { file, error ->
                UpdateManager.handle = null
                UpdateManager.update {
                    it.copy(
                        downloading = false,
                        apk = file,
                        message = if (file != null) "Обновление загружено. Можно устанавливать." else error ?: "Ошибка загрузки"
                    )
                }
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                notifications.notify(RESULT_ID, resultNotification(release, file, error))
                stopSelf()
            }
        )
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Keep the partial file: the next start resumes it.
        UpdateManager.pause()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, "Обновления приложения", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun openAppIntent(): PendingIntent {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        return PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun progressNotification(release: KwRelease?, progress: AppUpdater.DownloadProgress?) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Обновление KW Player ${release?.versionName.orEmpty()}".trim())
            .setContentText(
                if (progress == null || progress.total <= 0L) "Подготовка…"
                else String.format(
                    Locale.US, "%d%% · %.1f из %.1f МБ",
                    (progress.fraction * 100).toInt(), progress.downloaded / 1_048_576f, progress.total / 1_048_576f
                )
            )
            .setProgress(100, ((progress?.fraction ?: 0f) * 100).toInt(), progress == null || progress.total <= 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(
                0, "Приостановить",
                PendingIntent.getService(
                    this, 1, Intent(this, UpdateService::class.java).setAction(ACTION_PAUSE),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .build()

    private fun resultNotification(release: KwRelease, file: java.io.File?, error: String?) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (file != null) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(
                if (file != null) "Обновление ${release.versionName} готово к установке"
                else "Обновление ${release.versionName} не загружено"
            )
            .setContentText(
                if (file != null) "Нажмите, чтобы установить. Android попросит подтверждение."
                else (error ?: "Ошибка загрузки") + ". Откройте настройки, чтобы продолжить."
            )
            .setAutoCancel(true)
            .setContentIntent(
                if (file != null) PendingIntent.getActivity(
                    this, 2, AppUpdater.installIntent(this, file),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                ) else openAppIntent()
            )
            .build()

    private companion object {
        const val CHANNEL = "kw_updates"
        const val PROGRESS_ID = 4201
        const val RESULT_ID = 4202
        const val ACTION_PAUSE = "fyi.kiyori.modernmediaplayer.UPDATE_PAUSE"
    }
}
