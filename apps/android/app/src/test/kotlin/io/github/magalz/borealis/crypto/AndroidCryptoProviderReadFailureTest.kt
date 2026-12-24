package io.github.magalz.borealis.crypto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.crypto.AndroidCryptoProvider
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.lines
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val SAVED_MODIFIED_MS = 1_000_000_000_000L
private const val NOT_READ =
    "WARN PAIR Could not read the saved client identity; it is kept on disk and not replaced"

/**
 * A saved file that is there and cannot be read is not a missing one: nothing is written over the
 * saved files, and the process goes on with a pair of its own that it does not save.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCryptoProviderReadFailureTest {
    @get:Rule val records = RecordingLog()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val certFile = File(context.filesDir, "client.crt")
    private val keyFile = File(context.filesDir, "client.key")
    private val certTmp = File(context.filesDir, "client.crt.tmp")
    private val keyTmp = File(context.filesDir, "client.key.tmp")
    private val saved = TestIdentities.clientRsa
    private val newer = TestIdentities.hostRsa

    /** A saved pair, with what an interrupted save could have left beside it. */
    private fun savePairAndLeftovers() {
        writeIdentity(certFile, keyFile, saved)
        certTmp.writeText("left over")
        keyTmp.writeText("left over")
    }

    /** The name, the bytes and the time of every file in the files directory. */
    private fun filesOnDisk(): Map<String, Pair<List<Byte>, Long>> =
        context.filesDir.listFiles().orEmpty().associate {
            it.name to (it.readBytes().toList() to it.lastModified())
        }

    /** Asks a provider over [ops] for the whole identity and checks that no file changed. */
    private fun assertLoadsWithoutChangingFiles(ops: FaultyOps): AndroidCryptoProvider {
        context.filesDir.listFiles().orEmpty().forEach { it.setLastModified(SAVED_MODIFIED_MS) }
        val before = filesOnDisk()
        val provider = AndroidCryptoProvider(context, ops)

        provider.clientCertificate
        provider.clientPrivateKey
        provider.pemEncodedClientCertificate

        assertThat(ops.changes).isEmpty()
        assertThat(filesOnDisk()).isEqualTo(before)
        return provider
    }

    @Test
    fun `a certificate that cannot be read leaves every file as it was`() {
        savePairAndLeftovers()

        assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.crt"))
    }

    @Test
    fun `a key that cannot be read leaves every file as it was`() {
        savePairAndLeftovers()

        assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.key"))
    }

    @Test
    fun `a short read of the certificate leaves every file as it was`() {
        savePairAndLeftovers()

        assertLoadsWithoutChangingFiles(FaultyOps(shortRead = "client.crt"))

        assertThat(records.lines(LogTag.PAIR))
            .containsExactly("$NOT_READ [(error, EOFException)] null")
    }

    @Test
    fun `an unreadable temporary key that may be the key of the certificate is not written over`() {
        certFile.writeBytes(newer.pem)
        keyFile.writeBytes(saved.keyPair.private.encoded)
        keyTmp.writeBytes(newer.keyPair.private.encoded)

        assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.key.tmp"))
    }

    @Test
    fun `an unreadable key is not written over when the temporary key completes the pair`() {
        certFile.writeBytes(newer.pem)
        keyFile.writeBytes(saved.keyPair.private.encoded)
        keyTmp.writeBytes(newer.keyPair.private.encoded)

        val provider = assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.key"))

        assertThat(provider.clientCertificate?.encoded).isEqualTo(newer.certificate.encoded)
        assertThat(provider.clientPrivateKey?.encoded).isEqualTo(newer.keyPair.private.encoded)
        assertThat(records.lines(LogTag.PAIR))
            .containsExactly(
                "DEBUG PAIR Could not read the saved key, the temporary key file has it " +
                    "[(error, IOException)] null"
            )
    }

    @Test
    fun `an identity that cannot be read is logged once, with the class of the error only`() {
        savePairAndLeftovers()

        assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.crt"))

        assertThat(records.lines(LogTag.PAIR))
            .containsExactly("$NOT_READ [(error, IOException)] null")
    }

    @Test
    fun `providers that cannot read the identity share the pair that is not saved`() {
        savePairAndLeftovers()

        val first = assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.crt"))
        val second = assertLoadsWithoutChangingFiles(FaultyOps(failRead = "client.crt"))

        assertThat(second.clientCertificate?.encoded).isEqualTo(first.clientCertificate?.encoded)
        assertThat(second.clientPrivateKey?.encoded).isEqualTo(first.clientPrivateKey?.encoded)
        assertThat(records.lines(LogTag.PAIR)).hasSize(1)
    }

    @Test
    fun `a process that cannot read the identity still gets a whole pair`() {
        savePairAndLeftovers()

        val provider = AndroidCryptoProvider(context, FaultyOps(failRead = "client.crt"))
        val certificate = checkNotNull(provider.clientCertificate)
        val key = checkNotNull(provider.clientPrivateKey)

        assertSamePair(certificate, key)
        val pem = checkNotNull(provider.pemEncodedClientCertificate)
        assertThat(parseCertificate(pem).encoded).isEqualTo(certificate.encoded)
    }

    @Test
    fun `the saved pair is used again as soon as it can be read`() {
        savePairAndLeftovers()
        AndroidCryptoProvider(context, FaultyOps(failRead = "client.crt")).clientCertificate

        val provider = AndroidCryptoProvider(context)

        assertThat(provider.clientCertificate?.encoded).isEqualTo(saved.certificate.encoded)
        assertThat(provider.clientPrivateKey?.encoded).isEqualTo(saved.keyPair.private.encoded)
    }
}
