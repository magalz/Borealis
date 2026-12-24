package io.github.magalz.borealis.crypto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.crypto.AndroidCryptoProvider
import io.github.magalz.borealis.testing.LimeLogCapture
import java.io.File
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val KEY_FIRST_THREADS = 6
private const val KEY_FIRST_WAIT_SECONDS = 120L

/**
 * The paths of the `AndroidCryptoProvider` that [AndroidCryptoProviderTest] reaches through the
 * certificate only: the identity asked for through the private key first, and the files that cannot
 * be written. The provider shares one load-or-generate rule between the two, behind one lock.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCryptoProviderKeyFirstCharacterizationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val certFile = File(context.filesDir, "client.crt")
    private val keyFile = File(context.filesDir, "client.key")

    @Test
    fun `the first use of the key generates and saves an identity and logs each step`() {
        LimeLogCapture().start().use { log ->
            val provider = AndroidCryptoProvider(context)

            val key = checkNotNull(provider.clientPrivateKey)

            assertThat(log.entries)
                .containsExactly(
                    Level.INFO to "Missing cert or key; need to generate a new one",
                    Level.INFO to "Generated a new key pair",
                    Level.INFO to "Saved generated key pair to disk",
                )
                .inOrder()
            assertThat(key.encoded).isEqualTo(keyFile.readBytes())
            assertThat(certFile.readText(Charsets.US_ASCII)).doesNotContain("\r")
            assertThat(provider.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
            assertSamePair(checkNotNull(provider.clientCertificate), key)
            assertThat(parseCertificate(certFile.readBytes()).encoded)
                .isEqualTo(provider.clientCertificate?.encoded)
        }
    }

    @Test
    fun `a key that another writer saved loads unchanged, with its certificate, and logs nothing`() {
        val identity = TestIdentities.clientRsa
        writeIdentity(certFile, keyFile, identity)

        LimeLogCapture().start().use { log ->
            val provider = AndroidCryptoProvider(context)

            val key = checkNotNull(provider.clientPrivateKey)

            assertThat(log.entries).isEmpty()
            assertThat((key as RSAPrivateCrtKey).privateExponent)
                .isEqualTo((identity.keyPair.private as RSAPrivateCrtKey).privateExponent)
            assertThat(provider.clientCertificate?.encoded).isEqualTo(identity.certificate.encoded)
            assertThat(provider.pemEncodedClientCertificate).isEqualTo(identity.pem)
            assertThat(certFile.readBytes()).isEqualTo(identity.pem)
            assertThat(keyFile.readBytes()).isEqualTo(identity.keyPair.private.encoded)
        }
    }

    @Test
    fun `a provider keeps the key it loaded even when the files go away`() {
        val provider = AndroidCryptoProvider(context)
        val key = provider.clientPrivateKey

        certFile.delete()
        keyFile.delete()

        assertThat(provider.clientPrivateKey).isSameInstanceAs(key)
        assertThat(certFile.exists()).isFalse()
        assertThat(keyFile.exists()).isFalse()
    }

    @Test
    fun `a missing key file makes a whole new identity when the key is asked for first`() {
        writeIdentity(certFile, keyFile, TestIdentities.clientRsa)
        keyFile.delete()

        val provider = AndroidCryptoProvider(context)
        val key = checkNotNull(provider.clientPrivateKey)

        assertThat(key.encoded).isNotEqualTo(TestIdentities.clientRsa.keyPair.private.encoded)
        assertThat(key.encoded).isEqualTo(keyFile.readBytes())
        assertThat(provider.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
        assertThat(provider.pemEncodedClientCertificate).isNotEqualTo(TestIdentities.clientRsa.pem)
        assertSamePair(checkNotNull(provider.clientCertificate), key)
    }

    @Test
    fun `a corrupt certificate file makes a whole new identity when the key is asked for first`() {
        writeIdentity(certFile, keyFile, TestIdentities.clientRsa)
        certFile.writeText("this is not a certificate")

        val log = LimeLogCapture().start()
        val provider = AndroidCryptoProvider(context)
        val key = checkNotNull(provider.clientPrivateKey)
        log.close()

        assertThat(log.entries.first()).isEqualTo(Level.WARNING to "Corrupted certificate")
        assertThat(key.encoded).isNotEqualTo(TestIdentities.clientRsa.keyPair.private.encoded)
        assertThat(key.encoded).isEqualTo(keyFile.readBytes())
        assertThat(parseCertificate(certFile.readBytes()).encoded)
            .isEqualTo(provider.clientCertificate?.encoded)
        assertSamePair(checkNotNull(provider.clientCertificate), key)
    }

    @Test
    fun `a corrupt key file makes a whole new identity when the key is asked for first`() {
        writeIdentity(certFile, keyFile, TestIdentities.clientRsa)
        keyFile.writeText("this is not a key")

        val log = LimeLogCapture().start()
        val provider = AndroidCryptoProvider(context)
        val key = checkNotNull(provider.clientPrivateKey)
        log.close()

        assertThat(log.entries.first()).isEqualTo(Level.WARNING to "Corrupted key")
        assertThat(key.encoded).isNotEqualTo(TestIdentities.clientRsa.keyPair.private.encoded)
        assertThat(provider.clientCertificate?.encoded)
            .isNotEqualTo(TestIdentities.clientRsa.certificate.encoded)
        assertThat(provider.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
        assertThat(privateKeyOf(keyFile.readBytes()).modulus)
            .isEqualTo((provider.clientCertificate?.publicKey as RSAPublicKey).modulus)
        assertSamePair(checkNotNull(provider.clientCertificate), key)
    }

    @Test
    fun `a certificate path that cannot be written still gives a key in memory`() {
        certFile.mkdirs()
        val provider = AndroidCryptoProvider(context)

        val key = provider.clientPrivateKey

        assertThat(key).isNotNull()
        assertThat(keyFile.exists()).isFalse()
        val pem = provider.pemEncodedClientCertificate
        assertThat(pem).isNotNull()
        assertThat(parseCertificate(checkNotNull(pem)).encoded)
            .isEqualTo(provider.clientCertificate?.encoded)
        assertThat(provider.clientPrivateKey).isSameInstanceAs(key)
    }

    @Test
    fun `a key path that cannot be written keeps the new certificate and the new key in a temporary file`() {
        keyFile.mkdirs()
        val log = LimeLogCapture().start()
        val provider = AndroidCryptoProvider(context)

        val key = provider.clientPrivateKey
        val certificate = provider.clientCertificate
        log.close()

        // The certificate file is not emptied: it holds the new certificate, and the new key waits
        // in its temporary file, which the next load takes as the key.
        assertThat(key).isNotNull()
        assertThat(certificate).isNotNull()
        assertThat(certFile.length()).isGreaterThan(0L)
        assertThat(parseCertificate(certFile.readBytes()).encoded).isEqualTo(certificate?.encoded)
        assertThat(keyFile.isDirectory).isTrue()
        val keyTmp = File(context.filesDir, "client.key.tmp")
        assertThat(keyTmp.exists()).isTrue()
        assertThat(keyTmp.readBytes()).isEqualTo(key?.encoded)
        assertThat(provider.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
        assertThat(log.messages).doesNotContain("Saved generated key pair to disk")
        assertThat(provider.clientPrivateKey).isSameInstanceAs(key)
        assertThat(provider.clientCertificate).isSameInstanceAs(certificate)
        assertSamePair(checkNotNull(certificate), checkNotNull(key))
    }

    @Test
    fun `providers that ask for the key together share one identity`() {
        val pool = Executors.newFixedThreadPool(KEY_FIRST_THREADS)
        try {
            val ready = CountDownLatch(KEY_FIRST_THREADS)
            val go = CountDownLatch(1)
            val results =
                (1..KEY_FIRST_THREADS).map {
                    pool.submit<ByteArray?> {
                        val provider = AndroidCryptoProvider(context)
                        ready.countDown()
                        go.await()
                        provider.clientPrivateKey?.encoded
                    }
                }
            assertThat(ready.await(KEY_FIRST_WAIT_SECONDS, TimeUnit.SECONDS)).isTrue()
            go.countDown()

            val keys = results.map {
                checkNotNull(it.get(KEY_FIRST_WAIT_SECONDS, TimeUnit.SECONDS))
            }

            // Arrays compare by identity in a set: compare their lists.
            assertThat(keys.map { it.toList() }.toSet()).hasSize(1)
            assertThat(keys.first()).isEqualTo(keyFile.readBytes())
        } finally {
            pool.shutdownNow()
        }
    }
}
