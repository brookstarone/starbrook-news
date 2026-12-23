package com.makrydensystems.news.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * StarBrook shapes -- ONE radius family (Build 51 uniform pass):
 * controls (buttons, fields) fully round, panels and photos 12dp,
 * sheets and dialogs 24dp. Story rows are hairlines with NO box and
 * no radius. Before Build 51 the Material shapes left extraSmall at
 * the 4dp framework default, so any component that did not set its
 * own shape (menus, default fields, dialogs) rendered with corners
 * nothing else in the app had -- a quiet source of "not uniformed".
 * Every Material slot is now set, so defaults match the system.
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
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
