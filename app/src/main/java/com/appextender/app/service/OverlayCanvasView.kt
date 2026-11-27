package com.appextender.app.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import com.appextender.app.model.HudPill
import com.appextender.app.model.OverlayTag

/**
 * Lightweight single-canvas overlay rendered via TYPE_ACCESSIBILITY_OVERLAY.
 * Draws:
 * 1) Card-level OverlayTags (badges/dimmers)
 * 2) True Dynamic Island OLED capsules wrapping seamlessly around the physical punch-hole camera
 *    (plus optional bottom/floating pills for extensions that request non-island positions).
 */
class OverlayCanvasView(context: Context) : View(context) {

    private var tags: List<OverlayTag> = emptyList()
    private var hudPills: List<HudPill> = emptyList()
    private val locationOnScreen = IntArray(2)

    private val density = resources.displayMetrics.density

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
        setShadowLayer(dp(10f), 0f, dp(4f), Color.argb(150, 0, 0, 0))
    }

    private val islandRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }

    private val hudDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    private val cardRect = RectF()
    private val accentBarRect = RectF()
    private val pillRect = RectF()
    private val hudRect = RectF()
    private val progressTrackRect = RectF()
    private val progressFillRect = RectF()
    private val cutoutRectCache = RectF()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun updateOverlay(newTags: List<OverlayTag>, newHudPills: List<HudPill>) {
        if (tags == newTags && hudPills == newHudPills) return
        tags = newTags
        hudPills = newHudPills
        invalidate()
    }

    fun clearAll() {
        if (tags.isEmpty() && hudPills.isEmpty()) return
        tags = emptyList()
        hudPills = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (tags.isEmpty() && hudPills.isEmpty()) return

        getLocationOnScreen(locationOnScreen)
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return

        if (tags.isNotEmpty()) {
            drawOverlayTags(canvas, viewW, viewH)
        }
        if (hudPills.isNotEmpty()) {
            drawHudPills(canvas, viewW, viewH)
        }
    }

    private fun drawOverlayTags(canvas: Canvas, viewW: Float, viewH: Float) {
        val offsetX = locationOnScreen[0].toFloat()
        val offsetY = locationOnScreen[1].toFloat()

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
    }

    private fun drawHudPills(canvas: Canvas, viewW: Float, viewH: Float) {
        val islandPills = hudPills.filter {
            val p = it.position.lowercase()
            p == "island" || p == "top_center"
        }
        val floatingPills = hudPills.filter {
            val p = it.position.lowercase()
            p != "island" && p != "top_center"
        }

        // Primary Dynamic Island anchored directly around the Pixel camera punch-hole
        islandPills.firstOrNull()?.let { pill ->
            drawDynamicIsland(canvas, viewW, pill)
        }

        // Any secondary/bottom pills render as standard floating capsules
        if (floatingPills.isNotEmpty()) {
            drawFloatingPills(canvas, viewW, viewH, floatingPills)
        }
    }

    /**
     * Renders a true Dynamic Island capsule centered directly over the hardware camera punch-hole.
     * - Left wing displays status dot + leftText (e.g. live timer)
     * - Center seamlessly absorbs the round punch-hole camera in pure OLED #000000 black
     * - Right wing displays rightText (e.g. swipe count)
     * - Automatically expands gracefully downward when a sublabel is present (warning / over limit)
     */
    private fun drawDynamicIsland(canvas: Canvas, viewW: Float, pill: HudPill) {
        val hole = detectCameraHoleRect(viewW)
        val holeCx = hole.centerX()
        val holeCy = hole.centerY() + dp(pill.verticalOffsetDp)
        val holeDiam = maxOf(hole.width(), hole.height()).coerceIn(dp(20f), dp(34f))

        val hasSplitWings = pill.leftText.isNotBlank() || pill.rightText.isNotBlank()
        val leftStr = (if (hasSplitWings) pill.leftText else pill.label).take(22)
        val rightStr = pill.rightText.take(20)
        val subStr = pill.sublabel.take(48)
        val hasSub = subStr.isNotBlank()
        val hasProgress = pill.progress >= 0f

        val bgColor = parseColorSafe(pill.badgeColorHex, Color.BLACK)
        val textColor = parseColorSafe(pill.textColorHex, Color.WHITE)
        val accentColor = parseColorSafe(pill.accentColorHex, Color.parseColor("#10B981"))

        wingTextPaint.color = textColor
        hudSublabelPaint.color = Color.argb(
            225,
            Color.red(textColor),
            Color.green(textColor),
            Color.blue(textColor)
        )

        val dotR = dp(3.6f)
        val dotGap = dp(6f)
        val outerPad = dp(12f)
        val holeClearance = dp(8f)

        val leftContentW = dotR * 2f + dotGap + wingTextPaint.measureText(leftStr)
        val rightContentW = if (rightStr.isNotBlank()) wingTextPaint.measureText(rightStr) else dp(8f)

        // Keep left and right wings balanced symmetrically around the round punch-hole,
        // while staying narrow enough in compact mode to preserve the status bar clock & battery.
        val maxWingSpan = ((viewW * 0.42f) - holeDiam / 2f).coerceAtLeast(dp(58f))
        val compactWingSpan = maxOf(leftContentW, rightContentW) + outerPad + holeClearance
        val subNeededHalfW = if (hasSub) (hudSublabelPaint.measureText(subStr) / 2f + outerPad * 1.3f) else 0f
        val halfWidth = maxOf(
            holeDiam / 2f + compactWingSpan.coerceAtMost(maxWingSpan),
            subNeededHalfW.coerceAtMost(viewW * 0.45f)
        )

        val compactHeight = maxOf(holeDiam + dp(8f), dp(31f))
        val islandTop = (holeCy - compactHeight / 2f).coerceAtLeast(dp(2f))
        val subLineH = if (hasSub) hudSublabelPaint.fontMetrics.let { it.descent - it.ascent } + dp(8f) else 0f
        val progressExtraH = if (hasProgress) dp(7f) else 0f
        val totalHeight = compactHeight + subLineH + progressExtraH

        val leftEdge = (holeCx - halfWidth).coerceAtLeast(dp(10f))
        val rightEdge = (holeCx + halfWidth).coerceAtMost(viewW - dp(10f))

        hudRect.set(leftEdge, islandTop, rightEdge, islandTop + totalHeight)

        // Pure OLED pill body + subtle accent-tinted rim so it stays crisp on both dark & light themes
        islandBgPaint.color = Color.argb(252, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor))
        val cornerR = if (hasSub) dp(22f) else totalHeight / 2f
        canvas.drawRoundRect(hudRect, cornerR, cornerR, islandBgPaint)

        val rimAlpha = if (hasSub) 165 else 110
        islandRimPaint.color = Color.argb(
            rimAlpha,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )
        canvas.drawRoundRect(hudRect, cornerR, cornerR, islandRimPaint)

        // Compact header row (aligned vertically with the exact center of the physical camera circle)
        val headerCenterY = islandTop + compactHeight / 2f
        val wingBaseline = headerCenterY - (wingTextPaint.fontMetrics.ascent + wingTextPaint.fontMetrics.descent) / 2f

        val holeLeftBound = holeCx - holeDiam / 2f - holeClearance
        val holeRightBound = holeCx + holeDiam / 2f + holeClearance

        // Left wing: status dot + left text
        val dotCx = hudRect.left + outerPad + dotR
        hudDotPaint.color = accentColor
        canvas.drawCircle(dotCx, headerCenterY, dotR, hudDotPaint)

        val leftTextX = dotCx + dotR + dotGap
        val leftMaxW = (holeLeftBound - leftTextX).coerceAtLeast(dp(20f))
        if (leftStr.isNotBlank()) {
            canvas.drawText(
                ellipsize(leftStr, wingTextPaint, leftMaxW),
                leftTextX,
                wingBaseline,
                wingTextPaint
            )
        }

        // Right wing: right-aligned text to the right of the camera hole
        if (rightStr.isNotBlank()) {
            val rightMaxW = (hudRect.right - outerPad - holeRightBound).coerceAtLeast(dp(20f))
            val drawnRight = ellipsize(rightStr, wingTextPaint, rightMaxW)
            val drawnRightW = wingTextPaint.measureText(drawnRight)
            val rightTextX = (hudRect.right - outerPad - drawnRightW).coerceAtLeast(holeRightBound)
            canvas.drawText(drawnRight, rightTextX, wingBaseline, wingTextPaint)
        }

        // Expanded bottom row (below camera hole) when warning / over limit
        if (hasSub) {
            val subMaxW = (hudRect.width() - outerPad * 2f).coerceAtLeast(dp(60f))
            val drawnSub = ellipsize(subStr, hudSublabelPaint, subMaxW)
            val subW = hudSublabelPaint.measureText(drawnSub)
            val subX = hudRect.centerX() - subW / 2f
            val subTop = islandTop + compactHeight + dp(1f)
            val subBaseline = subTop - hudSublabelPaint.fontMetrics.ascent
            canvas.drawText(drawnSub, subX, subBaseline, hudSublabelPaint)
        }

        // Sleek glowing progress bar inset along bottom edge of the Dynamic Island
        if (hasProgress) {
            val barPadH = if (hasSub) dp(18f) else dp(20f)
            val barH = dp(2.6f)
            val barTop = hudRect.bottom - dp(5.5f)
            val barLeft = hudRect.left + barPadH
            val barRight = hudRect.right - barPadH
            val barW = (barRight - barLeft).coerceAtLeast(0f)

            if (barW > dp(16f)) {
                progressTrackRect.set(barLeft, barTop, barRight, barTop + barH)
                canvas.drawRoundRect(progressTrackRect, dp(2f), dp(2f), hudTrackPaint)

                val clamped = pill.progress.coerceIn(0f, 1f)
                if (clamped > 0.005f) {
                    hudProgressPaint.color = accentColor
                    progressFillRect.set(barLeft, barTop, barLeft + barW * clamped, barTop + barH)
                    canvas.drawRoundRect(progressFillRect, dp(2f), dp(2f), hudProgressPaint)
                }
            }
        }
    }

    /**
     * Locates the exact pixel bounding box of the hardware round camera punch-hole on Pixel & modern
     * Android devices via API 31+ DisplayCutout.cutoutPath, falling back to boundingRectTop.
     */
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

                    // If OEM path bridges to y=0, isolate the round lens at the bottom of the cutout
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

        // Fallback for cutout-less screens: neat top-center position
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
