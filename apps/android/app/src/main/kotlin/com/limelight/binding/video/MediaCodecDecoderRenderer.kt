package com.limelight.binding.video

import android.app.Activity
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Range
import android.view.Choreographer
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import com.limelight.BuildConfig
import com.limelight.LimeLog
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.host.video.FirstFrameSignal
import io.github.magalz.borealis.host.video.HdrRestartReuse
import io.github.magalz.borealis.host.video.HevcSpsMonitor
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.DecodeTimeCounts
import io.github.magalz.borealis.stream.DecodeTimeLog
import io.github.magalz.borealis.stream.DecodeTimeTracker
import io.github.magalz.borealis.stream.PerfSnapshotSink
import io.github.magalz.borealis.stream.PerfSnapshots
import io.github.magalz.borealis.stream.PerfWindow
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import org.jcodec.codecs.h264.H264Utils
import org.jcodec.codecs.h264.io.model.SeqParameterSet
import org.jcodec.codecs.h264.io.model.VUIParameters

// The markers of the import groups of the Java, which ktfmt sorts together:
// BOREALIS: first-frame signal for the stream startup guard (host.video)
// BOREALIS: keeps the first IDR across the HDR decoder restart (host.video)
// BOREALIS: HEVC SPS diagnostics (host.video)
// BOREALIS: stream.perf
// BOREALIS: logs what the decoder did per window (stream.perf)
// BOREALIS: pairs outputs with inputs by timestamp (stream.perf)
// BOREALIS: structured performance numbers (stream.perf)

private const val CR_MAX_TRIES = 10
private const val CR_RECOVERY_TYPE_NONE = 0
private const val CR_RECOVERY_TYPE_RESTART = 2
private const val CR_RECOVERY_TYPE_RESET = 3

// Each thread that touches the MediaCodec object or any associated buffers must have a flag
// here and must call doCodecRecoveryIfRequired() on a regular basis.
private const val CR_FLAG_INPUT_THREAD = 0x1
private const val CR_FLAG_RENDER_THREAD = 0x2
private const val CR_FLAG_CHOREOGRAPHER = 0x4
private const val CR_FLAG_ALL =
    CR_FLAG_INPUT_THREAD or CR_FLAG_RENDER_THREAD or CR_FLAG_CHOREOGRAPHER

private const val EXCEPTION_REPORT_DELAY_MS = 3000
private const val OUTPUT_BUFFER_QUEUE_LIMIT = 2

private const val MAX_AVC_DIMENSION = 4096
private const val HDR_STATIC_INFO_SIZE = 25
private const val INPUT_BUFFER_TIMEOUT_US = 10000L
private const val OUTPUT_BUFFER_TIMEOUT_US = 50000L
private const val QUIESCE_WAIT_MS = 1000L
private const val LONG_DEQUEUE_MS = 20
private const val DECODER_HUNG_MS = 5000
private const val STATS_WINDOW_MS = 1000
private const val MICROS_PER_MILLI = 1000
private const val HALF_MILLI_US = 500
private const val MAX_DECODE_TIME_US = 1000000L

// Within 80% of the next frame, in nanoseconds of a second.
private const val FRAME_DUE_NUMERATOR_NS = 800000000
private const val SHORT_START_SEQUENCE_LENGTH = 3
private const val LONG_START_SEQUENCE_LENGTH = 4
private const val PROFILE_BASELINE = 66
private const val PROFILE_HIGH = 100
private const val LOG2_MAX_MV_LENGTH = 16
private const val REPLAYED_SPS_SIZE = 128
private const val SPS_NAL_HEADER: Byte = 0x67
private const val EARLY_OUTPUT_SECONDS = 30

// What initializeDecoder answers when it cannot set the decoder up: no usable AVC decoder, no HEVC
// or AV1 decoder, a format that no decoder handles, and a decoder that no format configures.
private const val ERROR_AVC_UNAVAILABLE = -1
private const val ERROR_DECODER_UNAVAILABLE = -2
private const val ERROR_UNKNOWN_FORMAT = -3
private const val ERROR_CONFIGURATION_FAILED = -5

private const val MIME_AVC = "video/avc"
private const val MIME_HEVC = "video/hevc"
private const val MIME_AV1 = "video/av01"

// LargeClass and TooManyFunctions stay because the class waits for its split (Sprint 18d backlog).
@Suppress("LargeClass", "TooManyFunctions")
class MediaCodecDecoderRenderer(
    private val activity: Activity,
    private val prefs: PreferenceConfiguration,
    private val crashListener: CrashListener,
    private val consecutiveCrashCount: Int,
    requestedHdr: Boolean,
    private val glRenderer: String?,
) : VideoDecoderRenderer(), Choreographer.FrameCallback {
    // BOREALIS: raised once, when the first output buffer is released for rendering
    @JvmField val firstFrameSignal = FirstFrameSignal()
    // BOREALIS: logs the stream profile, never affects decoding
    private val hevcSpsMonitor: HevcSpsMonitor
    // BOREALIS: set by setHdrMode, used once by the IDR CSD fetch
    private val hdrRestartReuse = HdrRestartReuse()

    private var avcDecoder: MediaCodecInfo? = null
    private var hevcDecoder: MediaCodecInfo? = null
    private var av1Decoder: MediaCodecInfo? = null

    private val vpsBuffers = ArrayList<ByteArray>()
    private val spsBuffers = ArrayList<ByteArray>()
    private val ppsBuffers = ArrayList<ByteArray>()
    private var submittedCsd = false
    // BOREALIS: setHdrMode (control stream thread) and setup each write one of currentHdrMetadata
    // and videoDecoder and read the other, so both are volatile: a stale read on both sides would
    // lose the HDR restart
    @Volatile private var currentHdrMetadata: ByteArray? = null

    private var nextInputBufferIndex = -1
    private var nextInputBuffer: ByteBuffer? = null

    @Volatile private var videoDecoder: MediaCodec? = null
    private var rendererThread: Thread? = null
    private var adaptivePlayback = false
    private var directSubmit = false
    private var fusedIdrFrame = false
    private var constrainedHighProfile = false
    private var refFrameInvalidationAvc = false
    private var refFrameInvalidationHevc = false
    private var refFrameInvalidationAv1 = false
    private var optimalSlicesPerFrame: Byte = 0
    private var refFrameInvalidationActive = false
    private var initialWidth = 0
    private var initialHeight = 0
    private var videoFormat = 0
    private var renderTarget: SurfaceHolder? = null
    @Volatile private var stopping = false
    private var reportedCrash = false

    // BOREALIS: the in-game overlay asks for structured numbers at runtime, whatever the preference
    // says (stream.perf)
    @Volatile private var perfEnabled = false
    @Volatile private var perfSink: PerfSnapshotSink? = null
    // BOREALIS: the audio delay for the overlay, asked when a snapshot is built; the stream
    // activity sets the source of its audio renderer (stream.perf)
    @Volatile private var audioDelaySource: () -> Int? = { null }
    private var audioDelayFailureLogged = false

    private val codecRecoveryType = AtomicInteger(CR_RECOVERY_TYPE_NONE)
    private val codecRecoveryMonitor = Any()

    // BOREALIS: runs when a request for a recovery finds one pending, before the request looks at
    // which one. The tests stop the renderer here: the two steps are two calls on an AtomicInteger,
    // whose methods are final, so no other seam can come between them (BORE-157)
    @Suppress("VarCouldBeVal") private var afterFailedRecoveryRequest: () -> Unit = {}

    private var codecRecoveryThreadQuiescedFlags = 0
    private var codecRecoveryAttempts = 0

    private var inputFormat: MediaFormat? = null
    private var outputFormat: MediaFormat? = null
    private var configuredFormat: MediaFormat? = null

    private var needsBaselineSpsHack = false
    private var savedSps: SeqParameterSet? = null
    // The profile the stream said, before the hack made savedSps say baseline
    private var savedSpsProfileIdc = 0

    private var initialException: RendererException? = null
    private var initialExceptionTimestamp = 0L

    private val activeWindowVideoStats = VideoStats()
    private val lastWindowVideoStats = VideoStats()
    private val globalVideoStats = VideoStats()

    private var lastTimestampUs = 0L
    private var gotFrameNumber = false
    private var lastFrameNumber = 0
    private var baseTimestampUs = 0L
    private var refreshRate = 0

    private val outputBufferQueue = LinkedBlockingQueue<Int>()
    // BOREALIS: input timestamps of the frames in the decoder, guarded by its own monitor
    // (stream.perf)
    private val decodeTimeTracker = DecodeTimeTracker()
    private var lastRenderedFrameTimeNanos = 0L
    private var choreographerHandlerThread: HandlerThread? = null
    private var choreographerHandler: Handler? = null

    private var numSpsIn = 0
    private var numPpsIn = 0
    private var numVpsIn = 0
    private var numFramesIn = 0
    private var numFramesOut = 0

    init {
        val avc = findAvcDecoder()
        avcDecoder = avc
        if (avc != null) {
            LimeLog.info("Selected AVC decoder: " + avc.name)
        } else {
            LimeLog.warning("No AVC decoder found")
        }

        val hevc = findHevcDecoder(prefs, requestedHdr)
        hevcDecoder = hevc
        if (hevc != null) {
            LimeLog.info("Selected HEVC decoder: " + hevc.name)
        } else {
            LimeLog.info("No HEVC decoder found")
        }
        // BOREALIS: HEVC SPS diagnostics
        hevcSpsMonitor = HevcSpsMonitor.forDecoder(hevc, requestedHdr, BuildConfig.DEBUG)

        val av1 = findAv1Decoder(prefs)
        av1Decoder = av1
        if (av1 != null) {
            LimeLog.info("Selected AV1 decoder: " + av1.name)
        } else {
            LimeLog.info("No AV1 decoder found")
        }

        // Set attributes that are queried in getCapabilities(). This must be done here
        // because getCapabilities() may be called before setup() in current versions of the common
        // library. The limitation of this is that we don't know whether we're using HEVC or AVC.
        var avcOptimalSlicesPerFrame = 0
        var hevcOptimalSlicesPerFrame = 0
        if (avc != null) {
            directSubmit = MediaCodecHelper.decoderCanDirectSubmit(avc.name)
            refFrameInvalidationAvc =
                MediaCodecHelper.decoderSupportsRefFrameInvalidationAvc(avc.name, prefs.height)
            avcOptimalSlicesPerFrame =
                MediaCodecHelper.getDecoderOptimalSlicesPerFrame(avc.name).toInt()

            if (directSubmit) {
                LimeLog.info("Decoder " + avc.name + " will use direct submit")
            }
            if (refFrameInvalidationAvc) {
                LimeLog.info(
                    "Decoder " + avc.name + " will use reference frame invalidation for AVC"
                )
            }
            LimeLog.info(
                "Decoder " + avc.name + " wants " + avcOptimalSlicesPerFrame + " slices per frame"
            )
        }

        if (hevc != null) {
            refFrameInvalidationHevc =
                MediaCodecHelper.decoderSupportsRefFrameInvalidationHevc(hevc)
            hevcOptimalSlicesPerFrame =
                MediaCodecHelper.getDecoderOptimalSlicesPerFrame(hevc.name).toInt()

            if (refFrameInvalidationHevc) {
                LimeLog.info(
                    "Decoder " + hevc.name + " will use reference frame invalidation for HEVC"
                )
            }

            LimeLog.info(
                "Decoder " + hevc.name + " wants " + hevcOptimalSlicesPerFrame + " slices per frame"
            )
        }

        if (av1 != null) {
            refFrameInvalidationAv1 = MediaCodecHelper.decoderSupportsRefFrameInvalidationAv1(av1)

            if (refFrameInvalidationAv1) {
                LimeLog.info(
                    "Decoder " + av1.name + " will use reference frame invalidation for AV1"
                )
            }
        }

        // Use the larger of the two slices per frame preferences
        optimalSlicesPerFrame = maxOf(avcOptimalSlicesPerFrame, hevcOptimalSlicesPerFrame).toByte()
        LimeLog.info("Requesting $optimalSlicesPerFrame slices per frame")

        if (consecutiveCrashCount % 2 == 1) {
            refFrameInvalidationAvc = false
            refFrameInvalidationHevc = false
            LimeLog.warning("Disabling RFI due to previous crash")
        }
    }

    // The inherited Java used these without a check, so a call before the field was set failed
    // with a NullPointerException at that point. Keep the exception.
    private fun requireDecoder(): MediaCodec = videoDecoder.orNpe("The video decoder")

    private fun requireInputBuffer(): ByteBuffer = nextInputBuffer.orNpe("The input buffer")

    private fun findAvcDecoder(): MediaCodecInfo? =
        MediaCodecHelper.findProbableSafeDecoder(
            "video/avc",
            MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
        ) ?: MediaCodecHelper.findFirstDecoder("video/avc")

    private fun decoderCanMeetPerformancePoint(
        caps: MediaCodecInfo.VideoCapabilities,
        prefs: PreferenceConfiguration,
    ): Boolean =
        meetsPerformancePoints(caps, prefs)
            ?: meetsAchievableFrameRates(caps, prefs)
            // As a last resort, we will use areSizeAndRateSupported() which is explicitly NOT a
            // performance metric, but it can work at least for the purpose of determining if
            // the codec is going to die when given a stream with the specified settings.
            ?: caps.areSizeAndRateSupported(prefs.width, prefs.height, prefs.fps.toDouble())

    // The answer of the performance points (Android 10 and later), or null when there is no
    // performance point data to go by.
    private fun meetsPerformancePoints(
        caps: MediaCodecInfo.VideoCapabilities,
        prefs: PreferenceConfiguration,
    ): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null
        }
        val targetPerfPoint =
            MediaCodecInfo.VideoCapabilities.PerformancePoint(prefs.width, prefs.height, prefs.fps)
        val perfPoints = caps.supportedPerformancePoints ?: return null

        // If we find a performance point that covers our target, we're good to go. With
        // performance point data and none that covers it, the specified streaming settings are
        // not met.
        return perfPoints.any { it.covers(targetPerfPoint) }
    }

    // The answer of the achievable frame rates, or null when the decoder has none for this size.
    private fun meetsAchievableFrameRates(
        caps: MediaCodecInfo.VideoCapabilities,
        prefs: PreferenceConfiguration,
    ): Boolean? =
        try {
            // We'll ask the decoder what it can do for us at this resolution and see if our
            // requested frame rate falls below or inside the range of achievable frame rates.
            val fpsRange: Range<Double>? =
                caps.getAchievableFrameRatesFor(prefs.width, prefs.height)
            fpsRange?.let { prefs.fps <= it.upper }
        } catch (ignored: IllegalArgumentException) {
            // Video size not supported at any frame rate
            false
        }

    // BOREALIS: HEVC and AV1 may use a decoder that throws for its capabilities, as AVC may, and
    // that decoder has no capabilities to ask about (what the Main10 answers and the crash text
    // do), so a read that throws gives null.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun capabilitiesOrNull(
        decoder: MediaCodecInfo,
        mimeType: String,
    ): MediaCodecInfo.CodecCapabilities? =
        try {
            decoder.getCapabilitiesForType(mimeType)
        } catch (e: Exception) {
            null
        }

    private fun decoderCanMeetPerformancePointWithHevcAndNotAvc(
        hevcDecoderInfo: MediaCodecInfo,
        avcDecoderInfo: MediaCodecInfo,
        prefs: PreferenceConfiguration,
    ): Boolean {
        // BOREALIS: a decoder taken because it throws for its capabilities has none to read, so it
        // cannot be shown to meet the point
        val avcCapabilities = capabilitiesOrNull(avcDecoderInfo, "video/avc")
        val hevcCapabilities = capabilitiesOrNull(hevcDecoderInfo, "video/hevc")
        if (avcCapabilities == null || hevcCapabilities == null) {
            return false
        }
        val avcCaps = avcCapabilities.videoCapabilities
        val hevcCaps = hevcCapabilities.videoCapabilities

        // The Java passed the capabilities on and failed with a NullPointerException where it
        // used them, so the HEVC ones are checked only when the AVC decoder cannot meet the point.
        if (decoderCanMeetPerformancePoint(avcCaps.orNpe("The AVC video capabilities"), prefs)) {
            return false
        }
        return decoderCanMeetPerformancePoint(hevcCaps.orNpe("The HEVC video capabilities"), prefs)
    }

    private fun findHevcDecoder(
        prefs: PreferenceConfiguration,
        requestedHdr: Boolean,
    ): MediaCodecInfo? {
        // Don't return anything if H.264 is forced
        if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_H264) {
            return null
        }

        // We don't try the first HEVC decoder. We'd rather fall back to hardware accelerated AVC
        // instead
        //
        // BOREALIS: except when every HEVC decoder throws for its capabilities, so that the search
        // skipped them all: AVC has taken the first decoder in that case, and so does HEVC now.
        //
        // We need HEVC Main profile, so we could pass that constant to findProbableSafeDecoder,
        // however some decoders (at least Qualcomm's Snapdragon 805) don't properly report support
        // for even required levels of HEVC.
        val hevcDecoderInfo =
            MediaCodecHelper.findProbableSafeDecoder("video/hevc", -1)
                ?: MediaCodecHelper.findDecoderWhenAllThrow("video/hevc")
        if (hevcDecoderInfo != null) {
            if (!MediaCodecHelper.decoderIsWhitelistedForHevc(hevcDecoderInfo)) {
                LimeLog.info(
                    "Found HEVC decoder, but it's not whitelisted - " + hevcDecoderInfo.name
                )

                val avc = avcDecoder
                if (prefs.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC) {
                    // Force HEVC enabled if the user asked for it
                    LimeLog.info("Forcing HEVC enabled despite non-whitelisted decoder")
                } else if (requestedHdr) {
                    // HDR implies HEVC forced on, since HEVCMain10HDR10 is required for HDR.
                    LimeLog.info("Forcing HEVC enabled for HDR streaming")
                } else if (prefs.width > MAX_AVC_DIMENSION || prefs.height > MAX_AVC_DIMENSION) {
                    // > 4K streaming also requires HEVC, so force it on there too.
                    LimeLog.info("Forcing HEVC enabled for over 4K streaming")
                } else if (
                    avc != null &&
                        decoderCanMeetPerformancePointWithHevcAndNotAvc(hevcDecoderInfo, avc, prefs)
                ) {
                    // Use HEVC if the H.264 decoder is unable to meet the performance point
                    LimeLog.info("Using non-whitelisted HEVC decoder to meet performance point")
                } else {
                    return null
                }
            }
        }

        return hevcDecoderInfo
    }

    private fun findAv1Decoder(prefs: PreferenceConfiguration): MediaCodecInfo? {
        // For now, don't use AV1 unless explicitly requested
        if (prefs.videoFormat != PreferenceConfiguration.FormatOption.FORCE_AV1) {
            return null
        }

        // BOREALIS: or the first AV1 decoder when every one of them throws for its capabilities
        val decoderInfo =
            MediaCodecHelper.findProbableSafeDecoder("video/av01", -1)
                ?: MediaCodecHelper.findDecoderWhenAllThrow("video/av01")
        if (decoderInfo != null) {
            if (!MediaCodecHelper.isDecoderWhitelistedForAv1(decoderInfo)) {
                LimeLog.info("Found AV1 decoder, but it's not whitelisted - " + decoderInfo.name)

                // The user asked for AV1 (checked above), so it is enabled anyway
                LimeLog.info("Forcing AV1 enabled despite non-whitelisted decoder")
            }
        }

        return decoderInfo
    }

    fun setRenderTarget(renderTarget: SurfaceHolder?) {
        this.renderTarget = renderTarget
    }

    fun isHevcSupported(): Boolean = hevcDecoder != null

    fun isAvcSupported(): Boolean = avcDecoder != null

    fun isHevcMain10Hdr10Supported(): Boolean {
        val decoder = hevcDecoder ?: return false
        val capabilities = capabilitiesOrNull(decoder, "video/hevc")

        for (profileLevel in capabilities?.profileLevels.orEmpty()) {
            if (profileLevel.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10) {
                LimeLog.info("HEVC decoder " + decoder.name + " supports HEVC Main10 HDR10")
                return true
            }
        }

        return false
    }

    fun isAv1Supported(): Boolean = av1Decoder != null

    fun isAv1Main10Supported(): Boolean {
        val decoder = av1Decoder ?: return false
        val capabilities = capabilitiesOrNull(decoder, "video/av01")

        for (profileLevel in capabilities?.profileLevels.orEmpty()) {
            if (profileLevel.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10) {
                LimeLog.info("AV1 decoder " + decoder.name + " supports AV1 Main 10 HDR10")
                return true
            }
        }

        return false
    }

    // Game and the tests call this as a function, as they did in Java.
    fun getPreferredColorSpace(): Int {
        // Default to Rec 709 which is probably better supported on modern devices.
        return MoonBridge.COLORSPACE_REC_709
    }

    fun getPreferredColorRange(): Int {
        return if (prefs.fullRange) {
            MoonBridge.COLOR_RANGE_FULL
        } else {
            MoonBridge.COLOR_RANGE_LIMITED
        }
    }

    // BOREALIS: turns the per-second performance window on or off at runtime (stream.perf)
    fun setPerfEnabled(enabled: Boolean) {
        perfEnabled = enabled
    }

    // BOREALIS: receives a PerfSnapshot about once a second while the window is on (stream.perf)
    fun setPerfSink(sink: PerfSnapshotSink?) {
        perfSink = sink
    }

    // BOREALIS: where a snapshot reads the audio delay in ms, null while it is not known
    // (stream.perf)
    fun setAudioDelaySource(source: () -> Int?) {
        audioDelaySource = source
    }

    // BOREALIS: the name of the decoder of the active video format, for Session info (stream.perf)
    fun getDecoderName(): String? {
        var decoder: MediaCodecInfo? = null
        if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
            decoder = avcDecoder
        } else if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
            decoder = hevcDecoder
        } else if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
            decoder = av1Decoder
        }
        return decoder?.name
    }

    // BOREALIS: the source belongs to the stream activity and runs on the native video submit
    // thread: one that throws has no delay to show, and its failure is logged once, not thrown into
    // the JNI callback (stream.perf)
    @Suppress("TooGenericExceptionCaught")
    private fun audioDelayOrNull(): Int? =
        try {
            audioDelaySource()
        } catch (e: Exception) {
            if (!audioDelayFailureLogged) {
                audioDelayFailureLogged = true
                LimeLog.warning("The audio delay source failed, the overlay has no audio delay: $e")
            }
            null
        }

    // BOREALIS: builds the snapshot of the last two windows, the same numbers the text overlay
    // shows (stream.perf)
    private fun pushPerfSnapshot() {
        val sink = perfSink ?: return
        val lastTwo = VideoStats()
        lastTwo.add(lastWindowVideoStats)
        lastTwo.add(activeWindowVideoStats)
        val elapsedMs = SystemClock.uptimeMillis() - lastTwo.measurementStartTimestamp
        sink.onPerf(
            PerfSnapshots.from(
                PerfWindow(
                    lastTwo.totalFrames,
                    lastTwo.totalFramesReceived,
                    lastTwo.totalFramesRendered,
                    lastTwo.framesLost,
                    lastTwo.decoderTimeUs, // BOREALIS: stream.perf
                    lastTwo.framesWithHostProcessingLatency,
                    lastTwo.minHostProcessingLatency.code,
                    lastTwo.maxHostProcessingLatency.code,
                    lastTwo.totalHostProcessingLatency,
                    lastTwo.totalBytes,
                    elapsedMs,
                ),
                MoonBridge.getEstimatedRttInfo(),
                audioDelayOrNull(),
            )
        )
    }

    fun getActiveVideoFormat(): Int {
        return videoFormat
    }

    private fun createBaseMediaFormat(mimeType: String): MediaFormat {
        val format = MediaFormat.createVideoFormat(mimeType, initialWidth, initialHeight)

        format.setInteger(MediaFormat.KEY_FRAME_RATE, refreshRate)

        // Populate keys for adaptive playback
        if (adaptivePlayback) {
            format.setInteger(MediaFormat.KEY_MAX_WIDTH, initialWidth)
            format.setInteger(MediaFormat.KEY_MAX_HEIGHT, initialHeight)
        }

        format.setInteger(
            MediaFormat.KEY_COLOR_RANGE,
            if (getPreferredColorRange() == MoonBridge.COLOR_RANGE_FULL) {
                MediaFormat.COLOR_RANGE_FULL
            } else {
                MediaFormat.COLOR_RANGE_LIMITED
            },
        )

        // If the stream is HDR-capable, the decoder will detect transitions in color standards
        // rather than us hardcoding them into the MediaFormat.
        if ((getActiveVideoFormat() and MoonBridge.VIDEO_FORMAT_MASK_10BIT) == 0) {
            // Set color format keys when not in HDR mode, since we know they won't change
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            when (getPreferredColorSpace()) {
                MoonBridge.COLORSPACE_REC_709 ->
                    format.setInteger(
                        MediaFormat.KEY_COLOR_STANDARD,
                        MediaFormat.COLOR_STANDARD_BT709,
                    )
            }
        }

        return format
    }

    private fun configureAndStartDecoder(format: MediaFormat) {
        // Set HDR metadata if present
        val hdrMetadataBytes = currentHdrMetadata
        if (hdrMetadataBytes != null) {
            val hdrStaticInfo =
                ByteBuffer.allocate(HDR_STATIC_INFO_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            val hdrMetadata = ByteBuffer.wrap(hdrMetadataBytes).order(ByteOrder.LITTLE_ENDIAN)

            // Create a HDMI Dynamic Range and Mastering InfoFrame as defined by CTA-861.3
            hdrStaticInfo.put(0.toByte()) // Metadata type
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // RX
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // RY
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // GX
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // GY
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // BX
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // BY
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // White X
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // White Y
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // Max mastering luminance
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // Min mastering luminance
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // Max content luminance
            hdrStaticInfo.putShort(hdrMetadata.getShort()) // Max frame average luminance

            hdrStaticInfo.rewind()
            format.setByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO, hdrStaticInfo)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            format.removeKey(MediaFormat.KEY_HDR_STATIC_INFO)
        }

        LimeLog.info("Configuring with format: $format")

        requireDecoder().configure(format, renderTarget.orNpe("The render target").surface, null, 0)

        configuredFormat = format

        // After reconfiguration, we must resubmit CSD buffers
        submittedCsd = false
        vpsBuffers.clear()
        spsBuffers.clear()
        ppsBuffers.clear()

        // This will contain the actual accepted input format attributes
        inputFormat = requireDecoder().inputFormat
        LimeLog.info("Input format: $inputFormat")

        requireDecoder().setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT)

        // Start the decoder
        requireDecoder().start()
    }

    // Kept (BORE-180): an IOException of the last try leaves wrapped in a RuntimeException, as it
    // did, and a caller may expect that type.
    @Suppress("TooGenericExceptionThrown")
    private fun tryConfigureDecoder(
        selectedDecoderInfo: MediaCodecInfo,
        format: MediaFormat,
        throwOnCodecError: Boolean,
        lastTry: Boolean,
    ): Boolean {
        var configured = false
        try {
            videoDecoder = MediaCodec.createByCodecName(selectedDecoderInfo.name)
            configureAndStartDecoder(format)
            LimeLog.info(
                "Using codec " +
                    selectedDecoderInfo.name +
                    " for hardware decoding " +
                    format.getString(MediaFormat.KEY_MIME)
            )
            configured = true
        } catch (e: IllegalArgumentException) {
            rethrowIf(throwOnCodecError, e)
            recordFailedTry(selectedDecoderInfo.name, e, lastTry)
        } catch (e: IllegalStateException) {
            rethrowIf(throwOnCodecError, e)
            recordFailedTry(selectedDecoderInfo.name, e, lastTry)
        } catch (e: IOException) {
            if (throwOnCodecError) {
                throw RuntimeException(e)
            }
            recordFailedTry(selectedDecoderInfo.name, e, lastTry)
        } finally {
            val decoder = videoDecoder
            if (!configured && decoder != null) {
                decoder.release()
                videoDecoder = null
            }
        }
        return configured
    }

    private fun rethrowIf(wanted: Boolean, e: Exception) {
        if (wanted) {
            throw e
        }
    }

    // A try that is thrown is logged where it is handled, not here.
    private fun recordFailedTry(decoderName: String, e: Exception, lastTry: Boolean) {
        val level = if (lastTry) LogLevel.ERROR else LogLevel.DEBUG
        BorealisLog.log(
            level,
            LogTag.VIDEO,
            "Could not set up the decoder $decoderName",
            throwable = e,
        )
    }

    fun initializeDecoder(throwOnCodecError: Boolean): Int {
        val mimeType = activeMimeType()
        val selectedDecoderInfo = mimeType?.let { decoderForStream(it) }

        return when {
            mimeType == null -> {
                LimeLog.severe("Unknown format")
                ERROR_UNKNOWN_FORMAT
            }
            selectedDecoderInfo == null -> unavailableError(mimeType)
            mimeType == MIME_AVC &&
                (initialWidth > MAX_AVC_DIMENSION || initialHeight > MAX_AVC_DIMENSION) -> {
                LimeLog.severe("> 4K streaming only supported on HEVC")
                ERROR_AVC_UNAVAILABLE
            }
            else -> {
                applyDecoderQuirks(mimeType, selectedDecoderInfo)

                adaptivePlayback =
                    MediaCodecHelper.decoderSupportsAdaptivePlayback(selectedDecoderInfo, mimeType)
                fusedIdrFrame =
                    MediaCodecHelper.decoderSupportsFusedIdrFrame(selectedDecoderInfo, mimeType)

                configureWithFallbacks(mimeType, selectedDecoderInfo, throwOnCodecError)
            }
        }
    }

    // The type of the stream's video format, or null for a format that no decoder is known for.
    private fun activeMimeType(): String? =
        when {
            (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H264) != 0 -> MIME_AVC
            (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H265) != 0 -> MIME_HEVC
            (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0 -> MIME_AV1
            else -> null
        }

    private fun decoderForStream(mimeType: String): MediaCodecInfo? =
        when (mimeType) {
            MIME_AVC -> avcDecoder
            MIME_HEVC -> hevcDecoder
            else -> av1Decoder
        }

    private fun unavailableError(mimeType: String): Int =
        when (mimeType) {
            MIME_AVC -> {
                LimeLog.severe("No available AVC decoder!")
                ERROR_AVC_UNAVAILABLE
            }
            MIME_HEVC -> {
                LimeLog.severe("No available HEVC decoder!")
                ERROR_DECODER_UNAVAILABLE
            }
            else -> {
                LimeLog.severe("No available AV1 decoder!")
                ERROR_DECODER_UNAVAILABLE
            }
        }

    private fun applyDecoderQuirks(mimeType: String, selectedDecoderInfo: MediaCodecInfo) {
        when (mimeType) {
            MIME_AVC -> {
                // These fixups only apply to H264 decoders
                needsBaselineSpsHack =
                    MediaCodecHelper.decoderNeedsBaselineSpsHack(selectedDecoderInfo.name)
                constrainedHighProfile =
                    MediaCodecHelper.decoderNeedsConstrainedHighProfile(selectedDecoderInfo.name)
                if (needsBaselineSpsHack) {
                    LimeLog.info("Decoder " + selectedDecoderInfo.name + " needs baseline SPS hack")
                }
                if (constrainedHighProfile) {
                    LimeLog.info(
                        "Decoder " + selectedDecoderInfo.name + " needs constrained high profile"
                    )
                }

                refFrameInvalidationActive = refFrameInvalidationFor(mimeType)
            }
            else -> refFrameInvalidationActive = refFrameInvalidationFor(mimeType)
        }
    }

    private fun refFrameInvalidationFor(mimeType: String): Boolean =
        when (mimeType) {
            MIME_AVC -> refFrameInvalidationAvc
            MIME_HEVC -> refFrameInvalidationHevc
            else -> refFrameInvalidationAv1
        }

    private fun configureWithFallbacks(
        mimeType: String,
        selectedDecoderInfo: MediaCodecInfo,
        throwOnCodecError: Boolean,
    ): Int {
        var tryNumber = 0
        while (true) {
            LimeLog.info("Decoder configuration try: $tryNumber")

            val mediaFormat = createBaseMediaFormat(mimeType)

            // This will try low latency options until we find one that works (or we give up).
            val newFormat =
                MediaCodecHelper.setDecoderLowLatencyOptions(
                    mediaFormat,
                    selectedDecoderInfo,
                    tryNumber,
                )

            // Throw the underlying codec exception on the last attempt if the caller requested it
            if (
                tryConfigureDecoder(
                    selectedDecoderInfo,
                    mediaFormat,
                    !newFormat && throwOnCodecError,
                    lastTry = !newFormat,
                )
            ) {
                // Success!
                return 0
            }

            if (!newFormat) {
                // We couldn't even configure a decoder without any low latency options
                return ERROR_CONFIGURATION_FAILED
            }
            tryNumber++
        }
    }

    override fun setup(format: Int, width: Int, height: Int, redrawRate: Int): Int {
        initialWidth = width
        initialHeight = height
        videoFormat = format
        refreshRate = redrawRate

        return initializeDecoder(false)
    }

    // All threads that interact with the MediaCodec instance must call this function regularly!
    // Kept (BORE-180): wait and notify are Object members; the monitor is cast as the Java used it.
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun doCodecRecoveryIfRequired(quiescenceFlag: Int): Boolean {
        // NB: We cannot check 'stopping' here because we could end up bailing in a partially
        // quiesced state that will cause the quiesced threads to never wake up.
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_NONE) {
            // Common case
            return false
        }

        // We need some sort of recovery, so quiesce all threads before starting that
        synchronized(codecRecoveryMonitor) {
            if (choreographerHandlerThread == null) {
                // If we have no choreographer thread, we can just mark that as quiesced right now.
                codecRecoveryThreadQuiescedFlags =
                    codecRecoveryThreadQuiescedFlags or CR_FLAG_CHOREOGRAPHER
            }

            codecRecoveryThreadQuiescedFlags = codecRecoveryThreadQuiescedFlags or quiescenceFlag

            // This is the final thread to quiesce, so let's perform the codec recovery now.
            if (codecRecoveryThreadQuiescedFlags == CR_FLAG_ALL) {
                // The recovery either settles the recovery type or throws, and a thread that
                // throws must not leave the quiesced threads waiting for it for ever.
                var settled = false
                try {
                    recoverCodec()
                    settled = true
                } finally {
                    if (!settled) {
                        // The recovery failed for good and the codec cannot be used, so the
                        // waiting threads must not meet it again: just stop, as when our Surface
                        // is invalid.
                        stopping = true
                        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
                    }

                    // Wake all quiesced threads and allow them to begin work again
                    codecRecoveryThreadQuiescedFlags = 0
                    (codecRecoveryMonitor as Object).notifyAll()
                }
            } else {
                // If we haven't quiesced all threads yet, wait to be signalled after recovery.
                // The final thread to be quiesced will handle the codec recovery.
                while (codecRecoveryType.get() != CR_RECOVERY_TYPE_NONE) {
                    // A recovery that ended while we waited cleared our mark, so a recovery asked
                    // for since then has not counted us: arrive again for it, as the last thread if
                    // we are (the monitor is held, so the type cannot become NONE in between).
                    if ((codecRecoveryThreadQuiescedFlags and quiescenceFlag) == 0) {
                        return doCodecRecoveryIfRequired(quiescenceFlag)
                    }

                    try {
                        LimeLog.info(
                            "Waiting to quiesce decoder threads: $codecRecoveryThreadQuiescedFlags"
                        )
                        (codecRecoveryMonitor as Object).wait(QUIESCE_WAIT_MS)
                    } catch (e: InterruptedException) {
                        BorealisLog.log(
                            LogLevel.DEBUG,
                            LogTag.VIDEO,
                            "Interrupted while waiting for the codec recovery",
                            throwable = e,
                        )

                        // InterruptedException clears the thread's interrupt status. Since we can't
                        // handle that here, we will re-interrupt the thread to set the interrupt
                        // status back to true.
                        Thread.currentThread().interrupt()

                        break
                    }
                }
            }
        }

        return true
    }

    // The recovery of the codec, done by the last thread to quiesce while it holds the monitor.
    // Each stage looks at the recovery type again when it starts, because the stage before it can
    // fail and leave the work to the next one.
    private fun recoverCodec() {
        dropBuffersForRecovery()

        // Count the attempt, unless prepareForStop() cancelled the recovery meanwhile
        if (codecRecoveryType.get() != CR_RECOVERY_TYPE_NONE) {
            codecRecoveryAttempts++
            LimeLog.info("Codec recovery attempt: $codecRecoveryAttempts")
        }

        restartCodec()
        resetCodec()
        recreateCodec()
    }

    private fun dropBuffersForRecovery() {
        // Input and output buffers are invalidated by stop() and reset().
        nextInputBuffer = null
        nextInputBufferIndex = -1
        outputBufferQueue.clear()
        // BOREALIS: stream.perf
        synchronized(decodeTimeTracker) { decodeTimeTracker.clear() }
    }

    private fun restartCodec() {
        // For "recoverable" exceptions, we can just stop, reconfigure, and restart.
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_RESTART) {
            LimeLog.warning("Trying to restart decoder after CodecException")
            try {
                requireDecoder().stop()
                configureAndStartDecoder(configuredFormat.orNpe("The configured format"))
                codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
            } catch (e: IllegalArgumentException) {
                BorealisLog.e(
                    LogTag.VIDEO,
                    "Could not restart the decoder, the Surface is invalid",
                    e,
                )

                // Our Surface is probably invalid, so just stop
                stopForInvalidSurface()
            } catch (e: IllegalStateException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.VIDEO,
                    "Could not restart the decoder, falling back to a reset",
                    throwable = e,
                )

                // Something went wrong during the restart, let's use a bigger hammer
                // and try a reset instead.
                codecRecoveryType.set(CR_RECOVERY_TYPE_RESET)
            }
        }
    }

    private fun resetCodec() {
        // For "non-recoverable" exceptions on L+, we can call reset() to recover
        // without having to recreate the entire decoder again.
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_RESET) {
            LimeLog.warning("Trying to reset decoder after CodecException")
            try {
                requireDecoder().reset()
                configureAndStartDecoder(configuredFormat.orNpe("The configured format"))
                codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
            } catch (e: IllegalArgumentException) {
                BorealisLog.e(
                    LogTag.VIDEO,
                    "Could not reset the decoder, the Surface is invalid",
                    e,
                )

                // Our Surface is probably invalid, so just stop
                stopForInvalidSurface()
            } catch (e: IllegalStateException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.VIDEO,
                    "Could not reset the decoder, falling back to a new codec",
                    throwable = e,
                )

                // Something went wrong during the reset, we'll have to resort to
                // releasing and recreating the decoder now.
            }
        }
    }

    private fun recreateCodec() {
        // If we _still_ haven't managed to recover, go for the nuclear option and just
        // throw away the old decoder and reinitialize a new one from scratch.
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_RESET) {
            LimeLog.warning("Trying to recreate decoder after CodecException")
            requireDecoder().release()

            try {
                initializeDecoder(true)
                codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
            } catch (e: IllegalArgumentException) {
                BorealisLog.e(
                    LogTag.VIDEO,
                    "Could not recreate the decoder, the Surface is invalid",
                    e,
                )

                // Our Surface is probably invalid, so just stop
                stopForInvalidSurface()
            } catch (e: IllegalStateException) {
                // If we failed to recover after all of these attempts, just crash
                if (!reportedCrash) {
                    reportedCrash = true
                    crashListener.notifyCrash(e)
                }
                throw RendererException(this, e)
            }
        }
    }

    // BOREALIS: the codec refused our Surface, so the renderer stops. A stop that nothing else
    // began is the stream's problem, so the listener hears of it (it was a silent frozen video
    // before); while a stop is on its way the Surface goes with the rest and a warning is enough.
    // Only the thread that does the recovery gets here, so the listener is told at most once.
    private fun stopForInvalidSurface() {
        val wasStopping = stopping
        stopping = true
        codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
        if (wasStopping) {
            LimeLog.warning("The surface is invalid and the renderer is already stopping")
        } else {
            crashListener.surfaceLost()
        }
    }

    // Returns true if the exception is transient
    private fun handleDecoderException(e: IllegalStateException): Boolean {
        // Eat decoder exceptions if we're in the process of stopping
        if (stopping) {
            return false
        }

        if (e is MediaCodec.CodecException) {
            if (e.isTransient) {
                // We'll let transient exceptions go
                LimeLog.warning(e.diagnosticInfo)
                return true
            }

            LimeLog.severe(e.diagnosticInfo)
        }

        // We can attempt a recovery or reset at this stage to try to start decoding again. The
        // recovery will take place when all threads reach doCodecRecoveryIfRequired().
        if (codecRecoveryAttempts >= CR_MAX_TRIES) {
            reportIfStillFailing(e)
        } else if (e !is MediaCodec.CodecException) {
            // IllegalStateException was primarily used prior to the introduction of CodecException.
            // Recovery from this requires a full decoder reset.
            //
            // NB: CodecException is an IllegalStateException, so we must check for it first.
            requestReset(e, "IllegalStateException")
        } else if (e.isRecoverable) {
            requestRestart(e)
        } else {
            requestReset(e, "non-recoverable CodecException")
        }

        // Not transient
        return false
    }

    // BOREALIS: a request that won after prepareForStop wrote NONE would stay for ever, and the
    // threads that meet it would wait for threads that ended. stopping is written before that NONE,
    // so a request that wins after it sees stopping here, and one that wins before it is cleared by
    // prepareForStop itself (BORE-157)
    // Kept (BORE-180): notifyAll is an Object member, so the monitor is cast to java.lang.Object.
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun clearIfStopping() {
        if (stopping) {
            synchronized(codecRecoveryMonitor) {
                codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
                (codecRecoveryMonitor as Object).notifyAll()
            }
        }
    }

    // A recoverable exception asks for a restart, unless a restart or a reset is already pending.
    private fun requestRestart(e: IllegalStateException) {
        if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESTART)) {
            clearIfStopping()
            BorealisLog.w(
                LogTag.VIDEO,
                "Decoder requires restart for recoverable CodecException",
                e,
            )
            return
        }
        afterFailedRecoveryRequest()
        when (val pending = codecRecoveryType.get()) {
            CR_RECOVERY_TYPE_RESTART,
            CR_RECOVERY_TYPE_RESET -> Unit
            CR_RECOVERY_TYPE_NONE -> if (!stopping) requestRestart(e)
            else -> error("Unexpected codec recovery type: $pending")
        }
    }

    // If the exception is non-recoverable or we already require a reset, perform a reset. A
    // pending restart is promoted to a reset. [cause] names the exception in the log.
    private fun requestReset(e: IllegalStateException, cause: String) {
        if (codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESET)) {
            clearIfStopping()
            BorealisLog.w(LogTag.VIDEO, "Decoder requires reset for $cause", e)
            return
        }
        afterFailedRecoveryRequest()
        val pending = codecRecoveryType.get()
        when {
            pending == CR_RECOVERY_TYPE_RESET -> Unit
            pending == CR_RECOVERY_TYPE_RESTART &&
                codecRecoveryType.compareAndSet(
                    CR_RECOVERY_TYPE_RESTART,
                    CR_RECOVERY_TYPE_RESET,
                ) -> {
                clearIfStopping()
                BorealisLog.w(LogTag.VIDEO, "Decoder restart promoted to reset for $cause", e)
            }
            pending == CR_RECOVERY_TYPE_RESTART || pending == CR_RECOVERY_TYPE_NONE ->
                if (!stopping) requestReset(e, cause)
            else -> error("Unexpected codec recovery type: $pending")
        }
    }

    // No recovery is left. Only throw if we're not in the middle of codec recovery.
    private fun reportIfStillFailing(e: IllegalStateException) {
        if (codecRecoveryType.get() == CR_RECOVERY_TYPE_NONE) {
            //
            // There seems to be a race condition with decoder/surface teardown causing some
            // decoders to to throw IllegalStateExceptions even before 'stopping' is set.
            // To workaround this while allowing real exceptions to propagate, we will eat the
            // first exception. If we are still receiving exceptions 3 seconds later, we will
            // throw the original exception again.
            //
            val firstException = initialException
            if (firstException != null) {
                // This isn't the first time we've had an exception processing video
                if (
                    SystemClock.uptimeMillis() - initialExceptionTimestamp >=
                        EXCEPTION_REPORT_DELAY_MS
                ) {
                    // It's been over 3 seconds and we're still getting exceptions. Throw the
                    // original now.
                    if (!reportedCrash) {
                        reportedCrash = true
                        crashListener.notifyCrash(firstException)
                    }
                    throw firstException
                }
            } else {
                // This is the first exception we've hit
                initialException = RendererException(this, e)
                initialExceptionTimestamp = SystemClock.uptimeMillis()
            }
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        // Do nothing if we're stopping
        if (stopping) {
            return
        }

        val vsyncOffset = ContextCompat.getDisplayOrDefault(activity).appVsyncOffsetNanos
        val frameTime = frameTimeNanos - vsyncOffset

        // Don't render unless a new frame is due. This prevents microstutter when streaming
        // at a frame rate that doesn't match the display (such as 60 FPS on 120 Hz).
        val actualFrameTimeDeltaNs = frameTime - lastRenderedFrameTimeNanos
        val expectedFrameTimeDeltaNs = (FRAME_DUE_NUMERATOR_NS / refreshRate).toLong()
        if (actualFrameTimeDeltaNs >= expectedFrameTimeDeltaNs) {
            // Render up to one frame when in frame pacing mode.
            //
            // NB: Since the queue limit is 2, we won't starve the decoder of output buffers
            // by holding onto them for too long. This also ensures we will have that 1 extra
            // frame of buffer to smooth over network/rendering jitter.
            val nextOutputBuffer = outputBufferQueue.poll()
            if (nextOutputBuffer != null) {
                try {
                    requireDecoder().releaseOutputBuffer(nextOutputBuffer, frameTime)

                    lastRenderedFrameTimeNanos = frameTime
                    activeWindowVideoStats.totalFramesRendered++
                    // BOREALIS: first-frame signal
                    firstFrameSignal.frameRendered()
                } catch (ignored: IllegalStateException) {
                    try {
                        // Try to avoid leaking the output buffer by releasing it without rendering
                        requireDecoder().releaseOutputBuffer(nextOutputBuffer, false)
                    } catch (e: IllegalStateException) {
                        // This will leak nextOutputBuffer, but there's really nothing else we can
                        // do
                        BorealisLog.log(
                            LogLevel.DEBUG,
                            LogTag.VIDEO,
                            "Could not release an output buffer, it is leaked",
                            throwable = e,
                        )
                        handleDecoderException(e)
                    }
                }
            }
        }

        // Attempt codec recovery even if we have nothing to render right now. Recovery can still
        // be required even if the codec died before giving any output.
        doCodecRecoveryIfRequired(CR_FLAG_CHOREOGRAPHER)

        // Request another callback for next frame
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun startChoreographerThread() {
        if (prefs.framePacing != PreferenceConfiguration.FRAME_PACING_BALANCED) {
            // Not using Choreographer in this pacing mode
            return
        }

        // We use a separate thread to avoid any main thread delays from delaying rendering
        val thread =
            HandlerThread(
                "Video - Choreographer",
                Process.THREAD_PRIORITY_DEFAULT + Process.THREAD_PRIORITY_MORE_FAVORABLE,
            )
        choreographerHandlerThread = thread
        thread.start()

        // Start the frame callbacks
        val handler = Handler(thread.looper)
        choreographerHandler = handler
        handler.post { Choreographer.getInstance().postFrameCallback(this) }
    }

    private fun startRendererThread() {
        val thread =
            object : Thread() {
                // One BufferInfo for the life of the thread: the loop runs for every frame.
                override fun run() = renderLoop(MediaCodec.BufferInfo())
            }
        rendererThread = thread
        thread.name = "Video - Renderer (MediaCodec)"
        thread.priority = Thread.NORM_PRIORITY + 2
        thread.start()
    }

    // The body of the renderer thread. The recovery runs after every pass, also after the one that
    // ends the thread.
    private fun renderLoop(info: MediaCodec.BufferInfo) {
        while (!stopping) {
            try {
                if (!processOutput(info)) {
                    return
                }
            } catch (e: IllegalStateException) {
                handleDecoderException(e)
            } finally {
                doCodecRecoveryIfRequired(CR_FLAG_RENDER_THREAD)
            }
        }
    }

    // One pass: try to output a frame. Answers false when the thread must end.
    private fun processOutput(info: MediaCodec.BufferInfo): Boolean {
        val outIndex = requireDecoder().dequeueOutputBuffer(info, OUTPUT_BUFFER_TIMEOUT_US)
        if (outIndex >= 0) {
            return handleOutputFrame(outIndex, info)
        } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            // INFO_TRY_AGAIN_LATER and any other negative index need nothing.
            LimeLog.info("Output format changed")
            outputFormat = requireDecoder().outputFormat
            LimeLog.info("New output format: $outputFormat")
        }
        return true
    }

    // The frame in [outIndex] is out, and [info] describes it. Answers false when the thread must
    // end.
    private fun handleOutputFrame(outIndex: Int, info: MediaCodec.BufferInfo): Boolean {
        var presentationTimeUs = info.presentationTimeUs
        // BOREALIS: stream.perf
        var matchedDecodeUs = matchOutput(presentationTimeUs)
        var lastIndex = outIndex

        numFramesOut++

        // Render the latest frame now if frame pacing isn't in balanced mode
        if (prefs.framePacing != PreferenceConfiguration.FRAME_PACING_BALANCED) {
            // Get the last output buffer in the queue
            while (true) {
                val nextIndex = requireDecoder().dequeueOutputBuffer(info, 0)
                if (nextIndex < 0) {
                    break
                }
                requireDecoder().releaseOutputBuffer(lastIndex, false)

                numFramesOut++

                lastIndex = nextIndex
                presentationTimeUs = info.presentationTimeUs
                // BOREALIS: stream.perf
                matchedDecodeUs = matchOutput(presentationTimeUs)
            }

            showNewestFrame(lastIndex)
        } else if (!queueForFramePacing(lastIndex)) {
            return false
        }

        addDecodeTime(matchedDecodeUs, presentationTimeUs)
        return true
    }

    private fun showNewestFrame(lastIndex: Int) {
        if (
            prefs.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                prefs.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS
        ) {
            // In max smoothness or cap FPS mode, we want to never drop frames. Use a PTS that will
            // cause this frame to never be dropped
            requireDecoder().releaseOutputBuffer(lastIndex, 0L)
        } else {
            // Use a PTS that will cause this frame to be dropped if another comes in within the
            // same V-sync period
            requireDecoder().releaseOutputBuffer(lastIndex, System.nanoTime())
        }

        activeWindowVideoStats.totalFramesRendered++
        // BOREALIS: first-frame signal
        firstFrameSignal.frameRendered()
    }

    // For the balanced frame pacing case, the Choreographer callback will handle rendering. We just
    // put all frames into the output buffer queue and let it handle things. Answers false when the
    // thread was interrupted while it took the oldest buffer, and must end.
    private fun queueForFramePacing(lastIndex: Int): Boolean {
        // Discard the oldest buffer if we've exceeded our limit.
        //
        // NB: We have to do this on the producer side because the consumer may not run for a while
        // (if there is a huge mismatch between stream FPS and display refresh rate).
        if (outputBufferQueue.size == OUTPUT_BUFFER_QUEUE_LIMIT) {
            try {
                requireDecoder().releaseOutputBuffer(outputBufferQueue.take(), false)
            } catch (e: InterruptedException) {
                // We're shutting down, so we can just drop this buffer on the floor and it will be
                // reclaimed when the codec is released.
                return false
            }
        }

        // Add this buffer
        outputBufferQueue.add(lastIndex)
        return true
    }

    // Add delta time to the totals (excluding probable outliers)
    // BOREALIS: stream.perf: from the queue time when the output matched an input, else from the
    // timestamp as before
    private fun addDecodeTime(matchedDecodeUs: Long, presentationTimeUs: Long) {
        val decodeUs = // BOREALIS: stream.perf
            if (matchedDecodeUs != DecodeTimeTracker.NO_MATCH) {
                matchedDecodeUs
            } else {
                (SystemClock.uptimeMillis() - (presentationTimeUs / MICROS_PER_MILLI)) *
                    MICROS_PER_MILLI
            }
        // BOREALIS: stream.perf
        if (decodeUs >= 0 && decodeUs < MAX_DECODE_TIME_US) {
            // BOREALIS: stream.perf
            val delta = (decodeUs + HALF_MILLI_US) / MICROS_PER_MILLI
            // BOREALIS: stream.perf
            activeWindowVideoStats.decoderTimeUs += decodeUs
            activeWindowVideoStats.decoderTimeMs += delta
            activeWindowVideoStats.totalTimeMs += delta
        }
    }

    private fun fetchNextInputBuffer(): Boolean {
        if (nextInputBuffer != null) {
            // We already have an input buffer
            return true
        }

        val startTime = SystemClock.uptimeMillis()

        val codecRecovered: Boolean
        val dequeued =
            try {
                tryDequeueInput()
            } finally {
                codecRecovered = doCodecRecoveryIfRequired(CR_FLAG_INPUT_THREAD)
            }

        // If codec recovery is required, always return false to ensure the caller will request
        // an IDR frame to complete the codec recovery.
        if (!dequeued || codecRecovered) {
            return false
        }

        val deltaMs = (SystemClock.uptimeMillis() - startTime).toInt()

        if (deltaMs >= LONG_DEQUEUE_MS) {
            LimeLog.warning("Dequeue input buffer ran long: $deltaMs ms")
        }

        if (nextInputBuffer == null) {
            reportIfHung(deltaMs)
        }

        return nextInputBuffer != null
    }

    // Waits for an input buffer index and takes the buffer of that index. Answers false when the
    // codec threw, after handleDecoderException.
    private fun tryDequeueInput(): Boolean {
        try {
            // If we don't have an input buffer index yet, fetch one now
            while (nextInputBufferIndex < 0 && !stopping) {
                nextInputBufferIndex = requireDecoder().dequeueInputBuffer(INPUT_BUFFER_TIMEOUT_US)
            }

            // Get the backing ByteBuffer for the input buffer index
            if (nextInputBufferIndex >= 0) {
                // Using the new getInputBuffer() API on Lollipop allows
                // the framework to do some performance optimizations for us
                nextInputBuffer = requireDecoder().getInputBuffer(nextInputBufferIndex)
                if (nextInputBuffer == null) {
                    // According to the Android docs, getInputBuffer() can return null "if the
                    // index is not a dequeued input buffer". I don't think this ever should
                    // happen but if it does, let's try to get a new input buffer next time.
                    nextInputBufferIndex = -1
                }
            }
        } catch (e: IllegalStateException) {
            handleDecoderException(e)
            return false
        }
        return true
    }

    // We've been hung for 5 seconds and no other exception was reported, so generate a decoder
    // hung exception.
    private fun reportIfHung(deltaMs: Int) {
        if (deltaMs >= DECODER_HUNG_MS && initialException == null) {
            val decoderHungException = DecoderHungException(deltaMs)
            if (!reportedCrash) {
                reportedCrash = true
                crashListener.notifyCrash(decoderHungException)
            }
            throw RendererException(this, decoderHungException)
        }
    }

    override fun start() {
        startRendererThread()
        startChoreographerThread()
    }

    // !!! May be called even if setup()/start() fails !!!
    // Kept (BORE-180): notifyAll is an Object member; the monitor, the lock of the codec recovery,
    // is cast as the Java used it.
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    fun prepareForStop() {
        // Let the decoding code know to ignore codec exceptions now
        stopping = true

        // Halt the rendering thread
        rendererThread?.interrupt()

        // Stop any active codec recovery operations
        synchronized(codecRecoveryMonitor) {
            codecRecoveryType.set(CR_RECOVERY_TYPE_NONE)
            (codecRecoveryMonitor as Object).notifyAll()
        }

        // Post a quit message to the Choreographer looper (if we have one)
        choreographerHandler?.post {
            // Don't allow any further messages to be queued
            choreographerHandlerThread.orNpe("The choreographer thread").quit()

            // Deregister the frame callback (if registered)
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }

    override fun stop() {
        // May be called already, but we'll call it now to be safe
        prepareForStop()

        // Wait for the Choreographer looper to shut down (if we have one)
        choreographerHandlerThread?.let { thread ->
            try {
                thread.join()
            } catch (e: InterruptedException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.VIDEO,
                    "Interrupted while waiting for the choreographer to end",
                    throwable = e,
                )

                // InterruptedException clears the thread's interrupt status. Since we can't
                // handle that here, we will re-interrupt the thread to set the interrupt
                // status back to true.
                Thread.currentThread().interrupt()
            }
        }

        // Wait for the renderer thread to shut down (if start() ever ran)
        try {
            rendererThread?.join()
        } catch (e: InterruptedException) {
            BorealisLog.log(
                LogLevel.DEBUG,
                LogTag.VIDEO,
                "Interrupted while waiting for the renderer thread to end",
                throwable = e,
            )

            // InterruptedException clears the thread's interrupt status. Since we can't
            // handle that here, we will re-interrupt the thread to set the interrupt
            // status back to true.
            Thread.currentThread().interrupt()
        }
    }

    override fun cleanup() {
        // Nothing to release if setup() never made a decoder
        videoDecoder?.release()
    }

    override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) {
        if (currentHdrMetadata != null && (!enabled || hdrMetadata == null)) {
            currentHdrMetadata = null
        } else if (
            enabled && hdrMetadata != null && !currentHdrMetadata.contentEquals(hdrMetadata)
        ) {
            currentHdrMetadata = hdrMetadata
        } else {
            // Nothing to do
            return
        }

        // Setup makes its codec with the metadata in its format, so there is nothing to restart
        // before it; and a restart marked while stopping would never be done, and the threads
        // that meet it would wait for it
        if (videoDecoder == null || stopping) {
            return
        }

        // If we reach this point, we need to restart the MediaCodec instance to
        // pick up the HDR metadata change. This will happen on the next input
        // or output buffer.

        // HACK: Reset codec recovery attempt counter, since this is an expected "recovery"
        codecRecoveryAttempts = 0

        // BOREALIS: before the promotion, so a recovery cannot run ahead of the mark
        hdrRestartReuse.requested()

        // Promote None to Restart and leave Restart and Reset alone
        codecRecoveryType.compareAndSet(CR_RECOVERY_TYPE_NONE, CR_RECOVERY_TYPE_RESTART)
        clearIfStopping()
    }

    // BOREALIS: the tracker is not thread-safe, and the input and the output run on different
    // threads (stream.perf)
    private fun drainDecodeWindow(): DecodeTimeCounts { // BOREALIS: stream.perf
        return synchronized(decodeTimeTracker) { // BOREALIS: stream.perf
            decodeTimeTracker.drainWindow()
        }
    }

    private fun matchOutput(presentationTimeUs: Long): Long { // BOREALIS: stream.perf
        return synchronized(decodeTimeTracker) { // BOREALIS: stream.perf
            decodeTimeTracker.onOutput(presentationTimeUs, System.nanoTime())
        }
    }

    private fun queueNextInputBuffer(timestampUs: Long, codecFlags: Int): Boolean {
        val codecRecovered: Boolean

        try {
            // BOREALIS: stream.perf
            if ((codecFlags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                // BOREALIS: before the queue, so a fast output finds it (stream.perf)
                synchronized(decodeTimeTracker) {
                    decodeTimeTracker.onInput(timestampUs, System.nanoTime())
                }
            }
            requireDecoder()
                .queueInputBuffer(
                    nextInputBufferIndex,
                    0,
                    requireInputBuffer().position(),
                    timestampUs,
                    codecFlags,
                )

            // We need a new buffer now
            nextInputBufferIndex = -1
            nextInputBuffer = null
        } catch (e: IllegalStateException) {
            if (handleDecoderException(e)) {
                // We encountered a transient error. In this case, just hold onto the buffer
                // (to avoid leaking it), clear it, and keep it for the next frame. We'll return
                // false to trigger an IDR frame to recover.
                requireInputBuffer().clear()
            } else {
                // We encountered a non-transient error. In this case, we will simply leak the
                // buffer because we cannot be sure we will ever succeed in queuing it.
                nextInputBufferIndex = -1
                nextInputBuffer = null
            }
            return false
        } finally {
            codecRecovered = doCodecRecoveryIfRequired(CR_FLAG_INPUT_THREAD)
        }

        // If codec recovery is required, always return false to ensure the caller will request
        // an IDR frame to complete the codec recovery.
        if (codecRecovered) {
            return false
        }

        // Fetch a new input buffer now while we have some time between frames
        // to have it ready immediately when the next frame arrives.
        //
        // We must propagate the return value here in order to properly handle
        // codec recovery happening in fetchNextInputBuffer(). If we don't, we'll
        // never get an IDR frame to complete the recovery process.
        return fetchNextInputBuffer()
    }

    private fun doProfileSpecificSpsPatching(sps: SeqParameterSet) {
        // Some devices benefit from setting constraint flags 4 & 5 to make this Constrained
        // High Profile which allows the decoder to assume there will be no B-frames and
        // reduce delay and buffering accordingly. Some devices (Marvell, Exynos 4) don't
        // like it so we only set them on devices that are confirmed to benefit from it.
        if (sps.profileIdc == PROFILE_HIGH && constrainedHighProfile) {
            LimeLog.info("Setting constraint set flags for constrained high profile")
            sps.constraintSet4Flag = true
            sps.constraintSet5Flag = true
        }
    }

    /**
     * Holds a parameter set of an IDR frame, to go to the codec together with the others, and says
     * whether [type] was one. The H.264 SPS is patched for low latency on the way. Runs for every
     * unit of an IDR frame.
     */
    private fun holdParameterSet(data: ByteArray?, length: Int, type: Int): Boolean {
        if (
            type == MoonBridge.BUFFER_TYPE_SPS &&
                (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H264) != 0
        ) {
            // H264 SPS
            numSpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            spsBuffers.add(patchH264Sps(data.orNpe("The decode unit data"), length))
        } else if (type == MoonBridge.BUFFER_TYPE_VPS) {
            numVpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            vpsBuffers.add(copyUnit(data, length))
        } else if (type == MoonBridge.BUFFER_TYPE_SPS) {
            // Only the HEVC SPS hits this path (H.264 is handled above)
            numSpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            val naluBuffer = copyUnit(data, length)
            // BOREALIS: HEVC SPS diagnostics
            hevcSpsMonitor.onSps(naluBuffer, 0, naluBuffer.size)
            spsBuffers.add(naluBuffer)
        } else if (type == MoonBridge.BUFFER_TYPE_PPS) {
            numPpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            ppsBuffers.add(copyUnit(data, length))
        } else {
            return false
        }
        return true
    }

    /** A copy of the first [length] bytes of the data of a decode unit. */
    private fun copyUnit(data: ByteArray?, length: Int): ByteArray {
        val naluBuffer = ByteArray(length)
        System.arraycopy(data.orNpe("The decode unit data"), 0, naluBuffer, 0, length)
        return naluBuffer
    }

    /** The H.264 SPS [data] of a decode unit, patched for low latency and written again. */
    private fun patchH264Sps(data: ByteArray, length: Int): ByteArray {
        val spsBuf = ByteBuffer.wrap(data)
        val startSeqLen =
            if (data[2].toInt() == 0x01) {
                SHORT_START_SEQUENCE_LENGTH
            } else {
                LONG_START_SEQUENCE_LENGTH
            }

        // Skip to the start of the NALU data
        spsBuf.position(startSeqLen + 1)

        // The H264Utils.readSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        val sps = H264Utils.readSPS(spsBuf)

        patchSpsForLowLatency(sps)
        applyBaselineHack(sps)

        // Patch the SPS constraint flags
        doProfileSpecificSpsPatching(sps)

        return writePatchedSps(data, startSeqLen, sps, length)
    }

    private fun patchSpsForLowLatency(sps: SeqParameterSet) {
        // TI OMAP4 requires a reference frame count of 1 to decode successfully. Exynos 4
        // also requires this fixup.
        //
        // I'm doing this fixup for all devices because I haven't seen any devices that
        // this causes issues for. At worst, it seems to do nothing and at best it fixes
        // issues with video lag, hangs, and crashes.
        //
        // It does break reference frame invalidation, so we will not do that for decoders
        // where we've enabled reference frame invalidation.
        if (!refFrameInvalidationActive) {
            LimeLog.info("Patching num_ref_frames in SPS")
            sps.numRefFrames = 1
        }

        // The SPS that comes in the current H264 bytestream doesn't set
        // bitstream_restriction_flag or max_dec_frame_buffering which increases decoding
        // latency on Tegra.

        // If the encoder didn't include VUI parameters in the SPS, add them now
        if (sps.vuiParams == null) {
            LimeLog.info("Adding VUI parameters")
            sps.vuiParams = VUIParameters()
        }

        // GFE 2.5.11 started sending bitstream restrictions
        if (sps.vuiParams.bitstreamRestriction == null) {
            LimeLog.info("Adding bitstream restrictions")
            val restriction = VUIParameters.BitstreamRestriction()
            sps.vuiParams.bitstreamRestriction = restriction
            restriction.motionVectorsOverPicBoundariesFlag = true
            restriction.maxBytesPerPicDenom = 2
            restriction.maxBitsPerMbDenom = 1
            restriction.log2MaxMvLengthHorizontal = LOG2_MAX_MV_LENGTH
            restriction.log2MaxMvLengthVertical = LOG2_MAX_MV_LENGTH
            restriction.numReorderFrames = 0
        } else {
            LimeLog.info("Patching bitstream restrictions")
        }

        // Some devices throw errors if maxDecFrameBuffering < numRefFrames
        sps.vuiParams.bitstreamRestriction.maxDecFrameBuffering = sps.numRefFrames

        // log2_max_mv_length_horizontal and log2_max_mv_length_vertical are set to more
        // conservative values by GFE 2.5.11. We'll let those values stand.
    }

    private fun applyBaselineHack(sps: SeqParameterSet) {
        // If we need to hack this SPS to say we're baseline, do so now
        if (needsBaselineSpsHack) {
            LimeLog.info("Hacking SPS to baseline")
            savedSpsProfileIdc = sps.profileIdc
            sps.profileIdc = PROFILE_BASELINE
            savedSps = sps
        }
    }

    /** The bytes of [sps] behind the start sequence and NAL header that [data] begins with. */
    private fun writePatchedSps(
        data: ByteArray,
        startSeqLen: Int,
        sps: SeqParameterSet,
        length: Int,
    ): ByteArray {
        // The H264Utils.writeSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        val escapedNalu = H264Utils.writeSPS(sps, length)

        // Construct the patched SPS
        val naluBuffer = ByteArray(startSeqLen + 1 + escapedNalu.limit())
        System.arraycopy(data, 0, naluBuffer, 0, startSeqLen + 1)
        escapedNalu.get(naluBuffer, startSeqLen + 1, escapedNalu.limit())
        return naluBuffer
    }

    override fun submitDecodeUnit(
        decodeUnitData: ByteArray?,
        decodeUnitLength: Int,
        decodeUnitType: Int,
        frameNumber: Int,
        frameType: Int,
        frameHostProcessingLatency: Char,
        receiveTimeUs: Long,
        enqueueTimeUs: Long,
    ): Int {
        if (stopping) {
            // Don't bother if we're stopping
            return MoonBridge.DR_OK
        }

        countUnit(frameNumber, frameType, decodeUnitLength)

        val idrFrame = frameType == MoonBridge.FRAME_TYPE_IDR

        // IDR frames require special handling for CSD buffer submission
        if (idrFrame && holdParameterSet(decodeUnitData, decodeUnitLength, decodeUnitType)) {
            return MoonBridge.DR_OK
        }

        // The CSD goes alone before the host statistics and before the fetch of the frame's buffer,
        // which may clear submittedCsd by recovering the codec. This also tells the fused IDR case
        // that the CSD went already.
        val csdAlone = idrFrame && submitsCsdAlone()
        val sent =
            (!csdAlone || submitCsdAlone()) &&
                fetchFrameBuffer(frameHostProcessingLatency, receiveTimeUs, enqueueTimeUs) &&
                queueFrame(decodeUnitData, decodeUnitLength, idrFrame, csdAlone, enqueueTimeUs)

        return if (sent) MoonBridge.DR_OK else MoonBridge.DR_NEED_IDR
    }

    /**
     * Whether the CSD of an IDR frame goes in an input buffer of its own: for H.264 and HEVC, the
     * first time and every time for a decoder that does not take fused IDR frames.
     */
    private fun submitsCsdAlone(): Boolean =
        (videoFormat and
            (MoonBridge.VIDEO_FORMAT_MASK_H264 or MoonBridge.VIDEO_FORMAT_MASK_H265)) != 0 &&
            (!submittedCsd || !fusedIdrFrame)

    /**
     * Counts the host latency of a unit and fetches the input buffer of its frame. Answers false
     * when the caller must answer DR_NEED_IDR.
     */
    private fun fetchFrameBuffer(
        latency: Char,
        receiveTimeUs: Long,
        enqueueTimeUs: Long,
    ): Boolean {
        countHostLatency(latency, receiveTimeUs, enqueueTimeUs)

        return fetchNextInputBuffer()
    }

    /**
     * Stamps a unit, copies it into the input buffer that [fetchFrameBuffer] fetched and queues it.
     * Answers false when the caller must answer DR_NEED_IDR. Throws when the unit does not fit.
     */
    private fun queueFrame(
        data: ByteArray?,
        length: Int,
        idrFrame: Boolean,
        csdAlone: Boolean,
        enqueueTimeUs: Long,
    ): Boolean {
        val codecFlags = if (idrFrame) idrCodecFlags(csdAlone) else 0
        val timestampUs = nextTimestampUs(enqueueTimeUs)
        crashIfTooLarge(length)

        // Only a frame that fits is counted: the crash text must not count the one that crashed
        numFramesIn++

        // Copy data from our buffer list into the input buffer
        requireInputBuffer().put(data.orNpe("The decode unit data"), 0, length)

        return queueNextInputBuffer(timestampUs, codecFlags)
    }

    // BUFFER_FLAG_KEY_FRAME has the value of the deprecated BUFFER_FLAG_SYNC_FRAME of the Java.
    private fun idrCodecFlags(csdAlone: Boolean): Int {
        // If we are using fused IDR frames, submit the CSD with each IDR frame
        if (fusedIdrFrame && !csdAlone) {
            putCsd()
        }

        return MediaCodec.BUFFER_FLAG_KEY_FRAME
    }

    /** The timestamp of a unit: its enqueue time in uptime microseconds, above the last one. */
    private fun nextTimestampUs(enqueueTimeUs: Long): Long {
        // The frame timestamps use an undefined epoch, so normalize them to uptime microseconds.
        if (baseTimestampUs == 0L) {
            baseTimestampUs = (SystemClock.uptimeMillis() * MICROS_PER_MILLI) - enqueueTimeUs
        }

        var timestampUs = baseTimestampUs + enqueueTimeUs
        if (timestampUs <= lastTimestampUs) {
            // We can't submit multiple buffers with the same timestamp
            // so bump it up by one before queuing
            timestampUs = lastTimestampUs + 1
        }
        lastTimestampUs = timestampUs

        return timestampUs
    }

    /** Tells the listener once and throws when a unit of [length] does not fit in the buffer. */
    private fun crashIfTooLarge(length: Int) {
        if (length > requireInputBuffer().limit() - requireInputBuffer().position()) {
            val exception =
                IllegalArgumentException(
                    "Decode unit length $length too large for input buffer " +
                        requireInputBuffer().limit()
                )
            if (!reportedCrash) {
                reportedCrash = true
                crashListener.notifyCrash(exception)
            }
            throw RendererException(this, exception)
        }
    }

    /**
     * Sends the held parameter sets to the codec in an input buffer of their own, and the real SPS
     * after the baseline one for a decoder that needs the hack. Answers false when the caller must
     * answer DR_NEED_IDR. Runs for the first unit of an IDR frame that is not a parameter set.
     */
    private fun submitCsdAlone(): Boolean {
        if (!fetchForCsd()) {
            return false
        }

        // Submit all CSD when we receive the first non-CSD blob in an IDR frame
        putCsd()

        if (!queueNextInputBuffer(0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) {
            return false
        }

        // Remember that we submitted CSD globally for this MediaCodec instance
        submittedCsd = true

        return finishBaselineHack()
    }

    /** Fetches the input buffer for the CSD, with one more fetch after a restore of the CSD. */
    private fun fetchForCsd(): Boolean {
        // BOREALIS: an HDR restart clears the CSD in configureAndStartDecoder; restore
        // it and fetch once more to keep this IDR
        hdrRestartReuse.snapshot(vpsBuffers, spsBuffers, ppsBuffers)
        return fetchNextInputBuffer() ||
            (hdrRestartReuse.restoreForRetry(vpsBuffers, spsBuffers, ppsBuffers) &&
                fetchNextInputBuffer())
    }

    /** Puts the held VPS, SPS and PPS, in that order, into the input buffer. */
    private fun putCsd() {
        for (vpsBuffer in vpsBuffers) {
            requireInputBuffer().put(vpsBuffer)
        }
        for (spsBuffer in spsBuffers) {
            requireInputBuffer().put(spsBuffer)
        }
        for (ppsBuffer in ppsBuffers) {
            requireInputBuffer().put(ppsBuffer)
        }
    }

    /** Replays the real SPS if the decoder got the baseline one; false when the replay failed. */
    private fun finishBaselineHack(): Boolean {
        if (!needsBaselineSpsHack) {
            return true
        }

        if (!replaySps()) {
            // The decoder still has the baseline SPS. Forget the CSD that went, so the next IDR
            // frame gets here again, fused decoders too: it says baseline again and replays
            submittedCsd = false
            return false
        }

        needsBaselineSpsHack = false
        LimeLog.info("SPS replay complete")
        return true
    }

    /**
     * Counts one decode unit into the open window of statistics, and closes the window when its
     * second has passed. Runs for every unit of every frame.
     */
    private fun countUnit(frameNumber: Int, frameType: Int, length: Int) {
        if (!gotFrameNumber) {
            // The first frame, whatever its number (it may be 0), starts the first window
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis()
            gotFrameNumber = true
        } else if (frameNumber != lastFrameNumber && frameNumber != lastFrameNumber + 1) {
            // We can receive the same "frame" multiple times if it's an IDR frame.
            // In that case, each frame start NALU is submitted independently.
            activeWindowVideoStats.framesLost += frameNumber - lastFrameNumber - 1
            activeWindowVideoStats.totalFrames += frameNumber - lastFrameNumber - 1
            activeWindowVideoStats.frameLossEvents++
        }

        // Reset CSD data for each IDR frame
        if (lastFrameNumber != frameNumber && frameType == MoonBridge.FRAME_TYPE_IDR) {
            vpsBuffers.clear()
            spsBuffers.clear()
            ppsBuffers.clear()
        }

        lastFrameNumber = frameNumber
        // BOREALIS: stream.perf
        activeWindowVideoStats.totalBytes += length

        // Flip stats windows roughly every second
        if (
            SystemClock.uptimeMillis() >=
                activeWindowVideoStats.measurementStartTimestamp + STATS_WINDOW_MS
        ) {
            if (perfEnabled) {
                // BOREALIS: stream.perf
                pushPerfSnapshot()
            }
            // BOREALIS: stream.perf
            DecodeTimeLog.window(getDecoderName(), drainDecodeWindow())

            globalVideoStats.add(activeWindowVideoStats)
            lastWindowVideoStats.copy(activeWindowVideoStats)
            activeWindowVideoStats.clear()
            activeWindowVideoStats.measurementStartTimestamp = SystemClock.uptimeMillis()
        }
    }

    /** Counts the host latency, the received frame and the receive time of one decode unit. */
    private fun countHostLatency(latency: Char, receiveTimeUs: Long, enqueueTimeUs: Long) {
        if (latency.code != 0) {
            if (activeWindowVideoStats.minHostProcessingLatency.code != 0) {
                activeWindowVideoStats.minHostProcessingLatency =
                    minOf(
                            activeWindowVideoStats.minHostProcessingLatency.code,
                            latency.code,
                        )
                        .toChar()
            } else {
                activeWindowVideoStats.minHostProcessingLatency = latency
            }
            activeWindowVideoStats.framesWithHostProcessingLatency += 1
        }
        activeWindowVideoStats.maxHostProcessingLatency =
            maxOf(
                    activeWindowVideoStats.maxHostProcessingLatency.code,
                    latency.code,
                )
                .toChar()
        activeWindowVideoStats.totalHostProcessingLatency += latency.code

        activeWindowVideoStats.totalFramesReceived++
        activeWindowVideoStats.totalFrames++

        // Count time from first packet received to enqueue time as receive time
        // We will count DU queue time as part of decoding, because it is directly
        // caused by a slow decoder.
        activeWindowVideoStats.totalTimeMs += (enqueueTimeUs - receiveTimeUs) / MICROS_PER_MILLI
    }

    private fun replaySps(): Boolean {
        if (!fetchNextInputBuffer()) {
            return false
        }

        // Write the Annex B header
        requireInputBuffer().put(byteArrayOf(0x00, 0x00, 0x00, 0x01, SPS_NAL_HEADER))

        // Switch the H264 profile back to the one the stream said
        val sps = savedSps.orNpe("The saved SPS")
        sps.profileIdc = savedSpsProfileIdc

        // Patch the SPS constraint flags
        doProfileSpecificSpsPatching(sps)

        // The H264Utils.writeSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        val escapedNalu = H264Utils.writeSPS(sps, REPLAYED_SPS_SIZE)
        requireInputBuffer().put(escapedNalu)

        // Queue the new SPS
        if (!queueNextInputBuffer(0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)) {
            // Keep the SPS: the retry may come with no new one
            return false
        }

        // No need for the SPS anymore
        savedSps = null
        return true
    }

    override fun getCapabilities(): Int {
        var capabilities = 0

        // Request the optimal number of slices per frame for this decoder
        capabilities = capabilities or MoonBridge.capabilitySlicesPerFrame(optimalSlicesPerFrame)

        // Enable reference frame invalidation on supported hardware
        if (refFrameInvalidationAvc) {
            capabilities = capabilities or MoonBridge.CAPABILITY_REFERENCE_FRAME_INVALIDATION_AVC
        }
        if (refFrameInvalidationHevc) {
            capabilities = capabilities or MoonBridge.CAPABILITY_REFERENCE_FRAME_INVALIDATION_HEVC
        }
        if (refFrameInvalidationAv1) {
            capabilities = capabilities or MoonBridge.CAPABILITY_REFERENCE_FRAME_INVALIDATION_AV1
        }

        // Enable direct submit on supported hardware
        if (directSubmit) {
            capabilities = capabilities or MoonBridge.CAPABILITY_DIRECT_SUBMIT
        }

        return capabilities
    }

    fun getAverageEndToEndLatency(): Int {
        if (globalVideoStats.totalFramesReceived == 0) {
            return 0
        }
        return (globalVideoStats.totalTimeMs / globalVideoStats.totalFramesReceived).toInt()
    }

    fun getAverageDecoderLatency(): Int {
        if (globalVideoStats.totalFramesReceived == 0) {
            return 0
        }
        return (globalVideoStats.decoderTimeMs / globalVideoStats.totalFramesReceived).toInt()
    }

    private class DecoderHungException(private val hangTimeMs: Int) : RuntimeException() {
        override fun toString(): String {
            var str = ""

            str += "Hang time: $hangTimeMs ms${RendererException.DELIMITER}"
            str += super.toString()

            return str
        }
    }

    private class RendererException(renderer: MediaCodecDecoderRenderer, e: Exception) :
        RuntimeException() {
        private val text: String = generateText(renderer, e)

        // The message is the text, so whatever reads a message of this exception gets it
        override val message: String
            get() = text

        override fun toString(): String {
            return text
        }

        private fun generateText(
            renderer: MediaCodecDecoderRenderer,
            originalException: Exception,
        ): String {
            var str = errorStage(renderer)

            val avcDecoder = renderer.avcDecoder
            val hevcDecoder = renderer.hevcDecoder
            val av1Decoder = renderer.av1Decoder

            str += "Format: " + "%x".format(Locale.ROOT, renderer.videoFormat) + DELIMITER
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
            if (renderer.numVpsIn == 0 && renderer.numSpsIn == 0 && renderer.numPpsIn == 0) {
                "PreSPSError"
            } else if (renderer.numSpsIn > 0 && renderer.numPpsIn == 0) {
                "PrePPSError"
            } else if (renderer.numPpsIn > 0 && renderer.numFramesIn == 0) {
                "PreIFrameError"
            } else if (renderer.numFramesIn > 0 && renderer.outputFormat == null) {
                "PreOutputConfigError"
            } else if (renderer.outputFormat != null && renderer.numFramesOut == 0) {
                "PreOutputError"
            } else if (renderer.numFramesOut <= renderer.refreshRate * EARLY_OUTPUT_SECONDS) {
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
                    caps.getAchievableFrameRatesFor(renderer.initialWidth, renderer.initialHeight)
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
                renderer.capabilitiesOrNull(decoder, mimeType)
                    ?: return "$label capabilities: UNREADABLE!$DELIMITER"
            val caps = capabilities.videoCapabilities.orNpe("The $label video capabilities")
            return rangeLines(label, caps, renderer)
        }

        private fun settingsLines(renderer: MediaCodecDecoderRenderer): String {
            var str = ""
            str += "Configured format: ${renderer.configuredFormat}$DELIMITER"
            str += "Input format: ${renderer.inputFormat}$DELIMITER"
            str += "Output format: ${renderer.outputFormat}$DELIMITER"
            str += "Adaptive playback: ${renderer.adaptivePlayback}$DELIMITER"
            str += "GL Renderer: ${renderer.glRenderer}$DELIMITER"
            // str += "Build fingerprint: " + Build.FINGERPRINT + DELIMITER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                str += "SOC: ${Build.SOC_MANUFACTURER} - ${Build.SOC_MODEL}$DELIMITER"
                str += "Performance class: ${Build.VERSION.MEDIA_PERFORMANCE_CLASS}$DELIMITER"
                // The Java had the vendor parameters of the decoder here, commented out.
            }
            str += "Consecutive crashes: ${renderer.consecutiveCrashCount}$DELIMITER"
            str += "RFI active: ${renderer.refFrameInvalidationActive}$DELIMITER"
            str += "Using modern SPS patching: true$DELIMITER"
            str += "Fused IDR frames: ${renderer.fusedIdrFrame}$DELIMITER"
            str += "Video dimensions: ${renderer.initialWidth}x${renderer.initialHeight}$DELIMITER"
            str += "FPS target: ${renderer.refreshRate}$DELIMITER"
            str += "Bitrate: ${renderer.prefs.bitrate} Kbps$DELIMITER"
            str +=
                "CSD stats: ${renderer.numVpsIn}, ${renderer.numSpsIn}, ${renderer.numPpsIn}$DELIMITER"
            str += "Frames in-out: ${renderer.numFramesIn}, ${renderer.numFramesOut}$DELIMITER"
            str +=
                "Total frames received: ${renderer.globalVideoStats.totalFramesReceived}$DELIMITER"
            str +=
                "Total frames rendered: ${renderer.globalVideoStats.totalFramesRendered}$DELIMITER"
            str +=
                "Frame losses: ${renderer.globalVideoStats.framesLost} in " +
                    "${renderer.globalVideoStats.frameLossEvents} loss events$DELIMITER"
            str +=
                "Average end-to-end client latency: ${renderer.getAverageEndToEndLatency()}ms" +
                    DELIMITER
            str +=
                "Average hardware decoder latency: ${renderer.getAverageDecoderLatency()}ms" +
                    DELIMITER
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

        companion object {
            private const val serialVersionUID = 8985937536997012406L

            // BuildConfig.DEBUG is not a constant, so this is set when the class is first used.
            val DELIMITER: String = if (BuildConfig.DEBUG) "\n" else " | "
        }
    }
}

private fun <T : Any> T?.orNpe(what: String): T =
    this ?: throw NullPointerException("$what is not available")
