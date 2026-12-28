package io.github.magalz.borealis.stream.game.session

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.UsbDriverLink
import com.limelight.binding.input.ControllerHandler
import com.limelight.binding.input.driver.UsbDriverService
import io.github.magalz.borealis.stream.game.GameTestBase
import io.github.magalz.borealis.stream.game.serviceMessagesPending
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.shadows.ShadowLooper

/**
 * The service connects on the main thread while the first frame is reported on the render thread.
 * Each side writes what the other one reads and then reads what the other one writes, so at least
 * one of them sees both and tells the service that the picture is up.
 */
internal class GameUsbFlagOrderTest : GameTestBase() {
    /** The turn that [spin] is at; volatile so that the loop is not optimised away. */
    @Volatile private var sink = 0

    private fun spin(turns: Int) {
        for (turn in 0 until turns) sink = turn
    }

    @Test
    fun `no round of a connection and a first frame at the same time leaves the service untold`() {
        rig.create()
        val handler = rig.field<ControllerHandler>("controllerHandler")
        val service = rig.usbDriverService()
        val component = ComponentName(rig.application, UsbDriverService::class.java)
        val binder = service.onBind(Intent())
        // The number of the round that the service side reached, and the last that the frame ran.
        val serviceAt = AtomicInteger()
        val frameDone = AtomicInteger()
        var next: UsbDriverLink? = null

        val frames = thread {
            for (round in 1..ROUNDS) {
                while (serviceAt.get() < round) Thread.yield()
                spin(maxOf(0, offsetOf(round)))
                checkNotNull(next).onFirstFrame()
                frameDone.set(round)
            }
        }
        var toldByBoth = 0
        try {
            for (round in 1..ROUNDS) {
                // The pads are asked for when the service connects, before it keeps the binder:
                // here the two sides start, a few turns apart.
                val link =
                    UsbDriverLink(
                        rig.game,
                        {
                            serviceAt.set(round)
                            spin(maxOf(0, -offsetOf(round)))
                            handler
                        },
                        rig.game,
                    )
                next = link
                rig.put("usbDriver", link)
                rig.field<ServiceConnection>("usbDriverServiceConnection")
                    .onServiceConnected(component, binder)
                while (frameDone.get() < round) {
                    check(frames.isAlive) { "the frame side died" }
                    Thread.yield()
                }

                val told = serviceMessagesPending()
                assertWithMessage("told in round $round").that(told).isAtLeast(1)
                if (told == 2) toldByBoth++
                ShadowLooper.idleMainLooper()
            }
        } finally {
            serviceAt.set(ROUNDS)
            frames.join()
        }

        // A round in which both sides saw each other shows that the two ran over each other. A run
        // without one proves nothing.
        assumeTrue("no round had the two sides run over each other", toldByBoth > 0)
    }

    /** How many turns the frame side starts after the service side; negative: before it. */
    private fun offsetOf(round: Int): Int = round % (2 * MAX_OFFSET) - MAX_OFFSET

    private companion object {
        const val ROUNDS = 100_000
        const val MAX_OFFSET = 200
    }
}
