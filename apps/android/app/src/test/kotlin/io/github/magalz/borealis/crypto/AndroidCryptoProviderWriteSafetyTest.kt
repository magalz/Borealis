package io.github.magalz.borealis.crypto

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.binding.crypto.AndroidCryptoProvider
import com.limelight.binding.crypto.DiskIdentityFileOps
import com.limelight.binding.crypto.IdentityFileOps
import com.limelight.binding.crypto.IdentityFiles
import io.github.magalz.borealis.testing.LimeLogCapture
import java.io.File
import java.io.IOException
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * File operations of the disk that fail at one step: a read of the file named [failRead], or one of
 * the file named [shortRead] that returns a byte less than it holds, a write to the file named
 * [failWrite], which leaves half of the bytes behind as a full disk does, or a move onto the file
 * named [failMoveTo]. [changes] holds the name of every file that a write or a move asked to
 * change.
 */
internal class FaultyOps(
    private val failWrite: String? = null,
    private val failMoveTo: String? = null,
    private val failRead: String? = null,
    private val shortRead: String? = null,
) : IdentityFileOps {
    val changes = mutableListOf<String>()

    override fun read(file: File): ByteArray {
        if (file.name == failRead) throw IOException("read failed")
        val bytes = DiskIdentityFileOps.read(file)
        return if (file.name == shortRead) bytes.copyOf(bytes.size - 1) else bytes
    }

    override fun write(file: File, bytes: ByteArray) {
        changes += file.name
        if (file.name == failWrite) {
            file.writeBytes(bytes.copyOf(bytes.size / 2))
            throw IOException("write failed")
        }
        DiskIdentityFileOps.write(file, bytes)
    }

    override fun move(source: File, target: File) {
        changes += target.name
        if (target.name == failMoveTo) throw IOException("move failed")
        DiskIdentityFileOps.move(source, target)
    }
}

/**
 * A valid identity on disk survives a failed write and a crash between the two renames of the save:
 * a load never mixes the certificate of one pair with the key of another, and it never generates
 * while a complete pair exists.
 */
@RunWith(RobolectricTestRunner::class)
class AndroidCryptoProviderWriteSafetyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val certFile = File(context.filesDir, "client.crt")
    private val keyFile = File(context.filesDir, "client.key")
    private val certTmp = File(context.filesDir, "client.crt.tmp")
    private val keyTmp = File(context.filesDir, "client.key.tmp")
    private val old = TestIdentities.clientRsa
    private val new = TestIdentities.hostRsa

    private fun saveNewPairWith(ops: IdentityFileOps) {
        assertThrows(IOException::class.java) {
            IdentityFiles(certFile, keyFile, ops).save(new.pem, new.keyPair.private.encoded)
        }
    }

    private fun strayFiles(): List<String> =
        context.filesDir.list().orEmpty().filter { it.endsWith(".tmp") }

    /**
     * Loads with a fresh provider and checks that it used what is on disk and generated nothing.
     */
    private fun loadWithoutGenerating(): AndroidCryptoProvider {
        val provider = AndroidCryptoProvider(context)
        LimeLogCapture().start().use { log ->
            provider.clientCertificate
            provider.clientPrivateKey
            assertThat(log.messages).doesNotContain("Generated a new key pair")
        }
        assertSamePair(
            checkNotNull(provider.clientCertificate),
            checkNotNull(provider.clientPrivateKey),
        )
        return provider
    }

    private fun assertLoads(provider: AndroidCryptoProvider, identity: TestIdentity) {
        assertThat(provider.clientCertificate?.encoded).isEqualTo(identity.certificate.encoded)
        assertThat(provider.clientPrivateKey?.encoded).isEqualTo(identity.keyPair.private.encoded)
        assertThat(provider.pemEncodedClientCertificate).isEqualTo(identity.pem)
    }

    @Test
    fun `a failed write of the certificate leaves the previous pair and no temporary file`() {
        writeIdentity(certFile, keyFile, old)

        saveNewPairWith(FaultyOps(failWrite = "client.crt.tmp"))

        assertThat(strayFiles()).isEmpty()
        assertThat(certFile.readBytes()).isEqualTo(old.pem)
        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertLoads(loadWithoutGenerating(), old)
    }

    @Test
    fun `a failed write of the key leaves the previous pair and no temporary file`() {
        writeIdentity(certFile, keyFile, old)

        saveNewPairWith(FaultyOps(failWrite = "client.key.tmp"))

        assertThat(strayFiles()).isEmpty()
        assertThat(certFile.readBytes()).isEqualTo(old.pem)
        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertLoads(loadWithoutGenerating(), old)
    }

    @Test
    fun `a failed first rename leaves the previous pair, and the next load uses it`() {
        writeIdentity(certFile, keyFile, old)

        saveNewPairWith(FaultyOps(failMoveTo = "client.crt"))

        assertThat(certFile.readBytes()).isEqualTo(old.pem)
        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertLoads(loadWithoutGenerating(), old)
        assertThat(strayFiles()).isEmpty()
    }

    @Test
    fun `a failed second rename keeps the new pair whole in the temporary key file`() {
        writeIdentity(certFile, keyFile, old)

        saveNewPairWith(FaultyOps(failMoveTo = "client.key"))

        // The deviation from "the previous pair is still on disk": the certificate is the new
        // one already, and the new key waits in its temporary file, which is where a load takes it.
        assertThat(certFile.readBytes()).isEqualTo(new.pem)
        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertThat(keyTmp.exists()).isTrue()
        assertThat(keyTmp.readBytes()).isEqualTo(new.keyPair.private.encoded)
        assertLoads(loadWithoutGenerating(), new)
        assertThat(keyFile.readBytes()).isEqualTo(new.keyPair.private.encoded)
        assertThat(strayFiles()).isEmpty()
    }

    @Test
    fun `a second rename that fails in the run that generated the pair leaves that pair in memory and on disk`() {
        val failing = AndroidCryptoProvider(context, FaultyOps(failMoveTo = "client.key"))
        val certificate = checkNotNull(failing.clientCertificate)
        val key = checkNotNull(failing.clientPrivateKey)

        assertSamePair(certificate, key)
        assertThat(failing.pemEncodedClientCertificate).isEqualTo(certFile.readBytes())
        assertThat(parseCertificate(certFile.readBytes()).encoded).isEqualTo(certificate.encoded)
        assertThat(keyTmp.exists()).isTrue()
        assertThat(keyTmp.readBytes()).isEqualTo(key.encoded)

        val next = loadWithoutGenerating()

        assertThat(next.clientCertificate?.encoded).isEqualTo(certificate.encoded)
        assertThat(next.clientPrivateKey?.encoded).isEqualTo(key.encoded)
        assertThat(keyFile.readBytes()).isEqualTo(key.encoded)
        assertThat(strayFiles()).isEmpty()
    }

    @Test
    fun `a crash between the renames is recovered from the temporary key file`() {
        certFile.writeBytes(new.pem)
        keyFile.writeBytes(old.keyPair.private.encoded)
        keyTmp.writeBytes(new.keyPair.private.encoded)

        assertLoads(loadWithoutGenerating(), new)

        assertThat(keyFile.readBytes()).isEqualTo(new.keyPair.private.encoded)
        assertThat(certFile.readBytes()).isEqualTo(new.pem)
        assertThat(keyTmp.exists()).isFalse()
    }

    @Test
    fun `a crash while the temporary files were written leaves the previous pair and removes them`() {
        writeIdentity(certFile, keyFile, old)
        certTmp.writeBytes(new.pem)
        keyTmp.writeBytes(new.keyPair.private.encoded.copyOf(100))

        assertLoads(loadWithoutGenerating(), old)

        assertThat(certFile.readBytes()).isEqualTo(old.pem)
        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertThat(strayFiles()).isEmpty()
    }

    @Test
    fun `a crash after the certificate was written leaves the previous pair and removes it`() {
        writeIdentity(certFile, keyFile, old)
        certTmp.writeBytes(new.pem.copyOf(100))

        assertLoads(loadWithoutGenerating(), old)

        assertThat(strayFiles()).isEmpty()
    }

    @Test
    fun `temporary files of an old attempt never replace a valid pair`() {
        writeIdentity(certFile, keyFile, old)
        certTmp.writeBytes(new.pem)
        keyTmp.writeBytes(new.keyPair.private.encoded)
        certFile.setLastModified(1_000_000_000_000L)
        keyFile.setLastModified(1_000_000_000_000L)

        assertLoads(loadWithoutGenerating(), old)

        assertThat(certFile.readBytes()).isEqualTo(old.pem)
        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertThat(certFile.lastModified()).isEqualTo(1_000_000_000_000L)
        assertThat(keyFile.lastModified()).isEqualTo(1_000_000_000_000L)
    }

    @Test
    fun `a temporary key of another pair never replaces the key of a valid pair`() {
        writeIdentity(certFile, keyFile, old)
        keyTmp.writeBytes(new.keyPair.private.encoded)

        assertLoads(loadWithoutGenerating(), old)

        assertThat(keyFile.readBytes()).isEqualTo(old.keyPair.private.encoded)
        assertThat(keyTmp.exists()).isFalse()
    }
}
