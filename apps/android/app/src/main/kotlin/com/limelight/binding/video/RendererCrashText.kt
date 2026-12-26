package com.limelight.binding.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.os.Build
import android.util.Range
import com.limelight.BuildConfig
import java.util.Locale

private const val EARLY_OUTPUT_SECONDS = 30

/** The text of a decoder crash: how far the stream had got, the decoders, settings and counters. */
internal object RendererCrashText {
    // BuildConfig.DEBUG is not a constant, so this is set when the class is first used.
    val DELIMITER: String = if (BuildConfig.DEBUG) "\n" else " | "

    fun generateText(
        renderer: MediaCodecDecoderRenderer,
        originalException: Exception,
    ): String {
        var str = errorStage(renderer)

        val avcDecoder = renderer.decoders.avcDecoder
        val hevcDecoder = renderer.decoders.hevcDecoder
        val av1Decoder = renderer.decoders.av1Decoder

        str += "Format: " + "%x".format(Locale.ROOT, renderer.video.videoFormat) + DELIMITER
        str += "AVC Decoder: " + (avcDecoder?.name ?: "(none)") + DELIMITER
        str += "HEVC Decoder: " + (hevcDecoder?.name ?: "(none)") + DELIMITER
        str += "AV1 Decoder: " + (av1Decoder?.name ?: "(none)") + DELIMITER
        str += optionalDecoderLines("AVC", avcDecoder, "video/avc", renderer)
        str += optionalDecoderLines("HEVC", hevcDecoder, "video/hevc", renderer)
        str += optionalDecoderLines("AV1", av1Decoder, "video/av01", renderer)
        str += settingsLines(renderer)

        if (originalException is MediaCodec.CodecException) {
            str += codecExceptionLines(originalException)
        }

        str += originalException.toString()

        return str
    }

    /** How far the stream had got, as the first word of the text. */
    private fun errorStage(renderer: MediaCodecDecoderRenderer): String =
        if (
            renderer.parameterSets.numVpsIn == 0 &&
                renderer.parameterSets.numSpsIn == 0 &&
                renderer.parameterSets.numPpsIn == 0
        ) {
            "PreSPSError"
        } else if (renderer.parameterSets.numSpsIn > 0 && renderer.parameterSets.numPpsIn == 0) {
            "PrePPSError"
        } else if (renderer.parameterSets.numPpsIn > 0 && renderer.numFramesIn == 0) {
            "PreIFrameError"
        } else if (renderer.numFramesIn > 0 && renderer.output.outputFormat == null) {
            "PreOutputConfigError"
        } else if (renderer.output.outputFormat != null && renderer.output.numFramesOut == 0) {
            "PreOutputError"
        } else if (
            renderer.output.numFramesOut <= renderer.video.refreshRate * EARLY_OUTPUT_SECONDS
        ) {
            "EarlyOutputError"
        } else {
            "ErrorWhileStreaming"
        }

    /** The width range and the frame rate range of a decoder, for the size of the stream. */
    private fun rangeLines(
        label: String,
        caps: MediaCodecInfo.VideoCapabilities,
        renderer: MediaCodecDecoderRenderer,
    ): String {
        val widthRange: Range<Int> = caps.supportedWidths
        var str = "$label supported width range: $widthRange$DELIMITER"
        try {
            val fpsRange: Range<Double>? =
                caps.getAchievableFrameRatesFor(
                    renderer.video.initialWidth,
                    renderer.video.initialHeight,
                )
            str += "$label achievable FPS range: $fpsRange$DELIMITER"
        } catch (ignored: IllegalArgumentException) {
            str += "$label achievable FPS range: UNSUPPORTED!$DELIMITER"
        }
        return str
    }

    // BOREALIS: an AVC, HEVC or AV1 decoder may be one that throws for its capabilities, which
    // has none to report
    private fun optionalDecoderLines(
        label: String,
        decoder: MediaCodecInfo?,
        mimeType: String,
        renderer: MediaCodecDecoderRenderer,
    ): String {
        if (decoder == null) {
            return ""
        }
        val capabilities =
            capabilitiesOrNull(decoder, mimeType)
                ?: return "$label capabilities: UNREADABLE!$DELIMITER"
        val caps = capabilities.videoCapabilities.orNpe("The $label video capabilities")
        return rangeLines(label, caps, renderer)
    }

    private fun settingsLines(renderer: MediaCodecDecoderRenderer): String {
        var str = ""
        str += "Configured format: ${renderer.configuredFormat}$DELIMITER"
        str += "Input format: ${renderer.inputFormat}$DELIMITER"
        str += "Output format: ${renderer.output.outputFormat}$DELIMITER"
        str += "Adaptive playback: ${renderer.adaptivePlayback}$DELIMITER"
        str += "GL Renderer: ${renderer.glRenderer}$DELIMITER"
        // str += "Build fingerprint: " + Build.FINGERPRINT + DELIMITER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            str += "SOC: ${Build.SOC_MANUFACTURER} - ${Build.SOC_MODEL}$DELIMITER"
            str += "Performance class: ${Build.VERSION.MEDIA_PERFORMANCE_CLASS}$DELIMITER"
            // The Java had the vendor parameters of the decoder here, commented out.
        }
        str += "Consecutive crashes: ${renderer.consecutiveCrashCount}$DELIMITER"
        str += "RFI active: ${renderer.spsPatcher.refFrameInvalidationActive}$DELIMITER"
        str += "Using modern SPS patching: true$DELIMITER"
        str += "Fused IDR frames: ${renderer.fusedIdrFrame}$DELIMITER"
        str +=
            "Video dimensions: ${renderer.video.initialWidth}x${renderer.video.initialHeight}$DELIMITER"
        str += "FPS target: ${renderer.video.refreshRate}$DELIMITER"
        str += "Bitrate: ${renderer.prefs.bitrate} Kbps$DELIMITER"
        str +=
            "CSD stats: ${renderer.parameterSets.numVpsIn}, ${renderer.parameterSets.numSpsIn}, ${renderer.parameterSets.numPpsIn}$DELIMITER"
        str += "Frames in-out: ${renderer.numFramesIn}, ${renderer.output.numFramesOut}$DELIMITER"
        str +=
            "Total frames received: ${renderer.stats.globalVideoStats.totalFramesReceived}$DELIMITER"
        str +=
            "Total frames rendered: ${renderer.stats.globalVideoStats.totalFramesRendered}$DELIMITER"
        str +=
            "Frame losses: ${renderer.stats.globalVideoStats.framesLost} in " +
                "${renderer.stats.globalVideoStats.frameLossEvents} loss events$DELIMITER"
        str +=
            "Average end-to-end client latency: ${renderer.getAverageEndToEndLatency()}ms" +
                DELIMITER
        str +=
            "Average hardware decoder latency: ${renderer.getAverageDecoderLatency()}ms" + DELIMITER
        str += "Frame pacing mode: ${renderer.prefs.framePacing}$DELIMITER"
        return str
    }

    private fun codecExceptionLines(originalException: MediaCodec.CodecException): String {
        var str = ""
        str += "Diagnostic Info: ${originalException.diagnosticInfo}$DELIMITER"
        str += "Recoverable: ${originalException.isRecoverable}$DELIMITER"
        str += "Transient: ${originalException.isTransient}$DELIMITER"

        str += "Codec Error Code: ${originalException.errorCode}$DELIMITER"
        return str
    }
}
