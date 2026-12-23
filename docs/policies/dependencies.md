# Dependency policy

Rules for adding, pinning and updating third-party code. Borealis is
GPL-3.0, so every dependency must be licence-compatible with it.

## Licence allowlist

Dependencies that are linked into, bundled with, or shipped alongside a
release must use one of these licences (SPDX identifiers):

| Licence | Notes |
| --- | --- |
| Apache-2.0 | Compatible with GPL-3.0 (not with GPL-2.0-only). |
| MIT | |
| BSD-2-Clause, BSD-3-Clause | |
| ISC | |
| Zlib | |
| OFL-1.1 | Fonts and font-like assets only. |
| CC-BY-4.0 | Fonts only, with the credit shown in the app and in [NOTICE](../../NOTICE). Allowed by [ADR 0058](../adr/0058-appearance-and-reading-options.md) (Luciole). |
| GPL-3.0-only, GPL-3.0-or-later | Same licence as the project. |
| LGPL-2.1-or-later, LGPL-3.0-only, LGPL-3.0-or-later | Dynamic or replaceable linking only; check the specific terms. |
| MPL-2.0 | File-level copyleft; allowed. |
| GPL-2.0 with Classpath Exception | Only where required by the Android toolchain. |

Anything else, including GPL-2.0-only, AGPL, "non-commercial" licences,
unlicensed code and code with a custom or unclear licence, needs an explicit
decision by the owner recorded in an ADR before it is added.

Development-only tools that are not shipped (formatters, linters, test
libraries) are not subject to the allowlist but must not be incompatible with
running in CI.

The licence check (licensee, `./gradlew licensee`, also part of `check`) runs in
CI. It enforces a stricter subset of this allowlist, set in
`apps/android/build-logic/src/main/kotlin/io/github/magalz/borealis/buildlogic/BorealisLicenses.kt`:
Apache-2.0, MIT, BSD-2-Clause, BSD-3-Clause, ISC and Zlib, plus two licences
that a POM names only by URL and that are allowed by URL with a reason each:
JCodec (BSD-2-Clause) and Bouncy Castle (MIT). A Gradle dependency whose licence
is in the table above but not in that subset (OFL-1.1, GPL-3.0, LGPL, MPL-2.0,
GPL-2.0 with Classpath Exception) fails the build until the subset is widened.
Widening it needs a build change in `BorealisLicenses.kt`. The generated
third-party list and the CycloneDX SBOM are the authoritative inventory;
[NOTICE](../../NOTICE) is a summary.

## Adding a dependency

Every new dependency needs, in the PR description:

1. **Reason:** what problem it solves and why a small amount of own code or an
   existing dependency does not.
2. **Licence:** the SPDX identifier and that it is on the allowlist.
3. **Maintenance:** last release, activity, and who maintains it.
4. **Footprint:** size, transitive dependencies, permissions, native code.
5. **Alternatives considered.**

Prefer fewer dependencies. Do not add a dependency for a single helper
function. Dependencies for security-sensitive areas (crypto, TLS, parsing
untrusted input) need extra care; prefer platform or already-present
libraries.

## Pinning

- Gradle: exact versions in the version catalog; no dynamic versions (`+`,
  `latest`, ranges). Use dependency verification or locking where the
  tooling supports it.
- GitHub Actions: pin third-party actions to a full commit SHA with a version
  comment.
- C++ (`core/`): pin tool and library versions in CMake or the lockfile used;
  fetch third-party sources only at pinned tags or hashes.
- Submodules and subtrees point at a specific commit or tag.
- Prebuilt native libraries (for example OpenSSL, Opus) record where and how
  they were built.

## Updates (Dependabot)

- Dependabot is enabled weekly for Borealis-owned Gradle dependencies and GitHub
  Actions. Until the independence milestone ([ADR 0047](../adr/0047-harvest-upstream-then-emancipate.md)),
  it also updates the Gradle wrapper, Kotlin and the dependencies inherited from
  upstream, which the version catalog declares since Sprint 8. AGP stays ignored
  until it is declared in one place. Kotlin may lead the version bundled with
  AGP when CI passes. Two rules hold versions back: Kotlin 2.5 and later, until Hilt reads
  its metadata (google/dagger#5415, BORE-170 removes the rule), and KSP 2.3.13 only (BORE-151). The vendored moonlight-common-c (`core/third_party/`, [ADR 0054](../adr/0054-declare-independence-from-moonlight.md)) is not
  tracked by Dependabot; it changes only by a reviewed Borealis commit or an upstream fix cherry-picked on purpose (see
  [core/third_party/README.md](../../core/third_party/README.md)).
- Security updates are raised immediately.
- Lint does not check for newer versions, because the result would change with
  the date and a build would not be reproducible; Dependabot does (AGP excepted,
  see above). The checks are turned off in the convention plugins; see
  [building](../development/building.md#lint-baseline).
- Updates arrive as PRs and go through the normal CI. Group low-risk updates;
  review major updates individually.
- The dependency review check (`.github/workflows/security.yml`) blocks PRs
  that introduce a dependency with a known vulnerability of moderate severity or
  higher. It has no licence list; the licence check is `licensee` in the build
  (see the allowlist above).
- CodeQL runs in CI, and the CycloneDX SBOM (Gradle `:app:cyclonedxDirectBom` plus the hand-maintained `apps/android/sbom/native-components.cdx.json`) is
  regenerated on every release.

## Removing and replacing

Remove dependencies that are no longer used in the same PR that drops their
last use. Replacing one dependency with another follows the same rules as
adding one.

## Upstream Moonlight dependencies

Dependencies imported with the Moonlight subtree are listed in
[NOTICE](../../NOTICE). Version bumps that come with an upstream sync follow
[upstream-sync.md](upstream-sync.md). Dependencies that came with upstream (in
the version catalog `apps/android/gradle/libs.versions.toml`, the root
`build.gradle` and the jni libraries)
are updated by Dependabot as described under Updates, per
[ADR 0047](../adr/0047-harvest-upstream-then-emancipate.md). Upstream syncs
resolve conflicts with a later update by taking the newer version.
