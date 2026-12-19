package com.shouter.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/** Opens a fresh ChatGPT conversation when its context-limit notice is visible. */
object ContextWindowRecovery {
    private val handledWindows = mutableSetOf<String>()

    fun checkAndOpenNewChat(service: AccessibilityService, root: AccessibilityNodeInfo,
        packageName: String, windowId: Int, onNewChatClicked: () -> Unit): Boolean {
        if (packageName != "com.openai.chatgpt" && packageName != "com.android.chrome") return false
        val key = "$" + "{packageName}:$" + "{windowId}"
        val reason = findContextLimitMessage(root)
        if (reason == null) {
            handledWindows.remove(key)
            return false
        }
        if (key in handledWindows) return true
        ShouterDiagnostics.record(service, "CONTEXT", "Context-limit message detected ($" + "{reason}) in $" + "{packageName}")
        val newChat = findNewChatControl(root)
        if (newChat == null) {
            ShouterDiagnostics.record(service, "CONTEXT", "Context-limit message found; New Chat control not uniquely identified in $" + "{packageName}")
            return true
        }
        val clicked = try { newChat.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            catch (_: RuntimeException) { false }
            finally { newChat.recycle() }
        if (clicked) {
            handledWindows.add(key)
            ShouterDiagnostics.record(service, "CONTEXT", "New Chat click accepted in $" + "{packageName}; recovery timer started")
            onNewChatClicked()
        } else {
            ShouterDiagnostics.record(service, "FAILURE", "New Chat click was rejected in $" + "{packageName}; will retry on next accessibility event")
        }
        return true
    }

    private fun findContextLimitMessage(root: AccessibilityNodeInfo): String? {
        var reason: String? = null
        walk(root) { node ->
            if (reason != null || !node.isVisibleToUser) return@walk
            val text = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                .joinToString(" ").lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
            reason = when {
                text.contains("this conversation is too long") -> "conversation-too-long"
                text.contains("maximum length") && text.contains("conversation") -> "maximum-conversation-length"
                text.contains("reached the maximum") && text.contains("conversation") -> "maximum-reached"
                text.contains("context window") && (text.contains("full") || text.contains("limit")) -> "context-window-limit"
                text.contains("context length") && (text.contains("maximum") || text.contains("exceed")) -> "context-length-limit"
                text.contains("start a new chat") && (text.contains("continue") || text.contains("conversation") || text.contains("too long")) -> "new-chat-required"
                text.contains("new chat to continue") && (text.contains("maximum") || text.contains("too long")) -> "new-chat-required"
                else -> null
            }
        }
        return reason
    }

    private fun findNewChatControl(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val matches = linkedMapOf<String, AccessibilityNodeInfo>()
        walk(root) { node ->
            val labels = listOfNotNull(node.text?.toString(), node.contentDescription?.toString(),
                node.viewIdResourceName).map { it.trim().lowercase(Locale.ROOT) }
            if (labels.any { it == "new chat" || it == "new conversation" ||
                    it.endsWith("/new_chat") || it.endsWith(":id/new_chat") }) {
                var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
                var depth = 0
                while (current != null && depth <= 4) {
                    if (current.isVisibleToUser && current.isEnabled && current.isClickable) {
                        val bounds = android.graphics.Rect()
                        current.getBoundsInScreen(bounds)
                        val boundsKey = bounds.flattenToString()
                        if (!matches.containsKey(boundsKey)) matches[boundsKey] = AccessibilityNodeInfo.obtain(current)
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
