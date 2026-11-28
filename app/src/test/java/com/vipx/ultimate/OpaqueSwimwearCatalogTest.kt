package com.vipx.ultimate

import org.junit.Assert.*
import org.junit.Test

class OpaqueSwimwearCatalogTest {
    @Test fun catalogOffersSeveralSwimwearCuts() {
        assertTrue(OpaqueSwimwearCatalog.presets.size >= 5)
        assertEquals(5, OpaqueSwimwearCatalog.presets.map { it.cut }.toSet().size)
    }

    @Test fun everyPresetIsFullyOpaque() {
        assertTrue(OpaqueSwimwearCatalog.presets.all { it.opacity == 1f })
        assertTrue(OpaqueSwimwearCatalog.presets.all { OpaqueSwimwearCatalog.validate(it) })
    }

    @Test fun everyPresetUsesOpaqueSwimwearRendererStyle() {
        assertTrue(OpaqueSwimwearCatalog.presets.all {
            it.renderStyle == SheerGarmentStyle.OPAQUE_SWIMWEAR
        })
    }

    @Test fun lookupFindsPreset() {
        assertEquals(
            SwimwearCut.ONE_PIECE,
            OpaqueSwimwearCatalog.byId("one_piece_black")?.cut
        )
    }
}
