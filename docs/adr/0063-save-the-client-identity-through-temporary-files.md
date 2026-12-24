---
status: accepted
date: 2026-12-24
decision-makers: João Pedro Magalhães
---

# 0063 Save the client identity through temporary files and recover it on load

## Context and Problem Statement

The client identity is a certificate in `client.crt` and a key in `client.key`, both in the app's files. A paired PC knows the client by this pair. The old save opened `client.crt` for writing, which truncates it, and only then wrote the key, so a failure or a crash in between left half a pair, and every PC had to be paired again. A read that failed was treated as "no file", so a new pair was generated and saved over the good one. How should the pair be saved and recovered, so that a failed write, a failed close or a crash does not cost the pairing?

## Decision Drivers

* Pairing must survive a failed write, a failed close and a crash.
* Two files cannot be renamed in one step.
* A pair saved by an earlier version must load unchanged, and no file of it is rewritten.
* The file names and formats stay: `client.crt` and `client.key`, a PEM certificate with UNIX line ends, and a PKCS8 key.
* A read that fails must never replace a saved pair.

## Considered Options

* Keep writing in place.
* Put both halves in one new file: one atomic rename, but a new format, a migration of every paired install, and an older build could no longer read it.
* Write temporary files, rename the certificate and then the key, and recover on load.

## Decision Outcome

Chosen option: "Write temporary files, rename the certificate and then the key, and recover on load", because it keeps the file names and formats, loads the pairs of earlier versions unchanged, and leaves a complete pair on disk after every step of the save.

1. **Save order.** The save writes `client.crt.tmp` and then `client.key.tmp`, and syncs each file (`FileDescriptor.sync`) before it closes it. It then renames the certificate temporary file onto `client.crt`, and then the key temporary file onto `client.key`. A failure up to the first rename deletes both temporary files and leaves the saved pair as it was. The code syncs the files; it does not sync the directory after the renames.
2. **A complete pair after the first rename.** After the first rename the certificate on disk is the new one, and the new key is in `client.key.tmp`, which was synced before the first rename. The new pair is therefore complete on disk. A rename is atomic, so no state after the first rename lacks one half of the new pair. A crash or a failed second rename leaves that pair, and the next load recovers it.
3. **Load order.** The load reads `client.crt` and `client.key`. When they are not a pair, it reads `client.key.tmp` and takes the certificate with it. When that pair parses and matches, the temporary key is renamed onto `client.key` and the temporary certificate is deleted. When the rename fails, the key stays in its temporary file, and the next load takes it again. A pair that loads from the two saved files deletes both temporary files.
4. **A pair is used only when both halves parse and match.** The certificate must parse as X.509, the key must parse as a PKCS8 RSA key, and their moduli must be equal. A certificate and a key of two pairs are never loaded together.
5. **Three states of a read stay apart.** A file is missing, read, or failed. A short read is a failed read. A missing file is not a failed read.
6. **A failed read never leads to a write over or a removal of a saved file.** When a file exists and cannot be read, no pair is saved, and no saved file is renamed over or deleted. When the certificate and the temporary key make a pair, and only the key file failed to read, that pair is used for the run, the temporary key is left where it is, and the record is DEBUG.
7. **An unsaved pair for the process.** When no pair can be used and a file could not be read, the process generates one pair that is not saved, and every provider of the process whose read fails for the same path takes that pair. The process logs one WARN with the class of the error (tag PAIR, "Could not read the saved client identity; it is kept on disk and not replaced"). A provider made after the files can be read again takes the saved pair.
8. **A corrupt or missing pair is replaced.** When no file failed to read and no pair can be made from the files (a file is missing or corrupt, or the halves belong to two pairs), a new pair is generated and saved in place of the files that are there. When the save fails, the generated pair is used for the run, and one WARN with the class of the error is logged (tag PAIR, "Error while saving the generated key pair").

### Consequences

* Good, because a failed write, a failed close or a crash leaves the saved pair on disk, or the new pair once its certificate is renamed, and the pairs of earlier versions load unchanged.
* Good, because a failed read no longer replaces a saved pair.
* Bad, because while a read keeps failing, a paired PC sees an unknown client at each start, and a pairing made in that time is lost, until the file can be read or the app's data is cleared.
* Bad, because an unreadable temporary key also blocks a save, when the two saved files give no pair.
* Bad, because a missing or corrupt pair is still replaced without any signal to the user: nothing in this code reaches the user, and every host pairs again. The log has `LimeLog` lines for the steps (tag UPSTREAM).
* Open, not decided here: the directory is not synced after the renames.
* Neutral: the unique id file of `IdentityManager` is not part of this decision. Requests send a fixed id, and BORE-186 removes the unused one.

## Pros and Cons of the Options

### Keep writing in place

* Good, because nothing changes, and the format stays.
* Bad, because a failed write or a crash between the two files leaves half a pair, and a failed read is treated as "no file".

### Put both halves in one new file

* Good, because one atomic rename covers the pair.
* Bad, because it is a new format: every paired install migrates, and an older build can no longer read the file.

### Write temporary files, rename the certificate and then the key, and recover on load (chosen)

* Good, because the file names and formats stay, the pairs of earlier versions load unchanged, and a complete pair is on disk after each step.
* Bad, because the load needs recovery code for the window between the two renames, and the directory is not synced after the renames.

## More Information

* Confirmation: the tests in `apps/android/app/src/test/kotlin/io/github/magalz/borealis/crypto/`. `AndroidCryptoProviderWriteSafetyTest` covers the failed writes, the renames and the crashes between them. `AndroidCryptoProviderReadFailureTest` covers the reads that fail, the unsaved pair and its WARN. `AndroidCryptoProviderWholePairTest` covers a certificate and a key of two pairs. `AndroidCryptoProviderPairOnDiskTest` covers a pair that the previous version wrote. `IdentitySaveLogTest` covers a pair that cannot be saved. On the device, the update step of the round (3.34, block A) checks the upgrade over a paired install.
* Related: [0062](0062-log-handled-exceptions-and-settle-the-behaviour-bound-places.md) (the WARN and the class of the error), and [roadmap, Sprint 18c](../roadmap.md#sprint-18c-the-behaviour-bound-places-of-the-converted-code).
