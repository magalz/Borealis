package io.github.magalz.borealis.crypto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.crypto.AndroidCryptoProvider
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.lines
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The record of a key pair that cannot be saved: only the class of the exception. */
@RunWith(RobolectricTestRunner::class)
class IdentitySaveLogTest {
    @get:Rule val records = RecordingLog()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a pair that cannot be saved is logged and the caller still gets it`() {
        val provider = AndroidCryptoProvider(context, FaultyOps(failWrite = "client.crt.tmp"))

        val certificate = provider.clientCertificate

        assertThat(certificate).isNotNull()
        assertThat(provider.clientPrivateKey).isNotNull()
        assertThat(records.lines(LogTag.PAIR))
            .containsExactly(
                "WARN PAIR Error while saving the generated key pair [(error, IOException)] null"
            )
    }
}
