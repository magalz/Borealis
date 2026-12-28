package com.limelight

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.limelight.binding.input.capture.InputCaptureProvider
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.MouseButtonPacket
import io.github.magalz.borealis.stream.StreamSession

internal class MouseInput(
    private val conn: () -> NvConnection,
    private val capture: () -> InputCaptureProvider,
    private val pointer: MousePointer,
    private val stylus: StylusInput,
    private val sideButtons: MouseSideButtons,
    private val session: () -> StreamSession,
) {
    private var lastButtonState = 0

    val heldButtons: Int
        get() = lastButtonState and (MotionEvent.BUTTON_BACK or MotionEvent.BUTTON_FORWARD).inv()

    // Always update the position before sending any button events. If we're dealing with a stylus
    // without hover support, our position might be significantly different than before.
    // True when the host took the event as a pen event: nothing else is sent for it.
    private fun placePointer(view: View?, event: MotionEvent): Boolean {
        when {
            capture().eventHasRelativeMouseAxes(event) -> pointer.sendRelativeMove(event)
            (event.source and InputDevice.SOURCE_CLASS_POSITION) != 0 ->
                pointer.sendTouchpadPosition(event)
            view != null && stylus.trySendPenEvent(view, event) -> {
                // If our host supports pen events, send it directly
                // BOREALIS: a cancel ends the mouse buttons too, or the host keeps them down
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    releaseMouseButtons()
                }
                return true
            }
            // Otherwise send absolute position based on the view for SOURCE_CLASS_POINTER
            view != null -> pointer.updateMousePosition(view, event)
            else -> pointer.updateMousePositionInWindow(event)
        }
        return false
    }

    // BOREALIS: the buttons of a mouse event as the host knows them. The DeX touchpad on the Fold 4
    // sends proper right click events using BUTTON_SECONDARY, but doesn't send BUTTON_PRIMARY for
    // a regular click. Instead it sends ACTION_DOWN/UP, so we need to fix that up to look like a
    // sane input event to process it correctly.
    private fun mouseButtonState(event: MotionEvent): Int {
        val buttonState = event.buttonState
        if (event.source != SAMSUNG_DEX_MOUSE_SOURCE) return buttonState
        return when {
            // BOREALIS: only a plain touch down is the missing left click; a right click comes down
            // with its own button
            event.actionMasked == MotionEvent.ACTION_DOWN && buttonState == 0 ->
                buttonState or MotionEvent.BUTTON_PRIMARY
            event.action == MotionEvent.ACTION_UP ->
                buttonState and MotionEvent.BUTTON_PRIMARY.inv()
            // We may be faking the primary button down from a previous event, so be sure to add
            // that bit back into the button state.
            else -> buttonState or (lastButtonState and MotionEvent.BUTTON_PRIMARY)
        }
    }

    // The vertical scroll packet, then the horizontal one
    private fun sendMouseScroll(event: MotionEvent) {
        conn()
            .sendMouseHighResScroll(
                (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * HIGH_RES_SCROLL_UNIT)
                    .toInt()
                    .toShort()
            )
        conn()
            .sendMouseHighResHScroll(
                (event.getAxisValue(MotionEvent.AXIS_HSCROLL) * HIGH_RES_SCROLL_UNIT)
                    .toInt()
                    .toShort()
            )
    }

    // The host buttons that changed, left, right, then middle. Mouse secondary or stylus primary is
    // right click (stylus down is left click); mouse tertiary or stylus secondary is middle click.
    // BOREALIS: the two of a group share one host button, which changes only when the group does
    private fun sendMouseButtons(buttonState: Int, changedButtons: Int) {
        if ((changedButtons and MotionEvent.BUTTON_PRIMARY) != 0) {
            conn()
                .sendMouseButton(
                    MouseButtonPacket.BUTTON_LEFT,
                    (buttonState and MotionEvent.BUTTON_PRIMARY) != 0,
                )
        }

        val rightGroup = MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_STYLUS_PRIMARY
        if (groupChanged(buttonState, rightGroup)) {
            conn()
                .sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, (buttonState and rightGroup) != 0)
        }

        val middleGroup = MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_STYLUS_SECONDARY
        if (groupChanged(buttonState, middleGroup)) {
            conn()
                .sendMouseButton(
                    MouseButtonPacket.BUTTON_MIDDLE,
                    (buttonState and middleGroup) != 0,
                )
        }
    }

    // This case is for mice and non-finger touch devices. The result is true: the event is taken
    // even when it is ignored, because otherwise Android may synthesize d-pad events from it.
    fun handleMouseEvent(view: View?, event: MotionEvent): Boolean {
        val buttonState = mouseButtonState(event)
        val changedButtons = buttonState xor lastButtonState

        // Ignore mouse input if we're not capturing from our input source
        if (!capture().isCapturingActive()) {
            return true
        }

        if (placePointer(view, event)) {
            return true
        }

        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            sendMouseScroll(event)
        }

        sendMouseButtons(buttonState, changedButtons)
        val sideChord = sideButtons.sideButtonsChanged(buttonState, changedButtons, event.eventTime)
        pointer.noteStylusPress(view, event)

        lastButtonState = buttonState
        // BOREALIS: the menu opens once the buttons are noted, so the chrome that takes the
        // input clears them (stream)
        if (sideChord) session().openMenu()
        return true
    }

    // BOREALIS: releases the host buttons that the mouse holds, and forgets them
    fun releaseMouseButtons() {
        if ((lastButtonState and MotionEvent.BUTTON_PRIMARY) != 0) {
            conn().sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
        }
        if (
            (lastButtonState and
                (MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0
        ) {
            conn().sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT)
        }
        if (
            (lastButtonState and
                (MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0
        ) {
            conn().sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE)
        }
        // The side buttons, which cancelSideButtons lets go of if the PC has them down. With "Mouse
        // back and forward buttons" on, the PC has Forward (X2) down once it has been down for
        // SIDE_PULSE_MS, and Back (X1) sent nothing yet, since it waits to see whether it is held.
        // With it off, the PC has the right button down once Back has been down for SIDE_PULSE_MS,
        // and Forward sends nothing
        cancelSideButtons()
        lastButtonState = 0
    }

    // BOREALIS: whether any button of a group that shares a host button is down now and was not
    // before, or the other way round
    private fun groupChanged(buttonState: Int, group: Int): Boolean =
        ((buttonState and group) != 0) != ((lastButtonState and group) != 0)

    // BOREALIS: the side buttons of the mouse stop waiting: the pointer is no longer ours, so the
    // release of a button may never be seen. A pulse that waited for the other button is dropped,
    // and a button that the PC has down is released (stream)
    fun cancelSideButtons() {
        sideButtons.cancel()
        lastButtonState =
            lastButtonState and (MotionEvent.BUTTON_BACK or MotionEvent.BUTTON_FORWARD).inv()
    }

    fun forgetButtons() {
        lastButtonState = 0
    }

    fun releaseStylus() = pointer.releaseStylus()

    companion object {
        const val SAMSUNG_DEX_MOUSE_SOURCE = 12290
        private const val HIGH_RES_SCROLL_UNIT = 120
    }
}
