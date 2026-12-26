package io.github.magalz.borealis.connection

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.http.NvApp
import io.github.magalz.borealis.host.failure.CauseKind
import io.github.magalz.borealis.host.launch.ConflictChoice
import io.github.magalz.borealis.nvhttp.HostReply
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Another app runs on the host: the connection waits for it to end, then asks the listener what to
 * do: Join (`/resume` it), Quit and relaunch, or Cancel. A prompt takes about three seconds, the
 * time that the connection reads `/serverinfo` again before it asks.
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
class StartConflictTest {
    @get:Rule val rig = ConnectionRig()

    private val listener
        get() = rig.listener

    private val conflict =
        "launchConflict running=$OTHER_ID/$OTHER_NAME requested=$DESKTOP_ID/$DESKTOP_NAME"

    /** The requests that are no `/serverinfo`, which the connection reads again and again. */
    private fun steps(): List<String> = rig.paths().filter { it != "/serverinfo" }

    private fun startAndConnect() {
        rig.start(rig.connection())
        ShadowRecordingBridge.await("startConnection")
        listener.awaitEnded()
    }

    private fun startAndFail() {
        rig.start(rig.connection())
        listener.await("stageFailed")
        listener.awaitEnded()
    }

    private fun raceWithOtherApp(reply: HostReply = RACE) {
        rig.script.launchReplies += reply
        rig.script.onLaunch = {
            if (rig.script.launchReplies.isNotEmpty()) rig.script.running(OTHER_ID)
        }
    }

    @Test
    fun `another app that keeps running is asked about, with its name and the name of the requested app`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = ConflictChoice.JOIN

        startAndConnect()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                conflict,
                "launchStarting resume=true",
                "stageComplete $DESKTOP_NAME",
            )
            .inOrder()
        assertThat(rig.paths().count { it == "/serverinfo" }).isGreaterThan(1)
    }

    @Test
    fun `join resumes the app that runs, by its id`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = ConflictChoice.JOIN

        startAndConnect()

        assertThat(steps()).containsExactly("/applist", "/resume").inOrder()
        assertThat(rig.request("/resume").value("appid")).isEqualTo("$OTHER_ID")
    }

    @Test
    fun `an app that was looked up by name is asked about with the id that was found`() {
        rig.script.running(OTHER_ID)
        val config = rig.config {
            setApp(NvApp(DESKTOP_NAME))
        }

        rig.start(rig.connection(config))
        listener.await("launchConflict")
        listener.awaitEnded()

        assertThat(listener.events)
            .containsExactly("stageStarting $DESKTOP_NAME", conflict)
            .inOrder()
    }

    /**
     * A join of the app that the start asked for, found by its name, is a resume of that app: a
     * failed handshake right after it is a collision with another device, and restarts the start.
     */
    @Test
    fun `a join of an app that was looked up by name restarts the start after a failed handshake`() {
        rig.script.running(DESKTOP_ID)
        listener.conflictChoice = ConflictChoice.JOIN
        ShadowRecordingBridge.onStartConnection = {
            if (ShadowRecordingBridge.named("startConnection").size == 1) {
                checkNotNull(ShadowRecordingBridge.listener)
                    .stageFailed(
                        ShadowRecordingBridge.getStageName(ShadowRecordingBridge.RTSP_STAGE),
                        RTSP_PORTS,
                        -1,
                    )
                -1
            } else {
                0
            }
        }
        val config = rig.config {
            setApp(NvApp(DESKTOP_NAME))
        }

        rig.start(rig.connection(config))
        awaitRestartOrFailure()

        assertThat(ShadowRecordingBridge.named("startConnection")).hasSize(2)
        assertThat(listener.events("stageFailed")).isEmpty()
    }

    /**
     * Waits until the start failed, or came through twice (a restart), and its threads ended. The
     * restart goes on in a new thread, which [RecordingListener.awaitEnded] also waits for.
     */
    private fun awaitRestartOrFailure() {
        val limit = System.currentTimeMillis() + WAIT_MS
        while (
            listener.events("stageFailed").isEmpty() && listener.events("stageComplete").size < 2
        ) {
            check(System.currentTimeMillis() < limit) {
                "Timed out waiting for a failure or a restart; events: ${listener.events}"
            }
            Thread.sleep(POLL_MS)
        }
        listener.awaitEnded()
    }

    @Test
    fun `quit and relaunch ends the app that runs, then launches the app that was asked for`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndConnect()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                conflict,
                "launchStarting resume=false",
                "stageComplete $DESKTOP_NAME",
            )
            .inOrder()
        assertThat(steps()).containsExactly("/applist", "/cancel", "/launch").inOrder()
        assertThat(rig.request("/launch").value("appid")).isEqualTo("$DESKTOP_ID")
    }

    @Test
    fun `cancel ends the start without a word, and nothing is asked of the host`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = ConflictChoice.CANCEL
        val connection = rig.connection()

        rig.start(connection)
        listener.await("launchConflict")
        listener.awaitEnded()

        assertThat(listener.events)
            .containsExactly("stageStarting $DESKTOP_NAME", conflict)
            .inOrder()
        assertThat(steps()).containsExactly("/applist")
        assertThat(ShadowRecordingBridge.calls).isEmpty()
        assertThat(connection.endedByResumeCollision()).isFalse()
        assertThat(connection.lastFailureCause()).isEqualTo(CauseKind.NONE)
    }

    @Test
    fun `a start that is cancelled while it waits for the answer ends without a word`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = null
        val connection = rig.connection()

        rig.start(connection)
        listener.await("launchConflict")
        connection.cancelLaunch()
        listener.awaitEnded()

        assertThat(listener.events)
            .containsExactly("stageStarting $DESKTOP_NAME", conflict)
            .inOrder()
        assertThat(steps()).containsExactly("/applist")
    }

    /**
     * The user leaves while the question is open, and the answer that comes with it is Quit: the
     * app of the host (maybe the one of another device) is not ended for a stream that nobody
     * watches.
     */
    @Test
    fun `a leave while the question is answered with quit ends the start without a quit`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH
        val connection = rig.connection()
        listener.onEvent = { if (it.startsWith("launchConflict")) connection.cancelLaunch() }

        rig.start(connection)
        listener.await("launchConflict")
        listener.awaitEnded()

        assertThat(steps()).containsExactly("/applist")
        assertThat(listener.events)
            .containsExactly("stageStarting $DESKTOP_NAME", conflict)
            .inOrder()
    }

    /**
     * The user leaves while the host ends the app that runs: the launch that follows is not made,
     * and the listener is not told that it starts.
     */
    @Test
    fun `a leave while the quit goes on starts no launch`() {
        rig.script.running(OTHER_ID)
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH
        val connection = rig.connection()
        val answer = rig.host.handler
        rig.host.handler = { request ->
            if (request.path == "/cancel") connection.cancelLaunch()
            answer(request)
        }

        rig.start(connection)
        listener.await("launchConflict")
        listener.awaitEnded()

        assertThat(steps()).containsExactly("/applist", "/cancel").inOrder()
        assertThat(listener.events)
            .containsExactly("stageStarting $DESKTOP_NAME", conflict)
            .inOrder()
    }

    @Test
    fun `an app that ends while the connection waits is no conflict, and the app is launched`() {
        rig.script.running(OTHER_ID)
        rig.script.onServerInfo = { count ->
            if (count >= 2) {
                rig.script.state = HostScript.FREE
                rig.script.currentGame = 0
            }
        }

        startAndConnect()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "launchStarting resume=false",
                "stageComplete $DESKTOP_NAME",
            )
            .inOrder()
        assertThat(rig.paths()).containsExactly("/serverinfo", "/serverinfo", "/launch").inOrder()
    }

    @Test
    fun `a join that the host does not take says so, and fails at the resume step`() {
        rig.script.running(OTHER_ID)
        rig.script.resumeReplies += HostReply.root("<resume>0</resume>")
        listener.conflictChoice = ConflictChoice.JOIN

        startAndFail()

        assertThat(listener.events.drop(2))
            .containsExactly(
                "launchStarting resume=true",
                "message Failed to resume existing session",
                "stageFailed resume ports=0 error=0",
            )
            .inOrder()
    }

    @Test
    fun `a join of a session that another device started says so`() {
        rig.script.running(OTHER_ID)
        rig.script.resumeReplies += HostReply.failure("470", "denied")
        listener.conflictChoice = ConflictChoice.JOIN

        startAndFail()

        assertThat(listener.events.drop(3))
            .containsExactly(
                "message This session wasn't started by this device, so it cannot be resumed. " +
                    "End streaming on the original device or the PC itself and try again. " +
                    "(Error code: 470)",
                "stageFailed resume ports=0 error=0",
            )
            .inOrder()
    }

    @Test
    fun `a join with no running app to resume launches the app instead`() {
        rig.script.running(OTHER_ID)
        rig.script.resumeReplies += HostReply.failure("503", "No running app to resume")
        listener.conflictChoice = ConflictChoice.JOIN

        startAndConnect()

        assertThat(listener.events.drop(2))
            .containsExactly(
                "launchStarting resume=true",
                "launchStarting resume=false",
                "stageComplete $DESKTOP_NAME",
            )
            .inOrder()
        assertThat(steps()).containsExactly("/applist", "/resume", "/launch").inOrder()
    }

    @Test
    fun `a quit that the host does not take says so, and fails at the quit step`() {
        rig.script.running(OTHER_ID)
        rig.script.cancelReplies += HostReply.root("<cancel>0</cancel>")
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndFail()

        assertThat(listener.events.drop(2))
            .containsExactly(
                "message Failed to quit previous session! You must quit it manually",
                "stageFailed quit ports=0 error=0",
            )
            .inOrder()
        assertThat(rig.paths()).doesNotContain("/launch")
    }

    @Test
    fun `a quit of a session that another device started says so`() {
        rig.script.running(OTHER_ID)
        // The host says yes, and still runs the app: it is another device's session.
        rig.script.cancelReplies += HostReply.root("<cancel>1</cancel>")
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndFail()

        assertThat(listener.events.drop(2))
            .containsExactly(
                "message This session wasn't started by this device, so it cannot be quit. End " +
                    "streaming on the original device or the PC itself. (Error code: 599)",
                "stageFailed quit ports=0 error=0",
            )
            .inOrder()
        assertThat(rig.paths()).doesNotContain("/launch")
    }

    /**
     * The quit request itself fails, not only its answer: the step is the quit whatever the failure
     * is, so a change to `quitAndLaunch` must set it before the request is sent.
     */
    @Test
    fun `a quit that the host refuses with a status fails at the quit step with that status`() {
        rig.script.running(OTHER_ID)
        rig.script.cancelReplies += HostReply.failure("500", "boom")
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndFail()

        assertThat(listener.events.drop(2))
            .containsExactly("stageFailed quit ports=0 error=500")
            .inOrder()
        assertThat(rig.paths()).doesNotContain("/launch")
    }

    @Test
    fun `a quit that the host answers with a broken XML fails at the quit step with the two ports of the pairing`() {
        rig.script.running(OTHER_ID)
        rig.script.cancelReplies += HostReply.xml("""<root status_code="200"><cancel>""")
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndFail()

        assertThat(listener.events.drop(2))
            .containsExactly("stageFailed quit ports=3 error=0")
            .inOrder()
        assertThat(rig.paths()).doesNotContain("/launch")
    }

    @Test
    fun `a quit that the host closes without an answer fails at the quit step with the two ports of the pairing`() {
        rig.script.running(OTHER_ID)
        rig.script.cancelReplies += HostReply.raw(ByteArray(0))
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndFail()

        assertThat(listener.events.drop(2))
            .containsExactly("stageFailed quit ports=3 error=0")
            .inOrder()
        assertThat(rig.paths()).doesNotContain("/launch")
    }

    @Test
    fun `a launch that the host refuses because an app runs is a conflict, and quit then launches`() {
        raceWithOtherApp()
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH

        startAndConnect()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "launchStarting resume=false",
                conflict,
                "launchStarting resume=false",
                "stageComplete $DESKTOP_NAME",
            )
            .inOrder()
        assertThat(steps()).containsExactly("/launch", "/applist", "/cancel", "/launch").inOrder()
    }

    @Test
    fun `a launch that is refused again after the answer fails like any other, without a second question`() {
        raceWithOtherApp()
        rig.script.launchReplies += RACE
        listener.conflictChoice = ConflictChoice.QUIT_AND_RELAUNCH
        val connection = rig.connection()

        rig.start(connection)
        listener.await("stageFailed")
        listener.awaitEnded()

        assertThat(listener.events.last()).isEqualTo("stageFailed launch ports=0 error=400")
        assertThat(listener.events("launchConflict")).hasSize(1)
        assertThat(connection.lastFailureCause()).isEqualTo(CauseKind.HTTP)
        assertThat(connection.lastHttpCode()).isEqualTo(400)
    }

    @Test
    fun `a launch that is refused because an app runs ends without a word when the user cancels`() {
        raceWithOtherApp()
        listener.conflictChoice = ConflictChoice.CANCEL

        rig.start(rig.connection())
        listener.await("launchConflict")
        listener.awaitEnded()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "launchStarting resume=false",
                conflict,
            )
            .inOrder()
    }

    @Test
    fun `a launch that is refused because an app ran, and it has ended, is launched again without a question`() {
        raceWithOtherApp()
        rig.script.onServerInfo = { count ->
            if (count >= 2) {
                rig.script.state = HostScript.FREE
                rig.script.currentGame = 0
            }
        }

        startAndConnect()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "launchStarting resume=false",
                "launchStarting resume=false",
                "stageComplete $DESKTOP_NAME",
            )
            .inOrder()
        assertThat(rig.paths().count { it == "/launch" }).isEqualTo(2)
    }

    @Test
    fun `another app that is not in the app list is asked about without a name`() {
        rig.script.running(OTHER_ID)
        rig.script.apps = mapOf(DESKTOP_ID to DESKTOP_NAME)

        rig.start(rig.connection())
        listener.await("launchConflict")
        listener.awaitEnded()

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "launchConflict running=$OTHER_ID/null requested=$DESKTOP_ID/$DESKTOP_NAME",
            )
            .inOrder()
    }

    private companion object {
        val RACE: HostReply = HostReply.failure("400", "An app is already running on this host")
        const val RTSP_PORTS = 5
        const val WAIT_MS = 30_000L
        const val POLL_MS = 10L
    }
}
