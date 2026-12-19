package com.ravenous.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder

class BackgroundPlaybackService : Service() {
    private lateinit var mediaSession: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSession(this, "RavenousMediaSession").apply {
            isActive = true
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    geckoMediaSession?.play()
                    mediaSession.setPlaybackState(
                        PlaybackState.Builder()
                            .setActions(PLAYBACK_ACTIONS)
                            .setState(PlaybackState.STATE_PLAYING, mediaPositionMs, 1f)
                            .build()
                    )
                }

                override fun onPause() {
                    geckoMediaSession?.pause()
                    mediaSession.setPlaybackState(
                        PlaybackState.Builder()
                            .setActions(PLAYBACK_ACTIONS)
                            .setState(PlaybackState.STATE_PAUSED, mediaPositionMs, 0f)
                            .build()
                    )
                }
            })
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PLAYBACK_ACTIONS)
                    .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build()
            )
        }

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Media playback",
            NotificationManager.IMPORTANCE_LOW
        )
        val notificationManager = getSystemService(NotificationManager::class.java)

        val appIcon = packageManager.getApplicationIcon(packageName)
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        appIcon.setBounds(0, 0, canvas.width, canvas.height)
        appIcon.draw(canvas)

        mediaSession.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, mediaTitle)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, mediaArtist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, mediaDurationMs)
                .build()
        )
        notificationManager.createNotificationChannel(channel)

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(mediaTitle)
            .setContentText(mediaArtist.ifBlank { "Ravenous" })
            .setSmallIcon(R.drawable.ic_notification_raven)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setStyle(Notification.MediaStyle().setMediaSession(mediaSession.sessionToken))
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.getStringExtra(EXTRA_PLAYBACK_STATE)) {
            STATE_PLAYING -> {
                mediaSession.setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(PLAYBACK_ACTIONS)
                        .setState(PlaybackState.STATE_PLAYING, mediaPositionMs, mediaPlaybackRate)
                        .build()
                )
            }
            STATE_PAUSED -> {
                mediaSession.setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(PLAYBACK_ACTIONS)
                        .setState(PlaybackState.STATE_PAUSED, mediaPositionMs, 0f)
                        .build()
                )
            }
        }
        return START_STICKY
    }

    companion object {
        const val CHANNEL_ID = "background_playback"
        const val EXTRA_PLAYBACK_STATE = "playback_state"
        const val NOTIFICATION_ID = 1001
        const val STATE_PAUSED = "paused"
        const val STATE_PLAYING = "playing"

        private const val PLAYBACK_ACTIONS =
            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE

        var geckoMediaSession: org.mozilla.geckoview.MediaSession? = null
        var mediaTitle: String = "Ravenous"
        var mediaArtist: String = ""
        var mediaDurationMs: Long = 0L
        var mediaPositionMs: Long = 0L
        var mediaPlaybackRate: Float = 1f
    }
}
