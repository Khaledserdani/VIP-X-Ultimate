package com.vipx.ultimate

/** Fashion metadata for sheer-look garments. Only coverage modes with generated lining meshes are reported as preview-ready. */
internal enum class SheerGarmentStyle {
    CHIFFON_OVERLAY,
    TULLE_LAYERED,
    LACE_OVERLAY,
    ORGANZA_LAYER,
    MESH_PANEL
}

internal enum class ModernGarmentColor(val hex: String) {
    BLACK("#171717"),
    WHITE("#FFFFFF"),
    IVORY("#F3EBDD"),
    CHAMPAGNE("#D8C1A0"),
    DUSTY_ROSE("#C98F98"),
    BURGUNDY("#6E1835"),
    EMERALD("#08745B"),
    SAPPHIRE("#174A82"),
    LAVENDER("#A99ACB"),
    POWDER_BLUE("#A9C9DA"),
    SILVER_GREY("#AEB4BC"),
    MOCHA("#80604D"),
    TERRACOTTA("#B9654B")
}

internal enum class LiningCoverage {
    FULL_OPAQUE,
    OPAQUE_BODY_WITH_SHEER_SLEEVES,
    OPAQUE_BASE_WITH_SHEER_OUTER_LAYER,
    CONTOURED_OPAQUE_INSERTS
}

internal data class SheerGarmentPreset(
    val id: String,
    val displayNameArabic: String,
    val style: SheerGarmentStyle,
    val color: ModernGarmentColor,
    val lining: LiningCoverage,
    val modernCut: String,
    val suitableMotion: Set<String>
) {
    init {
        require(id.isNotBlank() && displayNameArabic.isNotBlank())
        require(modernCut.isNotBlank())
        require(suitableMotion.isNotEmpty())
    }
}

/**
 * Creates a separate opaque base surface from the existing tracked garment mesh.
 * The source mesh remains the translucent outer fabric. Contoured inserts are
 * intentionally not synthesized: they need garment-pattern-specific geometry.
 */
internal object GarmentLiningGeometry {
    fun apply(meshes: List<TriangleMesh3D>, coverage: LiningCoverage): List<TriangleMesh3D> {
        val lining = meshes.mapNotNull { mesh ->
            if (mesh.sourceBone.startsWith("occluder-")) return@mapNotNull null
            // Strip the garment prefixes before matching anatomical bone names.
            // A raw contains("arm") also matches the word "garment", which would
            // incorrectly classify every garment panel (including the torso) as a sleeve.
            val boneName = mesh.sourceBone
                .removePrefix("lining-")
                .removePrefix("garment-cloth-")
                .removePrefix("garment-joint-")
                .removePrefix("garment-")
                .lowercase()
            val isSleeve = boneName in setOf(
                "leftupperarm", "leftforearm", "rightupperarm", "rightforearm",
                "leftshoulder", "rightshoulder", "leftelbow", "rightelbow",
                "leftwrist", "rightwrist"
            )
            val include = when (coverage) {
                LiningCoverage.FULL_OPAQUE,
                LiningCoverage.OPAQUE_BASE_WITH_SHEER_OUTER_LAYER -> true
                LiningCoverage.OPAQUE_BODY_WITH_SHEER_SLEEVES -> !isSleeve
                LiningCoverage.CONTOURED_OPAQUE_INSERTS -> false
            }
            if (include) mesh.copy(sourceBone = "lining-" + mesh.sourceBone) else null
        }
        // Draw the opaque base first; the original translucent fabric is drawn over it.
        return lining + meshes
    }

    fun isImplemented(coverage: LiningCoverage): Boolean =
        coverage != LiningCoverage.CONTOURED_OPAQUE_INSERTS
}

internal object SheerGarmentCatalog {
    val presets = listOf(
        SheerGarmentPreset(
            "chiffon_abaya", "عباءة شيفون بطبقة خارجية انسيابية",
            SheerGarmentStyle.CHIFFON_OVERLAY, ModernGarmentColor.CHAMPAGNE,
            LiningCoverage.OPAQUE_BASE_WITH_SHEER_OUTER_LAYER,
            "قصة مستقيمة واسعة مع أكمام منسدلة",
            setOf("walk", "turn", "sit", "raise_arms")
        ),
        SheerGarmentPreset(
            "tulle_evening", "فستان سهرة بطبقات تول",
            SheerGarmentStyle.TULLE_LAYERED, ModernGarmentColor.BURGUNDY,
            LiningCoverage.FULL_OPAQUE,
            "قصة A بطبقات خفيفة فوق بطانة كاملة",
            setOf("walk", "turn", "sit")
        ),
        SheerGarmentPreset(
            "lace_sleeve", "قميص دانتيل بأكمام شفافة المظهر",
            SheerGarmentStyle.LACE_OVERLAY, ModernGarmentColor.IVORY,
            LiningCoverage.OPAQUE_BODY_WITH_SHEER_SLEEVES,
            "قصة عصرية مريحة مع جسم مبطن وأكمام دانتيل",
            setOf("walk", "turn", "raise_arms")
        ),
        SheerGarmentPreset(
            "organza_jacket", "سترة أورغانزا بطبقة مزدوجة",
            SheerGarmentStyle.ORGANZA_LAYER, ModernGarmentColor.EMERALD,
            LiningCoverage.OPAQUE_BASE_WITH_SHEER_OUTER_LAYER,
            "سترة قصيرة واسعة بحواف هندسية",
            setOf("walk", "turn", "raise_arms")
        ),
        SheerGarmentPreset(
            "mesh_sport", "قطعة رياضية شبكية ببطانة كاملة",
            SheerGarmentStyle.MESH_PANEL, ModernGarmentColor.BLACK,
            LiningCoverage.FULL_OPAQUE,
            "قصّة رياضية مرنة مع ألواح شبكية فوق البطانة",
            setOf("walk", "turn", "sit", "raise_arms")
        )
    )

    /**
     * Separate +18 fashion collection. These are adult fashion presets only;
     * every option keeps opaque lining and uses the existing tracked garment
     * surface. They change the selected fabric/color treatment, not body shape.
     */
    val adultPresets = listOf(
        SheerGarmentPreset(
            "adult_evening_lace", "فستان سهرة دانتيل مبطن",
            SheerGarmentStyle.LACE_OVERLAY, ModernGarmentColor.BURGUNDY,
            LiningCoverage.CONTOURED_OPAQUE_INSERTS,
            "قصة سهرة دانتيل مع إدخالات بطانة معتمة محددة ومندمجة في الباترون، وتفاصيل دانتيل خارجها",
            setOf("walk", "turn", "sit", "raise_arms")
        ),
        SheerGarmentPreset(
            "adult_swim_sport", "لباس سباحة رياضي مبطن",
            SheerGarmentStyle.MESH_PANEL, ModernGarmentColor.SAPPHIRE,
            LiningCoverage.CONTOURED_OPAQUE_INSERTS,
            "قصة سباحة عصرية بألواح بطانة معتمة مدمجة ومحددة عند مناطق التغطية، مع جوانب شبكية زخرفية",
            setOf("walk", "turn", "raise_arms")
        ),
        SheerGarmentPreset(
            "adult_resort_layer", "طقم شاطئي بطبقة أورغانزا",
            SheerGarmentStyle.ORGANZA_LAYER, ModernGarmentColor.CHAMPAGNE,
            LiningCoverage.OPAQUE_BASE_WITH_SHEER_OUTER_LAYER,
            "طبقة خارجية خفيفة فوق قاعدة مبطنة بالكامل",
            setOf("walk", "turn", "sit", "raise_arms")
        )
    )

    /** +21 extends the adult fashion collection with additional couture options. */
    val age21Presets = adultPresets + listOf(
        SheerGarmentPreset(
            "21_couture_drape", "فستان كوتور بانسياب جانبي",
            SheerGarmentStyle.ORGANZA_LAYER, ModernGarmentColor.MOCHA,
            LiningCoverage.FULL_OPAQUE,
            "قصة كوتور بانسياب جانبي وطبقة أورغانزا فوق بطانة كاملة",
            setOf("walk", "turn", "sit", "raise_arms")
        ),
        SheerGarmentPreset(
            "21_evening_satin", "فستان سهرة ساتان مزدوج",
            SheerGarmentStyle.CHIFFON_OVERLAY, ModernGarmentColor.BLACK,
            LiningCoverage.FULL_OPAQUE,
            "قصة سهرة ساتان بطبقتين مع بطانة كاملة وحواف مصقولة",
            setOf("walk", "turn", "sit")
        )
    )

    fun byId(id: String): SheerGarmentPreset? =
        (presets + adultPresets + age21Presets).firstOrNull { it.id == id }

    fun validateForPreview(preset: SheerGarmentPreset): Boolean =
        GarmentLiningGeometry.isImplemented(preset.lining)
}
