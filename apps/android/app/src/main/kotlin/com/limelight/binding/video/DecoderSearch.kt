package com.limelight.binding.video

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecList
import android.os.Build
import com.limelight.LimeLog
import java.util.LinkedList

/** The walk over the codec list of the device, and what it skips. */
internal class DecoderSearch(
    private val blacklistedDecoderPrefixes: List<String>,
    private val bypassSoftwareBlock: Boolean,
) {
    private fun getMediaCodecList(): LinkedList<MediaCodecInfo> {
        val infoList = LinkedList<MediaCodecInfo>()

        val mcl = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        infoList.addAll(mcl.codecInfos)

        return infoList
    }

    private fun isCodecBlacklisted(codecInfo: MediaCodecInfo): Boolean {
        // Use the new isSoftwareOnly() function on Android Q
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (!bypassSoftwareBlock && codecInfo.isSoftwareOnly) {
                LimeLog.info("Skipping software-only decoder: " + codecInfo.name)
                return true
            }
        }

        // Check for explicitly blacklisted decoders
        if (matchesDecoderPrefix(blacklistedDecoderPrefixes, codecInfo.name)) {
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

    fun findFirstDecoder(mimeType: String): MediaCodecInfo? {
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

    // BOREALIS: findProbableSafeDecoder skips a decoder that throws for its capabilities, so it
    // finds nothing for a type whose only decoders throw, and a caller cannot tell that from a
    // device without a decoder. This answers the first decoder of the type, with the candidates of
    // that search (no encoder, alias or blacklisted decoder), when every one of them throws; it
    // answers null when there is none, or when one can be read, which the search would have found.
    fun findDecoderWhenAllThrow(mimeType: String): MediaCodecInfo? {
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

    fun findKnownSafeDecoder(mimeType: String, requiredProfile: Int): MediaCodecInfo? {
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
