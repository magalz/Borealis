package com.limelight.binding.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaFormat
import android.os.Build
import com.limelight.LimeLog
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.util.LinkedList

/** Which low-latency keys a decoder gets, and whether it supports low latency. */
internal object LowLatencyOptions {
    // setDecoderLowLatencyOptions tries the options from the most to the least risky, and an
    // option is set while the try number is below its bound.
    private const val OPERATING_RATE_TRY_BOUND = 3
    private const val VENDOR_OPTIONS_TRY_BOUND = 4
    private const val QUALCOMM_LOW_LATENCY_TRY_BOUND = 5

    private val qualcommDecoderPrefixes: MutableList<String> = LinkedList()
    private val kirinDecoderPrefixes: MutableList<String> = LinkedList()
    private val exynosDecoderPrefixes: MutableList<String> = LinkedList()
    private val amlogicDecoderPrefixes: MutableList<String> = LinkedList()
    private val knownVendorLowLatencyOptions: MutableList<String> = LinkedList()

    init {
        knownVendorLowLatencyOptions.add("vendor.qti-ext-dec-low-latency.enable")
        knownVendorLowLatencyOptions.add(
            "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-req"
        )
        knownVendorLowLatencyOptions.add("vendor.rtc-ext-dec-low-latency.enable")
        knownVendorLowLatencyOptions.add("vendor.low-latency.enable")
    }

    init {
        qualcommDecoderPrefixes.add("omx.qcom")
        qualcommDecoderPrefixes.add("c2.qti")
    }

    init {
        kirinDecoderPrefixes.add("omx.hisi")
        kirinDecoderPrefixes.add("c2.hisi") // Unconfirmed
    }

    init {
        exynosDecoderPrefixes.add("omx.exynos")
        exynosDecoderPrefixes.add("c2.exynos")
    }

    init {
        amlogicDecoderPrefixes.add("omx.amlogic")
        amlogicDecoderPrefixes.add("c2.amlogic") // Unconfirmed
    }

    // A null mime type reaches getCapabilitiesForType as in the Java, whose callers catch what it
    // throws.
    // Kept (BORE-180): vendor codecs throw undocumented exceptions; the probe tolerates them.
    @Suppress("TooGenericExceptionCaught")
    fun decoderSupportsAndroidRLowLatency(
        decoderInfo: MediaCodecInfo,
        mimeType: String?,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val caps = decoderInfo.getCapabilitiesForType(mimeType)
                if (capabilitiesSupportAndroidRLowLatency(caps)) {
                    return true
                }
            } catch (e: Exception) {
                // Tolerate buggy codecs
                BorealisLog.w(
                    LogTag.VIDEO,
                    "Could not check FEATURE_LowLatency of ${decoderInfo.name}",
                    e,
                )
            }
        }

        return false
    }

    fun capabilitiesSupportAndroidRLowLatency(caps: CodecCapabilities): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                caps.isFeatureSupported(CodecCapabilities.FEATURE_LowLatency)
        ) {
            LimeLog.info("Low latency decoding mode supported (FEATURE_LowLatency)")
            return true
        }

        return false
    }

    // Kept (BORE-180): vendor codecs throw undocumented exceptions; the probe tolerates them.
    @Suppress("TooGenericExceptionCaught")
    fun decoderSupportsKnownVendorLowLatencyOption(decoderName: String): Boolean {
        // It's only possible to probe vendor parameters on Android 12 and above.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            var testCodec: MediaCodec? = null
            try {
                // Unfortunately we have to create an actual codec instance to get supported
                // options.
                testCodec = MediaCodec.createByCodecName(decoderName)

                return hasKnownVendorOption(decoderName, testCodec.supportedVendorParameters)
            } catch (e: Exception) {
                // Tolerate buggy codecs
                BorealisLog.w(
                    LogTag.VIDEO,
                    "Could not read the vendor parameters of $decoderName",
                    e,
                )
            } finally {
                testCodec?.release()
            }
        }
        return false
    }

    // See if any of the vendor parameters match ones we know about
    private fun hasKnownVendorOption(decoderName: String, options: List<String>): Boolean {
        for (supportedOption in options) {
            for (knownLowLatencyOption in knownVendorLowLatencyOptions) {
                if (supportedOption.equals(knownLowLatencyOption, ignoreCase = true)) {
                    LimeLog.info("$decoderName supports known low latency option: $supportedOption")
                    return true
                }
            }
        }
        return false
    }

    private fun decoderSupportsMaxOperatingRate(
        decoderName: String,
        isAdreno620: Boolean,
    ): Boolean {
        // Operate at maximum rate to lower latency as much as possible on
        // some Qualcomm platforms. We could also set KEY_PRIORITY to 0 (realtime)
        // but that will actually result in the decoder crashing if it can't satisfy
        // our (ludicrous) operating rate requirement. This seems to cause reliable
        // crashes on the Xiaomi Mi 10 lite 5G and Redmi K30i 5G on Android 10, so
        // we'll disable it on Snapdragon 765G and all non-Qualcomm devices to be safe.
        //
        // NB: Even on Android 10, this optimization still provides significant
        // performance gains on Pixel 2.
        return matchesDecoderPrefix(qualcommDecoderPrefixes, decoderName) && !isAdreno620
    }

    fun setDecoderLowLatencyOptions(
        videoFormat: MediaFormat,
        decoderInfo: MediaCodecInfo,
        tryNumber: Int,
        isAdreno620: Boolean,
    ): Boolean {
        // Options here should be tried in the order of most to least risky. The decoder will use
        // the first MediaFormat that doesn't fail in configure().

        var setNewOption = false

        if (tryNumber < 1) {
            // Official Android 11+ low latency option (KEY_LOW_LATENCY).
            videoFormat.setInteger("low-latency", 1)
            setNewOption = true

            // If this decoder officially supports FEATURE_LowLatency, we will just use that alone
            // for try 0. Otherwise, we'll include it as best effort with other options.
            if (
                decoderSupportsAndroidRLowLatency(
                    decoderInfo,
                    videoFormat.getString(MediaFormat.KEY_MIME),
                )
            ) {
                return true
            }
        }

        if (tryNumber < 2) {
            // MediaTek decoders don't use vendor-defined keys for low latency mode. Instead, they
            // have a modified version of AOSP's ACodec.cpp which supports the "vdec-lowlatency"
            // option. This option is passed down to the decoder as
            // OMX.MTK.index.param.video.LowLatencyDecode.
            //
            // This option is also plumbed for Amazon Amlogic-based devices like the Fire TV 3. Not
            // only does it reduce latency on Amlogic, it fixes the HEVC bug that causes the
            // decoder to not output any frames. Unfortunately, it does the exact opposite for the
            // Xiaomi MITV4-ANSM0, breaking it in the way that Fire TV was broken prior to
            // vdec-lowlatency :(
            //
            // On Fire TV 3, vdec-lowlatency is translated to
            // OMX.amazon.fireos.index.video.lowLatencyDecode.
            //
            // https://github.com/yuan1617/Framwork/blob/master/frameworks/av/media/libstagefright/ACodec.cpp
            // https://github.com/iykex/vendor_mediatek_proprietary_hardware/blob/master/libomx/video/MtkOmxVdecEx/MtkOmxVdecEx.h
            videoFormat.setInteger("vdec-lowlatency", 1)
            setNewOption = true
        }

        if (tryNumber < OPERATING_RATE_TRY_BOUND) {
            setOperatingRateOrPriority(videoFormat, decoderInfo.name, isAdreno620)
            setNewOption = true
        }

        if (setVendorLowLatencyOptions(videoFormat, decoderInfo.name, tryNumber)) {
            setNewOption = true
        }

        return setNewOption
    }

    private fun setOperatingRateOrPriority(
        format: MediaFormat,
        decoderName: String,
        isAdreno620: Boolean,
    ) {
        if (decoderSupportsMaxOperatingRate(decoderName, isAdreno620)) {
            format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
        } else {
            format.setInteger(MediaFormat.KEY_PRIORITY, 0)
        }
    }

    // Sets the vendor keys of the decoder's family for the try number; true when it set one.
    private fun setVendorLowLatencyOptions(
        format: MediaFormat,
        decoderName: String,
        tryNumber: Int,
    ): Boolean {
        var setNewOption = false

        // MediaCodec supports vendor-defined format keys using the
        // "vendor.<extension name>.<parameter name>" syntax. These allow access to functionality
        // that is not exposed through documented MediaFormat.KEY_* values.
        // https://cs.android.com/android/platform/superproject/+/master:hardware/qcom/sdm845/media/mm-video-v4l2/vidc/common/inc/vidc_vendor_extensions.h;l=67
        //
        // MediaCodec vendor extension support was introduced in Android 8.0:
        // https://cs.android.com/android/_/android/platform/frameworks/av/+/01c10f8cdcd58d1e7025f426a72e6e75ba5d7fc2
        // Try vendor-specific low latency options
        //
        // NOTE: Update knownVendorLowLatencyOptions if you modify this code!
        if (matchesDecoderPrefix(qualcommDecoderPrefixes, decoderName)) {
            // Examples of Qualcomm's vendor extensions for Snapdragon 845:
            // https://cs.android.com/android/platform/superproject/+/master:hardware/qcom/sdm845/media/mm-video-v4l2/vidc/vdec/src/omx_vdec_extensions.hpp
            // https://cs.android.com/android/_/android/platform/hardware/qcom/sm8150/media/+/0621ceb1c1b19564999db8293574a0e12952ff6c
            //
            // We will first try both, then try vendor.qti-ext-dec-low-latency.enable alone if that
            // fails
            if (tryNumber < VENDOR_OPTIONS_TRY_BOUND) {
                format.setInteger("vendor.qti-ext-dec-picture-order.enable", 1)
                setNewOption = true
            }
            if (tryNumber < QUALCOMM_LOW_LATENCY_TRY_BOUND) {
                format.setInteger("vendor.qti-ext-dec-low-latency.enable", 1)
                setNewOption = true
            }
        } else if (matchesDecoderPrefix(kirinDecoderPrefixes, decoderName)) {
            if (tryNumber < VENDOR_OPTIONS_TRY_BOUND) {
                // Kirin low latency options
                // https://developer.huawei.com/consumer/cn/forum/topic/0202325564295980115
                format.setInteger(
                    "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-req",
                    1,
                )
                format.setInteger(
                    "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-rdy",
                    -1,
                )
                setNewOption = true
            }
        } else if (matchesDecoderPrefix(exynosDecoderPrefixes, decoderName)) {
            if (tryNumber < VENDOR_OPTIONS_TRY_BOUND) {
                // Exynos low latency option for H.264 decoder
                format.setInteger("vendor.rtc-ext-dec-low-latency.enable", 1)
                setNewOption = true
            }
        } else if (matchesDecoderPrefix(amlogicDecoderPrefixes, decoderName)) {
            if (tryNumber < VENDOR_OPTIONS_TRY_BOUND) {
                // Amlogic low latency vendor extension
                // https://github.com/codewalkerster/android_vendor_amlogic_common_prebuilt_libstagefrighthw/commit/41fefc4e035c476d58491324a5fe7666bfc2989e
                format.setInteger("vendor.low-latency.enable", 1)
                setNewOption = true
            }
        }

        return setNewOption
    }
}
