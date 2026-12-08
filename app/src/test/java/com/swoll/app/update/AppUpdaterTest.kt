package com.swoll.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test fun newerPatchIsNewer() = assertTrue(AppUpdater.isNewer("v0.2.2", "0.2.1"))

    @Test fun comparesNumericallyNotAsText() = assertTrue(AppUpdater.isNewer("0.10.0", "0.9.0"))

    @Test fun sameVersionIsNotNewer() = assertFalse(AppUpdater.isNewer("v0.2.1", "0.2.1"))

    @Test fun olderIsNotNewer() = assertFalse(AppUpdater.isNewer("0.2.0", "0.2.1"))

    @Test fun missingPartCountsAsZero() = assertFalse(AppUpdater.isNewer("0.3", "0.3.0"))

    @Test fun parsesTagAndApkAsset() {
        val body = """{"tag_name":"v0.3.0","assets":[
            {"name":"notes.txt","browser_download_url":"https://x/notes.txt"},
            {"name":"swoll-v0.3.0.apk","browser_download_url":"https://x/swoll-v0.3.0.apk"}]}"""
        assertEquals(Release("0.3.0", "https://x/swoll-v0.3.0.apk"), AppUpdater.parseLatest(body))
    }

    @Test fun releaseWithoutApkIsIgnored() =
        assertNull(AppUpdater.parseLatest("""{"tag_name":"v0.3.0","assets":[]}"""))
}
