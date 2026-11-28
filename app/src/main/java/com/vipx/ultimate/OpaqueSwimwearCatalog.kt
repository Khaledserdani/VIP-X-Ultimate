package com.vipx.ultimate

/** Wearable virtual-try-on presets. Every swimwear item is fully opaque. */
internal enum class SwimwearCut {
    ONE_PIECE,
    OPAQUE_TWO_PIECE,
    SPORT_BIKINI,
    RASH_GUARD_SET,
    SWIM_TOP_AND_SHORTS
}

internal data class OpaqueSwimwearPreset(
    val id: String,
    val nameArabic: String,
    val cut: SwimwearCut,
    val color: ModernGarmentColor,
    val topCoverage: String,
    val bottomCoverage: String,
    val opacity: Float = 1f
) {
    init {
        require(id.isNotBlank() && nameArabic.isNotBlank())
        require(topCoverage.isNotBlank() && bottomCoverage.isNotBlank())
        require(opacity == 1f)
    }

    val renderStyle: SheerGarmentStyle get() = SheerGarmentStyle.OPAQUE_SWIMWEAR
}

internal object OpaqueSwimwearCatalog {
    val presets = listOf(
        OpaqueSwimwearPreset(
            "one_piece_black", "مايوه قطعة واحدة", SwimwearCut.ONE_PIECE,
            ModernGarmentColor.BLACK, "تغطية كاملة للصدر", "تغطية كاملة للمنطقة السفلية"
        ),
        OpaqueSwimwearPreset(
            "opaque_two_piece_blue", "مايوه قطعتين أزرق", SwimwearCut.OPAQUE_TWO_PIECE,
            ModernGarmentColor.SAPPHIRE, "قطعة علوية مبطنة بالكامل", "قطعة سفلية معتمة بالكامل"
        ),
        OpaqueSwimwearPreset(
            "sport_bikini_rose", "مايوه رياضي وردي", SwimwearCut.SPORT_BIKINI,
            ModernGarmentColor.DUSTY_ROSE, "قصة رياضية داعمة ومبطنة", "قصة رياضية معتمة"
        ),
        OpaqueSwimwearPreset(
            "rash_guard_emerald", "قميص سباحة مع شورت", SwimwearCut.RASH_GUARD_SET,
            ModernGarmentColor.EMERALD, "قميص سباحة كامل", "شورت سباحة معتم"
        ),
        OpaqueSwimwearPreset(
            "swim_top_shorts_white", "قطعة علوية مع شورت أبيض", SwimwearCut.SWIM_TOP_AND_SHORTS,
            ModernGarmentColor.WHITE, "قطعة علوية مبطنة بالكامل", "شورت سباحة معتم"
        )
    )

    fun byId(id: String): OpaqueSwimwearPreset? = presets.firstOrNull { it.id == id }

    fun validate(preset: OpaqueSwimwearPreset): Boolean =
        preset.opacity == 1f && preset.renderStyle == SheerGarmentStyle.OPAQUE_SWIMWEAR
}
