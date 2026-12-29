package com.sybrow

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Settings bertab (Umum | Privasi | Tentang) dengan kartu, switch, dan status pill. */
internal object SettingsSheet {

    data class Actions(
        val isPrivate: () -> Boolean,
        val engineName: () -> String,
        val textZoom: () -> Int,
        val adblock: () -> Boolean,
        val appTheme: () -> Int,
        val webTheme: () -> Int,
        val panicButton: () -> Boolean,
        val decoy: () -> Boolean,
        val hasPanicPin: () -> Boolean,
        val autofillLabel: () -> String,
        val versionName: () -> String,
        val webViewVersion: () -> String,
        val onEngine: () -> Unit,
        val onTextZoom: () -> Unit,
        val onAdblock: (Boolean) -> Unit,
        val onAppTheme: (Int) -> Unit,
        val onWebTheme: (Int) -> Unit,
        val onBookmarks: () -> Unit,
        val onAutofill: () -> Unit,
        val onUpdate: () -> Unit,
        val onSecurity: () -> Unit,
        val onPanicButton: (Boolean) -> Unit,
        val onDecoy: (Boolean) -> Unit,
        val onPanicPin: () -> Unit,
        val onClearPanicPin: () -> Unit,
        val onTestPanic: () -> Unit,
        val onBackup: () -> Unit,
        val onRestore: () -> Unit,
        val onClearData: () -> Unit,
        val onAbout: () -> Unit,
        val onOpenWebViewStore: () -> Unit
    )

    fun show(host: MainActivity, actions: Actions) {
        val ctx = host
        val c = host.sheetPalette()
        val dp = { v: Int -> SheetUi.dp(ctx, v) }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = SheetUi.sheetBg(ctx, c.sheet)
            setPadding(0, dp(8), 0, dp(10))
        }
        root.addView(SheetUi.handle(ctx, c))
        root.addView(SheetUi.header(
            ctx, c, "Pengaturan", "SyBrow ${actions.versionName()}",
            iconRes = R.drawable.ic_settings
        ) { host.dismissSheetView() })

        val tabs = arrayOf("Umum", "Privasi", "Tentang")
        val tabViews = mutableListOf<TextView>()
        val tabBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), 0, dp(12), 0)
        }
        tabs.forEach { name ->
            val tv = TextView(ctx).apply {
                text = name
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(11))
                background = SheetUi.ripple(c.line)
                layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
            }
            tabBar.addView(tv)
            tabViews.add(tv)
        }
        val indicator = View(ctx).apply {
            background = SheetUi.roundBg(c.accent, dp(2).toFloat())
        }
        val tabHeader = FrameLayout(ctx).apply {
            addView(tabBar, FrameLayout.LayoutParams(MATCH, WRAP))
            addView(indicator, FrameLayout.LayoutParams(0, dp(3), Gravity.BOTTOM))
        }
        root.addView(tabHeader, LinearLayout.LayoutParams(MATCH, WRAP))

        val dividerTop = View(ctx).apply { setBackgroundColor(c.line) }
        root.addView(dividerTop, LinearLayout.LayoutParams(MATCH, dp(1)))

        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(ctx).apply {
            addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        var selected = 0
        fun select(index: Int) {
            selected = index
            tabViews.forEachIndexed { i, tv ->
                tv.setTextColor(if (i == selected) c.accent else c.muted)
                tv.typeface = if (i == selected) android.graphics.Typeface.DEFAULT_BOLD
                else android.graphics.Typeface.DEFAULT
            }
            val full = tabBar.width - dp(24)
            val third = if (full > 0) full / 3 else 0
            indicator.layoutParams = indicator.layoutParams.apply { width = third }
            indicator.translationX = dp(12) + (third * selected).toFloat()
            when (selected) {
                0 -> renderUmum(ctx, c, content, actions)
                1 -> renderPrivasi(ctx, c, content, actions)
                else -> renderTentang(ctx, c, content, actions)
            }
        }
        tabViews.forEachIndexed { idx, tv -> tv.setOnClickListener { select(idx) } }
        tabHeader.post { select(selected) }

        host.showSheetView(root, (ctx.resources.displayMetrics.heightPixels * 0.85).toInt())
    }

    private fun renderUmum(
        ctx: android.content.Context, c: Palette, box: LinearLayout, a: Actions
    ) {
        box.removeAllViews()
        box.addView(SheetUi.sectionLabel(ctx, c, "TAMPILAN & BROWSING"))
        val look = SheetUi.card(ctx, c)
        look.addView(SheetUi.settingRow(
            ctx, c, "Mesin pencari", R.drawable.ic_search,
            pill = a.engineName(), chevron = true, onClick = a.onEngine
        ))
        look.addView(SheetUi.divider(ctx, c))
        look.addView(SheetUi.settingRow(
            ctx, c, "Ukuran teks", R.drawable.ic_text,
            pill = "${a.textZoom()}%", chevron = true, onClick = a.onTextZoom
        ))
        look.addView(SheetUi.divider(ctx, c))
        look.addView(SheetUi.settingRow(
            ctx, c, "Blokir iklan", R.drawable.ic_shield,
            switchChecked = a.adblock(), onSwitch = a.onAdblock
        ))
        look.addView(SheetUi.divider(ctx, c))
        look.addView(SheetUi.choiceRow(
            ctx, c, "Tema situs", R.drawable.ic_moon,
            Store.themeNames, a.webTheme(), a.onWebTheme
        ))
        if (!a.isPrivate()) {
            look.addView(SheetUi.divider(ctx, c))
            look.addView(SheetUi.choiceRow(
                ctx, c, "Tema aplikasi", R.drawable.ic_palette,
                Store.themeNames, a.appTheme(), a.onAppTheme
            ))
        }
        box.addView(look)

        box.addView(SheetUi.sectionLabel(ctx, c, "KONTEN"))
        val content = SheetUi.card(ctx, c)
        content.addView(SheetUi.settingRow(
            ctx, c, "Bookmark", R.drawable.ic_star, chevron = true, onClick = a.onBookmarks
        ))
        content.addView(SheetUi.divider(ctx, c))
        content.addView(SheetUi.settingRow(
            ctx, c, "Isi otomatis", R.drawable.ic_edit,
            pill = a.autofillLabel(), chevron = true, onClick = a.onAutofill
        ))
        content.addView(SheetUi.divider(ctx, c))
        content.addView(SheetUi.settingRow(
            ctx, c, "Periksa pembaruan", R.drawable.ic_update,
            chevron = true, onClick = a.onUpdate
        ))
        box.addView(content)
    }

    private fun renderPrivasi(
        ctx: android.content.Context, c: Palette, box: LinearLayout, a: Actions
    ) {
        box.removeAllViews()
        box.addView(SheetUi.sectionLabel(ctx, c, "KEAMANAN"))
        val sec = SheetUi.card(ctx, c)
        if (!a.isPrivate()) {
            sec.addView(SheetUi.settingRow(
                ctx, c, "Pengaman", R.drawable.ic_lock, chevron = true, onClick = a.onSecurity
            ))
            sec.addView(SheetUi.divider(ctx, c))
            sec.addView(SheetUi.settingRow(
                ctx, c, "Tombol panik", R.drawable.ic_panic,
                switchChecked = a.panicButton(), onSwitch = a.onPanicButton
            ))
            sec.addView(SheetUi.divider(ctx, c))
            sec.addView(SheetUi.settingRow(
                ctx, c, "Layar samar", R.drawable.ic_panic,
                iconColor = c.muted,
                switchChecked = a.decoy(), onSwitch = a.onDecoy
            ))
            sec.addView(SheetUi.divider(ctx, c))
            sec.addView(SheetUi.settingRow(
                ctx, c, "PIN panik", R.drawable.ic_lock,
                pill = if (a.hasPanicPin()) "Atur ulang" else "Atur",
                chevron = true, onClick = a.onPanicPin
            ))
            if (a.hasPanicPin()) {
                sec.addView(SheetUi.divider(ctx, c))
                sec.addView(SheetUi.settingRow(
                    ctx, c, "Hapus PIN panik", R.drawable.ic_trash,
                    danger = true, chevron = true, onClick = a.onClearPanicPin
                ))
            }
            sec.addView(SheetUi.divider(ctx, c))
            sec.addView(SheetUi.settingRow(
                ctx, c, "Uji layar panik", R.drawable.ic_panic,
                iconColor = c.danger, chevron = true, onClick = a.onTestPanic
            ))
        } else {
            sec.addView(SheetUi.settingRow(
                ctx, c, "Mode privat aktif", R.drawable.ic_private,
                value = "pengaman tidak tersedia"
            ))
        }
        box.addView(sec)

        box.addView(SheetUi.sectionLabel(ctx, c, "DATA"))
        val data = SheetUi.card(ctx, c)
        data.addView(SheetUi.settingRow(
            ctx, c, "Cadangkan data", R.drawable.ic_download,
            chevron = true, onClick = a.onBackup
        ))
        data.addView(SheetUi.divider(ctx, c))
        data.addView(SheetUi.settingRow(
            ctx, c, "Pulihkan dari berkas", R.drawable.ic_update,
            chevron = true, onClick = a.onRestore
        ))
        data.addView(SheetUi.divider(ctx, c))
        data.addView(SheetUi.settingRow(
            ctx, c, "Hapus data penjelajahan", R.drawable.ic_trash,
            danger = true, chevron = true, onClick = a.onClearData
        ))
        box.addView(data)
        box.addView(SheetUi.note(
            ctx, c,
            "Cadangan memuat bookmark, riwayat, tab, pengaturan, PIN, dan cookie login. " +
                "Situs yang menyimpan sesi di localStorage tidak ikut dipulihkan."
        ))
    }

    private fun renderTentang(
        ctx: android.content.Context, c: Palette, box: LinearLayout, a: Actions
    ) {
        box.removeAllViews()
        box.addView(SheetUi.sectionLabel(ctx, c, "APLIKASI"))
        val info = SheetUi.card(ctx, c)
        info.addView(SheetUi.settingRow(
            ctx, c, "SyBrow", R.drawable.ic_info,
            pill = "v${a.versionName()}", chevron = true, onClick = a.onAbout
        ))
        info.addView(SheetUi.divider(ctx, c))
        info.addView(SheetUi.settingRow(
            ctx, c, "Android System WebView", R.drawable.ic_globe,
            pill = a.webViewVersion().ifBlank { "tidak diketahui" },
            chevron = true, onClick = a.onOpenWebViewStore
        ))
        box.addView(info)

        box.addView(SheetUi.sectionLabel(ctx, c, "SUMBER"))
        val more = SheetUi.card(ctx, c)
        more.addView(SheetUi.settingRow(
            ctx, c, "Periksa pembaruan", R.drawable.ic_update,
            chevron = true, onClick = a.onUpdate
        ))
        more.addView(SheetUi.divider(ctx, c))
        more.addView(SheetUi.settingRow(
            ctx, c, "Tentang pengembang", R.drawable.ic_share,
            pill = "syd2045/SyBrow", chevron = true, onClick = a.onAbout
        ))
        box.addView(more)
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
}
