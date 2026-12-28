package com.sybrow

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

data class Wallpaper(
    val url: String,
    val author: String = "",
    val page: String = ""
)

/**
 * Gambar online untuk beranda lokal (dashboard.local).
 * Mengambil daftar foto dari API Picsum (koleksi Unsplash), meng-cache bitnya di
 * memori + cacheDir agar tetap tampil saat offline, dan memperbarui daftar tiap
 * beberapa menit sehingga slideshow terus berganti gambar baru.
 */
object WallpaperKit {

    private const val W = 960
    private const val H = 540
    private const val SLIDE_COUNT = 10
    private const val FEED_REFRESH_MS = 3 * 60 * 1000L
    private const val DISK_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX_BYTES = 3 * 1024 * 1024
    private const val PREFS = "sybrow_wallpapers"
    private const val KEY_FEED = "feed"
    private const val KEY_AT = "at"

    /** Cadangan langsung (tanpa perlu API) supaya beranda tidak pernah kosong. */
    private val DEFAULTS = listOf(
        Wallpaper("https://picsum.photos/id/1018/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1015/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1039/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1043/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1050/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1060/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1074/$W/$H", "Picsum"),
        Wallpaper("https://picsum.photos/id/1084/$W/$H", "Picsum")
    )

    private val memory = object : LinkedHashMap<String, ByteArray>(MAX_BYTES / 16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean =
            size > 16
    }

    @Volatile private var items: List<Wallpaper> = DEFAULTS
    @Volatile private var lastFeedAt = 0L
    @Volatile private var refreshing = false
    @Volatile private var cacheDir: File? = null

    /** Dipanggil sekali saat aplikasi menyala: muat feed terakhir lalu perbarui di latar belakang. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        cacheDir = File(ctx.cacheDir, "sybrow_wall")
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            lastFeedAt = sp.getLong(KEY_AT, 0L)
            val raw = sp.getString(KEY_FEED, null)
            if (!raw.isNullOrBlank() && System.currentTimeMillis() - lastFeedAt < 24 * 60 * 60 * 1000L) {
                val arr = JSONArray(raw)
                val saved = List(arr.length()) {
                    val o = arr.optJSONObject(it) ?: return@List null
                    val u = o.optString("url")
                    if (u.isBlank()) null else Wallpaper(u, o.optString("author"), o.optString("page"))
                }.filterNotNull()
                if (saved.size >= 3) items = saved
            }
        } catch (_: Exception) {
        }
        refresh(ctx)
    }

    fun snapshot(context: Context): List<Wallpaper> {
        refresh(context)
        return items
    }

    /** Daftar slide saat ini tanpa memicu pembaruan jaringan. */
    fun snapshotStatic(): List<Wallpaper> = items.ifEmpty { DEFAULTS }

    /** Endpoint /wallpaper.json: daftar slide + metadata penulis, sekaligus memicu pembaruan. */
    fun jsonResponse(context: Context, force: Boolean): WebResourceResponse {
        refresh(context.applicationContext, force)
        // Tunggu sebentar agar pembaruan feed selesai dan slide langsung memakai foto terbaru.
        val deadline = System.currentTimeMillis() + 2500
        while (refreshing && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(80)
            } catch (_: InterruptedException) {
                break
            }
        }
        val arr = JSONArray()
        items.forEachIndexed { i, w ->
            arr.put(
                JSONObject()
                    .put("src", "/wallpaper/$i?v=${keyOf(w.url)}")
                    .put("author", w.author.ifBlank { "Picsum" })
                    .put("page", w.page)
            )
        }
        val body = JSONObject().put("items", arr).toString().toByteArray(Charsets.UTF_8)
        return WebResourceResponse(
            "application/json", "UTF-8", ByteArrayInputStream(body)
        ).apply { setResponseHeaders(mapOf("Cache-Control" to "no-store")) }
    }

    /** Endpoint /wallpaper/N: byte gambar online yang sudah di-cache. */
    fun imageResponse(context: Context, index: Int): WebResourceResponse {
        val ctx = context.applicationContext
        if (cacheDir == null) cacheDir = File(ctx.cacheDir, "sybrow_wall")
        val list = items.ifEmpty { DEFAULTS }
        val w = list[Math.floorMod(index, list.size)]
        val bytes = loadBytes(ctx, w) ?: fallbackJpeg()
        return WebResourceResponse("image/jpeg", null, ByteArrayInputStream(bytes))
            .apply { setResponseHeaders(mapOf("Cache-Control" to "public, max-age=120")) }
    }

    fun refresh(context: Context, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && !refreshing && now - lastFeedAt < FEED_REFRESH_MS) return
        if (refreshing) return
        refreshing = true
        val ctx = context.applicationContext
        thread(name = "sybrow-wallpaper", start = true) {
            try {
                // Halaman acak dari katalog Picsum -> tiap pembaruan dapat foto berbeda.
                val page = 1 + (Math.random() * 60).toInt()
                val text = fetchText("https://picsum.photos/v2/list?page=$page&limit=$SLIDE_COUNT")
                if (!text.isNullOrBlank()) {
                    val arr = JSONArray(text)
                    val parsed = mutableListOf<Wallpaper>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id")
                        if (id.isBlank()) continue
                        parsed.add(
                            Wallpaper(
                                url = "https://picsum.photos/id/$id/$W/$H",
                                author = o.optString("author"),
                                page = o.optString("url")
                            )
                        )
                    }
                    if (parsed.size >= 3) {
                        items = parsed
                        lastFeedAt = System.currentTimeMillis()
                        saveFeed(ctx, parsed)
                        parsed.take(3).forEach { loadBytes(ctx, it) }
                        return@thread
                    }
                }
                if (force) lastFeedAt = now
            } catch (_: Exception) {
                if (force) lastFeedAt = now
            } finally {
                refreshing = false
            }
        }
    }

    private fun saveFeed(ctx: Context, list: List<Wallpaper>) {
        try {
            val arr = JSONArray()
            list.forEach {
                arr.put(JSONObject().put("url", it.url).put("author", it.author).put("page", it.page))
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_FEED, arr.toString())
                .putLong(KEY_AT, System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun keyOf(url: String): String = Math.abs(url.hashCode()).toString(36)

    private fun putMem(key: String, bytes: ByteArray) {
        synchronized(memory) { memory[key] = bytes }
    }

    private fun loadBytes(ctx: Context, w: Wallpaper): ByteArray? {
        val key = keyOf(w.url)
        synchronized(memory) { memory[key]?.let { return it } }

        val dir = cacheDir ?: File(ctx.cacheDir, "sybrow_wall").also { cacheDir = it }
        val file = File(dir, "$key.jpg")
        if (file.isFile && System.currentTimeMillis() - file.lastModified() < DISK_TTL_MS) {
            try {
                val cached = file.readBytes()
                if (cached.isNotEmpty()) {
                    putMem(key, cached)
                    return cached
                }
            } catch (_: Exception) {
            }
        }
        // Fallback deterministik bila URL katalog tertentu gagal diunduh.
        for (candidate in listOf(w.url, "https://picsum.photos/seed/sybrow-$key/$W/$H")) {
            val bytes = fetchImage(candidate)
            if (bytes != null) {
                putMem(key, bytes)
                try {
                    dir.mkdirs()
                    file.writeBytes(bytes)
                } catch (_: Exception) {
                }
                return bytes
            }
        }
        return null
    }

    private fun open(url: String, timeout: Int): HttpURLConnection? = try {
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeout
            readTimeout = timeout
            setRequestProperty("User-Agent", "SyBrow/0.0.8 (Android WebView)")
            instanceFollowRedirects = true
        }
    } catch (_: Exception) {
        null
    }

    private fun fetchText(url: String): String? {
        val conn = open(url, 7000) ?: return null
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchImage(url: String): ByteArray? {
        val conn = open(url, 9000) ?: return null
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val type = conn.contentType.orEmpty()
            if (type.isNotBlank() && !type.contains("image/", true)) return null
            val bytes = conn.inputStream.use { it.readBytes(MAX_BYTES + 1) }
            if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
            // Pastikan benar-benar gambar (JPEG / PNG / WebP), bukan halaman error HTML.
            val sig = bytes.take(12).toByteArray()
            val ok = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() ||
                sig.startsWith(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) ||
                (sig.size >= 12 && sig.copyOfRange(8, 12).decodeToString() == "WEBP")
            if (!ok) null else bytes
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    /** Gradien lokal dipakai hanya bila seluruh sumber online gagal (mis. offline total). */
    private fun fallbackJpeg(): ByteArray {
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.RGB_565)
        val cv = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, 640f, 360f,
            intArrayOf(-0xB36A15, -0xB27B70, -0xC27B38),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        cv.drawRect(0f, 0f, 640f, 360f, paint)
        paint.shader = null
        paint.color = 0x33FFFFFF
        cv.drawCircle(520f, 90f, 140f, paint)
        paint.color = 0x22FFFFFF
        cv.drawCircle(110f, 310f, 170f, paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
        bmp.recycle()
        return out.toByteArray()
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && copyOfRange(0, prefix.size).contentEquals(prefix)

private fun java.io.InputStream.readBytes(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > limit) return ByteArray(0)
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
