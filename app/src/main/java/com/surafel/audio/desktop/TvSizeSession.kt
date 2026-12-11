package com.surafel.audio.desktop

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

internal object TvSizeSession {
    private val owner = Binder()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var busy = false
    private var endRequested = false
    private fun prefs(context: Context) = context.getSharedPreferences("tv_size_session", Context.MODE_PRIVATE)
    fun originalPixels(context: Context) = prefs(context).getString("source", null)?.let(DisplayPixels::parse)
    fun previous(context: Context): String? = prefs(context).getString("previous", null)
    fun available() = Build.VERSION.SDK_INT >= 26 && runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.getVersion() >= 13
    }.getOrDefault(false)
    fun authorized() = available() && runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun end(context: Context) {
        if (busy) { endRequested = true; return }
        if (previous(context) != null && authorized()) change(context, restore = true)
    }

    fun change(context: Context, restore: Boolean, complete: () -> Unit = {}) {
        val app = context.applicationContext
        if (busy || !authorized()) return
        busy = true
        val args = Shizuku.UserServiceArgs(ComponentName(app, TvDisplayService::class.java))
            .daemon(true).processNameSuffix("tv_size").version(1)
        var finished = false
        var connected = false
        lateinit var conn: ServiceConnection
        fun finish(message: String) {
            if (finished) return
            finished = true
            runCatching { Shizuku.unbindUserService(args, conn, previous(app) == null) }
            busy = false
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            complete()
            if (endRequested) { endRequested = false; end(app) }
        }
        conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (finished || connected) return
                connected = true
                val service = ITvDisplay.Stub.asInterface(binder)
                worker.execute {
                    val result = runCatching { update(app, service, restore) }
                        .getOrDefault("Android could not change the display. Open TV screen fit to retry or restore it.")
                    main.post { finish(result) }
                }
            }
            override fun onServiceDisconnected(name: ComponentName) {
                if (!connected) finish("The display service disconnected.")
            }
        }
        try {
            Shizuku.bindUserService(args, conn)
            main.postDelayed({ if (!connected && !finished) finish("The display service did not respond. Check Shizuku and try again.") }, 12000)
        } catch (_: RuntimeException) { finish("Start Shizuku and allow Audio Desk TV to change the display.") }
    }

    private fun update(ctx: Context, service: ITvDisplay, restore: Boolean): String {
        val prefs = prefs(ctx)
        val before = previous(ctx)
        if (restore) {
            val target = prefs.getString("target", null)
            if (before != null && target != null && !service.restoreProfile(target, before)) return "Restore failed. Use the restore command under Other ways to fit."
            prefs.edit().clear().commit()
            return "TV fit ended."
        }
        if (before != null) return "A TV session is already saved. Restore it before applying again."
        val state = service.readSizes().split('|')
        val physical = state.getOrNull(0)?.let(DisplayPixels::parse)
        val override = state.getOrNull(1)
        if (physical == null || override == null || override != "reset" && DisplayPixels.parse(override) == null)
            return "Android did not report the current size."
        val effective = DisplayPixels.parse(override) ?: physical
        val target = effective.forTv().toString()
        if (target == effective.toString()) return "The phone already sends a 16∶9 frame."
        if (!prefs.edit().putString("previous", override).putString("source", effective.toString()).putString("target", target).commit())
            return "The original phone size could not be saved."
        if (!service.applyProfile(override, owner)) {
            if (service.restoreProfile(target, override)) prefs.edit().clear().commit()
            return "Android did not apply TV fit. Check the TV screen fit page."
        }
        return "16∶9 TV fit applied."
    }
}
