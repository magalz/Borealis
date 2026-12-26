package io.github.magalz.borealis.computers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.computers.ExternalAddress
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.ComputerDetails.AddressTuple
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What the service does with a new host whose address no longer resolves by the time that its
 * external address is looked for: the host is kept as it is, and nothing fails.
 */
@RunWith(RobolectricTestRunner::class)
class ExternalAddressTest {
    @Test
    fun `a host whose address does not resolve is left without an external address`() {
        val details =
            ComputerDetails().also { it.activeAddress = AddressTuple(UNRESOLVABLE, 47989) }

        ExternalAddress(ApplicationProvider.getApplicationContext<Context>())
            .populateExternalAddressOfSiteLocalHost(details)

        assertThat(details.remoteAddress).isNull()
    }

    private companion object {
        // An IPv6 text without its closing bracket is refused before any DNS request.
        const val UNRESOLVABLE = "[::1"
    }
}
