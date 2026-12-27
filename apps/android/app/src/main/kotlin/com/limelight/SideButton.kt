package com.limelight

import android.view.View
import com.limelight.nvstream.NvConnection

// BOREALIS: a side button of the mouse, Back or Forward (stream). The PC never sees a press
// that may be half of the chord that opens the menu. A press that comes up within
// SIDE_PULSE_MS is a pulse (the side buttons of the Logi M650 send nothing else): it goes to
// the PC when SIDE_CHORD_MS have passed since the press, unless the other button joined it by
// then. A longer press goes on as before: Back is X1, sent when the button comes up (it may be
// held to open the menu), and Forward is X2, pressed once the press is no pulse and released
// when it comes up. With the setting off, Back is the right button of the mouse, and Forward
// goes nowhere.
internal class SideButton(
    private val conn: () -> NvConnection,
    private val decorView: View,
    private val navHost: Byte,
    private val plainHost: Byte?,
    private val navSentOnRelease: Boolean,
) {
    private var phase = SidePhase.IDLE
    private var host: Byte? = null
    private var sentOnRelease = false
    private var windowOpen = false

    // When the press went down, for the length of the next release
    var pressedAt = 0L
        private set

    // Whether a press of this button can still be joined by the other button
    val armed: Boolean
        get() = windowOpen

    val isDown: Boolean
        get() = phase == SidePhase.PRESSED || phase == SidePhase.HELD || phase == SidePhase.EATEN

    // The press has lasted SIDE_PULSE_MS: no pulse
    private val settle = Runnable {
        phase = SidePhase.HELD
        if (!sentOnRelease) host?.let { conn().sendMouseButtonDown(it) }
    }

    // The window of the chord is over: a pulse that waited goes to the PC
    private val windowEnds = Runnable {
        windowOpen = false
        if (phase == SidePhase.PULSED) {
            phase = SidePhase.IDLE
            click()
        }
    }

    fun down(eventTime: Long, navButtons: Boolean) {
        if (phase == SidePhase.PULSED) {
            // An earlier pulse still waits: it goes now, and this is another press
            clearTimers()
            click()
        }
        host = if (navButtons) navHost else plainHost
        sentOnRelease = navButtons && navSentOnRelease
        pressedAt = eventTime
        phase = SidePhase.PRESSED
        windowOpen = true
        decorView.postDelayed(settle, SIDE_PULSE_MS)
        decorView.postDelayed(windowEnds, SIDE_CHORD_MS)
    }

    // [heldMs] is how long the button was down, from the times of the events
    fun up(heldMs: Long) {
        if (phase == SidePhase.PRESSED) {
            decorView.removeCallbacks(settle)
            if (heldMs < SIDE_PULSE_MS) {
                // A pulse: it waits for the window to end
                phase = SidePhase.PULSED
                return
            }
            // The task that settles the press has not run yet, but the press is no pulse
            settle.run()
        }
        if (phase == SidePhase.HELD) {
            if (sentOnRelease) click() else host?.let { conn().sendMouseButtonUp(it) }
        }
        if (phase != SidePhase.PULSED) {
            clearTimers()
            phase = SidePhase.IDLE
        }
    }

    // The other button joined this one: the chord takes this press, and the PC gets no more
    // of it than it has got
    fun eat() {
        release()
        clearTimers()
        phase = if (phase == SidePhase.PULSED) SidePhase.IDLE else SidePhase.EATEN
    }

    // This press is the second of the chord, which takes it
    fun joinChord() {
        phase = SidePhase.EATEN
    }

    fun cancel() {
        release()
        clearTimers()
        phase = SidePhase.IDLE
    }

    // The PC has the press of this button down: let it go
    private fun release() {
        if (phase == SidePhase.HELD && !sentOnRelease) {
            host?.let { conn().sendMouseButtonUp(it) }
        }
    }

    private fun click() {
        host?.let {
            conn().sendMouseButtonDown(it)
            conn().sendMouseButtonUp(it)
        }
    }

    private fun clearTimers() {
        decorView.removeCallbacks(settle)
        decorView.removeCallbacks(windowEnds)
        windowOpen = false
    }

    private companion object {
        // A side button that comes up within SIDE_PULSE_MS is a pulse. Back and Forward within
        // SIDE_CHORD_MS of each other open the menu, and a pulse waits that long.
        const val SIDE_PULSE_MS = 25L
        const val SIDE_CHORD_MS = 250L
    }
}

// BOREALIS: where a side button of the mouse is: up, down for less than SIDE_PULSE_MS, down longer,
// up again within that time and waiting for the other button, or taken by the chord (stream)
private enum class SidePhase {
    IDLE,
    PRESSED,
    HELD,
    PULSED,
    EATEN,
}
