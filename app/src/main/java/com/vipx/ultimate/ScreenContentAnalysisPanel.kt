package com.vipx.ultimate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/**
 * Android's system consent is mandatory for every screen-capture session.
 * This panel never attempts to start capture invisibly or reuse an old grant.
 */
@Composable
internal fun ScreenContentAnalysisPanel(selectedGarmentColorHex: String, selectedGarmentStyle: SheerGarmentStyle, autoStartRequest: Int, onBodyAnalysis: (String) -> Unit) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    var running by remember { mutableStateOf(false) }
    var detected by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("تحليل محتوى الشاشة متوقف") }
    var garmentVertices by remember { mutableStateOf<FloatArray?>(null) }
    var garmentContour by remember { mutableStateOf<FloatArray?>(null) }
    var garmentLegs by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    var garment3DVertices by remember { mutableStateOf<FloatArray?>(null) }
    var garment3DTriangles by remember { mutableStateOf<IntArray?>(null) }
    var garmentLiningTriangles by remember { mutableStateOf<IntArray?>(null) }
    var garmentOuterTriangles by remember { mutableStateOf<IntArray?>(null) }
    var garmentOccluderTriangles by remember { mutableStateOf<IntArray?>(null) }
    var bodyTeamReport by remember { mutableStateOf("") }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(context, ScreenCaptureAnalysisService::class.java).apply {
                action = ScreenCaptureAnalysisService.ACTION_START
                putExtra(ScreenCaptureAnalysisService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureAnalysisService.EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
            running = true
            status = "تمت الموافقة • جارٍ بدء التحليل المحلي"
        } else {
            running = false
            status = "ألغيت موافقة مشاركة الشاشة؛ لم يبدأ أي التقاط"
        }
    }

    LaunchedEffect(autoStartRequest) {
        if (autoStartRequest > 0 && !running && activity != null) {
            // Screen analysis is read-only and needs only Android's MediaProjection consent.
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            consentLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ScreenCaptureAnalysisService.ACTION_STATUS) return
                status = intent.getStringExtra(ScreenCaptureAnalysisService.EXTRA_STATUS)
                    ?: "حالة تحليل الشاشة غير معروفة"
                detected = intent.getBooleanExtra(ScreenCaptureAnalysisService.EXTRA_DETECTED, false)
                garmentVertices = intent.getFloatArrayExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_VERTICES)
                garmentContour = intent.getFloatArrayExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_CONTOUR)
                @Suppress("DEPRECATION")
                val serializedLegs = intent.getSerializableExtra(
                    ScreenCaptureAnalysisService.EXTRA_GARMENT_LEGS
                ) as? ArrayList<*>
                garmentLegs = serializedLegs?.mapNotNull { it as? FloatArray } ?: emptyList()
                garment3DVertices = intent.getFloatArrayExtra(ScreenCaptureAnalysisService.EXTRA_3D_VERTICES)
                garment3DTriangles = intent.getIntArrayExtra(ScreenCaptureAnalysisService.EXTRA_3D_TRIANGLES)
                garmentLiningTriangles = intent.getIntArrayExtra(ScreenCaptureAnalysisService.EXTRA_3D_LINING_TRIANGLES)
                garmentOuterTriangles = intent.getIntArrayExtra(ScreenCaptureAnalysisService.EXTRA_3D_OUTER_TRIANGLES)
                garmentOccluderTriangles = intent.getIntArrayExtra(ScreenCaptureAnalysisService.EXTRA_3D_OCCLUDER_TRIANGLES)
                bodyTeamReport = intent.getStringExtra(ScreenCaptureAnalysisService.EXTRA_BODY_TEAM_REPORT).orEmpty()
                if (bodyTeamReport.isNotBlank()) onBodyAnalysis(bodyTeamReport)
                if (status.contains("إيقاف") || status.contains("أوقف") || status.contains("توقف") || status.contains("ألغى") || status.contains("تعذر")) {
                    running = false
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(ScreenCaptureAnalysisService.ACTION_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF173A3D))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("تحليل الجسم من محتوى الشاشة", color = Color(0xFF43E0C6))
            Text(
                "يعالج VIP X الإطارات محلياً للتحقق من وضعية الجسم وحركته. لا يرسم خطوطاً أو هيكلاً أو ملابس فوق الفيديو، ولا يقسم شاشة المشاهدة. يتطلب بدء الالتقاط موافقة Android، وقد تمنع التطبيقات المحمية التقاط محتواها.",
                color = Color(0xFFA8B9CA)
            )
            Text(
                if (running) "التحليل المحلي نشط؛ المحتوى الأصلي يبقى دون تعديل"
                else "ابدأ التحليل بعد موافقة مشاركة الشاشة من Android",
                color = Color(0xFF43E0C6)
            )
            OutlinedButton(
                onClick = {
                    // Stop the already-running foreground service directly. Do not
                    // start a background service merely to deliver a stop command.
                    context.stopService(
                        Intent(context, ScreenCaptureAnalysisService::class.java)
                    )
                    running = false
                    detected = false
                    garment3DVertices = null
                    garment3DTriangles = null
                    garmentLiningTriangles = null
                    garmentOuterTriangles = null
                    garmentOccluderTriangles = null
                    bodyTeamReport = ""
                    status = "تم طلب إيقاف تحليل الشاشة"
                },
                enabled = running,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("إيقاف تحليل الشاشة فوراً")
            }
            Text(status, color = Color.White)
            if (bodyTeamReport.isNotBlank()) Text(bodyTeamReport, color = Color.White)
            if (detected) {
                Text("تم رصد وضعية جسم قابلة للتحليل. المعاينة التالية منفصلة داخل VIP X ولا تغيّر البث الأصلي.", color = Color(0xFFA8B9CA))
            }
            if (detected && garment3DVertices?.isNotEmpty() == true && garment3DTriangles?.isNotEmpty() == true) {
                Text("معاينة ثلاثية الأبعاد منفصلة", color = Color(0xFF43E0C6))
                Vipx3DPreview(
                    vertices = garment3DVertices,
                    indices = garment3DTriangles,
                    colorHex = selectedGarmentColorHex,
                    style = selectedGarmentStyle,
                    liningIndices = garmentLiningTriangles,
                    outerIndices = garmentOuterTriangles,
                    occluderIndices = garmentOccluderTriangles
                )
            }
        }
    }
}
