package com.sybrow

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Halaman beranda lokal (dashboard.local): sambutan waktu, kutipan, pencarian, pintasan. */
object Greeting {

    fun phase(hour: Int): String = when {
        hour in 4..5 -> "subuh"
        hour in 6..10 -> "pagi"
        hour in 11..14 -> "siang"
        hour in 15..17 -> "sore"
        else -> "malam"
    }

    fun phaseLabel(phase: String): String = when (phase) {
        "subuh" -> "Subuh"
        "pagi" -> "Pagi"
        "siang" -> "Siang"
        "sore" -> "Sore"
        else -> "Malam"
    }

    private val QUOTES: Map<String, List<String>> = mapOf(
        "subuh" to listOf(
            "Subuh-subuh sudah semangat!",
            "Mau baca apa pagi buta ini?",
            "Mau browsing apa sekarang?"
        ),
        "pagi" to listOf(
            "Mau browsing apa pagi ini? \u2615",
            "Semoga harimu menyenangkan \uD83C\uDF24",
            "Mau browsing apa sekarang?"
        ),
        "siang" to listOf(
            "Siang ini mau cari apa?",
            "Jangan lupa makan siang \uD83C\uDF5A",
            "Mau browsing apa sekarang?"
        ),
        "sore" to listOf(
            "Sore santai, mau buka apa?",
            "Ada yang mau dicari sore ini?",
            "Mau browsing apa sekarang?"
        ),
        "malam" to listOf(
            "Malam ini mau cari apa?",
            "Jangan begadang ya \uD83C\uDF19",
            "Mau browsing apa sekarang?"
        )
    )

    fun clean(s: String): String = s.trim().take(60)

    private fun esc(s: String): String = ShortcutKit.esc(s)

    private fun quotesJs(): String {
        val sb = StringBuilder()
        sb.append("var Q={")
        for ((k, v) in QUOTES) {
            sb.append(k).append(":[")
            v.forEachIndexed { i, q ->
                if (i > 0) sb.append(",")
                sb.append("'").append(q.replace("'", "\\'")).append("'")
            }
            sb.append("],")
        }
        sb.append("};")
        return sb.toString()
    }

    private fun skyCss(): String = """
.gr{position:relative;overflow:hidden;border-radius:28px;padding:32px 22px 26px;color:#fff;margin-bottom:18px;box-shadow:0 16px 36px rgba(31,38,135,.28)}
@keyframes twinkle{0%,100%{opacity:.55}50%{opacity:1}}
@keyframes drift{from{transform:translateX(-6px)}to{transform:translateX(10px)}}
.gr .sky{position:absolute;inset:0}
.gr.p-subuh .sky{background:linear-gradient(180deg,#1a1d4a 0%,#4b3a7c 55%,#e28d6c 100%)}
.gr.p-pagi .sky{background:linear-gradient(180deg,#4aa3ff 0%,#9fd3ff 60%,#ffe7ad 100%)}
.gr.p-siang .sky{background:linear-gradient(180deg,#1e88e5 0%,#5fb0f5 70%,#bfe0fb 100%)}
.gr.p-sore .sky{background:linear-gradient(180deg,#5a4a8c 0%,#f0735a 60%,#ffc060 100%)}
.gr.p-malam .sky{background:linear-gradient(180deg,#060a22 0%,#14204f 70%,#283670 100%)}
.gr .sun{position:absolute;width:44px;height:44px;border-radius:50%;opacity:0;background:radial-gradient(circle at 35% 35%,#fffbd0,#ffd54a 60%,#ffb300)}
.gr.p-pagi .sun{opacity:1;right:20%;top:66px}
.gr.p-siang .sun{opacity:1;right:14%;top:16px}
.gr.p-sore .sun{opacity:1;right:9%;top:74px;background:radial-gradient(circle at 35% 35%,#ffe3bd,#ff8a3d 60%,#e64a19)}
.gr .moon{position:absolute;width:38px;height:38px;border-radius:50%;opacity:0;box-shadow:inset -10px 4px 0 0 #f6f2d2,0 0 22px 2px rgba(246,242,210,.35)}
.gr.p-malam .moon{opacity:1;right:14%;top:20px}
.gr .stars{position:absolute;inset:0;opacity:0;background-image:radial-gradient(1.5px 1.5px at 12% 22%,#fff,transparent),radial-gradient(1px 1px at 32% 12%,#fff,transparent),radial-gradient(1.5px 1.5px at 58% 30%,#fff,transparent),radial-gradient(1px 1px at 74% 14%,#fff,transparent),radial-gradient(1.5px 1.5px at 88% 38%,#fff,transparent),radial-gradient(1px 1px at 44% 44%,#fff,transparent)}
.gr.p-malam .stars{opacity:1;animation:twinkle 3s ease-in-out infinite}
.gr .cloud{position:absolute;width:110px;height:30px;border-radius:999px;background:rgba(255,255,255,.85);opacity:0}
.gr.p-pagi .cloud{opacity:1;left:12%;top:26px}
.gr.p-siang .cloud{opacity:1;left:18%;top:18px}
.gr.p-sore .cloud{opacity:.75;background:rgba(255,226,200,.9);left:10%;top:30px}
.gr .in{position:relative}
.gr .t{font-size:13px;opacity:.9;letter-spacing:.4px}
.gr .n{font-size:30px;font-weight:800;margin:8px 0 4px;text-shadow:0 2px 14px rgba(0,0,0,.28)}
.gr .wv{font-size:24px}
.gr .q{font-size:15px;opacity:.97;margin-top:4px;text-shadow:0 1px 8px rgba(0,0,0,.22)}
.gr .ch{display:inline-block;margin-top:14px;color:#fff;font-size:12px;font-weight:600;opacity:.95;text-decoration:none;background:rgba(255,255,255,.18);padding:7px 14px;border-radius:999px;border:1px solid rgba(255,255,255,.35)}
""".trimIndent()

    private fun baseCss(dark: Boolean): String {
        val vars = if (dark) {
            ":root{--bg:#0f1117;--card:#1a1d27;--fg:#ececf1;--mu:#9a9aa8;--ac:#7fa2ff}"
        } else {
            ":root{--bg:#f4f6fb;--card:#fff;--fg:#1c1b1f;--mu:#6b6b76;--ac:#3b6fe0}"
        }
        return vars +
            "body{margin:0;background:var(--bg);color:var(--fg);font-family:sans-serif;padding:18px 16px 30px;box-sizing:border-box}" +
            "a{color:var(--ac)}" +
            ".c{display:flex;gap:8px;margin-bottom:18px}" +
            ".c input{flex:1;padding:15px 18px;border-radius:999px;border:1px solid rgba(128,128,128,.18);background:var(--card);color:var(--fg);font-size:15px;box-shadow:0 6px 18px rgba(31,38,135,.10);outline:none}" +
            ".c button{padding:15px 20px;border-radius:999px;border:0;background:linear-gradient(135deg,#4F6BED,#7C4DFF);color:#fff;font-weight:700;box-shadow:0 6px 16px rgba(79,107,237,.35)}" +
            ".sec{background:var(--card);border-radius:22px;padding:18px;margin-bottom:16px;border:1px solid rgba(128,128,128,.12);box-shadow:0 6px 20px rgba(31,38,135,.07)}" +
            ".sec h2{font-size:13px;letter-spacing:.6px;text-transform:uppercase;margin:0 0 12px;color:var(--mu)}" +
            ".row{display:flex;align-items:center;gap:12px;padding:9px 2px;text-decoration:none;color:var(--fg)}" +
            ".tile{width:42px;height:42px;border-radius:14px;flex:0 0 auto;display:flex;align-items:center;justify-content:center;color:#fff;font-weight:800;font-size:17px;box-shadow:0 4px 10px rgba(31,38,135,.18)}" +
            ".row .ti{flex:1;min-width:0}.row .t1{font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}" +
            ".row .t2{font-size:11px;color:var(--mu);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}" +
            ".chips{display:flex;gap:8px;margin-bottom:14px}" +
            ".chip{padding:9px 16px;border-radius:999px;background:var(--card);color:var(--fg);text-decoration:none;font-size:13px;font-weight:600;border:1px solid rgba(128,128,128,.16);box-shadow:0 4px 12px rgba(31,38,135,.08)}" +
            ".empty{color:var(--mu);font-size:13px;padding:6px 0}" +
            ".del{color:#e5484d;text-decoration:none;font-size:12px;padding:6px}" +
            ".clr{display:inline-block;margin-top:8px;color:#e5484d;font-size:13px}"
    }

    fun page(name: String, dark: Boolean, bookmarks: List<Bookmark>, history: List<HistoryItem>): String {
        val cal = Calendar.getInstance()
        val ph = phase(cal.get(Calendar.HOUR_OF_DAY))
        val nm = clean(name)
        val greetTitle = if (nm.isBlank()) "Selamat ${phaseLabel(ph)}" else "Selamat ${phaseLabel(ph)}, $nm"
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Beranda</title><style>")
        sb.append(baseCss(dark))
        sb.append(skyCss())
        sb.append("</style></head><body>")

        sb.append("<div id='gr' class='gr p-").append(ph).append("'>")
        sb.append("<div class='sky'></div><div class='cloud'></div><div class='sun'></div><div class='moon'></div><div class='stars'></div>")
        sb.append("<div class='in'>")
        sb.append("<div class='t'>").append(esc(phaseLabel(ph)))
        sb.append(" &middot; <span id='clock'></span></div>")
        sb.append("<div class='n'>").append(esc(greetTitle))
        sb.append("<span class='wv'>&#128075;</span></div>")
        sb.append("<div class='q'><span id='grq'></span></div>")
        sb.append("<a class='ch' href='https://dashboard.local/welcome'>ubah nama</a>")
        sb.append("</div></div>")

        sb.append("<form class='c' action='https://dashboard.local/' method='get' autocomplete='off'>")
        sb.append("<input type='search' name='q' placeholder='Cari atau ketik alamat' autocomplete='off'>")
        sb.append("<button type='submit'>Cari</button></form>")

        sb.append("<div class='chips'>")
        sb.append("<a class='chip' href='https://dashboard.local/history'>Riwayat</a>")
        sb.append("<a class='chip' href='https://dashboard.local/bookmarks'>Bookmark</a>")
        sb.append("</div>")

        sb.append("<div class='sec'><h2>Terakhir dibuka</h2>")
        if (history.isEmpty()) {
            sb.append("<div class='empty'>Belum ada data.</div>")
        } else {
            history.take(8).forEach { it ->
                sb.append("<a class='row' href='").append(esc(it.url)).append("'>")
                sb.append("<span class='tile' style='background:")
                    .append(ShortcutKit.colorName(it.title)).append("'>")
                    .append(esc(ShortcutKit.letter(it.title))).append("</span>")
                sb.append("<span class='ti'><span class='t1'>").append(esc(it.title))
                    .append("</span><br><span class='t2'>").append(esc(it.url))
                    .append("</span></span></a>")
            }
        }
        sb.append("</div>")

        sb.append("<div class='sec'><h2>Bookmark</h2>")
        if (bookmarks.isEmpty()) {
            sb.append("<div class='empty'>Belum ada data.</div>")
        } else {
            bookmarks.take(8).forEach { bm ->
                sb.append("<a class='row' href='").append(esc(bm.url)).append("'>")
                sb.append("<span class='tile' style='background:")
                    .append(ShortcutKit.colorName(bm.title)).append("'>")
                    .append(esc(ShortcutKit.letter(bm.title))).append("</span>")
                sb.append("<span class='ti'><span class='t1'>").append(esc(bm.title))
                    .append("</span><br><span class='t2'>").append(esc(bm.url))
                    .append("</span></span></a>")
            }
        }
        sb.append("</div>")

        sb.append("<script>")
        sb.append(quotesJs())
        sb.append("function p(h){return h>=4&&h<6?'subuh':h>=6&&h<11?'pagi':h>=11&&h<15?'siang':h>=15&&h<18?'sore':'malam';}")
        sb.append("var ph2=p(new Date().getHours());var qs=Q[ph2]||Q.malam;")
        sb.append("document.getElementById('grq').textContent=qs[Math.floor(Math.random()*qs.length)];")
        sb.append("function tick(){var d=new Date();var el=document.getElementById('clock');if(el)el.textContent=('0'+d.getHours()).slice(-2)+':'+('0'+d.getMinutes()).slice(-2);}tick();setInterval(tick,20000);")
        sb.append("</script></body></html>")
        return sb.toString()
    }

    fun bookmarksPage(dark: Boolean, bookmarks: List<Bookmark>): String {
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Bookmark</title><style>").append(baseCss(dark)).append("</style></head><body>")
        sb.append("<h1 style='font-size:20px;margin:4px 0 12px'>Bookmark</h1>")
        sb.append("<div class='sec'>")
        if (bookmarks.isEmpty()) {
            sb.append("<div class='empty'>Belum ada data.</div>")
        } else {
            bookmarks.forEach { bm ->
                sb.append("<div class='row'>")
                sb.append("<span class='tile' style='background:")
                    .append(ShortcutKit.colorName(bm.title)).append("'>")
                    .append(esc(ShortcutKit.letter(bm.title))).append("</span>")
                sb.append("<a class='ti' style='text-decoration:none;color:inherit' href='")
                    .append(esc(bm.url)).append("'>")
                sb.append("<span class='t1'>").append(esc(bm.title))
                    .append("</span><br><span class='t2'>").append(esc(bm.url))
                    .append(" &middot; ").append(esc(bm.folder)).append("</span></a>")
                sb.append("</div>")
            }
        }
        sb.append("</div></body></html>")
        return sb.toString()
    }

    fun historyPage(dark: Boolean, items: List<HistoryItem>, query: String): String {
        val fmt = SimpleDateFormat("d MMM yyyy HH:mm", Locale("id", "ID"))
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Riwayat</title><style>").append(baseCss(dark)).append("</style></head><body>")
        sb.append("<h1 style='font-size:20px;margin:4px 0 12px'>Riwayat</h1>")
        sb.append("<form class='c' action='https://dashboard.local/history' method='get'>")
        sb.append("<input id='q' type='search' name='q' value='").append(esc(query))
            .append("' placeholder='Cari di riwayat' autocomplete='off'>")
        sb.append("<button type='submit'>Cari</button></form>")
        sb.append("<div class='sec'>")
        if (items.isEmpty()) {
            sb.append("<div class='empty'>Riwayat kosong</div>")
        } else {
            items.forEach { it ->
                sb.append("<div class='row'>")
                sb.append("<span class='tile' style='background:")
                    .append(ShortcutKit.colorName(it.title)).append("'>")
                    .append(esc(ShortcutKit.letter(it.title))).append("</span>")
                sb.append("<a class='ti' style='text-decoration:none;color:inherit' href='")
                    .append(esc(it.url)).append("'>")
                sb.append("<span class='t1'>").append(esc(it.title))
                    .append("</span><br><span class='t2'>").append(esc(it.url))
                    .append(" &middot; ").append(fmt.format(it.time)).append("</span></a>")
                sb.append("<a class='del' href='https://dashboard.local/history?a=del&amp;url=")
                    .append(java.net.URLEncoder.encode(it.url, "UTF-8").replace("+", "%20"))
                    .append("'>Hapus</a>")
                sb.append("</div>")
            }
            sb.append("<a class='clr' href='https://dashboard.local/history?a=clear'>Hapus semua</a>")
        }
        sb.append("</div>")
        sb.append("<script>var qi=document.getElementById('q');if(qi){qi.addEventListener('input',function(){var v=qi.value.toLowerCase();document.querySelectorAll('.row').forEach(function(r){r.style.display=r.textContent.toLowerCase().indexOf(v)>-1?'':'none';});});}</script>")
        sb.append("</body></html>")
        return sb.toString()
    }

    fun welcomePage(dark: Boolean, name: String): String {
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Selamat datang</title><style>").append(baseCss(dark)).append("</style></head><body>")
        sb.append("<div class='e' style='font-size:44px;text-align:center'>&#128075;</div>")
        sb.append("<h1 style='font-size:20px;text-align:center'>Siapa namamu?</h1>")
        sb.append("<p style='text-align:center;color:var(--mu)'>Nama dipakai untuk sambutan di beranda.</p>")
        sb.append("<form class='c' action='https://dashboard.local/setname' method='get' autocomplete='off'>")
        sb.append("<input type='text' name='name' value='").append(esc(name))
            .append("' placeholder='Nama kamu' autocomplete='off'>")
        sb.append("<button type='submit'>Simpan</button></form>")
        sb.append("</body></html>")
        return sb.toString()
    }
}
