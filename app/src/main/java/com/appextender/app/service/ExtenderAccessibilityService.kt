package com.appextender.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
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
import com.appextender.app.AppExtenderApplication
import com.appextender.app.model.ExtensionLogEntry
import com.appextender.app.model.HudPill
import com.appextender.app.model.OverlayTag
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.UiAction
import com.appextender.app.model.UiNodeSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class ExtenderAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val jsExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "appextender-js-worker").apply { isDaemon = true }
    }
    private lateinit var sessionTracker: AppSessionTracker

    private var windowManager: WindowManager? = null
    private var overlayView: OverlayCanvasView? = null
    private var lastForegroundPackage: String = ""
    private var pendingEvalRunnable: Runnable? = null
    private var isLiveTickRunning: Boolean = false
    private val evalGeneration = AtomicLong(0L)
    private val lastActionMsByExt = mutableMapOf<String, Long>()

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                stopLiveTick()
                sessionTracker.onPauseAll()
                clearOverlay()
            }
        }
    }

    private val liveTickRunnable = object : Runnable {
        override fun run() {
            if (!isLiveTickRunning) return
            evaluateCurrentScreen(eventType = "tick")
            if (isLiveTickRunning) {
                mainHandler.postDelayed(this, LIVE_TICK_INTERVAL_MS)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (!::sessionTracker.isInitialized) {
            sessionTracker = AppSessionTracker(
                storageFile = File(filesDir, "session_stats.json")
            )
        }
        instance = this
        _isRunning.value = true
        runCatching {
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }
        attachOverlayIfNeeded()
        scheduleEvaluation(delayMs = 50L, eventType = "window")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()

        // Ignore transient system UI / keyboard events when tracking the active app
        if (pkg.isNotBlank() && !IGNORED_PACKAGES.contains(pkg)) {
            if (pkg != lastForegroundPackage) {
                lastForegroundPackage = pkg
                sessionTracker.onForegroundApp(pkg)
                overlayView?.clearAll()
            }
        }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            val scrollPkg = pkg.takeIf { it.isNotBlank() && !IGNORED_PACKAGES.contains(it) }
                ?: lastForegroundPackage
            if (scrollPkg.isNotBlank()) {
                sessionTracker.onScrollEvent(scrollPkg)
            }
        }

        val (delay, typeLabel) = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> SCROLL_DEBOUNCE_MS to "scroll"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> WINDOW_DEBOUNCE_MS to "window"
            else -> CONTENT_DEBOUNCE_MS to "content"
        }
        scheduleEvaluation(delay, typeLabel)
    }

    override fun onInterrupt() {
        stopLiveTick()
        clearOverlay()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopLiveTick()
        if (::sessionTracker.isInitialized) {
            sessionTracker.flushAndSave()
        }
        pendingEvalRunnable?.let { mainHandler.removeCallbacks(it) }
        runCatching { unregisterReceiver(screenOffReceiver) }
        detachOverlay()
        jsExecutor.shutdownNow()
        if (instance === this) {
            instance = null
        }
        _isRunning.value = false
    }

    fun requestImmediateRefresh() {
        mainHandler.post { scheduleEvaluation(delayMs = 0L, eventType = "window") }
    }

    private fun startLiveTickIfNeeded() {
        if (isLiveTickRunning) return
        isLiveTickRunning = true
        mainHandler.postDelayed(liveTickRunnable, LIVE_TICK_INTERVAL_MS)
    }

    private fun stopLiveTick() {
        if (!isLiveTickRunning) return
        isLiveTickRunning = false
        mainHandler.removeCallbacks(liveTickRunnable)
    }

    private fun scheduleEvaluation(delayMs: Long, eventType: String) {
        pendingEvalRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable { evaluateCurrentScreen(eventType) }
        pendingEvalRunnable = runnable
        if (delayMs <= 0L) {
            mainHandler.post(runnable)
        } else {
            mainHandler.postDelayed(runnable, delayMs)
        }
    }

    private fun evaluateCurrentScreen(eventType: String) {
        val app = application as? AppExtenderApplication ?: return
        val settings = app.preferences.settings.value

        if (!settings.masterEnabled) {
            stopLiveTick()
            sessionTracker.onPauseAll()
            clearOverlay()
            app.diagnostics.updateTelemetry(
                activePackage = lastForegroundPackage,
                activeExtensionIds = emptyList(),
                activeTags = emptyList(),
                activeHudPills = emptyList(),
                lastEvalMs = 0L
            )
            return
        }

        val root = rootInActiveWindow ?: return
        val activePackage = root.packageName?.toString().orEmpty().ifBlank { lastForegroundPackage }

        // Never draw overlays over our own host app
        if (activePackage == packageName || activePackage.isBlank()) {
            stopLiveTick()
            sessionTracker.onPauseAll()
            clearOverlay()
            return
        }

        val matchingExtensions = app.repository.getEnabledExtensionsForPackage(activePackage)
        if (matchingExtensions.isEmpty()) {
            stopLiveTick()
            sessionTracker.onPauseAll()
            clearOverlay()
            app.diagnostics.updateTelemetry(
                activePackage = activePackage,
                activeExtensionIds = emptyList(),
                activeTags = emptyList(),
                activeHudPills = emptyList(),
                lastEvalMs = 0L
            )
            return
        }

        // At least one enabled extension targets this foreground app: keep 1s live timer ticking
        startLiveTickIfNeeded()

        val (screenW, screenH) = getScreenDimensions()
        val nodes = ArrayList<UiNodeSnapshot>(128)
        captureNodeTree(root, parentId = -1, depth = 0, out = nodes)

        val sessionStats = sessionTracker.snapshot(activePackage, eventType)

        val snapshot = ScreenSnapshot(
            packageName = activePackage,
            screenWidth = screenW,
            screenHeight = screenH,
            timestampMs = System.currentTimeMillis(),
            nodes = nodes,
            session = sessionStats
        )

        if (settings.captureDebugSnapshots && eventType != "tick") {
            app.diagnostics.recordSnapshot(snapshot)
        }

        val gen = evalGeneration.incrementAndGet()
        jsExecutor.execute {
            val allTags = mutableListOf<OverlayTag>()
            val allHudPills = mutableListOf<HudPill>()
            val allActions = mutableListOf<UiAction>()
            val allLogs = mutableListOf<ExtensionLogEntry>()
            var totalMs = 0L

            for (ext in matchingExtensions) {
                val result = app.jsRuntime.runExtension(ext, snapshot)
                allTags.addAll(result.tags)
                allHudPills.addAll(result.hudPills)
                allActions.addAll(result.actions)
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
                activeHudPills = allHudPills,
                lastEvalMs = totalMs
            )

            mainHandler.post {
                if (evalGeneration.get() == gen) {
                    attachOverlayIfNeeded()
                    overlayView?.updateOverlay(allTags, allHudPills)
                    if (allActions.isNotEmpty()) {
                        executeUiActions(allActions, activePackage, screenW, screenH)
                    }
                }
            }
        }
    }

    private fun executeUiActions(
        actions: List<UiAction>,
        expectedPackage: String,
        screenW: Int,
        screenH: Int
    ) {
        val root = rootInActiveWindow ?: return
        val currentPkg = root.packageName?.toString().orEmpty()
        if (currentPkg == packageName || (expectedPackage.isNotBlank() && currentPkg != expectedPackage)) {
            return
        }

        val now = System.currentTimeMillis()
        for (action in actions) {
            val lastMs = lastActionMsByExt[action.extensionId] ?: 0L
            if ((now - lastMs) < ACTION_COOLDOWN_MS) continue
            lastActionMsByExt[action.extensionId] = now

            val x = action.x.coerceIn(1, (screenW - 1).coerceAtLeast(1)).toFloat()
            val y = action.y.coerceIn(1, (screenH - 1).coerceAtLeast(1)).toFloat()

            when (action.type) {
                "click_bounds" -> {
                    val clickedViaNode = tryClickNode(root, action.targetViewId, action.targetText)
                    if (!clickedViaNode) {
                        dispatchTapGesture(x, y)
                    }
                }
                "tap" -> dispatchTapGesture(x, y)
                "double_tap" -> {
                    dispatchTapGesture(x, y)
                    mainHandler.postDelayed({ dispatchTapGesture(x, y) }, 95L)
                }
                "back" -> {
                    runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                }
            }
            // Execute at most one gesture action per evaluation frame
            break
        }
    }

    private fun tryClickNode(
        root: AccessibilityNodeInfo,
        targetViewId: String,
        targetText: String
    ): Boolean {
        if (targetViewId.isNotBlank()) {
            val byId = runCatching { root.findAccessibilityNodeInfosByViewId(targetViewId) }.getOrNull()
            if (!byId.isNullOrEmpty()) {
                for (candidate in byId) {
                    if (performClickOrClickableParent(candidate)) return true
                }
            }
        }
        if (targetText.isNotBlank()) {
            val byText = runCatching { root.findAccessibilityNodeInfosByText(targetText) }.getOrNull()
            if (!byText.isNullOrEmpty()) {
                for (candidate in byText) {
                    val txt = candidate.text?.toString().orEmpty().trim()
                    val cd = candidate.contentDescription?.toString().orEmpty().trim()
                    if (txt.equals(targetText, ignoreCase = true) || cd.equals(targetText, ignoreCase = true)) {
                        if (performClickOrClickableParent(candidate)) return true
                    }
                }
            }
        }
        return false
    }

    private fun performClickOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var hops = 0
        while (cur != null && hops < 4) {
            if (cur.isClickable && cur.isEnabled) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            cur = cur.parent
            hops++
        }
        return false
    }

    private fun dispatchTapGesture(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 35L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        runCatching { dispatchGesture(gesture, null, null) }
    }

    private fun captureNodeTree(
        node: AccessibilityNodeInfo?,
        parentId: Int,
        depth: Int,
        out: MutableList<UiNodeSnapshot>
    ) {
        if (node == null || out.size >= MAX_NODES || depth > MAX_DEPTH) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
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
            captureNodeTree(child, parentId = myId, depth = depth + 1, out = out)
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Allow overlay to draw directly over the status bar and camera punch-hole
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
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
        overlayView?.clearAll()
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
        private const val MAX_NODES = 320
        private const val MAX_DEPTH = 22
        private const val SCROLL_DEBOUNCE_MS = 55L
        private const val WINDOW_DEBOUNCE_MS = 90L
        private const val CONTENT_DEBOUNCE_MS = 110L
        private const val LIVE_TICK_INTERVAL_MS = 1000L
        private const val ACTION_COOLDOWN_MS = 900L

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
