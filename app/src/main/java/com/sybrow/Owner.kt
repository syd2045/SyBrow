package com.sybrow

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import java.security.MessageDigest

/** Info pemilik, sidik jari sertifikat (penandatangan), dan traktir kopi. */
object Owner {

    const val OWNER_META = "com.sybrow.owner"
    const val BCA_NUMBER = "7150649981"
    const val SHOPEE_NUMBER = "6289504006000"
    const val COFFEE_TEXT =
        "Mari dukung SyBrow untuk terus berkarya. Traktir kopi biar nggak ngantuk, hehe"

    fun ownerName(context: Context): String {
        return try {
            val info = context.packageManager.getApplicationInfo(
                context.packageName, PackageManager.GET_META_DATA
            )
            info.metaData?.getString(OWNER_META) ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    /** SHA-256 sertifikat penandatangan, format AA:BB:... */
    fun fingerprint(context: Context): String {
        return try {
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getPackageInfo(
                    context.packageName, PackageManager.GET_SIGNING_CERTIFICATES
                )
                info.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
                    ?: info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getPackageInfo(
                    context.packageName, PackageManager.GET_SIGNATURES
                )
                info.signatures?.firstOrNull()?.toByteArray()
            }
            if (certBytes == null) return ""
            val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        } catch (_: Exception) {
            ""
        }
    }

    fun loadQr(context: Context, asset: String) = try {
        context.assets.open(asset).use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) {
        null
    }

    fun copyText(activity: Activity, label: String, text: String) {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(activity, "$label disalin: $text", Toast.LENGTH_SHORT).show()
    }

    fun copyNumber(activity: Activity, number: String) {
        copyText(activity, "Nomor", number)
    }
}
