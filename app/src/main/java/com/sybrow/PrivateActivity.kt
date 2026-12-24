package com.sybrow

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebStorage
import java.io.File

/**
 * Jendela privat: proses terpisah ":priv" dengan taskAffinity sendiri.
 * Semua tab privat, cache terisolasi, dan data dihapus saat jendela ditutup.
 */
class PrivateActivity : MainActivity() {

    override fun isPrivMode(): Boolean = true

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
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (_: Exception) {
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
