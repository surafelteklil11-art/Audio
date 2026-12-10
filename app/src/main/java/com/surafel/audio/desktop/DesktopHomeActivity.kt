package com.surafel.audio.desktop

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display

/** Android's optional Home entry. Choosing it always goes through the system Home picker. */
class DesktopHomeActivity : DesktopPage() {
    companion object {
        internal fun choose(activity: Activity) {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val roles = activity.getSystemService(RoleManager::class.java)
                    if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                        activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 83)
                        return
                    }
                }
                activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                android.widget.Toast.makeText(activity, "Choose a Home app in Android’s default app settings.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = column().apply { setPadding(dp(24), dp(20), dp(24), dp(16)) }
        content.block(text("Audio Desktop", 30, LIGHT, true))
        content.block(action("Open desktop", true) { open() }, 14)
        content.block(action("Change Home app") { choose(this) }, 8)
        val root = column()
        root.grow(content)
        surface(root)
    }

    override fun onResume() {
        super.onResume()
        if (!PhoneDeskService.homePaused(this)) open()
    }

    private fun open() {
        PhoneDeskService.setHomePaused(this, false)
        val problem = DesktopRoutes.start(this, Display.DEFAULT_DISPLAY, DesktopRoutes.workspaceIntent(this, Display.DEFAULT_DISPLAY))
        if (problem == null) finish() else message(problem)
    }
}
