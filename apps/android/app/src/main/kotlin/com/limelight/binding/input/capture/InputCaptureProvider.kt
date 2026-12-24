package com.limelight.binding.input.capture

import android.view.MotionEvent

// Kept (BORE-181): InputJavaVisibleApiTest pins the abstract base and its protected fields.
@Suppress("AbstractClassCanBeConcreteClass")
abstract class InputCaptureProvider {
    @JvmField protected var isCapturing = false

    @JvmField protected var isCursorVisible = false

    open fun enableCapture() {
        isCapturing = true
        hideCursor()
    }

    open fun disableCapture() {
        isCapturing = false
        showCursor()
    }

    open fun destroy() {}

    open fun isCapturingActive(): Boolean {
        return isCapturing
    }

    open fun showCursor() {
        isCursorVisible = true
    }

    open fun hideCursor() {
        isCursorVisible = false
    }

    open fun eventHasRelativeMouseAxes(event: MotionEvent): Boolean {
        return false
    }

    open fun getRelativeAxisX(event: MotionEvent): Float {
        return 0f
    }

    open fun getRelativeAxisY(event: MotionEvent): Float {
        return 0f
    }

    open fun onWindowFocusChanged(focusActive: Boolean) {}
}
