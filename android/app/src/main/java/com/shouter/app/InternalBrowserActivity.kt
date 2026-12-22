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
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** One browser window bound permanently to one isolated WebKit profile. */
class InternalBrowserActivity : Activity() {
    private lateinit var profile: BrowserProfile
    private lateinit var webView: WebView
    private lateinit var addressField: EditText
    private lateinit var pageStatus: TextView
    private var commandMonitor: InternalBrowserCommandMonitor? = null
    private var dark = false
    private var backgroundColor = Color.rgb(245, 241, 232)
    private var surfaceColor = Color.rgb(255, 252, 245)
    private var raisedColor = Color.rgb(238, 232, 220)
    private var textColor = Color.rgb(43, 40, 34)
    private var mutedColor = Color.rgb(111, 105, 94)
    private var accentColor = Color.rgb(148, 117, 68)
    private var borderColor = Color.rgb(224, 216, 199)

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(resolveTheme())
        super.onCreate(savedInstanceState)
        resolveColors()

        val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
        if (profileId.isNullOrBlank()) {
            finish()
            return
        }
        profile = BrowserProfileRepository.find(this, profileId) ?: run {
            Toast.makeText(this, "Browser profile not found.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            AlertDialog.Builder(this)
                .setTitle("Isolated browser profiles unavailable")
                .setMessage("Update Android System WebView. Shouter will not open this profile in a shared browser session.")
                .setPositiveButton("Close") { _, _ -> finish() }
                .show()
            return
        }

        buildBrowser()
    }

    private fun buildBrowser() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        val title = TextView(this).apply {
            text = profile.label
            textSize = 18f
            setTextColor(textColor)
            setTypeface(typeface, Typeface.BOLD)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionButton("Profiles", false) { finish() }, LinearLayout.LayoutParams(-2, dp(42)))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        addressField = EditText(this).apply {
            setSingleLine(true)
            textSize = 14f
            setTextColor(textColor)
            setHintTextColor(mutedColor)
            hint = "Enter website address"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setText(profile.lastUrl)
            background = rounded(surfaceColor, dp(12), borderColor)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    navigate()
                    true
                } else false
            }
        }
        addressRow.addView(addressField, LinearLayout.LayoutParams(0, dp(48), 1f))
        addressRow.addView(actionButton("Go", true) { navigate() }, LinearLayout.LayoutParams(dp(64), dp(48)).apply {
            leftMargin = dp(8)
        })
        root.addView(addressRow, LinearLayout.LayoutParams(-1, -2))

        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(6))
        }
        navigation.addView(actionButton("Back", false) {
            if (this@InternalBrowserActivity::webView.isInitialized && webView.canGoBack()) webView.goBack()
        }, equalButton())
        navigation.addView(actionButton("Forward", false) {
            if (this@InternalBrowserActivity::webView.isInitialized && webView.canGoForward()) webView.goForward()
        }, equalButton())
        navigation.addView(actionButton("Reload", false) {
            if (this@InternalBrowserActivity::webView.isInitialized) webView.reload()
        }, equalButton())
        navigation.addView(actionButton("Understand page", true) {
            inspectPage()
        }, LinearLayout.LayoutParams(0, dp(44), 1.5f).apply { leftMargin = dp(4) })
        root.addView(navigation, LinearLayout.LayoutParams(-1, -2))

        webView = WebView(this)
        try {
            // Must be the first WebView operation: it binds this instance to its
            // own persistent cookie, storage and service-worker profile.
            WebViewCompat.setProfile(webView, BrowserProfileRepository.profileName(profile.id))
        } catch (error: Exception) {
            Toast.makeText(this, error.message ?: "Could not open isolated profile.", Toast.LENGTH_LONG).show()
            webView.destroy()
            finish()
            return
        }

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
                    addressField.setText(url)
                    BrowserProfileRepository.saveLastUrl(this@InternalBrowserActivity, profile.id, url)
                }
                pageStatus.text = "Loading page…"
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) {
                    addressField.setText(url)
                    BrowserProfileRepository.saveLastUrl(this@InternalBrowserActivity, profile.id, url)
                }
                BrowserAutomationEngine.inspect(webView) { model ->
                    if (model != null) {
                        pageStatus.text = "Page understood · ${model.controls.size} controls identified"
                    } else {
                        pageStatus.text = "Page loaded · interpretation unavailable"
                    }
                }
            }
        }

        root.addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))
        pageStatus = TextView(this).apply {
            text = "Shouter page interpreter ready"
            textSize = 11f
            setTextColor(mutedColor)
            setPadding(dp(12), dp(6), dp(12), dp(8))
        }
        root.addView(pageStatus, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)

        commandMonitor = InternalBrowserCommandMonitor(this, webView) { message ->
            runOnUiThread {
                if (this@InternalBrowserActivity::pageStatus.isInitialized) {
                    pageStatus.text = message
                }
                Toast.makeText(this@InternalBrowserActivity, message, Toast.LENGTH_SHORT).show()
            }
        }

        if (profile.lastUrl.isNotBlank()) {
            webView.loadUrl(profile.lastUrl)
        }
    }

    private fun navigate() {
        val entered = addressField.text.toString().trim()
        if (entered.isBlank()) return
        val target = when {
            entered.startsWith("https://", true) || entered.startsWith("http://", true) -> entered
            entered.any(Char::isWhitespace) -> "https://www.google.com/search?q=" + Uri.encode(entered)
            else -> "https://$entered"
        }
        webView.loadUrl(target)
    }

    private fun inspectPage() {
        BrowserAutomationEngine.inspect(webView) { model ->
            if (model == null) {
                Toast.makeText(this, "The page model is not available yet.", Toast.LENGTH_SHORT).show()
                return@inspect
            }
            val report = buildString {
                appendLine("TITLE: ${model.title}")
                appendLine("URL: ${model.url}")
                appendLine()
                appendLine("VISIBLE PAGE TEXT")
                appendLine(model.visibleText.take(5000).ifBlank { "(No visible text)" })
                appendLine()
                appendLine("INTERACTIVE ELEMENTS (${model.controls.size})")
                model.controls.take(35).forEach { control ->
                    val label = control.label.ifBlank { control.placeholder }.ifBlank { "(unlabelled)" }
                    appendLine("${control.tag} · $label · ${control.selector}")
                }
            }
            AlertDialog.Builder(this)
                .setTitle("Shouter page model")
                .setMessage(report)
                .setPositiveButton("Close", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (this::webView.isInitialized) {
            webView.onResume()
            commandMonitor?.start()
        }
    }

    override fun onPause() {
        commandMonitor?.stop()
        if (this::webView.isInitialized) {
            saveSession()
            webView.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        commandMonitor?.stop()
        if (this::webView.isInitialized) {
            saveSession()
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Android 13; retained for Android 12 target devices.")
    override fun onBackPressed() {
        if (this::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }

    private fun saveSession() {
        val current = if (this::webView.isInitialized) webView.url else null
        if (!current.isNullOrBlank()) BrowserProfileRepository.saveLastUrl(this, profile.id, current)
        if (this::webView.isInitialized) {
            try {
                WebViewCompat.getProfile(webView).cookieManager.flush()
            } catch (_: Exception) {
                // WebView profile storage is persisted by the provider; flush is best-effort.
            }
        }
    }

    private fun resolveTheme(): Int {
        val selected = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
            .getString("ui_theme", "system")
        return when (selected) {
            "dark" -> R.style.Theme_Shouter_Dark
            "light" -> R.style.Theme_Shouter_Light
            else -> {
                val night = (resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                if (night) R.style.Theme_Shouter_Dark else R.style.Theme_Shouter_Light
            }
        }
    }

    private fun resolveColors() {
        val selected = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
            .getString("ui_theme", "system")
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

    private fun actionButton(label: String, primary: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(if (primary) if (dark) Color.rgb(24, 22, 18) else Color.WHITE else textColor)
            background = rounded(if (primary) accentColor else raisedColor, dp(10), if (primary) accentColor else borderColor)
            minimumHeight = dp(42)
            stateListAnimator = null
            setOnClickListener { action() }
        }

    private fun rounded(color: Int, radius: Int, stroke: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
        setStroke(dp(1), stroke)
    }

    private fun equalButton() = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
        rightMargin = dp(4)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PROFILE_ID = "com.shouter.app.extra.BROWSER_PROFILE_ID"
    }
}
