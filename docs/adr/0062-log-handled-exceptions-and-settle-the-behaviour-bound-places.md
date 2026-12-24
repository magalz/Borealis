---
status: accepted
date: 2026-12-24
decision-makers: João Pedro Magalhães
---

# 0062 Log handled exceptions, and settle the behaviour-bound places of the converted code

## Context and Problem Statement

Sprint 18c settles the places marked `(Sprint 18c backlog)` in the converted code: the ones that a refactor could not clear without changing behaviour or the ABI (see the [roadmap](../roadmap.md#sprint-18c-the-behaviour-bound-places-of-the-converted-code)). Many of them call `printStackTrace`. Others are generic catches, deprecated calls, lint suppressions and signatures bound to the JNI. Several tasks clear them at the same time. What becomes of a printed exception, a generic catch, a deprecated call and a place that cannot change?

## Decision Drivers

* A failure that the app handles must be in the log file and in the diagnostic bundle.
* Public addresses and those of internet overlays such as Tailscale must not be in the logs. Local addresses may be (owner, 2026-10-24).
* The `Redactor` masks addresses only when the user turns "Mask addresses" on ([0050](0050-diagnostics-audit-and-interim-settings.md) decision 4).
* Tasks that run in parallel must treat the same kind of place in the same way.

## Considered Options

* Keep printing.
* Log every exception in full everywhere.
* Log only the class of the exception everywhere.
* Log the class in the network, pairing and identity code, and the exception everywhere else (chosen).

## Decision Outcome

Chosen option: "Log the class in the network, pairing and identity code, and the exception everywhere else", because it keeps the stack traces that diagnose the decoder, audio, input and app failures, and keeps out of the log the messages that can hold an address.

1. **A handled exception is one `BorealisLog` record, never `printStackTrace`.** The standard error stream reaches only logcat, so the log file and the diagnostic bundle miss it, and nothing redacts it. Where a `LimeLog` line beside the print says the same thing, the two become one record, under the tag of decision 3 and at the level of decision 2, whatever the level of the old line was. A condition around the print stays. The debug-only HTTP log keeps its `LimeLog` line, which writes the URL and the error, and loses the print beside it: what that line may write is Sprint 19's. A catch that throws again logs nothing: the place that handles the exception in the end logs it, and the author checks that it does. A catch that throws again only sometimes logs when it does not.
2. **Level.**
   * WARN when the app handles the exception and goes on. This is the usual case.
   * ERROR when what the user asked for fails because of it, as when it ends the stream.
   * DEBUG when it is part of normal use or repeats (an interrupted wait, a poll that fails for any reason), and for a try that a later try or a fallback of the same operation replaces. When the last try fails too, that one is WARN or ERROR. Release builds write INFO and above unless the user turns "Verbose logging" on, so it cannot fill the file.
3. **Tag by package.** Pairing, `binding/crypto` and the client identity are PAIR, whatever package holds them. The rest goes by package:

   | Code | Tag |
   | --- | --- |
   | `nvstream/http`, `nvstream/wol`, `computers` | HOST |
   | `NvConnection` | LAUNCH |
   | `binding/video` | VIDEO |
   | `binding/audio` | AUDIO |
   | `binding/input` | INPUT |
   | `Game`, `utils` | APP |

4. **Every record with the tag HOST, PAIR or LAUNCH, and every record about the certificate of a host, has only the class of the exception** (`"error" to e.javaClass.simpleName`, as `NvConnection` and `ComputerHostRepository` do today), not its message or stack trace. The tag decides, so a place of `computers` that only writes a file follows the rule too. A record about a host's certificate keeps the tag of its package; it is in the rule because the certificate identifies the host. The message of a network exception can hold an address, and the mask for public and Tailscale addresses comes in Sprint 19. All other code logs the exception itself:

   | Record | Call |
   | --- | --- |
   | WARN with the exception | `BorealisLog.w(tag, message, e, fields)` |
   | ERROR with the exception | `BorealisLog.e(tag, message, e, fields)` |
   | DEBUG with the exception | `BorealisLog.log(LogLevel.DEBUG, tag, message, throwable = e)` |
   | Class only, VERBOSE to WARN | `BorealisLog.v`, `d`, `i` or `w` `(tag, message, "error" to e.javaClass.simpleName)` |
   | Class only, ERROR | `BorealisLog.e(tag, message, null, "error" to e.javaClass.simpleName)` |

5. **A generic catch is narrowed when it is known what the call throws.** Around codecs, vendor APIs and calls that are known to throw undocumented exceptions it stays, with the reason. A catch for something that cannot happen is removed when the caller could not go on anyway, also when it wraps the exception in another one: no Android is without AES, SHA-1 or SHA-256. A catch that wraps a failure that can happen keeps the wrapper, because a caller may expect its type.
6. **A deprecated call is swapped when a call with the same effect exists from Android 9 (API 28)**, directly, through `androidx.core`, or behind a version check. Both sides of a check are tested. With no equal call, it stays with the reason.
7. **A place that stays has one form:** `// Kept (BORE-N): <reason>` on the suppression, at the narrowest scope that works. `BORE-N` is the card of the task that keeps it. The signatures bound to the JNI or to a frozen interface are kept this way and do not change.

### Consequences

* Good, because a handled exception reaches the log file and the diagnostic bundle, through the `Redactor`.
* Good, because each place ends either changed or with a written reason.
* Bad, because the stack trace of a network failure is not in the log, so the message of the record must say what was being done.
* Neutral: a `LimeLog` line that becomes a record moves from the tag UPSTREAM to the tag of its package.
* Neutral: Sprint 19 can lift decision 4 when the `Redactor` masks the public and Tailscale addresses.
* Neutral: the `(Sprint 18d backlog)` markers stay for the class splits.

## Pros and Cons of the Options

### Keep printing

* Good, because nothing changes.
* Bad, because the log file and the diagnostic bundle miss the failure, and nothing redacts what is printed.

### Log every exception in full everywhere

* Good, because every failure has its stack trace.
* Bad, because a public or Tailscale address in the message of a network exception would reach the log file and the bundle unless the user had turned "Mask addresses" on.

### Log only the class of the exception everywhere

* Good, because no address can get into the log through an exception.
* Bad, because the decoder, audio, input and app failures lose the stack trace that diagnoses them.

### Log the class in the network, pairing and identity code, and the exception everywhere else (chosen)

* Good, because the stack trace is kept where the message is not expected to hold an address.
* Bad, because there are two forms, and a network failure is harder to diagnose.

## More Information

* Related: [0050](0050-diagnostics-audit-and-interim-settings.md) (diagnostics, log levels and address masking).
* Related: [0059](0059-convert-the-inherited-java-to-kotlin.md) (the conversion that left the marked places).
* Related: [roadmap, Sprint 19](../roadmap.md#sprint-19-secops) (the address rule and its mask).
