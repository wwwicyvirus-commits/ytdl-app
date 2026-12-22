package com.yt.downloader

import android.Manifest
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

/** "Fileha" tab: lists what was downloaded into Download/YT and plays it. */
class LibraryPage(private val act: AppCompatActivity, private val pal: Pal) {

    companion object {
        const val REQ_DELETE = 77
        const val REQ_PERM = 2
    }

    class Item(val uri: Uri, val name: String, val mime: String, val size: Long, val durMs: Long) {
        val isVideo get() = mime.startsWith("video/")
        val isAudio get() = mime.startsWith("audio/")
    }

    private val accent = pal.accentTxt
    private val gray = pal.neutral
    private val card = pal.card
    private val textC = pal.text
    private val sub = pal.sub

    private var all: List<Item> = emptyList()
    private var shown: List<Item> = emptyList()
    private var filter = 0 // 0 = all, 1 = video, 2 = audio

    val view = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val list = ListView(act)
    private val empty = TextView(act)
    private val permBtn = Button(act)
    private val filterBtns = ArrayList<Button>()

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int = 14) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = shown[position]
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(card)
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            row.addView(TextView(act).apply {
                text = (if (item.isVideo) "\uD83C\uDFAC  " else "\uD83C\uDFB5  ") + item.name.substringBeforeLast('.')
                setTextColor(textC); textSize = 15f; maxLines = 2
            })
            row.addView(TextView(act).apply {
                text = info(item); setTextColor(sub); textSize = 12f
                setPadding(0, dp(3), 0, 0)
            })
            val wrap = LinearLayout(act).apply { setPadding(0, dp(4), 0, dp(4)) }
            wrap.addView(row, LinearLayout.LayoutParams(-1, -2))
            Fonts.apply(wrap)
            return wrap
        }
    }

    private fun info(i: Item): String {
        val parts = ArrayList<String>()
        parts.add(if (i.isVideo) T["video"] else T["audio"])
        parts.add(String.format(java.util.Locale.US, "%.1f MB", i.size / 1048576.0))
        if (i.durMs > 0) {
            val s = i.durMs / 1000
            parts.add(String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60))
        }
        return parts.joinToString("  \u00B7  ")
    }

    init {
        view.addView(TextView(act).apply {
            text = T["files"]
            textSize = 24f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(textC)
            setPadding(0, 0, 0, dp(10))
        })
        val bar = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(T["all"], T["video"], T["audio"]).forEachIndexed { idx, label ->
            val b = Button(act).apply {
                text = label; isAllCaps = false; setTextColor(pal.text); textSize = 14f
                setOnClickListener { filter = idx; applyFilter() }
            }
            filterBtns.add(b)
            bar.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(6)) })
        }
        view.addView(bar, LinearLayout.LayoutParams(-1, -2))

        permBtn.apply {
            text = T["perm_btn"]
            isAllCaps = false; setTextColor(pal.text); textSize = 13f
            background = rounded(gray)
            visibility = View.GONE
            setOnClickListener { act.requestPermissions(perms(), REQ_PERM) }
        }
        view.addView(permBtn, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(6) })

        empty.apply {
            text = T["nothing"]
            setTextColor(sub); textSize = 14f
            setPadding(dp(8), dp(24), dp(8), 0)
            visibility = View.GONE
        }
        view.addView(empty)

        list.apply {
            divider = null
            dividerHeight = 0
            this.adapter = this@LibraryPage.adapter
            setOnItemClickListener { _, _, pos, _ -> play(shown[pos]) }
            setOnItemLongClickListener { _, _, pos, _ -> options(shown[pos]); true }
        }
        view.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        styleFilters()
        Fonts.apply(view)
    }

    private fun perms(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        else
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    private fun hasPerm() = perms().all { act.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun styleFilters() {
        filterBtns.forEachIndexed { i, b ->
            val on = i == filter
            b.background = if (on) rounded(pal.neutral, 20) else null
            b.setTextColor(if (on) accent else sub)
        }
    }

    fun refresh() {
        permBtn.visibility = if (hasPerm()) View.GONE else View.VISIBLE
        thread {
            val items = try { query() } catch (e: Exception) { emptyList() }
            act.runOnUiThread { all = items; applyFilter() }
        }
    }

    private fun applyFilter() {
        shown = when (filter) {
            1 -> all.filter { it.isVideo }
            2 -> all.filter { it.isAudio }
            else -> all
        }
        styleFilters()
        adapter.notifyDataSetChanged()
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun query(): List<Item> {
        val out = ArrayList<Item>()
        val coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DURATION
        )
        val sel = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("Download/YT%")
        act.contentResolver.query(coll, proj, sel, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val mime = c.getString(2) ?: ""
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                out.add(
                    Item(
                        ContentUris.withAppendedId(coll, c.getLong(0)),
                        c.getString(1) ?: "?",
                        mime,
                        c.getLong(3),
                        if (c.isNull(4)) 0L else c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    private fun play(item: Item) {
        val same = shown.filter { it.isVideo == item.isVideo }
        PlayerActivity.open(
            act,
            same.map { it.uri.toString() },
            same.map { it.name.substringBeforeLast('.') },
            same.indexOf(item).coerceAtLeast(0),
            item.isVideo
        )
    }

    private fun options(item: Item) {
        AlertDialog.Builder(act)
            .setTitle(item.name.substringBeforeLast('.'))
            .setItems(arrayOf(T["share"], T["delete"])) { _, which ->
                if (which == 0) share(item) else delete(item)
            }
            .show()
    }

    private fun share(item: Item) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = item.mime
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        act.startActivity(Intent.createChooser(i, T["share"]))
    }

    private fun delete(item: Item) {
        try {
            val n = act.contentResolver.delete(item.uri, null, null)
            if (n > 0) refresh() else Toast.makeText(act, T["cant_delete"], Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 30) {
                val pi = MediaStore.createDeleteRequest(act.contentResolver, listOf(item.uri))
                act.startIntentSenderForResult(pi.intentSender, REQ_DELETE, null, 0, 0, 0)
            } else {
                Toast.makeText(act, T["cant_delete"], Toast.LENGTH_SHORT).show()
            }
        }
    }
}
