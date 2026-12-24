package com.sybrow

import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.widget.Toast

/** Penjaga navigasi: tanya dulu sebelum membuka aplikasi lain / popup tab baru. */
object Guard {

    fun site(url: String?): String = try {
        Uri.parse(url ?: "").host ?: (url ?: "")
    } catch (_: Exception) {
        url ?: ""
    }

    fun toast(activity: Activity, msg: String) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
    }

    fun style(activity: Activity, d: AlertDialog) {
        // Background dialog dibiarkan dari tema platform agar warna teks selalu
        // kontras dengan background-nya di mode gelap/terang sistem mana pun.
        @Suppress("UNUSED_PARAMETER")
        val unusedActivity = activity
        @Suppress("UNUSED_PARAMETER")
        val unusedDialog = d
    }

    /** Minta izin membuka aplikasi lain dari halaman web. */
    fun askApp(activity: Activity, url: String, onAllow: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle("Buka aplikasi lain?")
            .setMessage("Halaman ini ingin membuka aplikasi lain.\n\n${host0(url)}")
            .setPositiveButton("Buka") { _, _ -> onAllow() }
            .setNegativeButton("Batal", null)
            .show().also { style(activity, it) }
    }

    private fun host0(url: String): String = site(url)

    /** Minta izin untuk popup/window.open dari situs. */
    fun askPopup(activity: Activity, url: String, onAllow: () -> Unit, onBlock: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle("Situs membuka tab baru")
            .setMessage("${host0(url)}\n\nIzinkan membuka tab baru?")
            .setPositiveButton("Buka") { _, _ -> onAllow() }
            .setNegativeButton("Blokir") { _, _ -> onBlock() }
            .show().also { style(activity, it) }
    }

    fun note(activity: Activity, msg: String) = toast(activity, msg)
}
