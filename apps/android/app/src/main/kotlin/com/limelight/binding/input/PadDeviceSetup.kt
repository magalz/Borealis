package com.limelight.binding.input

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.input.InputManager
import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import android.view.KeyEvent
import com.limelight.LimeLog
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.binding.input.ControllerHandler.UsbDeviceContext
import com.limelight.binding.input.driver.AbstractController
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import java.util.Locale

internal class PadDeviceSetup(
    private val activityContext: Activity,
    private val prefConfig: PreferenceConfiguration,
    private val stickDeadzone: Double,
    private val deviceVibrator: Vibrator,
    private val deviceVibratorManager: VibratorManager?,
) {
    fun setUpUsb(context: UsbDeviceContext, device: AbstractController) {
        context.id = device.controllerId
        context.device = device
        context.external = true

        context.vendorId = device.vendorId
        context.productId = device.productId

        context.leftStickDeadzoneRadius = stickDeadzone.toFloat()
        context.rightStickDeadzoneRadius = stickDeadzone.toFloat()
        context.triggerDeadzone = DEFAULT_TRIGGER_DEADZONE
    }

    private fun shouldIgnoreBack(dev: InputDevice): Boolean {
        val devName = dev.name

        // The Serval has a Select button but the framework doesn't
        // know about that because it uses a non-standard scancode.
        //
        // Classify this device as a remote by name if it has no joystick axes
        if (
            devName.contains("Razer Serval") ||
                (!hasJoystickAxes(dev) && devName.lowercase(Locale.getDefault()).contains("remote"))
        ) {
            return true
        }

        // Otherwise, dynamically try to determine whether we should allow this
        // back button to function for navigation.
        //
        // First, check if this is an internal device we're being called on.
        if (!isExternal(dev)) {
            val im = activityContext.getSystemService(Context.INPUT_SERVICE) as InputManager

            var foundInternalGamepad = false
            var foundInternalSelect = false
            for (id in im.inputDeviceIds) {
                val currentDev = im.getInputDevice(id)

                // Ignore external devices
                if (currentDev == null || isExternal(currentDev)) {
                    continue
                }

                // Note that we are explicitly NOT excluding the current device we're examining
                // here, since the other gamepad buttons may be on our current device and that's
                // fine.
                if (currentDev.hasKeys(KeyEvent.KEYCODE_BUTTON_SELECT)[0]) {
                    foundInternalSelect = true
                }

                // We don't check KEYCODE_BUTTON_A here, since the Shield Android TV has a
                // virtual mouse device that claims to have KEYCODE_BUTTON_A. Instead, we rely
                // on the SOURCE_GAMEPAD flag to be set on gamepad devices.
                if (hasGamepadButtons(currentDev)) {
                    foundInternalGamepad = true
                }
            }

            // Allow the back button to function for navigation if we either:
            // a) have no internal gamepad (most phones)
            // b) have an internal gamepad but also have an internal select button (GPD XD)
            // but not:
            // c) have an internal gamepad but no internal select button (NVIDIA SHIELD Portable)
            return !foundInternalGamepad || foundInternalSelect
        } else {
            // For external devices, we want to pass through the back button if the device
            // has no gamepad axes or gamepad buttons.
            return !hasJoystickAxes(dev) && !hasGamepadButtons(dev)
        }
    }

    // The steps read the device in this order: the ones that ask for hardware are guarded by the
    // Android version, and the quirks come last because they override what the axes and the key
    // layout found.
    fun setUp(context: InputDeviceContext, dev: InputDevice) {
        val devName = dev.name

        LimeLog.info("Creating controller context for device: $devName")
        LimeLog.info("Vendor ID: ${dev.vendorId}")
        LimeLog.info("Product ID: ${dev.productId}")
        LimeLog.info(dev.toString())

        identifyDevice(context, dev)
        chooseVibrator(context, dev)
        chooseSensorManager(context, dev)
        findRgbLed(context, dev)
        readKeyLayout(context, dev)
        readTouchpadRanges(context, dev)
        chooseLeftStick(context, dev)

        // This is hack to deal with the Nvidia Shield's modifications that causes the DS4 clickpad
        // to work as a duplicate Select button instead of a unique button we can handle separately.
        context.isDualShockStandaloneTouchpad =
            context.vendorId == VENDOR_SONY && // Sony
                devName.endsWith(" Touchpad") &&
                dev.sources == (InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_MOUSE)

        chooseTriggerAxes(context, dev)
        chooseRightStick(context, dev)
        chooseHat(context, dev)
        chooseStickDeadzones(context, stickDeadzone.toFloat())
        chooseTriggerDeadzone(context, dev)

        // The ADT-1 controller needs a similar fixup to the ASUS Gamepad
        if (dev.vendorId == VENDOR_GOOGLE && dev.productId == PRODUCT_ADT1) {
            context.backIsStart = true
            context.modeIsSelect = true
            context.triggerDeadzone = MAX_TRIGGER_DEADZONE
            context.hasSelect = true
            context.hasMode = false
        }

        context.ignoreBack = shouldIgnoreBack(dev)

        applyNameQuirks(context, dev)

        // Thrustmaster Score A gamepad home button reports directly to android as
        // KEY_HOMEPAGE event on another event channel
        if (dev.vendorId == VENDOR_THRUSTMASTER && dev.productId == PRODUCT_SCORE_A) {
            context.hasMode = false
        }

        LimeLog.info(
            "Analog stick deadzone: ${context.leftStickDeadzoneRadius} ${context.rightStickDeadzoneRadius}"
        )
        LimeLog.info("Trigger deadzone: ${context.triggerDeadzone}")
    }

    private fun identifyDevice(context: InputDeviceContext, dev: InputDevice) {
        context.inputDevice = dev
        context.name = dev.name
        context.id = dev.id
        context.external = isExternal(dev)

        context.vendorId = dev.vendorId
        context.productId = dev.productId

        // These aren't always present in the Android key layout files, so they won't show up
        // in our normal InputDevice.hasKeys() probing.
        context.hasPaddles =
            MoonBridge.guessControllerHasPaddles(context.vendorId, context.productId)
        context.hasShare =
            MoonBridge.guessControllerHasShareButton(context.vendorId, context.productId)
    }

    // Kept (BORE-181): getVibrator is vibrator id -1, not shown to be the defaultVibrator motor.
    @Suppress("DEPRECATION")
    private fun chooseVibrator(context: InputDeviceContext, dev: InputDevice) {
        // Try to use the InputDevice's associated vibrators first
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasQuadAmplitudeControlledRumbleVibrators(dev.vibratorManager)
        ) {
            context.vibratorManager = dev.vibratorManager
            context.quadVibrators = true
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasDualAmplitudeControlledRumbleVibrators(dev.vibratorManager)
        ) {
            context.vibratorManager = dev.vibratorManager
            context.quadVibrators = false
        } else if (dev.vibrator.hasVibrator()) {
            context.vibrator = dev.vibrator
        } else if (!context.external) {
            // If this is an internal controller, try to use the device's vibrator
            chooseDeviceVibrator(context)
        }
    }

    private fun chooseDeviceVibrator(context: InputDeviceContext) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasQuadAmplitudeControlledRumbleVibrators(checkNotNull(deviceVibratorManager))
        ) {
            context.vibratorManager = deviceVibratorManager
            context.quadVibrators = true
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasDualAmplitudeControlledRumbleVibrators(checkNotNull(deviceVibratorManager))
        ) {
            context.vibratorManager = deviceVibratorManager
            context.quadVibrators = false
        } else if (deviceVibrator.hasVibrator()) {
            context.vibrator = deviceVibrator
        }
    }

    // On Android 12, we can try to use the InputDevice's sensors. This may not work if the
    // Linux kernel version doesn't have motion sensor support, which is common for third-party
    // gamepads.
    //
    // Android 12 has a bug that causes InputDeviceSensorManager to cause a NPE on a background
    // thread due to bad error checking in InputListener callbacks. InputDeviceSensorManager is
    // created upon the first call to InputDevice.getSensorManager(), so we avoid calling this
    // on Android 12 unless we have a gamepad that could plausibly have motion sensors.
    // https://cs.android.com/android/_/android/platform/frameworks/base/+/8970010a5e9f3dc5c069f56b4147552accfcbbeb
    private fun chooseSensorManager(context: InputDeviceContext, dev: InputDevice) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (mayHaveMotionSensors(context.vendorId) && prefConfig.gamepadMotionSensors) {
                if (
                    dev.sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null ||
                        dev.sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
                ) {
                    context.sensorManager = dev.sensorManager
                }
            }
        }
    }

    // Sony or Nintendo; on Android 13 and later, any pad
    private fun mayHaveMotionSensors(vendorId: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ||
            vendorId == VENDOR_SONY ||
            vendorId == VENDOR_NINTENDO

    // Check if this device has a usable RGB LED and cache that result
    private fun findRgbLed(context: InputDeviceContext, dev: InputDevice) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (light in dev.lightsManager.lights) {
                if (light.hasRgbControl()) {
                    context.hasRgbLed = true
                    break
                }
            }

            // Light.hasRgbControl() was totally broken prior to Android 14.
            // It always returned true because LIGHT_CAPABILITY_RGB was defined as 0,
            // so we will just guess RGB is supported if it's a PlayStation controller.
            if (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    context.vendorId != VENDOR_SONY
            ) {
                context.hasRgbLed = false
            }
        }
    }

    // Detect if the gamepad has Mode and Select buttons according to the Android key layouts.
    // We do this first because other codepaths below may override these defaults.
    private fun readKeyLayout(context: InputDeviceContext, dev: InputDevice) {
        val buttons =
            dev.hasKeys(
                KeyEvent.KEYCODE_BUTTON_MODE,
                KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BACK,
                0,
            )
        context.hasMode = buttons[0]
        context.hasSelect = buttons[1] || buttons[2]
    }
}
