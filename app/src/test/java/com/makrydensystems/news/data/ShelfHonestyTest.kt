package com.makrydensystems.news.data

import com.makrydensystems.news.ui.components.shelfSaveLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Lane B Shelf/save honesty (2026-12-14 video defects).
 *
 * The AP Taiwan story sat in shelf_items twice with two url_hashes:
 * the web hashed the raw URL (…?utm_source=flipboard&amp;utm_content=…)
 * while the app stripped utm_source but kept "amp;utm_content" as a
 * key, hashing a third form. Canonical identity must collapse every
 * form to one story, and the save label must name where the story
 * lives (Shelf account vs this device only).
 *
 * JVM-only pure functions. Written for the batch build; not executed
 * in the lane (no Kotlin toolchain on the VM, CI is build-only —
 * same status as ShelfSyncTest).
 */
class ShelfHonestyTest {

    private val taiwanEscaped =
        "https://apnews.com/article/taiwan-china-trump-xi-meeting-shenzhen-apec-" +
            "eb211c849fa45cf3ddaa54102412a423?utm_source=flipboard&amp;" +
            "utm_content=AssociatedPress%2Fmagazine%2FAsia"
    private val taiwanClean =
        "https://apnews.com/article/taiwan-china-trump-xi-meeting-shenzhen-apec-" +
            "eb211c849fa45cf3ddaa54102412a423"

    @Test
    fun taiwanEscapedUrlCanonicalizesToCleanStory() {
        assertEquals(taiwanClean, NewsLinks.canonicalShelfUrl(taiwanEscaped))
    }

    @Test
    fun taiwanAmpAndPlainFormsAreOneStory() {
        assertEquals(
            NewsLinks.canonicalShelfUrl(taiwanEscaped),
            NewsLinks.canonicalShelfUrl(taiwanEscaped.replace("&amp;", "&")),
        )
        assertEquals(
            PortalRepository.urlHash(taiwanEscaped),
            PortalRepository.urlHash(taiwanClean),
        )
    }

    @Test
    fun legacyRawHashStillRecognizedForDeletes() {
        // The pre-lane-B web row's hash: SHA-1 of the raw URL.
        assertEquals(
            "f7ca26e5cbeb550df09babb61b4d67a6a30bc746",
            PortalRepository.rawUrlHash(taiwanEscaped),
        )
        assertNotEquals(
            PortalRepository.rawUrlHash(taiwanEscaped),
            PortalRepository.urlHash(taiwanEscaped),
        )
    }

    @Test
    fun readLinksOnBothDomainsCollapse() {
        assertEquals(
            NewsLinks.canonicalShelfUrl("https://starbrooknews.com/read?original=x"),
            NewsLinks.canonicalShelfUrl("https://makrydensystems.com/news/read?original=x"),
        )
    }

    @Test
    fun nonTrackingParamsSurviveCanonicalization() {
        assertEquals(
            "https://example.com/s?id=7",
            NewsLinks.canonicalShelfUrl("https://example.com/s?id=7&utm_source=x"),
        )
    }

    @Test
    fun saveLabelNamesTheDestination() {
        assertEquals("Saved to Shelf", shelfSaveLabel(isSaved = true, signedIn = true))
        assertEquals("Saved on this device", shelfSaveLabel(isSaved = true, signedIn = false))
        assertEquals("Save to Shelf", shelfSaveLabel(isSaved = false, signedIn = true))
        assertEquals("Save on this device", shelfSaveLabel(isSaved = false, signedIn = false))
    }
}
