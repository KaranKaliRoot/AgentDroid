package com.agentdroid.sample.agentdroid

import android.app.Activity
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import com.agentdroid.runtime.UiNode
import com.agentdroid.runtime.UiTree
import androidx.compose.ui.text.AnnotatedString

/** Safe property getter: returns null if key not present instead of throwing */
private fun <T> SemanticsConfiguration.safeGet(key: SemanticsPropertyKey<T>): T? {
    return if (this.contains(key)) this[key] else null
}

/**
 * Walks the UI tree and extracts meaningful/interactive nodes.
 * Uses direct Compose Semantics APIs (zero reflection).
 * Falls back to Android View hierarchy if Compose traversal fails.
 */
class UiTreeWalker(
    private val composeRule: AndroidComposeTestRule<*, *>,
    private val activity: Activity
) {

    private var nodeIdCounter = 0
    private val nodeIdMap = mutableMapOf<String, Any>()

    /**
     * Walks the UI tree and returns a compact UI tree.
     * @param unmerged Whether to use unmerged Compose semantics tree
     * @param step Current step counter
     * @return UiTree with nodes
     */
    fun walk(unmerged: Boolean, step: Long): UiTree {
        nodeIdCounter = 0
        nodeIdMap.clear()

        val nodes = mutableListOf<UiNode>()
        var screenName: String? = null

        // Try Compose Semantics first
        try {
            val rootInteraction = composeRule.onRoot(useUnmergedTree = unmerged)
            screenName = extractScreenName(rootInteraction)
            val rootNode = rootInteraction.fetchSemanticsNode()
            walkSemanticsTree(rootNode, nodes, unmerged)
        } catch (e: Exception) {
            // Fallback to View hierarchy
            val decorView = activity.window.decorView
            walkView(decorView, nodes)
        }

        // Filter out non-meaningful nodes
        val meaningfulNodes = nodes.filter { isMeaningful(it) }
        return UiTree(step = step, nodes = meaningfulNodes, screenName = screenName)
    }

    /** Walk the semantics tree - recursive traversal using direct Compose Semantics APIs */
    private fun walkSemanticsTree(node: SemanticsNode, nodes: MutableList<UiNode>, unmerged: Boolean) {
        // Use safeGet to avoid Key not present exceptions
        val testTag: String? = node.config.safeGet(SemanticsProperties.TestTag)
        val textAnnotated: AnnotatedString? = node.config.safeGet(SemanticsProperties.Text)?.firstOrNull()
        val text: String? = textAnnotated?.text
        val editableTextAnnotated: AnnotatedString? = node.config.safeGet(SemanticsProperties.EditableText)
        val editableText: String? = editableTextAnnotated?.text
        val contentDescription: String? = node.config.safeGet(SemanticsProperties.ContentDescription)?.firstOrNull()
        val roleObj: Any? = node.config.safeGet(SemanticsProperties.Role)
        val role: String? = roleObj?.toString()

        // Use editableText if available, otherwise fall back to text
        val effectiveText = editableText ?: text

        // Check if clickable/editable by trying to find the node via testTag
        // This uses the same Compose test API as ActionDispatcher
        var isClickable = false
        var isEditable = false

        if (testTag != null && testTag.isNotBlank()) {
            try {
                // Check if we can perform click on it
                isClickable = true // If onNodeWithTag succeeds, it's at least accessible
                // Check if editable by checking editableText
                isEditable = editableText != null
            } catch (e: Exception) {
                // Not found or not clickable
            }
        }

        // Create node if it has meaningful content
        val hasMeaningfulContent = (testTag != null && testTag.isNotBlank())
            || (effectiveText != null && effectiveText.isNotBlank())
            || (contentDescription != null && contentDescription.isNotBlank())
            || isClickable
            || isEditable
            || role != null

        if (hasMeaningfulContent) {
            nodeIdCounter++
            val nodeId = "n${nodeIdCounter}"

            val determinedRole = when {
                isEditable -> "text_field"
                isClickable -> "button"
                effectiveText != null && effectiveText.isNotBlank() -> "text"
                contentDescription != null -> "image"
                testTag != null && testTag.isNotBlank() -> "container"
                role != null -> role.lowercase()
                else -> "unknown"
            }

            val actions = mutableListOf<String>()
            if (isClickable) actions.add("click")
            if (isEditable) actions.add("type")

            val uiNode = UiNode(
                nodeId = nodeId,
                role = determinedRole,
                text = effectiveText,
                contentDescription = contentDescription,
                testTag = testTag,
                enabled = true,
                checked = null,
                clickable = isClickable,
                editable = isEditable,
                actions = actions
            )

            nodes.add(uiNode)
            nodeIdMap[nodeId] = node
        }

        // Recursively process children
        for (child in node.children) {
            walkSemanticsTree(child, nodes, unmerged)
        }
    }

    /** Extract screen name from interaction */
    private fun extractScreenName(node: SemanticsNodeInteraction): String? {
        return try {
            val semanticsNode = node.fetchSemanticsNode()
            val testTag: String? = semanticsNode.config.safeGet(SemanticsProperties.TestTag)
            if (testTag != null && testTag.endsWith("_title")) {
                testTag
            } else {
                val contentDesc: String? = semanticsNode.config.safeGet(SemanticsProperties.ContentDescription)?.firstOrNull()
                contentDesc
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Fallback: Walk Android View hierarchy */
    private fun walkView(view: View, nodes: MutableList<UiNode>) {
        val nodeId = "n${++nodeIdCounter}"
        val testTag = view.getTag(com.agentdroid.sample.R.id.test_tag)?.toString()
        val text = extractViewText(view)
        val contentDesc = view.contentDescription?.toString()
        val enabled = view.isEnabled
        val isClickable = view.isClickable
        val isEditable = view is android.widget.EditText
        val checked = if (view is android.widget.Checkable) view.isChecked else null

        val role = when {
            isEditable -> "text_field"
            isClickable -> "button"
            text != null && text.isNotBlank() -> "text"
            contentDesc != null -> "image"
            view is ViewGroup -> "container"
            else -> "view"
        }

        val actions = mutableListOf<String>()
        if (isClickable) actions.add("click")
        if (isEditable) actions.add("type")
        if (view is android.widget.ScrollView || view is androidx.core.widget.NestedScrollView) actions.add("scroll")

        val uiNode = UiNode(
            nodeId = nodeId,
            role = role,
            text = text,
            contentDescription = contentDesc,
            testTag = testTag,
            enabled = enabled,
            checked = checked,
            clickable = isClickable,
            editable = isEditable,
            actions = actions
        )

        nodes.add(uiNode)
        nodeIdMap[nodeId] = view

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                walkView(view.getChildAt(i), nodes)
            }
        }
    }

    private fun extractViewText(view: View): String? {
        return when (view) {
            is android.widget.TextView -> view.text.toString()
            is android.widget.EditText -> view.text.toString()
            is android.widget.Button -> view.text.toString()
            else -> null
        }
    }

    /** Minimal fix: A node is meaningful if it has testTag, text, contentDescription,
     *  is clickable/editable, has checked state, or has a known role.
     *  Note: testTag may be the literal string "null" from Compose, so check both null and content
     */
    private fun isMeaningful(node: UiNode): Boolean {
        val text = node.text
        val contentDescription = node.contentDescription
        val testTag = node.testTag
        val meaningfulTestTag = testTag != null && testTag.isNotBlank() && testTag != "null"
        return (text != null && text.isNotBlank())
            || (contentDescription != null && contentDescription.isNotBlank())
            || meaningfulTestTag
            || node.clickable
            || node.editable
            || node.checked != null
            || node.role != "unknown"
            || node.role == "container"
    }

    /**
     * Get the node reference by nodeId for action targeting.
     */
    fun getNodeById(nodeId: String): Any? {
        return nodeIdMap[nodeId]
    }
}