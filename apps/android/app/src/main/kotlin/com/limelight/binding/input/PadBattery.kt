package com.limelight.binding.input

import android.annotation.SuppressLint
import android.hardware.BatteryState
import android.os.Build
import android.view.InputDevice
import com.limelight.binding.input.ControllerHandler.Companion.MAX_GAMEPADS
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge
import kotlin.math.roundToInt
import org.cgutman.shieldcontrollerextensions.SceChargingState
import org.cgutman.shieldcontrollerextensions.SceConnectionType
import org.cgutman.shieldcontrollerextensions.SceManager

private const val PERCENT = 100

// Not a BatteryState status: marks a pad that reported that it has no battery
private const val BATTERY_STATUS_NOT_PRESENT = -1

internal class PadBattery(
    private val conn: NvConnection,
    private val sceManager: SceManager,
    private val inputDeviceContexts: ContextList<InputDeviceContext>,
) {
    // Whether the last battery report that went to the host for each controller number said that
    // no battery is present: the host keeps one battery per number, whichever pad it came from, and
    // the pads on the number come and go. Only the background thread reads and writes it.
    private val numberHasNoBattery = BooleanArray(MAX_GAMEPADS.toInt())

    // This must not be called on the main thread due to risk of ANRs!
    fun report(context: InputDeviceContext) {
        val reading = readBattery(context)
        if (reading == null) {
            reportNoBattery(context)
            return
        }
        reportBatteryChange(context, reading)
    }

    fun numberFreed(number: Int) {
        numberHasNoBattery[number] = false
    }

    // What a battery says: a BatteryState status and a capacity from 0 to 1, NaN when unknown
    private class BatteryReading(val status: Int, val capacity: Float)

    // The battery of the pad, or null when it has none to read
    private fun readBattery(context: InputDeviceContext): BatteryReading? {
        val device = context.inputDevice

        // Use the BatteryState object introduced in Android S, if it's available and present.
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                checkNotNull(device).batteryState.isPresent
        ) {
            return BatteryReading(device.batteryState.status, device.batteryState.capacity)
        }
        return if (sceManager.isRecognizedDevice(device)) readSceBattery(device) else null
    }

    // On the SHIELD Android TV, we can use a proprietary API to access battery/charge state. We
    // convert it to the same form used by BatteryState to share code.
    private fun readSceBattery(device: InputDevice?): BatteryReading {
        val batteryPercentage = sceManager.getBatteryPercentage(device)
        val capacity =
            if (batteryPercentage < 0) {
                Float.NaN
            } else {
                batteryPercentage / PERCENT.toFloat()
            }

        val connectionType = sceManager.getConnectionType(device)
        val chargingState = sceManager.getChargingState(device)
        return BatteryReading(
            sceBatteryStatus(batteryPercentage, connectionType, chargingState),
            capacity,
        )
    }

    // We can make some assumptions about charge state based on the connection type. The arguments
    // are nullable because the service is Java: a null is compared like any other answer.
    //
    // Kept (BORE-181): below Android 12 the BatteryState statuses are constants inlined at build.
    @SuppressLint("InlinedApi")
    private fun sceBatteryStatus(
        batteryPercentage: Int,
        connectionType: SceConnectionType?,
        chargingState: SceChargingState?,
    ): Int {
        val wired =
            connectionType == SceConnectionType.WIRED || connectionType == SceConnectionType.BOTH
        return when {
            wired && batteryPercentage == PERCENT -> BatteryState.STATUS_FULL
            wired && chargingState == SceChargingState.NOT_CHARGING ->
                BatteryState.STATUS_NOT_CHARGING
            wired -> BatteryState.STATUS_CHARGING
            connectionType == SceConnectionType.WIRELESS ->
                if (chargingState == SceChargingState.CHARGING) {
                    BatteryState.STATUS_CHARGING
                } else {
                    BatteryState.STATUS_DISCHARGING
                }
            // If connection type is unknown, just use the charge state
            batteryPercentage == PERCENT -> BatteryState.STATUS_FULL
            chargingState == SceChargingState.NOT_CHARGING -> BatteryState.STATUS_DISCHARGING
            chargingState == SceChargingState.CHARGING -> BatteryState.STATUS_CHARGING
            else -> BatteryState.STATUS_UNKNOWN
        }
    }

    // The pad has no battery to read. From Android S the system says whether the pad has a
    // battery: tell the host that its number has none, once, if the pad claimed a battery in its
    // arrival (an external pad, see PadArrival.feedbackCapabilitiesOf): the host has nothing to
    // correct for a pad that did not. The same goes for a device without joystick axes, the
    // touchpad of a pad: it takes the number of its joystick, which owns the battery. With a single
    // controller pads that claimed one share the number, and the host keeps one battery for it: the
    // pad that has none stays silent while another one on the number has reported a battery, or it
    // would wipe it and the poll sends only a change. What the host holds is the number's state,
    // not the pad's: the first pad polled speaks for the number, a pad without a battery speaks
    // again when the pad that had one leaves, and not when it takes the number of a pad that said
    // none. Before S we cannot know, and the pad claims no battery.
    private fun reportNoBattery(context: InputDeviceContext) {
        val speaksForNumber = claimsBattery(context) && !sharesNumberWithBattery(context)
        val number = context.controllerNumber.toInt()
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                speaksForNumber &&
                !numberHasNoBattery[number]
        ) {
            conn.sendControllerBatteryEvent(
                number.toByte(),
                MoonBridge.LI_BATTERY_STATE_NOT_PRESENT,
                MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN,
            )
            numberHasNoBattery[number] = true

            // A battery that comes back with the status it had is a change to the host
            context.lastReportedBatteryStatus = BATTERY_STATUS_NOT_PRESENT
        }
    }

    // The host hears of a battery only when its status or its capacity changed since the last
    // report, and only of a status it has a state for
    private fun reportBatteryChange(context: InputDeviceContext, reading: BatteryReading) {
        if (
            reading.status == context.lastReportedBatteryStatus &&
                areBatteryCapacitiesEqual(reading.capacity, context.lastReportedBatteryCapacity)
        ) {
            return
        }

        val state = batteryStateOf(reading.status) ?: return
        val percentage =
            if (reading.capacity.isNaN()) {
                MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN
            } else {
                (reading.capacity * PERCENT).roundToInt().coerceIn(0, PERCENT).toByte()
            }

        conn.sendControllerBatteryEvent(context.controllerNumber.toByte(), state, percentage)

        numberHasNoBattery[context.controllerNumber.toInt()] = false
        context.lastReportedBatteryStatus = reading.status
        context.lastReportedBatteryCapacity = reading.capacity
    }

    // The state of the host for a BatteryState status, or null for a status it has none for.
    //
    // Kept (BORE-181): the BatteryState statuses are inlined constants, as in sceBatteryStatus.
    @SuppressLint("InlinedApi")
    private fun batteryStateOf(status: Int): Byte? =
        when (status) {
            BatteryState.STATUS_UNKNOWN -> MoonBridge.LI_BATTERY_STATE_UNKNOWN
            BatteryState.STATUS_CHARGING -> MoonBridge.LI_BATTERY_STATE_CHARGING
            BatteryState.STATUS_DISCHARGING -> MoonBridge.LI_BATTERY_STATE_DISCHARGING
            BatteryState.STATUS_NOT_CHARGING -> MoonBridge.LI_BATTERY_STATE_NOT_CHARGING
            BatteryState.STATUS_FULL -> MoonBridge.LI_BATTERY_STATE_FULL
            else -> null
        }

    // The pad claimed a battery in its arrival: an external one, not the touchpad of a pad
    private fun claimsBattery(context: InputDeviceContext) =
        context.external && context.hasJoystickAxes

    // Another pad on the controller number of the context that claimed a battery and reported one:
    // its status is a BatteryState value, from 1; 0 is no report yet, and
    // BATTERY_STATUS_NOT_PRESENT is the report that none is present
    private fun sharesNumberWithBattery(context: InputDeviceContext): Boolean {
        fun isOtherOnItsNumber(other: InputDeviceContext) =
            other !== context &&
                other.assignedControllerNumber &&
                other.controllerNumber == context.controllerNumber

        var shared = false
        inputDeviceContexts.forEachValue {
            if (isOtherOnItsNumber(it) && claimsBattery(it) && it.lastReportedBatteryStatus > 0) {
                shared = true
            }
        }
        return shared
    }
}

private fun areBatteryCapacitiesEqual(first: Float, second: Float): Boolean {
    // With no NaNs involved, it is a simple equality comparison.
    if (!first.isNaN() && !second.isNaN()) {
        return first == second
    } else {
        // If we have a NaN in one or both positions, compare NaN-ness instead.
        // Equality comparisons will always return false for NaN.
        return first.isNaN() == second.isNaN()
    }
}
