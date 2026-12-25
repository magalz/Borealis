---
status: accepted
date: 2026-12-25
decision-makers: João Pedro Magalhães
---

# 0066 Treat an answer that cannot be read as a failed request

## Context and Problem Statement

`NvHTTP` and `PairingManager` read numbers, ports, hex text, certificates and signatures from the answers of a PC. A value that could not be read left as a `NumberFormatException`, a `RuntimeException` or an index error. The poll threads and the pairing catch only `IOException` and `XmlPullParserException`, so the app closed (BORE-185, BORE-187). A device on the network can send such an answer before any pairing is trusted. How does the app treat it?

## Decision Drivers

* No answer of a PC closes the app.
* Threads and callers that already handle a failed request need no new case.
* What a real LuminalShine, Sunshine or GeForce Experience host sends is read as before.

## Considered Options

* Catch every exception in the poll threads and in the pairing.
* Read a default value instead of the bad one.
* Turn it into an `IOException` of its own where the value is read.

## Decision Outcome

Chosen option: "Turn it into an `IOException` of its own where the value is read", because the callers already treat an `IOException` as a failed request, and an error in our own code still shows itself.

1. **`MalformedAnswerException` is an `IOException`.** It is thrown where the value is read, and its message names the field and never holds the text of the PC.
2. **A missing value keeps its default.** Only a value that is present and cannot be read is malformed. A port outside its range is one.
3. **A poll with a malformed answer counts as no answer.** Another address of the same PC can still show it online.
4. **A pairing with a malformed answer fails,** with the pairing error on the screen. Nothing is stored for that PC.
5. **For the check after a quit it is an answer of the PC,** not a network failure ([ADR 0064](0064-count-a-quit-as-done-when-the-check-fails.md), decision 3).
6. **The log gets the class only:** one DEBUG record for a poll and one WARN for a pairing, under [ADR 0062](0062-log-handled-exceptions-and-settle-the-behaviour-bound-places.md), decision 4.

### Consequences

* Good, because a broken or hostile device can no longer close the app.
* Good, because the poll threads always end, so nothing waits for a poll that died.
* Bad, because a host that sends one bad value shows as offline, where some bad values were ignored before.

## Pros and Cons of the Options

### Catch every exception in the poll threads and in the pairing

* Good, because it is one change in each place.
* Bad, because it also hides errors in our own code.

### Read a default value instead of the bad one

* Good, because the PC still shows as online.
* Bad, because the app goes on with a value that the PC did not send, such as a wrong port.

### Turn it into an `IOException` of its own where the value is read (chosen)

* Good, because no caller changes.
* Bad, because every new value that is read must go through the same check.
