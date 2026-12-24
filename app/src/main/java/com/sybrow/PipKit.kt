package com.sybrow

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational

/** Picture-in-Picture: tombol Putar/Jeda pada jendela PiP + receiver aksinya. */
object PipKit {

    const val ACTION_TOGGLE = "com.sybrow.PIP_TOGGLE"
    const val ACTION_SYNC = "com.sybrow.PIP_SYNC"
    private const val RC_TOGGLE = 7101
    private const val RC_SYNC = 7102

    private var receiver: BroadcastReceiver? = null

    fun register(activity: Activity, onToggle: () -> Unit, onSync: () -> Unit) {
        unregister(activity)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    ACTION_TOGGLE -> onToggle()
                    ACTION_SYNC -> onSync()
                }
            }
        }
        receiver = r
        val filter = IntentFilter().apply {
            addAction(ACTION_TOGGLE)
            addAction(ACTION_SYNC)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            activity.registerReceiver(r, filter)
        }
    }

    fun unregister(context: Context) {
        receiver?.let {
            try {
                context.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        receiver = null
    }

    private fun pendingIntent(context: Context, action: String, rc: Int): PendingIntent {
        val intent = Intent(action).setPackage(context.packageName)
        return PendingIntent.getBroadcast(
            context, rc, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun actions(context: Context, playing: Boolean): List<RemoteAction> {
        val (iconRes, label) = if (playing) {
            R.drawable.ic_pip_pause to "Jeda"
        } else {
            R.drawable.ic_pip_play to "Putar"
        }
        return listOf(
            RemoteAction(
                Icon.createWithResource(context, iconRes),
                label,
                label,
                pendingIntent(context, ACTION_TOGGLE, RC_TOGGLE)
            ),
            RemoteAction(
                Icon.createWithResource(context, R.drawable.ic_pip_play),
                "Segarkan",
                "Segarkan",
                pendingIntent(context, ACTION_SYNC, RC_SYNC)
            )
        )
    }

    fun params(context: Context, playing: Boolean, ratioW: Int = 16, ratioH: Int = 9): PictureInPictureParams {
        val w = ratioW.coerceIn(1, 100)
        val h = ratioH.coerceIn(1, 100)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(w, h))
            .setActions(actions(context, playing))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                builder.setAutoEnterEnabled(false)
            } catch (_: Exception) {
            }
        }
        return builder.build()
    }
}
