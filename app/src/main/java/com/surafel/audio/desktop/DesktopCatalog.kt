package com.surafel.audio.desktop

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import com.surafel.audio.CheckersActivity
import com.surafel.audio.EthiopianCalendarActivity
import com.surafel.audio.EqualizerActivity
import com.surafel.audio.PdfLibraryActivity
import java.text.Collator

internal data class DeskApp(val title: String, val component: ComponentName, val info: ResolveInfo? = null, val glyph: String = "", val phoneCamera: Boolean = false) {
    val key: String get() = component.flattenToString()
    fun intent(): Intent = if (info == null) Intent().setComponent(component) else Intent.makeMainActivity(component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    fun icon(context: Context): Drawable? = info?.loadIcon(context.packageManager)
}

internal class DesktopCatalog(private val context: Context) {
    private val prefs = context.getSharedPreferences("audio_desktop", Context.MODE_PRIVATE)
    val tools = listOf(
        DeskApp("TV Camera", ComponentName(context, TvCameraActivity::class.java), glyph = "◉"),
        DeskApp("Desktop Browser", ComponentName(context, DesktopBrowserActivity::class.java), glyph = "◎"),
        DeskApp("PDF Reader", ComponentName(context, PdfLibraryActivity::class.java), glyph = "▤"),
        DeskApp("Calendar", ComponentName(context, EthiopianCalendarActivity::class.java), glyph = "▦"),
        DeskApp("Checkers", ComponentName(context, CheckersActivity::class.java), glyph = "◆"),
        DeskApp("Equalizer", ComponentName(context, EqualizerActivity::class.java), glyph = "≋")
    )

    @Suppress("DEPRECATION")
    fun installed(): List<DeskApp> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val cameraPackages = context.packageManager.queryIntentActivities(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), 0)
            .mapNotNull { it.activityInfo?.packageName }.toSet()
        val external = context.packageManager.queryIntentActivities(query, 0).mapNotNull { result ->
            val activity = result.activityInfo ?: return@mapNotNull null
            if (!activity.exported || activity.packageName == context.packageName) return@mapNotNull null
            val title = result.loadLabel(context.packageManager).toString().ifBlank { activity.packageName }
            DeskApp(title, ComponentName(activity.packageName, activity.name), result, phoneCamera = activity.packageName in cameraPackages)
        }
        val collator = Collator.getInstance()
        return (tools + external).distinctBy { it.component }.sortedWith { a, b -> collator.compare(a.title, b.title) }
    }

    fun pins(): Set<String> = prefs.getStringSet("pins", null)?.toSet() ?: tools.map { it.key }.toSet()
    fun togglePin(key: String) {
        val updated = pins().toMutableSet()
        if (!updated.add(key)) updated.remove(key)
        prefs.edit().putStringSet("pins", updated).apply()
    }

    fun recent(): List<String> = prefs.getString("recent", "").orEmpty().lines().filter { it.isNotEmpty() }
    fun opened(key: String) {
        prefs.edit().putString("recent", (listOf(key) + recent().filterNot { it == key }).take(8).joinToString("\n")).apply()
    }

    var layout: WindowLayout
        get() = WindowLayout.entries.firstOrNull { it.name == prefs.getString("layout", null) } ?: WindowLayout.FULL
        set(value) { prefs.edit().putString("layout", value.name).apply() }
}
