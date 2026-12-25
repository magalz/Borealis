package com.limelight.nvstream.http

private const val HEX_RADIX = 16
private const val NIBBLE_BITS = 4
private const val BYTE_MASK = 0xFF
private const val NIBBLE_MASK = 0x0F

private const val HEX_DIGITS = "0123456789ABCDEF"

internal fun bytesToHex(bytes: ByteArray): String {
    val hexChars = CharArray(bytes.size * 2)
    for (j in bytes.indices) {
        val v = bytes[j].toInt() and BYTE_MASK
        hexChars[j * 2] = HEX_DIGITS[v ushr NIBBLE_BITS]
        hexChars[j * 2 + 1] = HEX_DIGITS[v and NIBBLE_MASK]
    }
    return String(hexChars)
}

internal fun hexToBytes(s: String): ByteArray {
    val len = s.length
    if (len % 2 != 0) {
        throw MalformedAnswerException("Illegal string length: $len")
    }

    val data = ByteArray(len / 2)
    for (i in 0 until len step 2) {
        data[i / 2] = ((hexDigit(s[i]) shl NIBBLE_BITS) + hexDigit(s[i + 1])).toByte()
    }
    return data
}

private fun hexDigit(digit: Char): Int {
    val value = Character.digit(digit, HEX_RADIX)
    if (value < 0) {
        throw MalformedAnswerException("Malformed hex text in host response")
    }
    return value
}
