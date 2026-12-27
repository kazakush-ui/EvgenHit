package com.example.evgenhit

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.*
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle

class MusicService : Service() {

    companion object {
        const val ACT_PLAY = "com.example.evgenhit.PLAY_PAUSE"
        const val ACT_NEXT = "com.example.evgenhit.NEXT"
        const val ACT_PREV = "com.example.evgenhit.PREV"
        const val ACT_STOP = "com.example.evgenhit.STOP"
        const val ACT_UPD = "com.example.evgenhit.UPD"
        const val CH_ID = "zp_ch"
        const val NOTIF_ID = 1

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

    private val updater = object : Runnable {
        override fun run() {
            if (player != null && isPlayingNow) updateState()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH_ID, "Женькин плеер", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
        session = MediaSessionCompat(this, "ZhenkinSession").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (player == null && playlist.isNotEmpty()) playIndex(if (currentIndex >= 0) currentIndex else 0)
                    else if (player?.isPlaying == false) togglePlayPause()
                }
                override fun onPause() { if (player?.isPlaying == true) togglePlayPause() }
                override fun onStop() { stopPlayback() }
                override fun onSkipToNext() { playNext() }
                override fun onSkipToPrevious() { playPrev() }
                override fun onSeekTo(pos: Long) {
                    try {
                        player?.let {
                            it.seekTo(pos.coerceIn(0L, it.duration.toLong()).toInt())
                            updateState()
                        }
                    } catch (_: Exception) {}
                }
            })
            isActive = true
        }
        handler.post(updater)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_PLAY -> togglePlayPause()
            ACT_NEXT -> playNext()
            ACT_PREV -> playPrev()
            ACT_STOP -> stopPlayback()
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
                session.setMetadata(
                    MediaMetadataCompat.Builder()
                        .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                        .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                        .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, it.duration.toLong())
                        .build()
                )
                updateState()
                showNotif()
                notifyUi()
            }
            setOnCompletionListener { playNext() }
            setOnErrorListener { _, _, _ -> playNext(); true }
            prepareAsync()
        }
        notifyUi()
    }

    fun togglePlayPause() {
        val p = player ?: run {
            if (playlist.isNotEmpty()) playIndex(if (currentIndex >= 0) currentIndex else 0)
            return
        }
        if (p.isPlaying) { p.pause(); isPlayingNow = false }
        else { p.start(); isPlayingNow = true }
        updateState()
        showNotif()
        notifyUi()
    }

    fun playNext() {
        if (playlist.isNotEmpty()) playIndex(if (currentIndex + 1 < playlist.size) currentIndex + 1 else 0)
    }

    fun playPrev() {
        if (playlist.isNotEmpty()) playIndex(if (currentIndex - 1 >= 0) currentIndex - 1 else playlist.size - 1)
    }

    fun stopPlayback() {
        stopPlayerOnly()
        currentIndex = -1
        isPlayingNow = false
        session.setPlaybackState(
            PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_STOPPED, 0L, 0f).build()
        )
        notifyUi()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateState() {
        val p = player ?: return
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SEEK_TO

        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (isPlayingNow) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    p.currentPosition.toLong(),
                    if (isPlayingNow) 1f else 0f
                ).build()
        )
    }

    private fun piService(act: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, MusicService::class.java).apply { action = act },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun showNotif() {
        val tr = playlist.getOrNull(currentIndex) ?: return
        val piOpen = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val icon = if (isPlayingNow) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play

        val notif = NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(R.drawable.ic_ruby_headphones)
            .setContentTitle(tr.title)
            .setContentText(tr.artist)
            .setContentIntent(piOpen)
            .setOngoing(isPlayingNow)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Назад", piService(ACT_PREV, 1))
            .addAction(icon, if (isPlayingNow) "Пауза" else "Играть", piService(ACT_PLAY, 2))
            .addAction(android.R.drawable.ic_media_next, "Вперёд", piService(ACT_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Стоп", piService(ACT_STOP, 4))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun notifyUi() {
        sendBroadcast(Intent(ACT_UPD).setPackage(packageName))
    }

    private fun stopPlayerOnly() {
        try { player?.stop(); player?.release() } catch (_: Exception) {}
        player = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(updater)
        stopPlayerOnly()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
