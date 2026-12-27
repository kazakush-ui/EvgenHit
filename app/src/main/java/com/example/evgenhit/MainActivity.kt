package com.example.evgenhit

import android.app.DownloadManager
import android.content.Context
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

data class Track(val title: String, val artist: String, val url: String)

class MainActivity : AppCompatActivity() {
    private val siteUrl = "https://" + "hitmos.me"
    private var mp: MediaPlayer? = null
    private val shown = mutableListOf<Track>()
    private var idx = -1
    private lateinit var listView: ListView
    private lateinit var adapter: BaseAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val splash = findViewById<View>(R.id.splashOverlay)
        Handler(Looper.getMainLooper()).postDelayed({
            splash.animate().alpha(0f).setDuration(450).withEndAction {
                splash.visibility = View.GONE
            }.start()
        }, 1800)

        val ivBg = findViewById<ImageView>(R.id.ivBgPhoto)
        val resId = resources.getIdentifier("bg_pager_photo", "drawable", packageName)
        if (resId != 0) ivBg.setImageResource(resId)

        val et = findViewById<EditText>(R.id.etSearch)
        listView = findViewById(R.id.listTracks)

        adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
                val active = (pos == idx)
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
            if (q.isEmpty()) fetchFromSite(siteUrl, true)
            else fetchFromSite("$siteUrl/search?q=${URLEncoder.encode(q, "UTF-8")}", false)
        }
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { findViewById<View>(R.id.btnSearch).performClick(); true } else false
        }
        findViewById<View>(R.id.btnPrev).setOnClickListener { playPrev() }
        findViewById<View>(R.id.btnPlay).setOnClickListener {
            if (mp != null) {
                if (mp!!.isPlaying) mp!!.pause() else mp!!.start()
            } else if (shown.isNotEmpty()) {
                play(if (idx >= 0) idx else 0)
            }
        }
        findViewById<View>(R.id.btnNext).setOnClickListener { playNext() }
        findViewById<View>(R.id.btnStop).setOnClickListener {
            mp?.stop(); mp?.release(); mp = null
            idx = -1
            adapter.notifyDataSetChanged()
        }
    }

    private fun playNext() {
        if (shown.isEmpty()) return
        val nextIdx = if (idx + 1 < shown.size) idx + 1 else 0
        play(nextIdx)
    }

    private fun playPrev() {
        if (shown.isEmpty()) return
        val prevIdx = if (idx - 1 >= 0) idx - 1 else shown.size - 1
        play(prevIdx)
    }

    private fun fetchFromSite(targetUrl: String, shuffle: Boolean) {
        CoroutineScope(Dispatchers.IO).launch {
            val parsed = mutableListOf<Track>()
            try {
                val doc = Jsoup.connect(targetUrl).userAgent("Mozilla/5.0").timeout(12000).get()
                for (el in doc.select("li.tracks__item")) {
                    val meta = el.attr("data-musmeta")
                    var u = if (meta.isNotEmpty()) JSONObject(meta).optString("url", "") else ""
                    if (u.isEmpty()) u = el.select("a.track__download-btn").attr("href")
                    if (u.startsWith("/")) u = siteUrl + u
                    val t = el.select(".track__title").text().ifEmpty { "Без названия" }
                    val a = el.select(".track__desc").text().ifEmpty { "Неизвестен" }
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
            setOnPreparedListener { player -> player.start() }
            setOnCompletionListener { runOnUiThread { playNext() } }
            setOnErrorListener { _, _, _ -> runOnUiThread { playNext() }; true }
            prepareAsync()
        }
    }

    private fun download(t: Track) {
        try {
            val fn = "${t.artist} - ${t.title}.mp3".replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val req = DownloadManager.Request(Uri.parse(t.url)).setTitle(fn).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(this, "Скачивание: $fn", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show() }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { mp?.release() } catch (_: Exception) {}
    }
}
