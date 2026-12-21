package com.yt.downloader

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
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

/** Plays a downloaded video or song (with next/previous inside the same list). */
class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private var fsBtn: ImageButton? = null
    private var fullscreen = false
    private var autoTried = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = intent.getStringArrayListExtra("uris") ?: arrayListOf()
        val names = intent.getStringArrayListExtra("names") ?: arrayListOf()
        val index = intent.getIntExtra("index", 0)
        val video = intent.getBooleanExtra("video", true)
        if (uris.isEmpty()) { finish(); return }

        val view = PlayerView(this).apply { setBackgroundColor(Color.BLACK) }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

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
