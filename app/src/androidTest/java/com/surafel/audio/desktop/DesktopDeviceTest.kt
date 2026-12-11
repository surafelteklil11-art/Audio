package com.surafel.audio.desktop

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.util.Log
import java.io.File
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
        val emulator = InstrumentationRegistry.getArguments().getString("deskEmulator") == "true"
        if (emulator) {
            shell("settings put global overlay_display_devices 1280x720/160")
            await("external display attached") { DesktopRoutes.displays(instrumentation.targetContext).isNotEmpty() }
        }
        try { exerciseSecondaryDisplay() } finally {
            if (emulator) {
                shell("settings delete global overlay_display_devices")
                await("external display removed") { DesktopRoutes.displays(instrumentation.targetContext).isEmpty() }
            }
        }
    }

    private fun exerciseSecondaryDisplay() {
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

    @Test fun mirroredDesktopKeepsAdaptiveExternalAppWideAndReleasesRotation() {
        val ctx = instrumentation.targetContext
        val fixture = "${instrumentation.context.packageName}/com.surafel.audio.desktop.fixture.OrientationClient"
        val component = ComponentName.unflattenFromString(fixture)!!
        // Only the disposable emulator job opts into system setting changes.
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("deskEmulator") == "true")
        shell("wm user-rotation lock 0")
        shell("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow")
        try {
            ActivityScenario.launch(DesktopHubActivity::class.java).use { hub ->
                hub.onActivity { it.startActivity(Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                val before = probe("OrientationClient")
                assertTrue("Baseline should be portrait: $before", before.y > before.x)
                shell("input keyevent KEYCODE_BACK")
                hub.onActivity { find(it.window.decorView, "Open phone desktop")!!.performClick() }
                await("visible phone dock") { onMain { PhoneDeskService.running != null && DesktopSessions.get(0) != null } }
                fun launchFromDesk(which: ComponentName) {
                    onMain {
                        val desk = DesktopSessions.get(0)!!
                        assertNull(DesktopRoutes.start(desk, 0, DesktopRoutes.workspaceIntent(desk, 0, which)))
                    }
                }
                launchFromDesk(component)
                val wide = probe("OrientationClient", wide = true)
                val panel = onMain { DesktopRoutes.physicalSize(DesktopRoutes.display(ctx,0)!!) }
                assertTrue("Client content $wide should fill the TV-width display $panel", wide.x > panel.x * .85)
                report("Adaptive external app: ${before.x}×${before.y} before; ${wide.x}×${wide.y} with desktop; display ${panel.x}×${panel.y}")
                capture("mirrored-external")
                // Pull up the same document from the bar, keep the selected display, then open a fixed-orientation activity.
                onMain {
                    val service = PhoneDeskService.running!!
                    val desk = DesktopSessions.get(0)!!
                    assertNull(DesktopRoutes.start(service, 0, DesktopRoutes.workspaceIntent(desk, 0)))
                }
                await("desktop in front") { onMain { DesktopSessions.get(0)?.hasWindowFocus() == true } }
                val fixed = ComponentName(component.packageName, component.className + "\$Portrait")
                launchFromDesk(fixed)
                val actual = probe("Portrait")
                report("Portrait-requesting external app: ${actual.x}×${actual.y}; display ${panel.x}×${panel.y}")
                capture("mirrored-portrait-request")
                onMain { PhoneDeskService.end(ctx) }
                await("session shutdown") { onMain { PhoneDeskService.running == null } }
                val restored = probe("Portrait", wide = false)
                assertTrue(restored.y > restored.x)
            }
        } finally {
            onMain { PhoneDeskService.end(ctx) }
            shell("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW default")
            shell("wm user-rotation free")
        }
    }

    @Test fun desktopBrowserHasTwoRealResizableWindowsAndReturnsToFullWidth() {
        val ctx = instrumentation.targetContext
        ActivityScenario.launch<DesktopBrowserActivity>(DesktopBrowserActivity.request(ctx, 0)).use { browser ->
            browser.onActivity { find(it.window.decorView, "Split")!!.performClick() }
            await("two web windows") {
                var ready = false
                browser.onActivity { b ->
                    val views = descendants(b.window.decorView).filterIsInstance<android.webkit.WebView>().toList()
                    ready = views.size == 2 && views.all { it.width > 50 }
                    if (ready) {
                        views.forEachIndexed { i, web -> web.loadDataWithBaseURL("https://example.org/", "<title>Pane$i</title><p>Window $i</p>", "text/html", "UTF-8", null) }
                    }
                }
                ready
            }
            await("independent live pages") {
                var found = false
                browser.onActivity { b ->
                    val pages = descendants(b.window.decorView).filterIsInstance<android.webkit.WebView>().toList()
                    found = pages.map { it.title } == listOf("Pane0","Pane1")
                }
                found
            }
            var oldWidth = 0
            browser.onActivity { b ->
                oldWidth = descendants(b.window.decorView).filterIsInstance<android.webkit.WebView>().first().width
            }
            var nextSwipe = 0L
            await("divider widens the first browser window") {
                val activeWindow = instrumentation.uiAutomation.rootInActiveWindow
                if (activeWindow?.packageName?.toString() == "android" &&
                    activeWindow.findAccessibilityNodeInfosByText("Viewing full screen").isNotEmpty()) {
                    activeWindow.findAccessibilityNodeInfosByText("Got it").firstOrNull()
                        ?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                    return@await false
                }
                val start = Point()
                var resized = false
                browser.onActivity { b ->
                    val left = descendants(b.window.decorView).filterIsInstance<android.webkit.WebView>().first()
                    resized = left.width > oldWidth * 1.15
                    val handle = descendants(b.window.decorView).first { it.contentDescription == "Resize browser windows" }
                    val pos = IntArray(2)
                    handle.getLocationOnScreen(pos)
                    start.set(pos[0] + handle.width/2, pos[1] + handle.height/2)
                }
                if (!resized && activeWindow?.packageName?.toString() == ctx.packageName && SystemClock.uptimeMillis() >= nextSwipe) {
                    shell("input -d 0 swipe ${start.x} ${start.y} ${start.x + oldWidth/3} ${start.y} 360")
                    nextSwipe = SystemClock.uptimeMillis() + 1000
                }
                resized
            }
            capture("desktop-browser-windows")
            browser.onActivity { find(it.window.decorView, "Maximize")!!.performClick() }
            await("full-width web content") {
                var wide = false
                browser.onActivity { b ->
                    val web = descendants(b.window.decorView).filterIsInstance<android.webkit.WebView>().single()
                    wide = web.width > web.height && web.width >= b.window.decorView.width * .85 && web.title == "Pane1"
                }
                wide
            }
            browser.onActivity { find(it.window.decorView, "Split")!!.performClick() }
            browser.onActivity { b ->
                assertEquals(listOf("Pane0","Pane1"), descendants(b.window.decorView).filterIsInstance<android.webkit.WebView>().map { it.title }.toList())
            }
        }
    }

    @Test fun kindLinkProfileMakesTallPhoneSixteenByNineAndRestoresOriginalOverride() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("deskEmulator") == "true")
        val ctx = instrumentation.targetContext
        val before = Regex("Override size: ([0-9]+x[0-9]+)").find(shell("wm size"))?.groupValues?.get(1) ?: "reset"
        try {
            shell("wm size 720x1612")
            ActivityScenario.launch<DesktopWorkspaceActivity>(DesktopRoutes.workspaceIntent(ctx, 0)).use { desk ->
                await("Shizuku authorized for TV fit") { TvSizeSession.authorized() }
                onMain { TvSizeSession.change(ctx, restore = false) }
                await("720x1280 phone mirror profile") { "Override size: 720x1280" in shell("wm size") }
                await("quarter-height top strip and content at bottom edge") {
                    var fitted = false
                    desk.onActivity { a ->
                        val strip = descendants(a.window.decorView).firstOrNull { it.contentDescription == "Desktop clock strip" } ?: return@onActivity
                        val content = descendants(a.window.decorView).firstOrNull { it.contentDescription == "Desktop workspace" } ?: return@onActivity
                        val at = IntArray(2)
                        strip.getLocationOnScreen(at)
                        val top = at[1]
                        content.getLocationOnScreen(at)
                        val bottom = at[1] + content.height
                        val screen = DesktopRoutes.physicalSize(DesktopRoutes.display(a, 0)!!)
                        val priorBand = (720.0 - 1280.0 * 720 / 1612) / 2
                        fitted = screen == Point(1280,720) && top == 0 && kotlin.math.abs(strip.height * 4 - priorBand) <= 2 && bottom == screen.y
                        if (fitted) report("16:9 mirror on a 720x1612 phone canvas: 1280x720. Clock ${strip.height}px / original letterbox ${priorBand.toInt()}px. Bottom gap ${screen.y - bottom}px.")
                    }
                    fitted
                }
                capture("tv-edges")
                onMain { PhoneDeskService.end(ctx) }
                await("original phone display restored") { "Override size: 720x1612" in shell("wm size") && TvSizeSession.previous(ctx) == null }
            }
        } finally { shell("wm size $before") }
    }

    @Test fun tvCameraStreamsToBottomEdgeAndSavesPhoto() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("deskEmulator") == "true")
        val ctx = instrumentation.targetContext
        val started = System.currentTimeMillis()
        ActivityScenario.launch<TvCameraActivity>(TvCameraActivity.request(ctx, 0)).use { scenario ->
            await("live full-size TV camera frames") {
                var ready = false
                scenario.onActivity { a ->
                    val view = descendants(a.window.decorView).filterIsInstance<androidx.camera.view.PreviewView>().single()
                    if (view.previewStreamState.value != androidx.camera.view.PreviewView.StreamState.STREAMING) return@onActivity
                    val screen = DesktopRoutes.physicalSize(DesktopRoutes.display(a,0)!!)
                    val at = IntArray(2)
                    view.getLocationOnScreen(at)
                    val bitmap = view.bitmap ?: return@onActivity
                    val colors = mutableSetOf<Int>()
                    for (x in 1..8) for (y in 1..6) colors += bitmap.getPixel(bitmap.width * x/10, bitmap.height * y/8)
                    bitmap.recycle()
                    ready = colors.size > 2 && screen.x == view.width && at[1] + view.height == screen.y && view.height >= screen.y * .9
                    if (ready) report("Live camera ${view.width}x${view.height} on ${screen.x}x${screen.y}. Sampled ${colors.size} colors; bottom gap 0px.")
                }
                ready
            }
            capture("tv-camera")
            scenario.onActivity { a -> find(a.window.decorView, "Photo")!!.performClick() }
            var photo: android.net.Uri? = null
            val collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            await("saved camera JPEG") {
                ctx.contentResolver.query(collection, arrayOf("_id", "_display_name"), "relative_path=? AND is_pending=0",
                    arrayOf("Pictures/Audio Desk/"), "_id DESC")?.use { rows ->
                    if (rows.moveToFirst()) {
                        val timestamp = rows.getString(1).removePrefix("AudioDesk-").removeSuffix(".jpg").toLongOrNull() ?: 0L
                        if (timestamp >= started) photo = android.content.ContentUris.withAppendedId(collection, rows.getLong(0))
                    }
                }
                photo != null
            }
            try {
                val image = ctx.contentResolver.openInputStream(photo!!)!!.use { android.graphics.BitmapFactory.decodeStream(it) }
                assertNotNull(image)
                assertTrue(image.width > 200 && image.height > 200)
                image.recycle()
            } finally { ctx.contentResolver.delete(photo!!, null, null) }
        }
    }

    private fun probe(name: String, wide: Boolean? = null): Point {
        var measured: Point? = null
        await("$name app window") {
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: return@await false
            if (root.packageName?.toString() != instrumentation.context.packageName) return@await false
            val label = root.findAccessibilityNodeInfosByText("DeskProbe $name").firstOrNull()?.text?.toString().orEmpty()
            val match = Regex("DeskProbe $name ([0-9]+)x([0-9]+)").matchEntire(label) ?: return@await false
            val point = Point(match.groupValues[1].toInt(), match.groupValues[2].toInt())
            if (point.x < 1 || point.y < 1 || wide != null && ((point.x > point.y) != wide)) return@await false
            measured = point
            true
        }
        return measured!!
    }
    private fun report(line: String) {
        Log.i("PhoneDeskTest", line)
        File(instrumentation.targetContext.getExternalFilesDir(null), "desktop-geometry.txt").appendText(line+"\n")
    }
    private fun capture(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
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
        if (InstrumentationRegistry.getArguments().getString("deskEmulator") == "true") {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val foreground = shell("dumpsys activity activities").lines().filter { it.contains("mResumedActivity") || it.contains("topResumedActivity") }
            report("$label: foreground $foreground; active window ${root?.packageName}; probe ${root?.findAccessibilityNodeInfosByText("DeskProbe")?.firstOrNull()?.text}")
            capture("failure")
        }
        fail("Timed out waiting for $label")
    }
    private fun find(root: View, title: String) = descendants(root).filterIsInstance<TextView>().firstOrNull { it.text.toString() == title }
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }
}
