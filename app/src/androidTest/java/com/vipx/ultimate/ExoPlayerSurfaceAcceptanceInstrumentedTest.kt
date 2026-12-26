package com.vipx.ultimate

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.SurfaceView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo as Media3CodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class ExoPlayerSurfaceAcceptanceInstrumentedTest {
    @Test
    fun visiblePlayerViewReceivesAdvancingFramesForSixtyContinuousSeconds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = createDeterministicVideoFixture(context.cacheDir)
        val playbackStartedAt = AtomicLong(0L)
        val firstFrame = CountDownLatch(1)
        val visibleState = AtomicBoolean(false)
        val playingState = AtomicBoolean(false)
        var renderedFrames = 0
        val firstFrameAt = AtomicLong(0L)
        val error = arrayOfNulls<PlaybackException>(1)
        val scenario = ActivityScenario.launch(PlaybackSurfaceTestActivity::class.java)
        var player: ExoPlayer? = null
        var playerView: PlayerView? = null
        var outputSurface: SurfaceView? = null
        try {
            scenario.onActivity { activity ->
                val view = PlayerView(activity).apply { useController = false; visibility = View.VISIBLE; alpha = 1f }
                outputSurface = view.videoSurfaceView as? SurfaceView
                    ?: throw AssertionError("PlayerView did not create its expected SurfaceView output")
                val source = DataSource.Factory { ByteArrayDataSource(fixture) }
                val created = ExoPlayer.Builder(activity).setMediaSourceFactory(DefaultMediaSourceFactory(source)).build()
                created.addAnalyticsListener(object : AnalyticsListener {
                    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                        firstFrameAt.compareAndSet(0L, SystemClock.elapsedRealtime())
                        firstFrame.countDown()
                    }
                })
                created.addListener(object : Player.Listener {
                    override fun onPlayerError(playbackException: PlaybackException) { error[0] = playbackException }
                })
                view.player = created
                activity.attachPlayerView(view)
                player = created
                playerView = view
                created.repeatMode = Player.REPEAT_MODE_ONE
                created.setMediaItem(MediaItem.fromUri(Uri.parse("vipx-test://fixture/deterministic.mp4")))
                playbackStartedAt.set(SystemClock.elapsedRealtime())
                created.prepare()
                created.play()
            }
            assertTrue("No rendered first frame within 15 seconds", firstFrame.await(15, TimeUnit.SECONDS))
            assertNull("ExoPlayer reported an error", error[0])
            val view = requireNotNull(playerView)
            val surfaceView = requireNotNull(outputSurface)
            val activePlayer = requireNotNull(player)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                assertTrue("PlayerView is detached", view.isAttachedToWindow)
                assertTrue("PlayerView is not visible", view.visibility == View.VISIBLE && view.isShown)
                assertTrue("PlayerView has no visible area", view.width > 0 && view.height > 0)
                assertTrue("Video SurfaceView is detached", surfaceView.isAttachedToWindow)
                assertTrue("Android output Surface is invalid", surfaceView.holder.surface.isValid)
                assertSame("PlayerView is not bound to the tested player", activePlayer, view.player)
            }

            val tracker = VideoContinuityTracker()
            val firstLatency = firstFrameAt.get() - playbackStartedAt.get()
            val deadline = playbackStartedAt.get() + 85_000L
            val renderedFrameDeltas = mutableListOf<Int>()
            var previousRenderedFrameCount = 0
            while (SystemClock.elapsedRealtime() < deadline && tracker.elapsedSeconds(SystemClock.elapsedRealtime()) < 60L) {
                val now = SystemClock.elapsedRealtime()
                scenario.onActivity { activity ->
                    val counters = activePlayer.videoDecoderCounters
                    counters?.ensureUpdated()
                    renderedFrames = counters?.renderedOutputBufferCount ?: 0
                    visibleState.set(view.isAttachedToWindow && view.isShown && view.width > 0 && view.height > 0 &&
                        view.player === activePlayer && surfaceView.isAttachedToWindow &&
                        surfaceView.holder.surface.isValid && activity.window.decorView.isShown)
                    playingState.set(activePlayer.playerError == null &&
                        activePlayer.playbackState == Player.STATE_READY && activePlayer.isPlaying)
                }
                renderedFrameDeltas.add((renderedFrames - previousRenderedFrameCount).coerceAtLeast(0))
                previousRenderedFrameCount = renderedFrames
                tracker.update(now, renderedFrames, playingState.get(), visibleState.get())
                assertNull("Playback failed during the acceptance window", error[0])
                Thread.sleep(250L)
            }

            // Re-sample at the acceptance boundary. The final state must still be
            // playing and attached; a successful earlier poll is not enough.
            val finalSampleAt = SystemClock.elapsedRealtime()
            scenario.onActivity { activity ->
                val counters = activePlayer.videoDecoderCounters
                counters?.ensureUpdated()
                renderedFrames = counters?.renderedOutputBufferCount ?: 0
                visibleState.set(view.isAttachedToWindow && view.isShown && view.width > 0 && view.height > 0 &&
                    view.player === activePlayer && surfaceView.isAttachedToWindow &&
                    surfaceView.holder.surface.isValid && activity.window.decorView.isShown)
                playingState.set(activePlayer.playerError == null &&
                    activePlayer.playbackState == Player.STATE_READY && activePlayer.isPlaying)
            }
            tracker.update(finalSampleAt, renderedFrames, playingState.get(), visibleState.get())
            assertNull("Playback failed at the acceptance boundary", error[0])

            val continuousSeconds = tracker.elapsedSeconds(SystemClock.elapsedRealtime())
            val report = "result=" + (if (continuousSeconds >= 60L) "PASS" else "FAIL") +
                "\nfirst_frame_latency_ms=" + firstLatency +
                "\nrendered_frame_count=" + renderedFrames +
                "\nrendered_frame_deltas=" + renderedFrameDeltas.joinToString(",") +
                "\ncontinuous_seconds=" + continuousSeconds +
                "\nplayer_error=" + (error[0]?.errorCodeName ?: "none") +
                "\ndevice=" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL +
                "\napi=" + android.os.Build.VERSION.SDK_INT
            Log.i("VIPX_SURFACE_ACCEPTANCE", report)
            File(context.cacheDir, "vipx-surface-acceptance-report.txt").writeText(report)
            assertTrue("Visible rendered output did not remain continuous for 60 seconds:\n" + report, continuousSeconds >= 60L)
            assertTrue("No rendered video frame batches were observed:\n" + report, renderedFrames > 0)
        } finally {
            runCatching { scenario.onActivity { player?.release() } }
            scenario.close()
            fixture.fill(0)
        }
    }

    @Test
    fun audioOnlyMediaHasNoVideoFormatOrRenderedFirstFrame() {
        val scenario = ActivityScenario.launch(PlaybackSurfaceTestActivity::class.java)
        val ready = CountDownLatch(1)
        val firstFrame = CountDownLatch(1)
        var player: ExoPlayer? = null
        try {
            scenario.onActivity { activity ->
                val view = PlayerView(activity).apply { useController = false }
                val source = DataSource.Factory { ByteArrayDataSource(createPcmWaveFixture()) }
                val created = ExoPlayer.Builder(activity).setMediaSourceFactory(DefaultMediaSourceFactory(source)).build()
                created.addAnalyticsListener(object : AnalyticsListener {
                    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                        firstFrame.countDown()
                    }
                })
                created.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) ready.countDown()
                    }
                })
                view.player = created
                activity.attachPlayerView(view)
                player = created
                created.setMediaItem(MediaItem.fromUri(Uri.parse("vipx-test://fixture/audio.wav")))
                created.prepare()
                created.play()
            }
            assertTrue("Audio fixture did not become ready", ready.await(10, TimeUnit.SECONDS))
            scenario.onActivity { assertNull("Audio-only source unexpectedly exposed a video format", player?.videoFormat) }
            assertFalse("Audio-only source rendered a video frame", firstFrame.await(1, TimeUnit.SECONDS))
        } finally {
            runCatching { scenario.onActivity { player?.release() } }
            scenario.close()
        }
    }

    @Test
    fun unavailableVideoDecoderRaisesExoPlayerDecoderFailure() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = createDeterministicVideoFixture(context.cacheDir)
        val failed = CountDownLatch(1)
        val decoderError = arrayOfNulls<PlaybackException>(1)
        val scenario = ActivityScenario.launch(PlaybackSurfaceTestActivity::class.java)
        var player: ExoPlayer? = null
        try {
            scenario.onActivity { activity ->
                val view = PlayerView(activity).apply { useController = false }
                val source = DataSource.Factory { ByteArrayDataSource(fixture) }
                val noDecoders = object : MediaCodecSelector {
                    override fun getDecoderInfos(
                        mimeType: String,
                        requiresSecureDecoder: Boolean,
                        requiresTunnelingDecoder: Boolean
                    ): List<Media3CodecInfo> = emptyList()
                }
                val renderers = DefaultRenderersFactory(activity).setMediaCodecSelector(noDecoders)
                val created = ExoPlayer.Builder(activity, renderers)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(source))
                    .build()
                created.addListener(object : Player.Listener {
                    override fun onPlayerError(playbackException: PlaybackException) {
                        decoderError[0] = playbackException
                        failed.countDown()
                    }
                })
                view.player = created
                activity.attachPlayerView(view)
                player = created
                created.setMediaItem(MediaItem.fromUri(Uri.parse("vipx-test://fixture/no-decoder.mp4")))
                created.prepare()
                created.play()
            }
            assertTrue("ExoPlayer did not report the deliberately unavailable video decoder", failed.await(15, TimeUnit.SECONDS))
            assertTrue(
                "Expected a decoder initialization/selection error, got " + decoderError[0]?.errorCodeName,
                decoderError[0]?.errorCodeName?.contains("DECOD", ignoreCase = true) == true
            )
            Log.i("VIPX_SURFACE_ACCEPTANCE", "negative_decoder_error=" + decoderError[0]?.errorCodeName)
        } finally {
            runCatching { scenario.onActivity { player?.release() } }
            scenario.close()
            fixture.fill(0)
        }
    }

    @Test
    fun malformedVideoSourceRaisesPlaybackError() {
        val scenario = ActivityScenario.launch(PlaybackSurfaceTestActivity::class.java)
        val failed = CountDownLatch(1)
        var player: ExoPlayer? = null
        try {
            scenario.onActivity { activity ->
                val view = PlayerView(activity).apply { useController = false }
                val source = DataSource.Factory { ByteArrayDataSource(ByteArray(4096) { i -> (i * 31).toByte() }) }
                val created = ExoPlayer.Builder(activity).setMediaSourceFactory(DefaultMediaSourceFactory(source)).build()
                created.addListener(object : Player.Listener {
                    override fun onPlayerError(playbackException: PlaybackException) { failed.countDown() }
                })
                view.player = created
                activity.attachPlayerView(view)
                player = created
                created.setMediaItem(MediaItem.fromUri(Uri.parse("vipx-test://fixture/broken.mp4")))
                created.prepare()
                created.play()
            }
            assertTrue("Malformed media did not produce an ExoPlayer error", failed.await(10, TimeUnit.SECONDS))
        } finally {
            runCatching { scenario.onActivity { player?.release() } }
            scenario.close()
        }
    }

    @Test
    fun surfaceDetachResetsContinuityGate() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 10, true, true))
        assertEquals(1, tracker.update(2_000L, 40, true, true))
        assertEquals(0, tracker.update(2_100L, 45, true, false))
        assertEquals(0L, tracker.elapsedSeconds(3_000L))
    }

    @Test
    fun detachingTheActualPlayerViewSurfaceResetsContinuityGate() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = createDeterministicVideoFixture(context.cacheDir)
        val firstFrame = CountDownLatch(1)
        val scenario = ActivityScenario.launch(PlaybackSurfaceTestActivity::class.java)
        var player: ExoPlayer? = null
        var view: PlayerView? = null
        try {
            scenario.onActivity { activity ->
                val surface = PlayerView(activity).apply { useController = false }
                val source = DataSource.Factory { ByteArrayDataSource(fixture) }
                val created = ExoPlayer.Builder(activity).setMediaSourceFactory(DefaultMediaSourceFactory(source)).build()
                created.addAnalyticsListener(object : AnalyticsListener {
                    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                        firstFrame.countDown()
                    }
                })
                surface.player = created
                activity.attachPlayerView(surface)
                player = created
                view = surface
                created.setMediaItem(MediaItem.fromUri(Uri.parse("vipx-test://fixture/detach.mp4")))
                created.prepare()
                created.play()
            }
            assertTrue("No frame was rendered before surface-detach test", firstFrame.await(15, TimeUnit.SECONDS))
            val tracker = VideoContinuityTracker()
            var renderedFrames = 0
            scenario.onActivity {
                val counters = requireNotNull(player).videoDecoderCounters
                counters?.ensureUpdated()
                renderedFrames = counters?.renderedOutputBufferCount ?: 0
                assertTrue("No decoder output was rendered before detachment", renderedFrames > 0)
            }
            assertEquals(0, tracker.update(1_000L, renderedFrames, true, true))
            assertEquals(1, tracker.update(2_000L, renderedFrames + 1, true, true))
            scenario.onActivity { activity -> activity.detachPlayerView(requireNotNull(view)) }
            scenario.onActivity {
                assertFalse("PlayerView remained attached after removal", requireNotNull(view).isAttachedToWindow)
                assertNull("Detached PlayerView still owns the ExoPlayer", requireNotNull(view).player)
            }
            assertEquals(0, tracker.update(2_100L, renderedFrames + 2, true, false))
            assertEquals(0L, tracker.elapsedSeconds(3_000L))
        } finally {
            runCatching { scenario.onActivity { player?.release() } }
            scenario.close()
            fixture.fill(0)
        }
    }

    @Test
    fun stalledRenderedFrameCounterResetsContinuityGate() {
        val tracker = VideoContinuityTracker()
        assertEquals(0, tracker.update(1_000L, 10, true, true))
        assertEquals(1, tracker.update(2_000L, 40, true, true))
        assertEquals(0, tracker.update(3_501L, 40, true, true))
        assertEquals(0L, tracker.elapsedSeconds(3_600L))
    }

    private fun createPcmWaveFixture(): ByteArray {
        val sampleRate = 16_000
        val pcm = ByteArray(sampleRate * 2)
        for (i in 0 until sampleRate) {
            val sample = (kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 6000.0).toInt()
            pcm[i * 2] = sample.toByte()
            pcm[i * 2 + 1] = (sample shr 8).toByte()
        }
        val out = ByteArrayOutputStream()
        fun intLe(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun shortLe(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray(Charsets.US_ASCII)); intLe(36 + pcm.size)
        out.write("WAVEfmt ".toByteArray(Charsets.US_ASCII)); intLe(16)
        shortLe(1); shortLe(1); intLe(sampleRate); intLe(sampleRate * 2); shortLe(2); shortLe(16)
        out.write("data".toByteArray(Charsets.US_ASCII)); intLe(pcm.size); out.write(pcm)
        return out.toByteArray()
    }

    private fun createDeterministicVideoFixture(cacheDir: File): ByteArray {
        val width = 320
        val height = 180
        val mime = "video/avc"
        val format = MediaFormat.createVideoFormat(mime, width, height)
        val encoderInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } &&
                info.getCapabilitiesForType(mime).colorFormats.any {
                    it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ||
                        it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                }
        } ?: throw AssertionError("No AVC YUV420 encoder available on this device")
        val color = encoderInfo.getCapabilitiesForType(mime).colorFormats.first {
            it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ||
                it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        }
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, color)
        format.setInteger(MediaFormat.KEY_BIT_RATE, 500_000)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, 30)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        val file = File(cacheDir, "vipx-surface-" + System.nanoTime() + ".mp4")
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var track = -1
        try {
            encoder = MediaCodec.createByCodecName(encoderInfo.name)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo()
            var frameIndex = 0
            var inputEnded = false
            var outputEnded = false
            val deadline = SystemClock.elapsedRealtime() + 30_000L
            while (!outputEnded && SystemClock.elapsedRealtime() < deadline) {
                if (!inputEnded) {
                    val inputIndex = encoder.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val input = encoder.getInputBuffer(inputIndex) ?: error("Null AVC input buffer")
                        input.clear()
                        if (frameIndex < 90) {
                            val bytes = yuvFrame(width, height, color, frameIndex)
                            check(input.remaining() >= bytes.size) { "AVC input buffer too small" }
                            input.put(bytes)
                            encoder.queueInputBuffer(inputIndex, 0, bytes.size, frameIndex * 33_333L, 0)
                            frameIndex++
                        } else {
                            encoder.queueInputBuffer(inputIndex, 0, 0, frameIndex * 33_333L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        }
                    }
                }
                when (val outputIndex = encoder.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER, MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxerStarted) { "AVC output format changed twice" }
                        track = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    else -> if (outputIndex >= 0) {
                        val output = encoder.getOutputBuffer(outputIndex)
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            check(muxerStarted) { "AVC samples arrived before muxer start" }
                            val sample = output ?: error("Null AVC output buffer")
                            sample.position(info.offset)
                            sample.limit(info.offset + info.size)
                            muxer.writeSampleData(track, sample, info)
                        }
                        outputEnded = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            check(outputEnded) { "Timed out encoding deterministic fixture" }
            check(muxerStarted && track >= 0) { "Fixture has no video track" }
        } finally {
            runCatching { encoder?.stop() }
            encoder?.release()
            if (muxerStarted) runCatching { muxer?.stop() }
            muxer?.release()
        }
        check(file.isFile && file.length() > 0L) { "Fixture file is empty" }
        return try { file.readBytes() } finally { file.delete() }
    }

    private fun yuvFrame(width: Int, height: Int, color: Int, index: Int): ByteArray {
        val ySize = width * height
        val chroma = ySize / 4
        val bytes = ByteArray(ySize + chroma * 2)
        for (y in 0 until height) for (x in 0 until width) {
            bytes[y * width + x] = (16 + ((x + index * 3) % 200)).toByte()
        }
        if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) {
            java.util.Arrays.fill(bytes, ySize, ySize + chroma, 128.toByte())
            java.util.Arrays.fill(bytes, ySize + chroma, bytes.size, 128.toByte())
        } else {
            var p = ySize
            while (p < bytes.size) { bytes[p++] = 128.toByte(); bytes[p++] = 128.toByte() }
        }
        return bytes
    }
}
