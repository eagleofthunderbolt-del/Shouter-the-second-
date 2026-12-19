package com.shouter.app

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Captures control metadata only. Node text is deliberately never read or stored.
 */
object ShouterUiInspector {
    private const val MAX_VISITED = 2500
    private const val MAX_ROWS = 120

    fun capture(context: Context, root: AccessibilityNodeInfo, packageName: String, windowId: Int) {
        val rows = mutableListOf<String>()
        var visited = 0

        fun visit(node: AccessibilityNodeInfo, path: String) {
            if (visited >= MAX_VISITED || rows.size >= MAX_ROWS) return
            visited++
            val className = node.className?.toString().orEmpty()
            val isControl = node.isClickable || node.isLongClickable || node.isFocusable ||
                node.isEditable || className.endsWith("Button") ||
                className.endsWith("EditText") || className.contains("ImageButton")

            if (isControl) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val rawDescription = node.contentDescription?.toString().orEmpty()
                val safeDescription = if (
                    rawDescription.length in 1..48 &&
                    rawDescription.none { it.isISOControl() } &&
                    !rawDescription.contains("\n")
                ) rawDescription else if (rawDescription.isNotEmpty()) "[omitted]" else "-"
                val viewId = node.viewIdResourceName?.takeIf { it.length <= 120 } ?: "-"
                rows += "path=$path | class=$className | desc=$safeDescription | viewId=$viewId" +
                    " | clickable=${node.isClickable} | longClickable=${node.isLongClickable}" +
                    " | focusable=${node.isFocusable} | editable=${node.isEditable}" +
                    " | enabled=${node.isEnabled} | bounds=${bounds.flattenToString()}"
            }

            for (index in 0 until node.childCount) {
                if (visited >= MAX_VISITED || rows.size >= MAX_ROWS) break
                val child = node.getChild(index) ?: continue
                visit(child, if (path.isEmpty()) index.toString() else "$path.$index")
            }
        }

        visit(root, "")
        val report = buildString {
            appendLine("APP: $packageName")
            appendLine("WINDOW_ID: $windowId")
            appendLine("CAPTURED_AT: ${System.currentTimeMillis()}")
            appendLine("VISITED_NODES: $visited")
            appendLine("CONTROL_ROWS: ${rows.size}")
            appendLine("NOTE: Conversation/node text is excluded. Paths show parent-child positions.")
            rows.forEach(::appendLine)
            if (visited >= MAX_VISITED) appendLine("[Traversal limit reached]")
            if (rows.size >= MAX_ROWS) appendLine("[Control row limit reached]")
        }
        val prefs = context.getSharedPreferences(ShouterState.PREFS, Context.MODE_PRIVATE)
        val key = ShouterState.UI_INSPECTION_PREFIX + packageName
        if (prefs.getString(key, null) != report) {
            prefs.edit().putString(key, report).apply()
        }
    }
}
