package io.github.magalz.borealis.stream.game.motion

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.limelight.binding.input.virtual_controller.VirtualController
import io.github.magalz.borealis.stream.game.GameRig
import io.github.magalz.borealis.stream.game.keys.chord
import io.github.magalz.borealis.stream.game.keys.idle
import org.robolectric.util.ReflectionHelpers

/** The chord Ctrl+Alt+Shift+Z takes effect this long after its keys. */
private const val TOGGLE_GRAB_MS = 250L

/** The down time of the gesture that goes on: each ACTION_DOWN starts a gesture with its own. */
internal class Gesture {
    private var downTime = 0L

    fun downTime(action: Int): Long {
        if (action == MotionEvent.ACTION_DOWN) downTime++
        return downTime
    }
}

/** The chord that lets the input go, and the next time takes it back. */
internal fun GameRig.toggleGrab() {
    chord(KeyEvent.KEYCODE_Z)
    idle(TOGGLE_GRAB_MS)
}

/** A tap on the configure button of the on-screen pad, which goes to its next mode. */
internal fun GameRig.configurePad() {
    val pad = checkNotNull(field<VirtualController?>("virtualController"))
    ReflectionHelpers.getField<View>(pad, "buttonConfigure").performClick()
}

/** The mouse button events that reached the host, in order. */
internal fun buttons(): List<Sent> = sent().filter { it.name == "sendMouseButton" }
