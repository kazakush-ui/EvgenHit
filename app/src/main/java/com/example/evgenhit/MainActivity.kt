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

    private val fallback = listOf(
        Track("Springfield Skate Punk", "Bart & The Rebels", "https://soundhelix.com"),
        Track("Telegram Night Drive", "Evgen Synthwave", "https://soundhelix.com"),
        Track("Cowabunga Bass", "El Barto", "https://soundhelix.com"),
        Track("Pager Beep 1998", "Retro Wave", "https://soundhelix.com"),
        Track("Krusty Burger Beat", "Springfield FM", "https://soundhelix.com")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val et = findViewById<EditText>(R.id.etSearch)
        screen = findViewById(R.id.tvScreen)
        listView = findViewById(R.id.listTracks)

        loadTracks()

        listView.setOnItemClickListener { _, _, pos, _ -> play(pos) }
        listView.setOnItemLongClickListener { _, _, pos, _ ->
            download(shown[pos])
            true
        }

        findViewById<Button>(R.id.btnMix).setOnClickListener {
            et.setText("")
            updateList(all.shuffled())
            screen.text = "🎲 МИКС (${shown.size})"
        }

        findViewById<Button>(R.id.btnSearch).setOnClickListener {
            val q = et.text.toString().trim().lowercase()
            val res = if (q.isEmpty()) all.shuffled() else all.filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
            }
            updateList(res)
            screen.text = if (shown.isEmpty()) "⚠ НЕ НАЙДЕНО" else "🔍 НАЙДЕНО: ${shown.size}"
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
                    it.pause(); screen.text = "⏸ ПАУЗА"
                } else {
                    it.start(); screen.text = "▶ ${shown.getOrNull(idx)?.title}"
                }
            } ?: if (shown.isNotEmpty()) play(0)
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            mp?.stop(); mp?.release(); mp = null
            screen.text = "⏹ СТОП"
        }
    }

    private fun updateList(newList: List<Track>) {
        shown.clear()
        shown.addAll(newList)
        val names = shown.map { "🎵 ${it.artist} — ${it.title}  [удерживай ⬇]" }
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
    }

    private fun loadTracks() {
        CoroutineScope(Dispatchers.IO).launch {
            val loaded = mutableListOf<Track>()
            try {
                val arr = JSONArray(URL(jsonUrl).readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    loaded.add(Track(o.getString("title"), o.getString("artist"), o.getString("url")))
                }
            } catch (_: Exception) {}
            withContext(Dispatchers.Main) {
                all.clear()
                all.addAll(if (loaded.isNotEmpty()) loaded else fallback)
                updateList(all.shuffled())
                screen.text = "📟 ЕВГЕН_ХИТ ГОТОВ! 🤘"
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
            setOnPreparedListener { start(); screen.text = "▶ ${t.artist} — ${t.title} 🤘" }
            setOnCompletionListener { if (shown.isNotEmpty()) play(if (idx + 1 < shown.size) idx + 1 else 0) }
            setOnErrorListener { _, _, _ -> screen.text = "❌ ОШИБКА ТРЕКА"; true }
            prepareAsync()
        }
    }

    private fun download(t: Track) {
        try {
            val fn = "${t.artist} - ${t.title}.mp3".replace(Regex("[\\\\/:*?\"<>|]"), "_")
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
        super.onDestroy()
        mp?.release()
    }
}
