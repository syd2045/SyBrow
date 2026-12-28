package com.sybrow

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import java.io.File

/**
 * Jendela privat: proses terpisah ":priv" dengan taskAffinity sendiri.
 * Semua tab privat, cache terisolasi, dan data dihapus saat jendela ditutup.
 */
class PrivateActivity : MainActivity() {

    override fun isPrivMode(): Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        // Wajib sebelum WebView pertama kali dibuat: proses ":priv" tidak boleh
        // berbagi data directory WebView dengan proses utama (crbug.com/558377).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix("priv")
            } catch (_: Exception) {
            }
        }
        super.onCreate(savedInstanceState)
    }

    override fun getCacheDir(): File {
        val privDir = File(super.getCacheDir(), "priv-cache")
        if (!privDir.exists()) privDir.mkdirs()
        return privDir
    }

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        super.getSharedPreferences("priv_$name", mode)

    override fun onDestroy() {
        super.onDestroy()
        wipe()
    }

    private fun wipe() {
        // Di bawah Android 9 penyimpanan WebView dipakai bersama proses utama,
        // jadi menghapusnya akan ikut menghapus login di tab biasa.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            } catch (_: Exception) {
            }
            try {
                WebStorage.getInstance().deleteAllData()
            } catch (_: Exception) {
            }
        }
        try {
            val dir = File(super.getCacheDir(), "priv-cache")
            dir.listFiles()?.forEach { it.deleteRecursively() }
        } catch (_: Exception) {
        }
    }

    companion object {
        const val EXTRA_URL = "url"
        val HASH = PrivateActivity::class.java.hashCode()
    }
}
