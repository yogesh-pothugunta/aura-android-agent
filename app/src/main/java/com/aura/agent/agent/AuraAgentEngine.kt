package com.aura.agent.agent

import com.aura.agent.data.AuraStore
import com.aura.agent.model.AgentAction
import com.aura.agent.model.AgentMode
import com.aura.agent.model.AgentUiSnapshot
import com.aura.agent.model.OrbVisualState
import com.aura.agent.model.RunRecord
import com.aura.agent.service.AuraAccessibilityService
import com.aura.agent.service.UiTreeParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

class AuraAgentEngine(
    private val store: AuraStore,
    private val voice: VoiceController
) {
    private val llm = LlmClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var runJob: Job? = null

    private val _uiState = MutableStateFlow(AgentUiSnapshot())
    val uiState: StateFlow<AgentUiSnapshot> = _uiState.asStateFlow()

    fun setMode(mode: AgentMode) {
        _uiState.update { it.copy(mode = mode) }
        store.updateSettings { it.copy(defaultMode = mode) }
    }

    fun setOrbState(state: OrbVisualState, message: String? = null) {
        _uiState.update {
            it.copy(
                orbState = state,
                statusMessage = message ?: it.statusMessage
            )
        }
    }

    fun startGoal(goal: String, overrideMode: AgentMode? = null) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        val service = AuraAccessibilityService.instance
        if (service == null) {
            _uiState.update {
                it.copy(
                    statusMessage = "Enable Accessibility Service in Settings first.",
                    orbState = OrbVisualState.PAUSED
                )
            }
            return
        }

        val settings = store.settings.value
        val activeMode = overrideMode ?: _uiState.value.mode
        runJob?.cancel()

        service.showOverlay()
        service.clearHighlight()

        _uiState.update {
            it.copy(
                isRunning = true,
                mode = activeMode,
                currentGoal = cleanGoal,
                orbState = OrbVisualState.THINKING,
                statusMessage = "Planning next step…",
                stepIndex = 0,
                timelineSteps = listOf("Goal: $cleanGoal"),
                pendingSafetyAction = null,
                pendingSafetyReason = null
            )
        }

        runJob = scope.launch {
            val history = mutableListOf<String>()
            var scratchpad = ""
            var totalLatency = 0L
            var totalEstTokens = 0
            var step = 0
            var finalStatus = "Done"

            try {
                while (step < settings.maxSteps) {
                    step++
                    val screen = service.captureScreen(settings.privacyShieldEnabled)
                    totalLatency += screen.parseTimeMs
                    totalEstTokens += screen.estimatedTokens

                    if (screen.isBlockedSensitiveApp) {
                        val msg = "Privacy Shield blocked banking/UPI app. You have control."
                        pauseForHandoff(msg, service, settings.languageTag)
                        finalStatus = "Handoff"
                        break
                    }

                    _uiState.update {
                        it.copy(
                            stepIndex = step,
                            orbState = OrbVisualState.THINKING,
                            statusMessage = "Step $step · Analyzing ${screen.nodes.size} UI nodes…",
                            lastLatencyMs = screen.parseTimeMs
                        )
                    }
                    service.updateOverlayStatus("Step $step · Thinking…", OrbVisualState.THINKING, activeMode)

                    val actionRes = llm.decideNextAction(
                        goal = cleanGoal,
                        mode = activeMode,
                        screen = screen,
                        history = history,
                        memoryScratchpad = scratchpad,
                        settings = settings
                    )

                    if (actionRes.isFailure) {
                        val err = actionRes.exceptionOrNull()?.message ?: "LLM error"
                        updateTimeline("Error: $err")
                        service.updateOverlayStatus("Error — check API key", OrbVisualState.PAUSED, activeMode)
                        finalStatus = "Error"
                        break
                    }

                    val action = actionRes.getOrThrow()
                    if (!action.memoryUpdate.isNullOrBlank()) {
                        scratchpad = action.memoryUpdate
                    }

                    val targetNode = action.nodeId?.let { id -> screen.nodes.firstOrNull { it.id == id } }
                    val targetLabel = targetNode?.displayLabel.orEmpty()

                    // Hard safety gate before sensitive payments/orders
                    if (action.type == "tap" && settings.privacyShieldEnabled &&
                        UiTreeParser.isSensitivePaymentOrCheckout(targetLabel)
                    ) {
                        val msg = "Reached \"$targetLabel\" — please confirm & pay yourself."
                        pauseForHandoff(msg, service, settings.languageTag)
                        finalStatus = "Handoff"
                        break
                    }

                    val desc = action.reason ?: action.type
                    history.add("$step. ${action.type}: $desc")
                    updateTimeline("$step. $desc")

                    when (action.type) {
                        "open_app" -> {
                            val app = action.packageName ?: ""
                            _uiState.update { it.copy(orbState = OrbVisualState.ACTING, statusMessage = "Opening $app…") }
                            service.updateOverlayStatus("Opening $app…", OrbVisualState.ACTING, activeMode)
                            service.openAppByQuery(app)
                            delay(2200)
                        }
                        "highlight" -> {
                            if (targetNode != null) {
                                service.showGuideHighlight(targetNode, action.reason ?: "Tap here")
                                voice.speak(action.reason ?: "Tap the highlighted button", settings.languageTag)
                            }
                            finalStatus = "Guided"
                            break
                        }
                        "tap" -> {
                            val tx = targetNode?.centerX?.toFloat() ?: action.x
                            val ty = targetNode?.centerY?.toFloat() ?: action.y
                            if (tx != null && ty != null) {
                                if (activeMode == AgentMode.GUIDE && targetNode != null) {
                                    service.showGuideHighlight(targetNode, action.reason ?: "Tap here")
                                    delay(1400)
                                }
                                service.updateOverlayStatus(desc.take(32), OrbVisualState.ACTING, activeMode)
                                service.performTap(tx, ty)
                                delay(1600)
                            }
                        }
                        "type_text" -> {
                            val txt = action.text.orEmpty()
                            if (targetNode != null) {
                                service.performTap(targetNode.centerX.toFloat(), targetNode.centerY.toFloat())
                                delay(450)
                            }
                            service.performTypeText(txt, targetNode?.bounds)
                            delay(1000)
                        }
                        "scroll" -> {
                            service.updateOverlayStatus("Scrolling ${action.direction ?: "down"}…", OrbVisualState.ACTING, activeMode)
                            service.performScroll(action.direction ?: "down")
                            delay(1300)
                        }
                        "back", "home", "recents" -> {
                            service.performGlobalNav(action.type)
                            delay(1200)
                        }
                        "ask_user", "handoff_to_user" -> {
                            pauseForHandoff(action.reason ?: "Ready for your input.", service, settings.languageTag)
                            finalStatus = "Handoff"
                            break
                        }
                        "done" -> {
                            voice.speak(action.reason ?: "Done!", settings.languageTag)
                            service.updateOverlayStatus("Done ✓", OrbVisualState.IDLE, activeMode)
                            finalStatus = if (activeMode == AgentMode.GUIDE) "Guided" else "Done"
                            break
                        }
                        else -> delay(800)
                    }
                }
            } finally {
                val avgLat = if (step > 0) totalLatency / step else 0L
                val baselineScreenshotTokens = (step * 2400).coerceAtLeast(2400)
                val savingsPct = ((1.0 - (totalEstTokens.toDouble() / baselineScreenshotTokens)) * 100)
                    .toInt()
                    .coerceIn(10, 96)

                store.addRun(
                    RunRecord(
                        id = UUID.randomUUID().toString(),
                        goal = cleanGoal,
                        mode = activeMode,
                        steps = step,
                        avgLatencyMs = avgLat,
                        tokenSavingsPercent = savingsPct,
                        status = finalStatus,
                        timestampMs = System.currentTimeMillis()
                    )
                )

                _uiState.update {
                    it.copy(
                        isRunning = false,
                        orbState = if (finalStatus == "Handoff" || finalStatus == "Error") OrbVisualState.PAUSED else OrbVisualState.IDLE,
                        lastLatencyMs = avgLat,
                        lastTokenSavingsPct = savingsPct
                    )
                }
            }
        }
    }

    private fun pauseForHandoff(message: String, service: AuraAccessibilityService, languageTag: String) {
        updateTimeline("HOLD: $message")
        service.updateOverlayStatus("Hold · Your turn", OrbVisualState.PAUSED, _uiState.value.mode)
        voice.speak(message, languageTag)
        _uiState.update {
            it.copy(
                orbState = OrbVisualState.PAUSED,
                statusMessage = message,
                pendingSafetyReason = message
            )
        }
    }

    private fun updateTimeline(line: String) {
        _uiState.update {
            it.copy(timelineSteps = (it.timelineSteps + line).takeLast(12))
        }
    }

    fun stop(reason: String = "Stopped") {
        runJob?.cancel()
        runJob = null
        AuraAccessibilityService.instance?.clearHighlight()
        AuraAccessibilityService.instance?.updateOverlayStatus("Aura · Stopped", OrbVisualState.IDLE, _uiState.value.mode)
        _uiState.update {
            it.copy(
                isRunning = false,
                orbState = OrbVisualState.IDLE,
                statusMessage = reason,
                pendingSafetyAction = null,
                pendingSafetyReason = null
            )
        }
    }
}
