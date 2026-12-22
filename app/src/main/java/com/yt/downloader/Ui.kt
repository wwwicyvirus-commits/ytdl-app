package com.yt.downloader

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.util.Locale

/** Small settings store. */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun theme(c: Context): Int = sp(c).getInt("theme", 0) // 0 system, 1 dark, 2 light
    fun setTheme(c: Context, v: Int) { sp(c).edit().putInt("theme", v).apply() }
    fun lang(c: Context): String = sp(c).getString("lang", "en") ?: "en"
    fun setLang(c: Context, v: String) { sp(c).edit().putString("lang", v).apply() }
    fun onboarded(c: Context): Boolean = sp(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context, v: Boolean) { sp(c).edit().putBoolean("onboarded", v).apply() }
    fun step(c: Context): Int = sp(c).getInt("step", 0)
    fun setStep(c: Context, v: Int) { sp(c).edit().putInt("step", v).apply() }
}

object Lang {
    fun wrap(c: Context): Context {
        val l = Locale(Prefs.lang(c))
        val cfg = Configuration(c.resources.configuration)
        cfg.setLocale(l)
        cfg.setLayoutDirection(l)
        return c.createConfigurationContext(cfg)
    }
}

class Pal(
    val dark: Boolean,
    val bg: Int,
    val card: Int,
    val accent: Int,
    val accentTxt: Int,
    val onAccent: Int,
    val text: Int,
    val sub: Int,
    val hint: Int,
    val neutral: Int,
    val nav: Int
)

object AppTheme {
    fun of(c: Context): Pal {
        val sysDark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val dark = when (Prefs.theme(c)) {
            1 -> true
            2 -> false
            else -> sysDark
        }
        return if (dark) Pal(
            true,
            Color.parseColor("#0B0B0B"), Color.parseColor("#161616"),
            Color.parseColor("#FFC800"), Color.parseColor("#FFC800"), Color.BLACK,
            Color.parseColor("#ECECF1"), Color.parseColor("#9A9A9A"), Color.parseColor("#777777"),
            Color.parseColor("#262626"), Color.BLACK
        ) else Pal(
            false,
            Color.parseColor("#FBF7EE"), Color.parseColor("#FFFFFF"),
            Color.parseColor("#F5B800"), Color.parseColor("#B98900"), Color.parseColor("#1A1400"),
            Color.parseColor("#1F1B14"), Color.parseColor("#6B6558"), Color.parseColor("#A39C8B"),
            Color.parseColor("#EDE6D4"), Color.parseColor("#FFFFFF")
        )
    }
}

/** Vazirmatn is downloaded by the build workflow into assets/fonts; without it the system font is used. */
object Fonts {
    private var reg: Typeface? = null
    private var bold: Typeface? = null
    private var loaded = false

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        try { reg = Typeface.createFromAsset(c.assets, "fonts/Vazirmatn-Regular.ttf") } catch (_: Exception) {}
        try { bold = Typeface.createFromAsset(c.assets, "fonts/Vazirmatn-Bold.ttf") } catch (_: Exception) {}
    }

    fun apply(v: View) {
        if (!T.fa) return
        val r = reg ?: return
        if (v is TextView) {
            val b = v.typeface?.isBold == true
            val bf = bold
            if (b && bf != null) v.setTypeface(bf, Typeface.NORMAL)
            else v.setTypeface(r, if (b) Typeface.BOLD else Typeface.NORMAL)
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) apply(v.getChildAt(i))
        }
    }
}

/** All visible texts, English and Persian. */
object T {
    var fa = false
        private set

    fun init(c: Context) { fa = Prefs.lang(c) == "fa" }

    operator fun get(k: String): String = (if (fa) FA[k] else null) ?: EN[k] ?: k

    private val EN = mapOf(
        "app_sub" to "Paste a link or share it from YouTube",
        "paste" to "Paste",
        "get_info" to "Get info",
        "download" to "Download",
        "files" to "Files",
        "settings" to "Settings",
        "pause" to "Pause",
        "resume" to "Resume",
        "cancel" to "Cancel",
        "add_queue" to "Add to queue",
        "dl_sel" to "Download selected",
        "q_sel" to "Add selected to queue",
        "type" to "Type",
        "video" to "Video",
        "audio" to "Audio",
        "audio_only" to "Audio only",
        "vq" to "Video quality",
        "af" to "Audio format",
        "best" to "Best",
        "queue" to "Download queue",
        "clear_done" to "Clear finished",
        "select_all" to "Select all",
        "select_none" to "Select none",
        "pl_head" to "Playlist: %s  ·  %d videos",
        "pl_empty" to "No videos found in this playlist",
        "choose_pl" to "Select videos, choose a quality and tap Download.",
        "added" to "Added to queue",
        "nothing_sel" to "Nothing selected",
        "err_bot" to "YouTube blocked this IP. Change your VPN server.",
        "err_html" to "Request blocked. Check your VPN.",
        "err_net" to "No connection. Check your internet and VPN.",
        "err_age" to "This video is age-restricted.",
        "err_unavail" to "This video is not available.",
        "err_generic" to "Something went wrong. Try again.",
        "retrying" to "Connection lost, retrying (%d)...",
        "wait_net" to "Waiting for internet...",
        "refresh_link" to "Link expired, getting a new one...",
        "preparing" to "Preparing engine...",
        "fallback" to "YouTube blocked the first method, trying another...",
        "ready" to "Ready.",
        "startup_err" to "Startup error: %s",
        "no_link_clip" to "No link in clipboard",
        "invalid_link" to "Invalid link",
        "wait_engine" to "Please wait, the engine is getting ready...",
        "fetching" to "Fetching info...",
        "choose_q" to "Choose a quality and tap Download.",
        "error" to "Error: %s",
        "starting" to "Starting...",
        "pausing" to "Pausing...",
        "cancelling" to "Cancelling...",
        "cancelled" to "Cancelled.",
        "paused" to "Paused. Tap Resume to continue.",
        "err_retry" to "Error: %s. Tap Resume to retry.",
        "done" to "Done ✔  %s",
        "merging" to "Merging video and audio...",
        "no_audio" to "No audio stream found",
        "no_stream" to "No suitable stream found",
        "no_output" to "No output file was created",
        "save_fail" to "Could not save to Downloads",
        "audio_l" to "Audio",
        "video_l" to "Video",
        "sec_left" to "s left",
        "all" to "All",
        "perm_btn" to "Allow file access (to see earlier downloads)",
        "nothing" to "Nothing downloaded yet.",
        "share" to "Share",
        "delete" to "Delete",
        "cant_delete" to "Could not delete",
        "theme" to "Theme",
        "t_system" to "System",
        "t_dark" to "Dark",
        "t_light" to "Light",
        "language" to "Language",
        "about" to "About",
        "about_text" to "YT Downloader is free and has no ads.",
        "busy_settings" to "Finish or cancel the downloads first, then change this setting.",
        "choose_lang" to "Choose your language\nزبان خود را انتخاب کنید",
        "welcome" to "Welcome",
        "welcome_text" to "This app is completely free and has no ads.",
        "welcome_text2" to "Download videos and music from YouTube and many other sites.",
        "next" to "Next",
        "perm_title" to "Permissions",
        "perm_notif_t" to "Notifications",
        "perm_notif_d" to "To show download progress and keep downloads running in the background.",
        "perm_file_t" to "File access",
        "perm_file_d" to "To show your downloaded videos and music in the Files tab.",
        "allow_cont" to "Allow and continue",
        "not_now" to "Not now",
        "brightness" to "Brightness",
        "volume" to "Volume"
    )

    private val FA = mapOf(
        "app_sub" to "لینک را بچسبانید یا از یوتیوب به اشتراک بگذارید",
        "paste" to "چسباندن",
        "get_info" to "دریافت اطلاعات",
        "download" to "دانلود",
        "files" to "فایل‌ها",
        "settings" to "تنظیمات",
        "pause" to "توقف",
        "resume" to "ادامه",
        "cancel" to "لغو",
        "add_queue" to "افزودن به صف",
        "dl_sel" to "دانلود انتخاب‌شده‌ها",
        "q_sel" to "افزودن انتخاب‌شده‌ها به صف",
        "type" to "نوع",
        "video" to "ویدیو",
        "audio" to "صدا",
        "audio_only" to "فقط صدا",
        "vq" to "کیفیت ویدیو",
        "af" to "فرمت صدا",
        "best" to "بهترین",
        "queue" to "صف دانلود",
        "clear_done" to "پاک کردن تمام‌شده‌ها",
        "select_all" to "انتخاب همه",
        "select_none" to "لغو انتخاب همه",
        "pl_head" to "پلی‌لیست: %s  ·  %d ویدیو",
        "pl_empty" to "ویدیویی در این پلی‌لیست پیدا نشد",
        "choose_pl" to "ویدیوها را انتخاب کنید، کیفیت را مشخص کنید و روی دانلود بزنید.",
        "added" to "به صف اضافه شد",
        "nothing_sel" to "چیزی انتخاب نشده است",
        "err_bot" to "یوتیوب این آیپی را مسدود کرده. سرور VPN را عوض کنید.",
        "err_html" to "درخواست مسدود شد. VPN را بررسی کنید.",
        "err_net" to "اتصال برقرار نشد. اینترنت و VPN را بررسی کنید.",
        "err_age" to "این ویدیو محدودیت سنی دارد.",
        "err_unavail" to "این ویدیو در دسترس نیست.",
        "err_generic" to "مشکلی پیش آمد. دوباره تلاش کنید.",
        "retrying" to "اتصال قطع شد، تلاش دوباره (%d)...",
        "wait_net" to "در انتظار اینترنت...",
        "refresh_link" to "لینک منقضی شد، در حال دریافت لینک جدید...",
        "preparing" to "در حال آماده‌سازی موتور...",
        "fallback" to "روش اول مسدود شد، روش دوم امتحان می‌شود...",
        "ready" to "آماده است.",
        "startup_err" to "خطا در شروع برنامه: %s",
        "no_link_clip" to "لینکی در کلیپ‌بورد نیست",
        "invalid_link" to "لینک نامعتبر است",
        "wait_engine" to "لطفاً کمی صبر کنید، موتور در حال آماده شدن است...",
        "fetching" to "در حال دریافت اطلاعات...",
        "choose_q" to "کیفیت را انتخاب کنید و روی دانلود بزنید.",
        "error" to "خطا: %s",
        "starting" to "در حال شروع...",
        "pausing" to "در حال توقف...",
        "cancelling" to "در حال لغو...",
        "cancelled" to "لغو شد.",
        "paused" to "متوقف شد. برای ادامه روی «ادامه» بزنید.",
        "err_retry" to "خطا: %s. برای تلاش دوباره روی «ادامه» بزنید.",
        "done" to "انجام شد ✔  %s",
        "merging" to "در حال ترکیب تصویر و صدا...",
        "no_audio" to "فایل صوتی پیدا نشد",
        "no_stream" to "کیفیت مناسبی پیدا نشد",
        "no_output" to "فایل خروجی ساخته نشد",
        "save_fail" to "ذخیره در پوشه دانلود ممکن نشد",
        "audio_l" to "صدا",
        "video_l" to "ویدیو",
        "sec_left" to " ثانیه مانده",
        "all" to "همه",
        "perm_btn" to "اجازه دسترسی به فایل‌ها (برای دیدن دانلودهای قبلی)",
        "nothing" to "هنوز چیزی دانلود نشده است.",
        "share" to "اشتراک‌گذاری",
        "delete" to "حذف",
        "cant_delete" to "حذف انجام نشد",
        "theme" to "پوسته",
        "t_system" to "مطابق سیستم",
        "t_dark" to "تیره",
        "t_light" to "روشن",
        "language" to "زبان",
        "about" to "درباره",
        "about_text" to "YT Downloader رایگان است و هیچ تبلیغاتی ندارد.",
        "busy_settings" to "ابتدا دانلودها را تمام یا لغو کنید، بعد این تنظیم را تغییر دهید.",
        "welcome" to "خوش آمدید",
        "welcome_text" to "این برنامه کاملاً رایگان است و هیچ تبلیغاتی ندارد.",
        "welcome_text2" to "ویدیو و موسیقی را از یوتیوب و بسیاری از سایت‌های دیگر دانلود کنید.",
        "next" to "ادامه",
        "perm_title" to "دسترسی‌ها",
        "perm_notif_t" to "اعلان‌ها",
        "perm_notif_d" to "برای نمایش پیشرفت دانلود و ادامه دانلود در پس‌زمینه.",
        "perm_file_t" to "دسترسی به فایل‌ها",
        "perm_file_d" to "برای نمایش ویدیوها و آهنگ‌های دانلودشده در بخش فایل‌ها.",
        "allow_cont" to "اجازه می‌دهم، ادامه",
        "not_now" to "فعلاً نه",
        "brightness" to "روشنایی",
        "volume" to "صدا"
    )
}
