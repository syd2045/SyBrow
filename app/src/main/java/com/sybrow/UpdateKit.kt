package com.sybrow

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Cek pembaruan dari GitHub Releases (syd2045/SyBrow) dan pasang via PackageInstaller. */
object UpdateKit {

    private const val API_URL =
        "https://api.github.com/repos/syd2045/SyBrow/releases/latest"
    private const val RELEASES_PAGE =
        "https://github.com/syd2045/SyBrow/releases"
    private const val PREFS = "sybrow_update"
    private const val KEY_SKIPPED = "skipped_version"

    data class Info(
        val version: String,
        val body: String,
        val apkUrl: String,
        val releaseUrl: String
    )

    fun curVersion(activity: Activity): String = try {
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        info.versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    /** Bandingkan versi a > b secara numerik per komponen (abaikan awalan 'v'). */
    fun newer(a: String, b: String): Boolean {
        val pa = parts(a)
        val pb = parts(b)
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '_', '+')
            .map { s -> s.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /** Cek rilis terbaru di latar belakang saat aplikasi dibuka atau lewat pengaturan. */
    fun check(
        activity: Activity,
        manual: Boolean = false,
        onAvailable: ((Info) -> Unit)? = null
    ) {
        Thread {
            var info: Info? = null
            var error = false
            try {
                val conn = URL(API_URL).openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "SyBrow")
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                val tag = root.optString("tag_name").removePrefix("v").removePrefix("V")
                var apkUrl = ""
                val assets = root.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name")
                        val u = a.optString("browser_download_url")
                        if (u.isNotBlank() && (name.endsWith(".apk", true) || u.endsWith(".apk"))) {
                            apkUrl = u
                            break
                        }
                    }
                }
                if (tag.isNotBlank()) {
                    info = Info(
                        version = tag,
                        body = root.optString("body"),
                        apkUrl = apkUrl,
                        releaseUrl = root.optString("html_url")
                            .ifBlank { "$RELEASES_PAGE/tag/v$tag" }
                    )
                }
            } catch (_: Exception) {
                error = true
            }

            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                val cur = curVersion(activity)
                val found = info
                when {
                    error || found == null -> if (manual) {
                        Toast.makeText(activity, "Tidak bisa memeriksa pembaruan", Toast.LENGTH_SHORT).show()
                    }
                    newer(found.version, cur) -> {
                        val skipped = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .getString(KEY_SKIPPED, "") ?: ""
                        if (skipped == found.version && !manual) {
                            // Versi ini pernah dilewati: tidak diganggu lagi.
                        } else if (onAvailable != null) {
                            onAvailable(found)
                        } else {
                            showDialog(activity, cur, found)
                        }
                    }
                    else -> if (manual) {
                        Toast.makeText(
                            activity,
                            "SyBrow sudah versi terbaru ($cur)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }.start()
    }

    fun skipVersion(activity: Activity, version: String) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SKIPPED, version).apply()
    }

    /** Dialog cadangan bila pemanggil tidak menyediakan banner sendiri. */
    private fun showDialog(activity: Activity, cur: String, info: Info) {
        val msg = StringBuilder()
        msg.append("Pembaruan tersedia: ${info.version}\n")
        msg.append("Versi terpasang: $cur\n")
        if (info.body.isNotBlank()) {
            msg.append("\n").append(info.body.trim())
        }
        AlertDialog.Builder(activity)
            .setTitle("Pembaruan tersedia")
            .setMessage(msg.toString())
            .setPositiveButton("Perbarui") { _, _ -> beginUpdate(activity, info) }
            .setNegativeButton("Lewati versi ini") { _, _ -> skipVersion(activity, info.version) }
            .setNeutralButton("Nanti", null)
            .show()
    }

    fun beginUpdate(activity: Activity, info: Info) {
        if (info.apkUrl.isNotBlank()) {
            startUpdate(activity, info.version, info.apkUrl)
        } else {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
        }
    }

    private fun canInstall(activity: Activity): Boolean =
        Build.VERSION.SDK_INT < 26 || activity.packageManager.canRequestPackageInstalls()

    private fun askInstallPermission(activity: Activity) {
        AlertDialog.Builder(activity)
            .setTitle("Izin memasang update")
            .setMessage(
                "SyBrow perlu izin memasang pembaruan dari dalam aplikasi. " +
                    "Aktifkan pada halaman berikut, lalu kembali dan ketuk Perbarui lagi."
            )
            .setPositiveButton("Buka Pengaturan") { _, _ ->
                try {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.packageName)
                    )
                    activity.startActivity(intent)
                } catch (_: Exception) {
                    try {
                        activity.startActivity(Intent(Settings.ACTION_SETTINGS))
                    } catch (_: Exception) {
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Unduh ke cache privat dengan progress, lalu pasang via PackageInstaller. */
    private fun startUpdate(activity: Activity, tag: String, url: String) {
        if (!canInstall(activity)) {
            askInstallPermission(activity)
            return
        }
        val density = activity.resources.displayMetrics.density
        val label = TextView(activity).apply {
            text = "Mengunduh pembaruan $tag…"
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * density).toInt(), (8 * density).toInt(), (24 * density).toInt(), (8 * density).toInt())
            addView(label)
            addView(progress)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Memperbarui SyBrow")
            .setView(box)
            .setCancelable(false)
            .create()
        dialog.show()

        val handler = Handler(Looper.getMainLooper())
        Thread {
            var file: File? = null
            var errorMsg: String? = null
            try {
                val dir = File(activity.cacheDir, "update").apply { mkdirs() }
                file = File(dir, "SyBrow-$tag.apk")
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", "SyBrow")
                conn.connectTimeout = 30000
                conn.readTimeout = 60000
                val total = conn.contentLength.toLong()
                var downloaded = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(file).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var n: Int
                        while (input.read(buf).also { n = it } > 0) {
                            out.write(buf, 0, n)
                            done += n
                            downloaded = done
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                                handler.post {
                                    if (dialog.isShowing) {
                                        progress.progress = pct
                                        label.text = "Mengunduh pembaruan $tag… $pct%"
                                    }
                                }
                            }
                        }
                        out.flush()
                    }
                }
                if (file.length() == 0L) {
                    errorMsg = "Berkas unduhan kosong"
                } else if (total > 0 && downloaded != total) {
                    // Koneksi putus di tengah: stream selesai tanpa exception
                    // tetapi berkas terpotong -> jangan dipasang, ulangi via fallback.
                    errorMsg = "Unduhan tidak lengkap"
                }
            } catch (e: Exception) {
                errorMsg = e.message
            }
            val f = file
            val err = errorMsg
            handler.post {
                if (dialog.isShowing) dialog.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (err != null || f == null || !f.exists() || f.length() == 0L) {
                    Toast.makeText(activity, "Gagal mengunduh pembaruan", Toast.LENGTH_SHORT).show()
                    downloadFallback(activity, tag, url)
                } else {
                    installApk(activity, f, tag, url)
                }
            }
        }.start()
    }

    private fun installApk(activity: Activity, apk: File, tag: String, url: String) {
        try {
            val installer = activity.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            if (Build.VERSION.SDK_INT >= 29) {
                params.setAppPackageName(activity.packageName)
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val receiverIntent = Intent(activity, InstallReceiver::class.java)
                // Wajib MUTABLE: PackageInstaller mengisi status dan dialog konfirmasi
                // ke dalam intent ini. Dengan IMMUTABLE keduanya hilang.
                var flags = PendingIntent.FLAG_UPDATE_CURRENT
                if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
                val pending = PendingIntent.getBroadcast(activity, sessionId, receiverIntent, flags)
                session.commit(pending.intentSender)
            }
            Toast.makeText(activity, "Memasang pembaruan…", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            downloadFallback(activity, tag, url)
        }
    }

    /** Cadangan lama: unduh lewat DownloadManager bila pemasangan sesi gagal. */
    private fun downloadFallback(activity: Activity, tag: String, url: String) {
        try {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle("SyBrow-$tag.apk")
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, "SyBrow-$tag.apk"
                )
            }
            val dm = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            Toast.makeText(
                activity,
                "Mengunduh pembaruan. Setelah selesai, ketuk notifikasinya untuk memasang.",
                Toast.LENGTH_LONG
            ).show()
        } catch (_: Exception) {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE)))
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE
        )
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                try {
                    confirm!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm)
                } catch (_: Exception) {
                    Toast.makeText(context, "Tidak bisa membuka konfirmasi pemasangan", Toast.LENGTH_LONG).show()
                    cleanup(context)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(context, "SyBrow berhasil diperbarui", Toast.LENGTH_SHORT).show()
                cleanup(context)
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                val reason = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Pemasangan dibatalkan"
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "Pemasangan diblokir perangkat"
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Penyimpanan tidak cukup"
                    PackageInstaller.STATUS_FAILURE_CONFLICT ->
                        "Tanda tangan APK berbeda dengan yang terpasang"
                    else -> "Gagal memasang pembaruan"
                }
                Toast.makeText(
                    context,
                    if (msg.isBlank()) reason else "$reason\n$msg",
                    Toast.LENGTH_LONG
                ).show()
                cleanup(context)
            }
        }
    }

    private fun cleanup(context: Context) {
        try {
            File(context.cacheDir, "update").listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }
}
