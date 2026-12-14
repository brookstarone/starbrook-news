package com.makrydensystems.news.data

import com.makrydensystems.news.data.model.Story
import com.makrydensystems.news.ui.DrawerSectionKind
import com.makrydensystems.news.ui.drawerSectionsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Build 43 (2026-12-13) World / National & Politics parity:
 * stored-set migration (national-off carries to both new rows),
 * unknown section ids always render, and unknown sections get a
 * generic strip chip instead of silently dropping.
 */
class WorldSectionsTest {

    private val eleven = setOf(
        "national", "local", "tech", "business", "culture",
        "sports", "faith", "science",
        "entertainment", "gaming", "fashion",
    )

    @Test
    fun `stored eleven with national on gains world and politics`() {
        val migrated = SettingsStore.migratedSectionSet(
            eleven, r02Migrated = true, worldMigrated = false,
        )
        assertEquals(eleven + setOf("world", "politics"), migrated)
    }

    @Test
    fun `stored set with national off does not gain world or politics`() {
        val migrated = SettingsStore.migratedSectionSet(
            eleven - "national", r02Migrated = true, worldMigrated = false,
        )
        assertFalse(migrated.contains("world"))
        assertFalse(migrated.contains("politics"))
    }

    @Test
    fun `pre R-02 stored five gains six then world and politics`() {
        val five = setOf("national", "local", "tech", "business", "culture")
        val migrated = SettingsStore.migratedSectionSet(
            five, r02Migrated = false, worldMigrated = false,
        )
        assertEquals(SettingsStore.ALL_SECTIONS, migrated)
    }

    @Test
    fun `after world migration the stored set is respected exactly`() {
        val stored = eleven - "world" + "politics"
        val migrated = SettingsStore.migratedSectionSet(
            stored, r02Migrated = true, worldMigrated = true,
        )
        assertEquals(stored, migrated)
    }

    @Test
    fun `world and politics stories show when enabled`() {
        val enabled = SettingsStore.ALL_SECTIONS
        assertTrue(SettingsStore.storySectionVisible("world", enabled, null))
        assertTrue(SettingsStore.storySectionVisible("politics", enabled, null))
        assertTrue(SettingsStore.storySectionVisible("national", enabled, null))
    }

    @Test
    fun `known section toggled off hides unless it is the active chip`() {
        val enabled = SettingsStore.ALL_SECTIONS - "world"
        assertFalse(SettingsStore.storySectionVisible("world", enabled, null))
        assertTrue(SettingsStore.storySectionVisible("world", enabled, "world"))
    }

    @Test
    fun `unknown section ids always show and get a generic chip`() {
        val enabled = emptySet<String>()
        assertTrue(SettingsStore.storySectionVisible("podcasts", enabled, null))
        assertTrue(SettingsStore.storySectionVisible("", enabled, null))
        val story = Story(
            title = "A podcast story",
            source = "Example",
            link = "https://example.com/podcast1",
            published = 0L,
            section = "podcasts",
        )
        val chips = drawerSectionsFor(listOf(story))
        val extra = chips.last()
        assertEquals("podcasts", extra.storySection)
        assertEquals("Podcasts", extra.label)
        assertEquals(DrawerSectionKind.STORIES, extra.kind)
    }

    @Test
    fun `known sections add no duplicate chips`() {
        val story = Story(
            title = "A world story",
            source = "Example",
            link = "https://example.com/world1",
            published = 0L,
            section = "world",
        )
        val chips = drawerSectionsFor(listOf(story))
        assertEquals(1, chips.count { it.storySection == "world" })
        assertEquals(1, chips.count { it.storySection == "politics" })
    }
}
