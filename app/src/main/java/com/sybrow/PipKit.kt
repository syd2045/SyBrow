package com.sybrow

import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational

/** Picture-in-Picture otomatis saat meninggalkan aplikasi saat video diputar. */
object PipKit {

    fun params(playing: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                builder.setAutoEnterEnabled(playing)
            } catch (_: Exception) {
            }
        }
        return builder.build()
    }
}
