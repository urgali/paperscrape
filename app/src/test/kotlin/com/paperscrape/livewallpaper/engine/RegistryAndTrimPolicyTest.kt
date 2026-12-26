package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One change of the saved themes is one rebuild.
 */
class RegistryAndTrimPolicyTest {

    // ------------------------------------------------------------------ the saved themes' generation

    /**
     * Two collectors of the store's flow publish one write twice, as two equal documents read apart: the engine
     * collects it and so does the settings screen, and the two coexist whenever a user edits a theme with the picker's
     * preview behind them. The renderer builds its object renderer again when the generation moves (`PaperRenderer`), so
     * the second document, equal and not the same object, must not move it.
     */
    @Test
    fun `publishing the same data twice is one generation`() {
        try {
            CustomThemeRegistry.update(sunsetOverride())
            val after = CustomThemeRegistry.generation()
            CustomThemeRegistry.update(sunsetOverride())
            assertEquals("equal data must not bump the generation", after, CustomThemeRegistry.generation())
        } finally {
            CustomThemeRegistry.update(CustomThemeData.EMPTY)
        }
    }

    /** A document overriding Sunset with its own theme and street, built anew at each call. */
    private fun sunsetOverride(): CustomThemeData {
        val theme = ThemeCatalog.byId("sunset")
        val entry = CustomThemeEntry(
            id = "sunset",
            name = theme.displayName,
            theme = theme,
            layout = SceneObjectCatalog.layoutFor("sunset", theme.accentColor),
            customization = defaultCustomizationFor("sunset"),
        )
        return CustomThemeData(overrides = mapOf("sunset" to entry), customThemes = emptyList())
    }

    @Test
    fun `publishing different data does bump the generation`() {
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
        val before = CustomThemeRegistry.generation()
        CustomThemeRegistry.update(sunsetOverride())
        assertTrue("a real change must be seen", CustomThemeRegistry.generation() > before)
        // And the new data must actually be published, not just counted.
        assertNotNull("the published override must be held", CustomThemeRegistry.overrideThemeFor("sunset"))
        CustomThemeRegistry.update(CustomThemeData.EMPTY)
    }
}
