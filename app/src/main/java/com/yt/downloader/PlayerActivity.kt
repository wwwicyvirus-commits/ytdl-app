package com.yt.downloader

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Plays a downloaded video or song (with next/previous inside the same list). */
class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        val uris = intent.getStringArrayListExtra("uris") ?: arrayListOf()
        val names = intent.getStringArrayListExtra("names") ?: arrayListOf()
        val index = intent.getIntExtra("index", 0)
        val video = intent.getBooleanExtra("video", true)
        if (uris.isEmpty()) { finish(); return }

        val view = PlayerView(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        setContentView(view)

        if (video) {
            view.controllerShowTimeoutMs = 3500
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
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
        p.setMediaItems(items, index.coerceIn(0, items.size - 1), 0L)
        p.prepare()
        p.playWhenReady = true
        player = p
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
