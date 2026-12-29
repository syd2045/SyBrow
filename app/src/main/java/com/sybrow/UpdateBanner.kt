package com.sybrow

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.regex.Pattern

/** Banner pembaruan besar di layar utama, menampilkan changelog lengkap tanpa pemotongan. */
internal object UpdateBanner {

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private var info: UpdateKit.Info? = null

    fun isShowing(): Boolean = info != null

    fun show(host: MainActivity, data: UpdateKit.Info) {
        info = data
        render(host, animate = true)
    }

    /** Gambar ulang saat tema aplikasi berubah. */
    fun redraw(host: MainActivity) {
        if (info != null) render(host, animate = false)
    }

    fun dismiss(host: MainActivity) {
        info = null
        host.updateBannerHost().removeAllViews()
        host.updateBannerHost().visibility = View.GONE
    }

    private fun render(host: MainActivity, animate: Boolean) {
        val data = info ?: return
        val c = host.sheetPalette()
        val dp = { v: Int -> SheetUi.dp(host, v) }
        val holder = host.updateBannerHost()
        holder.removeAllViews()

        val card = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            background = SheetUi.roundBg(
                SheetUi.blend(c.sheet, c.omnibox, 0.25f), dp(20).toFloat()
            ).apply { setStroke(dp(1), SheetUi.blend(c.line, c.accent, 0.4f)) }
            elevation = dp(10).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        // Header: ikon, judul, versi, tombol tutup
        val head = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = ImageView(host).apply {
            setImageResource(R.drawable.ic_update)
            SheetUi.tint(this, c.accent)
            background = SheetUi.roundBg(
                SheetUi.blend(c.omnibox, c.accent, 0.2f), dp(12).toFloat()
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
            val lp = LinearLayout.LayoutParams(dp(38), dp(38))
            lp.rightMargin = dp(12)
            layoutParams = lp
        }
        head.addView(badge)
        val titles = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(host).apply {
            text = "Pembaruan tersedia"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(c.fg)
            maxLines = 1
        })
        titles.addView(TextView(host).apply {
            text = "v${data.version} · terpasang v${UpdateKit.curVersion(host)}"
            textSize = 12f
            setTextColor(c.muted)
            maxLines = 1
            setPadding(0, dp(2), 0, 0)
        })
        head.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(ImageButton(host).apply {
            setImageResource(R.drawable.ic_close)
            background = SheetUi.ripple(c.line)
            SheetUi.tint(this, c.icon)
            contentDescription = "Tutup"
            setOnClickListener { dismiss(host) }
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        card.addView(head)

        // Label + changelog lengkap yang bisa digulir
        card.addView(TextView(host).apply {
            text = "CATATAN RILIS"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.09f
            setTextColor(c.accent)
            setPadding(0, dp(14), 0, dp(6))
        })

        val maxList = (host.resources.displayMetrics.heightPixels * 0.32)
            .toInt().coerceAtMost(dp(300))
        val changelog = TextView(host).apply {
            text = formatChangelog(data.body, c)
            textSize = 13.5f
            setTextColor(c.fg)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val scroll = ScrollView(host).apply {
            background = SheetUi.roundBg(c.omnibox, dp(12).toFloat())
            addView(changelog, LinearLayout.LayoutParams(MATCH, WRAP))
            val lp = LinearLayout.LayoutParams(MATCH, maxList)
            lp.bottomMargin = dp(10)
            layoutParams = lp
        }
        card.addView(scroll)

        card.addView(TextView(host).apply {
            text = "Lihat rilis lengkap di GitHub ↗"
            textSize = 12f
            setTextColor(c.accent)
            setPadding(dp(2), 0, dp(2), dp(12))
            setOnClickListener {
                try {
                    host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(data.releaseUrl)))
                } catch (_: Exception) {
                }
            }
        })

        // Tombol utama + sekunder
        val actions = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        val btnUpdate = TextView(host).apply {
            text = "Perbarui sekarang"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(c.onAccent)
            background = SheetUi.roundBg(c.accent, dp(12).toFloat())
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener {
                dismiss(host)
                UpdateKit.beginUpdate(host, data)
            }
        }
        val btnLater = TextView(host).apply {
            text = "Nanti"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(c.fg)
            background = SheetUi.roundBg(c.omnibox, dp(12).toFloat())
                .apply { setStroke(dp(1), c.line) }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { dismiss(host) }
        }
        actions.addView(btnUpdate, LinearLayout.LayoutParams(0, WRAP, 1.6f).apply {
            rightMargin = dp(8)
        })
        actions.addView(btnLater, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(actions)

        card.addView(TextView(host).apply {
            text = "Lewati versi ini"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(c.muted)
            setPadding(dp(8), dp(10), dp(8), 0)
            setOnClickListener {
                UpdateKit.skipVersion(host, data.version)
                dismiss(host)
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        holder.addView(card)
        holder.visibility = View.VISIBLE
        if (animate) {
            holder.alpha = 0f
            holder.translationY = -dp(12).toFloat()
            holder.animate().alpha(1f).translationY(0f).setDuration(220).start()
        } else {
            holder.alpha = 1f
            holder.translationY = 0f
        }
    }

    /** Ubah catatan rilis GitHub menjadi teks rapi tanpa memotong isinya. */
    private fun formatChangelog(raw: String, c: Palette): CharSequence {
        val body = raw.trim()
        if (body.isEmpty()) return "Catatan rilis tidak tersedia pada pembaruan ini."
        val out = SpannableStringBuilder()
        var inCode = false
        for (line in body.replace("\r\n", "\n").split("\n")) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                inCode = !inCode
                continue
            }
            if (trimmed.isEmpty()) {
                if (out.isNotEmpty()) out.append('\n')
                continue
            }
            val heading = Pattern.compile("^#{1,6}\\s*(.+)$").matcher(trimmed)
            val bullet = Pattern.compile("^[-*+]\\s+(.+)$").matcher(trimmed)
            val isHeading = heading.find()
            val isBullet = !isHeading && bullet.find()
            val start = out.length
            val content = when {
                isHeading -> cleanInline(heading.group(1)!!)
                isBullet -> "• " + cleanInline(bullet.group(1)!!)
                inCode -> trimmed
                else -> cleanInline(trimmed)
            }
            out.append(content).append('\n')
            if (isHeading || isBullet) {
                out.setSpan(
                    ForegroundColorSpan(if (isHeading) c.accent else c.fg),
                    start, start + content.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            if (isHeading) {
                out.setSpan(
                    StyleSpan(Typeface.BOLD),
                    start, start + content.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return out
    }

    private val INLINE_MD = Regex(
        "\\[([^\\]]+)\\]\\([^)]+\\)|\\*\\*([^*]+)\\*\\*|__([^_]+)__|`([^`]+)`"
    )

    private fun cleanInline(s: String): String = INLINE_MD.replace(s) { m ->
        (1 until m.groupValues.size).map { m.groupValues[it] }
            .firstOrNull { it.isNotEmpty() } ?: m.value
    }
}
