package com.limelight

import android.app.Activity
import android.content.ComponentName
import android.os.Build
import com.limelight.binding.input.capture.InputCaptureProvider
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.ChromeMode

internal class InputGrab(
    private val activity: Activity,
    private val capture: () -> InputCaptureProvider,
    private val mouse: MouseInput,
    private val chromeMode: () -> ChromeMode,
    private val releaseHeld: () -> Unit,
) {
    var grabbedInput = true
        private set

    // BOREALIS: whether the input was grabbed when the chrome took it
    var grabbedBeforeCapture = true
        private set

    private var cursorVisible = false

    private fun setMetaKeyCaptureState(enabled: Boolean) {
        // Android has native keyboard capture support starting in API 36.1
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
        ) {
            val windowLayoutParams = activity.window.attributes
            windowLayoutParams.setKeyboardCaptureEnabled(enabled)
            activity.window.attributes = windowLayoutParams
        } else {
            // This uses custom APIs present on some Samsung devices to allow capture of
            // meta key events while streaming.
            try {
                val semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager")
                val getInstanceMethod = semWindowManager.getMethod("getInstance")
                val manager = getInstanceMethod.invoke(null)

                if (manager != null) {
                    val requestMetaKeyEventMethod =
                        semWindowManager.getDeclaredMethod(
                            "requestMetaKeyEvent",
                            ComponentName::class.java,
                            java.lang.Boolean.TYPE,
                        )
                    requestMetaKeyEventMethod.invoke(manager, activity.componentName, enabled)
                } else {
                    LimeLog.warning("SemWindowManager.getInstance() returned null")
                }
            } catch (ignored: ClassNotFoundException) {} catch (e: ReflectiveOperationException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.APP,
                    "Cannot change the capture of the meta keys.",
                    throwable = e,
                )
            }
        }
    }

    fun setInputGrabState(grab: Boolean) {
        // BOREALIS: no grab while the chrome is modal
        if (grab && chromeMode() == ChromeMode.MODAL) {
            return
        }

        // Grab/ungrab the mouse cursor
        if (grab) {
            capture().enableCapture()

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                capture().showCursor()
            }
        } else {
            capture().disableCapture()
            mouse.releaseMouseButtons()
            releaseHeld()
            mouse.releaseStylus()
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab)

        grabbedInput = grab
    }

    private val toggleGrab = Runnable { setInputGrabState(!grabbedInput) }

    fun noteBeforeCapture() {
        grabbedBeforeCapture = grabbedInput
    }

    fun toggleLater() {
        val h = activity.window.decorView.handler
        if (h != null) {
            h.postDelayed(toggleGrab, TOGGLE_GRAB_DELAY_MS)
        }
    }

    fun toggleCursor() {
        if (!grabbedInput) {
            capture().enableCapture()
            grabbedInput = true
        }
        cursorVisible = !cursorVisible
        if (cursorVisible) {
            capture().showCursor()
        } else {
            capture().hideCursor()
        }
    }

    private companion object {
        const val TOGGLE_GRAB_DELAY_MS = 250L
    }
}
