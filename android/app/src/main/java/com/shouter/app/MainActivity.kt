package com.shouter.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var detailView: TextView
    private lateinit var diagnosticsView: TextView
    private lateinit var palette: Palette
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            renderStatus()
            handler.postDelayed(this, 1000)
        }
    }

    private data class Palette(
        val background: Int,
        val surface: Int,
        val raised: Int,
        val text: Int,
        val muted: Int,
        val accent: Int,
        val accentText: Int,
        val border: Int,
        val success: Int
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(resolveTheme())
        super.onCreate(savedInstanceState)
        palette = currentPalette()

        val prefs = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(palette.background)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(26), dp(22), dp(32))
        }
        val screenWidth = resources.displayMetrics.widthPixels
        val contentWidth = minOf(screenWidth - dp(28), dp(760))
        scroll.addView(content, LinearLayout.LayoutParams(contentWidth, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        setContentView(root)

        val eyebrow = text("AUTOMATION MONITOR", 11f, palette.accent, true).apply {
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
        }
        content.addView(eyebrow, matchWrap().apply { bottomMargin = dp(8) })

        val title = text("Shouter", 34f, palette.text, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = -0.035f
        }
        content.addView(title, matchWrap())

        val subtitle = text("Quietly keeping your AI sessions moving.", 14f, palette.muted).apply {
            gravity = Gravity.CENTER
        }
        content.addView(subtitle, matchWrap().apply {
            topMargin = dp(5)
            bottomMargin = dp(24)
        })

        val statusCard = card()
        statusCard.addView(text("SYSTEM OVERVIEW", 11f, palette.accent, true).apply {
            letterSpacing = 0.12f
        }, matchWrap())
        statusView = text("", 15f, palette.text).apply {
            setLineSpacing(dp(5).toFloat(), 1f)
        }
        statusCard.addView(statusView, matchWrap().apply { topMargin = dp(14) })
        detailView = text("", 13f, palette.muted).apply {
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        statusCard.addView(detailView, matchWrap().apply { topMargin = dp(14) })
        content.addView(statusCard, matchWrap().apply { bottomMargin = dp(16) })

        val browserCard = card()
        browserCard.addView(text("INTERNAL BROWSER", 11f, palette.accent, true).apply {
            letterSpacing = 0.12f
        }, matchWrap())
        browserCard.addView(text(
            "Independent website sessions with built-in page understanding and Shouter automation.",
            13f, palette.muted
        ).apply { setPadding(0, dp(5), 0, dp(10)) }, matchWrap())
        addButton(browserCard, "Open browser workspace", true) {
            startActivity(Intent(this, BrowserManagerActivity::class.java))
        }
        content.addView(browserCard, matchWrap().apply { bottomMargin = dp(16) })

        val controlsCard = card()
        controlsCard.addView(text("CONTROLS", 11f, palette.accent, true).apply {
            letterSpacing = 0.12f
        }, matchWrap())
        controlsCard.addView(text("Choose what Shouter is allowed to do.", 13f, palette.muted).apply {
            setPadding(0, dp(5), 0, dp(12))
        }, matchWrap())

        val shouterSwitch = Switch(this).apply {
            text = "Shouter automation"
            textSize = 15f
            setTextColor(palette.text)
            isChecked = prefs.getBoolean(ShouterState.SHOUTER_ENABLED, true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(ShouterState.SHOUTER_ENABLED, checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Shouter ON" else "Shouter OFF", Toast.LENGTH_SHORT).show()
                renderStatus()
            }
        }
        controlsCard.addView(shouterSwitch, matchWrap().apply { bottomMargin = dp(12) })

        val autoScrollSwitch = Switch(this).apply {
            text = "Automatic scrolling"
            textSize = 15f
            setTextColor(palette.text)
            isChecked = prefs.getBoolean(ShouterState.AUTO_SCROLL_ENABLED, true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(ShouterState.AUTO_SCROLL_ENABLED, checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Auto-scroll ON" else "Auto-scroll OFF", Toast.LENGTH_SHORT).show()
            }
        }
        controlsCard.addView(autoScrollSwitch, matchWrap().apply { bottomMargin = dp(18) })

        controlsCard.addView(text("APP APPEARANCE", 10f, palette.muted, true).apply {
            letterSpacing = 0.1f
        }, matchWrap())
        val themeSpinner = Spinner(this).apply {
            val options = listOf("System default", "Light", "Dark")
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                options
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            val saved = prefs.getString(UI_THEME_KEY, THEME_SYSTEM)
            setSelection(when (saved) {
                THEME_LIGHT -> 1
                THEME_DARK -> 2
                else -> 0
            })
        }
        controlsCard.addView(themeSpinner, matchWrap().apply {
            topMargin = dp(4)
            bottomMargin = dp(6)
        })
        themeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = when (position) {
                    1 -> THEME_LIGHT
                    2 -> THEME_DARK
                    else -> THEME_SYSTEM
                }
                if (prefs.getString(UI_THEME_KEY, THEME_SYSTEM) != selected) {
                    prefs.edit().putString(UI_THEME_KEY, selected).apply()
                    recreate()
                }
            }
        }
        content.addView(controlsCard, matchWrap().apply { bottomMargin = dp(16) })

        val setupCard = card()
        setupCard.addView(text("BACKGROUND RELIABILITY", 11f, palette.accent, true).apply {
            letterSpacing = 0.12f
        }, matchWrap())
        setupCard.addView(text(
            "Android may limit background activity. These settings help reduce interruptions.",
            13f, palette.muted
        ).apply { setPadding(0, dp(5), 0, dp(12)) }, matchWrap())

        addButton(setupCard, "Enable / check Accessibility", false) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        addButton(setupCard, "Allow unrestricted battery", false) { requestBatteryExemption() }
        addButton(setupCard, "Samsung: Never sleeping apps", false) { showSamsungNeverSleepingHelp() }
        content.addView(setupCard, matchWrap().apply { bottomMargin = dp(16) })

        val toolsCard = card()
        toolsCard.addView(text("TOOLS", 11f, palette.accent, true).apply {
            letterSpacing = 0.12f
        }, matchWrap())
        addButton(toolsCard, "Copy monitoring test prompt", true) { copyMonitoringTestPrompt() }
        addButton(toolsCard, "Copy diagnostics", false) {
            val report = buildDiagnosticsReport()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Shouter diagnostics", report))
            Toast.makeText(this@MainActivity, "Diagnostics copied. Chat text is excluded.", Toast.LENGTH_LONG).show()
        }
        addButton(toolsCard, "Copy UI inspection", false) {
            val report = buildUiInspectionReport()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Shouter UI inspection", report))
            Toast.makeText(this@MainActivity, "UI inspection copied. Conversation text is excluded.", Toast.LENGTH_LONG).show()
        }
        addButton(toolsCard, "Clear diagnostics", false) {
            ShouterDiagnostics.clear(this@MainActivity)
            renderStatus()
        }
        addButton(toolsCard, "Clear deduplication memory", false) {
            val cleared = ShouterAccessibilityService.clearDeduplicationMemory()
            Toast.makeText(
                this@MainActivity,
                if (cleared) "Deduplication memory cleared." else "Monitoring service is not running.",
                Toast.LENGTH_SHORT
            ).show()
        }
        addButton(toolsCard, "Refresh status", false) { renderStatus() }
        content.addView(toolsCard, matchWrap().apply { bottomMargin = dp(16) })

        val diagnosticsCard = card()
        diagnosticsCard.addView(text("RECENT DIAGNOSTICS", 11f, palette.accent, true).apply {
            letterSpacing = 0.12f
        }, matchWrap())
        diagnosticsView = text("", 12f, palette.muted).apply {
            typeface = Typeface.MONOSPACE
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        diagnosticsCard.addView(diagnosticsView, matchWrap().apply { topMargin = dp(12) })
        content.addView(diagnosticsCard, matchWrap())

        renderStatus()
    }

    private fun resolveTheme(): Int {
        val prefs = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
        return when (prefs.getString(UI_THEME_KEY, THEME_SYSTEM)) {
            THEME_DARK -> R.style.Theme_Shouter_Dark
            THEME_LIGHT -> R.style.Theme_Shouter_Light
            else -> {
                val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                if (night) R.style.Theme_Shouter_Dark else R.style.Theme_Shouter_Light
            }
        }
    }

    private fun currentPalette(): Palette {
        val dark = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
            .getString(UI_THEME_KEY, THEME_SYSTEM) == THEME_DARK ||
            (getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
                .getString(UI_THEME_KEY, THEME_SYSTEM) == THEME_SYSTEM &&
                (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES)
        return if (dark) Palette(
            background = Color.rgb(16, 17, 20),
            surface = Color.rgb(25, 26, 31),
            raised = Color.rgb(34, 36, 43),
            text = Color.rgb(242, 237, 225),
            muted = Color.rgb(174, 169, 157),
            accent = Color.rgb(198, 166, 107),
            accentText = Color.rgb(24, 22, 18),
            border = Color.rgb(61, 58, 51),
            success = Color.rgb(135, 184, 145)
        ) else Palette(
            background = Color.rgb(245, 241, 232),
            surface = Color.rgb(255, 252, 245),
            raised = Color.rgb(238, 232, 220),
            text = Color.rgb(43, 40, 34),
            muted = Color.rgb(111, 105, 94),
            accent = Color.rgb(148, 117, 68),
            accentText = Color.rgb(255, 252, 245),
            border = Color.rgb(224, 216, 199),
            success = Color.rgb(55, 119, 76)
        )
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = rounded(palette.surface, dp(18), palette.border, dp(1))
        clipToOutline = true
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            includeFontPadding = true
        }

    private fun addButton(parent: LinearLayout, label: String, primary: Boolean, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(if (primary) palette.accentText else palette.text)
            background = rounded(
                if (primary) palette.accent else palette.raised,
                dp(12),
                if (primary) palette.accent else palette.border,
                dp(1)
            )
            minimumHeight = dp(48)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            stateListAnimator = null
            setOnClickListener { action() }
        }
        parent.addView(button, matchWrap().apply {
            topMargin = dp(8)
        })
    }

    private fun rounded(color: Int, radius: Int, strokeColor: Int, strokeWidth: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            setStroke(strokeWidth, strokeColor)
        }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun requestBatteryExemption() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Battery optimization is already disabled for Shouter.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
            )
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun showSamsungNeverSleepingHelp() {
        AlertDialog.Builder(this)
            .setTitle("Add Shouter to Never sleeping apps")
            .setMessage(
                "In Samsung Device Care, open Battery > Background usage limits > Never sleeping apps. " +
                    "Tap +, select Shouter, then tap Add. This Samsung list must be changed manually."
            )
            .setPositiveButton("Open Device Care") { _, _ ->
                val deviceCare = packageManager.getLaunchIntentForPackage("com.samsung.android.lool")
                if (deviceCare != null) {
                    startActivity(deviceCare)
                } else {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        renderStatus()
        handler.removeCallbacks(refresh)
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun copyMonitoringTestPrompt() {
        val id = UUID.randomUUID().toString()
        val command = "//Shouter-ImDeactivating id=$id"
        val prompt = "Reply with exactly this line as the final line of your response, with no changes: $command"
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Shouter monitoring test", prompt))
        Toast.makeText(this, "Test prompt copied. Paste it into GPT Android or GPT Web.", Toast.LENGTH_LONG).show()
    }

    private fun buildUiInspectionReport(): String {
        val prefs = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
        val androidReport = prefs.getString(
            ShouterState.UI_INSPECTION_PREFIX + "com.openai.chatgpt", null
        )
        val webReport = prefs.getString(
            ShouterState.UI_INSPECTION_PREFIX + "com.android.chrome", null
        )
        return buildString {
            appendLine("SHOUTER UI INSPECTION")
            appendLine("Only control metadata is collected. Accessibility node text is never included.")
            appendLine()
            appendLine("===== GPT ANDROID =====")
            appendLine(androidReport ?: "No inspection captured yet. Open ChatGPT Android while Shouter monitoring is running.")
            appendLine()
            appendLine("===== GPT WEB (CHROME) =====")
            append(webReport ?: "No inspection captured yet. Open ChatGPT in Chrome while Shouter monitoring is running.")
        }
    }

    private fun renderStatus() {
        val prefs = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
        val enabled = isShouterAccessibilityEnabled()
        val running = prefs.getBoolean(ShouterState.SERVICE_RUNNING, false)
        val androidSeen = prefs.getLong(ShouterState.GPT_ANDROID_SEEN, 0L)
        val webSeen = prefs.getLong(ShouterState.GPT_WEB_SEEN, 0L)
        val lastScan = prefs.getLong(ShouterState.LAST_SCAN, 0L)
        val lastEventApp = prefs.getString(ShouterState.LAST_EVENT_APP, "None")
        val command = prefs.getString(ShouterState.LAST_COMMAND, "No command detected yet")
        val commandApp = prefs.getString(ShouterState.LAST_COMMAND_APP, "None")
        val action = prefs.getString(ShouterState.LAST_ACTION, "No action yet")
        val events = prefs.getLong(ShouterState.SCAN_COUNT, 0L)
        val detections = prefs.getLong(ShouterState.COMMAND_COUNT, 0L)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryUnrestricted = powerManager.isIgnoringBatteryOptimizations(packageName)

        statusView.text = buildString {
            appendLine("ACCESSIBILITY     " + if (enabled) "ENABLED" else "DISABLED")
            appendLine("SERVICE                 " + if (running) "RUNNING" else "NOT RUNNING")
            appendLine("BATTERY                 " + if (batteryUnrestricted) "UNRESTRICTED" else "RESTRICTED")
            appendLine("SHOUTER                " + if (prefs.getBoolean(ShouterState.SHOUTER_ENABLED, true)) "ON" else "OFF")
            appendLine("AUTO-SCROLL         " + if (prefs.getBoolean(ShouterState.AUTO_SCROLL_ENABLED, true)) "ON" else "OFF")
            appendLine("GPT ANDROID         " + seenLabel(androidSeen))
            append("GPT WEB                 " + seenLabel(webSeen))
        }
        detailView.text = buildString {
            appendLine("Last accessibility event: " + timeLabel(lastScan))
            appendLine("Last app observed: $lastEventApp")
            appendLine("Events processed: $events     ·     Commands detected: $detections")
            appendLine()
            appendLine("Last command: $command")
            appendLine("Command source: $commandApp")
            append("Last action: $action")
        }
        diagnosticsView.text = ShouterDiagnostics.read(this).ifBlank { "No diagnostic events recorded yet." }
    }

    private fun buildDiagnosticsReport(): String = buildString {
        appendLine("SHOUTER DIAGNOSTICS")
        appendLine("Accessibility enabled: " + isShouterAccessibilityEnabled())
        val prefs = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        appendLine("Battery optimization ignored: " + powerManager.isIgnoringBatteryOptimizations(packageName))
        appendLine("Service running: " + prefs.getBoolean(ShouterState.SERVICE_RUNNING, false))
        appendLine("Accessibility events: " + prefs.getLong(ShouterState.SCAN_COUNT, 0L))
        appendLine("Commands detected: " + prefs.getLong(ShouterState.COMMAND_COUNT, 0L))
        appendLine("Last observed app: " + prefs.getString(ShouterState.LAST_EVENT_APP, "None"))
        appendLine()
        append(ShouterDiagnostics.read(this@MainActivity).ifBlank { "No diagnostic events recorded." })
    }

    private fun seenLabel(timestamp: Long): String =
        if (timestamp == 0L) "NOT SEEN" else "SEEN at " + timeLabel(timestamp)

    private fun timeLabel(timestamp: Long): String =
        if (timestamp == 0L) "Never" else DateFormat.getTimeInstance().format(Date(timestamp))

    private fun isShouterAccessibilityEnabled(): Boolean {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val expected = ComponentName(this, ShouterAccessibilityService::class.java)
            .flattenToString().lowercase()
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { info ->
                ComponentName(
                    info.resolveInfo.serviceInfo.packageName,
                    info.resolveInfo.serviceInfo.name
                ).flattenToString().lowercase() == expected
            }
    }

    companion object {
        private const val UI_THEME_KEY = "ui_theme"
        private const val THEME_SYSTEM = "system"
        private const val THEME_LIGHT = "light"
        private const val THEME_DARK = "dark"
    }
}
