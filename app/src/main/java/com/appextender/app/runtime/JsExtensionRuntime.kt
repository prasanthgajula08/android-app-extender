package com.appextender.app.runtime

import com.appextender.app.model.ExtensionLogEntry
import com.appextender.app.model.HudPill
import com.appextender.app.model.InstalledExtension
import com.appextender.app.model.OverlayTag
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.SettingType
import com.appextender.app.model.UiAction
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.ClassShutter
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.util.LinkedHashMap

/**
 * Sandboxed Mozilla Rhino ES6 JavaScript runtime for AppExtender extensions.
 *
 * Security & stability guarantees:
 * - Pure interpreted mode (optimizationLevel = -1) for full Android ART compatibility.
 * - Strict ClassShutter blocking all Java reflection / package access from extension scripts.
 * - Hard instruction & wall-clock watchdog so runaway scripts cannot hang the Accessibility thread.
 * - Per-extension isolated scope & bounded key-value storage cache.
 */
class JsExtensionRuntime(
    private val maxExecutionMs: Long = 350L,
    private val maxInstructions: Int = 250_000
) {
    private class ExtensionTimeoutError(message: String) : Error(message)

    private inner class SandboxedContext(factory: ContextFactory) : Context(factory) {
        var deadlineMs: Long = 0L
        var executedInstructions: Int = 0
    }

    private inner class SandboxedContextFactory : ContextFactory() {
        override fun makeContext(): Context {
            return SandboxedContext(this).apply {
                optimizationLevel = -1
                languageVersion = Context.VERSION_ES6
                instructionObserverThreshold = 5_000
                setClassShutter(ClassShutter { false })
            }
        }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            val scx = cx as? SandboxedContext ?: return
            scx.executedInstructions += instructionCount
            if (scx.executedInstructions > maxInstructions) {
                throw ExtensionTimeoutError("Extension exceeded instruction budget ($maxInstructions)")
            }
            if (scx.deadlineMs > 0L && System.currentTimeMillis() > scx.deadlineMs) {
                throw ExtensionTimeoutError("Extension timed out after ${maxExecutionMs}ms")
            }
        }
    }

    private class CompiledExtensionInstance(
        val scriptHash: Int,
        val scope: ScriptableObject,
        val onScreenUpdateFn: Function
    )

    private val contextFactory = SandboxedContextFactory()
    private val compiledCache = mutableMapOf<String, CompiledExtensionInstance>()
    private val extensionStorage = mutableMapOf<String, LinkedHashMap<String, String>>()

    @Synchronized
    fun invalidateExtension(extensionId: String) {
        compiledCache.remove(extensionId)
    }

    @Synchronized
    fun clearStorage(extensionId: String) {
        extensionStorage.remove(extensionId)
    }

    @Synchronized
    fun runExtension(
        extension: InstalledExtension,
        snapshot: ScreenSnapshot
    ): com.appextender.app.model.ExtensionRunResult {
        val startMs = System.currentTimeMillis()
        val manifest = extension.manifest
        val emittedTags = mutableListOf<OverlayTag>()
        val emittedHudPills = mutableListOf<HudPill>()
        val emittedActions = mutableListOf<UiAction>()
        val emittedLogs = mutableListOf<ExtensionLogEntry>()

        if (!manifest.hasPermission("ui.read")) {
            return com.appextender.app.model.ExtensionRunResult(
                extensionId = manifest.id,
                tags = emptyList(),
                hudPills = emptyList(),
                actions = emptyList(),
                logs = emptyList(),
                durationMs = 0L,
                error = "Missing required permission: ui.read"
            )
        }

        val cx = contextFactory.enterContext() as SandboxedContext
        try {
            cx.deadlineMs = startMs + maxExecutionMs
            cx.executedInstructions = 0

            val instance = getOrCompile(cx, extension)
            val storageMap = extensionStorage.getOrPut(manifest.id) {
                object : LinkedHashMap<String, String>(256, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
                        return size > MAX_STORAGE_KEYS
                    }
                }
            }

            // Refresh per-call host bindings on the extension's `ext` object
            val extApi = buildExtApi(
                scope = instance.scope,
                extension = extension,
                storageMap = storageMap,
                emittedTags = emittedTags,
                emittedHudPills = emittedHudPills,
                emittedActions = emittedActions,
                emittedLogs = emittedLogs
            )
            ScriptableObject.putProperty(instance.scope, "ext", extApi)

            val screenJsObj = buildScreenJsObject(cx, instance.scope, snapshot)
            instance.onScreenUpdateFn.call(
                cx,
                instance.scope,
                instance.scope,
                arrayOf(screenJsObj)
            )

            return com.appextender.app.model.ExtensionRunResult(
                extensionId = manifest.id,
                tags = emittedTags.toList(),
                hudPills = emittedHudPills.toList(),
                actions = emittedActions.toList(),
                logs = emittedLogs.toList(),
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                error = null
            )
        } catch (t: Throwable) {
            val message = t.message ?: t::class.java.simpleName
            emittedLogs.add(
                ExtensionLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    extensionId = manifest.id,
                    level = "ERROR",
                    message = message
                )
            )
            // If compilation or runtime threw a fatal error, drop cached instance so next edit recovers cleanly
            if (t is ExtensionTimeoutError) {
                compiledCache.remove(manifest.id)
            }
            return com.appextender.app.model.ExtensionRunResult(
                extensionId = manifest.id,
                tags = emittedTags.toList(),
                hudPills = emittedHudPills.toList(),
                actions = emittedActions.toList(),
                logs = emittedLogs.toList(),
                durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L),
                error = message
            )
        } finally {
            Context.exit()
        }
    }

    private fun getOrCompile(
        cx: SandboxedContext,
        extension: InstalledExtension
    ): CompiledExtensionInstance {
        val manifest = extension.manifest
        val scriptHash = manifest.script.hashCode()
        val existing = compiledCache[manifest.id]
        if (existing != null && existing.scriptHash == scriptHash) {
            return existing
        }

        val scope = cx.initSafeStandardObjects()
        // Expose a minimal placeholder `ext` during initial script evaluation
        ScriptableObject.putProperty(scope, "ext", NativeObject())
        cx.evaluateString(scope, manifest.script, "${manifest.id}.js", 1, null)

        val fnObj = ScriptableObject.getProperty(scope, "onScreenUpdate")
        if (fnObj !is Function) {
            throw IllegalStateException("Extension must define a global function onScreenUpdate(screen)")
        }

        val compiled = CompiledExtensionInstance(
            scriptHash = scriptHash,
            scope = scope,
            onScreenUpdateFn = fnObj
        )
        compiledCache[manifest.id] = compiled
        return compiled
    }

    private fun buildExtApi(
        scope: Scriptable,
        extension: InstalledExtension,
        storageMap: LinkedHashMap<String, String>,
        emittedTags: MutableList<OverlayTag>,
        emittedHudPills: MutableList<HudPill>,
        emittedActions: MutableList<UiAction>,
        emittedLogs: MutableList<ExtensionLogEntry>
    ): NativeObject {
        val manifest = extension.manifest
        val extObj = NativeObject()

        ScriptableObject.putProperty(extObj, "id", manifest.id)
        ScriptableObject.putProperty(extObj, "version", manifest.version)

        // ext.log(msg)
        ScriptableObject.putProperty(extObj, "log", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                val msg = args.joinToString(" ") { jsToString(it) }
                if (emittedLogs.size < 40) {
                    emittedLogs.add(
                        ExtensionLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            extensionId = manifest.id,
                            level = "INFO",
                            message = msg
                        )
                    )
                }
                return Undefined.instance
            }
        })

        // ext.warn(msg)
        ScriptableObject.putProperty(extObj, "warn", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                val msg = args.joinToString(" ") { jsToString(it) }
                if (emittedLogs.size < 40) {
                    emittedLogs.add(
                        ExtensionLogEntry(
                            timestampMs = System.currentTimeMillis(),
                            extensionId = manifest.id,
                            level = "WARN",
                            message = msg
                        )
                    )
                }
                return Undefined.instance
            }
        })

        // ext.hash(str) -> FNV-1a 32-bit hex string
        ScriptableObject.putProperty(extObj, "hash", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                val input = if (args.isNotEmpty()) jsToString(args[0]) else ""
                return fnv1aHex(input)
            }
        })

        // ext.getSetting(key, fallback)
        ScriptableObject.putProperty(extObj, "getSetting", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                val key = if (args.isNotEmpty()) jsToString(args[0]) else return Undefined.instance
                val fallback = if (args.size > 1 && args[1] != null && args[1] != Undefined.instance) {
                    args[1]!!
                } else {
                    ""
                }
                val raw = extension.resolvedSetting(key, fallback.toString())
                val schema = manifest.settingsSchema.firstOrNull { it.key == key }
                return when (schema?.type) {
                    SettingType.SLIDER -> raw.toDoubleOrNull() ?: (fallback as? Number)?.toDouble() ?: 0.0
                    SettingType.TOGGLE -> raw.equals("true", ignoreCase = true)
                    else -> raw
                }
            }
        })

        // ext.storage.{get, set, has, clear}
        val storageObj = NativeObject()
        val hasStoragePerm = manifest.hasPermission("storage")
        ScriptableObject.putProperty(storageObj, "get", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any? {
                if (!hasStoragePerm || args.isEmpty()) return null
                return storageMap[jsToString(args[0])]
            }
        })
        ScriptableObject.putProperty(storageObj, "set", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (hasStoragePerm && args.size >= 2) {
                    storageMap[jsToString(args[0])] = jsToString(args[1])
                }
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(storageObj, "has", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasStoragePerm || args.isEmpty()) return false
                return storageMap.containsKey(jsToString(args[0]))
            }
        })
        ScriptableObject.putProperty(storageObj, "clear", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (hasStoragePerm) storageMap.clear()
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(extObj, "storage", storageObj)

        // ext.overlay.{clear, drawTag}
        val overlayObj = NativeObject()
        val hasOverlayPerm = manifest.hasPermission("overlay.draw")
        ScriptableObject.putProperty(overlayObj, "clear", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                emittedTags.clear()
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(overlayObj, "drawTag", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasOverlayPerm || args.size < 2) return Undefined.instance
                val boundsArg = args[0] as? Scriptable ?: return Undefined.instance
                val optsArg = args[1] as? Scriptable ?: return Undefined.instance

                val left = readInt(boundsArg, "left", 0)
                val top = readInt(boundsArg, "top", 0)
                val right = readInt(boundsArg, "right", 0)
                val bottom = readInt(boundsArg, "bottom", 0)
                val bounds = ScreenBounds(left, top, right, bottom)
                if (bounds.isEmpty) return Undefined.instance

                val label = readString(optsArg, "label", "Tagged")
                val sublabel = readString(optsArg, "sublabel", "")
                val badgeColor = readString(optsArg, "badgeColor", manifest.accentColorHex)
                val textColor = readString(optsArg, "textColor", "#FFFFFF")
                val borderColor = readString(optsArg, "borderColor", badgeColor)
                val dimOpacity = readFloat(optsArg, "dimOpacity", 0.25f).coerceIn(0f, 1.0f)
                val position = readString(optsArg, "badgePosition", "top_right")
                val style = readString(optsArg, "style", "tag")

                if (emittedTags.size < MAX_TAGS_PER_FRAME) {
                    emittedTags.add(
                        OverlayTag(
                            extensionId = manifest.id,
                            bounds = bounds,
                            label = label,
                            sublabel = sublabel,
                            badgeColorHex = badgeColor,
                            textColorHex = textColor,
                            borderColorHex = borderColor,
                            dimOpacity = dimOpacity,
                            badgePosition = position,
                            style = style
                        )
                    )
                }
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(extObj, "overlay", overlayObj)

        // ext.hud.{clear, showPill} — Dynamic-Island-style pinned HUD pills (zero scroll jitter)
        val hudObj = NativeObject()
        ScriptableObject.putProperty(hudObj, "clear", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                emittedHudPills.clear()
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(hudObj, "showPill", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasOverlayPerm || args.isEmpty()) return Undefined.instance
                val optsArg = args[0] as? Scriptable ?: return Undefined.instance

                val label = readString(optsArg, "label", "").trim()
                val sublabel = readString(optsArg, "sublabel", "").trim()
                val leftText = readString(optsArg, "leftText", "").trim()
                val rightText = readString(optsArg, "rightText", "").trim()
                if (label.isBlank() && leftText.isBlank() && rightText.isBlank()) return Undefined.instance

                val badgeColor = readString(optsArg, "badgeColor", "#000000")
                val textColor = readString(optsArg, "textColor", "#F8FAFC")
                val accentColor = readString(optsArg, "accentColor", manifest.accentColorHex)
                val position = readString(optsArg, "position", "island")
                val progress = readFloat(optsArg, "progress", -1f)
                val progressStyle = readString(optsArg, "progressStyle", "bar")
                val verticalOffsetDp = readFloat(optsArg, "verticalOffsetDp", 0f).coerceIn(-20f, 30f)

                if (emittedHudPills.size < MAX_HUD_PILLS_PER_FRAME) {
                    emittedHudPills.add(
                        HudPill(
                            extensionId = manifest.id,
                            label = label,
                            sublabel = sublabel,
                            leftText = leftText,
                            rightText = rightText,
                            badgeColorHex = badgeColor,
                            textColorHex = textColor,
                            accentColorHex = accentColor,
                            position = position,
                            progress = progress,
                            progressStyle = progressStyle,
                            verticalOffsetDp = verticalOffsetDp
                        )
                    )
                }
                return Undefined.instance
            }
        })
        ScriptableObject.putProperty(extObj, "hud", hudObj)

        // ext.actions.{clickNode, tap, doubleTap} — permission-gated ("ui.act") UI automation
        val actionsObj = NativeObject()
        val hasActPerm = manifest.hasPermission("ui.act")

        ScriptableObject.putProperty(actionsObj, "clickNode", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasActPerm || args.isEmpty() || emittedActions.isNotEmpty()) return false
                val nodeArg = args[0] as? Scriptable ?: return false
                val boundsArg = ScriptableObject.getProperty(nodeArg, "bounds") as? Scriptable ?: return false
                val left = readInt(boundsArg, "left", 0)
                val top = readInt(boundsArg, "top", 0)
                val right = readInt(boundsArg, "right", 0)
                val bottom = readInt(boundsArg, "bottom", 0)
                if (right <= left || bottom <= top) return false

                val text = readString(nodeArg, "text", "").ifBlank { readString(nodeArg, "contentDescription", "") }
                val viewId = readString(nodeArg, "viewId", "")
                emittedActions.add(
                    UiAction(
                        extensionId = manifest.id,
                        type = "click_bounds",
                        x = (left + right) / 2,
                        y = (top + bottom) / 2,
                        targetText = text.take(80),
                        targetViewId = viewId.take(120)
                    )
                )
                return true
            }
        })

        ScriptableObject.putProperty(actionsObj, "tap", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasActPerm || args.size < 2 || emittedActions.isNotEmpty()) return false
                val x = (args[0] as? Number)?.toInt() ?: return false
                val y = (args[1] as? Number)?.toInt() ?: return false
                if (x <= 0 || y <= 0) return false
                emittedActions.add(
                    UiAction(
                        extensionId = manifest.id,
                        type = "tap",
                        x = x,
                        y = y
                    )
                )
                return true
            }
        })

        ScriptableObject.putProperty(actionsObj, "doubleTap", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasActPerm || args.size < 2 || emittedActions.isNotEmpty()) return false
                val x = (args[0] as? Number)?.toInt() ?: return false
                val y = (args[1] as? Number)?.toInt() ?: return false
                if (x <= 0 || y <= 0) return false
                emittedActions.add(
                    UiAction(
                        extensionId = manifest.id,
                        type = "double_tap",
                        x = x,
                        y = y
                    )
                )
                return true
            }
        })

        ScriptableObject.putProperty(actionsObj, "back", object : BaseFunction() {
            override fun call(cx: Context, s: Scriptable, thisObj: Scriptable, args: Array<out Any?>): Any {
                if (!hasActPerm || emittedActions.isNotEmpty()) return false
                emittedActions.add(
                    UiAction(
                        extensionId = manifest.id,
                        type = "back",
                        x = 0,
                        y = 0
                    )
                )
                return true
            }
        })

        ScriptableObject.putProperty(extObj, "actions", actionsObj)

        return extObj
    }

    private fun buildScreenJsObject(cx: Context, scope: Scriptable, snapshot: ScreenSnapshot): NativeObject {
        val screenObj = NativeObject()
        ScriptableObject.putProperty(screenObj, "packageName", snapshot.packageName)
        ScriptableObject.putProperty(screenObj, "screenWidth", snapshot.screenWidth)
        ScriptableObject.putProperty(screenObj, "screenHeight", snapshot.screenHeight)
        ScriptableObject.putProperty(screenObj, "timestampMs", snapshot.timestampMs.toDouble())

        val jsNodes = arrayOfNulls<Any>(snapshot.nodes.size)
        for (i in snapshot.nodes.indices) {
            val n = snapshot.nodes[i]
            val nodeObj = NativeObject()
            ScriptableObject.putProperty(nodeObj, "id", n.id)
            ScriptableObject.putProperty(nodeObj, "parentId", n.parentId)
            ScriptableObject.putProperty(nodeObj, "text", n.text)
            ScriptableObject.putProperty(nodeObj, "contentDescription", n.contentDescription)
            ScriptableObject.putProperty(nodeObj, "className", n.className)
            ScriptableObject.putProperty(nodeObj, "viewId", n.viewId)
            ScriptableObject.putProperty(nodeObj, "depth", n.depth)
            ScriptableObject.putProperty(nodeObj, "isClickable", n.isClickable)
            ScriptableObject.putProperty(nodeObj, "isScrollable", n.isScrollable)
            ScriptableObject.putProperty(nodeObj, "childCount", n.childCount)

            val boundsObj = NativeObject()
            ScriptableObject.putProperty(boundsObj, "left", n.bounds.left)
            ScriptableObject.putProperty(boundsObj, "top", n.bounds.top)
            ScriptableObject.putProperty(boundsObj, "right", n.bounds.right)
            ScriptableObject.putProperty(boundsObj, "bottom", n.bounds.bottom)
            ScriptableObject.putProperty(boundsObj, "width", n.bounds.width)
            ScriptableObject.putProperty(boundsObj, "height", n.bounds.height)
            ScriptableObject.putProperty(nodeObj, "bounds", boundsObj)

            jsNodes[i] = nodeObj
        }

        val nodesArray = cx.newArray(scope, jsNodes)
        ScriptableObject.putProperty(screenObj, "nodes", nodesArray)

        val sessionObj = NativeObject()
        val sess = snapshot.session
        ScriptableObject.putProperty(sessionObj, "packageName", sess?.packageName ?: snapshot.packageName)
        ScriptableObject.putProperty(sessionObj, "elapsedSeconds", (sess?.elapsedSeconds ?: 0L).toDouble())
        ScriptableObject.putProperty(sessionObj, "todaySeconds", (sess?.todaySeconds ?: 0L).toDouble())
        ScriptableObject.putProperty(sessionObj, "swipeCount", sess?.swipeCount ?: 0)
        ScriptableObject.putProperty(sessionObj, "todaySwipes", sess?.todaySwipes ?: 0)
        ScriptableObject.putProperty(sessionObj, "eventType", sess?.eventType ?: "content")
        ScriptableObject.putProperty(screenObj, "session", sessionObj)

        return screenObj
    }

    private fun readInt(obj: Scriptable, prop: String, fallback: Int): Int {
        val v = ScriptableObject.getProperty(obj, prop)
        return when (v) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: fallback
            else -> fallback
        }
    }

    private fun readFloat(obj: Scriptable, prop: String, fallback: Float): Float {
        val v = ScriptableObject.getProperty(obj, prop)
        return when (v) {
            is Number -> v.toFloat()
            is String -> v.toFloatOrNull() ?: fallback
            else -> fallback
        }
    }

    private fun readString(obj: Scriptable, prop: String, fallback: String): String {
        val v = ScriptableObject.getProperty(obj, prop)
        if (v == null || v === Scriptable.NOT_FOUND || v === Undefined.instance) return fallback
        return Context.toString(v)
    }

    private fun jsToString(v: Any?): String {
        if (v == null || v === Undefined.instance || v === Scriptable.NOT_FOUND) return ""
        return Context.toString(v)
    }

    companion object {
        private const val MAX_STORAGE_KEYS = 1000
        private const val MAX_TAGS_PER_FRAME = 24
        private const val MAX_HUD_PILLS_PER_FRAME = 4

        fun fnv1aHex(input: String): String {
            var hash = 0x811c9dc5.toInt()
            for (ch in input) {
                hash = hash xor ch.code
                hash *= 0x01000193
            }
            return Integer.toHexString(hash)
        }
    }
}
