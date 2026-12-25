package com.limelight.preferences

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration.AnalogStickForScrolling
import com.limelight.preferences.PreferenceConfiguration.Companion.FRAME_PACING_BALANCED
import com.limelight.preferences.PreferenceConfiguration.Companion.FRAME_PACING_CAP_FPS
import com.limelight.preferences.PreferenceConfiguration.Companion.FRAME_PACING_MAX_SMOOTHNESS
import com.limelight.preferences.PreferenceConfiguration.Companion.FRAME_PACING_MIN_LATENCY
import com.limelight.preferences.PreferenceConfiguration.Companion.defaultPreferences
import com.limelight.preferences.PreferenceConfiguration.Companion.isShieldAtvFirmwareWithBrokenHdr
import com.limelight.preferences.PreferenceConfiguration.FormatOption

internal object SettingPreferences {
    private const val STRETCH_PREF_STRING = "checkbox_stretch_video"
    private const val SOPS_PREF_STRING = "checkbox_enable_sops"
    private const val DISABLE_TOASTS_PREF_STRING = "checkbox_disable_warnings"
    private const val HOST_AUDIO_PREF_STRING = "checkbox_host_audio"
    private const val DEADZONE_PREF_STRING = "seekbar_deadzone"
    private const val GAMEPAD_MOUSE_SPEED_PREF_STRING = "seekbar_gamepad_mouse_speed"
    private const val OSC_OPACITY_PREF_STRING = "seekbar_osc_opacity"
    private const val MULTI_CONTROLLER_PREF_STRING = "checkbox_multi_controller"
    private const val AUDIO_CONFIG_PREF_STRING = "list_audio_config"
    private const val USB_DRIVER_PREF_SRING = "checkbox_usb_driver"
    const val VIDEO_FORMAT_PREF_STRING = "video_format"
    private const val ONSCREEN_CONTROLLER_PREF_STRING = "checkbox_show_onscreen_controls"
    private const val ONLY_L3_R3_PREF_STRING = "checkbox_only_show_L3R3"
    private const val SHOW_GUIDE_BUTTON_PREF_STRING = "checkbox_show_guide_button"
    private const val LEGACY_DISABLE_FRAME_DROP_PREF_STRING = "checkbox_disable_frame_drop"
    const val ENABLE_HDR_PREF_STRING = "checkbox_enable_hdr"
    private const val ENABLE_PIP_PREF_STRING = "checkbox_enable_pip"
    private const val BIND_ALL_USB_STRING = "checkbox_usb_bind_all"
    private const val MOUSE_EMULATION_STRING = "checkbox_mouse_emulation"
    private const val ANALOG_SCROLLING_PREF_STRING = "analog_scrolling"
    private const val MOUSE_NAV_BUTTONS_STRING = "checkbox_mouse_nav_buttons"
    const val UNLOCK_FPS_STRING = "checkbox_unlock_fps"
    private const val VIBRATE_OSC_PREF_STRING = "checkbox_vibrate_osc"
    private const val VIBRATE_FALLBACK_PREF_STRING = "checkbox_vibrate_fallback"
    private const val VIBRATE_FALLBACK_STRENGTH_PREF_STRING = "seekbar_vibrate_fallback_strength"
    private const val FLIP_FACE_BUTTONS_PREF_STRING = "checkbox_flip_face_buttons"
    private const val TOUCHSCREEN_TRACKPAD_PREF_STRING = "checkbox_touchscreen_trackpad"
    private const val TOUCHSCREEN_NATIVE_PREF_STRING = "borealis_touchscreen_native"
    private const val LATENCY_TOAST_PREF_STRING = "checkbox_enable_post_stream_toast"
    private const val FRAME_PACING_PREF_STRING = "frame_pacing"
    private const val ABSOLUTE_MOUSE_MODE_PREF_STRING = "checkbox_absolute_mouse_mode"
    private const val ENABLE_AUDIO_FX_PREF_STRING = "checkbox_enable_audiofx"
    private const val REDUCE_REFRESH_RATE_PREF_STRING = "checkbox_reduce_refresh_rate"
    const val FULL_RANGE_PREF_STRING = "checkbox_full_range"
    private const val GAMEPAD_TOUCHPAD_AS_MOUSE_PREF_STRING = "checkbox_gamepad_touchpad_as_mouse"
    private const val GAMEPAD_MOTION_SENSORS_PREF_STRING = "checkbox_gamepad_motion_sensors"
    private const val GAMEPAD_MOTION_FALLBACK_PREF_STRING = "checkbox_gamepad_motion_fallback"

    private const val DEFAULT_STRETCH = false
    private const val DEFAULT_SOPS = true
    private const val DEFAULT_DISABLE_TOASTS = false
    private const val DEFAULT_HOST_AUDIO = false
    private const val DEFAULT_DEADZONE = 7
    private const val DEFAULT_GAMEPAD_MOUSE_SPEED = 50
    private const val DEFAULT_OPACITY = 90
    private const val DEFAULT_MULTI_CONTROLLER = true
    private const val DEFAULT_USB_DRIVER = true
    private const val DEFAULT_VIDEO_FORMAT = "auto"

    private const val ONSCREEN_CONTROLLER_DEFAULT = false
    private const val ONLY_L3_R3_DEFAULT = false
    private const val SHOW_GUIDE_BUTTON_DEFAULT = true
    private const val DEFAULT_ENABLE_HDR = false
    private const val DEFAULT_ENABLE_PIP = false
    private const val DEFAULT_BIND_ALL_USB = false
    private const val DEFAULT_MOUSE_EMULATION = true
    private const val DEFAULT_ANALOG_STICK_FOR_SCROLLING = "right"
    private const val DEFAULT_MOUSE_NAV_BUTTONS = false
    private const val DEFAULT_UNLOCK_FPS = false
    private const val DEFAULT_VIBRATE_OSC = true
    private const val DEFAULT_VIBRATE_FALLBACK = false
    private const val DEFAULT_VIBRATE_FALLBACK_STRENGTH = 100
    private const val DEFAULT_FLIP_FACE_BUTTONS = false
    private const val DEFAULT_TOUCHSCREEN_TRACKPAD = true
    private const val DEFAULT_TOUCHSCREEN_NATIVE = false
    private const val DEFAULT_AUDIO_CONFIG = "2" // Stereo
    private const val DEFAULT_LATENCY_TOAST = false
    private const val DEFAULT_FRAME_PACING = "latency"
    private const val DEFAULT_ABSOLUTE_MOUSE_MODE = false
    private const val DEFAULT_ENABLE_AUDIO_FX = false
    private const val DEFAULT_REDUCE_REFRESH_RATE = false
    private const val DEFAULT_FULL_RANGE = false
    private const val DEFAULT_GAMEPAD_TOUCHPAD_AS_MOUSE = false
    private const val DEFAULT_GAMEPAD_MOTION_SENSORS = true
    private const val DEFAULT_GAMEPAD_MOTION_FALLBACK = false

    // These strings are read with a default that is never null, so the platform never answers
    // null. Java would have failed with a null pointer exception on one that did.
    fun SharedPreferences.getRequiredString(key: String, default: String): String =
        checkNotNull(getString(key, default)) { "$key has no value and no default" }

    fun getVideoFormatValue(context: Context): FormatOption {
        val prefs = defaultPreferences(context)

        val str: String = prefs.getRequiredString(VIDEO_FORMAT_PREF_STRING, DEFAULT_VIDEO_FORMAT)
        return when (str) {
            "auto" -> FormatOption.AUTO
            "forceav1" -> FormatOption.FORCE_AV1
            "forceh265" -> FormatOption.FORCE_HEVC
            "neverh265" -> FormatOption.FORCE_H264
            // Should never get here
            else -> FormatOption.AUTO
        }
    }

    fun getFramePacingValue(context: Context): Int {
        val prefs = defaultPreferences(context)

        // Migrate legacy never drop frames option to the new location
        if (prefs.contains(LEGACY_DISABLE_FRAME_DROP_PREF_STRING)) {
            val legacyNeverDropFrames =
                prefs.getBoolean(LEGACY_DISABLE_FRAME_DROP_PREF_STRING, false)
            prefs.edit {
                remove(LEGACY_DISABLE_FRAME_DROP_PREF_STRING)
                putString(
                    FRAME_PACING_PREF_STRING,
                    if (legacyNeverDropFrames) "balanced" else "latency",
                )
            }
        }

        val str: String = prefs.getRequiredString(FRAME_PACING_PREF_STRING, DEFAULT_FRAME_PACING)
        return when (str) {
            "latency" -> FRAME_PACING_MIN_LATENCY
            "balanced" -> FRAME_PACING_BALANCED
            "cap-fps" -> FRAME_PACING_CAP_FPS
            "smoothness" -> FRAME_PACING_MAX_SMOOTHNESS
            // Should never get here
            else -> FRAME_PACING_MIN_LATENCY
        }
    }

    fun getAnalogStickForScrollingValue(context: Context): AnalogStickForScrolling {
        val prefs = defaultPreferences(context)

        val str: String =
            prefs.getRequiredString(
                ANALOG_SCROLLING_PREF_STRING,
                DEFAULT_ANALOG_STICK_FOR_SCROLLING,
            )
        return when (str) {
            "right" -> AnalogStickForScrolling.RIGHT
            "left" -> AnalogStickForScrolling.LEFT
            else -> AnalogStickForScrolling.NONE
        }
    }

    fun overrideMotionSensorsOnAndroid12(prefs: SharedPreferences) {
        if (
            !prefs.contains(GAMEPAD_MOTION_SENSORS_PREF_STRING) &&
                Build.VERSION.SDK_INT == Build.VERSION_CODES.S
        ) {
            // Android 12 has a nasty bug that causes crashes when the app touches the
            // InputDevice's associated InputDeviceSensorManager (just calling
            // getSensorManager() is enough). As a workaround, we will override the default
            // value for the gamepad motion sensor option to disabled on Android 12 to reduce
            // the impact of this bug.
            // https://cs.android.com/android/_/android/platform/frameworks/base/+/8970010a5e9f3dc5c069f56b4147552accfcbbeb
            prefs.edit { putBoolean(GAMEPAD_MOTION_SENSORS_PREF_STRING, false) }
        }
    }

    fun readAudioConfiguration(
        prefs: SharedPreferences,
        config: PreferenceConfiguration,
    ) {
        val audioConfig: String =
            prefs.getRequiredString(AUDIO_CONFIG_PREF_STRING, DEFAULT_AUDIO_CONFIG)
        config.audioConfiguration =
            when (audioConfig) {
                "71" -> MoonBridge.AUDIO_CONFIGURATION_71_SURROUND
                "51" -> MoonBridge.AUDIO_CONFIGURATION_51_SURROUND
                else /* "2" */ -> MoonBridge.AUDIO_CONFIGURATION_STEREO
            }
    }

    fun readSeekbars(prefs: SharedPreferences, config: PreferenceConfiguration) {
        config.deadzonePercentage = prefs.getInt(DEADZONE_PREF_STRING, DEFAULT_DEADZONE)

        config.gamepadMouseSpeed =
            prefs.getInt(GAMEPAD_MOUSE_SPEED_PREF_STRING, DEFAULT_GAMEPAD_MOUSE_SPEED)

        config.oscOpacity = prefs.getInt(OSC_OPACITY_PREF_STRING, DEFAULT_OPACITY)
    }

    fun readStreamSwitches(prefs: SharedPreferences, config: PreferenceConfiguration) {
        config.disableWarnings =
            prefs.getBoolean(DISABLE_TOASTS_PREF_STRING, DEFAULT_DISABLE_TOASTS)
        config.enableSops = prefs.getBoolean(SOPS_PREF_STRING, DEFAULT_SOPS)
        config.stretchVideo = prefs.getBoolean(STRETCH_PREF_STRING, DEFAULT_STRETCH)
        config.playHostAudio = prefs.getBoolean(HOST_AUDIO_PREF_STRING, DEFAULT_HOST_AUDIO)
        config.multiController =
            prefs.getBoolean(MULTI_CONTROLLER_PREF_STRING, DEFAULT_MULTI_CONTROLLER)
        config.usbDriver = prefs.getBoolean(USB_DRIVER_PREF_SRING, DEFAULT_USB_DRIVER)
        config.onscreenController =
            prefs.getBoolean(ONSCREEN_CONTROLLER_PREF_STRING, ONSCREEN_CONTROLLER_DEFAULT)
        config.onlyL3R3 = prefs.getBoolean(ONLY_L3_R3_PREF_STRING, ONLY_L3_R3_DEFAULT)
        config.showGuideButton =
            prefs.getBoolean(SHOW_GUIDE_BUTTON_PREF_STRING, SHOW_GUIDE_BUTTON_DEFAULT)
        config.enableHdr =
            prefs.getBoolean(ENABLE_HDR_PREF_STRING, DEFAULT_ENABLE_HDR) &&
                !isShieldAtvFirmwareWithBrokenHdr()
        config.enablePip = prefs.getBoolean(ENABLE_PIP_PREF_STRING, DEFAULT_ENABLE_PIP)
    }

    fun readInputSwitches(prefs: SharedPreferences, config: PreferenceConfiguration) {
        config.bindAllUsb = prefs.getBoolean(BIND_ALL_USB_STRING, DEFAULT_BIND_ALL_USB)
        config.mouseEmulation = prefs.getBoolean(MOUSE_EMULATION_STRING, DEFAULT_MOUSE_EMULATION)
        config.mouseNavButtons =
            prefs.getBoolean(MOUSE_NAV_BUTTONS_STRING, DEFAULT_MOUSE_NAV_BUTTONS)
        config.unlockFps = prefs.getBoolean(UNLOCK_FPS_STRING, DEFAULT_UNLOCK_FPS)
        config.vibrateOsc = prefs.getBoolean(VIBRATE_OSC_PREF_STRING, DEFAULT_VIBRATE_OSC)
        config.vibrateFallbackToDevice =
            prefs.getBoolean(VIBRATE_FALLBACK_PREF_STRING, DEFAULT_VIBRATE_FALLBACK)
        config.vibrateFallbackToDeviceStrength =
            prefs.getInt(
                VIBRATE_FALLBACK_STRENGTH_PREF_STRING,
                DEFAULT_VIBRATE_FALLBACK_STRENGTH,
            )
        config.flipFaceButtons =
            prefs.getBoolean(FLIP_FACE_BUTTONS_PREF_STRING, DEFAULT_FLIP_FACE_BUTTONS)
        config.touchscreenTrackpad =
            prefs.getBoolean(TOUCHSCREEN_TRACKPAD_PREF_STRING, DEFAULT_TOUCHSCREEN_TRACKPAD)
        config.touchscreenNative =
            prefs.getBoolean(TOUCHSCREEN_NATIVE_PREF_STRING, DEFAULT_TOUCHSCREEN_NATIVE)
    }

    fun readExtraSwitches(prefs: SharedPreferences, config: PreferenceConfiguration) {
        config.enableLatencyToast =
            prefs.getBoolean(LATENCY_TOAST_PREF_STRING, DEFAULT_LATENCY_TOAST)
        config.absoluteMouseMode =
            prefs.getBoolean(ABSOLUTE_MOUSE_MODE_PREF_STRING, DEFAULT_ABSOLUTE_MOUSE_MODE)
        config.enableAudioFx =
            prefs.getBoolean(ENABLE_AUDIO_FX_PREF_STRING, DEFAULT_ENABLE_AUDIO_FX)
        config.reduceRefreshRate =
            prefs.getBoolean(REDUCE_REFRESH_RATE_PREF_STRING, DEFAULT_REDUCE_REFRESH_RATE)
        config.fullRange = prefs.getBoolean(FULL_RANGE_PREF_STRING, DEFAULT_FULL_RANGE)
        config.gamepadTouchpadAsMouse =
            prefs.getBoolean(
                GAMEPAD_TOUCHPAD_AS_MOUSE_PREF_STRING,
                DEFAULT_GAMEPAD_TOUCHPAD_AS_MOUSE,
            )
        config.gamepadMotionSensors =
            prefs.getBoolean(GAMEPAD_MOTION_SENSORS_PREF_STRING, DEFAULT_GAMEPAD_MOTION_SENSORS)
        config.gamepadMotionSensorsFallbackToDevice =
            prefs.getBoolean(
                GAMEPAD_MOTION_FALLBACK_PREF_STRING,
                DEFAULT_GAMEPAD_MOTION_FALLBACK,
            )
    }
}
