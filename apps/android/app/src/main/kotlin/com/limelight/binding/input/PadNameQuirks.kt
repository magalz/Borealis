package com.limelight.binding.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.limelight.binding.input.ControllerHandler.InputDeviceContext

// The first name that matches decides
internal fun applyNameQuirks(context: InputDeviceContext, dev: InputDevice) {
    val devName = dev.name ?: return
    when {
        devName.contains("ASUS Gamepad") -> applyAsusGamepadQuirks(context, dev)
        devName.contains("SHIELD") || devName.contains("NVIDIA Controller") ->
            applyShieldQuirks(context, devName)
        devName.contains("Razer Serval") -> applyServalQuirks(context)
        devName == "Xbox Wireless Controller" -> applyXboxBluetoothQuirks(context, dev)
    }
}

// For the Nexus Player (and probably other ATV devices), we should
// use the back button as start since it doesn't have a start/menu button
// on the controller
private fun applyAsusGamepadQuirks(context: InputDeviceContext, dev: InputDevice) {
    val hasStartKey = dev.hasKeys(KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU, 0)
    if (!hasStartKey[0] && !hasStartKey[1]) {
        context.backIsStart = true
        context.modeIsSelect = true
        context.hasSelect = true
        context.hasMode = false
    }

    // The ASUS Gamepad has triggers that sit far forward and are prone to false presses
    // so we increase the deadzone on them to minimize this
    context.triggerDeadzone = MAX_TRIGGER_DEADZONE
}

// SHIELD controllers: only the Search button needs a fix-up
private fun applyShieldQuirks(context: InputDeviceContext, devName: String) {
    // The big Nvidia button on the Shield controllers acts like a Search button. It
    // summons the Google Assistant on the Shield TV. On my Pixel 4, it seems to do
    // nothing, so we can hijack it to act like a mode button.
    if (
        devName.contains("NVIDIA Controller v01.03") || devName.contains("NVIDIA Controller v01.04")
    ) {
        context.searchIsMode = true
        context.hasMode = true
    }
}

private fun applyServalQuirks(context: InputDeviceContext) {
    // The Serval has a couple of unknown buttons that are start and select. It also has
    // a back button which we want to ignore since there's already a select button.
    context.isServal = true

    // Serval has Select and Mode buttons (possibly mapped non-standard)
    context.hasMode = true
    context.hasSelect = true
}

// The Xbox One S Bluetooth controller has some mappings that need fixing up.
// However, Microsoft released a firmware update with no change to VID/PID
// or device name that fixed the mappings for Android. Since there's
// no good way to detect this, we'll use the presence of GAS/BRAKE axes
// that were added in the latest firmware. If those are present, the only
// required fixup is ignoring the select button.
private fun applyXboxBluetoothQuirks(context: InputDeviceContext, dev: InputDevice) {
    if (getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_GAS) == null) {
        context.isNonStandardXboxBtController = true

        // Xbox One S has Select and Mode buttons (possibly mapped non-standard)
        context.hasMode = true
        context.hasSelect = true
    }
}
