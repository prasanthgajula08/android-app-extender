package com.appextender.app

import com.appextender.app.data.BuiltInExtensions
import com.appextender.app.model.ExtensionCatalogFile
import com.appextender.app.model.ExtensionManifest
import com.appextender.app.model.InstalledExtension
import com.appextender.app.model.ScreenBounds
import com.appextender.app.model.ScreenSnapshot
import com.appextender.app.model.SessionStats
import com.appextender.app.model.UiNodeSnapshot
import com.appextender.app.runtime.JsExtensionRuntime
import com.appextender.app.service.AppSessionTracker
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JsExtensionRuntimeTest {

    @Test
    fun builtInCatalog_containsOnlyDoomscrollSpeedometer() {
        assertEquals(listOf(BuiltInExtensions.DOOMSCROLL_ID), BuiltInExtensions.catalog.map { it.id })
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
        assertEquals("ring", calm.hudPills.first().progressStyle)
        assertEquals("", calm.hudPills.first().sublabel)
        assertEquals("2m 00s", calm.hudPills.first().leftText)
        assertEquals("8 sw", calm.hudPills.first().rightText)
        assertEquals("#10B981", calm.hudPills.first().accentColorHex)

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
        assertEquals("ring", warn.hudPills.first().progressStyle)
        assertEquals("", warn.hudPills.first().sublabel)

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
        assertEquals("ring", over.hudPills.first().progressStyle)
        assertEquals("", over.hudPills.first().sublabel)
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
        now += 100L
        tracker.onScrollEvent("com.twitter.android")
        now += 500L
        tracker.onScrollEvent("com.twitter.android")

        val snap1 = tracker.snapshot("com.twitter.android", "scroll")
        assertEquals(2, snap1.swipeCount)
        assertEquals(5L, snap1.elapsedSeconds)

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
        val tempFile = File.createTempFile("session_stats_test", ".json")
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
        val catalogFile = File("../extensions/catalog.json")
        assertTrue("Expected extensions/catalog.json to exist", catalogFile.exists())
        val json = Json { ignoreUnknownKeys = true }
        val parsed = json.decodeFromString<ExtensionCatalogFile>(catalogFile.readText())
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
        assertEquals(27, manifest.settingsSchema.count { it.key.startsWith("card_") })

        val ddCheckout = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.dd.doordash",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(id = 0, text = "Order Total $34.20", bounds = ScreenBounds(0, 400, 1080, 500)),
                    UiNodeSnapshot(
                        id = 1,
                        text = "Place Order",
                        isClickable = true,
                        className = "android.widget.Button",
                        bounds = ScreenBounds(0, 1900, 1080, 2100)
                    )
                )
            )
        )
        assertNull("Expected no error, got: ${ddCheckout.error}", ddCheckout.error)
        assertEquals(1, ddCheckout.hudPills.size)
        assertEquals("Amex Gold", ddCheckout.hudPills.first().leftText)
        assertEquals("4x · 6.0%", ddCheckout.hudPills.first().rightText)
        assertEquals("island", ddCheckout.hudPills.first().position)

        // Chrome showing Antigravity chat prose discussing checkout words -> MUST NOT trigger
        val antigravityWebChat = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.android.chrome",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        viewId = "com.android.chrome:id/url_bar",
                        text = "antigravity.example/chat",
                        bounds = ScreenBounds(0, 80, 1080, 160)
                    ),
                    UiNodeSnapshot(
                        id = 1,
                        text = "Detects checkout screens like Place Order, Order Total, Payment Method on amazon.com",
                        bounds = ScreenBounds(0, 400, 1080, 700)
                    )
                )
            )
        )
        assertNull(antigravityWebChat.error)
        assertEquals(0, antigravityWebChat.hudPills.size)

        // Chrome on an arbitrary non-checkout webpage mentioning checkout prose -> MUST NOT trigger
        val randomBlogProse = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.android.chrome",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        viewId = "com.android.chrome:id/url_bar",
                        text = "myblog.io/article",
                        bounds = ScreenBounds(0, 80, 1080, 160)
                    ),
                    UiNodeSnapshot(
                        id = 1,
                        text = "Best card at checkout when you see Place Order or Payment Method",
                        bounds = ScreenBounds(0, 400, 1080, 700)
                    )
                )
            )
        )
        assertNull(randomBlogProse.error)
        assertEquals(0, randomBlogProse.hudPills.size)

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

        val chromeAmz = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.android.chrome",
                screenWidth = 1080,
                screenHeight = 2400,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        viewId = "com.android.chrome:id/url_bar",
                        text = "amazon.com/gp/buy/spc",
                        bounds = ScreenBounds(0, 80, 1080, 160)
                    ),
                    UiNodeSnapshot(
                        id = 1,
                        text = "Place your order",
                        isClickable = true,
                        className = "android.widget.Button",
                        bounds = ScreenBounds(0, 1800, 1080, 2000)
                    )
                )
            )
        )
        assertNull(chromeAmz.error)
        assertEquals(1, chromeAmz.hudPills.size)
        assertEquals("Prime Visa", chromeAmz.hudPills.first().leftText)
        assertEquals("5%", chromeAmz.hudPills.first().rightText)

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
                    UiNodeSnapshot(
                        id = 0,
                        text = "Checkout",
                        isClickable = true,
                        className = "android.widget.Button",
                        bounds = ScreenBounds(0, 1800, 1080, 2000)
                    )
                )
            )
        )
        assertNull(costco.error)
        assertEquals(1, costco.hudPills.size)
        assertEquals("Venture X", costco.hudPills.first().leftText)
    }

    @Test
    fun remoteCatalog_youtubeShortsRemover_masksTabAndExitsShortsPlayer() {
        val catalogFile = File("../extensions/catalog.json")
        assertTrue(catalogFile.exists())
        val json = Json { ignoreUnknownKeys = true }
        val parsed = json.decodeFromString<ExtensionCatalogFile>(catalogFile.readText())
        val manifest = parsed.extensions.firstOrNull { it.id == "youtube-no-shorts" }
        assertNotNull("Expected youtube-no-shorts in catalog.json", manifest)

        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(manifest = manifest!!, enabled = true)

        // 1. On YouTube Home with bottom nav bar -> emits opaque mask over Shorts tab
        val homeRes = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                timestampMs = 5_000L,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 1,
                        text = "Home",
                        isClickable = true,
                        bounds = ScreenBounds(0, 2150, 216, 2320)
                    ),
                    UiNodeSnapshot(
                        id = 2,
                        text = "Shorts",
                        isClickable = true,
                        bounds = ScreenBounds(216, 2150, 432, 2320)
                    )
                )
            )
        )
        assertNull("Expected no error, got: ${homeRes.error}", homeRes.error)
        assertEquals(1, homeRes.tags.size)
        assertEquals("banned", homeRes.tags.first().style)
        assertEquals("#EF4444", homeRes.tags.first().badgeColorHex)
        assertEquals(216, homeRes.tags.first().bounds.left)
        assertEquals(0, homeRes.actions.size)

        // 2. Inside Shorts player with bottom bar visible -> clicks Home tab & flashes Dynamic Island
        val shortsWithBar = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                timestampMs = 10_000L,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        viewId = "com.google.android.youtube:id/reel_recycler",
                        bounds = ScreenBounds(0, 0, 1080, 2150)
                    ),
                    UiNodeSnapshot(
                        id = 1,
                        text = "Home",
                        isClickable = true,
                        bounds = ScreenBounds(0, 2150, 216, 2320)
                    ),
                    UiNodeSnapshot(
                        id = 2,
                        text = "Shorts",
                        isClickable = true,
                        bounds = ScreenBounds(216, 2150, 432, 2320)
                    )
                )
            )
        )
        assertNull(shortsWithBar.error)
        assertEquals(1, shortsWithBar.actions.size)
        assertEquals("click_bounds", shortsWithBar.actions.first().type)
        assertEquals("Home", shortsWithBar.actions.first().targetText)
        assertEquals(1, shortsWithBar.hudPills.size)
        assertEquals("Shorts Blocked", shortsWithBar.hudPills.first().leftText)

        // 3. Inside full-screen Shorts opened from Search (no bottom bar) -> calls global Back
        val shortsNoBar = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                timestampMs = 15_000L,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        viewId = "com.google.android.youtube:id/reel_watch_fragment",
                        bounds = ScreenBounds(0, 0, 1080, 2400)
                    )
                )
            )
        )
        assertNull(shortsNoBar.error)
        assertEquals(1, shortsNoBar.actions.size)
        assertEquals("back", shortsNoBar.actions.first().type)
    }

    @Test
    fun remoteCatalog_youtubeJumpAhead_clicksJumpAheadSkipsAdsAndTriggersOnSponsorCaption() {
        val catalogFile = File("../extensions/catalog.json")
        assertTrue(catalogFile.exists())
        val json = Json { ignoreUnknownKeys = true }
        val parsed = json.decodeFromString<ExtensionCatalogFile>(catalogFile.readText())
        val manifest = parsed.extensions.firstOrNull { it.id == "youtube-jump-ahead" }
        assertNotNull("Expected youtube-jump-ahead in catalog.json", manifest)

        val runtime = JsExtensionRuntime()
        val ext = InstalledExtension(manifest = manifest!!, enabled = true)

        // 1. "Jump ahead" pill visible -> emits click_bounds action + Dynamic Island pill
        val jumpRes = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                timestampMs = 10_000L,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        text = "Jump ahead",
                        viewId = "com.google.android.youtube:id/jump_ahead_button",
                        isClickable = true,
                        bounds = ScreenBounds(700, 620, 1020, 720)
                    )
                )
            )
        )
        assertNull("Expected no error, got: ${jumpRes.error}", jumpRes.error)
        assertEquals(1, jumpRes.actions.size)
        assertEquals("click_bounds", jumpRes.actions.first().type)
        assertEquals(860, jumpRes.actions.first().x)
        assertEquals(670, jumpRes.actions.first().y)
        assertEquals(1, jumpRes.hudPills.size)
        assertEquals("Jumped Ahead", jumpRes.hudPills.first().leftText)

        // 2. Immediate re-eval 500ms later -> cooldown prevents double-clicking same Jump ahead button
        val cooldownRes = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                timestampMs = 10_500L,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        text = "Jump ahead",
                        isClickable = true,
                        bounds = ScreenBounds(700, 620, 1020, 720)
                    )
                )
            )
        )
        assertEquals(0, cooldownRes.actions.size)

        // 3. Closed caption sponsor read -> emits double_tap on right side of video player
        val captionRes = runtime.runExtension(
            ext,
            ScreenSnapshot(
                packageName = "com.google.android.youtube",
                screenWidth = 1080,
                screenHeight = 2400,
                timestampMs = 40_000L,
                nodes = listOf(
                    UiNodeSnapshot(
                        id = 0,
                        viewId = "com.google.android.youtube:id/player_view",
                        bounds = ScreenBounds(0, 120, 1080, 740)
                    ),
                    UiNodeSnapshot(
                        id = 1,
                        viewId = "com.google.android.youtube:id/subtitle_view",
                        text = "Before we continue, this video is sponsored by Squarespace!",
                        isClickable = false,
                        bounds = ScreenBounds(80, 600, 1000, 700)
                    )
                )
            )
        )
        assertNull(captionRes.error)
        assertEquals(1, captionRes.actions.size)
        assertEquals("double_tap", captionRes.actions.first().type)
        assertTrue("Expected tap on right side of player", captionRes.actions.first().x > 700)
    }

    @Test
    fun sandbox_blocksActionsWithoutUiActPermission() {
        val runtime = JsExtensionRuntime()
        val noActExt = InstalledExtension(
            manifest = ExtensionManifest(
                id = "no-act-perm",
                name = "No Act",
                version = "1.0.0",
                description = "Missing ui.act",
                targetPackages = listOf("*"),
                permissions = listOf("ui.read"),
                script = "function onScreenUpdate(s) { ext.actions.tap(500, 500); }"
            )
        )
        val res = runtime.runExtension(noActExt, ScreenSnapshot("com.example.app", 1080, 2400))
        assertNull(res.error)
        assertEquals(0, res.actions.size)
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
        val result = runtime.runExtension(evil, ScreenSnapshot("com.example.app", 1080, 2400))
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
        val result = runtime.runExtension(evil, ScreenSnapshot("com.example.app", 1080, 2400))
        assertNotNull("Expected sandbox to reject java.lang.Runtime", result.error)
    }
}
