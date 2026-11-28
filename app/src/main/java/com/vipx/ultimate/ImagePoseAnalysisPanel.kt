package com.vipx.ultimate

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ImagePoseResult(
    val detected: Boolean,
    val segmentationAvailable: Boolean,
    val preview: Bitmap?,
    val bodyTeamReport: String
)

@Composable
internal fun ImagePoseAnalysisPanel(selectedColorHex: String, selectedStyle: SheerGarmentStyle, garmentEnabled: Boolean, onBodyAnalysis: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("اختر صورة من الهاتف لبدء تحليل الجسم") }
    var result by remember { mutableStateOf<ImagePoseResult?>(null) }

    DisposableEffect(result?.preview) {
        val displayedPreview = result?.preview
        onDispose {
            displayedPreview?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            busy = true
            result?.preview?.let { if (!it.isRecycled) it.recycle() }
            result = null
            status = "جارٍ تحليل الصورة محلياً..."
            scope.launch {
                try {
                    val analyzed = withContext(Dispatchers.IO) {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, bounds)
                        } ?: error("تعذر فتح الصورة")
                        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "ملف الصورة غير صالح" }
                        var sample = 1
                        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > 1280) sample *= 2
                        val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                        val bitmap = context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it, null, options)
                        } ?: error("تعذر قراءة بيانات الصورة")
                        var tracker: HumanBodyTrackingEngine? = null
                        try {
                            tracker = HumanBodyTrackingEngine(context)
                            val frame = tracker.detect(bitmap, 0L)
                            val rig = frame?.takeIf { it.hasReliablePose() }?.let { MediaPipeWorldRigAdapter.from(it) }
                            val motion = BodyMotionState(BodyMotionEvent.UNKNOWN, 0.0, 0.0)
                            val bodyTeamReport = if (frame != null && rig != null) {
                                BodyAwareGarmentTeam.analyze(frame, rig, selectedStyle, motion)
                                    .joinToString("\\n") { (role, report) -> "$role: $report" }
                            } else ""
                            val mesh = frame?.takeIf { it.hasReliablePose() }?.let { PoseGarmentRig.build(it) }
                            val preview = if (mesh?.valid == true) {
                                GarmentOverlayRenderer.render(bitmap, mesh, selectedColorHex, selectedStyle)
                            } else null
                            ImagePoseResult(
                                detected = frame?.hasReliablePose() == true,
                                segmentationAvailable = frame?.segmentationMaskAvailable == true,
                                preview = preview,
                                bodyTeamReport = bodyTeamReport
                            )
                        } finally {
                            tracker?.close()
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    }
                    result = analyzed
                    if (analyzed.bodyTeamReport.isNotBlank()) onBodyAnalysis(analyzed.bodyTeamReport)
                    status = if (analyzed.detected) "اكتمل تحليل الصورة ورُصد جسم بوضوح كافٍ"
                        else "لم يُرصد جسم بوضعية موثوقة؛ جرّب صورة أوضح يظهر فيها الجسم"
                } catch (error: Exception) {
                    status = "تعذر تحليل الصورة: ${error.message ?: "خطأ غير معروف"}"
                } finally {
                    busy = false
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF12263B))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("1 • تحليل صورة", color = Color(0xFF43E0C6))
            Text("اختر صورة بنفسك من الهاتف. التحليل محلي، ولا تُرفع الصورة أو تُحفظ نسخة منها داخل التطبيق.", color = Color(0xFFA8B9CA))
            Button(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "جارٍ التحليل..." else "اختر صورة من الهاتف") }
            Text(status, color = Color.White)
            result?.let { value ->
                Text("خريطة فصل الجسم: ${if (value.segmentationAvailable) "متاحة" else "غير متاحة في هذه الصورة"}", color = Color.White)
                if (value.bodyTeamReport.isNotBlank()) Text(value.bodyTeamReport, color = Color.White)
                value.preview?.takeIf { garmentEnabled }?.let { preview ->
                    Text("معاينة القالب على الصورة", color = Color(0xFF43E0C6))
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "معاينة تحليل الصورة",
                        modifier = Modifier.fillMaxWidth(),
                        contentScale = ContentScale.Fit
                    )
                }
                if (!garmentEnabled) Text("تحليل الصورة محفوظ في الذاكرة؛ شغّل زر تركيب الملابس لإظهار القالب.", color = Color(0xFFA8B9CA))
            }
        }
    }
}
