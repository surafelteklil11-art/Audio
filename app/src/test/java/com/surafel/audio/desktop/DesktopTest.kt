package com.surafel.audio.desktop

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Rect
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 33])
class DesktopTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun taskDocumentsDoNotCollideAcrossDisplays() {
        val first = DesktopRoutes.workspaceIntent(context, 0)
        val second = DesktopRoutes.workspaceIntent(context, 7)
        assertNotEquals(first.data, second.data)
        assertEquals(7, second.getIntExtra(DesktopRoutes.TARGET, -1))
        assertEquals(second.data, DesktopRoutes.workspaceIntent(context, 7).data)
        assertEquals(0, first.getIntExtra(DesktopRoutes.TARGET, -1))
        assertTrue(second.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
    }

    @Test fun missingDisplayDoesNotFallBackToLaunchingOnPhone() {
        Robolectric.buildActivity(Activity::class.java).setup().use { c ->
            val activity = c.get()
            val intent = DesktopRoutes.workspaceIntent(activity, 8674)
            assertNotNull(DesktopRoutes.start(activity, 8674, intent))
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }

    @Test fun savedPinsAndRecentOrderSurviveReopening() {
        context.getSharedPreferences("audio_desktop", Context.MODE_PRIVATE).edit().clear().commit()
        val catalog = DesktopCatalog(context)
        val app = catalog.tools.first()
        assertTrue(app.key in catalog.pins())
        catalog.togglePin(app.key)
        assertFalse(app.key in DesktopCatalog(context).pins())
        for (i in 1..12) catalog.opened("app$i")
        catalog.opened("app11")
        assertEquals(listOf("app11", "app12", "app10", "app9", "app8", "app7", "app6", "app5"), DesktopCatalog(context).recent())
        catalog.layout = WindowLayout.LEFT
        assertEquals(WindowLayout.LEFT, DesktopCatalog(context).layout)
    }

    @Test fun launchableAppsHaveTheirOwnTasksAndToolsReturnToDesktop() {
        val component = ComponentName("example", "example.Launcher")
        val external = DeskApp("Example", component, ResolveInfo()).intent()
        assertEquals(component, external.component)
        assertTrue(external.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertTrue(external.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(0, DesktopCatalog(context).tools.first().intent().flags)
        assertNull(WindowLayout.FULL.bounds(1001, 600))
        assertEquals(Rect(0, 0, 500, 600), WindowLayout.LEFT.bounds(1001, 600))
        assertEquals(Rect(500, 0, 1001, 600), WindowLayout.RIGHT.bounds(1001, 600))
    }

    @Test fun phoneDeskOffersSupportedWindowModesAndHttpSites() {
        Robolectric.buildActivity(Activity::class.java).setup().use { holder ->
            val modes = DesktopRoutes.layouts(holder.get())
            assertTrue(WindowLayout.FULL in modes)
            assertEquals(android.os.Build.VERSION.SDK_INT >= 32, WindowLayout.BESIDE in modes)
        }
        assertEquals("https://web.telegram.org/", DeskWeb.website("org.telegram.messenger"))
        assertEquals("https://example.org/reader", DeskWeb.fromInput("example.org/reader"))
        assertNull(DeskWeb.fromInput("javascript:alert(1)"))
        assertNull(DeskWeb.fromInput("content://example/doc"))
        assertTrue(DeskWeb.fromInput("wide screen")!!.startsWith("https://duckduckgo.com/"))
    }

    @Test fun phoneDesktopAndCastSettingsAreReachableFromHub() {
        Robolectric.buildActivity(DesktopHubActivity::class.java).setup().use { c ->
            val hub = c.get()
            val root = hub.findViewById<ViewGroup>(android.R.id.content)
            find(root, "Open phone desktop")!!.performClick()
            val launch = shadowOf(hub).nextStartedActivity
            assertEquals(DesktopWorkspaceActivity::class.java.name, launch.component?.className)
            assertEquals(Display.DEFAULT_DISPLAY, launch.getIntExtra(DesktopRoutes.TARGET, -1))
            find(root, "Connect a TV")!!.performClick()
            assertEquals(android.provider.Settings.ACTION_CAST_SETTINGS, shadowOf(hub).nextStartedActivity.action)
        }
    }

    private fun find(view: View, title: String): View? {
        if (view is TextView && view.text == title) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), title)?.let { return it }
        return null
    }
}
