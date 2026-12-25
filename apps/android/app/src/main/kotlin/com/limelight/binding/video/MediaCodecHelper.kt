package com.limelight.binding.video

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ConfigurationInfo
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import com.limelight.LimeLog
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.util.LinkedList

// TooManyFunctions and LargeClass stay: the class waits for its split (Sprint 18d backlog).
@Suppress("TooManyFunctions", "LargeClass")
object MediaCodecHelper {
    private const val NOT_INITIALIZED = "MediaCodecHelper must be initialized before use"

    // OpenGL ES 3.0 is the first version with Tegra K1 class reference frame invalidation.
    private const val GL_ES_VERSION_3_0 = 0x30000
    private const val ADRENO_620_MODEL = 620
    private const val LOW_END_SNAPDRAGON_MAX_RFI_HEIGHT = 720

    private const val FOUR_SLICES_PER_FRAME = 4

    private val blacklistedDecoderPrefixes: MutableList<String> = LinkedList()
    private val blacklistedAdaptivePlaybackPrefixes: MutableList<String> = LinkedList()
    private val baselineProfileHackPrefixes: MutableList<String> = LinkedList()
    private val directSubmitPrefixes: MutableList<String> = LinkedList()
    private val constrainedHighProfilePrefixes: MutableList<String> = LinkedList()
    private val whitelistedHevcDecoders: MutableList<String> = LinkedList()
    private val refFrameInvalidationAvcPrefixes: MutableList<String> = LinkedList()
    private val refFrameInvalidationHevcPrefixes: MutableList<String> = LinkedList()
    private val useFourSlicesPrefixes: MutableList<String> = LinkedList()

    private val SHOULD_BYPASS_SOFTWARE_BLOCK =
        Build.HARDWARE == "ranchu" || Build.HARDWARE == "cheets" || Build.BRAND == "Android-x86"

    private var isLowEndSnapdragon = false
    private var isAdreno620 = false
    private var initialized = false

    init {
        // These decoders have low enough input buffer latency that they
        // can be directly invoked from the receive thread
        directSubmitPrefixes.add("omx.qcom")
        directSubmitPrefixes.add("omx.sec")
        directSubmitPrefixes.add("omx.exynos")
        directSubmitPrefixes.add("omx.intel")
        directSubmitPrefixes.add("omx.brcm")
        directSubmitPrefixes.add("omx.TI")
        directSubmitPrefixes.add("omx.arc")
        directSubmitPrefixes.add("omx.nvidia")

        // All Codec2 decoders
        directSubmitPrefixes.add("c2.")
    }

    init {
        refFrameInvalidationHevcPrefixes.add("omx.exynos")
        refFrameInvalidationHevcPrefixes.add("c2.exynos")

        // Qualcomm and NVIDIA may be added at runtime
    }

    init {
        // Blacklist software decoders that don't support H264 high profile except on systems
        // that are expected to only have software decoders (like emulators).
        if (!SHOULD_BYPASS_SOFTWARE_BLOCK) {
            blacklistedDecoderPrefixes.add("omx.google")
            blacklistedDecoderPrefixes.add("AVCDecoder")

            // We want to avoid ffmpeg decoders since they're usually software decoders,
            // but we'll defer to the Android 10 isSoftwareOnly() API on newer devices
            // to determine if we should use these or not.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                blacklistedDecoderPrefixes.add("OMX.ffmpeg")
            }
        }

        // Force these decoders disabled because:
        // 1) They are software decoders, so the performance is terrible
        // 2) They crash with our HEVC stream anyway (at least prior to CSD batching)
        blacklistedDecoderPrefixes.add("OMX.qcom.video.decoder.hevcswvdec")
        blacklistedDecoderPrefixes.add("OMX.SEC.hevc.sw.dec")
    }

    init {
        baselineProfileHackPrefixes.add("omx.intel")

        // The Intel decoder on Lollipop on Nexus Player would increase latency badly
        // if adaptive playback was enabled so let's avoid it to be safe.
        blacklistedAdaptivePlaybackPrefixes.add("omx.intel")
        // The MediaTek decoder crashes at 1080p when adaptive playback is enabled
        // on some Android TV devices with HEVC only.
        blacklistedAdaptivePlaybackPrefixes.add("omx.mtk")

        constrainedHighProfilePrefixes.add("omx.intel")
    }

    init {
        // Allow software HEVC decoding in the official AOSP emulator
        if (Build.HARDWARE == "ranchu") {
            whitelistedHevcDecoders.add("omx.google")
        }

        // Exynos seems to be the only HEVC decoder that works reliably
        whitelistedHevcDecoders.add("omx.exynos")

        // On Darcy (Shield 2017), HEVC runs fine with no fixups required. For some reason,
        // other X1 implementations require bitstream fixups. However, since numReferenceFrames
        // has been supported in GFE since late 2017, we'll go ahead and enable HEVC for all
        // device models.
        //
        // NVIDIA does partial HEVC acceleration on the Shield Tablet. I don't know
        // whether the performance is good enough to use for streaming, but they're
        // using the same omx.nvidia.h265.decode name as the Shield TV which has a
        // fully accelerated HEVC pipeline. AFAIK, the only K1 devices with this
        // partially accelerated HEVC decoder are the Shield Tablet and Xiaomi MiPad,
        // so I'll check for those here.
        if (
            !Build.DEVICE.equals("shieldtablet", ignoreCase = true) &&
                !Build.DEVICE.equals("mocha", ignoreCase = true)
        ) {
            whitelistedHevcDecoders.add("omx.nvidia")
        }

        // Plot twist: On newer Sony devices (BRAVIA_ATV2, BRAVIA_ATV3_4K, BRAVIA_UR1_4K) the H.264
        // decoder crashes on several configurations (> 60 FPS and 1440p) that work with HEVC, so
        // we'll whitelist those devices for HEVC.
        if (Build.DEVICE.startsWith("BRAVIA_")) {
            whitelistedHevcDecoders.add("omx.mtk")
        }

        // Amlogic requires 1 reference frame for HEVC to avoid hanging. Since it's been years
        // since GFE added support for maxNumReferenceFrames, we'll just enable all Amlogic SoCs
        // running Android 9 or later.
        //
        // NB: We don't do this on Sabrina (GCWGTV) because H.264 is lower latency when we use
        // vendor.low-latency.enable. We will still use HEVC if
        // decoderCanMeetPerformancePointWithHevcAndNotAvc() determines it's the only way to meet
        // the performance requirements.
        //
        // With the Android 12 update, Sabrina now uses HEVC (with RFI) based upon
        // FEATURE_LowLatency support, which provides equivalent latency to H.264 now.
        //
        // Inherited open question: should we do this for all Amlogic S905X SoCs?
        if (!Build.DEVICE.equals("sabrina", ignoreCase = true)) {
            whitelistedHevcDecoders.add("omx.amlogic")
        }

        // Realtek SoCs are used inside many Android TV devices and can only do 4K60 with HEVC.
        // We'll enable those HEVC decoders by default and see if anything breaks.
        whitelistedHevcDecoders.add("omx.realtek")

        // These theoretically have good HEVC decoding capabilities (potentially better than
        // their AVC decoders), but haven't been tested enough
        // whitelistedHevcDecoders.add("omx.rk");

        // Let's see if HEVC decoders are finally stable with C2
        whitelistedHevcDecoders.add("c2.")

        // Based on GPU attributes queried at runtime, the omx.qcom/c2.qti prefix will be added
        // during initialization to avoid SoCs with broken HEVC decoders.
    }

    init {
        // Software decoders will use 4 slices per frame to allow for slice multithreading
        useFourSlicesPrefixes.add("omx.google")
        useFourSlicesPrefixes.add("AVCDecoder")
        useFourSlicesPrefixes.add("omx.ffmpeg")
        useFourSlicesPrefixes.add("c2.android")

        // Old Qualcomm decoders are detected at runtime
    }

    // Every public decision starts with this, directly or through isDecoderInList, so a decision
    // made before initialize throws whatever it would have answered.
    private fun requireInitialized() {
        check(initialized) { NOT_INITIALIZED }
    }

    @JvmStatic
    fun initialize(context: Context, glRenderer: String) {
        if (initialized) {
            return
        }

        // What the context says is read before the first list changes: the reads can throw, and a
        // retry after an exception must not find the entries of the failed run in the lists.
        val isAmazonDevice =
            context.packageManager.hasSystemFeature("amazon.hardware.fire_tv") ||
                Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val glEsVersion = activityManager.deviceConfigurationInfo.reqGlEsVersion

        // Older Sony ATVs (SVP-DTV15) have broken MediaTek codecs (decoder hangs after rendering
        // the first frame). I know the Fire TV 2 and 3 works, so I'll whitelist Amazon devices
        // which seem to actually be tested. We still have to check Build.MANUFACTURER to catch
        // Amazon Fire tablets.
        if (isAmazonDevice) {
            // HEVC and RFI have been confirmed working on Fire TV 2, Fire TV Stick 2, Fire TV 4K
            // Max, Fire HD 8 2020, and Fire HD 8 2022 models.
            //
            // This is probably a good enough sample to conclude that all MediaTek Fire OS devices
            // are likely to be okay.
            whitelistedHevcDecoders.add("omx.mtk")
            refFrameInvalidationHevcPrefixes.add("omx.mtk")
            refFrameInvalidationHevcPrefixes.add("c2.mtk")

            // This requires setting vdec-lowlatency on the Fire TV 3, otherwise the decoder
            // never produces any output frames. See comment above for details on why we only
            // do this for Fire TV devices.
            whitelistedHevcDecoders.add("omx.amlogic")

            // Fire TV 3 seems to produce random artifacts on HEVC streams after packet loss.
            // Enabling RFI turns these artifacts into full decoder output hangs, so let's not
            // enable that for Fire OS 6 Amlogic devices. We will leave HEVC enabled because
            // that's the only way these devices can hit 4K. Hopefully this is just a problem with
            // the BSP used in the Fire OS 6 Amlogic devices, so we will leave this enabled for
            // Fire OS 7+.
            //
            // Apart from a few TV models, the main Amlogic-based Fire TV devices are the Fire TV
            // Cubes and Fire TV 3. This check will exclude the Fire TV 3 and Fire TV Cube 1, but
            // allow the newer Fire TV Cubes to use HEVC RFI.
            refFrameInvalidationHevcPrefixes.add("omx.amlogic")
            refFrameInvalidationHevcPrefixes.add("c2.amlogic")
        }

        if (glEsVersion != ConfigurationInfo.GL_ES_VERSION_UNDEFINED) {
            LimeLog.info("OpenGL ES version: " + glEsVersion)

            isLowEndSnapdragon = ChipFacts.isLowEndSnapdragonRenderer(glRenderer)
            isAdreno620 = ChipFacts.getAdrenoRendererModelNumber(glRenderer) == ADRENO_620_MODEL

            // Tegra K1 and later can do reference frame invalidation properly
            if (glEsVersion >= GL_ES_VERSION_3_0) {
                LimeLog.info(
                    "Added omx.nvidia/c2.nvidia to reference frame invalidation support list"
                )
                refFrameInvalidationAvcPrefixes.add("omx.nvidia")

                // Exclude HEVC RFI on Pixel C and Tegra devices prior to Android 11. Misbehaving
                // RFI on these devices can cause hundreds of milliseconds of latency, so it's not
                // worth using it unless we're absolutely sure that it will not cause increased
                // latency.
                if (
                    !Build.DEVICE.equals("dragon", ignoreCase = true) &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ) {
                    refFrameInvalidationHevcPrefixes.add("omx.nvidia")
                }

                refFrameInvalidationAvcPrefixes.add("c2.nvidia") // Unconfirmed
                refFrameInvalidationHevcPrefixes.add("c2.nvidia") // Unconfirmed

                LimeLog.info("Added omx.qcom/c2.qti to reference frame invalidation support list")
                refFrameInvalidationAvcPrefixes.add("omx.qcom")
                refFrameInvalidationHevcPrefixes.add("omx.qcom")
                refFrameInvalidationAvcPrefixes.add("c2.qti")
                refFrameInvalidationHevcPrefixes.add("c2.qti")
            }

            // Qualcomm's early HEVC decoders break hard on our HEVC stream. The best check to
            // tell the good from the bad decoders are the generation of Adreno GPU included:
            // 3xx - bad
            // 4xx - good
            //
            // The "good" GPUs support GLES 3.1, but we can't just check that directly
            // (see comment on isGLES31SnapdragonRenderer).
            //
            if (ChipFacts.isGLES31SnapdragonRenderer(glRenderer)) {
                LimeLog.info("Added omx.qcom/c2.qti to HEVC decoders based on GLES 3.1+ support")
                whitelistedHevcDecoders.add("omx.qcom")
                whitelistedHevcDecoders.add("c2.qti")
            } else {
                blacklistedDecoderPrefixes.add("OMX.qcom.video.decoder.hevc")

                // These older decoders need 4 slices per frame for best performance
                useFourSlicesPrefixes.add("omx.qcom")
            }

            // Older MediaTek SoCs have issues with HEVC rendering but the newer chips with
            // PowerVR GPUs have good HEVC support.
            if (ChipFacts.isPowerVR(glRenderer)) {
                LimeLog.info("Added omx.mtk to HEVC decoders based on PowerVR GPU")
                whitelistedHevcDecoders.add("omx.mtk")

                // This SoC (MT8176 in GPD XD+) supports AVC RFI too, but the
                // maxNumReferenceFrames setting required to make it work adds a huge amount of
                // latency. However, RFI on HEVC causes decoder hangs on the newer GE8100, GE8300,
                // and GE8320 GPUs, so we limit it to the Series6XT GPUs where we know it works.
                if (glRenderer.contains("GX6")) {
                    LimeLog.info("Added omx.mtk/c2.mtk to RFI list for HEVC")
                    refFrameInvalidationHevcPrefixes.add("omx.mtk")
                    refFrameInvalidationHevcPrefixes.add("c2.mtk")
                }
            }
        }

        initialized = true
    }

    private fun isDecoderInList(decoderList: List<String>, decoderName: String): Boolean {
        requireInitialized()

        return matchesDecoderPrefix(decoderList, decoderName)
    }

    @JvmStatic
    fun setDecoderLowLatencyOptions(
        videoFormat: MediaFormat,
        decoderInfo: MediaCodecInfo,
        tryNumber: Int,
    ): Boolean {
        requireInitialized()

        return LowLatencyOptions.setDecoderLowLatencyOptions(
            videoFormat,
            decoderInfo,
            tryNumber,
            isAdreno620,
        )
    }

    // Kept (BORE-180): vendor codecs throw undocumented exceptions; the probe tolerates them.
    @Suppress("TooGenericExceptionCaught")
    @JvmStatic
    fun decoderSupportsFusedIdrFrame(decoderInfo: MediaCodecInfo, mimeType: String): Boolean {
        requireInitialized()

        // If adaptive playback is supported, we can submit new CSD together with a keyframe
        try {
            if (
                decoderInfo
                    .getCapabilitiesForType(mimeType)
                    .isFeatureSupported(CodecCapabilities.FEATURE_AdaptivePlayback)
            ) {
                LimeLog.info("Decoder supports fused IDR frames (FEATURE_AdaptivePlayback)")
                return true
            }
        } catch (e: Exception) {
            // Tolerate buggy codecs
            BorealisLog.w(
                LogTag.VIDEO,
                "Could not check the fused IDR support of ${decoderInfo.name}",
                e,
            )
        }

        return false
    }

    // Kept (BORE-180): vendor codecs throw undocumented exceptions; the probe tolerates them.
    @Suppress("TooGenericExceptionCaught")
    @JvmStatic
    fun decoderSupportsAdaptivePlayback(decoderInfo: MediaCodecInfo, mimeType: String): Boolean {
        if (isDecoderInList(blacklistedAdaptivePlaybackPrefixes, decoderInfo.name)) {
            LimeLog.info("Decoder blacklisted for adaptive playback")
            return false
        }

        try {
            if (
                decoderInfo
                    .getCapabilitiesForType(mimeType)
                    .isFeatureSupported(CodecCapabilities.FEATURE_AdaptivePlayback)
            ) {
                // This will make getCapabilities() return that adaptive playback is supported
                LimeLog.info("Adaptive playback supported (FEATURE_AdaptivePlayback)")
                return true
            }
        } catch (e: Exception) {
            // Tolerate buggy codecs
            BorealisLog.w(
                LogTag.VIDEO,
                "Could not check the adaptive playback support of ${decoderInfo.name}",
                e,
            )
        }

        return false
    }

    @JvmStatic
    fun decoderNeedsConstrainedHighProfile(decoderName: String): Boolean {
        return isDecoderInList(constrainedHighProfilePrefixes, decoderName)
    }

    @JvmStatic
    fun decoderCanDirectSubmit(decoderName: String): Boolean {
        return isDecoderInList(directSubmitPrefixes, decoderName) && !ChipFacts.isExynos4Device()
    }

    @JvmStatic
    fun decoderNeedsBaselineSpsHack(decoderName: String): Boolean {
        return isDecoderInList(baselineProfileHackPrefixes, decoderName)
    }

    @JvmStatic
    fun getDecoderOptimalSlicesPerFrame(decoderName: String): Byte {
        return if (isDecoderInList(useFourSlicesPrefixes, decoderName)) {
            // 4 slices per frame reduces decoding latency on older Qualcomm devices
            FOUR_SLICES_PER_FRAME.toByte()
        } else {
            // 1 slice per frame produces the optimal encoding efficiency
            1
        }
    }

    @JvmStatic
    fun decoderSupportsRefFrameInvalidationAvc(decoderName: String, videoHeight: Int): Boolean {
        requireInitialized()

        // Reference frame invalidation is broken on low-end Snapdragon SoCs at 1080p.
        if (videoHeight > LOW_END_SNAPDRAGON_MAX_RFI_HEIGHT && isLowEndSnapdragon) {
            return false
        }

        // This device seems to crash constantly at 720p, so try disabling
        // RFI to see if we can get that under control.
        if (Build.DEVICE == "b3" || Build.DEVICE == "b5") {
            return false
        }

        return isDecoderInList(refFrameInvalidationAvcPrefixes, decoderName)
    }

    @JvmStatic
    fun decoderSupportsRefFrameInvalidationHevc(decoderInfo: MediaCodecInfo): Boolean {
        requireInitialized()

        // HEVC decoders seem to universally support RFI, but it can have huge latency penalties
        // for some decoders due to the number of references frames being > 1. Old Amlogic
        // decoders are known to have this problem.
        //
        // If the decoder supports FEATURE_LowLatency or any vendor low latency option,
        // we will use that as an indication that it can handle HEVC RFI without excessively
        // buffering frames.
        if (
            LowLatencyOptions.decoderSupportsAndroidRLowLatency(decoderInfo, "video/hevc") ||
                LowLatencyOptions.decoderSupportsKnownVendorLowLatencyOption(decoderInfo.name)
        ) {
            LimeLog.info("Enabling HEVC RFI based on low latency option support")
            return true
        }

        return isDecoderInList(refFrameInvalidationHevcPrefixes, decoderInfo.name)
    }

    @JvmStatic
    fun decoderSupportsRefFrameInvalidationAv1(decoderInfo: MediaCodecInfo): Boolean {
        requireInitialized()

        // We'll use the same heuristics as HEVC for now
        if (
            LowLatencyOptions.decoderSupportsAndroidRLowLatency(decoderInfo, "video/av01") ||
                LowLatencyOptions.decoderSupportsKnownVendorLowLatencyOption(decoderInfo.name)
        ) {
            LimeLog.info("Enabling AV1 RFI based on low latency option support")
            return true
        }

        return false
    }

    @JvmStatic
    fun decoderIsWhitelistedForHevc(decoderInfo: MediaCodecInfo): Boolean {
        requireInitialized()

        if (isSoftwareDecoder(decoderInfo)) {
            LimeLog.info("Disallowing HEVC on software decoder: " + decoderInfo.name)
            return false
        }

        // Otherwise, we use our list of known working HEVC decoders
        return hevcAllowedByPerformanceClass() ||
            hevcAllowedByLowLatency(decoderInfo) ||
            isDecoderInList(whitelistedHevcDecoders, decoderInfo.name)
    }

    // Software decoders are terrible and we never want to use them.
    // We want to catch decoders like:
    // OMX.qcom.video.decoder.hevcswvdec
    // OMX.SEC.hevc.sw.dec
    private fun isSoftwareDecoder(decoderInfo: MediaCodecInfo): Boolean {
        return decoderInfo.name.contains("sw", ignoreCase = true) ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (!decoderInfo.isHardwareAccelerated || decoderInfo.isSoftwareOnly))
    }

    // If this device is media performance class 12 or higher, we will assume any hardware
    // HEVC decoder present is fast and modern enough for streaming.
    //
    // [5.3/H-1-1] MUST NOT drop more than 2 frames in 10 seconds (i.e less than 0.333 percent
    // frame drop) for a 1080p 60 fps video session under load.
    private fun hevcAllowedByPerformanceClass(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            LimeLog.info("Media performance class: " + Build.VERSION.MEDIA_PERFORMANCE_CLASS)
            if (Build.VERSION.MEDIA_PERFORMANCE_CLASS >= Build.VERSION_CODES.S) {
                LimeLog.info("Allowing HEVC based on media performance class")
                return true
            }
        }
        return false
    }

    // If the decoder supports FEATURE_LowLatency, we will assume it is fast and modern enough
    // to be preferable for streaming over H.264 decoders.
    private fun hevcAllowedByLowLatency(decoderInfo: MediaCodecInfo): Boolean {
        if (LowLatencyOptions.decoderSupportsAndroidRLowLatency(decoderInfo, "video/hevc")) {
            LimeLog.info("Allowing HEVC based on FEATURE_LowLatency support")
            return true
        }
        return false
    }

    @JvmStatic
    fun isDecoderWhitelistedForAv1(decoderInfo: MediaCodecInfo): Boolean {
        requireInitialized()

        // Google didn't have official support for AV1 (or more importantly, a CTS test) until
        // Android 10, so don't use any decoder before then.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }

        if (isSoftwareDecoder(decoderInfo)) {
            LimeLog.info("Disallowing AV1 on software decoder: " + decoderInfo.name)
            return false
        }

        // Inherited note: test some AV1 decoders.
        return false
    }

    private fun getMediaCodecList(): LinkedList<MediaCodecInfo> {
        val infoList = LinkedList<MediaCodecInfo>()

        val mcl = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        infoList.addAll(mcl.codecInfos)

        return infoList
    }

    private fun isCodecBlacklisted(codecInfo: MediaCodecInfo): Boolean {
        // Use the new isSoftwareOnly() function on Android Q
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (!SHOULD_BYPASS_SOFTWARE_BLOCK && codecInfo.isSoftwareOnly) {
                LimeLog.info("Skipping software-only decoder: " + codecInfo.name)
                return true
            }
        }

        // Check for explicitly blacklisted decoders
        if (isDecoderInList(blacklistedDecoderPrefixes, codecInfo.name)) {
            LimeLog.info("Skipping blacklisted decoder: " + codecInfo.name)
            return true
        }

        return false
    }

    // Encoders, and the compatibility aliases that Android 10 lists, are not candidates.
    private fun isEncoderOrAlias(codecInfo: MediaCodecInfo): Boolean {
        return codecInfo.isEncoder ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && codecInfo.isAlias)
    }

    @JvmStatic
    fun findFirstDecoder(mimeType: String): MediaCodecInfo? {
        requireInitialized()

        for (codecInfo in getMediaCodecList()) {
            if (isEncoderOrAlias(codecInfo)) {
                continue
            }

            // Find a decoder that supports the specified video format. A blacklisted decoder is
            // logged once for each listing of the type and the walk goes on.
            for (mime in codecInfo.supportedTypes) {
                if (mime.equals(mimeType, ignoreCase = true) && !isCodecBlacklisted(codecInfo)) {
                    LimeLog.info("First decoder choice is " + codecInfo.name)
                    return codecInfo
                }
            }
        }

        return null
    }

    @JvmStatic
    fun findProbableSafeDecoder(mimeType: String, requiredProfile: Int): MediaCodecInfo? {
        requireInitialized()

        // Now look for decoders we know are safe
        return findKnownSafeDecoder(mimeType, requiredProfile)
    }

    // BOREALIS: findProbableSafeDecoder skips a decoder that throws for its capabilities, so it
    // finds nothing for a type whose only decoders throw, and a caller cannot tell that from a
    // device without a decoder. This answers the first decoder of the type, with the candidates of
    // that search (no encoder, alias or blacklisted decoder), when every one of them throws; it
    // answers null when there is none, or when one can be read, which the search would have found.
    @JvmStatic
    fun findDecoderWhenAllThrow(mimeType: String): MediaCodecInfo? {
        requireInitialized()

        var first: MediaCodecInfo? = null
        for (codecInfo in getMediaCodecList()) {
            val mime =
                if (isEncoderOrAlias(codecInfo)) null
                else codecInfo.supportedTypes.firstOrNull { it.equals(mimeType, ignoreCase = true) }

            if (mime == null || isCodecBlacklisted(codecInfo)) {
                continue
            }

            if (readCapabilities(codecInfo, mime) != null) {
                return null
            }

            if (first == null) {
                first = codecInfo
            }
        }

        first?.let { LimeLog.info("Every decoder for $mimeType throws, the first is ${it.name}") }
        return first
    }

    // Some bad decoders throw IllegalArgumentExceptions from getCapabilitiesForType. The Java gave
    // up the whole search for one of them and took the first decoder, whatever the required
    // profile; a decoder that throws is skipped now and the search goes on.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun readCapabilities(codecInfo: MediaCodecInfo, mimeType: String): CodecCapabilities? {
        return try {
            codecInfo.getCapabilitiesForType(mimeType)
        } catch (e: Exception) {
            LimeLog.info("Skipping decoder that throws for its capabilities: ${codecInfo.name}")
            null
        }
    }

    // The Java's decoderSupportsAndroidRLowLatency swallowed a feature check that threw and
    // answered false. Reading the capabilities once left the feature check unguarded here, and this
    // guard restores that: a decoder whose feature check throws counts as one without the feature,
    // so round 1 skips it and round 2, which does not ask for the feature, may still take it.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun supportsLowLatencyFeature(
        codecInfo: MediaCodecInfo,
        caps: CodecCapabilities,
    ): Boolean {
        return try {
            LowLatencyOptions.capabilitiesSupportAndroidRLowLatency(caps)
        } catch (e: Exception) {
            LimeLog.info(
                "Treating decoder that throws for its feature check as lacking " +
                    "FEATURE_LowLatency: ${codecInfo.name}"
            )
            false
        }
    }

    // The capabilities of one listing of the type of a decoder in a round (0 is the first), or null
    // when the listing is skipped: the decoder is blacklisted or throws for its capabilities, or it
    // lacks FEATURE_LowLatency in the first round.
    private fun readSafeCapabilities(
        codecInfo: MediaCodecInfo,
        mime: String,
        round: Int,
    ): CodecCapabilities? {
        LimeLog.info("Examining decoder capabilities of ${codecInfo.name} (round ${round + 1})")

        // Skip blacklisted codecs
        if (isCodecBlacklisted(codecInfo)) {
            return null
        }

        val caps = readCapabilities(codecInfo, mime)

        if (caps != null && round == 0 && !supportsLowLatencyFeature(codecInfo, caps)) {
            LimeLog.info("Skipping decoder that lacks FEATURE_LowLatency for round 1")
            return null
        }

        return caps
    }

    // Any profile is good when none is required.
    private fun supportsRequiredProfile(
        codecInfo: MediaCodecInfo,
        caps: CodecCapabilities,
        requiredProfile: Int,
    ): Boolean {
        if (requiredProfile == -1) {
            return true
        }

        if (caps.profileLevels.any { it.profile == requiredProfile }) {
            LimeLog.info("Decoder ${codecInfo.name} supports required profile")
            return true
        }

        LimeLog.info("Decoder ${codecInfo.name} does NOT support required profile")
        return false
    }

    private fun findKnownSafeDecoder(mimeType: String, requiredProfile: Int): MediaCodecInfo? {
        // Some devices (Exynos devces, at least) have two sets of decoders.
        // The first set of decoders are C2 which do not support FEATURE_LowLatency,
        // but the second set of OMX decoders do support FEATURE_LowLatency. We want
        // to pick the OMX decoders despite the fact that C2 is listed first.
        // On some Qualcomm devices (like Pixel 4), there are separate low latency decoders
        // (like c2.qti.hevc.decoder.low_latency) that advertise FEATURE_LowLatency while
        // the standard ones (like c2.qti.hevc.decoder) do not. Like Exynos, the decoders
        // with FEATURE_LowLatency support are listed after the standard ones.
        for (round in 0 until 2) {
            for (codecInfo in getMediaCodecList()) {
                if (isEncoderOrAlias(codecInfo)) {
                    continue
                }

                // Find a decoder that supports the requested video format
                for (mime in codecInfo.supportedTypes) {
                    if (!mime.equals(mimeType, ignoreCase = true)) {
                        continue
                    }

                    val caps = readSafeCapabilities(codecInfo, mime, round)
                    if (caps != null && supportsRequiredProfile(codecInfo, caps, requiredProfile)) {
                        return codecInfo
                    }
                }
            }
        }

        return null
    }
}
