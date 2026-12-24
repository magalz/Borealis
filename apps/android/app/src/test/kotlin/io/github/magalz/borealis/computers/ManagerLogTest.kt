package io.github.magalz.borealis.computers

import com.google.common.truth.Truth.assertThat
import com.limelight.computers.ComputerManagerService.ApplistPoller
import com.limelight.nvstream.http.ComputerDetails
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.nvhttp.HostReply
import io.github.magalz.borealis.nvhttp.NvFakeHost
import io.github.magalz.borealis.testing.lines
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The records that the computer manager service writes for a failure that it handles: only the
 * class of the exception, because its message can hold an address.
 */
@RunWith(RobolectricTestRunner::class)
class ManagerLogTest {
    @get:Rule(order = 0) val records = RecordingLog()
    @get:Rule(order = 1) val rig = ManagerRule()

    /** A poller for a paired host whose answer to `/applist` is [reply], and that has started. */
    private fun polling(reply: HostReply): Pair<NvFakeHost, ComputerDetails> {
        val host = rig.reachable(UUID_1).also { it.answer("/applist", reply, "https") }
        val computer = paired(host, UUID_1)
        rig.start()
        val poller: ApplistPoller = rig.appListPoller(computer)
        poller.start()
        awaitUntil("the app list request") { host.appListRequests() > 0 }
        return host to computer
    }

    private fun awaitRecord(line: String) =
        awaitUntil("the record $line") { line in records.lines(LogTag.HOST) }

    @Test
    fun `an interrupted wait for discovery is logged and leaves the thread interrupted`() {
        rig.start()
        rig.disconnectDiscovery()
        val interrupted = AtomicBoolean(false)

        thread {
                Thread.currentThread().interrupt()
                rig.binder.waitForReady()
                interrupted.set(Thread.currentThread().isInterrupted)
            }
            .join(WAIT_MS)

        assertThat(interrupted.get()).isTrue()
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "DEBUG HOST Waiting for the discovery service was interrupted " +
                    "[(error, InterruptedException)] null"
            )
    }

    @Test
    fun `an app list request that the host refuses is a debug record of the poll`() {
        polling(HostReply.failure("500", "boom"))

        awaitRecord("DEBUG HOST app list poll failed [(error, HostHttpResponseException)] null")
    }

    @Test
    fun `an app list answer that is not a document is a debug record of the poll`() {
        polling(HostReply.xml(""))

        awaitRecord("DEBUG HOST app list poll failed [(error, XmlPullParserException)] null")
    }

    @Test
    fun `an app list that cannot be cached is logged and still kept on the computer`() {
        // A directory where the cache file goes: the file cannot be opened.
        check(rig.appListCache(UUID_1).mkdirs())
        val list = "<App><AppTitle>Desktop</AppTitle><ID>1</ID></App>"

        val (_, computer) = polling(HostReply.root(list))

        awaitUntil("the app list") { computer.rawAppList != null }
        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "WARN HOST could not write the app list cache " +
                    "[(error, FileNotFoundException)] null"
            )
        assertThat(computer.rawAppList).isEqualTo("""<root status_code="200">$list</root>""")
    }

    private companion object {
        const val UUID_1 = "00000000-0000-0000-0000-0000000000f1"
    }
}
