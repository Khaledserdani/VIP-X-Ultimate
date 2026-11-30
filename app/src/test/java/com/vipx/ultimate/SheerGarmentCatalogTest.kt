package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class SheerGarmentCatalogTest {
    @Test fun catalogContainsModernStylesAndColorChoices() {
        assertTrue(SheerGarmentCatalog.presets.size >= 5)
        assertTrue(ModernGarmentColor.values().size >= 10)
        assertEquals(
            setOf(
                SheerGarmentStyle.CHIFFON_OVERLAY,
                SheerGarmentStyle.TULLE_LAYERED,
                SheerGarmentStyle.LACE_OVERLAY,
                SheerGarmentStyle.ORGANZA_LAYER,
                SheerGarmentStyle.MESH_PANEL
            ),
            SheerGarmentCatalog.presets.map { it.style }.toSet()
        )
    }

    @Test fun everySheerPresetUsesOpaqueLiningCoverage() {
        assertTrue(SheerGarmentCatalog.presets.all {
            SheerGarmentCatalog.validateForPreview(it)
        })
    }

    @Test fun adultCollectionIsSeparateAndUsesIntegratedPatternLining() {
        assertEquals(3, SheerGarmentCatalog.adultPresets.size)
        assertTrue(SheerGarmentCatalog.adultPresets.all {
            it.id.startsWith("adult_") && SheerGarmentCatalog.validateForPreview(it)
        })
        assertEquals(3, SheerGarmentCatalog.adultPresets.map { it.id }.distinct().size)
        assertTrue(SheerGarmentCatalog.adultPresets.any { it.id == "adult_swim_sport" && it.lining == LiningCoverage.CONTOURED_OPAQUE_INSERTS })
        assertTrue(SheerGarmentCatalog.adultPresets.any { it.id == "adult_evening_lace" && it.lining == LiningCoverage.CONTOURED_OPAQUE_INSERTS })
        assertTrue(SheerGarmentCatalog.adultPresets.none { it.id in SheerGarmentCatalog.presets.map { normal -> normal.id } })
    }

    @Test fun age21CollectionExtendsAdultCollectionWithDistinctFullyLinedDesigns() {
        assertTrue(SheerGarmentCatalog.age21Presets.size > SheerGarmentCatalog.adultPresets.size)
        assertTrue(SheerGarmentCatalog.age21Presets.all { SheerGarmentCatalog.validateForPreview(it) })
        assertTrue(SheerGarmentCatalog.age21Presets.any { it.id == "21_couture_drape" })
        assertTrue(SheerGarmentCatalog.age21Presets.any { it.id == "21_evening_satin" })
    }

    @Test fun catalogLookupReturnsMatchingPreset() {
        val preset = SheerGarmentCatalog.byId("lace_sleeve")
        assertNotNull(preset)
        assertEquals(LiningCoverage.OPAQUE_BODY_WITH_SHEER_SLEEVES, preset!!.lining)
    }
}
