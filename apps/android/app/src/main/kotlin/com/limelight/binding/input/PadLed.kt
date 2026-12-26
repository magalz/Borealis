package com.limelight.binding.input

import android.hardware.lights.LightState
import android.hardware.lights.LightsRequest
import android.os.Build
import android.os.Handler
import androidx.annotation.RequiresApi
import com.limelight.LimeLog
import com.limelight.binding.input.ControllerHandler.InputDeviceContext

private const val RED_SHIFT = 16
private const val RED_MASK = 0xFF0000
private const val GREEN_SHIFT = 8
private const val GREEN_MASK = 0xFF00
private const val BLUE_MASK = 0xFF
private const val OPAQUE_ALPHA = 0xFF000000.toInt()

internal class PadLed(
    private val inputDeviceContexts: ContextList<InputDeviceContext>,
    private val backgroundThreadHandler: Handler,
) {
    fun setColor(controllerNumber: Short, r: Byte, g: Byte, b: Byte) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            inputDeviceContexts.forEachValue { deviceContext ->
                // Ignore input devices without an RGB LED
                if (
                    deviceContext.assignedControllerNumber &&
                        deviceContext.controllerNumber == controllerNumber &&
                        deviceContext.hasRgbLed
                ) {
                    // Convert the RGB components into the integer value that LightState uses
                    deviceContext.ledArgbValue =
                        OPAQUE_ALPHA or
                            ((r.toInt() shl RED_SHIFT) and RED_MASK) or
                            ((g.toInt() shl GREEN_SHIFT) and GREEN_MASK) or
                            (b.toInt() and BLUE_MASK)

                    backgroundThreadHandler.removeCallbacks(deviceContext.setLedStateRunnable)
                    backgroundThreadHandler.post(deviceContext.setLedStateRunnable)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    fun apply(context: InputDeviceContext) {
        val lightState = LightState.Builder().setColor(context.ledArgbValue).build()

        // Set the RGB value for each RGB-controllable LED on the device
        var hasRgbLight = false
        val lightsRequestBuilder = LightsRequest.Builder()
        for (light in checkNotNull(context.inputDevice).lightsManager.lights) {
            if (light.hasRgbControl()) {
                lightsRequestBuilder.addLight(light, lightState)
                hasRgbLight = true
            }
        }

        if (hasRgbLight) {
            // Create a new light session if one doesn't already exist
            if (context.lightsSession == null) {
                context.lightsSession =
                    checkNotNull(context.inputDevice).lightsManager.openSession()
            }

            // Apply the LED changes
            checkNotNull(context.lightsSession).requestLights(lightsRequestBuilder.build())
        }
    }

    fun close(context: InputDeviceContext) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val session = context.lightsSession
            if (session != null) {
                try {
                    session.close()
                    // The close of a lights session is a binder call.
                    // Kept (BORE-181): it throws whatever the input service raises.
                } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
                    LimeLog.warning("Error closing LightsSession: ${e.message}")
                }
            }
        }
    }
}
