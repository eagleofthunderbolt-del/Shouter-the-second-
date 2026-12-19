package com.shouter.app

import android.os.Bundle
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo

enum class ActivationResult {
    SENT,
    NEEDS_NEW_CHAT,
    FAILED
}

interface AppProfile {
    val packageName: String
    fun findCommands(root: AccessibilityNodeInfo): List<ShouterCommand>
    fun sendActivation(root: AccessibilityNodeInfo, context: Context): ActivationResult
    fun recoverContextFull(root: AccessibilityNodeInfo): Boolean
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

    override fun sendActivation(root: AccessibilityNodeInfo, context: Context): ActivationResult {
        if (hasContextFull(root)) {
            val clicked = clickNewChat(root)
            ShouterDiagnostics.record(context, "RECOVERY", "Context-full popup after insertion; New chat click " + if (clicked) "accepted" else "failed")
            return if (clicked) ActivationResult.NEEDS_NEW_CHAT else ActivationResult.FAILED
        }

        val input = findNode(root) { it.isEditable }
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
        if (!input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
            ShouterDiagnostics.record(context, "FAILURE", "Composer rejected ACTION_SET_TEXT")
            return ActivationResult.FAILED
        }
        ShouterDiagnostics.record(context, "ACTION", "Activation text inserted into composer")

        // The context-full dialog can appear after text entry. Never press Send
        // while that dialog is covering the conversation.
        if (hasContextFull(root)) {
            val clicked = clickNewChat(root)
            ShouterDiagnostics.record(context, "RECOVERY", "Context-full popup after insertion; New chat click " + if (clicked) "accepted" else "failed")
            return if (clicked) ActivationResult.NEEDS_NEW_CHAT else ActivationResult.FAILED
        }

        val send = findNode(root) { node ->
            val label = labelOf(node)
            node.isClickable && (label.contains("send") || label.contains("submit"))
        }
        if (send == null) {
            ShouterDiagnostics.record(context, "FAILURE", "Send control not found: no clickable node labelled send or submit")
            return ActivationResult.FAILED
        }
        ShouterDiagnostics.record(context, "INSPECTION", "Candidate Send control found")
        val clicked = send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        ShouterDiagnostics.record(context, if (clicked) "ACTION" else "FAILURE", "Send click " + if (clicked) "accepted by Android UI" else "rejected by Android UI")
        return if (clicked) ActivationResult.SENT else ActivationResult.FAILED
    }

    override fun recoverContextFull(root: AccessibilityNodeInfo): Boolean =
        hasContextFull(root) && clickNewChat(root)

    private fun hasContextFull(root: AccessibilityNodeInfo): Boolean {
        var found = false
        walk(root) { node ->
            val label = labelOf(node)
            if (label.contains("context window full") || label.contains("context is full")) {
                found = true
            }
        }
        return found
    }

    private fun clickNewChat(root: AccessibilityNodeInfo): Boolean {
        val button = findNode(root) { node ->
            node.isClickable && labelOf(node).contains("new chat")
        } ?: return false
        return button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun labelOf(node: AccessibilityNodeInfo): String =
        listOfNotNull(
            node.text?.toString(),
            node.contentDescription?.toString(),
            node.viewIdResourceName
        ).joinToString(" ").lowercase()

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
