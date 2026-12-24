package io.github.magalz.borealis.connection

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.http.ComputerDetails
import io.github.magalz.borealis.crypto.TestIdentities
import io.github.magalz.borealis.crypto.providerOf
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.lines
import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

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

    private fun connectionTo(host: String, port: Int) =
        NvConnection(
            ApplicationProvider.getApplicationContext<Application>(),
            ComputerDetails.AddressTuple(host, port),
            port,
            "id",
            rig.config(),
            providerOf(TestIdentities.clientRsa),
            TestIdentities.hostRsa.certificate,
        )

    private fun resolve(connection: NvConnection): InetAddress =
        ReflectionHelpers.callInstanceMethod(connection, "resolveServerAddress")

    private fun refusedPort(): Int = ServerSocket(0).use { it.localPort }

    private val noAnswer =
        "WARN LAUNCH no address of the host answered, using the first " +
            "[(error, ConnectException)] null"

    private val tryingTheNext =
        "DEBUG LAUNCH could not resolve this address, trying the next " +
            "[(error, ConnectException)] null"

    @Test
    fun `an address that refuses the connection with no other is a warning and is still used`() {
        val address = resolve(connectionTo("127.0.0.1", refusedPort()))

        assertThat(address.hostAddress).isEqualTo("127.0.0.1")
        assertThat(records.lines(LogTag.LAUNCH)).containsExactly(noAnswer)
    }

    @Test
    fun `when every address refuses the last one is a warning and the first one is used`() {
        val addresses = InetAddress.getAllByName("localhost")
        assumeTrue(addresses.size == 2)

        val address = resolve(connectionTo("localhost", refusedPort()))

        assertThat(address).isEqualTo(addresses[0])
        assertThat(records.lines(LogTag.LAUNCH))
            .containsExactly(tryingTheNext, noAnswer)
            .inOrder()
    }

    @Test
    fun `after an address that refuses the connection the next one is used`() {
        val addresses = InetAddress.getAllByName("localhost")
        assumeTrue(addresses.size > 1)

        ServerSocket(0, 1, addresses[1]).use { server ->
            val address = resolve(connectionTo("localhost", server.localPort))

            assertThat(address).isEqualTo(addresses[1])
        }
        assertThat(records.lines(LogTag.LAUNCH)).containsExactly(tryingTheNext)
    }

    @Test
    fun `a server address that cannot be resolved is logged as a warning and gives no address`() {
        // A host with an unclosed bracket is no IP address and no name: no lookup is made for it.
        val address: InetAddress? =
            ReflectionHelpers.callInstanceMethod(
                connectionTo("[::1", 47989),
                "resolveServerAddressOrNull",
            )

        assertThat(address).isNull()
        assertThat(records.lines(LogTag.LAUNCH))
            .containsExactly(
                "WARN LAUNCH could not resolve the server address " +
                    "[(error, UnknownHostException)] null"
            )
    }
}
