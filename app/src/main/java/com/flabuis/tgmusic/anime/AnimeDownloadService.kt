package com.flabuis.tgmusic.anime

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the app alive while episodes download, with a progress notification.
 * The downloading itself is [AnimeDownloads]; this only stays around until the queue is empty.
 */
class AnimeDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching: Job? = null
    private var doneAtStart = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Скачивание аниме")
                .build()
        )
        val list = AnimeDownloads.items.value
        try {
            ServiceCompat.startForeground(
                this, ID, build(list),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (doneAtStart < 0) doneAtStart = list.count { it.state == DlState.DONE }
        if (watching == null) watching = scope.launch {
            var last = 0L
            AnimeDownloads.items.collect { items ->
                if (items.none { it.active }) {
                    finish(items)
                    return@collect
                }
                val now = SystemClock.elapsedRealtime()
                if (now - last < 1_000) return@collect
                last = now
                post(ID, build(items))
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15+: the time for this kind of service is up. Downloads go on while the app lives. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun finish(items: List<AnimeDownload>) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        val got = items.count { it.state == DlState.DONE } - doneAtStart
        if (got > 0) {
            post(
                DONE_ID,
                NotificationCompat.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(if (got == 1) "Серия скачана" else "Скачано серий: $got")
                    .setContentText("Смотри в Аниме → Скачанные, интернет не нужен")
                    .setContentIntent(openApp())
                    .setAutoCancel(true)
                    .build(),
            )
        }
        stopSelf()
    }

    private fun build(items: List<AnimeDownload>): Notification {
        val active = items.filter { it.active }
        val cur = active.firstOrNull { it.state == DlState.LOADING } ?: active.firstOrNull()
        val left = (active.size - 1).coerceAtLeast(0)
        val text = buildString {
            if (cur != null && cur.size > 0) append("${(cur.progress * 100).toInt()}% из ${formatBytes(cur.size)}")
            if (left > 0) {
                if (isNotEmpty()) append(" · ")
                append("ещё $left в очереди")
            }
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(cur?.let { "${it.title} — серия ${it.episode}" } ?: "Скачиваю аниме")
            .setContentText(text.ifEmpty { "Готовлюсь…" })
            .setProgress(100, ((cur?.progress ?: 0f) * 100).toInt(), cur == null || cur.size <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openApp())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun openApp(): PendingIntent? {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun post(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            NotificationManagerCompat.from(this).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val CHANNEL = "anime_downloads"
        private const val ID = 4201
        private const val DONE_ID = 4202
    }
}
