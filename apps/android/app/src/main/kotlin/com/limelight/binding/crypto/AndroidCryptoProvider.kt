package com.limelight.binding.crypto

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
import com.limelight.LimeLog
import com.limelight.nvstream.http.LimelightCryptoProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringWriter
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.Provider
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.InvalidKeySpecException
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** The file operations that write the identity, apart so that a test can fail each step. */
internal interface IdentityFileOps {
    fun write(file: File, bytes: ByteArray)

    fun move(source: File, target: File)
}

internal object DiskIdentityFileOps : IdentityFileOps {
    override fun write(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
    }

    override fun move(source: File, target: File) {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }
}

/** The four files of the client identity and the way they are written. */
internal class IdentityFiles(
    val certFile: File,
    val keyFile: File,
    private val ops: IdentityFileOps,
) {
    val certTmp = File(certFile.path + ".tmp")
    val keyTmp = File(keyFile.path + ".tmp")

    /**
     * Writes both files to temporary files, then renames the certificate and then the key onto
     * their names. A failure up to the first rename removes the temporary files and leaves the
     * previous pair as it was. The temporary key file is kept when only the second rename fails: it
     * holds the key of the certificate that was renamed, and [finishKeyMove] takes it from there.
     */
    @Throws(IOException::class)
    fun save(certPem: ByteArray, keyBytes: ByteArray) {
        try {
            ops.write(certTmp, certPem)
            ops.write(keyTmp, keyBytes)
            ops.move(certTmp, certFile)
        } catch (e: IOException) {
            certTmp.delete()
            keyTmp.delete()
            throw e
        }
        ops.move(keyTmp, keyFile)
    }

    /** Renames the temporary key onto the key file; false when that fails and it stays. */
    fun finishKeyMove(): Boolean =
        try {
            ops.move(keyTmp, keyFile)
            true
        } catch (ignored: IOException) {
            false
        }

    fun deleteCertTmp() {
        certTmp.delete()
    }

    fun deleteKeyTmp() {
        keyTmp.delete()
    }
}

/** A certificate, the key of its pair and the PEM bytes of the certificate, read from disk. */
private class LoadedPair(val cert: X509Certificate, val key: PrivateKey, val pem: ByteArray)

class AndroidCryptoProvider internal constructor(c: Context, ops: IdentityFileOps) :
    LimelightCryptoProvider {
    constructor(c: Context) : this(c, DiskIdentityFileOps)

    private val certFile: File
    private val keyFile: File
    private val files: IdentityFiles

    private var cert: X509Certificate? = null
    private var key: PrivateKey? = null
    private var pemCertBytes: ByteArray? = null

    init {
        val dataPath = c.filesDir.absolutePath

        certFile = File(dataPath + File.separator + "client.crt")
        keyFile = File(dataPath + File.separator + "client.key")
        files = IdentityFiles(certFile, keyFile, ops)
    }

    private fun loadFileToBytes(f: File): ByteArray? {
        if (!f.exists()) {
            return null
        }

        return try {
            FileInputStream(f).use { fin ->
                val fileData = ByteArray(f.length().toInt())
                // A short read is a failure to read
                if (fin.read(fileData).toLong() != f.length()) null else fileData
            }
        } catch (ignored: IOException) {
            null
        }
    }

    /**
     * Takes the first pair that parses and matches: the two files, then the certificate with the
     * temporary key of a save that did not finish its second rename. Memory holds a pair only when
     * both halves are of it.
     */
    private fun loadCertKeyPair(): Boolean {
        val certBytes = loadFileToBytes(certFile)
        val keyBytes = loadFileToBytes(keyFile)

        val pair = parsePair(certBytes, keyBytes)
        if (pair != null) {
            keep(pair)
            files.deleteCertTmp()
            files.deleteKeyTmp()
            return true
        }

        val recovered = parsePair(certBytes, loadFileToBytes(files.keyTmp))
        if (recovered != null) {
            keep(recovered)
            if (!files.finishKeyMove()) {
                LimeLog.warning("Could not rename the saved key, it stays in a temporary file")
            }
            files.deleteCertTmp()
            return true
        }

        // If either file was missing, we definitely can't succeed
        if (certBytes == null || keyBytes == null) {
            LimeLog.info("Missing cert or key; need to generate a new one")
        }
        return false
    }

    private fun keep(pair: LoadedPair) {
        cert = pair.cert
        key = pair.key
        pemCertBytes = pair.pem
    }

    // Converted as is from the inherited Java; the TrulyRandom lint suppression and the generic
    // RuntimeException that wraps every failure stay as they were (Sprint 18c backlog).
    @SuppressLint("TrulyRandom")
    @Suppress("TooGenericExceptionCaught", "TooGenericExceptionThrown")
    private fun generateCertKeyPair() {
        val snBytes = ByteArray(SERIAL_BYTES)
        SecureRandom().nextBytes(snBytes)

        val keyPair: KeyPair
        try {
            val keyPairGenerator = KeyPairGenerator.getInstance("RSA", bcProvider)
            keyPairGenerator.initialize(KEY_SIZE_BITS)
            keyPair = keyPairGenerator.generateKeyPair()
        } catch (e: NoSuchAlgorithmException) {
            throw RuntimeException(e)
        }

        val now = Date()

        // Expires in 20 years
        val calendar = Calendar.getInstance()
        calendar.time = now
        calendar.add(Calendar.YEAR, VALIDITY_YEARS)
        val expirationDate = calendar.time

        val serial = BigInteger(snBytes).abs()

        val nameBuilder = X500NameBuilder(BCStyle.INSTANCE)
        nameBuilder.addRDN(BCStyle.CN, "NVIDIA GameStream Client")
        val name: X500Name = nameBuilder.build()

        val certBuilder =
            X509v3CertificateBuilder(
                name,
                serial,
                now,
                expirationDate,
                Locale.ENGLISH,
                name,
                SubjectPublicKeyInfo.getInstance(keyPair.public.encoded),
            )

        val certificate: X509Certificate
        try {
            val sigGen =
                JcaContentSignerBuilder("SHA256withRSA")
                    .setProvider(bcProvider)
                    .build(keyPair.private)
            certificate =
                JcaX509CertificateConverter()
                    .setProvider(bcProvider)
                    .getCertificate(certBuilder.build(sigGen))
        } catch (e: Exception) {
            throw RuntimeException(e)
        }

        // Both halves of the pair come together, so memory never holds one half of another pair;
        // the PEM bytes of the certificate come with them, as pairing needs them without a save
        pemCertBytes = pemBytes(certificate)
        cert = certificate
        key = keyPair.private

        LimeLog.info("Generated a new key pair")

        // Save the resulting pair
        saveCertKeyPair()
    }

    // Converted as is from the inherited Java; the stack trace that it prints to the standard error
    // stream stays as it was (Sprint 18c backlog).
    @Suppress("PrintStackTrace")
    private fun saveCertKeyPair() {
        try {
            // The private key goes out in PKCS8 format
            files.save(checkNotNull(pemCertBytes), checkNotNull(key).encoded)
            LimeLog.info("Saved generated key pair to disk")
        } catch (e: IOException) {
            // The generated pair stays in memory for this run, and a pair that is
            // complete on disk is recovered by the next load
            LimeLog.severe("Error while saving the generated key pair")
            e.printStackTrace()
        }
    }

    private fun pemBytes(certificate: X509Certificate): ByteArray {
        // Write the certificate in OpenSSL PEM format (important for the server)
        val strWriter = StringWriter()
        JcaPEMWriter(strWriter).use { pemWriter -> pemWriter.writeObject(certificate) }

        // Line endings MUST be UNIX for the PC to accept the cert properly
        return strWriter.toString().replace("\r", "").toByteArray(Charsets.US_ASCII)
    }

    override val clientCertificate: X509Certificate?
        get() = loadOrGenerateCertificate()

    override val clientPrivateKey: PrivateKey?
        get() = loadOrGeneratePrivateKey()

    override val pemEncodedClientCertificate: ByteArray?
        get() =
            synchronized(globalCryptoLock) {
                // Call our helper function to do the cert loading/generation for us
                loadOrGenerateCertificate()

                // Return a cached value if we have it
                pemCertBytes
            }

    /**
     * Loads the pair from disk or, when that fails, generates one and loads what was generated. The
     * caller holds [globalCryptoLock].
     */
    private fun loadOrGenerateCertKeyPair() {
        // No loaded pair yet, let's see if we have one on disk
        if (loadCertKeyPair()) {
            // Got one
            return
        }

        // Generate a new key pair, which stays in memory even when it cannot be saved
        generateCertKeyPair()

        // Load the generated pair
        loadCertKeyPair()
    }

    private fun loadOrGenerateCertificate(): X509Certificate? {
        // Use a lock here to ensure only one guy will be generating or loading
        // the certificate and key at a time
        return synchronized(globalCryptoLock) {
            // Return a loaded cert if we have one, or the one that the pair gives
            cert
                ?: run {
                    loadOrGenerateCertKeyPair()
                    cert
                }
        }
    }

    private fun loadOrGeneratePrivateKey(): PrivateKey? {
        // Use a lock here to ensure only one guy will be generating or loading
        // the certificate and key at a time
        return synchronized(globalCryptoLock) {
            // Return a loaded key if we have one, or the one that the pair gives
            key
                ?: run {
                    loadOrGenerateCertKeyPair()
                    key
                }
        }
    }

    override fun encodeBase64String(data: ByteArray): String =
        Base64.encodeToString(data, Base64.NO_WRAP)

    private companion object {
        private const val SERIAL_BYTES = 8
        private const val KEY_SIZE_BITS = 2048
        private const val VALIDITY_YEARS = 20

        private val globalCryptoLock = Any()

        private val bcProvider: Provider = BouncyCastleProvider()

        /**
         * The pair that [certBytes] and [keyBytes] hold, or null when either is missing, corrupt or
         * not the half of the same pair. Nothing is kept in memory here.
         */
        // Converted as is from the inherited Java; the RuntimeException that wraps the cause of a
        // missing algorithm stays as it was (Sprint 18c backlog).
        @Suppress("TooGenericExceptionThrown")
        private fun parsePair(certBytes: ByteArray?, keyBytes: ByteArray?): LoadedPair? {
            if (certBytes == null || keyBytes == null) {
                return null
            }

            return try {
                val certFactory = CertificateFactory.getInstance("X.509", bcProvider)
                val certificate =
                    certFactory.generateCertificate(ByteArrayInputStream(certBytes))
                        as? X509Certificate
                val keyFactory = KeyFactory.getInstance("RSA", bcProvider)
                val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(keyBytes))
                when {
                    certificate == null -> {
                        LimeLog.warning("Corrupted certificate")
                        null
                    }
                    !isPair(certificate, privateKey) -> {
                        LimeLog.warning("Certificate and key are not a pair")
                        null
                    }
                    else -> LoadedPair(certificate, privateKey, certBytes)
                }
            } catch (expected: CertificateException) {
                // May happen if the cert is corrupt
                LimeLog.warning("Corrupted certificate")
                null
            } catch (e: NoSuchAlgorithmException) {
                throw RuntimeException(e)
            } catch (expected: InvalidKeySpecException) {
                // May happen if the key is corrupt
                LimeLog.warning("Corrupted key")
                null
            }
        }

        private fun isPair(certificate: X509Certificate, privateKey: PrivateKey): Boolean {
            val publicKey = certificate.publicKey as? RSAPublicKey
            val rsaKey = privateKey as? RSAPrivateKey
            return publicKey != null && rsaKey != null && publicKey.modulus == rsaKey.modulus
        }
    }
}
