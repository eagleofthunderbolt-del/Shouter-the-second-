package com.shouter.app

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

enum class ActivationResult {
    SENT,
    FAILED
}

interface AppProfile {
    val packageName: String
    fun findCommands(root: AccessibilityNodeInfo): List<ShouterCommand>
    fun sendActivation(root: AccessibilityNodeInfo, context: Context, windowId: Int): ActivationResult
}

abstract class AccessibilityAppProfile(
    final override val packageName: String
) : AppProfile {
    override fun findCommands(root: AccessibilityNodeInfo): List<ShouterCommand> {
        val found = mutableListOf<ShouterCommand>()
        walk(root) { node ->
            val text = node.text?.toString() ?: return@walk
            text.lineSequence().mapNotNull(CommandParser::parse).forEach(found::add)
        }
        return found.distinctBy { it.id }
    }

    override fun sendActivation(
        root: AccessibilityNodeInfo,
        context: Context,
        windowId: Int
    ): ActivationResult {
        val input = findNode(root) { it.isEditable && it.isEnabled && it.isVisibleToUser }
        if (input == null) {
            ShouterDiagnostics.record(context, "FAILURE", "Composer not found: no editable accessibility node")
            return ActivationResult.FAILED
        }
        ShouterDiagnostics.record(context, "INSPECTION", "Editable composer node found")

        val arguments = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                "Wake up and read"
            )
        }
        val inserted = try {
            input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
        } finally {
            input.recycle()
        }
        if (!inserted) {
            ShouterDiagnostics.record(context, "FAILURE", "Composer rejected ACTION_SET_TEXT")
            return ActivationResult.FAILED
        }
        ShouterDiagnostics.record(context, "ACTION", "Activation text inserted into composer")

        // Match the original Shouter implementation: after injection, reacquire
        // the exact originating accessibility window and search its refreshed tree.
        val service = context as? AccessibilityService
        if (service == null) {
            ShouterDiagnostics.record(context, "FAILURE", "Accessibility service unavailable after injection; Send was not clicked")
            return ActivationResult.FAILED
        }
        val freshRoot = acquireExactWindowRoot(service, windowId)
        if (freshRoot == null) {
            ShouterDiagnostics.record(context, "FAILURE", "Originating app window unavailable after injection; Send was not clicked")
            return ActivationResult.FAILED
        }

        return try {
            ShouterUiInspector.capture(context, freshRoot, packageName, windowId, force = true)
            val send = findUniqueSendControl(freshRoot)
            if (send == null) {
                ShouterDiagnostics.record(
                    context,
                    "FAILURE",
                    "Send control not uniquely identified in refreshed originating window; no control clicked"
                )
                ActivationResult.FAILED
            } else {
                val clicked = try {
                    send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } finally {
                    send.recycle()
                }
                ShouterDiagnostics.record(
                    context,
                    if (clicked) "ACTION" else "FAILURE",
                    "Explicit Send control click " + if (clicked) "accepted by Android UI" else "rejected by Android UI"
                )
                if (clicked) ActivationResult.SENT else ActivationResult.FAILED
            }
        } finally {
            freshRoot.recycle()
        }
    }

    /**
     * Reacquire by the exact ID that raised the command. Never select the first
     * window merely because its package matches: apps can expose tiny auxiliary
     * windows alongside the real conversation window.
     */
    private fun acquireExactWindowRoot(
        service: AccessibilityService,
        expectedWindowId: Int
    ): AccessibilityNodeInfo? {
        if (expectedWindowId < 0) return null
        return try {
            for (window in service.windows) {
                var root: AccessibilityNodeInfo? = null
                try {
                    if (window.id != expectedWindowId) continue
                    root = window.root ?: return null
                    if (root.packageName?.toString() == packageName) {
                        val result = root
                        root = null
                        return result
                    }
                    return null
                } finally {
                    root?.recycle()
                    window.recycle()
                }
            }
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * Find labelled Send nodes, then resolve each to its nearest clickable
     * ancestor. Click only when the refreshed tree yields exactly one target.
     */
    private fun findUniqueSendControl(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val candidates = linkedMapOf<String, AccessibilityNodeInfo>()
        var visited = 0

        fun visit(node: AccessibilityNodeInfo) {
            if (++visited > MAX_NODES) return
            try {
                if (node.isVisibleToUser && node.isEnabled && isExplicitSendLabel(node)) {
                    var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
                    var depth = 0
                    while (current != null && depth <= MAX_ANCESTOR_DEPTH) {
                        if (current.isVisibleToUser && current.isEnabled && current.isClickable) {
                            val key = sendNodeIdentity(current)
                            if (!candidates.containsKey(key)) {
                                candidates[key] = AccessibilityNodeInfo.obtain(current)
                            }
                            current.recycle()
                            current = null
                            break
                        }
                        val parent = try { current.parent } catch (_: RuntimeException) { null }
                        current.recycle()
                        current = parent
                        depth++
                    }
                    current?.recycle()
                }
                for (index in 0 until node.childCount) {
                    if (visited >= MAX_NODES) break
                    val child = try { node.getChild(index) } catch (_: RuntimeException) { null } ?: continue
                    try { visit(child) } finally { child.recycle() }
                }
            } catch (_: RuntimeException) {
                // Accessibility nodes can become stale while the app redraws.
            }
        }

        visit(root)
        if (visited > MAX_NODES || candidates.size != 1) {
            candidates.values.forEach { it.recycle() }
            return null
        }
        return candidates.values.single()
    }

    private fun isExplicitSendLabel(node: AccessibilityNodeInfo): Boolean {
        val labels = listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString(),
            node.viewIdResourceName
        ).joinToString(" ").trim().lowercase()
        return labels in SEND_LABELS
    }

    private fun sendNodeIdentity(node: AccessibilityNodeInfo): String {
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        return listOf(
            node.packageName?.toString().orEmpty(),
            node.className?.toString().orEmpty(),
            node.viewIdResourceName.orEmpty(),
            bounds.flattenToString()
        ).joinToString("|")
    }

    protected fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(root)) return AccessibilityNodeInfo.obtain(root)
        for (index in 0 until root.childCount) {
            val child = root.getChild(index) ?: continue
            try {
                val match = findNode(child, predicate)
                if (match != null) return match
            } finally {
                child.recycle()
            }
        }
        return null
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        visit(root)
        for (index in 0 until root.childCount) {
            val child = root.getChild(index) ?: continue
            try { walk(child, visit) } finally { child.recycle() }
        }
    }

    private companion object {
        const val MAX_NODES = 3000
        const val MAX_ANCESTOR_DEPTH = 4
        val SEND_LABELS = setOf("send", "send message", "send prompt", "submit")
    }
}

class GptAndroidProfile : AccessibilityAppProfile("com.openai.chatgpt")

class GptWebProfile : AccessibilityAppProfile("com.android.chrome")
