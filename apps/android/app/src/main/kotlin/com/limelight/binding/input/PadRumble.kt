package com.limelight.binding.input

import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import com.limelight.LimeLog
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.binding.input.ControllerHandler.UsbDeviceContext
import com.limelight.binding.input.driver.AbstractController
import com.limelight.preferences.PreferenceConfiguration
import org.cgutman.shieldcontrollerextensions.SceManager

// A write that took this long got no answer: the bulk write of a USB driver gives up after
// its timeout and can come back some milliseconds early, and a pad that answers takes a few
private const val USB_WRITE_STUCK_MS = AbstractController.USB_WRITE_TIMEOUT_MS / 2L

// The stop starts no USB pad once its zeroing has taken this long: the time of two writes
// that time out, so a pad that does not answer does not take the pads after it with it. The
// pad started last still makes its writes: the stop takes this time and that pad's.
private const val USB_ZERO_BUDGET_MS = 2L * AbstractController.USB_WRITE_TIMEOUT_MS

internal class PadRumble(
    private val prefConfig: PreferenceConfiguration,
    private val inputDeviceContexts: ContextList<InputDeviceContext>,
    private val usbDeviceContexts: ContextList<UsbDeviceContext>,
    private val deviceVibrator: Vibrator,
    private val sceManager: SceManager,
) {
    // The host may never send a zero for the motors at the end of the stream. A write to a pad that
    // does not answer blocks for the timeout of the driver, and the stop runs on the main thread: a
    // pad whose motor write failed or took the better part of that timeout gets no trigger write,
    // and no pad is started once the zeroing has used up its time. The Xbox drivers zero the motors
    // again when the USB driver service stops them, which the unbind of the activity does, unless
    // the last rumble write of the pad failed: a pad that does not answer is left as it is.
    fun zeroMotors(pad: AbstractController, zeroingStarted: Long) {
        val started = SystemClock.uptimeMillis()
        if (started - zeroingStarted >= USB_ZERO_BUDGET_MS) {
            LimeLog.warning("USB pad ${pad.controllerId} is left to its driver: no time to zero it")
            return
        }
        val motorsWritten = pad.rumble(0, 0)
        if (!motorsWritten || SystemClock.uptimeMillis() - started >= USB_WRITE_STUCK_MS) {
            LimeLog.warning("USB pad ${pad.controllerId} did not take the zero of its motors")
        } else {
            pad.rumbleTriggers(0, 0)
        }
    }

    fun rumble(controllerNumber: Short, lowFreqMotor: Short, highFreqMotor: Short) {
        var foundMatchingDevice = false
        var vibrated = false

        inputDeviceContexts.forEachValue { deviceContext ->
            // A pad that has sent no input has no controller number yet, and answers to none
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                foundMatchingDevice = true

                deviceContext.lowFreqMotor = lowFreqMotor
                deviceContext.highFreqMotor = highFreqMotor

                if (rumbleInputDevice(deviceContext)) {
                    vibrated = true
                }
            }
        }

        usbDeviceContexts.forEachValue { deviceContext ->
            // A pad that has sent no input has no controller number yet, and answers to none
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                vibrated = true
                foundMatchingDevice = true
                checkNotNull(deviceContext.device).rumble(lowFreqMotor, highFreqMotor)
            }
        }

        // We may decide to rumble the device for player 1
        if (controllerNumber.toInt() == 0) {
            rumbleDeviceInstead(lowFreqMotor, highFreqMotor, foundMatchingDevice, vibrated)
        }
    }

    // Rumbles a pad of Android's input devices with the best API it has, and answers whether it
    // had one: the motors of the context are the values to rumble
    private fun rumbleInputDevice(deviceContext: InputDeviceContext): Boolean {
        val contextVibratorManager = deviceContext.vibratorManager
        val contextVibrator = deviceContext.vibrator

        // The SHIELD service takes each motor as an unsigned value, like the fallback below
        val sceLowFreqMotor = deviceContext.lowFreqMotor.toInt() and 0xffff
        val sceHighFreqMotor = deviceContext.highFreqMotor.toInt() and 0xffff

        // Prefer the documented Android 12 rumble API which can handle dual vibrators on PS/Xbox
        // controllers
        return if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && contextVibratorManager != null
        ) {
            if (deviceContext.quadVibrators) {
                rumbleQuadVibrators(
                    contextVibratorManager,
                    deviceContext.lowFreqMotor,
                    deviceContext.highFreqMotor,
                    deviceContext.leftTriggerMotor,
                    deviceContext.rightTriggerMotor,
                )
            } else {
                rumbleDualVibrators(
                    contextVibratorManager,
                    deviceContext.lowFreqMotor,
                    deviceContext.highFreqMotor,
                )
            }
            true
        } else if (
            sceManager.rumble(deviceContext.inputDevice, sceLowFreqMotor, sceHighFreqMotor)
        ) {
            // On Shield devices, we can use their special API to rumble Shield controllers
            true
        } else if (contextVibrator != null) {
            // If all else fails, we have to try the old Vibrator API
            rumbleSingleVibrator(
                contextVibrator,
                deviceContext.lowFreqMotor,
                deviceContext.highFreqMotor,
            )
            true
        } else {
            false
        }
    }

    // The vibrator of the device stands in for the pads of player 1 in two cases: the on-screen
    // controls rumbled, or a pad answered and had no rumble
    private fun rumbleDeviceInstead(
        lowFreqMotor: Short,
        highFreqMotor: Short,
        foundMatchingDevice: Boolean,
        vibrated: Boolean,
    ) {
        // If we didn't find a matching device, it must be the on-screen
        // controls that triggered the rumble. Vibrate the device if
        // the user has requested that behavior.
        if (!foundMatchingDevice && vibratesForOnscreenController()) {
            rumbleSingleVibrator(deviceVibrator, lowFreqMotor, highFreqMotor)
        } else if (foundMatchingDevice && !vibrated && prefConfig.vibrateFallbackToDevice) {
            // We found a device to vibrate but it didn't have rumble support. The user
            // has requested us to vibrate the device in this case.

            val strength = prefConfig.vibrateFallbackToDeviceStrength
            rumbleSingleVibrator(
                deviceVibrator,
                scaledFallbackMotor(lowFreqMotor, strength),
                scaledFallbackMotor(highFreqMotor, strength),
            )
        }
    }

    private fun vibratesForOnscreenController() =
        prefConfig.onscreenController && !prefConfig.onlyL3R3 && prefConfig.vibrateOsc

    fun rumbleTriggers(controllerNumber: Short, leftTrigger: Short, rightTrigger: Short) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            inputDeviceContexts.forEachValue { deviceContext ->
                if (
                    deviceContext.assignedControllerNumber &&
                        deviceContext.controllerNumber == controllerNumber
                ) {
                    deviceContext.leftTriggerMotor = leftTrigger
                    deviceContext.rightTriggerMotor = rightTrigger

                    if (deviceContext.quadVibrators) {
                        deviceContext.vibratorManager?.let { manager ->
                            rumbleQuadVibrators(
                                manager,
                                deviceContext.lowFreqMotor,
                                deviceContext.highFreqMotor,
                                deviceContext.leftTriggerMotor,
                                deviceContext.rightTriggerMotor,
                            )
                        }
                    }
                }
            }
        }

        usbDeviceContexts.forEachValue { deviceContext ->
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                checkNotNull(deviceContext.device).rumbleTriggers(leftTrigger, rightTrigger)
            }
        }
    }
}
