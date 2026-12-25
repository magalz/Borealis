package com.limelight.nvstream.http

import com.limelight.LimeLog
import com.limelight.nvstream.http.PairingCrypto.concatBytes
import com.limelight.nvstream.http.PairingCrypto.decryptAes
import com.limelight.nvstream.http.PairingCrypto.encryptAes
import com.limelight.nvstream.http.PairingCrypto.generateAesKey
import com.limelight.nvstream.http.PairingCrypto.saltPin
import com.limelight.nvstream.http.PairingCrypto.signData
import com.limelight.nvstream.http.PairingCrypto.verifySignature
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Arrays
import java.util.Locale
import org.xmlpull.v1.XmlPullParserException

class PairingManager(private val http: NvHTTP, cryptoProvider: LimelightCryptoProvider) {
    private val cert: X509Certificate? = cryptoProvider.clientCertificate
    private val pemCertBytes: ByteArray? = cryptoProvider.pemEncodedClientCertificate
    private val pk: PrivateKey? = cryptoProvider.clientPrivateKey

    private var serverCert: X509Certificate? = null

    enum class PairState {
        NOT_PAIRED,
        PAIRED,
        PIN_WRONG,
        FAILED,
        ALREADY_IN_PROGRESS,
    }

    private fun extractPlainCert(text: String): X509Certificate? {
        // Plaincert may be null if another client is already trying to pair
        val certText = HostXml.getXmlString(text, "plaincert", false)
        if (certText != null) {
            val certBytes = hexToBytes(certText)

            try {
                val cf = CertificateFactory.getInstance("X.509")
                return cf.generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate?
            } catch (e: CertificateException) {
                throw MalformedAnswerException("Malformed certificate in host response", e)
            }
        } else {
            return null
        }
    }

    private fun generateRandomBytes(length: Int): ByteArray {
        val rand = ByteArray(length)
        SecureRandom().nextBytes(rand)
        return rand
    }

    val pairedCert: X509Certificate?
        get() = serverCert

    @Throws(IOException::class, XmlPullParserException::class)
    fun pair(serverInfo: String, pin: String): PairState {
        val serverMajorVersion = http.getServerMajorVersion(serverInfo)
        LimeLog.info("Pairing with server generation: $serverMajorVersion")
        val hashAlgo: PairingHashAlgorithm =
            if (serverMajorVersion >= GEN7) {
                // Gen 7+ uses SHA-256 hashing
                Sha256PairingHash()
            } else {
                // Prior to Gen 7, SHA-1 is used
                Sha1PairingHash()
            }

        // Generate a salt for hashing the PIN
        val salt = generateRandomBytes(SALT_LENGTH)

        // Combine the salt and pin, then create an AES key from them
        val aesKey = generateAesKey(hashAlgo, saltPin(salt, pin))

        // The first phase starts nothing on the host that would need to be cancelled
        val getCert = requestServerCert(salt)
        if (!isPaired(getCert)) {
            return PairState.FAILED
        }

        // Save this cert for retrieval later
        val plainCert = extractPlainCert(getCert)
        serverCert = plainCert

        val state =
            if (plainCert == null) {
                // Attempting to pair while another device is pairing will cause GFE
                // to give an empty cert in the response.
                PairState.ALREADY_IN_PROGRESS
            } else {
                challengeServer(hashAlgo, aesKey, plainCert)
            }

        // From the server cert on, a pairing that does not end as PAIRED is cancelled on the host
        // (a request that fails with an exception is not: the exception goes up as it is)
        if (state != PairState.PAIRED) {
            http.unpair()
        }
        return state
    }

    private fun isPaired(response: String): Boolean =
        HostXml.getXmlString(response, "paired", true) == "1"

    // Send the salt and get the server cert. This doesn't have a read timeout
    // because the user must enter the PIN before the server responds
    private fun requestServerCert(salt: ByteArray): String =
        http.executePairingCommand(
            "phrase=getservercert&salt=" +
                bytesToHex(salt) +
                "&clientcert=" +
                bytesToHex(checkNotNull(pemCertBytes)),
            false,
        )

    // The phases after the server cert, up to the first one that ends the pairing
    private fun challengeServer(
        hashAlgo: PairingHashAlgorithm,
        aesKey: ByteArray,
        plainCert: X509Certificate,
    ): PairState {
        // Require this cert for TLS to this host
        http.setServerCert(plainCert)

        val challenge = sendClientChallenge(hashAlgo, aesKey) ?: return PairState.FAILED
        val secrets =
            sendServerChallengeResponse(hashAlgo, aesKey, challenge) ?: return PairState.FAILED
        return verifyServer(hashAlgo, plainCert, challenge, secrets)
            ?: sendClientPairingSecret(secrets.clientSecret)
    }

    // What the server answers to our challenge: its response to it, and its own challenge
    private class ChallengeExchange(
        val randomChallenge: ByteArray,
        val serverResponse: ByteArray,
        val serverChallenge: ByteArray,
    )

    // What the server answers to our response to its challenge: its signed secret
    private class SecretExchange(
        val clientSecret: ByteArray,
        val serverSecret: ByteArray,
        val serverSignature: ByteArray,
    )

    // Null when the server did not accept the challenge
    private fun sendClientChallenge(
        hashAlgo: PairingHashAlgorithm,
        aesKey: ByteArray,
    ): ChallengeExchange? {
        // Generate a random challenge and encrypt it with our AES key
        val randomChallenge = generateRandomBytes(CHALLENGE_LENGTH)
        val encryptedChallenge = encryptAes(randomChallenge, aesKey)

        // Send the encrypted challenge to the server
        val challengeResp =
            http.executePairingCommand("clientchallenge=" + bytesToHex(encryptedChallenge), true)
        if (!isPaired(challengeResp)) {
            return null
        }

        // Decode the server's response and subsequent challenge
        val encServerChallengeResponse =
            hexToBytes(checkNotNull(HostXml.getXmlString(challengeResp, "challengeresponse", true)))
        val decServerChallengeResponse = decryptAes(encServerChallengeResponse, aesKey)

        if (decServerChallengeResponse.size < hashAlgo.hashLength) {
            throw MalformedAnswerException("Short challenge response in host response")
        }

        // The challenge range can run past the end of a short answer: Arrays pads that with zeros.
        val serverResponse = Arrays.copyOfRange(decServerChallengeResponse, 0, hashAlgo.hashLength)
        val serverChallenge =
            Arrays.copyOfRange(
                decServerChallengeResponse,
                hashAlgo.hashLength,
                hashAlgo.hashLength + CHALLENGE_LENGTH,
            )
        return ChallengeExchange(randomChallenge, serverResponse, serverChallenge)
    }

    // Null when the server did not accept the response
    private fun sendServerChallengeResponse(
        hashAlgo: PairingHashAlgorithm,
        aesKey: ByteArray,
        challenge: ChallengeExchange,
    ): SecretExchange? {
        // Using another 16 bytes secret, compute a challenge response hash using the secret, our
        // cert sig, and the challenge
        val clientSecret = generateRandomBytes(SECRET_LENGTH)
        val challengeRespHash =
            hashAlgo.hashData(
                concatBytes(
                    concatBytes(challenge.serverChallenge, checkNotNull(cert).signature),
                    clientSecret,
                )
            )
        val challengeRespEncrypted = encryptAes(challengeRespHash, aesKey)
        val secretResp =
            http.executePairingCommand(
                "serverchallengeresp=" + bytesToHex(challengeRespEncrypted),
                true,
            )
        if (!isPaired(secretResp)) {
            return null
        }

        // Get the server's signed secret
        val serverSecretResp =
            hexToBytes(checkNotNull(HostXml.getXmlString(secretResp, "pairingsecret", true)))
        if (serverSecretResp.size < SECRET_LENGTH) {
            throw MalformedAnswerException("Short pairing secret in host response")
        }
        val serverSecret = Arrays.copyOfRange(serverSecretResp, 0, SECRET_LENGTH)
        val serverSignature =
            Arrays.copyOfRange(serverSecretResp, SECRET_LENGTH, serverSecretResp.size)
        return SecretExchange(clientSecret, serverSecret, serverSignature)
    }

    // The state that ends the pairing, or null when the server is who it says it is and the PIN
    // was right
    private fun verifyServer(
        hashAlgo: PairingHashAlgorithm,
        plainCert: X509Certificate,
        challenge: ChallengeExchange,
        secrets: SecretExchange,
    ): PairState? {
        // Ensure the authenticity of the data
        if (!verifySignature(secrets.serverSecret, secrets.serverSignature, plainCert)) {
            // Looks like a MITM
            return PairState.FAILED
        }

        // Ensure the server challenge matched what we expected (aka the PIN was correct)
        val serverChallengeRespHash =
            hashAlgo.hashData(
                concatBytes(
                    concatBytes(challenge.randomChallenge, plainCert.signature),
                    secrets.serverSecret,
                )
            )
        if (!Arrays.equals(serverChallengeRespHash, challenge.serverResponse)) {
            // Probably got the wrong PIN
            return PairState.PIN_WRONG
        }

        return null
    }

    // The last two phases: send the server our signed secret, then do the initial challenge
    private fun sendClientPairingSecret(clientSecret: ByteArray): PairState {
        val clientPairingSecret =
            concatBytes(clientSecret, signData(clientSecret, checkNotNull(pk)))
        val clientSecretResp =
            http.executePairingCommand(
                "clientpairingsecret=" + bytesToHex(clientPairingSecret),
                true,
            )
        if (!isPaired(clientSecretResp)) {
            return PairState.FAILED
        }

        // Do the initial challenge (seems necessary for us to show as paired)
        val pairChallenge = http.executePairingChallenge()
        if (!isPaired(pairChallenge)) {
            return PairState.FAILED
        }

        return PairState.PAIRED
    }

    companion object {
        private const val GEN7 = 7
        private const val SALT_LENGTH = 16
        private const val CHALLENGE_LENGTH = 16
        private const val SECRET_LENGTH = 16
        private const val PIN_DIGIT_VALUES = 10

        @JvmStatic
        fun generatePinString(): String {
            val r = SecureRandom()
            return String.format(
                null as Locale?,
                "%d%d%d%d",
                r.nextInt(PIN_DIGIT_VALUES),
                r.nextInt(PIN_DIGIT_VALUES),
                r.nextInt(PIN_DIGIT_VALUES),
                r.nextInt(PIN_DIGIT_VALUES),
            )
        }
    }
}
