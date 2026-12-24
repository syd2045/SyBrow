package com.sybrow

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Cek pembaruan dari GitHub Releases (syd2045/SyBrow). */
object UpdateKit {

    private const val API_URL =
        "https://api.github.com/repos/syd2045/SyBrow/releases/latest"
    private const val RELEASES_PAGE =
        "https://github.com/syd2045/SyBrow/releases"
    private const val PREFS = "sybrow_update"
    private const val KEY_SKIPPED = "skipped_version"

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

    fun check(activity: Activity, manual: Boolean = false) {
        Thread {
            var tag = ""
            var body = ""
            var apkUrl = ""
            var error = false
            try {
                val conn = URL(API_URL).openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "SyBrow")
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                tag = root.optString("tag_name").removePrefix("v").removePrefix("V")
                body = root.optString("body")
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
            } catch (_: Exception) {
                error = true
            }

            Handler(Looper.getMainLooper()).post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                val cur = curVersion(activity)
                when {
                    error -> if (manual) {
                        Toast.makeText(activity, "Tidak bisa memeriksa pembaruan", Toast.LENGTH_SHORT).show()
                    }
                    tag.isBlank() -> if (manual) {
                        Toast.makeText(activity, "Tidak bisa memeriksa pembaruan", Toast.LENGTH_SHORT).show()
                    }
                    newer(tag, cur) -> {
                        val skipped = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .getString(KEY_SKIPPED, "") ?: ""
                        if (skipped == tag && !manual) {
                            // Versi ini pernah dilewati: tidak diganggu lagi.
                        } else {
                            show(activity, cur, tag, body, apkUrl)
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

    private fun show(activity: Activity, cur: String, tag: String, body: String, apkUrl: String) {
        val msg = StringBuilder()
        msg.append("Pembaruan tersedia: $tag\n")
        msg.append("Versi terpasang: $cur\n")
        val cleanBody = body.trim()
        if (cleanBody.isNotBlank()) {
            msg.append("\n")
            msg.append(cleanBody.take(600))
        }
        AlertDialog.Builder(activity)
            .setTitle("Pembaruan tersedia")
            .setMessage(msg.toString())
            .setPositiveButton("Unduh") { _, _ ->
                if (apkUrl.isNotBlank()) {
                    download(activity, tag, apkUrl)
                } else {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE)))
                }
            }
            .setNegativeButton("Lewati versi ini") { _, _ ->
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_SKIPPED, tag).apply()
            }
            .setNeutralButton("Nanti", null)
            .show()
    }

    fun download(activity: Activity, tag: String, url: String) {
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
