package io.github.magalz.borealis.crypto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.crypto.AndroidCryptoProvider
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The certificate and the key that the provider hands out are always the two halves of one pair: a
 * half that cannot be used is never kept beside a half of another pair.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCryptoProviderWholePairTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val certFile = File(context.filesDir, "client.crt")
    private val keyFile = File(context.filesDir, "client.key")
    private val saved = TestIdentities.clientRsa

    @Test
    fun `a corrupt key does not keep the valid certificate when the certificate is asked for first`() {
        writeIdentity(certFile, keyFile, saved)
        keyFile.writeText("this is not a key")

        val provider = AndroidCryptoProvider(context)
        val certificate = checkNotNull(provider.clientCertificate)
        val key = checkNotNull(provider.clientPrivateKey)

        assertThat(certificate.encoded).isNotEqualTo(saved.certificate.encoded)
        assertThat(key.encoded).isNotEqualTo(saved.keyPair.private.encoded)
        assertSamePair(certificate, key)
        assertThat(provider.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
        assertThat(keyFile.readBytes()).isEqualTo(key.encoded)
    }

    @Test
    fun `a corrupt key beside a certificate that cannot be renamed still gives one pair in memory`() {
        writeIdentity(certFile, keyFile, saved)
        keyFile.writeText("this is not a key")

        val provider = AndroidCryptoProvider(context, FaultyOps(failMoveTo = "client.crt"))
        val certificate = checkNotNull(provider.clientCertificate)
        val key = checkNotNull(provider.clientPrivateKey)

        assertThat(certificate.encoded).isNotEqualTo(saved.certificate.encoded)
        assertThat(key.encoded).isNotEqualTo(saved.keyPair.private.encoded)
        assertSamePair(certificate, key)
        // The save failed, so the old certificate is still on disk beside the corrupt key, and it
        // is neither used nor handed out as the PEM of the new key.
        assertThat(certFile.readBytes()).isEqualTo(saved.pem)
        assertThat(provider.pemEncodedClientCertificate).isNull()
    }

    @Test
    fun `a certificate and a key of two different pairs are never loaded together`() {
        certFile.writeBytes(saved.pem)
        keyFile.writeBytes(TestIdentities.hostRsa.keyPair.private.encoded)

        val provider = AndroidCryptoProvider(context)
        val certificate = checkNotNull(provider.clientCertificate)
        val key = checkNotNull(provider.clientPrivateKey)

        assertThat(certificate.encoded).isNotEqualTo(saved.certificate.encoded)
        assertThat(key.encoded).isNotEqualTo(TestIdentities.hostRsa.keyPair.private.encoded)
        assertSamePair(certificate, key)
        assertThat(provider.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
        assertThat(keyFile.readBytes()).isEqualTo(key.encoded)
    }
}
