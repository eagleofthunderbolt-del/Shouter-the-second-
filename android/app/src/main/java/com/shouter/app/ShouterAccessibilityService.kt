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
    private val pendingIds = mutableSetOf<String>()
    private val notifiedIds = mutableSetOf<String>()
    private val retryScheduled = mutableSetOf<String>()
    private val profiles: Map<String, AppProfile> by lazy {
        listOf(GptAndroidProfile(), GptWebProfile()).associateBy { it.packageName }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        windows.orEmpty().forEach(::inspectWindow)
    }

    private fun inspectWindow(window: AccessibilityWindowInfo) {
        val root = window.root ?: return
        val profile = profiles[root.packageName?.toString()] ?: return
        profile.findCommands(root).forEach { command ->
            if (command.id !in handledIds && command.id !in pendingIds) {
                processCommand(command, profile, window.id)
            }
        }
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
            return
        }

        when (profile.sendActivation(root)) {
            ActivationResult.SENT -> handler.postDelayed({
                val freshRoot = findTargetWindow(windowId, profile.packageName)
                if (freshRoot != null && profile.recoverContextFull(freshRoot)) {
                    scheduleRecovery(command, profile, windowId, isRecoveryAttempt)
                } else {
                    handledIds.add(command.id)
                    pendingIds.remove(command.id)
                }
            }, SEND_VERIFY_WAIT_MS)

            ActivationResult.NEEDS_NEW_CHAT -> {
                pendingIds.remove(command.id)
                scheduleRecovery(command, profile, windowId, isRecoveryAttempt)
            }

            ActivationResult.FAILED -> pendingIds.remove(command.id)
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
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val SEND_VERIFY_WAIT_MS = 650L
        private const val NEW_CHAT_WAIT_MS = 900L
    }
}
