package com.yt.downloader

import android.Manifest
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** First run: language -> welcome -> permissions. */
class Onboarding(
    private val act: MainActivity,
    private val pal: Pal,
    private var step: Int,
    private val onDone: () -> Unit
) {
    val view = FrameLayout(act)

    init {
        view.setBackgroundColor(pal.bg)
        view.isClickable = true
        show()
    }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun big(label: String, fill: Int, textColor: Int, onClick: () -> Unit) = Button(act).apply {
        text = label; isAllCaps = false; textSize = 17f
        setTextColor(textColor)
        background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(16).toFloat() }
        setOnClickListener { onClick() }
    }

    private fun add(col: LinearLayout, b: Button) {
        col.addView(b, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(12) })
    }

    private fun title(t: String) = TextView(act).apply {
        text = t; textSize = 28f; setTypeface(null, Typeface.BOLD)
        setTextColor(pal.text); gravity = Gravity.CENTER
        setPadding(0, 0, 0, dp(16))
    }

    private fun body(t: String) = TextView(act).apply {
        text = t; textSize = 16f; setTextColor(pal.sub); gravity = Gravity.CENTER
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun permCard(t: String, d: String) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(pal.card); cornerRadius = dp(14).toFloat() }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(TextView(act).apply {
            text = t; textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(pal.accentTxt)
        })
        addView(TextView(act).apply {
            text = d; textSize = 14f; setTextColor(pal.text); setPadding(0, dp(4), 0, 0)
        })
    }

    private fun show() {
        view.removeAllViews()
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(40), dp(28), dp(28))
        }
        when (step) {
            0 -> {
                col.addView(title(T["choose_lang"]))
                add(col, big("English", pal.accent, pal.onAccent) { pick("en") })
                add(col, big("فارسی", pal.accent, pal.onAccent) { pick("fa") })
            }
            1 -> {
                col.addView(title("▶  " + T["welcome"]))
                col.addView(body(T["welcome_text"]))
                col.addView(body(T["welcome_text2"]))
                add(col, big(T["next"], pal.accent, pal.onAccent) {
                    step = 2
                    Prefs.setStep(act, 2)
                    show()
                })
            }
            else -> {
                col.addView(title(T["perm_title"]))
                col.addView(permCard(T["perm_notif_t"], T["perm_notif_d"]),
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
                col.addView(permCard(T["perm_file_t"], T["perm_file_d"]),
                    LinearLayout.LayoutParams(-1, -2))
                add(col, big(T["allow_cont"], pal.accent, pal.onAccent) {
                    act.requestPermissions(perms(), REQ)
                })
                add(col, big(T["not_now"], pal.neutral, pal.text) { finish() })
            }
        }
        view.addView(col, FrameLayout.LayoutParams(-1, -1))
        Fonts.apply(view)
    }

    private fun pick(lang: String) {
        Prefs.setLang(act, lang)
        Prefs.setStep(act, 1)
        act.recreate()
    }

    private fun perms(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33)
            arrayOf(
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun finish() {
        Prefs.setOnboarded(act, true)
        onDone()
    }

    companion object {
        const val REQ = 5
    }
}
