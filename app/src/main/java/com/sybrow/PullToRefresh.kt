package com.sybrow

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.RotateAnimation
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.min

/** Pull-to-refresh ringan tanpa library: geser ke bawah dari posisi atas halaman untuk muat ulang. */
class PullToRefresh(
    context: Context,
    private val container: FrameLayout,
    private val onRefresh: () -> Unit,
    private val enabled: () -> Boolean
) {
    private val dp = context.resources.displayMetrics.density
    private val size = (dp * 36).toInt()
    private val maxPull = dp * 110
    private val threshold = dp * 58
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { finishRefresh() }

    private val icon = ImageView(context).apply {
        setImageResource(R.drawable.ic_refresh)
        scaleType = ImageView.ScaleType.CENTER
    }
    private val indicator = FrameLayout(context).apply {
        addView(icon, FrameLayout.LayoutParams((dp * 24).toInt(), (dp * 24).toInt(), Gravity.CENTER))
        alpha = 0f
        visibility = View.GONE
        elevation = dp * 4
    }
    private val spin = RotateAnimation(
        0f, 360f,
        Animation.RELATIVE_TO_SELF, 0.5f,
        Animation.RELATIVE_TO_SELF, 0.5f
    ).apply {
        duration = 700
        repeatCount = Animation.INFINITE
        interpolator = LinearInterpolator()
    }

    private var startX = 0f
    private var startY = 0f
    private var pulling = false
    private var pullDist = 0f
    private var refreshing = false

    init {
        reattach()
    }

    /** webContainer dibersihkan tiap kali tab diganti, jadi indikator dipasang ulang. */
    fun reattach() {
        (indicator.parent as? ViewGroup)?.removeView(indicator)
        container.addView(
            indicator,
            FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = (dp * 10).toInt()
            }
        )
        indicator.translationY = -size.toFloat()
    }

    fun applyTheme(c: Palette) {
        indicator.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(c.sheet)
            setStroke(dp.toInt(), c.line)
        }
        if (Build.VERSION.SDK_INT >= 26) {
            icon.imageTintList = ColorStateList.valueOf(c.accent)
        } else {
            @Suppress("DEPRECATION") icon.setColorFilter(c.accent)
        }
    }

    fun attach(wv: WebView) {
        wv.setOnTouchListener(touch)
    }

    fun finishRefresh() {
        if (!refreshing) return
        refreshing = false
        handler.removeCallbacks(timeout)
        icon.clearAnimation()
        icon.rotation = 0f
        hide()
    }

    private val touch = View.OnTouchListener { v, ev ->
        val wv = v as? WebView
        if (wv != null && !refreshing) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = ev.x
                    startY = ev.y
                    pulling = false
                    pullDist = 0f
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - startY
                    val dx = abs(ev.x - startX)
                    val atTop = wv.scrollY <= 0
                    if (dy > dp * 6 && dx < dy * 0.7f && atTop && enabled()) {
                        pulling = true
                        pullDist = min(maxPull, dy * 0.55f)
                        renderPull()
                    } else if (pulling) {
                        pulling = false
                        pullDist = 0f
                        hide()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pulling) {
                        pulling = false
                        if (pullDist >= threshold && enabled()) startRefresh()
                        else hide()
                        pullDist = 0f
                    }
                }
            }
        }
        // Kembalikan false agar scroll, klik tautan, dan seleksi teks WebView tetap normal.
        false
    }

    private fun renderPull() {
        indicator.visibility = View.VISIBLE
        indicator.alpha = min(1f, pullDist / (dp * 36))
        indicator.translationY = -size + pullDist * 0.75f
        icon.rotation = (pullDist / maxPull) * 180f
    }

    private fun startRefresh() {
        refreshing = true
        indicator.visibility = View.VISIBLE
        indicator.animate().cancel()
        indicator.alpha = 1f
        indicator.translationY = dp * 18
        icon.clearAnimation()
        icon.startAnimation(spin)
        handler.postDelayed(timeout, 5000)
        onRefresh()
    }

    private fun hide() {
        indicator.animate().cancel()
        indicator.animate().alpha(0f).translationY(-size.toFloat()).setDuration(180)
            .withEndAction { if (!refreshing) indicator.visibility = View.GONE }
            .start()
    }
}
