package com.makrydensystems.news.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirror of tests/test_detector_regressions.mjs (web detector). */
class CadeShieldDetectorTest {

    private fun bytesVerdict(text: String) =
        CadeShieldDetector.verdict(CadeShieldDetector.scanBytes(text.toByteArray(Charsets.ISO_8859_1)))

    @Test fun imageNumberXmpDoesNotFlag() {
        assertFalse(bytesVerdict("<xmp:ImageNumber>42</xmp:ImageNumber>").badges)
    }

    @Test fun spanishImagenDoesNotFlag() {
        assertFalse(
            CadeShieldDetector.verdict(
                CadeShieldDetector.scanContext(caption = "imagen de la ciudad"),
            ).badges,
        )
    }

    @Test fun googleImagenXmpIsStrong() {
        assertTrue(bytesVerdict("<xmp:CreatorTool>Google Imagen 4</xmp:CreatorTool>").badges)
    }

    @Test fun midjourneyXmpIsStrong() {
        assertTrue(bytesVerdict("<xmp:CreatorTool>Midjourney</xmp:CreatorTool>").badges)
    }

    @Test fun cameraBytesAreClean() {
        assertFalse(bytesVerdict("Exif Canon EOS R5").badges)
    }

    @Test fun madeWithAiCaptionIsStrong() {
        assertTrue(
            CadeShieldDetector.verdict(
                CadeShieldDetector.scanContext(caption = "Made with AI"),
            ).badges,
        )
    }

    @Test fun filenameHintAloneNeverBadges() {
        val v = CadeShieldDetector.verdict(
            CadeShieldDetector.scanContext(url = "https://example.com/ai-image.jpg"),
        )
        assertFalse(v.badges)
    }
}
