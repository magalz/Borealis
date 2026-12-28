package com.limelight

import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.ui.StreamView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal class PointerGeometry(private val streamView: StreamView) {
    fun getLiTouchTypeFromEvent(event: MotionEvent): Byte {
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> MoonBridge.LI_TOUCH_EVENT_DOWN

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> {
                if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
                    MoonBridge.LI_TOUCH_EVENT_CANCEL
                } else {
                    MoonBridge.LI_TOUCH_EVENT_UP
                }
            }

            MotionEvent.ACTION_MOVE -> MoonBridge.LI_TOUCH_EVENT_MOVE

            // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
            // rather than CANCEL. For a single pointer cancellation, that's indicated via
            // FLAG_CANCELED on a ACTION_POINTER_UP.
            // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
            MotionEvent.ACTION_CANCEL -> MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL

            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> MoonBridge.LI_TOUCH_EVENT_HOVER

            MotionEvent.ACTION_HOVER_EXIT -> MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE

            MotionEvent.ACTION_BUTTON_PRESS,
            MotionEvent.ACTION_BUTTON_RELEASE -> MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY

            else -> -1
        }
    }

    fun streamViewHasSize(): Boolean = streamView.width > 0 && streamView.height > 0

    fun getStreamViewRelativeNormalizedXY(
        view: View,
        event: MotionEvent,
        pointerIndex: Int,
    ): FloatArray {
        var normalizedX = event.getX(pointerIndex)
        var normalizedY = event.getY(pointerIndex)

        // For the containing background view, we must subtract the origin
        // of the StreamView to get video-relative coordinates.
        if (view != streamView) {
            normalizedX -= streamView.x
            normalizedY -= streamView.y
        }

        normalizedX = max(normalizedX, 0.0f)
        normalizedY = max(normalizedY, 0.0f)

        normalizedX = min(normalizedX, streamView.width.toFloat())
        normalizedY = min(normalizedY, streamView.height.toFloat())

        normalizedX /= streamView.width
        normalizedY /= streamView.height

        return floatArrayOf(normalizedX, normalizedY)
    }

    private fun normalizeValueInRange(value: Float, range: InputDevice.MotionRange): Float {
        return (value - range.min) / range.range
    }

    fun getPressureOrDistance(event: MotionEvent, pointerIndex: Int): Float {
        val dev = event.device
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> {
                // Hover events report distance
                if (dev != null) {
                    val distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.source)
                    if (distanceRange != null) {
                        return normalizeValueInRange(
                            event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex),
                            distanceRange,
                        )
                    }
                }
                return 0.0f
            }

            // Other events report pressure
            else -> return event.getPressure(pointerIndex)
        }
    }

    fun getRotationDegrees(event: MotionEvent, pointerIndex: Int): Short {
        val dev = event.device
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.source) != null) {
                var rotationDegrees =
                    Math.toDegrees(event.getOrientation(pointerIndex).toDouble()).toInt().toShort()
                if (rotationDegrees < 0) {
                    rotationDegrees = (rotationDegrees + FULL_CIRCLE_DEGREES).toShort()
                }
                return rotationDegrees
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN
    }

    private fun polarToCartesian(r: Float, theta: Float): FloatArray {
        return floatArrayOf(
            (r * cos(theta.toDouble())).toFloat(),
            (r * sin(theta.toDouble())).toFloat(),
        )
    }

    private fun cartesianToR(point: FloatArray): Float {
        return sqrt(point[0].toDouble().pow(2) + point[1].toDouble().pow(2)).toFloat()
    }

    fun getStreamViewNormalizedContactArea(
        event: MotionEvent,
        pointerIndex: Int,
    ): FloatArray {
        val orientation: Float

        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it
        // by X and Y scaling factors evenly.
        if (
            event.device == null ||
                event.device.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.source) == null
        ) {
            orientation = (Math.PI / QUARTER_TURN_DIVISOR).toFloat()
        } else {
            orientation = event.getOrientation(pointerIndex)
        }

        val contactAreaMajor: Float
        val contactAreaMinor: Float
        when (event.actionMasked) {
            // Hover events report the tool size
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> {
                contactAreaMajor = event.getToolMajor(pointerIndex)
                contactAreaMinor = event.getToolMinor(pointerIndex)
            }

            // Other events report contact area
            else -> {
                contactAreaMajor = event.getTouchMajor(pointerIndex)
                contactAreaMinor = event.getTouchMinor(pointerIndex)
            }
        }

        // The contact area major axis is parallel to the orientation, so we simply convert
        // polar to cartesian coordinates using the orientation as theta.
        val contactAreaMajorCartesian = polarToCartesian(contactAreaMajor, orientation)

        // The contact area minor axis is perpendicular to the contact area major axis (and thus
        // the orientation), so rotate the orientation angle by 90 degrees.
        val contactAreaMinorCartesian =
            polarToCartesian(contactAreaMinor, (orientation + (Math.PI / 2)).toFloat())

        // Normalize the contact area to the stream view size
        contactAreaMajorCartesian[0] =
            min(abs(contactAreaMajorCartesian[0]), streamView.width.toFloat()) / streamView.width
        contactAreaMinorCartesian[0] =
            min(abs(contactAreaMinorCartesian[0]), streamView.width.toFloat()) / streamView.width
        contactAreaMajorCartesian[1] =
            min(abs(contactAreaMajorCartesian[1]), streamView.height.toFloat()) / streamView.height
        contactAreaMinorCartesian[1] =
            min(abs(contactAreaMinorCartesian[1]), streamView.height.toFloat()) / streamView.height

        // Convert the normalized values back into polar coordinates
        return floatArrayOf(
            cartesianToR(contactAreaMajorCartesian),
            cartesianToR(contactAreaMinorCartesian),
        )
    }

    private companion object {
        const val FULL_CIRCLE_DEGREES = 360
        const val QUARTER_TURN_DIVISOR = 4
    }
}
