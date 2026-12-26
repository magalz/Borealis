package com.limelight.binding.input

import android.content.Context
import android.hardware.input.InputManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.InputDevice
import androidx.annotation.VisibleForTesting
import com.limelight.LimeLog
import com.limelight.binding.input.driver.UsbDriverService
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.designsystem.adaptive.hasControllerJoystickAxes
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.lang.reflect.InvocationTargetException

internal fun getMotionRangeForJoystickAxis(
    dev: InputDevice,
    axis: Int,
): InputDevice.MotionRange? {
    // First get the axis for SOURCE_JOYSTICK
    var range = dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK)
    if (range == null) {
        // Now try the axis for SOURCE_GAMEPAD
        range = dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD)
    }

    return range
}

internal fun hasJoystickAxes(device: InputDevice): Boolean {
    // The rule is in Kotlin: an alphabetic keyboard with joystick axes is no pad.
    return device.hasControllerJoystickAxes()
}

internal fun hasGamepadButtons(device: InputDevice): Boolean {
    return (device.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
}

internal fun getAttachedControllerMask(
    context: Context,
    prefConfig: PreferenceConfiguration,
): Short {
    var count = 0
    var mask: Short = 0

    // Count all input devices that are gamepads
    val im = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    for (id in im.inputDeviceIds) {
        val dev = im.getInputDevice(id)
        if (dev == null) {
            continue
        }

        if (hasJoystickAxes(dev)) {
            LimeLog.info("Counting InputDevice: ${dev.name}")
            mask = (mask.toInt() or (1 shl count)).toShort()
            count++
        }
    }

    // Count all USB devices that match our drivers
    if (prefConfig.usbDriver) {
        val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager?
        if (usbManager != null) {
            for (dev in usbManager.deviceList.values) {
                // We explicitly check not to claim devices that appear as InputDevices
                // otherwise we will double count them.
                if (
                    UsbDriverService.shouldClaimDevice(dev, false) &&
                        !UsbDriverService.isRecognizedInputDevice(dev)
                ) {
                    LimeLog.info("Counting UsbDevice: ${dev.deviceName}")
                    mask = (mask.toInt() or (1 shl count)).toShort()
                    count++
                }
            }
        }
    }

    if (prefConfig.onscreenController) {
        LimeLog.info("Counting OSC gamepad")
        mask = (mask.toInt() or 1).toShort()
    }

    LimeLog.info("Enumerated $count gamepads")
    return mask
}

// The names of keys that are part of the device itself, whatever the framework says
private fun isInternalKeyName(deviceName: String): Boolean =
    // This is the back button on Shield portable consoles
    deviceName.contains("gpio", true) ||
        // These are the gamepad buttons on the Archos Gamepad 2
        deviceName.contains("joy_key", true) ||
        // These are gamepad buttons on the XPERIA Play
        deviceName.contains("keypad", true)

// The names of gamepads that are part of the device itself, whatever the framework says
private fun isInternalGamepadName(deviceName: String): Boolean =
    // Gamepad on Shield Portable
    deviceName.equals("NVIDIA Corporation NVIDIA Controller v01.01", true) ||
        // Gamepad on Shield Portable (?)
        deviceName.equals("NVIDIA Corporation NVIDIA Controller v01.02", true) ||
        // Gamepad on Logitech G Cloud
        deviceName.equals("GR0006", true)

internal fun isExternal(dev: InputDevice): Boolean {
    // The ASUS Tinker Board inaccurately reports Bluetooth gamepads as internal,
    // causing shouldIgnoreBack() to believe it should pass through back as a
    // navigation event for any attached gamepads.
    if (Build.MODEL == "Tinker Board") {
        return true
    }

    val deviceName = dev.name
    if (isInternalKeyName(deviceName) || isInternalGamepadName(deviceName)) {
        LimeLog.info("${dev.name} is internal by hardcoded mapping")
        return false
    }

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        // Landroid/view/InputDevice;->isExternal()Z is officially public on Android Q
        dev.isExternal
    } else {
        externalByReflection(dev)
    }
}

// Android 9 has isExternal only as a hidden method, on the light graylist. A test hands
// this classes of its own, for the failures that InputDevice cannot be made to have.
@VisibleForTesting
internal fun externalByReflection(device: Any): Boolean {
    // Answer true if we don't know
    var external = true
    try {
        external = device.javaClass.getMethod("isExternal").invoke(device) as Boolean
    } catch (e: NoSuchMethodException) {
        warnExternalUnknown(e)
    } catch (e: IllegalAccessException) {
        warnExternalUnknown(e)
    } catch (e: InvocationTargetException) {
        warnExternalUnknown(e)
    } catch (e: ClassCastException) {
        warnExternalUnknown(e)
    }
    return external
}

private fun warnExternalUnknown(e: Exception) {
    BorealisLog.w(
        LogTag.INPUT,
        "Could not ask whether a device is external, taking it as external",
        e,
    )
}
