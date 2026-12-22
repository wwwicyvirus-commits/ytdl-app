package com.yt.downloader

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.net.ConnectivityManager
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
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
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
import androidx.core.view.WindowInsetsControllerCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var pal: Pal
    private lateinit var linkInput: EditText
    private lateinit var infoText: TextView
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var optionsBox: LinearLayout
    private lateinit var typeGroup: RadioGroup
    private lateinit var qualityGroup: RadioGroup
    private lateinit var audioGroup: RadioGroup
    private lateinit var downloadBtn: Button
    private lateinit var pauseBtn: Button
    private lateinit var cancelBtn: Button
    private lateinit var transportRow: LinearLayout
    private lateinit var queueBox: LinearLayout
    private lateinit var plBox: LinearLayout
    private lateinit var fetchBtn: Button
    private lateinit var library: LibraryPage
    private lateinit var settings: SettingsPage
    private var onboarding: Onboarding? = null
    private var ready = false
    private var fetching = false
    private var pendingFetch = false
    private var tab = 0
    private var savedTab = 0

    // YouTube (NewPipe) state
    private var ytMode = false
    private var ytInfo: StreamInfo? = null
    private var curTitle = ""

    // playlist state
    private var plMode = false
    private var plYt = false
    private var plItems: List<PlItem> = emptyList()
    private val plChecks = ArrayList<CheckBox>()

    private val defaultQualities: List<Pair<String, Int>>
        get() = listOf(
            T["best"] to 0, "2160p" to 2160, "1440p" to 1440, "1080p" to 1080,
            "720p" to 720, "480p" to 480, "360p" to 360, "240p" to 240
        )
    private var curQualities: List<Pair<String, Int>> = emptyList()
    private val audios = listOf("mp3", "m4a", "opus", "flac")

    // ------------------------------------------------------------------ queue model
    private class Job(
        val url: String,
        val title: String,
        var yt: Boolean,
        val audio: Boolean,
        val target: Int,
        val audioFmt: String
    ) {
        var status = 0 // 0 waiting, 1 running, 2 done, 3 failed / paused
        var info: StreamInfo? = null
        var infoAt = 0L
        var altTried = false
        var autoResume = false
        var skip = false
    }

    private val queue = ArrayList<Job>()
    private var current: Job? = null

    override fun attachBaseContext(base: Context) {
        T.init(base)
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        if (overrideConfiguration != null && baseContext != null) {
            val uiMode = overrideConfiguration.uiMode
            overrideConfiguration.setTo(baseContext.resources.configuration)
            overrideConfiguration.uiMode = uiMode
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Fonts.load(this)
        pal = AppTheme.of(this)
        savedTab = savedInstanceState?.getInt("tab") ?: 0
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.nav
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !pal.dark
            isAppearanceLightNavigationBars = !pal.dark
        }
        curQualities = defaultQualities
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            YtSource.netOk = { try { cm.activeNetwork != null } catch (e: Exception) { true } }
        } catch (_: Exception) {}
        buildUi()
        if (Prefs.onboarded(this) && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        initEngine()
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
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
            showTab(0)
            fetchInfo()
        }
    }

    private fun extractUrl(s: String): String? =
        Regex("https?://[^\\s]+").find(s)?.value

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int = 14) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    private fun mkButton(label: String, color: Int, textColor: Int): Button = Button(this).apply {
        text = label
        setTextColor(textColor)
        isAllCaps = false
        textSize = 15f
        background = rounded(color)
        layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
    }

    private fun mkRadio(t: String, id: Int) = RadioButton(this).apply {
        text = t; this.id = id; setTextColor(pal.text)
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(pal.accentTxt, pal.hint)
        )
    }

    // single-page tab switcher
    private lateinit var scroll: ScrollView
    private lateinit var navItems: List<LinearLayout>

    private fun paintNav(item: LinearLayout, on: Boolean) {
        val c = if (on) pal.accentTxt else pal.hint
        (item.getChildAt(0) as ImageView).setColorFilter(c)
        (item.getChildAt(1) as TextView).apply {
            setTextColor(c)
            setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun showTab(t: Int) {
        tab = t
        scroll.visibility = if (t == 0) View.VISIBLE else View.GONE
        library.view.visibility = if (t == 1) View.VISIBLE else View.GONE
        settings.view.visibility = if (t == 2) View.VISIBLE else View.GONE
        navItems.forEachIndexed { i, n -> paintNav(n, i == t) }
        if (t == 1) library.refresh()
    }

    private fun buildUi() {
        val outer = FrameLayout(this)
        outer.layoutDirection = if (T.fa) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(8))
        }

        scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        library = LibraryPage(this, pal)
        settings = SettingsPage(this, pal)
        val pages = FrameLayout(this)
        pages.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        pages.addView(library.view, FrameLayout.LayoutParams(-1, -1))
        pages.addView(settings.view, FrameLayout.LayoutParams(-1, -1))
        body.addView(pages, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        // bottom navigation bar (icon + label)
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(pal.nav)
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
        val items = listOf(
            navItem(R.drawable.ic_nav_download, T["download"]),
            navItem(R.drawable.ic_nav_files, T["files"]),
            navItem(R.drawable.ic_nav_settings, T["settings"])
        )
        navItems = items
        items.forEachIndexed { i, n ->
            nav.addView(n, LinearLayout.LayoutParams(0, -2, 1f))
            n.setOnClickListener { showTab(i) }
        }
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))

        // link card
        val linkCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card)
            setPadding(dp(12), dp(12), dp(12), dp(8))
        }
        linkInput = EditText(this).apply {
            hint = "https://..."
            setHintTextColor(pal.hint)
            setTextColor(pal.text)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            textDirection = View.TEXT_DIRECTION_LTR
            background = rounded(pal.bg, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        linkCard.addView(linkInput, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pasteBtn = mkButton(T["paste"], pal.neutral, pal.text)
        fetchBtn = mkButton(T["get_info"], pal.accent, pal.onAccent)
        pasteBtn.setOnClickListener { pasteClipboard() }
        fetchBtn.setOnClickListener { fetchInfo() }
        row.addView(pasteBtn); row.addView(fetchBtn)
        linkCard.addView(row)
        content.addView(TextView(this).apply {
            text = "▶  YT Downloader"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(pal.text)
        })
        content.addView(TextView(this).apply {
            text = T["app_sub"]
            textSize = 13f
            setTextColor(pal.sub)
            setPadding(0, dp(2), 0, dp(12))
        })
        content.addView(linkCard, LinearLayout.LayoutParams(-1, -2))

        infoText = TextView(this).apply {
            setTextColor(pal.text); textSize = 15f
            setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        content.addView(infoText)

        // playlist checklist
        plBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
        }
        content.addView(plBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // options card
        optionsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            visibility = View.GONE
        }
        fun label(t: String) = TextView(this).apply {
            text = t; setTextColor(pal.sub); textSize = 13f
            setPadding(0, dp(8), 0, dp(4))
        }

        optionsBox.addView(label(T["type"]))
        typeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(mkRadio(T["video"], 1001)); addView(mkRadio(T["audio_only"], 1002))
            check(1001)
        }
        optionsBox.addView(typeGroup)

        val qLabel = label(T["vq"])
        optionsBox.addView(qLabel)
        qualityGroup = RadioGroup(this)
        optionsBox.addView(qualityGroup)
        rebuildQualities(defaultQualities)

        val aLabel = label(T["af"])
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
            text = T["download"]
            setTextColor(pal.onAccent); isAllCaps = false; textSize = 16f
            background = rounded(pal.accent)
            setOnClickListener { onAddClick() }
        }
        optionsBox.addView(downloadBtn, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(12) })
        content.addView(optionsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            val r = dp(10).toFloat()
            val track = GradientDrawable().apply { cornerRadius = r; setColor(pal.neutral) }
            val fill = GradientDrawable().apply { cornerRadius = r; setColor(pal.accent) }
            val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
            progressDrawable = LayerDrawable(arrayOf<android.graphics.drawable.Drawable>(track, clip)).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
        }
        content.addView(progress, LinearLayout.LayoutParams(-1, dp(16)).apply { topMargin = dp(16) })
        statusText = TextView(this).apply {
            setTextColor(pal.sub); textSize = 13f
            gravity = Gravity.START
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        content.addView(statusText)

        // pause / resume + cancel for the running download
        transportRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        pauseBtn = mkButton(T["pause"], pal.accent, pal.onAccent)
        cancelBtn = mkButton(T["cancel"], pal.neutral, pal.text)
        pauseBtn.setOnClickListener { onPauseClick() }
        cancelBtn.setOnClickListener { requestStop(true) }
        transportRow.addView(pauseBtn)
        transportRow.addView(cancelBtn)
        content.addView(transportRow, LinearLayout.LayoutParams(-1, -2))

        queueBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(queueBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(16) })

        outer.addView(root, FrameLayout.LayoutParams(-1, -1))
        if (!Prefs.onboarded(this)) {
            val ob = Onboarding(this, pal, Prefs.step(this)) {
                onboarding?.let { outer.removeView(it.view) }
                onboarding = null
                library.refresh()
            }
            onboarding = ob
            outer.addView(ob.view, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(outer)
        showTab(savedTab.coerceIn(0, 2))
        Fonts.apply(root)
    }

    /** Called by the Settings tab. */
    fun changeSetting(theme: Int?, lang: String?) {
        if ((theme == null || theme == Prefs.theme(this)) && (lang == null || lang == Prefs.lang(this))) return
        if (dlState != DlState.IDLE || queue.any { it.status == 0 }) {
            Toast.makeText(this, T["busy_settings"], Toast.LENGTH_LONG).show()
            settings.sync()
            return
        }
        theme?.let { Prefs.setTheme(this, it) }
        lang?.let { Prefs.setLang(this, it) }
        recreate()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == LibraryPage.REQ_DELETE) library.refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LibraryPage.REQ_PERM) library.refresh()
        if (requestCode == Onboarding.REQ) onboarding?.finish()
    }

    private fun rebuildQualities(list: List<Pair<String, Int>>) {
        curQualities = list
        qualityGroup.removeAllViews()
        list.forEachIndexed { idx, (n, _) -> qualityGroup.addView(mkRadio(n, 2000 + idx)) }
        qualityGroup.check(2000)
        Fonts.apply(qualityGroup)
    }

    /** YouTube (NewPipe) can only give M4A/OPUS without conversion, so MP3/FLAC are hidden. */
    private fun applyAudioMode(yt: Boolean) {
        audioGroup.findViewById<View>(3000)?.visibility = if (yt) View.GONE else View.VISIBLE
        audioGroup.findViewById<View>(3003)?.visibility = if (yt) View.GONE else View.VISIBLE
        audioGroup.check(if (yt) 3001 else 3000)
    }

    private fun initEngine() {
        setStatus(T["preparing"])
        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                ready = true
                ui.post {
                    setStatus(T["ready"])
                    if (pendingFetch) { pendingFetch = false; fetchInfo() }
                }
                // update yt-dlp in background (best effort)
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                } catch (_: Exception) {}
            } catch (e: Exception) {
                ui.post { setStatus(String.format(T["startup_err"], e.message ?: "")) }
            }
        }
    }

    /** Turns a long technical error into one short line with the fix. */
    private fun friendly(e: Throwable): String {
        var m = ""
        var t: Throwable? = e
        var n = 0
        while (t != null && n < 5) {
            m += " " + (t.message ?: "") + " " + t.javaClass.simpleName
            t = t.cause
            n++
        }
        val l = m.lowercase()
        return when {
            "html document" in l || "expected json" in l -> T["err_html"]
            "sign in" in l || "login_required" in l || "not a bot" in l || "blocked" in l -> T["err_bot"]
            "unknownhost" in l || "unable to resolve" in l || "timeout" in l ||
                "failed to connect" in l || "connection" in l || "ssl" in l -> T["err_net"]
            "age" in l && "restrict" in l -> T["err_age"]
            "private" in l || "unavailable" in l || "removed" in l || "not available" in l -> T["err_unavail"]
            else -> T["err_generic"]
        }
    }

    private fun setStatus(s: String) { statusText.text = s }

    private fun pasteClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val url = extractUrl(t)
        if (url == null) {
            Toast.makeText(this, T["no_link_clip"], Toast.LENGTH_SHORT).show()
        } else {
            linkInput.setText(url)
            fetchInfo()
        }
    }

    private fun currentUrl(): String? = extractUrl(linkInput.text.toString())

    private fun fmtDur(sec: Long): String =
        if (sec <= 0) "" else String.format(Locale.US, " (%d:%02d)", sec / 60, sec % 60)

    private val plRegex = Regex("playlist|/sets/|[?&]list=|/album/")

    private fun fetchInfo() {
        val url = currentUrl()
        if (url == null) { Toast.makeText(this, T["invalid_link"], Toast.LENGTH_SHORT).show(); return }
        if (fetching) return
        val yt = YtSource.isYoutube(url)
        if (!yt && !ready) {
            pendingFetch = true
            setStatus(T["wait_engine"])
            return
        }
        fetching = true
        infoText.text = ""
        optionsBox.visibility = View.GONE
        plBox.visibility = View.GONE
        setStatus(T["fetching"])
        thread {
            try {
                if (yt && YtSource.isPlaylistUrl(url)) {
                    YtSource.init()
                    val (name, items) = YtSource.playlist(url)
                    if (items.isEmpty()) throw IllegalStateException(T["pl_empty"])
                    ui.post { showPlaylist(name, items, true) }
                } else if (yt) {
                    var np: StreamInfo? = null
                    try {
                        YtSource.init()
                        np = YtSource.fetch(url)
                    } catch (e: Exception) {
                        // NewPipe failed (YouTube changed something): try yt-dlp, which updates itself
                        ui.post { setStatus(T["fallback"]) }
                        var w = 0
                        while (!ready && w < 40) { Thread.sleep(500); w++ }
                        if (!ready) throw e
                        try { fetchViaYtDlp(url) } catch (e2: Exception) {
                            throw IllegalStateException((e.message ?: "") + "\n" + (e2.message ?: ""))
                        }
                    }
                    val info = np
                    if (info != null) {
                    val hs = YtSource.heights(info)
                    ui.post {
                        plMode = false
                        ytInfo = info
                        curTitle = info.name ?: ""
                        ytMode = true
                        rebuildQualities(listOf(T["best"] to 0) + hs.map { "${it}p" to it })
                        applyAudioMode(true)
                        infoText.text = "${info.name}${fmtDur(info.duration)}"
                        optionsBox.visibility = View.VISIBLE
                        setStatus(T["choose_q"])
                        updateButtons()
                    }
                    }
                } else {
                    var listed: List<PlItem> = emptyList()
                    if (plRegex.containsMatchIn(url)) {
                        try { listed = listNonYoutube(url) } catch (_: Exception) {}
                    }
                    if (listed.size > 1) {
                        ui.post { showPlaylist(url.substringAfter("//").take(60), listed, false) }
                    } else {
                        fetchViaYtDlp(url)
                    }
                }
            } catch (e: Exception) {
                ui.post { setStatus(String.format(T["error"], friendly(e))) }
            } finally {
                fetching = false
            }
        }
    }

    /** Single-video info through yt-dlp (other sites, and YouTube fallback). Runs on a worker thread. */
    private fun fetchViaYtDlp(url: String) {
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        val info = YoutubeDL.getInstance().getInfo(req)
        val dur = info.duration.toLong()
        ui.post {
            plMode = false
            ytInfo = null
            curTitle = info.title ?: ""
            ytMode = false
            rebuildQualities(defaultQualities)
            applyAudioMode(false)
            infoText.text = "${info.title}${fmtDur(dur)}"
            optionsBox.visibility = View.VISIBLE
            setStatus(T["choose_q"])
            updateButtons()
        }
    }

    private fun listNonYoutube(url: String): List<PlItem> {
        val req = YoutubeDLRequest(url)
        req.addOption("--flat-playlist")
        req.addOption("--yes-playlist")
        req.addOption("--playlist-end", "300")
        req.addOption("--print", "%(title)s\t%(url)s")
        val out = YoutubeDL.getInstance().execute(req).out
        val res = ArrayList<PlItem>()
        for (line in out.lines()) {
            val parts = line.split("\t")
            if (parts.size >= 2 && parts[1].startsWith("http")) res.add(PlItem(parts[1].trim(), parts[0].trim(), 0L))
        }
        return res
    }

    // ------------------------------------------------------------------ playlist UI
    private fun checkedCount() = plChecks.count { it.isChecked }

    private fun showPlaylist(name: String, items: List<PlItem>, yt: Boolean) {
        plMode = true
        plYt = yt
        plItems = items
        ytMode = yt
        ytInfo = null
        rebuildQualities(
            if (yt) listOf(T["best"] to 0) + listOf(2160, 1440, 1080, 720, 480, 360, 240).map { "${it}p" to it }
            else defaultQualities
        )
        applyAudioMode(yt)
        infoText.text = String.format(Locale.US, T["pl_head"], name, items.size)
        plBox.removeAllViews()
        plChecks.clear()
        val toggle = Button(this).apply {
            text = T["select_none"]
            isAllCaps = false; textSize = 13f; setTextColor(pal.text)
            background = rounded(pal.neutral, 10)
        }
        toggle.setOnClickListener {
            val target = plChecks.any { !it.isChecked }
            plChecks.forEach { it.isChecked = target }
            toggle.text = if (target) T["select_none"] else T["select_all"]
            updateButtons()
        }
        plBox.addView(toggle, LinearLayout.LayoutParams(-1, dp(40)).apply { bottomMargin = dp(6) })
        items.forEach { it0 ->
            val cb = CheckBox(this).apply {
                text = it0.title.ifEmpty { it0.url } + fmtDur(it0.dur)
                setTextColor(pal.text); textSize = 14f
                isChecked = true
                buttonTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(pal.accentTxt, pal.hint)
                )
                setOnCheckedChangeListener { _, _ -> updateButtons() }
            }
            plChecks.add(cb)
            plBox.addView(cb)
        }
        Fonts.apply(plBox)
        plBox.visibility = View.VISIBLE
        optionsBox.visibility = View.VISIBLE
        setStatus(T["choose_pl"])
        updateButtons()
    }

    // ------------------------------------------------------------------ queue + download control
    private enum class DlState { IDLE, RUNNING, PAUSED }

    private var dlState = DlState.IDLE
    @Volatile private var pauseReq = false
    @Volatile private var cancelReq = false
    @Volatile private var currentPid: String? = null
    @Volatile private var serviceOn = false
    private var workDirCur: File? = null
    private val shouldStop: () -> Boolean = { pauseReq || cancelReq }

    private fun updateButtons() {
        val idle = dlState == DlState.IDLE
        downloadBtn.text = if (plMode) {
            (if (idle) T["dl_sel"] else T["q_sel"]) + " (" + checkedCount() + ")"
        } else {
            if (idle) T["download"] else T["add_queue"]
        }
        pauseBtn.text = if (dlState == DlState.PAUSED) T["resume"] else T["pause"]
        val stopping = dlState == DlState.RUNNING && (pauseReq || cancelReq)
        pauseBtn.isEnabled = !stopping
        cancelBtn.isEnabled = !stopping
        transportRow.visibility = if (idle) View.GONE else View.VISIBLE
        Fonts.apply(transportRow)
        Fonts.apply(downloadBtn)
    }

    private fun renderQueue() {
        queueBox.removeAllViews()
        val shown = queue.filter { it.status != 1 }
        if (shown.isEmpty()) return
        queueBox.addView(TextView(this).apply {
            text = T["queue"]; setTextColor(pal.sub); textSize = 13f
            setPadding(dp(4), dp(8), dp(4), dp(6))
        })
        for (j in shown) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(pal.card, 12)
                setPadding(dp(12), dp(8), dp(4), dp(8))
            }
            row.addView(TextView(this).apply {
                text = when (j.status) { 0 -> "⏳"; 1 -> "⬇"; 2 -> "✔"; else -> "⚠" }
                textSize = 15f
                setTextColor(if (j.status == 2) pal.accentTxt else pal.text)
                setPadding(0, 0, dp(10), 0)
            })
            row.addView(TextView(this).apply {
                text = j.title.ifEmpty { j.url }
                setTextColor(if (j.status == 2) pal.sub else pal.text); textSize = 14f
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = "✕"; textSize = 16f; setTextColor(pal.sub)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener { removeJob(j) }
            })
            queueBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        if (queue.any { it.status == 2 }) {
            queueBox.addView(TextView(this).apply {
                text = T["clear_done"]; setTextColor(pal.accentTxt); textSize = 13f
                setPadding(dp(4), dp(6), dp(4), dp(6))
                setOnClickListener { queue.removeAll { it.status == 2 }; renderQueue() }
            })
        }
        Fonts.apply(queueBox)
    }

    private fun removeJob(j: Job) {
        if (j === current) requestStop(true)
        else { queue.remove(j); renderQueue(); updateButtons() }
    }

    private fun newJob(url: String, title: String, yt: Boolean): Job {
        val audio = typeGroup.checkedRadioButtonId == 1002
        val target = curQualities.getOrNull(qualityGroup.checkedRadioButtonId - 2000)?.second ?: 0
        val aIdx = (audioGroup.checkedRadioButtonId - 3000).coerceIn(0, audios.size - 1)
        return Job(url, title, yt, audio, target, audios[aIdx])
    }

    private fun onAddClick() {
        var added = 0
        if (plMode) {
            plItems.forEachIndexed { i, it0 ->
                if (plChecks.getOrNull(i)?.isChecked == true) {
                    queue.add(newJob(it0.url, it0.title, plYt))
                    added++
                }
            }
            if (added == 0) { Toast.makeText(this, T["nothing_sel"], Toast.LENGTH_SHORT).show(); return }
        } else {
            val url = currentUrl() ?: return
            val j = newJob(url, curTitle, ytMode && ytInfo != null)
            if (j.yt) { j.info = ytInfo; j.infoAt = System.currentTimeMillis() }
            queue.add(j)
            added = 1
        }
        renderQueue()
        if (dlState == DlState.IDLE) startNext()
        else Toast.makeText(this, T["added"], Toast.LENGTH_SHORT).show()
        updateButtons()
    }

    private fun onPauseClick() {
        if (dlState == DlState.RUNNING) requestStop(false)
        else if (dlState == DlState.PAUSED) current?.let { runJob(it) }
    }

    private fun startNext() {
        if (dlState != DlState.IDLE) return
        val j = queue.firstOrNull { it.status == 0 } ?: return
        runJob(j)
    }

    private fun runJob(j: Job) {
        current = j
        j.status = 1
        renderQueue()
        if (j.yt) startYtDownload(j) else startYtDlpDownload(j)
    }

    private fun requestStop(cancel: Boolean) {
        if (dlState == DlState.RUNNING) {
            if (cancel) cancelReq = true else pauseReq = true
            updateButtons()
            setStatus(if (cancel) T["cancelling"] else T["pausing"])
            currentPid?.let {
                try { YoutubeDL.getInstance().destroyProcessById(it) } catch (_: Exception) {}
            }
        } else if (dlState == DlState.PAUSED && cancel) {
            workDirCur?.deleteRecursively()
            workDirCur = null
            current?.let { queue.remove(it) }
            current = null
            dlState = DlState.IDLE
            progress.progress = 0
            progress.visibility = View.GONE
            setStatus(T["cancelled"])
            renderQueue()
            updateButtons()
            startNext()
        }
    }

    /** Partial files live here, so a paused (or failed) download can continue from where it stopped. */
    private fun workDir(key: String): File =
        File(filesDir, "work/${Integer.toHexString(key.hashCode())}").apply { mkdirs() }

    private fun beginRun(dir: File) {
        val resuming = dlState == DlState.PAUSED
        dlState = DlState.RUNNING
        pauseReq = false
        cancelReq = false
        workDirCur = dir
        if (!resuming) progress.progress = 0
        progress.visibility = View.VISIBLE
        updateButtons()
        lastT = 0L; lastB = 0L; speed = 0.0
        if (!serviceOn) {
            try { DownloadService.start(applicationContext); serviceOn = true } catch (_: Exception) {}
        }
    }

    private fun endRun(job: Job, finished: Boolean, dir: File) {
        val cancelled = cancelReq
        if (finished || cancelled) dir.deleteRecursively()
        val more = job.autoResume ||
            ((finished || cancelled || job.skip) && queue.any { it !== job && it.status == 0 })
        if (!more) {
            DownloadService.stop(applicationContext)
            serviceOn = false
        }
        ui.post {
            if (finished || cancelled) {
                if (finished) job.status = 2 else queue.remove(job)
                current = null
                dlState = DlState.IDLE
                if (cancelled) {
                    progress.visibility = View.GONE
                    setStatus(T["cancelled"])
                }
                renderQueue()
                updateButtons()
                startNext()
            } else {
                job.status = 3
                dlState = DlState.PAUSED
                renderQueue()
                updateButtons()
                if (job.autoResume) {
                    // switched to the other engine: carry on by itself
                    job.autoResume = false
                    runJob(job)
                } else if (job.skip) {
                    // this video can never download (private / removed / age): go on with the next one
                    job.skip = false
                    current = null
                    dlState = DlState.IDLE
                    renderQueue()
                    updateButtons()
                    startNext()
                }
            }
        }
    }

    /** Decide what a failure means: other engine, skip this video, or stop and show a short message. */
    private fun onFail(job: Job, e: Exception) {
        val msg = friendly(e)
        if (job.yt && !job.altTried && ready && msg != T["err_net"]) {
            job.altTried = true
            job.yt = false
            job.autoResume = true
            ui.post { setStatus(T["fallback"]) }
            return
        }
        if (msg == T["err_unavail"] || msg == T["err_age"]) job.skip = true
        ui.post {
            setStatus(String.format(if (job.skip) T["error"] else T["err_retry"], msg))
        }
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
        val sp = String.format(Locale.US, "%.1f", speed / 1048576.0)
        ui.post {
            progress.progress = overall
            setStatus("$label $pct%   ·   $sp MB/s")
        }
        DownloadService.update(applicationContext, "$label $pct%  ·  $sp MB/s", overall)
    }

    private fun safeName(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), " ").replace(Regex("\\s+"), " ").trim().take(100)
            .ifEmpty { "video" }

    private fun pausedMsg() = ui.post { if (!cancelReq) setStatus(T["paused"]) }

    private fun ytFiles(info: StreamInfo, job: Job, dir: File): File {
        val audioSuffix = if (job.audioFmt == "opus") "webm" else "m4a"
        val title = safeName(info.name ?: job.title)
        val lblA = T["audio_l"]
        val lblV = T["video_l"]
        if (job.audio) {
            val a = YtSource.pickAudio(info, audioSuffix)
                ?: throw IllegalStateException(T["no_audio"])
            val f = File(dir, "$title.$audioSuffix")
            YtSource.download(a.content, f, onWait, shouldStop) { d, t -> report(lblA, d, t, 0, 100) }
            return f
        }
        val plan = YtSource.plan(info, job.target)
            ?: throw IllegalStateException(T["no_stream"])
        if (plan.audio == null) {
            val f = File(dir, "$title.mp4")
            YtSource.download(plan.video.content, f, onWait, shouldStop) { d, t -> report(lblV, d, t, 0, 100) }
            return f
        }
        val aFile = File(dir, "a.${if (plan.webm) "webm" else "m4a"}")
        val vFile = File(dir, "v.${if (plan.webm) "webm" else "mp4"}")
        YtSource.download(plan.audio.content, aFile, onWait, shouldStop) { d, t -> report(lblA, d, t, 0, 10) }
        lastT = 0L; lastB = 0L
        YtSource.download(plan.video.content, vFile, onWait, shouldStop) { d, t -> report("$lblV ${plan.height}p", d, t, 10, 85) }
        ui.post { progress.progress = 96; setStatus(T["merging"]) }
        DownloadService.update(applicationContext, T["merging"], 96)
        val f = File(dir, "$title ${plan.height}p.${if (plan.webm) "webm" else "mp4"}")
        YtSource.mux(vFile, aFile, f, plan.webm)
        return f
    }

    private fun startYtDownload(job: Job) {
        val url = job.url
        val audioSuffix = if (job.audioFmt == "opus") "webm" else "m4a"
        val dir = workDir("yt|$url|${job.audio}|${job.target}|$audioSuffix")
        beginRun(dir)
        setStatus(T["starting"])
        thread {
            var finished = false
            try {
                // stream links expire after a few hours, so refresh them when stale
                val cur = job.info
                var info: StreamInfo =
                    if (cur == null || System.currentTimeMillis() - job.infoAt > 30 * 60 * 1000L) {
                        val n = YtSource.fetch(url)
                        job.info = n
                        job.infoAt = System.currentTimeMillis()
                        n
                    } else cur
                var out: File? = null
                var tries = 0
                while (out == null) {
                    try {
                        out = ytFiles(info, job, dir)
                    } catch (e: LinkExpiredException) {
                        tries++
                        if (tries > 3) throw e
                        ui.post { setStatus(T["refresh_link"]) }
                        info = YtSource.fetch(url)
                        job.info = info
                        job.infoAt = System.currentTimeMillis()
                    }
                }
                val finalFile: File = out ?: throw IllegalStateException(T["no_output"])
                saveToDownloads(finalFile, job.audio)
                DownloadService.done(applicationContext, finalFile.name)
                finished = true
                ui.post {
                    progress.progress = 100
                    setStatus(String.format(T["done"], "Download/YT/${finalFile.name}"))
                }
            } catch (e: StopException) {
                pausedMsg()
            } catch (e: Exception) {
                if (pauseReq || cancelReq) pausedMsg() else onFail(job, e)
            } finally {
                endRun(job, finished, dir)
            }
        }
    }

    // ------------------------------------------------------------------ other sites (yt-dlp)
    private fun startYtDlpDownload(job: Job) {
        val url = job.url
        val audio = job.audio
        val h = job.target
        val fmt = job.audioFmt
        val dir = workDir("dl|$url|$audio|$h|$fmt")
        beginRun(dir)
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        req.addOption("-o", "${dir.absolutePath}/%(title).120B.%(ext)s")
        req.addOption("--embed-metadata")
        req.addOption("--retries", "30")
        req.addOption("--fragment-retries", "30")
        req.addOption("--retry-sleep", "3")
        req.addOption("--socket-timeout", "30")
        req.addOption("--continue")
        if (audio) {
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", fmt)
            req.addOption("--audio-quality", "0")
            if (fmt != "opus" && fmt != "flac") req.addOption("--embed-thumbnail")
        } else {
            val f = if (h == 0) "bv*+ba/b" else "bv*[height<=$h]+ba/b[height<=$h]/b"
            req.addOption("-f", f)
            req.addOption("--merge-output-format", "mp4")
        }
        setStatus(T["starting"])
        val pid = UUID.randomUUID().toString()
        currentPid = pid
        val left = T["sec_left"]
        thread {
            var finished = false
            try {
                YoutubeDL.getInstance().execute(req, pid) { p, eta, _ ->
                    ui.post {
                        progress.progress = p.toInt().coerceIn(0, 100)
                        setStatus("${p.toInt()}%   ·   ${eta}$left")
                    }
                    DownloadService.update(applicationContext, "${p.toInt()}%  ·  ${eta}$left", p.toInt())
                }
                if (pauseReq || cancelReq) throw StopException()
                val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
                val main = files.maxByOrNull { it.length() }
                    ?: throw IllegalStateException(T["no_output"])
                saveToDownloads(main, audio)
                DownloadService.done(applicationContext, main.name)
                finished = true
                ui.post {
                    progress.progress = 100
                    setStatus(String.format(T["done"], "Download/YT/${main.name}"))
                }
            } catch (e: StopException) {
                pausedMsg()
            } catch (e: Exception) {
                if (pauseReq || cancelReq) pausedMsg() else onFail(job, e)
            } finally {
                currentPid = null
                endRun(job, finished, dir)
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
            ?: throw IllegalStateException(T["save_fail"])
        contentResolver.openOutputStream(uri)?.use { out ->
            src.inputStream().use { it.copyTo(out) }
        }
    }
}
