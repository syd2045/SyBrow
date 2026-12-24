package com.sybrow

/** Pintasan situs: berkas HTML lokal dengan ubin huruf berwarna yang membuka URL. */
object ShortcutKit {

    private val COLORS = intArrayOf(
        0xFF4F6BED.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF7A00.toInt(), 0xFF00A878.toInt(),
        0xFFE5484D.toInt(), 0xFF0081C8.toInt(), 0xFFB7791F.toInt(), 0xFFD6336C.toInt()
    )

    fun cleanName(raw: String): String =
        raw.trim().replace(Regex("[\\\\/:*?\"<>|]+"), " ").replace(Regex("\\s+"), " ")
            .trim().take(40)

    fun cleanUrl(raw: String): String = raw.trim()

    fun letter(name: String): String {
        val clean = cleanName(name)
        return if (clean.isEmpty()) "?" else clean.first().uppercase()
    }

    fun color(name: String): Int {
        val clean = cleanName(name)
        val idx = if (clean.isEmpty()) 0 else Math.floorMod(clean.hashCode(), COLORS.size)
        return COLORS[idx]
    }

    fun colorName(name: String): String = "#%06X".format(color(name) and 0xFFFFFF)

    fun css(): String =
        "body{margin:0;font-family:sans-serif;background:#0F1115;color:#EDEFF3;display:flex;" +
            "flex-direction:column;align-items:center;justify-content:center;min-height:100vh;" +
            "text-align:center;padding:24px;box-sizing:border-box}" +
            ".tile{width:96px;height:96px;border-radius:24px;display:flex;align-items:center;" +
            "justify-content:center;font-size:48px;font-weight:700;color:#fff;margin-bottom:18px}" +
            "h1{font-size:20px;margin:0 24px 8px;word-break:break-word}" +
            "p{color:#9AA1AD;font-size:13px;margin:0 24px 24px;word-break:break-all}" +
            "a.btn{background:#4F6BED;color:#fff;text-decoration:none;padding:12px 26px;" +
            "border-radius:999px;font-weight:600}"

    fun html(name: String, url: String): String {
        val n = cleanName(name).ifBlank { "SyBrow" }
        val u = cleanUrl(url)
        val escName = esc(n)
        val escUrl = u.replace("&", "&amp;").replace("\"", "&quot;")
        return "<!doctype html><html><head><meta charset='utf-8'>" +
            "<meta name='viewport' content='width=device-width,initial-scale=1'>" +
            "<title>$escName</title><style>${css()}</style></head><body>" +
            "<div class='tile' style='background:${colorName(n)}'>${letter(n)}</div>" +
            "<h1>$escName</h1><p>$escUrl</p>" +
            "<a class='btn' href=\"$escUrl\">Buka</a>" +
            "<script>getComputedStyle(document.body);</script>" +
            "</body></html>"
    }

    fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    fun defName(title: String, url: String): String {
        val t = cleanName(title)
        if (t.isNotBlank() && !t.startsWith("http", true)) return t
        return try {
            android.net.Uri.parse(url).host?.removePrefix("www.") ?: "Situs"
        } catch (_: Exception) {
            "Situs"
        }
    }
}
