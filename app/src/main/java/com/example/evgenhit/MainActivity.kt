package com.example.evgenhit

import android.Manifest
import android.app.DownloadManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

data class Track(val title: String, val artist: String, val url: String)

class MainActivity : AppCompatActivity() {

    private val siteUrl = "https://hitmos.me"
    private val shown = mutableListOf<Track>()
    private lateinit var listView: ListView
    private lateinit var adapter: BaseAdapter
    private var musicService: MusicService? = null
    private var isBound = false

    private var scaleFactor = 1.0f
    private var posX = 0f
    private var posY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            musicService = (service as MusicService.LocalBinder).getService()
            isBound = true
            adapter.notifyDataSetChanged()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            isBound = false
            musicService = null
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == MusicService.ACT_UPD) {
                adapter.notifyDataSetChanged()
                if (MusicService.currentIndex in shown.indices) {
                    listView.smoothScrollToPosition(MusicService.currentIndex)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= 33 &&
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        bindService(Intent(this, MusicService::class.java), connection, Context.BIND_AUTO_CREATE)

        val filter = IntentFilter(MusicService.ACT_UPD)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(stateReceiver, filter)

        val splash = findViewById<View>(R.id.splashOverlay)
        Handler(Looper.getMainLooper()).postDelayed({
            splash.animate().alpha(0f).setDuration(450).withEndAction { splash.visibility = View.GONE }.start()
        }, 1800)

        val ivBg = findViewById<ImageView>(R.id.ivBgPhoto)
        val resId = resources.getIdentifier("bg_pager_photo", "drawable", packageName)
        if (resId != 0) ivBg.setImageResource(resId)

        setupZoom(findViewById(R.id.photoContainer))

        val et = findViewById<EditText>(R.id.etSearch)
        listView = findViewById(R.id.listTracks)

        adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()

            override fun getView(pos: Int, cv: View?, parent: ViewGroup): View {
                val active = pos == MusicService.currentIndex
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(4, 3, 2, 3)
                    setBackgroundColor(if (active) Color.parseColor("#263822") else Color.TRANSPARENT)
                }
                val tv = TextView(this@MainActivity).apply {
                    text = "🎵 ${shown[pos].title}"
                    textSize = 9.5f
                    maxLines = 1
                    setTextColor(if (active) Color.parseColor("#B8D4AD") else Color.parseColor("#1B2A17"))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val dlBtn = TextView(this@MainActivity).apply {
                    text = " ⬇ "
                    textSize = 10f
                    setPadding(4, 0, 4, 0)
                    setTextColor(if (active) Color.parseColor("#B8D4AD") else Color.parseColor("#1B2A17"))
                    setOnClickListener { download(shown[pos]) }
                }
                row.addView(tv)
                row.addView(dlBtn)
                row.setOnClickListener { startAndPlay(pos) }
                return row
            }
        }

        listView.adapter = adapter
        fetchFromSite(siteUrl, true)

        findViewById<View>(R.id.btnMix).setOnClickListener { et.setText(""); fetchFromSite(siteUrl, true) }
        findViewById<View>(R.id.btnSearch).setOnClickListener {
            val q = et.text.toString().trim()
            if (q.isEmpty()) fetchFromSite(siteUrl, true)
            else fetchFromSite("$siteUrl/search?q=${URLEncoder.encode(q, "UTF-8")}", false)
        }
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { findViewById<View>(R.id.btnSearch).performClick(); true }
            else false
        }

        findViewById<View>(R.id.btnPrev).setOnClickListener { musicService?.playPrev() }
        findViewById<View>(R.id.btnPlay).setOnClickListener {
            if (MusicService.currentIndex < 0 && shown.isNotEmpty()) startAndPlay(0)
            else musicService?.togglePlayPause()
        }
        findViewById<View>(R.id.btnNext).setOnClickListener { musicService?.playNext() }
        findViewById<View>(R.id.btnStop).setOnClickListener { musicService?.stopPlayback() }
    }

    private fun startAndPlay(index: Int) {
        MusicService.playlist = shown.toList()
        ContextCompat.startForegroundService(this, Intent(this, MusicService::class.java))
        musicService?.playIndex(index)
    }

    private fun setupZoom(target: View) {
        val sd = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                scaleFactor = (scaleFactor * d.scaleFactor).coerceIn(1.0f, 3.5f)
                target.scaleX = scaleFactor
                target.scaleY = scaleFactor
                if (scaleFactor == 1.0f) {
                    posX = 0f; posY = 0f; target.translationX = 0f; target.translationY = 0f
                }
                return true
            }
        })
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                scaleFactor = if (scaleFactor > 1.2f) 1.0f else 1.8f
                posX = 0f; posY = 0f
                target.animate().scaleX(scaleFactor).scaleY(scaleFactor).translationX(0f).translationY(0f).setDuration(200).start()
                return true
            }
        })
        (target.parent as View).setOnTouchListener { _, ev ->
            sd.onTouchEvent(ev)
            gd.onTouchEvent(ev)
            if (scaleFactor > 1.0f && !sd.isInProgress) {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { lastTouchX = ev.rawX; lastTouchY = ev.rawY; isDragging = true }
                    MotionEvent.ACTION_MOVE -> if (isDragging) {
                        posX += ev.rawX - lastTouchX; posY += ev.rawY - lastTouchY
                        target.translationX = posX; target.translationY = posY
                        lastTouchX = ev.rawX; lastTouchY = ev.rawY
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isDragging = false
                }
            }
            true
        }
    }

    private fun fetchFromSite(targetUrl: String, shuffle: Boolean) {
        CoroutineScope(Dispatchers.IO).launch {
            val parsed = mutableListOf<Track>()
            var err: String? = null
            try {
                val doc = Jsoup.connect(targetUrl)
                    .userAgent("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "ru-RU,ru;q=0.9")
                    .referrer(siteUrl)
                    .followRedirects(true)
                    .timeout(15000)
                    .get()

                for (el in doc.select("li.tracks__item")) {
                    val meta = el.attr("data-musmeta")
                    var u = if (meta.isNotEmpty()) JSONObject(meta).optString("url", "") else ""
                    if (u.isEmpty()) u = el.select("a.track__download-btn").attr("href")
                    if (u.startsWith("/")) u = siteUrl + u
                    val t = el.select(".track__title").text().ifEmpty { "Без названия" }
                    val a = el.select(".track__desc").text().ifEmpty { "Неизвестен" }
                    if (u.isNotEmpty()) parsed.add(Track(t, a, u))
                }
            } catch (e: Exception) {
                err = e.localizedMessage ?: e.javaClass.simpleName
            }

            withContext(Dispatchers.Main) {
                if (parsed.isEmpty()) {
                    val msg = if (err != null) "Ошибка: $err" else "Треки не найдены"
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                } else {
                    shown.clear()
                    shown.addAll(if (shuffle) parsed.shuffled() else parsed)
                    MusicService.playlist = shown.toList()
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun download(t: Track) {
        try {
            val fn = "${t.artist} - ${t.title}.mp3".replace(Regex("[^a-zA-Zа-яА-Я0-9 ._-]"), "_")
            val req = DownloadManager.Request(Uri.parse(t.url))
                .setTitle(fn)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(this, "Скачивание: $fn", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(stateReceiver)
            if (isBound) { unbindService(connection); isBound = false }
        } catch (_: Exception) {}
        super.onDestroy()
    }
}
