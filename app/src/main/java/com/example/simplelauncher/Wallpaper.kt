package com.example.simplelauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Wallpaper {
    private fun file(context: Context) = File(context.filesDir, "wallpaper.jpg")

    /** 選んだ写真を、画面に合う大きさに縮めてアプリ内に保存する。 */
    fun importPhoto(context: Context, uri: Uri): Boolean = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val target = maxOf(context.resources.displayMetrics.widthPixels, context.resources.displayMetrics.heightPixels)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false
        file(context).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        true
    }.getOrDefault(false)

    fun load(context: Context): ImageBitmap? = runCatching {
        val f = file(context)
        if (!f.exists()) null else BitmapFactory.decodeFile(f.path)?.asImageBitmap()
    }.getOrNull()
}

private val GrayFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** 設定に合わせて背景を描く。端末の壁紙はウィンドウの後ろに透けて見える。 */
@Composable
fun WallpaperLayer(settings: LauncherSettings, version: Int) {
    val context = LocalContext.current
    when (settings.wallpaper) {
        WallpaperMode.DOTS -> Box(Modifier.fillMaxSize().background(Bg)) {
            HalftoneBackground(Modifier.fillMaxSize())
        }
        WallpaperMode.SOLID -> Box(Modifier.fillMaxSize().background(Bg))
        WallpaperMode.SYSTEM -> Box(Modifier.fillMaxSize().background(Bg.copy(alpha = settings.wallpaperDim)))
        WallpaperMode.PHOTO -> {
            val photo by produceState<ImageBitmap?>(null, version) {
                value = withContext(Dispatchers.IO) { Wallpaper.load(context) }
            }
            Box(Modifier.fillMaxSize().background(Bg)) {
                photo?.let {
                    Image(
                        it, contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (settings.wallpaperGray) GrayFilter else null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(Modifier.fillMaxSize().background(Bg.copy(alpha = settings.wallpaperDim)))
            }
        }
    }
}
