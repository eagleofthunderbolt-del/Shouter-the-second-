package com.shouter.app

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class ShouterAccessibilityService : AccessibilityService() {
    private val handledIds = mutableSetOf<String>()
    private val profiles: Map<String, AppProfile> by lazy {
        listOf(GptAndroidProfile(), GptWebProfile()).associateBy { it.packageName }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        val profile = profiles[packageName] ?: return
        val root = rootInActiveWindow ?: return

        profile.findCommands(root).forEach { command ->
            if (command.id in handledIds) return@forEach
            val completed = when (command.type) {
                CommandType.IM_DEACTIVATING -> profile.sendActivation(root)
                CommandType.NOTIFY_BUT_CONTINUE -> {
                    notifyOwner(command.message.orEmpty())
                    profile.sendActivation(root)
                }
                CommandType.NOTIFY_OWNER -> {
                    notifyOwner(command.message.orEmpty())
                    disableSelf()
                    true
                }
            }
            if (completed) handledIds.add(command.id)
        }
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
}
