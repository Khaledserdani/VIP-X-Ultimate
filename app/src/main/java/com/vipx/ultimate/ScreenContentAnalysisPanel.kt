package com.vipx.ultimate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.provider.Settings
import android.net.Uri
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
internal fun ScreenContentAnalysisPanel(selectedGarmentColorHex: String, selectedGarmentStyle: SheerGarmentStyle, selectedGarmentLining: LiningCoverage = LiningCoverage.OPAQUE_BASE_WITH_SHEER_OUTER_LAYER, garmentEnabled: Boolean, autoStartRequest: Int, onBodyAnalysis: (String) -> Unit) {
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
                putExtra(ScreenCaptureAnalysisService.EXTRA_SHOW_OVERLAY, garmentEnabled)
                putExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_COLOR, selectedGarmentColorHex)
                putExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_STYLE, selectedGarmentStyle.name)
                putExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_LINING, selectedGarmentLining.name)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
            running = true
            status = "تمت الموافقة • جارٍ بدء التحليل المحلي"
        } else {
            running = false
            status = "ألغيت موافقة مشاركة الشاشة؛ لم يبدأ أي التقاط"
        }
    }

    val overlaySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            consentLauncher.launch(manager.createScreenCaptureIntent())
        } else {
            status = "يلزم السماح بالظهور فوق التطبيقات لإكمال التشغيل التلقائي"
        }
    }

    LaunchedEffect(autoStartRequest) {
        if (autoStartRequest > 0 && !running && activity != null) {
            if (garmentEnabled && !Settings.canDrawOverlays(context)) {
                status = "السماح الأولي بالظهور فوق التطبيقات مطلوب مرة واحدة"
                overlaySettingsLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                )
            } else {
                val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                consentLauncher.launch(manager.createScreenCaptureIntent())
            }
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

    LaunchedEffect(garmentEnabled, running, selectedGarmentColorHex, selectedGarmentStyle, selectedGarmentLining) {
        if (running) {
            val overlayIntent = Intent(context, ScreenCaptureAnalysisService::class.java).apply {
                action = if (garmentEnabled) ScreenCaptureAnalysisService.ACTION_OVERLAY_ON else ScreenCaptureAnalysisService.ACTION_OVERLAY_OFF
                putExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_COLOR, selectedGarmentColorHex)
                putExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_STYLE, selectedGarmentStyle.name)
                putExtra(ScreenCaptureAnalysisService.EXTRA_GARMENT_LINING, selectedGarmentLining.name)
            }
            runCatching { context.startService(overlayIntent) }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF173A3D))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("تحليل الأجسام على الشاشة • بث مباشر", color = Color(0xFF43E0C6))
            Text(
                "عند تفعيل الزر الرئيسي، تظهر طبقة الملابس فوق التطبيق المفتوح وتتبع الجسم دون الحاجة لظهور الوجه. يتطلب ذلك إذن الظهور فوق التطبيقات وموافقة مشاركة الشاشة من Android. الإطارات تعالج محلياً ولا تُحفظ أو تُرسل. التطبيقات التي تحمي الشاشة قد تمنع الالتقاط.",
                color = Color(0xFFA8B9CA)
            )
            Text(
                if (running) "التجربة الحية تعمل تلقائياً فوق المحتوى المسموح"
                else "اختر التصميم من القائمة ثم اضغط «اعتماد التصميم وتشغيل التحليل والملابس»؛ يبدأ بعد موافقات Android النظامية",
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
                    status = "تم طلب إيقاف تحليل الشاشة"
                },
                enabled = running,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("إيقاف تحليل الشاشة فوراً")
            }
            Text(status, color = Color.White)
            if (bodyTeamReport.isNotBlank()) Text(bodyTeamReport, color = Color.White)
            if (detected && garmentEnabled) {
                Text("تم تتبع الجسم • القالب يبقى ثابتاً عند تعذر تحديث نقاط الجسم", color = Color(0xFF43E0C6))
                Text("الملابس الافتراضية تتبع الجسم • الطبقة العائمة تعمل فوق التطبيقات", color = Color.White)
                if (garment3DVertices?.isNotEmpty() == true && garment3DTriangles?.isNotEmpty() == true) {
                    Vipx3DPreview(garment3DVertices!!, garment3DTriangles!!, selectedGarmentColorHex, selectedGarmentStyle, liningIndices = garmentLiningTriangles, outerIndices = garmentOuterTriangles, occluderIndices = garmentOccluderTriangles)
                } else {
                    LiveGarmentPreview(garmentVertices, selectedGarmentColorHex, selectedGarmentStyle, garmentContour, garmentLegs)
                }
                Text(
                    when {
                        !GarmentLiningGeometry.isImplemented(selectedGarmentLining) ->
                            "هذا التصميم يحتاج إدخالات بطانة محددة حسب الباترون؛ لم تُنشأ هندستها بعد"
                        garment3DVertices?.isNotEmpty() == true && garment3DTriangles?.isNotEmpty() == true ->
                            "طبقة البطانة الأساسية معروضة هندسياً وفق نوع التصميم • الأكمام الشفافة تبقى دون بطانة"
                        else ->
                            "التتبع يعمل بالمسار ثنائي الأبعاد الاحتياطي؛ لا تُرسم فيه بطانة مستقلة"
                    },
                    color = Color(0xFFA8B9CA)
                )
            } else if (detected) {
                Text("تم تتبع منطقة الجسم. تركيب الملابس متوقف من الزر الرئيسي.", color = Color(0xFFA8B9CA))
            }
        }
    }
}
