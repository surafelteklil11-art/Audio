package com.surafel.audio.desktop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.surafel.audio.R
import kotlin.math.roundToInt

/** A user-started phone session. One visible window supplies both the dock and its rotation request. */
class PhoneDeskService : Service() {
    internal companion object {
        private const val CHANNEL = "audio_desktop_session"
        private const val NOTIFICATION = 10467
        private const val STOP = "com.surafel.audio.desktop.END"
        private const val PREFS = "audio_desktop"
        internal var running: PhoneDeskService? = null
            private set

        fun allowed(context: Context) = Settings.canDrawOverlays(context)

        fun desired(context: Context) = context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("desk_bar", true)
        fun setDesired(context: Context, value: Boolean) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("desk_bar", value).apply()
        }
        fun setHomePaused(context: Context, paused: Boolean) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("desk_home_paused", paused).apply()
        }
        fun homePaused(context: Context) = context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("desk_home_paused", false)

        fun ensure(activity: DesktopWorkspaceActivity) {
            if (running != null || !desired(activity) || !allowed(activity) || activity.isFinishing ||
                DesktopRoutes.current(activity) != Display.DEFAULT_DISPLAY) return
            try { ContextCompat.startForegroundService(activity, Intent(activity, PhoneDeskService::class.java)) }
            catch (_: IllegalStateException) { activity.message("Open the desktop again to start the desktop bar.") }
            catch (_: SecurityException) { activity.message("Allow display over other apps to start the desktop bar.") }
        }
        fun end(context: Context) {
            TvSizeSession.end(context)
            setHomePaused(context, true)
            context.stopService(Intent(context, PhoneDeskService::class.java))
            DesktopSessions.get(Display.DEFAULT_DISPLAY)?.finishAndRemoveTask()
        }
    }

    private lateinit var windowContext: Context
    private lateinit var manager: WindowManager
    private var dock: LinearLayout? = null
    private var expanded = false

    override fun onCreate() {
        super.onCreate()
        val display = DesktopRoutes.display(this, Display.DEFAULT_DISPLAY)
        windowContext = if (Build.VERSION.SDK_INT >= 30 && display != null)
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        else this
        manager = windowContext.getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            end(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!allowed(this) || !desired(this)) { stopSelf(); return START_NOT_STICKY }
        try {
            startForeground(NOTIFICATION, notification())
            if (dock == null) attach()
            running = this
        } catch (_: WindowManager.BadTokenException) {
            failed()
        } catch (_: SecurityException) {
            failed()
        } catch (_: IllegalStateException) {
            failed()
        }
        return START_NOT_STICKY
    }

    private fun failed() {
        Toast.makeText(this, "Android could not display the desktop bar.", Toast.LENGTH_LONG).show()
        stopSelf()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Desktop session", NotificationManager.IMPORTANCE_LOW))
        val show = PendingIntent.getActivity(this, 71, DesktopRoutes.workspaceIntent(this, Display.DEFAULT_DISPLAY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 72, Intent(this, PhoneDeskService::class.java).setAction(STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_audio)
            .setContentTitle("Audio desktop is active").setContentText("Tap to return to the desktop.")
            .setContentIntent(show).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "End desktop", stop).build()
    }

    @Suppress("DEPRECATION")
    private fun attach() {
        val bar = LinearLayout(windowContext).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(2), dp(3), dp(2))
            background = GradientDrawable().apply {
                setColor(0xff12262e.toInt())
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), EDGE)
            }
            elevation = dp(5).toFloat()
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(-2, -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(3)
            screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            title = "Audio desktop bar"
        }
        fill(bar)
        manager.addView(bar, params)
        dock = bar
    }

    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()

    private fun fill(bar: LinearLayout) {
        bar.removeAllViews()
        fun button(label: String, description: String, click: () -> Unit) {
            val backgroundShape = GradientDrawable().apply { setColor(PANEL); cornerRadius = dp(20).toFloat() }
            val view = TextView(windowContext).apply {
                text = label
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(MINT)
                contentDescription = description
                isFocusable = true
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(112)
                minWidth = dp(42)
                setPadding(dp(8), 0, dp(8), 0)
                gravity = Gravity.CENTER
                background = RippleDrawable(ColorStateList.valueOf(EDGE), backgroundShape, null)
                setOnClickListener { click() }
            }
            bar.addView(view, LinearLayout.LayoutParams(-2, dp(42)).apply { marginStart = dp(1) })
        }
        button(if (expanded) "›" else "Desk", if (expanded) "Collapse desktop bar" else "Expand desktop bar") {
            expanded = !expanded
            fill(bar)
        }
        if (!expanded) return
        button("Desktop", "Show desktop") { open() }
        button("Apps", "Open app drawer") { open(drawer = true) }
        val catalog = DesktopCatalog(this)
        val last = catalog.recent().firstOrNull()?.let(ComponentName::unflattenFromString)
        if (last != null) button("Layout", "Layout for last desktop app") { open(last, layoutMenu = true) }
        val count = ((resources.configuration.screenWidthDp - 370) / 112).coerceIn(0, 2)
        catalog.recent().mapNotNull(ComponentName::unflattenFromString).take(count).forEach { app ->
            val name = catalog.tools.firstOrNull { it.component == app }?.title ?: runCatching {
                packageManager.getActivityInfo(app, 0).loadLabel(packageManager).toString()
            }.getOrNull()
            if (!name.isNullOrBlank()) button(name, "Switch to $name") { open(app) }
        }
        button("End", "End phone desktop") { end(this) }
    }

    private fun open(app: ComponentName? = null, drawer: Boolean = false, layoutMenu: Boolean = false) {
        val request = DesktopRoutes.workspaceIntent(this, Display.DEFAULT_DISPLAY, app).apply {
            if (drawer) putExtra(DesktopRoutes.SHOW_APPS, true)
            if (layoutMenu) putExtra(DesktopRoutes.APP_LAYOUT, true)
        }
        expanded = false
        dock?.let(::fill)
        DesktopRoutes.start(this, Display.DEFAULT_DISPLAY, request)?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (rootIntent?.component?.className == DesktopWorkspaceActivity::class.java.name &&
            rootIntent.getIntExtra(DesktopRoutes.TARGET, -1) == Display.DEFAULT_DISPLAY) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dock?.let(::fill)
    }

    override fun onDestroy() {
        if (running === this) running = null
        dock?.let { try { manager.removeViewImmediate(it) } catch (_: IllegalArgumentException) {} }
        dock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
