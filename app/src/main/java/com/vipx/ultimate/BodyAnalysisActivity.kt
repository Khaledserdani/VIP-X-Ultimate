package com.vipx.ultimate

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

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
                var screenStartRequest by remember { mutableIntStateOf(0) }
                var cameraStartRequest by remember { mutableIntStateOf(0) }
                val color = "#42E3C2"
                val style = SheerGarmentStyle.CHIFFON_OVERLAY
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
                                onBodyAnalysis = {}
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
                                onBodyAnalysis = {}
                            )
                        }
                        "image" -> ImagePoseAnalysisPanel(
                            selectedColorHex = color,
                            selectedStyle = style,
                            garmentEnabled = true,
                            onBodyAnalysis = {}
                        )
                        "video" -> VideoPoseAnalysisPanel(
                            selectedColorHex = color,
                            selectedStyle = style,
                            garmentEnabled = true,
                            onBodyAnalysis = {}
                        )
                    }
                }
            }
        }
    }
}
