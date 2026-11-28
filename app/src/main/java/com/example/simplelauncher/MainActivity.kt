package com.example.simplelauncher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var repo: AppRepository
    private lateinit var store: HomeStore

    private val apps = mutableStateOf<List<AppEntry>>(emptyList())
    private val favorites = mutableStateOf<List<String>>(emptyList())
    private val dock = mutableStateOf<List<String?>>(List(DOCK_SIZE) { null })
    private val dockMode = mutableStateOf(DockMode.ICON)
    private val labels = mutableStateOf<Map<String, String>>(emptyMap())
    private val hidden = mutableStateOf<Set<String>>(emptySet())
    private val settings = mutableStateOf(LauncherSettings())
    private val wallpaperVersion = mutableStateOf(0)
    private val pendingWidget = mutableStateOf<Int?>(null)

    private val widgetHost by lazy { AppWidgetHost(applicationContext, WIDGET_HOST_ID) }
    private var addingId = -1
    private var addingInfo: AppWidgetProviderInfo? = null

    /** 写真の壁紙を選ぶ。写真の選択画面を使うので、権限は要らない。 */
    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Wallpaper.importPhoto(this@MainActivity, uri) }
            if (ok) {
                wallpaperVersion.value++
                updateSettings { it.copy(wallpaper = WallpaperMode.PHOTO) }
            } else {
                toast("画像を読み込めませんでした")
            }
        }
    }

    /** ホームボタンが押されるたびに増える。一覧や編集モードを閉じる合図に使う。 */
    private val homePressed = mutableStateOf(0)

    private val actions by lazy {
        LauncherActions(
            launch = repo::launch,
            appInfo = repo::openAppInfo,
            toggleFavorite = ::toggleFavorite,
            toggleDock = ::toggleDock,
            rename = ::rename,
            setDockMode = { dockMode.value = it; store.saveDockMode(it) },
            toggleHidden = { app ->
                val next = if (app.key in hidden.value) hidden.value - app.key else hidden.value + app.key
                hidden.value = next
                store.saveHidden(next)
            },
            updateSettings = ::updateSettings,
            addSystemWidget = ::addSystemWidget,
            consumePendingWidget = { pendingWidget.value = null },
            deleteSystemWidget = { id -> runCatching { widgetHost.deleteAppWidgetId(id) } },
            pickWallpaper = {
                wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        repo = AppRepository(this)
        store = HomeStore(this)
        favorites.value = repo.loadFavorites()
        dock.value = store.loadDock()
        dockMode.value = store.loadDockMode()
        labels.value = store.loadLabels()
        hidden.value = store.loadHidden()
        settings.value = store.loadSettings()
        Theme.palette = paletteOf(settings.value)

        setContent {
            val s = settings.value
            val light = s.theme == ThemeMode.LIGHT
            val view = LocalView.current
            SideEffect {
                // ライトのときはステータスバーの文字を黒に
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
            val base = LocalDensity.current
            val scheme = if (light) lightColorScheme(primary = Accent, surface = Card)
            else darkColorScheme(primary = Accent, surface = Card)
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, base.fontScale * s.textScale),
                LocalWidgetHost provides widgetHost,
            ) {
            MaterialTheme(colorScheme = scheme) {
                LauncherScreen(
                    data = LauncherData(
                        apps.value, favorites.value, dock.value, dockMode.value, labels.value, hidden.value,
                        s, wallpaperVersion.value, pendingWidget.value,
                    ),
                    homePressed = homePressed.value,
                    repo = repo,
                    store = store,
                    actions = actions,
                )
            }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                repo.setIconPack(settings.value.iconPack)
                repo.loadApps()
            }
            apps.value = list
            // スクロール中にアイコンを作らずに済むよう、先に用意しておく
            withContext(Dispatchers.IO) { repo.preloadIcons(list) }
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching { widgetHost.startListening() }
    }

    override fun onStop() {
        super.onStop()
        runCatching { widgetHost.stopListening() }
    }

    /* ---- Android ウィジェットの追加：許可 → 設定画面 → 配置 ---- */

    private fun addSystemWidget(info: AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        addingId = id
        addingInfo = info
        if (AppWidgetManager.getInstance(this).bindAppWidgetIdIfAllowed(id, info.provider)) {
            configureOrFinish()
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_BIND)
        }
    }

    private fun configureOrFinish() {
        val info = addingInfo ?: return cancelAdd()
        if (info.configure == null) return finishAdd()
        try {
            widgetHost.startAppWidgetConfigureActivityForResult(this, addingId, 0, REQ_CONFIGURE, null)
        } catch (e: Exception) {
            finishAdd()
        }
    }

    private fun finishAdd() {
        pendingWidget.value = addingId
        addingInfo = null
    }

    private fun cancelAdd() {
        if (addingId != -1) runCatching { widgetHost.deleteAppWidgetId(addingId) }
        addingId = -1
        addingInfo = null
    }

    @Deprecated("Activity Result API に置き換えられているが、ウィジェットの設定画面はこちらで受け取る")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureOrFinish() else cancelAdd()
            REQ_CONFIGURE -> if (resultCode == RESULT_OK) finishAdd() else cancelAdd()
        }
    }

    private companion object {
        const val REQ_BIND = 4101
        const val REQ_CONFIGURE = 4102
    }

    private fun paletteOf(s: LauncherSettings) = if (s.theme == ThemeMode.LIGHT) LightPalette else DarkPalette

    private fun updateSettings(f: (LauncherSettings) -> LauncherSettings) {
        val old = settings.value
        val next = f(old)
        settings.value = next
        store.saveSettings(next)
        Theme.palette = paletteOf(next)
        if (next.iconPack != old.iconPack) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) {
                    repo.setIconPack(next.iconPack)
                    repo.preloadIcons(apps.value)
                }
                repo.bumpIconVersion()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePressed.value++
    }

    private fun toggleFavorite(app: AppEntry) {
        val current = favorites.value
        val next = when {
            app.key in current -> current - app.key
            current.size >= AppRepository.MAX_FAVORITES -> {
                toast("お気に入りは ${AppRepository.MAX_FAVORITES} 件までです"); current
            }
            else -> current + app.key
        }
        favorites.value = next
        repo.saveFavorites(next)
    }

    private fun toggleDock(app: AppEntry) {
        val current = dock.value
        val next = if (app.key in current) {
            current.map { if (it == app.key) null else it }
        } else {
            val free = current.indexOfFirst { it == null }
            if (free < 0) { toast("ドックがいっぱいです"); return }
            current.toMutableList().also { it[free] = app.key }
        }
        dock.value = next
        store.saveDock(next)
    }

    private fun rename(app: AppEntry, label: String) {
        val trimmed = label.trim()
        val next = if (trimmed.isEmpty() || trimmed == app.label) {
            labels.value - app.key
        } else {
            labels.value + (app.key to trimmed)
        }
        labels.value = next
        store.saveLabels(next)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
