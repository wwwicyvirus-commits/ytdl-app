package com.yt.downloader

import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

/** Third tab: theme and language. */
class SettingsPage(private val act: MainActivity, private val pal: Pal) {

    val view = ScrollView(act)
    private val themeGroup = RadioGroup(act)
    private val langGroup = RadioGroup(act)
    private var syncing = false

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun card(title: String): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { setColor(pal.card); cornerRadius = dp(14).toFloat() }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(TextView(act).apply {
            text = title; setTextColor(pal.sub); textSize = 13f
            setPadding(0, 0, 0, dp(6))
        })
    }

    private fun radio(t: String, i: Int) = RadioButton(act).apply {
        text = t; id = i; setTextColor(pal.text); textSize = 16f
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(pal.accentTxt, pal.hint)
        )
    }

    init {
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(act).apply {
            text = T["settings"]; textSize = 24f
            setTypeface(null, Typeface.BOLD); setTextColor(pal.text)
            setPadding(0, 0, 0, dp(12))
        })

        val themeCard = card(T["theme"])
        themeGroup.addView(radio(T["t_system"], 11))
        themeGroup.addView(radio(T["t_dark"], 12))
        themeGroup.addView(radio(T["t_light"], 13))
        themeCard.addView(themeGroup)
        box.addView(themeCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val langCard = card(T["language"])
        langGroup.addView(radio("English", 21))
        langGroup.addView(radio("فارسی", 22))
        langCard.addView(langGroup)
        box.addView(langCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val about = card(T["about"])
        about.addView(TextView(act).apply {
            text = T["about_text"]; setTextColor(pal.text); textSize = 15f
        })
        box.addView(about, LinearLayout.LayoutParams(-1, -2))

        view.isSaveFromParentEnabled = false
        view.addView(box)
        sync()
        themeGroup.setOnCheckedChangeListener { _, id -> if (!syncing) act.changeSetting(id - 11, null) }
        langGroup.setOnCheckedChangeListener { _, id ->
            if (!syncing) act.changeSetting(null, if (id == 22) "fa" else "en")
        }
        Fonts.apply(view)
    }

    fun sync() {
        syncing = true
        themeGroup.check(11 + Prefs.theme(act))
        langGroup.check(if (Prefs.lang(act) == "fa") 22 else 21)
        syncing = false
    }
}
