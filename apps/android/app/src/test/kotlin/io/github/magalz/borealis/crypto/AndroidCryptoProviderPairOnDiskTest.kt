package io.github.magalz.borealis.crypto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.crypto.AndroidCryptoProvider
import io.github.magalz.borealis.testing.LimeLogCapture
import java.io.File
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val OLD_MODIFIED_MS = 1_000_000_000_000L

/**
 * The pair of `client.crt` and `client.key` that a user saved before the pair was written through
 * temporary files must still load, and a load of a valid pair writes nothing: the client stays
 * paired with its hosts.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCryptoProviderPairOnDiskTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val certFile = File(context.filesDir, "client.crt")
    private val keyFile = File(context.filesDir, "client.key")

    @Test
    fun `a pair that the code of the previous version wrote loads unchanged and no file is rewritten`() {
        certFile.writeBytes(CurrentCodeIdentity.certificatePem)
        keyFile.writeBytes(CurrentCodeIdentity.keyPkcs8)
        certFile.setLastModified(OLD_MODIFIED_MS)
        keyFile.setLastModified(OLD_MODIFIED_MS)

        LimeLogCapture().start().use { log ->
            val provider = AndroidCryptoProvider(context)
            val certificate = checkNotNull(provider.clientCertificate)
            val key = checkNotNull(provider.clientPrivateKey)

            assertThat(log.entries).isEmpty()
            assertThat(certificate.encoded)
                .isEqualTo(parseCertificate(CurrentCodeIdentity.certificatePem).encoded)
            assertThat(key.encoded).isEqualTo(CurrentCodeIdentity.keyPkcs8)
            assertThat(provider.pemEncodedClientCertificate)
                .isEqualTo(CurrentCodeIdentity.certificatePem)
            assertThat((certificate.publicKey as RSAPublicKey).modulus)
                .isEqualTo((key as RSAPrivateKey).modulus)
            assertSamePair(certificate, key)
        }
        assertThat(certFile.readBytes()).isEqualTo(CurrentCodeIdentity.certificatePem)
        assertThat(keyFile.readBytes()).isEqualTo(CurrentCodeIdentity.keyPkcs8)
        assertThat(certFile.lastModified()).isEqualTo(OLD_MODIFIED_MS)
        assertThat(keyFile.lastModified()).isEqualTo(OLD_MODIFIED_MS)
        assertThat(context.filesDir.list()?.filter { it.endsWith(".tmp") }).isEmpty()
    }
}
