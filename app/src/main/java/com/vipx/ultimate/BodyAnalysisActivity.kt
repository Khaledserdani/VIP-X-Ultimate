package com.vipx.ultimate

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private fun ModernGarmentColor.arabicLabel(): String = when (this) {
    ModernGarmentColor.BLACK -> "أسود"
    ModernGarmentColor.WHITE -> "أبيض"
    ModernGarmentColor.IVORY -> "عاجي"
    ModernGarmentColor.CHAMPAGNE -> "شامبانيا"
    ModernGarmentColor.DUSTY_ROSE -> "وردي غباري"
    ModernGarmentColor.BURGUNDY -> "عنابي"
    ModernGarmentColor.EMERALD -> "زمردي"
    ModernGarmentColor.SAPPHIRE -> "أزرق ياقوتي"
    ModernGarmentColor.LAVENDER -> "لافندر"
    ModernGarmentColor.POWDER_BLUE -> "أزرق بودري"
    ModernGarmentColor.SILVER_GREY -> "رمادي فضي"
    ModernGarmentColor.MOCHA -> "موكا"
    ModernGarmentColor.TERRACOTTA -> "طوبي"
}

private fun SheerGarmentStyle.arabicLabel(): String = when (this) {
    SheerGarmentStyle.CHIFFON_OVERLAY -> "شيفون"
    SheerGarmentStyle.TULLE_LAYERED -> "تول"
    SheerGarmentStyle.LACE_OVERLAY -> "دانتيل"
    SheerGarmentStyle.ORGANZA_LAYER -> "أورغانزا"
    SheerGarmentStyle.MESH_PANEL -> "شبكي"
}

class BodyAnalysisActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF42E3C2),
                background = Color(0xFF07111F),
                surface = Color(0xFF122238),
                onBackground = Color.White,
                onSurface = Color.White
            )) {
                var mode by remember { mutableStateOf("screen") }
                var selectedColor by remember { mutableStateOf(ModernGarmentColor.CHAMPAGNE) }
                var selectedStyle by remember { mutableStateOf(SheerGarmentStyle.CHIFFON_OVERLAY) }
                var screenStartRequest by remember { mutableIntStateOf(0) }
                var cameraStartRequest by remember { mutableIntStateOf(0) }
                var latestBodyAnalysis by remember { mutableStateOf("") }
                var localTeamResult by remember { mutableStateOf("") }
                var localTeamBusy by remember { mutableStateOf(false) }
                var lastBodyAnalysisUpdateMs by remember { mutableLongStateOf(0L) }
                val scope = rememberCoroutineScope()
                val color = selectedColor.hex
                val style = selectedStyle
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("VIP X • تحليل الجسم والمعاينة ثلاثية الأبعاد", style = MaterialTheme.typography.titleLarge)
                    Text("اختر مصدر التحليل. تركيب الملابس فوق البث يتطلب إذن الظهور فوق التطبيقات وموافقة مشاركة الشاشة من Android في كل جلسة. الإطارات تعالج محلياً ولا تُحفظ أو تُرسل؛ وقد تمنع التطبيقات المحمية الالتقاط.")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = mode == "screen", onClick = { mode = "screen" }, label = { Text("الشاشة") })
                        FilterChip(selected = mode == "camera", onClick = { mode = "camera" }, label = { Text("الكاميرا") })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = mode == "image", onClick = { mode = "image" }, label = { Text("صورة") })
                        FilterChip(selected = mode == "video", onClick = { mode = "video" }, label = { Text("فيديو") })
                    }
                    Text("لون الملابس")
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModernGarmentColor.values().forEach { option ->
                            FilterChip(
                                selected = selectedColor == option,
                                onClick = { selectedColor = option },
                                label = { Text(option.arabicLabel()) }
                            )
                        }
                    }
                    Text("نوع القماش")
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SheerGarmentStyle.values().forEach { option ->
                            FilterChip(
                                selected = selectedStyle == option,
                                onClick = { selectedStyle = option },
                                label = { Text(option.arabicLabel()) }
                            )
                        }
                    }
                    when (mode) {
                        "screen" -> {
                            Button(onClick = { screenStartRequest++ }, modifier = Modifier.fillMaxWidth()) {
                                Text("بدء تحليل الشاشة")
                            }
                            ScreenContentAnalysisPanel(
                                selectedGarmentColorHex = color,
                                selectedGarmentStyle = style,
                                garmentEnabled = true,
                                autoStartRequest = screenStartRequest,
                                onBodyAnalysis = { report ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastBodyAnalysisUpdateMs >= 1_000L) {
                                        lastBodyAnalysisUpdateMs = now
                                        latestBodyAnalysis = report
                                    }
                                }
                            )
                        }
                        "camera" -> {
                            Button(onClick = { cameraStartRequest++ }, modifier = Modifier.fillMaxWidth()) {
                                Text("تشغيل الكاميرا والتحليل")
                            }
                            LiveCameraPanel(
                                garmentEnabled = true,
                                garmentColorHex = color,
                                garmentStyle = style,
                                autoStartRequest = cameraStartRequest,
                                onBodyAnalysis = { report ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastBodyAnalysisUpdateMs >= 1_000L) {
                                        lastBodyAnalysisUpdateMs = now
                                        latestBodyAnalysis = report
                                    }
                                }
                            )
                        }
                        "image" -> ImagePoseAnalysisPanel(
                            selectedColorHex = color,
                            selectedStyle = style,
                            garmentEnabled = true,
                            onBodyAnalysis = { report ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastBodyAnalysisUpdateMs >= 1_000L) {
                                        lastBodyAnalysisUpdateMs = now
                                        latestBodyAnalysis = report
                                    }
                                }
                        )
                        "video" -> VideoPoseAnalysisPanel(
                            selectedColorHex = color,
                            selectedStyle = style,
                            garmentEnabled = true,
                            onBodyAnalysis = { report ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastBodyAnalysisUpdateMs >= 1_000L) {
                                        lastBodyAnalysisUpdateMs = now
                                        latestBodyAnalysis = report
                                    }
                                }
                        )
                    }
                    if (latestBodyAnalysis.isNotBlank()) {
                        Text("نتيجة التحليل المستلمة", style = MaterialTheme.typography.titleMedium)
                        Text(latestBodyAnalysis)
                        Button(
                            onClick = {
                                scope.launch {
                                    localTeamBusy = true
                                    localTeamResult = ""
                                    try {
                                        check(LocalLlmRuntime.isModelDownloaded(this@BodyAnalysisActivity)) {
                                            "النموذج المحلي غير موجود بعد. افتح مساعد VIP X ونزّل نموذج Qwen المحلي أولاً."
                                        }
                                        LocalLlmRuntime.initialize(this@BodyAnalysisActivity)
                                        val reports = LocalLlmRuntime.analyzeGarmentTeam(
                                            garmentName = "المعاينة الحالية",
                                            colorName = selectedColor.arabicLabel(),
                                            styleName = style.arabicLabel(),
                                            bodyAnalysis = latestBodyAnalysis
                                        )
                                        localTeamResult = reports.joinToString("\n\n") { (role, report) ->
                                            "$role\n$report"
                                        }
                                    } catch (error: Exception) {
                                        localTeamResult = "تعذر التحليل المحلي: ${error.message ?: "خطأ غير معروف"}"
                                    } finally {
                                        localTeamBusy = false
                                    }
                                }
                            },
                            enabled = !localTeamBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (localTeamBusy) "الفريق المحلي يحلل..." else "حلّل النتيجة بفريق الذكاء المحلي")
                        }
                        if (localTeamResult.isNotBlank()) Text(localTeamResult)
                    }
                }
            }
        }
    }
}
