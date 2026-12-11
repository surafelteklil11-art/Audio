package com.surafel.audio.desktop

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import java.util.Locale

internal object DeskWeb {
    private val sites = mapOf(
        "com.google.android.youtube" to "https://www.youtube.com/",
        "com.instagram.android" to "https://www.instagram.com/",
        "com.facebook.katana" to "https://www.facebook.com/",
        "com.facebook.lite" to "https://www.facebook.com/",
        "org.telegram.messenger" to "https://web.telegram.org/",
        "com.whatsapp" to "https://web.whatsapp.com/",
        "com.zhiliaoapp.musically" to "https://www.tiktok.com/",
        "com.ss.android.ugc.trill" to "https://www.tiktok.com/",
        "com.twitter.android" to "https://x.com/"
    )
    fun website(packageName: String) = sites[packageName]
    fun fromInput(input: String): String? {
        val value = input.trim()
        if (value.isEmpty()) return null
        val scheme = Uri.parse(value).scheme?.lowercase(Locale.ROOT)
        if (scheme == "http" || scheme == "https") return value.takeIf { !Uri.parse(it).host.isNullOrBlank() }
        if (scheme != null && !Regex("""^[^/ ]+:[0-9]+(?:/.*)?$""").matches(value)) return null
        if (!value.any(Char::isWhitespace) && (value.substringBefore('/').contains('.') || value.startsWith("localhost"))) {
            return "https://$value".takeIf { !Uri.parse(it).host.isNullOrBlank() }
        }
        return Uri.parse("https://duckduckgo.com/").buildUpon().appendQueryParameter("q", value).build().toString()
    }
}

class DesktopBrowserActivity : DesktopPage() {
    internal companion object {
        private const val ADDRESS = "desktop.website"
        fun request(context: Context, displayId: Int, url: String? = null) =
            Intent(context, DesktopBrowserActivity::class.java).apply {
                data = Uri.parse("audio-desktop://browser/$displayId")
                addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(DesktopRoutes.TARGET, displayId)
                if (url != null) putExtra(ADDRESS, url)
            }
    }

    private lateinit var address: EditText
    private lateinit var panes: LinearLayout
    private lateinit var splitButton: TextView
    private lateinit var divider: View
    private val windows = mutableListOf<Pane>()
    private var active = 0
    private var split = false
    private var leftShare = .5f
    private var targetId = Display.DEFAULT_DISPLAY

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        targetId = intent.getIntExtra(DesktopRoutes.TARGET, Display.DEFAULT_DISPLAY)
        if (DesktopRoutes.current(this) != targetId) { finish(); return }
        if (targetId == Display.DEFAULT_DISPLAY) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val root = column()
        val bar = row().apply { setPadding(dp(4), 0, dp(4), 0) }
        bar.addView(action("Desk") {
            DesktopRoutes.start(this, targetId, DesktopRoutes.workspaceIntent(this, targetId))?.let(::message)
        })
        bar.addView(action("‹") { if (current().web.canGoBack()) current().web.goBack() }.apply { contentDescription = "Back in this window" })
        address = EditText(this).apply {
            hint = "Website or search"
            isSingleLine = true
            setSelectAllOnFocus(true)
            textSize = 14f
            setTextColor(LIGHT)
            setHintTextColor(MUTED)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(9), 0, dp(9), 0)
            background = shape(PANEL, EDGE, 9)
            setOnEditorActionListener { _, action, event ->
                if (action != EditorInfo.IME_ACTION_GO && !(event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) return@setOnEditorActionListener false
                val url = DeskWeb.fromInput(text.toString())
                if (url == null) message("Enter an HTTP or HTTPS website.") else {
                    navigate(url)
                    getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
                }
                true
            }
        }
        bar.addView(address, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        splitButton = action("Split") { toggleSplit() }
        bar.addView(splitButton)
        lateinit var menu: TextView
        menu = action("•••") { options(menu) }.apply { contentDescription = "Browser window options" }
        bar.addView(menu)
        root.block(bar)
        panes = row()
        root.grow(panes)
        root.isFocusableInTouchMode = true
        root.requestFocus()
        surface(root, true)
        divider = View(this).apply {
            contentDescription = "Resize browser windows"
            setBackgroundColor(EDGE)
            var startX = 0f
            var startShare = .5f
            setOnTouchListener { handle, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX
                        startShare = leftShare
                        handle.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                        val available = (panes.width - handle.width).coerceAtLeast(1)
                        leftShare = (startShare + (event.rawX - startX) / available).coerceIn(.2f, .8f)
                        resize()
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            handle.parent.requestDisallowInterceptTouchEvent(false)
                            if (kotlin.math.abs(event.rawX - startX) < dp(3)) handle.performClick()
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> handle.parent.requestDisallowInterceptTouchEvent(false)
                }
                true
            }
        }
        windows.add(Pane(state?.getBundle("pane0")))
        if (state?.getBundle("pane1") != null) windows.add(Pane(state.getBundle("pane1")))
        active = (state?.getInt("active") ?: 0).coerceIn(windows.indices)
        split = state?.getBoolean("split") == true && windows.size == 2
        leftShare = (state?.getFloat("share", .5f) ?: .5f).coerceIn(.2f, .8f)
        arrange()
        if (state == null) consumeAddress()
    }

    private inner class Pane(saved: Bundle?) {
        val frame = FrameLayout(this@DesktopBrowserActivity)
        val web = WebView(this@DesktopBrowserActivity)
        private val empty = text("Enter a website above", 16, MUTED).apply { gravity = Gravity.CENTER }
        var desktopSite = saved?.getBoolean("desktopSite", true) ?: true
        init {
            frame.setPadding(dp(2), dp(2), dp(2), dp(2))
            frame.addView(web, FrameLayout.LayoutParams(-1, -1))
            frame.addView(empty, FrameLayout.LayoutParams(-1, -1))
            web.setBackgroundColor(INK)
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
            }
            setAgent()
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.scheme?.lowercase(Locale.ROOT) !in setOf("https", "http")
                override fun onPageStarted(view: WebView, url: String?, icon: android.graphics.Bitmap?) {
                    empty.visibility = View.GONE
                    if (windows.getOrNull(active) === this@Pane && !address.hasFocus()) address.setText(url.orEmpty())
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    if (windows.getOrNull(active) === this@Pane && !address.hasFocus()) address.setText(url.orEmpty())
                }
            }
            web.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val index = windows.indexOf(this)
                    if (index >= 0 && (index != active || address.hasFocus())) select(index)
                }
                false
            }
            if (saved?.getBundle("history")?.let { web.restoreState(it) } != null) empty.visibility = View.GONE
        }

        fun setAgent() {
            val standard = WebSettings.getDefaultUserAgent(this@DesktopBrowserActivity)
            val version = Regex("""Chrome/([0-9.]+)""").find(standard)?.groupValues?.get(1)
            web.settings.userAgentString = if (desktopSite && version != null)
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version Safari/537.36" else standard
        }

        fun save() = Bundle().apply {
            putBoolean("desktopSite", desktopSite)
            putBundle("history", Bundle().also { web.saveState(it) })
        }

        fun close() {
            frame.removeView(web)
            web.stopLoading()
            web.destroy()
        }
    }

    private fun current() = windows[active]

    private fun select(index: Int) {
        active = index
        address.clearFocus()
        address.setText(current().web.url.orEmpty())
        windows.forEachIndexed { i, pane -> pane.frame.setBackgroundColor(if (split && i == index) MINT else INK) }
    }

    private fun arrange() {
        panes.removeAllViews()
        if (split) {
            panes.addView(windows[0].frame, LinearLayout.LayoutParams(0, -1, leftShare))
            panes.addView(divider, LinearLayout.LayoutParams(dp(10), -1))
            panes.addView(windows[1].frame, LinearLayout.LayoutParams(0, -1, 1 - leftShare))
        } else panes.addView(current().frame, LinearLayout.LayoutParams(-1, -1))
        splitButton.text = if (split) "Maximize" else "Split"
        select(active)
    }

    private fun resize() {
        if (!split) return
        for ((i, pane) in windows.withIndex()) {
            val p = pane.frame.layoutParams as LinearLayout.LayoutParams
            p.weight = if (i == 0) leftShare else 1 - leftShare
            pane.frame.layoutParams = p
        }
    }

    private fun toggleSplit() {
        if (windows.size == 1) { windows.add(Pane(null)); active = 1 }
        split = !split
        arrange()
    }

    private fun navigate(url: String) {
        address.clearFocus()
        current().web.requestFocus()
        current().web.loadUrl(url)
        address.setText(url)
    }

    private fun consumeAddress() {
        val requested = intent.getStringExtra(ADDRESS) ?: return
        intent.removeExtra(ADDRESS)
        if (Uri.parse(requested).scheme in setOf("https", "http")) navigate(requested)
    }

    private fun options(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("Forward").apply {
                isEnabled = current().web.canGoForward()
                setOnMenuItemClickListener { current().web.goForward(); true }
            }
            menu.add("Reload").setOnMenuItemClickListener { current().web.reload(); true }
            menu.add(if (current().desktopSite) "Use mobile site" else "Use desktop site").setOnMenuItemClickListener {
                current().apply { desktopSite = !desktopSite; setAgent(); web.reload() }; true
            }
            if (!split && windows.size == 2) menu.add("Switch window").setOnMenuItemClickListener { active = 1-active; arrange(); true }
            menu.add("Close window").setOnMenuItemClickListener {
                if (windows.size == 1) finishAndRemoveTask() else {
                    val closing = windows.removeAt(active)
                    panes.removeAllViews()
                    closing.close()
                    active = 0
                    split = false
                    arrange()
                }
                true
            }
        }.show()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); consumeAddress() }
    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        windows.forEachIndexed { i, pane -> state.putBundle("pane$i", pane.save()) }
        state.putInt("active", active); state.putBoolean("split", split); state.putFloat("share", leftShare)
    }
    @Deprecated("Platform back navigation")
    override fun onBackPressed() { if (current().web.canGoBack()) current().web.goBack() else finishAndRemoveTask() }
    override fun onDestroy() {
        if (::panes.isInitialized) panes.removeAllViews()
        windows.forEach { it.close() }
        super.onDestroy()
    }
}
