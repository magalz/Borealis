package io.github.magalz.borealis.discovery

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.ComputerDetails.AddressTuple
import com.limelight.nvstream.wol.WakeOnLanSender
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.line
import io.github.magalz.borealis.testing.lines
import java.io.IOException
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

/**
 * The records of a wake: a DEBUG record for each send or name that fails, and one ERROR record when
 * nothing went out. They hold only the class of the exception, because its message holds the
 * address.
 */
class WakeOnLanLogTest {
    @get:Rule val records = RecordingLog()

    private fun details(address: String) =
        ComputerDetails().apply {
            macAddress = "02:00:5e:00:00:01"
            localAddress = AddressTuple(address, HTTP_PORT)
        }

    private fun failing(vararg ports: Int) = RecordingWolSocket { attempt ->
        if (attempt.port in ports) IOException("refused ${attempt.target}") else null
    }

    private fun wake(socket: RecordingWolSocket, address: String = "127.0.0.1") {
        WakeOnLanSender.sendWolPacket(details(address)) { socket }
    }

    private val failedSend =
        "DEBUG HOST could not send a Wake-on-LAN packet [(error, IOException)] null"

    @Test
    fun `a static port that fails is a debug record for each address, and the wake succeeds`() {
        wake(failing(STATIC_PORT))

        // The broadcast address and the address of the host.
        assertThat(records.lines(LogTag.HOST)).containsExactly(failedSend, failedSend)
    }

    @Test
    fun `a dynamic port that fails is a debug record for each address, and the wake succeeds`() {
        wake(failing(DYNAMIC_PORT))

        assertThat(records.lines(LogTag.HOST)).containsExactly(failedSend, failedSend)
    }

    @Test
    fun `when no packet goes out there is one error record and the failure reaches the caller`() {
        val socket = RecordingWolSocket { attempt -> IOException("refused ${attempt.target}") }

        val failure = assertThrows(IOException::class.java) { wake(socket) }

        assertThat(failure).hasMessageThat().contains("127.0.0.1")
        assertThat(records.records.filter { it.level == LogLevel.ERROR }.map { it.line() })
            .containsExactly("ERROR HOST Wake-on-LAN failed [(error, IOException)] null")
        assertThat(records.lines(LogTag.HOST).filter { it == failedSend }).hasSize(2 * PORTS)
    }

    @Test
    fun `an address that does not resolve is a debug record when the broadcast went out`() {
        wake(RecordingWolSocket(), "fe80::1%nonexistent0")

        assertThat(records.lines(LogTag.HOST))
            .containsExactly(
                "DEBUG HOST could not resolve a Wake-on-LAN address " +
                    "[(error, UnknownHostException)] null"
            )
    }

    private companion object {
        const val HTTP_PORT = 47_989
        const val STATIC_PORT = 9
        const val DYNAMIC_PORT = 48_010
        const val PORTS = 7
    }
}
