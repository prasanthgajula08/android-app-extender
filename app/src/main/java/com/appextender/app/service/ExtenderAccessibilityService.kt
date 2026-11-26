package com.appextender.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.appextender.app.AppExtenderApplication
import com.appextender.app.model.ExtensionLogEntry
import com.appextender.app.model.OverlayTag
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.UiNodeSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

class ExtenderAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val jsExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "appextender-js-worker").apply { isDaemon = true }
    }

    private var windowManager: WindowManager? = null
    private var overlayView: OverlayCanvasView? = null
    private var lastForegroundPackage: String = ""
    private var pendingEvalRunnable: Runnable? = null
    private var lastScrollEventMs: Long = 0L
    private val evalGeneration = AtomicLong(0L)

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isRunning.value = true
        attachOverlayIfNeeded()
        scheduleEvaluation(delayMs = 50L)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()

        // Ignore transient system UI / keyboard events when tracking the active app
        if (pkg.isNotBlank() && IGNORED_PACKAGES.contains(pkg)) {
            return
        }

        if (pkg.isNotBlank() && pkg != lastForegroundPackage) {
            lastForegroundPackage = pkg
            overlayView?.clearTags()
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val now = System.currentTimeMillis()
                val deltaX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaX else 0
                val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaY else 0
                val rapidScroll = (now - lastScrollEventMs) < 95L && abs(deltaY) > 120
                lastScrollEventMs = now

                if (deltaY != 0 && abs(deltaY) <= 180 && !rapidScroll) {
                    // Slow finger drag with exact pixel delta: shift tags immediately with 0 ms lag
                    overlayView?.applyScrollDelta(-deltaX.toFloat(), -deltaY.toFloat())
                    scheduleEvaluation(SCROLL_SETTLE_TRACKED_MS)
                } else {
                    // Fast fling or scroll without pixel delta: fade smoothly during motion,
                    // then snap cleanly onto the settled posts so borders never drift/ghost.
                    overlayView?.fadeOutForScroll()
                    scheduleEvaluation(SCROLL_SETTLE_FLING_MS)
                }
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                scheduleEvaluation(WINDOW_DEBOUNCE_MS)
            }

            else -> {
                // Avoid re-triggering mid-scroll content churn while user is actively scrolling
                val sinceScroll = System.currentTimeMillis() - lastScrollEventMs
                if (sinceScroll < SCROLL_SETTLE_FLING_MS) {
                    scheduleEvaluation(SCROLL_SETTLE_FLING_MS)
                } else {
                    scheduleEvaluation(CONTENT_DEBOUNCE_MS)
                }
            }
        }
    }

    override fun onInterrupt() {
        clearOverlay()
    }

    override fun onDestroy() {
        super.onDestroy()
        pendingEvalRunnable?.let { mainHandler.removeCallbacks(it) }
        detachOverlay()
        jsExecutor.shutdownNow()
        if (instance === this) {
            instance = null
        }
        _isRunning.value = false
    }

    fun requestImmediateRefresh() {
        mainHandler.post { scheduleEvaluation(delayMs = 0L) }
    }

    private fun scheduleEvaluation(delayMs: Long) {
        pendingEvalRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { evaluateCurrentScreen() }
        pendingEvalRunnable = runnable
        if (delayMs <= 0L) {
            mainHandler.post(runnable)
        } else {
            mainHandler.postDelayed(runnable, delayMs)
        }
    }

    private fun findActiveAppRoot(): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        if (active != null) {
            val activePkg = active.packageName?.toString().orEmpty()
            if (activePkg.isNotBlank() && !IGNORED_PACKAGES.contains(activePkg)) {
                return active
            }
        }
        // Fallback: locate the focused TYPE_APPLICATION window when a transient overlay/toast is up
        val appWindow = runCatching {
            windows?.firstOrNull { win ->
                win.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    win.root != null &&
                    !IGNORED_PACKAGES.contains(win.root?.packageName?.toString().orEmpty())
            }
        }.getOrNull()
        return appWindow?.root
    }

    private fun evaluateCurrentScreen() {
        val app = application as? AppExtenderApplication ?: return
        val settings = app.preferences.settings.value

        if (!settings.masterEnabled) {
            clearOverlay()
            app.diagnostics.updateTelemetry(
                activePackage = lastForegroundPackage,
                activeExtensionIds = emptyList(),
                activeTags = emptyList(),
                lastEvalMs = 0L
            )
            return
        }

        val root = findActiveAppRoot() ?: return
        val activePackage = root.packageName?.toString().orEmpty().ifBlank { lastForegroundPackage }

        // Never draw overlays over our own host app
        if (activePackage == packageName || activePackage.isBlank()) {
            clearOverlay()
            return
        }

        val matchingExtensions = app.repository.getEnabledExtensionsForPackage(activePackage)
        if (matchingExtensions.isEmpty()) {
            clearOverlay()
            app.diagnostics.updateTelemetry(
                activePackage = activePackage,
                activeExtensionIds = emptyList(),
                activeTags = emptyList(),
                lastEvalMs = 0L
            )
            return
        }

        val (screenW, screenH) = getScreenDimensions()
        val nodes = ArrayList<UiNodeSnapshot>(256)
        captureNodeTree(root, parentId = -1, depth = 0, screenW = screenW, screenH = screenH, out = nodes)

        val viewportBounds = detectFeedViewport(nodes, screenW, screenH)

        val snapshot = ScreenSnapshot(
            packageName = activePackage,
            screenWidth = screenW,
            screenHeight = screenH,
            timestampMs = System.currentTimeMillis(),
            nodes = nodes
        )

        if (settings.captureDebugSnapshots) {
            app.diagnostics.recordSnapshot(snapshot)
        }

        val gen = evalGeneration.incrementAndGet()
        jsExecutor.execute {
            val allTags = mutableListOf<OverlayTag>()
            val allLogs = mutableListOf<ExtensionLogEntry>()
            var totalMs = 0L

            for (ext in matchingExtensions) {
                val result = app.jsRuntime.runExtension(ext, snapshot)
                allTags.addAll(result.tags)
                allLogs.addAll(result.logs)
                totalMs += result.durationMs
            }

            if (allLogs.isNotEmpty()) {
                app.diagnostics.appendLogs(allLogs)
            }

            app.diagnostics.updateTelemetry(
                activePackage = activePackage,
                activeExtensionIds = matchingExtensions.map { it.manifest.id },
                activeTags = allTags,
                lastEvalMs = totalMs
            )

            mainHandler.post {
                if (evalGeneration.get() == gen) {
                    attachOverlayIfNeeded()
                    overlayView?.updateFrame(allTags, viewportBounds)
                }
            }
        }
    }

    /**
     * Finds the primary vertical scrollable feed container (e.g., X's timeline RecyclerView)
     * so the overlay clips strictly inside it and never bleeds over top headers or bottom tabs.
     */
    private fun detectFeedViewport(
        nodes: List<UiNodeSnapshot>,
        screenW: Int,
        screenH: Int
    ): ScreenBounds {
        val candidate = nodes
            .filter { n ->
                n.isScrollable &&
                    n.bounds.width >= (screenW * 0.75f).toInt() &&
                    n.bounds.height >= (screenH * 0.45f).toInt()
            }
            .maxByOrNull { it.bounds.width.toLong() * it.bounds.height.toLong() }

        if (candidate != null) {
            // Inset slightly from absolute top/bottom if the RecyclerView draws edge-to-edge behind translucent bars
            val safeTop = candidate.bounds.top.coerceAtLeast((screenH * 0.085f).toInt())
            val safeBottom = candidate.bounds.bottom.coerceAtMost((screenH * 0.92f).toInt())
            return ScreenBounds(
                left = candidate.bounds.left.coerceAtLeast(0),
                top = safeTop,
                right = candidate.bounds.right.coerceAtMost(screenW),
                bottom = safeBottom
            )
        }

        return ScreenBounds(
            left = 0,
            top = (screenH * 0.11f).toInt(),
            right = screenW,
            bottom = (screenH * 0.91f).toInt()
        )
    }

    private fun captureNodeTree(
        node: AccessibilityNodeInfo?,
        parentId: Int,
        depth: Int,
        screenW: Int,
        screenH: Int,
        out: MutableList<UiNodeSnapshot>
    ) {
        if (node == null || out.size >= MAX_NODES || depth > MAX_DEPTH) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return
        // Skip nodes completely outside the screen vertically
        if (rect.bottom < -screenH / 2 || rect.top > screenH + screenH / 2) return

        val bounds = ScreenBounds(rect.left, rect.top, rect.right, rect.bottom)

        val myId = out.size
        val text = node.text?.toString().orEmpty()
        val contentDesc = node.contentDescription?.toString().orEmpty()
        val className = node.className?.toString().orEmpty()
        val viewId = node.viewIdResourceName.orEmpty()
        val childCount = node.childCount

        out.add(
            UiNodeSnapshot(
                id = myId,
                parentId = parentId,
                text = text,
                contentDescription = contentDesc,
                className = className,
                viewId = viewId,
                bounds = bounds,
                depth = depth,
                isClickable = node.isClickable,
                isScrollable = node.isScrollable,
                childCount = childCount
            )
        )

        for (i in 0 until childCount) {
            if (out.size >= MAX_NODES) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            captureNodeTree(child, parentId = myId, depth = depth + 1, screenW = screenW, screenH = screenH, out = out)
        }
    }

    private fun attachOverlayIfNeeded() {
        if (overlayView != null) return
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager ?: return
        windowManager = wm

        val view = OverlayCanvasView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        runCatching {
            wm.addView(view, params)
            overlayView = view
        }
    }

    private fun clearOverlay() {
        overlayView?.clearTags()
    }

    private fun detachOverlay() {
        val view = overlayView ?: return
        overlayView = null
        runCatching { windowManager?.removeView(view) }
    }

    private fun getScreenDimensions(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            if (b.width() > 0 && b.height() > 0) {
                return b.width() to b.height()
            }
        }
        val dm: DisplayMetrics = resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    companion object {
        private const val MAX_NODES = 750
        private const val MAX_DEPTH = 26
        private const val SCROLL_SETTLE_TRACKED_MS = 110L
        private const val SCROLL_SETTLE_FLING_MS = 150L
        private const val WINDOW_DEBOUNCE_MS = 100L
        private const val CONTENT_DEBOUNCE_MS = 130L

        private val IGNORED_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.inputmethod.latin",
            "com.samsung.android.honeyboard"
        )

        @Volatile
        var instance: ExtenderAccessibilityService? = null
            private set

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
