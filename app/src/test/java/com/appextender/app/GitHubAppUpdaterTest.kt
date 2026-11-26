package com.appextender.app

import com.appextender.app.update.GitHubAppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubAppUpdaterTest {

    @Test
    fun isNewerVersion_comparesSemanticVersions() {
        assertTrue(GitHubAppUpdater.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(GitHubAppUpdater.isNewerVersion("v1.2.0", "1.1.9"))
        assertFalse(GitHubAppUpdater.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(GitHubAppUpdater.isNewerVersion("1.0.0", "1.0.2"))
    }

    @Test
    fun parseLatestReleaseJson_extractsApkAssetWhenNewer() {
        val updater = GitHubAppUpdater()
        val payload = """
            {
              "tag_name": "v1.0.1",
              "draft": false,
              "body": "Improved X heuristics",
              "assets": [
                {
                  "name": "AppExtender.apk",
                  "size": 4200000,
                  "browser_download_url": "https://example.com/AppExtender.apk"
                }
              ]
            }
        """.trimIndent()

        val info = updater.parseLatestReleaseJson(payload, "1.0.0")
        assertNotNull(info)
        assertEquals("v1.0.1", info?.tagName)
        assertEquals("https://example.com/AppExtender.apk", info?.downloadUrl)

        val same = updater.parseLatestReleaseJson(payload, "1.0.1")
        assertNull(same)
    }
}
