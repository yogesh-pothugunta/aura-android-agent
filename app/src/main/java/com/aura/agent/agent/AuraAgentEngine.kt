package com.aura.agent.agent

import com.aura.agent.data.AuraStore
import com.aura.agent.model.AgentMode
import com.aura.agent.model.AgentUiSnapshot
import com.aura.agent.model.AuraSettings
import com.aura.agent.model.OrbVisualState
import com.aura.agent.model.RecordedStep
import com.aura.agent.model.RunRecord
import com.aura.agent.model.SkillRecipe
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
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume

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
            val recordedSteps = mutableListOf<RecordedStep>()
            var lastActionSig = ""
            var repeatCount = 0
            var recoveryHint: String? = null
            var useVisionNext = false
            var scratchpad = ""
            var totalLatency = 0L
            var totalEstTokens = 0
            var step = 0
            var finalStatus = "Done"

            try {
                while (step < settings.maxSteps) {
                    step++
                    val screen = service.captureScreen(settings.privacyShieldEnabled)
                    val currentScreenSig = UiTreeParser.fingerprint(screen)
                    totalLatency += screen.parseTimeMs
                    totalEstTokens += screen.estimatedTokens

                    if (screen.isBlockedSensitiveApp) {
                        val msg = "Privacy Shield blocked banking/UPI app. You have control."
                        pauseForHandoff(msg, service, settings.languageTag)
                        finalStatus = "Handoff"
                        break
                    }

                    // Set-of-Mark (SoM) Vision automatically activates on:
                    // - sparse UI trees (<12 nodes)
                    // - visual-heavy apps like YouTube/Swiggy/Zomato
                    // - right after a missed/no-change tap!
                    val isVisualApp = screen.packageName.contains("youtube", true) ||
                        screen.packageName.contains("swiggy", true) ||
                        screen.packageName.contains("zomato", true) ||
                        screen.packageName.contains("instagram", true)
                    val needSoM = (useVisionNext || screen.nodes.size < 12 || (step >= 2 && isVisualApp)) &&
                        settings.geminiApiKey.isNotBlank()
                    val screenshotB64 = if (needSoM) {
                        service.captureSetOfMarkScreenshotBase64(screen.nodes)
                    } else null
                    useVisionNext = false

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

                    // Floating Slide-to-Confirm Safety Gate before payment / order / transfer buttons
                    if (action.type == "tap" && settings.privacyShieldEnabled &&
                        UiTreeParser.isSensitivePaymentOrCheckout(targetLabel)
                    ) {
                        val msg = "Reached \"$targetLabel\" — slide to approve or abort."
                        _uiState.update { it.copy(orbState = OrbVisualState.PAUSED, statusMessage = msg, pendingSafetyReason = msg) }
                        service.updateOverlayStatus("Approve?", OrbVisualState.PAUSED, activeMode, step)
                        voice.speak("Please confirm $targetLabel", settings.languageTag)
                        val approved = awaitSafetyApproval(service, targetLabel)
                        if (!approved) {
                            updateTimeline("ABORTED by user at: $targetLabel")
                            finalStatus = "Handoff"
                            break
                        }
                        updateTimeline("APPROVED by user: $targetLabel")
                    }

                    val desc = action.reason ?: action.type
                    history.add("$step.${action.type}($desc)")
                    updateTimeline("$step. $desc (${llmMs}ms)")

                    val beforePkg = service.getCurrentPackageName()

                    when (action.type) {
                        "youtube_search" -> {
                            val q = action.text.orEmpty()
                            service.updateOverlayStatus("YouTube: $q", OrbVisualState.ACTING, activeMode, step)
                            service.launchYouTubeSearch(q)
                            recordedSteps.add(RecordedStep(type = "open_app", packageName = "youtube"))
                            useVisionNext = true
                            delay(1800)
                        }
                        "maps_search" -> {
                            val q = action.text.orEmpty()
                            service.updateOverlayStatus("Maps: $q", OrbVisualState.ACTING, activeMode, step)
                            service.launchMapsSearch(q)
                            delay(1500)
                        }
                        "open_settings" -> {
                            val sec = action.packageName.orEmpty()
                            service.updateOverlayStatus("Settings: $sec", OrbVisualState.ACTING, activeMode, step)
                            service.launchSettingsSection(sec)
                            delay(1100)
                        }
                        "open_url" -> {
                            val url = action.text.orEmpty()
                            service.updateOverlayStatus("Opening link…", OrbVisualState.ACTING, activeMode, step)
                            service.launchUrl(url)
                            delay(1400)
                        }
                        "open_app" -> {
                            val app = action.packageName ?: ""
                            _uiState.update { it.copy(orbState = OrbVisualState.ACTING, statusMessage = "Opening $app…") }
                            service.updateOverlayStatus("Opening $app", OrbVisualState.ACTING, activeMode, step)
                            service.openAppByQuery(app)
                            recordedSteps.add(RecordedStep(type = "open_app", packageName = app))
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
                                recordedSteps.add(
                                    RecordedStep(
                                        type = "tap",
                                        label = targetLabel.takeIf { it.isNotBlank() },
                                        relX = tx / service.screenWidth(),
                                        relY = ty / service.screenHeight()
                                    )
                                )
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
                            recordedSteps.add(RecordedStep(type = "type_text", text = txt, submit = action.submit))
                            waitForUiSettle(maxWaitMs = 1100)
                        }
                        "scroll" -> {
                            val dir = action.direction ?: "down"
                            service.updateOverlayStatus("Scrolling $dir", OrbVisualState.ACTING, activeMode, step)
                            service.performScroll(dir)
                            recordedSteps.add(RecordedStep(type = "scroll", direction = dir))
                            delay(650)
                        }
                        "back", "home", "recents" -> {
                            service.performGlobalNav(action.type)
                            recordedSteps.add(RecordedStep(type = action.type))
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

                    // Action Verification (Screen-Diff Feedback): tell the LLM whether the UI actually changed!
                    val afterScreen = service.captureScreen(settings.privacyShieldEnabled)
                    val afterSig = UiTreeParser.fingerprint(afterScreen)
                    if (action.type == "tap" || action.type == "scroll") {
                        if (afterSig == currentScreenSig) {
                            recoveryHint = "RESULT: NO_CHANGE — previous ${action.type}($desc) did NOT change the screen. Pick a different nodeId, scroll, or use a direct intent."
                            useVisionNext = true
                            updateTimeline("⚠ No change after ${action.type} — retrying with Vision")
                        } else if (history.isNotEmpty()) {
                            history[history.lastIndex] = history.last() + " -> SCREEN_CHANGED"
                        }
                    }
                }
            } finally {
                val avgLat = if (step > 0) totalLatency / step else 0L
                val baselineScreenshotTokens = (step * 2400).coerceAtLeast(2400)
                val savingsPct = ((1.0 - (totalEstTokens.toDouble() / baselineScreenshotTokens)) * 100)
                    .toInt()
                    .coerceIn(10, 96)

                if (finalStatus == "Done" && activeMode == AgentMode.ACT && recordedSteps.size >= 2) {
                    store.saveMacroSkill(
                        title = cleanGoal.take(28),
                        command = cleanGoal,
                        mode = activeMode,
                        steps = recordedSteps
                    )
                }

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

    /**
     * Zero-Token Macro Replay: executes cached steps directly without calling ANY LLM API!
     */
    fun replayMacro(recipe: SkillRecipe) {
        if (recipe.recordedSteps.isEmpty()) {
            startGoal(recipe.command, recipe.mode)
            return
        }
        val service = AuraAccessibilityService.instance
        if (service == null) {
            _uiState.update { it.copy(statusMessage = "Enable Accessibility Service first.", orbState = OrbVisualState.PAUSED) }
            return
        }

        runJob?.cancel()
        service.showOverlay()
        _uiState.update {
            it.copy(
                isRunning = true,
                mode = recipe.mode,
                currentGoal = recipe.title,
                orbState = OrbVisualState.ACTING,
                statusMessage = "Replaying (0 tokens)…",
                timelineSteps = listOf("Zero-Token Replay: ${recipe.title}")
            )
        }

        runJob = scope.launch {
            val startMs = System.currentTimeMillis()
            try {
                recipe.recordedSteps.forEachIndexed { idx, s ->
                    val stepNum = idx + 1
                    _uiState.update { it.copy(stepIndex = stepNum, statusMessage = "Replay $stepNum/${recipe.recordedSteps.size}") }
                    service.updateOverlayStatus("Replay $stepNum/${recipe.recordedSteps.size}", OrbVisualState.ACTING, recipe.mode, stepNum)

                    when (s.type) {
                        "open_app" -> {
                            val before = service.getCurrentPackageName()
                            service.openAppByQuery(s.packageName.orEmpty())
                            waitForAppChange(service, before, 1800)
                        }
                        "tap" -> {
                            val x = (s.relX ?: 0.5f) * service.screenWidth()
                            val y = (s.relY ?: 0.5f) * service.screenHeight()
                            service.performSmartTap(x, y, null)
                            delay(850)
                        }
                        "type_text" -> {
                            service.performTypeText(s.text.orEmpty(), null, s.submit)
                            delay(950)
                        }
                        "scroll" -> {
                            service.performScroll(s.direction ?: "down")
                            delay(650)
                        }
                        "back", "home", "recents" -> {
                            service.performGlobalNav(s.type)
                            delay(600)
                        }
                    }
                    updateTimeline("✓ Step $stepNum: ${s.type}")
                }
                val avgLat = ((System.currentTimeMillis() - startMs) / recipe.recordedSteps.size.coerceAtLeast(1))
                store.addRun(
                    RunRecord(
                        id = UUID.randomUUID().toString(),
                        goal = "[0-tok] ${recipe.title}",
                        mode = recipe.mode,
                        steps = recipe.recordedSteps.size,
                        avgLatencyMs = avgLat,
                        tokenSavingsPercent = 100,
                        status = "Done",
                        timestampMs = System.currentTimeMillis()
                    )
                )
                voice.speak("Done!", store.settings.value.languageTag)
                service.updateOverlayStatus("Replay ✓", OrbVisualState.IDLE, recipe.mode, 0)
            } finally {
                _uiState.update { it.copy(isRunning = false, orbState = OrbVisualState.IDLE) }
            }
        }
    }

    private suspend fun awaitSafetyApproval(service: AuraAccessibilityService, label: String): Boolean =
        suspendCancellableCoroutine { cont ->
            service.showSafetyGate(
                label = label,
                onApprove = { if (cont.isActive) cont.resume(true) },
                onAbort = { if (cont.isActive) cont.resume(false) }
            )
            cont.invokeOnCancellation { service.dismissSafetyGate() }
        }

    fun stop(reason: String = "Stopped") {
        runJob?.cancel()
        runJob = null
        AuraAccessibilityService.instance?.dismissSafetyGate()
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
