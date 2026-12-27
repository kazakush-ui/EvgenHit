package com.example.evgenhit

import android.app.DownloadManager
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.URL

data class Track(val title: String, val artist: String, val url: String)

class MainActivity : AppCompatActivity() {
    private val jsonUrl = "https://githubusercontent.com"
    private var mp: MediaPlayer? = null
    private val all = mutableListOf<Track>()
    private val shown = mutableListOf<Track>()
    private var idx = -1
    private lateinit var screen: TextView
    private lateinit var listView: ListView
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
    private val all = mutableListOf<Track>()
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

        fetchFromSite(siteUrl, shuffle = true)

        listView.setOnItemClickListener { _, _, pos, _ -> play(pos) }
        listView.setOnItemLongClickListener { _, _, pos, _ ->
            download(shown[pos])
            true
        }

        findViewById<Button>(R.id.btnMix).setOnClickListener {
            et.setText("")
            fetchFromSite(siteUrl, shuffle = true)
        }

        findViewById<Button>(R.id.btnSearch).setOnClickListener {
            val q = et.text.toString().trim()
            if (q.isEmpty()) {
                fetchFromSite(siteUrl, shuffle = true)
            } else {
                val encoded = URLEncoder.encode(q, "UTF-8")
                fetchFromSite("$siteUrl/search?q=$encoded", shuffle = false)
            }
        }

        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                findViewById<Button>(R.id.btnSearch).performClick()
                true
            } else false
        }

        findViewById<Button>(R.id.btnPrev).setOnClickListener {
            if (shown.isNotEmpty()) play(if (idx - 1 >= 0) idx - 1 else shown.size - 1)
        }
        findViewById<Button>(R.id.btnNext).setOnClickListener {
            if (shown.isNotEmpty()) play(if (idx + 1 < shown.size) idx + 1 else 0)
        }
        findViewById<Button>(R.id.btnPlay).setOnClickListener {
            mp?.let {
                if (it.isPlaying) {
                    it.pause()
                    screen.text = "⏸ ПАУЗА // ${shown.getOrNull(idx)?.title ?: ""}"
                } else {
                    it.start()
                    val t = shown.getOrNull(idx)
                    screen.text = "▶ ${t?.artist} — ${t?.title} 🤘"
                }
            } ?: if (shown.isNotEmpty()) play(0)
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            mp?.stop()
            mp?.release()
            mp = null
            screen.text = "⏹ СТОП // B-PAGER 9000"
        }
    }

    private fun fetchFromSite(targetUrl: String, shuffle: Boolean) {
        screen.text = "📡 ПОИСК ТРЕКОВ..."
        CoroutineScope(Dispatchers.IO).launch {
            val parsed = mutableListOf<Track>()
            try {
                val doc = Jsoup.connect(targetUrl)
                    .userAgent("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
                    .timeout(12000)
                    .get()

                for (el in doc.select("li.tracks__item")) {
                    var mp3Url = ""
                    val meta = el.attr("data-musmeta")
                    if (meta.isNotEmpty()) {
                        mp3Url = JSONObject(meta).optString("url", "")
                    }
                    if (mp3Url.isEmpty()) {
                        mp3Url = el.select("a.track__download-btn").attr("href")
                    }
                    if (mp3Url.startsWith("/")) {
                        mp3Url = siteUrl + mp3Url
                    }

                    val title = el.select(".track__title").text().ifEmpty { "Без названия" }
                    val artist = el.select(".track__desc").text().ifEmpty { "Неизвестен" }

                    if (mp3Url.isNotEmpty()) {
                        parsed.add(Track(title, artist, mp3Url))
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    screen.text = "❌ ОШИБКА СЕТИ: ${e.localizedMessage}"
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                all.clear()
                all.addAll(parsed)
                shown.clear()
                shown.addAll(if (shuffle) parsed.shuffled() else parsed)

                val names = shown.map { "🎵 ${it.artist} — ${it.title}  [держи ⬇]" }
                listView.adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, names)

                screen.text = if (shown.isEmpty()) {
                    "⚠ НИЧЕГО НЕ НАЙДЕНО"
                } else {
                    "📟 ЕВГЕН_ХИТ: ${shown.size} ТРЕКОВ 🤘"
                }
            }
        }
    }

    private fun play(i: Int) {
        if (i !in shown.indices) return
        idx = i
        val t = shown[i]
        screen.text = "⌛ ЗАГРУЗКА: ${t.title}..."
        mp?.release()
        mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(t.url)
            setOnPreparedListener {
                start()
                screen.text = "▶ ${t.artist} — ${t.title} 🤘"
            }
            setOnCompletionListener {
                if (shown.isNotEmpty()) play(if (idx + 1 < shown.size) idx + 1 else 0)
            }
            setOnErrorListener { _, _, _ ->
                screen.text = "❌ ОШИБКА ПОТОКА"
                true
            }
            prepareAsync()
        }
    }

    private fun download(t: Track) {
        try {
            val fn = "${t.artist} - ${t.title}.mp3".replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val req = DownloadManager.Request(Uri.parse(t.url))
                .setTitle(fn)
                .setDescription("Евген_Хит: загрузка MP3")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(this, "Скачивание: $fn", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mp?.release()
    }
}
