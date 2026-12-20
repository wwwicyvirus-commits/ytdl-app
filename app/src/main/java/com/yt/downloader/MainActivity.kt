package com.yt.downloader

import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var linkInput: EditText
    private lateinit var infoText: TextView
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var optionsBox: LinearLayout
    private lateinit var typeGroup: RadioGroup
    private lateinit var qualityGroup: RadioGroup
    private lateinit var audioGroup: RadioGroup
    private lateinit var downloadBtn: Button
    private lateinit var fetchBtn: Button
    private var ready = false
    private var busy = false
    private var processId: String? = null

    private val qualities = listOf(
        "Best" to 0, "2160p" to 2160, "1440p" to 1440, "1080p" to 1080,
        "720p" to 720, "480p" to 480, "360p" to 360, "240p" to 240
    )
    private val audios = listOf("mp3", "m4a", "opus", "flac")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        initEngine()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val url = extractUrl(text) ?: return
            linkInput.setText(url)
            fetchInfo()
        }
    }

    private fun extractUrl(s: String): String? =
        Regex("https?://[^\\s]+").find(s)?.value

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int = 14) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    private fun mkButton(label: String, color: Int): Button = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        isAllCaps = false
        textSize = 15f
        background = rounded(color)
        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun buildUi() {
        val bg = Color.parseColor("#12141A")
        val card = Color.parseColor("#1D2029")
        val accent = Color.parseColor("#7C5CFF")
        val textC = Color.parseColor("#ECECF1")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(40), dp(16), dp(16))
        }

        root.addView(TextView(this).apply {
            text = "▶  YT Downloader"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textC)
        })
        root.addView(TextView(this).apply {
            text = "Link ro paste kon ya az YouTube Share bezan"
            textSize = 13f
            setTextColor(Color.parseColor("#9AA0B4"))
            setPadding(0, dp(2), 0, dp(12))
        })

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // link card
        val linkCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card)
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        linkInput = EditText(this).apply {
            hint = "https://..."
            setHintTextColor(Color.parseColor("#6B7088"))
            setTextColor(textC)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Color.parseColor("#12141A"), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        linkCard.addView(linkInput, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pasteBtn = mkButton("Paste", Color.parseColor("#2E3345"))
        fetchBtn = mkButton("Gereftan etelaat", accent)
        pasteBtn.setOnClickListener { pasteClipboard() }
        fetchBtn.setOnClickListener { fetchInfo() }
        row.addView(pasteBtn); row.addView(fetchBtn)
        linkCard.addView(row)
        content.addView(linkCard, LinearLayout.LayoutParams(-1, -2))

        infoText = TextView(this).apply {
            setTextColor(textC); textSize = 15f
            setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        content.addView(infoText)

        // options card
        optionsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            visibility = View.GONE
        }
        fun label(t: String) = TextView(this).apply {
            text = t; setTextColor(Color.parseColor("#9AA0B4")); textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
        }
        fun radio(t: String, id: Int) = RadioButton(this).apply {
            text = t; this.id = id; setTextColor(textC)
        }

        optionsBox.addView(label("Noe"))
        typeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(radio("Video", 1001)); addView(radio("Faghat seda", 1002))
            check(1001)
        }
        optionsBox.addView(typeGroup)

        val qLabel = label("Keyfiat video")
        optionsBox.addView(qLabel)
        qualityGroup = RadioGroup(this)
        qualities.forEachIndexed { idx, (n, _) -> qualityGroup.addView(radio(n, 2000 + idx)) }
        qualityGroup.check(2000)
        optionsBox.addView(qualityGroup)

        val aLabel = label("Format seda")
        aLabel.visibility = View.GONE
        optionsBox.addView(aLabel)
        audioGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL; visibility = View.GONE }
        audios.forEachIndexed { idx, n -> audioGroup.addView(radio(n.uppercase(), 3000 + idx)) }
        audioGroup.check(3000)
        optionsBox.addView(audioGroup)

        typeGroup.setOnCheckedChangeListener { _, id ->
            val audio = id == 1002
            qLabel.visibility = if (audio) View.GONE else View.VISIBLE
            qualityGroup.visibility = if (audio) View.GONE else View.VISIBLE
            aLabel.visibility = if (audio) View.VISIBLE else View.GONE
            audioGroup.visibility = if (audio) View.VISIBLE else View.GONE
        }

        downloadBtn = Button(this).apply {
            text = "Download"
            setTextColor(Color.WHITE); isAllCaps = false; textSize = 16f
            background = rounded(accent)
            setOnClickListener { startDownload() }
        }
        optionsBox.addView(downloadBtn, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(12) })
        content.addView(optionsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
        }
        content.addView(progress, LinearLayout.LayoutParams(-1, dp(12)).apply { topMargin = dp(16) })
        statusText = TextView(this).apply {
            setTextColor(Color.parseColor("#9AA0B4")); textSize = 13f
            gravity = Gravity.START
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        content.addView(statusText)

        setContentView(root)
    }

    private fun initEngine() {
        setStatus("Dar hale amade kardan moteor...")
        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                ready = true
                ui.post { setStatus("Amade ast.") }
                // update yt-dlp in background (best effort)
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                } catch (_: Exception) {}
            } catch (e: Exception) {
                ui.post { setStatus("Khata dar shoru: ${e.message}") }
            }
        }
    }

    private fun setStatus(s: String) { statusText.text = s }

    private fun pasteClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val url = extractUrl(t)
        if (url == null) {
            Toast.makeText(this, "Clipboard link nadare", Toast.LENGTH_SHORT).show()
        } else {
            linkInput.setText(url)
            fetchInfo()
        }
    }

    private fun currentUrl(): String? = extractUrl(linkInput.text.toString())

    private fun fetchInfo() {
        val url = currentUrl()
        if (url == null) { Toast.makeText(this, "Link na-motabar", Toast.LENGTH_SHORT).show(); return }
        if (!ready) { Toast.makeText(this, "Sabr kon, moteor amade nist", Toast.LENGTH_SHORT).show(); return }
        if (busy) return
        busy = true
        infoText.text = ""
        optionsBox.visibility = View.GONE
        setStatus("Dar hale gereftan etelaat...")
        thread {
            try {
                val req = YoutubeDLRequest(url)
                req.addOption("--no-playlist")
                val info = YoutubeDL.getInstance().getInfo(req)
                val dur = info.duration
                val mins = if (dur > 0) " (${dur / 60}:${"%02d".format(dur % 60)})" else ""
                ui.post {
                    infoText.text = "${info.title}$mins"
                    optionsBox.visibility = View.VISIBLE
                    setStatus("Keyfiat ro entekhab kon va Download bezan.")
                }
            } catch (e: Exception) {
                ui.post { setStatus("Khata: ${e.message}") }
            } finally {
                busy = false
            }
        }
    }

    private fun startDownload() {
        val url = currentUrl() ?: return
        if (busy) return
        busy = true
        val audio = typeGroup.checkedRadioButtonId == 1002
        val qIdx = qualityGroup.checkedRadioButtonId - 2000
        val aIdx = audioGroup.checkedRadioButtonId - 3000
        val tmp = File(cacheDir, "dl_${System.currentTimeMillis()}").apply { mkdirs() }
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        req.addOption("-o", "${tmp.absolutePath}/%(title).120B.%(ext)s")
        req.addOption("--embed-metadata")
        if (audio) {
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", audios[aIdx])
            req.addOption("--audio-quality", "0")
            if (audios[aIdx] != "opus" && audios[aIdx] != "flac") req.addOption("--embed-thumbnail")
        } else {
            val h = qualities[qIdx].second
            val f = if (h == 0) "bv*+ba/b" else "bv*[height<=$h]+ba/b[height<=$h]/b"
            req.addOption("-f", f)
            req.addOption("--merge-output-format", "mp4")
        }
        progress.progress = 0
        progress.visibility = View.VISIBLE
        downloadBtn.isEnabled = false
        setStatus("Dar hale download...")
        val pid = UUID.randomUUID().toString()
        processId = pid
        thread {
            try {
                YoutubeDL.getInstance().execute(req, pid) { p, eta, _ ->
                    ui.post {
                        progress.progress = p.toInt().coerceIn(0, 100)
                        setStatus("${p.toInt()}%   ·   ${eta}s baghi")
                    }
                }
                val files = tmp.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
                val main = files.maxByOrNull { it.length() }
                if (main == null) throw IllegalStateException("File sakhte nashod")
                saveToDownloads(main)
                ui.post {
                    progress.progress = 100
                    setStatus("Tamam shod ✔  Download/YT/${main.name}")
                }
            } catch (e: Exception) {
                ui.post { setStatus("Khata: ${e.message}") }
            } finally {
                tmp.deleteRecursively()
                busy = false
                ui.post { downloadBtn.isEnabled = true }
            }
        }
    }

    private fun mimeFor(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        else -> "application/octet-stream"
    }

    private fun saveToDownloads(src: File) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, src.name)
            put(MediaStore.Downloads.MIME_TYPE, mimeFor(src.name))
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/YT")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Nashod dar Downloads zakhire kard")
        contentResolver.openOutputStream(uri)?.use { out ->
            src.inputStream().use { it.copyTo(out) }
        }
    }
}
