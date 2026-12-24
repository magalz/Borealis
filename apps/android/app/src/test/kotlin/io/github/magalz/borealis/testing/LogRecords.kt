package io.github.magalz.borealis.testing

import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogRecord
import io.github.magalz.borealis.logging.LogTag

/** A record as one line, for an exact assertion: it shows that nothing else was written. */
internal fun LogRecord.line(): String = "$level $tag $message $fields $stackTrace"

/** The records with [tag], each as one [line]. */
internal fun RecordingLog.lines(tag: LogTag): List<String> =
    records.filter { it.tag == tag }.map { it.line() }
