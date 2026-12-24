package io.github.magalz.borealis.crypto

import java.io.StringWriter
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

private const val FIXTURE_KEY_BITS = 2048
private const val FIXTURE_SERIAL_BYTES = 8
private const val FIXTURE_VALIDITY_YEARS = 20

/**
 * A client identity in the format that the code at `0b9b96e54` wrote to `client.crt` and
 * `client.key`, before the pair was written through temporary files: an RSA 2048 pair, the
 * certificate as PEM text with LF line endings and the key as PKCS8 bytes. It is generated when a
 * test first asks for it, with Bouncy Castle and the JDK directly and not through the provider, so
 * that the tests pin the old format independently of the writer they check. No key is stored.
 */
internal object CurrentCodeIdentity {
    val certificatePem: ByteArray
    val keyPkcs8: ByteArray

    init {
        val bc = BouncyCastleProvider()
        val keyPair =
            KeyPairGenerator.getInstance("RSA", bc)
                .apply { initialize(FIXTURE_KEY_BITS) }
                .generateKeyPair()
        val snBytes = ByteArray(FIXTURE_SERIAL_BYTES).also { SecureRandom().nextBytes(it) }
        val now = Date()
        val expiry =
            Calendar.getInstance()
                .apply {
                    time = now
                    add(Calendar.YEAR, FIXTURE_VALIDITY_YEARS)
                }
                .time
        val name =
            X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, "NVIDIA GameStream Client").build()
        val holder =
            X509v3CertificateBuilder(
                    name,
                    BigInteger(snBytes).abs(),
                    now,
                    expiry,
                    Locale.ENGLISH,
                    name,
                    SubjectPublicKeyInfo.getInstance(keyPair.public.encoded),
                )
                .build(
                    JcaContentSignerBuilder("SHA256withRSA").setProvider(bc).build(keyPair.private)
                )
        val certificate = JcaX509CertificateConverter().setProvider(bc).getCertificate(holder)
        val pem =
            StringWriter().also { out -> JcaPEMWriter(out).use { it.writeObject(certificate) } }

        certificatePem = pem.toString().replace("\r", "").toByteArray(Charsets.US_ASCII)
        keyPkcs8 = keyPair.private.encoded
    }
}
