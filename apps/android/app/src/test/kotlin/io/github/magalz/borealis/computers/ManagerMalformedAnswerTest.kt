package io.github.magalz.borealis.computers

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.limelight.nvstream.http.ComputerDetails
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.nvhttp.HostReply
import io.github.magalz.borealis.nvhttp.UNREADABLE_RETRY_AFTER
import io.github.magalz.borealis.testing.lines
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val UUID_1 = "00000000-0000-0000-0000-0000000000f2"
private const val ANSWER_WAIT_MS = 15_000L
private const val FAILED_POLL =
    "DEBUG HOST poll of a PC failed [(error, MalformedAnswerException)] null"

/**
 * A poll of a device whose answer cannot be read: it is no answer, the poll ends, and nothing is
 * left for Android to end the app with.
 */
@RunWith(RobolectricTestRunner::class)
class ManagerMalformedAnswerTest {
    @get:Rule(order = 0) val records = RecordingLog()
    @get:Rule(order = 1) val rig = ManagerRule()

    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    @Before
    fun recordUncaughtExceptions() {
        previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> uncaught += error }
    }

    @After
    fun restoreHandler() {
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
    }

    private fun good() = hostInfo(UUID_1)

    private val unreadable =
        mapOf(
            "HttpsPort" to { good().replace("<HttpsPort>47984<", "<HttpsPort>https<") },
            "ExternalPort" to
                {
                    good().replace("<mac>", "<ExternalPort>none</ExternalPort><mac>")
                },
            "currentgame" to
                {
                    good()
                        .replace("<currentgame>0<", "<currentgame>x<")
                        .replace("SERVER_FREE", "SERVER_BUSY")
                },
            "status_code" to { good().replace("status_code=\"200\"", "status_code=\"ok\"") },
        )

    /** The verdict of [add], which must come: the poll waits for every thread that it started. */
    private fun verdictOf(details: ComputerDetails): Boolean? {
        val verdict = AtomicReference<Boolean?>()
        val add = thread {
            try {
                verdict.set(rig.binder.addComputerBlocking(details))
            } catch (ignored: InterruptedException) {
                // The test gives up on a poll that never ends.
            }
        }
        add.join(ANSWER_WAIT_MS)
        add.interrupt()
        add.join(ANSWER_WAIT_MS)
        return verdict.get()
    }

    private fun failedPolls() = records.lines(LogTag.HOST).filter { "poll of a PC" in it }

    @Test
    fun `a value that cannot be read is no answer, and one record with the class of the error`() {
        rig.start()

        for ((field, info) in unreadable) {
            records.records.clear()
            val host = rig.host(info())

            val verdict = verdictOf(saved(UUID_1, manual = host.address))

            assertWithMessage("$field: uncaught").that(uncaught).isEmpty()
            assertWithMessage("$field: verdict").that(verdict).isFalse()
            assertWithMessage("$field: records").that(failedPolls()).containsExactly(FAILED_POLL)
            awaitUntil("the poll threads to end") { liveThreads(PARALLEL_THREAD).isEmpty() }
        }
    }

    @Test
    fun `a header that the HTTP client cannot read is no answer too`() {
        rig.start()
        val host = rig.host()
        host.answer("/serverinfo", HostReply.raw(UNREADABLE_RETRY_AFTER))

        val verdict = verdictOf(saved(UUID_1, manual = host.address))

        assertThat(uncaught).isEmpty()
        assertThat(verdict).isFalse()
        assertThat(failedPolls()).containsExactly(FAILED_POLL)
    }

    @Test
    fun `another address of the same PC that answers shows the PC online`() {
        rig.start()
        val bad = rig.host(good().replace("status_code=\"200\"", "status_code=\"ok\""))
        val good = rig.host(good())
        val details = saved(UUID_1, manual = good.address).also { it.localAddress = bad.address }

        val verdict = verdictOf(details)

        assertThat(uncaught).isEmpty()
        assertThat(verdict).isTrue()
        assertThat(details.state).isEqualTo(ComputerDetails.State.ONLINE)
        assertThat(details.activeAddress).isEqualTo(good.address)
    }

    @Test
    fun `a PC that cannot be reached leaves no record of the poll`() {
        rig.start()

        val verdict = verdictOf(saved(UUID_1, manual = rig.gone()))

        assertThat(verdict).isFalse()
        assertThat(failedPolls()).isEmpty()
    }
}
