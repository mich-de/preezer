package it.michde.preezer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {

    private val releaseJson = """
        {
          "tag_name": "v1.5.0",
          "name": "Preezer 1.5.0",
          "body": "Novita della versione",
          "draft": false,
          "prerelease": false,
          "html_url": "https://github.com/mich-de/preezer/releases/tag/v1.5.0",
          "assets": [
            {"id": 1, "name": "preezer-1.5.0-debug.apk", "browser_download_url": "https://example.invalid/debug.apk", "size": 100},
            {"id": 2, "name": "preezer-1.5.0-release.apk", "browser_download_url": "https://example.invalid/release.apk", "size": 200}
          ]
        }
    """.trimIndent()

    @Test
    fun parseVersionHandlesPrefixAndSuffix() {
        assertEquals(listOf(1, 4, 0), UpdateChecker.parseVersion("v1.4.0"))
        assertEquals(listOf(2, 0), UpdateChecker.parseVersion("2.0-beta1"))
        assertEquals(emptyList<Int>(), UpdateChecker.parseVersion("nightly"))
    }

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(UpdateChecker.isNewer("v1.4.0", "1.3.1"))
        assertTrue(UpdateChecker.isNewer("1.10.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewer("2.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("v1.3.1", "1.3.1"))
        assertFalse(UpdateChecker.isNewer("1.3.0", "1.3.1"))
        assertFalse(UpdateChecker.isNewer("non-un-tag", "1.3.1"))
    }

    @Test
    fun picksReleaseApkAndBuildsUpdate() {
        val release = UpdateChecker.parseRelease(releaseJson)!!
        val apk = UpdateChecker.pickApk(release.assets)!!
        assertEquals("preezer-1.5.0-release.apk", apk.name)

        val update = UpdateChecker.availableFrom(release, "1.4.0")!!
        assertEquals("1.5.0", update.version)
        assertEquals(2L, update.assetId)
        assertEquals("https://example.invalid/release.apk", update.downloadUrl)
    }

    @Test
    fun ignoresSameOlderDraftAndPrerelease() {
        val release = UpdateChecker.parseRelease(releaseJson)!!
        assertNull(UpdateChecker.availableFrom(release, "1.5.0"))
        assertNull(UpdateChecker.availableFrom(release, "1.6.0"))
        assertNull(UpdateChecker.availableFrom(release.copy(draft = true), "1.4.0"))
        assertNull(UpdateChecker.availableFrom(release.copy(prerelease = true), "1.4.0"))
        assertNull(UpdateChecker.availableFrom(release.copy(assets = emptyList()), "1.4.0"))
    }

    @Test
    fun apkFileNameIsSanitized() {
        assertEquals("preezer-1.5.0.apk", UpdateChecker.apkFileName("1.5.0"))
        assertEquals("preezer-1.5.0-rc_1.apk", UpdateChecker.apkFileName("1.5.0-rc/1"))
    }
}
