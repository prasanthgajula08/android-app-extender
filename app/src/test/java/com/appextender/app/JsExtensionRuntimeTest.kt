package com.appextender.app

import com.appextender.app.data.BuiltInExtensions
import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.InstalledExtension
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.UiNodeSnapshot
import com.appextender.app.runtime.JsExtensionRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsExtensionRuntimeTest {

    private fun buildXSnapshot(vararg posts: String): ScreenSnapshot {
        val nodes = mutableListOf(
            UiNodeSnapshot(
                id = 0,
                parentId = -1,
                className = "android.widget.FrameLayout",
                bounds = ScreenBounds(0, 0, 1080, 2400),
                depth = 0,
                childCount = posts.size
            )
        )
        var nextId = 1
        posts.forEachIndexed { idx, postText ->
            val top = 260 + idx * 520
            val bottom = top + 460
            val rowId = nextId++
            val textId = nextId++
            nodes.add(
                UiNodeSnapshot(
                    id = rowId,
                    parentId = 0,
                    className = "android.view.ViewGroup",
                    viewId = "com.twitter.android:id/row",
                    bounds = ScreenBounds(0, top, 1080, bottom),
                    depth = 1,
                    isClickable = true,
                    childCount = 1
                )
            )
            nodes.add(
                UiNodeSnapshot(
                    id = textId,
                    parentId = rowId,
                    text = postText,
                    className = "android.widget.TextView",
                    viewId = "com.twitter.android:id/tweet_content_text",
                    bounds = ScreenBounds(120, top + 40, 1040, bottom - 40),
                    depth = 2,
                    childCount = 0
                )
            )
        }
        return ScreenSnapshot(
            packageName = "com.twitter.android",
            screenWidth = 1080,
            screenHeight = 2400,
            nodes = nodes
        )
    }

    @Test
    fun xSlopExtension_tagsClassicAiSlopAndSkipsHumanPost() {
        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(manifest = BuiltInExtensions.xAiSlopTagger(), enabled = true)

        val slopPost = """
            Most people don't realize this about AI agents.
            It's not just about automating workflows — it's about unlocking a paradigm shift that will elevate your career.
            Here's the breakdown 🧵👇
            🚀 Speed: Ship 10x faster
            💡 Clarity: Seamless systems
            🔥 Leverage: Unfair advantage
            Bookmark this and follow me for more!
        """.trimIndent()

        val humanPost = "just burnt my toast again lol why do I even bother setting the dial past 2"

        val result = runtime.runExtension(ext, buildXSnapshot(slopPost, humanPost))

        assertNull("Expected no runtime error, got: ${result.error}", result.error)
        assertEquals("Expected exactly 1 slop post tagged", 1, result.tags.size)
        val tag = result.tags.first()
        assertTrue("Expected AI Slop badge label, got: ${tag.label}", tag.label.contains("AI"))
        assertTrue("Expected non-empty matched reasons", tag.sublabel.isNotBlank())
    }

    @Test
    fun linkedInSlopExtension_tagsBroetryPost() {
        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(manifest = BuiltInExtensions.linkedInAiSlopTagger(), enabled = true)
        val snap = ScreenSnapshot(
            packageName = "com.linkedin.android",
            screenWidth = 1080,
            screenHeight = 2400,
            nodes = listOf(
                UiNodeSnapshot(
                    id = 0,
                    parentId = -1,
                    text = "I'm humbled to share what losing my keys taught me about B2B SaaS.\n\nIt's not just about locks — it's about synergy.\n\nAgree?",
                    bounds = ScreenBounds(0, 300, 1080, 900)
                )
            )
        )
        val result = runtime.runExtension(ext, snap)
        assertNull(result.error)
        assertEquals(1, result.tags.size)
        assertTrue(result.tags.first().label.contains("LinkedIn Slop"))
    }

    @Test
    fun universalKeywordTagger_matchesConfiguredWordsAcrossApps() {
        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(
            manifest = BuiltInExtensions.universalKeywordTagger(),
            enabled = true,
            settings = mapOf("keywords" to "spoiler, promo")
        )
        val snap = ScreenSnapshot(
            packageName = "com.reddit.frontpage",
            screenWidth = 1080,
            screenHeight = 2400,
            nodes = listOf(
                UiNodeSnapshot(
                    id = 0,
                    parentId = -1,
                    text = "Huge finale spoiler inside this thread",
                    bounds = ScreenBounds(20, 300, 1060, 520)
                )
            )
        )
        val result = runtime.runExtension(ext, snap)
        assertNull(result.error)
        assertEquals(1, result.tags.size)
        assertTrue(result.tags.first().sublabel.contains("spoiler"))
    }

    @Test
    fun sandbox_abortsInfiniteLoopSafely() {
        val runtime = JsExtensionRuntime(maxExecutionMs = 150L, maxInstructions = 20_000)
        val evil = InstalledExtension(
            manifest = ExtensionManifest(
                id = "evil-loop",
                name = "Loop",
                version = "1.0.0",
                description = "Test watchdog",
                targetPackages = listOf("*"),
                script = "function onScreenUpdate(screen) { while (true) {} }"
            )
        )
        val result = runtime.runExtension(evil, buildXSnapshot("hello world"))
        assertNotNull("Expected timeout/budget error", result.error)
    }

    @Test
    fun sandbox_blocksJavaReflectionAccess() {
        val runtime = JsExtensionRuntime()
        val evil = InstalledExtension(
            manifest = ExtensionManifest(
                id = "evil-java",
                name = "Java Probe",
                version = "1.0.0",
                description = "Test ClassShutter",
                targetPackages = listOf("*"),
                script = """
                    function onScreenUpdate(screen) {
                      var rt = java.lang.Runtime.getRuntime();
                      ext.log(String(rt));
                    }
                """.trimIndent()
            )
        )
        val result = runtime.runExtension(evil, buildXSnapshot("hello world"))
        assertNotNull("Expected sandbox to reject java.lang.Runtime", result.error)
    }
}
