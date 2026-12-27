package com.sybrow

import android.graphics.Color

/** Satu sumber warna untuk toolbar, sheet, layar kunci, dan halaman lokal. */
data class Palette(
    val toolbar: Int,
    val omnibox: Int,
    val fg: Int,
    val icon: Int,
    val muted: Int,
    val hint: Int,
    val line: Int,
    val accent: Int,
    val onAccent: Int,
    val sheet: Int,
    val danger: Int
) {
    companion object {
        fun of(dark: Boolean): Palette {
            fun c(light: String, night: String) = Color.parseColor(if (dark) night else light)
            return Palette(
                toolbar = c("#FFFFFF", "#202124"),
                omnibox = c("#F1F3F4", "#303134"),
                fg = c("#202124", "#E8EAED"),
                icon = c("#5F6368", "#E8EAED"),
                muted = c("#5F6368", "#9AA0A6"),
                hint = c("#5F6368", "#9AA0A6"),
                line = c("#DADCE0", "#3C4043"),
                accent = c("#1A73E8", "#8AB4F8"),
                onAccent = c("#FFFFFF", "#202124"),
                sheet = c("#FFFFFF", "#292A2D"),
                danger = c("#D93025", "#F28B82")
            )
        }
    }
}
