package com.limelight.nvstream.http

import java.io.IOException

/** An answer of a host that cannot be read: the request failed. */
internal class MalformedAnswerException(message: String, cause: Throwable? = null) :
    IOException(message, cause)
