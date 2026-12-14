package com.makrydensystems.news.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * StarBrook shapes. Premium parity (2026-12-14, Build 46): story
 * rows are hairlines with NO box and no radius (web premium .card);
 * the radii below remain only for true panels/dialogs (12dp), form
 * fields and primary buttons (fully round, web form shape), and
 * photos (12dp, web premium card img).
 */
object StarBrookShapes {
    val card = RoundedCornerShape(12.dp)
    val chip = RoundedCornerShape(999.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 0.dp, bottomEnd = 0.dp)

    /** Top corners only — for a 16:9 image flush above panel text. */
    val cardTop = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)

    /** Smaller panel radius — same calm 12dp as [card]. */
    val cardSmall = RoundedCornerShape(12.dp)

    /** Photo radius (web premium: 12px on card images). */
    val cardImage = RoundedCornerShape(12.dp)
}

/** Material shapes wired from the StarBrook radii. */
val StarBrookMaterialShapes = Shapes(
    small = RoundedCornerShape(999.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
