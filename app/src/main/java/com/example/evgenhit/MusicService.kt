
package com.example.evgenhit

import android.app.*
import android.content.*
import android.media.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat

class MusicService : Service() {

    companion object {
        const val ACTION_PLAY = "com.example.evgenhit.PLAY"
        const val ACTION_PAUSE = "com.example.evgenhit.PAUSE"
        const val ACTION_NEXT = "com.example.evgenhit.NEXT"
        const val ACTION_PREV = "com.example.evgenhit.PREV"
        const val ACTION_STOP = "com.example.evgenhit.STOP"

        const val CHANNEL_ID = "zp_ch"
        const val NOTIFICATION_ID = 1
    }

    private var player: MediaPlayer? = null
    private lateinit var session: MediaSessionCompat

    override fun onCreate() {
        super.onCreate()

        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Женькин плеер",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

        session = MediaSessionCompat(this, "ZhenkinSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {

                override fun onPlay() {
                    player?.let {
                        if (!it.isPlaying) it.start()
                        updateState()
                        showNotification()
                    }
                }

                override fun onPause() {
                    player?.let {
                        if (it.isPlaying) it.pause()
                        updateState()
                        showNotification()
                    }
                }

                override fun onStop() {
                    stopMusic()
                }

                override fun onSkipToNext() {
                    sendCommand(ACTION_NEXT)
                }

                override fun onSkipToPrevious() {
                    sendCommand(ACTION_PREV)
                }

                override fun onSeekTo(pos: Long) {
                    player?.let {
                        it.seekTo(pos.coerceIn(0L, it.duration.toLong()).toInt())
                        updateState()
                    }
                }

                override fun onFastForward() {
                    player?.let {
                        it.seekTo((it.currentPosition + 15000).coerceAtMost(it.duration))
                        updateState()
                    }
                }

                override fun onRewind() {
                    player?.let {
                        it.seekTo((it.currentPosition - 15000).coerceAtLeast(0))
                        updateState()
                    }
                }
            })

            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )

            isActive = true
        }
    }

    private fun sendCommand(action: String) {
        sendBroadcast(Intent(action).setPackage(packageName))
    }

    fun playTrack(url: String, title: String, artist: String) {
        stopPlayerOnly()

        player = MediaPlayer().apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)

            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )

            setDataSource(url)

            setOnPreparedListener {
                it.start()
                updateState()
                showNotification(title, artist)
            }

            setOnCompletionListener {
                sendCommand(ACTION_NEXT)
            }

            setOnErrorListener { _, _, _ ->
                sendCommand(ACTION_NEXT)
                true
            }

            prepareAsync()
        }

        currentTitle = title
        currentArtist = artist
    }

    private var currentTitle = ""
    private var currentArtist = ""

    private fun updateState() {
        val p = player ?: return

        val playing = p.isPlaying

        val actions =
            PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_FAST_FORWARD or
            PlaybackStateCompat.ACTION_REWIND

        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING
                    else PlaybackStateCompat.STATE_PAUSED,
                    p.currentPosition.toLong(),
                    if (playing) 1f else 0f
                )
                .build()
        )

        session.setMetadata(
            android.support.v4.media.MediaMetadataCompat.Builder()
                .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE, currentTitle)
                .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST, currentArtist)
                .putLong(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION, p.duration.toLong())
                .build()
        )
    }

    private fun showNotification(
        title: String = currentTitle,
        artist: String = currentArtist
    ) {
        val playIntent = PendingIntent.getBroadcast(
            this, 10,
            Intent(if (player?.isPlaying == true) ACTION_PAUSE else ACTION_PLAY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = PendingIntent.getBroadcast(
            this, 11, Intent(ACTION_PREV).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextIntent = PendingIntent.getBroadcast(
            this, 12, Intent(ACTION_NEXT).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getBroadcast(
            this, 13, Intent(ACTION_STOP).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ruby_headphones)
            .setContentTitle(title)
            .setContentText(artist)
            .setOngoing(player?.isPlaying == true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Назад", prevIntent)
            .addAction(
                if (player?.isPlaying == true) android.R.drawable.ic_media_pause
                else android.R.drawable.ic_media_play,
                if (player?.isPlaying == true) "Пауза" else "Играть",
                playIntent
            )
            .addAction(android.R.drawable.ic_media_next, "Вперёд", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Стоп", stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopPlayerOnly() {
        try {
            player?.stop()
            player?.release()
        } catch (_: Exception) {
        }
        player = null
    }

    private fun stopMusic() {
        stopPlayerOnly()
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_STOPPED, 0, 0f)
                .build()
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> session.controller.transportControls.play()
            ACTION_PAUSE -> session.controller.transportControls.pause()
            ACTION_NEXT -> sendCommand(ACTION_NEXT)
            ACTION_PREV -> sendCommand(ACTION_PREV)
            ACTION_STOP -> stopMusic()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopPlayerOnly()
        session.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
