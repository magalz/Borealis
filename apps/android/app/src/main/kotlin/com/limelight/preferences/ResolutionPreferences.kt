package com.limelight.preferences

import android.content.SharedPreferences
import androidx.core.content.edit
import com.limelight.preferences.PreferenceConfiguration.Companion.RES_1080P
import com.limelight.preferences.PreferenceConfiguration.Companion.RES_1440P
import com.limelight.preferences.PreferenceConfiguration.Companion.RES_360P
import com.limelight.preferences.PreferenceConfiguration.Companion.RES_480P
import com.limelight.preferences.PreferenceConfiguration.Companion.RES_4K
import com.limelight.preferences.PreferenceConfiguration.Companion.RES_720P
import com.limelight.preferences.PreferenceConfiguration.Companion.getDefaultBitrate
import com.limelight.preferences.SettingPreferences.getRequiredString
import java.util.regex.Pattern

internal object ResolutionPreferences {
    const val LEGACY_RES_FPS_PREF_STRING = "list_resolution_fps"
    const val RESOLUTION_PREF_STRING = "list_resolution"
    const val FPS_PREF_STRING = "list_fps"
    const val BITRATE_PREF_STRING = "seekbar_bitrate_kbps"
    const val BITRATE_PREF_OLD_STRING = "seekbar_bitrate"

    private const val DEFAULT_WIDTH = 1280
    private const val DEFAULT_HEIGHT = 720
    private const val DEFAULT_RESOLUTION = "${DEFAULT_WIDTH}x$DEFAULT_HEIGHT"
    private const val DEFAULT_FPS = "60"

    const val KBPS_PER_MBPS = 1000

    private val X_SEPARATOR = Pattern.compile("x")

    private val RESOLUTION_BY_HEIGHT =
        mapOf(
            360 to RES_360P,
            480 to RES_480P,
            1080 to RES_1080P,
            1440 to RES_1440P,
            2160 to RES_4K,
        )

    private val DEFAULT_LEGACY_MODE = Triple(1280, 720, 60)

    private val LEGACY_RESOLUTION_FPS =
        mapOf(
            "360p30" to Triple(640, 360, 30),
            "360p60" to Triple(640, 360, 60),
            "720p30" to Triple(1280, 720, 30),
            "720p60" to Triple(1280, 720, 60),
            "1080p30" to Triple(1920, 1080, 30),
            "1080p60" to Triple(1920, 1080, 60),
            "4K30" to Triple(3840, 2160, 30),
            "4K60" to Triple(3840, 2160, 60),
        )

    // Open question: collect some empirical data to see if these defaults make sense.
    // We're just using the values that the Shield used, as we have for years.
    private val PIXEL_VALS =
        intArrayOf(640 * 360, 854 * 480, 1280 * 720, 1920 * 1080, 2560 * 1440, 3840 * 2160, -1)
    private val FACTOR_VALS = intArrayOf(1, 2, 5, 10, 20, 40, -1)

    // Null for a name that is not a legacy one ("Native", "8K", an empty string).
    private fun convertFromLegacyResolutionString(resString: String): String? =
        when {
            resString.equals("360p", ignoreCase = true) -> RES_360P
            resString.equals("480p", ignoreCase = true) -> RES_480P
            resString.equals("720p", ignoreCase = true) -> RES_720P
            resString.equals("1080p", ignoreCase = true) -> RES_1080P
            resString.equals("1440p", ignoreCase = true) -> RES_1440P
            resString.equals("4K", ignoreCase = true) -> RES_4K
            else -> null
        }

    // Java's String.split drops the trailing empty strings, and Kotlin's does not.
    fun getWidthFromResolutionString(resString: String): Int =
        X_SEPARATOR.split(resString)[0].toInt()

    fun getHeightFromResolutionString(resString: String): Int =
        X_SEPARATOR.split(resString)[1].toInt()

    // The width and height of a stored resolution, or null when it is not a size. The parts
    // are those of Java's split, which drops the trailing empty strings: "1920x" has one.
    private fun sizeOrNull(resString: String): Pair<Int, Int>? {
        val parts = X_SEPARATOR.split(resString)
        val width = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val height = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return width to height
    }

    private fun getResolutionString(height: Int): String =
        // An unknown height gives 720p, like the 720p case.
        RESOLUTION_BY_HEIGHT[height] ?: RES_720P

    // Calculate the resolution factor by linear interpolation of the resolution table, whose
    // last entry (-1) only ends it.
    fun getResolutionFactor(pixels: Int): Float {
        // The first entry that is not below the chosen resolution, or the end of the table
        val i = PIXEL_VALS.indices.first { PIXEL_VALS[it] == -1 || pixels <= PIXEL_VALS[it] }
        return when {
            // We can bail immediately for exact matches
            pixels == PIXEL_VALS[i] -> FACTOR_VALS[i].toFloat()
            // Never go above the highest resolution entry
            PIXEL_VALS[i] == -1 -> FACTOR_VALS[i - 1].toFloat()
            // Never go below the lowest resolution entry
            i == 0 -> FACTOR_VALS[i].toFloat()
            // Interpolate between the entry greater than the chosen resolution (i) and the
            // entry less than the chosen resolution (i-1)
            else ->
                ((pixels - PIXEL_VALS[i - 1]).toFloat() / (PIXEL_VALS[i] - PIXEL_VALS[i - 1])) *
                    (FACTOR_VALS[i] - FACTOR_VALS[i - 1]) + FACTOR_VALS[i - 1]
        }
    }

    fun readResolutionAndFrameRate(
        prefs: SharedPreferences,
        config: PreferenceConfiguration,
    ) {
        val str = prefs.getString(LEGACY_RES_FPS_PREF_STRING, null)
        if (str != null) {
            migrateLegacyResolutionAndFrameRate(prefs, config, str)
        } else {
            readStoredResolutionAndFrameRate(prefs, config)
        }
    }

    private fun migrateLegacyResolutionAndFrameRate(
        prefs: SharedPreferences,
        config: PreferenceConfiguration,
        legacy: String,
    ) {
        // Should never get an unknown string: it means 720p at 60 FPS
        val (legacyWidth, legacyHeight, legacyFps) =
            LEGACY_RESOLUTION_FPS[legacy] ?: DEFAULT_LEGACY_MODE
        config.width = legacyWidth
        config.height = legacyHeight
        config.fps = legacyFps

        prefs.edit {
            remove(LEGACY_RES_FPS_PREF_STRING)
            putString(RESOLUTION_PREF_STRING, getResolutionString(config.height))
            putString(FPS_PREF_STRING, config.fps.toString())
        }
    }

    private fun readStoredResolutionAndFrameRate(
        prefs: SharedPreferences,
        config: PreferenceConfiguration,
    ) {
        // Use the new preference location
        var resStr: String = prefs.getRequiredString(RESOLUTION_PREF_STRING, DEFAULT_RESOLUTION)

        // Convert legacy resolution strings to the new style. Any other name without an
        // "x" is not converted or written: it counts as the default one just below.
        if (!resStr.contains("x")) {
            convertFromLegacyResolutionString(resStr)?.let { legacy ->
                resStr = legacy
                prefs.edit { putString(RESOLUTION_PREF_STRING, legacy) }
            }
        }

        // A stored value that is not a size or a number counts as the default one, as the
        // settings screen reads it. It stays in the file; the stream does not crash on it.
        val (width, height) = sizeOrNull(resStr) ?: (DEFAULT_WIDTH to DEFAULT_HEIGHT)
        config.width = width
        config.height = height
        config.fps =
            prefs.getRequiredString(FPS_PREF_STRING, DEFAULT_FPS).toIntOrNull()
                ?: DEFAULT_FPS.toInt()
    }

    fun readBitrate(prefs: SharedPreferences, config: PreferenceConfiguration) {
        config.bitrate =
            prefs.getInt(
                BITRATE_PREF_STRING,
                prefs.getInt(BITRATE_PREF_OLD_STRING, 0) * KBPS_PER_MBPS,
            )
        if (config.bitrate == 0) {
            // From the resolved size and frame rate: the stored strings are not parsed again,
            // so one that fell back to the default does not fail here.
            config.bitrate =
                getDefaultBitrate("${config.width}x${config.height}", config.fps.toString())
        }
    }
}
