package com.vipx.ultimate

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class MediaRuntimeInstrumentedTest {
    @Test
    fun encryptedMp4DecryptsAndDecodesOnAndroidMediaCodec() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val mediaFile = createSampleMp4(context.cacheDir)
        val original = mediaFile.readBytes()
        assertTrue("Generated MP4 is empty", original.isNotEmpty())

        try {
            val encrypted = ByteArrayOutputStream()
            VipxEncryptedMedia.encrypt(
                ByteArrayInputStream(original),
                encrypted,
                "android-runtime-test".toCharArray(),
                "video/mp4",
                4096
            )

            val decrypted = ByteArrayOutputStream()
            val mime = VipxEncryptedMedia.decrypt(
                ByteArrayInputStream(encrypted.toByteArray()),
                decrypted,
                "android-runtime-test".toCharArray()
            )
            assertEquals("video/mp4", mime)
            assertArrayEquals(original, decrypted.toByteArray())
            mediaFile.writeBytes(decrypted.toByteArray())

            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                extractor.setDataSource(mediaFile.absolutePath)
                val videoTrack: Int = (0 until extractor.trackCount).firstOrNull { trackIndex: Int ->
                    extractor.getTrackFormat(trackIndex)
                        .getString(MediaFormat.KEY_MIME)
                        ?.startsWith("video/") == true
                } ?: throw AssertionError("Android MediaExtractor could not find a video track")
                extractor.selectTrack(videoTrack)
                val format = extractor.getTrackFormat(videoTrack)
                val mimeType = format.getString(MediaFormat.KEY_MIME)!!
                val decoderName = MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
                assertNotNull("No Android decoder for $mimeType", decoderName)
                decoder = MediaCodec.createByCodecName(decoderName!!)
                decoder.configure(format, null, null, 0)
                decoder.start()

                val info = MediaCodec.BufferInfo()
                val deadline = System.currentTimeMillis() + 10000
                var inputEnded = false
                var decodedOutput = false
                while (System.currentTimeMillis() < deadline && !decodedOutput) {
                    if (!inputEnded) {
                        val inputIndex = decoder.dequeueInputBuffer(10000)
                        if (inputIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inputIndex)!!
                            inputBuffer.clear()
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inputIndex, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputEnded = true
                            } else {
                                decoder.queueInputBuffer(
                                    inputIndex, 0, sampleSize,
                                    extractor.sampleTime, extractor.sampleFlags
                                )
                                extractor.advance()
                            }
                        }
                    }
                    val outputIndex = decoder.dequeueOutputBuffer(info, 10000)
                    if (outputIndex >= 0) {
                        if (info.size > 0) decodedOutput = true
                        decoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
                assertTrue("Android MediaCodec did not decode a video frame", decodedOutput)
            } finally {
                runCatching { decoder?.stop() }
                decoder?.release()
                extractor.release()
            }
        } finally {
            mediaFile.delete()
        }
    }

    private fun createSampleMp4(cacheDir: File): File {
        val width = 64
        val height = 64
        val mime = "video/avc"
        val format = MediaFormat.createVideoFormat(mime, width, height)
        val encoderInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                    info.getCapabilitiesForType(mime).colorFormats.any {
                        it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ||
                            it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                    }
            } ?: throw AssertionError("No Android AVC encoder with YUV420 input is available")

        val capabilities = encoderInfo.getCapabilitiesForType(mime)
        val colorFormat = capabilities.colorFormats.first {
            it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar ||
                it == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        }
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
        format.setInteger(MediaFormat.KEY_BIT_RATE, 64000)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, 1)
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)

        val outputFile = File(cacheDir, "vipx-generated-${System.nanoTime()}.mp4")
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            encoder = MediaCodec.createByCodecName(encoderInfo.name)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val frameBytes = ByteArray(width * height * 3 / 2) { index ->
                when {
                    index < width * height -> 96.toByte()
                    else -> 128.toByte()
                }
            }
            val inputDeadline = System.currentTimeMillis() + 10000
            var frameQueued = false
            while (!frameQueued && System.currentTimeMillis() < inputDeadline) {
                val inputIndex = encoder.dequeueInputBuffer(10000)
                if (inputIndex >= 0) {
                    val input = encoder.getInputBuffer(inputIndex)
                        ?: throw AssertionError("AVC encoder returned a null input buffer")
                    input.clear()
                    assertTrue("AVC encoder input buffer is too small", input.remaining() >= frameBytes.size)
                    input.put(frameBytes)
                    encoder.queueInputBuffer(
                        inputIndex, 0, frameBytes.size, 0L,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    frameQueued = true
                }
            }
            assertTrue("Timed out queuing a video frame", frameQueued)

            val info = MediaCodec.BufferInfo()
            val outputDeadline = System.currentTimeMillis() + 15000
            var encoderEnded = false
            var trackIndex = -1
            while (!encoderEnded && System.currentTimeMillis() < outputDeadline) {
                when (val outputIndex = encoder.dequeueOutputBuffer(info, 10000)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        assertFalse("Encoder changed output format more than once", muxerStarted)
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                    else -> if (outputIndex >= 0) {
                        val output = encoder.getOutputBuffer(outputIndex)
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            assertTrue("AVC encoder emitted data before muxer start", muxerStarted)
                            val sample = output ?: throw AssertionError("AVC encoder returned a null output buffer")
                            sample.position(info.offset)
                            sample.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, sample, info)
                        }
                        encoderEnded = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        encoder.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            assertTrue("Timed out waiting for AVC encoder output", encoderEnded)
            assertTrue("AVC encoder produced no MP4 track", muxerStarted && trackIndex >= 0)
        } finally {
            runCatching { encoder?.stop() }
            encoder?.release()
            if (muxerStarted) runCatching { muxer?.stop() }
            muxer?.release()
        }
        assertTrue("Generated MP4 file was not written", outputFile.isFile && outputFile.length() > 0)
        return outputFile
    }
}
