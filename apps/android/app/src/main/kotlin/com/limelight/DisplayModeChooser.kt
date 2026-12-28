package com.limelight

import android.content.Context
import android.view.Display
import androidx.core.content.ContextCompat
import com.limelight.preferences.PreferenceConfiguration

internal class DisplayModeChooser(private val prefConfig: PreferenceConfiguration) {
    // Pick the optimal display mode explicitly
    fun pickBestDisplayMode(display: Display): Display.Mode {
        var bestMode = display.mode

        LimeLog.info(
            "Current display mode: ${bestMode.physicalWidth}x${bestMode.physicalHeight}x${bestMode.refreshRate}"
        )

        for (candidate in display.supportedModes) {
            LimeLog.info(
                "Examining display mode: ${candidate.physicalWidth}x" +
                    "${candidate.physicalHeight}x${candidate.refreshRate}"
            )

            if (
                rejectsResolution(display, candidate, bestMode) ||
                    rejectsRefreshRate(candidate, bestMode)
            ) {
                continue
            }

            bestMode = candidate
        }

        LimeLog.info(
            "Best display mode: ${bestMode.physicalWidth}x${bestMode.physicalHeight}x${bestMode.refreshRate}"
        )

        return bestMode
    }

    // Whether the resolution of the candidate rules it out, whatever its refresh rate
    private fun rejectsResolution(
        display: Display,
        candidate: Display.Mode,
        bestMode: Display.Mode,
    ): Boolean {
        if (
            candidate.physicalWidth > MAX_SAFE_DISPLAY_WIDTH &&
                prefConfig.width <= MAX_SAFE_DISPLAY_WIDTH
        ) {
            // Avoid resolutions options above 4K to be safe
            return true
        }

        // On non-4K streams, we force the resolution to never change unless it's above
        // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
        // or it's a native resolution stream.
        if (
            prefConfig.width < UHD_WIDTH &&
                prefConfig.fps <= HIGH_FPS &&
                !PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)
        ) {
            if (
                display.mode.physicalWidth != candidate.physicalWidth ||
                    display.mode.physicalHeight != candidate.physicalHeight
            ) {
                return true
            }
        }

        val resolutionReduced =
            candidate.physicalWidth < bestMode.physicalWidth ||
                candidate.physicalHeight < bestMode.physicalHeight
        val resolutionFitsStream =
            candidate.physicalWidth >= prefConfig.width &&
                candidate.physicalHeight >= prefConfig.height

        // Make sure the resolution doesn't regress unless if it's over 60 FPS
        // where we may need to reduce resolution to achieve the desired refresh rate.
        return resolutionReduced && !(prefConfig.fps > HIGH_FPS && resolutionFitsStream)
    }

    // Whether the refresh rate of the candidate rules it out, given the best mode so far
    private fun rejectsRefreshRate(candidate: Display.Mode, bestMode: Display.Mode): Boolean {
        if (
            mayReduceRefreshRate() &&
                isRefreshRateEqualMatch(bestMode.refreshRate) &&
                !isRefreshRateEqualMatch(candidate.refreshRate)
        ) {
            // If we had an equal refresh rate and this one is not, skip it. In min latency
            // mode, we want to always prefer the highest frame rate even though it may cause
            // microstuttering.
            return true
        }

        if (isRefreshRateGoodMatch(bestMode.refreshRate)) {
            return rejectsAgainstGoodMatch(candidate, bestMode)
        }

        // We didn't have a good match. If this one isn't good either, just don't reduce the
        // refresh rate. If it is good, prefer it even if it reduces the refresh rate: lowering
        // the refresh rate can be beneficial when streaming a 60 FPS stream on a 90 Hz device.
        // We want to select 60 Hz to match the frame rate even if the active display mode is
        // 90 Hz.
        return !isRefreshRateGoodMatch(candidate.refreshRate) &&
            candidate.refreshRate < bestMode.refreshRate
    }

    // Whether the candidate is ruled out when the best mode so far is already a good match
    private fun rejectsAgainstGoodMatch(candidate: Display.Mode, bestMode: Display.Mode): Boolean {
        // We've already got a good match, so if this one isn't also good, it's not
        // worth considering at all.
        if (!isRefreshRateGoodMatch(candidate.refreshRate)) {
            return true
        }

        return if (mayReduceRefreshRate()) {
            // User asked for the lowest possible refresh rate, so don't raise it if we
            // have a good match already
            candidate.refreshRate > bestMode.refreshRate
        } else {
            // User asked for the highest possible refresh rate, so don't reduce it if we
            // have a good match already
            candidate.refreshRate < bestMode.refreshRate
        }
    }

    private fun isRefreshRateEqualMatch(refreshRate: Float): Boolean {
        return refreshRate >= prefConfig.fps &&
            refreshRate <= prefConfig.fps + REFRESH_RATE_TOLERANCE
    }

    private fun isRefreshRateGoodMatch(refreshRate: Float): Boolean {
        return refreshRate >= prefConfig.fps &&
            Math.round(refreshRate) % prefConfig.fps <= REFRESH_RATE_TOLERANCE
    }

    fun shouldIgnoreInsetsForResolution(context: Context, width: Int, height: Int): Boolean {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false
        }

        val display = ContextCompat.getDisplayOrDefault(context)
        for (candidate in display.supportedModes) {
            // Ignore insets if this is an exact match for the display resolution
            if (isModeSize(width, height, candidate)) {
                return true
            }
        }

        return false
    }

    /** Whether [width] x [height], or the same size turned the other way round, is [mode]'s. */
    private fun isModeSize(width: Int, height: Int, mode: Display.Mode): Boolean =
        (width == mode.physicalWidth && height == mode.physicalHeight) ||
            (height == mode.physicalWidth && width == mode.physicalHeight)

    fun mayReduceRefreshRate(): Boolean {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
            prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
            (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED &&
                prefConfig.reduceRefreshRate)
    }

    companion object {
        const val REFRESH_RATE_TOLERANCE = 3
        private const val MAX_SAFE_DISPLAY_WIDTH = 4096
        private const val UHD_WIDTH = 3840
        private const val HIGH_FPS = 60
    }
}
