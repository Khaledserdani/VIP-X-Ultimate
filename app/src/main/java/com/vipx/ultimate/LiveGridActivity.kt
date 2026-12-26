package com.vipx.ultimate

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private val GridBg = Color(0xFF07111F)
private val GridPanel = Color(0xFF122238)
private val GridAccent = Color(0xFF42E3C2)

class LiveGridActivity : ComponentActivity() {
    private var playbackService by mutableStateOf<MultiStreamPlaybackService?>(null)
    private var bound = false
    private var activityStarted = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            playbackService = (binder as? MultiStreamPlaybackService.LocalBinder)?.service()
            playbackService?.setGridVisible(activityStarted)
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService?.setGridVisible(false)
            playbackService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = GridAccent, background = GridBg, surface = GridPanel)) {
                LiveGridScreen(
                    service = playbackService,
                    startPlaybackService = {
                        // The service promotes itself after playStream adds a real player.
                        // Starting it as foreground here could leave an empty playback notification
                        // when the protected stream is waiting for fresh session credentials.
                        startService(Intent(this, MultiStreamPlaybackService::class.java))
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        activityStarted = true
        bound = bindService(Intent(this, MultiStreamPlaybackService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        activityStarted = false
        playbackService?.setGridVisible(false)
        if (bound) {
            unbindService(connection)
            bound = false
        }
        playbackService = null
        // Deliberately do not stop playback: the foreground service owns all four players.
        super.onStop()
    }
}

private data class StreamEntry(val url: String, val drmEnabled: Boolean, val licenseUrl: String)

@Composable
private fun LiveGridScreen(
    service: MultiStreamPlaybackService?,
    startPlaybackService: () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("vipx_stream_library", Context.MODE_PRIVATE) }
    val sessionAuthorization = remember { mutableStateMapOf<String, String>() }
    val streams = remember {
        mutableStateListOf<StreamEntry>().apply {
            val saved = preferences.getString("stream_entries_v2", null)
            if (!saved.isNullOrBlank()) {
                runCatching {
                    val array = org.json.JSONArray(saved)
                    for (i in 0 until minOf(array.length(), 4)) {
                        val item = array.getJSONObject(i)
                        val streamUrl = item.optString("url")
                        if (streamUrl.startsWith("https://")) {
                            add(StreamEntry(streamUrl, item.optBoolean("drmEnabled"), item.optString("licenseUrl")))
                        }
                    }
                }
            } else {
                preferences.getStringSet("stream_urls", emptySet()).orEmpty().take(4).forEach { oldUrl ->
                    add(StreamEntry(oldUrl, preferences.getBoolean("drm_enabled", false), preferences.getString("license_url", "").orEmpty()))
                }
            }
        }
    }

    fun persistStreams() {
        val array = org.json.JSONArray()
        streams.forEach { entry ->
            array.put(org.json.JSONObject().put("url", entry.url)
                .put("drmEnabled", entry.drmEnabled).put("licenseUrl", entry.licenseUrl))
        }
        preferences.edit().putString("stream_entries_v2", array.toString())
            .remove("stream_urls").remove("drm_enabled").remove("license_url").remove("authorization").apply()
    }

    var url by remember { mutableStateOf("") }
    var drmEnabled by remember { mutableStateOf(false) }
    var licenseUrl by remember { mutableStateOf("") }
    var authorization by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("أضف حتى أربعة بثوث لتشغيلها معاً داخل شبكة المعاينات.") }
    var overallOperationalPercent by remember { mutableIntStateOf(0) }
    var audibleStream by remember { mutableStateOf<String?>(service?.selectedAudioStream()) }
    var clothingAgentRequest by remember { mutableStateOf(0) }
    var selectedGarmentPreset by remember { mutableStateOf(SheerGarmentCatalog.presets.first()) }

    LaunchedEffect(service, streams.size) {
        while (true) {
            val entries = streams.toList()
            val values = entries.map { entry ->
                val activePlayer = service?.playerFor(entry.url)
                if (activePlayer != null &&
                    activePlayer.playerError == null &&
                    activePlayer.playbackState == Player.STATE_READY &&
                    activePlayer.isPlaying
                ) 100 else 0
            }
            overallOperationalPercent = if (values.isEmpty()) 0 else values.average().toInt()
            delay(500)
        }
    }

    LaunchedEffect(Unit) {
        AuthorizationVault.pruneExpired(context)
        streams.filter { it.drmEnabled }.forEach { entry ->
            AuthorizationVault.load(context, entry.url)?.let { sessionAuthorization[entry.url] = it }
        }
    }

    LaunchedEffect(service) { audibleStream = service?.selectedAudioStream() }

    DisposableEffect(service) {
        service?.setAudioSelectionChangedListener { selectedUrl -> audibleStream = selectedUrl }
        onDispose { service?.setAudioSelectionChangedListener(null) }
    }

    LaunchedEffect(service, streams.size, sessionAuthorization.size) {
        if (streams.isNotEmpty()) {
            service?.let { engine ->
                var needsFreshDrmAuthorization = false
                streams.forEach { entry ->
                    // Protected credentials are restored only from the encrypted 8-hour vault.
                    if (entry.drmEnabled && !engine.activeStreamUrls().contains(entry.url) &&
                        sessionAuthorization[entry.url].isNullOrBlank()) {
                        needsFreshDrmAuthorization = true
                    } else {
                        runCatching {
                            engine.playStream(entry.url, entry.drmEnabled, entry.licenseUrl, sessionAuthorization[entry.url].orEmpty())
                        }.onFailure { message = "تعذر تشغيل أحد البثوث؛ تحقق من الرابط والترخيص والاتصال." }
                    }
                }
                if (needsFreshDrmAuthorization) {
                    message = "انتهت صلاحية بيانات Authorization أو لم تعد متاحة؛ أدخل بيانات جديدة لهذا البث المحمي."
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(GridBg).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("VIP X • أربعة بثوث متزامنة", color = GridAccent, fontSize = 23.sp)
        Text(
            "تعمل المعاينات داخل شبكة 2×2. يستمر البث الذي شغّلته حتى بعد التنقل، بينما قد تختفي صورة المعاينة عند إخفاء النافذة؛ والصوت يبقى مكتوماً حتى تختار بثاً.",
            color = Color.White, fontSize = 12.sp
        )
        OutlinedButton(
            onClick = {
                if (!Settings.canDrawOverlays(context)) {
                    context.startActivity(Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ))
                } else {
                    context.startService(Intent(context, FloatingStreamsOverlayService::class.java))
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("عرض المعاينات فوق التطبيقات الأخرى") }
        OutlinedTextField(value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("رابط بث مباشر HTTPS") }, singleLine = true)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(checked = drmEnabled, onCheckedChange = {
                drmEnabled = it
                if (!it) authorization = ""
            })
            Text("هذا البث محمي بـ Widevine", color = Color.White, fontSize = 12.sp)
        }
        if (drmEnabled) {
            OutlinedTextField(value = licenseUrl, onValueChange = { licenseUrl = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("رابط ترخيص HTTPS لهذا البث") }, singleLine = true)
            OutlinedTextField(value = authorization, onValueChange = { authorization = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Authorization لهذا البث (حفظ آمن 8 ساعات)") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
            Text("تُحفظ Authorization مشفّرة محلياً لمدة 8 ساعات لكل بث، ثم تُحذف تلقائياً. لا تُرسل إلى خادم VIP X.", color = Color(0xFF9FB2C7), fontSize = 10.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val cleanUrl = url.trim()
                val parsed = Uri.parse(cleanUrl)
                val parsedLicense = Uri.parse(licenseUrl.trim())
                val licenseValid = !drmEnabled || (parsedLicense.scheme == "https" && !parsedLicense.host.isNullOrBlank())
                when {
                    parsed.scheme != "https" || parsed.host.isNullOrBlank() -> message = "الرابط غير صالح؛ استخدم HTTPS."
                    !licenseValid -> message = "أدخل رابط ترخيص Widevine عبر HTTPS."
                    drmEnabled && authorization.isNotBlank() &&
                        !AuthorizationVault.isValidAuthorization(authorization.trim()) ->
                        message = "بيانات Authorization غير صالحة؛ الحد الأقصى 8192 حرفاً ومن دون أسطر جديدة."
                    streams.size >= 4 && streams.none { it.url == cleanUrl } ->
                        message = "الأربعة بثوث مستخدمة بالفعل. احذف بثاً قبل إضافة آخر."
                    streams.any { it.url == cleanUrl } &&
                        streams.first { it.url == cleanUrl }.drmEnabled &&
                        drmEnabled &&
                        streams.first { it.url == cleanUrl }.licenseUrl == licenseUrl.trim() &&
                        authorization.isNotBlank() -> {
                        val credential = authorization.trim()
                        sessionAuthorization[cleanUrl] = credential
                        val saved = runCatching { AuthorizationVault.save(context, cleanUrl, credential) }
                        service?.stopStream(cleanUrl)
                        startPlaybackService()
                        var restartFailed = false
                        service?.let { engine ->
                            runCatching {
                                engine.playStream(cleanUrl, true, licenseUrl.trim(), credential)
                            }.onFailure { restartFailed = true }
                        }
                        authorization = ""
                        message = when {
                            restartFailed -> "حُدّثت بيانات الترخيص، لكن تعذر إعادة تشغيل البث الآن."
                            saved.isFailure -> "تم تحديث بيانات الترخيص للجلسة الحالية، لكن تعذر حفظها بأمان؛ أدخلها مجدداً بعد إغلاق التطبيق."
                            else -> "تم تحديث بيانات الترخيص لهذا البث وإعادة تشغيله."
                        }
                    }
                    streams.any { it.url == cleanUrl } -> message = "هذا البث موجود بالفعل؛ لتحديثه اختر Widevine وأدخل رابط الترخيص نفسه وبيانات Authorization الجديدة."
                    else -> {
                        val entry = StreamEntry(cleanUrl, drmEnabled, if (drmEnabled) licenseUrl.trim() else "")
                        streams.add(entry)
                        var credentialWarning: String? = null
                        if (authorization.isNotBlank()) {
                            val credential = authorization.trim()
                            sessionAuthorization[cleanUrl] = credential
                            val saved = runCatching { AuthorizationVault.save(context, cleanUrl, credential) }
                            if (saved.isFailure) {
                                credentialWarning = "سيعمل هذا البث في الجلسة الحالية، لكن تعذر حفظ Authorization بأمان؛ ستحتاج إلى إدخاله مجدداً بعد إغلاق التطبيق."
                            }
                        }
                        persistStreams()
                        startPlaybackService()
                        var startError: String? = null
                        service?.let {
                            runCatching { it.playStream(entry.url, entry.drmEnabled, entry.licenseUrl, sessionAuthorization[entry.url].orEmpty()) }
                                .onFailure { startError = "تعذر بدء البث؛ تحقق من الرابط والترخيص والاتصال." }
                        }
                        url = ""; licenseUrl = ""; authorization = ""; drmEnabled = false
                        message = startError ?: credentialWarning ?: "تمت إضافة البث؛ يجري تشغيله مع البثوث الأخرى."
                    }
                }
            }, enabled = url.isNotBlank()) { Text("إضافة وتشغيل") }

            OutlinedButton(onClick = {
                service?.stopAll()
                audibleStream = null
                streams.clear()
                sessionAuthorization.clear()
                persistStreams()
                message = "تم إيقاف البثوث الأربعة."
            }) { Text("إيقاف الكل") }
        }

        Text(message, color = Color(0xFF9FB2C7), fontSize = 11.sp)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("مؤشر عمل VIP X", color = GridAccent, fontSize = 12.sp)
                Text("$overallOperationalPercent%", color = Color.White, fontSize = 12.sp)
            }
            LinearProgressIndicator(
                progress = overallOperationalPercent / 100f,
                modifier = Modifier.fillMaxWidth(),
                color = GridAccent,
                trackColor = GridPanel
            )
            Text(
                if (streams.isEmpty()) "لا توجد بثوث نشطة" else "النسبة = البثوث التي تعمل فعلياً ÷ إجمالي البثوث المدرجة؛ 100% يعني أن جميعها READY وتعمل.",
                color = Color(0xFF9FB2C7), fontSize = 9.sp
            )
        }
        Text(if (audibleStream == null) "الصوت: مكتوم • اختر بثاً لسماع صوته" else "الصوت يخرج من: ${streams.indexOfFirst { it.url == audibleStream } + 1}", color = GridAccent, fontSize = 11.sp)
        Text("اختر تصميم الملابس للبث المباشر", color = GridAccent, fontSize = 13.sp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SheerGarmentCatalog.presets.forEach { preset ->
                FilterChip(
                    selected = selectedGarmentPreset.id == preset.id,
                    onClick = { selectedGarmentPreset = preset },
                    label = { Text(preset.displayNameArabic, maxLines = 1) }
                )
            }
        }
        Text(
            "التصميم المختار: ${selectedGarmentPreset.displayNameArabic} • ${selectedGarmentPreset.color.name}",
            color = Color(0xFF9FB2C7), fontSize = 10.sp
        )
        OutlinedButton(
            onClick = { clothingAgentRequest += 1 },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("اعتماد التصميم وتشغيل التحليل والملابس")
        }
        ScreenContentAnalysisPanel(
            selectedGarmentColorHex = selectedGarmentPreset.color.hex,
            selectedGarmentStyle = selectedGarmentPreset.style,
            selectedGarmentLining = selectedGarmentPreset.lining,
            garmentEnabled = true,
            autoStartRequest = clothingAgentRequest,
            onBodyAnalysis = { }
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2), modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(streams, key = { _, item -> item.url }) { index, entry ->
                Card(colors = CardDefaults.cardColors(containerColor = GridPanel), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("بث ${index + 1}", color = GridAccent, fontSize = 12.sp)
                        StreamPreview(entry, sessionAuthorization[entry.url].orEmpty(), service, Modifier.fillMaxWidth().height(116.dp))
                        Text(entry.url, color = Color.White, fontSize = 9.sp, maxLines = 1)
                        Text(if (entry.drmEnabled) "Widevine • ترخيص مستقل" else "بث مباشر", color = Color(0xFF9FB2C7), fontSize = 9.sp)
                        TextButton(onClick = {
                            val nextAudio = if (audibleStream == entry.url) null else entry.url
                            val accepted = service?.selectAudioStream(nextAudio) == true
                            if (accepted) {
                                audibleStream = nextAudio
                            } else {
                                audibleStream = null
                                message = "لم يمنح النظام تركيز الصوت الآن؛ أوقف الصوت في التطبيق الآخر ثم أعد المحاولة."
                            }
                        }) {
                            Text(if (audibleStream == entry.url) "كتم هذا البث" else "اسمع هذا البث", fontSize = 11.sp)
                        }
                        TextButton(onClick = {
                            // Move this entry out of the preview grid before opening the full player.
                            val sessionKey = entry.url
                            val sessionAuth = sessionAuthorization[sessionKey].orEmpty()
                            service?.stopStream(sessionKey)
                            if (audibleStream == sessionKey) audibleStream = null
                            streams.remove(entry)
                            sessionAuthorization.remove(sessionKey)
                            // Keep encrypted credentials until their 8-hour expiry.
                            persistStreams()
                            context.startActivity(
                                Intent(context, PlayerActivity::class.java)
                                    .putExtra(PlayerActivity.EXTRA_STREAM_URL, sessionKey)
                                    .putExtra(PlayerActivity.EXTRA_DRM_ENABLED, entry.drmEnabled)
                                    .putExtra(PlayerActivity.EXTRA_DRM_LICENSE_URL, entry.licenseUrl)
                                    .putExtra(PlayerActivity.EXTRA_DRM_AUTHORIZATION, sessionAuth)
                            )
                        }) { Text("فتح المشغّل الكامل", fontSize = 11.sp) }
                        TextButton(onClick = {
                            service?.stopStream(entry.url)
                            if (audibleStream == entry.url) audibleStream = null
                            streams.remove(entry)
                            sessionAuthorization.remove(entry.url)
                            AuthorizationVault.remove(context, entry.url)
                            persistStreams()
                        }) { Text("إزالة وإيقاف", fontSize = 11.sp) }
                    }
                }
            }
        }
        Text(
            "ملاحظة: معاينات الفيديو الأربع صامتة افتراضياً لتجنب خلط أربعة مسارات صوتية؛ اختر «اسمع هذا البث» لتفعيل صوت بث واحد مع استمرار بقية الفيديوهات. عدد الفيديوهات الفعلي يعتمد على قدرة الجهاز وتراخيص البث.",
            color = Color.Gray, fontSize = 10.sp
        )
    }
}

@Composable
@OptIn(UnstableApi::class)
private fun StreamPreview(
    entry: StreamEntry,
    authorization: String,
    service: MultiStreamPlaybackService?,
    modifier: Modifier = Modifier
) {
    var player by remember(entry.url, service) { mutableStateOf<ExoPlayer?>(null) }
    var state by remember(entry.url, service) { mutableStateOf("بانتظار خدمة التشغيل…") }
    var readinessPercent by remember(entry.url, service) { mutableIntStateOf(0) }
    var videoContinuityPercent by remember(entry.url, service) { mutableIntStateOf(0) }

    LaunchedEffect(entry.url, service) {
        if (service != null) {
            runCatching {
                service.playStream(entry.url, entry.drmEnabled, entry.licenseUrl, authorization)
                player = service.playerFor(entry.url)
                state = "يعمل ضمن الشبكة"
            }.onFailure {
                state = "تعذر تشغيل البث؛ تحقق من الرابط والترخيص والاتصال."
            }
        }
    }

    DisposableEffect(service, entry.url) {
        val observedService = service
        val listener: () -> Unit = {
            val currentPlayer = observedService?.playerFor(entry.url)
            if (currentPlayer !== player) {
                player = currentPlayer
                state = if (currentPlayer == null) "تم إيقاف البث" else "يعمل ضمن الشبكة"
            }
        }
        observedService?.addStreamsChangedListener(listener)
        onDispose { observedService?.removeStreamsChangedListener(listener) }
    }

    LaunchedEffect(player, service, entry.url) {
        var previousRenderedFrames = -1
        var lastRenderedFrameAt = 0L
        var continuityStartedAt = 0L
        while (true) {
            val activePlayer = player
            val now = SystemClock.elapsedRealtime()
            val isActuallyPlaying = activePlayer != null &&
                activePlayer.playerError == null &&
                activePlayer.playbackState == Player.STATE_READY &&
                activePlayer.isPlaying
            readinessPercent = if (isActuallyPlaying) 100 else 0
            val hasVisibleOutput = service?.hasVisibleGridOutput(entry.url) == true
            val counters = activePlayer?.videoDecoderCounters
            if (counters != null) counters.ensureUpdated()
            val renderedFrames = counters?.renderedOutputBufferCount ?: 0

            if (isActuallyPlaying && hasVisibleOutput && renderedFrames > previousRenderedFrames && renderedFrames > 0) {
                if (lastRenderedFrameAt == 0L || now - lastRenderedFrameAt > 1_500L) {
                    continuityStartedAt = now
                }
                lastRenderedFrameAt = now
                previousRenderedFrames = renderedFrames
            } else if (
                !isActuallyPlaying || !hasVisibleOutput || lastRenderedFrameAt == 0L ||
                now - lastRenderedFrameAt > 1_500L
            ) {
                continuityStartedAt = 0L
                lastRenderedFrameAt = 0L
                previousRenderedFrames = renderedFrames
            }

            val continuityElapsed = if (continuityStartedAt > 0L) now - continuityStartedAt else 0L
            videoContinuityPercent = ((continuityElapsed * 100L) / 60_000L)
                .coerceIn(0L, 100L).toInt()
            delay(500)
        }
    }

    DisposableEffect(player) {
        // Capture the exact instance observed by this effect. Reading the mutable
        // Compose state again from onDispose could target a replacement player.
        val observedPlayer = player
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                state = when {
                    playbackState == Player.STATE_BUFFERING -> "جارٍ التحميل…"
                    playbackState == Player.STATE_READY && observedPlayer?.isPlaying == true -> "يعمل • مباشر"
                    playbackState == Player.STATE_READY -> "جاهز • ينتظر التشغيل"
                    playbackState == Player.STATE_ENDED -> "انتهى البث"
                    else -> "في الانتظار"
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val activePlayer = observedPlayer
                state = when {
                    activePlayer?.playerError != null -> "خطأ: ${activePlayer.playerError?.errorCodeName}"
                    activePlayer?.playbackState == Player.STATE_BUFFERING -> "جارٍ التحميل…"
                    activePlayer?.playbackState == Player.STATE_READY && isPlaying -> "يعمل • مباشر"
                    activePlayer?.playbackState == Player.STATE_READY -> "جاهز • ينتظر التشغيل"
                    activePlayer?.playbackState == Player.STATE_ENDED -> "انتهى البث"
                    else -> "في الانتظار"
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Media3 has already applied its load-error retry policy before this terminal callback.
                // The service releases terminally failed players; never keep a stale view reference.
                player = null
                val code = error.errorCodeName.uppercase()
                state = when {
                    "NETWORK" in code || "TIMEOUT" in code ->
                        "خطأ: تعذر الاتصال بمصدر البث؛ افحص الإنترنت ثم أعد المحاولة."
                    "BAD_HTTP_STATUS" in code || "INVALID_HTTP" in code ->
                        "خطأ: مصدر البث رفض الطلب أو أن الرابط لم يعد صالحاً."
                    "DRM" in code ->
                        "خطأ: تعذر التحقق من ترخيص البث؛ راجع بيانات الترخيص والصلاحية."
                    "DECOD" in code ->
                        "خطأ: تعذر فك ترميز الفيديو على هذا الجهاز أو لهذا المصدر."
                    "MANIFEST" in code || "PARS" in code ->
                        "خطأ: صيغة البث أو ملف الفهرسة غير صالح."
                    else ->
                        "خطأ: تعذر تشغيل البث؛ تحقق من الرابط والاتصال والترخيص."
                }
            }
        }
        observedPlayer?.let { activePlayer ->
            activePlayer.addListener(listener)
            // A player may already be READY before this composable attaches.
            state = when {
                activePlayer.playerError != null -> "خطأ: ${activePlayer.playerError?.errorCodeName}"
                activePlayer.playbackState == Player.STATE_BUFFERING -> "جارٍ التحميل…"
                activePlayer.playbackState == Player.STATE_READY && activePlayer.isPlaying -> "يعمل • مباشر"
                activePlayer.playbackState == Player.STATE_READY -> "جاهز • ينتظر التشغيل"
                activePlayer.playbackState == Player.STATE_ENDED -> "انتهى البث"
                else -> "في الانتظار"
            }
        }
        onDispose { observedPlayer?.removeListener(listener) }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (state.startsWith("خطأ:") ||
            state.startsWith("تعذر التشغيل:") ||
            state.startsWith("تعذر تشغيل البث") ||
            state.startsWith("تعذر بدء المحاولة") ||
            state.startsWith("تم إيقاف البث")) {
            TextButton(onClick = {
                runCatching {
                    service?.playStream(entry.url, entry.drmEnabled, entry.licenseUrl, authorization)
                    player = service?.playerFor(entry.url)
                    state = if (player == null) "تعذر بدء المحاولة" else "إعادة المحاولة…"
                }.onFailure {
                    state = "تعذر تشغيل البث؛ تحقق من الرابط والترخيص والاتصال."
                }
            }, enabled = service != null) {
                Text("إعادة المحاولة", fontSize = 10.sp)
            }
        }
        AndroidView(
            factory = { PlayerView(it).apply {
                useController = false
                service?.attachGridPlayerView(entry.url, this)
            } },
            modifier = Modifier.fillMaxWidth().height(88.dp),
            update = { view -> service?.attachGridPlayerView(entry.url, view) },
            onRelease = { view -> service?.detachGridPlayerView(entry.url, view) }
        )
        Text(state, color = GridAccent, fontSize = 10.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("جاهزية البث", color = Color(0xFF9FB2C7), fontSize = 9.sp)
            Text("$readinessPercent%", color = if (readinessPercent == 100) GridAccent else Color(0xFF9FB2C7), fontSize = 9.sp)
        }
        LinearProgressIndicator(
            progress = readinessPercent / 100f,
            modifier = Modifier.fillMaxWidth(),
            color = GridAccent,
            trackColor = GridBg
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("ثبات الصورة • 60 ثانية", color = Color(0xFF9FB2C7), fontSize = 9.sp)
            Text(
                if (videoContinuityPercent == 100) "اجتاز المدة" else "$videoContinuityPercent%",
                color = if (videoContinuityPercent == 100) GridAccent else Color(0xFF9FB2C7),
                fontSize = 9.sp
            )
        }
        LinearProgressIndicator(
            progress = videoContinuityPercent / 100f,
            modifier = Modifier.fillMaxWidth(),
            color = GridAccent,
            trackColor = GridBg
        )
        Text(
            "يُحسب التقدم من عدّاد إطارات الفيديو التي رُسمت فعلياً مع ظهور نافذة المعاينة؛ توقف الإطارات لأكثر من 1.5 ثانية يعيد العد إلى الصفر.",
            color = Color.Gray,
            fontSize = 8.sp
        )
    }
}
