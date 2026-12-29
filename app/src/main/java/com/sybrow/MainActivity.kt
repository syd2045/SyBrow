package com.sybrow

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.Patterns
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.sybrow.databinding.ActivityMainBinding
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

data class BrowserTab(
    val id: Long = System.nanoTime(),
    val webView: WebView,
    val isPrivate: Boolean = false,
    var title: String = "Tab Baru",
    var url: String = HOME_URL,
    var loading: Boolean = false,
    var progress: Int = 0,
    var desktop: Boolean = false,
    var hasVideo: Boolean = false
)

private data class SheetRow(
    val label: String,
    val sub: String = "",
    val divider: Boolean = false,
    val selected: Boolean = false,
    val delete: (() -> Unit)? = null,
    val action: () -> Unit = {}
)

private data class PendingDownload(
    val url: String,
    val userAgent: String,
    val contentDisposition: String?,
    val mimeType: String?,
    val cookie: String?
)

private data class SuggestItem(
    val text: String,
    val icon: Int,
    val url: String = text,
    val removable: Boolean = false
)

const val HOME_URL = "https://dashboard.local/"
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"

private const val RC_FILE = 41
private const val RC_STORAGE = 42
private const val RC_SITE_PERM = 45
private const val RC_LOCATION = 46
private const val ERROR_TITLE = "Halaman tidak dapat dijangkau"

open class MainActivity : Activity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: Store
    private var sec: SecurityKit? = null

    private val tabs = mutableListOf<BrowserTab>()
    private var activeTabIndex = -1

    private var openDialog: AlertDialog? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingDownload: PendingDownload? = null
    private var pendingSiteRequest: PermissionRequest? = null
    private var pendingGeo: Pair<String?, GeolocationPermissions.Callback>? = null

    // Panik
    private var panicOverlay: View? = null

    // Cari di halaman
    private var findDialog: AlertDialog? = null
    private var findCountView: TextView? = null
    private var findWeb: WebView? = null

    // Saran omnibox
    private var settingText = false
    private val suggestHandler = Handler(Looper.getMainLooper())
    private var suggestToken = 0
    private var suggestRunnable: Runnable? = null
    private val ghostSpan = Object()
    private var inlineCompletion = ""
    private var inlineStart = 0
    private var suggestItems: List<SuggestItem> = emptyList()
    private var suggestSelected = -1
    private var suggestRows: List<View> = emptyList()
    private var suggestTyped = ""

    // Bottom sheet
    private var sheetPopup: PopupWindow? = null
    private var sheetDim: View? = null
    private var webViewFailWarned = false
    private var lastTabCount = -1
    private lateinit var pull: PullToRefresh

    open fun isPrivMode(): Boolean = false
    private fun privMode(): Boolean = isPrivMode()

    /** Jendela privat selalu gelap supaya seluruh UI-nya seragam. */
    private fun isDark(): Boolean = privMode() || Store.resolveTheme(store.appTheme, this)

    private fun isWebDark(): Boolean = Store.resolveTheme(store.webTheme, this)

    private var lastUiNight = false

    private fun c(): Palette = Palette.of(isDark())

    private fun themeFor(dark: Boolean): Int = if (dark) R.style.SyBrow_Dark else R.style.SyBrow_Light

    private fun color(hex: String): Int = Color.parseColor(hex)

    // ------------------------------------------------------------------ siklus

    override fun onCreate(savedInstanceState: Bundle?) {
        store = Store(this)
        WallpaperKit.init(this)
        lastUiNight = Store.isSystemDark(this)
        setTheme(themeFor(isDark()))
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        if (!privMode()) sec = SecurityKit(this).also {
            it.onLock = {
                dismissSheet()
                closeFind()
                openDialog?.cancel(); openDialog = null
                exitFullscreen()
            }
        }

        setupToolbar()
        pull = PullToRefresh(
            this,
            binding.webContainer,
            onRefresh = { currentTab()?.webView?.reload() }
        ) {
            binding.suggestBox.visibility != View.VISIBLE &&
                sheetPopup?.isShowing != true && !binding.etUrl.hasFocus()
        }
        applyDark()

        val intentUrl = webUrlFrom(intent)
            ?: intent?.getStringExtra(PrivateActivity.EXTRA_URL)?.takeIf { it.startsWith("http") }
        val savedState = savedInstanceState?.getStringArrayList(STATE_URLS)
        val (storedUrls, storedActive) = if (privMode()) emptyList<String>() to 0 else store.loadTabs()

        when {
            privMode() -> newTab(intentUrl ?: HOME_URL, isPrivate = true, select = true)
            !savedState.isNullOrEmpty() -> {
                savedState.forEach { newTab(it, isPrivate = false, select = false) }
                val act = savedInstanceState?.getInt(STATE_ACTIVE, 0) ?: 0
                if (tabs.isNotEmpty()) switchToTab(act.coerceIn(0, tabs.lastIndex))
            }
            else -> {
                storedUrls.forEach { newTab(it, isPrivate = false, select = false) }
                when {
                    intentUrl != null -> newTab(intentUrl, isPrivate = false, select = true)
                    tabs.isNotEmpty() -> switchToTab(storedActive.coerceIn(0, tabs.lastIndex))
                    else -> newTab(HOME_URL, isPrivate = false, select = true)
                }
            }
        }

        maybeWarnWebView()
        if (!privMode()) {
            UpdateKit.check(this, manual = false) { info -> UpdateBanner.show(this, info) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_URLS, ArrayList(tabs.map { it.url }))
        outState.putInt(STATE_ACTIVE, activeTabIndex)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = webUrlFrom(intent) ?: return
        newTab(url, isPrivate = privMode(), select = true)
    }

    override fun onStart() {
        super.onStart()
        currentTab()?.webView?.onResume()
    }

    override fun onResume() {
        super.onResume()
        syncSystemThemeIfChanged()
        currentTab()?.webView?.onResume()
        sec?.onResume()
        sec?.externalOpen = fileCallback != null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncSystemThemeIfChanged()
    }

    /** Ikut perubahan tema sistem saat salah satu tema memakai opsi "Sesuai sistem". */
    private fun syncSystemThemeIfChanged() {
        val night = Store.isSystemDark(this)
        if (night == lastUiNight) return
        lastUiNight = night
        if (store.appTheme == Store.THEME_AUTO) {
            setTheme(themeFor(isDark()))
            applyDark()
            refreshToolbar()
            reloadDashboardIfVisible()
            UpdateBanner.redraw(this)
            if (sheetPopup?.isShowing == true) dismissSheet()
        }
        if (store.webTheme == Store.THEME_AUTO) rebuildTabsForWebPrefs()
    }

    override fun onPause() {
        super.onPause()
        if (!isInPictureInPictureMode) currentTab()?.webView?.onPause()
    }

    override fun onStop() {
        super.onStop()
        sec?.onStop()
        currentTab()?.webView?.onPause()
        saveTabsNow()
    }

    override fun onDestroy() {
        sec?.onDestroy()
        dismissSheet()
        UpdateBanner.dismiss(this)
        findDialog?.dismiss(); findDialog = null
        openDialog?.dismiss(); openDialog = null
        exitFullscreen()
        dismissPanic()
        binding.webContainer.removeAllViews()
        tabs.forEach { try { it.webView.destroy() } catch (_: Exception) {} }
        tabs.clear()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val security = sec
        if (security != null && security.isLocked) {
            moveTaskToBack(true)
            return
        }
        if (UpdateBanner.isShowing()) {
            UpdateBanner.dismiss(this)
            return
        }
        if (sheetPopup?.isShowing == true) {
            dismissSheet()
            return
        }
        if (panicOverlay != null) {
            onPanicOverlayTap()
            return
        }
        if (customView != null) {
            exitFullscreen()
            return
        }
        if (findDialog?.isShowing == true) {
            closeFind()
            return
        }
        if (binding.suggestBox.visibility == View.VISIBLE) {
            hideSuggest()
            return
        }
        val wv = currentTab()?.webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            finish()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.topBar.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        binding.bottomBar.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        binding.suggestBox.visibility = View.GONE
        if (isInPictureInPictureMode) sec?.onStop() else refreshToolbar()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val tab = currentTab()
        if (tab != null && tab.hasVideo &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            try {
                enterPictureInPictureMode(PipKit.params(true))
            } catch (_: Exception) {
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_FILE) {
            var uris: Array<Uri>? = null
            if (resultCode == RESULT_OK && data != null) {
                val clip = data.clipData
                uris = if (clip != null) {
                    Array(clip.itemCount) { clip.getItemAt(it).uri }
                } else {
                    WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                }
            }
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        fun granted(perm: String): Boolean {
            val idx = permissions.indexOf(perm)
            return idx >= 0 && grantResults.getOrElse(idx) { PackageManager.PERMISSION_DENIED } ==
                PackageManager.PERMISSION_GRANTED
        }
        when (requestCode) {
            RC_STORAGE -> {
                val dl = pendingDownload
                pendingDownload = null
                if (granted(Manifest.permission.WRITE_EXTERNAL_STORAGE) && dl != null) {
                    enqueueDownload(dl)
                } else if (dl != null) {
                    toast("Izin penyimpanan ditolak")
                }
            }
            RC_SITE_PERM -> {
                val req = pendingSiteRequest
                pendingSiteRequest = null
                if (req != null) finishSiteRequest(req)
            }
            RC_LOCATION -> {
                pendingGeo?.let { (origin, callback) ->
                    callback.invoke(origin, hasLocationPerm(), false)
                }
                pendingGeo = null
            }
        }
    }

    // ------------------------------------------------------------------ tema (Chrome Android)

    private fun applyDark() {
        val c = c()
        binding.root.setBackgroundColor(c.toolbar)
        binding.mainCol.setBackgroundColor(c.toolbar)
        binding.topBar.setBackgroundColor(c.toolbar)
        binding.bottomBar.background = bottomBarBg(c)
        binding.bottomDivider.setBackgroundColor(c.line)
        binding.addressPill.background = roundBg(c.omnibox, dp(24).toFloat()).apply {
            setStroke(dp(1), c.line)
        }
        binding.suggestBox.background = suggestBg(c)
        binding.progressBar.progressTintList = ColorStateList.valueOf(c.accent)
        binding.progressBar.progressBackgroundTintList =
            ColorStateList.valueOf(Color.TRANSPARENT)
        binding.etUrl.setTextColor(c.fg)
        binding.etUrl.setHintTextColor(c.hint)
        binding.privBadge.background = roundBg(blend(c.omnibox, c.danger, 0.22f), dp(11).toFloat())
        binding.privBadge.setTextColor(c.danger)
        binding.privBadge.visibility = if (privMode()) View.VISIBLE else View.GONE
        binding.btnTabs.background = roundBg(blend(c.omnibox, c.accent, 0.18f), dp(12).toFloat()).apply {
            setStroke(dp(2), c.accent)
        }
        binding.btnTabs.setTextColor(c.accent)

        tintIcon(binding.imgSite, c.icon)
        tintIcon(binding.btnClear, c.icon)
        tintIcon(binding.btnCopy, c.icon)
        tintIcon(binding.btnReload, c.icon)
        tintIcon(binding.btnBookmark, c.icon)
        tintIcon(binding.btnBack, c.icon)
        tintIcon(binding.btnFwd, c.icon)
        tintIcon(binding.btnHome, c.icon)
        tintIcon(binding.btnMenu, c.icon)
        tintIcon(binding.btnPanic, c.danger)
        if (::pull.isInitialized) pull.applyTheme(c)

        applySystemBars()
        updatePanicButton()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars() {
        val c = c()
        try {
            var light = 0
            if (!isDark()) {
                light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 26) light = light or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            window.statusBarColor = c.toolbar
            // Android 7 tidak bisa menggelapkan ikon navigasi, jadi biarkan bilahnya hitam.
            window.navigationBarColor =
                if (Build.VERSION.SDK_INT >= 26 || isDark()) c.toolbar else Color.BLACK
            window.decorView.systemUiVisibility = light
        } catch (_: Exception) {
        }
    }

    private fun roundBg(fill: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fill)
    }

    private fun blend(a: Int, b: Int, ratio: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1f - ratio) +
            ((b shr shift) and 0xFF) * ratio).toInt()
        return Color.rgb(ch(16), ch(8), ch(0))
    }

    private fun bottomBarBg(c: Palette): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(c.toolbar)
    }

    private fun suggestBg(c: Palette): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat())
        setColor(c.sheet)
        setStroke(dp(1), c.line)
    }

    private fun sheetBg(color: Int): GradientDrawable {
        val r = dp(20).toFloat()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(color)
        }
    }

    private fun tintIcon(iv: ImageView, color: Int) {
        if (Build.VERSION.SDK_INT >= 26) {
            iv.imageTintList = ColorStateList.valueOf(color)
        } else {
            @Suppress("DEPRECATION") iv.setColorFilter(color)
        }
    }

    // ------------------------------------------------------------------ sheet

    private fun sheetColors(): Palette = c()

    internal fun showSheetView(root: View, height: Int) = showCustomSheet(root, height)
    internal fun dismissSheetView() = dismissSheet()
    internal fun sheetPalette(): Palette = c()
    internal fun updateBannerHost(): FrameLayout = binding.updateBannerHost

    private fun rippleRow(color: Int): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(color), null, null)

    private fun dismissSheet() {
        val popup = sheetPopup
        sheetPopup = null
        try {
            popup?.dismiss()
        } catch (_: Exception) {
        }
        hideDim(immediate = true)
    }

    private fun showDim() {
        hideDim(immediate = true)
        val dim = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            isClickable = true
            setOnClickListener { dismissSheet() }
        }
        sheetDim = dim
        (window.decorView as ViewGroup).addView(
            dim,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        dim.animate().alpha(0.4f).setDuration(200).start()
    }

    private fun hideDim(immediate: Boolean = false) {
        val dim = sheetDim ?: return
        sheetDim = null
        try {
            dim.animate().cancel()
            if (immediate) {
                (window.decorView as? ViewGroup)?.removeView(dim)
            } else {
                dim.animate().alpha(0f).setDuration(160)
                    .withEndAction { (window.decorView as? ViewGroup)?.removeView(dim) }
                    .start()
            }
        } catch (_: Exception) {
            (window.decorView as? ViewGroup)?.removeView(dim)
        }
    }

    private fun showSheet(title: String, rows: List<SheetRow>, bodyText: String? = null) {
        dismissSheet()
        val c = sheetColors()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg(c.sheet)
            setPadding(0, dp(8), 0, dp(10))
        }
        // Pegangan sheet ala Material
        root.addView(View(this).apply {
            background = roundBg(c.line, dp(2).toFloat())
            val lp = LinearLayout.LayoutParams(dp(32), dp(4))
            lp.gravity = Gravity.CENTER_HORIZONTAL
            lp.bottomMargin = dp(8)
            layoutParams = lp
        })
        if (title.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = title
                textSize = 18f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(c.fg)
                setPadding(dp(20), dp(6), dp(20), dp(10))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (!bodyText.isNullOrBlank()) {
            list.addView(TextView(this).apply {
                text = bodyText
                textSize = 14f
                setTextColor(c.muted)
                setPadding(dp(20), dp(4), dp(20), dp(12))
            })
        }
        for (row in rows) {
            if (row.divider) {
                val div = View(this).apply { setBackgroundColor(c.line) }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                lp.setMargins(dp(20), dp(6), dp(20), dp(6))
                list.addView(div, lp)
                continue
            }
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rippleRow(c.line)
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(12), dp(12), dp(12))
            }
            textCol.addView(TextView(this).apply {
                text = row.label
                textSize = 15f
                setTextColor(c.fg)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (row.sub.isNotBlank()) {
                textCol.addView(TextView(this).apply {
                    text = row.sub
                    textSize = 12f
                    setTextColor(c.muted)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
            }
            line.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (row.selected) {
                line.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_check)
                    val lp = LinearLayout.LayoutParams(dp(18), dp(18))
                    lp.rightMargin = dp(12)
                    layoutParams = lp
                    tintIcon(this, c.accent)
                })
            }
            val del = row.delete
            if (del != null) {
                line.addView(TextView(this).apply {
                    text = "×"
                    textSize = 22f
                    setTextColor(c.muted)
                    setPadding(dp(10), dp(8), dp(16), dp(8))
                    background = rippleRow(c.line)
                    setOnClickListener {
                        dismissSheet()
                        del()
                    }
                })
            }
            line.setOnClickListener {
                dismissSheet()
                row.action()
            }
            list.addView(line)
        }
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll)
        showCustomSheet(root, if (rows.size > 12) (resources.displayMetrics.heightPixels * 0.85).toInt()
        else ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun showCustomSheet(root: View, height: Int) {
        dismissSheet()
        val popup = PopupWindow(root, ViewGroup.LayoutParams.MATCH_PARENT, height, true)
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        popup.isFocusable = true
        try {
            popup.elevation = dp(8).toFloat()
        } catch (_: Exception) {
        }
        popup.animationStyle = R.style.SyBrowSheetAnim
        popup.setOnDismissListener {
            if (sheetPopup === popup) {
                sheetPopup = null
                hideDim(immediate = true)
            }
        }
        sheetPopup = popup
        // Tunda satu frame supaya event sentuhan penutup sheet lama tidak
        // langsung dianggap outside-touch pada sheet yang baru muncul.
        // Pakai view yang sudah terpasang: post() pada view lepas menunggu sampai dipasang.
        binding.root.post {
            if (sheetPopup === popup && !isFinishing) {
                showDim()
                try {
                    popup.showAtLocation(binding.root, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, 0)
                } catch (_: Exception) {
                    dismissSheet()
                }
            }
        }
    }

    private fun applyWebPrefs(wv: WebView) {
        wv.settings.textZoom = store.textZoom
        // Algorithmic darkening (membalik warna halaman) hanya ada di API 33+.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                wv.settings.isAlgorithmicDarkeningAllowed = isWebDark()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * WebView membaca prefers-color-scheme dari tema konteksnya, bukan dari warna
     * toolbar. Tema situs mengikuti pilihan pengguna atau sistem.
     */
    private fun webContext(): Context = ContextThemeWrapper(this, themeFor(isWebDark()))

    /** UA Chrome Android tanpa penanda WebView agar situs modern tidak memblokir JS/login. */
    private fun mobileUa(): String {
        val raw = try { WebSettings.getDefaultUserAgent(this) } catch (_: Exception) { "" }
        return raw.replace("; wv", "")
            .replace("Version/4.0 ", "")
            .ifBlank { DESKTOP_UA }
    }

    private fun applyWebPrefsAll() = tabs.forEach { applyWebPrefs(it.webView) }

    /** WebView baru diperlukan agar perubahan algorithmic darkening langsung berlaku. */
    private fun rebuildTabsForWebPrefs() {
        val snapshot = tabs.map { Triple(it.url, it.isPrivate, it.desktop) }
        val active = activeTabIndex
        binding.webContainer.removeAllViews()
        tabs.forEach { try { it.webView.destroy() } catch (_: Exception) {} }
        tabs.clear()
        activeTabIndex = -1
        snapshot.forEach { (url, private, desktop) ->
            val tab = newTab(url, isPrivate = private, select = false) ?: return@forEach
            tab.desktop = desktop
            if (desktop) tab.webView.settings.userAgentString = DESKTOP_UA
        }
        if (tabs.isNotEmpty()) switchToTab(active.coerceIn(0, tabs.lastIndex))
    }

    // ------------------------------------------------------------------ omnibox & bilah bawah

    private fun setupToolbar() {
        binding.etUrl.setOnEditorActionListener { v, actionId, event ->
            val enterKey = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enterKey) {
                val chosen = suggestItems.getOrNull(suggestSelected)
                val target = chosen?.url ?: (v as EditText).text.toString()
                hideKeyboard()
                hideSuggest()
                loadInput(target)
                true
            } else false
        }
        binding.etUrl.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP -> {
                    if (suggestItems.isEmpty() || binding.suggestBox.visibility != View.VISIBLE) {
                        return@setOnKeyListener false
                    }
                    val step = if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                    suggestSelected = when {
                        suggestSelected < 0 -> if (step > 0) 0 else suggestItems.lastIndex
                        step < 0 && suggestSelected == 0 -> -1
                        else -> (suggestSelected + step).coerceIn(0, suggestItems.lastIndex)
                    }
                    highlightSuggest()
                    true
                }
                KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (inlineCompletion.isNotEmpty() && binding.etUrl.selectionStart == inlineStart) {
                        settingText = true
                        binding.etUrl.setText(binding.etUrl.text.toString())
                        binding.etUrl.setSelection(binding.etUrl.text!!.length)
                        settingText = false
                        inlineCompletion = ""
                        true
                    } else false
                }
                else -> false
            }
        }
        binding.etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateOmniboxButtons()
                if (settingText) return
                if (privMode()) {
                    hideSuggest()
                    return
                }
                val ghostStart = s?.getSpanStart(ghostSpan) ?: -1
                val ghostEnd = s?.getSpanEnd(ghostSpan) ?: -1
                val typed = if (s != null && ghostStart >= 0 && ghostEnd > ghostStart) {
                    s.substring(0, ghostStart)
                } else s?.toString().orEmpty()
                val q = typed.trim()
                suggestRunnable?.let { suggestHandler.removeCallbacks(it) }
                if (q.isEmpty()) {
                    hideSuggest()
                    return
                }
                suggestSelected = -1
                inlineStart = typed.length
                inlineCompletion = ""
                val candidate = bestInlineCompletion(q)
                if (candidate.isNotEmpty() && binding.etUrl.selectionStart >= typed.length) {
                    inlineCompletion = candidate
                    val sp = SpannableString(typed + candidate).apply {
                        setSpan(ghostSpan, typed.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(
                            ForegroundColorSpan(c().hint),
                            typed.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                    settingText = true
                    binding.etUrl.setText(sp)
                    binding.etUrl.setSelection(typed.length)
                    settingText = false
                }
                showSuggest(buildLocalSuggestions(q))
                val token = ++suggestToken
                val r = Runnable { fetchSuggestions(q, token) }
                suggestRunnable = r
                suggestHandler.postDelayed(r, 250)
            }
        })
        binding.etUrl.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                // Saat diedit tampilkan URL lengkap dengan satu warna teks.
                val url = currentTab()?.url.orEmpty()
                settingText = true
                binding.etUrl.setText(if (url.contains(DASHBOARD_HOST)) "" else url)
                binding.etUrl.selectAll()
                settingText = false
                inlineCompletion = ""
                suggestSelected = -1
                showSuggest(buildLocalSuggestions(binding.etUrl.text.toString().trim()))
            } else {
                hideSuggest()
            }
            updateOmniboxButtons()
            refreshToolbar()
        }
        binding.imgSite.setOnClickListener { showSiteInfo() }
        binding.btnClear.setOnClickListener {
            settingText = true
            binding.etUrl.setText("")
            settingText = false
            hideSuggest()
            updateOmniboxButtons()
        }
        binding.btnReload.setOnClickListener { reloadOrStop() }
        binding.btnCopy.setOnClickListener { copyUrl() }
        binding.btnBookmark.setOnClickListener { toggleBookmark() }
        binding.btnPanic.setOnClickListener { panic() }
        binding.btnBack.setOnClickListener {
            val wv = currentTab()?.webView
            if (wv != null && wv.canGoBack()) wv.goBack()
        }
        binding.btnFwd.setOnClickListener {
            val wv = currentTab()?.webView
            if (wv != null && wv.canGoForward()) wv.goForward()
        }
        binding.btnHome.setOnClickListener { currentTab()?.webView?.loadUrl(HOME_URL) }
        binding.btnTabs.setOnClickListener { showTabsDialog() }
        binding.btnMenu.setOnClickListener { showOverflowMenu() }
        updatePanicButton()
    }

    private fun updateOmniboxButtons() {
        val focused = binding.etUrl.hasFocus()
        val hasText = !binding.etUrl.text.isNullOrEmpty()
        binding.btnClear.visibility = if (focused && hasText) View.VISIBLE else View.GONE
        binding.btnReload.visibility = if (focused) View.GONE else View.VISIBLE
        updateBookmarkButton()
        updateCopyButton()
    }

    private fun updateCopyButton() {
        val tab = currentTab()
        binding.btnCopy.visibility = if (!binding.etUrl.hasFocus() && tab != null &&
            tab.url.startsWith("http") && !tab.url.contains(DASHBOARD_HOST)
        ) View.VISIBLE else View.GONE
    }

    private fun copyUrl() {
        val url = currentTab()?.url.orEmpty()
        if (url.isBlank()) return
        copyText("Tautan", url)
    }

    private fun updateBookmarkButton() {
        val tab = currentTab()
        val show = !binding.etUrl.hasFocus() && tab != null && !privMode() && !tab.isPrivate &&
            tab.url.startsWith("http") && !tab.url.contains(DASHBOARD_HOST)
        binding.btnBookmark.visibility = if (show) View.VISIBLE else View.GONE
        val c = c()
        val marked = tab != null && store.isBookmarked(tab.url)
        binding.btnBookmark.setImageResource(if (marked) R.drawable.ic_star_filled else R.drawable.ic_star)
        tintIcon(binding.btnBookmark, if (marked) c.accent else c.icon)
    }

    private fun updatePanicButton() {
        binding.btnPanic.visibility =
            if (!privMode() && store.panicButton) View.VISIBLE else View.GONE
    }

    private fun formatUrl(url: String): CharSequence {
        if (url == HOME_URL || url.contains(DASHBOARD_HOST)) return ""
        val host = try {
            Uri.parse(url).host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
        val uri = try { Uri.parse(url) } catch (_: Exception) { null }
        val rest = buildString {
            uri?.encodedPath?.let { append(it) }
            uri?.encodedQuery?.let { append("?").append(it) }
        }
        val full = host + rest
        val c = c()
        return SpannableString(full).apply {
            setSpan(ForegroundColorSpan(c.muted), 0, full.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(c.fg), 0, host.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun refreshToolbar() {
        val tab = currentTab() ?: return
        if (!binding.etUrl.hasFocus()) {
            settingText = true
            binding.etUrl.setText(formatUrl(tab.url))
            binding.etUrl.setSelection(0) // nama domain selalu terlihat
            settingText = false
        }
        tintIcon(binding.imgSite, c().icon)
        binding.imgSite.setImageResource(when {
            tab.url.contains(DASHBOARD_HOST) || !tab.url.startsWith("http") -> R.drawable.ic_search
            tab.url.startsWith("https://", true) -> R.drawable.ic_lock
            else -> R.drawable.ic_globe
        })
        binding.progressBar.progress = tab.progress
        if (tab.loading) {
            binding.progressBar.animate().cancel()
            binding.progressBar.alpha = 1f
            binding.progressBar.visibility = View.VISIBLE
        } else if (binding.progressBar.visibility == View.VISIBLE) {
            binding.progressBar.animate().cancel()
            binding.progressBar.animate().alpha(0f).setDuration(160)
                .withEndAction { binding.progressBar.visibility = View.GONE }.start()
        }
        binding.privBadge.visibility = if (privMode()) View.VISIBLE else View.GONE
        binding.btnTabs.text = tabs.size.toString()
        if (lastTabCount != -1 && lastTabCount != tabs.size) {
            binding.btnTabs.animate().cancel()
            binding.btnTabs.scaleX = 1.28f
            binding.btnTabs.scaleY = 1.28f
            binding.btnTabs.animate().scaleX(1f).scaleY(1f)
                .setDuration(240).interpolator = DecelerateInterpolator()
        }
        lastTabCount = tabs.size
        val wv = tab.webView
        val canBack = wv.canGoBack()
        val canFwd = wv.canGoForward()
        binding.btnBack.isEnabled = canBack
        binding.btnFwd.isEnabled = canFwd
        binding.btnBack.alpha = if (canBack) 1f else 0.35f
        binding.btnFwd.alpha = if (canFwd) 1f else 0.35f
        binding.btnReload.setImageResource(if (tab.loading) R.drawable.ic_close else R.drawable.ic_refresh)
        binding.btnReload.contentDescription = if (tab.loading) "Berhenti" else "Muat ulang"
        updateOmniboxButtons()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etUrl.windowToken, 0)
        binding.etUrl.clearFocus()
    }

    private fun showSiteInfo() {
        val tab = currentTab() ?: return
        val url = tab.url
        val host = try { Uri.parse(url).host ?: url } catch (_: Exception) { url }
        val cleanHost = host.lowercase().removePrefix("www.")
        val canToggle = url.startsWith("http") && !url.contains(DASHBOARD_HOST) && cleanHost.isNotBlank()
        val rows = mutableListOf(
            SheetRow("Salin tautan") { copyText("Tautan", url) },
            SheetRow("Bagikan") { shareText(tab.title, url) },
            SheetRow("Muat ulang") { reloadOrStop() }
        )
        if (canToggle) {
            val off = store.isAdBlockDisabled(cleanHost)
            rows.add(SheetRow(
                "Blokir iklan di situs ini",
                sub = when {
                    !store.adblock -> "Pemblokiran global nonaktif"
                    off -> "Nonaktif untuk $cleanHost"
                    else -> "Aktif"
                },
                selected = store.adblock && !off
            ) {
                store.setAdBlockDisabled(cleanHost, !off)
                toast(if (off) "Blokir iklan aktif untuk $cleanHost"
                else "Blokir iklan dinonaktifkan untuk $cleanHost")
                currentTab()?.webView?.reload()
            })
        }
        showSheet(
            "Info situs",
            rows,
            bodyText = if (url.contains(DASHBOARD_HOST)) "Beranda SyBrow" else "$host\n\n$url"
        )
    }

    // ------------------------------------------------------------------ tab

    @SuppressLint("SetJavaScriptEnabled")
    private fun newTab(url: String, isPrivate: Boolean, select: Boolean = true): BrowserTab? {
        val private = isPrivate || privMode()
        if (private && !privMode()) {
            launchPrivate(url)
            return null
        }
        val wv = try {
            WebView(webContext())
        } catch (t: Throwable) {
            if (!webViewFailWarned) {
                webViewFailWarned = true
                val reason = generateSequence(t as Throwable?) { it.cause }
                    .mapNotNull { it.message }.firstOrNull() ?: t.toString()
                binding.root.post {
                    if (!isFinishing && !isDestroyed) {
                        showDialog(
                            AlertDialog.Builder(this)
                                .setTitle("WebView tidak dapat dimuat")
                                .setMessage(
                                    "Mesin WebView perangkat gagal dimuat:\n\n$reason\n\n" +
                                        "Periksa WebView Implementation di Opsi Pengembang, " +
                                        "atau pasang ulang Android System WebView."
                                )
                                .setPositiveButton("Tutup", null)
                        )
                    }
                }
            }
            return null
        }
        val tab = BrowserTab(webView = wv, isPrivate = private, url = url)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            setGeolocationEnabled(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = if (private) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            userAgentString = mobileUa()
        }
        applyWebPrefs(wv)
        // Login/captcha modern memakai cookie pihak ketiga di iframe; data privat
        // tetap terisolasi di proses ":priv" dan dihapus saat jendela ditutup.
        try {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        } catch (_: Exception) {
        }
        pull.attach(wv)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (uri.host == DASHBOARD_HOST) return dashboardResponse(uri)
                val host = uri.host?.lowercase().orEmpty()
                val siteOff = host.isNotBlank() && store.isAdBlockDisabled(host)
                if (store.adblock && !request.isForMainFrame && !siteOff &&
                    !AdBlock.isProtected(uri.toString()) && AdBlock.isAd(uri.toString())
                ) {
                    val isScript = uri.path?.endsWith(".js", true) == true ||
                        request.requestHeaders?.get("Accept")?.contains("javascript", true) == true
                    return AdBlock.emptyResponse(isScript)
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                return when (uri.scheme?.lowercase()) {
                    "http", "https", "about", "data", "blob" -> false
                    "file", "content", "javascript" -> true
                    else -> {
                        val target = uri.toString()
                        if (!request.hasGesture()) {
                            toast("Pengalihan otomatis diblokir: ${Guard.site(target)}")
                        } else {
                            Guard.askApp(this@MainActivity, target) { openExternal(view, target) }
                        }
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                tab.loading = true
                tab.progress = 0
                tab.hasVideo = false
                if (!pageUrl.isNullOrBlank()) tab.url = pageUrl
                if (tab === currentTab()) refreshToolbar()
            }

            override fun doUpdateVisitedHistory(view: WebView?, pageUrl: String?, isReload: Boolean) {
                if (pageUrl.isNullOrBlank()) return
                tab.url = pageUrl
                if (tab === currentTab()) refreshToolbar()
            }

            override fun onPageFinished(view: WebView?, pageUrl: String?) {
                if (tab === currentTab()) pull.finishRefresh()
                tab.loading = false
                if (!pageUrl.isNullOrBlank()) tab.url = pageUrl
                if (tab === currentTab()) refreshToolbar()
                val isDash = pageUrl?.contains(DASHBOARD_HOST) == true
                if (!tab.isPrivate && !privMode() && !isDash && !pageUrl.isNullOrBlank() &&
                    view?.title != ERROR_TITLE &&
                    (pageUrl.startsWith("http://") || pageUrl.startsWith("https://"))
                ) {
                    store.addHistory(view?.title?.takeIf { it.isNotBlank() } ?: pageUrl, pageUrl)
                }
                if (!isDash && pageUrl?.startsWith("http") == true) {
                    val host = try { Uri.parse(pageUrl).host?.lowercase().orEmpty() } catch (_: Exception) { "" }
                    val allowScripts = store.adblock && !AdBlock.isProtected(pageUrl) &&
                        (host.isEmpty() || !store.isAdBlockDisabled(host))
                    if (allowScripts) {
                        view?.evaluateJavascript(AdBlock.CSS_JS, null)
                        if (pageUrl.contains("youtube.com")) {
                            view?.evaluateJavascript(AdBlock.YT_JS, null)
                        }
                    }
                    view?.evaluateJavascript(
                        "(function(){var v=document.querySelector('video');return v?(v.currentSrc||v.src||'1'):''})()"
                    ) { r ->
                        tab.hasVideo = r != null && r != "\"\"" && r != "null" && r.isNotBlank()
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true && view != null) {
                    val failing = request.url?.toString() ?: ""
                    if (failing.contains(DASHBOARD_HOST)) return
                    if (tab === currentTab()) pull.finishRefresh()
                    val desc = error?.description?.toString() ?: "Tidak terjangkau"
                    view.loadDataWithBaseURL(
                        failing, errorHtml(failing, desc), "text/html", "UTF-8", failing
                    )
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                val index = tabs.indexOf(tab)
                if (index != -1) {
                    toast("Halaman berhenti, tab ditutup")
                    exitFullscreen()
                    closeTab(index)
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                tab.progress = newProgress
                if (tab === currentTab()) binding.progressBar.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) tab.title = title
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                view.setBackgroundColor(Color.BLACK)
                (window.decorView as ViewGroup).addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                setSystemBarsHidden()
            }

            override fun onHideCustomView() = exitFullscreen()

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null || fileChooserParams == null) return false
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                val chooser = fileChooserParams.createIntent()
                if (fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    chooser.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    sec?.externalOpen = true
                    startActivityForResult(chooser, RC_FILE)
                    true
                } catch (_: Exception) {
                    sec?.externalOpen = false
                    fileCallback = null
                    toast("Tidak bisa membuka pemilih file")
                    false
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                if (resultMsg == null) return false
                if (!isUserGesture) {
                    toast("Popup diblokir: ${Guard.site(currentTab()?.url)}")
                    return false
                }
                val popupWv = WebView(webContext())
                popupWv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    javaScriptCanOpenWindowsAutomatically = true
                    userAgentString = mobileUa()
                }
                try { CookieManager.getInstance().setAcceptThirdPartyCookies(popupWv, true) } catch (_: Exception) {}
                var routed = false
                fun route(u: String, v: WebView?) {
                    if (routed) return
                    routed = true
                    try { v?.destroy() } catch (_: Exception) {}
                    if (!privMode()) {
                        Guard.askPopup(
                            this@MainActivity, u,
                            onAllow = { newTab(u, isPrivate = tab.isPrivate, select = true) },
                            onBlock = { toast("Popup diblokir: ${Guard.site(u)}") }
                        )
                    } else {
                        newTab(u, isPrivate = true, select = true)
                    }
                }
                popupWv.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val u = request?.url?.toString() ?: return true
                        route(u, v)
                        return true
                    }

                    override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(v, url, favicon)
                        if (!url.isNullOrBlank()) route(url, v)
                    }
                }
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                transport.webView = popupWv
                resultMsg.sendToTarget()
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                val req = request ?: return
                val wanted = req.resources.filter {
                    it == PermissionRequest.RESOURCE_VIDEO_CAPTURE ||
                        it == PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                        it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }.toTypedArray()
                if (wanted.isEmpty()) {
                    req.deny()
                    return
                }
                if (wanted.all { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }) {
                    req.grant(wanted)
                    return
                }
                showDialog(
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Izin kamera/mikrofon")
                        .setMessage("Situs ${req.origin} meminta akses kamera atau mikrofon.")
                        .setPositiveButton("Izinkan") { _, _ -> grantSiteRequest(req) }
                        .setNegativeButton("Tolak") { _, _ -> req.deny() }
                        .setOnCancelListener { req.deny() }
                )
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                if (callback == null) return
                showDialog(
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Izin lokasi")
                        .setMessage("Situs ${origin ?: ""} meminta akses lokasi.")
                        .setPositiveButton("Izinkan") { _, _ -> grantLocation(origin, callback) }
                        .setNegativeButton("Tolak") { _, _ -> callback.invoke(origin, false, false) }
                        .setOnCancelListener { callback.invoke(origin, false, false) }
                )
            }
        }

        wv.setFindListener { active, count, _ ->
            if (findWeb === wv) updateFindCount(active, count)
        }
        wv.setOnLongClickListener { showLinkMenu(wv.hitTestResult, tab) }
        wv.setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
            startDownload(
                PendingDownload(
                    downloadUrl, userAgent, contentDisposition, mimeType,
                    try { CookieManager.getInstance().getCookie(downloadUrl) } catch (_: Exception) { null }
                )
            )
        }

        tabs.add(tab)
        if (select) switchToTab(tabs.lastIndex)
        wv.loadUrl(url)
        return tab
    }

    private fun hasPerm(perm: String): Boolean =
        checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun grantSiteRequest(req: PermissionRequest) {
        val need = mutableListOf<String>()
        if (req.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
            !hasPerm(Manifest.permission.CAMERA)
        ) need.add(Manifest.permission.CAMERA)
        if (req.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
            !hasPerm(Manifest.permission.RECORD_AUDIO)
        ) need.add(Manifest.permission.RECORD_AUDIO)
        if (need.isEmpty()) {
            finishSiteRequest(req)
        } else {
            pendingSiteRequest?.deny()
            pendingSiteRequest = req
            requestPermissions(need.toTypedArray(), RC_SITE_PERM)
        }
    }

    private fun finishSiteRequest(req: PermissionRequest) {
        val ok = req.resources.filter {
            when (it) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> hasPerm(Manifest.permission.CAMERA)
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> hasPerm(Manifest.permission.RECORD_AUDIO)
                PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> true
                else -> false
            }
        }.toTypedArray()
        if (ok.isNotEmpty()) req.grant(ok) else req.deny()
    }

    private fun hasLocationPerm(): Boolean =
        hasPerm(Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPerm(Manifest.permission.ACCESS_COARSE_LOCATION)

    private fun grantLocation(origin: String?, callback: GeolocationPermissions.Callback) {
        if (hasLocationPerm()) {
            callback.invoke(origin, true, false)
        } else {
            pendingGeo = origin to callback
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                RC_LOCATION
            )
        }
    }

    private fun launchPrivate(url: String?) {
        val intent = Intent(this, PrivateActivity::class.java).apply {
            if (!url.isNullOrBlank()) putExtra(PrivateActivity.EXTRA_URL, url)
        }
        startActivity(intent)
    }

    private fun mountTab(tab: BrowserTab) {
        binding.webContainer.removeAllViews()
        binding.webContainer.addView(
            tab.webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        pull.reattach()
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        val tab = tabs[index]
        val previous = currentTab()
        if (previous !== tab) previous?.webView?.onPause()
        activeTabIndex = index
        mountTab(tab)
        tab.webView.onResume()
        binding.etUrl.clearFocus()
        refreshToolbar()
    }

    private fun currentTab(): BrowserTab? = tabs.getOrNull(activeTabIndex)

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val current = currentTab()
        val removed = tabs.removeAt(index)
        try { binding.webContainer.removeView(removed.webView) } catch (_: Exception) {}
        try { removed.webView.destroy() } catch (_: Exception) {}
        if (tabs.isEmpty()) {
            activeTabIndex = -1
            newTab(HOME_URL, isPrivate = privMode(), select = true)
        } else {
            val next = if (current != null && current !== removed) tabs.indexOf(current)
            else (index - 1).coerceIn(0, tabs.lastIndex)
            activeTabIndex = -1
            switchToTab(next)
        }
        saveTabsNow()
    }

    private fun saveTabsNow() {
        if (privMode() || !this::store.isInitialized) return
        val normal = tabs.filter { !it.isPrivate }
        val active = normal.indexOf(currentTab()).coerceAtLeast(0)
        store.saveTabs(normal.map { it.url }, active)
    }

    private fun webUrlFrom(intent: Intent?): String? {
        val data = intent?.data ?: return null
        val scheme = data.scheme?.lowercase()
        return if (scheme == "http" || scheme == "https") data.toString() else null
    }

    private fun loadInput(raw: String) {
        val clean = raw.trim().removePrefix("[PRIVAT] ").trim()
        if (clean.isEmpty()) return
        currentTab()?.webView?.loadUrl(resolveInput(clean))
    }

    private fun resolveInput(clean: String): String {
        val hasSpace = clean.contains(" ")
        return when {
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
            !hasSpace && (clean == "localhost" || clean.startsWith("localhost:") ||
                clean.startsWith("localhost/")) -> "http://$clean"
            !hasSpace && Patterns.WEB_URL.matcher(clean).matches() -> "https://$clean"
            else -> store.searchUrl(clean)
        }
    }

    // ------------------------------------------------------------------ dashboard

    private fun dashboardResponse(uri: Uri): WebResourceResponse {
        val path = uri.path ?: "/"
        if (path == "/wallpaper.json") {
            return WallpaperKit.jsonResponse(this, uri.getQueryParameter("refresh") == "1")
        }
        if (path.startsWith("/wallpaper/")) {
            val idx = path.removePrefix("/wallpaper/").toIntOrNull() ?: 0
            return WallpaperKit.imageResponse(this, idx)
        }
        val html: String = when (path) {
            "/history" -> {
                // Aksi hapus hanya sah dari tautan halaman riwayat sendiri.
                val a = uri.getQueryParameter("a")
                    ?.takeIf { uri.getQueryParameter("t") == Greeting.actionToken }
                when (a) {
                    "clear" -> {
                        if (!privMode()) store.clearHistory()
                        runOnUiThread { toast("Riwayat dikosongkan") }
                        Greeting.historyPage(isDark(), emptyList(), "")
                    }
                    "del" -> {
                        val u = uri.getQueryParameter("url") ?: ""
                        if (!privMode()) store.removeHistory(u)
                        val q = uri.getQueryParameter("q") ?: ""
                        Greeting.historyPage(isDark(), filterHistory(q), q)
                    }
                    else -> {
                        val q = uri.getQueryParameter("q") ?: ""
                        Greeting.historyPage(isDark(), filterHistory(q), q)
                    }
                }
            }
            "/bookmarks" -> Greeting.bookmarksPage(isDark(), store.bookmarks)
            else -> {
                val q = uri.getQueryParameter("q")
                if (!q.isNullOrBlank() && path == "/") {
                    // Uri.encode tidak meng-escape apostrof, yang memutus string JS/HTML.
                    val target = resolveInput(q.trim())
                        .replace("'", "%27").replace("\"", "%22").replace("<", "%3C")
                    "<!doctype html><meta charset='utf-8'><meta http-equiv='refresh' content='0;url=$target'><script>location.replace('$target')</script>"
                } else {
                    Greeting.page(isDark(), store.bookmarks, store.history, WallpaperKit.snapshot(this))
                }
            }
        }
        return WebResourceResponse(
            "text/html", "UTF-8",
            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
        )
    }

    private fun filterHistory(q: String): List<HistoryItem> {
        if (q.isBlank()) return store.history
        val needle = q.lowercase()
        return store.history.filter {
            it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle)
        }
    }

    private fun errorHtml(url: String, desc: String): String {
        val c = c()
        fun hex(v: Int) = "#%06X".format(v and 0xFFFFFF)
        return """
            <!doctype html><html><head><meta charset='utf-8'>
            <meta name='viewport' content='width=device-width,initial-scale=1'>
            <title>$ERROR_TITLE</title>
            <style>
            :root{color-scheme:${if (isDark()) "dark" else "light"}}
            body{margin:0;font-family:Roboto,Arial,sans-serif;background:${hex(c.toolbar)};
              color:${hex(c.fg)};padding:32px 24px;display:flex;flex-direction:column;
              align-items:center;justify-content:center;min-height:80vh;text-align:center}
            h1{font-size:20px;font-weight:500;margin:0 0 10px}
            p{color:${hex(c.muted)};font-size:14px;line-height:1.5;word-break:break-all;margin:4px 0}
            a{display:inline-block;margin-top:20px;background:${hex(c.accent)};
              color:${hex(c.onAccent)};
              padding:11px 24px;border-radius:22px;text-decoration:none;font-weight:600}
            </style></head><body>
            <h1>Halaman tidak dapat dijangkau</h1>
            <p>${Greeting.esc(url)}</p><p>${Greeting.esc(desc)}</p>
            <a href='${Greeting.esc(url)}'>Muat ulang</a>
            </body></html>
        """.trimIndent()
    }

    // ------------------------------------------------------------------ unduhan

    private fun startDownload(download: PendingDownload) {
        if (!URLUtil.isNetworkUrl(download.url)) {
            toast("Jenis unduhan ini (blob/data) belum didukung")
            return
        }
        val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingDownload = download
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), RC_STORAGE)
        } else {
            enqueueDownload(download)
        }
    }

    private fun enqueueDownload(download: PendingDownload) {
        try {
            val fileName = URLUtil.guessFileName(
                download.url, download.contentDisposition, download.mimeType
            )
            val request = DownloadManager.Request(Uri.parse(download.url)).apply {
                setMimeType(download.mimeType)
                addRequestHeader("User-Agent", download.userAgent)
                download.cookie?.let { addRequestHeader("Cookie", it) }
                setTitle(fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            toast("Mengunduh file...")
        } catch (e: Exception) {
            toast("Gagal unduh: ${e.message}")
        }
    }

    private fun showDownloads() {
        val rows = mutableListOf<SheetRow>()
        val ids = mutableListOf<Long>()
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.query(DownloadManager.Query())?.use { cur ->
                val idCol = cur.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleCol = cur.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val statusCol = cur.getColumnIndex(DownloadManager.COLUMN_STATUS)
                while (cur.moveToNext()) {
                    val id = if (idCol >= 0) cur.getLong(idCol) else -1L
                    if (id < 0) continue
                    val title = if (titleCol >= 0) cur.getString(titleCol) ?: "Unduhan" else "Unduhan"
                    val status = if (statusCol >= 0) cur.getInt(statusCol) else -1
                    val st = when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> "Selesai"
                        DownloadManager.STATUS_FAILED -> "Gagal"
                        DownloadManager.STATUS_RUNNING -> "Berlangsung"
                        DownloadManager.STATUS_PENDING -> "Menunggu"
                        DownloadManager.STATUS_PAUSED -> "Jeda"
                        else -> ""
                    }
                    ids.add(id)
                    rows.add(SheetRow(title, if (st.isBlank()) "" else st) { openDownloaded(id) })
                }
            }
        } catch (_: Exception) {
        }
        if (rows.isEmpty()) {
            toast("Belum ada unduhan")
            return
        }
        showSheet("Unduhan", rows)
    }

    private fun openDownloaded(id: Long) {
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = dm.getUriForDownloadedFile(id) ?: return
            val mime = dm.getMimeTypeForDownloadedFile(id) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {
            toast("Tidak ada aplikasi untuk membuka file ini")
        }
    }

    // ------------------------------------------------------------------ menu

    private fun showOverflowMenu() {
        val tab = currentTab()
        val isWeb = tab != null && tab.url.startsWith("http") && !tab.url.contains(DASHBOARD_HOST)
        val siteIcon = when {
            !isWeb -> R.drawable.ic_search
            tab!!.url.startsWith("https://", true) -> R.drawable.ic_lock
            else -> R.drawable.ic_globe
        }
        val siteLabel = if (!isWeb) "Beranda SyBrow"
        else try {
            Uri.parse(tab!!.url).host?.removePrefix("www.") ?: tab.title
        } catch (_: Exception) {
            tab!!.title
        }
        MenuSheet.show(
            host = this,
            siteLabel = siteLabel,
            siteIconRes = siteIcon,
            privateMode = privMode(),
            isBookmarked = { tab?.let { store.isBookmarked(it.url) } ?: false },
            isDesktop = { tab?.desktop == true },
            actions = MenuSheet.Actions(
                onNewTab = { newTab(HOME_URL, isPrivate = privMode(), select = true) },
                onPrivate = { launchPrivate(null) },
                onBookmark = { toggleBookmark() },
                onShare = { currentTab()?.let { shareText(it.title, it.url) } },
                onFind = { showFind() },
                onHistory = { currentTab()?.webView?.loadUrl("https://dashboard.local/history") },
                onDownloads = { showDownloads() },
                onDesktop = { toggleDesktop() },
                onSettings = { showSettings() },
                onAbout = { showAbout() }
            )
        )
    }

    private fun reloadOrStop() {
        val tab = currentTab() ?: return
        if (tab.loading) tab.webView.stopLoading() else tab.webView.reload()
    }

    // ------------------------------------------------------------------ dialog umum

    private fun showDialog(builder: AlertDialog.Builder): AlertDialog {
        dismissSheet()
        openDialog?.dismiss()
        val d = builder.show()
        openDialog = d
        return d
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun copyText(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        toast("$label disalin")
    }

    private fun shareText(title: String, text: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(intent, "Bagikan tautan"))
        } catch (_: Exception) {
            toast("Tidak bisa membagikan")
        }
    }

    private fun openExternal(view: WebView?, target: String) {
        var fallback: String? = null
        try {
            val external = if (target.startsWith("intent:")) {
                Intent.parseUri(target, Intent.URI_INTENT_SCHEME).also {
                    fallback = it.getStringExtra("browser_fallback_url")
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(target))
            }
            external.addCategory(Intent.CATEGORY_BROWSABLE)
            external.component = null
            external.selector = null
            external.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(external)
        } catch (_: Exception) {
            val url = fallback
            if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                view?.loadUrl(url)
            } else {
                toast("Tidak ada aplikasi untuk membuka tautan ini")
            }
        }
    }

    // ------------------------------------------------------------------ tab sheet

    private class MaxScrollView(context: Context, private val maxHeightPx: Int) : ScrollView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST))
        }
    }

    private fun sheetHandle(c: Palette): View = View(this).apply {
        background = roundBg(c.line, dp(2).toFloat())
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(8)
        }
    }

    private fun chipButton(label: String, primary: Boolean, c: Palette, click: () -> Unit): TextView {
        val radius = dp(22).toFloat()
        val fill = if (primary) roundBg(c.accent, radius)
        else roundBg(blend(c.sheet, c.line, 0.6f), radius)
        val fg = if (primary) c.onAccent else c.fg
        return TextView(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(fg)
            gravity = Gravity.CENTER
            maxLines = 1
            background = RippleDrawable(
                ColorStateList.valueOf(blend(fg, Color.TRANSPARENT, 0.82f)),
                fill,
                roundBg(Color.WHITE, radius)
            )
            setPadding(dp(10), dp(11), dp(10), dp(11))
            setOnClickListener { dismissSheet(); click() }
        }
    }

    /** Kartu tab dengan gradien warna situs, penanda aktif/privat, dan tombol tutup. */
    private fun tabCard(tab: BrowserTab, idx: Int, c: Palette): View {
        val active = idx == activeTabIndex
        val isHome = tab.url.contains(DASHBOARD_HOST)
        val host = if (isHome) "dashboard.local" else {
            (try { Uri.parse(tab.url).host ?: tab.url } catch (_: Exception) { tab.url })
                .removePrefix("www.")
        }
        val label = if (isHome) "Beranda" else tab.title.ifBlank { host }
        val initial = if (isHome) "S" else Greeting.letter(host)
        val headColor = if (isHome) Color.parseColor("#1A73E8")
        else Color.parseColor(Greeting.colorName(host))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(
                if (active) blend(c.sheet, c.accent, 0.10f) else c.omnibox,
                dp(16).toFloat()
            ).apply {
                setStroke(if (active) dp(2) else dp(1), if (active) c.accent else c.line)
            }
            elevation = dp(if (active) 6 else 2).toFloat()
            isClickable = true
            setOnClickListener { dismissSheet(); switchToTab(idx) }
        }
        val radius = dp(14).toFloat()
        val head = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(headColor, blend(headColor, Color.BLACK, 0.32f))
            ).apply { cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f) }
        }
        head.addView(TextView(this).apply {
            text = initial
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundBg(0x33FFFFFF, dp(20).toFloat())
        }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(12), dp(12), 0, 0)
        })
        val badge = when {
            active && tab.isPrivate -> "AKTIF · PRIVAT"
            active -> "AKTIF"
            tab.isPrivate -> "PRIVAT"
            else -> ""
        }
        if (badge.isNotEmpty()) {
            head.addView(TextView(this).apply {
                text = badge
                textSize = 9f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = roundBg(0x40000000, dp(8).toFloat())
                setPadding(dp(7), dp(3), dp(7), dp(3))
            }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(10), 0, 0, dp(9))
            })
        }
        head.addView(TextView(this).apply {
            text = "×"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = roundBg(0x40000000, dp(14).toFloat())
            setOnClickListener { dismissSheet(); closeTab(idx) }
        }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(10), dp(10), 0)
        })
        card.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, dp(72)))

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        info.addView(TextView(this).apply {
            text = label
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(c.fg)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        info.addView(TextView(this).apply {
            text = if (tab.isPrivate) "[Privat] $host" else host
            textSize = 11f
            setTextColor(c.muted)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        })
        card.addView(info, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (tab.loading) {
            card.addView(View(this).apply {
                background = roundBg(c.accent, dp(2).toFloat())
            }, LinearLayout.LayoutParams(MATCH_PARENT, dp(3)))
        }
        return card
    }

    private fun showTabsDialog() {
        dismissSheet()
        val c = sheetColors()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg(c.sheet)
            setPadding(0, dp(8), 0, dp(10))
        }
        root.addView(sheetHandle(c))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(2), dp(18), dp(12))
        }
        header.addView(TextView(this).apply {
            text = "Tab"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(c.fg)
        })
        header.addView(TextView(this).apply {
            text = tabs.size.toString()
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(c.accent)
            background = roundBg(blend(c.sheet, c.accent, 0.16f), dp(10).toFloat())
            setPadding(dp(9), dp(2), dp(9), dp(2))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(TextView(this).apply {
            text = if (privMode()) "Mode privat" else "Ketuk untuk berpindah"
            textSize = 11.5f
            setTextColor(c.muted)
        })
        root.addView(header)

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), dp(4))
        }
        val cards = mutableListOf<View>()
        tabs.forEachIndexed { idx, tab ->
            if (idx % 2 == 0) {
                grid.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL },
                    LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            val row = grid.getChildAt(grid.childCount - 1) as LinearLayout
            row.addView(tabCard(tab, idx, c),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    if (idx % 2 == 0) rightMargin = dp(5) else leftMargin = dp(5)
                }
            )
            cards.add((row.getChildAt(row.childCount - 1)))
        }
        root.addView(
            MaxScrollView(this, (resources.displayMetrics.heightPixels * 0.58).toInt()).apply {
                addView(grid)
                isVerticalScrollBarEnabled = false
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        )

        val div = View(this).apply { setBackgroundColor(c.line) }
        root.addView(div, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
            setMargins(dp(18), dp(6), dp(18), dp(10))
        })
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), 0, dp(14), dp(2))
        }
        actions.addView(chipButton("+ Tab baru", true, c) {
            newTab(HOME_URL, isPrivate = privMode(), select = true)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f).apply { rightMargin = dp(6) })
        if (!privMode()) {
            actions.addView(chipButton("+ Privat", false, c) { launchPrivate(null) },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        }
        if (tabs.size > 1) {
            actions.addView(chipButton("Tutup lain", false, c) {
                val keep = currentTab()
                tabs.toList().forEach { t ->
                    if (t !== keep) {
                        try { t.webView.destroy() } catch (_: Exception) {}
                    }
                }
                tabs.clear()
                val keepTab = keep ?: return@chipButton
                tabs.add(keepTab)
                activeTabIndex = 0
                binding.webContainer.removeAllViews()
                mountTab(keepTab)
                refreshToolbar()
                saveTabsNow()
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                if (!privMode()) rightMargin = dp(6)
            })
        }
        root.addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        cards.forEach { card ->
            card.alpha = 0f
            card.translationY = dp(14).toFloat()
            card.scaleX = 0.94f
            card.scaleY = 0.94f
        }
        showCustomSheet(root, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.post {
            cards.forEachIndexed { i, card ->
                card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(i * 35L).setDuration(230)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }
    }

    // ------------------------------------------------------------------ bookmark

    private fun toggleBookmark() {
        val tab = currentTab() ?: return
        if (privMode() || tab.isPrivate) {
            toast("Bookmark tidak disimpan di mode privat")
            return
        }
        if (tab.url.contains(DASHBOARD_HOST)) {
            toast("Buka sebuah halaman dulu")
            return
        }
        if (store.isBookmarked(tab.url)) {
            store.removeBookmark(tab.url)
            toast("Bookmark dihapus")
        } else {
            store.addBookmark(tab.title, tab.url)
            toast("Bookmark disimpan")
        }
        updateBookmarkButton()
    }

    private fun showBookmarksDialog() {
        if (store.bookmarks.isEmpty()) {
            toast("Belum ada bookmark")
            return
        }
        showSheet(
            "Bookmark",
            store.bookmarks.toList().map { bm ->
                SheetRow(bm.title, bm.url) { currentTab()?.webView?.loadUrl(bm.url) }
            }
        )
    }

    // ------------------------------------------------------------------ cari di halaman

    private fun showFind() {
        if (findDialog?.isShowing == true) return
        val wv = currentTab()?.webView ?: return
        findWeb = wv
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
        }
        val field = EditText(this).apply { hint = "Cari di halaman"; maxLines = 1 }
        val count = TextView(this).apply { setPadding(0, dp(6), 0, dp(6)) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val prevBtn = Button(this, null, android.R.attr.borderlessButtonStyle).apply { text = "Sebelumnya" }
        val nextBtn = Button(this, null, android.R.attr.borderlessButtonStyle).apply { text = "Berikutnya" }
        row.addView(prevBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(nextBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(field); box.addView(count); box.addView(row)
        findCountView = count
        prevBtn.setOnClickListener { wv.findNext(false) }
        nextBtn.setOnClickListener { wv.findNext(true) }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString() ?: ""
                if (q.isEmpty()) {
                    wv.findAllAsync("")
                    wv.clearMatches()
                    count.text = ""
                } else {
                    wv.findAllAsync(q)
                }
            }
        })
        val dialog = AlertDialog.Builder(this)
            .setTitle("Cari di halaman")
            .setView(box)
            .setNegativeButton("Tutup") { _, _ -> closeFind() }
            .create()
        dialog.setOnDismissListener { if (findDialog === dialog) closeFindSilently() }
        findDialog = dialog
        dialog.show()
        field.requestFocus()
    }

    private fun updateFindCount(active: Int, count: Int) {
        findCountView?.text = if (count <= 0) "Tidak ditemukan" else "${active + 1} / $count"
    }

    private fun closeFind() {
        findDialog?.dismiss()
        closeFindSilently()
    }

    private fun closeFindSilently() {
        try {
            findWeb?.findAllAsync("")
            findWeb?.clearMatches()
        } catch (_: Exception) {
        }
        findDialog = null
        findCountView = null
        findWeb = null
    }

    private fun toggleDesktop() {
        val tab = currentTab() ?: return
        tab.desktop = !tab.desktop
        tab.webView.settings.userAgentString =
            if (tab.desktop) DESKTOP_UA else mobileUa()
        tab.webView.reload()
        toast(if (tab.desktop) "Mode desktop aktif" else "Mode desktop mati")
    }

    // ------------------------------------------------------------------ fullscreen

    private fun exitFullscreen() {
        val view = customView ?: return
        customView = null
        (window.decorView as ViewGroup).removeView(view)
        applySystemBars()
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    @Suppress("DEPRECATION")
    private fun setSystemBarsHidden() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    // ------------------------------------------------------------------ tautan panjang

    private fun showLinkMenu(hit: WebView.HitTestResult?, fromTab: BrowserTab): Boolean {
        val type = hit?.type ?: return false
        val extra = hit.extra?.trim().orEmpty()
        if (extra.isBlank()) return false
        val rows = mutableListOf<SheetRow>()
        when (type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                rows.add(SheetRow("Buka di tab baru") { newTab(extra, isPrivate = fromTab.isPrivate, select = true) })
                rows.add(SheetRow("Buka di tab latar belakang") {
                    newTab(extra, isPrivate = fromTab.isPrivate, select = false)
                    toast("Dibuka di tab latar belakang")
                })
                if (!privMode()) {
                    rows.add(SheetRow("Buka di jendela privat") { launchPrivate(extra) })
                }
                rows.add(SheetRow("Salin tautan") { copyText("Tautan", extra) })
                rows.add(SheetRow("Bagikan tautan") { shareText(extra, extra) })
            }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE,
            WebView.HitTestResult.IMAGE_TYPE -> {
                rows.add(SheetRow("Buka gambar di tab baru") { newTab(extra, isPrivate = fromTab.isPrivate, select = true) })
                rows.add(SheetRow("Salin alamat gambar") { copyText("Alamat gambar", extra) })
                rows.add(SheetRow("Simpan gambar") { downloadImage(extra) })
            }
            else -> return false
        }
        showSheet(extra.take(48), rows)
        return true
    }

    private fun downloadImage(url: String) {
        startDownload(
            PendingDownload(
                url,
                currentTab()?.webView?.settings?.userAgentString ?: "",
                null, null,
                try { CookieManager.getInstance().getCookie(url) } catch (_: Exception) { null }
            )
        )
    }

    // ------------------------------------------------------------------ saran omnibox

    private val popularDomains = arrayOf(
        "google.com", "youtube.com", "instagram.com", "facebook.com",
        "wikipedia.org", "github.com", "reddit.com", "tiktok.com",
        "x.com", "whatsapp.com", "duckduckgo.com", "bing.com",
        "gmail.com", "maps.google.com", "translate.google.com", "drive.google.com"
    )

    private fun stripScheme(url: String): String = url
        .removePrefix("https://").removePrefix("http://")
        .removePrefix("www.")

    private fun buildLocalSuggestions(q: String): List<SuggestItem> {
        if (q.isBlank() || privMode()) return emptyList()
        val needle = q.lowercase()
        val found = LinkedHashMap<String, SuggestItem>()
        fun put(text: String, url: String, icon: Int, removable: Boolean = false) {
            found.putIfAbsent(url.lowercase(), SuggestItem(text, icon, url, removable))
        }
        store.history.forEach {
            when {
                it.url.contains(needle, true) ->
                    put(stripScheme(it.url), it.url, R.drawable.ic_history, true)
                it.title.contains(needle, true) ->
                    put(it.title, it.url, R.drawable.ic_history, true)
            }
        }
        store.bookmarks.forEach {
            when {
                it.url.contains(needle, true) ->
                    put(stripScheme(it.url), it.url, R.drawable.ic_star_filled, true)
                it.title.contains(needle, true) ->
                    put(it.title, it.url, R.drawable.ic_star_filled, true)
            }
        }
        if (!needle.contains(" ")) {
            popularDomains.filter { it.startsWith(needle) || it.contains(".$needle") }
                .forEach { put(it, "https://$it", R.drawable.ic_globe) }
        }
        return found.values.take(6).toList()
    }

    /** Suffix abu-abu yang melengkapi ketikan secara inline (ala Chrome). */
    private fun bestInlineCompletion(q: String): String {
        if (q.isBlank() || privMode() || q.length < 2 || q.contains(" ")) return ""
        val needle = q.lowercase()
        val candidates = buildLocalSuggestions(q).map { stripScheme(it.url) } +
            popularDomains.filter { it.startsWith(needle) }
        val best = candidates.firstOrNull {
            it.length > q.length && it.startsWith(q, true) && !it.contains(" ")
        } ?: return ""
        return best.substring(q.length)
    }

    private fun fetchSuggestions(q: String, token: Int) {
        if (q.isBlank() || privMode()) return
        thread {
            var list: List<String> = emptyList()
            try {
                val url = "https://duckduckgo.com/ac/?q=" +
                    URLEncoder.encode(q, "UTF-8") + "&type=list"
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", "SyBrow")
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONArray(text)
                if (root.length() > 1) {
                    val arr = root.optJSONArray(1)
                    if (arr != null) {
                        list = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
                    }
                }
            } catch (_: Exception) {
                list = emptyList()
            }
            runOnUiThread {
                val local = buildLocalSuggestions(q)
                val web = list.map { SuggestItem(it, R.drawable.ic_search) }
                val merged = (local + web).distinctBy { stripScheme(it.url).lowercase() }
                if (token == suggestToken && !isFinishing && !isDestroyed && binding.etUrl.hasFocus()) {
                    showSuggest(merged.take(6))
                }
            }
        }
    }

    private fun showSuggest(list: List<SuggestItem>) {
        val box = binding.suggestBox
        box.removeAllViews()
        suggestItems = list.take(6)
        suggestRows = emptyList()
        suggestSelected = -1
        if (suggestItems.isEmpty()) {
            box.visibility = View.GONE
            return
        }
        val fieldText = binding.etUrl.text
        val gs = fieldText?.getSpanStart(ghostSpan) ?: -1
        suggestTyped = if (fieldText != null && gs >= 0) fieldText.substring(0, gs).trim()
        else fieldText.toString().trim()
        val c = c()
        val rows = mutableListOf<View>()
        suggestItems.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(12), dp(8))
            }
            val icon = ImageView(this).apply {
                setImageResource(item.icon)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    rightMargin = dp(14)
                }
            }
            tintIcon(icon, c.icon)
            row.addView(icon)
            row.addView(TextView(this).apply {
                text = item.text
                textSize = 15f
                setTextColor(c.fg)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (item.removable) {
                row.addView(TextView(this).apply {
                    text = "×"
                    textSize = 20f
                    setTextColor(c.muted)
                    setPadding(dp(10), dp(2), dp(4), dp(2))
                    background = rippleRow(c.line)
                    setOnClickListener {
                        val typed = suggestTyped
                        hideSuggest()
                        if (item.icon == R.drawable.ic_star_filled) store.removeBookmark(item.url)
                        else store.removeHistory(item.url)
                        showSuggest(buildLocalSuggestions(typed))
                    }
                })
            }
            row.setOnClickListener {
                hideSuggest()
                settingText = true
                binding.etUrl.setText(item.url)
                binding.etUrl.setSelection(item.url.length)
                settingText = false
                hideKeyboard()
                loadInput(item.url)
            }
            box.addView(row)
            rows.add(row)
            val div = View(this).apply { setBackgroundColor(c.line) }
            box.addView(div, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)))
        }
        suggestRows = rows
        box.visibility = View.VISIBLE
    }

    private fun highlightSuggest() {
        val c = c()
        suggestRows.forEachIndexed { i, row ->
            row.setBackgroundColor(
                if (i == suggestSelected) SheetUi.blend(c.sheet, c.accent, 0.22f) else Color.TRANSPARENT
            )
        }
        settingText = true
        val text = if (suggestSelected >= 0) {
            suggestItems[suggestSelected].text
        } else suggestTyped
        binding.etUrl.setText(text)
        binding.etUrl.setSelection(text.length)
        settingText = false
        inlineCompletion = ""
    }

    private fun hideSuggest() {
        suggestRunnable?.let { suggestHandler.removeCallbacks(it) }
        suggestRunnable = null
        suggestToken++
        suggestItems = emptyList()
        suggestRows = emptyList()
        suggestSelected = -1
        binding.suggestBox.removeAllViews()
        binding.suggestBox.visibility = View.GONE
        val fieldText = binding.etUrl.text
        val gs = fieldText?.getSpanStart(ghostSpan) ?: -1
        if (gs >= 0 && fieldText != null) {
            settingText = true
            binding.etUrl.setText(fieldText.substring(0, gs))
            binding.etUrl.setSelection(gs)
            settingText = false
        }
        inlineCompletion = ""
    }

    // ------------------------------------------------------------------ pengaturan

    private fun showSettings() {
        SettingsSheet.show(this, SettingsSheet.Actions(
            isPrivate = { privMode() },
            engineName = { Store.engineNames.getOrElse(store.engine) { "Google" } },
            textZoom = { store.textZoom },
            adblock = { store.adblock },
            appTheme = { store.appTheme },
            webTheme = { store.webTheme },
            panicButton = { store.panicButton },
            decoy = { store.decoy },
            hasPanicPin = { sec?.hasPanicPin() == true },
            autofillLabel = { autofillLabel() },
            versionName = { versionName() },
            webViewVersion = { webViewVersionName() },
            onEngine = { dismissSheet(); pickEngine() },
            onTextZoom = { dismissSheet(); pickTextZoom() },
            onAdblock = { on ->
                store.adblock = on
                toast("Blokir iklan: ${if (on) "Aktif" else "Nonaktif"}")
            },
            onAppTheme = { mode ->
                store.appTheme = mode
                lastUiNight = Store.isSystemDark(this)
                setTheme(themeFor(isDark()))
                applyDark()
                refreshToolbar()
                reloadDashboardIfVisible()
                UpdateBanner.redraw(this)
                showSettings() // gambar ulang sheet dengan warna baru
            },
            onWebTheme = { mode ->
                store.webTheme = mode
                rebuildTabsForWebPrefs()
                showSettings() // perbarui pilihan yang tersorot
            },
            onBookmarks = { dismissSheet(); showBookmarksDialog() },
            onAutofill = { dismissSheet(); openAutofillSettings() },
            onUpdate = {
                dismissSheet()
                UpdateKit.check(this, manual = true) { info -> UpdateBanner.show(this, info) }
            },
            onSecurity = { dismissSheet(); sec?.settings { applyDark(); refreshToolbar() } },
            onPanicButton = { on ->
                store.panicButton = on
                updatePanicButton()
                toast("Tombol panik: ${if (on) "Aktif" else "Nonaktif"}")
            },
            onDecoy = { on ->
                store.decoy = on
                toast("Layar samar: ${if (on) "Aktif" else "Nonaktif"}")
            },
            onPanicPin = { dismissSheet(); setPanicPinDialog() },
            onClearPanicPin = {
                sec?.clearPanicPin()
                toast("PIN panik dihapus")
                showSettings()
            },
            onTestPanic = { dismissSheet(); panic() },
            onClearData = { dismissSheet(); confirmClearData() },
            onAbout = { dismissSheet(); showAbout() },
            onOpenWebViewStore = { dismissSheet(); openWebViewStore() }
        ))
    }

    private fun pickEngine() {
        val current = store.engine.coerceIn(0, Store.engineNames.lastIndex)
        showSheet(
            "Mesin pencari",
            Store.engineNames.mapIndexed { idx, name ->
                SheetRow(name, selected = idx == current) {
                    store.engine = idx
                    toast("Mesin pencari: $name")
                }
            }
        )
    }

    private fun pickTextZoom() {
        val options = arrayOf("80%", "90%", "100%", "110%", "125%", "150%", "175%", "200%")
        val values = intArrayOf(80, 90, 100, 110, 125, 150, 175, 200)
        val current = values.indexOf(store.textZoom).let { if (it < 0) 2 else it }
        showSheet(
            "Ukuran teks",
            options.mapIndexed { idx, opt ->
                SheetRow(opt, selected = idx == current) {
                    store.textZoom = values[idx]
                    applyWebPrefsAll()
                    toast("Ukuran teks: ${values[idx]}%")
                }
            }
        )
    }

    private fun autofillLabel(): String = if (Build.VERSION.SDK_INT >= 26) {
        try {
            val svc = android.provider.Settings.Secure.getString(
                contentResolver, "autofill_service"
            )
            if (svc.isNullOrBlank()) "belum diatur" else svc.substringBefore("/")
        } catch (_: Exception) {
            "belum diatur"
        }
    } else "tidak tersedia"

    private fun openAutofillSettings() {
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("Isi otomatis")
                .setMessage("Status: ${autofillLabel()}\n\nBuka Pengaturan HP, cari: Layanan isi otomatis")
                .setPositiveButton("Buka Pengaturan") { _, _ ->
                    try {
                        if (Build.VERSION.SDK_INT >= 26) {
                            startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE))
                        } else {
                            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                        }
                    } catch (_: Exception) {
                        try {
                            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                        } catch (_: Exception) {
                            toast("Tidak bisa membuka Pengaturan")
                        }
                    }
                }
                .setNegativeButton("Tutup", null)
        )
    }

    private fun confirmClearData() {
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("Hapus data penjelajahan")
                .setMessage("Riwayat, cache, cookie, dan data situs akan dihapus.")
                .setPositiveButton("Hapus") { _, _ -> clearData() }
                .setNegativeButton("Batal", null)
        )
    }

    private fun clearData() {
        if (!privMode()) store.clearHistory()
        tabs.forEach {
            try {
                it.webView.clearCache(true)
                it.webView.clearHistory()
            } catch (_: Exception) {
            }
        }
        try { CookieManager.getInstance().removeAllCookies(null) } catch (_: Exception) {}
        try { WebStorage.getInstance().deleteAllData() } catch (_: Exception) {}
        toast("Data dihapus")
    }

    // ------------------------------------------------------------------ panik

    private fun setPanicPinDialog() {
        val security = sec ?: return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val f1 = EditText(this).apply {
            hint = "PIN panik (4-6 angka)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        val f2 = EditText(this).apply {
            hint = "Konfirmasi PIN"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        box.addView(f1); box.addView(f2)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Atur PIN panik")
            .setView(box)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val p1 = f1.text.toString().trim()
                val p2 = f2.text.toString().trim()
                when {
                    p1.length !in 4..6 || !p1.all { ch -> ch.isDigit() } ->
                        toast("PIN harus 4 sampai 6 angka")
                    p1 != p2 -> toast("PIN tidak cocok. Ketik ulang konfirmasi.")
                    else -> {
                        security.setPanicPin(p1)
                        dialog.dismiss()
                        toast("PIN panik disimpan")
                    }
                }
            }
        }
        dialog.show()
    }

    private fun panic() {
        if (panicOverlay != null) return
        exitFullscreen()
        closeFind()
        hideKeyboard()
        hideSuggest()
        currentTab()?.webView?.let {
            it.evaluateJavascript(
                "document.querySelectorAll('video,audio').forEach(function(m){m.pause()})", null
            )
            it.onPause()
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
        }
        val fake = TextView(this).apply {
            text = "Ketuk layar untuk menutup"
            setTextColor(if (store.decoy) Color.parseColor("#666666") else Color.parseColor("#444444"))
            textSize = 12f
            gravity = Gravity.CENTER
            alpha = 0.5f
        }
        root.addView(
            fake,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        root.setOnClickListener { onPanicOverlayTap() }
        panicOverlay = root
        (window.decorView as ViewGroup).addView(
            root,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        root.requestFocus()
    }

    private fun onPanicOverlayTap() {
        val security = sec
        if (security != null && security.hasPanicPin()) {
            security.askPin("Masukkan PIN panik", onOk = { dismissPanic() }, panic = true)
        } else {
            dismissPanic()
        }
    }

    private fun dismissPanic() {
        val ov = panicOverlay ?: return
        (window.decorView as ViewGroup).removeView(ov)
        panicOverlay = null
        currentTab()?.webView?.onResume()
    }

    // ------------------------------------------------------------------ tentang & WebView

    private fun reloadDashboardIfVisible() {
        val tab = currentTab() ?: return
        if (tab.url.contains(DASHBOARD_HOST)) tab.webView.reload()
    }

    private fun showAbout() {
        val msg = "SyBrow\ncom.sybrow\nVersi ${versionName()}\n\ngithub.com/syd2045/SyBrow"
        showSheet("Tentang SyBrow", listOf(SheetRow("Tutup")), bodyText = msg)
    }

    private fun webViewVersionName(): String = try {
        WebView.getCurrentWebViewPackage()?.versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun webViewMajor(): Int =
        webViewVersionName().substringBefore(".").takeWhile { it.isDigit() }.toIntOrNull() ?: 0

    private fun openWebViewStore() {
        for (u in listOf(
            "market://details?id=com.android.webview",
            "https://play.google.com/store/apps/details?id=com.android.webview"
        )) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                return
            } catch (_: Exception) {
            }
        }
        toast("Tidak ada aplikasi untuk membuka tautan ini")
    }

    private fun maybeWarnWebView() {
        val major = webViewMajor()
        if (major == 0 || major >= 110) return
        val ver = webViewVersionName()
        val prefs = getSharedPreferences("sybrow_store", Context.MODE_PRIVATE)
        val key = "wv_warn_$ver"
        if (prefs.getBoolean(key, false)) return
        prefs.edit().putBoolean(key, true).apply()
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("WebView terlalu lama")
                .setMessage(
                    "Versi WebView perangkat ini $ver sangat lama. Situs modern " +
                        "bisa tampil rusak. Perbarui Android System WebView di Play Store."
                )
                .setPositiveButton("Perbarui") { _, _ -> openWebViewStore() }
                .setNegativeButton("Nanti", null)
        )
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    // ------------------------------------------------------------------ util

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val STATE_URLS = "tab_urls"
        private const val STATE_ACTIVE = "tab_active"
    }
}
