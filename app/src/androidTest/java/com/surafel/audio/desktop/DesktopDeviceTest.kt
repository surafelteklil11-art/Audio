package com.surafel.audio.desktop

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DesktopDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun mirrorWorkspaceOpensFromHubAndSearchesApps() {
        ActivityScenario.launch(DesktopHubActivity::class.java).use { scenario ->
            scenario.onActivity { hub -> find(hub.window.decorView, "Open phone desktop")!!.performClick() }
            try {
                await("phone workspace") { onMain { DesktopSessions.get(Display.DEFAULT_DISPLAY) != null } }
                onMain {
                    val desk = DesktopSessions.get(Display.DEFAULT_DISPLAY)!!
                    assertEquals(Display.DEFAULT_DISPLAY, DesktopRoutes.current(desk))
                    find(desk.window.decorView, "Apps")!!.performClick()
                    val field = descendants(desk.window.decorView).filterIsInstance<android.widget.EditText>().single()
                    field.setText("PDF")
                    val grid = descendants(desk.window.decorView).filterIsInstance<android.widget.GridView>().single()
                    assertTrue((0 until grid.count).map { (grid.getItemAtPosition(it) as DeskApp).title }.contains("PDF Reader"))
                }
            } finally { onMain { DesktopSessions.get(Display.DEFAULT_DISPLAY)?.finishAndRemoveTask() } }
        }
    }

    @Test fun secondaryDisplayRunsDesktopAndAnInstalledApp() {
        ActivityScenario.launch(DesktopHubActivity::class.java).use { scenario ->
            var id = -1
            scenario.onActivity { hub ->
                val display = DesktopRoutes.displays(hub).firstOrNull()
                org.junit.Assume.assumeTrue("Attach an independent external display", display != null)
                id = display!!.displayId
                val error = DesktopRoutes.issue(hub, id, DesktopRoutes.workspaceIntent(hub, id))
                assertNull("Emulated display should allow the desktop", error)
                find(hub.window.decorView, "Open TV desktop")!!.performClick()
            }
            try {
                await("TV workspace") { onMain { DesktopSessions.get(id)?.let { DesktopRoutes.current(it) } == id } }
                scenario.onActivity { hub ->
                    val settings = hub.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                        .first { it.activityInfo.packageName == "com.android.settings" }.activityInfo
                    val app = android.content.ComponentName(settings.packageName, settings.name)
                    assertNull(DesktopRoutes.start(hub, id, DesktopRoutes.workspaceIntent(hub, id, app)))
                }
                await("Android Settings task on display $id") {
                    val dump = shell("dumpsys activity activities")
                    val section = Regex("(?ms)^Display #$id\\b.*?(?=^Display #|\\z)").find(dump)?.value.orEmpty()
                    section.contains("com.android.settings/")
                }
                scenario.onActivity { hub -> find(hub.window.decorView, "Show TV desktop")!!.performClick() }
                await("desktop returns to TV") { onMain { DesktopSessions.get(id)?.hasWindowFocus() == true || DesktopSessions.get(id)?.let { !it.isFinishing && it.window.decorView.isShown && it.window.decorView.windowVisibility == View.VISIBLE } == true } }
            } finally { onMain { DesktopSessions.get(id)?.finishAndRemoveTask() } }
        }
    }

    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
        .bufferedReader().use { it.readText() }
    private fun <T> onMain(action: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(action) }
        return result!!.getOrThrow()
    }
    private fun await(label: String, predicate: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12000
        do { if (predicate()) return; SystemClock.sleep(100) } while (SystemClock.uptimeMillis() < end)
        fail("Timed out waiting for $label")
    }
    private fun find(root: View, title: String) = descendants(root).filterIsInstance<TextView>().firstOrNull { it.text.toString() == title }
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
