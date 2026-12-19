package com.shouter.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo

/** Clicks ChatGPT's visible New Chat control when its context-limit message appears. */
object ContextWindowRecovery {
    private val handledWindows = mutableSetOf<String>()

    fun checkAndOpenNewChat(
        service: AccessibilityService,
        root: AccessibilityNodeInfo,
        packageName: String,
        windowId: Int,
        onNewChatClicked: () -> Unit
    ): Boolean {
        if (packageName != "com.openai.chatgpt" && packageName != "com.android.chrome") return false

        val key = "$packageName:$windowId"
        if (!containsContextLimitMessage(root)) {
            handledWindows.remove(key)
            return false
        }
        if (key in handledWindows) return true

        val newChat = findNewChatControl(root)
        if (newChat == null) {
            ShouterDiagnostics.record(service, "CONTEXT", "Context window full; waiting for visible New Chat control in $packageName")
            return true
        }
        val clicked = try {
            newChat.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } finally {
            newChat.recycle()
        }
        if (clicked) {
            handledWindows.add(key)
            ShouterDiagnostics.record(service, "CONTEXT", "Context window full; New Chat clicked in $packageName")
            onNewChatClicked()
        } else {
            ShouterDiagnostics.record(service, "FAILURE", "Context window full; New Chat click failed in $packageName")
        }
        return true
    }

    private fun containsContextLimitMessage(root: AccessibilityNodeInfo): Boolean {
        val phrases = listOf(
            "this conversation is too long",
            "maximum length for this conversation",
            "context window is full"
        )
        var found = false
        walk(root) { node ->
            val text = node.text?.toString()?.lowercase().orEmpty()
            if (phrases.any(text::contains)) found = true
        }
        return found
    }

    private fun findNewChatControl(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val matches = linkedMapOf<String, AccessibilityNodeInfo>()
        walk(root) { node ->
            val labels = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
                node.viewIdResourceName
            ).map { it.trim().lowercase() }
            if (labels.any { it == "new chat" || it == "new conversation" ||
                it.endsWith("/new_chat") || it.endsWith(":id/new_chat")
            }) {
                var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
                var depth = 0
                while (current != null && depth <= 4) {
                    if (current.isVisibleToUser && current.isEnabled && current.isClickable) {
                        val bounds = android.graphics.Rect()
                        current.getBoundsInScreen(bounds)
                        val key = bounds.flattenToString()
                        if (!matches.containsKey(key)) matches[key] =
                            AccessibilityNodeInfo.obtain(current)
                        current.recycle()
                        current = null
                    } else {
                        val parent = try { current.parent } catch (_: RuntimeException) { null }
                        current.recycle()
                        current = parent
                    }
                    depth++
                }
                current?.recycle()
            }
        }
        if (matches.size != 1) {
            matches.values.forEach { it.recycle() }
            return null
        }
        return matches.values.single()
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        visit(root)
        for (index in 0 until root.childCount) {
            val child = try { root.getChild(index) } catch (_: RuntimeException) { null } ?: continue
            try { walk(child, visit) } finally { child.recycle() }
        }
    }
}
