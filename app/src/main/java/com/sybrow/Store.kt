package com.sybrow

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

data class Bookmark(
    var title: String,
    var url: String,
    var folder: String = DEFAULT_FOLDER
)

data class HistoryItem(
    var title: String,
    var url: String,
    var time: Long = System.currentTimeMillis()
)

const val DEFAULT_FOLDER = "Umum"
const val DASHBOARD_HOST = "dashboard.local"

/** Penyimpanan lokal: bookmark, riwayat, tab tersimpan, dan pengaturan. */
class Store(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var engine: Int
        get() = sp.getInt(KEY_ENGINE, 0)
        set(v) = sp.edit().putInt(KEY_ENGINE, v).apply()

    /** Tema antarmuka aplikasi: THEME_AUTO, THEME_LIGHT, atau THEME_DARK. */
    var appTheme: Int
        get() = sp.getInt(KEY_APP_THEME, legacyTheme(KEY_DARK))
        set(v) = sp.edit().putInt(KEY_APP_THEME, v).apply()

    /** Tema halaman web: THEME_AUTO, THEME_LIGHT, atau THEME_DARK. */
    var webTheme: Int
        get() = sp.getInt(KEY_WEB_THEME, legacyTheme(KEY_DARK_WEB))
        set(v) = sp.edit().putInt(KEY_WEB_THEME, v).apply()

    private fun legacyTheme(key: String): Int =
        if (sp.contains(key)) {
            if (sp.getBoolean(key, false)) THEME_DARK else THEME_LIGHT
        } else THEME_AUTO

    var adblock: Boolean
        get() = sp.getBoolean(KEY_ADBLOCK, true)
        set(v) = sp.edit().putBoolean(KEY_ADBLOCK, v).apply()

    /** Pengecualian blokir iklan per situs (mis. situs login/captcha yang rewel). */
    private val adBlockExceptions: MutableSet<String> = run {
        val out = LinkedHashSet<String>()
        try {
            val arr = JSONArray(sp.getString(KEY_ADBLOCK_SITES, "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                arr.optString(i).ifBlank { null }?.let { out.add(it.lowercase()) }
            }
        } catch (_: Exception) {
        }
        out
    }

    fun isAdBlockDisabled(host: String): Boolean =
        host.lowercase().removePrefix("www.") in adBlockExceptions

    fun setAdBlockDisabled(host: String, disabled: Boolean) {
        val key = host.lowercase().removePrefix("www.")
        if (disabled) adBlockExceptions.add(key) else adBlockExceptions.remove(key)
        val arr = JSONArray()
        adBlockExceptions.forEach { arr.put(it) }
        sp.edit().putString(KEY_ADBLOCK_SITES, arr.toString()).apply()
    }

    var textZoom: Int
        get() = sp.getInt(KEY_TEXT_ZOOM, 100)
        set(v) = sp.edit().putInt(KEY_TEXT_ZOOM, v).apply()

    var panicButton: Boolean
        get() = sp.getBoolean(KEY_PANIC_BTN, false)
        set(v) = sp.edit().putBoolean(KEY_PANIC_BTN, v).apply()

    var decoy: Boolean
        get() = sp.getBoolean(KEY_DECOY, false)
        set(v) = sp.edit().putBoolean(KEY_DECOY, v).apply()

    fun searchUrl(query: String): String {
        val q = Uri.encode(query)
        val tpl = ENGINE_URLS.getOrElse(engine) { ENGINE_URLS[0] }
        return tpl.replace("%s", q)
    }

    // ---------- Bookmark ----------
    val bookmarks: MutableList<Bookmark> = CopyOnWriteArrayList()

    init {
        val raw = sp.getString(KEY_BOOKMARKS, null) ?: ""
        try {
            val arr = JSONArray(raw)
            bookmarks.addAll(List(arr.length()) {
                val o = arr.optJSONObject(it) ?: JSONObject()
                Bookmark(o.optString("title"), o.optString("url"), o.optString("folder", DEFAULT_FOLDER))
            }.filter { it.url.isNotBlank() })
        } catch (_: Exception) {
        }
    }

    private fun saveBookmarks() {
        val arr = JSONArray()
        bookmarks.forEach {
            arr.put(JSONObject().put("title", it.title).put("url", it.url).put("folder", it.folder))
        }
        sp.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    fun isBookmarked(url: String): Boolean = bookmarks.any { it.url == url }

    fun addBookmark(title: String, url: String) {
        if (bookmarks.any { it.url == url }) return
        bookmarks.add(0, Bookmark(title.ifBlank { url }, url))
        saveBookmarks()
    }

    fun removeBookmark(url: String) {
        bookmarks.removeAll { it.url == url }
        saveBookmarks()
    }

    // ---------- Riwayat ----------
    val history: MutableList<HistoryItem> = CopyOnWriteArrayList()

    init {
        val raw = sp.getString(KEY_HISTORY, null) ?: ""
        try {
            val arr = JSONArray(raw)
            history.addAll(List(arr.length()) {
                val o = arr.optJSONObject(it) ?: JSONObject()
                HistoryItem(o.optString("title"), o.optString("url"), o.optLong("time"))
            }.filter { it.url.isNotBlank() })
        } catch (_: Exception) {
        }
    }

    private fun saveHistory() {
        val arr = JSONArray()
        history.forEach {
            arr.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time))
        }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun addHistory(title: String, url: String) {
        if (url.startsWith("about:") || url.startsWith("data:") ||
            url.startsWith("blob:") || url.contains(DASHBOARD_HOST)
        ) return
        val first = history.firstOrNull()
        if (first != null && first.url == url) {
            first.title = title.ifBlank { url }
        } else {
            history.add(0, HistoryItem(title.ifBlank { url }, url))
        }
        while (history.size > 200) history.removeAt(history.lastIndex)
        saveHistory()
    }

    fun removeHistory(url: String) {
        history.removeAll { it.url == url }
        saveHistory()
    }

    fun clearHistory() {
        history.clear()
        saveHistory()
    }

    // ---------- Tab tersimpan ----------
    fun saveTabs(urls: List<String>, active: Int) {
        val arr = JSONArray()
        urls.forEach { arr.put(it) }
        sp.edit().putString(KEY_TABS, arr.toString()).putInt(KEY_TAB_ACTIVE, active).apply()
    }

    fun loadTabs(): Pair<List<String>, Int> {
        val raw = sp.getString(KEY_TABS, null) ?: return emptyList<String>() to 0
        val urls = try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
        return urls to sp.getInt(KEY_TAB_ACTIVE, 0)
    }

    companion object {
        private const val PREFS = "sybrow_store"
        private const val KEY_ENGINE = "engine"
        private const val KEY_DARK = "dark"
        private const val KEY_DARK_WEB = "darkWeb"
        private const val KEY_APP_THEME = "appTheme"
        private const val KEY_WEB_THEME = "webTheme"

        const val THEME_AUTO = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2
        val themeNames = arrayOf("Sesuai sistem", "Terang", "Gelap")

        fun isSystemDark(context: Context): Boolean =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES

        fun resolveTheme(mode: Int, context: Context): Boolean = when (mode) {
            THEME_DARK -> true
            THEME_LIGHT -> false
            else -> isSystemDark(context)
        }
        private const val KEY_ADBLOCK = "adblock"
        private const val KEY_ADBLOCK_SITES = "adblock_sites"
        private const val KEY_TEXT_ZOOM = "textZoom"
        private const val KEY_PANIC_BTN = "panicButton"
        private const val KEY_DECOY = "decoy"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_HISTORY = "history"
        private const val KEY_TABS = "tabs"
        private const val KEY_TAB_ACTIVE = "tab_active"

        val engineNames = arrayOf("Google", "Bing", "DuckDuckGo", "Brave", "Ecosia")

        val ENGINE_URLS = arrayOf(
            "https://www.google.com/search?q=%s",
            "https://www.bing.com/search?q=%s",
            "https://duckduckgo.com/?q=%s",
            "https://search.brave.com/search?q=%s",
            "https://www.ecosia.org/search?q=%s"
        )
    }
}
