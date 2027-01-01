package com.vipx.ultimate

import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object SecureTokenStore {
    private const val alias = "vipx_access_token_key"
    private const val prefs = "vipx_secure_settings"
    private const val field = "access_token"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
    fun save(context: Context, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit()
            .putString(field, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }
    fun load(context: Context): String {
        return try {
            val stored = context.getSharedPreferences(prefs, Context.MODE_PRIVATE).getString(field, null)
            if (stored.isNullOrBlank()) "" else {
                val bytes = Base64.decode(stored, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
            }
        } catch (_: Exception) { "" }
    }
}

private val Navy = Color(0xFF071321)
private val Panel = Color(0xFF12263B)
private val Mint = Color(0xFF43E0C6)
private val Soft = Color(0xFFA8B9CA)
private data class InstalledApp(val name:String,val packageName:String)

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.statusBarColor=android.graphics.Color.rgb(7,19,33)
        window.navigationBarColor=android.graphics.Color.rgb(7,19,33)
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=Mint,background=Navy,surface=Panel)){
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
                    VipBuilderScreen()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installedApps():List<InstalledApp>{
        val list=if(Build.VERSION.SDK_INT>=33)
            packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        else packageManager.getInstalledApplications(0)
        return list.mapNotNull{ai->
            if(ai.packageName==packageName)return@mapNotNull null
            val label=runCatching{packageManager.getApplicationLabel(ai).toString()}.getOrDefault(ai.packageName)
            InstalledApp(label,ai.packageName)
        }.distinctBy{it.packageName}.sortedBy{it.name.lowercase()}
    }
}

@Composable
private fun VipBuilderScreen(){
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tryOnPrefs = remember { context.getSharedPreferences("vipx_tryon_controls", Context.MODE_PRIVATE) }
    var selectedGarmentColorHex by remember { mutableStateOf("#FFFFFF") }
    var selectedGarmentStyle by remember { mutableStateOf(SheerGarmentStyle.CHIFFON_OVERLAY) }
    var garmentEnabled by remember { mutableStateOf(true) }
    var selectedAgeLevel by remember { mutableIntStateOf(tryOnPrefs.getInt("selected_age_level", if (tryOnPrefs.getBoolean("adult_mode_enabled", false)) 18 else 16)) }
    var pendingAgeLevel by remember { mutableIntStateOf(18) }
    var coverageEnabled by remember { mutableStateOf(true) }
    var showAdultConfirmation by remember { mutableStateOf(false) }
    var selectedGarmentName by remember { mutableStateOf("اختر تصميماً من المجموعة") }
    var autoStartTryOnRequest by remember { mutableIntStateOf(0) }
    var selectedInputSource by remember { mutableStateOf("screen") }
    var modelStatus by remember { mutableStateOf("الذكاء المحلي: يتحقق من توفر النموذج على الهاتف") }
    var aiAdvice by remember { mutableStateOf("") }
    var bodyTeamLiveReport by remember { mutableStateOf("في انتظار أول إطار جسم لتحليل الملاءمة والحركة فعلياً") }
    var llmAnalysisStartedForGarment by remember { mutableStateOf(false) }
    var lastAutomaticAgentRunAtMs by remember { mutableLongStateOf(0L) }
    var automaticAgentRunInProgress by remember { mutableStateOf(false) }
    var modelDownloadRequested by remember { mutableStateOf(false) }
    var modelDownloadProgress by remember { mutableIntStateOf(0) }
    var modelExportRequested by remember { mutableStateOf(false) }
    var modelExportProgress by remember { mutableIntStateOf(0) }
    val exportModelLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destination ->
        if (destination != null) {
            scope.launch {
                modelExportRequested = true
                modelExportProgress = 0
                modelStatus = "جارٍ تصدير نسخة النموذج بعد التحقق من بصمتها..."
                try {
                    LocalLlmRuntime.exportModel(context, destination) { percent ->
                        modelExportProgress = percent
                    }
                    modelStatus = "تم تصدير Qwen3-0.6B بنجاح؛ يمكنك استيراد الملف في تطبيق آخر."
                } catch (error: Exception) {
                    modelStatus = "تعذر تصدير النموذج: ${error.message ?: "خطأ"}"
                } finally {
                    modelExportRequested = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (LocalLlmRuntime.isModelDownloaded(context)) {
            modelStatus = try {
                LocalLlmRuntime.initialize(context)
                "الذكاء المحلي جاهز على الهاتف"
            } catch (error: Exception) {
                "تعذر تشغيل الذكاء المحلي: ${error.message ?: "خطأ"}"
            }
        } else {
            modelStatus = "النموذج المحلي غير مثبت بعد؛ تجربة الملابس الأساسية تعمل دون اشتراك"
        }
        val pendingDownload = withContext(Dispatchers.IO) {
            runCatching {
                WorkManager.getInstance(context)
                    .getWorkInfosForUniqueWork(ModelDownloadWorker.UNIQUE_WORK_NAME).get().firstOrNull()
            }.getOrNull()
        }
        modelDownloadRequested = pendingDownload?.state?.isFinished == false
        modelDownloadProgress = pendingDownload?.progress?.getInt(ModelDownloadWorker.KEY_PROGRESS, 0) ?: 0
    }

    LaunchedEffect(modelDownloadRequested) {
        if (!modelDownloadRequested) return@LaunchedEffect
        while (true) {
            val work = withContext(Dispatchers.IO) {
                runCatching {
                    WorkManager.getInstance(context)
                        .getWorkInfosForUniqueWork(ModelDownloadWorker.UNIQUE_WORK_NAME).get().firstOrNull()
                }.getOrNull()
            }
            if (work == null) {
                delay(900)
                continue
            }
            modelDownloadProgress = work.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, modelDownloadProgress)
            when (work.state) {
                androidx.work.WorkInfo.State.SUCCEEDED -> {
                    modelDownloadRequested = false
                    modelStatus = try {
                        LocalLlmRuntime.initialize(context)
                        "تم تنزيل Qwen وتشغيله محلياً بنجاح"
                    } catch (error: Exception) {
                        "اكتمل التنزيل لكن تعذر تشغيل النموذج: ${error.message ?: "خطأ"}"
                    }
                    break
                }
                androidx.work.WorkInfo.State.FAILED -> {
                    modelDownloadRequested = false
                    modelStatus = work.outputData.getString(ModelDownloadWorker.KEY_ERROR)
                        ?: "تعذر تنزيل النموذج؛ يمكنك إعادة المحاولة وسيُستكمل الجزء المحفوظ"
                    break
                }
                androidx.work.WorkInfo.State.CANCELLED -> {
                    modelDownloadRequested = false
                    modelStatus = "أُلغي تنزيل النموذج؛ الجزء المكتمل محفوظ لإعادة الاستكمال"
                    break
                }
                else -> {
                    modelStatus = "تنزيل Qwen3 المحلي: $modelDownloadProgress% — يمكن متابعة العمل داخل التطبيق"
                    delay(900)
                }
            }
        }
    }

    val onLiveBodyAnalysis: (String) -> Unit = { liveReport ->
        bodyTeamLiveReport = liveReport
        // Four deterministic pose specialists already evaluate each reliable frame.
        // The local LLM coordinator enriches them automatically on a bounded cadence;
        // it never waits for a user to type or assign a task.
        val now = System.currentTimeMillis()
        val hasReliableReport = liveReport.isNotBlank() &&
            !liveReport.contains("لا توجد بيانات", ignoreCase = true)
        if (hasReliableReport && LocalLlmRuntime.isReady() &&
            !automaticAgentRunInProgress && now - lastAutomaticAgentRunAtMs >= 30_000L) {
            lastAutomaticAgentRunAtMs = now
            automaticAgentRunInProgress = true
            llmAnalysisStartedForGarment = true
            scope.launch {
                try {
                    val augmented = LocalLlmRuntime.analyzeGarmentTeam(
                        selectedGarmentName,
                        selectedGarmentColorHex,
                        selectedGarmentStyle.name,
                        liveReport
                    ).joinToString("\n\n") { (role, report) -> "$role: $report" }
                    if (augmented.isNotBlank()) {
                        aiAdvice = liveReport + "\n\nمراجعة الوكلاء المحليين التلقائية:\n" + augmented
                    }
                } catch (error: Exception) {
                    aiAdvice = "الوكلاء المحليون مستمرون بالقواعد الحية؛ تعذر إثراء هذه الدورة بالنموذج: " +
                        (error.message ?: "خطأ غير معروف")
                } finally {
                    automaticAgentRunInProgress = false
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = Navy) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("VIP X", color = Mint, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    Text("تجربة الملابس الحية", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("مهمة واحدة • معالجة محلية • دون اشتراك", color = Soft, fontSize = 12.sp)
                }
                Icon(Icons.Default.AutoAwesome, null, tint = Mint, modifier = Modifier.size(32.dp))
            }


            // One launcher and one APK: these are compact shortcuts into the same VIP X workspace.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Button(onClick = { context.startActivity(Intent(context, LiveGridActivity::class.java)) }) { Text("البث المباشر") } }
                item { Button(onClick = { context.startActivity(Intent(context, MediaLibraryActivity::class.java)) }) { Text("المكتبة") } }
                item { Button(onClick = { context.startActivity(Intent(context, CloudAssistantActivity::class.java)) }) { Text("المساعد") } }
                item { Button(onClick = { context.startActivity(Intent(context, BodyAnalysisActivity::class.java)) }) { Text("تحليل الجسم") } }
                item { Button(onClick = { context.startActivity(Intent(context, CryptoLabActivity::class.java)) }) { Text("مختبر الملفات") } }
            }

            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("مستويات معرض الأزياء", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(16, 18, 21).forEach { level ->
                            Button(onClick = {
                                if (level == 16) {
                                    selectedAgeLevel = 16
                                    tryOnPrefs.edit().putInt("selected_age_level", 16).putBoolean("adult_mode_enabled", false).apply()
                                } else if (selectedAgeLevel != level) {
                                    pendingAgeLevel = level
                                    showAdultConfirmation = true
                                }
                            }) { Text("+$level") }
                        }
                    }
                    Text("المستوى الحالي: +$selectedAgeLevel • لا تُضاف طبقة تغطية مصطنعة فوق الفيديو الأصلي؛ يظهر المصدر كما التقطه الهاتف.", color = Soft, fontSize = 11.sp)
                }
            }

            if (showAdultConfirmation) {
                AlertDialog(
                    onDismissRequest = { showAdultConfirmation = false },
                    title = { Text("تأكيد مجموعة البالغين +$pendingAgeLevel") },
                    text = { Text("أؤكد أن عمري $pendingAgeLevel سنة أو أكثر، وأن تجربة الملابس ستكون على نفسي أو على شخص بالغ موافق.") },
                    confirmButton = {
                        TextButton(onClick = {
                            selectedAgeLevel = pendingAgeLevel
                            coverageEnabled = true
                            garmentEnabled = true
                            tryOnPrefs.edit().putInt("selected_age_level", pendingAgeLevel)
                                .putBoolean("adult_mode_enabled", true).putBoolean("coverage_enabled", true).apply()
                            showAdultConfirmation = false
                        }) { Text("تأكيد التفعيل") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAdultConfirmation = false }) { Text("إلغاء") }
                    }
                )
            }


            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("مصدر التجربة الحية", color = Color.White, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (selectedInputSource != "screen") {
                                context.stopService(Intent(context, ScreenCaptureAnalysisService::class.java))
                                selectedInputSource = "screen"
                                if (selectedGarmentName != "اختر تصميماً من المجموعة") autoStartTryOnRequest++
                            }
                        }, modifier = Modifier.weight(1f)) { Text("الشاشة / بث") }
                        Button(onClick = {
                            if (selectedInputSource != "camera") {
                                context.stopService(Intent(context, ScreenCaptureAnalysisService::class.java))
                                selectedInputSource = "camera"
                                if (selectedGarmentName != "اختر تصميماً من المجموعة") autoStartTryOnRequest++
                            }
                        }, modifier = Modifier.weight(1f)) { Text("الكاميرا") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            context.stopService(Intent(context, ScreenCaptureAnalysisService::class.java))
                            selectedInputSource = "image"
                        }, modifier = Modifier.weight(1f)) { Text("صورة") }
                        Button(onClick = {
                            context.stopService(Intent(context, ScreenCaptureAnalysisService::class.java))
                            selectedInputSource = "video"
                        }, modifier = Modifier.weight(1f)) { Text("فيديو") }
                    }
                    Text(
                        when (selectedInputSource) {
                            "screen" -> "تحليل التطبيق المفتوح أو البث بموافقة Android."
                            "camera" -> "الكاميرا تبدأ بعد اعتماد التصميم وإذن Android."
                            "image" -> "اختر صورة من الهاتف لتحليل الجسم وتركيب اللباس."
                            else -> "اختر فيديو لتحليل الحركة والإطارات والقفز والسقوط."
                        },
                        color = Soft, fontSize = 11.sp
                    )
                }
            }

            SheerGarmentPicker(ageLevel = selectedAgeLevel, onConfirm = { garmentName, colorName, colorHex, style ->
                selectedGarmentName = garmentName
                selectedGarmentColorHex = colorHex
                selectedGarmentStyle = style
                garmentEnabled = true
                autoStartTryOnRequest++
                llmAnalysisStartedForGarment = false
                bodyTeamLiveReport = "تم اعتماد التصميم؛ المساعدون ينتظرون بيانات الجسم الحية."
                aiAdvice = ""
            })

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(selectedGarmentName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("اللباس المختار للمعاينة الحية", color = Soft, fontSize = 10.sp)
                }
                Button(onClick = { garmentEnabled = !garmentEnabled }) {
                    Text(if (garmentEnabled) "إيقاف اللباس" else "تشغيل اللباس")
                }
            }

            when (selectedInputSource) {
                "screen" -> ScreenContentAnalysisPanel(
                    selectedGarmentColorHex,
                    selectedGarmentStyle,
                    LiningCoverage.OPAQUE_BASE_WITH_SHEER_OUTER_LAYER,
                    garmentEnabled && coverageEnabled,
                    autoStartTryOnRequest,
                    onLiveBodyAnalysis
                )
                "camera" -> LiveCameraPanel(
                    garmentEnabled && coverageEnabled,
                    selectedGarmentColorHex,
                    selectedGarmentStyle,
                    autoStartTryOnRequest,
                    onBodyAnalysis = onLiveBodyAnalysis
                )
                "image" -> ImagePoseAnalysisPanel(
                    selectedGarmentColorHex, selectedGarmentStyle,
                    garmentEnabled && coverageEnabled, onLiveBodyAnalysis
                )
                "video" -> VideoPoseAnalysisPanel(
                    selectedGarmentColorHex, selectedGarmentStyle,
                    garmentEnabled && coverageEnabled, onLiveBodyAnalysis
                )
            }

            PhotorealisticTryOnStatusPanel()

            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("المعالجة الذكية", color = Mint, fontWeight = FontWeight.Bold)
                    Text(modelStatus, color = Soft, fontSize = 11.sp)
                    Text(bodyTeamLiveReport, color = Color.White, fontSize = 11.sp)
                    if (aiAdvice.isNotBlank()) Text("مراجعة النموذج المحلي:\n$aiAdvice", color = Color.White, fontSize = 11.sp)
                    Text(
                        if (automaticAgentRunInProgress) "الوكلاء الأربعة يعملون تلقائياً الآن • القياس والملاءمة • القماش والبطانة • الحركة والتتبع • الجودة"
                        else "الوكلاء الأربعة يعملون تلقائياً مع كل إطار موثوق؛ إثراء النموذج المحلي كل 30 ثانية عند توفره",
                        color = Mint, fontSize = 11.sp
                    )
                    if (LocalLlmRuntime.isModelDownloaded(context)) {
                        Text("يمكنك تصدير نسخة موثقة من النموذج إلى مجلد Downloads أو أي موقع تختاره، ثم استيرادها في تطبيق آخر دون دمج التطبيقين.", color = Soft, fontSize = 11.sp)
                        Button(
                            onClick = { exportModelLauncher.launch("Qwen3-0.6B.litertlm") },
                            enabled = !modelExportRequested,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (modelExportRequested) "تصدير النموذج: $modelExportProgress%" else "تصدير نسخة النموذج إلى ملف")
                        }
                    }
                    if (!LocalLlmRuntime.isModelDownloaded(context)) {
                        Text("تنزيل اختياري لمرة واحدة: Qwen3 المحلي بحجم يقارب 614 ميغابايت. يدعم الاستكمال بعد انقطاع الاتصال.", color = Soft, fontSize = 11.sp)
                        Button(
                            onClick = {
                                val constraints = Constraints.Builder()
                                    .setRequiredNetworkType(NetworkType.CONNECTED)
                                    .build()
                                val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                                    .setConstraints(constraints)
                                    .build()
                                WorkManager.getInstance(context).enqueueUniqueWork(
                                    ModelDownloadWorker.UNIQUE_WORK_NAME,
                                    ExistingWorkPolicy.KEEP,
                                    request
                                )
                                modelDownloadProgress = LocalLlmRuntime.partialDownloadBytes(context)
                                    .let { ((it * 100L) / 613722264L).toInt().coerceIn(0, 99) }
                                modelDownloadRequested = true
                            },
                            enabled = !modelDownloadRequested,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (modelDownloadRequested) "تنزيل النموذج: $modelDownloadProgress%" else "تنزيل الذكاء المحلي مرة واحدة")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheerGarmentPicker(
    ageLevel: Int,
    onConfirm: (String, String, String, SheerGarmentStyle) -> Unit
) {
    val presets = when (ageLevel) { 16 -> SheerGarmentCatalog.presets; 18 -> SheerGarmentCatalog.adultPresets; else -> SheerGarmentCatalog.age21Presets }
    var selectedId by remember(ageLevel) { mutableStateOf(presets.first().id) }
    var selectedColor by remember { mutableStateOf(ModernGarmentColor.WHITE) }
    val selected = presets.firstOrNull { it.id == selectedId } ?: presets.first()
    val colors = ModernGarmentColor.values().toList()
    fun colorOf(hex: String): Color = Color(android.graphics.Color.parseColor(hex))

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                when (ageLevel) { 16 -> "مجموعة الأزياء +16"; 18 -> "مجموعة الأزياء +18"; else -> "مجموعة الأزياء +21" },
                color = Mint, fontWeight = FontWeight.Bold, fontSize = 17.sp
            )
            Text(
                if (ageLevel == 16) "تصاميم مناسبة للفئة +16، مع تغطية كاملة للمناطق الحساسة." else "تصاميم للبالغين بخامات وقصّات متنوعة وبطانة ساترة مدمجة.",
                color = Soft, fontSize = 11.sp
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items(presets, key = { it.id }) { garment ->
                    val active = garment.id == selectedId
                    Card(Modifier.width(142.dp).clickable { selectedId = garment.id },
                        colors = CardDefaults.cardColors(containerColor = if (active) Color(0xFF17463F) else Color(0xFF0B1B2A)),
                        border = if (active) androidx.compose.foundation.BorderStroke(1.dp, Mint) else null,
                        shape = RoundedCornerShape(13.dp)) {
                        Column(Modifier.padding(9.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            GarmentShapePreview(garment.style, colorOf(selectedColor.hex))
                            Text(garment.displayNameArabic, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (active) "محدد للمعاينة" else "اضغط للاختيار", color = if (active) Mint else Soft, fontSize = 9.sp)
                        }
                    }
                }
            }
            Divider(color = Color(0xFF294158))
            Text("التصميم المختار: ${selected.displayNameArabic}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(selected.modernCut, color = Soft, fontSize = 11.sp)
            Text("اختر اللون", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(colors, key = { it.name }) { option ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.clickable { selectedColor = option }.padding(2.dp)) {
                        Surface(Modifier.size(29.dp), shape = RoundedCornerShape(50), color = colorOf(option.hex),
                            border = androidx.compose.foundation.BorderStroke(if (selectedColor == option) 3.dp else 1.dp,
                                if (selectedColor == option) Mint else Color(0xFF60758A))) {}
                        Text(when(option) {
                            ModernGarmentColor.WHITE -> "أبيض"
                            ModernGarmentColor.IVORY -> "عاجي"
                            ModernGarmentColor.BLACK -> "أسود"
                            ModernGarmentColor.CHAMPAGNE -> "شامبانيا"
                            ModernGarmentColor.DUSTY_ROSE -> "وردي"
                            ModernGarmentColor.BURGUNDY -> "عنابي"
                            ModernGarmentColor.EMERALD -> "زمردي"
                            ModernGarmentColor.SAPPHIRE -> "أزرق"
                            ModernGarmentColor.LAVENDER -> "لافندر"
                            ModernGarmentColor.POWDER_BLUE -> "سماوي"
                            ModernGarmentColor.SILVER_GREY -> "فضي"
                            ModernGarmentColor.MOCHA -> "موكا"
                            ModernGarmentColor.TERRACOTTA -> "طوبي"
                        }, color = Soft, fontSize = 8.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("بطانة ساترة • لا تغيير لشكل الجسم", color = Mint, fontSize = 10.sp, modifier = Modifier.weight(1f))
                Button(onClick = { onConfirm(selected.displayNameArabic, selectedColor.name, selectedColor.hex, selected.style) }) { Text("اعتماد الاختيار") }
            }
        }
    }
}

@Composable
private fun GarmentShapePreview(style: SheerGarmentStyle, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(104.dp)) {
        val cx = size.width / 2f
        val top = size.height * 0.08f
        val bottom = size.height * 0.94f
        val shoulder = size.width * 0.19f
        val waist = size.width * 0.14f
        val hem = when(style) {
            SheerGarmentStyle.CHIFFON_OVERLAY -> size.width * 0.39f
            SheerGarmentStyle.TULLE_LAYERED -> size.width * 0.43f
            SheerGarmentStyle.LACE_OVERLAY -> size.width * 0.31f
            SheerGarmentStyle.ORGANZA_LAYER -> size.width * 0.34f
            SheerGarmentStyle.MESH_PANEL -> size.width * 0.32f
        }
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(cx - shoulder, top + 8f)
            lineTo(cx - shoulder * 1.55f, top + 24f)
            lineTo(cx - waist, top + 48f)
            lineTo(cx - hem, bottom)
            lineTo(cx + hem, bottom)
            lineTo(cx + waist, top + 48f)
            lineTo(cx + shoulder * 1.55f, top + 24f)
            lineTo(cx + shoulder, top + 8f)
            close()
        }
        drawPath(path, color.copy(alpha = 0.78f))
        drawPath(path, Color.White.copy(alpha = 0.85f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
        if (style == SheerGarmentStyle.LACE_OVERLAY || style == SheerGarmentStyle.MESH_PANEL || style == SheerGarmentStyle.TULLE_LAYERED) {
            for (i in 0..4) {
                val y = top + 34f + i * 11f
                drawLine(Color.White.copy(alpha = 0.28f), androidx.compose.ui.geometry.Offset(cx - waist, y), androidx.compose.ui.geometry.Offset(cx + waist, y), strokeWidth = 1f)
            }
        }
        if (style == SheerGarmentStyle.CHIFFON_OVERLAY || style == SheerGarmentStyle.ORGANZA_LAYER) {
            drawLine(Color.White.copy(alpha = 0.5f), androidx.compose.ui.geometry.Offset(cx, top + 12f), androidx.compose.ui.geometry.Offset(cx, bottom - 4f), strokeWidth = 2f)
        }
    }
}
