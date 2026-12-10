package com.agentdroid.sample.agentdroid

import android.app.Activity
import android.util.Log
import android.view.View
import android.widget.EditText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.agentdroid.runtime.CommandResponse
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowActivity
import org.robolectric.shadows.ShadowLooper
import org.robolectric.android.controller.ActivityController

/**
 * Dispatches actions to the UI and returns updated state.
 */
class ActionDispatcher(
    private val composeRule: AndroidComposeTestRule<*, *>,
    private val uiTreeWalker: UiTreeWalker,
    private val crashLogTrap: CrashLogTrap,
    private val activity: Activity,
    private val activityController: ActivityController<*>? = null
) {

    private val TAG = "ActionDispatcher"

    /**
     * Execute a UI tree fetch action.
     */
    fun executeUiTree(unmerged: Boolean, step: Long): CommandResponse {
        val tree = crashLogTrap.executeAndCapture(step, "ui-tree") {
            uiTreeWalker.walk(unmerged, step)
        }

        return when (tree) {
            is CrashLogTrap.Result.Success -> {
                val uiTree = tree.value
                crashLogTrap.updateLastUiTree(uiTree)
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("ok", step, uiTree.toJson(), logs = logs)
            }
            is CrashLogTrap.Result.Failure -> {
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("crashed", step, null, tree.crash, logs)
            }
        }
    }

    /**
     * Execute a click action.
     */
    fun executeClick(payload: JSONObject, step: Long): CommandResponse {
        val target = findTarget(payload)
        if (target == null) {
            println("[AgentDroid][ERROR] executeClick: Target not found")
            return CommandResponse("error", step, JSONObject().put("error", "Target not found"))
        }

        val result = crashLogTrap.executeAndCapture(step, "click") {
            when (target) {
                is SemanticsNodeInteraction -> {
                    target.performClick()
                    composeRule.waitForIdle()
                    ShadowLooper.idleMainLooper()
                }
                is View -> {
                    target.performClick()
                    composeRule.waitForIdle()
                    ShadowLooper.idleMainLooper()
                }
                else -> throw IllegalArgumentException("Unknown target type: ${target.javaClass}")
            }
            uiTreeWalker.walk(true, step)
        }

        return when (result) {
            is CrashLogTrap.Result.Success -> {
                val uiTree = result.value
                crashLogTrap.updateLastUiTree(uiTree)
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("ok", step, uiTree.toJson(), logs = logs)
            }
            is CrashLogTrap.Result.Failure -> {
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("crashed", step, null, result.crash, logs)
            }
        }
    }

    /**
     * Execute a type text action.
     */
    fun executeType(payload: JSONObject, step: Long): CommandResponse {
        val target = findTarget(payload)
        // Accept both camelCase (input) and snake_case (input) - they're the same
        val input = payload.optString("input", "")
        // Accept both camelCase (replace) and snake_case (replace) - they're the same
        val replace = payload.optBoolean("replace", true)

        if (target == null) {
            println("[AgentDroid][ERROR] executeType: Target not found for payload: $payload")
            return CommandResponse("error", step, JSONObject().put("error", "Target not found"))
        }

        val result = crashLogTrap.executeAndCapture(step, "type") {
            when (target) {
                is SemanticsNodeInteraction -> {
                    if (replace) {
                        target.performTextReplacement(input)
                    } else {
                        target.performTextInput(input)
                    }
                    composeRule.waitForIdle()
                    ShadowLooper.idleMainLooper()
                }
                is android.widget.EditText -> {
                    if (replace) {
                        target.setText(input)
                    } else {
                        target.append(input)
                    }
                    composeRule.waitForIdle()
                    ShadowLooper.idleMainLooper()
                }
                else -> throw IllegalArgumentException("Target is not editable: ${target.javaClass}")
            }
            uiTreeWalker.walk(true, step)
        }

        return when (result) {
            is CrashLogTrap.Result.Success -> {
                val uiTree = result.value
                crashLogTrap.updateLastUiTree(uiTree)
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("ok", step, uiTree.toJson(), logs = logs)
            }
            is CrashLogTrap.Result.Failure -> {
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("crashed", step, null, result.crash, logs)
            }
        }
    }

    /**
     * Execute a scroll action.
     */
    fun executeScroll(payload: JSONObject, step: Long): CommandResponse {
        val target = findTarget(payload)
        val direction = payload.optString("direction", "down")

        if (target == null) {
            return CommandResponse("error", step, JSONObject().put("error", "Target not found"))
        }

        val result = crashLogTrap.executeAndCapture(step, "scroll") {
            when (target) {
                is SemanticsNodeInteraction -> {
                    target.performScrollTo()
                    composeRule.waitForIdle()
                    ShadowLooper.idleMainLooper()
                }
                is View -> {
                    when (direction) {
                        "down" -> target.scrollBy(0, target.height / 2)
                        "up" -> target.scrollBy(0, -target.height / 2)
                        "left" -> target.scrollBy(-target.width / 2, 0)
                        "right" -> target.scrollBy(target.width / 2, 0)
                    }
                    composeRule.waitForIdle()
                    ShadowLooper.idleMainLooper()
                }
                else -> throw IllegalArgumentException("Unknown target type for scroll: ${target.javaClass}")
            }
            uiTreeWalker.walk(true, step)
        }

        return when (result) {
            is CrashLogTrap.Result.Success -> {
                val uiTree = result.value
                crashLogTrap.updateLastUiTree(uiTree)
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("ok", step, uiTree.toJson(), logs = logs)
            }
            is CrashLogTrap.Result.Failure -> {
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("crashed", step, null, result.crash, logs)
            }
        }
    }

    /**
     * Execute a back action (system back press).
     */
    fun executeBack(step: Long): CommandResponse {
        val result = crashLogTrap.executeAndCapture(step, "back") {
            // Use the activity passed to ActionDispatcher (from ActivityScenarioRule)
            // Note: onBackPressed() is deprecated but needed for Robolectric
            activity.onBackPressed()
            composeRule.waitForIdle()
            ShadowLooper.idleMainLooper()
            uiTreeWalker.walk(false, step)
        }

        return when (result) {
            is CrashLogTrap.Result.Success -> {
                val uiTree = result.value
                crashLogTrap.updateLastUiTree(uiTree)
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("ok", step, uiTree.toJson(), logs = logs)
            }
            is CrashLogTrap.Result.Failure -> {
                println("[AgentDroid][ERROR] executeBack crashed: ${result.crash?.message}")
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("crashed", step, null, result.crash, logs)
            }
        }
    }

    /**
     * Execute an advance-time action.
     */
    fun executeAdvanceTime(payload: JSONObject, step: Long): CommandResponse {
        val millis = payload.optLong("millis", 1000)

        val result = crashLogTrap.executeAndCapture(step, "advance-time") {
            ShadowLooper.idleMainLooper(millis, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeRule.waitForIdle()
            uiTreeWalker.walk(false, step)
        }

        return when (result) {
            is CrashLogTrap.Result.Success -> {
                val uiTree = result.value
                crashLogTrap.updateLastUiTree(uiTree)
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("ok", step, uiTree.toJson(), logs = logs)
            }
            is CrashLogTrap.Result.Failure -> {
                val logs = crashLogTrap.captureLogsSince(step - 1, step)
                CommandResponse("crashed", step, null, result.crash, logs)
            }
        }
    }

    /**
     * Get crashes and logs since a step.
     */
    fun executeCrashesAndLogs(sinceStep: Long, currentStep: Long): CommandResponse {
        val crashes = crashLogTrap.getCrashesSince(sinceStep)
        val logs = crashLogTrap.getLogsSince(sinceStep)

        val json = JSONObject()
        val crashesArray = JSONArray()
        for (crash in crashes) {
            crashesArray.put(crash.toJson())
        }
        val logsArray = JSONArray()
        for (log in logs) {
            logsArray.put(log.toJson())
        }
        json.put("crashes", crashesArray)
        json.put("logs", logsArray)

        return CommandResponse("ok", currentStep, json, logs = logs)
    }

    /**
     * Find a target node by nodeId, text, or testTag.
     * Accepts both camelCase (testTag) and snake_case (test_tag) for compatibility.
     * Reads unmerged from payload; defaults to false to match walk(false, step).
     * Returns SemanticsNodeInteraction so that performClick/performTextInput can be called on it.
     */
    private fun findTarget(payload: JSONObject): Any? {
        // Try nodeId (camelCase) first
        val nodeId = payload.optString("nodeId") ?: payload.optString("node_id")
        if (nodeId.isNotEmpty()) {
            val node = uiTreeWalker.getNodeById(nodeId)
            if (node != null) return node
        }

        // Try testTag (camelCase) or test_tag (snake_case)
        val testTagFromCamel = payload.optString("testTag")
        val testTagFromSnake = payload.optString("test_tag")
        val testTag = if (testTagFromCamel.isNotEmpty()) testTagFromCamel else testTagFromSnake
        if (testTag.isNotEmpty()) {
            try {
                // Use unmerged tree to match original walk behavior
                val result = composeRule.onNodeWithTag(testTag, useUnmergedTree = true)
                return result
            } catch (e: Exception) {
                // Fall through to text search
            }
        }

        // Try text
        val text = payload.optString("text")
        if (text.isNotEmpty()) {
            try {
                val result = composeRule.onNodeWithText(text)
                return result
            } catch (e: Exception) {
                // Not found
            }
        }

        return null
    }
}