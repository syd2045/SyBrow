package com.sybrow

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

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

/** Penyimpanan lokal: bookmark (+folder), riwayat, tab tersimpan, dan pengaturan. */
class Store(context: Context) {

    private val sp: SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------- Pengaturan ----------
    var engine: Int
        get() = sp.getInt(KEY_ENGINE, 2)
        set(v) = sp.edit().putInt(KEY_ENGINE, v).apply()

    var dark: Boolean
        get() = sp.getBoolean(KEY_DARK, false)
        set(v) = sp.edit().putBoolean(KEY_DARK, v).apply()

    var darkWeb: Boolean
        get() = sp.getBoolean(KEY_DARK_WEB, false)
        set(v) = sp.edit().putBoolean(KEY_DARK_WEB, v).apply()

    var adblock: Boolean
        get() = sp.getBoolean(KEY_ADBLOCK, true)
        set(v) = sp.edit().putBoolean(KEY_ADBLOCK, v).apply()

    var textZoom: Int
        get() = sp.getInt(KEY_TEXT_ZOOM, 100)
        set(v) = sp.edit().putInt(KEY_TEXT_ZOOM, v).apply()

    var name: String
        get() = sp.getString(KEY_NAME, "") ?: ""
        set(v) = sp.edit().putString(KEY_NAME, v).apply()

    var panicButton: Boolean
        get() = sp.getBoolean(KEY_PANIC_BTN, false)
        set(v) = sp.edit().putBoolean(KEY_PANIC_BTN, v).apply()

    var decoy: Boolean
        get() = sp.getBoolean(KEY_DECOY, false)
        set(v) = sp.edit().putBoolean(KEY_DECOY, v).apply()

    fun searchUrl(query: String): String {
        val q = Uri.encode(query)
        val tpl = ENGINE_URLS.getOrElse(engine) { ENGINE_URLS[2] }
        return tpl.replace("%s", q)
    }

    // ---------- Folder bookmark ----------
    val folders: MutableList<String> = mutableListOf()

    init {
        folders.addAll(readFolders())
        if (!folders.contains(DEFAULT_FOLDER)) folders.add(0, DEFAULT_FOLDER)
    }

    private fun readFolders(): List<String> {
        val raw = sp.getString(KEY_FOLDERS, null) ?: return listOf(DEFAULT_FOLDER)
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            listOf(DEFAULT_FOLDER)
        }
    }

    private fun writeFolders() {
        val arr = JSONArray()
        folders.forEach { arr.put(it) }
        sp.edit().putString(KEY_FOLDERS, arr.toString()).apply()
    }

    fun addFolder(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || folders.contains(clean)) return false
        folders.add(clean)
        writeFolders()
        return true
    }

    fun removeFolder(name: String) {
        if (name == DEFAULT_FOLDER) return
        folders.remove(name)
        writeFolders()
        bookmarks.forEach { if (it.folder == name) it.folder = DEFAULT_FOLDER }
        saveBookmarks()
    }

    // ---------- Bookmark ----------
    val bookmarks: MutableList<Bookmark> = mutableListOf()

    init {
        bookmarks.addAll(readBookmarks())
    }

    private fun readBookmarks(): List<Bookmark> {
        val raw = sp.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.optJSONObject(it) ?: JSONObject()
                Bookmark(
                    o.optString("title"),
                    o.optString("url"),
                    o.optString("folder", DEFAULT_FOLDER)
                )
            }.filter { it.url.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveBookmarks() {
        val arr = JSONArray()
        bookmarks.forEach {
            arr.put(JSONObject().put("title", it.title).put("url", it.url).put("folder", it.folder))
        }
        sp.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    fun isBookmarked(url: String): Boolean = bookmarks.any { it.url == url }

    fun addBookmark(title: String, url: String, folder: String = DEFAULT_FOLDER) {
        if (bookmarks.any { it.url == url }) return
        bookmarks.add(0, Bookmark(title.ifBlank { url }, url, folder))
        saveBookmarks()
    }

    fun removeBookmark(url: String) {
        bookmarks.removeAll { it.url == url }
        saveBookmarks()
    }

    fun moveBookmark(url: String, folder: String) {
        bookmarks.firstOrNull { it.url == url }?.folder = folder
        saveBookmarks()
    }

    // ---------- Riwayat ----------
    val history: MutableList<HistoryItem> = mutableListOf()

    init {
        history.addAll(readHistory())
    }

    private fun readHistory(): List<HistoryItem> {
        val raw = sp.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.optJSONObject(it) ?: JSONObject()
                HistoryItem(o.optString("title"), o.optString("url"), o.optLong("time"))
            }.filter { it.url.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addHistory(title: String, url: String) {
        if (url.startsWith("about:") || url.startsWith("data:") ||
            url.startsWith("blob:") || url.contains("dashboard.local")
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

    fun saveHistory() {
        val arr = JSONArray()
        history.forEach {
            arr.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time))
        }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply()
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

    // ---------- Cadangan (ekspor/impor JSON) ----------
    fun exportJson(): String {
        val bm = JSONArray()
        bookmarks.forEach {
            bm.put(JSONObject().put("title", it.title).put("url", it.url).put("folder", it.folder))
        }
        val hs = JSONArray()
        history.forEach {
            hs.put(JSONObject().put("title", it.title).put("url", it.url).put("time", it.time))
        }
        val fd = JSONArray()
        folders.forEach { fd.put(it) }
        val settings = JSONObject()
            .put("engine", engine).put("dark", dark).put("darkWeb", darkWeb)
            .put("adblock", adblock).put("textZoom", textZoom).put("name", name)
        return JSONObject()
            .put("app", "SyBrow").put("version", 12)
            .put("bookmarks", bm).put("history", hs).put("folders", fd)
            .put("settings", settings)
            .toString(2)
    }

    /** Pulihkan dari JSON cadangan. Mengembalikan true bila berhasil. */
    fun importJson(text: String): Boolean {
        return try {
            val root = JSONObject(text)
            bookmarks.clear()
            val bmArr = root.optJSONArray("bookmarks")
            if (bmArr != null) {
                for (i in 0 until bmArr.length()) {
                    val o = bmArr.optJSONObject(i) ?: continue
                    val url = o.optString("url")
                    if (url.isNotBlank()) {
                        bookmarks.add(
                            Bookmark(
                                o.optString("title", url), url,
                                o.optString("folder", DEFAULT_FOLDER)
                            )
                        )
                    }
                }
            }
            saveBookmarks()

            history.clear()
            val hsArr = root.optJSONArray("history")
            if (hsArr != null) {
                for (i in 0 until hsArr.length()) {
                    val o = hsArr.optJSONObject(i) ?: continue
                    val url = o.optString("url")
                    if (url.isNotBlank()) {
                        history.add(HistoryItem(o.optString("title", url), url, o.optLong("time")))
                    }
                }
            }
            while (history.size > 200) history.removeAt(history.lastIndex)
            saveHistory()

            folders.clear()
            val fdArr = root.optJSONArray("folders")
            if (fdArr != null) {
                for (i in 0 until fdArr.length()) {
                    val f = fdArr.optString(i)
                    if (f.isNotBlank() && !folders.contains(f)) folders.add(f)
                }
            }
            if (!folders.contains(DEFAULT_FOLDER)) folders.add(0, DEFAULT_FOLDER)
            writeFolders()

            val st = root.optJSONObject("settings")
            if (st != null) {
                if (st.has("engine")) engine = st.optInt("engine", engine)
                if (st.has("dark")) dark = st.optBoolean("dark", dark)
                if (st.has("darkWeb")) darkWeb = st.optBoolean("darkWeb", darkWeb)
                if (st.has("adblock")) adblock = st.optBoolean("adblock", adblock)
                if (st.has("textZoom")) textZoom = st.optInt("textZoom", textZoom)
                if (st.has("name")) name = st.optString("name", name)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val PREFS = "sybrow_store"
        private const val KEY_ENGINE = "engine"
        private const val KEY_DARK = "dark"
        private const val KEY_DARK_WEB = "darkWeb"
        private const val KEY_ADBLOCK = "adblock"
        private const val KEY_TEXT_ZOOM = "textZoom"
        private const val KEY_NAME = "name"
        private const val KEY_PANIC_BTN = "panicButton"
        private const val KEY_DECOY = "decoy"
        private const val KEY_FOLDERS = "folders"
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
