package com.limelight.nvstream.http

import io.github.magalz.borealis.host.pairing.TlsAudit
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * The TLS identity of a client of one host: what it presents, and what it accepts from the host.
 */
internal class HostTls(
    cryptoProvider: LimelightCryptoProvider,
    var serverCert: X509Certificate?,
    private val hostName: () -> String,
) {
    // BOREALIS: set when the latest HTTPS request met another certificate than the pinned one; the
    // HTTP fallback after it keeps the flag (host.failure)
    @Volatile
    var certificateMismatch = false
        private set

    private val keyManager: X509KeyManager
    private val defaultTrustManager: X509TrustManager
    private val trustManager: X509TrustManager
    val hostnameVerifier: HostnameVerifier

    init {
        keyManager =
            object : X509KeyManager {
                override fun chooseClientAlias(
                    keyTypes: Array<String>?,
                    issuers: Array<Principal>?,
                    socket: Socket?,
                ): String = "Limelight-RSA"

                override fun chooseServerAlias(
                    keyType: String?,
                    issuers: Array<Principal>?,
                    socket: Socket?,
                ): String? = null

                override fun getCertificateChain(alias: String?): Array<X509Certificate?> =
                    arrayOf(cryptoProvider.clientCertificate)

                override fun getClientAliases(
                    keyType: String?,
                    issuers: Array<Principal>?,
                ): Array<String>? = null

                override fun getPrivateKey(alias: String?): PrivateKey? =
                    cryptoProvider.clientPrivateKey

                override fun getServerAliases(
                    keyType: String?,
                    issuers: Array<Principal>?,
                ): Array<String>? = null
            }

        defaultTrustManager = getDefaultTrustManager()
        trustManager =
            object : X509TrustManager {
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()

                override fun checkClientTrusted(certs: Array<X509Certificate>, authType: String) {
                    error("Should never be called")
                }

                @Throws(CertificateException::class)
                override fun checkServerTrusted(certs: Array<X509Certificate>, authType: String) {
                    try {
                        // Try the default trust manager first to allow pairing with certificates
                        // that chain up to a trusted root CA. This will raise CertificateException
                        // if the certificate is not trusted (expected for GFE's self-signed certs).
                        defaultTrustManager.checkServerTrusted(certs, authType)
                    } catch (e: CertificateException) {
                        // Check the server certificate if we've paired to this host
                        val pinned = this@HostTls.serverCert
                        if (certs.size == 1 && pinned != null) {
                            if (certs[0] != pinned) {
                                // BOREALIS: audit trail
                                TlsAudit.certificateChanged(
                                    this@HostTls.hostName(),
                                    certs[0],
                                    pinned,
                                )
                                this@HostTls.certificateMismatch = true // BOREALIS
                                throw CertificateException("Certificate mismatch")
                            }
                        } else {
                            // The cert chain doesn't look like a self-signed cert or we don't have
                            // a certificate pinned, so re-throw the original validation error.
                            // BOREALIS: audit trail
                            TlsAudit.failure(this@HostTls.hostName(), e)
                            throw e
                        }
                    }
                }
            }

        hostnameVerifier = HostnameVerifier { hostname, session ->
            try {
                val certificates = session.peerCertificates
                if (certificates.size == 1 && certificates[0] == this@HostTls.serverCert) {
                    // Allow any hostname if it's our pinned cert
                    return@HostnameVerifier true
                }
            } catch (e: SSLPeerUnverifiedException) {
                BorealisLog.d(
                    LogTag.HOST,
                    "could not read the certificate of the TLS peer",
                    "error" to e.javaClass.simpleName,
                )
            }

            // Fall back to default HostnameVerifier for validating CA-issued certs
            HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session)
        }
    }

    fun forgetMismatch() {
        certificateMismatch = false
    }

    // This hack is Android-specific but we do it on all platforms
    // because it doesn't really matter
    // Kept (BORE-178): the RuntimeException wraps a TLS setup failure that can happen.
    @Suppress("TooGenericExceptionThrown")
    fun performAndroidTlsHack(client: OkHttpClient): OkHttpClient {
        // Doing this each time we create a socket is required
        // to avoid the SSLv3 fallback that causes connection failures
        try {
            val sc = SSLContext.getInstance("TLS")
            sc.init(
                arrayOf<KeyManager>(keyManager),
                arrayOf<TrustManager>(trustManager),
                SecureRandom(),
            )
            return client.newBuilder().sslSocketFactory(sc.socketFactory, trustManager).build()
        } catch (e: GeneralSecurityException) {
            throw RuntimeException(e)
        }
    }

    private companion object {
        // Kept (BORE-178): the RuntimeException wraps a trust manager failure that can happen.
        @Suppress("TooGenericExceptionThrown")
        private fun getDefaultTrustManager(): X509TrustManager {
            try {
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                tmf.init(null as KeyStore?)

                for (tm in tmf.trustManagers) {
                    if (tm is X509TrustManager) {
                        return tm
                    }
                }
            } catch (e: GeneralSecurityException) {
                throw RuntimeException(e)
            }

            error("No X509 trust manager found")
        }
    }
}
