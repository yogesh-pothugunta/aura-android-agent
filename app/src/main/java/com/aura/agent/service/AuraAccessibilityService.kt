package com.aura.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.SearchManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.KeyEvent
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
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

class AuraAccessibilityService : AccessibilityService() {

    private var overlayController: AuraOverlayController? = null
    private var lastVolDownTimeMs = 0L

    private val knownPackages = mapOf(
        "youtube" to "com.google.android.youtube",
        "swiggy" to "in.swiggy.android",
        "zomato" to "com.application.zomato",
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "amazon" to "in.amazon.mShop.android.shopping",
        "flipkart" to "com.flipkart.android",
        "chrome" to "com.android.chrome",
        "maps" to "com.google.android.apps.maps",
        "spotify" to "com.spotify.music",
        "gmail" to "com.google.android.gm",
        "telegram" to "org.telegram.messenger"
    )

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
                (application as? AuraApplication)?.agentEngine?.stop("Stopped from Dynamic Pill")
            }
        )

        val settings = (application as? AuraApplication)?.store?.settings?.value
        if (settings?.showFloatingOrb == true) {
            overlayController?.show()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Polled on demand for speed and minimal battery usage.
    }

    override fun onInterrupt() {
        overlayController?.updateStatus("Paused", OrbVisualState.PAUSED, AgentMode.GUIDE)
    }

    /**
     * Hardware Emergency Kill-Switch: double-press Volume Down within 600ms
     * while Aura is running to immediately halt automation & return control.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            val engine = (application as? AuraApplication)?.agentEngine
            if (engine?.uiState?.value?.isRunning == true) {
                val now = System.currentTimeMillis()
                if (now - lastVolDownTimeMs < 600L) {
                    lastVolDownTimeMs = 0L
                    engine.stop("Emergency stop (Volume Down ×2)")
                    overlayController?.dismissSafetyGate()
                    runCatching {
                        val vib = getSystemService(VIBRATOR_SERVICE) as? Vibrator
                        vib?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                    return true
                }
                lastVolDownTimeMs = now
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onDestroy() {
        overlayController?.hide()
        instance = null
        _isConnected.value = false
        super.onDestroy()
    }

    /**
     * Picks the best non-Aura active window root so our own floating pill never hides
     * the real target app (YouTube, Swiggy, Settings, etc.).
     */
    private fun getActiveAppRoot(): AccessibilityNodeInfo? {
        val current = rootInActiveWindow
        if (current != null && current.packageName?.toString() != "com.aura.agent") {
            return current
        }
        return windows
            ?.firstOrNull { w ->
                val p = w.root?.packageName?.toString()
                p != null && p != "com.aura.agent" && p != "com.android.systemui"
            }
            ?.root ?: current
    }

    fun getCurrentPackageName(): String = getActiveAppRoot()?.packageName?.toString().orEmpty()

    fun captureScreen(privacyShield: Boolean): ParsedScreen {
        val screen = UiTreeParser.parse(getActiveAppRoot(), privacyShield)
        val settings = (application as? AuraApplication)?.store?.settings?.value
        if (settings?.xrayOverlayEnabled == true) {
            overlayController?.updateXRayNodes(true, screen.nodes)
        } else {
            overlayController?.updateXRayNodes(false, emptyList())
        }
        return screen
    }

    /**
     * Set-of-Mark (SoM) Vision Grounding (Android 11+):
     * Takes a lightweight screenshot AND draws crisp numbered badges [i] over clickable UI nodes
     * on the COPY sent to Gemini Vision — zero clutter on the user's screen, massively higher accuracy!
     */
    suspend fun captureSetOfMarkScreenshotBase64(nodes: List<UiNodeInfo>): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            val base64 = runCatching {
                                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                result.hardwareBuffer.close()
                                val soft = hw?.copy(Bitmap.Config.ARGB_8888, false)
                                hw?.recycle()
                                if (soft == null) return@runCatching null

                                val origW = soft.width.coerceAtLeast(1)
                                val origH = soft.height.coerceAtLeast(1)
                                val targetW = 640
                                val targetH = ((origH.toFloat() / origW) * targetW).toInt().coerceAtLeast(120)
                                val scaled = Bitmap.createScaledBitmap(soft, targetW, targetH, true)
                                soft.recycle()

                                val sx = targetW.toFloat() / origW
                                val sy = targetH.toFloat() / origH

                                // Draw Set-of-Mark numbered boxes on the screenshot copy sent to Vision LLM
                                val canvas = Canvas(scaled)
                                val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    style = Paint.Style.STROKE
                                    strokeWidth = 2f
                                    color = Color.parseColor("#FF10B981")
                                }
                                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = Color.parseColor("#DD040B09")
                                }
                                val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = Color.parseColor("#FFE8C67D")
                                    textSize = 14f
                                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                                }

                                nodes.filter { it.isClickable || it.isEditable }.take(55).forEach { n ->
                                    val l = n.bounds.left * sx
                                    val t = n.bounds.top * sy
                                    val r = n.bounds.right * sx
                                    val b = n.bounds.bottom * sy
                                    canvas.drawRect(l, t, r, b, boxPaint)
                                    val tag = "${n.id}"
                                    val tw = txtPaint.measureText(tag)
                                    val tl = l.coerceIn(0f, (targetW - tw - 8f).coerceAtLeast(0f))
                                    val tt = t.coerceIn(0f, (targetH - 18f).coerceAtLeast(0f))
                                    canvas.drawRect(tl, tt, tl + tw + 6f, tt + 16f, bgPaint)
                                    canvas.drawText(tag, tl + 3f, tt + 12f, txtPaint)
                                }

                                val out = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 66, out)
                                scaled.recycle()
                                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                            }.getOrNull()
                            if (cont.isActive) cont.resume(base64)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    fun showOverlay() { overlayController?.show() }
    fun hideOverlay() { overlayController?.hide() }

    fun updateOverlayStatus(text: String, state: OrbVisualState, mode: AgentMode, step: Int = 0) {
        overlayController?.updateStatus(text, state, mode, step)
    }

    fun showGuideHighlight(node: UiNodeInfo, label: String) {
        overlayController?.showHighlight(node.bounds, label)
    }

    fun clearHighlight() {
        overlayController?.clearHighlight()
    }

    fun showSafetyGate(label: String, onApprove: () -> Unit, onAbort: () -> Unit) {
        overlayController?.showSafetyGate(label, onApprove, onAbort)
    }

    fun dismissSafetyGate() {
        overlayController?.dismissSafetyGate()
    }

    fun screenWidth(): Int = resources.displayMetrics.widthPixels.coerceAtLeast(1)
    fun screenHeight(): Int = resources.displayMetrics.heightPixels.coerceAtLeast(1)

    /**
     * Hybrid Tap: tries Accessibility ACTION_CLICK on matching node (or clickable parent) first,
     * and ALWAYS pairs with a fast coordinate gesture fallback for custom views like YouTube/Swiggy.
     */
    fun performSmartTap(x: Float, y: Float, targetBounds: Rect? = null): Boolean {
        overlayController?.showTapRipple(x, y)

        if (targetBounds != null) {
            val root = getActiveAppRoot()
            val node = findNodeByBounds(root, targetBounds)
            if (node != null) {
                var cur: AccessibilityNodeInfo? = node
                var depth = 0
                while (cur != null && depth < 4) {
                    if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                    cur = cur.parent
                    depth++
                }
            }
        }

        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 75))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findNodeByBounds(node: AccessibilityNodeInfo?, target: Rect): AccessibilityNodeInfo? {
        if (node == null) return null
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r == target) return node
        for (i in 0 until node.childCount) {
            val found = findNodeByBounds(node.getChild(i), target)
            if (found != null) return found
        }
        return null
    }

    fun performScroll(direction: String): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val startY: Float
        val endY: Float
        when (direction.lowercase()) {
            "up" -> { startY = dm.heightPixels * 0.30f; endY = dm.heightPixels * 0.78f }
            else -> { startY = dm.heightPixels * 0.76f; endY = dm.heightPixels * 0.26f }
        }
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun performTypeText(text: String, targetBounds: Rect? = null, submitSearch: Boolean = true): Boolean {
        val root = getActiveAppRoot() ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root, targetBounds) ?: return false

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (submitSearch && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return typed
    }

    /**
     * Direct OS Intents — bypasses fragile UI guessing for YouTube search, Maps, Settings, URLs, and Dialer!
     */
    fun launchYouTubeSearch(query: String): Boolean = runCatching {
        val q = query.trim()
        val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra(SearchManager.QUERY, q)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (searchIntent.resolveActivity(packageManager) != null) {
            startActivity(searchIntent)
            true
        } else {
            val viewIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(viewIntent)
            true
        }
    }.getOrDefault(false)

    fun launchSettingsSection(section: String): Boolean = runCatching {
        val action = when (section.lowercase().trim()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "dark", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "hotspot" -> "android.settings.TETHER_SETTINGS"
            else -> Settings.ACTION_SETTINGS
        }
        startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun launchMapsSearch(query: String): Boolean = runCatching {
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(query.trim())}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
        true
    }.getOrDefault(false)

    fun launchUrl(url: String): Boolean = runCatching {
        val fixed = if (url.startsWith("http")) url else "https://$url"
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fixed)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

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

    fun performGlobalNav(type: String): Boolean = when (type) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        else -> false
    }

    fun openAppByQuery(packageOrName: String): Boolean {
        val q = packageOrName.lowercase().trim()
        if (q == "settings") {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
        if (q.contains("camera")) {
            startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }

        val mapped = knownPackages[q] ?: knownPackages.entries.firstOrNull { q.contains(it.key) }?.value
        val pm = packageManager
        if (mapped != null) {
            val intent = pm.getLaunchIntentForPackage(mapped)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                return true
            }
        }

        val direct = pm.getLaunchIntentForPackage(packageOrName)
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(direct)
            return true
        }

        val match = pm.getInstalledApplications(0).firstOrNull {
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
