package com.sybrow

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cadangan data SyBrow: seluruh SharedPreferences aplikasi (bookmark, riwayat,
 * tab, pengaturan, PIN) dan cookie situs yang bisa dibaca lewat CookieManager.
 *
 * Storage WebView selain cookie (localStorage/IndexedDB) berada di direktori
 * privat aplikasi dan tidak memiliki API ekspor, sehingga tidak ikut dicadangkan.
 */
internal object BackupKit {

    private const val FORMAT = 1
    private const val APP = "com.sybrow"

    fun suggestedName(): String =
        "sybrow-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date()) + ".json"

    fun write(context: Context, uri: Uri) {
        val json = build(context).toString(2)
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Berkas tidak bisa ditulis")
        out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
    }

    fun read(context: Context, uri: Uri): JSONObject {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Berkas tidak bisa dibaca")
        val raw = input.use { it.readBytes().toString(Charsets.UTF_8) }
        return JSONObject(raw)
    }

    fun restore(context: Context, data: JSONObject) {
        if (data.optInt("format") != FORMAT || data.optString("app") != APP) {
            throw IllegalArgumentException("Berkas bukan cadangan SyBrow yang didukung")
        }
        applyPrefs(context, data.optJSONObject("prefs") ?: JSONObject())
        applyCookies(data.optJSONArray("cookies") ?: JSONArray())
    }

    private fun build(context: Context): JSONObject {
        val store = Store(context)
        return JSONObject()
            .put("format", FORMAT)
            .put("app", APP)
            .put("createdAt", System.currentTimeMillis())
            .put("prefs", prefsSnapshot(context))
            .put("cookies", collectCookies(store))
    }

    /** Semua berkas SharedPreferences milik aplikasi ini. */
    private fun prefsSnapshot(context: Context): JSONObject {
        val out = JSONObject()
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        val files = dir.listFiles()?.filter { it.name.endsWith(".xml") } ?: emptyList()
        for (file in files) {
            val name = file.name.removeSuffix(".xml")
            val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val obj = JSONObject()
            for ((key, value) in sp.all) {
                when (value) {
                    is Boolean -> obj.put(key, value)
                    is Int -> obj.put(key, value)
                    is Long -> obj.put(key, value)
                    is Float -> obj.put(key, value.toDouble())
                    is String -> obj.put(key, value)
                    is Set<*> -> obj.put(key, JSONArray(value.toList()))
                }
            }
            out.put(name, obj)
        }
        return out
    }

    private fun applyPrefs(context: Context, snapshot: JSONObject) {
        val keys = snapshot.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val obj = snapshot.optJSONObject(name) ?: continue
            val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val editor = sp.edit().clear()
            val inner = obj.keys()
            while (inner.hasNext()) {
                val key = inner.next()
                when (val value = obj.opt(key)) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Double -> editor.putFloat(key, value.toFloat())
                    is String -> editor.putString(key, value)
                    is JSONArray -> {
                        val set = LinkedHashSet<String>()
                        for (i in 0 until value.length()) set.add(value.getString(i))
                        editor.putStringSet(key, set)
                    }
                }
            }
            editor.apply()
        }
    }

    /** Kumpulkan cookie dari host yang pernah dikunjungi, disimpan, atau dibookmark. */
    private fun collectCookies(store: Store): JSONArray {
        val cm = try { CookieManager.getInstance() } catch (_: Exception) { return JSONArray() }
        val hosts = (
            store.history.map { hostOf(it.url) } +
                store.bookmarks.map { hostOf(it.url) } +
                store.loadTabs().first.map { hostOf(it) }
            ).filterNotNull().distinct().sorted()
        val out = JSONArray()
        for (host in hosts) {
            val pairs = LinkedHashSet<String>()
            for (scheme in arrayOf("https", "http")) {
                val raw = try { cm.getCookie("$scheme://$host") } catch (_: Exception) { null }
                    ?: continue
                raw.split(";").map { it.trim() }.filterTo(pairs) { it.contains("=") }
            }
            if (pairs.isNotEmpty()) {
                out.put(JSONObject().put("host", host).put("cookie", pairs.joinToString("; ")))
            }
        }
        return out
    }

    private fun applyCookies(list: JSONArray) {
        val cm = try { CookieManager.getInstance() } catch (_: Exception) { return }
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val host = item.optString("host")
            val cookie = item.optString("cookie")
            if (host.isBlank() || cookie.isBlank()) continue
            for (pair in cookie.split(";").map { it.trim() }) {
                if (!pair.contains("=")) continue
                try {
                    cm.setCookie("https://$host", "$pair; Domain=$host; Path=/")
                } catch (_: Exception) {
                }
            }
        }
        try { cm.flush() } catch (_: Exception) {}
    }

    private fun hostOf(url: String): String? = try {
        Uri.parse(url).host?.removePrefix(".")
    } catch (_: Exception) {
        null
    }
}
