package com.limelight.binding.input

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import com.limelight.binding.input.ControllerHandler.InputDeviceContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge

private const val SENSOR_ENABLE_DELAY_MS = 1000L
private const val MAX_SENSOR_RATE_HZ = 200
private const val MICROSECONDS_PER_SECOND = 1000000
private const val UNSIGNED_SHORT_MASK = 0xFFFF

internal class PadMotion(
    private val conn: NvConnection,
    private val activityContext: Activity,
    private val inputDeviceContexts: ContextList<InputDeviceContext>,
    private val deviceSensorManager: SensorManager?,
    private val backgroundThreadHandler: Handler,
    private val isCaptured: () -> Boolean,
) {
    // The pads that share the number of a pad that reported its motion hold the rates the host
    // asked for and no listener, and the host does not ask again: their enable runnable picks the
    // next source. It runs at once: the second that enableSensors() waits is for a device that
    // changed, and these did not.
    fun passMotionToSharers(removed: InputDeviceContext) {
        inputDeviceContexts.forEachValue {
            if (it.assignedControllerNumber && it.controllerNumber == removed.controllerNumber) {
                backgroundThreadHandler.post(it.enableSensorRunnable)
            }
        }
    }

    fun setEventState(controllerNumber: Short, motionType: Byte, reportRateHz: Short) {
        // The host sends the rate as an unsigned short. It is restricted to <= 200 Hz without the
        // HIGH_SAMPLING_RATE_SENSORS permission
        val rateHz =
            (reportRateHz.toInt() and UNSIGNED_SHORT_MASK)
                .coerceAtMost(MAX_SENSOR_RATE_HZ)
                .toShort()

        // One context of the controller number reports a motion type: the readings of several pads
        // would interleave on the one virtual pad of the host
        val source =
            when (motionType) {
                MoonBridge.LI_MOTION_TYPE_ACCEL ->
                    motionSource(controllerNumber, Sensor.TYPE_ACCELEROMETER)
                MoonBridge.LI_MOTION_TYPE_GYRO ->
                    motionSource(controllerNumber, Sensor.TYPE_GYROSCOPE)
                else -> null
            }

        inputDeviceContexts.forEachValue { deviceContext ->
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                setMotionState(
                    deviceContext,
                    controllerNumber,
                    motionType,
                    rateHz,
                    deviceContext === source,
                )
            }
        }
    }

    // The request of the host for a motion type, as it reaches one pad of the controller number:
    // [reports] is whether the pad is the one that reports the type to the host
    private fun setMotionState(
        deviceContext: InputDeviceContext,
        controllerNumber: Short,
        motionType: Byte,
        rateHz: Short,
        reports: Boolean,
    ) {
        // Store the desired report rate even if we don't have sensors. In some cases,
        // input devices can be reconfigured at runtime which results in a change where
        // sensors disappear and reappear. By storing the desired report rate, we can
        // reapply the desired motion sensor configuration after they reappear.
        when (motionType) {
            MoonBridge.LI_MOTION_TYPE_ACCEL -> deviceContext.accelReportRateHz = rateHz
            MoonBridge.LI_MOTION_TYPE_GYRO -> deviceContext.gyroReportRateHz = rateHz
        }

        backgroundThreadHandler.removeCallbacks(deviceContext.enableSensorRunnable)

        val sm = deviceContext.sensorManager
        if (sm == null) {
            return
        }

        if (
            motionType == MoonBridge.LI_MOTION_TYPE_ACCEL ||
                motionType == MoonBridge.LI_MOTION_TYPE_GYRO
        ) {
            // A pad that does not report the type registers nothing: its rate here is 0
            val registeredRateHz = if (reports) rateHz.toInt() else 0
            replaceMotionListener(deviceContext, sm, controllerNumber, motionType, registeredRateHz)
        }
    }

    // The listener of the accelerometer or the gyroscope of a pad goes, and a new one comes if the
    // sensor exists and [rateHz] is not 0
    private fun replaceMotionListener(
        deviceContext: InputDeviceContext,
        sm: SensorManager,
        controllerNumber: Short,
        motionType: Byte,
        rateHz: Int,
    ) {
        val gyro = motionType == MoonBridge.LI_MOTION_TYPE_GYRO

        val oldListener = if (gyro) deviceContext.gyroListener else deviceContext.accelListener
        if (oldListener != null) {
            sm.unregisterListener(oldListener)
            if (gyro) {
                deviceContext.gyroListener = null
            } else {
                deviceContext.accelListener = null
            }
        }

        // Enable the sensor if requested
        val sensor =
            sm.getDefaultSensor(if (gyro) Sensor.TYPE_GYROSCOPE else Sensor.TYPE_ACCELEROMETER)
        if (rateHz != 0 && sensor != null) {
            val listener =
                MotionSensorListener(
                    conn,
                    activityContext,
                    controllerNumber,
                    motionType,
                    sm === deviceSensorManager,
                    isCaptured,
                )
            if (gyro) {
                deviceContext.gyroListener = listener
            } else {
                deviceContext.accelListener = listener
            }
            sm.registerListener(listener, sensor, MICROSECONDS_PER_SECOND / rateHz)
        }
    }

    // The context that reports a sensor type of a controller number to the host, or null. A pad
    // with sensors of its own goes before one that borrows the phone's; pads that have different
    // sensors (the accelerometer on one device, the gyroscope on another) each report the type
    // they have.
    private fun motionSource(controllerNumber: Short, sensorType: Int): InputDeviceContext? {
        var borrowing: InputDeviceContext? = null
        inputDeviceContexts.forEachValue { context ->
            val sm = context.sensorManager
            if (
                context.assignedControllerNumber &&
                    context.controllerNumber == controllerNumber &&
                    sm?.getDefaultSensor(sensorType) != null
            ) {
                if (sm !== deviceSensorManager) {
                    return context
                }
                borrowing = borrowing ?: context
            }
        }
        return borrowing
    }

    fun stopListening(context: InputDeviceContext) {
        // The listeners go with the registration: nothing is left for disableSensors to stop
        val gyro = context.gyroListener
        if (gyro != null) {
            checkNotNull(context.sensorManager).unregisterListener(gyro)
            context.gyroListener = null
        }
        val accel = context.accelListener
        if (accel != null) {
            checkNotNull(context.sensorManager).unregisterListener(accel)
            context.accelListener = null
        }
    }

    fun disableSensors(context: InputDeviceContext) {
        // Stop any pending enablement
        backgroundThreadHandler.removeCallbacks(context.enableSensorRunnable)

        // Unregister all sensor listeners
        val gyro = context.gyroListener
        if (gyro != null) {
            checkNotNull(context.sensorManager).unregisterListener(gyro)
            context.gyroListener = null

            // Send a gyro event to ensure the virtual controller is stationary
            conn.sendControllerMotionEvent(
                context.controllerNumber.toByte(),
                MoonBridge.LI_MOTION_TYPE_GYRO,
                0f,
                0f,
                0f,
            )
        }
        val accel = context.accelListener
        if (accel != null) {
            checkNotNull(context.sensorManager).unregisterListener(accel)
            context.accelListener = null

            // We leave the acceleration as-is to preserve the attitude of the controller
        }
    }

    fun enableSensors(context: InputDeviceContext) {
        // We allow 1 second for the input device to settle before re-enabling sensors.
        // Pointer capture can cause the input device to change, which can cause
        // InputDeviceSensorManager to crash due to missing null checks on the InputDevice.
        backgroundThreadHandler.postDelayed(context.enableSensorRunnable, SENSOR_ENABLE_DELAY_MS)
    }
}
