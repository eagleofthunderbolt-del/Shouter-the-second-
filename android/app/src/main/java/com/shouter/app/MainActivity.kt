package com.shouter.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var detailView: TextView
    private lateinit var diagnosticsView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            renderStatus()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val title = TextView(this).apply {
            text = "Shouter"
            textSize = 28f
            setPadding(0, 0, 0, 12)
        }
        statusView = TextView(this).apply {
            textSize = 18f
            setPadding(0, 8, 0, 16)
        }
        detailView = TextView(this).apply {
            textSize = 15f
            setPadding(0, 8, 0, 16)
        }
        val enable = Button(this).apply {
            text = "Enable / check Accessibility"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val testPrompt = Button(this).apply {
            text = "Copy monitoring test prompt"
            setOnClickListener { copyMonitoringTestPrompt() }
        }
        val copyDiagnostics = Button(this).apply {\n            text = "Copy diagnostics"\n            setOnClickListener {\n                val report = buildDiagnosticsReport()\n                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager\n                clipboard.setPrimaryClip(ClipData.newPlainText("Shouter diagnostics", report))\n                Toast.makeText(this@MainActivity, "Diagnostics copied. Chat text is excluded.", Toast.LENGTH_LONG).show()\n            }\n        }\n        val clearDiagnostics = Button(this).apply {\n            text = "Clear diagnostics"\n            setOnClickListener { ShouterDiagnostics.clear(this@MainActivity); renderStatus() }\n        }\n        val refreshButton = Button(this).apply {
            text = "Refresh status"
            setOnClickListener { renderStatus() }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(title)
            addView(statusView)
            addView(detailView)
            addView(enable)
            addView(testPrompt)
            addView(refreshButton)
        }
        setContentView(ScrollView(this).apply { addView(content) })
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

        statusView.text = buildString {
            appendLine("Accessibility permission: " + if (enabled) "ENABLED" else "DISABLED")
            appendLine("Monitoring service: " + if (running) "RUNNING" else "NOT RUNNING")
            appendLine("GPT Android: " + seenLabel(androidSeen))
            append("GPT Web (Chrome): " + seenLabel(webSeen))
        }
        detailView.text = buildString {
            appendLine("Last accessibility event: " + timeLabel(lastScan))
            appendLine("Last app observed: $lastEventApp")
            appendLine("Accessibility events processed: $events")
            appendLine("Commands detected: $detections")
            appendLine()
            appendLine("Last command: $command")
            appendLine("Command source: $commandApp")
            append("Last action: $action")
        }
    }

    private fun buildDiagnosticsReport(): String = buildString {\n        appendLine("SHOUTER DIAGNOSTICS")\n        appendLine("Accessibility enabled: " + isShouterAccessibilityEnabled())\n        val prefs = getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE)\n        appendLine("Service running: " + prefs.getBoolean(ShouterState.SERVICE_RUNNING, false))\n        appendLine("Accessibility events: " + prefs.getLong(ShouterState.SCAN_COUNT, 0L))\n        appendLine("Commands detected: " + prefs.getLong(ShouterState.COMMAND_COUNT, 0L))\n        appendLine("Last observed app: " + prefs.getString(ShouterState.LAST_EVENT_APP, "None"))\n        appendLine()\n        append(ShouterDiagnostics.read(this@MainActivity).ifBlank { "No diagnostic events recorded." })\n    }\n\n    private fun seenLabel(timestamp: Long): String =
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
}
