package com.sybrow

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.util.Patterns
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.media.ImageReader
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
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebStorage
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.Toast
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.sybrow.databinding.ActivityMainBinding
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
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
    var reader: Boolean = false,
    var hasVideo: Boolean = false,
    var errorShownFor: String = "",
    val mediaUrls: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
)

private data class SheetRow(
    val label: String,
    val divider: Boolean = false,
    val action: () -> Unit = {}
)

private data class SheetColors(val fg: Int, val bg: Int, val border: Int)

data class VInfo(
    var name: String,
    var uri: Uri,
    var size: Long = 0L,
    var durationMs: Long = 0L
)

private data class PendingDownload(
    val url: String,
    val userAgent: String,
    val contentDisposition: String?,
    val mimeType: String?,
    val cookie: String?
)

const val HOME_URL = "https://dashboard.local/"
private const val DASHBOARD_HOST = "dashboard.local"
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"

private const val RC_FILE = 41
private const val RC_STORAGE = 42
private const val RC_SITE_PERM = 45
private const val RC_CREATE_DOC = 46
private const val RC_OPEN_DOC = 47
private const val RC_TREE = 48
private const val RC_QR_PERM = 49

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

    // PiP
    private var inPip = false
    private var pipPlayingState = false

    // Split layar
    private var splitOn = false
    private var splitLeftFilled: BrowserTab? = null
    private var splitRightFilled: BrowserTab? = null
    private var splitActiveRight = false
    private var splitBox: LinearLayout? = null
    private var paneLeft: FrameLayout? = null
    private var paneRight: FrameLayout? = null
    private var splitDivider: View? = null

    // Panik
    private var panicOverlay: View? = null

    // Cari di halaman
    private var findDialog: AlertDialog? = null
    private var findCountView: TextView? = null
    private var findWeb: WebView? = null

    // Saran pencarian
    private var settingText = false
    private val suggestHandler = Handler(Looper.getMainLooper())
    private var suggestToken = 0
    private var suggestRunnable: Runnable? = null

    // Pindai QR
    private var qrDevice: CameraDevice? = null
    private var qrSession: CameraCaptureSession? = null
    private var qrReader: ImageReader? = null
    private var qrThread: HandlerThread? = null
    private var qrBgHandler: Handler? = null
    private var qrDecoding = false
    private var qrDialog: AlertDialog? = null

    // Bottom sheet (menu/dialog daftar gaya aplikasi)
    private var sheetPopup: PopupWindow? = null
    private var sheetDim: View? = null
    private var webViewFailWarned = false

    open fun isPrivMode(): Boolean = false
    private fun privMode(): Boolean = isPrivMode()

    // ------------------------------------------------------------------ siklus

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        store = Store(this)
        if (!privMode()) {
            sec = SecurityKit(this, store)
        }

        PipKit.register(this, onToggle = { pipToggle() }, onSync = { pipSync() })

        setupToolbar()
        applyDark()
        updatePanicButton()

        val intentUrl = webUrlFrom(intent)
            ?: intent?.getStringExtra(PrivateActivity.EXTRA_URL)?.takeIf { it.startsWith("http") }
        val savedState = savedInstanceState?.getStringArrayList(STATE_URLS)
        val (storedUrls, storedActive) = if (privMode()) emptyList<String>() to 0 else store.loadTabs()

        when {
            privMode() -> {
                val u = intentUrl ?: HOME_URL
                newTab(u, isPrivate = true, select = true)
            }
            !savedState.isNullOrEmpty() -> {
                savedState.forEach { newTab(it, isPrivate = false, select = false) }
                val act = (savedInstanceState.getInt(STATE_ACTIVE, 0)).coerceIn(0, tabs.lastIndex)
                switchToTab(act)
            }
            intentUrl != null -> newTab(intentUrl, isPrivate = false, select = true)
            storedUrls.isNotEmpty() -> {
                storedUrls.forEach { newTab(it, isPrivate = false, select = false) }
                switchToTab(storedActive.coerceIn(0, tabs.lastIndex))
            }
            else -> newTab(HOME_URL, isPrivate = false, select = true)
        }

        val security = sec
        if (security != null && !security.onboardDone() && !security.hasPin) {
            security.onboarding { reloadDashboardIfVisible() }
        }
        maybeWarnWebView()

        if (!privMode()) {
            UpdateKit.check(this, manual = false)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = webUrlFrom(intent) ?: return
        newTab(url, isPrivate = privMode(), select = true)
    }

    override fun onStart() {
        super.onStart()
        if (!inPip) currentTab()?.webView?.onResume()
    }

    override fun onResume() {
        super.onResume()
        if (!inPip) currentTab()?.webView?.onResume()
        sec?.externalOpen = fileCallback != null || qrDevice != null
        sec?.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (!inPip) currentTab()?.webView?.onPause()
    }

    override fun onStop() {
        super.onStop()
        sec?.onStop()
        if (!inPip) currentTab()?.webView?.onPause()
        saveTabsNow()
    }

    override fun onDestroy() {
        sec?.onDestroy()
        dismissSheet()
        PipKit.unregister(this)
        releaseQrCamera()
        qrDialog?.dismiss()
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
        } else if (tabs.size > 1) {
            closeTab(activeTabIndex)
        } else {
            confirmExit()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySplitOrientation()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val tab = currentTab()
        if (tab != null && (tab.hasVideo || pipPlayingState)) {
            enterPip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        binding.topBar.visibility = if (inPip) View.GONE else View.VISIBLE
        binding.bottomBar.visibility = if (inPip) View.GONE else View.VISIBLE
        binding.suggestBox.visibility = View.GONE
        if (inPip) {
            hideKeyboard()
            pipSync()
        } else {
            refreshToolbar()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            RC_FILE -> {
                sec?.externalOpen = false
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
            RC_CREATE_DOC -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    try {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(store.exportJson().toByteArray(Charsets.UTF_8))
                        }
                        toast("Cadangan disimpan")
                    } catch (e: Exception) {
                        toast("Gagal menyimpan: ${e.message}")
                    }
                }
            }
            RC_OPEN_DOC -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    try {
                        val text = contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                        if (store.importJson(text)) {
                            toast("Bookmark, riwayat, pengaturan dipulihkan")
                            applyDark()
                            applyWebPrefsAll()
                            refreshToolbar()
                            reloadDashboardIfVisible()
                        } else {
                            toast("Cadangan tidak valid")
                        }
                    } catch (_: Exception) {
                        toast("Cadangan tidak valid")
                    }
                }
            }
            RC_TREE -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {
                    }
                    scanFolderThread(uri)
                }
            }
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
                if (req != null) {
                    val okRes = req.resources.filter { res ->
                        when (res) {
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                                granted(Manifest.permission.CAMERA)
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                                granted(Manifest.permission.RECORD_AUDIO)
                            else -> false
                        }
                    }.toTypedArray()
                    if (okRes.isNotEmpty()) req.grant(okRes) else req.deny()
                }
            }
            RC_QR_PERM -> {
                if (granted(Manifest.permission.CAMERA)) {
                    showQrDialog()
                } else {
                    toast("Izin kamera diperlukan untuk memindai")
                }
            }
        }
    }

    // ------------------------------------------------------------------ tema

    private fun applyDark() {
        val dark = store.dark
        val fg = if (dark) Color.parseColor("#EDEFF3") else Color.parseColor("#1B1F27")
        val accent = Color.parseColor("#4F6BED")
        val card = if (dark) Color.parseColor("#1C2230") else Color.WHITE
        val border = if (dark) Color.parseColor("#2B3247") else Color.parseColor("#DFE6F2")
        val gradColors = if (dark) {
            intArrayOf(Color.parseColor("#0F1115"), Color.parseColor("#161B26"))
        } else {
            intArrayOf(Color.parseColor("#F4F6FA"), Color.parseColor("#E3EAF6"))
        }
        binding.root.background =
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, gradColors)
        binding.mainCol.setBackgroundColor(Color.TRANSPARENT)
        binding.topBar.setBackgroundColor(Color.TRANSPARENT)
        binding.addressPill.background = pillBg(card, border)
        binding.bottomBar.background = pillBg(card, border)
        binding.suggestBox.background = cardBg(card, border, dp(20).toFloat())
        binding.etUrl.setTextColor(fg)
        binding.etUrl.setHintTextColor(if (dark) Color.parseColor("#8B93A7") else Color.parseColor("#9AA1AD"))
        binding.btnTabs.background = pillBg(accent, accent)
        binding.btnTabs.setTextColor(Color.WHITE)
        tintIcon(binding.btnSearch, fg)
        tintIcon(binding.btnHome, fg)
        tintIcon(binding.btnBack, fg)
        tintIcon(binding.btnFwd, fg)
        tintIcon(binding.btnMenu, fg)
        tintIcon(binding.btnPanic, Color.parseColor("#E5484D"))
        binding.lblBack.setTextColor(fg)
        binding.lblFwd.setTextColor(fg)
        binding.lblHome.setTextColor(fg)
        binding.lblTabs.setTextColor(fg)
        binding.lblMenu.setTextColor(fg)
        // Bilah status/navigasi mengikuti tema aplikasi.
        try {
            window.statusBarColor = gradColors[0]
            window.navigationBarColor = gradColors[gradColors.lastIndex]
            @Suppress("DEPRECATION")
            val flags = window.decorView.systemUiVisibility
            window.decorView.systemUiVisibility = if (dark) {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            } else {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        } catch (_: Exception) {
        }
    }

    private fun pillBg(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(999).toFloat()
        setColor(fill)
        setStroke(dp(1), stroke)
    }

    private fun cardBg(fill: Int, stroke: Int, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun tintIcon(iv: ImageView, color: Int) {
        if (Build.VERSION.SDK_INT >= 26) {
            iv.imageTintList = ColorStateList.valueOf(color)
        } else {
            @Suppress("DEPRECATION") iv.setColorFilter(color)
        }
    }

    private fun styleDialog(d: AlertDialog) {
        // Sengaja tidak mengganti background dialog: background drawable custom
        // yang tidak sewarna dengan tema dialog platform membuat teks dialog
        // tak terlihat (putih di atas putih) di perangkat dengan tema gelap.
        // Biarkan tema platform mengelola background + warna teks bersama-sama.
        @Suppress("UNUSED_PARAMETER")
        val unused = d
    }

    // ------------------------------------------------------------------ sheet

    private fun sheetColors(): SheetColors {
        val ta = theme.obtainStyledAttributes(
            intArrayOf(
                android.R.attr.textColorPrimary,
                android.R.attr.windowBackground
            )
        )
        val primary = ta.getColor(0, Color.TRANSPARENT)
        val winBg = ta.getColor(1, Color.WHITE)
        ta.recycle()
        fun lum(c: Int): Double =
            0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
        var fg = primary
        var bg = winBg
        if (Color.alpha(fg) < 128) {
            fg = if (lum(bg) < 128) Color.WHITE else Color.parseColor("#1B1F27")
        }
        // Pastikan latar tidak se-tone dengan teks (windowBackground bisa gagal resolve).
        if ((lum(fg) < 128) == (lum(bg) < 128)) {
            bg = if (lum(fg) < 128) Color.parseColor("#F4F6FA") else Color.parseColor("#171A21")
        }
        val border = Color.argb(31, Color.red(fg), Color.green(fg), Color.blue(fg))
        return SheetColors(fg, bg, border)
    }

    private fun sheetBg(color: Int): GradientDrawable {
        val r = dp(28).toFloat()
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(color)
        }
    }

    private fun rippleRow(color: Int): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(color), null, null)

    private fun dismissSheet() {
        val popup = sheetPopup
        sheetPopup = null
        try {
            popup?.dismiss()
        } catch (_: Exception) {
        }
        hideDim()
    }

    private fun showDim() {
        hideDim()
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
        dim.animate().alpha(0.35f).setDuration(220).start()
    }

    private fun hideDim() {
        val dim = sheetDim ?: return
        sheetDim = null
        try {
            dim.animate().alpha(0f).setDuration(180)
                .withEndAction {
                    (window.decorView as? ViewGroup)?.removeView(dim)
                }
                .start()
        } catch (_: Exception) {
            (window.decorView as? ViewGroup)?.removeView(dim)
        }
    }

    private fun showSheet(
        title: String,
        rows: List<SheetRow>,
        bodyText: String? = null
    ) {
        dismissSheet()
        val colors = sheetColors()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg(colors.bg)
            setPadding(dp(6), dp(10), dp(6), dp(14))
        }
        if (title.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = title
                textSize = 19f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(colors.fg)
                setPadding(dp(16), dp(8), dp(16), dp(10))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (!bodyText.isNullOrBlank()) {
            list.addView(TextView(this).apply {
                text = bodyText
                textSize = 14f
                setTextColor(colors.fg)
                setPadding(dp(16), dp(6), dp(16), dp(12))
            })
        }
        for (row in rows) {
            if (row.divider) {
                val div = View(this).apply { setBackgroundColor(colors.border) }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                )
                lp.setMargins(dp(16), dp(6), dp(16), dp(6))
                list.addView(div, lp)
                continue
            }
            val tv = TextView(this).apply {
                text = row.label
                textSize = 15f
                setTextColor(colors.fg)
                setPadding(dp(16), dp(13), dp(16), dp(13))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = rippleRow(colors.border)
            }
            tv.setOnClickListener {
                dismissSheet()
                row.action()
            }
            list.addView(tv)
        }
        val scroll = ScrollView(this).apply { addView(list) }
        root.addView(scroll)
        val popupHeight = if (rows.size > 12) {
            (resources.displayMetrics.heightPixels * 0.88).toInt()
        } else {
            ViewGroup.LayoutParams.WRAP_CONTENT
        }
        val popup = PopupWindow(
            root, ViewGroup.LayoutParams.MATCH_PARENT, popupHeight, true
        )
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        popup.isFocusable = true
        try {
            popup.elevation = dp(8).toFloat()
        } catch (_: Exception) {
        }
        popup.animationStyle = R.style.SyBrowSheetAnim
        popup.setOnDismissListener {
            hideDim()
            if (sheetPopup === popup) sheetPopup = null
        }
        sheetPopup = popup
        showDim()
        popup.showAtLocation(
            binding.root,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
            0, 0
        )
    }

    private fun applyWebPrefs(wv: WebView) {
        wv.settings.textZoom = store.textZoom
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                wv.settings.isAlgorithmicDarkeningAllowed = store.darkWeb
            } else if (Build.VERSION.SDK_INT >= 30) {
                // setForceDarkAllowed dihapus dari stub API baru: panggil via refleksi.
                val m = wv.settings.javaClass.getMethod(
                    "setForceDarkAllowed", Boolean::class.javaPrimitiveType!!
                )
                m.invoke(wv.settings, store.darkWeb)
            }
        } catch (_: Exception) {
        }
    }

    private fun applyWebPrefsAll() {
        tabs.forEach { applyWebPrefs(it.webView) }
    }

    // ------------------------------------------------------------------ bilah atas

    private fun setupToolbar() {
        binding.etUrl.setOnEditorActionListener { v, actionId, event ->
            val enterKey = event != null && event.keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                event.action == android.view.KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enterKey) {
                loadInput(v?.let { (it as EditText).text.toString() } ?: "")
                hideKeyboard()
                hideSuggest()
                true
            } else false
        }
        binding.etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (settingText || privMode()) return
                val q = s?.toString()?.trim() ?: ""
                suggestRunnable?.let { suggestHandler.removeCallbacks(it) }
                if (q.isEmpty() || q.contains(" ") && !Patterns.WEB_URL.matcher(q).matches()) {
                    if (q.isEmpty()) hideSuggest()
                    if (q.isBlank()) return
                }
                val token = ++suggestToken
                val r = Runnable { fetchSuggestions(q, token) }
                suggestRunnable = r
                suggestHandler.postDelayed(r, 350)
            }
        })
        binding.etUrl.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) hideSuggest()
        }
        binding.btnHome.setOnClickListener { currentTab()?.webView?.loadUrl(HOME_URL) }
        binding.btnTabs.setOnClickListener { showTabsDialog() }
        binding.btnMenu.setOnClickListener { anchor -> showOverflowMenu(anchor) }
        binding.btnPanic.setOnClickListener { panic() }
        binding.btnBack.setOnClickListener {
            val wv = currentTab()?.webView
            if (wv != null && wv.canGoBack()) wv.goBack()
        }
        binding.btnFwd.setOnClickListener {
            val wv = currentTab()?.webView
            if (wv != null && wv.canGoForward()) wv.goForward()
        }
        binding.btnSearch.setOnClickListener {
            binding.etUrl.requestFocus()
            binding.etUrl.selectAll()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(binding.etUrl, InputMethodManager.SHOW_IMPLICIT)
        }
        // Ketukan pada label di bawah ikon diteruskan ke tombolnya.
        binding.navBack.setOnClickListener { binding.btnBack.performClick() }
        binding.navFwd.setOnClickListener { binding.btnFwd.performClick() }
        binding.navHome.setOnClickListener { binding.btnHome.performClick() }
        binding.navTabs.setOnClickListener { binding.btnTabs.performClick() }
        binding.navMenu.setOnClickListener { binding.btnMenu.performClick() }
        updatePanicButton()
    }

    private fun updatePanicButton() {
        binding.btnPanic.visibility =
            if (!privMode() && store.panicButton) View.VISIBLE else View.GONE
    }

    private fun refreshToolbar() {
        val tab = currentTab() ?: return
        if (!binding.etUrl.hasFocus()) {
            settingText = true
            binding.etUrl.setText(
                if (tab.isPrivate) "[PRIVAT] ${tab.url}" else
                    if (tab.url == HOME_URL) "" else tab.url
            )
            binding.etUrl.setSelection(binding.etUrl.text?.length ?: 0)
            settingText = false
        }
        binding.progressBar.progress = tab.progress
        binding.progressBar.visibility = if (tab.loading) View.VISIBLE else View.GONE
        binding.btnTabs.text = tabs.size.toString()
        val wv = tab.webView
        val canBack = wv.canGoBack()
        val canFwd = wv.canGoForward()
        binding.btnBack.isEnabled = canBack
        binding.btnFwd.isEnabled = canFwd
        binding.btnBack.alpha = if (canBack) 1f else 0.35f
        binding.btnFwd.alpha = if (canFwd) 1f else 0.35f
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etUrl.windowToken, 0)
        binding.etUrl.clearFocus()
    }

    // ------------------------------------------------------------------ tab

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun newTab(url: String, isPrivate: Boolean, select: Boolean = true): BrowserTab? {
        val private = isPrivate || privMode()
        if (private && !privMode()) {
            launchPrivate(url)
            return null
        }
        val wv = try {
            WebView(this)
        } catch (t: Throwable) {
            // Provider WebView rusak/ABI salah: jangan crash-loop, jelaskan saja.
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
                                        "atau pasang ulang WebView dengan varian arm64-v8a."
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
            domStorageEnabled = !private
            databaseEnabled = !private
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = if (private) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            allowFileAccess = false
        }
        applyWebPrefs(wv)
        if (private) {
            try {
                CookieManager.getInstance().setAcceptCookie(false)
            } catch (_: Exception) {
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val uri = request?.url ?: return null
                if (uri.host == DASHBOARD_HOST) {
                    return dashboardResponse(uri)
                }
                if (!privMode() && store.adblock && request != null && !request.isForMainFrame &&
                    AdBlock.isAd(uri.toString())
                ) {
                    return AdBlock.emptyResponse()
                }
                // Tangkap URL media langsung (mp4/m3u8/webm) untuk Pindai Video.
                val pathLower = uri.path?.lowercase() ?: ""
                if (pathLower.endsWith(".mp4") || pathLower.endsWith(".webm") ||
                    pathLower.endsWith(".m3u8") || pathLower.endsWith(".mov") ||
                    pathLower.endsWith(".mkv")
                ) {
                    synchronized(tab.mediaUrls) {
                        if (tab.mediaUrls.size < 24) tab.mediaUrls.add(uri.toString())
                    }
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
                        if (request?.hasGesture() != true) {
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
                tab.reader = false
                if (!pageUrl.isNullOrBlank()) tab.url = pageUrl
                if (tab === currentTab()) refreshToolbar()
            }

            override fun doUpdateVisitedHistory(view: WebView?, pageUrl: String?, isReload: Boolean) {
                if (pageUrl.isNullOrBlank()) return
                tab.url = pageUrl
                if (tab === currentTab()) refreshToolbar()
            }

            override fun onPageFinished(view: WebView?, pageUrl: String?) {
                tab.loading = false
                if (!pageUrl.isNullOrBlank()) tab.url = pageUrl
                if (tab === currentTab()) refreshToolbar()
                val isDash = pageUrl?.contains(DASHBOARD_HOST) == true
                if (!tab.isPrivate && !privMode() && !isDash && !pageUrl.isNullOrBlank() &&
                    (pageUrl.startsWith("http://") || pageUrl.startsWith("https://"))
                ) {
                    store.addHistory(view?.title?.takeIf { it.isNotBlank() } ?: pageUrl, pageUrl)
                }
                if (!isDash && pageUrl?.startsWith("http") == true) {
                    if (store.adblock && !privMode()) {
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
                if (tab === currentTab()) updateTabCount()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true && view != null) {
                    val failing = request.url?.toString() ?: ""
                    if (failing.contains(DASHBOARD_HOST) || tab.errorShownFor == failing) return
                    tab.errorShownFor = failing
                    val desc = error?.description?.toString() ?: "Tidak terjangkau"
                    view.loadDataWithBaseURL(
                        null, errorHtml(failing, desc), "text/html", "UTF-8", null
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

            override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                if (icon != null) saveFavicon(icon, tab.url)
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
                setSystemBarsHidden(true)
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }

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
                val popupWv = WebView(this@MainActivity)
                popupWv.settings.javaScriptEnabled = true
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                transport.webView = popupWv
                resultMsg.sendToTarget()
                popupWv.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val u = request?.url?.toString() ?: return true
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
                        return true
                    }
                }
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                val req = request ?: return
                val wanted = req.resources.toMutableList()
                if (wanted.isEmpty()) {
                    req.deny()
                    return
                }
                val need = mutableListOf<String>()
                if (wanted.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                    checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                ) need.add(Manifest.permission.CAMERA)
                if (wanted.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                    checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                ) need.add(Manifest.permission.RECORD_AUDIO)
                if (need.isEmpty()) {
                    req.grant(req.resources)
                } else {
                    pendingSiteRequest = req
                    requestPermissions(need.toTypedArray(), RC_SITE_PERM)
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                if (callback == null) return
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Izin lokasi")
                    .setMessage("Situs ${origin ?: ""} meminta akses lokasi.")
                    .setPositiveButton("Izinkan") { _, _ -> callback.invoke(origin, true, false) }
                    .setNegativeButton("Tolak") { _, _ -> callback.invoke(origin, false, false) }
                    .show().also { styleDialog(it) }
            }
        }

        wv.setFindListener { active, count, _ ->
            if (findWeb === wv) updateFindCount(active, count)
        }

        @Suppress("ClickableViewAccessibility")
        wv.setOnTouchListener { _, ev ->
            if (splitOn && ev.action == MotionEvent.ACTION_DOWN) {
                if (tab === splitRightFilled) selectPane(true)
                else if (tab === splitLeftFilled) selectPane(false)
            }
            false
        }

        wv.setOnLongClickListener {
            showLinkMenu(wv.hitTestResult, tab)
        }

        wv.setDownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
            startDownload(
                PendingDownload(
                    downloadUrl, userAgent, contentDisposition, mimeType,
                    try { CookieManager.getInstance().getCookie(downloadUrl) } catch (_: Exception) { null }
                )
            )
        }

        tabs.add(tab)
        if (select) {
            switchToTab(tabs.lastIndex)
        }
        wv.loadUrl(url)
        updateTabCount()
        return tab
    }

    private fun launchPrivate(url: String?) {
        val intent = Intent(this, PrivateActivity::class.java).apply {
            if (!url.isNullOrBlank()) putExtra(PrivateActivity.EXTRA_URL, url)
        }
        startActivity(intent)
    }

    private fun mountTab(tab: BrowserTab) {
        val mp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        if (splitOn && tab === splitRightFilled) {
            paneRight?.apply {
                removeAllViews()
                addView(tab.webView, mp)
            }
        } else if (splitOn && tab === splitLeftFilled) {
            paneLeft?.apply {
                removeAllViews()
                addView(tab.webView, mp)
            }
        } else if (!splitOn) {
            binding.webContainer.removeAllViews()
            binding.webContainer.addView(tab.webView, mp)
        }
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        val tab = tabs[index]
        val previous = currentTab()
        if (previous !== tab) previous?.webView?.onPause()
        activeTabIndex = index
        if (splitOn) {
            if (tab === splitLeftFilled) {
                splitActiveRight = false
            } else if (tab === splitRightFilled) {
                splitActiveRight = true
            } else if (splitActiveRight) {
                splitRightFilled = tab
                secondsMountRight()
            } else {
                splitLeftFilled = tab
                paneLeft?.apply {
                    removeAllViews()
                    addView(
                        tab.webView,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                }
            }
            updatePaneStrokes()
        } else {
            mountTab(tab)
        }
        tab.webView.onResume()
        binding.etUrl.clearFocus()
        refreshToolbar()
    }

    private fun secondsMountRight() {
        paneRight?.apply {
            val t = splitRightFilled ?: return
            removeAllViews()
            addView(
                t.webView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    private fun updateTabCount() {
        binding.btnTabs.text = tabs.size.toString()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val removed = tabs.removeAt(index)
        if (splitOn && (removed === splitLeftFilled || removed === splitRightFilled)) {
            val other = if (removed === splitLeftFilled) splitRightFilled else splitLeftFilled
            exitSplit()
            activeTabIndex = if (other != null) tabs.indexOf(other).coerceAtLeast(0) else -1
        }
        try { binding.webContainer.removeView(removed.webView) } catch (_: Exception) {}
        paneLeft?.removeView(removed.webView)
        paneRight?.removeView(removed.webView)
        try { removed.webView.destroy() } catch (_: Exception) {}
        if (tabs.isEmpty()) {
            activeTabIndex = -1
            newTab(HOME_URL, isPrivate = privMode(), select = true)
        } else {
            val next = (index - 1).coerceAtLeast(0).coerceAtMost(tabs.lastIndex)
            activeTabIndex = -1
            switchToTab(next)
        }
        updateTabCount()
        saveTabsNow()
    }

    private fun currentTab(): BrowserTab? = tabs.getOrNull(activeTabIndex)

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
        val hasSpace = clean.contains(" ")
        val targetUrl = when {
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
            !hasSpace && (clean == "localhost" || clean.startsWith("localhost:") ||
                clean.startsWith("localhost/")) -> "http://$clean"
            !hasSpace && Patterns.WEB_URL.matcher(clean).matches() -> "https://$clean"
            else -> store.searchUrl(clean)
        }
        currentTab()?.webView?.loadUrl(targetUrl)
    }

    private fun reloadDashboardIfVisible() {
        val tab = currentTab() ?: return
        if (tab.url.contains(DASHBOARD_HOST)) tab.webView.reload()
    }

    // ------------------------------------------------------------------ dashboard

    private fun dashboardResponse(uri: Uri): WebResourceResponse {
        val path = uri.path ?: "/"
        val html: String = when (path) {
            "/history" -> {
                val a = uri.getQueryParameter("a")
                when (a) {
                    "clear" -> {
                        if (!privMode()) store.clearHistory()
                        runOnUiThread { toast("Riwayat dikosongkan") }
                        Greeting.historyPage(store.dark, emptyList(), "")
                    }
                    "del" -> {
                        val u = uri.getQueryParameter("url") ?: ""
                        if (!privMode()) store.removeHistory(u)
                        val q = uri.getQueryParameter("q") ?: ""
                        Greeting.historyPage(store.dark, filterHistory(q), q)
                    }
                    else -> {
                        val q = uri.getQueryParameter("q") ?: ""
                        Greeting.historyPage(store.dark, filterHistory(q), q)
                    }
                }
            }
            "/bookmarks" -> Greeting.bookmarksPage(store.dark, store.bookmarks)
            "/welcome" -> Greeting.welcomePage(store.dark, store.name)
            "/setname" -> {
                val nm = (uri.getQueryParameter("name") ?: "").trim()
                if (nm.isNotBlank()) {
                    store.name = nm
                    runOnUiThread { toast("Nama disimpan. Buka beranda untuk melihatnya.") }
                }
                "<!doctype html><meta charset='utf-8'><meta http-equiv='refresh' content='0;url=https://dashboard.local/'><script>location.replace('https://dashboard.local/')</script>"
            }
            else -> {
                val q = uri.getQueryParameter("q")
                if (!q.isNullOrBlank() && path == "/") {
                    val target = store.searchUrl(q)
                    "<!doctype html><meta charset='utf-8'><meta http-equiv='refresh' content='0;url=$target'><script>location.replace('$target')</script>"
                } else {
                    Greeting.page(store.name, store.dark, store.bookmarks, store.history)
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
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
        sb.append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
        sb.append("<title>Halaman terlalu lama dimuat</title>")
        sb.append("<style>body{margin:0;font-family:sans-serif;background:#F4F6FA;color:#1B1F27;padding:28px}h1{font-size:19px}p{color:#6B7280;font-size:14px;word-break:break-all}a{display:inline-block;margin-top:14px;background:#4F6BED;color:#fff;padding:11px 22px;border-radius:999px;text-decoration:none;font-weight:700}</style>")
        sb.append("</head><body><h1>Halaman terlalu lama dimuat</h1>")
        sb.append("<p>").append(esc(url)).append("</p><p>").append(esc(desc)).append("</p>")
        sb.append("<a href='https://dashboard.local/'>Ke beranda</a>")
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun esc(s: String): String = ShortcutKit.esc(s)

    private fun saveFavicon(icon: Bitmap, pageUrl: String) {
        val host = Guard.site(pageUrl)
        if (host.isBlank()) return
        try {
            val dir = File(filesDir, "favicons")
            if (!dir.exists()) dir.mkdirs()
            val out = ByteArrayOutputStream()
            icon.compress(Bitmap.CompressFormat.PNG, 100, out)
            FileOutputStream(File(dir, "$host.png")).use { it.write(out.toByteArray()) }
        } catch (_: Exception) {
        }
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

    private fun loadDownloads(): List<Pair<Long, String>> {
        val result = mutableListOf<Pair<Long, String>>()
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val query = DownloadManager.Query()
            dm.query(query)?.use { c ->
                val idCol = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleCol = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                while (c.moveToNext()) {
                    val id = if (idCol >= 0) c.getLong(idCol) else -1L
                    val title = if (titleCol >= 0) c.getString(titleCol) ?: "Unduhan" else "Unduhan"
                    val status = if (statusCol >= 0) c.getInt(statusCol) else -1
                    val statusText = when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> "Selesai"
                        DownloadManager.STATUS_FAILED -> "Gagal"
                        DownloadManager.STATUS_RUNNING -> "Berlangsung"
                        DownloadManager.STATUS_PENDING -> "Menunggu"
                        DownloadManager.STATUS_PAUSED -> "Jeda"
                        else -> ""
                    }
                    if (id >= 0) result.add(id to if (statusText.isBlank()) title else "$title ($statusText)")
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun showDownloads() {
        val list = loadDownloads()
        if (list.isEmpty()) {
            toast("Belum ada data.")
            return
        }
        showSheet(
            "Unduhan",
            list.map { SheetRow(it.second) { openDownloaded(it.first) } }
        )
    }

    private fun openDownloaded(id: Long) {
        try {
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = dm.getUriForDownloadedFile(id) ?: return
            val mime = dm.getMimeTypeForDownloadedFile(id) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (_: Exception) {
            toast("Tidak ada aplikasi untuk membuka file ini")
        }
    }

    // ------------------------------------------------------------------ menu

    private fun showOverflowMenu(anchor: View) {
        // Dialog daftar (bisa di-scroll) — bukan PopupMenu 20 item yang item
        // bawahnya tersembunyi di layar kecil.
        @Suppress("UNUSED_PARAMETER")
        val unusedAnchor = anchor
        val bookmarked = currentTab()?.let { store.isBookmarked(it.url) } ?: false
        val tab = currentTab()
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        fun add(label: String, action: () -> Unit) {
            items.add(label); actions.add(action)
        }
        add("Muat Ulang") { reloadOrStop() }
        add("Beranda") { currentTab()?.webView?.loadUrl(HOME_URL) }
        add("Tab Baru") { newTab(HOME_URL, isPrivate = privMode(), select = true) }
        if (!privMode()) add("Jendela Privat Baru") { launchPrivate(null) }
        add(if (bookmarked) "Hapus Bookmark" else "Bookmark") { toggleBookmark() }
        add("Riwayat") { currentTab()?.webView?.loadUrl("https://dashboard.local/history") }
        add("Unduhan") { showDownloads() }
        add("Cari di Halaman") { showFind() }
        add(if (tab?.desktop == true) "● Mode Desktop" else "Mode Desktop") { toggleDesktop() }
        add("Mode Baca") { readerToggle() }
        add(if (splitOn) "● Split (tutup)" else "Split") { if (splitOn) exitSplit() else enterSplit() }
        add("Mode PiP") { binding.root.postDelayed({ enterPip() }, 250) }
        add("Pindai QR") { startQr() }
        add("Pindai Video") { scanVideosPage() }
        add("Folder Video") { pickFolder() }
        add("Buat Pintasan") { makeShortcut() }
        add("Bagikan") { currentTab()?.let { shareText(it.title, it.url) } }
        add("Pengaturan") { showSettings() }
        add("Tentang") { showAbout() }
        add("Keluar") { confirmExit() }

        showSheet(
            "Menu",
            items.mapIndexed { i, label -> SheetRow(label) { actions[i]() } }
        )
    }

    private fun reloadOrStop() {
        val tab = currentTab() ?: return
        if (tab.loading) tab.webView.stopLoading()
        else tab.webView.reload()
    }

    private fun confirmExit() {
        if (privMode()) {
            showDialog(
                AlertDialog.Builder(this)
                    .setTitle("Tutup jendela privat?")
                    .setMessage("Riwayat dan cookie akan dihapus saat jendela ini ditutup.")
                    .setPositiveButton("Tutup") { _, _ -> finish() }
                    .setNegativeButton("Batal", null)
            )
            return
        }
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("Keluar?")
                .setMessage("Tutup SyBrow?")
                .setPositiveButton("Keluar") { _, _ -> finish() }
                .setNegativeButton("Batal", null)
        )
    }

    // ------------------------------------------------------------------ dialog umum

    private fun showDialog(builder: AlertDialog.Builder): AlertDialog {
        dismissSheet()
        openDialog?.dismiss()
        val d = builder.show()
        styleDialog(d)
        openDialog = d
        return d
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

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

    // ------------------------------------------------------------------ tab dialog

    private fun showTabsDialog() {
        val rows = mutableListOf<SheetRow>()
        tabs.forEachIndexed { idx, t ->
            val prefix = if (t.isPrivate) "[Privat] " else ""
            val activeMark = if (idx == activeTabIndex) "● " else ""
            rows.add(SheetRow("$activeMark$prefix${t.title.take(36)}") { switchToTab(idx) })
        }
        rows.add(SheetRow("", divider = true))
        rows.add(SheetRow("+ Tab Baru") { newTab(HOME_URL, isPrivate = privMode(), select = true) })
        if (!privMode()) {
            rows.add(SheetRow("+ Privat") { launchPrivate(null) })
        }
        rows.add(SheetRow("Tutup Tab Ini") { closeTab(activeTabIndex) })
        showSheet("Tab (${tabs.size})", rows)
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
            store.addBookmark(tab.title, tab.url, DEFAULT_FOLDER)
            toast("Bookmark disimpan")
        }
    }

    private fun showBookmarksDialog() {
        if (store.bookmarks.isEmpty()) {
            toast("Belum ada data.")
            return
        }
        val snapshot = store.bookmarks.toList()
        showSheet(
            "Bookmark",
            snapshot.map { bm ->
                SheetRow("${bm.title.take(36)}\n${bm.url}") {
                    currentTab()?.webView?.loadUrl(bm.url)
                }
            }
        )
    }

    // ------------------------------------------------------------------ cari di halaman

    private fun showFind() {
        if (findDialog?.isShowing == true) return
        val wv = currentTab()?.webView ?: return
        findWeb = wv
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(this).apply {
            hint = "Cari di halaman"
            maxLines = 1
        }
        val count = TextView(this).apply {
            text = ""
            setPadding(0, dp(6), 0, dp(6))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val prevBtn = Button(this).apply { text = "Sebelumnya" }
        val nextBtn = Button(this).apply { text = "Berikutnya" }
        row.addView(prevBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(nextBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(field)
        box.addView(count)
        box.addView(row)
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
        styleDialog(dialog)
        field.requestFocus()
    }

    private fun updateFindCount(active: Int, count: Int) {
        val v = findCountView ?: return
        v.text = if (count <= 0) "Tidak ditemukan" else "${active + 1} / $count"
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

    // ------------------------------------------------------------------ desktop & baca

    private fun toggleDesktop() {
        val tab = currentTab() ?: return
        tab.desktop = !tab.desktop
        tab.webView.settings.userAgentString =
            if (tab.desktop) DESKTOP_UA else WebSettings.getDefaultUserAgent(this)
        tab.webView.reload()
        toast(if (tab.desktop) "Mode desktop aktif" else "Mode desktop mati")
    }

    private fun readerToggle() {
        val tab = currentTab() ?: return
        if (tab.reader) {
            tab.reader = false
            tab.webView.reload()
            toast("Mode baca mati")
            return
        }
        if (tab.url.contains(DASHBOARD_HOST) || !tab.url.startsWith("http")) {
            toast("Buka sebuah artikel dulu")
            return
        }
        val js = """(function(){var a=document.querySelector('article')||document.querySelector('main')||document.body;if(!a)return '';var ps=Array.prototype.slice.call(a.querySelectorAll('p')).map(function(p){return p.innerText}).filter(function(t){return t&&t.trim().length>40});if(ps.length<2)return '';var t=ps.join('\n\n');document.head.innerHTML='<style>body{background:#fff;color:#111;font-family:Georgia,serif;line-height:1.7;padding:20px;max-width:760px;margin:0 auto}pre{white-space:pre-wrap;font-family:inherit}</style>';document.body.innerHTML='<pre></pre>';document.body.firstChild.textContent=t;return 'ok';})()"""
        tab.webView.evaluateJavascript(js) { r ->
            if (r != null && r.contains("ok")) {
                tab.reader = true
                toast("Mode baca")
            } else {
                toast("Buka sebuah artikel dulu")
            }
        }
    }

    // ------------------------------------------------------------------ split

    private fun enterSplit() {
        if (splitOn) return
        val cur = currentTab() ?: return
        val second = newTab(HOME_URL, isPrivate = privMode(), select = false) ?: return
        splitLeftFilled = cur
        splitRightFilled = second
        splitActiveRight = false
        splitOn = true

        val box = LinearLayout(this)
        val left = FrameLayout(this)
        val right = FrameLayout(this)
        val divider = View(this).apply { setBackgroundColor(Color.parseColor("#262A33")) }
        splitBox = box
        paneLeft = left
        paneRight = right
        splitDivider = divider
        box.addView(left)
        box.addView(divider)
        box.addView(right)

        binding.webContainer.removeAllViews()
        binding.webContainer.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val curIndex = tabs.indexOf(cur)
        mountTab(cur)
        mountTab(second)
        applySplitOrientation()
        if (curIndex >= 0) activeTabIndex = curIndex
        updatePaneStrokes()
        refreshToolbar()
        toast("Split layar: pilih isi panel kedua")
    }

    private fun exitSplit() {
        if (!splitOn) return
        splitOn = false
        val keep = currentTab()
        splitBox = null
        paneLeft = null
        paneRight = null
        splitDivider = null
        splitLeftFilled = null
        splitRightFilled = null
        splitActiveRight = false
        binding.webContainer.removeAllViews()
        if (keep != null) mountTab(keep)
        refreshToolbar()
    }

    private fun applySplitOrientation() {
        val box = splitBox ?: return
        val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        box.orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val lp = splitDivider?.layoutParams as? LinearLayout.LayoutParams
        if (lp != null) {
            if (land) {
                lp.width = dp(3); lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            } else {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT; lp.height = dp(3)
            }
            splitDivider?.layoutParams = lp
        }
        paneLeft?.layoutParams = LinearLayout.LayoutParams(0, 0, 1f).apply {
            if (land) { width = 0; height = ViewGroup.LayoutParams.MATCH_PARENT }
            else { width = ViewGroup.LayoutParams.MATCH_PARENT; height = 0 }
        }
        paneRight?.layoutParams = LinearLayout.LayoutParams(0, 0, 1f).apply {
            if (land) { width = 0; height = ViewGroup.LayoutParams.MATCH_PARENT }
            else { width = ViewGroup.LayoutParams.MATCH_PARENT; height = 0 }
        }
    }

    private fun selectPane(right: Boolean) {
        if (!splitOn) return
        splitActiveRight = right
        val target = (if (right) splitRightFilled else splitLeftFilled) ?: return
        val idx = tabs.indexOf(target)
        if (idx >= 0) activeTabIndex = idx
        updatePaneStrokes()
        refreshToolbar()
    }

    private fun updatePaneStrokes() {
        fun stroke(active: Boolean): GradientDrawable? {
            if (!active) return null
            return GradientDrawable().apply {
                setStroke(dp(2), Color.parseColor("#4F6BED"))
                setColor(Color.TRANSPARENT)
            }
        }
        paneLeft?.background = stroke(!splitActiveRight)
        paneRight?.background = stroke(splitActiveRight)
    }

    // ------------------------------------------------------------------ PiP

    private fun pipToggle() {
        val wv = currentTab()?.webView ?: return
        wv.evaluateJavascript(
            "(function(){var v=document.querySelector('video');if(!v)return 'none';if(v.paused){v.play();return 'play'}v.pause();return 'pause'})()"
        ) { r ->
            pipPlayingState = r?.contains("play") == true && !r.contains("pause")
            if (inPip) {
                try {
                    setPictureInPictureParams(PipKit.params(this, pipPlayingState))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun pipSync() {
        val wv = currentTab()?.webView ?: return
        wv.evaluateJavascript(
            "(function(){var v=document.querySelector('video');return (v&&!v.paused)?'play':'pause'})()"
        ) { r ->
            pipPlayingState = r?.contains("play") == true
            if (inPip) {
                try {
                    setPictureInPictureParams(PipKit.params(this, pipPlayingState))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun enterPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            toast("PiP tidak didukung di perangkat ini")
            return
        }
        try {
            val params = PipKit.params(this, pipPlayingState || currentTab()?.hasVideo == true)
            if (!enterPictureInPictureMode(params)) toast("PiP tidak diizinkan")
        } catch (_: IllegalStateException) {
            toast("PiP tidak tersedia")
        } catch (_: Exception) {
            toast("PiP tidak tersedia")
        }
    }

    // ------------------------------------------------------------------ fullscreen

    private fun exitFullscreen() {
        val view = customView ?: return
        customView = null
        (window.decorView as ViewGroup).removeView(view)
        setSystemBarsHidden(false)
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    @Suppress("DEPRECATION")
    private fun setSystemBarsHidden(hidden: Boolean) {
        window.decorView.systemUiVisibility = if (hidden) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else {
            View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    // ------------------------------------------------------------------ tautan panjang

    private fun showLinkMenu(hit: WebView.HitTestResult?, fromTab: BrowserTab): Boolean {
        val type = hit?.type ?: return false
        val extra = hit.extra?.trim().orEmpty()
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        fun add(label: String, action: () -> Unit) {
            items.add(label); actions.add(action)
        }
        when (type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                if (extra.isBlank()) return false
                add("Buka di tab baru") { newTab(extra, isPrivate = fromTab.isPrivate, select = true) }
                add("Dibuka di tab latar belakang") {
                    newTab(extra, isPrivate = fromTab.isPrivate, select = false)
                    toast("Dibuka di tab latar belakang")
                }
                if (!privMode()) {
                    add("Buka di jendela privat") { launchPrivate(extra) }
                }
                add("Salin tautan") { copyText("Tautan", extra) }
                add("Bagikan tautan") { shareText(extra, extra) }
            }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                if (extra.isBlank()) return false
                add("Buka gambar di tab baru") { newTab(extra, isPrivate = fromTab.isPrivate, select = true) }
                add("Salin alamat gambar") { copyText("Alamat gambar", extra) }
                add("Simpan gambar") { downloadImage(extra) }
                add("Bagikan tautan") { shareText(extra, extra) }
            }
            WebView.HitTestResult.IMAGE_TYPE -> {
                if (extra.isBlank()) return false
                add("Buka gambar di tab baru") { newTab(extra, isPrivate = fromTab.isPrivate, select = true) }
                add("Salin alamat gambar") { copyText("Alamat gambar", extra) }
                add("Simpan gambar") { downloadImage(extra) }
            }
            else -> return false
        }
        showSheet(
            extra.take(48),
            items.mapIndexed { i, label -> SheetRow(label) { actions[i]() } }
        )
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

    // ------------------------------------------------------------------ saran pencarian

    private fun fetchSuggestions(q: String, token: Int) {
        if (q.isBlank()) return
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
            val result = list
            runOnUiThread {
                if (token == suggestToken && isFinishing.not()) showSuggest(result)
            }
        }
    }

    private fun showSuggest(list: List<String>) {
        val box = binding.suggestBox
        box.removeAllViews()
        if (list.isEmpty()) {
            box.visibility = View.GONE
            return
        }
        val fg = if (store.dark) Color.parseColor("#EDEFF3") else Color.parseColor("#1B1F27")
        list.take(6).forEach { phrase ->
            val row = TextView(this).apply {
                text = phrase
                textSize = 14f
                setTextColor(fg)
                setPadding(dp(14), dp(11), dp(14), dp(11))
                maxLines = 1
            }
            row.setOnClickListener {
                hideSuggest()
                settingText = true
                binding.etUrl.setText(phrase)
                settingText = false
                loadInput(phrase)
                hideKeyboard()
            }
            box.addView(row)
        }
        box.visibility = View.VISIBLE
    }

    private fun hideSuggest() {
        binding.suggestBox.removeAllViews()
        binding.suggestBox.visibility = View.GONE
        suggestToken++
    }

    // ------------------------------------------------------------------ pindai video

    private fun scanVideosPage() {
        val tab = currentTab() ?: return
        if (!tab.url.startsWith("http")) {
            toast("Buka sebuah halaman dulu")
            return
        }
        val js = """(function(){var out=[];function add(u){if(u&&u.indexOf('blob:')!==0&&u.indexOf('data:')!==0&&out.indexOf(u)<0)out.push(u)}document.querySelectorAll('video').forEach(function(v){add(v.currentSrc);add(v.src);v.querySelectorAll('source').forEach(function(s){add(s.src)})});try{performance.getEntriesByType('resource').forEach(function(e){var u=e.name;if(/\.(mp4|webm|m3u8|mov)(\?|$)/i.test(u))add(u)})}catch(e){}return JSON.stringify(out);})()"""
        tab.webView.evaluateJavascript(js) { r ->
            val urls = mutableListOf<String>()
            // Gabung hasil JS dengan URL media yang tertangkap dari jaringan.
            synchronized(tab.mediaUrls) { urls.addAll(tab.mediaUrls) }
            try {
                val clean = r?.trim()?.trim('"')?.replace("\\\"", "\"") ?: ""
                if (clean.startsWith("[") ) {
                    val arr = JSONArray(clean)
                    for (i in 0 until arr.length()) {
                        val u = arr.optString(i)
                        if (u.isNotBlank() && !u.startsWith("blob:") && !u.startsWith("data:") &&
                            !urls.contains(u)
                        ) urls.add(u)
                    }
                }
            } catch (_: Exception) {
            }
            if (urls.isEmpty()) {
                toast("Belum ada video terdeteksi. Putar videonya dulu.")
                return@evaluateJavascript
            }
            val items = urls.mapIndexed { i, u ->
                val name = Uri.parse(u).lastPathSegment ?: "Video ${i + 1}"
                "$name\n$u"
            }.toTypedArray()
            showDialog(
                AlertDialog.Builder(this)
                    .setTitle("Video terdeteksi (${urls.size})")
                    .setItems(items) { _, which ->
                        currentTab()?.webView?.loadUrl(urls[which])
                    }
                    .setPositiveButton("Tutup", null)
            )
        }
    }

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        try {
            startActivityForResult(intent, RC_TREE)
        } catch (_: Exception) {
            toast("Tidak bisa membuka folder")
        }
    }

    private fun scanFolderThread(treeUri: Uri) {
        toast("Memindai folder...")
        thread {
            val found = mutableListOf<VInfo>()
            try {
                walkTree(treeUri, treeUri, found, 0)
            } catch (_: Exception) {
            }
            runOnUiThread { showVideos(found) }
        }
    }

    private fun walkTree(treeUri: Uri, dirUri: Uri, out: MutableList<VInfo>, depth: Int) {
        if (depth > 6 || out.size > 300) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, DocumentsContract.getTreeDocumentId(dirUri)
        )
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        contentResolver.query(children, proj, null, null, null)?.use { c ->
            val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nmCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            while (c.moveToNext()) {
                val docId = if (idCol >= 0) c.getString(idCol) ?: continue else continue
                val mime = if (mimeCol >= 0) c.getString(mimeCol) ?: "" else ""
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                if (mime.startsWith("video/")) {
                    val name = if (nmCol >= 0) c.getString(nmCol) ?: "Video" else "Video"
                    val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                    out.add(VInfo(name, docUri, size, probeDuration(docUri)))
                } else if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walkTree(treeUri, docUri, out, depth + 1)
                }
            }
        }
    }

    private fun probeDuration(uri: Uri): Long {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun showVideos(list: List<VInfo>) {
        if (list.isEmpty()) {
            toast("Belum ada data.")
            return
        }
        val sorted = list.sortedByDescending { it.durationMs }
        val items = sorted.map {
            val dur = if (it.durationMs > 0) fmtDur(it.durationMs) else ""
            val sz = if (it.size > 0) fmtSize(it.size) else ""
            listOf(it.name, dur, sz).filter { s -> s.isNotBlank() }.joinToString(" • ")
        }.toTypedArray()
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("Video terdeteksi (${sorted.size})")
                .setItems(items) { _, which ->
                    val v = sorted[which]
                    try {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(v.uri, "video/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(intent)
                    } catch (_: Exception) {
                        toast("Tidak ada aplikasi untuk membuka file ini")
                    }
                }
                .setPositiveButton("Tutup", null)
        )
    }

    private fun fmtSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        else -> String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
    }

    private fun fmtDur(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    // ------------------------------------------------------------------ pindai QR

    private fun startQr() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            showQrDialog()
        } else {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), RC_QR_PERM)
        }
    }

    private fun showQrDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val surface = TextureView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320)
            )
        }
        val label = TextView(this).apply {
            text = "Arahkan kamera ke kode QR"
            setPadding(dp(12), dp(10), dp(12), dp(10))
            textSize = 14f
        }
        box.addView(surface)
        box.addView(label)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Pindai QR")
            .setView(box)
            .setNegativeButton("Batal") { _, _ -> releaseQrCamera() }
            .create()
        qrDialog = dialog
        surface.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                openQrCamera(surface)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                releaseQrCamera()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        dialog.setOnDismissListener { releaseQrCamera() }
        dialog.show()
        styleDialog(dialog)
    }

    private fun openQrCamera(textureView: TextureView) {
        try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = manager.cameraIdList.firstOrNull { id ->
                try {
                    manager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING) ==
                        CameraCharacteristics.LENS_FACING_BACK
                } catch (_: Exception) {
                    false
                }
            } ?: manager.cameraIdList.firstOrNull() ?: run {
                toastQrFail()
                return
            }
            val chars = manager.getCameraCharacteristics(camId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?: run {
                    toastQrFail()
                    return
                }
            val sizes = map.getOutputSizes(ImageFormat.YUV_420_888)?.toList() ?: run {
                toastQrFail()
                return
            }
            val size = sizes.filter { it.width in 320..1280 && it.height in 240..960 }
                .maxByOrNull { it.width * it.height } ?: sizes.first()
            val reader = ImageReader.newInstance(
                size.width, size.height, ImageFormat.YUV_420_888, 2
            )
            qrReader = reader
            val thread = HandlerThread("qr-cam").apply { start() }
            qrThread = thread
            val handler = Handler(thread.looper)
            qrBgHandler = handler
            reader.setOnImageAvailableListener({ r ->
                val image = try {
                    r.acquireLatestImage()
                } catch (_: Exception) {
                    null
                } ?: return@setOnImageAvailableListener
                try {
                    decodeQrImage(image)
                } catch (_: Exception) {
                } finally {
                    image.close()
                }
            }, handler)
            val st = textureView.surfaceTexture ?: run {
                toastQrFail()
                return
            }
            st.setDefaultBufferSize(size.width, size.height)
            val previewSurface = Surface(st)
            manager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    qrDevice = device
                    try {
                        @Suppress("DEPRECATION")
                        device.createCaptureSession(
                            listOf(previewSurface, reader.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    qrSession = session
                                    try {
                                        val req = device.createCaptureRequest(
                                            CameraDevice.TEMPLATE_PREVIEW
                                        ).apply {
                                            addTarget(previewSurface)
                                            addTarget(reader.surface)
                                            set(
                                                CaptureRequest.CONTROL_AF_MODE,
                                                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                            )
                                        }
                                        session.setRepeatingRequest(req.build(), null, handler)
                                    } catch (_: Exception) {
                                        toastQrFail()
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    toastQrFail()
                                }
                            }, handler
                        )
                    } catch (_: Exception) {
                        toastQrFail()
                    }
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    if (qrDevice === device) qrDevice = null
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    if (qrDevice === device) qrDevice = null
                    toastQrFail()
                }
            }, handler)
        } catch (_: Exception) {
            toastQrFail()
        }
    }

    private fun decodeQrImage(image: android.media.Image) {
        if (qrDecoding) return
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return
        val dup = plane.buffer.duplicate()
        val src = ByteArray(dup.remaining())
        dup.get(src)
        val rowStride = plane.rowStride
        val lum = if (rowStride == w) {
            src.copyOf(minOf(src.size, w * h))
        } else {
            ByteArray(w * h).apply {
                for (y in 0 until h) {
                    val off = y * rowStride
                    if (off + w <= src.size) System.arraycopy(src, off, this, y * w, w)
                }
            }
        }
        if (lum.size < w * h) return
        qrDecoding = true
        thread {
            try {
                val source = PlanarYUVLuminanceSource(lum, w, h, 0, 0, w, h, false)
                val bitmap = BinaryBitmap(HybridBinarizer(source))
                val hints = mapOf(DecodeHintType.TRY_HARDER to true)
                val result = QRCodeReader().decode(bitmap, hints)
                val text = result.text ?: ""
                if (text.isNotBlank()) {
                    runOnUiThread {
                        qrDecoding = false
                        releaseQrCamera()
                        qrDialog?.dismiss()
                        handleQrResult(text)
                    }
                } else {
                    qrDecoding = false
                }
            } catch (_: Exception) {
                qrDecoding = false
            }
        }
    }

    private fun toastQrFail() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                toast("Kamera tidak bisa dibuka")
                qrDialog?.dismiss()
            }
        }
    }

    private fun releaseQrCamera() {
        try {
            qrSession?.close()
        } catch (_: Exception) {
        }
        try {
            qrDevice?.close()
        } catch (_: Exception) {
        }
        try {
            qrReader?.close()
        } catch (_: Exception) {
        }
        qrSession = null
        qrDevice = null
        qrReader = null
        try {
            qrThread?.quitSafely()
        } catch (_: Exception) {
        }
        qrThread = null
        qrBgHandler = null
        qrDecoding = false
    }

    private fun handleQrResult(text: String) {
        val clean = text.trim()
        val isUrl = clean.startsWith("http://") || clean.startsWith("https://")
        val builder = AlertDialog.Builder(this)
            .setTitle(if (isUrl) "Tautan QR" else "Isi QR")
            .setMessage(clean.take(500))
        if (isUrl) {
            builder.setPositiveButton("Buka") { _, _ ->
                currentTab()?.webView?.loadUrl(clean)
            }
        } else {
            builder.setPositiveButton("Salin") { _, _ -> copyText("Isi QR", clean) }
        }
        builder.setNegativeButton("Tutup", null)
        showDialog(builder)
    }

    // ------------------------------------------------------------------ pintasan

    private fun makeShortcut() {
        val tab = currentTab() ?: return
        if (!tab.url.startsWith("http")) {
            toast("Buka sebuah halaman dulu")
            return
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val nameField = EditText(this).apply {
            hint = "Nama pintasan"
            setText(ShortcutKit.defName(tab.title, tab.url))
            maxLines = 1
        }
        val urlField = EditText(this).apply {
            hint = "Alamat"
            setText(tab.url)
            maxLines = 1
        }
        box.addView(nameField)
        box.addView(urlField)
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("Buat Pintasan")
                .setView(box)
                .setPositiveButton("Simpan") { _, _ ->
                    val nm = ShortcutKit.cleanName(nameField.text.toString())
                        .ifBlank { ShortcutKit.defName(tab.title, tab.url) }
                    val u = ShortcutKit.cleanUrl(urlField.text.toString())
                        .ifBlank { tab.url }
                    saveShortcutFile(nm, u)
                }
                .setNegativeButton("Batal", null)
        )
    }

    private fun saveShortcutFile(name: String, url: String) {
        val html = ShortcutKit.html(name, url)
        var ok = false
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "$name.html")
                    put(MediaStore.Downloads.MIME_TYPE, "text/html")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SyBrow")
                }
                val uri = contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
                ) ?: throw IllegalStateException("insert gagal")
                contentResolver.openOutputStream(uri)?.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                ok = true
            } catch (_: Exception) {
                ok = false
            }
        }
        if (!ok) {
            try {
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "SyBrow")
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, "$name.html")).use {
                    it.write(html.toByteArray(Charsets.UTF_8))
                }
                ok = true
            } catch (_: Exception) {
                ok = false
            }
        }
        toast(if (ok) "Pintasan disimpan di Download/SyBrow" else "Gagal menyimpan pintasan")
    }

    // ------------------------------------------------------------------ pengaturan

    private fun showSettings() {
        // Daftar custom yang tetap terbuka untuk toggle; label diperbarui di tempat.
        // Warna teks diambil dari tema dialog efektif (bukan toggle aplikasi) agar
        // kontras dengan background dialog platform di mode apa pun.
        val colors = sheetColors()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun divider() {
            val div = View(this).apply { setBackgroundColor(colors.border) }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            lp.setMargins(dp(18), dp(8), dp(18), dp(8))
            box.addView(div, lp)
        }
        fun row(label: () -> String, closeAfter: Boolean = false, action: () -> Unit) {
            val tv = TextView(this).apply {
                text = label()
                textSize = 15f
                setTextColor(colors.fg)
                setPadding(dp(18), dp(13), dp(18), dp(13))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = rippleRow(colors.border)
            }
            tv.setOnClickListener {
                if (closeAfter) dismissSheet()
                action()
                tv.text = label()
            }
            box.addView(tv)
        }
        row({ "Mesin pencari: ${Store.engineNames.getOrElse(store.engine) { "DuckDuckGo" }}" }, closeAfter = true) { pickEngine() }
        row({ "Ukuran teks: ${store.textZoom}%" }, closeAfter = true) { pickTextZoom() }
        row({ "Blokir iklan: ${if (store.adblock) "Aktif" else "Nonaktif"}" }) {
            store.adblock = !store.adblock
            toast("Blokir iklan: ${if (store.adblock) "Aktif" else "Nonaktif"}")
        }
        row({ "Mode gelap situs: ${if (store.darkWeb) "Aktif" else "Nonaktif"}" }) {
            store.darkWeb = !store.darkWeb
            applyWebPrefsAll()
            currentTab()?.webView?.reload()
            toast("Mode gelap situs: ${if (store.darkWeb) "Aktif" else "Nonaktif"}")
        }
        row({ "Mode gelap aplikasi: ${if (store.dark) "Aktif" else "Nonaktif"}" }) {
            store.dark = !store.dark
            applyDark()
            reloadDashboardIfVisible()
        }
        divider()
        row({ if (privMode()) "Pengaman (jendela biasa)" else "Pengaman" }, closeAfter = true) {
            if (privMode()) toast("Pengaman hanya di jendela biasa")
            else sec?.settings { applyDark(); updatePanicButton() }
        }
        row({ "Tombol panik dan layar samar" }, closeAfter = true) { showPanicSettings() }
        row({ "Isi otomatis: ${autofillLabel()}" }, closeAfter = true) { openAutofillSettings() }
        divider()
        row({ "Bookmark" }, closeAfter = true) { showBookmarksDialog() }
        row({ "Hapus data penjelajahan" }, closeAfter = true) { confirmClearData() }
        row({ "Cadangan" }, closeAfter = true) { exportBackup() }
        row({ "Pulihkan" }, closeAfter = true) { importBackup() }
        row({ "Periksa update" }) { UpdateKit.check(this, manual = true) }
        row({ "WebView: ${webViewVersionName().ifBlank { "tidak terjangkau" }}" }, closeAfter = true) { openWebViewStore() }
        row({ "Tentang SyBrow" }, closeAfter = true) { showAbout() }

        dismissSheet()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg(colors.bg)
            setPadding(dp(6), dp(10), dp(6), dp(14))
        }
        root.addView(TextView(this).apply {
            text = "Pengaturan"
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(colors.fg)
            setPadding(dp(16), dp(8), dp(16), dp(10))
        })
        val scroll = ScrollView(this).apply { addView(box) }
        root.addView(scroll)
        val popup = PopupWindow(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.88).toInt(),
            true
        )
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        popup.isFocusable = true
        try {
            popup.elevation = dp(8).toFloat()
        } catch (_: Exception) {
        }
        popup.animationStyle = R.style.SyBrowSheetAnim
        popup.setOnDismissListener {
            hideDim()
            if (sheetPopup === popup) sheetPopup = null
        }
        sheetPopup = popup
        showDim()
        popup.showAtLocation(
            binding.root,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL,
            0, 0
        )
    }

    private fun pickEngine() {
        val current = store.engine.coerceIn(0, Store.engineNames.lastIndex)
        showSheet(
            "Mesin pencari",
            Store.engineNames.mapIndexed { idx, name ->
                SheetRow(if (idx == current) "● $name" else name) {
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
                SheetRow(if (idx == current) "● $opt" else opt) {
                    store.textZoom = values[idx]
                    applyWebPrefsAll()
                    toast("Ukuran teks: ${values[idx]}%")
                }
            }
        )
    }

    private fun autofillLabel(): String {
        return if (Build.VERSION.SDK_INT >= 26) {
            try {
                val svc = android.provider.Settings.Secure.getString(
                    contentResolver, "autofill_service"
                )
                if (svc.isNullOrBlank()) "belum diatur" else svc.substringBefore("/")
            } catch (_: Exception) {
                "belum diatur"
            }
        } else "tidak tersedia"
    }

    private fun openAutofillSettings() {
        showDialog(
            AlertDialog.Builder(this)
                .setTitle("Isi otomatis:")
                .setMessage(
                    "Status: ${autofillLabel()}\n\n" +
                        "Buka Pengaturan HP, cari: Layanan isi otomatis"
                )
                .setPositiveButton("Buka Pengaturan") { _, _ ->
                    try {
                        if (Build.VERSION.SDK_INT >= 26) {
                            startActivity(
                                Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE)
                            )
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
        try {
            CookieManager.getInstance().removeAllCookies(null)
        } catch (_: Exception) {
        }
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
        }
        toast("Data dihapus")
    }

    private fun exportBackup() {
        if (privMode()) {
            toast("Cadangan hanya dari jendela biasa")
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "sybrow-cadangan.json")
        }
        try {
            startActivityForResult(intent, RC_CREATE_DOC)
        } catch (_: Exception) {
            toast("Tidak ada aplikasi pemilih file")
        }
    }

    private fun importBackup() {
        if (privMode()) {
            toast("Pemulihan hanya di jendela biasa")
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, RC_OPEN_DOC)
        } catch (_: Exception) {
            toast("Tidak ada aplikasi pemilih file")
        }
    }

    // ------------------------------------------------------------------ panik

    private fun showPanicSettings() {
        val security = sec
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        fun add(label: String, a: () -> Unit) { items.add(label); actions.add(a) }
        add("Tombol panik: ${if (store.panicButton) "Aktif" else "Nonaktif"}") {
            store.panicButton = !store.panicButton
            updatePanicButton()
            toast("Tombol panik: ${if (store.panicButton) "Aktif" else "Nonaktif"}")
        }
        add("Layar samar: ${if (store.decoy) "Aktif" else "Nonaktif"}") {
            store.decoy = !store.decoy
            toast("Layar samar: ${if (store.decoy) "Aktif" else "Nonaktif"}")
        }
        if (security != null && security.hasPanicPin()) {
            add("Ubah PIN panik") { setPanicPinDialog() }
            add("Hapus PIN panik") {
                security.clearPanicPin()
                toast("PIN panik dihapus")
            }
        } else {
            add("Atur PIN panik") { setPanicPinDialog() }
        }
        add("Uji layar panik") { panic() }
        showSheet(
            "Tombol panik dan layar samar",
            items.mapIndexed { i, label -> SheetRow(label) { actions[i]() } }
        )
    }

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
        val builder = AlertDialog.Builder(this)
            .setTitle("Atur PIN panik")
            .setView(box)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val p1 = f1.text.toString().trim()
                val p2 = f2.text.toString().trim()
                when {
                    p1.length !in 4..6 || !p1.all { c -> c.isDigit() } ->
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
        styleDialog(dialog)
    }

    private fun panic() {
        if (panicOverlay != null) return
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
        }
        if (store.decoy) {
            val fake = TextView(this).apply {
                text = "Ketuk layar untuk menutup"
                setTextColor(Color.parseColor("#666666"))
                textSize = 12f
                gravity = android.view.Gravity.CENTER
                alpha = 0.5f
            }
            root.addView(
                fake,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.BOTTOM
                )
            )
        } else {
            val fake = TextView(this).apply {
                text = "Ketuk layar untuk menutup"
                setTextColor(Color.parseColor("#444444"))
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                alpha = 0.45f
            }
            root.addView(
                fake,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.BOTTOM
                )
            )
        }
        root.setOnClickListener { onPanicOverlayTap() }
        panicOverlay = root
        (window.decorView as ViewGroup).addView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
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
    }

    // ------------------------------------------------------------------ tentang

    private fun showAbout() {
        val msg = "SyBrow\n" +
            "com.sybrow\n" +
            "Versi ${BuildConfigVersion()}\n\n" +
            "github.com/syd2045/SyBrow"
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
        val urls = listOf(
            "market://details?id=com.android.webview",
            "https://play.google.com/store/apps/details?id=com.android.webview"
        )
        for (u in urls) {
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
                        "seperti GitHub bisa tampil rusak karena CSS barunya tidak " +
                        "dikenali engine lama.\n\n" +
                        "Perbarui Android System WebView di Play Store agar " +
                        "tampilan situs normal kembali."
                )
                .setPositiveButton("Perbarui") { _, _ -> openWebViewStore() }
                .setNegativeButton("Nanti", null)
        )
    }

    private fun BuildConfigVersion(): String = try {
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
