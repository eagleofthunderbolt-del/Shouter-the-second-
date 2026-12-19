package com.shouter.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo

/**
 * When ChatGPT shows its own context-limit message, click its visible New Chat control.
 * No Shouter command is involved.
 */
object ContextWindowRecovery {
    private val handledWindows = mutableSetOf<String>()

    fun checkAndOpenNewChat(
        service: AccessibilityService,
        root: AccessibilityNodeInfo,
        packageName: String,
        windowId: Int
    ): Boolean {
        if (packageName != "com.openai.chatgpt" && packageName != "com.android.chrome") {
            return false
        }

        val key = "$packageName:$windowId"
        val contextIsFull = containsContextLimitMessage(root)
        if (!contextIsFull) {
            handledWindows.remove(key)
            return false
        }
        if (key in handledWindows) return true

        val newChat = findNewChatControl(root) ?: return false
        val clicked = try {
            newChat.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } finally {
            newChat.recycle()
        }
        if (clicked) {
            handledWindows.add(key)
            ShouterDiagnostics.record(service, "CONTEXT", "Context window full; New Chat clicked in $packageName")
        } else {
            ShouterDiagnostics.record(service, "FAILURE", "Context window full; New Chat click failed in $packageName")
        }
        return clicked
    }

    private fun containsContextLimitMessage(root: AccessibilityNodeInfo): Boolean {
        val phrases = listOf(
            "this conversation is too long",
            "maximum length for this conversation",
            "context window is full"
        )
        return walk(root) { node ->
            val text = node.text?.toString()?.lowercase().orEmpty()
            phrases.any(text::contains)
        }
    }

    private fun findNewChatControl(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val matches = linkedMapOf<String, AccessibilityNodeInfo>()
        walk(root) { node ->
            val label = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString()
            ).joinToString(" ").trim().lowercase()
            if (label == "new chat" || label == "new conversation") {
                var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
                repeat(5) {
                    if (current == null) return@repeat
                    if (current!!.isVisibleToUser && current!!.isEnabled && current!!.isClickable) {
                        val bounds = android.graphics.Rect()
                        current!!.getBoundsInScreen(bounds)
                        val key = "$label:${bounds.flattenToString()}"
                        if (!matches.containsKey(key)) {
                            matches[key] = AccessibilityNodeInfo.obtain(current!!)
                        }
                        current!!.recycle()
                        current = null
                    } else {
                        val parent = try { current!!.parent } catch (_: RuntimeException) { null }
                        current!!.recycle()
                        current = parent
                    }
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

    private fun walk(
        root: AccessibilityNodeInfo,
        visit: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        if (visit(root)) return true
        for (index in 0 until root.childCount) {
            val child = try { root.getChild(index) } catch (_: RuntimeException) { null } ?: continue
            val found = try { walk(child, visit) } finally { child.recycle() }
            if (found) return true
        }
        return false
    }
}
