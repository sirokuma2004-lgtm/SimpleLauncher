package com.example.simplelauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPanel(
    settings: LauncherSettings,
    actions: LauncherActions,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val packs by produceState<List<IconPackInfo>>(emptyList()) {
        value = withContext(Dispatchers.IO) { installedIconPacks(context) }
    }
    fun update(f: (LauncherSettings) -> LauncherSettings) = actions.updateSettings(f)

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
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Accent, CircleShape))
                Spacer(Modifier.width(8.dp))
                Label("settings", color = Fg)
                Spacer(Modifier.weight(1f))
                Option("close", selected = true, onClick = onClose)
            }

            Section("theme") {
                Option("dark", settings.theme == ThemeMode.DARK) { update { it.copy(theme = ThemeMode.DARK) } }
                Option("light", settings.theme == ThemeMode.LIGHT) { update { it.copy(theme = ThemeMode.LIGHT) } }
            }

            Section("text size") {
                TEXT_SCALES.forEach { (scale, name) ->
                    Option(name, settings.textScale == scale) { update { it.copy(textScale = scale) } }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Section("wallpaper") {
                    WallpaperMode.entries.forEach { mode ->
                        Option(mode.title, settings.wallpaper == mode) {
                            if (mode == WallpaperMode.PHOTO) actions.pickWallpaper()
                            else update { it.copy(wallpaper = mode) }
                        }
                    }
                }
                if (settings.wallpaper == WallpaperMode.PHOTO) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Option("写真を選び直す", false) { actions.pickWallpaper() }
                        Option("白黒", settings.wallpaperGray) { update { it.copy(wallpaperGray = !it.wallpaperGray) } }
                    }
                }
                if (settings.wallpaper == WallpaperMode.SYSTEM) {
                    Label("端末の壁紙は Android の設定で変えます。白黒にはできません")
                }
                if (settings.wallpaper == WallpaperMode.PHOTO || settings.wallpaper == WallpaperMode.SYSTEM) {
                    Label("dim · ${(settings.wallpaperDim * 100).toInt()}%")
                    Slider(
                        value = settings.wallpaperDim,
                        onValueChange = { v -> update { it.copy(wallpaperDim = v) } },
                        valueRange = 0f..0.9f,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Fg,
                            inactiveTrackColor = Ink.copy(alpha = 0.15f),
                        ),
                    )
                }
            }

            WeatherSection(settings.city) { city -> update { it.copy(city = city) } }

            Section("icon pack") {
                Option("none", settings.iconPack == null) { update { it.copy(iconPack = null) } }
                packs.forEach { p ->
                    Option(p.label, settings.iconPack == p.packageName) { update { it.copy(iconPack = p.packageName) } }
                }
            }
            if (packs.isEmpty()) Label("アイコンパックが見つかりません。Play ストアから入れると、ここに出ます")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Label(title)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) { content() }
    }
}

@Composable
private fun Option(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text.uppercase(Locale.getDefault()),
        color = if (selected) Bg else Fg,
        fontFamily = Mono, fontSize = 11.sp, letterSpacing = 1.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Fg else Color.Transparent)
            .border(1.dp, if (selected) Fg else Ink.copy(alpha = 0.2f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeatherSection(current: City?, onSelect: (City) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<City>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun search() {
        if (query.isBlank()) return
        searching = true
        scope.launch {
            results = withContext(Dispatchers.IO) { WeatherApi.searchCity(query) }
            searching = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Label("weather · ${current?.let { "${it.name}（${it.detail}）" } ?: "未設定"}")
        Row(
            Modifier
                .fillMaxWidth()
                .background(Bg, RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = Fg, fontSize = 14.sp, fontFamily = Mono),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) Text("都市名（例：横浜）", color = Dim, fontSize = 14.sp)
                        inner()
                    }
                },
            )
            Option(if (searching) "…" else "search", false) { search() }
        }
        if (results.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                results.forEach { c ->
                    Option("${c.name} · ${c.detail}", c == current) { onSelect(c); results = emptyList(); query = "" }
                }
            }
        }
    }
}
