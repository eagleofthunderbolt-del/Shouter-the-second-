package com.shouter.app

import android.os.Bundle
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo

enum class ActivationResult {
    SENT,
    FAILED
}

interface AppProfile {
    val packageName: String
    fun findCommands(root: AccessibilityNodeInfo): List<ShouterCommand>
    fun sendActivation(root: AccessibilityNodeInfo, context: Context): ActivationResult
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
        ShouterDiagnostics.record(
            context,
            if (clicked) "ACTION" else "FAILURE",
            "Send click " + if (clicked) "accepted by Android UI" else "rejected by Android UI"
        )
        return if (clicked) ActivationResult.SENT else ActivationResult.FAILED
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

class GptAndroidProfile : AccessibilityAppProfile("com.openai.chatgpt") {
    override fun sendActivation(
        root: AccessibilityNodeInfo,
        context: Context
    ): ActivationResult {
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

        // Reacquire the app window after injection. Compose can replace the Send
        // control when the composer changes from empty to non-empty.
        val service = context as? android.accessibilityservice.AccessibilityService
        val targetWindow = service?.windows.orEmpty().firstOrNull {
            it.root?.packageName?.toString() == packageName
        }
        val freshRoot = targetWindow?.root ?: root
        ShouterUiInspector.capture(
            context,
            freshRoot,
            packageName,
            targetWindow?.id ?: -1,
            force = true
        )

        val freshInput = findNode(freshRoot) { it.isEditable } ?: input
        val semanticSend = findNode(freshRoot) { node ->
            node.isClickable && node.isEnabled && sendLabel(node)
        }
        val send = semanticSend ?: findGeometricSend(freshInput)
        if (send == null) {
            ShouterDiagnostics.record(
                context,
                "FAILURE",
                "Send control not found after injection: no labelled or composer-aligned clickable control"
            )
            return ActivationResult.FAILED
        }

        ShouterDiagnostics.record(
            context,
            "INSPECTION",
            if (semanticSend != null) "ChatGPT Android Send control found by accessibility label"
            else "ChatGPT Android Send control found beside composer after injection"
        )
        val clicked = send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        ShouterDiagnostics.record(
            context,
            if (clicked) "ACTION" else "FAILURE",
            "Send click " + if (clicked) "accepted by Android UI" else "rejected by Android UI"
        )
        return if (clicked) ActivationResult.SENT else ActivationResult.FAILED
    }

    private fun sendLabel(node: AccessibilityNodeInfo): Boolean {
        val labels = listOfNotNull(
            node.contentDescription?.toString(),
            node.viewIdResourceName,
            node.className?.toString()
        ).joinToString(" ").lowercase()
        return labels.contains("send") || labels.contains("submit")
    }

    private fun findGeometricSend(input: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val inputBounds = android.graphics.Rect().also(input::getBoundsInScreen)
        if (inputBounds.isEmpty) return null

        var ancestor = input.parent
        var levels = 0
        while (ancestor != null && levels < 6) {
            val parentBounds = android.graphics.Rect().also(ancestor::getBoundsInScreen)
            val candidates = mutableListOf<Pair<AccessibilityNodeInfo, Int>>()

            fun collect(node: AccessibilityNodeInfo) {
                if (node.isClickable && node.isEnabled && !node.isEditable) {
                    val bounds = android.graphics.Rect().also(node::getBoundsInScreen)
                    val verticalOverlap = (minOf(bounds.bottom, inputBounds.bottom) -
                        maxOf(bounds.top, inputBounds.top)).coerceAtLeast(0)
                    val minimumHeight = minOf(bounds.height(), inputBounds.height()).coerceAtLeast(1)
                    val isToRight = bounds.centerX() > inputBounds.centerX()
                    val aligned = verticalOverlap.toFloat() / minimumHeight >= 0.45f
                    val insideParent = parentBounds.isEmpty || parentBounds.contains(bounds.centerX(), bounds.centerY())
                    if (isToRight && aligned && insideParent && !bounds.isEmpty) {
                        candidates += node to (bounds.width() * bounds.height())
                    }
                }
                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let(::collect)
                }
            }

            collect(ancestor)
            if (candidates.isNotEmpty()) {
                return candidates.minByOrNull { it.second }?.first
            }
            ancestor = ancestor.parent
            levels++
        }
        return null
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
}

class GptWebProfile : AccessibilityAppProfile("com.android.chrome")
