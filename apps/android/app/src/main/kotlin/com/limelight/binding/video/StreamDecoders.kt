package com.limelight.binding.video

import android.media.MediaCodecInfo
import com.limelight.LimeLog
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration

/** The decoder chosen for each codec, and what those decoders can do. */
internal class StreamDecoders(
    prefs: PreferenceConfiguration,
    requestedHdr: Boolean,
    consecutiveCrashCount: Int,
) {
    var avcDecoder: MediaCodecInfo? = null
        private set

    var hevcDecoder: MediaCodecInfo? = null
        private set

    var av1Decoder: MediaCodecInfo? = null
        private set

    private var directSubmit = false
    private var refFrameInvalidationAvc = false
    private var refFrameInvalidationHevc = false
    private var refFrameInvalidationAv1 = false
    private var optimalSlicesPerFrame: Byte = 0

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

    private fun findAvcDecoder(): MediaCodecInfo? =
        MediaCodecHelper.findProbableSafeDecoder(
            "video/avc",
            MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
        ) ?: MediaCodecHelper.findFirstDecoder("video/avc")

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

    fun getDecoderName(videoFormat: Int): String? {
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

    fun decoderForStream(mimeType: String): MediaCodecInfo? =
        when (mimeType) {
            MIME_AVC -> avcDecoder
            MIME_HEVC -> hevcDecoder
            else -> av1Decoder
        }

    fun refFrameInvalidationFor(mimeType: String): Boolean =
        when (mimeType) {
            MIME_AVC -> refFrameInvalidationAvc
            MIME_HEVC -> refFrameInvalidationHevc
            else -> refFrameInvalidationAv1
        }

    fun getCapabilities(): Int {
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
}
