package com.limelight.binding.video

/** Whether the name of a decoder starts with one of the prefixes, in any case. */
internal fun matchesDecoderPrefix(prefixes: List<String>, decoderName: String): Boolean {
    for (badPrefix in prefixes) {
        if (decoderName.length >= badPrefix.length) {
            val prefix = decoderName.substring(0, badPrefix.length)
            if (prefix.equals(badPrefix, ignoreCase = true)) {
                return true
            }
        }
    }

    return false
}
