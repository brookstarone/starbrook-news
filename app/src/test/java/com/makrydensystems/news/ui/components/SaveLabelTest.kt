package com.makrydensystems.news.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Build 44 web parity: signed-out saves are device saves, labelled so. */
class SaveLabelTest {

    @Test
    fun `card labels`() {
        assertEquals("Save on this device", saveButtonLabel(isSaved = false, signedIn = false))
        assertEquals("Save to Shelf", saveButtonLabel(isSaved = false, signedIn = true))
        assertEquals("Saved on this device", saveButtonLabel(isSaved = true, signedIn = false))
        assertEquals("Saved to Shelf", saveButtonLabel(isSaved = true, signedIn = true))
    }

    @Test
    fun `reader labels`() {
        assertEquals("☆ Save on this device", readerSaveButtonLabel(isSaved = false, signedIn = false))
        assertEquals("☆ Save to your Shelf", readerSaveButtonLabel(isSaved = false, signedIn = true))
        assertEquals("★ Saved on this device only", readerSaveButtonLabel(isSaved = true, signedIn = false))
        assertEquals("★ Saved to your Shelf", readerSaveButtonLabel(isSaved = true, signedIn = true))
    }
}
