package com.sybrow

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Komponen bersama untuk bottom sheet modern (Menu, Settings, dan sub-sheet). */
internal object SheetUi {

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun roundBg(fill: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fill)
    }

    fun sheetBg(ctx: Context, color: Int): GradientDrawable {
        val r = dp(ctx, 22).toFloat()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(color)
        }
    }

    fun ripple(color: Int): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(color), null, null)

    fun tint(iv: ImageView, color: Int) {
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            iv.imageTintList = ColorStateList.valueOf(color)
        } else {
            iv.setColorFilter(color)
        }
    }

    fun blend(a: Int, b: Int, ratio: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1f - ratio) +
            ((b shr shift) and 0xFF) * ratio).toInt()
        return Color.rgb(ch(16), ch(8), ch(0))
    }

    fun handle(ctx: Context, c: Palette): View = View(ctx).apply {
        background = roundBg(c.line, dp(ctx, 2).toFloat())
        val lp = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 4))
        lp.gravity = Gravity.CENTER_HORIZONTAL
        lp.bottomMargin = dp(ctx, 4)
        layoutParams = lp
    }

    fun icon(ctx: Context, res: Int, color: Int, sizeDp: Int = 20): ImageView =
        ImageView(ctx).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_CENTER
            tint(this, color)
            val lp = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
            lp.rightMargin = dp(ctx, 14)
            layoutParams = lp
        }

    fun closeButton(ctx: Context, c: Palette, onClick: () -> Unit): ImageButton =
        ImageButton(ctx).apply {
            setImageResource(R.drawable.ic_close)
            background = ripple(c.line)
            val lp = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36))
            lp.leftMargin = dp(ctx, 6)
            layoutParams = lp
            tint(this, c.icon)
            setOnClickListener { onClick() }
        }

    fun header(
        ctx: Context,
        c: Palette,
        title: String,
        subtitle: String = "",
        iconRes: Int? = null,
        onClose: (() -> Unit)? = null
    ): LinearLayout {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 18), dp(ctx, 6), dp(ctx, 12), dp(ctx, 8))
        }
        if (iconRes != null) bar.addView(icon(ctx, iconRes, c.icon, 18).apply {
            (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(ctx, 10)
        })
        val txt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        txt.addView(TextView(ctx).apply {
            text = title
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(c.fg)
            maxLines = 1
        })
        if (subtitle.isNotBlank()) {
            txt.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 12f
                setTextColor(c.muted)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(ctx, 1), 0, 0)
            })
        }
        bar.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (onClose != null) bar.addView(closeButton(ctx, c, onClose))
        return bar
    }

    fun sectionLabel(ctx: Context, c: Palette, text: String): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(c.muted)
            val lp = LinearLayout.LayoutParams(WRAP, dp(ctx, 28))
            lp.leftMargin = dp(ctx, 20)
            lp.rightMargin = dp(ctx, 20)
            layoutParams = lp
            gravity = Gravity.CENTER_VERTICAL
        }

    fun card(ctx: Context, c: Palette): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(blend(c.sheet, c.omnibox, 0.6f), dp(ctx, 16).toFloat())
            val lp = LinearLayout.LayoutParams(MATCH, WRAP)
            lp.leftMargin = dp(ctx, 12)
            lp.rightMargin = dp(ctx, 12)
            lp.bottomMargin = dp(ctx, 8)
            layoutParams = lp
        }

    fun divider(ctx: Context, c: Palette): View = View(ctx).apply {
        setBackgroundColor(c.line)
        val lp = LinearLayout.LayoutParams(MATCH, dp(ctx, 1))
        lp.leftMargin = dp(ctx, 16)
        lp.rightMargin = dp(ctx, 16)
        layoutParams = lp
    }

    fun pill(ctx: Context, c: Palette, text: String, accent: Boolean = false): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = 11.5f
            setTextColor(if (accent) c.accent else c.muted)
            background = roundBg(if (accent) blend(c.omnibox, c.accent, 0.18f) else c.omnibox, dp(ctx, 10).toFloat())
            setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.rightMargin = dp(ctx, 8)
            layoutParams = lp
        }

    fun switchView(ctx: Context, c: Palette, checked: Boolean): Switch =
        Switch(ctx).apply {
            isChecked = checked
            switchMinWidth = dp(ctx, 44)
            switchPadding = dp(ctx, 4)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(c.onAccent, c.sheet)
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(blend(c.accent, c.sheet, 0.35f), c.line)
            )
        }

    /** Satu baris pengaturan: ikon, judul, opsional pill/nilai/centang/chevron/switch. */
    fun settingRow(
        ctx: Context,
        c: Palette,
        label: String,
        iconRes: Int? = null,
        iconColor: Int? = null,
        pill: String? = null,
        pillAccent: Boolean = false,
        value: String? = null,
        check: Boolean = false,
        chevron: Boolean = false,
        switchChecked: Boolean? = null,
        danger: Boolean = false,
        onClick: (() -> Unit)? = null,
        onSwitch: ((Boolean) -> Unit)? = null
    ): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(c.line)
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        }
        if (iconRes != null) {
            row.addView(icon(ctx, iconRes, iconColor ?: if (danger) c.danger else c.icon, 20))
        }
        row.addView(TextView(ctx).apply {
            this.text = label
            textSize = 14.5f
            setTextColor(if (danger) c.danger else c.fg)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))

        if (pill != null) row.addView(pill(ctx, c, pill, pillAccent))
        if (value != null) {
            row.addView(TextView(ctx).apply {
                this.text = value
                textSize = 12.5f
                setTextColor(c.muted)
                maxLines = 1
                val lp = LinearLayout.LayoutParams(WRAP, WRAP)
                lp.rightMargin = dp(ctx, 8)
                layoutParams = lp
            })
        }
        if (check) {
            row.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_check)
                val lp = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
                lp.rightMargin = dp(ctx, 8)
                layoutParams = lp
                tint(this, c.accent)
            })
        }
        if (chevron) {
            row.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_chevron)
                val lp = LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18))
                lp.rightMargin = dp(ctx, 2)
                layoutParams = lp
                tint(this, if (danger) c.danger else c.muted)
            })
        }
        if (switchChecked != null) {
            val sw = switchView(ctx, c, switchChecked)
            row.addView(sw)
            if (onSwitch != null) {
                sw.setOnCheckedChangeListener { _, on -> onSwitch(on) }
                row.setOnClickListener { sw.isChecked = !sw.isChecked }
            }
        } else {
            row.setOnClickListener { onClick?.invoke() }
        }
        return row
    }

    fun note(ctx: Context, c: Palette, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 11.5f
        setTextColor(c.muted)
        setPadding(dp(ctx, 20), dp(ctx, 2), dp(ctx, 20), dp(ctx, 10))
    }

    /** Baris pilihan tiga opsi (mis. Sesuai sistem / Terang / Gelap). */
    fun choiceRow(
        ctx: Context,
        c: Palette,
        label: String,
        iconRes: Int,
        options: Array<String>,
        selected: Int,
        onSelect: (Int) -> Unit
    ): LinearLayout {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(ctx, 10))
        }
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 6))
        }
        top.addView(icon(ctx, iconRes, c.icon, 20))
        top.addView(TextView(ctx).apply {
            this.text = label
            textSize = 14.5f
            setTextColor(c.fg)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        box.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        val seg = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundBg(c.omnibox, dp(ctx, 10).toFloat())
            setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3))
            val lp = LinearLayout.LayoutParams(MATCH, WRAP)
            lp.leftMargin = dp(ctx, 14)
            lp.rightMargin = dp(ctx, 14)
            layoutParams = lp
        }
        options.forEachIndexed { i, opt ->
            val on = i == selected
            seg.addView(TextView(ctx).apply {
                text = opt
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(ctx, 4), dp(ctx, 7), dp(ctx, 4), dp(ctx, 7))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = if (on) roundBg(c.accent, dp(ctx, 8).toFloat()) else ripple(c.line)
                setTextColor(if (on) c.onAccent else c.muted)
                typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setOnClickListener { onSelect(i) }
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        box.addView(seg)
        return box
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
}
