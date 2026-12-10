package com.surafel.audio.desktop

import android.app.AlertDialog
import android.content.Intent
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
import android.widget.PopupMenu
import android.widget.TextClock
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import java.util.concurrent.Executors

class DesktopWorkspaceActivity : DesktopPage(), DisplayManager.DisplayListener {
    private lateinit var catalog: DesktopCatalog
    private lateinit var grid: GridView
    private lateinit var search: EditText
    private lateinit var title: TextView
    private lateinit var empty: TextView
    private lateinit var recentBar: LinearLayout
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
        catalog = DesktopCatalog(this)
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
        val body = column().apply { setPadding(dp(18), dp(8), dp(18), dp(4)) }
        root.grow(body)
        val heading = row()
        title = text("", 26, LIGHT, true)
        heading.grow(title)
        val location = if (target == Display.DEFAULT_DISPLAY) "Phone" else DesktopRoutes.display(this, target)?.name.orEmpty()
        heading.addView(text(location, 13, MUTED).apply {
            maxWidth = dp(170)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        body.block(heading)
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
        body.grow(stage)

        val bar = row().apply {
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setBackgroundColor(INK)
        }
        bar.addView(action("Desktop") { changePage(false) })
        bar.addView(action("Apps", true) { changePage(true) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(5) })
        recentBar = row().apply { setPadding(dp(6), 0, 0, 0) }
        bar.grow(recentBar)
        val clock = TextClock(this).apply {
            setTextColor(MUTED)
            textSize = 14f
            setPadding(dp(2), 0, dp(8), 0)
        }
        bar.addView(clock)
        lateinit var more: TextView
        more = action("•••") { options(more) }.apply { contentDescription = "Desktop options" }
        bar.addView(more)
        root.block(bar)
        // Keep the keyboard hidden until the user selects the search field.
        root.isFocusableInTouchMode = true
        root.requestFocus()
        surface(root, immersive = true)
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
        title.text = if (allApps) "Apps" else "Pinned apps"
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
            menu.add("Manage pinned apps").setOnMenuItemClickListener { managePins(); true }
            if (DesktopRoutes.allowsWindows(this@DesktopWorkspaceActivity)) {
                menu.add("App window size · ${catalog.layout.label}").setOnMenuItemClickListener { chooseLayout(); true }
            }
            menu.add("End desktop").setOnMenuItemClickListener { finishAndRemoveTask(); true }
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
        val choices = mutableListOf("Open", pin)
        if (DesktopRoutes.allowsWindows(this)) choices.add("Open with window size…")
        AlertDialog.Builder(this).setTitle(app.title).setItems(choices.toTypedArray()) { _, i ->
            when (i) {
                0 -> launch(app)
                1 -> { catalog.togglePin(app.key); render() }
                2 -> chooseLayout(app)
            }
        }.show()
    }

    private fun chooseLayout(app: DeskApp? = null) {
        val sizes = WindowLayout.entries
        AlertDialog.Builder(this).setTitle("App window size")
            .setSingleChoiceItems(sizes.map { it.label }.toTypedArray(), catalog.layout.ordinal) { dialog, i ->
                dialog.dismiss()
                if (app == null) catalog.layout = sizes[i] else launch(app, sizes[i])
            }.setNegativeButton("Cancel", null).show()
    }

    private fun launch(app: DeskApp, layout: WindowLayout = catalog.layout) {
        if (!verifyTarget()) return
        val intent = app.intent()
        // Internal tools normally stay in the desk task so Back returns to the desk.
        // A requested freeform window needs a separate activity task even for an Audio tool.
        if (app.info == null && layout != WindowLayout.FULL && DesktopRoutes.allowsWindows(this)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        val error = DesktopRoutes.start(this, target, intent, layout)
        if (error == null) {
            catalog.opened(app.key)
            render()
        } else message(error)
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
        val key = intent.getStringExtra(DesktopRoutes.OPEN_APP) ?: return
        if (!ready || !resumed || isFinishing) return
        intent.removeExtra(DesktopRoutes.OPEN_APP)
        val app = entries.firstOrNull { it.key == key }
        if (app == null) message("This app is no longer available.") else launch(app)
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
            openPending()
        }
    }
    override fun onPause() { resumed = false; super.onPause() }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (::search.isInitialized) {
            out.putBoolean("apps", allApps)
            out.putString("query", search.text.toString())
        }
    }

    override fun onDestroy() {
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
        if (allApps) changePage(false) else finishAndRemoveTask()
    }
}
