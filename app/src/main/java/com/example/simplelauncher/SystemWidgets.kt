package com.example.simplelauncher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val WIDGET_HOST_ID = 1024

/** Android 標準のウィジェットを置くための土台。MainActivity が用意する。 */
val LocalWidgetHost = staticCompositionLocalOf<AppWidgetHost> { error("AppWidgetHost not provided") }

private val grayPaint = Paint().apply {
    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
}

/** 置いたウィジェットを表示する。見た目をそろえるため白黒にする。 */
@Composable
fun HostedWidget(appWidgetId: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val host = LocalWidgetHost.current
    val info = remember(appWidgetId) { AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId) }
    if (info == null) {
        Box(modifier.background(Card, RoundedCornerShape(18.dp)).padding(12.dp)) { Label("widget unavailable") }
        return
    }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(18.dp))) {
        val w = maxWidth.value
        val h = maxHeight.value
        AndroidView(
            factory = { ctx ->
                host.createView(ctx, appWidgetId, info).apply {
                    setPadding(0, 0, 0, 0)
                    setLayerType(View.LAYER_TYPE_HARDWARE, grayPaint)
                }
            },
            update = { v ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    v.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h)))
                } else {
                    @Suppress("DEPRECATION")
                    v.updateAppWidgetSize(null, w.toInt(), h.toInt(), w.toInt(), h.toInt())
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private data class ProviderItem(val info: AppWidgetProviderInfo, val app: String, val label: String)

/** インストール済みのウィジェットを選ぶ画面。 */
@Composable
fun WidgetPicker(onPick: (AppWidgetProviderInfo) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val items by produceState<List<ProviderItem>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            AppWidgetManager.getInstance(context).installedProviders.map { info ->
                val app = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
                }.getOrDefault(info.provider.packageName)
                ProviderItem(info, app, info.loadLabel(pm) ?: app)
            }.sortedWith(compareBy({ it.app.lowercase() }, { it.label.lowercase() }))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg.copy(alpha = 0.75f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() }
            .systemBarsPadding()
            .padding(16.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(26.dp))
                .background(Card)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Accent, CircleShape))
                Spacer(Modifier.width(8.dp))
                Label("android widgets · ${items.size}", color = Fg)
            }
            Spacer(Modifier.height(16.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(items, key = { it.info.provider.flattenToString() }) { item ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(item.info) }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                    ) {
                        Label(item.app)
                        Text(item.label, color = Fg, fontSize = 15.sp)
                    }
                }
            }
        }
    }
}
