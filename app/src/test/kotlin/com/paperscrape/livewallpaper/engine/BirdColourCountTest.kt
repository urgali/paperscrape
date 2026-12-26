package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **The birds' colours the readers keep are as many as every theme starts with**: [BIRD_COLOUR_COUNT] is what a read keeps
 * (`keptWithinItsControls`), while the store reads as many as the theme's starting customization has and the page shows a
 * row for each. A theme or a default with another number would have its colours cut or padded by every read.
 */
class BirdColourCountTest {

    @Test
    fun `the factory customization and every built-in theme's start with the birds' colour count`() {
        assertEquals("the factory customization", BIRD_COLOUR_COUNT, SceneCustomization.DEFAULT.birds.colors.size)
        for (theme in ThemeCatalog.ALL) {
            assertEquals(theme.id, BIRD_COLOUR_COUNT, defaultCustomizationFor(theme.id).birds.colors.size)
        }
    }
}
