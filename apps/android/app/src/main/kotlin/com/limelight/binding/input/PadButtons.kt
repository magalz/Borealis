package com.limelight.binding.input

import android.app.Activity
import android.view.KeyEvent
import com.limelight.binding.input.ControllerHandler.GenericControllerContext
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.input.ButtonState
import io.github.magalz.borealis.stream.input.CaptureEnd
import io.github.magalz.borealis.stream.input.GuideChord

private const val MAXIMUM_BUMPER_UP_DELAY_MS = 100

private const val MINIMUM_BUTTON_DOWN_TIME_MS = 25

private const val EMULATING_SELECT = 0x2
private const val EMULATING_TOUCHPAD = 0x4

internal class PadButtons(
    private val activityContext: Activity,
    private val prefConfig: PreferenceConfiguration,
    private val captureEnd: CaptureEnd,
    private val keys: PadKeySteps,
    private val sender: PadInputSender,
    private val sleeper: () -> (Long) -> Unit,
) {
    // What a key event can change of what a pad sends: its buttons and its two digital triggers
    private fun keyState(context: GenericControllerContext) =
        Triple(context.inputMap, context.leftTrigger, context.rightTrigger)

    fun up(context: InputDeviceContext, event: KeyEvent): Boolean {
        val stateBefore = keyState(context)

        val keyCode = buttonKeyCode(context, event)
        if (keyCode < 0) {
            return (keyCode == REMAP_CONSUME)
        }

        waitBeforeRelease(event)

        val step = keys.releaseKey(context, event, keyCode)
        if (step == KeyStep.APPLIED) {
            endEmulatedSelect(context)

            // Check if we're emulating the special button
            val special = GuideChord.onButtonUp(context.inputMap, context.emulatingButtonFlags)
            context.inputMap = special.inputMap
            context.emulatingButtonFlags = special.emulatingFlags

            endEmulatedClickpad(context)

            sender.send(context, event.eventTime, keyState(context) != stateBefore)

            if (context.pendingExit && context.inputMap == 0) {
                // All buttons from the quit combo are lifted. Finish the activity now.
                activityContext.finish()
            }
        }

        // A suppressed key is taken and sends nothing; a key that is none of the buttons goes on to
        // the system
        return step != KeyStep.UNHANDLED
    }

    fun down(context: InputDeviceContext, event: KeyEvent): Boolean {
        val stateBefore = keyState(context)

        // A key that went down while the chrome had the input does nothing until it is let go
        val keyCode =
            if (captureEnd.began(event.downTime)) REMAP_CONSUME else buttonKeyCode(context, event)
        if (keyCode < 0) {
            return (keyCode == REMAP_CONSUME)
        }

        val step = keys.pressKey(context, event, keyCode)
        if (step == KeyStep.APPLIED) {
            // Start+Back+LB+RB is the quit combo
            if (
                context.inputMap ==
                    (ControllerPacket.BACK_FLAG or
                        ControllerPacket.PLAY_FLAG or
                        ControllerPacket.LB_FLAG or
                        ControllerPacket.RB_FLAG)
            ) {
                // Wait for the combo to lift and then finish the activity
                context.pendingExit = true
            }

            emulateSelectOrClickpad(context, event)

            // If there is a physical select button, we'll use Start+Select as the special button
            // combo otherwise we'll use Start+RB.
            val special =
                GuideChord.onButtonDown(
                    ButtonState(context.inputMap, context.emulatingButtonFlags),
                    context.hasSelect,
                    context.hasMode,
                    event.eventTime,
                    context.lastRbUpTime,
                )
            context.inputMap = special.inputMap
            context.emulatingButtonFlags = special.emulatingFlags

            // A repeat sends nothing when it changes nothing. The platform also sends events that
            // claim to be repeats but come from different devices: each device has its own context,
            // so its first event changes that context.
            sender.send(context, event.eventTime, keyState(context) != stateBefore)
        }

        // A suppressed key is taken and sends nothing; a key that is none of the buttons goes on to
        // the system
        return step != KeyStep.UNHANDLED
    }

    // The key code of an event once the remapping tables and the swap of the face buttons have had
    // it, or a negative REMAP_ value when the event is not a button of the pad
    private fun buttonKeyCode(context: InputDeviceContext, event: KeyEvent): Int {
        val keyCode = handleRemapping(context, event)
        if (keyCode >= 0 && prefConfig.flipFaceButtons) {
            return handleFlipFaceButtons(keyCode)
        }
        return keyCode
    }

    // If the button hasn't been down long enough, sleep for a bit before sending the up event.
    // This allows "instant" button presses (like OUYA's virtual menu button) to work. This path
    // should not be triggered during normal usage.
    private fun waitBeforeRelease(event: KeyEvent) {
        val waitMs = waitBeforeReleaseMs(event.eventTime - event.downTime)
        if (waitMs > 0) {
            // Since our sleep time is so short (<= 25 ms), it shouldn't cause a problem doing this
            // in the UI thread.
            try {
                sleeper()(waitMs)
            } catch (e: InterruptedException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.INPUT,
                    "Interrupted while waiting before a button release",
                    throwable = e,
                )

                // InterruptedException clears the thread's interrupt status. Since we can't
                // handle that here, we will re-interrupt the thread to set the interrupt
                // status back to true.
                Thread.currentThread().interrupt()
            }
        }
    }

    // Start+LB acts like select for controllers with one button, and Select+LB acts like the
    // clickpad when we're faking a PS4 controller for motion support
    private fun emulateSelectOrClickpad(context: InputDeviceContext, event: KeyEvent) {
        if (!context.hasSelect) {
            if (withLeftBumper(context, ControllerPacket.PLAY_FLAG, event.eventTime)) {
                context.inputMap =
                    context.inputMap and
                        (ControllerPacket.PLAY_FLAG or ControllerPacket.LB_FLAG).inv()
                context.inputMap = context.inputMap or ControllerPacket.BACK_FLAG

                context.emulatingButtonFlags = context.emulatingButtonFlags or EMULATING_SELECT
            }
        } else if (context.needsClickpadEmulation) {
            if (withLeftBumper(context, ControllerPacket.BACK_FLAG, event.eventTime)) {
                context.inputMap =
                    context.inputMap and
                        (ControllerPacket.BACK_FLAG or ControllerPacket.LB_FLAG).inv()
                context.inputMap = context.inputMap or ControllerPacket.TOUCHPAD_FLAG

                context.emulatingButtonFlags = context.emulatingButtonFlags or EMULATING_TOUCHPAD
            }
        }
    }

    // [button] held with the left bumper, or alone just after the bumper was let go
    private fun withLeftBumper(context: InputDeviceContext, button: Int, eventTime: Long): Boolean =
        context.inputMap == (button or ControllerPacket.LB_FLAG) ||
            (context.inputMap == button &&
                eventTime - context.lastLbUpTime <= MAXIMUM_BUMPER_UP_DELAY_MS)

    // Check if we're emulating the select button
    private fun endEmulatedSelect(context: InputDeviceContext) {
        if ((context.emulatingButtonFlags and EMULATING_SELECT) != 0) {
            // If either start or LB is up, select comes up too
            if (
                (context.inputMap and ControllerPacket.PLAY_FLAG) == 0 ||
                    (context.inputMap and ControllerPacket.LB_FLAG) == 0
            ) {
                context.inputMap = context.inputMap and ControllerPacket.BACK_FLAG.inv()

                context.emulatingButtonFlags =
                    context.emulatingButtonFlags and EMULATING_SELECT.inv()
            }
        }
    }

    // Check if we're emulating the touchpad button
    private fun endEmulatedClickpad(context: InputDeviceContext) {
        if ((context.emulatingButtonFlags and EMULATING_TOUCHPAD) != 0) {
            // If either select or LB is up, touchpad comes up too
            if (
                (context.inputMap and ControllerPacket.BACK_FLAG) == 0 ||
                    (context.inputMap and ControllerPacket.LB_FLAG) == 0
            ) {
                context.inputMap = context.inputMap and ControllerPacket.TOUCHPAD_FLAG.inv()

                context.emulatingButtonFlags =
                    context.emulatingButtonFlags and EMULATING_TOUCHPAD.inv()
            }
        }
    }
}

// How long a key held for heldMs still waits before its release goes out: what is missing
// of 25 ms, whatever the times of the event say (a key can come up before it went down)
internal fun waitBeforeReleaseMs(heldMs: Long): Long =
    MINIMUM_BUTTON_DOWN_TIME_MS - heldMs.coerceIn(0L, MINIMUM_BUTTON_DOWN_TIME_MS.toLong())
