package com.vipx.ultimate

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
                var startRequest by remember { mutableIntStateOf(0) }
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("VIP X • تحليل الجسم من الشاشة", style = MaterialTheme.typography.titleLarge)
                    Text("تبدأ الجلسة فقط بعد ضغطك وموافقة Android. التحليل محلي، ولا يرسم أي شيء فوق الفيديو أو التطبيق الأصلي. المحتوى المحمي قد يمنع الالتقاط.")
                    Button(onClick = { startRequest++ }, modifier = Modifier.fillMaxWidth()) {
                        Text("بدء تحليل الشاشة")
                    }
                    ScreenContentAnalysisPanel(
                        selectedGarmentColorHex = "#42E3C2",
                        selectedGarmentStyle = SheerGarmentStyle.CHIFFON_OVERLAY,
                        autoStartRequest = startRequest,
                        onBodyAnalysis = {}
                    )
                }
            }
        }
    }
}
