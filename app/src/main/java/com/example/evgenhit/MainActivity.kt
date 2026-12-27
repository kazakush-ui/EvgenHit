
package com.example.evgenhit

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.*
import android.net.Uri
import android.os.*
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import kotlinx.coroutines.*
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

data class Track(val title: String, val artist: String, val url: String)

class MainActivity : AppCompatActivity() {

    private val siteUrl = "https://hitmos.me"
    private var mp: MediaPlayer? = null
    private val shown = mutableListOf<Track>()
    private var idx = -1

    private lateinit var listView: ListView
    private lateinit var adapter: BaseAdapter
    private lateinit var mediaSession: MediaSessionCompat

    private var scaleFactor = 1.0f
    private var posX = 0f
    private var posY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val ACT_PREV = "com.example.evgenhit.PREV"
    private val ACT_PLAY = "com.example.evgenhit.PLAY"
    private val ACT_NEXT = "com.example.evgenhit.NEXT"
    private val ACT_STOP = "com.example.evgenhit.STOP"

    private val handler = Handler(Looper.getMainLooper())

    private val progressUpdater = object : Runnable {
        override fun run() {
            val player = mp
            if (player != null) {
                try {
                    updatePlaybackState()
                } catch (_: Exception) {}
            }
            handler.postDelayed(this, 1000)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                ACT_PREV -> playPrev()
                ACT_PLAY -> togglePlayPause()
                ACT_NEXT -> playNext()
                ACT_STOP -> stopPlayback()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= 33 &&
            ActivityCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                101
            )
        }

        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                "zp_ch",
                "Женькин плеер",
                NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(ch)
        }

        mediaSession = MediaSessionCompat(this, "ZhenkinSession").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )

            setCallback(object : MediaSessionCompat.Callback() {

                override fun onPlay() {
                    if (mp == null) {
                        if (shown.isNotEmpty()) play(if (idx >= 0) idx else 0)
                    } else if (mp?.isPlaying == false) {
                        togglePlayPause()
                    }
                }

                override fun onPause() {
                    if (mp?.isPlaying == true) togglePlayPause()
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
                        mp?.seekTo(
                            pos.coerceIn(0L, (mp?.duration ?: 0).toLong()).toInt()
                        )
                        updatePlaybackState()
                    } catch (_: Exception) {}
                }

                override fun onFastForward() {
                    try {
                        mp?.let {
                            it.seekTo((it.currentPosition + 15000).coerceAtMost(it.duration))
                            updatePlaybackState()
                        }
                    } catch (_: Exception) {}
                }

                override fun onRewind() {
                    try {
                        mp?.let {
                            it.seekTo((it.currentPosition - 15000).coerceAtLeast(0))
                            updatePlaybackState()
                        }
                    } catch (_: Exception) {}
                }
            })

            isActive = true
        }

        val filter = IntentFilter().apply {
            addAction(ACT_PREV)
            addAction(ACT_PLAY)
            addAction(ACT_NEXT)
            addAction(ACT_STOP)
        }

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }

        handler.post(progressUpdater)

        val splash = findViewById<View>(R.id.splashOverlay)
        Handler(Looper.getMainLooper()).postDelayed({
            splash.animate().alpha(0f).setDuration(450)
                .withEndAction { splash.visibility = View.GONE }.start()
        }, 1800)

        val ivBg = findViewById<ImageView>(R.id.ivBgPhoto)
        val resId = resources.getIdentifier(
            "bg_pager_photo", "drawable", packageName
        )
        if (resId != 0) ivBg.setImageResource(resId)

        setupZoom(findViewById(R.id.photoContainer))

        val et = findViewById<EditText>(R.id.etSearch)
        listView = findViewById(R.id.listTracks)

        adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()

            override fun getView(
                pos: Int,
                cv: View?,
                parent: ViewGroup
            ): View {
                val active = pos == idx

                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(4, 3, 2, 3)
                    setBackgroundColor(
                        if (active) Color.parseColor("#263822")
                        else Color.TRANSPARENT
                    )
                }

                val tv = TextView(this@MainActivity).apply {
                    text = "🎵 ${shown[pos].title}"
                    textSize = 9.5f
                    maxLines = 1
                    setTextColor(
                        if (active) Color.parseColor("#B8D4AD")
                        else Color.parseColor("#1B2A17")
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                }

                val dlBtn = TextView(this@MainActivity).apply {
                    text = " ⬇ "
                    textSize = 10f
                    setPadding(4, 0, 4, 0)
                    setTextColor(
                        if (active) Color.parseColor("#B8D4AD")
                        else Color.parseColor("#1B2A17")
                    )
                    setOnClickListener { download(shown[pos]) }
                }

                row.addView(tv)
                row.addView(dlBtn)
                row.setOnClickListener { play(pos) }
                return row
            }
        }

        listView.adapter = adapter
        fetchFromSite(siteUrl, true)

        findViewById<View>(R.id.btnMix).setOnClickListener {
            et.setText("")
            fetchFromSite(siteUrl, true)
        }

        findViewById<View>(R.id.btnSearch).setOnClickListener {
            val q = et.text.toString().trim()
            if (q.isEmpty()) {
                fetchFromSite(siteUrl, true)
            } else {
                fetchFromSite(
                    "$siteUrl/search?q=${URLEncoder.encode(q, "UTF-8")}",
                    false
                )
            }
        }

        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                findViewById<View>(R.id.btnSearch).performClick()
                true
            } else false
        }

        findViewById<View>(R.id.btnPrev).setOnClickListener { playPrev() }
        findViewById<View>(R.id.btnPlay).setOnClickListener { togglePlayPause() }
        findViewById<View>(R.id.btnNext).setOnClickListener { playNext() }
        findViewById<View>(R.id.btnStop).setOnClickListener { stopPlayback() }
    }

    private fun setupZoom(target: View) {
        val sd = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(d: ScaleGestureDetector): Boolean {
                    scaleFactor = (scaleFactor * d.scaleFactor).coerceIn(1.0f, 3.5f)
                    target.scaleX = scaleFactor
                    target.scaleY = scaleFactor

                    if (scaleFactor == 1.0f) {
                        posX = 0f
                        posY = 0f
                        target.translationX = 0f
                        target.translationY = 0f
                    }
                    return true
                }
            }
        )

        val gd = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    scaleFactor = if (scaleFactor > 1.2f) 1.0f else 1.8f
                    posX = 0f
                    posY = 0f
                    target.animate().scaleX(scaleFactor).scaleY(scaleFactor)
                        .translationX(0f).translationY(0f).setDuration(200).start()
                    return true
                }
            }
        )

        (target.parent as View).setOnTouchListener { _, ev ->
            sd.onTouchEvent(ev)
            gd.onTouchEvent(ev)

            if (scaleFactor > 1.0f && !sd.isInProgress) {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastTouchX = ev.rawX
                        lastTouchY = ev.rawY
                        isDragging = true
                    }

                    MotionEvent.ACTION_MOVE -> if (isDragging) {
                        posX += ev.rawX - lastTouchX
                        posY += ev.rawY - lastTouchY
                        target.translationX = posX
                        target.translationY = posY
                        lastTouchX = ev.rawX
                        lastTouchY = ev.rawY
                    }

                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> isDragging = false
                }
            }
            true
        }
    }

    private fun togglePlayPause() {
        try {
            if (mp != null) {
                if (mp!!.isPlaying) {
                    mp!!.pause()
                    updateNotif(false)
                } else {
                    mp!!.start()
                    updateNotif(true)
                }
            } else if (shown.isNotEmpty()) {
                play(if (idx >= 0) idx else 0)
            }
        } catch (_: Exception) {}
    }

    private fun stopPlayback() {
        try {
            mp?.stop()
            mp?.release()
        } catch (_: Exception) {}

        mp = null
        idx = -1
        adapter.notifyDataSetChanged()

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(0)
                .setState(PlaybackStateCompat.STATE_STOPPED, 0L, 0f)
                .build()
        )

        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .cancel(1)
    }

    private fun playNext() {
        if (shown.isNotEmpty()) {
            play(if (idx + 1 < shown.size) idx + 1 else 0)
        }
    }

    private fun playPrev() {
        if (shown.isNotEmpty()) {
            play(if (idx - 1 >= 0) idx - 1 else shown.size - 1)
        }
    }

    private fun fetchFromSite(targetUrl: String, shuffle: Boolean) {
        CoroutineScope(Dispatchers.IO).launch {
            val parsed = mutableListOf<Track>()

            try {
                val doc = Jsoup.connect(targetUrl)
                    .userAgent("Mozilla/5.0")
                    .timeout(12000)
                    .get()

                for (el in doc.select("li.tracks__item")) {
                    val meta = el.attr("data-musmeta")
                    var u = if (meta.isNotEmpty()) {
                        JSONObject(meta).optString("url", "")
                    } else ""

                    if (u.isEmpty()) {
                        u = el.select("a.track__download-btn").attr("href")
                    }

                    if (u.startsWith("/")) u = siteUrl + u

                    val t = el.select(".track__title").text()
                        .ifEmpty { "Без названия" }

                    val a = el.select(".track__desc").text()
                        .ifEmpty { "Неизвестен" }

                    if (u.isNotEmpty()) parsed.add(Track(t, a, u))
                }
            } catch (_: Exception) {}

            withContext(Dispatchers.Main) {
                shown.clear()
                shown.addAll(if (shuffle) parsed.shuffled() else parsed)
                idx = -1
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun play(i: Int) {
        if (i !in shown.indices) return

        idx = i
        adapter.notifyDataSetChanged()
        listView.smoothScrollToPosition(i)

        val t = shown[i]

        try {
            mp?.reset()
            mp?.release()
        } catch (_: Exception) {}

        mp = MediaPlayer().apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)

            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )

            setDataSource(t.url)

            setOnPreparedListener {
                it.start()
                updateNotif(true)
            }

            setOnCompletionListener {
                runOnUiThread { playNext() }
            }

            setOnErrorListener { _, _, _ ->
                runOnUiThread { playNext() }
                true
            }

            prepareAsync()
        }
    }

    private fun updatePlaybackState() {
        val player = mp ?: return

        try {
            val playing = player.isPlaying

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

            mediaSession.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setState(
                        if (playing) PlaybackStateCompat.STATE_PLAYING
                        else PlaybackStateCompat.STATE_PAUSED,
                        player.currentPosition.toLong(),
                        if (playing) 1f else 0f
                    )
                    .build()
            )
        } catch (_: Exception) {}
    }

    private fun updateNotif(isPlaying: Boolean) {
        val tr = shown.getOrNull(idx) ?: return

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

        val player = mp

        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, tr.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, tr.artist)
                .putLong(
                    MediaMetadataCompat.METADATA_KEY_DURATION,
                    player?.duration?.toLong() ?: 0L
                )
                .build()
        )

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (isPlaying) PlaybackStateCompat.STATE_PLAYING
                    else PlaybackStateCompat.STATE_PAUSED,
                    player?.currentPosition?.toLong() ?: 0L,
                    if (isPlaying) 1f else 0f
                )
                .build()
        )

        val piOpen = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val piPrev = PendingIntent.getBroadcast(
            this, 1,
            Intent(ACT_PREV).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val piPlay = PendingIntent.getBroadcast(
            this, 2,
            Intent(ACT_PLAY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val piNext = PendingIntent.getBroadcast(
            this, 3,
            Intent(ACT_NEXT).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val piStop = PendingIntent.getBroadcast(
            this, 4,
            Intent(ACT_STOP).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val icon = if (isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }

        val notif = NotificationCompat.Builder(this, "zp_ch")
            .setSmallIcon(R.drawable.ic_ruby_headphones)
            .setContentTitle(tr.title)
            .setContentText(tr.artist)
            .setContentIntent(piOpen)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(isPlaying)
            .addAction(android.R.drawable.ic_media_previous, "Назад", piPrev)
            .addAction(icon, if (isPlaying) "Пауза" else "Играть", piPlay)
            .addAction(android.R.drawable.ic_media_next, "Вперёд", piNext)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Стоп",
                piStop
            )
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()

        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(1, notif)
    }

    private fun download(t: Track) {
        try {
            val fn = "${t.artist} - ${t.title}.mp3"
                .replace(Regex("[^a-zA-Zа-яА-Я0-9 ._-]"), "_")

            val req = DownloadManager.Request(Uri.parse(t.url))
                .setTitle(fn)
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    fn
                )

            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager)
                .enqueue(req)

            Toast.makeText(this, "Скачивание: $fn", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(progressUpdater)

        try {
            unregisterReceiver(receiver)
            mediaSession.isActive = false
            mediaSession.release()
            mp?.release()
        } catch (_: Exception) {}

        super.onDestroy()
    }
}
