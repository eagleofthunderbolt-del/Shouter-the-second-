package com.shouter.app

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

class ShouterAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val handledIds = mutableSetOf<String>()
    private val duplicateLoggedIds = mutableSetOf<String>()
    private val pendingIds = mutableSetOf<String>()
    private val notifiedIds = mutableSetOf<String>()
    private val retryScheduled = mutableSetOf<String>()
    private val status by lazy { getSharedPreferences(ShouterState.PREFS, MODE_PRIVATE) }
    private val profiles: Map<String, AppProfile> by lazy {
        listOf(GptAndroidProfile(), GptWebProfile()).associateBy { it.packageName }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        status.edit().putBoolean(ShouterState.SERVICE_RUNNING, true).apply()
        ShouterDiagnostics.record(this, "SERVICE", "Accessibility service connected")
        recordAction("Monitoring service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val now = System.currentTimeMillis()
        val packageName = event?.packageName?.toString()
        status.edit()
            .putLong(ShouterState.LAST_SCAN, now)
            .putLong(ShouterState.SCAN_COUNT, status.getLong(ShouterState.SCAN_COUNT, 0L) + 1L)
            .putString(ShouterState.LAST_EVENT_APP, packageName ?: "Unknown")
            .apply()
        when (packageName) {
            "com.openai.chatgpt" -> status.edit().putLong(ShouterState.GPT_ANDROID_SEEN, now).apply()
            "com.android.chrome" -> status.edit().putLong(ShouterState.GPT_WEB_SEEN, now).apply()
        }
        windows.orEmpty().forEach(::inspectWindow)
    }

    override fun onDestroy() {
        status.edit().putBoolean(ShouterState.SERVICE_RUNNING, false).apply()
        ShouterDiagnostics.record(this, "SERVICE", "Accessibility service stopped")
        recordAction("Monitoring service stopped")
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun inspectWindow(window: AccessibilityWindowInfo) {
        val root = window.root ?: return
        val packageName = root.packageName?.toString() ?: return
        val profile = profiles[packageName] ?: return
        val now = System.currentTimeMillis()
        when (packageName) {
            "com.openai.chatgpt" -> status.edit().putLong(ShouterState.GPT_ANDROID_SEEN, now).apply()
            "com.android.chrome" -> status.edit().putLong(ShouterState.GPT_WEB_SEEN, now).apply()
        }
        profile.findCommands(root).forEach { command ->
            if (command.id in handledIds) {
                if (duplicateLoggedIds.add(command.id)) {
                    ShouterDiagnostics.record(this, "DUPLICATE", "Previously handled UUID ignored · ${command.id}")
                }
                recordAction("Repeated command ignored · ${command.id}")
            } else if (command.id !in pendingIds) {
                recordDetected(command, packageName)
                processCommand(command, profile, window.id)
            }
        }
    }

    private fun recordDetected(command: ShouterCommand, packageName: String) {
        val label = when (command.type) {
            CommandType.IM_DEACTIVATING -> "ImDeactivating"
            CommandType.NOTIFY_BUT_CONTINUE -> "NotifyButContinue"
            CommandType.NOTIFY_OWNER -> "NotifyOwner"
        }
        status.edit()
            .putString(ShouterState.LAST_COMMAND, "$label · UUID recorded")
            .putString(ShouterState.LAST_COMMAND_ID, command.id)
            .putString(ShouterState.LAST_COMMAND_APP, packageName)
            .putLong(ShouterState.COMMAND_COUNT, status.getLong(ShouterState.COMMAND_COUNT, 0L) + 1L)
            .apply()
        ShouterDiagnostics.record(this, "COMMAND", "$label detected in $packageName · UUID ${command.id}")
        recordAction("Command detected in $packageName")
    }

    private fun recordAction(message: String) {
        status.edit().putString(ShouterState.LAST_ACTION, message).apply()
    }

    private fun processCommand(command: ShouterCommand, profile: AppProfile, windowId: Int) {
        when (command.type) {
            CommandType.IM_DEACTIVATING -> attemptActivation(command, profile, windowId)
            CommandType.NOTIFY_BUT_CONTINUE -> {
                if (notifiedIds.add(command.id)) notifyOwner(command.message.orEmpty())
                attemptActivation(command, profile, windowId)
            }
            CommandType.NOTIFY_OWNER -> {
                if (notifiedIds.add(command.id)) notifyOwner(command.message.orEmpty())
                handledIds.add(command.id)
                ShouterDiagnostics.record(this, "DECISION", "NotifyOwner processed; Shouter is turning off · ${command.id}")
                recordAction("Owner notified · Shouter turned off")
                disableSelf()
            }
        }
    }

    private fun attemptActivation(
        command: ShouterCommand,
        profile: AppProfile,
        windowId: Int,
        isRecoveryAttempt: Boolean = false
    ) {
        if (command.id in handledIds || !pendingIds.add(command.id)) return
        val root = findTargetWindow(windowId, profile.packageName)
        if (root == null) {
            pendingIds.remove(command.id)
            ShouterDiagnostics.record(this, "FAILURE", "Target app window unavailable · ${command.id}")
            recordAction("Command found, but target window was unavailable")
            return
        }

        ShouterDiagnostics.record(this, "ACTION", "Attempting activation in ${profile.packageName} · ${command.id}")
        when (profile.sendActivation(root, this)) {
            ActivationResult.SENT -> {
                ShouterDiagnostics.record(this, "LIMIT", "Android accepted Send click; remote receipt is not observable here · ${command.id}")
                recordAction("UI click accepted · server receipt not verifiable")
                handler.postDelayed({
                    val freshRoot = findTargetWindow(windowId, profile.packageName)
                    if (freshRoot != null && profile.recoverContextFull(freshRoot)) {
                        scheduleRecovery(command, profile, windowId, isRecoveryAttempt)
                    } else {
                        handledIds.add(command.id)
                        pendingIds.remove(command.id)
                        recordAction("Activation action completed · ${command.id}")
                    }
                }, SEND_VERIFY_WAIT_MS)
            }
            ActivationResult.NEEDS_NEW_CHAT -> {
                pendingIds.remove(command.id)
                ShouterDiagnostics.record(this, "RECOVERY", "Context full; opened New chat · ${command.id}")
                recordAction("Context full · opened a new chat")
                scheduleRecovery(command, profile, windowId, isRecoveryAttempt)
            }
            ActivationResult.FAILED -> {
                pendingIds.remove(command.id)
                ShouterDiagnostics.record(this, "FAILURE", "Activation attempt failed · ${command.id}")
                recordAction("Command detected, but activation could not be sent")
            }
        }
    }

    private fun scheduleRecovery(
        command: ShouterCommand,
        profile: AppProfile,
        windowId: Int,
        isRecoveryAttempt: Boolean
    ) {
        if (isRecoveryAttempt || !retryScheduled.add(command.id)) {
            pendingIds.remove(command.id)
            ShouterDiagnostics.record(this, "FAILURE", "New-chat recovery exhausted · ${command.id}")
            recordAction("New-chat recovery did not complete")
            return
        }
        handler.postDelayed({
            pendingIds.remove(command.id)
            attemptActivation(command, profile, windowId, isRecoveryAttempt = true)
        }, NEW_CHAT_WAIT_MS)
    }

    private fun findTargetWindow(
        preferredWindowId: Int,
        packageName: String
    ): android.view.accessibility.AccessibilityNodeInfo? {
        val candidates = windows.orEmpty()
        val target = candidates.firstOrNull { it.id == preferredWindowId }
            ?: candidates.firstOrNull { it.root?.packageName?.toString() == packageName }
        val root = target?.root ?: return null
        return if (root.packageName?.toString() == packageName) root else null
    }

    private fun notifyOwner(message: String) {
        val channelId = "shouter_commands"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Shouter", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val notification = Notification.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Shouter")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        manager.notify(message.hashCode(), notification)
        ShouterDiagnostics.record(this, "NOTIFICATION", "Owner notification posted")
        recordAction("Owner notification posted")
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val SEND_VERIFY_WAIT_MS = 650L
        private const val NEW_CHAT_WAIT_MS = 900L
    }
}
