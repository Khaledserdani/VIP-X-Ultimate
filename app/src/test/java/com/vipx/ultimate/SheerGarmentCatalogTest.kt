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
        assertTrue(SheerGarmentCatalog.adultPresets.all { it.id.startsWith("adult_") })
        assertTrue(SheerGarmentCatalog.adultPresets.filter { it.lining != LiningCoverage.CONTOURED_OPAQUE_INSERTS }
            .all { SheerGarmentCatalog.validateForPreview(it) })
        assertTrue(SheerGarmentCatalog.adultPresets.filter { it.lining == LiningCoverage.CONTOURED_OPAQUE_INSERTS }
            .none { SheerGarmentCatalog.validateForPreview(it) })
        assertEquals(3, SheerGarmentCatalog.adultPresets.map { it.id }.distinct().size)
        assertTrue(SheerGarmentCatalog.adultPresets.any { it.id == "adult_swim_sport" && it.lining == LiningCoverage.CONTOURED_OPAQUE_INSERTS })
        assertTrue(SheerGarmentCatalog.adultPresets.any { it.id == "adult_evening_lace" && it.lining == LiningCoverage.CONTOURED_OPAQUE_INSERTS })
        assertTrue(SheerGarmentCatalog.adultPresets.none { it.id in SheerGarmentCatalog.presets.map { normal -> normal.id } })
    }

    @Test fun age21CollectionExtendsAdultCollectionWithDistinctFullyLinedDesigns() {
        assertTrue(SheerGarmentCatalog.age21Presets.size > SheerGarmentCatalog.adultPresets.size)
        assertTrue(SheerGarmentCatalog.age21Presets.filter { it.lining != LiningCoverage.CONTOURED_OPAQUE_INSERTS }
            .all { SheerGarmentCatalog.validateForPreview(it) })
        assertTrue(SheerGarmentCatalog.age21Presets.any { it.id == "21_couture_drape" })
        assertTrue(SheerGarmentCatalog.age21Presets.any { it.id == "21_evening_satin" })
    }

    @Test fun catalogLookupReturnsMatchingPreset() {
        val preset = SheerGarmentCatalog.byId("lace_sleeve")
        assertNotNull(preset)
        assertEquals(LiningCoverage.OPAQUE_BODY_WITH_SHEER_SLEEVES, preset!!.lining)
    }
    @Test fun fullOpaqueCoverageCreatesSeparateLiningMeshes() {
        val outer = TriangleMesh3D(
            listOf(Vec3(0.0, 0.0, 0.0), Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0)),
            listOf(intArrayOf(0, 1, 2)),
            "garment-cloth-front",
            estimatedGeometry = true
        )
        val result = GarmentLiningGeometry.apply(listOf(outer), LiningCoverage.FULL_OPAQUE)
        assertEquals(2, result.size)
        assertEquals("lining-garment-cloth-front", result.first().sourceBone)
        assertEquals("garment-cloth-front", result.last().sourceBone)
    }

    @Test fun sheerSleeveCoverageLeavesArmMeshesWithoutOpaqueLining() {
        val torso = TriangleMesh3D(
            listOf(Vec3(0.0, 0.0, 0.0), Vec3(1.0, 0.0, 0.0), Vec3(0.0, 1.0, 0.0)),
            listOf(intArrayOf(0, 1, 2)),
            "garment-cloth-front",
            estimatedGeometry = true
        )
        val sleeve = torso.copy(sourceBone = "garment-cloth-leftUpperArm")
        val result = GarmentLiningGeometry.apply(
            listOf(torso, sleeve),
            LiningCoverage.OPAQUE_BODY_WITH_SHEER_SLEEVES
        )
        assertTrue(result.any { it.sourceBone == "lining-garment-cloth-front" })
        assertFalse(result.any { it.sourceBone == "lining-garment-cloth-leftUpperArm" })
        assertTrue(result.any { it.sourceBone == "garment-cloth-leftUpperArm" })
    }

    @Test fun contouredInsertCoverageIsNotClaimedAsImplemented() {
        assertFalse(GarmentLiningGeometry.isImplemented(LiningCoverage.CONTOURED_OPAQUE_INSERTS))
        assertTrue(GarmentLiningGeometry.apply(emptyList(), LiningCoverage.CONTOURED_OPAQUE_INSERTS).isEmpty())
    }

}
