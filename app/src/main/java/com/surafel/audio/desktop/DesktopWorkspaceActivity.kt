package com.surafel.audio.desktop

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.SystemClock
import android.content.pm.ActivityInfo
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.text.TextUtils
import android.util.LruCache
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import java.util.concurrent.Executors

class DesktopWorkspaceActivity : DesktopPage(), DisplayManager.DisplayListener {
    private lateinit var catalog: DesktopCatalog
    private lateinit var grid: GridView
    private lateinit var search: EditText
    private lateinit var empty: TextView
    private lateinit var recentBar: LinearLayout
    private lateinit var barSetup: TextView
    private var waitingForPermission: String? = null
    private var pendingLayout = WindowLayout.FULL
    private var pendingLaunch: DeskApp? = null
    private var pendingSince = 0L
    private val waitForBar = object : Runnable {
        override fun run() {
            val app = pendingLaunch ?: return
            if (!resumed || isFinishing) return
            if (PhoneDeskService.running == null && SystemClock.uptimeMillis() - pendingSince < 2300) {
                window.decorView.postDelayed(this, 60)
                return
            }
            pendingLaunch = null
            if (PhoneDeskService.running == null) message("The desktop bar is unavailable. Android will choose the app orientation.")
            startApp(app, pendingLayout)
        }
    }
    private var target = Display.DEFAULT_DISPLAY
    private var allApps = false
    private var ready = false
    private var resumed = false
    private var generation = 0
    private var registered = false
    private var entries: List<DeskApp> = emptyList()
    private var visibleApps: List<DeskApp> = emptyList()
    private val worker = Executors.newSingleThreadExecutor()
    private val icons = LruCache<String, Drawable.ConstantState>(56)
    private val tiles = Tiles()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        target = intent.getIntExtra(DesktopRoutes.TARGET, Display.DEFAULT_DISPLAY)
        if (!verifyTarget()) return
        if (target == Display.DEFAULT_DISPLAY) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (target == Display.DEFAULT_DISPLAY) PhoneDeskService.setHomePaused(this, false)
        catalog = DesktopCatalog(this)
        waitingForPermission = savedInstanceState?.getString("grant_app")
        pendingLayout = WindowLayout.entries.firstOrNull { it.name == savedInstanceState?.getString("grant_layout") } ?: WindowLayout.FULL
        allApps = savedInstanceState?.getBoolean("apps") ?: false
        entries = catalog.tools
        buildDesk(savedInstanceState?.getString("query").orEmpty())
        getSystemService(DisplayManager::class.java).registerDisplayListener(this, null)
        registered = true
        DesktopSessions.attach(target, this)
    }

    private fun verifyTarget(): Boolean {
        if (DesktopRoutes.current(this) == target && DesktopRoutes.display(this, target) != null) return true
        if (!isFinishing) {
            message("Android could not keep the desktop on that display. Open the phone desktop for mirroring.")
            finishAndRemoveTask()
        }
        return false
    }

    private fun buildDesk(query: String) {
        val root = column()
        val location = if (target == Display.DEFAULT_DISPLAY) "Phone" else DesktopRoutes.display(this, target)?.name.orEmpty()
        root.addView(TvScreenFit.clockStrip(this, location), LinearLayout.LayoutParams(-1, TvScreenFit.stripHeight(this)))

        val workspace = row()
        root.grow(workspace)
        val railScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = false
        }
        workspace.addView(railScroll, LinearLayout.LayoutParams(dp(98), -1))
        val rail = column().apply { setPadding(dp(4), dp(4), dp(4), dp(4)) }
        railScroll.addView(rail)
        rail.block(action("Desktop") { changePage(false) })
        rail.block(action("Apps", true) { changePage(true) }, 4)
        barSetup = action("Keep apps wide") { askBarPermission() }
        rail.block(barSetup, 4)
        lateinit var more: TextView
        more = action("•••") { options(more) }.apply { contentDescription = "Desktop options" }
        rail.block(more, 4)
        recentBar = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        rail.block(recentBar, 4)

        val body = column().apply { setPadding(dp(8), 0, dp(8), 0) }
        workspace.addView(body, LinearLayout.LayoutParams(0, -1, 1f))
        search = EditText(this).apply {
            hint = "Search apps"
            contentDescription = "Search apps"
            isSingleLine = true
            textSize = 15f
            setTextColor(LIGHT)
            setHintTextColor(MUTED)
            setPadding(dp(14), 0, dp(14), 0)
            background = shape(PANEL, EDGE)
            setText(query)
            doAfterTextChanged { render() }
        }
        body.addView(search, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(4) })
        val stage = FrameLayout(this)
        grid = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(120)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            selector = shape(android.graphics.Color.TRANSPARENT, MINT)
            setDrawSelectorOnTop(true)
            verticalSpacing = dp(6)
            horizontalSpacing = dp(7)
            setPadding(0, dp(6), 0, dp(6))
            clipToPadding = false
            adapter = tiles
            setOnItemClickListener { _, _, position, _ -> launch(visibleApps[position]) }
            setOnItemLongClickListener { _, _, position, _ -> appMenu(visibleApps[position]); true }
        }
        stage.addView(grid, FrameLayout.LayoutParams(-1, -1))
        empty = text("", 16, MUTED).apply { gravity = Gravity.CENTER }
        stage.addView(empty, FrameLayout.LayoutParams(-1, -1))
        stage.contentDescription = "Desktop workspace"
        body.grow(stage)

        // Keep the keyboard hidden until the user selects the search field.
        root.isFocusableInTouchMode = true
        root.requestFocus()
        surface(root, immersive = true)
        root.background = DesktopBackdrop()
        render()
    }

    private fun changePage(apps: Boolean, keyboard: Boolean = false) {
        allApps = apps
        if (!apps) {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
            search.setText("")
        }
        render()
        grid.setSelection(0)
        if (keyboard) {
            search.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
        } else grid.requestFocus()
    }

    private fun render() {
        if (!::grid.isInitialized || !::recentBar.isInitialized) return
        barSetup.visibility = if (target == Display.DEFAULT_DISPLAY && (!PhoneDeskService.allowed(this) || !PhoneDeskService.desired(this))) View.VISIBLE else View.GONE
        search.visibility = if (allApps) View.VISIBLE else View.GONE
        val query = search.text.toString().trim()
        val pins = catalog.pins()
        visibleApps = entries.filter { (allApps || it.key in pins) && (!allApps || it.title.contains(query, true)) }
        tiles.notifyDataSetChanged()
        empty.visibility = if (visibleApps.isEmpty()) View.VISIBLE else View.GONE
        empty.text = if (allApps) "No matching apps" else "Open Apps and hold an app to pin it here."
        recentBar.removeAllViews()
        val count = ((resources.configuration.screenWidthDp - 320) / 48).coerceIn(0, 5)
        catalog.recent().mapNotNull { key -> entries.firstOrNull { it.key == key } }.take(count).forEach { app ->
            val button = FrameLayout(this).apply {
                contentDescription = "Reopen ${app.title}"
                isFocusable = true
                background = focusSurface(INK, INK)
                addView(icon(app, 16), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
                setOnClickListener { launch(app) }
                setOnLongClickListener { appMenu(app); true }
            }
            recentBar.addView(button, LinearLayout.LayoutParams(dp(46), dp(48)))
        }
    }

    private fun options(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("TV screen fit").setOnMenuItemClickListener {
                startActivity(android.content.Intent(this@DesktopWorkspaceActivity, TvScreenFitActivity::class.java).putExtra(DesktopRoutes.TARGET, target))
                true
            }
            menu.add("Manage pinned apps").setOnMenuItemClickListener { managePins(); true }
            if (DesktopRoutes.layouts(this@DesktopWorkspaceActivity).size > 1) {
                menu.add("App layout · ${catalog.layout.label}").setOnMenuItemClickListener { chooseLayout(); true }
            }
            if (target == Display.DEFAULT_DISPLAY) {
                val on = PhoneDeskService.running != null
                menu.add(if (on) "Turn off desktop bar" else "Enable desktop bar").setOnMenuItemClickListener {
                    if (on) {
                        PhoneDeskService.setDesired(this@DesktopWorkspaceActivity, false)
                        stopService(Intent(this@DesktopWorkspaceActivity, PhoneDeskService::class.java))
                        render()
                    } else askBarPermission()
                    true
                }
                menu.add("Choose Home launcher").setOnMenuItemClickListener { DesktopHomeActivity.choose(this@DesktopWorkspaceActivity); true }
            }
            menu.add("End desktop").setOnMenuItemClickListener { endDesk(); true }
        }.show()
    }

    private fun managePins() {
        val pins = catalog.pins()
        val choices = entries.toList()
        AlertDialog.Builder(this).setTitle("Pinned apps")
            .setMultiChoiceItems(choices.map { it.title }.toTypedArray(), choices.map { it.key in pins }.toBooleanArray()) { _, i, _ ->
                catalog.togglePin(choices[i].key)
                render()
            }.setPositiveButton("Done", null).show()
    }

    private fun appMenu(app: DeskApp) {
        val pin = if (app.key in catalog.pins()) "Unpin from desktop" else "Pin to desktop"
        val choices = linkedMapOf<String, () -> Unit>(
            "Open full screen" to { launch(app, WindowLayout.FULL) },
            pin to { catalog.togglePin(app.key); render() }
        )
        if (app.phoneCamera) choices["Open original phone camera"] = {
            DesktopRoutes.start(this, target, app.intent())?.let(::message)
        }
        if (WindowLayout.BESIDE in DesktopRoutes.layouts(this)) {
            choices["Open beside desktop"] = { launch(app, WindowLayout.BESIDE) }
        }
        if (DesktopRoutes.allowsWindows(this)) choices["Choose window size…"] = { chooseLayout(app) }
        DeskWeb.website(app.component.packageName)?.let { url ->
            choices["Open desktop website"] = { openWebsite(url) }
        }
        AlertDialog.Builder(this).setTitle(app.title).setItems(choices.keys.toTypedArray()) { _, i ->
            choices.values.elementAt(i).invoke()
        }.show()
    }

    private fun chooseLayout(app: DeskApp? = null) {
        val sizes = DesktopRoutes.layouts(this)
        AlertDialog.Builder(this).setTitle("App layout")
            .setSingleChoiceItems(sizes.map { it.label }.toTypedArray(), sizes.indexOf(catalog.layout)) { dialog, i ->
                dialog.dismiss()
                if (app == null) catalog.layout = sizes[i] else launch(app, sizes[i])
            }.setNegativeButton("Cancel", null).show()
    }

    private fun askBarPermission(app: DeskApp? = null, layout: WindowLayout = catalog.layout) {
        PhoneDeskService.setDesired(this, true)
        if (PhoneDeskService.allowed(this)) {
            PhoneDeskService.ensure(this)
            render()
            if (app != null) launchWhenReady(app, layout)
            return
        }
        AlertDialog.Builder(this).setTitle("Keep apps wide")
            .setMessage("Allow Display over other apps for “${applicationInfo.loadLabel(packageManager)}”. The Desk button stays above apps and requests landscape until you end this session.")
            .setPositiveButton("Open settings") { _, _ ->
                waitingForPermission = app?.key
                pendingLayout = layout
                try {
                    startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), 82)
                } catch (_: ActivityNotFoundException) {
                    waitingForPermission = null
                    message("Open Android Settings → Special app access → Display over other apps.")
                }
            }.setNeutralButton(if (app == null) "Later" else "Open normally") { _, _ ->
                if (app != null) startApp(app, layout)
            }.setNegativeButton("Cancel", null).show()
    }

    @Deprecated("Platform settings result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 82) {
            val key = waitingForPermission
            waitingForPermission = null
            if (PhoneDeskService.allowed(this)) {
                key?.let { intent.putExtra(DesktopRoutes.OPEN_APP, it); intent.putExtra("desktop.pendingLayout", pendingLayout.name) }
            } else message("Desktop bar permission is off. You can still use Desktop Browser or open apps normally.")
        }
    }

    private fun openWebsite(url: String) {
        DesktopRoutes.start(this, target, DesktopBrowserActivity.request(this, target, url))?.let(::message)
    }

    private fun launch(app: DeskApp, layout: WindowLayout = catalog.layout) {
        if (!verifyTarget()) return
        val external = target == Display.DEFAULT_DISPLAY && app.info != null && !app.phoneCamera
        if (external && PhoneDeskService.desired(this)) {
            if (!PhoneDeskService.allowed(this)) { askBarPermission(app, layout); return }
            launchWhenReady(app, layout)
        } else startApp(app, layout)
    }

    private fun launchWhenReady(app: DeskApp, layout: WindowLayout) {
        if (PhoneDeskService.running != null) { startApp(app, layout); return }
        pendingLaunch = app
        pendingLayout = layout
        pendingSince = SystemClock.uptimeMillis()
        PhoneDeskService.ensure(this)
        window.decorView.removeCallbacks(waitForBar)
        window.decorView.post(waitForBar)
    }

    private fun startApp(app: DeskApp, layout: WindowLayout) {
        val request = when {
            app.phoneCamera || app.component.className == TvCameraActivity::class.java.name -> TvCameraActivity.request(this, target)
            app.component.className == DesktopBrowserActivity::class.java.name -> DesktopBrowserActivity.request(this, target)
            else -> app.intent()
        }
        if (app.info == null && target == Display.DEFAULT_DISPLAY) request.putExtra(DesktopRoutes.PHONE_TOOL, true)
        if (app.info == null && layout != WindowLayout.FULL) {
            request.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        val effective = layout.takeIf { it in DesktopRoutes.layouts(this) } ?: WindowLayout.FULL
        val error = DesktopRoutes.start(this, target, request, effective)
        if (error == null) {
            catalog.opened(app.key)
            render()
        } else message(error)
    }

    private fun endDesk() {
        if (target == Display.DEFAULT_DISPLAY) PhoneDeskService.end(this) else finishAndRemoveTask()
    }

    private fun icon(app: DeskApp, size: Int): View {
        val state = icons.get(app.key)
        val drawable = state?.newDrawable(resources) ?: runCatching { app.icon(this) }.getOrNull()?.also {
            it.constantState?.let { cached -> icons.put(app.key, cached) }
        }
        if (drawable != null) return ImageView(this).apply { setImageDrawable(drawable); scaleType = ImageView.ScaleType.FIT_CENTER }
        return text(app.glyph.ifEmpty { app.title.take(1) }, size, MINT, true).apply { gravity = Gravity.CENTER }
    }

    private inner class Tiles : BaseAdapter() {
        override fun getCount() = visibleApps.size
        override fun getItem(position: Int) = visibleApps[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val app = getItem(position)
            val tile = convertView as? LinearLayout ?: column().apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(82))
                background = focusSurface(PANEL, EDGE)
                addView(FrameLayout(this@DesktopWorkspaceActivity), LinearLayout.LayoutParams(dp(34), dp(34)))
                addView(text("", 13).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
            (tile.getChildAt(0) as FrameLayout).apply { removeAllViews(); addView(icon(app, 24)) }
            (tile.getChildAt(1) as TextView).text = app.title
            tile.contentDescription = app.title
            return tile
        }
    }

    private fun refreshApps() {
        val request = ++generation
        worker.execute {
            val updated = catalog.installed()
            runOnUiThread {
                if (request == generation && !isDestroyed && !isFinishing) {
                    entries = updated
                    ready = true
                    render()
                    openPending()
                }
            }
        }
    }

    private fun openPending() {
        if (!ready || !resumed || isFinishing) return
        if (intent.getBooleanExtra(DesktopRoutes.SHOW_APPS, false)) {
            intent.removeExtra(DesktopRoutes.SHOW_APPS)
            changePage(true)
        }
        val key = intent.getStringExtra(DesktopRoutes.OPEN_APP) ?: return
        intent.removeExtra(DesktopRoutes.OPEN_APP)
        val app = entries.firstOrNull { it.key == key }
        val layout = WindowLayout.entries.firstOrNull { it.name == intent.getStringExtra("desktop.pendingLayout") } ?: catalog.layout
        intent.removeExtra("desktop.pendingLayout")
        val choose = intent.getBooleanExtra(DesktopRoutes.APP_LAYOUT, false)
        intent.removeExtra(DesktopRoutes.APP_LAYOUT)
        if (app == null) message("This app is no longer available.") else if (choose) appMenu(app) else launch(app, layout)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (verifyTarget()) openPending()
    }

    override fun onStart() {
        super.onStart()
        if (!isFinishing && ::catalog.isInitialized) refreshApps()
    }
    override fun onResume() {
        super.onResume()
        if (!isFinishing && verifyTarget()) {
            resumed = true
            if (target == Display.DEFAULT_DISPLAY) PhoneDeskService.ensure(this)
            render()
            if (pendingLaunch != null) window.decorView.post(waitForBar)
            openPending()
        }
    }
    override fun onPause() { resumed = false; super.onPause() }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("grant_app", waitingForPermission)
        out.putString("grant_layout", pendingLayout.name)
        if (::search.isInitialized) {
            out.putBoolean("apps", allApps)
            out.putString("query", search.text.toString())
        }
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(waitForBar)
        if (target == Display.DEFAULT_DISPLAY && isFinishing && registered) {
            TvSizeSession.end(this)
            stopService(Intent(this, PhoneDeskService::class.java))
        }
        if (registered) getSystemService(DisplayManager::class.java).unregisterDisplayListener(this)
        DesktopSessions.detach(target, this)
        generation++
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onDisplayRemoved(displayId: Int) { if (displayId == target) finishAndRemoveTask() }
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayChanged(displayId: Int) { if (displayId == target && !isFinishing) verifyTarget() }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_K) { changePage(true, true); return true }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE && allApps) { changePage(false); return true }
        return super.onKeyUp(keyCode, event)
    }

    @Deprecated("Platform back dispatch on supported Android releases")
    override fun onBackPressed() {
        if (allApps) changePage(false) else endDesk()
    }
}
