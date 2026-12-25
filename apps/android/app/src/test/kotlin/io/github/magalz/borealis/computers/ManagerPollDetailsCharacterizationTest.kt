package io.github.magalz.borealis.computers

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.ComputerDetails.AddressTuple
import io.github.magalz.borealis.crypto.TestIdentities
import io.github.magalz.borealis.nvhttp.HostReply
import java.util.concurrent.CountDownLatch
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What a poll of the computer manager does that the listener and the saved list do not show: which
 * port and how much time each address gets, what becomes of the polls of the other addresses when
 * the poll is given up, and when the database is closed.
 *
 * Characterization: these tests pass on the code before the split of the service (BORE-215).
 */
@RunWith(RobolectricTestRunner::class)
class ManagerPollDetailsCharacterizationTest {
    @get:Rule val rig = ManagerRule()

    @Before
    fun resetPolls() {
        ShadowPolledNvHttp.reset()
    }

    /** A host that answers `/serverinfo` once [answerNow] is open. */
    private fun slowHost(answerNow: CountDownLatch) =
        rig.host().also { host ->
            host.handler = { _ ->
                answerNow.await()
                HostReply.xml(hostInfo(UUID_1))
            }
        }

    @Test
    fun `the HTTPS port of an online PC is used for an address with the port of the active one`() {
        val host = rig.host()
        host.serves(hostInfo(UUID_1, httpsPort = host.httpsPort, paired = true))
        val old = rig.gone()
        rig.start()
        // The PC was online at another port: only the new address can say which HTTPS port it has.
        val details =
            ComputerDetails().also {
                it.uuid = UUID_1
                it.state = ComputerDetails.State.ONLINE
                it.activeAddress = old
                it.httpsPort = old.port
                it.manualAddress = host.address
                it.serverCert = TestIdentities.hostRsa.certificate
            }

        assertThat(rig.binder.addComputerBlocking(details)).isTrue()

        // The first poll asks for the port over HTTP. The second is online at this address, so it
        // goes to the HTTPS port that the PC has said.
        assertThat(host.requests.map { it.scheme })
            .containsExactly("http", "https", "https")
            .inOrder()
    }

    @Test
    @Config(shadows = [ShadowPolledNvHttp::class])
    fun `only the active address of an online PC gets the time of a PC that is likely online`() {
        val active = rig.reachable(UUID_1)
        val other = rig.reachable(UUID_1)
        rig.start()
        val details =
            ComputerDetails().also {
                it.state = ComputerDetails.State.ONLINE
                it.activeAddress = active.address
                it.localAddress = active.address
                it.manualAddress = other.address
            }

        rig.binder.addComputerBlocking(details)

        fun polls(address: AddressTuple) =
            ShadowPolledNvHttp.polls.filter { "$address" in it.thread }.map { it.likelyOnline }
        // The poll of the other address is not waited for, so it may still be on its way.
        awaitUntil("a poll of each address") {
            polls(active.address).isNotEmpty() && polls(other.address).isNotEmpty()
        }
        assertThat(polls(active.address).distinct()).containsExactly(true)
        assertThat(polls(other.address).distinct()).containsExactly(false)
    }

    @Test
    @Config(shadows = [ShadowPolledNvHttp::class])
    fun `a PC that is not online gets no more time at the address it was active at`() {
        val host = rig.reachable(UUID_1)
        rig.start()
        val details =
            ComputerDetails().also {
                it.activeAddress = host.address
                it.manualAddress = host.address
            }

        rig.binder.addComputerBlocking(details)

        assertThat(ShadowPolledNvHttp.polls.first().likelyOnline).isFalse()
    }

    @Test
    fun `a poll that is given up interrupts the polls of all four addresses`() {
        val answerNow = rig.gate()
        val hosts = List(ADDRESSES) { slowHost(answerNow) }
        rig.seed(
            saved(UUID_1, "ONE-PC", manual = hosts[0].address).also {
                it.localAddress = hosts[1].address
                it.remoteAddress = hosts[2].address
                it.ipv6Address = hosts[3].address
            }
        )
        rig.start()
        rig.binder.startPolling(Updates())
        awaitUntil("a poll of every address in flight") {
            hosts.all { it.serverInfoRequests() > 0 }
        }
        val polls = liveThreads(PARALLEL_THREAD)
        assertThat(polls).hasSize(ADDRESSES)

        rig.binder.stopPolling()
        awaitUntil("the polling thread to end") { liveThreads(POLLING_THREAD).isEmpty() }

        // A read from a socket does not end at an interrupt: the thread keeps the interrupt.
        assertThat(polls.filter { it.isAlive && !it.isInterrupted }).isEmpty()
    }

    @Test
    fun `the database is closed when the last reference goes back, after a destroy during a poll`() {
        val answerNow = rig.gate()
        val host = slowHost(answerNow)
        rig.seed(saved(UUID_1, "ONE-PC", manual = host.address))
        rig.start()
        val database = rig.database()
        rig.binder.startPolling(Updates())
        awaitUntil("a poll in flight") { host.serverInfoRequests() > 0 }

        rig.destroy()

        assertThat(database.isOpen).isTrue()

        rig.binder.stopPolling()
        awaitUntil("the database to close") { !database.isOpen }
    }

    private companion object {
        const val UUID_1 = "00000000-0000-0000-0000-0000000000d1"
        const val ADDRESSES = 4
    }
}
