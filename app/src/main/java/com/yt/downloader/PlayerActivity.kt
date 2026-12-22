package com.yt.downloader

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Touch layer for the video player.
 *  - vertical swipe, left half  : brightness
 *  - vertical swipe, right half : volume
 *  - horizontal swipe           : seek
 *  - double tap left / right    : -10s / +10s
 * Taps and the bottom control bar keep working normally.
 */
class GestureFrame(c: Context, private val host: PlayerActivity) : FrameLayout(c) {

    private val slop = ViewConfiguration.get(c).scaledTouchSlop * 2
    private var sx = 0f
    private var sy = 0f
    private var mode = 0 // 0 none, 1 brightness, 2 volume, 3 seek
    private var ignore = false

    private val detector = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (!host.gesturesOn || e.y > height - host.dp(110)) return false
            val third = width / 3f
            if (e.x < third) host.seekBy(-10_000L)
            else if (e.x > 2 * third) host.seekBy(10_000L)
            return true
        }
    })

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        detector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!host.gesturesOn) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                sx = ev.x
                sy = ev.y
                mode = 0
                // the bottom area holds the seek bar, leave it alone
                ignore = ev.y > height - host.dp(110)
            }
            MotionEvent.ACTION_MOVE -> if (!ignore && mode == 0) {
                val dx = ev.x - sx
                val dy = ev.y - sy
                if (abs(dx) > slop || abs(dy) > slop) {
                    mode = if (abs(dy) > abs(dx)) {
                        if (sx < width / 2f) 1 else 2
                    } else 3
                    host.gestureStart(mode)
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (mode == 0) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE ->
                host.gestureMove(mode, (ev.x - sx) / width, (ev.y - sy) / height)
            MotionEvent.ACTION_UP -> { host.gestureEnd(mode, true); mode = 0 }
            MotionEvent.ACTION_CANCEL -> { host.gestureEnd(mode, false); mode = 0 }
        }
        return true
    }
}

/** Plays a downloaded video or song (with next/previous inside the same list). */
class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private var fsBtn: ImageButton? = null
    private var indicator: TextView? = null
    private val ui = Handler(Looper.getMainLooper())
    private val hideIndicator = Runnable { indicator?.visibility = View.GONE }
    private var fullscreen = false
    private var autoTried = false

    var gesturesOn = false

    // gesture state
    private var baseVol = 0f
    private var baseBright = 0.5f
    private var basePos = 0L
    private var seekTarget = 0L
    private lateinit var audio: AudioManager

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        T.init(this)
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val uris = intent.getStringArrayListExtra("uris") ?: arrayListOf()
        val names = intent.getStringArrayListExtra("names") ?: arrayListOf()
        val index = intent.getIntExtra("index", 0)
        val video = intent.getBooleanExtra("video", true)
        if (uris.isEmpty()) { finish(); return }

        val view = PlayerView(this).apply { setBackgroundColor(Color.BLACK) }
        val root = GestureFrame(this, this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        gesturesOn = video

        val ind = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#B3000000"))
            }
            visibility = View.GONE
        }
        indicator = ind
        root.addView(ind, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        if (video) {
            window.statusBarColor = Color.BLACK
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            view.controllerShowTimeoutMs = 3500
            val btn = ImageButton(this).apply {
                setImageResource(R.drawable.ic_fs_enter)
                setColorFilter(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#66000000"))
                }
                setOnClickListener { setFullscreen(!fullscreen) }
            }
            fsBtn = btn
            root.addView(
                btn,
                FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply {
                    setMargins(0, dp(14), dp(14), 0)
                }
            )
            view.setControllerVisibilityListener(object : PlayerView.ControllerVisibilityListener {
                override fun onVisibilityChanged(visibility: Int) {
                    btn.visibility = if (visibility == View.VISIBLE) View.VISIBLE else View.GONE
                }
            })
        } else {
            // music: keep the controls on screen all the time
            view.controllerShowTimeoutMs = 0
            view.controllerHideOnTouch = false
            view.setShowShuffleButton(true)
        }

        val items = uris.mapIndexed { i, u ->
            MediaItem.Builder()
                .setUri(u)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(names.getOrNull(i) ?: "").build())
                .build()
        }
        val p = ExoPlayer.Builder(this).build()
        view.player = p
        if (video) {
            // wide videos go fullscreen (landscape) automatically the first time
            p.addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (!autoTried && videoSize.width > videoSize.height) {
                        autoTried = true
                        setFullscreen(true)
                    }
                }
            })
        }
        p.setMediaItems(items, index.coerceIn(0, items.size - 1), 0L)
        p.prepare()
        p.playWhenReady = true
        player = p
    }

    // ---------------------------------------------------------------- gestures
    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    private fun show(text: String) {
        indicator?.let {
            it.text = text
            it.visibility = View.VISIBLE
        }
        ui.removeCallbacks(hideIndicator)
    }

    private fun hideSoon() {
        ui.removeCallbacks(hideIndicator)
        ui.postDelayed(hideIndicator, 700)
    }

    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val dur = if (p.duration > 0) p.duration else Long.MAX_VALUE
        p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, dur))
        show(if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s")
        hideSoon()
    }

    fun gestureStart(mode: Int) {
        when (mode) {
            1 -> {
                val b = window.attributes.screenBrightness
                baseBright = if (b >= 0f) b else try {
                    Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
                } catch (e: Exception) { 0.5f }
            }
            2 -> {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                baseVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
            }
            3 -> {
                basePos = player?.currentPosition ?: 0L
                seekTarget = basePos
            }
        }
    }

    fun gestureMove(mode: Int, fx: Float, fy: Float) {
        when (mode) {
            1 -> {
                val v = (baseBright - fy * 1.3f).coerceIn(0.02f, 1f)
                val lp = window.attributes
                lp.screenBrightness = v
                window.attributes = lp
                show("${T["brightness"]}  ${(v * 100).roundToInt()}%")
            }
            2 -> {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val f = (baseVol - fy * 1.3f).coerceIn(0f, 1f)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (f * max).roundToInt(), 0)
                show("${T["volume"]}  ${(f * 100).roundToInt()}%")
            }
            3 -> {
                val p = player ?: return
                val dur = if (p.duration > 0) p.duration else Long.MAX_VALUE
                val delta = (fx * 120_000f).toLong()
                seekTarget = (basePos + delta).coerceIn(0L, dur)
                val d = seekTarget - basePos
                show("${if (d >= 0) "+" else "-"}${abs(d) / 1000}s   ·   ${fmt(seekTarget)}")
            }
        }
    }

    fun gestureEnd(mode: Int, ok: Boolean) {
        if (mode == 3 && ok) player?.seekTo(seekTarget)
        hideSoon()
    }

    // ---------------------------------------------------------------- fullscreen
    private fun setFullscreen(on: Boolean) {
        fullscreen = on
        requestedOrientation = if (on) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        WindowCompat.setDecorFitsSystemWindows(window, !on)
        val c = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
        fsBtn?.setImageResource(if (on) R.drawable.ic_fs_exit else R.drawable.ic_fs_enter)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (fullscreen) setFullscreen(false) else super.onBackPressed()
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        ui.removeCallbacks(hideIndicator)
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        fun open(c: Context, uris: List<String>, names: List<String>, index: Int, video: Boolean) {
            c.startActivity(
                Intent(c, PlayerActivity::class.java)
                    .putStringArrayListExtra("uris", ArrayList(uris))
                    .putStringArrayListExtra("names", ArrayList(names))
                    .putExtra("index", index)
                    .putExtra("video", video)
            )
        }
    }
}
