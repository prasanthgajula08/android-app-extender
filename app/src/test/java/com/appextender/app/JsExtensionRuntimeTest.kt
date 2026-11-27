package com.appextender.app

import com.appextender.app.data.BuiltInExtensions
import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.InstalledExtension
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.SessionStats
import com.appextender.app.model.UiNodeSnapshot
import com.appextender.app.runtime.JsExtensionRuntime
import com.appextender.app.service.AppSessionTracker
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
    fun doomscrollSpeedometer_emitsCalmWarningAndOverLimitHudPills() {
        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(
            manifest = BuiltInExtensions.doomscrollSpeedometer(),
            enabled = true,
            settings = mapOf(
                "dailyCumulativeMode" to "false",
                "sessionLimitMin" to "10",
                "showAfterSeconds" to "0"
            )
        )

        // Calm phase (2m, 8 swipes) -> compact Dynamic Island split wings
        val calm = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.twitter.android",
                screenWidth = 1080,
                screenHeight = 2400,
                session = SessionStats("com.twitter.android", elapsedSeconds = 120, todaySeconds = 120, swipeCount = 8, eventType = "tick")
            )
        )
        assertNull(calm.error)
        assertEquals(1, calm.hudPills.size)
        assertEquals("island", calm.hudPills.first().position)
        assertEquals("2m 00s", calm.hudPills.first().leftText)
        assertEquals("8 sw", calm.hudPills.first().rightText)
        assertEquals("#10B981", calm.hudPills.first().accentColorHex)

        // Warning phase (8m / 10m = 80%) -> expanded amber Dynamic Island
        val warn = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.instagram.android",
                screenWidth = 1080,
                screenHeight = 2400,
                session = SessionStats("com.instagram.android", elapsedSeconds = 480, todaySeconds = 600, swipeCount = 31, eventType = "scroll")
            )
        )
        assertNull(warn.error)
        assertEquals("#F59E0B", warn.hudPills.first().accentColorHex)
        assertEquals("8m 00s", warn.hudPills.first().leftText)
        assertTrue(warn.hudPills.first().sublabel.contains("IG"))

        // Over limit phase (12m / 10m) -> expanded red Dynamic Island
        val over = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                session = SessionStats("com.google.android.youtube", elapsedSeconds = 720, todaySeconds = 1500, swipeCount = 50, eventType = "tick")
            )
        )
        assertNull(over.error)
        assertEquals("#000000", over.hudPills.first().badgeColorHex)
        assertEquals("#EF4444", over.hudPills.first().accentColorHex)
        assertTrue(over.hudPills.first().sublabel.contains("over limit"))
    }

    @Test
    fun appSessionTracker_debouncesSwipesAndResetsAfterAwayGap() {
        var now = 1_000_000L
        val tracker = AppSessionTracker(
            sessionResetGapMs = 120_000L,
            swipeDebounceMs = 400L,
            clockMs = { now }
        )
        tracker.onForegroundApp("com.twitter.android")
        now += 5_000L
        tracker.onScrollEvent("com.twitter.android")
        // Rapid burst within 400ms counts as same swipe
        now += 100L
        tracker.onScrollEvent("com.twitter.android")
        // Next swipe after 500ms counts as swipe #2
        now += 500L
        tracker.onScrollEvent("com.twitter.android")

        val snap1 = tracker.snapshot("com.twitter.android", "scroll")
        assertEquals(2, snap1.swipeCount)
        assertEquals(5L, snap1.elapsedSeconds)

        // Leave app for 3 minutes -> session resets, today totals persist
        tracker.onPauseAll()
        now += 180_000L
        tracker.onForegroundApp("com.twitter.android")
        val snap2 = tracker.snapshot("com.twitter.android", "window")
        assertEquals(0, snap2.swipeCount)
        assertEquals(0L, snap2.elapsedSeconds)
        assertEquals(2, snap2.todaySwipes)
    }

    @Test
    fun appSessionTracker_persistsAcrossAppUpdateRestart() {
        val tempFile = java.io.File.createTempFile("session_stats_test", ".json")
        tempFile.deleteOnExit()
        tempFile.delete()

        var now = System.currentTimeMillis()
        val tracker1 = AppSessionTracker(storageFile = tempFile, clockMs = { now })
        tracker1.onForegroundApp("com.instagram.android")
        now += 10_000L
        tracker1.onScrollEvent("com.instagram.android")
        now += 600L
        tracker1.onScrollEvent("com.instagram.android")
        tracker1.flushAndSave()

        // Simulate app update / process restart 20 seconds later
        now += 20_000L
        val tracker2 = AppSessionTracker(storageFile = tempFile, clockMs = { now })
        val restored = tracker2.snapshot("com.instagram.android", "window")
        assertEquals(10L, restored.todaySeconds)
        assertEquals(10L, restored.elapsedSeconds)
        assertEquals(2, restored.todaySwipes)
        assertEquals(2, restored.swipeCount)
    }

    @Test
    fun remoteCatalog_checkoutCardOptimizer_parsesAndRunsInSandbox() {
        val catalogFile = java.io.File("../extensions/catalog.json")
        assertTrue("Expected extensions/catalog.json to exist", catalogFile.exists())
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val parsed = json.decodeFromString<com.appextender.app.model.ExtensionCatalogFile>(catalogFile.readText())
        val manifest = parsed.extensions.firstOrNull { it.id == "checkout-card-optimizer" }
        assertNotNull("Expected checkout-card-optimizer in catalog.json", manifest)

        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(
            manifest = manifest!!,
            enabled = true,
            settings = mapOf(
                "card_amazon_prime_visa" to "true",
                "card_amex_gold" to "true",
                "card_capital_one_venture_x" to "true",
                "card_robinhood_gold_card" to "false"
            )
        )
        assertTrue(
            "Expected all 27 Credit Auto card toggles in settingsSchema",
            manifest.settingsSchema.count { it.key.startsWith("card_") } == 27
        )

        // 1. DoorDash checkout screen -> recommends Amex Gold (4x * 1.5c = 6.0%)
        val ddCheckout = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.dd.doordash",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(id = 0, text = "Order Total $34.20", bounds = ScreenBounds(0, 400, 1080, 500)),
                    UiNodeSnapshot(id = 1, text = "Place Order", bounds = ScreenBounds(0, 1900, 1080, 2100))
                )
            )
        )
        assertNull("Expected no error, got: ${ddCheckout.error}", ddCheckout.error)
        assertEquals(1, ddCheckout.hudPills.size)
        assertEquals("Amex Gold", ddCheckout.hudPills.first().leftText)
        assertEquals("4x · 6.0%", ddCheckout.hudPills.first().rightText)
        assertEquals("island", ddCheckout.hudPills.first().position)

        // 2. Amazon browsing (no checkout keywords) -> hidden when onlyOnCheckout = true
        val amzBrowse = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.amazon.mShop.android.shopping",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(id = 0, text = "USB-C Cable 2-Pack", bounds = ScreenBounds(0, 400, 1080, 500))
                )
            )
        )
        assertNull(amzBrowse.error)
        assertEquals(0, amzBrowse.hudPills.size)

        // 3. Chrome checkout on amazon.com -> recommends Prime Visa (5%) when owned
        val chromeAmz = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.android.chrome",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(id = 0, text = "amazon.com/gp/buy/spc", bounds = ScreenBounds(0, 80, 1080, 160)),
                    UiNodeSnapshot(id = 1, text = "Place your order", bounds = ScreenBounds(0, 1800, 1080, 2000))
                )
            )
        )
        assertNull(chromeAmz.error)
        assertEquals(1, chromeAmz.hudPills.size)
        assertEquals("Prime Visa", chromeAmz.hudPills.first().leftText)
        assertEquals("5%", chromeAmz.hudPills.first().rightText)

        // 4. Costco enforces Visa-only (Amex Gold skipped; Venture X 2x*1.3c=2.6% wins)
        val costcoExt = ext.copy(
            settings = mapOf(
                "card_amex_gold" to "true",
                "card_capital_one_venture_x" to "true",
                "card_amazon_prime_visa" to "false",
                "card_chase_sapphire_preferred" to "false",
                "card_chase_freedom_unlimited" to "false"
            )
        )
        val costco = runtime.runExtension(
            costcoExt,
            ScreenSnapshot(
                packageName = "com.costco.app.android",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(id = 0, text = "Checkout", bounds = ScreenBounds(0, 1800, 1080, 2000))
                )
            )
        )
        assertNull(costco.error)
        assertEquals(1, costco.hudPills.size)
        assertEquals("Venture X", costco.hudPills.first().leftText)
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
