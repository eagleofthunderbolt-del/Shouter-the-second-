package com.shouter.app

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

interface AppProfile {
    val packageName: String
    fun findCommands(root: AccessibilityNodeInfo): List<ShouterCommand>
    fun sendActivation(root: AccessibilityNodeInfo): Boolean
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
        return found
    }

    override fun sendActivation(root: AccessibilityNodeInfo): Boolean {
        val input = findNode(root) { it.isEditable }
            ?: return false
        val arguments = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                "Wake up and read"
            )
        }
        if (!input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) return false

        val send = findNode(root) { node ->
            val label = listOfNotNull(
                node.text?.toString(),
                node.contentDescription?.toString(),
                node.viewIdResourceName
            ).joinToString(" ").lowercase()
            node.isClickable && (
                label.contains("send") ||
                label.contains("submit")
            )
        } ?: return false

        return send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(root)) return root
        for (index in 0 until root.childCount) {
            val child = root.getChild(index) ?: continue
            val match = findNode(child, predicate)
            if (match != null) return match
        }
        return null
    }

    private fun walk(root: AccessibilityNodeInfo, visit: (AccessibilityNodeInfo) -> Unit) {
        visit(root)
        for (index in 0 until root.childCount) {
            root.getChild(index)?.let { walk(it, visit) }
        }
    }
}

class GptAndroidProfile : AccessibilityAppProfile("com.openai.chatgpt")

class GptWebProfile : AccessibilityAppProfile("com.android.chrome")
