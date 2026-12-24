package com.limelight.binding.input.driver

// Kept (BORE-181): the interface is frozen: ControllerHandler and UsbDriverService implement it.
@Suppress("LongParameterList")
interface UsbDriverListener {
    fun reportControllerState(
        controllerId: Int,
        buttonFlags: Int,
        leftStickX: Float,
        leftStickY: Float,
        rightStickX: Float,
        rightStickY: Float,
        leftTrigger: Float,
        rightTrigger: Float,
    )

    fun deviceRemoved(controller: AbstractController)

    fun deviceAdded(controller: AbstractController)
}
