package com.appextender.app.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import com.appextender.app.model.HudPill
import com.appextender.app.model.OverlayTag
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight single-canvas overlay rendered via TYPE_ACCESSIBILITY_OVERLAY.
 *
 * Features Apple Dynamic Island-inspired spring physics wrapped directly around the
 * hardware camera punch-hole:
 * - Liquid spring bloom out of the physical camera circle on appear (with subtle overshoot)
 * - Elastic collapse back into the camera circle on dismiss
 * - Smooth spring morphing between compact split-wing and expanded alert states
 * - Tactile micro-bounce pop when swipes or recommendations update
 * - Smooth RGB color cross-fading for status dot, rim glow, and progress bar
 * - Rounded-capsule clipping so text emerges cleanly from behind the camera lens
 */
class OverlayCanvasView(context: Context) : View(context) {

    /** Critically/under-damped second-order spring oscillator for liquid motion. */
    private class SpringState(
        var value: Float = 0f,
        var velocity: Float = 0f,
        var target: Float = 0f,
        private val stiffness: Float = 260f,
        private val dampingRatio: Float = 0.72f
    ) {
        private val damping: Float = 2f * dampingRatio * sqrt(stiffness)

        fun snap(v: Float) {
            value = v
            target = v
            velocity = 0f
        }

        fun impulse(kick: Float) {
            velocity += kick
        }

        fun step(dt: Float): Boolean {
            val disp = value - target
            val accel = -stiffness * disp - damping * velocity
            velocity += accel * dt
            value += velocity * dt
            if (abs(value - target) < 0.08f && abs(velocity) < 0.4f) {
                value = target
                velocity = 0f
                return false
            }
            return true
        }
    }

    private var tags: List<OverlayTag> = emptyList()
    private var hudPills: List<HudPill> = emptyList()
    private val locationOnScreen = IntArray(2)
    private val density = resources.displayMetrics.density

    // Dynamic Island live animation state
    private var activeIslandPill: HudPill? = null
    private var targetIslandPill: HudPill? = null
    private var islandInitialized: Boolean = false
    private var isCollapsing: Boolean = false
    private var lastFrameUptimeMs: Long = 0L
    private var pulseStartMs: Long = 0L
    private var lastBounceMs: Long = 0L
    private var pendingCollapseRunnable: Runnable? = null

    private val halfWidthSpring = SpringState(stiffness = 280f, dampingRatio = 0.72f)
    private val heightSpring = SpringState(stiffness = 250f, dampingRatio = 0.74f)
    private val cornerSpring = SpringState(stiffness = 260f, dampingRatio = 0.78f)
    private val contentAlphaSpring = SpringState(stiffness = 220f, dampingRatio = 0.92f)
    private val subAlphaSpring = SpringState(stiffness = 200f, dampingRatio = 0.92f)
    private val progressSpring = SpringState(stiffness = 140f, dampingRatio = 0.90f)
    private val bounceSpring = SpringState(stiffness = 380f, dampingRatio = 0.56f)

    // Smooth RGB accent color channels
    private val accentRSpring = SpringState(stiffness = 180f, dampingRatio = 0.92f)
    private val accentGSpring = SpringState(stiffness = 180f, dampingRatio = 0.92f)
    private val accentBSpring = SpringState(stiffness = 180f, dampingRatio = 0.92f)
    private var accentColorInitialized = false

    // Smooth RGB auto-blended mask color channels (tracks translucent frosted bars like YouTube's)
    private val maskRSpring = SpringState(value = 44f, target = 44f, stiffness = 160f, dampingRatio = 0.95f)
    private val maskGSpring = SpringState(value = 44f, target = 44f, stiffness = 160f, dampingRatio = 0.95f)
    private val maskBSpring = SpringState(value = 44f, target = 44f, stiffness = 160f, dampingRatio = 0.95f)
    private var maskColorInitialized = false

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
    }

    private val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        setShadowLayer(dp(4f), 0f, dp(2f), Color.argb(110, 0, 0, 0))
    }

    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = sp(11.5f)
    }

    private val sublabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textSize = sp(10f)
    }

    // Dynamic Island / HUD paints
    private val islandBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        setShadowLayer(dp(11f), 0f, dp(4f), Color.argb(165, 0, 0, 0))
    }

    private val islandRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.15f)
    }

    private val islandInnerSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.75f)
        color = Color.argb(28, 255, 255, 255)
    }

    private val hudDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val hudDotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val wingTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textSize = sp(11.5f)
    }

    private val hudLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = sp(12f)
    }

    private val hudSublabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textSize = sp(10.5f)
    }

    private val hudTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(46, 255, 255, 255)
    }

    private val hudProgressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val ringTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
        color = Color.argb(48, 255, 255, 255)
    }

    private val ringArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
    }

    private val ringGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(5.5f)
        strokeCap = Paint.Cap.ROUND
    }

    private val bannedShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(4.6f)
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(145, 0, 0, 0)
    }

    private val bannedRedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.8f)
        strokeCap = Paint.Cap.ROUND
    }

    private val cardRect = RectF()
    private val accentBarRect = RectF()
    private val pillRect = RectF()
    private val hudRect = RectF()
    private val islandClipPath = Path()
    private val progressTrackRect = RectF()
    private val progressFillRect = RectF()
    private val ringRect = RectF()
    private val cutoutRectCache = RectF()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun updateOverlay(newTags: List<OverlayTag>, newHudPills: List<HudPill>) {
        val prevIsland = targetIslandPill
        val islandCandidates = newHudPills.filter {
            val p = it.position.lowercase()
            p == "island" || p == "top_center"
        }
        // Event/alert islands (e.g. YouTube Jump Ahead, Checkout Card) temporarily take priority
        // over background passive timers like Doomscroll Speedometer, then morph smoothly back!
        val nextIsland = islandCandidates.firstOrNull { it.extensionId != "doomscroll-speedometer" }
            ?: islandCandidates.firstOrNull()

        if (tags == newTags && hudPills == newHudPills && prevIsland == nextIsland && !isCollapsing) {
            return
        }

        tags = newTags
        hudPills = newHudPills

        if (nextIsland != null) {
            // Cancel any pending brief-flicker collapse
            pendingCollapseRunnable?.let { removeCallbacks(it) }
            pendingCollapseRunnable = null

            val wasCompletelyHidden = (activeIslandPill == null)
            val significantChange = prevIsland != null && !isCollapsing && (
                prevIsland.extensionId != nextIsland.extensionId ||
                    prevIsland.leftText != nextIsland.leftText && prevIsland.extensionId != "doomscroll-speedometer" ||
                    prevIsland.rightText != nextIsland.rightText ||
                    prevIsland.accentColorHex != nextIsland.accentColorHex ||
                    prevIsland.sublabel.isBlank() != nextIsland.sublabel.isBlank()
                )

            val wasCollapsing = isCollapsing
            isCollapsing = false
            targetIslandPill = nextIsland
            activeIslandPill = nextIsland

            val now = SystemClock.uptimeMillis()
            if (wasCompletelyHidden) {
                // Bloom fresh out of the physical camera punch-hole circle
                islandInitialized = false
                pulseStartMs = now
                lastBounceMs = now
            } else if (!wasCollapsing && significantChange && (now - lastBounceMs) >= 650L) {
                // Tactile Apple-style elastic micro-bounce on meaningful updates only
                bounceSpring.impulse(dp(45f))
                pulseStartMs = now
                lastBounceMs = now
            }
        } else if (activeIslandPill != null && !isCollapsing && pendingCollapseRunnable == null) {
            // Grace delay (420ms) before collapsing on empty frames so transient WebView/scroll
            // redraws (e.g. Amazon checkout) never trigger a collapse + re-bloom loop.
            val runnable = Runnable {
                pendingCollapseRunnable = null
                if (targetIslandPill == null && activeIslandPill != null && !isCollapsing) {
                    isCollapsing = true
                    lastFrameUptimeMs = SystemClock.uptimeMillis()
                    postInvalidateOnAnimation()
                }
            }
            targetIslandPill = null
            pendingCollapseRunnable = runnable
            postDelayed(runnable, 420L)
            return
        }

        lastFrameUptimeMs = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    fun updateSampledMaskColor(colorInt: Int) {
        val r = Color.red(colorInt).toFloat()
        val g = Color.green(colorInt).toFloat()
        val b = Color.blue(colorInt).toFloat()
        if (!maskColorInitialized) {
            maskColorInitialized = true
            maskRSpring.snap(r)
            maskGSpring.snap(g)
            maskBSpring.snap(b)
        } else {
            maskRSpring.target = r
            maskGSpring.target = g
            maskBSpring.target = b
        }
        lastFrameUptimeMs = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    fun clearAll() {
        tags = emptyList()
        hudPills = emptyList()
        pendingCollapseRunnable?.let { removeCallbacks(it) }
        pendingCollapseRunnable = null
        if (activeIslandPill != null && !isCollapsing) {
            targetIslandPill = null
            isCollapsing = true
            lastFrameUptimeMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        } else if (activeIslandPill == null) {
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pendingCollapseRunnable?.let { removeCallbacks(it) }
        pendingCollapseRunnable = null
        activeIslandPill = null
        targetIslandPill = null
        isCollapsing = false
        islandInitialized = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val hasFloating = hudPills.any {
            val p = it.position.lowercase()
            p != "island" && p != "top_center"
        }
        if (tags.isEmpty() && activeIslandPill == null && !hasFloating) return

        getLocationOnScreen(locationOnScreen)
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return

        var keepAnimating = false
        if (tags.isNotEmpty()) {
            keepAnimating = drawOverlayTags(canvas, viewW, viewH) || keepAnimating
        }

        activeIslandPill?.let { pill ->
            keepAnimating = drawAnimatedDynamicIsland(canvas, viewW, pill) || keepAnimating
        }

        if (hasFloating) {
            val floatingPills = hudPills.filter {
                val p = it.position.lowercase()
                p != "island" && p != "top_center"
            }
            drawFloatingPills(canvas, viewW, viewH, floatingPills)
        }

        if (keepAnimating) {
            postInvalidateOnAnimation()
        }
    }

    /**
     * Renders the Apple-style Dynamic Island anchored directly around the Pixel camera punch-hole
     * using real spring physics for bloom, morph, bounce, color cross-fade, and collapse.
     * Returns true if another animation frame should be scheduled.
     */
    private fun drawAnimatedDynamicIsland(canvas: Canvas, viewW: Float, pill: HudPill): Boolean {
        val nowMs = SystemClock.uptimeMillis()
        val dt = if (lastFrameUptimeMs > 0L) {
            ((nowMs - lastFrameUptimeMs) / 1000f).coerceIn(0.001f, 0.033f)
        } else {
            0.016f
        }
        lastFrameUptimeMs = nowMs

        val hole = detectCameraHoleRect(viewW)
        val holeCx = hole.centerX()
        val holeCy = hole.centerY() + dp(pill.verticalOffsetDp)
        val holeDiam = maxOf(hole.width(), hole.height()).coerceIn(dp(20f), dp(34f))
        val collapsedHalfW = holeDiam / 2f + dp(2f)
        val collapsedH = holeDiam + dp(4f)

        val hasSplitWings = pill.leftText.isNotBlank() || pill.rightText.isNotBlank()
        val leftStr = (if (hasSplitWings) pill.leftText else pill.label).take(22)
        val rightStr = pill.rightText.take(20)
        val subStr = pill.sublabel.take(48)
        val hasSub = subStr.isNotBlank()
        val hasProgress = pill.progress >= 0f
        val isRingProgress = hasProgress && pill.progressStyle.equals("ring", ignoreCase = true)
        val isBarProgress = hasProgress && !isRingProgress

        val bgColor = parseColorSafe(pill.badgeColorHex, Color.BLACK)
        val textColor = parseColorSafe(pill.textColorHex, Color.WHITE)
        val targetAccent = parseColorSafe(pill.accentColorHex, Color.parseColor("#10B981"))

        val dotR = dp(3.6f)
        val dotGap = dp(6f)
        val outerPad = dp(13f)
        val showLeftDot = !isRingProgress
        val ringExtraRadius = if (isRingProgress) dp(3.5f) else 0f
        val holeClearance = dp(8f) + ringExtraRadius

        val leftContentW = (if (showLeftDot) dotR * 2f + dotGap else 0f) + wingTextPaint.measureText(leftStr)
        val rightContentW = if (rightStr.isNotBlank()) wingTextPaint.measureText(rightStr) else dp(8f)

        val maxWingSpan = ((viewW * 0.42f) - holeDiam / 2f).coerceAtLeast(dp(58f))
        val compactWingSpan = maxOf(leftContentW, rightContentW) + outerPad + holeClearance
        val subNeededHalfW = if (hasSub) (hudSublabelPaint.measureText(subStr) / 2f + outerPad * 1.35f) else 0f

        val expandedTargetHalfW = maxOf(
            holeDiam / 2f + compactWingSpan.coerceAtMost(maxWingSpan),
            subNeededHalfW.coerceAtMost(viewW * 0.45f)
        )
        val compactHeight = maxOf(holeDiam + (if (isRingProgress) dp(11f) else dp(8f)), dp(32f))
        val subLineH = if (hasSub) hudSublabelPaint.fontMetrics.let { it.descent - it.ascent } + dp(8f) else 0f
        val progressExtraH = if (isBarProgress) dp(7f) else 0f
        val expandedTargetH = compactHeight + subLineH + progressExtraH
        val expandedCornerR = if (hasSub) dp(22f) else expandedTargetH / 2f

        // Seed springs from the physical camera punch-hole circle on first appear
        if (!islandInitialized) {
            islandInitialized = true
            halfWidthSpring.snap(collapsedHalfW)
            heightSpring.snap(collapsedH)
            cornerSpring.snap(collapsedH / 2f)
            contentAlphaSpring.snap(0f)
            subAlphaSpring.snap(0f)
            progressSpring.snap(if (hasProgress) pill.progress.coerceIn(0f, 1f) else 0f)
            bounceSpring.snap(0f)
        }

        if (!accentColorInitialized) {
            accentColorInitialized = true
            accentRSpring.snap(Color.red(targetAccent).toFloat())
            accentGSpring.snap(Color.green(targetAccent).toFloat())
            accentBSpring.snap(Color.blue(targetAccent).toFloat())
        }

        // Set spring targets based on active vs collapsing state
        if (isCollapsing) {
            halfWidthSpring.target = collapsedHalfW
            heightSpring.target = collapsedH
            cornerSpring.target = collapsedH / 2f
            contentAlphaSpring.target = 0f
            subAlphaSpring.target = 0f
            bounceSpring.target = 0f
        } else {
            halfWidthSpring.target = expandedTargetHalfW
            heightSpring.target = expandedTargetH
            cornerSpring.target = expandedCornerR
            contentAlphaSpring.target = 1f
            subAlphaSpring.target = if (hasSub) 1f else 0f
            progressSpring.target = if (hasProgress) pill.progress.coerceIn(0f, 1f) else 0f
            bounceSpring.target = 0f
        }

        accentRSpring.target = Color.red(targetAccent).toFloat()
        accentGSpring.target = Color.green(targetAccent).toFloat()
        accentBSpring.target = Color.blue(targetAccent).toFloat()

        // Step all springs forward
        var moving = false
        moving = halfWidthSpring.step(dt) || moving
        moving = heightSpring.step(dt) || moving
        moving = cornerSpring.step(dt) || moving
        moving = contentAlphaSpring.step(dt) || moving
        moving = subAlphaSpring.step(dt) || moving
        moving = progressSpring.step(dt) || moving
        moving = bounceSpring.step(dt) || moving
        moving = accentRSpring.step(dt) || moving
        moving = accentGSpring.step(dt) || moving
        moving = accentBSpring.step(dt) || moving

        // Finish collapse cleanly once capsule has shrunk back into the camera punch-hole
        if (isCollapsing && abs(halfWidthSpring.value - collapsedHalfW) < dp(1.5f) && contentAlphaSpring.value < 0.05f) {
            activeIslandPill = null
            isCollapsing = false
            islandInitialized = false
            return false
        }

        val currentAccent = Color.rgb(
            accentRSpring.value.toInt().coerceIn(0, 255),
            accentGSpring.value.toInt().coerceIn(0, 255),
            accentBSpring.value.toInt().coerceIn(0, 255)
        )

        val bouncePx = bounceSpring.value.coerceIn(-dp(4f), dp(8f))
        val curHalfW = (halfWidthSpring.value + bouncePx).coerceAtLeast(collapsedHalfW)
        val curH = (heightSpring.value + bouncePx * 0.25f).coerceAtLeast(collapsedH)
        val curCornerR = cornerSpring.value.coerceIn(dp(12f), curH / 2f)

        val islandTop = (holeCy - compactHeight / 2f).coerceAtLeast(dp(2f))
        val leftEdge = (holeCx - curHalfW).coerceAtLeast(dp(8f))
        val rightEdge = (holeCx + curHalfW).coerceAtMost(viewW - dp(8f))

        hudRect.set(leftEdge, islandTop, rightEdge, islandTop + curH)

        // Subtle pulse halo for 700ms after appear / swipe / state change (0% CPU when resting)
        val pulseAgeMs = nowMs - pulseStartMs
        val isPulsing = !isCollapsing && pulseAgeMs in 0L..750L
        val pulseWave = if (isPulsing) {
            val t = pulseAgeMs / 750f
            (sin(t * Math.PI).toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        // Pure OLED capsule + crisp accent rim + ultra-subtle inner glass sheen
        islandBgPaint.color = Color.argb(253, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor))
        canvas.drawRoundRect(hudRect, curCornerR, curCornerR, islandBgPaint)

        val rimAlpha = ((if (hasSub) 165 else 112) + (pulseWave * 70f).toInt()).coerceIn(0, 255)
        islandRimPaint.color = Color.argb(
            rimAlpha,
            Color.red(currentAccent),
            Color.green(currentAccent),
            Color.blue(currentAccent)
        )
        canvas.drawRoundRect(hudRect, curCornerR, curCornerR, islandRimPaint)
        canvas.drawRoundRect(hudRect, curCornerR, curCornerR, islandInnerSheenPaint)

        // Clip all interior content strictly inside the morphing rounded capsule!
        val cAlpha = contentAlphaSpring.value.coerceIn(0f, 1f)
        if (cAlpha > 0.02f) {
            islandClipPath.reset()
            islandClipPath.addRoundRect(hudRect, curCornerR, curCornerR, Path.Direction.CW)
            val saveCount = canvas.save()
            canvas.clipPath(islandClipPath)

            // Gentle horizontal slide-in from behind the camera hole as island blooms
            val bloomSlide = (1f - cAlpha) * dp(12f)
            val headerCenterY = islandTop + compactHeight / 2f
            val wingBaseline = headerCenterY - (wingTextPaint.fontMetrics.ascent + wingTextPaint.fontMetrics.descent) / 2f

            val holeLeftBound = holeCx - holeDiam / 2f - holeClearance
            val holeRightBound = holeCx + holeDiam / 2f + holeClearance

            // Left wing: optional pulsing status dot + left text
            val leftTextX = if (showLeftDot) {
                val dotCx = hudRect.left + outerPad + dotR + bloomSlide
                if (pulseWave > 0.02f) {
                    hudDotHaloPaint.color = Color.argb(
                        (pulseWave * 115f * cAlpha).toInt().coerceIn(0, 255),
                        Color.red(currentAccent),
                        Color.green(currentAccent),
                        Color.blue(currentAccent)
                    )
                    canvas.drawCircle(dotCx, headerCenterY, dotR + dp(3.5f) * pulseWave, hudDotHaloPaint)
                }
                hudDotPaint.color = Color.argb(
                    (255f * cAlpha).toInt().coerceIn(0, 255),
                    Color.red(currentAccent),
                    Color.green(currentAccent),
                    Color.blue(currentAccent)
                )
                canvas.drawCircle(dotCx, headerCenterY, dotR, hudDotPaint)
                dotCx + dotR + dotGap
            } else {
                hudRect.left + outerPad + bloomSlide
            }

            wingTextPaint.color = Color.argb(
                (255f * cAlpha).toInt().coerceIn(0, 255),
                Color.red(textColor),
                Color.green(textColor),
                Color.blue(textColor)
            )

            val leftMaxW = (holeLeftBound - leftTextX).coerceAtLeast(dp(16f))
            if (leftStr.isNotBlank()) {
                canvas.drawText(
                    ellipsize(leftStr, wingTextPaint, leftMaxW),
                    leftTextX,
                    wingBaseline,
                    wingTextPaint
                )
            }

            // Center camera-hole circular progress ring (wraps snugly around the round punch-hole!)
            if (isRingProgress) {
                val ringRadius = (holeDiam / 2f) + dp(2.3f)
                ringRect.set(
                    holeCx - ringRadius,
                    headerCenterY - ringRadius,
                    holeCx + ringRadius,
                    headerCenterY + ringRadius
                )
                ringTrackPaint.alpha = (55f * cAlpha).toInt().coerceIn(0, 255)
                canvas.drawOval(ringRect, ringTrackPaint)

                val clamped = progressSpring.value.coerceIn(0f, 1f)
                val sweepDeg = (clamped * 360f).coerceAtLeast(if (clamped > 0f) 6f else 0f)
                if (sweepDeg > 0f) {
                    if (pulseWave > 0.02f || clamped >= 0.70f) {
                        val glowAlpha = ((if (clamped >= 0.70f) 70f else 0f) + pulseWave * 75f) * cAlpha
                        ringGlowPaint.color = Color.argb(
                            glowAlpha.toInt().coerceIn(0, 255),
                            Color.red(currentAccent),
                            Color.green(currentAccent),
                            Color.blue(currentAccent)
                        )
                        canvas.drawArc(ringRect, -90f, sweepDeg, false, ringGlowPaint)
                    }
                    ringArcPaint.color = Color.argb(
                        (255f * cAlpha).toInt().coerceIn(0, 255),
                        Color.red(currentAccent),
                        Color.green(currentAccent),
                        Color.blue(currentAccent)
                    )
                    canvas.drawArc(ringRect, -90f, sweepDeg, false, ringArcPaint)
                }
            }

            // Right wing: right-aligned text gliding smoothly out to the right of the camera hole
            if (rightStr.isNotBlank()) {
                val rightMaxW = (hudRect.right - outerPad - holeRightBound).coerceAtLeast(dp(16f))
                val drawnRight = ellipsize(rightStr, wingTextPaint, rightMaxW)
                val drawnRightW = wingTextPaint.measureText(drawnRight)
                val rightTextX = (hudRect.right - outerPad - drawnRightW - bloomSlide).coerceAtLeast(holeRightBound)
                canvas.drawText(drawnRight, rightTextX, wingBaseline, wingTextPaint)
            }

            // Expanded bottom row (fades & glides gently down below the camera hole)
            val sAlpha = (subAlphaSpring.value * cAlpha).coerceIn(0f, 1f)
            if (hasSub && sAlpha > 0.02f) {
                hudSublabelPaint.color = Color.argb(
                    (228f * sAlpha).toInt().coerceIn(0, 255),
                    Color.red(textColor),
                    Color.green(textColor),
                    Color.blue(textColor)
                )
                val subMaxW = (hudRect.width() - outerPad * 2f).coerceAtLeast(dp(60f))
                val drawnSub = ellipsize(subStr, hudSublabelPaint, subMaxW)
                val subW = hudSublabelPaint.measureText(drawnSub)
                val subX = hudRect.centerX() - subW / 2f
                val subDrop = (1f - sAlpha) * dp(6f)
                val subTop = islandTop + compactHeight + dp(1f) - subDrop
                val subBaseline = subTop - hudSublabelPaint.fontMetrics.ascent
                canvas.drawText(drawnSub, subX, subBaseline, hudSublabelPaint)
            }

            // Optional horizontal progress bar for extensions using progressStyle="bar"
            if (isBarProgress) {
                val barPadH = if (hasSub) dp(18f) else dp(20f)
                val barH = dp(2.6f)
                val barTop = hudRect.bottom - dp(5.5f)
                val barLeft = hudRect.left + barPadH
                val barRight = hudRect.right - barPadH
                val barW = (barRight - barLeft).coerceAtLeast(0f)

                if (barW > dp(16f)) {
                    hudTrackPaint.alpha = (46f * cAlpha).toInt().coerceIn(0, 255)
                    progressTrackRect.set(barLeft, barTop, barRight, barTop + barH)
                    canvas.drawRoundRect(progressTrackRect, dp(2f), dp(2f), hudTrackPaint)

                    val clamped = progressSpring.value.coerceIn(0f, 1f)
                    if (clamped > 0.005f) {
                        hudProgressPaint.color = Color.argb(
                            (255f * cAlpha).toInt().coerceIn(0, 255),
                            Color.red(currentAccent),
                            Color.green(currentAccent),
                            Color.blue(currentAccent)
                        )
                        progressFillRect.set(barLeft, barTop, barLeft + barW * clamped, barTop + barH)
                        canvas.drawRoundRect(progressFillRect, dp(2f), dp(2f), hudProgressPaint)
                    }
                }
            }

            canvas.restoreToCount(saveCount)
        }

        return moving || isPulsing
    }

    private fun drawOverlayTags(canvas: Canvas, viewW: Float, viewH: Float): Boolean {
        val offsetX = locationOnScreen[0].toFloat()
        val offsetY = locationOnScreen[1].toFloat()

        var maskAnimating = false
        val hasAutoMask = tags.any {
            it.style.equals("mask", ignoreCase = true) && it.badgeColorHex.equals("auto", ignoreCase = true)
        }
        if (hasAutoMask) {
            val nowMs = SystemClock.uptimeMillis()
            val dt = if (lastFrameUptimeMs > 0L) {
                ((nowMs - lastFrameUptimeMs) / 1000f).coerceIn(0.001f, 0.033f)
            } else {
                0.016f
            }
            maskAnimating = maskRSpring.step(dt) || maskAnimating
            maskAnimating = maskGSpring.step(dt) || maskAnimating
            maskAnimating = maskBSpring.step(dt) || maskAnimating
        }

        val cornerRadius = dp(12f)
        val pillRadius = dp(999f)
        val pillPadH = dp(10f)
        val pillPadV = dp(5f)
        val inset = dp(6f)
        val margin = dp(8f)

        for (tag in tags) {
            val left = (tag.bounds.left - offsetX).coerceIn(0f, viewW)
            val top = (tag.bounds.top - offsetY).coerceIn(0f, viewH)
            val right = (tag.bounds.right - offsetX).coerceIn(0f, viewW)
            val bottom = (tag.bounds.bottom - offsetY).coerceIn(0f, viewH)

            if (right - left < dp(20f) || bottom - top < dp(20f)) continue

            // Crisp vector "banned / prohibited" symbol (🚫) centered over an icon — transparent background!
            if (tag.style.equals("banned", ignoreCase = true)) {
                val cx = (left + right) / 2f
                val cy = (top + bottom) / 2f
                val radius = (minOf(right - left, bottom - top) * 0.27f).coerceIn(dp(12f), dp(17f))
                val slashOffset = radius * 0.68f
                val symColor = parseColorSafe(tag.badgeColorHex, Color.parseColor("#EF4444"))

                // Subtle dark halo behind ring & slash for crisp contrast on dark and light bars
                canvas.drawCircle(cx, cy, radius, bannedShadowPaint)
                canvas.drawLine(
                    cx - slashOffset, cy - slashOffset,
                    cx + slashOffset, cy + slashOffset,
                    bannedShadowPaint
                )

                bannedRedPaint.color = symColor
                canvas.drawCircle(cx, cy, radius, bannedRedPaint)
                canvas.drawLine(
                    cx - slashOffset, cy - slashOffset,
                    cx + slashOffset, cy + slashOffset,
                    bannedRedPaint
                )
                continue
            }

            // Clean solid mask mode (hides static UI chrome like YouTube's Shorts bottom tab)
            if (tag.style.equals("mask", ignoreCase = true)) {
                val maskColor = if (tag.badgeColorHex.equals("auto", ignoreCase = true)) {
                    Color.rgb(
                        maskRSpring.value.toInt().coerceIn(0, 255),
                        maskGSpring.value.toInt().coerceIn(0, 255),
                        maskBSpring.value.toInt().coerceIn(0, 255)
                    )
                } else {
                    parseColorSafe(tag.badgeColorHex, Color.parseColor("#282828"))
                }
                val maskAlpha = (tag.dimOpacity.coerceIn(0f, 1f) * 255).toInt()
                dimPaint.color = Color.argb(
                    maskAlpha,
                    Color.red(maskColor),
                    Color.green(maskColor),
                    Color.blue(maskColor)
                )
                cardRect.set(left, top, right, bottom)
                canvas.drawRect(cardRect, dimPaint)
                continue
            }

            if (right - left < dp(40f) || bottom - top < dp(24f)) continue

            val badgeColor = parseColorSafe(tag.badgeColorHex, Color.parseColor("#DC2626"))
            val textColor = parseColorSafe(tag.textColorHex, Color.WHITE)
            val borderColor = parseColorSafe(tag.borderColorHex, badgeColor)

            cardRect.set(left + inset, top + dp(2f), right - inset, bottom - dp(2f))

            if (tag.dimOpacity > 0.01f) {
                val alpha = (tag.dimOpacity.coerceIn(0f, 0.85f) * 255).toInt()
                dimPaint.color = Color.argb(alpha, 12, 16, 26)
                canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, dimPaint)
            }

            borderPaint.color = Color.argb(
                185,
                Color.red(borderColor),
                Color.green(borderColor),
                Color.blue(borderColor)
            )
            canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, borderPaint)

            accentBarPaint.color = badgeColor
            accentBarRect.set(
                cardRect.left,
                cardRect.top + dp(8f),
                cardRect.left + dp(3.5f),
                cardRect.bottom - dp(8f)
            )
            if (accentBarRect.height() > dp(8f)) {
                canvas.drawRoundRect(accentBarRect, dp(2f), dp(2f), accentBarPaint)
            }

            val labelText = tag.label.take(44)
            val subText = tag.sublabel.take(42)
            val hasSub = subText.isNotBlank()

            pillTextPaint.color = textColor
            sublabelTextPaint.color = Color.argb(
                230,
                Color.red(textColor),
                Color.green(textColor),
                Color.blue(textColor)
            )

            val labelWidth = pillTextPaint.measureText(labelText)
            val subWidth = if (hasSub) sublabelTextPaint.measureText(subText) else 0f
            val maxContentW = (cardRect.width() - margin * 2 - pillPadH * 2).coerceAtLeast(dp(60f))
            val contentW = maxOf(labelWidth, subWidth).coerceAtMost(maxContentW)
            val pillW = contentW + pillPadH * 2

            val labelHeight = pillTextPaint.fontMetrics.let { it.descent - it.ascent }
            val subHeight = if (hasSub) sublabelTextPaint.fontMetrics.let { it.descent - it.ascent } + dp(1.5f) else 0f
            val pillH = labelHeight + subHeight + pillPadV * 2

            val pillLeft = when (tag.badgePosition) {
                "top_left", "bottom_left" -> cardRect.left + margin
                "center_banner" -> cardRect.centerX() - pillW / 2f
                else -> (cardRect.right - margin - pillW).coerceAtLeast(cardRect.left + margin)
            }
            val pillTop = when (tag.badgePosition) {
                "bottom_right", "bottom_left" -> (cardRect.bottom - margin - pillH).coerceAtLeast(cardRect.top + margin)
                "center_banner" -> (cardRect.centerY() - pillH / 2f).coerceIn(
                    cardRect.top + margin,
                    (cardRect.bottom - margin - pillH).coerceAtLeast(cardRect.top + margin)
                )
                else -> cardRect.top + margin
            }

            pillRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            pillBgPaint.color = Color.argb(
                238,
                Color.red(badgeColor),
                Color.green(badgeColor),
                Color.blue(badgeColor)
            )
            val radius = if (hasSub) dp(10f) else pillRadius
            canvas.drawRoundRect(pillRect, radius, radius, pillBgPaint)

            val labelBaseline = pillRect.top + pillPadV - pillTextPaint.fontMetrics.ascent
            canvas.drawText(
                ellipsize(labelText, pillTextPaint, contentW),
                pillRect.left + pillPadH,
                labelBaseline,
                pillTextPaint
            )

            if (hasSub) {
                val subBaseline =
                    labelBaseline + pillTextPaint.fontMetrics.descent + dp(1.5f) - sublabelTextPaint.fontMetrics.ascent
                canvas.drawText(
                    ellipsize(subText, sublabelTextPaint, contentW),
                    pillRect.left + pillPadH,
                    subBaseline,
                    sublabelTextPaint
                )
            }
        }
        return maskAnimating
    }

    private fun detectCameraHoleRect(viewW: Float): RectF {
        val locX = locationOnScreen[0].toFloat()
        val locY = locationOnScreen[1].toFloat()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cutoutPath = rootWindowInsets?.displayCutout?.cutoutPath
            if (cutoutPath != null && !cutoutPath.isEmpty) {
                cutoutPath.computeBounds(cutoutRectCache, true)
                if (cutoutRectCache.width() > dp(6f) &&
                    cutoutRectCache.height() > dp(6f) &&
                    cutoutRectCache.top < dp(100f)
                ) {
                    val left = cutoutRectCache.left - locX
                    val right = cutoutRectCache.right - locX
                    val top = cutoutRectCache.top - locY
                    val bottom = cutoutRectCache.bottom - locY
                    val w = right - left
                    val h = bottom - top

                    return if (top <= dp(2f) && h > w * 1.15f) {
                        val lensBottom = bottom - dp(2f)
                        RectF(left, (lensBottom - w).coerceAtLeast(dp(4f)), right, lensBottom)
                    } else {
                        RectF(left, top, right, bottom)
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val topRect = rootWindowInsets?.displayCutout?.boundingRectTop
            if (topRect != null && !topRect.isEmpty) {
                val cx = (topRect.left + topRect.right) / 2f - locX
                val diam = topRect.width().toFloat().coerceIn(dp(20f), dp(28f))
                val lensBottom = (topRect.bottom - locY) - dp(5f)
                val lensTop = (lensBottom - diam).coerceAtLeast(dp(6f))
                return RectF(cx - diam / 2f, lensTop, cx + diam / 2f, lensBottom)
            }
        }

        val fallbackDiam = dp(24f)
        val cx = viewW / 2f
        val top = dp(10f)
        return RectF(cx - fallbackDiam / 2f, top, cx + fallbackDiam / 2f, top + fallbackDiam)
    }

    private fun drawFloatingPills(canvas: Canvas, viewW: Float, viewH: Float, pills: List<HudPill>) {
        val topSafe = getTopSafeInset() + dp(8f)
        val bottomSafe = getBottomSafeInset() + dp(18f)
        val sideMargin = dp(14f)
        val padH = dp(14f)
        val padV = dp(8f)
        val dotRadius = dp(4f)
        val dotGap = dp(8f)
        val gapBetweenPills = dp(8f)

        var topCursorY = topSafe
        var bottomCursorY = viewH - bottomSafe

        for (pill in pills) {
            val combinedLabel = pill.label.ifBlank {
                listOf(pill.leftText, pill.rightText).filter { it.isNotBlank() }.joinToString(" · ")
            }.take(48)
            val subText = pill.sublabel.take(54)
            val hasSub = subText.isNotBlank()
            val hasProgress = pill.progress >= 0f

            val bgColor = parseColorSafe(pill.badgeColorHex, Color.BLACK)
            val textColor = parseColorSafe(pill.textColorHex, Color.WHITE)
            val accentColor = parseColorSafe(pill.accentColorHex, Color.parseColor("#10B981"))

            hudLabelPaint.color = textColor
            hudSublabelPaint.color = Color.argb(
                218,
                Color.red(textColor),
                Color.green(textColor),
                Color.blue(textColor)
            )

            val labelW = hudLabelPaint.measureText(combinedLabel)
            val subW = if (hasSub) hudSublabelPaint.measureText(subText) else 0f
            val dotAreaW = dotRadius * 2f + dotGap
            val maxTextW = (viewW - sideMargin * 2 - padH * 2 - dotAreaW).coerceAtLeast(dp(100f))
            val textW = maxOf(labelW, subW).coerceAtMost(maxTextW)
            val pillW = (textW + dotAreaW + padH * 2).coerceAtMost(viewW - sideMargin * 2)

            val labelH = hudLabelPaint.fontMetrics.let { it.descent - it.ascent }
            val subH = if (hasSub) hudSublabelPaint.fontMetrics.let { it.descent - it.ascent } + dp(2f) else 0f
            val progressExtraH = if (hasProgress) dp(7f) else 0f
            val pillH = labelH + subH + padV * 2 + progressExtraH

            val pos = pill.position.lowercase()
            val pillLeft = when (pos) {
                "top_left", "bottom_left" -> sideMargin
                "top_right", "bottom_right" -> (viewW - sideMargin - pillW).coerceAtLeast(sideMargin)
                else -> (viewW - pillW) / 2f
            }

            val isBottom = pos.startsWith("bottom")
            val pillTop = if (isBottom) {
                val t = bottomCursorY - pillH
                bottomCursorY = t - gapBetweenPills
                t
            } else {
                val t = topCursorY
                topCursorY = t + pillH + gapBetweenPills
                t
            }

            hudRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            islandBgPaint.color = Color.argb(245, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor))
            val cornerR = if (hasSub || hasProgress) dp(18f) else dp(999f)
            canvas.drawRoundRect(hudRect, cornerR, cornerR, islandBgPaint)
            islandRimPaint.color = Color.argb(120, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            canvas.drawRoundRect(hudRect, cornerR, cornerR, islandRimPaint)

            hudDotPaint.color = accentColor
            val dotCx = hudRect.left + padH + dotRadius
            val textBlockCenterY = hudRect.top + padV + (labelH + subH) / 2f
            canvas.drawCircle(dotCx, textBlockCenterY, dotRadius, hudDotPaint)

            val textX = hudRect.left + padH + dotAreaW
            val labelBaseline = hudRect.top + padV - hudLabelPaint.fontMetrics.ascent
            canvas.drawText(
                ellipsize(combinedLabel, hudLabelPaint, textW),
                textX,
                labelBaseline,
                hudLabelPaint
            )

            if (hasSub) {
                val subBaseline =
                    labelBaseline + hudLabelPaint.fontMetrics.descent + dp(2f) - hudSublabelPaint.fontMetrics.ascent
                canvas.drawText(
                    ellipsize(subText, hudSublabelPaint, textW),
                    textX,
                    subBaseline,
                    hudSublabelPaint
                )
            }

            if (hasProgress) {
                val barPadH = dp(14f)
                val barH = dp(3f)
                val barTop = hudRect.bottom - dp(6f)
                val barLeft = hudRect.left + barPadH
                val barRight = hudRect.right - barPadH
                val barW = (barRight - barLeft).coerceAtLeast(0f)

                progressTrackRect.set(barLeft, barTop, barRight, barTop + barH)
                canvas.drawRoundRect(progressTrackRect, dp(2f), dp(2f), hudTrackPaint)

                val clamped = pill.progress.coerceIn(0f, 1f)
                if (clamped > 0.005f && barW > 0f) {
                    hudProgressPaint.color = accentColor
                    progressFillRect.set(barLeft, barTop, barLeft + barW * clamped, barTop + barH)
                    canvas.drawRoundRect(progressFillRect, dp(2f), dp(2f), hudProgressPaint)
                }
            }
        }
    }

    private fun getTopSafeInset(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = rootWindowInsets
            if (insets != null) {
                val statusTop = insets.getInsets(WindowInsets.Type.statusBars()).top
                val cutoutTop = insets.displayCutout?.safeInsetTop ?: 0
                val best = maxOf(statusTop, cutoutTop)
                if (best > 0) return best.toFloat()
            }
        }
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val fallbackPx = if (resId > 0) resources.getDimensionPixelSize(resId) else dp(32f).toInt()
        return fallbackPx.toFloat()
    }

    private fun getBottomSafeInset(): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = rootWindowInsets
            if (insets != null) {
                val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                if (navBottom > 0) return navBottom.toFloat()
            }
        }
        return dp(24f)
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end.coerceAtLeast(1)) + "…"
    }

    private fun parseColorSafe(hex: String, fallback: Int): Int {
        return runCatching { Color.parseColor(hex) }.getOrDefault(fallback)
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        value,
        resources.displayMetrics
    )
}
