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

/**
 * Lightweight single-canvas overlay rendered via TYPE_ACCESSIBILITY_OVERLAY.
 * Draws touch-pass-through dimmers, accent borders, and floating pill badges
 * for all active extensions in a single invalidate() pass.
 */
class OverlayCanvasView(context: Context) : View(context) {

    private var tags: List<OverlayTag> = emptyList()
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

    private val cardRect = RectF()
    private val accentBarRect = RectF()
    private val pillRect = RectF()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun updateTags(newTags: List<OverlayTag>) {
        if (tags == newTags) return
        tags = newTags
        invalidate()
    }

    fun clearTags() {
        if (tags.isEmpty()) return
        tags = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (tags.isEmpty()) return

        getLocationOnScreen(locationOnScreen)
        val offsetX = locationOnScreen[0].toFloat()
        val offsetY = locationOnScreen[1].toFloat()
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return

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

            // 1. Optional translucent card dimmer so user can glide right past tagged slop
            if (tag.dimOpacity > 0.01f) {
                val alpha = (tag.dimOpacity.coerceIn(0f, 0.85f) * 255).toInt()
                dimPaint.color = Color.argb(alpha, 12, 16, 26)
                canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, dimPaint)
            }

            // 2. Subtle tinted border + bold left stripe
            borderPaint.color = Color.argb(185, Color.red(borderColor), Color.green(borderColor), Color.blue(borderColor))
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

            // 3. Floating pill badge
            val labelText = tag.label.take(44)
            val subText = tag.sublabel.take(42)
            val hasSub = subText.isNotBlank()

            pillTextPaint.color = textColor
            sublabelTextPaint.color = Color.argb(230, Color.red(textColor), Color.green(textColor), Color.blue(textColor))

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
                "center_banner" -> (cardRect.centerY() - pillH / 2f).coerceIn(cardRect.top + margin, (cardRect.bottom - margin - pillH).coerceAtLeast(cardRect.top + margin))
                else -> cardRect.top + margin
            }

            pillRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
            pillBgPaint.color = Color.argb(238, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor))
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
                val subBaseline = labelBaseline + pillTextPaint.fontMetrics.descent + dp(1.5f) - sublabelTextPaint.fontMetrics.ascent
                canvas.drawText(
                    ellipsize(subText, sublabelTextPaint, contentW),
                    pillRect.left + pillPadH,
                    subBaseline,
                    sublabelTextPaint
                )
            }
        }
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
