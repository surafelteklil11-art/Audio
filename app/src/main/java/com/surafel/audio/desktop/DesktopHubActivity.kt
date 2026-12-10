package com.surafel.audio.desktop

import android.content.ActivityNotFoundException
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

class DesktopHubActivity : DesktopPage(), DisplayManager.DisplayListener {
    private lateinit var cards: LinearLayout
    private val refresh: () -> Unit = { renderDisplays() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val outer = FrameLayout(this)
        val scroll = ScrollView(this)
        outer.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val content = column().apply { setPadding(dp(22), dp(20), dp(22), dp(24)) }
        val centered = FrameLayout(this)
        scroll.addView(centered)
        val width = resources.configuration.screenWidthDp.coerceIn(240, 620)
        centered.addView(content, FrameLayout.LayoutParams(dp(width), -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val top = row()
        top.addView(action("‹  Audio") { finish() })
        content.block(top)
        content.block(text("Audio Desktop", 34, LIGHT, true), 18)
        content.block(text("Choose where to open your apps.", 16, MUTED), 5)
        content.block(action("Connect a TV") { openCastSettings() }, 20)
        cards = column()
        content.block(cards, 16)
        val phone = card("Phone desktop", "Open a landscape workspace on this phone. With KindLink screen mirroring, the TV shows this screen.")
        phone.block(action("Open phone desktop", true) { openDesk(Display.DEFAULT_DISPLAY) }, 14)
        content.block(phone, 10)
        surface(outer)
    }

    private fun card(title: String, detail: String): LinearLayout = column().apply {
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = shape(PANEL, EDGE, 18)
        block(text(title, 21, LIGHT, true))
        block(text(detail, 14, MUTED), 5)
    }

    private fun openCastSettings() {
        for (action in listOf(Settings.ACTION_CAST_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS)) {
            try {
                startActivity(Intent(action))
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        message("Open KindLink or Cast from Quick Settings.")
    }

    private fun renderDisplays() {
        cards.removeAllViews()
        val displays = DesktopRoutes.displays(this)
        if (displays.isEmpty()) {
            cards.block(card("TV desktop", "Android hasn’t reported a separate display. If KindLink is already mirroring, use Phone desktop below."))
        }
        for (display in displays) {
            val id = display.displayId
            val size = DesktopRoutes.physicalSize(display)
            val reason = DesktopRoutes.issue(this, id, DesktopRoutes.workspaceIntent(this, id))
            val session = DesktopSessions.get(id)
            val detail = listOf("${size.x} × ${size.y}", when {
                reason != null -> reason
                session != null -> "Desktop is open"
                else -> "Separate display available"
            }).joinToString("  ·  ")
            val card = card(display.name, detail)
            if (reason == null) {
                card.block(action(if (session == null) "Open TV desktop" else "Show TV desktop", true) { openDesk(id) }, 14)
                if (session != null) {
                    card.block(action("Phone controls") {
                        startActivity(Intent(this, DesktopControllerActivity::class.java).putExtra(DesktopRoutes.TARGET, id))
                    }, 8)
                    card.block(action("End TV desktop") { DesktopSessions.get(id)?.finishAndRemoveTask() }, 8)
                }
            }
            cards.block(card, if (cards.childCount == 0) 0 else 10)
        }
    }

    private fun openDesk(id: Int) {
        DesktopRoutes.start(this, id, DesktopRoutes.workspaceIntent(this, id))?.let(::message)
    }

    override fun onStart() {
        super.onStart()
        getSystemService(DisplayManager::class.java).registerDisplayListener(this, null)
        DesktopSessions.watch(refresh)
        renderDisplays()
    }

    override fun onStop() {
        DesktopSessions.unwatch(refresh)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(this)
        super.onStop()
    }

    override fun onDisplayAdded(displayId: Int) = renderDisplays()
    override fun onDisplayRemoved(displayId: Int) = renderDisplays()
    override fun onDisplayChanged(displayId: Int) = renderDisplays()
}
