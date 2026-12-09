package com.dastaan.bench.engine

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dastaan.bench.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps reading pages ahead while the screen is off or the app is closed, with a progress notification.
 * Holds a partial wake lock only while it is working.
 */
class ProductionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watch: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        BookEngine.init(this)
        val bookId = intent?.getStringExtra(EXTRA_BOOK) ?: return START_NOT_STICKY.also { stopSelf() }
        createChannel()
        val title = BookEngine.store.get(bookId)?.title ?: "Book"
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(title, "Getting ready…", 0, 0), type)

        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dastaan:reading").apply { acquire(6 * 60 * 60 * 1000L) }
        }
        BookEngine.startProducing(bookId)

        watch?.cancel()
        watch = scope.launch {
            BookEngine.production.collect { all ->
                val p = all[bookId] ?: return@collect
                val book = BookEngine.store.get(bookId)
                val total = book?.let { it.pageCount - it.startPage + 1 } ?: 0
                val heard = BookEngine.playback.value.takeIf { it.bookId == bookId }?.page ?: book?.lastPage ?: 0
                val ahead = p.ready.count { it > heard }
                val text = if (p.running) "${p.stage} · $ahead pages ahead of you" else (p.error ?: p.stage)
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification(title, text, p.ready.size, total))
                if (!p.running && p.stage != "Starting") stopWork()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopWork() {
        watch?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        BookEngine.stopProducing()
        stopWork()
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Reading ahead", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shows progress while Dastaan prepares pages" }
            )
        }
    }

    private fun notification(title: String, text: String, done: Int, total: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .setColor(0xFF8B5CF6.toInt())
            .apply { if (total > 0) setProgress(total, done, false) }
            .build()
    }

    companion object {
        private const val CHANNEL = "reading"
        private const val NOTIFICATION_ID = 42
        private const val EXTRA_BOOK = "book"

        fun start(context: Context, bookId: String) {
            ContextCompat.startForegroundService(
                context, Intent(context, ProductionService::class.java).putExtra(EXTRA_BOOK, bookId),
            )
        }
    }
}
