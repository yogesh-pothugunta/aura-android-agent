package com.aura.agent.model

import android.graphics.Rect

enum class AgentMode {
    GUIDE,
    ACT
}

enum class OrbVisualState {
    IDLE,
    LISTENING,
    THINKING,
    ACTING,
    PAUSED
}

data class UiNodeInfo(
    val id: Int,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val bounds: Rect,
    val isClickable: Boolean,
    val isScrollable: Boolean,
    val isEditable: Boolean,
    val isPassword: Boolean
) {
    val centerX: Int get() = bounds.centerX()
    val centerY: Int get() = bounds.centerY()
    val displayLabel: String
        get() = when {
            text.isNotBlank() -> text
            contentDesc.isNotBlank() -> contentDesc
            viewId.isNotBlank() -> viewId.substringAfterLast("/")
            else -> className.substringAfterLast(".")
        }
}

data class ParsedScreen(
    val packageName: String,
    val nodes: List<UiNodeInfo>,
    val compactJson: String,
    val redactedCount: Int,
    val isBlockedSensitiveApp: Boolean,
    val parseTimeMs: Long,
    val estimatedTokens: Int
)

data class AgentAction(
    val type: String, // tap, type_text, scroll, back, home, recents, open_app, highlight, ask_user, handoff_to_user, done
    val x: Float? = null,
    val y: Float? = null,
    val nodeId: Int? = null,
    val text: String? = null,
    val direction: String? = null,
    val packageName: String? = null,
    val reason: String? = null,
    val memoryUpdate: String? = null,
    val submit: Boolean = false
)

data class RunRecord(
    val id: String,
    val goal: String,
    val mode: AgentMode,
    val steps: Int,
    val avgLatencyMs: Long,
    val tokenSavingsPercent: Int,
    val status: String, // Done, Guided, Handoff, Stopped, Error
    val timestampMs: Long
)

data class RecordedStep(
    val type: String, // open_app, tap, type_text, scroll, back, home
    val packageName: String? = null,
    val label: String? = null,
    val text: String? = null,
    val direction: String? = null,
    val relX: Float? = null,
    val relY: Float? = null,
    val submit: Boolean = false
)

data class SkillRecipe(
    val id: String,
    val title: String,
    val command: String,
    val description: String,
    val mode: AgentMode,
    val recordedSteps: List<RecordedStep> = emptyList()
)

data class AuraSettings(
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val fallbackBaseUrl: String = "https://openrouter.ai/api/v1",
    val fallbackApiKey: String = "",
    val fallbackModel: String = "meta-llama/llama-3.3-70b-instruct:free",
    val defaultMode: AgentMode = AgentMode.ACT,
    val languageTag: String = "en-IN", // "en-IN" or "te-IN"
    val privacyShieldEnabled: Boolean = true,
    val xrayOverlayEnabled: Boolean = false,
    val showFloatingOrb: Boolean = false,
    val maxSteps: Int = 20
)

data class AgentUiSnapshot(
    val isRunning: Boolean = false,
    val orbState: OrbVisualState = OrbVisualState.IDLE,
    val mode: AgentMode = AgentMode.ACT,
    val currentGoal: String = "",
    val statusMessage: String = "Ready to assist",
    val stepIndex: Int = 0,
    val lastLatencyMs: Long = 0,
    val lastTokenSavingsPct: Int = 87,
    val pendingSafetyReason: String? = null,
    val pendingSafetyAction: AgentAction? = null,
    val timelineSteps: List<String> = emptyList(),
    val serviceConnected: Boolean = false
)
