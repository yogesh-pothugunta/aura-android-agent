package com.aura.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aura.agent.AuraApplication
import com.aura.agent.MainActivity
import com.aura.agent.model.AgentMode
import com.aura.agent.model.OrbVisualState
import com.aura.agent.model.ParsedScreen
import com.aura.agent.model.UiNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class AuraAccessibilityService : AccessibilityService() {

    private var overlayController: AuraOverlayController? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true

        overlayController = AuraOverlayController(
            context = this,
            onOrbTap = {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(intent)
            },
            onStopTap = {
                (application as? AuraApplication)?.agentEngine?.stop("Stopped from floating orb")
            }
        )

        val settings = (application as? AuraApplication)?.store?.settings?.value
        if (settings?.showFloatingOrb == true) {
            overlayController?.show()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Agent loop polls snapshots on demand for predictable token usage & speed.
    }

    override fun onInterrupt() {
        overlayController?.updateStatus("Aura · Paused", OrbVisualState.PAUSED, AgentMode.GUIDE)
    }

    override fun onDestroy() {
        overlayController?.hide()
        instance = null
        _isConnected.value = false
        super.onDestroy()
    }

    fun captureScreen(privacyShield: Boolean): ParsedScreen {
        val screen = UiTreeParser.parse(rootInActiveWindow, privacyShield)
        val settings = (application as? AuraApplication)?.store?.settings?.value
        if (settings?.xrayOverlayEnabled == true) {
            overlayController?.updateXRayNodes(true, screen.nodes)
        } else {
            overlayController?.updateXRayNodes(false, emptyList())
        }
        return screen
    }

    fun showOverlay() { overlayController?.show() }
    fun hideOverlay() { overlayController?.hide() }

    fun updateOverlayStatus(text: String, state: OrbVisualState, mode: AgentMode) {
        overlayController?.updateStatus(text, state, mode)
    }

    fun showGuideHighlight(node: UiNodeInfo, label: String) {
        overlayController?.showHighlight(node.bounds, label)
    }

    fun clearHighlight() {
        overlayController?.clearHighlight()
    }

    fun performTap(x: Float, y: Float): Boolean {
        overlayController?.showTapRipple(x, y)
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performScroll(direction: String): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val startY: Float
        val endY: Float
        when (direction.lowercase()) {
            "up" -> { startY = dm.heightPixels * 0.30f; endY = dm.heightPixels * 0.78f }
            else -> { startY = dm.heightPixels * 0.78f; endY = dm.heightPixels * 0.28f }
        }
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performTypeText(text: String, targetBounds: Rect? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root, targetBounds) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?, targetBounds: Rect?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) {
            if (targetBounds == null) return node
            val r = Rect()
            node.getBoundsInScreen(r)
            if (Rect.intersects(r, targetBounds)) return node
        }
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i), targetBounds)
            if (found != null) return found
        }
        return null
    }

    fun performGlobalNav(type: String): Boolean {
        return when (type) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            else -> false
        }
    }

    fun openAppByQuery(packageOrName: String): Boolean {
        val pm = packageManager
        val direct = pm.getLaunchIntentForPackage(packageOrName)
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(direct)
            return true
        }
        val q = packageOrName.lowercase().trim()
        val apps = pm.getInstalledApplications(0)
        val match = apps.firstOrNull {
            val label = pm.getApplicationLabel(it).toString().lowercase()
            label == q || label.contains(q) || it.packageName.lowercase().contains(q)
        } ?: return false

        val intent = pm.getLaunchIntentForPackage(match.packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    companion object {
        @Volatile
        var instance: AuraAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected
    }
}
