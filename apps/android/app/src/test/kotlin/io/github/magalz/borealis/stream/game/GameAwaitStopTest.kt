package io.github.magalz.borealis.stream.game

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.computers.awaitUntil
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Test

/** The wait of the rig for the thread that stops the connection, see `GameRig.awaitStop`. */
internal class GameAwaitStopTest : GameTestBase() {
    @Test
    fun `the thread that stops the connection has a fixed name`() {
        rig.streaming()

        holdingTheBridge {
            rig.game.stopConnectionThen {}

            val stopping =
                Thread.getAllStackTraces().keys.filter { found ->
                    found.name == "Borealis stream stop" && found.isAlive
                }
            assertThat(stopping).hasSize(1)
        }
    }

    @Test
    fun `the wait does not end before a stop that is held`() {
        rig.streaming()
        val returned = CountDownLatch(1)

        holdingTheBridge {
            rig.game.stopConnectionThen {}
            val waiter = thread {
                rig.awaitStop()
                returned.countDown()
            }

            awaitUntil("the waiter to block or to end") { !waiter.isAlive || waiter.isJoining() }
            assertThat(waiter.isAlive).isTrue()
            assertThat(ShadowRecordingBridge.named("stopConnection")).isEmpty()
        }

        assertThat(returned.await(WAIT_MS, TimeUnit.MILLISECONDS)).isTrue()
        assertThat(ShadowRecordingBridge.named("stopConnection")).hasSize(1)
    }

    @Test
    fun `the wait ends at once when no stop runs`() {
        rig.streaming()

        holdingTheBridge { holder ->
            rig.awaitStop()

            assertThat(holder.isAlive).isTrue()
        }
    }

    /**
     * Runs [block] while another thread holds the monitor of the bridge, which a stop waits for.
     */
    private fun holdingTheBridge(block: (holder: Thread) -> Unit) {
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = thread {
            synchronized(MoonBridge::class.java) {
                held.countDown()
                release.await(WAIT_MS, TimeUnit.MILLISECONDS)
            }
        }
        try {
            assertThat(held.await(WAIT_MS, TimeUnit.MILLISECONDS)).isTrue()
            block(holder)
        } finally {
            release.countDown()
            holder.join(WAIT_MS)
        }
    }

    private fun Thread.isJoining(): Boolean =
        state == Thread.State.TIMED_WAITING && stackTrace.any { it.methodName == "join" }

    private companion object {
        const val WAIT_MS = 30_000L
    }
}
