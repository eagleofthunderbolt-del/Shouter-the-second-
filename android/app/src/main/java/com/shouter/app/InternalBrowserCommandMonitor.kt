package com.shouter.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.WebView

/**
 * Watches the page model, not Android accessibility events, for Shouter commands.
 * Each UUID is persisted once across all internal browser profiles.
 */
internal class InternalBrowserCommandMonitor(
    private val context: Context,
    private val webView: WebView,
    private val onStatus: (String) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences(ShouterState.PREFS, Context.MODE_PRIVATE)
    private var active = false

    private val pollRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!active) return
            if (!prefs.getBoolean(ShouterState.SHOUTER_ENABLED, true)) {
                stop()
                return
            }
            BrowserAutomationEngine.inspect(webView) { page ->
                if (!active) return@inspect
                val command = page?.visibleText
                    ?.lineSequence()
                    ?.mapNotNull(CommandParser::parse)
                    ?.firstOrNull()
                if (command != null && page != null) handle(command, page)
                if (active) handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
            }
        }
    }

    fun start() {
        if (active) return
        active = true
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
    }

    fun stop() {
        active = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun handle(command: ShouterCommand, page: BrowserPageModel) {
        if (!markHandled(command.id)) return
        when (command.type) {
            CommandType.IM_DEACTIVATING -> activateComposer(page)
            CommandType.NOTIFY_BUT_CONTINUE -> {
                notifyOwner(command.id, command.message.orEmpty())
                activateComposer(page)
            }
            CommandType.NOTIFY_OWNER -> {
                notifyOwner(command.id, command.message.orEmpty())
                prefs.edit().putBoolean(ShouterState.SHOUTER_ENABLED, false).apply()
                onStatus("Owner notified. Shouter automation is OFF.")
                stop()
            }
        }
    }

    private fun activateComposer(page: BrowserPageModel) {
        val composerCandidates = page.controls.filter { control ->
            if (!control.enabled || !control.editable) return@filter false
            val description = (control.label + " " + control.placeholder).lowercase()
            description.contains("message") || description.contains("prompt") ||
                description.contains("chat") || description.contains("reply") ||
                description.contains("ask")
        }
        if (composerCandidates.size != 1) {
            onStatus("Command detected, but the page composer was not uniquely identified.")
            return
        }

        BrowserAutomationEngine.enterText(
            webView,
            composerCandidates.single().selector,
            "Wake up and read"
        ) { inserted ->
            if (!inserted) {
                onStatus("Command detected, but text insertion failed.")
                return@enterText
            }
            handler.postDelayed({
                BrowserAutomationEngine.inspect(webView) { refreshed ->
                    val sendCandidates = refreshed?.controls.orEmpty().filter { control ->
                        control.enabled &&
                            (control.tag == "button" || control.role == "button") &&
                            control.label.trim().lowercase() in SEND_LABELS
                    }
                    if (sendCandidates.size != 1) {
                        onStatus("Text inserted, but a unique Send control was not identified.")
                        return@inspect
                    }
                    BrowserAutomationEngine.click(webView, sendCandidates.single().selector) { clicked ->
                        onStatus(
                            if (clicked) "Internal browser Send click dispatched."
                            else "Internal browser Send click failed."
                        )
                    }
                }
            }, SEND_REFRESH_DELAY_MS)
        }
    }

    private fun markHandled(id: String): Boolean = synchronized(HANDLED_LOCK) {
        val ids = prefs.getString(HANDLED_IDS_KEY, "").orEmpty()
            .split('\n').filter(String::isNotBlank)
        if (id in ids) {
            false
        } else {
            prefs.edit()
                .putString(HANDLED_IDS_KEY, (ids + id).takeLast(MAX_REMEMBERED_IDS).joinToString("\n"))
                .apply()
            true
        }
    }

    private fun notifyOwner(commandId: String, message: String) {
        val channelId = "shouter_commands"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Shouter", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val receivedAt = System.currentTimeMillis()
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Shouter")
            .setContentText(message)
            .setWhen(receivedAt)
            .setShowWhen(true)
            .setAutoCancel(true)
            .build()
        manager.notify(commandId.hashCode(), notification)
    }

    private companion object {
        const val POLL_INTERVAL_MS = 1_500L
        const val SEND_REFRESH_DELAY_MS = 700L
        const val MAX_REMEMBERED_IDS = 500
        const val HANDLED_IDS_KEY = "internal_browser_handled_ids"
        val SEND_LABELS = setOf("send", "send message", "send prompt", "submit")
        val HANDLED_LOCK = Any()
    }
}
