package com.limelight.binding.input

import android.app.Activity
import android.hardware.Sensor
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.Toast
import com.limelight.R
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import org.cgutman.shieldcontrollerextensions.SceManager

internal class PadArrival(
    private val activityContext: Activity,
    private val conn: NvConnection,
    private val sceManager: SceManager,
    private val activeMask: () -> Short,
) {
    fun report(context: InputDeviceContext) {
        val device = checkNotNull(context.inputDevice)
        val type = controllerTypeOf(device)
        val supportedButtonFlags = supportedButtonsOf(context, device, type)
        val capabilities = capabilitiesOf(context, device)
        val reportedType = reportedTypeOf(context, type)

        conn.sendControllerArrivalEvent(
            context.controllerNumber.toByte(),
            activeMask(),
            reportedType,
            supportedButtonFlags,
            capabilities.toShort(),
        )
    }

    private fun controllerTypeOf(device: InputDevice): Byte =
        when (device.vendorId) {
            VENDOR_MICROSOFT -> MoonBridge.LI_CTYPE_XBOX // Microsoft
            VENDOR_SONY -> MoonBridge.LI_CTYPE_PS // Sony
            VENDOR_NINTENDO -> MoonBridge.LI_CTYPE_NINTENDO // Nintendo
            // Consult SDL's controller type list to see if it knows
            else -> MoonBridge.guessControllerType(device.vendorId, device.productId)
        }

    private fun supportedButtonsOf(
        context: InputDeviceContext,
        device: InputDevice,
        type: Byte,
    ): Int {
        var supportedButtonFlags = 0
        for (entry in ANDROID_TO_LI_BUTTON_MAP.entries) {
            if (device.hasKeys(entry.key)[0]) {
                supportedButtonFlags = supportedButtonFlags or entry.value
            }
        }

        // Add non-standard button flags that may not be mapped in the Android kl file
        if (context.hasPaddles) {
            supportedButtonFlags =
                supportedButtonFlags or
                    ControllerPacket.PADDLE1_FLAG or
                    ControllerPacket.PADDLE2_FLAG or
                    ControllerPacket.PADDLE3_FLAG or
                    ControllerPacket.PADDLE4_FLAG
        }
        if (context.hasShare) {
            supportedButtonFlags = supportedButtonFlags or ControllerPacket.MISC_FLAG
        }

        if (getMotionRangeForJoystickAxis(device, MotionEvent.AXIS_HAT_X) != null) {
            supportedButtonFlags =
                supportedButtonFlags or ControllerPacket.LEFT_FLAG or ControllerPacket.RIGHT_FLAG
        }
        if (getMotionRangeForJoystickAxis(device, MotionEvent.AXIS_HAT_Y) != null) {
            supportedButtonFlags =
                supportedButtonFlags or ControllerPacket.UP_FLAG or ControllerPacket.DOWN_FLAG
        }

        // Use the platform API or internal heuristics to determine if this has a clickpad: a
        // device without a touchpad has none
        if (hasButtonUnderTouchpad(device, type)) {
            supportedButtonFlags = supportedButtonFlags or ControllerPacket.TOUCHPAD_FLAG
        }

        return supportedButtonFlags
    }

    // The LI_CCAP_ bits as an Int: the host takes them as a Short
    private fun capabilitiesOf(context: InputDeviceContext, device: InputDevice): Int {
        var capabilities = feedbackCapabilitiesOf(context, device)

        // Report analog triggers if we have at least one trigger axis
        if (context.leftTriggerAxis != -1 || context.rightTriggerAxis != -1) {
            capabilities = capabilities or MoonBridge.LI_CCAP_ANALOG_TRIGGERS.toInt()
        }

        // Report sensors if the input device has them or we're using built-in sensors for a
        // built-in controller
        if (context.sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
            capabilities = capabilities or MoonBridge.LI_CCAP_ACCEL.toInt()
        }
        if (context.sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) {
            capabilities = capabilities or MoonBridge.LI_CCAP_GYRO.toInt()
        }

        if ((device.sources and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD) {
            capabilities = capabilities or MoonBridge.LI_CCAP_TOUCHPAD.toInt()
        }

        return capabilities
    }

    // What the host can send to the pad: rumble, and the battery and LED it can report on
    private fun feedbackCapabilitiesOf(context: InputDeviceContext, device: InputDevice): Int {
        var capabilities = 0

        // Most of the advanced InputDevice capabilities came in Android S
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (context.quadVibrators) {
                capabilities =
                    capabilities or
                        MoonBridge.LI_CCAP_RUMBLE.toInt() or
                        MoonBridge.LI_CCAP_TRIGGER_RUMBLE.toInt()
            } else if (context.vibratorManager != null || context.vibrator != null) {
                capabilities = capabilities or MoonBridge.LI_CCAP_RUMBLE.toInt()
            }

            // Calling InputDevice.getBatteryState() to see if a battery is present
            // performs a Binder transaction that can cause ANRs on some devices.
            // To avoid this, we will just claim we can report battery state for all
            // external gamepad devices on Android S. If it turns out that no battery
            // is actually present, we'll just report that no battery is present.
            if (context.external) {
                capabilities = capabilities or MoonBridge.LI_CCAP_BATTERY_STATE.toInt()
            }

            if (context.hasRgbLed) {
                capabilities = capabilities or MoonBridge.LI_CCAP_RGB_LED.toInt()
            }
        }

        // We can perform basic rumble with any vibrator
        if (context.vibrator != null) {
            capabilities = capabilities or MoonBridge.LI_CCAP_RUMBLE.toInt()
        }

        // Shield controllers use special APIs for rumble and battery state
        if (sceManager.isRecognizedDevice(device)) {
            capabilities =
                capabilities or
                    MoonBridge.LI_CCAP_RUMBLE.toInt() or
                    MoonBridge.LI_CCAP_BATTERY_STATE.toInt()
        }

        return capabilities
    }

    // What the host is told the type is: an Xbox pad whose motion sensors are emulated is not
    // one
    private fun reportedTypeOf(context: InputDeviceContext, type: Byte): Byte {
        if (type != MoonBridge.LI_CTYPE_PS && context.sensorManager != null) {
            // Override the detected controller type if we're emulating motion sensors on an
            // Xbox controller
            Toast.makeText(
                    activityContext,
                    activityContext.resources.getText(R.string.toast_controller_type_changed),
                    Toast.LENGTH_LONG,
                )
                .show()

            // Remember that we should enable the clickpad emulation combo (Select+LB) for this
            // device
            context.needsClickpadEmulation = true
            return MoonBridge.LI_CTYPE_UNKNOWN
        }

        // Report the true type to the host PC if we're not emulating motion sensors
        return type
    }

    private fun hasButtonUnderTouchpad(dev: InputDevice, type: Byte): Boolean {
        // It has to have a touchpad to have a button under it
        if ((dev.sources and InputDevice.SOURCE_TOUCHPAD) != InputDevice.SOURCE_TOUCHPAD) {
            return false
        }

        // Landroid/view/InputDevice;->hasButtonUnderPad()Z is blocked after O
        // We can't use the platform API, so we'll have to just guess based on the gamepad type.
        // If this is a PlayStation controller with a touchpad, we know it has a clickpad.
        return type == MoonBridge.LI_CTYPE_PS
    }

    private companion object {
        private val ANDROID_TO_LI_BUTTON_MAP =
            mapOf(
                KeyEvent.KEYCODE_BUTTON_A to ControllerPacket.A_FLAG,
                KeyEvent.KEYCODE_BUTTON_B to ControllerPacket.B_FLAG,
                KeyEvent.KEYCODE_BUTTON_X to ControllerPacket.X_FLAG,
                KeyEvent.KEYCODE_BUTTON_Y to ControllerPacket.Y_FLAG,
                KeyEvent.KEYCODE_DPAD_UP to ControllerPacket.UP_FLAG,
                KeyEvent.KEYCODE_DPAD_DOWN to ControllerPacket.DOWN_FLAG,
                KeyEvent.KEYCODE_DPAD_LEFT to ControllerPacket.LEFT_FLAG,
                KeyEvent.KEYCODE_DPAD_RIGHT to ControllerPacket.RIGHT_FLAG,
                KeyEvent.KEYCODE_DPAD_UP_LEFT to
                    (ControllerPacket.UP_FLAG or ControllerPacket.LEFT_FLAG),
                KeyEvent.KEYCODE_DPAD_UP_RIGHT to
                    (ControllerPacket.UP_FLAG or ControllerPacket.RIGHT_FLAG),
                KeyEvent.KEYCODE_DPAD_DOWN_LEFT to
                    (ControllerPacket.DOWN_FLAG or ControllerPacket.LEFT_FLAG),
                KeyEvent.KEYCODE_DPAD_DOWN_RIGHT to
                    (ControllerPacket.DOWN_FLAG or ControllerPacket.RIGHT_FLAG),
                KeyEvent.KEYCODE_BUTTON_L1 to ControllerPacket.LB_FLAG,
                KeyEvent.KEYCODE_BUTTON_R1 to ControllerPacket.RB_FLAG,
                KeyEvent.KEYCODE_BUTTON_THUMBL to ControllerPacket.LS_CLK_FLAG,
                KeyEvent.KEYCODE_BUTTON_THUMBR to ControllerPacket.RS_CLK_FLAG,
                KeyEvent.KEYCODE_BUTTON_START to ControllerPacket.PLAY_FLAG,
                KeyEvent.KEYCODE_MENU to ControllerPacket.PLAY_FLAG,
                KeyEvent.KEYCODE_BUTTON_SELECT to ControllerPacket.BACK_FLAG,
                KeyEvent.KEYCODE_BACK to ControllerPacket.BACK_FLAG,
                KeyEvent.KEYCODE_BUTTON_MODE to ControllerPacket.SPECIAL_BUTTON_FLAG,

                // This is the Xbox Series X Share button
                KeyEvent.KEYCODE_MEDIA_RECORD to ControllerPacket.MISC_FLAG,

                // This is a weird one, but it's what Android does prior to 4.10 kernels
                // where DualShock/DualSense touchpads weren't mapped as separate devices.
                // https://android.googlesource.com/platform/frameworks/base/+/master/data/keyboards/Vendor_054c_Product_0ce6_fallback.kl
                // https://android.googlesource.com/platform/frameworks/base/+/master/data/keyboards/Vendor_054c_Product_09cc.kl
                KeyEvent.KEYCODE_BUTTON_1 to ControllerPacket.TOUCHPAD_FLAG,

                // FIXME Paddles?
            )
    }
}
