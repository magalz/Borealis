---
status: accepted
date: 2026-12-24
decision-makers: João Pedro Magalhães
---

# 0064 Count a quit as done when the check fails at the network level

## Context and Problem Statement

After the PC accepts the cancel of a quit, Borealis asks the PC which game runs. Newer GeForce Experience versions answer the cancel with success even when the game belongs to another client, so the cancel's answer does not show whether the game ended, and the question is needed. In the Sprint 18a device round the PC accepted the cancel after 6.4 s, the question then timed out on connect after 5 s, and the quit showed as failed. The error screen offered "Try again" for a game that had ended. Should a failure of that question undo a quit that the PC accepted?

## Decision Drivers

* A quit that the PC accepted must not show as failed because the follow-up question could not reach the PC. Owner decision of 2026-12-23: a network failure of the check does not undo a quit that the PC accepted.
* A game that belongs to another client still runs after the cancel. The app must say so, with the error 599, because this client cannot end that game.
* An answer of the PC is an answer. Its errors reach the caller as before.

## Considered Options

* Keep showing the failure.
* Ask again once.
* Count the quit as done when the check fails at the network level.
* Drop the check.

## Decision Outcome

Chosen option: "Count the quit as done when the check fails at the network level", because it is the owner's rule of 2026-12-23, and it keeps the check where the check matters: a game of another client that still runs gives the error 599.

1. **A refused or failing cancel is a failure, as before.** A cancel that the PC refuses makes `quitApp` return false. A cancel request that fails with an `IOException` reaches the caller. In both cases no check follows.
2. **Another client's game is the error 599.** When the check finds a game running after the cancel, `quitApp` throws `HostHttpResponseException` with the code 599, as before.
3. **An answer of the PC reaches the caller as before.** An HTTP error status, a 404 (`FileNotFoundException`), an answer that cannot be read (`XmlPullParserException`) and a certificate mismatch (`CertificateMismatchException`) are thrown as before. A mismatch of the HTTPS check, and an HTTPS status 401, send the check to HTTP, and the HTTP answer decides. The mismatch reaches the caller only when that HTTP answer redirects to HTTPS. Since [ADR 0066](0066-treat-an-unreadable-answer-as-a-failed-request.md) an answer with a value that cannot be read (`MalformedAnswerException`) is one of these too.
4. **A network failure of the check counts as done.** Any other `IOException` of the check is a network failure: a timeout, a connection that fails, a connection that closes without an answer, or a TLS failure that is not a mismatch. The quit is done. The code logs one WARN, `quit check failed` with tag HOST, which has only the class of the error ([ADR 0062](0062-log-handled-exceptions-and-settle-the-behaviour-bound-places.md), decision 4). The record holds no address and no stack trace.
5. **The rule holds for every caller.** It is in `NvHTTP.quitApp`, so it applies to `NvConnection.quitAndLaunch`, where a quit that counts as done goes on to the launch of another game. It also applies to `ComputerAppRepository.quit`, which the Library's quit uses and which the in-game Quit reaches through `GameStreamActions`.

### Consequences

* Good, because a quit that the PC accepted no longer shows as failed when its check times out.
* Good, because the answers of the PC and the error 599 still reach the caller as before.
* Bad, because when the game belongs to another client and the check fails at the network level, the app shows the game as ended while it still runs. The WARN in the log is the only sign.

## Pros and Cons of the Options

### Keep showing the failure

* Good, because the app never reports a quit that it did not confirm.
* Bad, because a quit that the PC accepted shows as failed when the check times out, and the error screen offers "Try again" for a game that has ended.

### Ask again once

* Good, because a short timeout may pass on the second try.
* Bad, because the second question can time out too. The user waits longer for the same failure, and a quit that the PC accepted still shows as failed.

### Count the quit as done when the check fails at the network level (chosen)

* Good, because a quit that the PC accepted is reported as done, and the answers of the PC still decide the other cases.
* Bad, because a game of another client that still runs is reported as ended when the check cannot reach the PC.

### Drop the check

* Good, because there is no second question and no timeout to show.
* Bad, because newer GeForce Experience versions answer the cancel with success even when the game belongs to another client. Without the check, the app would report a quit that did not end the game, and it would never show the error 599.

## More Information

* Confirmation: `apps/android/app/src/test/kotlin/io/github/magalz/borealis/nvhttp/QuitCheckFailureTest.kt` pins each case of this record: a timeout, an `IOException` and a connection closed without an answer, each with one WARN and no address in it; the error 599; a refused cancel; a failing cancel; the status 401, another status and the 404; the certificate mismatch that is redirected to HTTPS and the one that takes the HTTP answer; and an answer that cannot be read. The device round (3.34, block F) checks the quit from the menu and the quit followed by a launch.
* Related: [0062](0062-log-handled-exceptions-and-settle-the-behaviour-bound-places.md) (the form of the WARN), [section 24 of the device validation](../development/device-validation.md#24-results-sprint-18a) (the Sprint 18a finding, BORE-102), and [roadmap, Sprint 18c](../roadmap.md#sprint-18c-the-behaviour-bound-places-of-the-converted-code).
