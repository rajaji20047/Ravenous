package com.ravenous.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File

class TorrentService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val engine: TorrentEngine by lazy { TorrentEngine.get(this) }
    private var idleSince: Long = 0L

    private val update = object : Runnable {
        override fun run() {
            val active = engine.items.filter { it.active }
            if (active.isEmpty() && !engine.migrating) {
                if (idleSince == 0L) {
                    idleSince = SystemClock.elapsedRealtime()
                }
                if (SystemClock.elapsedRealtime() - idleSince > 8_000L) {
                    stopSelf()
                    return
                }
            } else {
                idleSince = 0L
            }
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION, notification())
            handler.postDelayed(this, 1_500L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(
            CHANNEL,
            "Torrent downloads",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        startForeground(NOTIFICATION, notification())
        handler.post(update)
    }

    override fun onDestroy() {
        handler.removeCallbacks(update)
        engine.shutdownIfIdle()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        engine.pauseAll()
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        idleSince = 0L
        val id = intent?.getStringExtra("id") ?: ""
        val value = intent?.getStringExtra("value") ?: ""
        val notify: (String?) -> Unit = { message ->
            if (message != null) {
                handler.post {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
            }
        }
        val action = intent?.action
        if (action in listOf("storage", "magnet", "file", "resume")) {
            engine.migrateDownloads(notify)
        }

        when (action) {
            "network" -> engine.refreshNetworkPolicy()
            "pause_all" -> engine.pauseAll()
            "pause" -> engine.pause(id)
            "stop" -> engine.stop(id)
            "resume" -> engine.resume(id)
            "magnet" -> engine.addMagnet(value, notify)
            "delete" -> engine.delete(id, value == "files")
            "file" -> {
                val file = File(value)
                if (file.parentFile?.canonicalFile == cacheDir.canonicalFile &&
                    file.name.startsWith("torrent-import-")
                ) {
                    val bytesResult = runCatching { file.readBytes() }
                    bytesResult.onSuccess { bytes ->
                        engine.addFile(bytes, notify)
                    }
                    bytesResult.onFailure {
                        notify("Could not read torrent file")
                    }
                    file.delete()
                }
            }
        }
        return START_STICKY
    }

    private fun notification(): Notification {
        val active = engine.items.filter { it.active }
        val text = when {
            engine.migrating -> "Moving torrent files to Downloads"
            active.isNotEmpty() && active.all { it.state == TorrentNetworkPolicy.WAITING } ->
                TorrentNetworkPolicy.WAITING
            active.size == 1 -> "${active[0].name} · ${active[0].percent}%"
            else -> "${active.size} active downloads"
        }

        val openIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION,
            Intent(this, MainActivity::class.java).putExtra("open_torrents", true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseAllIntent = PendingIntent.getService(
            this,
            NOTIFICATION + 1,
            Intent(this, TorrentService::class.java).setAction("pause_all"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.settings_torrents)
            .setContentTitle("Ravenous Torrents")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, "Pause all", pauseAllIntent)
            .build()
    }

    companion object {
        const val CHANNEL = "torrent_transfers"
        const val NOTIFICATION = 4201

        fun command(
            context: Context,
            action: String,
            id: String = "",
            value: String = ""
        ) {
            val needsStorage = action in listOf("storage", "magnet", "file", "resume") ||
                (action == "delete" && value == "files")
            if (needsStorage && !TorrentStorage.hasAccess(context)) {
                if (context is ComponentActivity) {
                    TorrentStorage.requestAccess(context) { granted ->
                        if (granted) {
                            command(context, action, id, value)
                        } else if (action == "file") {
                            val file = File(value)
                            if (file.parentFile?.canonicalFile == context.cacheDir.canonicalFile &&
                                file.name.startsWith("torrent-import-")
                            ) {
                                file.delete()
                            }
                        }
                    }
                    return
                }
                throw IllegalArgumentException("Allow file access from the Torrents screen first.")
            }
            val intent = Intent(context, TorrentService::class.java)
                .setAction(action)
                .putExtra("id", id)
                .putExtra("value", value)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
