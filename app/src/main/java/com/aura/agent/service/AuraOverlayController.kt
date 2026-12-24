package com.aura.agent.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.aura.agent.model.AgentMode
import com.aura.agent.model.OrbVisualState
import com.aura.agent.model.UiNodeInfo

/**
 * Draws Aura's Obsidian Emerald floating puck, Guide Mode spotlight cutout,
 * Act Mode tap ripple, and X-Ray UI-tree bounding boxes directly via TYPE_ACCESSIBILITY_OVERLAY
 * (no separate SYSTEM_ALERT_WINDOW permission needed!).
 */
class AuraOverlayController(
    private val context: Context,
    private val onOrbTap: () -> Unit,
    private val onStopTap: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var guideCanvasView: GuideOverlayView? = null
    private var floatingPillView: LinearLayout? = null
    private var statusTextView: TextView? = null
    private var orbView: MiniOrbDotView? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var isAdded = false

    fun show() {
        mainHandler.post {
            if (isAdded) return@post
            try {
                // Full-screen non-touchable canvas for Guide Mode highlights, ripple, & X-Ray boxes
                val canvasView = GuideOverlayView(context)
                val canvasParams = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                )
                windowManager.addView(canvasView, canvasParams)
                guideCanvasView = canvasView

                // Draggable Obsidian Emerald Floating Pill
                val pill = buildFloatingPill()
                val pParams = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(44)
                }
                attachDragBehavior(pill, pParams)
                windowManager.addView(pill, pParams)
                floatingPillView = pill
                pillParams = pParams
                isAdded = true
            } catch (_: Exception) {
                // Guard against window token edge cases
            }
        }
    }

    fun hide() {
        mainHandler.post {
            if (!isAdded) return@post
            runCatching { guideCanvasView?.let { windowManager.removeView(it) } }
            runCatching { floatingPillView?.let { windowManager.removeView(it) } }
            guideCanvasView = null
            floatingPillView = null
            isAdded = false
        }
    }

    fun updateStatus(text: String, state: OrbVisualState, mode: AgentMode) {
        mainHandler.post {
            statusTextView?.text = text
            orbView?.setState(state)
            guideCanvasView?.setEdgeGlowActive(state == OrbVisualState.ACTING || state == OrbVisualState.THINKING || state == OrbVisualState.LISTENING)
        }
    }

    fun showHighlight(rect: Rect, label: String) {
        mainHandler.post {
            guideCanvasView?.showHighlight(rect, label)
        }
    }

    fun showTapRipple(x: Float, y: Float) {
        mainHandler.post {
            guideCanvasView?.triggerRipple(x, y)
        }
    }

    fun updateXRayNodes(enabled: Boolean, nodes: List<UiNodeInfo>) {
        mainHandler.post {
            guideCanvasView?.setXRayNodes(enabled, nodes)
        }
    }

    fun clearHighlight() {
        mainHandler.post {
            guideCanvasView?.clearHighlight()
        }
    }

    private fun buildFloatingPill(): LinearLayout {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(28).toFloat()
            setColor(Color.parseColor("#E0071511"))
            setStroke(dp(1), Color.parseColor("#88E8C67D"))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(10), dp(8), dp(12), dp(8))
            elevation = dp(12).toFloat()
        }

        val orb = MiniOrbDotView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            setOnClickListener { onOrbTap() }
        }
        orbView = orb

        val text = TextView(context).apply {
            this.text = "Aura · Ready"
            setTextColor(Color.parseColor("#ECFDF5"))
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            maxWidth = dp(190)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { onOrbTap() }
        }
        statusTextView = text

        val stopBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(Color.parseColor("#33FB7185"))
            setStroke(dp(1), Color.parseColor("#88FB7185"))
        }
        val stopBtn = TextView(context).apply {
            this.text = "STOP"
            setTextColor(Color.parseColor("#FECDD3"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = stopBg
            setOnClickListener { onStopTap() }
        }

        container.addView(orb)
        container.addView(text)
        container.addView(stopBtn)
        return container
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragBehavior(view: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY - (event.rawY - touchY).toInt()
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private class MiniOrbDotView(context: Context) : View(context) {
        private var state: OrbVisualState = OrbVisualState.IDLE
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.parseColor("#99E8C67D")
        }

        fun setState(s: OrbVisualState) {
            state = s
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 2f
            val colors = if (state == OrbVisualState.PAUSED) {
                intArrayOf(Color.parseColor("#FEF3C7"), Color.parseColor("#F59E0B"), Color.parseColor("#78350F"))
            } else {
                intArrayOf(Color.parseColor("#FEF3C7"), Color.parseColor("#34D399"), Color.parseColor("#065F46"))
            }
            paint.shader = RadialGradient(cx - r * 0.25f, cy - r * 0.25f, r * 1.2f, colors, null, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r, paint)
            canvas.drawCircle(cx, cy, r, rimPaint)
        }
    }

    private class GuideOverlayView(context: Context) : View(context) {
        private var highlightRect: Rect? = null
        private var highlightLabel: String = ""
        private var rippleX = -1f
        private var rippleY = -1f
        private var rippleRadius = 0f
        private var rippleAlpha = 0
        private var edgeGlowActive = false
        private var xrayEnabled = false
        private var xrayNodes: List<UiNodeInfo> = emptyList()

        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10f
            color = Color.parseColor("#9910B981")
        }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.parseColor("#FF34D399")
        }
        private val goldBracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            color = Color.parseColor("#FFE8C67D")
        }
        private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EB071511")
        }
        private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#ECFDF5")
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 8f
            color = Color.parseColor("#10B981")
        }
        private val xrayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.parseColor("#AA34D399")
            pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        }
        private val xrayTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E8C67D")
            textSize = 24f
            typeface = Typeface.MONOSPACE
        }

        fun setEdgeGlowActive(active: Boolean) {
            edgeGlowActive = active
            invalidate()
        }

        fun showHighlight(rect: Rect, label: String) {
            highlightRect = Rect(rect)
            highlightLabel = label.take(36)
            invalidate()
        }

        fun clearHighlight() {
            highlightRect = null
            highlightLabel = ""
            invalidate()
        }

        fun setXRayNodes(enabled: Boolean, nodes: List<UiNodeInfo>) {
            xrayEnabled = enabled
            xrayNodes = nodes
            invalidate()
        }

        fun triggerRipple(x: Float, y: Float) {
            rippleX = x
            rippleY = y
            rippleRadius = 18f
            rippleAlpha = 255
            animateRipple()
        }

        private fun animateRipple() {
            if (rippleAlpha <= 0) return
            rippleRadius += 12f
            rippleAlpha = (rippleAlpha - 18).coerceAtLeast(0)
            invalidate()
            postDelayed({ animateRipple() }, 24)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            // Active Obsidian Emerald border aura
            if (edgeGlowActive) {
                canvas.drawRoundRect(
                    RectF(5f, 5f, width - 5f, height - 5f),
                    56f, 56f, edgePaint
                )
            }

            // X-Ray UI-Tree debug overlay
            if (xrayEnabled) {
                xrayNodes.forEach { node ->
                    canvas.drawRect(node.bounds, xrayPaint)
                    canvas.drawText("#${node.id}", node.bounds.left + 4f, node.bounds.top + 22f, xrayTextPaint)
                }
            }

            // Guide Mode spotlight frame + label
            highlightRect?.let { r ->
                val rf = RectF(r.left - 8f, r.top - 8f, r.right + 8f, r.bottom + 8f)
                canvas.drawRoundRect(rf, 24f, 24f, highlightPaint)
                canvas.drawRoundRect(
                    RectF(rf.left - 6f, rf.top - 6f, rf.right + 6f, rf.bottom + 6f),
                    28f, 28f, goldBracketPaint
                )
                if (highlightLabel.isNotEmpty()) {
                    val tw = labelTextPaint.measureText(highlightLabel)
                    val left = rf.left.coerceIn(24f, (width - tw - 64f).coerceAtLeast(24f))
                    val top = (rf.top - 74f).coerceAtLeast(100f)
                    val pillRect = RectF(left, top, left + tw + 44f, top + 56f)
                    canvas.drawRoundRect(pillRect, 20f, 20f, labelBgPaint)
                    canvas.drawRoundRect(pillRect, 20f, 20f, goldBracketPaint)
                    canvas.drawText(highlightLabel, left + 22f, top + 39f, labelTextPaint)
                }
            }

            // Act Mode tap ripple
            if (rippleAlpha > 0) {
                ripplePaint.alpha = rippleAlpha
                canvas.drawCircle(rippleX, rippleY, rippleRadius, ripplePaint)
            }
        }
    }
}
