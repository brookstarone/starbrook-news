package com.makrydensystems.news.ui.components

/**
 * Save-button wording, web parity (Build 44, Dec 14 video). On the web
 * a signed-out save is labelled "Saved on this device" — the account
 * Shelf is only claimed once the reader is signed in and the save can
 * sync. The app saved locally either way but always said "Saved to
 * Shelf", promising an account save that had not happened. One pure
 * decision for every save control (cards + reader), unit-tested.
 */
internal fun saveButtonLabel(isSaved: Boolean, signedIn: Boolean): String = when {
    isSaved && signedIn -> "Saved to Shelf"
    isSaved -> "Saved on this device"
    signedIn -> "Save to Shelf"
    else -> "Save on this device"
}

/** Reader variant: same decision, the reader's star + "your Shelf" voice. */
internal fun readerSaveButtonLabel(isSaved: Boolean, signedIn: Boolean): String = when {
    isSaved && signedIn -> "\u2605 Saved to your Shelf"
    isSaved -> "\u2605 Saved on this device only"
    signedIn -> "\u2606 Save to your Shelf"
    else -> "\u2606 Save on this device"
}
