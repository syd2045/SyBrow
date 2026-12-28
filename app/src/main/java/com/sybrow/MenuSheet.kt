package com.sybrow

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Quick Panel untuk menu titik 3: header situs + grid aksi + tautan pengaturan. */
internal object MenuSheet {

    data class Actions(
        val onNewTab: () -> Unit,
        val onPrivate: () -> Unit,
        val onBookmark: () -> Unit,
        val onShare: () -> Unit,
        val onFind: () -> Unit,
        val onHistory: () -> Unit,
        val onDownloads: () -> Unit,
        val onDesktop: () -> Unit,
        val onSettings: () -> Unit,
        val onAbout: () -> Unit
    )

    private class Tile(
        val label: String,
        val iconRes: Int,
        val active: () -> Boolean,
        val activeIconRes: Int = iconRes,
        val dismissOnClick: Boolean = true,
        val click: () -> Unit
    ) {
        lateinit var view: LinearLayout
        lateinit var icon: ImageView
        lateinit var text: TextView
    }

    fun show(
        host: MainActivity,
        siteLabel: String,
        siteIconRes: Int,
        privateMode: Boolean,
        isBookmarked: () -> Boolean,
        isDesktop: () -> Boolean,
        actions: Actions
    ) {
        val ctx = host
        val c = host.sheetPalette()
        val dp = { v: Int -> SheetUi.dp(ctx, v) }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = SheetUi.sheetBg(ctx, c.sheet)
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(SheetUi.handle(ctx, c))
        root.addView(SheetUi.header(
            ctx, c, "Menu", siteLabel, siteIconRes
        ) { host.dismissSheetView() })

        val tiles = mutableListOf(
            Tile("Tab baru", R.drawable.ic_tab_plus, { false }) { actions.onNewTab() },
            Tile("Bookmark", R.drawable.ic_star, isBookmarked, R.drawable.ic_star_filled,
                dismissOnClick = false) { actions.onBookmark() },
            Tile("Bagikan", R.drawable.ic_share, { false }) { actions.onShare() },
            Tile("Cari", R.drawable.ic_find, { false }) { actions.onFind() },
            Tile("Riwayat", R.drawable.ic_history, { false }) { actions.onHistory() },
            Tile("Unduhan", R.drawable.ic_download, { false }) { actions.onDownloads() },
            Tile("Desktop", R.drawable.ic_desktop, isDesktop, dismissOnClick = false) {
                actions.onDesktop()
            }
        )
        if (!privateMode) {
            tiles.add(1, Tile("Privat", R.drawable.ic_private, { false }) { actions.onPrivate() })
        }

        val grid = GridLayout(ctx).apply {
            columnCount = 4
            rowCount = 2
            setPadding(dp(10), dp(6), dp(10), dp(8))
        }
        tiles.forEachIndexed { idx, tile ->
            val col = idx % 4
            val row = idx / 4
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(8))
                minimumHeight = dp(76)
            }
            val icon = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            box.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
            val label = TextView(ctx).apply {
                text = tile.label
                textSize = 11f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            }
            box.addView(label, LinearLayout.LayoutParams(WRAP, WRAP))
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(row, GridLayout.FILL, 1f),
                GridLayout.spec(col, GridLayout.FILL, 1f)
            ).apply {
                setMargins(dp(3), dp(3), dp(3), dp(3))
            }
            box.layoutParams = lp
            box.setOnClickListener {
                if (tile.dismissOnClick) host.dismissSheetView()
                tile.click()
                sync(ctx, c, tiles)
            }
            grid.addView(box)
            tile.view = box
            tile.icon = icon
            tile.text = label
        }
        root.addView(grid, LinearLayout.LayoutParams(MATCH, WRAP))
        sync(ctx, c, tiles)

        val div = View(ctx).apply {
            setBackgroundColor(c.line)
            val lp = LinearLayout.LayoutParams(MATCH, dp(1))
            lp.leftMargin = dp(20)
            lp.rightMargin = dp(20)
            lp.bottomMargin = dp(8)
            layoutParams = lp
        }
        root.addView(div)
        val card = SheetUi.card(ctx, c)
        card.addView(SheetUi.settingRow(
            ctx, c, "Pengaturan", R.drawable.ic_settings, chevron = true, onClick = {
            host.dismissSheetView()
            actions.onSettings()
        }))
        card.addView(SheetUi.divider(ctx, c))
        card.addView(SheetUi.settingRow(
            ctx, c, "Tentang SyBrow", R.drawable.ic_info, chevron = true, onClick = {
            host.dismissSheetView()
            actions.onAbout()
        }))
        root.addView(card)

        host.showSheetView(root, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun sync(ctx: android.content.Context, c: Palette, tiles: List<Tile>) {
        for (t in tiles) {
            val on = t.active()
            val bg = SheetUi.roundBg(
                if (on) SheetUi.blend(c.omnibox, c.accent, 0.22f) else c.omnibox,
                SheetUi.dp(ctx, 16).toFloat()
            )
            if (on) bg.setStroke(SheetUi.dp(ctx, 1), c.accent)
            t.view.background = bg
            t.icon.setImageResource(if (on) t.activeIconRes else t.iconRes)
            SheetUi.tint(t.icon, if (on) c.accent else c.icon)
            t.text.setTextColor(if (on) c.accent else c.fg)
        }
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
}
