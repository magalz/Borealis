package com.limelight.binding.input

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.view.Surface
import androidx.core.content.ContextCompat
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge

private const val RAD_TO_DEG = 57.2957795f

internal class MotionSensorListener(
    private val conn: NvConnection,
    private val activityContext: Activity,
    private val controllerNumber: Short,
    private val motionType: Byte,
    private val needsDeviceOrientationCorrection: Boolean,
    private val isCaptured: () -> Boolean,
) : SensorEventListener {
    // Nothing is equal to NaN, so the first reading is never taken for a repeat
    private val lastValues = FloatArray(3) { Float.NaN }

    // The values of the reading as the host takes them: the sensor's own, or turned with
    // the display for the sensors of the phone. It is kept to send a reading without
    // allocating one.
    private val reading = FloatArray(3)

    override fun onSensorChanged(sensorEvent: SensorEvent) {
        if (isCaptured()) {
            return
        }

        if (!differsFromLast(sensorEvent.values)) {
            return
        }

        if (needsDeviceOrientationCorrection) {
            val deviceRotation = ContextCompat.getDisplayOrDefault(activityContext).rotation
            turnWithDisplay(sensorEvent.values, deviceRotation)
        } else {
            setReading(sensorEvent.values[0], sensorEvent.values[1], sensorEvent.values[2])
        }

        if (motionType == MoonBridge.LI_MOTION_TYPE_GYRO) {
            // Convert from rad/s to deg/s
            conn.sendControllerMotionEvent(
                controllerNumber.toByte(),
                motionType,
                reading[0] * RAD_TO_DEG,
                reading[1] * RAD_TO_DEG,
                reading[2] * RAD_TO_DEG,
            )
        } else {
            // Pass m/s^2 directly without conversion
            conn.sendControllerMotionEvent(
                controllerNumber.toByte(),
                motionType,
                reading[0],
                reading[1],
                reading[2],
            )
        }
    }

    // Android will invoke our callback any time we get a new reading,
    // even if the values are the same as last time. Don't report a
    // duplicate set of values to save bandwidth. The values that differ replace the last
    // ones.
    private fun differsFromLast(values: FloatArray): Boolean {
        if (
            values[0] == lastValues[0] && values[1] == lastValues[1] && values[2] == lastValues[2]
        ) {
            return false
        }

        lastValues[0] = values[0]
        lastValues[1] = values[1]
        lastValues[2] = values[2]
        return true
    }

    // The sensors of the phone give their axes for the phone held upright. The host takes
    // the axes of a pad, so with the display turned two axes swap and the sign of one or
    // two changes.
    private fun turnWithDisplay(values: FloatArray, rotation: Int) {
        when (rotation) {
            Surface.ROTATION_0 -> setReading(values[0], values[2], -values[1])
            Surface.ROTATION_90 -> setReading(-values[1], values[2], -values[0])
            Surface.ROTATION_180 -> setReading(-values[0], values[2], values[1])
            Surface.ROTATION_270 -> setReading(values[1], values[2], values[0])
            else -> setReading(values[0], values[1], values[2])
        }
    }

    private fun setReading(x: Float, y: Float, z: Float) {
        reading[0] = x
        reading[1] = y
        reading[2] = z
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Nothing to do on an accuracy change
    }
}
