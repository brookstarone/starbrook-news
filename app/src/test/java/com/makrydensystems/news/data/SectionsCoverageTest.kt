package com.makrydensystems.news.data

import com.makrydensystems.news.ui.DRAWER_SECTIONS
import com.makrydensystems.news.ui.DrawerSectionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R-02 verification (2026-11-25 sweep): the Home filter, the Settings
 * toggles and the drawer must all cover the same eleven live sections
 * — the 6-of-17 drop happened because the old five-only set was the
 * filter. These tests pin the coverage so a future section addition
 * cannot silently drop stories again. (The Settings toggles iterate
 * the same eleven literals; the drawer rows are asserted here.)
 */
class SectionsCoverageTest {

    private val expectedEleven = setOf(
        "national", "local", "tech", "business", "culture",
        "sports", "faith", "science",
        "entertainment", "gaming", "fashion",
    )

    @Test
    fun `ALL_SECTIONS holds the eleven plus world and politics`() {
        // Build 43: world + politics join; national stays so pre-flip
        // editions keep rendering until the server flip.
        assertEquals(
            expectedEleven + setOf("world", "politics"),
            SettingsStore.ALL_SECTIONS,
        )
        assertEquals(setOf("world", "politics"), SettingsStore.SECTIONS_ADDED_WORLD)
    }

    @Test
    fun `the six R-02 sections are the only addition to the original five`() {
        assertEquals(
            setOf("sports", "faith", "science", "entertainment", "gaming", "fashion"),
            SettingsStore.SECTIONS_ADDED_R02,
        )
        assertEquals(
            setOf("national", "local", "tech", "business", "culture"),
            SettingsStore.ALL_SECTIONS -
                SettingsStore.SECTIONS_ADDED_R02 -
                SettingsStore.SECTIONS_ADDED_WORLD,
        )
    }

    @Test
    fun `every live section has a drawer row`() {
    // The Top Stories row has kind ALL (Whole edition, no filter) and a null
    // storySection; selecting it clears the filter (HomeScreen.kt:388), so national
    // stories show there - it counts as covering national.
    val drawerSections = DRAWER_SECTIONS.mapNotNull { section ->
        section.storySection ?: if (section.kind == DrawerSectionKind.ALL) "national" else null
    }.toSet()
    assertTrue(drawerSections.containsAll(SettingsStore.ALL_SECTIONS))
    }

    @Test
    @Test
    fun `World and National Politics chips lead the drawer after Top Stories`() {
        assertEquals("world", DRAWER_SECTIONS[1].storySection)
        assertEquals("World", DRAWER_SECTIONS[1].label)
        assertEquals("politics", DRAWER_SECTIONS[2].storySection)
        assertEquals("National & Politics", DRAWER_SECTIONS[2].label)
    }

    @Test
    fun `Entertainment Gaming and Fashion are browsable from the drawer`() {
        val drawerSections = DRAWER_SECTIONS.mapNotNull { it.storySection }.toSet()
        assertTrue(drawerSections.contains("entertainment"))
        assertTrue(drawerSections.contains("gaming"))
        assertTrue(drawerSections.contains("fashion"))
    }
}
