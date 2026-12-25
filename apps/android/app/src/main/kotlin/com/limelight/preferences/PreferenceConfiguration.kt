package com.limelight.preferences

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.preference.PreferenceManager
import android.view.Display
import androidx.core.content.edit
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.ResolutionPreferences.BITRATE_PREF_OLD_STRING
import com.limelight.preferences.ResolutionPreferences.BITRATE_PREF_STRING
import com.limelight.preferences.ResolutionPreferences.FPS_PREF_STRING
import com.limelight.preferences.ResolutionPreferences.KBPS_PER_MBPS
import com.limelight.preferences.ResolutionPreferences.LEGACY_RES_FPS_PREF_STRING
import com.limelight.preferences.ResolutionPreferences.RESOLUTION_PREF_STRING
import com.limelight.preferences.ResolutionPreferences.getHeightFromResolutionString
import com.limelight.preferences.ResolutionPreferences.getResolutionFactor
import com.limelight.preferences.ResolutionPreferences.getWidthFromResolutionString
import com.limelight.preferences.ResolutionPreferences.readBitrate
import com.limelight.preferences.ResolutionPreferences.readResolutionAndFrameRate
import com.limelight.preferences.SettingPreferences.ENABLE_HDR_PREF_STRING
import com.limelight.preferences.SettingPreferences.FULL_RANGE_PREF_STRING
import com.limelight.preferences.SettingPreferences.UNLOCK_FPS_STRING
import com.limelight.preferences.SettingPreferences.VIDEO_FORMAT_PREF_STRING
import com.limelight.preferences.SettingPreferences.getAnalogStickForScrollingValue
import com.limelight.preferences.SettingPreferences.getFramePacingValue
import com.limelight.preferences.SettingPreferences.getVideoFormatValue
import com.limelight.preferences.SettingPreferences.overrideMotionSensorsOnAndroid12
import com.limelight.preferences.SettingPreferences.readAudioConfiguration
import com.limelight.preferences.SettingPreferences.readExtraSwitches
import com.limelight.preferences.SettingPreferences.readInputSwitches
import com.limelight.preferences.SettingPreferences.readSeekbars
import com.limelight.preferences.SettingPreferences.readStreamSwitches
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class PreferenceConfiguration {
    enum class FormatOption {
        AUTO,
        FORCE_AV1,
        FORCE_HEVC,
        FORCE_H264,
    }

    enum class AnalogStickForScrolling {
        NONE,
        RIGHT,
        LEFT,
    }

    @JvmField var width = 0
    @JvmField var height = 0
    @JvmField var fps = 0
    @JvmField var bitrate = 0
    @JvmField var videoFormat: FormatOption? = null
    @JvmField var deadzonePercentage = 0
    @JvmField var gamepadMouseSpeed = 0
    @JvmField var oscOpacity = 0
    @JvmField var stretchVideo = false
    @JvmField var enableSops = false
    @JvmField var playHostAudio = false
    @JvmField var disableWarnings = false
    @JvmField var multiController = false
    @JvmField var usbDriver = false
    @JvmField var flipFaceButtons = false
    @JvmField var onscreenController = false
    @JvmField var onlyL3R3 = false
    @JvmField var showGuideButton = false
    @JvmField var enableHdr = false
    @JvmField var enablePip = false
    @JvmField var enableLatencyToast = false
    @JvmField var bindAllUsb = false
    @JvmField var mouseEmulation = false
    @JvmField var analogStickForScrolling: AnalogStickForScrolling? = null
    @JvmField var mouseNavButtons = false
    @JvmField var unlockFps = false
    @JvmField var vibrateOsc = false
    @JvmField var vibrateFallbackToDevice = false
    @JvmField var vibrateFallbackToDeviceStrength = 0
    @JvmField var touchscreenTrackpad = false
    @JvmField var touchscreenNative = false
    @JvmField var audioConfiguration: MoonBridge.AudioConfiguration? = null
    @JvmField var framePacing = 0
    @JvmField var absoluteMouseMode = false
    @JvmField var enableAudioFx = false
    @JvmField var reduceRefreshRate = false
    @JvmField var fullRange = false
    @JvmField var gamepadMotionSensors = false
    @JvmField var gamepadTouchpadAsMouse = false
    @JvmField var gamepadMotionSensorsFallbackToDevice = false

    companion object {
        const val FRAME_PACING_MIN_LATENCY = 0
        const val FRAME_PACING_BALANCED = 1
        const val FRAME_PACING_CAP_FPS = 2
        const val FRAME_PACING_MAX_SMOOTHNESS = 3

        const val RES_360P = "640x360"
        const val RES_480P = "854x480"
        const val RES_720P = "1280x720"
        const val RES_1080P = "1920x1080"
        const val RES_1440P = "2560x1440"
        const val RES_4K = "3840x2160"
        const val RES_NATIVE = "Native"

        // The numbers of getDefaultBitrate and isSquarishScreen, as in the Moonlight Qt code.
        private const val SQUARISH_RATIO = 1.3f
        private const val MAX_LINEAR_FPS = 60
        private const val REFERENCE_FPS = 60f
        private const val BITRATE_FPS_UNIT = 30f

        private val STANDARD_SIZES =
            listOf(
                640 to 360,
                854 to 480,
                1280 to 720,
                1920 to 1080,
                2560 to 1440,
                3840 to 2160,
            )

        @Suppress("DEPRECATION") // Inherited setting, via the deprecated android.preference API.
        internal fun defaultPreferences(context: Context): SharedPreferences =
            PreferenceManager.getDefaultSharedPreferences(context)

        @JvmStatic
        fun isNativeResolution(width: Int, height: Int): Boolean =
            // It's not a native resolution if it matches an existing resolution option
            (width to height) !in STANDARD_SIZES

        // If we have a screen that has semi-square dimensions, we may want to change our behavior
        // to allow any orientation and vertical+horizontal resolutions.
        @JvmStatic
        fun isSquarishScreen(width: Int, height: Int): Boolean {
            // A side of 0 or less is not a screen shape: the ratio below would be NaN, infinite or
            // negative, or at most one for two negative sides, and the answer would depend on how
            // those compare.
            if (width <= 0 || height <= 0) return false

            val longDim = max(width, height).toFloat()
            val shortDim = min(width, height).toFloat()

            // We just put the arbitrary cutoff for a square-ish screen at 1.3
            return longDim / shortDim < SQUARISH_RATIO
        }

        @JvmStatic
        fun isSquarishScreen(display: Display): Boolean {
            val width = display.mode.physicalWidth
            val height = display.mode.physicalHeight

            return isSquarishScreen(width, height)
        }

        @JvmStatic
        fun getDefaultBitrate(resString: String, fpsString: String): Int {
            val width = getWidthFromResolutionString(resString)
            val height = getHeightFromResolutionString(resString)
            val fps = fpsString.toInt()

            // This logic is shamelessly stolen from Moonlight Qt:
            // https://github.com/moonlight-stream/moonlight-qt/blob/master/app/settings/streamingpreferences.cpp

            // Don't scale bitrate linearly beyond 60 FPS. It's definitely not a linear
            // bitrate increase for frame rate once we get to values that high.
            val frameRateFactor: Double =
                (if (fps <= MAX_LINEAR_FPS) fps.toDouble()
                else sqrt((fps / REFERENCE_FPS).toDouble()) * REFERENCE_FPS) / BITRATE_FPS_UNIT

            return Math.round(getResolutionFactor(width * height) * frameRateFactor).toInt() *
                KBPS_PER_MBPS
        }

        @JvmStatic
        fun resetStreamingSettings(context: Context) {
            // We consider resolution, FPS, bitrate, HDR, and video format as "streaming
            // settings" here
            val prefs = defaultPreferences(context)
            prefs.edit {
                remove(BITRATE_PREF_STRING)
                remove(BITRATE_PREF_OLD_STRING)
                remove(LEGACY_RES_FPS_PREF_STRING)
                remove(RESOLUTION_PREF_STRING)
                remove(FPS_PREF_STRING)
                remove(VIDEO_FORMAT_PREF_STRING)
                remove(ENABLE_HDR_PREF_STRING)
                remove(UNLOCK_FPS_STRING)
                remove(FULL_RANGE_PREF_STRING)
            }
        }

        @JvmStatic
        fun isShieldAtvFirmwareWithBrokenHdr(): Boolean =
            // This particular Shield TV firmware crashes when using HDR
            // https://www.nvidia.com/en-us/geforce/forums/notifications/comment/155192/
            Build.MANUFACTURER.equals("NVIDIA", ignoreCase = true) &&
                Build.FINGERPRINT.contains("PPR1.180610.011/4079208_2235.1395")

        @JvmStatic
        fun readPreferences(context: Context): PreferenceConfiguration {
            val prefs = defaultPreferences(context)
            val config = PreferenceConfiguration()

            // Migrate legacy preferences to the new locations. The 5.1 surround switch is not one
            // of them: LegacyMigrations moves it when the app starts.
            readResolutionAndFrameRate(prefs, config)
            overrideMotionSensorsOnAndroid12(prefs)

            // This must happen after the preferences migration to ensure the preferences are
            // populated
            readBitrate(prefs, config)
            readAudioConfiguration(prefs, config)

            config.videoFormat = getVideoFormatValue(context)
            config.framePacing = getFramePacingValue(context)

            config.analogStickForScrolling = getAnalogStickForScrollingValue(context)

            readSeekbars(prefs, config)

            // Checkbox preferences, in three runs that keep the order of the original method
            readStreamSwitches(prefs, config)
            readInputSwitches(prefs, config)
            readExtraSwitches(prefs, config)

            return config
        }
    }
}
