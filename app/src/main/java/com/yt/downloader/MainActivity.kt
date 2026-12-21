package com.yt.downloader

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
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
import android.widget.FrameLayout
import android.widget.ImageView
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
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private val ui = Handler(Looper.getMainLooper())
    private val textC = Color.parseColor("#ECECF1")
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
    private lateinit var library: LibraryPage
    private var ready = false
    private var busy = false
    private var pendingFetch = false

    // YouTube (NewPipe) state
    private var ytMode = false
    private var ytInfo: StreamInfo? = null

    private val defaultQualities = listOf(
        "Best" to 0, "2160p" to 2160, "1440p" to 1440, "1080p" to 1080,
        "720p" to 720, "480p" to 480, "360p" to 360, "240p" to 240
    )
    private var curQualities: List<Pair<String, Int>> = defaultQualities
    private val audios = listOf("mp3", "m4a", "opus", "flac")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        buildUi()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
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

    private fun mkButton(label: String, color: Int, textColor: Int = Color.WHITE): Button = Button(this).apply {
        text = label
        setTextColor(textColor)
        isAllCaps = false
        textSize = 15f
        background = rounded(color)
        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun mkRadio(t: String, id: Int) = RadioButton(this).apply {
        text = t; this.id = id; setTextColor(textC)
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.parseColor("#FFC800"), Color.parseColor("#777777"))
        )
    }

    private fun buildUi() {
        val bg = Color.parseColor("#0B0B0B")
        val card = Color.parseColor("#161616")
        val accent = Color.parseColor("#FFC800")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(8))
        }

        body.addView(TextView(this).apply {
            text = "▶  YT Downloader"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textC)
        })
        body.addView(TextView(this).apply {
            text = "Paste a link or share it from YouTube"
            textSize = 13f
            setTextColor(Color.parseColor("#9A9A9A"))
            setPadding(0, dp(2), 0, dp(12))
        })

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        library = LibraryPage(this)
        val pages = FrameLayout(this)
        pages.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        pages.addView(library.view, FrameLayout.LayoutParams(-1, -1))
        library.view.visibility = View.GONE
        body.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        // bottom navigation bar (icon + label)
        val navOn = accent
        val navOff = Color.parseColor("#777777")
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#000000"))
            setPadding(0, dp(8), 0, dp(10))
        }
        fun navItem(icon: Int, label: String): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(ImageView(this@MainActivity).apply { setImageResource(icon) }, LinearLayout.LayoutParams(dp(26), dp(26)))
            addView(TextView(this@MainActivity).apply {
                text = label; textSize = 12f; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(2), 0, 0)
            })
        }
        val navDl = navItem(R.drawable.ic_nav_download, "Download")
        val navLib = navItem(R.drawable.ic_nav_files, "Files")
        nav.addView(navDl, LinearLayout.LayoutParams(0, -2, 1f))
        nav.addView(navLib, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        fun paint(item: LinearLayout, on: Boolean) {
            val c = if (on) navOn else navOff
            (item.getChildAt(0) as ImageView).setColorFilter(c)
            (item.getChildAt(1) as TextView).apply {
                setTextColor(c)
                setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        fun showTab(lib: Boolean) {
            scroll.visibility = if (lib) View.GONE else View.VISIBLE
            library.view.visibility = if (lib) View.VISIBLE else View.GONE
            paint(navDl, !lib)
            paint(navLib, lib)
            if (lib) library.refresh()
        }
        navDl.setOnClickListener { showTab(false) }
        navLib.setOnClickListener { showTab(true) }
        showTab(false)

        // link card
        val linkCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card)
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        linkInput = EditText(this).apply {
            hint = "https://..."
            setHintTextColor(Color.parseColor("#777777"))
            setTextColor(textC)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            background = rounded(Color.parseColor("#0B0B0B"), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        linkCard.addView(linkInput, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pasteBtn = mkButton("Paste", Color.parseColor("#262626"))
        fetchBtn = mkButton("Get info", accent, Color.BLACK)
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
            text = t; setTextColor(Color.parseColor("#9A9A9A")); textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
        }

        optionsBox.addView(label("Type"))
        typeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(mkRadio("Video", 1001)); addView(mkRadio("Audio only", 1002))
            check(1001)
        }
        optionsBox.addView(typeGroup)

        val qLabel = label("Video quality")
        optionsBox.addView(qLabel)
        qualityGroup = RadioGroup(this)
        optionsBox.addView(qualityGroup)
        rebuildQualities(defaultQualities)

        val aLabel = label("Audio format")
        aLabel.visibility = View.GONE
        optionsBox.addView(aLabel)
        audioGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL; visibility = View.GONE }
        audios.forEachIndexed { idx, n -> audioGroup.addView(mkRadio(n.uppercase(), 3000 + idx)) }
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
            setTextColor(Color.BLACK); isAllCaps = false; textSize = 16f
            background = rounded(accent)
            setOnClickListener { startDownload() }
        }
        optionsBox.addView(downloadBtn, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(12) })
        content.addView(optionsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            val r = dp(10).toFloat()
            val track = GradientDrawable().apply { cornerRadius = r; setColor(Color.parseColor("#262626")) }
            val fill = GradientDrawable().apply { cornerRadius = r; setColor(accent) }
            val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
            progressDrawable = LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(track, clip)).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
        }
        content.addView(progress, LinearLayout.LayoutParams(-1, dp(16)).apply { topMargin = dp(16) })
        statusText = TextView(this).apply {
            setTextColor(Color.parseColor("#9A9A9A")); textSize = 13f
            gravity = Gravity.START
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        content.addView(statusText)

        setContentView(root)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == LibraryPage.REQ_DELETE) library.refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LibraryPage.REQ_PERM) library.refresh()
    }

    private fun rebuildQualities(list: List<Pair<String, Int>>) {
        curQualities = list
        qualityGroup.removeAllViews()
        list.forEachIndexed { idx, (n, _) -> qualityGroup.addView(mkRadio(n, 2000 + idx)) }
        qualityGroup.check(2000)
    }

    /** YouTube (NewPipe) can only give M4A/OPUS without conversion, so MP3/FLAC are hidden. */
    private fun applyAudioMode(yt: Boolean) {
        audioGroup.findViewById<View>(3000)?.visibility = if (yt) View.GONE else View.VISIBLE
        audioGroup.findViewById<View>(3003)?.visibility = if (yt) View.GONE else View.VISIBLE
        audioGroup.check(if (yt) 3001 else 3000)
    }

    private fun initEngine() {
        setStatus("Preparing engine...")
        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                ready = true
                ui.post {
                    setStatus("Ready.")
                    if (pendingFetch) { pendingFetch = false; fetchInfo() }
                }
                // update yt-dlp in background (best effort)
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                } catch (_: Exception) {}
            } catch (e: Exception) {
                ui.post { setStatus("Startup error: ${e.message}") }
            }
        }
    }

    private fun setStatus(s: String) { statusText.text = s }

    private fun pasteClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val url = extractUrl(t)
        if (url == null) {
            Toast.makeText(this, "No link in clipboard", Toast.LENGTH_SHORT).show()
        } else {
            linkInput.setText(url)
            fetchInfo()
        }
    }

    private fun currentUrl(): String? = extractUrl(linkInput.text.toString())

    private fun fmtDur(sec: Long): String =
        if (sec <= 0) "" else " (${sec / 60}:${"%02d".format(sec % 60)})"

    private fun fetchInfo() {
        val url = currentUrl()
        if (url == null) { Toast.makeText(this, "Invalid link", Toast.LENGTH_SHORT).show(); return }
        if (busy) return
        val yt = YtSource.isYoutube(url)
        if (!yt && !ready) {
            pendingFetch = true
            setStatus("Please wait, the engine is getting ready...")
            return
        }
        busy = true
        infoText.text = ""
        optionsBox.visibility = View.GONE
        setStatus("Fetching info...")
        thread {
            try {
                if (yt) {
                    YtSource.init()
                    val info = YtSource.fetch(url)
                    val hs = YtSource.heights(info)
                    ui.post {
                        ytInfo = info
                        ytMode = true
                        rebuildQualities(listOf("Best" to 0) + hs.map { "${it}p" to it })
                        applyAudioMode(true)
                        infoText.text = "${info.name}${fmtDur(info.duration)}"
                        optionsBox.visibility = View.VISIBLE
                        setStatus("Choose a quality and tap Download.")
                    }
                } else {
                    val req = YoutubeDLRequest(url)
                    req.addOption("--no-playlist")
                    val info = YoutubeDL.getInstance().getInfo(req)
                    val dur = info.duration.toLong()
                    ui.post {
                        ytInfo = null
                        ytMode = false
                        rebuildQualities(defaultQualities)
                        applyAudioMode(false)
                        infoText.text = "${info.title}${fmtDur(dur)}"
                        optionsBox.visibility = View.VISIBLE
                        setStatus("Choose a quality and tap Download.")
                    }
                }
            } catch (e: Exception) {
                ui.post { setStatus("Error: ${e.message}") }
            } finally {
                busy = false
            }
        }
    }

    private fun startDownload() {
        if (ytMode && ytInfo != null) startYtDownload() else startYtDlpDownload()
    }

    // ------------------------------------------------------------------ YouTube
    private val onWait: (String) -> Unit = { msg -> ui.post { setStatus(msg) } }
    private var lastT = 0L
    private var lastB = 0L
    private var speed = 0.0

    private fun report(label: String, done: Long, total: Long, base: Int, span: Int) {
        val now = System.currentTimeMillis()
        if (done < lastB) { lastB = 0; lastT = now }
        if (now - lastT < 500 && done != total) return
        if (lastT != 0L) {
            val dt = (now - lastT) / 1000.0
            if (dt > 0) speed = (done - lastB) / dt
        }
        lastT = now; lastB = done
        val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        val overall = (base + pct * span / 100).coerceIn(0, 100)
        val sp = "%.1f".format(speed / 1048576.0)
        ui.post {
            progress.progress = overall
            setStatus("$label $pct%   ·   $sp MB/s")
        }
        DownloadService.update(applicationContext, "$label $pct%  ·  $sp MB/s", overall)
    }

    private fun safeName(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), " ").replace(Regex("\\s+"), " ").trim().take(100)
            .ifEmpty { "video" }

    private fun startYtDownload() {
        val info = ytInfo ?: return
        if (busy) return
        busy = true
        val audio = typeGroup.checkedRadioButtonId == 1002
        val target = curQualities.getOrNull(qualityGroup.checkedRadioButtonId - 2000)?.second ?: 0
        val audioSuffix = if (audioGroup.checkedRadioButtonId == 3002) "webm" else "m4a"
        progress.progress = 0
        progress.visibility = View.VISIBLE
        downloadBtn.isEnabled = false
        setStatus("Starting...")
        lastT = 0L; lastB = 0L; speed = 0.0
        DownloadService.start(applicationContext)
        val tmp = File(cacheDir, "yt_${System.currentTimeMillis()}").apply { mkdirs() }
        thread {
            try {
                val title = safeName(info.name)
                val finalFile: File
                if (audio) {
                    val a = YtSource.pickAudio(info, audioSuffix)
                        ?: throw IllegalStateException("No audio stream found")
                    finalFile = File(tmp, "$title.$audioSuffix")
                    YtSource.download(a.content, finalFile, onWait) { d, t -> report("Audio", d, t, 0, 100) }
                } else {
                    val plan = YtSource.plan(info, target)
                        ?: throw IllegalStateException("No suitable stream found")
                    if (plan.audio == null) {
                        finalFile = File(tmp, "$title.mp4")
                        YtSource.download(plan.video.content, finalFile, onWait) { d, t -> report("Video", d, t, 0, 100) }
                    } else {
                        val aFile = File(tmp, "a.${if (plan.webm) "webm" else "m4a"}")
                        val vFile = File(tmp, "v.${if (plan.webm) "webm" else "mp4"}")
                        YtSource.download(plan.audio.content, aFile, onWait) { d, t -> report("Audio", d, t, 0, 10) }
                        lastT = 0L; lastB = 0L
                        YtSource.download(plan.video.content, vFile, onWait) { d, t -> report("Video ${plan.height}p", d, t, 10, 85) }
                        ui.post { progress.progress = 96; setStatus("Merging video and audio...") }
                        DownloadService.update(applicationContext, "Merging video and audio...", 96)
                        finalFile = File(tmp, "$title ${plan.height}p.${if (plan.webm) "webm" else "mp4"}")
                        YtSource.mux(vFile, aFile, finalFile, plan.webm)
                        vFile.delete(); aFile.delete()
                    }
                }
                saveToDownloads(finalFile, audio)
                DownloadService.done(applicationContext, "Done: ${finalFile.name}")
                ui.post {
                    progress.progress = 100
                    setStatus("Done ✔  Download/YT/${finalFile.name}")
                }
            } catch (e: Exception) {
                ui.post { setStatus("Error: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                tmp.deleteRecursively()
                DownloadService.stop(applicationContext)
                busy = false
                ui.post { downloadBtn.isEnabled = true }
            }
        }
    }

    // ------------------------------------------------------------------ other sites (yt-dlp)
    private fun startYtDlpDownload() {
        val url = currentUrl() ?: return
        if (busy) return
        busy = true
        val audio = typeGroup.checkedRadioButtonId == 1002
        val qIdx = qualityGroup.checkedRadioButtonId - 2000
        val aIdx = audioGroup.checkedRadioButtonId - 3000
        DownloadService.start(applicationContext)
        val tmp = File(cacheDir, "dl_${System.currentTimeMillis()}").apply { mkdirs() }
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        req.addOption("-o", "${tmp.absolutePath}/%(title).120B.%(ext)s")
        req.addOption("--embed-metadata")
        req.addOption("--retries", "30")
        req.addOption("--fragment-retries", "30")
        req.addOption("--retry-sleep", "3")
        req.addOption("--socket-timeout", "30")
        if (audio) {
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", audios[aIdx])
            req.addOption("--audio-quality", "0")
            if (audios[aIdx] != "opus" && audios[aIdx] != "flac") req.addOption("--embed-thumbnail")
        } else {
            val h = curQualities.getOrNull(qIdx)?.second ?: 0
            val f = if (h == 0) "bv*+ba/b" else "bv*[height<=$h]+ba/b[height<=$h]/b"
            req.addOption("-f", f)
            req.addOption("--merge-output-format", "mp4")
        }
        progress.progress = 0
        progress.visibility = View.VISIBLE
        downloadBtn.isEnabled = false
        setStatus("Downloading...")
        val pid = UUID.randomUUID().toString()
        thread {
            try {
                YoutubeDL.getInstance().execute(req, pid) { p, eta, _ ->
                    ui.post {
                        progress.progress = p.toInt().coerceIn(0, 100)
                        setStatus("${p.toInt()}%   ·   ${eta}s left")
                    }
                    DownloadService.update(applicationContext, "${p.toInt()}%  ·  ${eta}s left", p.toInt())
                }
                val files = tmp.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
                val main = files.maxByOrNull { it.length() }
                    ?: throw IllegalStateException("No output file was created")
                saveToDownloads(main, audio)
                DownloadService.done(applicationContext, "Done: ${main.name}")
                ui.post {
                    progress.progress = 100
                    setStatus("Done ✔  Download/YT/${main.name}")
                }
            } catch (e: Exception) {
                ui.post { setStatus("Error: ${e.message}") }
            } finally {
                tmp.deleteRecursively()
                DownloadService.stop(applicationContext)
                busy = false
                ui.post { downloadBtn.isEnabled = true }
            }
        }
    }

    private fun mimeFor(name: String, audio: Boolean): String = when (name.substringAfterLast('.').lowercase()) {
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> if (audio) "audio/webm" else "video/webm"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        else -> "application/octet-stream"
    }

    private fun saveToDownloads(src: File, audio: Boolean) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, src.name)
            put(MediaStore.Downloads.MIME_TYPE, mimeFor(src.name, audio))
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/YT")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not save to Downloads")
        contentResolver.openOutputStream(uri)?.use { out ->
            src.inputStream().use { it.copyTo(out) }
        }
    }
}
