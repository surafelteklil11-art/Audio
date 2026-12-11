package com.surafel.audio.desktop

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import rikka.shizuku.Shizuku

class TvScreenFitActivity : DesktopPage() {
    private var target = Display.DEFAULT_DISPLAY
    private lateinit var info: TextView
    private lateinit var change: TextView
    private var waiting = false
    private val permission = Shizuku.OnRequestPermissionResultListener { request, result ->
        if (request == 71 && waiting) {
            waiting = false
            if (result == PackageManager.PERMISSION_GRANTED) applyChange()
            else message("TV size permission was declined.")
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        target = intent.getIntExtra(DesktopRoutes.TARGET, DesktopRoutes.current(this))
        if (DesktopRoutes.current(this) != target) { finish(); return }
        if (target == Display.DEFAULT_DISPLAY) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        waiting = state?.getBoolean("permission") == true
        Shizuku.addRequestPermissionResultListener(permission)
        val panel = column().apply { setPadding(dp(16), dp(10), dp(16), dp(10)) }
        panel.block(text("TV screen fit", 24, LIGHT, true))
        info = text("", 14, MUTED)
        panel.block(info, 4)
        panel.block(text("The green lines mark the picture edges. If the TV adds black above or below them, fit the mirrored picture to the TV.", 14), 6)
        if (target == Display.DEFAULT_DISPLAY) {
            change = action("Apply 16∶9", true) { choose() }
            panel.block(change, 6)
            panel.block(action("Other ways to fit") { alternatives() }, 4)
        }
        panel.block(action("Back to desktop") { finish() }, 4)
        val scroll = ScrollView(this).apply { addView(panel); isVerticalScrollBarEnabled = false }
        val paint = Paint().apply { color = MINT; style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat() }
        val frame = object : FrameLayout(this) {
            override fun dispatchDraw(canvas: Canvas) {
                super.dispatchDraw(canvas)
                val half = paint.strokeWidth / 2
                canvas.drawRect(half, half, width - half, height - half, paint)
            }
        }
        frame.addView(scroll, FrameLayout.LayoutParams(dp(524).coerceAtMost(resources.displayMetrics.widthPixels), -1, Gravity.CENTER))
        surface(frame, true)
        refresh()
    }

    private fun refresh() {
        val display = DesktopRoutes.display(this, target) ?: return
        val size = DesktopRoutes.physicalSize(display)
        info.text = if (target == Display.DEFAULT_DISPLAY) "Phone mirror   ·   ${size.x} × ${size.y}" else "TV display   ·   ${size.x} × ${size.y}"
        if (::change.isInitialized) change.text = if (TvSizeSession.previous(this) == null) "Apply 16∶9" else "Restore phone size"
    }

    private fun choose() {
        if (!TvSizeSession.available()) {
            AlertDialog.Builder(this).setTitle("Fit KindLink to the TV")
                .setMessage("Start Shizuku with wireless debugging on this phone, then return here. Audio Desk TV can then switch the phone to 16∶9 and restore its previous size when you end the desktop.")
                .setPositiveButton("Open Shizuku") { _, _ ->
                    val open = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/guide/setup/"))
                    try { startActivity(open) } catch (_: ActivityNotFoundException) { message("Visit shizuku.rikka.app/guide/setup/ for setup.") }
                }.setNeutralButton("Other ways to fit") { _, _ -> alternatives() }.setNegativeButton("Back", null).show()
        } else if (TvSizeSession.previous(this) != null) requestChange()
        else AlertDialog.Builder(this).setTitle("Use a 16∶9 phone frame?")
            .setMessage("This changes the phone display size for KindLink and other apps. End the desktop or select Restore phone size to undo it.")
            .setPositiveButton("Apply") { _, _ -> requestChange() }.setNegativeButton("Cancel", null).show()
    }

    private fun requestChange() {
        if (TvSizeSession.authorized()) applyChange()
        else try { waiting = true; Shizuku.requestPermission(71) }
        catch (_: RuntimeException) { waiting = false; message("Start Shizuku, then try again.") }
    }

    private fun applyChange() {
        TvSizeSession.change(this, restore = TvSizeSession.previous(this) != null) {
            if (!isDestroyed && !isFinishing) refresh()
        }
    }

    private fun alternatives() {
        val mode = DesktopRoutes.display(this, Display.DEFAULT_DISPLAY)?.mode ?: return
        val targetSize = DisplayPixels(mode.physicalWidth, mode.physicalHeight).forTv()
        val previous = TvSizeSession.previous(this)
        val recovery = previous?.let { "Restore with adb shell wm size $it" }
            ?: "To restore, reapply your saved override or use adb shell wm size reset if there was none."
        val body = "On the TV or in KindLink, look for Picture size or Aspect ratio. Choose a vertical stretch or full-screen option that keeps all four green lines visible.\n\nWith an ADB-connected computer, run adb shell wm size and note any existing Override size. Then run:\n\nadb shell wm size $targetSize\n\n$recovery"
        val message = text(body, 14).apply { setTextIsSelectable(true); setPadding(dp(18), dp(8), dp(18), dp(8)) }
        val scroll = ScrollView(this).apply { addView(message) }
        AlertDialog.Builder(this).setTitle("Fit a mirrored picture").setView(scroll).setPositiveButton("Done", null).show()
    }

    override fun onResume() { super.onResume(); if (::info.isInitialized) refresh() }
    override fun onConfigurationChanged(config: Configuration) { super.onConfigurationChanged(config); if (::info.isInitialized) refresh() }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putBoolean("permission", waiting) }
    override fun onDestroy() { Shizuku.removeRequestPermissionResultListener(permission); super.onDestroy() }
}
