package com.aura.agent.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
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
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.aura.agent.model.AgentMode
import com.aura.agent.model.OrbVisualState
import com.aura.agent.model.UiNodeInfo
import kotlin.math.sin

/**
 * Flagship Obsidian Emerald Dynamic-Island Floating Capsule:
 * - Animated 60fps molten jade & champagne-gold living orb
 * - Subtle glowing emerald-gold border rim
 * - Sleek status text + compact step badge + crisp close icon (no ugly blocky STOP box!)
 * - Full-screen emerald Guide Mode spotlight & Act Mode shockwave tap ripple
 */
class AuraOverlayController(
    private val context: Context,
    private val onOrbTap: () -> Unit,
    private val onStopTap: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var guideCanvasView: GuideOverlayView? = null
    private var capsuleView: FrameLayout? = null
    private var statusTextView: TextView? = null
    private var stepBadgeView: TextView? = null
    private var orbView: LivingJadeOrbView? = null
    private var safetyGateView: View? = null
    private var isAdded = false

    fun show() {
        mainHandler.post {
            if (isAdded) return@post
            try {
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

                val capsule = buildDynamicIslandCapsule()
                val pParams = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(42)
                }
                attachDragBehavior(capsule, pParams)
                windowManager.addView(capsule, pParams)
                capsuleView = capsule
                isAdded = true
            } catch (_: Exception) { }
        }
    }

    fun hide() {
        mainHandler.post {
            if (!isAdded) return@post
            dismissSafetyGate()
            orbView?.stopAnim()
            guideCanvasView?.stopAnim()
            runCatching { guideCanvasView?.let { windowManager.removeView(it) } }
            runCatching { capsuleView?.let { windowManager.removeView(it) } }
            guideCanvasView = null
            capsuleView = null
            isAdded = false
        }
    }

    /**
     * Floating Obsidian Emerald Slide-to-Confirm Safety Gate over any app
     * before sensitive actions (Pay, Place Order, Send Money, Delete Account).
     */
    fun showSafetyGate(targetLabel: String, onApprove: () -> Unit, onAbort: () -> Unit) {
        mainHandler.post {
            dismissSafetyGate()
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                elevation = dp(24).toFloat()
                setPadding(dp(18), dp(16), dp(18), dp(16))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(Color.parseColor("#F5071511"))
                    setStroke(dp(1), Color.parseColor("#CCE8C67D"))
                }
            }

            val badge = TextView(context).apply {
                text = "SAFETY GATE · YOUR APPROVAL"
                setTextColor(Color.parseColor("#E8C67D"))
                textSize = 10f
                typeface = Typeface.MONOSPACE
            }

            val title = TextView(context).apply {
                text = "Confirm \"$targetLabel\""
                setTextColor(Color.parseColor("#ECFDF5"))
                textSize = 15f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setPadding(0, dp(4), 0, dp(10))
            }

            val sliderLabel = TextView(context).apply {
                text = "Slide right to approve →"
                setTextColor(Color.parseColor("#B3ECFDF5"))
                textSize = 11f
                setPadding(0, 0, 0, dp(4))
            }

            val seekBar = SeekBar(context).apply {
                max = 100
                progress = 0
                progressDrawable = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#2A10B981"))
                    setStroke(1, Color.parseColor("#6634D399"))
                }
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser && progress >= 88) {
                            sliderLabel.text = "Approved ✓"
                            dismissSafetyGate()
                            onApprove()
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        if ((sb?.progress ?: 0) < 88) sb?.progress = 0
                    }
                })
            }

            val abortBtn = TextView(context).apply {
                text = "ABORT & TAKE CONTROL"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#FECDD3"))
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#33FB7185"))
                    setStroke(1, Color.parseColor("#88FB7185"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
                setOnClickListener {
                    dismissSafetyGate()
                    onAbort()
                }
            }

            card.addView(badge)
            card.addView(title)
            card.addView(sliderLabel)
            card.addView(seekBar)
            card.addView(abortBtn)

            val params = WindowManager.LayoutParams(
                (context.resources.displayMetrics.widthPixels * 0.9f).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = dp(48)
            }
            runCatching {
                windowManager.addView(card, params)
                safetyGateView = card
            }
        }
    }

    fun dismissSafetyGate() {
        mainHandler.post {
            runCatching { safetyGateView?.let { windowManager.removeView(it) } }
            safetyGateView = null
        }
    }

    fun updateStatus(text: String, state: OrbVisualState, mode: AgentMode, step: Int = 0) {
        mainHandler.post {
            statusTextView?.text = text
            stepBadgeView?.apply {
                visibility = if (step > 0) View.VISIBLE else View.GONE
                this.text = if (step < 10) "0$step" else "$step"
            }
            orbView?.setState(state)
            guideCanvasView?.setEdgeGlowActive(
                state == OrbVisualState.ACTING ||
                    state == OrbVisualState.THINKING ||
                    state == OrbVisualState.LISTENING
            )
        }
    }

    fun showHighlight(rect: Rect, label: String) {
        mainHandler.post { guideCanvasView?.showHighlight(rect, label) }
    }

    fun showTapRipple(x: Float, y: Float) {
        mainHandler.post { guideCanvasView?.triggerRipple(x, y) }
    }

    fun updateXRayNodes(enabled: Boolean, nodes: List<UiNodeInfo>) {
        mainHandler.post { guideCanvasView?.setXRayNodes(enabled, nodes) }
    }

    fun clearHighlight() {
        mainHandler.post { guideCanvasView?.clearHighlight() }
    }

    private fun buildDynamicIslandCapsule(): FrameLayout {
        val outer = FrameLayout(context).apply {
            elevation = dp(18).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(32).toFloat()
                colors = intArrayOf(
                    Color.parseColor("#EC05100D"),
                    Color.parseColor("#F2081B15")
                )
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
                setStroke(dp(1), Color.parseColor("#99E8C67D"))
            }
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }

        val orb = LivingJadeOrbView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            setOnClickListener { onOrbTap() }
        }
        orbView = orb

        val text = TextView(context).apply {
            this.text = "Aura · Ready"
            setTextColor(Color.parseColor("#ECFDF5"))
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            maxWidth = dp(180)
            setPadding(dp(10), 0, dp(8), 0)
            setOnClickListener { onOrbTap() }
        }
        statusTextView = text

        val stepBadge = TextView(context).apply {
            this.text = "01"
            visibility = View.GONE
            setTextColor(Color.parseColor("#E8C67D"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#26E8C67D"))
                setStroke(1, Color.parseColor("#66E8C67D"))
            }
            setPadding(dp(7), dp(3), dp(7), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        }
        stepBadgeView = stepBadge

        val closeBtn = TextView(context).apply {
            this.text = "✕"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#ECFDF5"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#24FFFFFF"))
            }
            setOnClickListener { onStopTap() }
        }

        row.addView(orb)
        row.addView(text)
        row.addView(stepBadge)
        row.addView(closeBtn)
        outer.addView(row)
        return outer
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
                    params.y = initialY + (event.rawY - touchY).toInt()
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private class LivingJadeOrbView(context: Context) : View(context) {
        private var state: OrbVisualState = OrbVisualState.IDLE
        private var phase = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        fun setState(s: OrbVisualState) {
            state = s
            invalidate()
        }

        fun stopAnim() {
            animator.cancel()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val pulse = 0.90f + 0.08f * sin(phase)
            val r = (minOf(width, height) * 0.37f) * pulse
            val paused = state == OrbVisualState.PAUSED

            // Outer soft halo ripple
            if (state != OrbVisualState.IDLE) {
                ringPaint.color = if (paused) Color.parseColor("#88F59E0B") else Color.parseColor("#9934D399")
                val rippleR = r + (width * 0.12f) * ((phase / (Math.PI * 2).toFloat()))
                ringPaint.alpha = (180 * (1f - phase / (Math.PI * 2).toFloat())).toInt()
                canvas.drawCircle(cx, cy, rippleR, ringPaint)
            }

            // Molten jade & champagne gold core
            val colors = if (paused) {
                intArrayOf(Color.parseColor("#FEF3C7"), Color.parseColor("#F59E0B"), Color.parseColor("#78350F"))
            } else {
                intArrayOf(Color.parseColor("#FEF3C7"), Color.parseColor("#6EE7B7"), Color.parseColor("#10B981"), Color.parseColor("#064E3B"))
            }
            paint.shader = RadialGradient(
                cx - r * 0.28f, cy - r * 0.28f, r * 1.25f,
                colors, null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, paint)

            // Champagne gold rim
            ringPaint.color = Color.parseColor("#AAE8C67D")
            ringPaint.alpha = 180
            canvas.drawCircle(cx, cy, r, ringPaint)

            // Specular crystal highlight
            paint.shader = RadialGradient(
                cx - r * 0.32f, cy - r * 0.34f, r * 0.42f,
                intArrayOf(Color.parseColor("#CCFFFFFF"), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx - r * 0.32f, cy - r * 0.34f, r * 0.42f, paint)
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
        private var edgePhase = 0f

        private val edgeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                edgePhase = it.animatedValue as Float
                if (edgeGlowActive) invalidate()
            }
            start()
        }

        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 9f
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
            color = Color.parseColor("#EE071511")
        }
        private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#ECFDF5")
            textSize = 34f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 8f
            color = Color.parseColor("#34D399")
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

        fun setEdgeGlowActive(active: Boolean) { edgeGlowActive = active; invalidate() }
        fun showHighlight(rect: Rect, label: String) { highlightRect = Rect(rect); highlightLabel = label.take(36); invalidate() }
        fun clearHighlight() { highlightRect = null; highlightLabel = ""; invalidate() }
        fun setXRayNodes(enabled: Boolean, nodes: List<UiNodeInfo>) { xrayEnabled = enabled; xrayNodes = nodes; invalidate() }
        fun stopAnim() { edgeAnimator.cancel() }

        fun triggerRipple(x: Float, y: Float) {
            rippleX = x
            rippleY = y
            rippleRadius = 16f
            rippleAlpha = 255
            animateRipple()
        }

        private fun animateRipple() {
            if (rippleAlpha <= 0) return
            rippleRadius += 14f
            rippleAlpha = (rippleAlpha - 18).coerceAtLeast(0)
            invalidate()
            postDelayed({ animateRipple() }, 20)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            if (edgeGlowActive) {
                edgePaint.shader = LinearGradient(
                    0f, height * edgePhase, width.toFloat(), height * (1f - edgePhase),
                    intArrayOf(
                        Color.parseColor("#BB10B981"),
                        Color.parseColor("#AAE8C67D"),
                        Color.parseColor("#BB34D399")
                    ),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(RectF(4f, 4f, width - 4f, height - 4f), 60f, 60f, edgePaint)
            }

            if (xrayEnabled) {
                xrayNodes.forEach { node ->
                    canvas.drawRect(node.bounds, xrayPaint)
                    canvas.drawText("#${node.id}", node.bounds.left + 4f, node.bounds.top + 22f, xrayTextPaint)
                }
            }

            highlightRect?.let { r ->
                val rf = RectF(r.left - 8f, r.top - 8f, r.right + 8f, r.bottom + 8f)
                canvas.drawRoundRect(rf, 24f, 24f, highlightPaint)
                canvas.drawRoundRect(RectF(rf.left - 6f, rf.top - 6f, rf.right + 6f, rf.bottom + 6f), 28f, 28f, goldBracketPaint)
                if (highlightLabel.isNotEmpty()) {
                    val tw = labelTextPaint.measureText(highlightLabel)
                    val left = rf.left.coerceIn(24f, (width - tw - 64f).coerceAtLeast(24f))
                    val top = (rf.top - 74f).coerceAtLeast(110f)
                    val pillRect = RectF(left, top, left + tw + 44f, top + 56f)
                    canvas.drawRoundRect(pillRect, 20f, 20f, labelBgPaint)
                    canvas.drawRoundRect(pillRect, 20f, 20f, goldBracketPaint)
                    canvas.drawText(highlightLabel, left + 22f, top + 39f, labelTextPaint)
                }
            }

            if (rippleAlpha > 0) {
                ripplePaint.alpha = rippleAlpha
                canvas.drawCircle(rippleX, rippleY, rippleRadius, ripplePaint)
                ripplePaint.alpha = (rippleAlpha * 0.55f).toInt()
                canvas.drawCircle(rippleX, rippleY, rippleRadius * 0.55f, ripplePaint)
            }
        }
    }
}
