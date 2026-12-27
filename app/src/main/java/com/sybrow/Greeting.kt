package com.sybrow

import java.text.SimpleDateFormat
import java.util.Locale

/** Halaman beranda lokal (dashboard.local): gaya New Tab Chrome Android. */
object Greeting {

    private val COLORS = intArrayOf(
        0xFF1A73E8.toInt(), 0xFFEA4335.toInt(), 0xFF34A853.toInt(), 0xFFFBBC04.toInt(),
        0xFF9334E6.toInt(), 0xFF00897B.toInt(), 0xFFE8710A.toInt(), 0xFFD93025.toInt()
    )

    fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    fun letter(name: String): String {
        val clean = name.trim()
        return if (clean.isEmpty()) "?" else clean.first().uppercase()
    }

    fun colorName(name: String): String {
        val idx = if (name.isEmpty()) 0 else Math.floorMod(name.hashCode(), COLORS.size)
        return "#%06X".format(COLORS[idx] and 0xFFFFFF)
    }

    fun hostOf(url: String): String = try {
        java.net.URI(url).host?.removePrefix("www.") ?: url
    } catch (_: Exception) {
        url
    }

    private fun baseCss(dark: Boolean): String = (if (dark) {
        ":root{color-scheme:dark;--bg:#202124;--surface:#292A2D;--chip:#303134;--fg:#E8EAED;--mu:#9AA0A6;--line:#3C4043;--ac:#8AB4F8;--shadow:0 1px 3px rgba(0,0,0,.4)}"
    } else {
        ":root{color-scheme:light;--bg:#FFFFFF;--surface:#F8F9FA;--chip:#E8EAED;--fg:#202124;--mu:#5F6368;--line:#DADCE0;--ac:#1A73E8;--shadow:0 1px 3px rgba(60,64,67,.2)}"
    }) +
        "*{box-sizing:border-box}" +
        "body{margin:0;background:var(--bg);color:var(--fg);font-family:Roboto,Arial,sans-serif;padding:0 16px 28px}" +
        "a{color:inherit;text-decoration:none}" +
        ".brand{display:flex;align-items:center;justify-content:center;gap:10px;padding:26px 0 18px;font-size:26px;font-weight:500;letter-spacing:-.3px}" +
        ".brand .dot{width:32px;height:32px;border-radius:50%;background:conic-gradient(#EA4335 0deg 90deg,#FBBC04 90deg 180deg,#34A853 180deg 270deg,#4285F4 270deg 360deg);display:inline-block;box-shadow:var(--shadow)}" +
        ".search{display:flex;align-items:center;gap:10px;background:var(--surface);border:1px solid var(--line);border-radius:28px;padding:6px 8px 6px 18px;box-shadow:var(--shadow);max-width:600px;margin:0 auto 28px}" +
        ".search input{flex:1;min-width:0;border:0;outline:none;background:transparent;color:var(--fg);font-size:15px;padding:10px 0;font-family:inherit}" +
        ".search button{border:0;border-radius:22px;background:var(--ac);color:var(--bg);font-weight:600;font-size:14px;padding:9px 18px;cursor:pointer;font-family:inherit}" +
        "h2{font-size:12px;font-weight:600;letter-spacing:.8px;text-transform:uppercase;color:var(--mu);margin:22px 0 10px;max-width:600px;margin-left:auto;margin-right:auto}" +
        ".grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(78px,1fr));gap:12px;max-width:600px;margin:0 auto}" +
        ".tile{display:flex;flex-direction:column;align-items:center;gap:7px;text-align:center;min-width:0}" +
        ".tile .ic{width:52px;height:52px;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-size:21px;font-weight:600;box-shadow:var(--shadow)}" +
        ".tile .lb{font-size:12px;color:var(--fg);width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}" +
        ".page-title{font-size:20px;font-weight:500;margin:18px 0 14px;max-width:600px;margin-left:auto;margin-right:auto}" +
        ".list{max-width:600px;margin:0 auto;background:var(--surface);border-radius:16px;overflow:hidden;border:1px solid var(--line)}" +
        ".row{display:flex;align-items:center;gap:12px;padding:11px 14px;border-bottom:1px solid var(--line);min-width:0}" +
        ".row:last-child{border-bottom:0}" +
        ".row .ic{width:36px;height:36px;border-radius:50%;flex:0 0 auto;display:flex;align-items:center;justify-content:center;color:#fff;font-weight:600;font-size:15px}" +
        ".row .ti{flex:1;min-width:0}" +
        ".row .t1{font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;display:block}" +
        ".row .t2{font-size:12px;color:var(--mu);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;display:block}" +
        ".del{color:#EA4335;font-size:12px;padding:6px;white-space:nowrap}" +
        ".empty{padding:24px;text-align:center;color:var(--mu);font-size:14px}" +
        ".clr{display:block;text-align:center;color:#EA4335;font-size:13px;padding:14px}"

    private fun hostTile(host: String): String {
        val h = esc(host)
        return "<a class='tile' href='https://$h'>" +
            "<span class='ic' style='background:${colorName(host)}'>${esc(letter(host))}</span>" +
            "<span class='lb'>$h</span></a>"
    }

    fun page(dark: Boolean, bookmarks: List<Bookmark>, history: List<HistoryItem>): String {
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Beranda Baru</title><style>").append(baseCss(dark)).append("</style></head><body>")

        sb.append("<div class='brand'><span class='dot'></span><span>SyBrow</span></div>")
        sb.append("<form class='search' action='https://dashboard.local/' method='get' autocomplete='off'>")
        sb.append("<input type='search' name='q' placeholder='Cari di web atau ketik alamat' autocomplete='off'>")
        sb.append("<button type='submit'>Cari</button></form>")

        val sites = LinkedHashMap<String, String>()
        history.forEach { sites.putIfAbsent(hostOf(it.url), it.url) }
        bookmarks.forEach { sites.putIfAbsent(hostOf(it.url), it.url) }
        val topSites = sites.keys.take(8)
        if (topSites.isNotEmpty()) {
            sb.append("<h2>Situs yang sering dikunjungi</h2><div class='grid'>")
            topSites.forEach { sb.append(hostTile(it)) }
            sb.append("</div>")
        }
        if (bookmarks.isNotEmpty()) {
            sb.append("<h2>Bookmark</h2><div class='grid'>")
            bookmarks.take(8).forEach { bm ->
                val host = hostOf(bm.url)
                val label = bm.title.ifBlank { host }
                sb.append("<a class='tile' href='").append(esc(bm.url)).append("'>")
                sb.append("<span class='ic' style='background:")
                    .append(colorName(label)).append("'>").append(esc(letter(label)))
                    .append("</span><span class='lb'>").append(esc(label)).append("</span></a>")
            }
            sb.append("</div>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    fun bookmarksPage(dark: Boolean, bookmarks: List<Bookmark>): String {
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Bookmark</title><style>").append(baseCss(dark)).append("</style></head><body>")
        sb.append("<h1 class='page-title'>Bookmark</h1><div class='list'>")
        if (bookmarks.isEmpty()) {
            sb.append("<div class='empty'>Belum ada bookmark.</div>")
        } else {
            bookmarks.forEach { bm ->
                val label = bm.title.ifBlank { hostOf(bm.url) }
                sb.append("<div class='row'>")
                sb.append("<span class='ic' style='background:")
                    .append(colorName(label)).append("'>").append(esc(letter(label)))
                    .append("</span><a class='ti' href='").append(esc(bm.url)).append("'>")
                sb.append("<span class='t1'>").append(esc(label)).append("</span>")
                sb.append("<span class='t2'>").append(esc(bm.url)).append("</span></a></div>")
            }
        }
        sb.append("</div></body></html>")
        return sb.toString()
    }

    fun historyPage(dark: Boolean, items: List<HistoryItem>, query: String): String {
        val fmt = SimpleDateFormat("d MMM, HH:mm", Locale("id", "ID"))
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Riwayat</title><style>").append(baseCss(dark)).append("</style></head><body>")
        sb.append("<h1 class='page-title'>Riwayat</h1>")
        sb.append("<form class='search' action='https://dashboard.local/history' method='get'>")
        sb.append("<input id='q' type='search' name='q' value='").append(esc(query))
            .append("' placeholder='Cari di riwayat' autocomplete='off'>")
        sb.append("<button type='submit'>Cari</button></form>")
        sb.append("<div class='list'>")
        if (items.isEmpty()) {
            sb.append("<div class='empty'>Riwayat kosong</div>")
        } else {
            items.forEach { it ->
                val label = it.title.ifBlank { hostOf(it.url) }
                sb.append("<div class='row'>")
                sb.append("<span class='ic' style='background:")
                    .append(colorName(label)).append("'>").append(esc(letter(label)))
                    .append("</span><a class='ti' href='").append(esc(it.url)).append("'>")
                sb.append("<span class='t1'>").append(esc(label)).append("</span>")
                sb.append("<span class='t2'>").append(esc(hostOf(it.url)))
                    .append(" &middot; ").append(fmt.format(it.time)).append("</span></a>")
                sb.append("<a class='del' href='https://dashboard.local/history?a=del&amp;url=")
                    .append(java.net.URLEncoder.encode(it.url, "UTF-8").replace("+", "%20"))
                    .append("'>Hapus</a></div>")
            }
            sb.append("</div><a class='clr' href='https://dashboard.local/history?a=clear'>Hapus semua riwayat</a>")
        }
        if (items.isEmpty()) sb.append("</div>")
        sb.append("<script>var qi=document.getElementById('q');if(qi){qi.addEventListener('input',function(){var v=qi.value.toLowerCase();document.querySelectorAll('.row').forEach(function(r){r.style.display=r.textContent.toLowerCase().indexOf(v)>-1?'':'none';});});}</script>")
        sb.append("</body></html>")
        return sb.toString()
    }
}
