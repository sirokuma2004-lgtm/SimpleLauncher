package com.example.simplelauncher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

data class Palette(
    val bg: Color,
    val fg: Color,
    val ink: Color,
    val card: Color,
    val raised: Color,
)

val DarkPalette = Palette(
    bg = Color(0xFF000000),
    fg = Color(0xFFF2F2F2),
    ink = Color.White,
    card = Color(0xFF141414),
    raised = Color(0xFF222222),
)

val LightPalette = Palette(
    bg = Color(0xFFF2F2EF),
    fg = Color(0xFF111111),
    ink = Color.Black,
    card = Color(0xFFE4E4E0),
    raised = Color(0xFFD6D6D2),
)

/** 今のテーマ。値を変えると、色を読んでいる部品がすべて描き直される。 */
object Theme {
    var palette by mutableStateOf(DarkPalette)
}

enum class ThemeMode { DARK, LIGHT }

enum class WallpaperMode(val title: String) {
    DOTS("ドット"),
    SYSTEM("端末の壁紙"),
    PHOTO("写真"),
    SOLID("単色"),
}

data class LauncherSettings(
    val theme: ThemeMode = ThemeMode.DARK,
    /** 文字の倍率。端末の文字サイズ設定にさらに掛ける。 */
    val textScale: Float = 1f,
    val wallpaper: WallpaperMode = WallpaperMode.DOTS,
    /** 写真の壁紙を白黒にするか */
    val wallpaperGray: Boolean = true,
    /** 壁紙の上に重ねる背景色の濃さ（0〜0.9） */
    val wallpaperDim: Float = 0.35f,
    /** アイコンパックのパッケージ名。null なら各アプリのアイコン */
    val iconPack: String? = null,
    /** 天気を出す都市 */
    val city: City? = null,
)

val TEXT_SCALES = listOf(0.85f to "S", 1f to "M", 1.15f to "L", 1.3f to "XL")
