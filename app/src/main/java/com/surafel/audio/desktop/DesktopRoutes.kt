package com.surafel.audio.desktop

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.view.Display
import java.lang.ref.WeakReference

internal enum class WindowLayout(val label: String) {
    FULL("Full screen"), BESIDE("Beside desktop"), LEFT("Left half"), RIGHT("Right half"), CENTER("Centered window");

    fun bounds(width: Int, height: Int): Rect? = when (this) {
        FULL, BESIDE -> null
        LEFT -> Rect(0, 0, width / 2, height)
        RIGHT -> Rect(width / 2, 0, width, height)
        CENTER -> Rect(width / 8, height / 8, width - width / 8, height - height / 8)
    }
}

@Suppress("DEPRECATION")
internal object DesktopRoutes {
    const val TARGET = "desktop.display"
    const val OPEN_APP = "desktop.openApp"
    const val SHOW_APPS = "desktop.showApps"
    const val APP_LAYOUT = "desktop.appLayout"
    const val PHONE_TOOL = "desktop.phoneTool"

    fun layouts(activity: Activity): List<WindowLayout> = WindowLayout.entries.filter {
        when (it) {
            WindowLayout.FULL -> true
            WindowLayout.BESIDE -> Build.VERSION.SDK_INT >= 32 || activity.isInMultiWindowMode
            else -> allowsWindows(activity)
        }
    }

    fun displays(context: Context): List<Display> =
        context.getSystemService(DisplayManager::class.java)
            .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filter { it.displayId != Display.DEFAULT_DISPLAY && it.isValid }

    fun current(activity: Activity): Int = activity.windowManager.defaultDisplay.displayId

    fun display(context: Context, id: Int): Display? =
        if (id == Display.DEFAULT_DISPLAY) context.getSystemService(DisplayManager::class.java).getDisplay(id)
        else displays(context).firstOrNull { it.displayId == id }

    fun physicalSize(display: Display): Point = Point().also { display.getRealSize(it) }

    fun allowsWindows(context: Context) =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)

    fun workspaceIntent(context: Context, id: Int, app: ComponentName? = null): Intent =
        Intent(context, DesktopWorkspaceActivity::class.java).apply {
            // One document task per display. Reopening its root returns from an app to the desk.
            data = Uri.Builder().scheme("audio-desktop").authority("workspace").appendPath(id.toString()).build()
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(TARGET, id)
            app?.let { putExtra(OPEN_APP, it.flattenToString()) }
        }

    fun issue(context: Context, id: Int, intent: Intent): String? {
        if (id == Display.DEFAULT_DISPLAY) return null
        if (display(context, id) == null) return "The display disconnected. Reconnect it or open the phone desktop."
        if (Build.VERSION.SDK_INT < 26 || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)) {
            return "Android offers mirroring on this route. Open the phone desktop to use it on the TV."
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val manager = context.getSystemService(ActivityManager::class.java)
            val allowed = try {
                manager.isActivityStartAllowedOnDisplay(context, id, intent)
            } catch (_: SecurityException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
            if (!allowed) return "Android does not allow this app on the selected display."
        }
        return null
    }

    fun start(activity: Context, id: Int, intent: Intent, layout: WindowLayout = WindowLayout.FULL): String? {
        return try {
            issue(activity, id, intent)?.let { return it }
            val target = display(activity, id) ?: return "The selected display disconnected."
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 26) options.launchDisplayId = id
            if (layout == WindowLayout.BESIDE) {
                if (Build.VERSION.SDK_INT < 32 && (activity !is Activity || !activity.isInMultiWindowMode)) {
                    return "Open split screen from Recents on this Android version."
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            } else if (allowsWindows(activity)) {
                val usable = Rect().also { target.getRectSize(it) }
                options.launchBounds = layout.bounds(usable.width(), usable.height())
            }
            activity.startActivity(intent, options.toBundle())
            null
        } catch (_: ActivityNotFoundException) {
            "This app is no longer available."
        } catch (_: SecurityException) {
            "Android blocked the launch on this display."
        } catch (_: IllegalArgumentException) {
            "The display or app is no longer available."
        } catch (_: IllegalStateException) {
            "The display is currently unavailable."
        }
    }
}

/** Live process state only. Display IDs can be recycled after a reconnect. */
internal object DesktopSessions {
    private val desks = mutableMapOf<Int, WeakReference<DesktopWorkspaceActivity>>()
    private val listeners = mutableSetOf<() -> Unit>()

    fun get(id: Int) = desks[id]?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
    fun attach(id: Int, desk: DesktopWorkspaceActivity) {
        desks[id] = WeakReference(desk)
        listeners.toList().forEach { it() }
    }
    fun detach(id: Int, desk: DesktopWorkspaceActivity) {
        if (desks[id]?.get() !== desk) return
        desks.remove(id)
        listeners.toList().forEach { it() }
    }
    fun watch(listener: () -> Unit) { listeners.add(listener) }
    fun unwatch(listener: () -> Unit) { listeners.remove(listener) }
}
