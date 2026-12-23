package com.makrydensystems.news.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lane B Build 51: a manifest that decoded but names no build is a
 * failed check, never "you're up to date". (The live manifest at
 * media.starbrooknews.com/app-update.json was verified 2026-12-23:
 * HTTP 200, versionCode 91, https apkUrl — the "Couldn't check"
 * failure was the blocking fetch running on the main thread, fixed
 * by fetching on Dispatchers.IO in AppUpdateChecker.)
 */
class UpdaterManifestTest {

    @Test
    fun liveShapedManifestIsUsable() {
        assertTrue(
            isUsableManifest(
                AppUpdateManifest(
                    versionCode = 91,
                    versionName = "Build 47",
                    apkUrl = "https://media.starbrooknews.com/app/starbrook-news-debug.apk",
                ),
            ),
        )
    }

    @Test
    fun emptyOrErrorManifestIsNotUsable() {
        assertFalse(isUsableManifest(AppUpdateManifest()))
        assertFalse(
            isUsableManifest(AppUpdateManifest(versionCode = 0, apkUrl = "https://x/y.apk")),
        )
    }

    @Test
    fun missingOrInsecureDownloadUrlIsNotUsable() {
        assertFalse(isUsableManifest(AppUpdateManifest(versionCode = 92, apkUrl = "")))
        assertFalse(
            isUsableManifest(
                AppUpdateManifest(versionCode = 92, apkUrl = "http://x/y.apk"),
            ),
        )
    }
}
