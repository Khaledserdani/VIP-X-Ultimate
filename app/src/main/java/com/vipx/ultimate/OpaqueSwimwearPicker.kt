package com.vipx.ultimate

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Simple in-app selector for opaque virtual swimwear presets. */
@Composable
internal fun OpaqueSwimwearPicker(
    selectedColorHex: String,
    onSelect: (OpaqueSwimwearPreset) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("اختيار الملابس الافتراضية • ملابس سباحة معتمة", color = Color(0xFF43E0C6))
        Text(
            "اختر القصة واللون. جميع النماذج مبطنة ومعتمة بالكامل.",
            color = Color(0xFFA8B9CA)
        )
        OpaqueSwimwearCatalog.presets.forEach { preset ->
            val selected = preset.color.hex.equals(selectedColorHex, ignoreCase = true)
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(preset) },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) Color(0xFF214A4B) else Color(0xFF12263B)
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(preset.nameArabic, color = Color.White)
                        Text(
                            "${preset.topCoverage} • ${preset.bottomCoverage}",
                            color = Color(0xFFA8B9CA)
                        )
                    }
                    Text(
                        if (selected) "محدد" else preset.color.name,
                        color = Color(android.graphics.Color.parseColor(preset.color.hex))
                    )
                }
            }
        }
    }
}

private fun String.toColorLongSafe(): Long =
    runCatching { android.graphics.Color.parseColor(this).toLong() and 0xFFFFFFFFL }
        .getOrDefault(android.graphics.Color.WHITE.toLong() and 0xFFFFFFFFL)
