package com.example.evgenhit

import android.app.DownloadManager
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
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
    private lateinit var screen: TextView
    private lateinit var listView: ListView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val et = findViewById<EditText>(R.id.etSearch)
        screen = findViewById(R.id.tvScreen)
        listView = findViewById(R.id.listTracks)

        fetchFromSite(siteUrl, true)

        listView.setOnItemClickListener { _, _, pos, _ -> play(pos) }
        listView.setOnItemLongClickListener { _, _, pos, _ -> download(shown[pos]); true }

        findViewById<Button>(R.id.btnMix).setOnClickListener {
            et.setText("")
            fetchFromSite(siteUrl, true)
        }
        findViewById<Button>(R.id.btnSearch).setOnClickListener {
            val q = et.text.toString().trim()
            if (q.isEmpty()) fetchFromSite(siteUrl, true)
            else fetchFromSite("$siteUrl/search?q=${URLEncoder.encode(q, "UTF-8")}", false)
        }
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { findViewById<Button>(R.id.btnSearch).performClick(); true } else false
        }
        findViewById<Button>(R.id.btnPrev).setOnClickListener {
            if (shown.isNotEmpty()) play(if (idx - 1 >= 0) idx - 1 else shown.size - 1)
        }
        findViewById<Button>(R.id.btnNext).setOnClickListener {
            if (shown.isNotEmpty()) play(if (idx + 1 < shown.size) idx + 1 else 0)
        }
        findViewById<Button>(R.id.btnPlay).setOnClickListener {
            if (mp != null) {
                if (mp!!.isPlaying) { mp!!.pause(); screen.text = "⏸ ПАУЗА" }
                else { mp!!.start(); screen.text = "▶ ${shown.getOrNull(idx)?.title ?: ""}" }
            } else if (shown.isNotEmpty()) {
                play(0)
            }
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            mp?.stop(); mp?.release(); mp = null
            screen.text = "⏹ СТОП // B-PAGER 9000"
        }
    }

    private fun fetchFromSite(targetUrl: String, shuffle: Boolean) {
        screen.text = "📡 ПОИСК ТРЕКОВ..."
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
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { screen.text = "❌ ОШИБКА СЕТИ" }
                return@launch
            }
            withContext(Dispatchers.Main) {
                shown.clear()
                shown.addAll(if (shuffle) parsed.shuffled() else parsed)
                listView.adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, shown.map { "🎵 ${it.artist} — ${it.title} [держи ⬇]" })
                screen.text = if (shown.isEmpty()) "⚠ НИЧЕГО НЕ НАЙДЕНО" else "📟 ЕВГЕН_ХИТ: ${shown.size} ТРЕКОВ 🤘"
            }
        }
    }

    private fun play(i: Int) {
        if (i !in shown.indices) return
        idx = i; val t = shown[i]; screen.text = "⌛ ЗАГРУЗКА: ${t.title}..."
        mp?.release()
        mp = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).setUsage(AudioAttributes.USAGE_MEDIA).build())
            setDataSource(t.url)
            setOnPreparedListener { start(); screen.text = "▶ ${t.artist} — ${t.title} 🤘" }
            setOnCompletionListener { if (shown.isNotEmpty()) play(if (idx + 1 < shown.size) idx + 1 else 0) }
            setOnErrorListener { _, _, _ -> screen.text = "❌ ОШИБКА ПОТОКА"; true }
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

    override fun onDestroy() { super.onDestroy(); mp?.release() }
}
