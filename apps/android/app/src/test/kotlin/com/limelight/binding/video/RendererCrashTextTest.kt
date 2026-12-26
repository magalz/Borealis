package com.limelight.binding.video

import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import com.google.common.truth.Truth.assertThat
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.PreferenceConfiguration.FormatOption
import org.junit.Test

private const val RENDERER = "com.limelight.binding.video.MediaCodecDecoderRenderer"
private const val BUILD_CONFIG = "com.limelight.BuildConfig"

/** The classes that write the text of a crash, or hold what stands between its lines. */
private val TEXT_CLASSES =
    listOf(
        "$RENDERER\$RendererException",
        "$RENDERER\$RendererException\$Companion",
        "$RENDERER\$DecoderHungException",
        "com.limelight.binding.video.RendererCrashText",
    )

/**
 * Characterizes the whole text of a `RendererException`, letter for letter: with every part that it
 * can have, with none of the optional ones, and in a release build. The state of the renderer is
 * written by name, with a value of its own for each number, so that no two can change places.
 */
class RendererCrashTextTest : RendererTestBase() {
    private val failure = IllegalArgumentException("boom")

    /** A renderer of an Android 12 device with a decoder for each codec and no value twice. */
    private fun full(): MediaCodecDecoderRenderer {
        device(
            DeviceBuild(
                sdk = Build.VERSION_CODES.S,
                performanceClass = Build.VERSION_CODES.TIRAMISU,
            )
        )
        deviceSoc("Qualcomm", "SM8250")
        install(
            decoder("vendor.test.avc.decoder", "video/avc", "3840x2160", "30-45"),
            decoder("c2.test.hevc.decoder", "video/hevc", "2560x1440", "50-70"),
            decoder("vendor.test.av1.decoder", "video/av01", "1920x1080", "80-95"),
        )
        val prefs = prefs {
            videoFormat = FormatOption.FORCE_AV1
            bitrate = 30_000
            framePacing = PreferenceConfiguration.FRAME_PACING_CAP_FPS
        }
        return renderer(prefs, crashCount = 2).apply {
            writeMember("videoFormat", 0x2000)
            writeMember("initialWidth", 1280)
            writeMember("initialHeight", 720)
            writeMember("refreshRate", 90)
            writeMember("configuredFormat", format("configured"))
            writeMember("inputFormat", format("input"))
            writeMember("outputFormat", format("output"))
            writeMember("adaptivePlayback", true)
            writeMember("refFrameInvalidationActive", true)
            writeMember("fusedIdrFrame", true)
            writeMember("numVpsIn", 11)
            writeMember("numSpsIn", 12)
            writeMember("numPpsIn", 13)
            writeMember("numFramesIn", 14)
            writeMember("numFramesOut", 15)
            readMember<VideoStats>("globalVideoStats").apply {
                totalFramesReceived = 20
                totalFramesRendered = 19
                framesLost = 18
                frameLossEvents = 17
                totalTimeMs = 240
                decoderTimeMs = 100
            }
        }
    }

    private fun decoder(
        name: String,
        mime: String,
        largest: String,
        rates: String,
    ): MediaCodecInfo =
        limitedCodec(name, mime) {
            sizeRange = "64x64-$largest"
            measuredRates = mapOf("1280x720" to rates)
        }

    private fun format(name: String) = MediaFormat().apply { setString("which", name) }

    private val fullLines =
        listOf(
            "EarlyOutputErrorFormat: 2000",
            "AVC Decoder: vendor.test.avc.decoder",
            "HEVC Decoder: c2.test.hevc.decoder",
            "AV1 Decoder: vendor.test.av1.decoder",
            "AVC supported width range: [64, 3840]",
            "AVC achievable FPS range: [30.0, 45.0]",
            "HEVC supported width range: [64, 2560]",
            "HEVC achievable FPS range: [50.0, 70.0]",
            "AV1 supported width range: [64, 1920]",
            "AV1 achievable FPS range: [80.0, 95.0]",
            "Configured format: {which=configured}",
            "Input format: {which=input}",
            "Output format: {which=output}",
            "Adaptive playback: true",
            "GL Renderer: Adreno (TM) 640",
            "SOC: Qualcomm - SM8250",
            "Performance class: 33",
            "Consecutive crashes: 2",
            "RFI active: true",
            "Using modern SPS patching: true",
            "Fused IDR frames: true",
            "Video dimensions: 1280x720",
            "FPS target: 90",
            "Bitrate: 30000 Kbps",
            "CSD stats: 11, 12, 13",
            "Frames in-out: 14, 15",
            "Total frames received: 20",
            "Total frames rendered: 19",
            "Frame losses: 18 in 17 loss events",
            "Average end-to-end client latency: 12ms",
            "Average hardware decoder latency: 5ms",
            "Frame pacing mode: ${PreferenceConfiguration.FRAME_PACING_CAP_FPS}",
            "Diagnostic Info: android.media.MediaCodec.error_neg_38",
            "Recoverable: true",
            "Transient: false",
            "Codec Error Code: -38",
            "android.media.MediaCodec\$CodecException: dead",
        )

    private fun codecFailure() =
        codecException(errorCode = -38, actionCode = ACTION_RECOVERABLE, message = "dead")

    /** A renderer of an Android 11 device with no decoder, no setup and no GL renderer. */
    private fun bare(): MediaCodecDecoderRenderer {
        device(DeviceBuild(sdk = Build.VERSION_CODES.R))
        install()
        return renderer(glRenderer = null)
    }

    private val bareLines =
        listOf(
            "PreSPSErrorFormat: 0",
            "AVC Decoder: (none)",
            "HEVC Decoder: (none)",
            "AV1 Decoder: (none)",
            "Configured format: null",
            "Input format: null",
            "Output format: null",
            "Adaptive playback: false",
            "GL Renderer: null",
            "Consecutive crashes: 0",
            "RFI active: false",
            "Using modern SPS patching: true",
            "Fused IDR frames: false",
            "Video dimensions: 0x0",
            "FPS target: 0",
            "Bitrate: 20000 Kbps",
            "CSD stats: 0, 0, 0",
            "Frames in-out: 0, 0",
            "Total frames received: 0",
            "Total frames rendered: 0",
            "Frame losses: 0 in 0 loss events",
            "Average end-to-end client latency: 0ms",
            "Average hardware decoder latency: 0ms",
            "Frame pacing mode: 0",
            "java.lang.IllegalArgumentException: boom",
        )

    private fun report(
        renderer: MediaCodecDecoderRenderer,
        cause: Exception,
        loader: ClassLoader = renderer.javaClass.classLoader!!,
    ): Any {
        val type = Class.forName("$RENDERER\$RendererException", true, loader)
        val constructor =
            type.getDeclaredConstructor(
                MediaCodecDecoderRenderer::class.java,
                Exception::class.java,
            )
        constructor.isAccessible = true
        return constructor.newInstance(renderer, cause)
    }

    private fun hung(loader: ClassLoader): Any {
        val type = Class.forName("$RENDERER\$DecoderHungException", true, loader)
        val constructor = type.getDeclaredConstructor(Int::class.javaPrimitiveType)
        constructor.isAccessible = true
        return constructor.newInstance(5000)
    }

    /**
     * Runs [block] with a loader of copies of the [TEXT_CLASSES] that see a `BuildConfig.DEBUG` of
     * false, as in a release build: the copy of `BuildConfig` parses "false" where it parsed
     * "true".
     */
    private fun inReleaseBuild(block: (ClassLoader) -> Unit) {
        val sandbox = checkNotNull(MediaCodecDecoderRenderer::class.java.classLoader)
        val copies =
            object : ClassLoader(sandbox) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> {
                    if (name != BUILD_CONFIG && name !in TEXT_CLASSES) {
                        return super.loadClass(name, resolve)
                    }
                    findLoadedClass(name)?.let {
                        return it
                    }
                    val path = name.replace('.', '/') + ".class"
                    var bytes =
                        sandbox.getResourceAsStream(path)?.use { it.readBytes() }
                            ?: throw ClassNotFoundException(name)
                    if (name == BUILD_CONFIG) bytes = release(bytes)
                    return defineClass(name, bytes, 0, bytes.size)
                }
            }
        assertThat(copies.loadClass(BUILD_CONFIG).getField("DEBUG").getBoolean(null)).isFalse()
        block(copies)
    }

    /** The class file of `BuildConfig` with "false" for the one text "true" of its constants. */
    private fun release(buildConfig: ByteArray): ByteArray {
        // The entry of a text in the constant pool: the tag 1, two bytes of length, the text.
        val debug = "\u0001\u0000\u0004true"
        val text = buildConfig.toString(Charsets.ISO_8859_1)
        check(text.split(debug).size == 2) { "BuildConfig does not hold one text \"true\"" }
        return text.replace(debug, "\u0001\u0000\u0005false").toByteArray(Charsets.ISO_8859_1)
    }

    @Test
    fun `the whole text of a renderer that has everything`() {
        val report = report(full(), codecFailure())

        assertThat(report.toString()).isEqualTo(fullLines.joinToString("\n"))
    }

    @Test
    fun `the whole text of a renderer that has nothing`() {
        val report = report(bare(), failure)

        assertThat(report.toString()).isEqualTo(bareLines.joinToString("\n"))
    }

    @Test
    fun `the text is fixed when the exception is made`() {
        val renderer = bare()
        val report = report(renderer, failure)

        renderer.writeMember("numPpsIn", 1)
        renderer.writeMember("numFramesIn", 1)
        renderer.writeMember("videoFormat", 1)
        renderer.writeMember("adaptivePlayback", true)

        assertThat(report.toString()).isEqualTo(bareLines.joinToString("\n"))
    }

    @Test
    fun `a release build puts a bar between the parts of the text`() {
        val renderer = full()
        val cause = codecFailure()

        inReleaseBuild { copies ->
            assertThat(report(renderer, cause, copies).toString())
                .isEqualTo(fullLines.joinToString(" | "))
            assertThat(hung(copies).toString())
                .isEqualTo("Hang time: 5000 ms | $RENDERER\$DecoderHungException")
        }
    }
}
