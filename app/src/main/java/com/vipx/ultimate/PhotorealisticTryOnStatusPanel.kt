package com.vipx.ultimate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Read-only status for photorealistic 2D inference.
 * It never starts inference and never substitutes the independent 3D renderer.
 */
@Composable
internal fun PhotorealisticTryOnStatusPanel() {
    var lines by remember {
        mutableStateOf(listOf("جارٍ التحقق من تسجيل محركات 2D..."))
    }

    LaunchedEffect(Unit) {
        lines = runCatching {
            val availability = SharedGarmentInference.backendAvailability()
            if (availability.isEmpty()) {
                listOf(
                    "محرك 2D فوتوغرافي: غير مهيأ — لا يوجد محرك Android صالح مسجّل حالياً.",
                    "المعاينة ثلاثية الأبعاد الحالية مستقلة وتبقى كما هي.",
                    "توليد 2D غير متاح؛ لم يتم تشغيل أي نموذج أو خدمة سحابية."
                )
            } else {
                availability.entries
                    .sortedBy { it.key.name }
                    .map { (backend, state) ->
                        when (state) {
                            EngineAvailability.Available ->
                                "$backend: متاح وفق فحص المحرك."
                            is EngineAvailability.Unavailable ->
                                "$backend: غير متاح — ${state.reason}"
                            is EngineAvailability.LicenseRestricted ->
                                "$backend: مقيد الترخيص — ${state.component}: ${state.reason}"
                        }
                    }
            }
        }.getOrElse { error ->
            listOf("تعذر قراءة حالة محركات 2D: ${error.message ?: "خطأ غير معروف"}")
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF12263B))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("حالة تجربة الملابس 2D الفوتوغرافية", color = Color(0xFF43E0C6))
            lines.forEach { line ->
                Text(line, color = Color(0xFFA8B9CA))
            }
        }
    }
}
