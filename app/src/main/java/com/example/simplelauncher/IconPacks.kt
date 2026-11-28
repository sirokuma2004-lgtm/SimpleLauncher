package com.example.simplelauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

data class IconPackInfo(val packageName: String, val label: String)

/** 多くのランチャーが共通で使っている、アイコンパックの名乗り方 */
private val PACK_ACTIONS = listOf(
    "org.adw.launcher.THEMES",
    "com.novalauncher.THEME",
    "com.anddoes.launcher.THEME",
    "com.teslacoilsw.launcher.THEME",
)

fun installedIconPacks(context: Context): List<IconPackInfo> {
    val pm = context.packageManager
    return PACK_ACTIONS
        .flatMap { action -> runCatching { pm.queryIntentActivities(Intent(action), 0) }.getOrDefault(emptyList()) }
        .map { it.activityInfo.packageName }
        .distinct()
        .map { pkg ->
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            IconPackInfo(pkg, label)
        }
        .sortedBy { it.label.lowercase() }
}

/**
 * 1つのアイコンパック。appfilter.xml の対応表を読み、
 * アプリの部品名から、パックに入っているアイコンを引く。
 */
class IconPack(context: Context, val packageName: String) {
    private val res: Resources = context.packageManager.getResourcesForApplication(packageName)
    private val map: Map<String, String> = runCatching { parse(context) }.getOrDefault(emptyMap())

    fun iconFor(component: ComponentName): Drawable? {
        val name = map[component.flattenToString()] ?: map[component.packageName] ?: return null
        val id = res.getIdentifier(name, "drawable", packageName)
        if (id == 0) return null
        return runCatching { res.getDrawable(id, null) }.getOrNull()
    }

    private fun parse(context: Context): Map<String, String> {
        val parser: XmlPullParser = res.getIdentifier("appfilter", "xml", packageName)
            .takeIf { it != 0 }
            ?.let { res.getXml(it) }
            ?: XmlPullParserFactory.newInstance().newPullParser().apply {
                val stream = context.createPackageContext(packageName, 0).assets.open("appfilter.xml")
                setInput(stream, "utf-8")
            }
        val out = HashMap<String, String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
            val raw = parser.getAttributeValue(null, "component") ?: continue
            val drawable = parser.getAttributeValue(null, "drawable") ?: continue
            // 例: ComponentInfo{com.example/com.example.MainActivity}
            val inner = raw.substringAfter("{", "").substringBefore("}", "")
            val pkg = inner.substringBefore("/", "")
            var cls = inner.substringAfter("/", "")
            if (pkg.isEmpty() || cls.isEmpty()) continue
            if (cls.startsWith(".")) cls = pkg + cls
            out.putIfAbsent("$pkg/$cls", drawable)
            out.putIfAbsent(pkg, drawable) // 部品名が変わっても、パッケージ単位で当てられるように
        }
        return out
    }
}
