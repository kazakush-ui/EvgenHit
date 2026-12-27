package com.example.evgenhit

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle

class MusicService : Service() {

    companion object {
        const val ACTION_PLAY_PAUSE = "com.example.evgenhit.PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.evgenhit.NEXT"
        const val ACTION_PREV = "com.example.evgenhit.PREV"
        const val ACTION_STOP = "com.example.evgenhit.STOP"
        const val ACTION_STATE_CHANGED = "com.example.evgenhit.STATE_CHANGED"

        const val CHANNEL_ID = "zp_ch"
        const val NOTIFICATION_ID = 1

        var playlist: List<Track> = emptyList()
        var currentIndex: Int = -1
        var isPlayingNow: Boolean = false
    }

    inner class LocalBinder : Binder() {
        fun getService(): MusicService = this@MusicService
    }

    private val binder = LocalBinder()
    private var player: MediaPlayer? = null
    private lateinit var session: MediaSessionCompat
    private val handler = Handler(Looper.getMainLooper())

    private val progressUpdater = object : Runnable {
        override fun run() {
            if (player != null && isPlayingNow) {
                updatePlaybackState()
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()

        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Женькин плеер",
                NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(ch)
        }

        session = MediaSessionCompat(this, "ZhenkinSession").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )

            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (player == null) {
                        if (playlist.isNotEmpty()) playIndex(if (currentIndex >= 0) currentIndex else 0)
                    } else if (player?.isPlaying == false) {
                        player?.start()
                        isPlayingNow = true
                        updatePlaybackState()
                        showNotification()
                        notifyUi()
                    }
                }

                override fun onPause() {
                    if (player?.isPlaying == true) {
                        player?.pause()
                        isPlayingNow = false
                        updatePlaybackState()
                        showNotification()
                        notifyUi()
                    }
                }

                override fun onStop() {
                    stopPlayback()
                }

                override fun onSkipToNext() {
                    playNext()
                }

                override fun onSkipToPrevious() {
                    playPrev()
                }

                override fun onSeekTo(pos: Long) {
                    try {
                        player?.let {
                            it.seekTo(pos.coerceIn(0L, it.duration.toLong()).toInt())
                            updatePlaybackState()
                        }
                    } catch (_: Exception) {}
                }

                override fun onFastForward() {
                    try {
                        player?.let {
                            it.seekTo((it.currentPosition + 15000).coerceAtMost(it.duration))
                            updatePlaybackState()
                        }
                    } catch (_: Exception) {}
                }

                override fun onRewind() {
                    try {
                        player?.let {
                            it.seekTo((it.currentPosition - 15000).coerceAtLeast(0))
                            updatePlaybackState()
                        }
                    } catch (_: Exception) {}
                }
            })

            isActive = true
        }

        handler.post(progressUpdater)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT -> playNext()
            ACTION_PREV -> playPrev()
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    fun playIndex(index: Int) {
        if (index !in playlist.indices) return
        currentIndex = index
        val track = playlist[index]

        stopPlayerOnly()

        player = MediaPlayer().apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setDataSource(track.url)
            setOnPreparedListener {
                it.start()
                isPlayingNow = true
                updateMetadata(track, it.duration.toLong())
                updatePlaybackState()
                showNotification()
                notifyUi()
            }
            setOnCompletionListener {
                playNext()
            }
            setOnErrorListener { _, _, _ ->
                playNext()
                true
            }
            prepareAsync()
        }
        notifyUi()
    }

    fun togglePlayPause() {
        val p = player
        if (p == null) {
            if (playlist.isNotEmpty()) playIndex(if (currentIndex >= 0) currentIndex else 0)
            return
        }
        if (p.isPlaying) {
            p.pause()
            isPlayingNow = false
        } else {
            p.start()
            isPlayingNow = true
        }
        updatePlaybackState()
        showNotification()
        notifyUi()
    }

    fun playNext() {
        if (playlist.isNotEmpty()) {
            playIndex(if (currentIndex + 1 < playlist.size) currentIndex + 1 else 0)
        }
    }

    fun playPrev() {
        if (playlist.isNotEmpty()) {
            playIndex(if (currentIndex - 1 >= 0) currentIndex - 1 else playlist.size - 1)
        }
    }

    fun stopPlayback() {
        stopPlayerOnly()
        currentIndex = -1
        isPlayingNow = false
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_STOPPED, 0L, 0f)
                .build()
        )
        notifyUi()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateMetadata(track: Track, durationMs: Long) {
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs)
                .build()
        )
    }

    private fun updatePlaybackState() {
        val p = player ?: return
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
                    if (isPlayingNow) PlaybackStateCompat.STATE_PLAYING
                    else PlaybackStateCompat.STATE_PAUSED,
                    p.currentPosition.toLong(),
                    if (isPlayingNow) 1f else 0f
                )
                .build()
        )
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, MusicService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showNotification() {
        val track = playlist.getOrNull(currentIndex) ?: return

        val piOpen = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playIcon = if (isPlayingNow) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ruby_headphones)
            .setContentTitle(track.title)
            .setContentText(track.artist)
            .setContentIntent(piOpen)
            .setOngoing(isPlayingNow)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(android.R.drawable.ic_media_previous, "Назад", servicePendingIntent(ACTION_PREV, 1))
