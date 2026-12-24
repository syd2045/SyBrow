package com.sybrow

import android.animation.ObjectAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executor

/**
 * Pengaman aplikasi: PIN 4-6 angka (+ sidik jari bila tersedia), onboarding
 * nama->PIN, kunci otomatis setelah ditinggalkan, dan PIN panik terpisah.
 */
class SecurityKit(
    private val activity: Activity,
    private val store: Store
) {
    private val sp: SharedPreferences =
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mainExecutor = Executor { r -> Handler(Looper.getMainLooper()).post(r) }

    private var overlay: FrameLayout? = null
    private var stoppedAt: Long = 0L
    private var fails: Int = sp.getInt(KEY_FAILS, 0)
    private var lockedUntil: Long = 0L

    /** Di-set MainActivity saat pemilih file/luar sedang terbuka (tenggang kunci). */
    var externalOpen: Boolean = false

    val isLocked: Boolean get() = overlay != null

    val hasPin: Boolean get() = sp.getString(KEY_PIN_HASH, null) != null

    fun onboardDone(): Boolean = sp.getBoolean(KEY_ONBOARDED, false)

    var graceMs: Long
        get() = sp.getLong(KEY_GRACE_MS, 0L)
        set(v) = sp.edit().putLong(KEY_GRACE_MS, v).apply()

    var bioEnabled: Boolean
        get() = sp.getBoolean(KEY_BIO, false)
        set(v) = sp.edit().putBoolean(KEY_BIO, v).apply()

    // ---------- Siklus hidup ----------
    fun onStop() {
        if (stoppedAt == 0L) stoppedAt = System.currentTimeMillis()
    }

    fun onResume() {
        if (!hasPin) return
        if (overlay != null) return
        val away = if (stoppedAt == 0L) Long.MAX_VALUE
        else System.currentTimeMillis() - stoppedAt
        if (away > graceMs && !externalOpen) {
            showLock()
        }
        stoppedAt = 0L
    }

    fun onDestroy() {
        removeOverlay()
    }

    fun lockNow() {
        if (hasPin) showLock()
    }

    fun removeOverlay() {
        val ov = overlay ?: return
        (activity.window.decorView as? ViewGroup)?.removeView(ov)
        overlay = null
    }

    // ---------- PIN ----------
    private fun newSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun hash(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun savePin(pin: String) {
        val salt = newSalt()
        sp.edit()
            .putString(KEY_PIN_SALT, salt)
            .putString(KEY_PIN_HASH, hash(pin, salt))
            .putBoolean(KEY_ONBOARDED, true)
            .apply()
        fails = 0
        sp.edit().putInt(KEY_FAILS, 0).apply()
    }

    private fun checkPin(pin: String): Boolean {
        val salt = sp.getString(KEY_PIN_SALT, null) ?: return false
        val expected = sp.getString(KEY_PIN_HASH, null) ?: return false
        return hash(pin, salt) == expected
    }

    fun clearPin() {
        sp.edit()
            .remove(KEY_PIN_HASH).remove(KEY_PIN_SALT)
            .putInt(KEY_FAILS, 0).putBoolean(KEY_BIO, false)
            .apply()
        fails = 0
        removeOverlay()
    }

    fun hasPanicPin(): Boolean = sp.getString(KEY_PANIC_HASH, null) != null

    fun setPanicPin(pin: String) {
        val salt = newSalt()
        sp.edit()
            .putString(KEY_PANIC_SALT, salt)
            .putString(KEY_PANIC_HASH, hash(pin, salt))
            .apply()
    }

    fun checkPanicPin(pin: String): Boolean {
        val salt = sp.getString(KEY_PANIC_SALT, null) ?: return false
        val expected = sp.getString(KEY_PANIC_HASH, null) ?: return false
        return hash(pin, salt) == expected
    }

    fun clearPanicPin() {
        sp.edit().remove(KEY_PANIC_HASH).remove(KEY_PANIC_SALT).apply()
    }

    // ---------- Biometrik (framework; API 29+) ----------
    fun bioPossible(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val bm = activity.getSystemService(BiometricManager::class.java)
            bm?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    private fun tryBio(onSuccess: () -> Unit) {
        if (!bioPossible()) {
            toast("Sidik jari tidak tersedia di perangkat ini")
            return
        }
        try {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    // Dibatalkan pengguna: tetap di layar kunci PIN.
                }
            }
            // bioPossible() sudah menjamin API 29+.
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle("Buka SyBrow")
                .setSubtitle("Verifikasi sidik jari atau PIN perangkat")
                .setNegativeButton("Gunakan PIN", activity.mainExecutorCompat()) { _, _ -> }
                .build()
            prompt.authenticate(CancellationSignal(), activity.mainExecutorCompat(), callback)
        } catch (_: Exception) {
            toast("Sidik jari tidak tersedia di perangkat ini")
        }
    }

    private fun Context.mainExecutorCompat(): Executor = mainExecutor

    // ---------- Layar kunci ----------
    fun showLock() {
        if (!hasPin || overlay != null || activity.isFinishing) return
        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.parseColor("#0F1115"))
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(36), dp(28), dp(36))
        }
        val title = TextView(activity).apply {
            text = "SyBrow terkunci"
            textSize = 22f
            setTextColor(Color.parseColor("#EDEFF3"))
            gravity = Gravity.CENTER
        }
        val sub = TextView(activity).apply {
            text = "Masukkan PIN"
            textSize = 14f
            setTextColor(Color.parseColor("#9AA1AD"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(18))
        }
        val field = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN"
            setHintTextColor(Color.parseColor("#6B7280"))
            setTextColor(Color.parseColor("#EDEFF3"))
            maxLines = 1
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val error = TextView(activity).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#E5484D"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
            minHeight = dp(18)
        }
        val openBtn = Button(activity).apply {
            text = "Buka SyBrow"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#4F6BED"))
        }
        val bioBtn = Button(activity).apply {
            text = "Gunakan sidik jari"
            visibility = if (bioEnabled && bioPossible()) View.VISIBLE else View.GONE
        }
        box.addView(title)
        box.addView(sub)
        box.addView(field)
        box.addView(error)
        box.addView(openBtn)
        if (bioBtn.visibility == View.VISIBLE) box.addView(bioBtn)

        fun submit() {
            val now = System.currentTimeMillis()
            if (now < lockedUntil) {
                val sec = ((lockedUntil - now + 999) / 1000).toInt()
                error.text = "Terlalu banyak percobaan. Coba lagi dalam $sec detik"
                return
            }
            val pin = field.text.toString().trim()
            if (checkPin(pin)) {
                fails = 0
                sp.edit().putInt(KEY_FAILS, 0).apply()
                removeOverlay()
                stoppedAt = 0L
            } else {
                fails++
                sp.edit().putInt(KEY_FAILS, fails).apply()
                field.text.clear()
                shake(field)
                if (fails >= 5) {
                    lockedUntil = now + 30_000L
                    error.text = "Terlalu banyak percobaan. Coba lagi dalam 30 detik"
                } else {
                    error.text = "PIN salah. Coba lagi."
                }
            }
        }
        openBtn.setOnClickListener { submit() }
        field.setOnEditorActionListener { _, _, _ ->
            submit()
            true
        }
        bioBtn.setOnClickListener { tryBio { removeOverlay(); stoppedAt = 0L } }

        root.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        overlay = root
        (activity.window.decorView as ViewGroup).addView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        field.requestFocus()
        showKb(field)
    }

    // ---------- Dialog sisi keamanan ----------
    private fun shake(view: View) {
        try {
            val anim = ObjectAnimator.ofFloat(view, "translationX", 0f, -18f, 18f, -12f, 12f, 0f)
            anim.duration = 320
            anim.start()
        } catch (_: Exception) {
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun showKb(view: View) {
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKb(view: View) {
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun pinField(): EditText = EditText(activity).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        hint = "4-6 angka"
        maxLines = 1
    }

    /** Minta PIN sekali (verifikasi). onOk dipanggil bila benar. */
    fun askPin(title: String, onOk: () -> Unit, panic: Boolean = false) {
        val field = pinField()
        val builder = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(field)
            .setPositiveButton("Lanjut", null)
            .setNegativeButton("Batal", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = field.text.toString().trim()
                val ok = if (panic) checkPanicPin(pin) else checkPin(pin)
                if (ok) {
                    dialog.dismiss()
                    onOk()
                } else {
                    toast("PIN salah. Coba lagi.")
                    field.text.clear()
                    shake(field)
                }
            }
        }
        dialog.show()
        Guard.style(activity, dialog)
    }

    /** Atur PIN baru (+konfirmasi). onDone setelah tersimpan. */
    fun setPinDialog(onDone: () -> Unit = {}) {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val f1 = pinField().apply { hint = "PIN baru (4-6 angka)" }
        val f2 = pinField().apply { hint = "Konfirmasi PIN" }
        box.addView(f1)
        box.addView(f2)
        val builder = AlertDialog.Builder(activity)
            .setTitle("Atur PIN pengaman")
            .setView(box)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val p1 = f1.text.toString().trim()
                val p2 = f2.text.toString().trim()
                when {
                    p1.length !in 4..6 || !p1.all { it.isDigit() } -> {
                        toast("PIN harus 4 sampai 6 angka")
                        shake(f1)
                    }
                    p1 != p2 -> {
                        toast("PIN tidak cocok. Ketik ulang konfirmasi.")
                        f2.text.clear()
                        shake(f2)
                    }
                    else -> {
                        savePin(p1)
                        dialog.dismiss()
                        toast("PIN disimpan")
                        offerBio { onDone() }
                    }
                }
            }
        }
        dialog.show()
        Guard.style(activity, dialog)
    }

    private fun offerBio(onDone: () -> Unit) {
        if (!bioPossible()) {
            onDone()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Aktifkan sidik jari?")
            .setMessage("Buka aplikasi dengan sidik jari. PIN tetap bisa dipakai sebagai cadangan.")
            .setPositiveButton("Gunakan sidik jari") { _, _ ->
                bioEnabled = true
                onDone()
            }
            .setNegativeButton("Metode lain") { _, _ ->
                bioEnabled = false
                onDone()
            }
            .show().also { Guard.style(activity, it) }
    }

    /** Alur pertama kali: nama -> penjelasan PIN -> atur PIN -> tawaran sidik jari. */
    fun onboarding(onDone: () -> Unit) {
        val nameField = EditText(activity).apply {
            hint = "Namamu"
            setText(store.name)
            maxLines = 1
            setHorizontallyScrolling(false)
        }
        val builder = AlertDialog.Builder(activity)
            .setTitle("Sebelum mulai")
            .setMessage("Siapa namamu? Nama dipakai untuk sambutan di beranda.")
            .setView(nameField)
            .setPositiveButton("Lanjut", null)
            .setNegativeButton("Lewati", null)
            .setCancelable(false)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val nm = nameField.text.toString().trim()
                if (nm.isEmpty()) {
                    toast("Isi nama dulu")
                    shake(nameField)
                    return@setOnClickListener
                }
                store.name = nm
                dialog.dismiss()
                toast("Nama disimpan. Buka beranda untuk melihatnya.")
                stepNote(onDone)
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                sp.edit().putBoolean(KEY_ONBOARDED, true).apply()
                dialog.dismiss()
                onDone()
            }
        }
        dialog.show()
        Guard.style(activity, dialog)
        nameField.requestFocus()
        showKb(nameField)
    }

    private fun stepNote(onDone: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle("Atur PIN pengaman")
            .setMessage("4 sampai 6 angka. PIN diminta setiap aplikasi dibuka kembali. Boleh dilewati.")
            .setPositiveButton("Buat PIN pengaman") { _, _ ->
                setPinDialog { onDone() }
            }
            .setNegativeButton("Lewati, tanpa pengaman") { _, _ ->
                sp.edit().putBoolean(KEY_ONBOARDED, true).apply()
                onDone()
            }
            .setCancelable(false)
            .show().also { Guard.style(activity, it) }
    }

    fun graceLabel(): String = when (graceMs) {
        0L -> "Segera"
        60_000L -> "1 menit"
        300_000L -> "5 menit"
        900_000L -> "15 menit"
        else -> "${graceMs / 60000} menit"
    }

    private fun graceDialog() {
        val options = arrayOf("Segera", "1 menit", "5 menit", "15 menit")
        val values = longArrayOf(0L, 60_000L, 300_000L, 900_000L)
        val current = values.indexOf(graceMs).coerceAtLeast(0)
        AlertDialog.Builder(activity)
            .setTitle("Kunci otomatis setelah ditinggalkan")
            .setSingleChoiceItems(options, current) { dialog, which ->
                graceMs = values[which]
                dialog.dismiss()
                toast("Kunci otomatis: ${options[which]}")
            }
            .setNegativeButton("Batal", null)
            .show().also { Guard.style(activity, it) }
    }

    /** Menu pengaturan keamanan yang dipanggil dari Pengaturan utama. */
    fun settings(onChanged: () -> Unit) {
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        if (hasPin) {
            items.add("Ubah PIN")
            actions.add {
                askPin("Masukkan PIN saat ini", onOk = { setPinDialog { onChanged() } })
            }
            items.add("Matikan pengaman")
            actions.add {
                askPin("Masukkan PIN saat ini", onOk = {
                    clearPin()
                    sp.edit().putBoolean(KEY_ONBOARDED, true).apply()
                    toast("Pengaman dimatikan")
                    onChanged()
                })
            }
        } else {
            items.add("Atur PIN pengaman")
            actions.add { setPinDialog { onChanged() } }
        }
        items.add("Kunci otomatis: ${graceLabel()}")
        actions.add { graceDialog(); onChanged() }
        items.add("Sidik jari: ${if (bioEnabled && bioPossible()) "Aktif" else "Nonaktif"}")
        actions.add {
            if (!bioPossible()) {
                toast("Sidik jari tidak tersedia di perangkat ini")
            } else if (!hasPin) {
                toast("Atur PIN dulu untuk memakai sidik jari")
            } else {
                bioEnabled = !bioEnabled
                toast("Sidik jari: ${if (bioEnabled) "Aktif" else "Nonaktif"}")
                onChanged()
            }
        }
        AlertDialog.Builder(activity)
            .setTitle("Pengaman")
            .setItems(items.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
            }
            .setPositiveButton("Tutup", null)
            .show().also { Guard.style(activity, it) }
    }

    companion object {
        private const val PREFS = "sybrow_security"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PANIC_HASH = "panic_hash"
        private const val KEY_PANIC_SALT = "panic_salt"
        private const val KEY_ONBOARDED = "onboarded"
        private const val KEY_GRACE_MS = "grace_ms"
        private const val KEY_BIO = "bio_enabled"
        private const val KEY_FAILS = "pin_fails"
    }
}
