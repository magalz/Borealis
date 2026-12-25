package com.limelight.nvstream.http

import java.security.GeneralSecurityException
import java.security.Key
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.util.Arrays
import org.bouncycastle.crypto.BlockCipher
import org.bouncycastle.crypto.engines.AESLightEngine
import org.bouncycastle.crypto.params.KeyParameter

private const val SHA1_LENGTH = 20
private const val SHA256_LENGTH = 32
private const val AES_KEY_LENGTH = 16

internal interface PairingHashAlgorithm {
    val hashLength: Int

    fun hashData(data: ByteArray): ByteArray
}

internal class Sha1PairingHash : PairingHashAlgorithm {
    override val hashLength: Int
        get() = SHA1_LENGTH

    override fun hashData(data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-1")
        return md.digest(data)
    }
}

internal class Sha256PairingHash : PairingHashAlgorithm {
    override val hashLength: Int
        get() = SHA256_LENGTH

    override fun hashData(data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(data)
    }
}

internal object PairingCrypto {
    fun saltPin(salt: ByteArray, pin: String): ByteArray {
        val saltedPin = ByteArray(salt.size + pin.length)
        System.arraycopy(salt, 0, saltedPin, 0, salt.size)
        System.arraycopy(pin.toByteArray(Charsets.UTF_8), 0, saltedPin, salt.size, pin.length)
        return saltedPin
    }

    @Throws(NoSuchAlgorithmException::class)
    private fun getSha256SignatureInstanceForKey(key: Key): Signature =
        when (checkNotNull(key.algorithm)) {
            "RSA" -> Signature.getInstance("SHA256withRSA")
            "EC" -> Signature.getInstance("SHA256withECDSA")
            else -> throw NoSuchAlgorithmException("Unhandled key algorithm: " + key.algorithm)
        }

    // The three exceptions that the Java caught together are all GeneralSecurityExceptions.
    fun verifySignature(
        data: ByteArray,
        signature: ByteArray,
        cert: Certificate,
    ): Boolean {
        try {
            val sig = getSha256SignatureInstanceForKey(cert.publicKey)
            sig.initVerify(cert.publicKey)
            sig.update(data)
            return sig.verify(signature)
        } catch (e: GeneralSecurityException) {
            throw MalformedAnswerException("Unreadable signature or key in host response", e)
        }
    }

    // Kept (BORE-178): the wrapped failure of the client's own key stays until a caller handles
    // it.
    @Suppress("TooGenericExceptionThrown")
    fun signData(data: ByteArray, key: PrivateKey): ByteArray {
        try {
            val sig = getSha256SignatureInstanceForKey(key)
            sig.initSign(key)
            sig.update(data)
            return sig.sign()
        } catch (e: GeneralSecurityException) {
            throw RuntimeException(e)
        }
    }

    private fun performBlockCipher(blockCipher: BlockCipher, input: ByteArray): ByteArray {
        val blockSize = blockCipher.blockSize
        val blockRoundedSize = (input.size + (blockSize - 1)) and (blockSize - 1).inv()

        val blockRoundedInputData = Arrays.copyOf(input, blockRoundedSize)
        val blockRoundedOutputData = ByteArray(blockRoundedSize)

        for (offset in 0 until blockRoundedSize step blockSize) {
            blockCipher.processBlock(
                blockRoundedInputData,
                offset,
                blockRoundedOutputData,
                offset,
            )
        }

        return blockRoundedOutputData
    }

    fun decryptAes(encryptedData: ByteArray, aesKey: ByteArray): ByteArray {
        val aesEngine: BlockCipher = AESLightEngine()
        aesEngine.init(false, KeyParameter(aesKey))
        return performBlockCipher(aesEngine, encryptedData)
    }

    fun encryptAes(plaintextData: ByteArray, aesKey: ByteArray): ByteArray {
        val aesEngine: BlockCipher = AESLightEngine()
        aesEngine.init(true, KeyParameter(aesKey))
        return performBlockCipher(aesEngine, plaintextData)
    }

    fun generateAesKey(hashAlgo: PairingHashAlgorithm, keyData: ByteArray): ByteArray =
        Arrays.copyOf(hashAlgo.hashData(keyData), AES_KEY_LENGTH)

    fun concatBytes(a: ByteArray, b: ByteArray): ByteArray {
        val c = ByteArray(a.size + b.size)
        System.arraycopy(a, 0, c, 0, a.size)
        System.arraycopy(b, 0, c, a.size, b.size)
        return c
    }
}
