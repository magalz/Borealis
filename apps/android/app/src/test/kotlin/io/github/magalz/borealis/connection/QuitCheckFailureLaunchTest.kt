package io.github.magalz.borealis.connection

import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.host.launch.ConflictChoice
import io.github.magalz.borealis.nvhttp.HostReply
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Quit and relaunch, when the host accepted the cancel and the check after it (`/serverinfo`) fails
 * at the network level: the quit is done, so the launch goes on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    shadows =
        [
            ShadowRecordingBridge::class,
            ShadowMonkeyActivityManager::class,
            ShadowLoadedNativeLibrary::class,
            ShadowHostRules::class,
        ]
)
class QuitCheckFailureLaunchTest {
    @get:Rule val rig = ConnectionRig()

    private val listener
        get() = rig.listener

    /** Answers every `/serverinfo` between the `/cancel` and the `/launch` with [reply]. */
    private fun failTheCheckAfterTheCancel(reply: HostReply) {
        val script = rig.host.handler
        val failing = AtomicBoolean(false)
        rig.host.handler = { request ->
            when {
                request.path == "/serverinfo" && failing.get() -> reply
                else ->
                    script(request).also {
                        when (request.path) {
                            "/cancel" -> failing.set(true)
                            "/launch" -> failing.set(false)
                        }
                    }
            }
        }
    }

    private fun steps(): List<String> = rig.paths().filter { it != "/serverinfo" }

    @Test
    fun `a check that times out after an accepted cancel does not stop the launch`() {
        rig.script.running(OTHER_ID)
        failTheCheckAfterTheCancel(HostReply.HOLD)
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        rig.start(rig.connection())
        ShadowRecordingBridge.await("startConnection")
        listener.awaitEnded()

        assertThat(steps()).containsExactly("/applist", "/cancel", "/launch").inOrder()
        assertThat(rig.request("/launch").value("appid")).isEqualTo("$DESKTOP_ID")
        assertThat(listener.events.drop(2))
            .containsExactly("launchStarting resume=false", "stageComplete $DESKTOP_NAME")
            .inOrder()
    }

    @Test
    fun `a launch that the host refuses after a failed check reports the launch error`() {
        rig.script.running(OTHER_ID)
        failTheCheckAfterTheCancel(HostReply.raw(ByteArray(0)))
        rig.script.launchReplies += HostReply.failure("500", "boom")
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        rig.start(rig.connection())
        listener.await("stageFailed")
        listener.awaitEnded()

        assertThat(steps()).containsExactly("/applist", "/cancel", "/launch").inOrder()
        assertThat(listener.events.drop(2))
            .containsExactly("launchStarting resume=false", "stageFailed launch ports=0 error=500")
            .inOrder()
    }
}
