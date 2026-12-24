package com.aura.agent.agent

import com.aura.agent.data.AuraStore
import com.aura.agent.model.AgentMode
import com.aura.agent.model.AgentUiSnapshot
import com.aura.agent.model.AuraSettings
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

    suspend fun testApiKeys(settings: AuraSettings): Result<String> = llm.testConnection(settings)

    fun startGoal(goal: String, overrideMode: AgentMode? = null) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        val service = AuraAccessibilityService.instance
        if (service == null) {
            _uiState.update {
                it.copy(
                    statusMessage = "Enable Accessibility Service in Setup tab first.",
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
                statusMessage = "Starting…",
                stepIndex = 0,
                timelineSteps = listOf("Goal: $cleanGoal"),
                pendingSafetyAction = null,
                pendingSafetyReason = null
            )
        }

        runJob = scope.launch {
            val history = mutableListOf<String>()
            var lastActionSig = ""
            var repeatCount = 0
            var recoveryHint: String? = null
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

                    // Multimodal Vision fallback ONLY when UI tree is sparse (images/video cards/banners)
                    val screenshotB64 = if (screen.nodes.size < 10 && settings.geminiApiKey.isNotBlank()) {
                        service.captureScreenshotBase64()
                    } else null

                    _uiState.update {
                        it.copy(
                            stepIndex = step,
                            orbState = OrbVisualState.THINKING,
                            statusMessage = "Step $step · Thinking…",
                            lastLatencyMs = screen.parseTimeMs
                        )
                    }
                    service.updateOverlayStatus("Thinking…", OrbVisualState.THINKING, activeMode, step)

                    val llmStart = System.currentTimeMillis()
                    val actionRes = llm.decideNextAction(
                        goal = cleanGoal,
                        mode = activeMode,
                        screen = screen,
                        history = history,
                        memoryScratchpad = scratchpad,
                        recoveryHint = recoveryHint,
                        screenshotBase64 = screenshotB64,
                        settings = settings
                    )
                    val llmMs = System.currentTimeMillis() - llmStart
                    totalLatency += llmMs
                    recoveryHint = null

                    if (actionRes.isFailure) {
                        val err = actionRes.exceptionOrNull()?.message ?: "LLM error"
                        updateTimeline("Error: $err")
                        service.updateOverlayStatus("API Error", OrbVisualState.PAUSED, activeMode, step)
                        _uiState.update { it.copy(statusMessage = err) }
                        finalStatus = "Error"
                        break
                    }

                    val action = actionRes.getOrThrow()
                    if (!action.memoryUpdate.isNullOrBlank()) {
                        scratchpad = action.memoryUpdate
                    }

                    // Loop detection: catch repeated stuck actions immediately
                    val actionSig = "${action.type}:${action.nodeId}:${action.text}:${action.packageName}"
                    if (actionSig == lastActionSig) {
                        repeatCount++
                        if (repeatCount >= 2) {
                            recoveryHint = "Previous action ($actionSig) repeated twice with no progress. Try scrolling down, tapping a different node, or pressing back."
                            repeatCount = 0
                        }
                    } else {
                        lastActionSig = actionSig
                        repeatCount = 0
                    }

                    val targetNode = action.nodeId?.let { id -> screen.nodes.firstOrNull { it.id == id } }
                    val targetLabel = targetNode?.displayLabel.orEmpty()

                    // Hard safety gate before payment / order / transfer buttons
                    if (action.type == "tap" && settings.privacyShieldEnabled &&
                        UiTreeParser.isSensitivePaymentOrCheckout(targetLabel)
                    ) {
                        val msg = "Reached \"$targetLabel\" — please complete payment safely."
                        pauseForHandoff(msg, service, settings.languageTag)
                        finalStatus = "Handoff"
                        break
                    }

                    val desc = action.reason ?: action.type
                    history.add("$step.${action.type}($desc)")
                    updateTimeline("$step. $desc (${llmMs}ms)")

                    val beforePkg = service.getCurrentPackageName()

                    when (action.type) {
                        "open_app" -> {
                            val app = action.packageName ?: ""
                            _uiState.update { it.copy(orbState = OrbVisualState.ACTING, statusMessage = "Opening $app…") }
                            service.updateOverlayStatus("Opening $app", OrbVisualState.ACTING, activeMode, step)
                            service.openAppByQuery(app)
                            waitForAppChange(service, beforePkg, maxWaitMs = 1900)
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
                                    delay(900)
                                }
                                service.updateOverlayStatus(desc.take(26), OrbVisualState.ACTING, activeMode, step)
                                service.performSmartTap(tx, ty, targetNode?.bounds)
                                waitForUiSettle(maxWaitMs = 950)
                            }
                        }
                        "type_text" -> {
                            val txt = action.text.orEmpty()
                            service.updateOverlayStatus("Typing \"$txt\"", OrbVisualState.ACTING, activeMode, step)
                            if (targetNode != null) {
                                service.performSmartTap(targetNode.centerX.toFloat(), targetNode.centerY.toFloat(), targetNode.bounds)
                                delay(260)
                            }
                            service.performTypeText(txt, targetNode?.bounds, submitSearch = action.submit)
                            waitForUiSettle(maxWaitMs = 1100)
                        }
                        "scroll" -> {
                            service.updateOverlayStatus("Scrolling ${action.direction ?: "down"}", OrbVisualState.ACTING, activeMode, step)
                            service.performScroll(action.direction ?: "down")
                            delay(650)
                        }
                        "back", "home", "recents" -> {
                            service.performGlobalNav(action.type)
                            delay(650)
                        }
                        "ask_user", "handoff_to_user" -> {
                            pauseForHandoff(action.reason ?: "Ready for your input.", service, settings.languageTag)
                            finalStatus = "Handoff"
                            break
                        }
                        "done" -> {
                            voice.speak(action.reason ?: "Done!", settings.languageTag)
                            service.updateOverlayStatus("Done ✓", OrbVisualState.IDLE, activeMode, step)
                            finalStatus = if (activeMode == AgentMode.GUIDE) "Guided" else "Done"
                            break
                        }
                        else -> delay(450)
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

    /**
     * Fast polling instead of blind 2.2s sleeping: moves on the instant the new app appears.
     */
    private suspend fun waitForAppChange(service: AuraAccessibilityService, beforePkg: String, maxWaitMs: Long) {
        val start = System.currentTimeMillis()
        delay(350)
        while (System.currentTimeMillis() - start < maxWaitMs) {
            val nowPkg = service.getCurrentPackageName()
            if (nowPkg.isNotBlank() && nowPkg != beforePkg && nowPkg != "com.aura.agent") {
                delay(350)
                return
            }
            delay(180)
        }
    }

    private suspend fun waitForUiSettle(maxWaitMs: Long) {
        delay(maxWaitMs.coerceAtMost(950))
    }

    private fun pauseForHandoff(message: String, service: AuraAccessibilityService, languageTag: String) {
        updateTimeline("HOLD: $message")
        service.updateOverlayStatus("Your turn", OrbVisualState.PAUSED, _uiState.value.mode, _uiState.value.stepIndex)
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
        AuraAccessibilityService.instance?.updateOverlayStatus("Ready", OrbVisualState.IDLE, _uiState.value.mode, 0)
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
