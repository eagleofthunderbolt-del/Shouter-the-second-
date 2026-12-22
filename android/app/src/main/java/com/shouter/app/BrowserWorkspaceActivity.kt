package com.shouter.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Multi-panel workspace for isolated browser profiles.
 * Saved profiles are unlimited; at most two WebViews are live simultaneously.
 * Collapsing a panel destroys its WebView but retains its named WebKit data.
 */
class BrowserWorkspaceActivity : Activity() {
    private var dark = false
    private var backgroundColor = Color.rgb(245, 241, 232)
    private var surfaceColor = Color.rgb(255, 252, 245)
    private var raisedColor = Color.rgb(238, 232, 220)
    private var textColor = Color.rgb(43, 40, 34)
    private var mutedColor = Color.rgb(111, 105, 94)
    private var accentColor = Color.rgb(148, 117, 68)
    private var borderColor = Color.rgb(224, 216, 199)
    private lateinit var panelList: LinearLayout
    private lateinit var emptyState: TextView
    private val panels = linkedMapOf<String, Panel>()
    private val expandedOrder = mutableListOf<String>()

    private inner class Panel(var profile: BrowserProfile) {
        lateinit var card: LinearLayout
        lateinit var body: LinearLayout
        lateinit var toggle: Button
        var webView: WebView? = null
        var address: EditText? = null
        var status: TextView? = null
        var monitor: InternalBrowserCommandMonitor? = null
        var expanded = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(resolveTheme())
        super.onCreate(savedInstanceState)
        resolveColors()
        if (!BrowserProfileRepository.supportsIsolatedProfiles()) {
            AlertDialog.Builder(this)
                .setTitle("Isolated browser profiles unavailable")
                .setMessage("Update Android System WebView. Shouter will not mix website logins by falling back to a shared session.")
                .setPositiveButton("Close") { _, _ -> finish() }
                .show()
            return
        }
        buildShell()
        BrowserProfileRepository.profiles(this).forEach { addPanel(it) }
        updateEmptyState()
        val restoreIds = savedInstanceState?.getStringArrayList(STATE_EXPANDED)
        val initialId = intent.getStringExtra(EXTRA_PROFILE_ID)
        val requested = restoreIds ?: listOfNotNull(initialId)
        requested.distinct().take(MAX_ACTIVE_PANELS).forEach { id ->
            panels[id]?.let(::expandPanel)
        }
    }

    private fun buildShell() {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(backgroundColor)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(18), dp(14), dp(24))
        }
        scroll.addView(content)
        content.addView(text("SHOUTER BROWSER WORKSPACE", 11f, accentColor, true), matchWrap())
        content.addView(text("Your browser panels", 27f, textColor, true), matchWrap().apply { topMargin = dp(5) })
        content.addView(text(
            "Each panel has its own login session. Add as many profiles as you need; up to two pages stay active together to protect tablet memory.",
            13f, mutedColor
        ), matchWrap().apply { topMargin = dp(5); bottomMargin = dp(12) })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(actionButton("+ Add browser", true) { addBrowser() },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        actions.addView(actionButton("Manage", false) {
            startActivity(android.content.Intent(this@BrowserWorkspaceActivity, BrowserManagerActivity::class.java))
        }, LinearLayout.LayoutParams(dp(104), dp(46)).apply { leftMargin = dp(8) })
        content.addView(actions, matchWrap().apply { bottomMargin = dp(12) })

        emptyState = text(
            "No browsers yet. Add a browser to create an independent website login.",
            14f, mutedColor
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(30), dp(18), dp(30))
            background = rounded(surfaceColor, dp(14), borderColor)
        }
        content.addView(emptyState, matchWrap())
        panelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(panelList, matchWrap())
        setContentView(scroll)
    }

    private fun addPanel(profile: BrowserProfile) {
        if (panels.containsKey(profile.id)) return
        val panel = Panel(profile)
        panel.card = card()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text(profile.label, 16f, textColor, true), LinearLayout.LayoutParams(0, -2, 1f))
        panel.toggle = actionButton("Open", true) { togglePanel(profile.id) }
        header.addView(panel.toggle, LinearLayout.LayoutParams(dp(94), dp(40)))
        panel.card.addView(header, matchWrap())
        panel.body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.card.addView(panel.body, matchWrap())
        panelList.addView(panel.card, matchWrap().apply { bottomMargin = dp(10) })
        panels[profile.id] = panel
    }

    private fun updateEmptyState() {
        emptyState.visibility = if (panels.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun addBrowser() {
        try {
            val profile = BrowserProfileRepository.create(this)
            addPanel(profile)
            updateEmptyState()
            panels[profile.id]?.let(::expandPanel)
            Toast.makeText(this, "Created \${profile.label}", Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(this, error.message ?: "Could not create browser.", Toast.LENGTH_LONG).show()
        }
    }

    private fun togglePanel(id: String) {
        val panel = panels[id] ?: return
        if (panel.expanded) collapsePanel(panel) else expandPanel(panel)
    }

    private fun expandPanel(panel: Panel) {
        if (panel.expanded) return
        panel.profile = BrowserProfileRepository.find(this, panel.profile.id) ?: panel.profile
        if (expandedOrder.size >= MAX_ACTIVE_PANELS) {
            expandedOrder.firstOrNull()?.let(panels::get)?.let(::collapsePanel)
        }

        val webView = WebView(this)
        try {
            WebViewCompat.setProfile(webView, BrowserProfileRepository.profileName(panel.profile.id))
        } catch (error: Exception) {
            webView.destroy()
            Toast.makeText(this, error.message ?: "Could not open isolated browser profile.", Toast.LENGTH_LONG).show()
            return
        }

        val address = EditText(this).apply {
            setSingleLine(true)
            textSize = 13f
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            hint = "Website address"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setText(panel.profile.lastUrl)
            background = rounded(surfaceColor, dp(10), borderColor)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) { navigate(panel); true } else false
            }
        }
        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(address, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(actionButton("Go", true) { navigate(panel) },
                LinearLayout.LayoutParams(dp(62), dp(44)).apply { leftMargin = dp(6) })
        }
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nav.addView(actionButton("Back", false) {
            panel.webView?.let { if (it.canGoBack()) it.goBack() }
        }, equalButton())
        nav.addView(actionButton("Forward", false) {
            panel.webView?.let { if (it.canGoForward()) it.goForward() }
        }, equalButton())
        nav.addView(actionButton("Reload", false) { panel.webView?.reload() }, equalButton())
        nav.addView(actionButton("Understand", true) { inspectPage(panel) },
            LinearLayout.LayoutParams(0, dp(38), 1.35f))

        val status = text("Page interpreter ready", 11f, mutedColor)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
        }
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank()) {
                    address.setText(url)
                    BrowserProfileRepository.saveLastUrl(this@BrowserWorkspaceActivity, panel.profile.id, url)
                }
                status.text = "Loading page…"
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) {
                    address.setText(url)
                    BrowserProfileRepository.saveLastUrl(this@BrowserWorkspaceActivity, panel.profile.id, url)
                }
                BrowserAutomationEngine.inspect(webView) { model ->
                    if (panel.webView === webView && model != null) status.text = "Understood · \${model.controls.size} controls"
                    else if (panel.webView === webView) status.text = "Page loaded · interpretation unavailable"
                }
            }
        }

        panel.body.removeAllViews()
        panel.body.addView(addressRow, matchWrap().apply { topMargin = dp(10) })
        panel.body.addView(nav, matchWrap().apply { topMargin = dp(6) })
        panel.body.addView(webView, LinearLayout.LayoutParams(-1, dp(360)).apply { topMargin = dp(6) })
        panel.body.addView(status, matchWrap().apply { topMargin = dp(5) })
        panel.webView = webView
        panel.address = address
        panel.status = status
        panel.expanded = true
        panel.toggle.text = "Collapse"
        expandedOrder.remove(panel.profile.id)
        expandedOrder.add(panel.profile.id)

        panel.monitor = InternalBrowserCommandMonitor(this, webView) { message ->
            runOnUiThread {
                if (panel.webView === webView) {
                    status.text = message
                    Toast.makeText(this@BrowserWorkspaceActivity, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
        panel.profile.lastUrl.takeIf(String::isNotBlank)?.let(webView::loadUrl)
    }

    private fun collapsePanel(panel: Panel) {
        val webView = panel.webView ?: return
        panel.monitor?.stop()
        panel.monitor = null
        savePanel(panel)
        webView.onPause()
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
        panel.body.removeAllViews()
        panel.webView = null
        panel.address = null
        panel.status = null
        panel.expanded = false
        panel.toggle.text = "Open"
        expandedOrder.remove(panel.profile.id)
    }

    private fun savePanel(panel: Panel) {
        val current = panel.webView?.url
        val entered = panel.address?.text?.toString()?.trim()
        val url = current?.takeIf(String::isNotBlank) ?: entered
        if (!url.isNullOrBlank()) BrowserProfileRepository.saveLastUrl(this, panel.profile.id, url)
        try {
            panel.webView?.let { WebViewCompat.getProfile(it).cookieManager.flush() }
        } catch (_: Exception) {
            // Profile storage is provider-managed; flush is best-effort.
        }
    }

    private fun navigate(panel: Panel) {
        val entered = panel.address?.text?.toString()?.trim().orEmpty()
        if (entered.isBlank()) return
        val target = when {
            entered.startsWith("https://", true) || entered.startsWith("http://", true) -> entered
            entered.any(Char::isWhitespace) -> "https://www.google.com/search?q=" + Uri.encode(entered)
            else -> "https://$entered"
        }
        panel.webView?.loadUrl(target)
    }

    private fun inspectPage(panel: Panel) {
        val webView = panel.webView ?: return
        BrowserAutomationEngine.inspect(webView) { model ->
            if (model == null || panel.webView !== webView) {
                Toast.makeText(this, "Page model is not available yet.", Toast.LENGTH_SHORT).show()
                return@inspect
            }
            val report = buildString {
                appendLine("TITLE: \${model.title}")
                appendLine("URL: \${model.url}")
                appendLine()
                appendLine("VISIBLE PAGE TEXT")
                appendLine(model.visibleText.take(4000).ifBlank { "(No visible text)" })
                appendLine()
                appendLine("INTERACTIVE ELEMENTS (\${model.controls.size})")
                model.controls.take(25).forEach { control ->
                    val label = control.label.ifBlank { control.placeholder }.ifBlank { "(unlabelled)" }
                    appendLine("\${control.tag} · $label · \${control.selector}")
                }
            }
            AlertDialog.Builder(this)
                .setTitle("\${panel.profile.label} · page model")
                .setMessage(report)
                .setPositiveButton("Close", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        expandedOrder.toList().forEach { id ->
            panels[id]?.let { it.webView?.onResume(); it.monitor?.start() }
        }
    }

    override fun onPause() {
        expandedOrder.toList().forEach { id ->
            panels[id]?.let { it.monitor?.stop(); savePanel(it); it.webView?.onPause() }
        }
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList(STATE_EXPANDED, ArrayList(expandedOrder))
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        panels.values.toList().forEach { panel ->
            panel.monitor?.stop()
            panel.webView?.let { webView ->
                savePanel(panel)
                (webView.parent as? android.view.ViewGroup)?.removeView(webView)
                webView.stopLoading()
                webView.destroy()
            }
            panel.webView = null
        }
        super.onDestroy()
    }

    private fun resolveTheme(): Int {
        val selected = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE).getString("ui_theme", "system")
        return when (selected) {
            "dark" -> R.style.Theme_Shouter_Dark
            "light" -> R.style.Theme_Shouter_Light
            else -> {
                val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                if (night) R.style.Theme_Shouter_Dark else R.style.Theme_Shouter_Light
            }
        }
    }

    private fun resolveColors() {
        val selected = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE).getString("ui_theme", "system")
        dark = selected == "dark" || (selected == "system" &&
            (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES)
        if (dark) {
            backgroundColor = Color.rgb(16, 17, 20)
            surfaceColor = Color.rgb(25, 26, 31)
            raisedColor = Color.rgb(34, 36, 43)
            textColor = Color.rgb(242, 237, 225)
            mutedColor = Color.rgb(174, 169, 157)
            accentColor = Color.rgb(198, 166, 107)
            borderColor = Color.rgb(61, 58, 51)
        }
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(12))
        background = rounded(surfaceColor, dp(14), borderColor)
    }
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            includeFontPadding = true
        }
    private fun actionButton(label: String, primary: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(if (primary) if (dark) Color.rgb(24, 22, 18) else Color.WHITE else textColor)
            background = rounded(if (primary) accentColor else raisedColor, dp(10), if (primary) accentColor else borderColor)
            minimumHeight = dp(38)
            stateListAnimator = null
            setOnClickListener { action() }
        }
    private fun rounded(color: Int, radius: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
        setStroke(dp(1), stroke)
    }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)
    private fun equalButton() = LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PROFILE_ID = "com.shouter.app.extra.WORKSPACE_PROFILE_ID"
        private const val STATE_EXPANDED = "workspace_expanded_profiles"
        private const val MAX_ACTIVE_PANELS = 2
    }
}
