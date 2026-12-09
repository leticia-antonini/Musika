package dev.musika.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun comparesVersions() {
        assertTrue(UpdateRules.isNewer("v0.7.1", "0.7.0"))
        assertTrue(UpdateRules.isNewer("v0.10.0", "0.9.9"))
        assertTrue(UpdateRules.isNewer("v1.0", "0.99.99"))
        assertFalse(UpdateRules.isNewer("v0.7.1", "0.7.1"))
        assertFalse(UpdateRules.isNewer("v0.7.0", "0.7.1"))
        assertFalse(UpdateRules.isNewer("v0.7.0", "0.7.0.0"))
        assertFalse(UpdateRules.isNewer("nightly", "0.7.0"))
        assertEquals(listOf(0, 8, 0), UpdateRules.parseVersion("v0.8.0-beta.1"))
        assertNull(UpdateRules.parseVersion("v"))
    }

    /** Recorte da resposta real de https://api.github.com/repos/leticia-antonini/Musika/releases/latest. */
    @Test
    fun parsesGithubReleaseAndPicksApk() {
        val body = """
            {"url":"x","html_url":"https://github.com/leticia-antonini/Musika/releases/tag/v0.7.0",
             "tag_name":"v0.7.0","name":"v0.7.0","draft":false,"prerelease":false,
             "assets":[
               {"name":"outro.txt","size":3,"browser_download_url":"https://example.com/outro.txt"},
               {"name":"musika-v0.7.0.apk","size":17697081,"content_type":"application/vnd.android.package-archive",
                "browser_download_url":"https://github.com/leticia-antonini/Musika/releases/download/v0.7.0/musika-v0.7.0.apk"}]}
        """.trimIndent()
        val release = json.decodeFromString(GithubRelease.serializer(), body)
        assertEquals("v0.7.0", release.tagName)
        val apk = UpdateRules.pickApk(release)
        assertEquals("musika-v0.7.0.apk", apk?.name)
        assertEquals(17697081L, apk?.size)
    }
}
