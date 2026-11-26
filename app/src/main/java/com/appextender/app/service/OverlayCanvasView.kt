package com.appextender.app.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import com.appextender.app.model.OverlayTag
import com.appextender.app.model.ScreenBounds

/**
 * Lightweight single-canvas overlay rendered via TYPE_ACCESSIBILITY_OVERLAY.
 *
 * Key anti-glitch properties:
 * - Clips drawing strictly to the foreground scrollable feed's viewport bounds so tags
 *   slide cleanly beneath X's top header and bottom tab bar instead of colliding with them.
 * - Uses true un-clamped post coordinates + instant scroll-delta translation during slow drags.
 * - Smoothly fades out during fast flings / untracked scrolls and fades back in on settle.
 */
class OverlayCanvasView(context: Context) : View(context) {

    private var tags: List<OverlayTag> = emptyList()
    private var viewportBounds: ScreenBounds? = null
    private var scrollOffsetX: Float = 0f
    private var scrollOffsetY: Float = 0f
    private var isFadedForScroll: Boolean = false

    private val locationOnScreen = IntArray(2)
    private val density = resources.displayMetrics.density

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
    }

    private val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        setShadowLayer(dp(4f), 0f, dp(2f), Color.argb(105, 0, 0, 0))
    }

    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = sp(11.5f)
    }

    private val sublabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textSize = sp(10f)
    }

    private val clipRect = RectF()
    private val cardRect = RectF()
    private val accentBarRect = RectF()
    private val pillRect = RectF()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun updateFrame(newTags: List<OverlayTag>, newViewport: ScreenBounds?) {
        val changed = tags != newTags || viewportBounds != newViewport || scrollOffsetX != 0f || scrollOffsetY != 0f
        tags = newTags
        viewportBounds = newViewport
        scrollOffsetX = 0f
        scrollOffsetY = 0f

        if (isFadedForScroll) {
            isFadedForScroll = false
            animate().cancel()
            if (newTags.isNotEmpty()) {
                alpha = 0f
                invalidate()
                animate().alpha(1f).setDuration(110L).start()
                return
            } else {
                alpha = 1f
            }
        }
        if (changed) {
            invalidate()
        }
    }

    /**
     * Immediately translates existing tags by the inverse of a reported scroll delta
     * so overlays track finger drags with 0 ms latency between accessibility frames.
     */
    fun applyScrollDelta(dx: Float, dy: Float) {
        if (tags.isEmpty() || isFadedForScroll) return
        scrollOffsetX += dx
        scrollOffsetY += dy
        invalidate()
    }

    /**
     * Smoothly hides overlays while the user is actively flinging or scrolling an
     * app that does not report exact pixel scroll deltas, preventing ghosting boxes.
     */
    fun fadeOutForScroll() {
        if (tags.isEmpty() || isFadedForScroll) return
        isFadedForScroll = true
        animate().cancel()
        animate().alpha(0f).setDuration(65L).start()
    }

    fun clearTags() {
        animate().cancel()
        isFadedForScroll = false
        alpha = 1f
        scrollOffsetX = 0f
        scrollOffsetY = 0f
        if (tags.isEmpty()) return
        tags = emptyList()
        viewportBounds = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (tags.isEmpty()) return

        getLocationOnScreen(locationOnScreen)
        val offsetX = locationOnScreen[0].toFloat() - scrollOffsetX
        val offsetY = locationOnScreen[1].toFloat() - scrollOffsetY
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return

        // Clip strictly to the active scrollable feed viewport so cards slide cleanly under
        // app headers, status bars, and bottom navigation bars.
        val vp = viewportBounds
        val clipLeft = if (vp != null) (vp.left - locationOnScreen[0]).toFloat().coerceIn(0f, viewW) else 0f
        val clipTop = if (vp != null) (vp.top - locationOnScreen[1]).toFloat().coerceIn(0f, viewH) else viewH * 0.11f
        val clipRight = if (vp != null) (vp.right - locationOnScreen[0]).toFloat().coerceIn(0f, viewW) else viewW
        val clipBottom = if (vp != null) (vp.bottom - locationOnScreen[1]).toFloat().coerceIn(0f, viewH) else viewH * 0.91f
        if (clipRight <= clipLeft || clipBottom <= clipTop) return

        clipRect.set(clipLeft, clipTop, clipRight, clipBottom)
        val saveCount = canvas.save()
        canvas.clipRect(clipRect)

        val cornerRadius = dp(10f)
        val pillRadius = dp(999f)
        val pillPadH = dp(10f)
        val pillPadV = dp(5f)
        val inset = dp(4f)
        val margin = dp(10f)

        for (tag in tags) {
            // Keep TRUE un-clamped coordinates so the card slides smoothly past viewport edges
            val rawLeft = tag.bounds.left - offsetX
            val rawTop = tag.bounds.top - offsetY
            val rawRight = tag.bounds.right - offsetX
            val rawBottom = tag.bounds.bottom - offsetY

            if (rawRight - rawLeft < dp(48f) || rawBottom - rawTop < dp(32f)) continue

            // Skip cards completely outside the clipped feed viewport
            val visibleTop = maxOf(rawTop, clipTop)
            val visibleBottom = minOf(rawBottom, clipBottom)
            val visibleHeight = visibleBottom - visibleTop
            if (visibleHeight < dp(24f)) continue

            val badgeColor = parseColorSafe(tag.badgeColorHex, Color.parseColor("#DC2626"))
            val textColor = parseColorSafe(tag.textColorHex, Color.WHITE)
            val borderColor = parseColorSafe(tag.borderColorHex, badgeColor)

            cardRect.set(rawLeft + inset, rawTop + dp(1f), rawRight - inset, rawBottom - dp(1f))

            // 1. Optional translucent card dimmer
            if (tag.dimOpacity > 0.01f) {
                val alphaInt = (tag.dimOpacity.coerceIn(0f, 0.85f) * 255).toInt()
                dimPaint.color = Color.argb(alphaInt, 12, 16, 26)
                canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, dimPaint)
            }

            // 2. Optional subtle card border (off by default to keep the feed crisp & uncluttered)
            if (tag.showBorder) {
                borderPaint.color = Color.argb(
                    160,
                    Color.red(borderColor),
                    Color.green(borderColor),
                    Color.blue(borderColor)
                )
                canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, borderPaint)
            }

            // 3. Clean left accent stripe (anchors visually to the tweet edge without boxing all 4 sides)
            accentBarPaint.color = Color.argb(
                220,
                Color.red(badgeColor),
                Color.green(badgeColor),
                Color.blue(badgeColor)
            )
            accentBarRect.set(
                cardRect.left,
                cardRect.top + dp(6f),
                cardRect.left + dp(3.5f),
                cardRect.bottom - dp(6f)
            )
            if (accentBarRect.height() > dp(10f)) {
                canvas.drawRoundRect(accentBarRect, dp(2f), dp(2f), accentBarPaint)
            }

            // 4. Floating pill badge (only draw when enough of the card is visible)
            if (visibleHeight < dp(52f)) continue

            val labelText = tag.label.take(44)
            val subText = tag.sublabel.take(42)
            val hasSub = subText.isNotBlank()

            pillTextPaint.color = textColor
            sublabelTextPaint.color = Color.argb(
                232,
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
                "top_left", "bottom_left" -> cardRect.left + margin + dp(4f)
                "center_banner" -> cardRect.centerX() - pillW / 2f
                else -> (cardRect.right - margin - pillW).coerceAtLeast(cardRect.left + margin)
            }

            // Stick pill cleanly inside the card, riding gently down if the top of the card
            // has partially scrolled past the top header so it stays readable until the card exits.
            val idealTop = when (tag.badgePosition) {
                "bottom_right", "bottom_left" -> cardRect.bottom - margin - pillH
                "center_banner" -> cardRect.centerY() - pillH / 2f
                else -> cardRect.top + margin
            }
            val minAllowedTop = maxOf(cardRect.top + margin, clipTop + dp(6f))
            val maxAllowedTop = (cardRect.bottom - margin - pillH).coerceAtLeast(cardRect.top + margin)
            val pillTop = idealTop.coerceIn(minAllowedTop.coerceAtMost(maxAllowedTop), maxAllowedTop)

            pillRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            pillBgPaint.color = Color.argb(
                240,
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

        canvas.restoreToCount(saveCount)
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
