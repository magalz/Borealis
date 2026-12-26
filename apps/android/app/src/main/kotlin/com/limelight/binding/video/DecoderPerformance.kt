package com.limelight.binding.video

import android.media.MediaCodecInfo
import android.os.Build
import android.util.Range
import com.limelight.preferences.PreferenceConfiguration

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
        val fpsRange: Range<Double>? = caps.getAchievableFrameRatesFor(prefs.width, prefs.height)
        fpsRange?.let { prefs.fps <= it.upper }
    } catch (ignored: IllegalArgumentException) {
        // Video size not supported at any frame rate
        false
    }

// BOREALIS: HEVC and AV1 may use a decoder that throws for its capabilities, as AVC may, and
// that decoder has no capabilities to ask about (what the Main10 answers and the crash text
// do), so a read that throws gives null.
@Suppress("TooGenericExceptionCaught", "SwallowedException")
internal fun capabilitiesOrNull(
    decoder: MediaCodecInfo,
    mimeType: String,
): MediaCodecInfo.CodecCapabilities? =
    try {
        decoder.getCapabilitiesForType(mimeType)
    } catch (e: Exception) {
        null
    }

internal fun decoderCanMeetPerformancePointWithHevcAndNotAvc(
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
