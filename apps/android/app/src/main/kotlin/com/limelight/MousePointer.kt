package com.limelight

import android.view.MotionEvent
import android.view.View
import com.limelight.binding.input.capture.InputCaptureProvider
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ui.StreamView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

internal fun NvConnection.sendMouseButton(button: Byte, down: Boolean) {
    if (down) {
        sendMouseButtonDown(button)
    } else {
        sendMouseButtonUp(button)
    }
}

internal class MousePointer(
    private val conn: () -> NvConnection,
    private val streamView: StreamView,
    private val capture: () -> InputCaptureProvider,
    private val prefConfig: PreferenceConfiguration,
) {
    private var lastAbsTouchUpTime = 0L
    private var lastAbsTouchDownTime = 0L
    private var lastAbsTouchUpX = 0f
    private var lastAbsTouchUpY = 0f
    private var lastAbsTouchDownX = 0f
    private var lastAbsTouchDownY = 0f

    // BOREALIS: the mouse button that the pen has down on the PC, and whether the app released it
    // before the pen lifted
    private var stylusButton: Byte? = null
    private var stylusReleased = false
    private var stylusPointerId = 0

    // Send the deltas straight from the motion event
    fun sendRelativeMove(event: MotionEvent) {
        val deltaX = capture().getRelativeAxisX(event).toInt().toShort()
        val deltaY = capture().getRelativeAxisY(event).toInt().toShort()

        if (deltaX.toInt() != 0 || deltaY.toInt() != 0) {
            if (prefConfig.absoluteMouseMode) {
                // NB: view may be null, but we can unconditionally use streamView
                // because we don't need to adjust relative axis deltas for the position
                // of the streamView within the parent's coordinate system.
                conn()
                    .sendMouseMoveAsMousePosition(
                        deltaX,
                        deltaY,
                        streamView.width.toShort(),
                        streamView.height.toShort(),
                    )
            } else {
                conn().sendMouseMove(deltaX, deltaY)
            }
        }
    }

    // If this input device is not associated with the view itself (like a trackpad), we'll convert
    // the device-specific coordinates to use to send the cursor position. This really isn't ideal
    // but it's probably better than nothing.
    //
    // Trackpad on newer versions of Android (Oreo and later) should be caught by the relative axes
    // case of the caller. If we get here, we're on an older version that doesn't support pointer
    // capture.
    fun sendTouchpadPosition(event: MotionEvent) {
        val device = event.device
        if (device == null) {
            return
        }
        val xRange = device.getMotionRange(MotionEvent.AXIS_X, event.source)
        val yRange = device.getMotionRange(MotionEvent.AXIS_Y, event.source)
        if (xRange == null || yRange == null) {
            return
        }

        // All touchpads coordinate planes should start at (0, 0)
        if (xRange.min != 0f || yRange.min != 0f) {
            return
        }

        val xMax = xRange.max.toInt()
        val yMax = yRange.max.toInt()

        // Touchpads must be smaller than (65535, 65535)
        if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
            conn()
                .sendMousePosition(
                    event.x.toInt().toShort(),
                    event.y.toInt().toShort(),
                    xMax.toShort(),
                    yMax.toShort(),
                )
        }
    }

    // BOREALIS: an event that reaches the activity itself has window coordinates; place it on the
    // stream view
    fun updateMousePositionInWindow(event: MotionEvent) {
        val origin = IntArray(2)
        streamView.getLocationInWindow(origin)
        val onStreamView = MotionEvent.obtain(event)
        onStreamView.offsetLocation(-origin[0].toFloat(), -origin[1].toFloat())
        updateMousePosition(streamView, onStreamView)
        onStreamView.recycle()
    }

    // Handle stylus presses: a stylus is left click and an eraser is right click, and the place and
    // time of the press and of the release keep the pointer out of the dead zones around them
    fun noteStylusPress(view: View?, event: MotionEvent) {
        if (event.pointerCount > 1) releaseStylusBesideOthers(event)
        if (event.pointerCount != 1 || event.actionIndex != 0) return
        val action = event.actionMasked
        val down = action == MotionEvent.ACTION_DOWN
        if (!down && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return
        val button =
            when (event.getToolType(0)) {
                MotionEvent.TOOL_TYPE_STYLUS -> MouseButtonPacket.BUTTON_LEFT
                MotionEvent.TOOL_TYPE_ERASER -> MouseButtonPacket.BUTTON_RIGHT
                else -> return
            }
        // BOREALIS: in the frame of the stream view, where updateMousePosition compares them
        val (originX, originY) = streamViewOrigin(view)
        val x = event.getX(0) - originX
        val y = event.getY(0) - originY
        if (down) {
            lastAbsTouchDownTime = event.eventTime
            lastAbsTouchDownX = x
            lastAbsTouchDownY = y
            stylusButton = button
            stylusReleased = false
            stylusPointerId = event.getPointerId(0)
        } else {
            lastAbsTouchUpTime = event.eventTime
            lastAbsTouchUpX = x
            lastAbsTouchUpY = y
            stylusButton = null
        }
        // BOREALIS: the lift of a pen that the app released sends no second release
        if (down || !stylusReleased) conn().sendMouseButton(button, down)
    }

    // BOREALIS: with a second pointer on the screen, the lift of the pen and the cancel of the
    // gesture still release what the pen pressed
    private fun releaseStylusBesideOthers(event: MotionEvent) {
        val penEnds =
            when (event.actionMasked) {
                MotionEvent.ACTION_CANCEL -> true
                MotionEvent.ACTION_POINTER_UP ->
                    event.getPointerId(event.actionIndex) == stylusPointerId
                else -> false
            }
        if (penEnds) releaseStylus()
    }

    // BOREALIS: releases the button that the pen has down, once
    fun releaseStylus() {
        val button = stylusButton ?: return
        stylusButton = null
        stylusReleased = true
        conn().sendMouseButtonUp(button)
    }

    // BOREALIS: where the origin of the stream view is in the frame of the event of [view]: the
    // window with no view, the background view for any view but the stream view
    private fun streamViewOrigin(view: View?): Pair<Float, Float> =
        when (view) {
            streamView -> 0f to 0f
            null -> {
                val origin = IntArray(2)
                streamView.getLocationInWindow(origin)
                origin[0].toFloat() to origin[1].toFloat()
            }
            else -> streamView.x to streamView.y
        }

    // Only one stylus or eraser on its own has the dead zones of updateMousePosition
    private fun isLoneStylus(event: MotionEvent): Boolean =
        event.pointerCount == 1 &&
            event.actionIndex == 0 &&
            (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS)

    fun updateMousePosition(touchedView: View, event: MotionEvent) {
        // X and Y are already relative to the provided view object
        var eventX: Float
        var eventY: Float

        // For our StreamView itself, we can use the coordinates unmodified.
        if (touchedView == streamView) {
            eventX = event.getX(0)
            eventY = event.getY(0)
        } else {
            // For the containing background view, we must subtract the origin
            // of the StreamView to get video-relative coordinates.
            eventX = event.getX(0) - streamView.x
            eventY = event.getY(0) - streamView.y
        }

        if (isLoneStylus(event)) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_EXIT,
                MotionEvent.ACTION_HOVER_MOVE -> {
                    if (
                        event.eventTime - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            sqrt(
                                (eventX - lastAbsTouchUpX).toDouble().pow(2) +
                                    (eventY - lastAbsTouchUpY).toDouble().pow(2)
                            ) <= STYLUS_UP_DEAD_ZONE_RADIUS
                    ) {
                        // Enforce a small deadzone between touch up and hover or touch down to
                        // allow more precise double-clicking
                        return
                    }
                }

                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_UP -> {
                    if (
                        event.eventTime - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            sqrt(
                                (eventX - lastAbsTouchDownX).toDouble().pow(2) +
                                    (eventY - lastAbsTouchDownY).toDouble().pow(2)
                            ) <= STYLUS_DOWN_DEAD_ZONE_RADIUS
                    ) {
                        // Enforce a small deadzone between touch down and move or touch up to allow
                        // more precise double-clicking
                        return
                    }
                }
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and
        // ACTION_HOVER_EXIT. Normalize these to the view size. We can't just drop them because we
        // won't always get an event right at the boundary of the view, so dropping them would
        // result in our cursor never really reaching the sides of the screen.
        eventX = min(max(eventX, 0f), streamView.width.toFloat())
        eventY = min(max(eventY, 0f), streamView.height.toFloat())

        conn()
            .sendMousePosition(
                eventX.toInt().toShort(),
                eventY.toInt().toShort(),
                streamView.width.toShort(),
                streamView.height.toShort(),
            )
    }

    private companion object {
        const val STYLUS_DOWN_DEAD_ZONE_DELAY = 100
        const val STYLUS_DOWN_DEAD_ZONE_RADIUS = 20

        const val STYLUS_UP_DEAD_ZONE_DELAY = 150
        const val STYLUS_UP_DEAD_ZONE_RADIUS = 50
    }
}
