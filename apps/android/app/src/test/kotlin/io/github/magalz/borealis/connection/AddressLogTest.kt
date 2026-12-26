package io.github.magalz.borealis.connection

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.ConnectionContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.ServerConnectionType
import com.limelight.nvstream.http.ComputerDetails
import io.github.magalz.borealis.crypto.TestIdentities
import io.github.magalz.borealis.crypto.providerOf
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.lines
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The records of the address resolution of a connection, called directly: only the class of the
 * exception, because its message holds the address.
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
class AddressLogTest {
    @get:Rule val rig = ConnectionRig()
    @get:Rule val records = RecordingLog()

    private fun connectionTo(host: String, port: Int, httpsPort: Int = port) =
        NvConnection(
            ApplicationProvider.getApplicationContext<Application>(),
            ComputerDetails.AddressTuple(host, port),
            httpsPort,
            rig.config(),
            providerOf(TestIdentities.clientRsa),
            TestIdentities.hostRsa.certificate,
        )

    private fun resolve(connection: NvConnection): InetAddress =
        connection.callDetection("resolveServerAddress")

    private fun refusedPort(): Int = ServerSocket(0).use { it.localPort }

    // Fixed addresses, so that no test depends on what a name resolves to on this machine.
    private val firstLoopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val secondLoopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 2))

    private fun firstOfTheTwo(port: Int): InetAddress =
        ServerConnectionType(ApplicationProvider.getApplicationContext(), ConnectionContext())
            .firstAnsweringAddress(arrayOf(firstLoopback, secondLoopback), port)

    private val noAnswer =
        "WARN LAUNCH no address of the host answered, using the first " +
            "[(error, ConnectException)] null"

    private val tryingTheNext =
        "DEBUG LAUNCH could not reach this address, trying the next " +
            "[(error, ConnectException)] null"

    @Test
    fun `an address that refuses the connection with no other is a warning and is still used`() {
        val address = resolve(connectionTo("127.0.0.1", refusedPort()))

        assertThat(address.hostAddress).isEqualTo("127.0.0.1")
        assertThat(records.lines(LogTag.LAUNCH)).containsExactly(noAnswer)
    }

    @Test
    fun `an address is tried on its own port, not on the HTTPS port`() {
        ServerSocket(0, 1, firstLoopback).use { server ->
            resolve(connectionTo("127.0.0.1", server.localPort, httpsPort = refusedPort()))
        }

        assertThat(records.lines(LogTag.LAUNCH)).isEmpty()
    }

    @Test
    fun `when every address refuses the last one is a warning and the first one is used`() {
        val address = firstOfTheTwo(refusedPort())

        assertThat(address).isEqualTo(firstLoopback)
        assertThat(records.lines(LogTag.LAUNCH)).containsExactly(tryingTheNext, noAnswer).inOrder()
    }

    @Test
    fun `after an address that refuses the connection the next one is used`() {
        ServerSocket(0, 1, secondLoopback).use { server ->
            val address = firstOfTheTwo(server.localPort)

            assertThat(address).isEqualTo(secondLoopback)
        }
        assertThat(records.lines(LogTag.LAUNCH)).containsExactly(tryingTheNext)
    }

    @Test
    fun `a server address that cannot be resolved is logged as a warning and gives no address`() {
        // A host with an unclosed bracket is no IP address and no name: no lookup is made for it.
        val address: InetAddress? =
            connectionTo("[::1", 47989).callDetection("resolveServerAddressOrNull")

        assertThat(address).isNull()
        assertThat(records.lines(LogTag.LAUNCH))
            .containsExactly(
                "WARN LAUNCH could not resolve the server address " +
                    "[(error, UnknownHostException)] null"
            )
    }
}
