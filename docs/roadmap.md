# Roadmap

This page holds the order of the coming work and the backlog. It describes
the plan. It does not promise dates.

How the roadmap is used:

- The order on this page is the plan. Items are taken in this order unless
  the owner changes it.
- Each task that enters a sprint gets an itsaplan card, a subtask of the sprint's Phase card (from
  Sprint 17b; GitHub issues before it).
- The phase pull request closes those cards from its summary, with one `- Fixes BORE-N: ...` line
  per card (see [orchestration, itsaplan](development/orchestration.md#itsaplan)).
- This page is updated when a sprint is planned or merged.

## Done

- **Phase 1, Sprint 1 (PR #8):** the foundation and LuminalShine protocol
  compatibility.
- **Phase 2, Sprints 2 to 10 (PRs #9 to #13, #19, #20, #32 and #45):**
  - Sprint 2 (PR #9): observability, the audit trail, Phase 1 follow-ups and
    release preparation.
  - Sprint 3 (PR #10): Sprint 2 follow-ups and the Phase 2 UX proposal
    ([ADR 0052](adr/0052-structure-the-phase-2-ui.md),
    [proposal](ux/phase-2-proposal.md)).
  - Sprint 4 (PR #11): the Compose foundation, the Library screens and the
    second-device join.
  - Sprint 5 (PR #12): independence from upstream
    ([ADR 0054](adr/0054-declare-independence-from-moonlight.md)), the stream
    screens and the in-game menu.
  - Sprint 6 (PR #13): Settings, Privacy and diagnostics, the audit trail
    viewer and Send to phone, in Compose
    ([ADR 0055](adr/0055-settings-storage-and-the-phase-2-settings-screen.md)).
  - Sprint 7 (PR #19): follow-ups and backlog, the gamepad mouse pointer speed
    and the visual refinement pass. See the
    [Sprint 7 items](#sprint-7-follow-ups-and-backlog).
  - Sprint 8 (PR #20): tidy-up. See the
    [Sprint 8 items](#sprint-8-tidy-up).
  - Sprint 9 (PR #32): UX polish and the handheld. See the
    [Sprint 9 items](#sprint-9-ux-polish-and-the-handheld).
  - Sprint 10 (PR #45): UX and accessibility. See the
    [Sprint 10 items](#sprint-10-ux-and-accessibility).

### Sprint 7: follow-ups and backlog

Merged as PR #19 (`f3d88540`).

1. **MediaTek decode time shows "—" in the stats overlay.** Done (issue #14,
   merges `903e399d`, `7cbc60ea` and `967487ea`). The Google TV Streamer shows
   no decode time. The Galaxy S22 shows a number. The Sprint 6 FIFO attempt was
   reverted in `c02fdafb`. Sprint 7 matches output timestamps to input
   timestamps, with pruning, measures the decode time from the queue time in
   microseconds, and logs counters under verbose logging.
2. **The quit combo does not end the stream on pads driven by the app's USB
   driver.** Done (issue #15, merge `5416a79c`). Start, Select, LB and RB ends
   the stream on these pads too.
3. **Investigate the repeated USB permission dialog on Google TV.** Done, fixed
   in this sprint (issue #16, merge `0ad99565`). The 8BitDo receivers change their
   USB identity by themselves, and each change showed Android's attach dialog
   while the USB driver was on. On a TV the attach activity is no longer offered.
   The USB permission dialog is asked only once the stream shows its first frame,
   and a pad that wakes during the stream asks at once, so it shows one dialog.
   Phones are unchanged. The remaining idea, documenting the native pad modes, is
   planned for Sprint 20. See the
   [device validation runbook, section 12](development/device-validation.md#12-results-sprint-7).
4. **Gamepad mouse: pointer speed.** Done (issue #17, merge `1d500bdb`). A speed
   setting from 10% to 200%, default 50%. A 16 ms tick with fraction
   accumulation. Holding RB gives 25% precision. A session row (Slow, Normal,
   Fast) in the in-game menu. The same speed applies to right-stick scrolling.
   The owner had reported that scrolling did not seem to work; the device check
   of 2026-10-17 found that right-stick scrolling reaches the PC on both of the
   owner's pads.
5. **Visual refinement pass.** Done. The icons, and the sizes of dialogs and
   panels, in the design system and in the Library, Settings, Privacy, Audit,
   Send to phone and stream screens. Merges `2ceb5744` (design system), `e44c9893`
   (Library), `b3e450b1` (Settings, Privacy, Audit, Send to phone and stream
   screens) and `fe6273c7` (one window-settling helper for the dialog
   screenshots). The TV was checked on build `fe6273c7`. The handheld was not
   checked on a dedicated device. The S22 in landscape was checked as a handheld
   after item 7, with a Bluetooth pad. See the
   [device validation runbook, section 12](development/device-validation.md#12-results-sprint-7).
6. **A held key does not act in a menu, sheet or dialog.** Done. Found by the
   owner during the sprint. A key that is already down when the in-game menu, an
   action sheet, a choice sheet or a dialog opens does not act in it until it is
   let go. Its repeats and its release are consumed, and a fresh press works.
   System keys (volume, media, channel, mute, headset) are never consumed. The
   owner found it by holding OK on an app tile in the Library: the app actions
   sheet opened, and the release ran its focused action. The owner then found a
   second case: holding OK on the Open button of a host card. The host card is
   now one focus stop with no action button, so that case is gone too (merge
   `4726c010`). Merges `70ed3eb3` (in-game menu), `60d5bfd5` (sheets and dialogs)
   and `4726c010` (host card).
7. **A connected game controller makes a wide window a handheld.** Done (merge
   `89b46c5b`, task commits `748f688c` and `dd3d383f`). Found in the device
   round. A window 600 dp or wider is a handheld while a game controller is
   connected, and the layout goes back to the phone layout when it disconnects.
   The docked keyboard follows the same rule at the stream start. A pad claimed
   by the app's USB driver is no Android input device while claimed. Both 8BitDo
   pads were probed over Bluetooth before the fix. The fix was checked on the S22
   in landscape with the Pro 3 over Bluetooth. See the
   [device validation runbook, section 12](development/device-validation.md#bluetooth-pad-round-and-handheld-fix-2026-10-17).

### Sprint 8: tidy-up

Merged as PR #20 (`68a8972a`).

The device
smoke round of [section 3.21](development/device-validation.md#321-sprint-8-checks)
ran on 2026-10-18 on the TV and the S22. Every item passed except the decoder
crash notice, which cannot be triggered. The results are in
[section 13](development/device-validation.md#13-results-sprint-8).

1. **Dead code, complexity hotspots and duplicated code.** Found with Memtrace
   and checked by hand. In Kotlin every Memtrace candidate had a caller and no
   exact duplicate was found. The dead code removed is the root flavor, the 84
   dead SDK branches, the capture providers minSdk 28 made unreachable,
   `HelpActivity`, unused box art and dialog code, and what the typed detekt
   analysis found. A full sweep of the Java methods moves to the migration.
2. **Root flavor.** Done (merge `48927cca`). The root flavor, its variants and
   the APK paths are removed. The tasks are `assembleDebug` and `assembleRelease`.
3. **Upstream leftovers.** Done (merge `599fed98` and commit `51a04274`). Removed:
   `appveyor.yml`, `store-assets`, the LuaScripts, fastlane and
   `apps/android/.github`. The decoder errata moved to the docs.
4. **Lint baseline.** Done (merge `cbded86b`). The baseline went from 159 to 43
   entries. The dead SDK branches (84 findings) are removed and the security
   entries are reviewed. `HelpActivity`, the Help button and its WebView are
   removed by the owner's decision, because they linked to Moonlight's wiki.
5. **Duplicated game controller rule.** Done (merge `e81583be`). The test of
   what counts as a game controller is one rule. Unifying it with
   `ControllerHandler.isGameControllerDevice` was settled in Sprint 13 as two named rules
   side by side in `ConnectedGamepads.kt`, with `ControllerHandler.isGameControllerDevice`
   delegating to `isStreamControllerDevice`.
6. **Host parameter objects.** Done (merge `d9865d61`).
7. **Phone title bars.** Done (merge `8a6acbad`). The four phone title bars
   (Apps, Audit, Settings and Privacy) share one phone bar and one back button.
   The back arrows of Add host and Pairing use the same button. The gap below
   the arrow still differed; Sprint 9 fixed it (item 5).
8. **Kotlin suppressions.** Done (merge `543896a9`).
9. **Detekt type analysis.** Done (merge `65f6b3a9`, fix merges `933f368f`,
   `67cef8eb` and `b72163d3`, baselines removed in commit `50854eda`). Every
   Android module runs detekt with type analysis. The 116 findings are fixed,
   except that `InjectDispatcher` and `LongParameterList` were not reported
   in test sources until Sprint 14 turned them back on (see Sprint 14).
   `MatchingDeclarationName` is off, because
   Compose files are named after the composable. `detekt.use.worker.api=true` is
   set.
10. **Memtrace rule.** Done (merge `599fed98` and commit `7f7b7721`). The index
    and the queries use the branch `main`. `watch_directory` is not used,
    because it labels changes with the checked-out branch. `memtrace start` runs
    its own watcher under that branch, so the `main` label is refreshed by the
    incremental index after each merge wave.

### Sprint 9: UX polish and the handheld

Merged as PR #32 (`109e7dff`).

The device round ran on 2026-10-19, with
[section 3.22](development/device-validation.md#322-sprint-9-checks)
as its checklist. Its results and the follow-up fixes are in
[section 14](development/device-validation.md#14-results-sprint-9). The final
re-check of the follow-ups passed on 2026-10-20.

1. **Smoother D-pad moves in Settings on a TV.** Done (issue #22, merges
   `8d6e6304`, `5e95a90e` and `1b6d651f`). Reported by the owner on 2026-10-17. A
   move between Settings groups took 120 to 400 ms on the Google TV Streamer.
   The first fix moved focus at once and let the pane follow after 150 ms, but it
   recreated the pane on each move and measured worse (254 to 464 ms), so it was
   replaced. The final design works like stacked tabs, on a TV and on a handheld:
   - the pane of each group is composed, measured and drawn once, and the panes
     are stacked;
   - a switch only changes which pane's layer is visible, with no wait, so focus
     and the pane change in the same frame, in about 50 ms;
   - the selected group is built first and the others one per frame, nearest
     first;
   - Privacy and diagnostics is composed only while it is selected;
   - hidden panes take no focus, touch or accessibility;
   - each group opens at its top, and a row depends only on its own value;
   - opening Settings from the rail puts focus on the selected group.

   The measurements are in
   [section 14](development/device-validation.md#14-results-sprint-9).
2. **The quit warning for Desktop.** Done (issue #23, merge `c7ddfb0b`). Reported
   by the owner on 2026-10-17. Desktop is the app titled "Desktop", ignoring case.
   Quitting it only ends the stream, so it says "Ends the stream." and "The display
   and controls go back to the PC." Any other app says "Closes `<app>` on the PC."
   and "Unsaved progress in it is lost." One sentence per line (owner decision).
   The texts are in the Library sheet and its confirmation, in the stream menu row
   and its confirmation, and in the conflict dialog. A confirmation carries only
   "Quit `<app>`?" in the title and the consequence in the body. Quit and start
   for Desktop says "Ends the stream first." and "Nothing is lost." Disconnect is
   unchanged.
3. **Host details text.** Done (issue #24, merge `a9fe85b5`). Noticed on
   2026-10-17. The Details dialog lists plain lines: name, status, address, other
   addresses, paired, MAC address for wake and running app. An unknown value
   leaves its line out, except the status, which reads "Checking…". An address
   shows its port only when it is not the default HTTP port. The UUID is gone,
   and so is the HTTPS port from these lines. The host capabilities block still
   follows them, with both ports.
4. **Handheld host card height.** Done (issue #25, merge `ecbf2236`).
   Noticed on 2026-10-17. On a handheld the host cards follow their content, as
   on a phone. The 176 dp minimum applies on the TV only.
5. **Phone bar gap.** Done (issue #26, merge `ecbf2236`). Found in
   Sprint 8. Every phone bar leaves 4 dp between the back arrow, the title and the
   actions, as the Material 3 top app bar does.
6. **Make the digits on the Borealis keyboard easier to discover.** Done (issue
   #27, merge `4131aa02`). Reported by the owner on 2026-10-18. The key that opens
   the Fn layer reads "Fn 123", so the digits are found. The layer is unchanged:
   the digits 1 to 0, F1 to F10, the arrows, Home, End, PgUp, PgDn and Del.
7. **Keyboards that count as game controllers.** Done (issue #28, merge
   `36f4534e`). Found in the Sprint 8 round. The shared controller rule and the
   stream's joystick check no longer accept a device that is only a joystick and
   reports an alphabetic keyboard. On the S22, the AULA F75Max reports KEYBOARD,
   DPAD, MOUSE and JOYSTICK sources with keyboard type 2 (alphabetic). The 8BitDo
   Ultimate 2 reports GAMEPAD with a non-alphabetic keyboard and still counts. The
   TV remote fallback is unchanged. On a touch device, the layout rule now counts
   only a connected game controller, so a keyboard alone does not make a handheld
   (`83a6aa66`, item 17).
8. **Steam opens after a quit combo.** Done (issue #29, merge `ea4df39e`). Found
   in the Sprint 8 round, on the S22. The menu chord arms only from a clean start:
   once a button other than Start and Select is held, Start and Select do not
   arm it again until every button is released. Letting the quit combo go bumpers
   first, which leaves Start and Select held alone, therefore sends no Guide tap
   and opens no menu, on system pads and on USB-driver pads. On a system pad, the
   Start hold no longer toggles the gamepad mouse while the quit combo is pending.
   See the
   [Sprint 8 results](development/device-validation.md#13-results-sprint-8).
9. **The animated background and the Appearance group.** Done (issue #30, merges
   `6437ab74`, `b9775c55` and `d1c36307`;
   [ADR 0056](adr/0056-add-an-animated-background-and-the-appearance-group.md)).
   The owner delivered it in this sprint, so it left the backlog.
   - One background sits behind every Library and Settings screen and never in a
     stream. The screens no longer paint their own page.
   - Seven styles: Aurora curtains (the default, the owner's choice), Soft glow,
     Northern lights, Light mist, Flowing light, Starfield and Off. The first two
     are drawn in Compose. The next four are looping clips played with Media3
     ExoPlayer on a SurfaceView (a TextureView since Sprint 10).
   - Reduced motion and the battery saver give a still frame and no player.
   - Navigating removes the old screen at once and fades the new one in.
   - Settings has a new Appearance group, after Advanced and before Privacy and
     diagnostics, with a Background row. The choice is `borealis_background` in the
     Borealis DataStore, as a stable id. The Library follows it live.
   - The provenance of the clips and the scripts that made them are in
     [design/backgrounds](../design/backgrounds/README.md). NOTICE lists Media3
     and Guava.
10. **Ten Settings groups fit the TV.** Done (issue #30, merge `d1c36307`). With
    Appearance the TV group list was about 70 dp too tall: Privacy and diagnostics
    was cut and About was off-screen. A group entry's vertical padding went from
    10 dp to 5 dp, with the focus outline gap unchanged at 10 dp. All ten groups
    fit a 960 x 540 dp TV window without scrolling. The Google TV Streamer shows
    nine, because it has no touchscreen and so no On-screen controls group. The
    handheld list may still scroll. Sprint 10 added Accessibility: there are
    eleven groups, ten on the Streamer, since Sprint 10, and they still fit a
    540 dp TV (see Sprint 10, item 11).
11. **The "preparing the display" text.** Done (issue #31, merge `75dbf7be`). Found
    during the sprint. The message on the stream's notification overlay predates
    the Sprint 5 Starting screen, which is opaque and covers the overlay from the
    connection start to the first frame. No code path showed it, so the message,
    its overlay plumbing and its string are removed. The Starting screen keeps its
    own "Preparing the display" step. The first-frame watchdog and the connection
    warnings are unchanged.
12. **A device round** for what Sprint 7 and Sprint 8 did not run, and for the
    Sprint 9 changes. Run on 2026-10-19; the final re-check passed on 2026-10-20
    ([section 14](development/device-validation.md#14-results-sprint-9)).
    - No dedicated Android handheld is planned. The owner's handheld is the S22 in
      landscape with a pad.
    - The Send to phone Expired and No network states.
    - The Gamepad mouse speed slider at 10% and 200%.
    - The quit combo on a USB-driver pad on the final build (done in the Sprint 8
      round, on the Sprint 8 build).
    - The dialog frames and visual items that the Sprint 7 round did not record
      (rows F15 and F16).
    - The Sprint 9 checks of
      [section 3.22](development/device-validation.md#322-sprint-9-checks).

    See the [device validation runbook, section 12](development/device-validation.md#12-results-sprint-7)
    for the Sprint 7 round. The results of this round go to
    [section 14](development/device-validation.md#14-results-sprint-9).
13. **Keyboard wraps at the end of a row.** Done (merge `39c4648c`). Found by the
    owner in the device round, on the S22 with a pad. Right on the last key of a
    row goes to its first key, and Left on the first key goes to its last, in both
    layers and in the bottom row. Up and Down do not wrap.
14. **Lint no longer fails for a newer version.** Done (merge `f2682e2c`). A fresh
    build failed lint on 2026-10-19, after Gradle 9.8.2 and kotlinx-serialization
    1.12.0 came out. `NewerVersionAvailable`, `GradleDependency`,
    `AndroidGradlePluginVersion` and `OutdatedLibrary` are off in both convention
    plugins. Dependabot reports new versions instead, except for AGP.
15. **A USB-driver pad navigates the in-game menu on a phone.** Done (merge
    `e3a29236`). Found in the device round on the S22. With the pad on the app's
    USB driver, Select and Start opened the menu, but no key moved its focus. The
    window stayed in touch mode, where Compose gives no clickable row focus. A pad
    key now leaves touch mode while the chrome is modal, and the first key acts, as
    on a TV. The owner keeps this.
16. **A keyboard alone does not make a phone a handheld.** Done (merge `83a6aa66`,
    issue #28; [ADR 0052](adr/0052-structure-the-phase-2-ui.md) is amended). Found
    in the device round on the S22 in landscape, with the AULA F75Max only. On a
    touch device only a connected game controller makes a wide window a handheld.
    This is the first symptom of item 7.
17. **The drawn backgrounds run at about 30 fps.** Done (merge `31dc1335`). Found
    in the device round: atrace on the Streamer at 60 Hz showed the Aurora curtains
    frames every 50 ms (20 fps). The loop now wakes before each vsync, so the rate
    is 30 fps at 30, 60, 90 and 120 Hz.
18. **The licence text scrolls with the D-pad on a TV.** Done (merge `3eed2dee`).
    Found in the device round on the Streamer: Up from Close never reached the
    licence text. `focusable()` now comes before `verticalScroll()`, and the text
    shows the focus outline ([ADR 0053](adr/0053-material-3-with-borealis-focus-on-tv.md)). Windows shorter
    than about 320 dp were a known limit, fixed in Sprint 10 (#44).
19. **The stream keyboard is decided when it opens.** Done (merge `5025614e`). Found
    in the device re-check on the S22: with a pad on the USB driver, or a system pad
    switched on after the stream started, the Keyboard of the in-game menu opened
    docked and out of the pad's reach. The type is now decided each time the
    keyboard opens (`StreamChromeHost.dockedKeyboard`), not at session start. A phone
    with no game controller connected docks the keyboard, and a pad held by the USB
    driver counts as connected. A phone with any pad gets the covering keyboard,
    also in portrait.
20. **Final re-check of the follow-ups.** Done on 2026-10-20, on `5025614e`, with
    the steps of
    [section 3.22, re-check after the follow-ups](development/device-validation.md#re-check-after-the-follow-ups):
    all items pass, and portrait with a pad is not applicable on the S22
    ([section 14, final re-check](development/device-validation.md#final-re-check)).

### Sprint 10: UX and accessibility

Merged as PR #45 (`7e300e53`) on 2026-10-21. Each item had an issue, #33 to #44,
closed by the PR. The decisions are in
[ADR 0057](adr/0057-glass-surfaces-and-the-accessibility-settings.md).
The device round of 2026-10-21 ran on `8d5e8332`, and the owner's user
acceptance test (UAT) of the same day ran on `20861a28`
([section 15](development/device-validation.md#15-results-sprint-10)).

1. **Text contrast over the animated background (WCAG 2.2).** Done (issue #33,
   merges `186ebff0`, `e8834bbc` and `8d5e8332`; the tool runs in CI since
   `5fe33a63`). A tool in `design/accessibility/` measures the contrast of every
   text token over real frames of the four clips and the two drawn styles, with
   the glass modelled. The worst case of each token counts. The baseline and the
   final numbers are in `docs/ux/accessibility.md`. The target is AA on every
   screen, and 7:1 with high contrast on. Before the sprint ink-3 and ink-4 fell
   to 3.0 to 3.7:1 over the brightest aurora bands.
   - Text that stands on the background has a halo (a stroke of 3 dp, a blur of
     2 dp, `page` at 80 %) and uses ink-2: the lowest result is 5.32:1, and
     14.70:1 under High contrast.
   - The bare icons share that halo: 5.71:1 at the worst, 14.79:1 under High
     contrast, against the 3:1 that they need.
   - The Add host field is a filled glass field with its own outline: label
     4.60:1, focused outline 3.88:1, error text 4.62:1. The owner accepted the
     filled field at the Sprint 10 UAT (2026-10-21), so the switch is decided.
   - CI runs the tests of the tool (the "Design tools" job), and a test fails
     when a clip changes without a new measurement.
2. **Glass panels and cards.** Done (issue #34, merges `07602b1a` and
   `3803117a`). Owner request of 2026-10-19: panels and cards become transparent
   with a heavy blur, so the background stays visible. The owner picked the look
   from a measured comparison of tint, blur, how the clips are handled, and the
   dialogs. Three transparency levels ship: Standard, Reduced and Off. Appearance
   has two more rows, Glass tint (30, 40, 50, 60, 70 or 85 %) and Glass blur
   (8, 16, 24, 32 or 48 dp), which set the Standard level. The glass also works
   outside the Library, because Sprint 15 uses it on the Starting screen.
3. **Accessibility group in Settings.** Done (issue #35, merges `cfe86b84` and
   `947fd5f6`). A new group after Appearance:
   - **Reduce motion:** Follow system, On or Off. It follows changes to the
     system animation scale while the app runs.
   - **Transparency:** Standard, Reduced or Off.
   - **Thicker focus outline:** a switch. On, the outline is 5 dp, in ink.
   - **Text size:** 100, 115 or 130 %, times the system scale.
   - **High contrast:** solid panels, text at 7:1 or more, opaque borders at
     3:1 or more, a dimmed background and the thicker outline. While it is on,
     it overrides only Transparency, Thicker focus outline, Glass tint and Glass
     blur, which are disabled with the reason. Text size, the palette and Reduce
     motion still apply.
   - **Colour-blind palette:** Off, Red-green or Blue-yellow, for the status
     colours. Every status also gets a shape or a text, not colour alone.

   The stream follows the text size, the focus outline, high contrast, the
   palette and reduce motion, read once when the stream starts. The stream got
   no glass then, because the video is behind it; Sprint 15 gives the menu and
   the popups of the stream glass from a copy of the video
   ([ADR 0061](adr/0061-glass-and-the-animated-background-in-the-stream.md)).
4. **TalkBack.** Done (issue #36, merge `c6e4b92a`). The app works with
   TalkBack on a phone and on a TV:
   - labels, headings and traversal order;
   - accessibility checks in the Robolectric tests;
   - font scale 2.0 tests;
   - 48 dp touch targets on phones and handhelds. A TV keeps its sizes.

   The owner accepted these trade-offs of the 48 dp targets as they are, at the
   Sprint 10 UAT (2026-10-21):
   - on a handheld the Settings group list now scrolls, because its entries are
     48 dp. At 800 × 480 dp (the `settingsscreen_handheld_stream.png` reference)
     6 of the 11 groups show (Stream to Audio) and the other 5 need scrolling.
     In a window 360 dp tall, such as a phone in landscape with a pad, about 4
     show.
   - the docked phone keyboard is 24 dp taller, because its shortcut chips have
     48 dp cells;
   - the keys of the phone keyboard stay under 48 dp, which is an accepted
     finding of the checks;
   - phone buttons stay 40 dp and menu rows stay 44 dp.
5. **Phone portrait Settings.** Done (issue #37, merge `787b1aab`). Collapsible
   sections (option A, owner decision of 2026-10-20):
   - all sections start collapsed, and several can be open;
   - the state survives rotation;
   - About becomes a section, and Privacy and diagnostics stays a row that
     navigates.
6. **OK on a Settings group enters its pane.** Done (issue #38, merge
   `73c76844`). On a TV or a handheld, OK, Enter, the numpad Enter and gamepad
   A on a group move the focus to the first option of its pane, in keyboard
   input mode. Before, only Right did. Reported by the owner on 2026-10-20.
7. **Notices.** Done (issue #39, merge `3a419f4e`).
   - Snackbars are as wide as their text and centred, not full width (owner
     request of 2026-10-19).
   - After a Quit in the stream, the Library shows the same notice as a Quit
     from Apps, "App quit.". This answers the request that "Quitting `<app>`…"
     is too quick to read.
8. **Rail footer.** Done (issue #40, merge `2dc9933d`). The app logo, name and
   version at the bottom of the rail, on a TV and a handheld. Owner request of
   2026-10-20.
9. **About fixes.** Done (issue #41, merge `1fc7fc0c`). The About links open in a
   new task, so Back returns to the app. The Version row loses its chevron,
   which opened nothing.
10. **Focus after Back from Apps.** Done (issue #42, merge `b0faf022`). Focus
    goes to the host card that was opened, not to the first one. Hosts keeps the
    card by key, a Continue card too, and the first card gets the focus again
    only when the host is gone.
11. **Design system cleanup.** Done (issue #43, merge `3803117a`). The copied
    spacing constants move to `BorealisDimens`, `FocusProperties.enter` is
    replaced, and the background has one default. The Settings group padding is
    4 dp, so the 11 groups fit a 540 dp TV (10 on the Streamer).
12. **Keyboard reach in short windows.** Done (issue #44, merge `1fc7fc0c`). The
    licence text stays above Close in short windows and scrolls with the D-pad.
    The Audit detail gets the `focusable()` before `verticalScroll()` order.

## Next

The 0.1.0 release comes after Sprint 20 and stays at the end of Phase 2
([ADR 0054](adr/0054-declare-independence-from-moonlight.md)), so Sprints 11 to 20
close Phase 2.

### Order of the coming sprints (owner decisions of 2026-10-21 and 2026-10-28)

The owner asked for the order that gives the least rework with the most safety,
with any number of sprints. The phase pull requests stay small and easy to test.

| Sprint | Scope |
| --- | --- |
| 11 | Appearance |
| 12 | Kotlin migration 1: network, host and support |
| 13 | Kotlin migration 2: input |
| 14 | Kotlin migration 3: video, audio and the stream activity |
| 15 | The stream screens and glass |
| 16 | Fixes of the converted code |
| 17a | General fixes: audio, video and the stream screens, and the stream session |
| 17b | General fixes: Library and Settings, input, pads, and accessibility and layout |
| 18a | Refactor of the converted code: network, host and input (and the duplication of Sprint 17b) |
| 18b | Refactor of the converted code: video, audio and the stream activity, and the test and tooling items (two pull requests: test and tooling, then the refactor) |
| 18c | The behaviour-bound places of the converted code |
| 18d | Splitting the large converted classes |
| 19 | SecOps |
| 20 | Release preparation |
| — | `android-v0.1.0` |
| 21 | Translation and opt-in crash reporting |

Owner decisions of 2026-10-28: three sprints come before SecOps, the fixes of the converted
code (Sprint 16), the general fixes (Sprint 17) and the refactor of the converted code
(Sprint 18).

- On 2026-10-27 the owner decided that the conversion defects are fixed after Sprint 14,
  and no sprint held them. The refactor of the marked places had no sprint either.
- The fixes and the refactor come before SecOps, so that SecOps audits the final code, as
  the order already says.
- The fixes come first. Their triage removes dead and unreachable paths, which shrinks the
  refactor, and the refactor then does not have to keep known defects on purpose.
- Later the same day the owner asked for one more sprint before SecOps, only for general
  fixes, and placed it after the conversion fixes. It takes what is not a conversion item and
  does not fit one of the other planned sprints squarely. It sits before the refactor so that
  every fix comes before it, for the same reason as above: the refactor does not keep known
  defects.
- The release moves three sprints later. Phase 2 now closes with Sprints 11 to 20.
- The renumbering: before 2026-10-28 SecOps was Sprint 16, release preparation was Sprint 17,
  and translation and opt-in crash reporting was Sprint 18. Sprints 15 and earlier keep their
  numbers.

Owner decisions of 2026-11-05: Sprint 18 is split into 18a and 18b, so that each phase pull
request is smaller and each device round looks at one area: the controls first, then the
picture and the sound. Two sprints are added before SecOps: 18c for the places that a
refactor cannot clear without changing behaviour, and any behaviour-changing leftover of 18a
and 18b; and 18d for the splits of the large classes. 18c comes before 18d for the reason
this order already gives: the fixes come before the refactor, so the splits move code that
is final. Both come before SecOps, so that SecOps audits the final code. The release and
translation sprints keep their numbers.

Why this order:

- Appearance comes first. It continues the design-system work of Sprint 10 (the
  glass, the background, the contrast tool) and touches no Java.
- The migration comes before SecOps, so the security sprint audits the code that
  ships, with the static analysis covering all of it. It goes from the most
  testable area (the network and host code, mostly logic with recorded host
  responses) to the one that depends most on devices (video and the stream
  activity).
- A conversion keeps behaviour. Fixes and features in converted code wait for a
  later sprint, so a device round can tell a conversion regression from a feature
  change.
- The stream screens come after the migration, so their changes to `Game`, the
  decoder and the stream start are written once, in Kotlin, and the conversion is
  checked on the devices before they change.
- SecOps comes after the last feature sprint, and since 2026-10-28 after the fixes of the
  converted code, the general fixes and the refactor, so it audits the final code. Release
  preparation follows it.
- The three areas are independent. If a migration sprint's device round shows
  problems, the remaining migration sprints move after the release and the rest of
  the order stays.

### Sprint 11: Appearance

Merged as pull requests #55 (2026-10-22) and #56 (2026-10-23). Owner decisions of 2026-10-21. Every font in the font
choice is there for an accessibility reason, from a survey of primary sources
that [ADR 0058](adr/0058-appearance-and-reading-options.md) records.

- **TV text size.** Done (issue #47, [ADR 0058](adr/0058-appearance-and-reading-options.md),
  decision 1). On the TV, body text goes from 15 to 16 sp, and the minimum
  text (small labels and section kickers) from 12 to 13 sp. The secondary text,
  at the rail size, stays 14.5 sp. About 16 sp is the suggested minimum for text
  read at 3 m. The handheld keeps its scale. The TV screenshot references are
  recorded again.
- **Font choice.** Done (issue #48, [ADR 0058](adr/0058-appearance-and-reading-options.md),
  decision 2). Replaces the old "Fonts" item.
  - Each font has a one-line purpose under its name in the picker, and the name
    is drawn in its own font.
  - The codes (the PIN, addresses, chips, the performance overlay, the adb command
    and the licence text) use the font's own monospaced companion where one exists,
    and IBM Plex Mono otherwise. The key shortcut chips use the codes font, and the
    on-screen keyboard keys use the text font.
  - The candidates, confirmed at the gate after the screens are drawn:
    - IBM Plex Sans, the default, with IBM Plex Mono;
    - Atkinson Hyperlegible Next, for low vision: letters that look alike are
      drawn to differ. With Atkinson Hyperlegible Mono;
    - Luciole, made with readers with low vision and tested in a published
      study. CC BY 4.0;
    - Lexend, with wider spacing built into the letters;
    - Andika, for new readers: mirror letters such as b and d look different;
    - B612, made for cockpit screens: quick to read at a glance. With B612 Mono;
    - OpenDyslexic was considered and not offered (ADR 0058, decision 3);
    - the system font.
  - All fonts are bundled in the APK, from their official releases, with no
    subsetting. The survey checks the licence and the size of each.
- **Text spacing.** Done (issue #49, [ADR 0058](adr/0058-appearance-and-reading-options.md),
  decision 4). A new row in the Accessibility group: Normal, Wide or Wider.
  It widens the spacing between letters, between words and between lines, after
  WCAG 1.4.12. More space between letters and words together is what helped
  readers with dyslexia in controlled studies; fonts made for dyslexia did not.
  A spike first checked how Compose can widen word spacing.
  At a font scale of 2.0 Wider is drawn as Wide, and a dialog and a line in the row say so.
- **Accent colour:** Done (issue #50, [ADR 0058](adr/0058-appearance-and-reading-options.md),
  decision 5). The app offers violet, teal and white. Green was measured and not offered.
  The drawn backgrounds stop taking their violets from the accent, so the glass table stays
  valid. Selected labels on glass keep 4.5:1. Before Sprint 11 the selected segment,
  chip and rail item drew their label in `accent`, which was 3.21:1 over Flowing
  light and 3.62:1 over Northern lights as text ([accessibility, Table S](ux/accessibility.md)); they
  now use `accent-soft` ([accessibility, Table W](ux/accessibility.md)).
- **Card density:** Done (issue #51, [ADR 0058](adr/0058-appearance-and-reading-options.md),
  decision 7). Comfortable, Compact or Dense: one column more in Compact and Dense, and less
  card padding in Dense.
- **Background intensity.** Done (issue #52, [ADR 0058](adr/0058-appearance-and-reading-options.md),
  decision 8). A page-coloured veil under the glass, at 0, 25, 50 or 75 %. It never
  raises the brightest pixel, so the glass floors stay valid.
- **About links on the TV show the link in Borealis.** Done (issue #53,
  [ADR 0058](adr/0058-appearance-and-reading-options.md), decision 9). Added at the Sprint 10 UAT
  (2026-10-21). A dialog with the URL and a QR code, instead of opening another
  app. ZXing is already in the project for Send to phone. See the finding on the
  Streamer in
  [device validation, section 15](development/device-validation.md#owner-checks-uat-2026-10-21).
- **The licences screen shows the font licences.** Done (issue #48). The licences dialog
  shows the licence of every font. Before, `OFL.txt` shipped in the APK, but the dialog
  showed only NOTICE and LICENSE (`LegalTexts.kt`).
- **A `RailFooter` screenshot with a version string.** Done (issue #54). The references show the
  footer without one.
- **The mark paths are listed twice** in `design/icon/generate.py`. Done (issue #54).
- **No ATF check covers a visible snackbar.** Done (issue #54): an ATF check of Hosts
  with a snackbar.

The last three items come from the Sprint 10 reviews. They fit here because
Sprint 11 records the screenshot references again.

### Kotlin migration (Sprints 12 to 14)

Owner decisions of 2026-10-17, 2026-10-18 and 2026-10-21. The migration moves the
inherited Java to Kotlin before SecOps, one area at a time, in three sprints.

- **Why:** one language, null safety, the static analysis covering all of the
  code, and SecOps auditing the code that ships.
- **Method:** one area per sprint, so one phase pull request per area.
  Characterization tests pin the current behaviour before each area is converted,
  and each sprint has a device round for its area.
- **Behaviour:** a conversion keeps behaviour. Fixes and features in converted
  code go to a later sprint.
- **Names:** the `com.limelight` package, the `com.limelight.nvstream.jni.MoonBridge`
  class and every native method signature stay, because the JNI symbols depend on
  them. Converted code kept a Java-friendly API (`@JvmStatic`, `@JvmField`,
  `@JvmOverloads`) for as long as Java called it. Sprint 14 converted the last Java
  caller, so no Java is left. The annotations are still in the code (see the Sprint 14
  backlog, item (a)). `MoonBridge` keeps its static natives and callbacks, which the C code
  finds by name, and its `@JvmStatic` and `@JvmField` members, because a Robolectric shadow
  replaces its static initializer
  ([ADR 0060](adr/0060-convert-moonbridge-to-a-kotlin-object.md)).
- **ADR:** [ADR 0059](adr/0059-convert-the-inherited-java-to-kotlin.md) records the conversion
  rules. It amends [ADR 0004](adr/0004-kotlin-for-new-android-code.md).
- **Dead code:** the full sweep of the Java methods for dead code happens area by
  area. Sprint 8, item 1 hands it over.
- **Size:** 33 Java files and 14,214 lines under `apps/android/app/src/main/java`
  after Sprint 12, almost all of it the input, video and `Game` code of Sprints 13
  and 14. Before Sprint 12 it was 80 Java files and 21,539 lines (2026-10-21).
  Sprint 13 converted the input code: 26 Java files and 7,982 lines. After Sprint 13 it was
  7 Java files and 6,232 lines (`git ls-tree` and `wc -l` at `895d0419a`): `Game.java`
  (2,600), `binding/video` (2,985 in four files, with `MediaCodecDecoderRenderer` at 1,876),
  `binding/audio` (216), `nvstream/jni/MoonBridge.java` (431). All of it was Sprint 14, which
  converted it: no Java file is left (`git ls-files '*.java'` lists nothing), and
  `apps/android/app/src/main/java` no longer exists.
- **Upstream cherry-picks:** an area that is converted no longer takes upstream
  cherry-picks directly. Its fixes are ported by hand. Since Sprint 14 that is every
  area of the app. See [upstream cherry-picks](development/upstream-sync.md).
- **If a round shows problems:** the remaining migration sprints move after the
  release. The rest of the order stays.

### Sprint 12: Kotlin migration, network, host and support

Converted in the phase branch `phase/s12-kotlin-network`, one merged task per area. Every
conversion is merged; the device round is pending. Owner decisions of 2026-10-23, recorded in
[ADR 0059](adr/0059-convert-the-inherited-java-to-kotlin.md):

- **H1, placement and history:** converted files move to `src/main/kotlin/com/limelight/...`
  in a rename-only commit, and the conversion follows in its own commit (ADR 0059, rule 1).
- **A1, static analysis:** the conversion is faithful. Mechanical detekt findings are fixed,
  structural rules are suppressed on the declaration with a backlog item, and there is no
  detekt baseline (ADR 0059, rule 6).
- **C1, coverage:** converted code counts in Kover coverage at once. The exclusion narrows to
  the Java that stays. Converted code is held to the same Codecov gate as the rest (90% of
  the patch): the separate statuses first planned were dropped once the converted code
  measured 97.0% line coverage at the end of the sprint. Each migration sprint is merged on
  its own (ADR 0059, rule 7). Sprint 14 took the exclusion away: no `com.limelight` class is
  left out of the Kover report, and no Java is left.
- **D1, dead code:** verified dead code is removed before conversion, each removal in its own
  commit with its evidence (ADR 0059, rule 8).
- **Behaviour:** a conversion keeps behaviour. Bugs found are reported and go to the backlog
  (ADR 0059, rule 10).

Reference source: the LuminalShine reference is now the owner's fork at `D:\Repos\luminalshine`.

Size: 47 files and 7,325 lines, under `apps/android/app/src/main/java`:

- network and host, 31 files and 5,402 lines: `nvstream/http` (`NvHTTP` and pairing, 1,467),
  `computers` (1,577), `nvstream/mdns` (728), `nvstream/wol`, `binding/crypto`,
  `discovery`, and `nvstream` (`NvConnection` and the stream configuration, 991),
  `nvstream/av` and `nvstream/input`;
- support, 16 files and 1,923 lines: `preferences` (`PreferenceConfiguration`, 599), `utils`
  (1,004), `ui`, `grid/assets`, `PosterContentProvider`, `LimeLog` and `binding`.

Outcome, by issue (each one a merged task of the phase):

- **Done, #57 tooling.** Kover counts the converted `com.limelight` code in coverage.
- **Done, #58 host contract.** The 26.10.0-beta.1 changes checked in the source, with
  their fixtures. See the [host contract](host-contract/README.md).
- **Done, #59 host model.** `ComputerDetails`, `NvApp`, `HostHttpResponseException` and
  `ComputerManagerListener`.
- **Done, #60 stream types.** The stream configuration, the renderer and the packet types.
- **Done, #61 discovery.** Host discovery and Wake-on-LAN.
- **Done, #62 preferences.** `PreferenceConfiguration` and `GlPreferences`.
- **Done, #63 crypto and pairing.** The client identity and pairing.
- **Done, #64 nvhttp.** The GameStream HTTP client.
- **Done, #65 computer store.** The host list and the client id. The three legacy
  database readers were removed.
- **Done, #66 support.** `LimeLog`, `utils`, `ui`, `DiskAssetLoader`, `PosterContentProvider`
  and `Vector2d`.
- **Done, #67 nvconnection.** The stream connection.
- **Done, #68 computer manager.** `ComputerManagerService`.

Removed, not converted:

- **Legacy database readers.** The three `LegacyDatabaseReader` classes (308 lines) read
  `computers.db`, `computers2.db` and `computers3.db`, the databases of older Moonlight
  versions under the `com.limelight` application id. Borealis's application id is
  `io.github.magalz.borealis`, so these files never exist in its data (ADR 0059, rule 8).
- **`ByteBufferDescriptor` and four unused helpers.** Verified unused and removed before
  conversion, each removal with its own commit (ADR 0059, rule 8): `LimeLog.setFileHandler`
  and the `UiHelper` methods `notifyNewRootView`, `applyStatusBarPadding` and
  `displayDeletePcConfirmationDialog`. The strings `yes`, `no` and `delete_pc_msg`, used only
  by the last one, went with it.

`Vector2d` was first reported unused, but `ControllerHandler` uses it. It was converted
instead of removed.

Items:

- **Done.** HTTP and computers came first, because Phase 3 uses them.
- **Done (#58).** Re-verify the 26.10.0-beta.1 host changes, moved from the backlog: the
  changes are checked in the source, and a fixture folder captures them. The
  characterization tests of the HTTP layer use these fixtures.
- **Pending.** The device round: discovery, Add host, pairing (including a wrong PIN on
  26.10.0-beta.1), Wake-on-LAN, Forget, the app list, pinned shortcuts and the TV
  channel, launch, resume and Quit. The results are in
  [device-validation section 17](development/device-validation.md#17-results-sprint-12);
  Forget and Wake-on-LAN are still the owner's.

### Sprint 13: Kotlin migration, input

Converted in the phase branch `phase/s13-kotlin-input`, one merged task per area. Every
conversion is merged; the device round is done. Owner decisions of 2026-10-25:

- **Characterize, then convert.** `ControllerHandler` (3,659 lines) was pinned first by
  three characterization tasks, for events, devices and feedback, which worked in parallel
  on separate test packages. One task then converted it with every test unchanged. Two
  reviewers read the conversion, one for each half of the Java file (lines 1 to 1,850, and
  1,850 to the end). The three characterization tasks ran 250 (events), 277 (devices) and
  333 (feedback) test runs, 860 in all. The input tests are in two namespaces: 1,123 in
  `io.github.magalz.borealis.input.*` (69 classes) and 511 in `com.limelight.binding.input.*`,
  1,634 in all (the phase review's run of both). The whole `:app` suite had 3,179 tests at
  `895d0419a`, in the phase review. These are test runs: a contract test that runs once per
  SDK subclass counts once for each run.
- **Controller rule.** Two named rules sit side by side in `ConnectedGamepads.kt`
  (`:borealis:designsystem`), with no behaviour change. `isGameController` says whether a
  device is a real pad. `isStreamControllerDevice` says whether `Game` offers a device's key
  events to the controller handler before the keyboard handler; it is broader on purpose.
  `ControllerHandler.isGameControllerDevice` delegates to `isStreamControllerDevice`.
- **Test temporary folders.** Each unit-test task gets a temporary folder of its own, and
  the task empties it before each run. The leftover folders of the mutation runs had filled
  the C: drive on 2026-10-25 (see [building](development/building.md)).

Size: 26 Java files and 7,982 lines under
`apps/android/app/src/main/java/com/limelight/binding/input`, moved by seven `chore: move`
commits, one per task, as rename-only commits. After the conversion they are 26 Kotlin files
and 8,399 lines under `apps/android/app/src/main/kotlin/com/limelight/binding/input`. By area,
in Java lines: `binding/input` (4,060, with `ControllerHandler` at 3,659 and
`KeyboardTranslator` at 401), `virtual_controller` (1,905, 10 files), `driver` (the USB
drivers, 1,173, 7 files), `touch` (591, 3 files) and `capture` (253, 4 files). No Java is
left under `binding/input`.

Outcome, by issue (each one a merged task of the phase):

- **Done, #73 keyboard and capture.** `KeyboardTranslator` and the mouse capture providers.
- **Done, #74 touch.** The absolute and relative touch contexts.
- **Done, #75 USB drivers.** The USB controller drivers and `UsbDriverService`.
- **Done, #76 on-screen controller.** The core (`VirtualController` and its configuration
  loader) and the elements (the sticks, the buttons, the pad and the triggers).
- **Done, #77 ControllerHandler.** Pinned by the three characterization tasks, then
  converted in one task.
- **Done, #78 controller rule.** The stream's rule, `isStreamControllerDevice`, next to
  `isGameController` (see above).

Removed, not converted: each removal has its own `refactor: remove` commit with its evidence
(ADR 0059, rule 8). Grouped by class:

- **`ControllerHandler`:** the `hasGameController` field, written twice and read nowhere.
- **`KeyboardTranslator`:** ten unused `VK_*` constants, and `getDeviceKeyCodeForQwertyKeyCode`,
  a method of the private `KeyboardMapping` that nothing calls. The `device` field of
  `KeyboardMapping` went with it, because only this method read it.
- **`InputCaptureProvider`:** `isCapturingEnabled`, which returns the flag that
  `isCapturingActive()` already returns.
- **`UsbDriverBinder`:** `stop`, which has no caller; the service stops itself.
- **`VirtualControllerConfigurationLoader`:** the unused private `getPercent`.
- **`VirtualController`:** the debug switch and its `_DBG` helper, with five calls that built
  a message that was then discarded.
- **`VirtualControllerElement`:** `showConfigurationDialog`, `setColors`, two commented-out
  colour choosers, and the debug flag `_PRINT_DEBUG_INFORMATION` with its output `_DBG` in the
  element classes (the eight debug calls of the stick, button and pad classes went with it).
- **`AnalogStick`:** the private `circle_stick` flag, which was never read, and three unused
  `SIZE_RADIUS` constants.
Test code, not a `refactor: remove` commit: `ShadowOscMoonBridge`, a test shadow of the
on-screen controller tests, was deleted in `a65a0bca0` (a `test:` commit), and those tests use
the shared MoonBridge shadow.

Lint: the lint baseline lost the 15 entries of the converted input Java (`b11ec77a6`, merged
in `f8c20d882`). The 27 entries left filter 11 `UnusedAttribute`, 3 `RtlHardcoded`, 2
`UseRequiresApi` (`Game.java` and `NsdManagerDiscoveryAgent.kt`), 2 `DefaultLocale` (both in
`MediaCodecHelper.java`) and one each of nine other ids. None is in `binding/input`. The seven `ViewConstructor` entries are no longer in the baseline: the views
carry `@SuppressLint("ViewConstructor")` in source.

Items:

- **Done.** The device round of 2026-10-26: both 8BitDo pads (the Pro 3 in Switch mode, the
  Ultimate 2 in D-input), the on-screen controller and touch on the S22, the keyboard and
  mouse, the gamepad mouse, the menu chord and the quit combo. The results are in
  [device-validation section 18](development/device-validation.md#18-results-sprint-13). The
  round found no Sprint 13 regression, and four items went to the backlog (item (d) under
  Backlog, not scheduled). The owner moved them to
  [Sprint 17](#sprint-17-general-fixes) on 2026-10-28.
- Phase 4 (PyroWave) uses input and video.

### Sprint 14: Kotlin migration, video, audio and the stream activity

Converted in the phase branch `phase/s14-kotlin-stream`, one merged task per area. Every
conversion is merged. The device round and the owner's UAT ran on 2026-10-28 and found no
Sprint 14 regression; the results are in
[device-validation section 19](development/device-validation.md#19-results-sprint-14). No inherited
Java is left: `git ls-files '*.java'` lists nothing, and `apps/android/app/src/main/java` no
longer exists.
Owner decisions of 2026-10-26 and 2026-10-27:

- **MoonBridge first.** [ADR 0060](adr/0060-convert-moonbridge-to-a-kotlin-object.md)
  (2026-10-26) amends rule 1.3 of ADR 0059. `MoonBridge` is converted first, as a Kotlin
  `object` that keeps its name, its package and every JNI signature, so `Game` and the
  renderer are converted against its final shape. A JNI contract test reads the C sources and
  the class file, and checks every exported native and every callback that the C code looks
  up. ASM 9.10.1 is a `testImplementation` of `:app` for that test (owner, 2026-10-26).
- **Characterize, remove dead code, move, convert.** Each area was pinned first by
  characterization tests that pass on the Java. The dead code that the owner approved was then
  removed, each removal in its own commit with its evidence (ADR 0059, rule 8). A rename-only
  `chore: move` commit and the `refactor: convert` commit followed (rule 1). Each suite killed
  60 to 65 mutants of the Java.
- **Game, in four tasks and one conversion.** `Game.java` (2,600 lines) was pinned by a
  Robolectric rig (`GameRig`, 143 tests) and by three characterization tasks, for the keys (79
  tests), the mouse, touch and pen path (129) and the session, display and window (188), which
  worked in parallel on separate test packages. They retired every assertion that read
  `Game.java` as text (33 old tests), so no test reads a `.java` file any more. One task then
  converted `Game` with every test unchanged. Two reviewers read the conversion, one for each
  half of the file.
- **Removals.** Each removal has its own commit with its evidence. The owner approved the
  removals in `MoonBridge`, the renderer and `VideoStats`, and accepted the log change below.
  On 2026-10-27 the owner decided that the dead code of the renderer and the `connecting` flag
  of `Game` go, and that if Borealis needs them later, it writes its own.
- **Coverage of `Game`.** The owner accepted the line coverage of `Game.kt` on 2026-10-27
  ("Accept; device round checks"). The device round adds the Samsung keyboard (meta key)
  capture on the S22, and picture-in-picture: enter and leave, the auto-enter, and the
  suppression while the USB permission prompt is open.
- **Defects wait.** The defects found are kept as they were, each pinned by a test. The owner
  decided on 2026-10-27 that they are fixed after Sprint 14, and on 2026-10-28 that they are
  fixed in [Sprint 16](#sprint-16-fixes-of-the-converted-code). See the Sprint 14 block under
  Backlog, not scheduled.
- **Test standardization.** The detekt rules `InjectDispatcher` and `LongParameterList` are on
  for every test source (owner request, planned since 2026-10-18). See issue #91 below.

Size: 7 Java files and 6,232 lines under `apps/android/app/src/main/java` at the start
(`git ls-tree` and `wc -l` at `b205ef3fc`): `Game.java` (2,600), `binding/video` (2,985 in four
files, with `MediaCodecDecoderRenderer` at 1,876 and `MediaCodecHelper` at 1,004),
`binding/audio` (216) and `nvstream/jni/MoonBridge.java` (431). After the removals the Java
was 6,015 lines (counted at the five `chore: move` commits, which moved the seven files as
rename-only commits). After the conversion they are 7 Kotlin files and 6,900 lines under
`apps/android/app/src/main/kotlin/com/limelight`: `Game.kt` (2,978),
`binding/video/MediaCodecDecoderRenderer.kt` (2,063), `binding/video/MediaCodecHelper.kt`
(1,006), `nvstream/jni/MoonBridge.kt` (528), `binding/audio/AndroidAudioRenderer.kt` (235),
`binding/video/VideoStats.kt` (85) and `binding/video/CrashListener.kt` (5).

Outcome, by issue (each one a merged task of the phase):

- **Done, #86 MoonBridge.** A Kotlin `object` whose non-private members are `@JvmStatic`,
  `@JvmField` or `const val`, with the natives as `@JvmStatic external fun` (ADR 0060). The JNI
  contract test, and tests of the static initializer, every callback and `AudioConfiguration`.
  `ShadowRecordingBridge` is the canonical test shadow: it covers every native.
- **Done, #87 MediaCodecHelper.** An `object`. 79 table-driven characterization tests pin the
  per-device decoder decisions. Each row loads a fresh copy of the class through a child-first
  class loader, so the class-load branches are pinned too.
- **Done, #88 AndroidAudioRenderer.** 55 characterization tests pin the channel masks, the four
  `AudioTrack` attempts and their skips, the return codes, the playback and the cleanup. The
  constructor takes a non-null `Context`, which its only caller passes.
- **Done, #89 video renderer.** `MediaCodecDecoderRenderer`, `VideoStats` and `CrashListener`.
  261 characterization tests pin the decoder choice, the setup, the bytes queued (the H.264
  SPS is checked against an independent bit-writer oracle), the stats, the recovery, the crash
  text and the threads, through a recording `MediaCodec` shadow. One review, one fix round.
- **Done, #90 Game.** The rig, the three characterization tasks and the conversion (see above).
- **Done, #91 test standardization.** In two merges. `:borealis:*` (`caf9c492a`): the 22
  findings of the two detekt rules in test sources are fixed (test dispatchers are injected, and
  long parameter lists became data classes, `copy()` from a base value or shorter helpers), the
  `SettingsTwoPane` tests share a base class, and `setContentInKeyboardMode` lives once in the
  design-system test fixtures. `:app` (`0e709993e`): the same for the app tests, and the rest of
  the standardization, below.
- **Done, tooling (no issue).** Kover counted the remaining Java during the sprint, so the owner
  could decide on the coverage of `Game` and the renderer from measured numbers. The starting
  line coverage was `Game` 0%, `MediaCodecDecoderRenderer` 0%, `MediaCodecHelper` 33%,
  `MoonBridge` 11% and `AndroidAudioRenderer` 0%, and the Kover total went from 98.31% to
  88.82%. Codecov ignored the empty `app/src/main/java` until the wrap-up removed that line.
- **Done, ADR 0060 (no issue).** See above.

Removed, not converted: each removal has its own `refactor: remove` commit with its evidence
(ADR 0059, rule 8). Grouped by class:

- **`MoonBridge`:** the native `getPendingVideoFrames`, with its wrapper in `simplejni.c`; the
  `ML_PORT_INDEX_*` constants, `ML_PORT_FLAG_ALL`, `ML_PORT_FLAG_TCP_48010` and the
  `ML_PORT_FLAG_UDP_*` constants; `LI_CCAP_DUAL_TOUCHPAD` and `LI_PEN_BUTTON_TERTIARY`; and
  `BUFFER_TYPE_PICDATA` and `FRAME_TYPE_PFRAME` (owner, 2026-10-26).
- **`MediaCodecHelper`:** `dumpDecoders`, with the commented-out call in the renderer;
  `preferredDecoders` and `findPreferredDecoder`, a list that nothing ever filled; and
  `decoderNeedsSpsBitstreamRestrictions`, with its prefix list.
- **`MediaCodecDecoderRenderer`:** the fields `needsSpsBitstreamFixup` and `isExynos4`, with
  their two log blocks (see the accepted log change below); the write-only `foreground` flag,
  with its two writers; `USE_FRAME_RENDER_TIME`, `FRAME_RENDER_TIME_ONLY` and the listener that
  was never registered (the `totalTimeMs` sums stay); the `meteredNetwork` and `meteredData`
  parameters; the FLUSH codec recovery; the AV1 performance-point helpers and branches; two
  defensive checks (the "Decoder reset failed" check and the `replaySps` fetch failure); the
  Rec. 601 and Rec. 2020 colour cases of `createBaseMediaFormat`; and the unreachable
  `else { return null }` of `findAv1Decoder` (`677d1915d`).
- **`VideoStats`:** `getFps` and `VideoStatsFps`.
- **`Game`:** the `connecting` flag, which was never true.

**The accepted log change.** Removing `needsSpsBitstreamFixup` and `isExynos4` is the one change
of behaviour that the owner accepted (2026-10-26). Both fields were read only by the log
lines that followed them, so the lines "needs SPS bitstream restrictions fixup" and "is on
Exynos 4" are gone from the log. The decoder setup also no longer calls `isExynos4Device()`
once per decoder, which read `/proc/cpuinfo` and `/sys/devices/system` each time. The other
removals change nothing that a caller can see, except that a multi-window callback after an
early return of `onCreate` no longer throws a `NullPointerException` (the `foreground` flag).

Kept on purpose:

- **Kept because code uses it.** `AudioConfiguration.getSurroundAudioInfo` (`NvHTTP.kt` sends it
  in the `/launch` and `/resume` request) and the two port flags `ML_PORT_FLAG_TCP_47984` and
  `ML_PORT_FLAG_TCP_47989` (`NvConnection.kt` passes them as the port flags of a start that
  failed on the network). They looked unused, and they are not.
- **Kept although no production code uses it.** `LI_BATTERY_STATE_NOT_PRESENT`,
  `LI_CTYPE_STEAM` (`ArrivalReportTest` reads it), the empty `Game.stageComplete`, the
  `resume` parameter of `launchStarting`, and the native touch
  path of `Game` (`trySendTouchEvent`, `sendTouchEventForPointer` and
  `MoonBridge.sendTouchEvent`), which stays parked. Upstream turned that path off on
  2023-09-16, Artemis ships it as "Multi-touch", and LuminalShine accepts native pen and touch
  by default (`native_pen_touch`). The owner keeps it. See the Sprint 13 backlog, item (d),
  "Direct touch".

Accepted deviations of the conversions, for the record (each reviewed):

- **`MoonBridge`:** the callbacks read the static renderer and listener once, where the Java
  read them twice, which removes a race `NullPointerException` inside a native callback. The
  `checkNotNull` sites (`StreamFailures.failure`, `stringifyPortFlags`, `bridgeClLogMessage` and
  `bridgeClStageFailed`) throw `IllegalStateException` where the callee threw
  `NullPointerException`.
- **`AndroidAudioRenderer`:** the constructor takes a non-null `Context`.
- **Renderer:** narrower constructors, explicit `NullPointerException` messages, a final class,
  the `RendererException` companion, `VideoStats` internal, and five `private final` fields.
- **`Game`:** a final class, a final `setMetaKeyCaptureState`, a `Companion` field, synthetic
  accessors and a final `usbDriverServiceConnection`; the fields assigned in `onCreate` are
  `lateinit`, so a read before the assignment throws `UninitializedPropertyAccessException`
  where the Java threw `NullPointerException` (same paths, and nothing catches either);
  non-null framework parameters; `@RequiresApi(R)` instead of `@TargetApi(R)`; and the KTX
  `edit(commit = true)`.

Lint: the lint baseline lost the 5 entries of `Game.java` and `MediaCodecHelper.java`
(`1afbded4a`, merged in `a74266ec1`): `ApplySharedPref`, `SourceLockedOrientationActivity` and
`UseRequiresApi` of `Game.java`, and the two `DefaultLocale` entries of `MediaCodecHelper.java`.
The 22 entries left filter 11 `UnusedAttribute`, 3 `RtlHardcoded` and one each of eight other
ids (`UseRequiresApi` in `NsdManagerDiscoveryAgent.kt`, `OldTargetApi`, `NotShrinkingResources`,
`VectorRaster`, `MissingLeanbackLauncher`, `InsecureBaseConfiguration`,
`ExportedContentProvider` and `CustomX509TrustManager`). See
[building](development/building.md#lint-baseline).

Coverage of the converted files (Kover lines, from the report of the phase at `a74266ec1`, the
run that produced these figures): `Game.kt` 95.5% (the Java was 96.4%),
`MediaCodecDecoderRenderer.kt` 99.7% (920 of 923 lines), `VideoStats.kt` 100%,
`MediaCodecHelper` 95.4%, `AndroidAudioRenderer` 97.6% and `MoonBridge` 98.4%. The lines of
`Game.kt` that no test reaches are the branches for Android before 11 and
before 12, the branches for Android 16 (`BAKLAVA`) and SDK 37, the catches of the Samsung
reflection, the `SecurityException` of the Wi-Fi lock, the first `surfaceChanged` and the parked
native touch path. The rest of `MediaCodecHelper` reads `/proc` of the host. `:app` runs 4,140
tests (the executed set at `0e709993e`).

Test standardization of `:app` (issue #91, `0e709993e`), with no change to production code, to
the executed tests or to their assertions:

- **Detekt.** `InjectDispatcher` and `LongParameterList` are on for every test source of every
  module, `:app` included (`config/detekt/detekt.yml`). Test dispatchers are injected, and the
  long parameter lists of builders are data classes or `copy()` from a base value.
  `LongParameterList` ignores `@Composable` and `@Implementation`, because a Robolectric shadow
  method mirrors the signature it replaces.
- **Shadows.** Five `MoonBridge` shadows were folded into `ShadowRecordingBridge`, so the app
  tests have 2 (7 before): `ShadowRecordingBridge`, and `ShadowStunMoonBridge`, which records
  the network that the process was bound to when the STUN request was made. A reset of the
  recording shadow clears the real bridge state.
- **Threads.** The tests destroy the controller handlers that they start. A probe at the end of
  the `:app` suite found 705 idle `ControllerHandler` `HandlerThread`s among 777 threads, and
  finds none now.
- **Shared test package.** `io.github.magalz.borealis.testing` holds `AndroidLevels` (the API
  level constants), `LimeLogCapture`, `ControllerContexts` (the pad-context injection),
  `Coroutines` (`unconfinedScope()` and `WorkerDispatcherRule`) and `OwnedResources` (a rule
  that closes what a test hands it).
- **Robolectric.** The configurations go from 41 to 39 (the limit is 42 sandboxes).

Entire. Three configuration commits ride the phase pull request, made by the owner on
2026-10-27: `fb9fcdb68` ("Enable Entire"), `4e1c39d13` (Entire Brain is enabled, and `AGENTS.md`,
[orchestration](development/orchestration.md) and the `br-*` agents route code questions
between Memtrace and Brain) and `5afbb49a8` (`CLAUDE.md` loads `AGENTS.md` again).

Items:

- **Done.** The conversions, the rigs and the standardization above. The defects that the
  characterization tests pin are in the Sprint 14 block of the backlog, and are fixed in
  [Sprint 16](#sprint-16-fixes-of-the-converted-code) (owner, 2026-10-28).
- **Partly done.** Test size and duplication, moved here from the Sprint 9 quality review. The
  tests of every module follow the detekt rules now (see #91). The duplicates across modules
  need `testFixtures` build changes, and are item (c) of the Sprint 14 block of the backlog.
- **Run: the device round and the owner's UAT.** The device round, on the Google TV Streamer with
  the owner's OK and on the S22: each codec the devices decode, HDR, audio, the performance
  overlay, the Starting and Quitting screens, a second device during a launch,
  picture-in-picture, the Samsung keyboard capture, the rare natives (JNI binds each one at its
  first call), CheckJNI (the debug build turns it on by itself), Quit, and an upgrade over the
  `main` build. The checks are in
  [device-validation section 3.27](development/device-validation.md#327-sprint-14-checks). The
  round ran on 2026-10-28 and found no Sprint 14 regression: the agent part first, then the
  owner's part (the pads, the keyboard, the touch, the USB prompt, the hearing and the picture)
  and the owner's end-of-migration UAT, with the orchestrator reading the logs and running some
  steps. The UAT is
  [section 3.28](development/device-validation.md#328-owners-30-minute-gameplay-uat-sprint-14):
  at least 30 minutes of play on one game while the stream options change (resolution, frame
  rate, bitrate, codec, HDR, frame pacing, audio and input), then pairing, a wrong PIN, Add host,
  Forget, Wake-on-LAN, the pinned shortcut, the TV channel, resume and Quit. The results are in
  [section 19](development/device-validation.md#19-results-sprint-14); no stopwatch figure of the
  play time was recorded. The findings went to
  Sprint 15, to Sprint 17 and to Sprint 19 (the owner first put some of them in the backlog,
  item (d) of the Sprint 14 block, and organized them the same day), and the host
  crashed twice, the known #204, since closed as a duplicate of #212 (see the
  [host-side items](#host-side-items-luminalshine)).
  Wake-on-LAN could not be tested with the PC on Wi-Fi; it needs Ethernet, or Wi-Fi wake
  support, and a sleep that holds.

### Sprint 15: The stream screens and glass

Built in the phase branch `phase/s15-stream-screens`, one merged task per issue
([#97](https://github.com/magalz/Borealis/issues/97) to
[#105](https://github.com/magalz/Borealis/issues/105)). The owner merged the phase pull request
[#106](https://github.com/magalz/Borealis/pull/106) on 2026-10-30 (`b2f311be7`), and the issues are closed.
The device round and the owner's UAT ran on 2026-10-29
and 2026-10-30, on the builds of `2e76dfcfb` and `1455bcf0a`. No step failed outright, but two UAT steps are
partial: U6 (a second device) and U7 (the keyboard and the mouse). The owner also made three decisions at the UAT
that changed the code (below). The checks are
[device-validation section 3.29](development/device-validation.md#329-sprint-15-checks) and
[section 3.30](development/device-validation.md#330-owners-20-minute-uat-sprint-15), and the results are in
[section 20](development/device-validation.md#20-results-sprint-15). The head of the phase is `4429af309`,
with the three UAT changes, whose only device check so far is a look at the Appearance rows on the TV. On
2026-10-28 the owner moved the Library, Settings
and layout items that this section held to [Sprint 17](#sprint-17-general-fixes); each says so there. The
stream items stayed, and the code of each is done.

Owner decisions:

- **Gate G2 (2026-10-28), after a live comparison on the TV and the S22.** The in-game menu and its
  popups get glass from a live copy of the video at a quarter of its size, blurred and refreshed 30 times
  a second, or a solid panel (Blur or Solid). There is no tint-only option (the owner judged it a
  nightmare for accessibility) and no frozen copy (very strange and ugly when the video moves). Every
  screen outside the game shows the user's background, moving, with no option for which screens. Both were
  Appearance options in the first version; the background option was dropped at the UAT (below).
  [ADR 0061](adr/0061-glass-and-the-animated-background-in-the-stream.md) records the
  decision, and amends decision 5 of ADR 0056 and decisions 10 and 13 of ADR 0057. The spike that gave the
  measures (issue #99, branch `spike/s15-stream-glass`) was never merged.
- **No lateral movement in the in-game menu (2026-10-28).** The owner could not reproduce the focus loss of
  the Sprint 12 round, and decided that Left and Right do nothing in the menu.
- **The contrast of the glass (2026-10-29).** The glass is the viewer's own tint and blur (40 percent at 8 dp
  at Standard, 85 percent at 48 dp at Reduced). The text on it has a halo, the segmented controls sit on a
  solid container, and the focus outline has a casing. The tint floor of 83 percent of the first version was
  dropped.
- **The error of a running stream is a popup (2026-10-29).** It stands over the last frame, frozen and
  blurred, and the scrim stays over the blurred frame too (the scrim is the light one since the UAT).
- **The owner's UAT (2026-10-30).** Every step passed except two partial results, and the owner decided three
  things, which are in the code ([ADR 0061](adr/0061-glass-and-the-animated-background-in-the-stream.md),
  decision 11; merges `4dabac9db` and `1d73bc0b7`). The partial results first:
  - **U6, a second device: partial.** A tap on the running app entered directly, which is the resume choice by
    design. The path that asks (a pinned shortcut, or Start on another app while one runs) is not confirmed: the
    owner said it "just entered directly", and it is not known which entry they used. The agent's retest of
    "another app" was void because the host crashed and the running app was gone. A device check in Sprint 17.
  - **U7, the keyboard and the mouse: partial.** Ctrl+Alt+Shift+M passed. The Back hold of the mouse did not
    work with the owner's mouse, whose side Back button arrives as a right click: see the Sprint 17 item in
    Input. It is not known whether "Mouse back and forward buttons" was on.

  The three decisions:
  - **The popups over the game.** The Quit popup looked like a hole (U1): its panel of 40 percent glass was
    almost transparent, and the scrim of 72 percent turned the background black. The owner chose, separately, to
    change the error popup over the frozen frame the same way, because it shares `StreamDialog`. Now the
    scrim is the page at 35 percent (the side panel's) and the panel is 85 percent of the surface, solid
    where the rules say. Over the background outside the game, the glass of ADR 0057 decision 8 is unchanged.
    On the 85 percent panel over white, ink is 9.50:1, ink-2 6.74:1, accent-soft 6.20:1 and danger-ink 5.01:1
    without the halo. The halo stays, and the owner may drop it later.
  - **No option for the background outside the game.** "Background before and after the stream" is dropped.
    The screens outside the game follow the Background of the Library (style, Off, Reduce motion, the battery
    saver). A clip still shows its still while the stream holds the decoder, and every style is held still
    under the conflict dialog and the error popup, where the host blurs. A value stored under the old key is
    ignored and stays in the DataStore file.
  - **"Menu glass in the stream" is "Stream menu style", Blurred or Solid**, with the same stored ids and
    default.
  The owner's review of the 53 screenshot references (gate G1) made no other mark.

Items, with what each became:

- **Background during the stream start.** Done in #103 (ADR 0061). The Starting screen shows its steps on
  a glass panel over the user's background, and so do the other screens outside the game: the conflict,
  the error, Quitting and Disconnecting. It is the user's Background as the Library shows it, with no option
  of its own: the first version had "Background before and after the stream" (Moving, Still or Off), and the
  owner dropped it at the UAT on 2026-10-30. The background goes when the phase turns Streaming, not before the
  first frame: the first frame can come before the connection reports the stream started, so the cut
  follows the phase. This changes the Sprint 9 rule that the background is never in a stream.
  - The risk, a background clip competing with the stream decoder for the hardware decoder on the TV, is
    answered by the clip lifecycle of ADR 0061: a clip style plays only while no stream decoder is
    configured, is released before the decoder is configured, and shows its still while a decoder is up
    (Quitting, Disconnecting, or an error before the connection has stopped). A Compose style keeps moving.
    In the spike the TV showed 0 decoder errors and no start cost beyond the spread of about 2 s between
    runs. The accessibility rules of ADR 0057 win, as they do in the Library.
- **Connecting and disconnecting screens.** Added at the Sprint 10 UAT (2026-10-21). Done in #103 and #97.
  Quitting, and the new Disconnecting screen, show their text over the background with its halo.
- **In-game menu in the Library's glass style.** Added at the Sprint 10 UAT (2026-10-21). Done: the spike
  and ADR 0061 (#99), and #104. The menu, its side panel and the Quit popup draw the copy of the video
  under the viewer's tint, with the Appearance option "Stream menu style" at Blurred (the default) or
  Solid (named "Menu glass in the stream", Blur or Solid, until the UAT of 2026-10-30). The copies stop when
  the menu closes and in picture-in-picture. The Quit popup over the menu is a firm panel under a light scrim
  since the UAT (the owner's decisions above). ADR 0061 amends decision 10 of
  [ADR 0057](adr/0057-glass-surfaces-and-the-accessibility-settings.md), which gave the stream no glass.
- **Quit confirmation of the stream as a centred popup.** Added at the Sprint 10 UAT (2026-10-21). Done in
  #100. The popup is inside the chrome layer, not a dialog window, and shares `StreamDialog` with the
  conflict dialog. A tap outside, B and Back close only the popup, and the focus returns to the Quit row.
- **Quit wording in three places.** Done in #100: `QuitCopy` in the design system is the one source of the
  wording, for the Library's action sheet, the popup and the conflict dialog.
- **A Quit from the user logs an error.** Done on the client in #97. The `-1` that follows the user's own
  Quit is logged at info (`quit stream ended`), skips the connectivity test and shows no error, and every
  exit asks the system to finish the activity once, so `Duplicate finish request` should be gone (the round
  checks it on the devices). The host side is
  [NortheBridge/luminalshine#218](https://github.com/NortheBridge/luminalshine/issues/218): the host
  disconnects the control stream with no termination message (see the
  [host contract](host-contract/luminalshine.md), section 7.6).
- **Quit took about 17 s once on 26.10.0-beta.1.** Partly done. #97 logs the stages of a Quit with their
  times (`quit accepted`, `quit cancel sent`, `quit cancel answered ms=`, `quit check answered ms=`,
  `quit stream ended`, `connection stop done ms=`, `activity finished`), and "Quitting `<app>`…" shows from
  the confirmation. By the host source the wait is the host's: it answers `/cancel` only after it has
  stopped the sessions, ended the app and restored the display, and which step took the 17 s is not known.
  The owner filed it as
  [NortheBridge/luminalshine#217](https://github.com/NortheBridge/luminalshine/issues/217), with the list
  of what `/cancel` waits on. The stream of that Quit ends with the `-1` of
  [#218](https://github.com/NortheBridge/luminalshine/issues/218) before the host answers (the item
  above). The round timed it again on 26.10.1 (3.29, step 1): each of three Quits on the TV took 5.6 to 6.0 s in
  `/cancel`, and about 5 s of it was the display helper's transactional revert in the join of the last session
  ([device-validation section 20](development/device-validation.md#20-results-sprint-15)).
- **Indeterminate progress indicators ignore Reduce motion.** Done for the Quitting and Disconnecting
  screens, which draw the Borealis loader, and it stands still when animations are removed (#97). The Add
  host and Privacy part is in [Sprint 17](#sprint-17-general-fixes).
- **The in-game menu loses its focus on Left or Right.** Found by the owner in the Sprint 12 round
  (2026-10-24). Done in #98, by a decision and not a fix: the bug did not reproduce, and on 2026-10-28
  the owner decided that the menu has no lateral movement. Left and Right are consumed, an option row
  changes its value on OK or A and wraps, and Up and Down reach every row and every Send keys chip, in one
  order. A touch on a segment still works on the phone. The sequence of D4 (the round pressed 25 Downs, OK,
  Right, OK on the S22 and 14 Downs on the TV) reaches Quit in an adapted form that two tests pin: Down to
  Send keys, OK, Right, OK, then Down to Quit. The round checks it on the devices.
- **Second device during a launch.** Found in the Sprint 14 device round (2026-10-28). Done in #101: a
  start that finds an app running asks on both paths, the `/serverinfo` path and the 400 path, unless the
  user chose Resume, Continue or Try again for that app (from Sprint 17b Try again asks too, BORE-4). The audit trail records `entry=asked` or
  `entry=chosen`. A pinned shortcut or a TV poster for a running app asks now. One risk stays: if another
  device restarted the app that the Library shows running, Resume enters it without asking, because the
  host gives a paired client no session id. The host proposal is
  [discussion #221](https://github.com/NortheBridge/luminalshine/discussions/221). The rule is in the
  [host contract](host-contract/luminalshine.md), section 7.6. It changes
  [UC-003](use-cases/0003-join-or-replace-a-running-app.md), where every choice was explicit.
- **Disconnect gives no feedback.** Found in the Sprint 14 UAT (owner, 2026-10-28). Done in #97: the
  phase Disconnecting shows "Disconnecting from `<app>`…" for at least about 1 s and waits for the stop
  for at most 5 s, and then the Library says "Disconnected. `<app>` is still running on the PC.", the way
  it says "App quit.".
- **A keyboard and mouse combo opens the in-game menu.** Found in the Sprint 14 UAT (owner, 2026-10-28).
  Done in #102: Ctrl+Alt+Shift+M opens the menu, consumed before the PC, and the Back button of the mouse
  held for 1 s opens it too (with "Mouse back and forward buttons" on; a short press still reaches the PC,
  and the right click that Android delivers as Back does not count). Ctrl+Alt+Shift+Q goes through the
  session's Disconnect. The stream hint names the chord, and the mouse Back hold when that setting is on.
  A game that uses the side button as push-to-talk opens the menu after 1 s.
- **The error of a running stream as a popup over the last frame.** Added by the owner on 2026-10-29. Done
  in #105. When a stream that showed a frame fails, the error is the shared `StreamDialog` (the message, Try
  again, Diagnostics and Close, with Wake PC or Pair again where they applied) over one copy of the video
  taken at the top of `connectionTerminated` and `stageFailed`, before the connectivity test and the stop:
  on the S22 the decoder is released about 260 ms later and a copy then fails. The user's Quit, a graceful
  end and the first-frame watchdog get no copy. With no frame, the popup stands on the user's background. A
  tap outside does nothing, and Back and B close it, to the Library. The panel follows the Stream menu
  style rules, and the conflict dialog and the popup over the background get the window blur of ADR 0057
  decision 8 (a blurred, frozen background and no scrim on API 31 and later). Over the frame, the popup has
  the light scrim and the firm panel that the UAT decided (above).

Known limits of the code, and where each one is now. They were placed on 2026-10-30, with the findings of the
UAT, so none is left with no place. The owner can move any of them:

- **Focus outline with Thicker focus outline:** 0.5 dp of its casing is cut by the scroll clip of the side
  panel at the left and right edges, and at the top and bottom when the menu is scrolled to an end. The
  ring and 1 dp of casing stay whole, and 3:1 holds. A design-system layout change would remove it. In
  [Sprint 17](#sprint-17-general-fixes), Accessibility and layout.
- **The halo of the popup's title and body:** its faint tail is cut by the 2 dp bleed of the content layer.
  It is cosmetic, and the contrast tests are not affected. In Sprint 17, Accessibility and layout.
- **A rotation after a failure:** the frozen frame is placed and scaled when it is copied, so a rotation,
  a split-screen resize or leaving picture-in-picture after the failure leaves it at the old offset. It is
  rare, and nothing crashes. In Sprint 17, Video and the stream screens.
- **A copy that never answers:** the pending state has no time cap; it relies on `PixelCopy` answering
  every request. If it never did, the popup would stay on black under its scrim with a solid panel, and
  every action would work. While a copy is pending (about 0.1 to 0.3 s: 76 ms on the S22, 314 ms on the
  TV) the panel is solid; it turns to glass when the frame arrives. In Sprint 17, Video and the stream
  screens.
- **A phone in landscape:** the three or four actions of the popup stack, and with large text the panel
  scrolls. It is covered by a test and a reference. No device round has reported it (the S22 steps of 3.29 are
  not recorded), so it is a device check in [Sprint 17](#sprint-17-general-fixes), Video and the stream
  screens.
- **Not measurable in Robolectric:** whether the offscreen layer of the halo is kept across frames (its
  cost on a TV), bitmap reuse against the hardware renderer, the colour of an HDR copy, and the first copy
  after the menu opens (129.7 ms on the S22 in the spike). The owner passed the look of the menu on the S22
  in the UAT (U4) with no note, but none of the four was measured, so they are device checks in Sprint 17,
  Video and the stream screens. A real `PixelCopy` at the moment of a drop is no longer open: the logs of
  the TV (2026-10-29) and of the S22 show the request before `Connection terminated` and the copy after it.
- **`StreamChromeHost.handleBack`** still handles the Failed phase, which is unreachable while the popup is
  composed. It is a harmless fallback. Two branches have no test, `FrozenFrame.kt` (the copy worked but the
  view has no bounds when it ends) and `VideoSource.kt` (a refused `PixelCopy` request); the patch
  coverage of #105 is 98.7%. In [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling), with the
  tooling items: remove the unreachable branch, and test or delete the two branches.
- **The test fixtures:** other tests that end on a screen outside the game with the default look (the
  default background style, which moves) have the order hazard that `StreamBackTest` had, and
  `VideoGlassSpec.kt` repeats the Reduced values (85 percent, 48 dp) that `GlassRules` keeps private. Both
  are in [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling).

The two flaky tests and the duplicated pixel helpers, which the owner listed for the backlog on 2026-10-30 from the
gates and reviews of the phase, are in [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling) too. The bottom-edge line on the TV and the owner's mouse, which
came from the UAT, and the orphan DataStore key are in Sprint 17. The results of the
round are in [device-validation section 20](development/device-validation.md#20-results-sprint-15).

Run: done on 2026-10-29 and 2026-10-30, and the results are in
[device-validation section 20](development/device-validation.md#20-results-sprint-15). The device round, on the
Google TV Streamer with the owner's OK, was the drop check of #105 and the TV part of
[section 3.29](development/device-validation.md#329-sprint-15-checks) (Quit three times with the stage lines
and the host log, Disconnect, the menu with no lateral movement, and the popup over the frozen frame). The
owner's UAT, [section 3.30](development/device-validation.md#330-owners-20-minute-uat-sprint-15), about 20
minutes by hand on both devices, passed every step except two partial ones (U6 and U7, above) and ended with the
decisions above. The steps of 3.29 that neither the TV part nor the UAT ran have no result recorded, and the
changes of the UAT have only had their Appearance rows looked at on the TV. They are for the owner's next device check, and the
owner decides which to run.

### Sprint 16: fixes of the converted code

Owner decision of 2026-10-28; see the
[order of the coming sprints](#order-of-the-coming-sprints-owner-decisions-of-2026-10-21-and-2026-10-28).
Built in the phase branch `phase/s16-converted-fixes`, from `1220cc365`, in six batches and a wave 2
([#108](https://github.com/magalz/Borealis/issues/108) to
[#113](https://github.com/magalz/Borealis/issues/113)). The phase gate passed at `5c364487c`, with the
six batches, and wave 2 was merged on top of it as `4e1985c6f`. The owner merged the phase pull
request [#114](https://github.com/magalz/Borealis/pull/114) on 2026-11-02 (`437ab48cd`), and the
issues are closed. The device round ran on 2026-11-01 ([section 3.31](development/device-validation.md#331-sprint-16-checks),
results in [section 21](development/device-validation.md#21-results-sprint-16)): no step failed on
the client side, and none of its findings is a Sprint 16 regression.

- **Scope:** item (b) of the blocks "From the Sprint 12 conversion", "From the Sprint 13
  conversion" and "From the Sprint 14 conversion" of the [backlog](#backlog-not-scheduled): the
  defects that the conversions found and kept. 34 were open from Sprint 12 (the first, #69, was
  fixed), 53 from Sprint 13 and 41 from Sprint 14, 128 in all.
- **Triage first:** six inventories at `b2f311be7` sorted the 128 entries, and the owner approved
  the triage in two rounds on 2026-10-30. Each entry was a real defect, a latent one, a dead path,
  upstream behaviour, intended, or gone. The owner asked to fix every latent and every upstream
  entry too.
- **Outcome:** 113 entries are fixed, 5 are recorded with no change (C1, C9, C17, O7 and U8), 4 are
  closed (P4, U10, G-M5 and R2), and 6 are moved: P9 and B3 to [Sprint 19](#sprint-19-secops), C18
  to the open owner decision of [Sprint 17](#sprint-17-general-fixes), K6 and C4 to
  [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input), and A8 to
  [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling). Of the 113, U2 is fixed by the same change as
  U1. The owner-approved triage had U2 as intended and U8 as a fix: the owner moved U2 to the fixes
  on 2026-10-30, and batch D found that U8 is not a defect. Each entry of item (b) of the three
  blocks now ends with its triage id and what Sprint 16 did, and the triage corrected a few of the
  descriptions there (S12-09, S12-14, P4, U3, U7a, C3, C17, C19c, C20c, G-M7, R3, R6 and B3).
- **Batches.** Each batch was an issue and a branch, merged into the phase with a merge commit:

  | Batch | Issue | Entries fixed | Merge |
  | --- | --- | --- | --- |
  | E: the stream activity, the audio renderer and `MoonBridge` | #110 | G-K1 to G-K3, G-M1 to G-M4, G-M6, G-S1, A1 to A7, B2 | `87558ae3a` |
  | C: the keyboard, pointer capture, touch and the on-screen controller | #109 | K1 to K5, T1 to T5, G-M7, O1 to O6, O8 to O11 | `6b341d9f3` |
  | A: network, discovery, preferences and support | #111 | S12-03 to S12-11, P1 to P3, P5 to P8, P10 | `ca1fec363` |
  | D: the USB pad drivers and `ControllerHandler` | #108 | U1 to U7, U9, C2, C3, C6 to C8, C10 to C16, C19 to C21 | `0fd6b0dfa` |
  | F: the video renderer, `MediaCodecHelper` and the JNI callbacks | #113 | R1, R3 to R11, H1 to H6, B4 | `342fde0cb` |
  | B: the host store | #112 | S12-01, S12-02, S12-12 to S12-20, P11 to P14 | `694102f09` |
  | Wave 2 | #108, #110 | C5, G-S2, B1 | `4e1985c6f` |

  Wave 2 waited for the batches it couples. G-S2 makes `Game` stop a connection that never
  connected, which is safe only after the S12-09 fix of batch A. B1 changes a constant that batch A's
  `NvConnection` and batch F's renderer read, and C5 changes a constructor that batch E's `Game`
  calls. Before G-S2, wave 2 made two changes to `NvConnection` that the merge review of batch A
  asked for: the native calls of a stop run only for a bridge that its own connection set up (a
  failed native start cleans its bridge up itself), and a GFE start cancelled before its first
  `/launch` sends none. Its gate passed at `84bb6430d`, the head of the wave. The phase also has
  two test commits that fit one batch's change to another batch's tests
  (`40caf3011` and `28f474259`), a style commit (`025391275`) and one comment fix (`5c364487c`).
- **Owner choices.** How each of these entries is fixed is a product choice, approved with the
  triage on 2026-10-30, unless a date says otherwise:
  - G-M7: a two-finger trackpad tap is a right click whichever finger lifts first.
  - O10: the inert long-click path of the on-screen buttons is removed, not wired to a key code.
  - S12-15: an OFFLINE poll no longer refreshes the TTL, so a host that stayed offline shows UNKNOWN
    after a re-open, and the Library hears OFFLINE once. ONLINE is still told at every poll, by
    design.
  - B1: `VIDEO_FORMAT_MASK_10BIT` is `0xAA00`, as in `Limelight.h`.
  - P14 (b): a client id file that is not hex is kept, with a warning log. A new id would unpair the
    client from every host.
  - U3: the trigger motors are zeroed at stream end too, not only when the USB service stops.
  - A5: a second `cleanup` of the audio renderer does nothing.
  - C9: recorded only, beside the intended entries: the defect it describes does not exist.
  - U2: fixed with U1 (2026-10-30).
  - B4: the video and audio start log and clear a Java exception, and return no failure, because the
    vendored typedefs return `void` (2026-10-31). Sprint 19 looks at it again.

  Choices of the batches and their reviews, accepted at the merge: C2, one motion source for each
  type and controller number; C19 (b), the report rate read as an unsigned 16-bit value and capped
  at 200; S12-01, `withListFrom` stays; S12-08 (a) and (b), an app id above `Int.MAX_VALUE` and the
  32-bit `status_code` stay, as intended; G-S2, the audit session is not ended when the user leaves
  before the connection starts, which the wave 2 brief had asked for (the wave 2 merge review,
  2026-10-31). No session of the activity can be open there, because `connected` and the start of
  the audit session happen together, and the audit session is process-wide, so ending it there
  could only end another activity's session.
- **Method.** The fixes followed the [TDD rule](development/tdd.md): the test that pinned the defect
  was changed in a `test:` commit that failed on its assertions, then the `fix:` commit. The merge
  review of batch F noted two exceptions in follow-ups of its reviews: a test that came after its
  change (`b87367818`, R5) and a `refactor:` commit that moves a read (`d18cf7545`). A deletion
  needed no failing test; most deletion commits have the compiler proof and the check for callable
  references, Compose, JNI, the manifest, reflection and Hilt. A race or memory-visibility fix got a
  deterministic test where one could be built (a latch, a fake executor or a throwing fake);
  otherwise the commit names the exemption, for example S12-13, S12-19, U4, A7, R8, the gap
  between the acquire and the held place of S12-09, and the order check of the G-S2 bridge flag.
  Other commits name an exemption for a change with nothing to test: B4 (C that no unit test runs),
  U9 (empty framework bodies), P5 (no change of behaviour) and C16 (a comment). The batches ran as
  separate sessions, three at a time, each with its own implementer and reviewer, and up to two fix
  rounds a task. Each batch also got a fresh review, entry by entry against its brief: before the
  merge for A, D, F, B and wave 2 (on a tree merged with the phase), and after it for E and C,
  which were merged before the owner asked for that review on 2026-10-31.
- **Phase gate.** At `5c364487c`, with the six batches merged: `spotlessCheck detekt lint
  testDebugUnitTest :build-logic:test assembleDebug licensee koverXmlReportBorealis` passed in
  11 min 29 s, with 4,431 `:app` tests and no failure. The gate of wave 2 passed at `84bb6430d`.
  The full phase gate passed again at `4e1985c6f`, with all the code (the six batches and wave 2):
  BUILD SUCCESSFUL, 4,451 `:app` tests and no failure. The Roborazzi verify of
  `:borealis:designsystem`, `:borealis:library`, `:borealis:stream` and `:borealis:settings` also
  passed at `4e1985c6f`.
- **What it found for later.** New items are in [Sprint 17](#sprint-17-general-fixes) (Input, Pads,
  Video and the stream screens, and the stream session),
  [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling) (a flaky
  test), [Sprint 19](#sprint-19-secops) and [Sprint 20](#sprint-20-release-preparation) (the host
  version line).
- **Order:** the fixes come before the refactors of Sprints 18a to 18d. The triage removes dead and
  unreachable paths, which shrinks the refactor, and the refactor then does not have to keep known
  defects on purpose.
- **Ends with a device round.** Run on 2026-11-01 on the Google TV Streamer and the S22, on the
  debug build of `baf64f5dc`, with LuminalShine 26.10.1: the agent part and the owner's checks.
  Wake-on-LAN was not run (the PC does not sleep), DeX does not apply (none at hand), and the
  trigger motors need a GIP pad. Its findings went to Sprint 17 (the stream session and audio) and
  to the host-side items. See
  [device-validation section 21](development/device-validation.md#21-results-sprint-16).

### Sprint 17: general fixes

Sprint 17a: done, merged as [#122](https://github.com/magalz/Borealis/pull/122) on 2026-11-02 (`e538ed99c`). Sprint 17b:
done, merged as [#125](https://github.com/magalz/Borealis/pull/125) on 2026-11-04 (`08cfcc849`), from the phase branch
`phase/s17b-general-fixes`. Its 31 task cards (BORE-3 to BORE-30, BORE-32, BORE-34 and BORE-38) and its Phase card
BORE-2 are Done in itsaplan; BORE-31 was canceled. Its device round ran on 2026-11-04 and passed. The runbook is
[section 3.33](development/device-validation.md#333-sprint-17b-checks),
and the reads, the round's results, the findings and the items not run are in
[section 23](development/device-validation.md#23-results-sprint-17b). Owner decision of 2026-10-28, later the same day; see the
[order of the coming sprints](#order-of-the-coming-sprints-owner-decisions-of-2026-10-21-and-2026-10-28).

On 2026-11-02, after Sprint 16, the owner split the sprint in two, run one after the other, each
with its own phase pull request and device round. The numbers of the later sprints do not change.

- **Sprint 17a** takes [Audio](#audio), [Video and the stream screens](#video-and-the-stream-screens)
  and [The stream session](#the-stream-session): the stream activity, the renderer and the audio,
  and a device round on the picture and the sound.
- **Sprint 17b** takes [Library and Settings](#library-and-settings), [Input](#input),
  [Pads](#pads) and [Accessibility and layout](#accessibility-and-layout): the input and pad code and
  the Compose screens, and a device round on the controls and the screens.

Status: Sprint 17a was built in the phase branch `phase/s17a-stream-fixes`, from `812fe6831`
([#116](https://github.com/magalz/Borealis/issues/116) to
[#119](https://github.com/magalz/Borealis/issues/119)). The last code gate passed at `fc815b85a`. The owner
merged the phase pull request [#122](https://github.com/magalz/Borealis/pull/122) on 2026-11-02 (`e538ed99c`), and
the issues are closed. Its device round of 2026-11-02 passed; the results, the findings and the items not run are
in [device-validation section 22](development/device-validation.md#22-results-sprint-17a).

Why: about 57 items, many of them investigations on the devices with the owner, and several in the
same files (`Game.kt` in the stream session, input and video; `ControllerHandler` in pads and input).
Two smaller sprints keep the pull requests small and each device round on one subject. Two
orchestrators in parallel were ruled out: they would share the machine's Memtrace and Gradle, the
devices and the owner's time, and the same files.

The sprint takes everything that is not a conversion item and does not fit one of the other planned
sprints squarely (owner: "everything that is not conversion and does not fit perfectly in one of the
sprints already planned"). It comes after the fixes of the converted code, so that every fix comes
before the refactor. Each item keeps its text, its source and its owner date, and says where it came
from: Sprint 15, the [backlog](#backlog-not-scheduled), or the backlog by way of Sprint 15 on the
same day. The items marked "From Sprint 16", and the section on the stream session, came from the
reviews of the fixes of the converted code (2026-10-30 and 2026-10-31). The items marked "From
Sprint 16" are not Sprint 16 regressions, unless the item says so.

The deferred RTSP parser rework is not here: it stays in the backlog, deferred by the owner. What
the plan already holds for [SecOps](#sprint-19-secops) and
[release preparation](#sprint-20-release-preparation) stays there too.

#### Audio

The audio items come from the two audio entries of item (d) of the Sprint 14 block of the backlog
(the runs, and the audio behind the picture), and from the audio follow-up of 2026-10-28 on the TV.
The follow-up ran without code changes, as the owner asked; its method, its table and its findings
are in
[device-validation, Audio follow-up, 2026-10-28](development/device-validation.md#audio-follow-up-2026-10-28).
In the Sprint 16 round (2026-11-01) the owner heard a lot of crackling on the S22 and clean sound on
the TV: the same audio runs, not a Sprint 16 regression
([section 21](development/device-validation.md#21-results-sprint-16), finding 4).

- **Audio runs on the S22 and on the TV.** Moved here from item (d) of the Sprint 14 block of the
  backlog. `AndroidAudioRenderer` drops a decoded packet while 40 ms or more of audio are pending
  (`PENDING_AUDIO_LIMIT_MS`, the upstream rule, which bounds the latency), and logs "Too much
  pending audio data". LuminalShine sends audio only while the PC plays sound, so each sound after
  silence arrives at once. On the S22 the queue reaches about 90 ms and about 14 packets are dropped
  (the log lines of one run), which may cut the start of short sounds. On the S22 the `main` build
  does the same. The agent part did not see it on the TV, but the owner's UAT did, with the audio of
  a game: the owner heard a loss in the first seconds of each stream (A3), and stutters at 1080p
  (A2). The log has the runs at the start of the stream and in mid-play, with no network loss:
  07:57:52 to 07:58:04 and 07:58:16 to 07:58:21 at 1080p (A2, pending 45 to 65 ms), and 08:20:00 to
  08:20:12 with Balanced frame pacing (A4). The cause of the mid-play runs is not known. Possible
  ways: ask the host for continuous audio, or a short start buffer, and look at the mid-play runs on
  their own (finding U2). The "ask the host for continuous audio" way is also the optional feature
  that item (d) of the Sprint 12 block listed (merged here, owner, 2026-10-28): send
  `continuousAudio=1` in `/launch`, so the client gets a steady audio stream on a silent PC.
  LuminalShine supports it. The owner asked for an investigation first, without code changes
  (2026-10-28), and it ran the same day: an A/B of the Sprint 14 build and the build before it on
  the TV, and a reading of the code. The runs are older than Sprint 14: the build before it dropped
  three times as much in the same condition. They follow 1080p, and Balanced most (none at 720p),
  and they come when sound starts again after silence, and once as a 13 s run in the middle of a
  sound. Decision (owner, 2026-10-28): fix them in this sprint, measured before and after with the
  same method as the follow-up (eight short beeps with 3 s of silence between them, then a 60 s
  tone, one stream for each row). Sprint 17a measured it before and after, on the TV and the S22,
  with that method. `continuousAudio=1` made the runs worse (TV Balanced 406 drops and fps limit 222,
  against 263 and 154 without it), so the drop limit was the cause. Owner decision (2026-11-02):
  `PENDING_AUDIO_LIMIT_MS` at 100 ms, and continuous audio off (the `StreamConfiguration.continuousAudio`
  field stayed, off by default, with no caller, until Sprint 18a deleted it with its query). Result: TV 146 and 64 drops become 4 and 1; S22 140
  and 33 become 15 and 29, and on the S22 most drops come at the start of the stream (11 of 15 and 17
  of 29). See [device-validation, Audio measurement, Sprint 17a](development/device-validation.md#audio-measurement-sprint-17a-2026-11-02).
- **Audio behind the picture on the TV: the Bluetooth notice.** The entry "Audio behind the picture
  on the TV" of item (d) of the Sprint 14 block of the backlog becomes this work, because the cause
  is known now. The owner heard the audio after the picture (lip sync) in every channel layout,
  stereo too (A5, finding U3). The owner first put it in the backlog, with no A/B against `main`
  ("the aim now is to see that everything works as before"), and then asked for an investigation
  first, without code changes (2026-10-28). The follow-up found the cause: the Bluetooth output.
  With the owner's Bluetooth audio device connected, the Streamer sent the audio of the stream to
  Bluetooth A2DP, whose output thread reported 270 to 281 ms of latency, against 141 ms for HDMI,
  and with Bluetooth off the owner judged the sync good. Other apps hold their video to match the
  audio; a game stream does not. Decision (owner, 2026-10-28): when the audio goes to a Bluetooth
  output, show a one-line notice for a few seconds, and then let it go away. Sprint 17a: done. The
  notice is one line on a light glass card at the top of the screen, for about 4 s, with no scrim
  and no focus or input (owner decision, 2026-11-02). It shows at the start, and once each time the
  sound moves to a Bluetooth output during the stream. The device round of 2026-11-02 passed it
  ([section 22](development/device-validation.md#22-results-sprint-17a), step 10).
- **The audio delay in the performance overlay.** Decision (owner, 2026-10-28): if possible, add a
  line to the performance overlay with the audio delay. Android can estimate it from the
  `AudioTrack` timestamps; the client reads none today. Sprint 17a: done, as one line in the Detailed
  overlay from `AudioTrack.getTimestamp`, with a dash until a timestamp exists. Not in Compact. The device round of 2026-11-02 passed it on both
  devices ([section 22](development/device-validation.md#22-results-sprint-17a), step 3).
- **A 2-channel output, with 5.1 or 7.1 asked for.** On the Streamer, a track for 7.1 on a
  2-channel output leaves the fast path (5.1 was not measured): it goes to the normal mixer, with a buffer 11 to 16 times
  larger, which adds about 250 to 320 ms (Android's figures in the follow-up: 405 ms against 151 to
  163 ms on HDMI, 615 ms against 291 ms on Bluetooth). Decision (owner, 2026-10-28): when the
  current output of the device has only 2 channels and the setting asks for 5.1 or 7.1, ask the host
  for stereo, log it, and say so with a one-line notice for a few seconds at the start of the
  stream. Sprint 17a: done. When the routed output reports 2 channels or fewer and 5.1 or 7.1 is
  set, the stream asks the host for stereo and logs it. Only at the start, since the channel count
  goes in `/launch`; the notice says so once. The device round of 2026-11-02 passed it on both devices
  ([section 22](development/device-validation.md#22-results-sprint-17a), step 4).
- **One notice modal.** The Bluetooth notice and the channel notice share one small notice modal,
  since there are two now (owner, 2026-10-28). Sprint 17a: done as one card for both notices (see
  the Bluetooth item).
- **The start burst of the S22 audio.** From the Sprint 17a round (2026-11-02): at the start of a stream the
  S22 drops about ten packets of 5 ms, with a pending peak of 105 to 135 ms
  ([section 22](development/device-validation.md#22-results-sprint-17a), finding 1). It is not a regression.
  Sprint 17b: A1 (BORE-31) is canceled: a start window only moved the burst, so the question is research (BORE-33, backlog). The A/B table is in [section 23](development/device-validation.md#23-results-sprint-17b).
- **"(Bluetooth)" on the Audio delay line.** From the Sprint 17a round (2026-11-02): the owner asked for
  "(Bluetooth)" next to the Audio delay line when the output is Bluetooth.
  Sprint 17b: done in the phase (BORE-19). The round checks it ([3.33](development/device-validation.md#333-sprint-17b-checks), step 23).

#### Library and Settings

Moved here from Sprint 15 (owner, 2026-10-28), unless an item says otherwise.

- **A pinned app shortcut fails when Borealis is not running.** Found in the Sprint 12 round
  (2026-10-24); the owner put it in Sprint 15, and moved it here. The launch request of the shortcut
  fires once the app list loads from the cache, before the first poll gives the host an address, so
  `ServerHelper.doStart` shows "Computer is offline" and starts nothing. Proposed fix, with a test
  first: wait for the host's first poll answer before the stream starts; a host that never answers
  still ends in the offline message. See
  [device-validation section 17](development/device-validation.md#17-results-sprint-12),
  the follow-up on the S22. The Sprint 14 round did not measure it: in B6 of
  [section 19](development/device-validation.md#19-results-sprint-14) the owner pinned the
  shortcut and said that it works, but the tap with Borealis not running was not reported.
  Sprint 17b: done in the phase (BORE-3): the launch waits for the host's first poll. The round checks a cold tap (3.33, steps 2 and 31). In the backlog: BORE-35 (a TV shortcut opens Hosts and starts nothing) and BORE-36 (a tap during the wait leaves the launch pending).
- **Back from Apps to Hosts plays a shrinking animation.** Found by the owner in the Sprint 12 round
  (2026-10-24), on the TV and the phone. The other screens of the Library fade (`FadingNavHost` in
  `LibraryNavHost.kt`). Find where the shrink comes from, and make this back like the others.
  Sprint 17b: done in the phase (BORE-8): the Back from Apps to Hosts fades. A cancelled swipe may show a few blank frames, which the owner accepted. The round checks it (3.33, steps 7 and 28).
- **A forgotten host is not found again until the app restarts.** Found by the owner in the
  Sprint 12 round (2026-10-24). After Forget, the host does not come back as "Found on this network" until
  the app is closed and opened again. Check whether discovery skips a host it already reported, in
  `ComputerManagerService` and the mDNS agents, with a test first. The owner first asked for it at
  the Sprint 10 UAT (2026-10-21), as a backlog item that is merged here (owner, 2026-10-28). The
  Sprint 14 UAT saw it again on the TV: in B1 of
  [device-validation section 19](development/device-validation.md#19-results-sprint-14)
  the host came back only after the app was killed.
  Sprint 17b: done in the phase (BORE-6): a forgotten host is found again while Hosts polls. The round checks it on the S22 and the TV (3.33, steps 6 and 29). No device below Android 14 is at hand, so the JmDNS path of Android 9 to 13 is not checked.
- **A refresh button on Hosts.** After Forget, the Hosts list does not update until the app is
  restarted. The owner wants a refresh button on Hosts. The owner had put it after SecOps
  (Sprint 19), or post-MVP. Moved here from the backlog, with the forgotten-host item above (owner,
  2026-10-28). The fix above may make it unneeded; the owner decides.
  Sprint 17b: no button in this sprint. The forgotten-host fix comes first, and the owner decides again after the device round.
- **Add host says "Pair it" for a host that is already paired, and does not say that the host is
  already added.** Found in the Sprint 12 round (2026-10-24); the owner put it in Sprint 15, and
  moved it here. `shell_host_added` shows for any added host. Word it by the host's pairing state.
  In the Sprint 14 UAT (2026-10-28) the owner added a host that was already added or paired and got
  no word about it: say "already added" or "already paired". The same screen has the keyboard of the
  field, moved to Sprint 15 from item (d) of the Sprint 14 block of the backlog, and from there to
  this sprint (owner, 2026-10-28): the owner wants a numeric-style keyboard, with `.`, `/` and `:`
  at hand, instead of the full keyboard, if Android allows it. `AddHostScreen.kt` already sets
  `KeyboardType.Uri`, so check what that gives on the S22 and on the TV (the keyboard of Google TV
  may ignore it), and whether another input type is possible. Host names must still be typeable. See
  B2 and finding U6 in
  [device-validation section 19](development/device-validation.md#19-results-sprint-14).
  Sprint 17b: done in the phase (BORE-7): the message names the host's state (added, already added, already paired). The address field keeps `KeyboardType.Uri`; the round checks the keyboard on the S22 and the TV (3.33, steps 5 and 30).
- **TV focus after the host Options sheet.** Moved to Sprint 15 from item (d) of the Sprint 14 block
  of the backlog, and from there to this sprint (owner, 2026-10-28). After the sheet (Details and
  Forget) was closed with Back over the Apps screen, no node had focus, and the D-pad did nothing
  until another Back, which went to Hosts with the focus on the Continue row. The owner had left the
  sheet open in B1 and B4. It is Library code, not Sprint 14. See
  [device-validation section 19](development/device-validation.md#19-results-sprint-14),
  finding U11.
  Sprint 17b: done in the phase (BORE-9) for the host Options sheet; the app sheet is BORE-34. The round checks both on the TV (3.33, steps 26 and 27).
- **The "Audio effects" text.** Moved to Sprint 15 from item (d) of the Sprint 14 block of the
  backlog, and from there to this sprint (owner, 2026-10-28). The setting reads "Let system audio
  effects work while you stream. This can add latency." (`settings_audio_fx_summary` in
  `strings_settings_ui.xml` of `:borealis:settings`), and the owner found it unclear. Say what it
  does: it lets the device's equalizer and sound effects act on the stream, and it uses the slower
  audio path, because `AndroidAudioRenderer` skips the low-latency track when audio effects are on
  (`enableAudioFx && lowLatency`). See
  [device-validation section 19](development/device-validation.md#19-results-sprint-14),
  finding U4.
  Sprint 17b: done in the phase (BORE-11): the summary says what the setting does and what it costs. The round checks the row on both devices (3.33, steps 10 and 25).
- **A sample vibration.** Moved to Sprint 15 from item (d) of the Sprint 14 block of the backlog,
  and from there to this sprint (owner, 2026-10-28). When a vibration option is turned on in
  Settings, give a short sample vibration, so that its effect can be felt. See
  [device-validation section 19](development/device-validation.md#19-results-sprint-14),
  finding U9.
  Sprint 17b: done in the phase (BORE-12): a short pulse of about 60 ms when a vibration switch turns on, and when the strength slider is released, on a device with a vibrator. The round checks it, and the owner decides the strength (3.33, steps 11 and 39).
- **Indeterminate progress indicators of Add host and Privacy ignore Reduce motion.**
  `AddHostScreen` and `PrivacyPane` draw Material's indicators, which do not ask
  `rememberAnimationsRemoved`. This is the Add host and Privacy part of the Sprint 15 item of the
  same name; the Quitting screen part stays in
  [Sprint 15](#sprint-15-the-stream-screens-and-glass), which redoes that screen.
  Sprint 17b: done in the phase (BORE-10): both indicators follow Reduce motion. The round checks it (3.33, step 8).

- **The orphan DataStore key of the dropped stream option.** From Sprint 15 (owner, 2026-10-30). The key
  `borealis_stream_background` of the option "Background before and after the stream", which the UAT dropped,
  stays in `borealis_settings` on a device whose build stored it. Nothing reads it
  ([ADR 0061](adr/0061-glass-and-the-animated-background-in-the-stream.md), decision 11), and the
  [privacy policy](policies/privacy-and-logging.md) says it stays until the app data is cleared. No release
  has had the option, so only debug builds of Sprint 15 hold one. Decide in the triage: keep it, since it is a
  stable id with nothing personal, or remove it with one DataStore edit.
  Sprint 17b: kept, as the plan of the sprint decided. Nothing reads the key.
- **The "Nothing running" header after a Disconnect.** From the Sprint 17a round (2026-11-02): the app page
  header said "Nothing running" right after a Disconnect, while the Library notice said that the app was still
  running on the PC ([section 22](development/device-validation.md#22-results-sprint-17a), finding 6).
  Sprint 17b: done in the phase (BORE-5): an unknown host's header says "Checking…", and a known running app is still named. The round did not reproduce the report (R5, [section 23](development/device-validation.md#23-results-sprint-17b)); the round checks the header from the first frame (3.33, step 4).
- **Try again joins an app that another device started, without asking.** From the Sprint 17a round
  (2026-11-02): after "Desktop stopped", Try again joined the Desktop that another device had started. Product
  question: should Try again ask first? ([section 22](development/device-validation.md#22-results-sprint-17a),
  finding 5).
  Sprint 17b: done in the phase (BORE-4): Try again asks with the dialog "An app is already running" when the host reports a running app. A Library tap on a running app still joins it. Backlog BORE-40 (Feature) restores joining without the question once the owner's host change lands. The round checks it (3.33, step 3).

#### Input

Moved here from item (d) of the Sprint 13 block of the backlog (owner, 2026-10-28). They were found
in the Sprint 13 device round (2026-10-26), on the S22, and none is a Sprint 13 regression. The
results are in
[device-validation section 18](development/device-validation.md#18-results-sprint-13).

- **Trackpad drag.** In trackpad mode, the default, a drag is a press and hold without moving for
  about 650 ms, then a move (`RelativeTouchContext.kt`, `DRAG_TIME_THRESHOLD`). The owner expected
  the usual double tap and hold, which does not start a drag.
  Sprint 17b: done in the phase (BORE-20). The 650 ms long-press drag is removed: a double tap and hold drags. The round checks it (3.33, step 14).
- **Direct touch.** A long press and a move select text on the PC instead of dragging, as they do on
  a phone. The owner found it hard to reproduce on a desktop. Sprint 14 kept the native touch path
  of `Game` (`trySendTouchEvent`, `sendTouchEventForPointer` and `MoonBridge.sendTouchEvent`),
  parked: upstream turned it off on 2023-09-16 ("Disable native touch passthrough for now"), Artemis
  ships it as its MultiTouch mode, and LuminalShine accepts native pen and touch by default
  (`native_pen_touch`). Direct mode sends mouse input today; the parked path would send the touch to
  the host as a touch event.
  Sprint 17b: done in the phase (BORE-29, BORE-30): a new touch mode, Native, sends real touch to the host, and Direct is unchanged. When the host refuses touch, the notice "This PC does not take touch; using Direct" shows and the mode goes to Direct. The phase also releases a finger held when the menu opens, and a choice of Native again after a refusal shows Direct and the notice again once the first notice has gone (a re-pick while it is still up shows no second card, by design of `StreamSession.notify`). The round checks it (3.33, steps 16 to 19 and 36).
- **Alt+Tab.** With Alt held, the first Tab is lost, and Windows opens its Alt menu. The main build
  (`ded969bdb`, Sprint 12 code) does the same, so it is not from Sprint 13.
  Sprint 17b: recorded. Research card BORE-47 (backlog). The raw key log on the S22 showed that the phone's window manager takes the Tab as a gesture (section 23, R3).
- **Ultimate 2, Home held.** The PC acts as if Win+Tab was pressed. The app sends the Guide button
  while the pad's Home button is held, and nothing in the input code maps it to Win+Tab. Probably
  Windows' own long press of the Xbox button; to verify on the host. In the
  [VHF gamepad round](development/device-validation.md#vhf-gamepad-round-2026-10-28) of
  2026-10-28, on the S22, Home short and held passed (owner). The Win+Tab check against
  Windows' Task View on purpose is still to do.
  Sprint 17b: recorded, with no code. The owner's host check is round step 40 (3.33).

- **The side Back button of the owner's mouse arrives as a right click.** Found by the owner in the Sprint 15
  UAT (2026-10-30), where it made the Back hold of the mouse fail (U7); it is not known whether "Mouse back and
  forward buttons" was on. The inherited path (`Game.handleKeyDown` and `handleKeyUp`) turns a Back key from a
  mouse source into a right click while that setting is off. With it on, `handleMotionEvent` reads
  `BUTTON_BACK`, and only that opens the menu after 1 s (Sprint 15, #102); a short press goes to the PC on
  release. A raw capture of the events of that mouse is needed first: the source, the key code and the button
  state of a press of the side button, with the setting on and off. The fix follows, with a test first.
  Sprint 17b: done in the phase (BORE-18, K3): Back and Forward together, within 250 ms, open the menu, and neither reaches the PC. A pulse waits the window before it is sent. Normal mice keep the 1 s Back hold. Backlog BORE-41: wait only for mice seen sending pulses. The round checks it (3.33, step 35).

- **The gaps of the two-finger trackpad tap.** From Sprint 16 (G-M7, the reviews of #109). Sprint 16
  made a two-finger tap a right click whichever finger lifts first (`RelativeTouchContext`), and
  three gaps remain. Each touch context sees only its own finger, so a slide of the second finger is
  lost when the first lifts first: the second finger can slide more than 20 px while the first stays
  still, and both lifts within 250 ms still right-click. The inherited path has the mirror gap: a
  tap of the second finger while the first scrolls still right-clicks. The two orders also use
  different time windows: when the first finger lifts first, both lifts must come within 250 ms of
  its down, so a second finger that lands more than about 150 ms later clicks only in the other
  order. Closing the first two needs state that the contexts share, in `TouchContexts.kt` or
  `Game.kt`.
  Sprint 17b: done in the phase (BORE-21, BORE-22): one window for both lift orders, and the state that the touch contexts share. The edge cases that remain are in the backlog (BORE-44). The round checks the cases (3.33, step 15).
- **The key that arms a chord sends its up without a down.** From Sprint 16 (G-K3, the merge review
  of #110). Sprint 16 eats the ups of the keys that a waiting chord ate, but the key that arms the
  chord (Z, Q, C or M) still sends its up without a down when the modifiers are released first.
  Sprint 17b: done in the phase (BORE-16, K1). The round checks it (3.33, step 21).
- **The on-screen controller still reads the preferences at each rebuild.** From Sprint 16 (O11, the
  reviews of #109). `VirtualController.refreshLayout` reads the whole preferences, with their
  migration writes, at every rebuild (a rotation, picture-in-picture). Dropping that read needs
  `Game` to pass its `prefConfig` to `VirtualController`.
  Sprint 17b: done in the phase (BORE-17, K2): `Game` passes its `prefConfig`. The round checks the layout across a rotation (3.33, step 20).
- **The Back hold of a mouse with instant side buttons.** From the Sprint 17a round (2026-11-02): the side
  buttons of the owner's Logi M650 send pulses of 6.6 and 8 ms, so a hold cannot be seen. The Back hold needs
  another trigger for such mice ([section 22](development/device-validation.md#22-results-sprint-17a), finding 3).
  Sprint 17b: the Back and Forward chord replaces the hold for such mice (BORE-18, K3). The owner checks the M650 (3.33, step 35).

#### Pads

Moved here from item (d) of the Sprint 14 block of the backlog (owner, 2026-10-28): the first two
items. Both are investigations. They were found in the Sprint 14 device round (2026-10-28), and
neither is a Sprint 14 regression. Later the same day the owner put the VHF gamepad driver on the
host (LuminalShine 26.10.0 replaced ViGEmBus with it; 26.10.1 keeps it), and the
[VHF gamepad round](development/device-validation.md#vhf-gamepad-round-2026-10-28) changed the
facts of both items and added the third item and the open decision. See the
[host contract, section 13](host-contract/luminalshine.md#13-input).

- **Pad battery.** No battery reaches the PC. The client sends the battery state only when Android
  reports one for the pad (`InputDevice.batteryState.isPresent` on Android 12 and later, or the
  SHIELD API; `ControllerHandler.sendControllerBatteryPacket` returns otherwise; 3.27 step 10).
  Sprint 16 changed this (C20, #108): the percentage is rounded and kept in 0 to 100, and from
  Android 12 an external pad that claimed a battery in its arrival and has none tells the host once
  that no battery is present. In
  the VHF round of 2026-10-28, Android showed no battery for either pad: the Ultimate 2 (over
  Bluetooth on the S22, and through its receiver in D-input on the TV) and the Pro 3 (on its
  receiver in Switch mode, on the S22). The host side has changed: it no longer makes an Xbox 360
  controller by default, nor a wired DualShock 4 through ViGEmBus. Under `auto`, its default, it
  makes an Xbox Series for an Xbox pad or for a pad of unknown type that reports neither a sensor
  nor a touchpad, a Switch Pro Controller for a Nintendo pad, and a DualShock 4 for a PlayStation
  pad or for a pad of unknown type that reports a sensor or a touchpad (with `motion_as_ds4` and
  `touchpad_as_ds4` on, the defaults); a pad reported as an Xbox pad stays an Xbox Series whatever
  else it reports. Borealis reports any pad with a sensor that is not a PlayStation pad as unknown
  (see the open decision below). An Xbox One or a DualSense comes only from the host's `gamepad`
  setting (global, per app or per client), and `auto` falls back to a DualSense only
  when the driver lacks the Xbox Series profile. The host accepts a battery state only for the
  DualShock 4, the DualSense and the Switch Pro Controller, not for an Xbox Series or an Xbox One.
  The round made an Xbox Series for the Ultimate 2 on the S22, an Xbox One for it on the TV (so
  the setting was `xbox_one` for that launch; the round did not read it), and a Switch Pro
  Controller for the Pro 3.
  Still to check: whether Android reports a battery for the Pro 3 over Bluetooth (`dumpsys input` or
  a log line); the round used its receiver only. See A6, C5 and finding U7.
  Sprint 17b: R2 (section 23) answers the open question: Android reports no battery for the Pro 3 over Bluetooth in Switch mode. PH2 (BORE-24) keeps the battery state per controller number. The owner checks the pad battery (3.33, step 34).
- **Pad gyro.** The gyro of the 8BitDo Pro 3 works on Windows (Steam's controller test), but neither
  Android device exposes it to the app: the Streamer sees the pad through the USB receiver as a
  plain HID gamepad (no sensor in `dumpsys input`), and the S22 sees it in the pad's 8BitDo
  mode. Try Switch mode over Bluetooth on the S22. Run the Motion fallback check (the phone's
  sensors to a DualShock 4) with a pad connected: it did not run in the UAT, because no pad reached
  the host in the streams of 10:29 and 10:35. See A8, C5 and finding U8. The VHF host accepts
  motion only for a DualShock 4, a DualSense and a Switch Pro Controller, and when it creates one it
  asks the client for accelerometer and gyroscope events at 100 Hz; which of them it makes depends
  on what the client reports (see the open decision below). In the VHF round neither pad had a
  sensor on Android (the Ultimate 2 on both devices, the Pro 3 on its receiver on the S22), so no
  motion could reach the host.
  Sprint 17b: R2 (section 23) shows that Android exposes no sensor of the Pro 3 on either device, so no gyro reaches the host from Android. No code in this sprint.
- **Rumble for pads in D-input or Switch mode.** Found in the VHF gamepad round (2026-10-28); the
  owner sent it to this sprint the same day. Pads in D-input or Switch mode get no rumble on
  Android: the S22 and TV kernels have no `NINTENDO_FF`, the TV has no `XPAD_FF`, and the 8BitDo
  D-input identity is generic HID. Rumble reaches Borealis and then goes to the phone (the fallback)
  or nowhere (the TV). XInput mode gives rumble only through the Borealis USB driver, and the owner
  says XInput pads do not work in other Android apps. Possible fix to investigate: extend the
  Borealis userspace USB driver to the Switch Pro receiver (`057E:2009`, the Pro 3 dongle; rumble,
  and maybe gyro and battery from the `0x30` reports) and maybe to the 8BitDo D-input receiver
  (`2DC8:6012`), the way it handles XInput today. Also check why the XInput receiver (`2DC8:310B`)
  is not usable outside Borealis on the TV (the `xpad` device match on that kernel). The kernel
  facts are in [device-validation section 19](development/device-validation.md#vhf-gamepad-round-2026-10-28).
  Sprint 17b: the R2 read (section 23) shows that rumble for the Switch Pro receiver needs the userspace driver, which is larger than size M: BORE-45 (feature, backlog), owner decision of 2026-11-04. The 8BitDo D-input receiver is not covered by BORE-45.
- **Open owner decision: a Nintendo pad whose sensors Android exposes.** Recorded on 2026-10-28
  from the VHF gamepad round; the owner has not decided. Sprint 16 moved here the Sprint 13 entry
  C18 ("any non-PlayStation pad with a sensor manager is reported as UNKNOWN"), which is the second
  case below. When Android exposes the sensors of a
  Nintendo pad (the Pro 3 in Switch mode), should the host make it a Switch Pro Controller or a
  DualShock 4? The host's policy
  ([contract, section 13](host-contract/luminalshine.md#13-input)) gives one or the other by what
  the client reports:
  - **Switch Pro Controller**, when the client reports the Nintendo type, which Borealis does for
    vendor `057E` (`ControllerHandler.sendControllerArrival`), unless it overrides the type (next
    item). The Nintendo type wins over a motion capability. The host then accepts motion and a
    battery state, and no touchpad.
  - **DualShock 4**, when the client reports the type as unknown with an accelerometer or a gyroscope
    and `motion_as_ds4` is on (the default). Borealis does this today for every pad that is not a
    PlayStation pad and has a sensor manager: `sendControllerArrival` then reports the type as
    unknown, shows a toast and turns on the clickpad emulation (see the Sprint 13 note of the
    [backlog](#backlog-not-scheduled)). The host then accepts motion, a battery state and touch,
    and it sends the light colour to the client.

  So, with the current client, a Nintendo pad with a sensor becomes a DualShock 4. A Switch Pro
  Controller needs the client to report the Nintendo type, or the host's `gamepad` setting (global
  or per client) set to `switch_pro`.
  Sprint 17b: the R2 read (section 23) shows that Android exposes no sensor of the Pro 3 on either device, so this question does not arise for these pads. Research card BORE-46 (backlog) keeps it open, and the owner has not decided it.

- **DualSense adaptive triggers.** From Sprint 16 (the owner-approved triage, 2026-10-30). A host
  of 26.10 sends adaptive triggers (control message `0x5503`) for a DualSense, and Borealis drops
  them: it has no handler, so moonlight-common-c puts in one that does nothing
  ([contract, sections 12 and 13](host-contract/luminalshine.md#13-input)). It matters only when the
  host makes a DualSense, which it does through its `gamepad` setting `dualsense` (see "Pad battery"
  above).
  Sprint 17b: recorded, with no code, as the plan of the sprint decided.
- **Battery gaps of pads without a battery.** From Sprint 16 (C20, the merge review of #108); the old
  code behaves the same. With multi-controller off, a pad without a battery that told the host
  "not present" before a pad with a battery joined its number does not tell it again after that pad
  leaves. And two pads without a battery that share a number from before the first poll never send
  "not present".
  Sprint 17b: done (BORE-24, PH2). The state is kept per controller number, which covers both cases: a number freed by a pad with a battery, and two pads without a battery on one number, where the first one polled speaks for the number. BORE-43 (backlog, found by the agent): a stray battery poll after destroy can mark a freed number.
- **The fused trigger of pads that share a number.** From Sprint 16 (C6, the merge review of #108).
  Sprint 16 compares triggers as unsigned bytes, but when two pads share a controller number the
  trigger sent is the bitwise OR of their values, not the larger one.
  Sprint 17b: done in the phase (BORE-23, PH1): the larger value is sent. The owner checks it (3.33, step 33).
- **Weak rumble on the USB drivers.** From Sprint 16 (C21, the merge review of #108). Sprint 16 keeps
  a weak motor above zero in `ControllerHandler`, but the USB drivers still shift the motor values
  down, by 8 bits in `driver/Xbox360Controller.kt` and by 9 bits in `driver/XboxOneController.kt`,
  so a motor below 256 (Xbox 360) or 512 (Xbox One) still sends 0 to a USB pad.
  Sprint 17b: done in the phase (BORE-26, PD1). The sign of the Xbox One shift is a separate backlog item, BORE-39. The owner checks it on USB pads (3.33, step 33).
- **The cost of the stop on stuck USB pads.** From Sprint 16 (U3, the merge review of #108). To zero
  the motors at stream end, `ControllerHandler.stop()` makes up to two bulk writes of 100 ms each for
  every USB pad that does not answer. This is new with the U3 fix.
  Sprint 17b: done in the phase (BORE-25, PH3): the stop still runs on the main thread, but it is bounded: a pad whose motor write takes 50 ms or more gets no trigger write, and no pad is started once the zeroing has used 200 ms (about 300 ms at worst). Off-thread zeroing was rejected, since the activity's destroy ends the background thread right after the stop. Follow-ups are in the backlog (BORE-42). Only unit tests cover it so far (3.33, step 33).

#### Video and the stream screens

From the Sprint 15 UAT (owner, 2026-10-30), from the LuminalShine #201 runs of the same day, and from the known
limits that Sprint 15 left open. The results of
the round are in [device-validation section 20](development/device-validation.md#20-results-sprint-15).

- **A purple and cyan line at the bottom edge of the video on the TV.** Found by the owner in the Sprint 15
  UAT: once, with Steam Big Picture, a purple and cyan line with white blocks showed at the bottom edge of the
  video, and went away by itself. The owner has a photo. The stream that showed the line has no log. The decoder
  log of the #105 stream on the TV shows an input crop of 319 x 239 and then a format change to 1280 x 720 at its
  start, and the four streams of the TV part of 3.29 start with the same input crop, so the crop change is no sign
  by itself. The cause is not known. First capture the decoder log of a stream that shows it, and run the same app
  on the build before Sprint 14, as the audio follow-up did, to tell a conversion defect from an older one.
  Sprint 17a: no code; the device round watches for it with the decoder log on (runbook 3.32, step 13).
- **A second device's Quit of a shared app, once the host keeps the app.** Found on 2026-10-30, validating the
  fix of LuminalShine #201 ([NortheBridge/luminalshine#227](https://github.com/NortheBridge/luminalshine/pull/227),
  on a nightly of the host). With that fix, a Quit from the second device stops only its own session
  (`Cancel scope: requester_only`) and the app keeps running for the first device. Borealis on the second device
  then shows the error popup ("Desktop stopped", Error -1) and the toast "This session wasn't started by this
  device" (error code 599): the check after its Quit still sees the app running, and `StreamSession.onQuitFailed`
  turns the end of the stream it recorded during Quitting into a failure. Once the host ships the fix, treat "my session
  ended, the app still runs for another device" as a clean leave (the Library notice of a Disconnect, or a new
  one), with a test first. Until then the host stops every session on a Quit, so nothing changes for users.
  Sprint 17a: done by inference (owner, 2026-11-02). A session whose Quit is answered with 599,
  and whose stream ends with the quit's end, leaves cleanly with the Library notice "`<App>` keeps running
  for another device." It first applied only to a session that had joined the app; the round found that #227
  also keeps the app for the device that started it, so `fc815b85a` dropped that condition
  ([section 22](development/device-validation.md#22-results-sprint-17a), finding 9). The 5 s window of the answer covers the order
  with the 599 first; for the order with the end first, the session keeps the end while the Quit is
  pending, until the answer comes. The round checks it on a LuminalShine build with
  NortheBridge/luminalshine#227 (runbook 3.32, step 11), and it passed. The shared Quit also takes the graceful
  end (code 0) of LuminalShine #232 (fix `4539b943b`), which the round found
  ([section 22](development/device-validation.md#22-results-sprint-17a), finding 2).
- **The frozen frame after a rotation.** From Sprint 15 (the known limits). The frame is placed and scaled when
  the copy ends, so a rotation, a split-screen resize or leaving picture-in-picture after the failure leaves it
  at the old offset. It is rare, and nothing crashes. Sprint 17a: done. The frame is placed when it
  is drawn, so a rotation, a split-screen resize or picture-in-picture moves it with the video. In the
  device round the owner's rotation through 180 degrees and split screen passed
  ([section 22](development/device-validation.md#22-results-sprint-17a), step 6).
- **A time cap for the pending copy.** From Sprint 15 (the known limits). The error popup waits on black for the
  copy with no time limit, and relies on `PixelCopy` answering every request it accepts. Add a cap, and show the
  background when it runs out. The copy takes about 0.1 to 0.3 s (76 ms on the S22, 314 ms on the TV).
  Sprint 17a: done. The cap is 1 s: a copy that runs past it is given up, the background shows, and
  the log says `Frozen frame failed` with `reason=timeout`.
- **Device checks left open by Sprint 15.** No round has reported these. They are the owner's next device
  check (device-validation section 20, "Not run and owner items"):
  - the start with a clip style on the TV (3.29, step 6, first bullet): three starts with the clip and three
    with the style Off, and no `Background video failed`. It checks the risk that the clip competes with the
    decoder of the stream;
  - Disconnect on the S22 (step 2);
  - the combos other than Ctrl+Alt+Shift+M (step 4): Z, Q, a short press of the mouse Back button, and a held
    right click. Newer than section 20: on 2026-10-30, Ctrl+Alt+Shift+Q sent with `adb shell input keycombination`
    disconnected the S22 (`disconnect accepted`, `activity finished`), but the Disconnecting screen and the
    Library notice were not seen, so Q and the S22 Disconnect stay on this list;
  - the taps on the segments of the menu with touch and with a pad on the S22 (step 3);
  - the second-device question (U6, step 5): with a pinned shortcut, and with Start on another app while one
    runs, the Conflict dialog should ask;
  - the error popup on a phone in landscape, where its three or four actions stack and, with large text, the
    panel scrolls (a test and a reference cover it);
  - four checks that Robolectric cannot make: whether the offscreen layer of the halo is kept across frames
    (its cost on a TV), bitmap reuse against the hardware renderer, the colour of an HDR copy on the S22, and
    the delay of the first copy after the menu opens (129.7 ms on the S22 in the spike);
  - the new scrim and panel of the popups, and the screens that follow the Library.

  Sprint 17a: device round only (runbook 3.32, step 9); no code.

- **A silent frozen video on an invalid surface.** From Sprint 16 (the merge review of #113); older
  than Sprint 16. Three branches of `MediaCodecDecoderRenderer` that catch the
  `IllegalArgumentException` of an invalid `Surface` set `stopping` and report nothing: no crash
  report and no popup, so the video freezes with no word. Sprint 17a: done. The renderer reports the
  lost surface (`surfaceLost()`): a running stream ends with the error popup, and a leave (stop,
  surface destroyed, Disconnect, finish, picture-in-picture) only logs.
- **No decoder for a codec whose only decoder throws.** From Sprint 16 (H6, #113); a behaviour change
  of Sprint 16. The search for a safe decoder now skips a decoder that throws for its capabilities.
  On a device whose only HEVC or AV1 decoder throws there, that codec gets no decoder, where the old
  search fell back to the first decoder; AVC still falls back. The device round compares the start
  logs of both devices (3.31). Sprint 17a: done for HEVC and AV1: the first decoder is used only when
  every candidate throws for its capabilities. Open: `MediaCodecDecoderProbe` (settings) still skips
  such a decoder. The start logs were compared in the round, and they show the decoders of section 21
  ([section 22](development/device-validation.md#22-results-sprint-17a), step 7).

#### The stream session

From Sprint 16, wave 2 (C5, G-S2 and B1, the reviews of #108 and #110, 2026-10-31): the gaps that
its reviews found and left for this sprint.

- **A late stop and the next start.** `NvConnection.stop()` reads its bridge flag and calls
  `interruptConnection` outside the `MoonBridge` monitor. In a narrow window, a late stop of an old
  connection can interrupt the start of the next one. The wave 2 sessions judged that closing it
  needs a token on the native side. The merge review thinks that a Kotlin lock, shared by the
  start's write of `bridgeSetUp` and the stop's read of it and its `interruptConnection`, could
  close it. Sprint 17 chooses. Sprint 17a: done. A test shows the window (`StaleInterruptTest`), and
  a Kotlin lock around the flag and the interrupt closes it. No native change.
- **A late GFE quit and relaunch.** On a GFE host, a late quit-and-relaunch still sends `/quit`.
  Sprint 17a: done. The cancel is checked before the quit and before the launch.
- **A termination just before a Disconnect.** A termination that was dispatched just before a
  Disconnect can still reach `onFailed`: `Game.connectionTerminated` has no `stopRan` guard.
  Sprint 17a: done. The termination reads `stopRan`, so the end of a stream that the user left is no
  failure.
- **A late `connectionStarted` after the surface is gone.** Before the connection starts, a
  `connectionStarted` that arrives after `surfaceDestroyed` can open an audit session, which the
  next `onStop` closes. Sprint 17a: done. A surface lost before the start is a leave, and the late
  `connectionStarted` stops the connection and opens no audit session.
- **`GameGestures` has no production consumer left.** C5 removed the `gestures` property of
  `ControllerHandler`, its only production consumer; `Game` still implements the interface
  (`ui/GameGestures.kt`). Sprint 17a: done. The file and its `SupportJavaVisibleApiTest` assertion are
  deleted.
- **The 10-bit masks of `SessionAudit` and `MoonBridge`.** `SessionAudit` (`borealis/host`) keeps its
  own private copy of the 10-bit mask, now `0xAA00` too, and no test ties its masks to `MoonBridge`.
  Sprint 17a: done. `SessionAuditMaskTest` ties the mask to `MoonBridge.VIDEO_FORMAT_MASK_10BIT`.
- **`HDR_CODEC_MODES` and the 4:4:4 modes.** `NvConnection`'s `HDR_CODEC_MODES` (`0x20200`) does not
  count the 4:4:4 10-bit modes of the server's codec support. Sprint 17a: no change. The client
  never offers a 4:4:4 format, so adding those bits would turn HDR on for a server that supports
  only 4:4:4, with no format to match. `HdrCodecModesTest` pins the mask, and the value is correct
  while 4:4:4 is not offered.
- **A second "connection stop done".** A second stop logs `connection stop done` again.
  Sprint 17a: done. The line is written once; a second stop returns early, and a Disconnect after
  another exit still gets its done callback.
- **A leave during the start still sends the first launch request.** From the Sprint 16 round
  (2026-11-01, [section 21](development/device-validation.md#21-results-sprint-16), finding 2). In
  each of five leaves, `/launch` or `/resume` reached the host 0.5 to 0.8 s after the stream activity
  started, before any Back, and the host launched or joined the app and rolled it back 10 s later.
  The cancel check of Sprint 16 sees a leave only if `onStop` runs before the request is sent.
  Whether a leave before the request keeps the host from launching is not shown; the host's rollback
  is the case to cover. Sprint 17a: done for the rollback. Borealis sends one `/cancel` after a
  `/launch` that the host accepted and whose session never started. It never sends it after
  `/resume`, after a refused or unanswered `/launch`, or on GFE, and it skips the cancel when a newer
  launch began. The round passed it on both devices ([section 22](development/device-validation.md#22-results-sprint-17a), step 5).
- **Back while the in-game menu is open (S22).** From the same round, an observation: a `KEYCODE_BACK`
  injected with `adb` reached `Game.onKeyDown` and did not close the menu, while the owner's own Back
  closed it. The cause is not known and may be the injection. Check with a real keyboard's Back.
  Sprint 17a: device round (runbook 3.32, step 12); code only if it reproduces.

#### Accessibility and layout

Moved here from Sprint 15 or from the backlog (owner, 2026-10-28), as each item says.

- **Combined font scales above 2.0 at Normal.** A system font of 2.0 with the Text size Largest is
  2.6. There Normal text fails the fit tests in 8 of the 84 runs of the Library (Apps with a long
  host name, on a TV and on a phone) and in 1 of the 70 runs of the components (the rows of the
  settings on a TV). Wider is drawn as Wide from 2.0, and Wide and Normal are never limited. Wide
  above a combined 2.0 has not been measured, only Normal was. See
  [accessibility, text spacing](ux/accessibility.md#text-spacing-known-limitations).
  Moved here from the backlog.
  Sprint 17b: the Apps screen and the TV Settings row fit at a combined 2.6 (BORE-27, BORE-28). Wide at 2.6 still
  overflows in 3 of 16 unit runs (TV Luciole and Andika, phone Andika), and handheld was not tested at 2.6. The
  "1 of 70" case of the components was a rig artifact: the rig now scrolls as the real panes do. The round checks it
  (3.33, steps 9, 24 and 25).
- **Segments and keyboard keys still lift when focused.** `SegmentedControl` and `KeyboardKey` use
  `liftedWhenFocused`, so the merged tree lists the focused one last. Robolectric cannot see
  TalkBack's traversal links: check it with TalkBack on a device in this sprint.
  Sprint 17b: done in the phase (BORE-14, LX2): the lifted items keep their reading order (`traversalIndex`). The round checks it with TalkBack (3.33, step 13).
- **A UAT note:** "Fn 123" wraps on narrow phones at the default look.
  Sprint 17b: recorded, by design; no code.
- **A touch handheld with only `KEYBOARD | DPAD`.** From the Sprint 9 device round
  (2026-10-19), moved here from the backlog. A touch handheld whose built-in controls report only
  `KEYBOARD | DPAD`, with no GAMEPAD source, now gets the phone layout. This is rare;
  watch for it.
  Sprint 17b: recorded, with no code. Watch for it.
- **The Esc row of the stream keyboard in a narrow window.** From the Sprint 9 device round
  (2026-10-19), moved here from the backlog. On a narrow window with a pad (a phone in split
  screen), the stream keyboard covers the stream but keeps the TV shortcut row, where Esc is the 7th
  of 8 chips. `StreamKeyboard.kt` picks the Esc-first row by `docked`, not by width (owner,
  2026-10-20: backlog).
  Sprint 17b: done in the phase (BORE-13, LX3): the Esc-first row is chosen by form factor. The round checks it (3.33, step 12).
- **The halo and the tint-only glass have not been seen on API 28 to 30.** From the Sprint 10
  reviews and its device round (2026-10-21), moved here from the backlog. No device is available;
  the tests draw them with Robolectric. The check needs a device.
  Sprint 17b: recorded. No device is at hand for API 28 to 30, so there is no code and no check in the round.

- **The focus casing and the halo of the popups over the video.** From Sprint 15 (the known limits). With
  Thicker focus outline, 0.5 dp of the casing of the focus outline is cut by the scroll clip of the side panel
  at its edges (the ring and 1 dp of casing stay whole, and 3:1 holds), and the faint tail of the 3 dp halo is
  cut at the 2 dp bleed of the content layer on the title and body of the popups. A design-system layout change
  would remove both. The second is cosmetic.
  Sprint 17b: recorded as cosmetic, with no code.
- **The segments report no selected state.** From the Sprint 17a round (2026-11-02): every segment of the
  in-game menu reports `selected=false`, so TalkBack probably cannot tell the active one
  ([section 22](development/device-validation.md#22-results-sprint-17a), finding 4).
  Sprint 17b: the segment node reports `checked=true` for the active segment (the read of 2026-11-03 on the TV); the Sprint 17a read was of the text child. BORE-15 pins the state with a test. The owner's TalkBack check is round step 37 (3.33).
- **The app cards have no text in the accessibility tree.** From the Sprint 17a round (2026-11-02): the cards of
  the host's app page have no text in the accessibility tree, which the automation of the round found
  ([section 22](development/device-validation.md#22-results-sprint-17a), finding 8).
  Sprint 17b: no code. The owner's TalkBack reads the names of the app cards (2026-11-04), so the card text is not needed (3.33, step 38).

#### Found in Sprint 17b (backlog)

The cards of the backlog that Sprint 17b found or moved out of the sprint. Each one is an itsaplan card. The entries
that name a sprint are scheduled in that sprint; the others are not scheduled.

- **BORE-33, research: why the S22 audio queue fills at the first sound of a stream.** The table of the A/B in
  [section 23](development/device-validation.md#23-results-sprint-17b), R4. The options are a pre-roll of
  silence, a fixed 150 ms start, and a one-step trim.
- **BORE-35, found by the agent: a TV shortcut opens Hosts and starts nothing** (with a running host that
  answers). Found in the device read R6 and the pinned-shortcut card.
- **BORE-36, found by the agent: a tap during the shortcut wait leaves the launch pending.**
- **BORE-37, found by the agent: a flaky case of `RendererRecoveryTest`.** Found in the gate of the Screens lane.
  Taken by [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling).
- **BORE-39, found by the agent: the Xbox One motor shift sign-extends a motor value of 0x8000 and above.** The
  shift is inherited code. Check it against the GIP rumble packet before changing the shift.
  Taken by [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (wave 0).
- **BORE-40, feature: Try again joins without the question** when the host reports a running app, once the
  owner's host change lands (see the Try again item above).
- **BORE-41, found by the agent: the Back and Forward chord waits only on mice seen sending pulses.** Today a
  short side-button press of any mouse is delayed by 25 ms, and the owner accepted that in the K3 decision.
- **BORE-42: USB stop follow-ups of PH3.** The write timeout copies the drivers' `RUMBLE_TIMEOUT_MS` with no
  link; the drivers still zero their motors at unbind; a stuck pad is found by elapsed time only.
  Taken by [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (wave 0, with BORE-63).
- **BORE-43: a battery poll after destroy can mark a freed controller number** (PH2).
  Taken by [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (wave 0).
- **BORE-44, found by the agent: two-finger tap edge cases.** They need a per-finger identity: the lift-order
  asymmetry after a pointer move, the index-0 restart, and a second-finger tap during a double-tap drag.
- **BORE-45, feature: a userspace USB driver for the Switch Pro receiver** (`057E:2009`: rumble, and maybe gyro and
  battery). Owner decision of 2026-11-04, after the R2 read.
- **BORE-46, research: the Nintendo pad type when Android exposes its sensors.** The R2 read found that the two
  devices expose no Nintendo sensor, so the question stays open for other devices and kernels.
- **BORE-47, found by the agent, research: Alt+Tab with a keyboard on the S22** (R3, section 23).
- **BORE-48, found by the agent: the insets of a narrow split-screen window.** A 360 dp window cuts the Off segment
  of the in-game menu's Touch row at the default size. With 3-button navigation the menu panel also loses the
  end inset of the system bar (up to 48 dp), which narrows it; the S22 round records the Touch row there
  (3.33, step 18).
- **BORE-49, found by the agent, tech debt: the duplication that Sprint 17b left in code and tests.** The whole-phase
  review found it: `RestoreOpenerFocus` twice, test helpers copied across the fit, focus and motion tests, the
  traversal-order pattern written twice, `motorByte` in both Xbox drivers, and the pad fusing block of
  `ControllerHandler` still in three copies. None is a defect, and the card's title marks it
  for the refactor. Taken by [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input),
  where it is done in the phase: one `RestoreOpenerFocus` (in `library/focus/OpenerFocus.kt`) and one
  `resetWindowFocus()` (in `testing/WindowFocus.kt`), the `readingOrderGroup` and `readingOrderIndex`
  modifiers (BORE-69), one `motorByte(motor, shift)`, `fuse` and `fuseIfOnNumber`, and the shared test
  helpers of BORE-72 and BORE-73.
- **BORE-50, found in the round: "already paired" cannot be reached with LuminalShine.** A forgotten host that is added
  again comes back "Not paired", because LuminalShine 26.11.0 reports its pairing state only over HTTPS. The owner
  decides between a reworded message and a pairing over HTTPS on re-add (section 23, finding 1).
  Moved to [Sprint 19](#sprint-19-secops) (owner, 2026-11-05), where the choice is weighed with the
  SecOps pairing review.
- **BORE-51, found in the round: the TV focus after Hide or Forget goes to the rail item "Hosts".** The focus should go
  to the next card (section 23, finding 5).
  Taken by [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (wave 0).
- **BORE-52, found in the round: the audio delay reads "0 ms" with a silent PC.** The three stages of the Audio delay
  line need sound on the PC (section 23, finding 4).
  Taken by [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling)
  (wave 0 of 18b-2).
- **BORE-53, found in the round, low: the stream's notices leave the screen too soon** (section 23, finding 6).
- **BORE-54, found by the agent: a pad that leaves while a button is held in mouse emulation leaves the PC's mouse
  button down.** `ControllerHandler.destroy` sends no button up for the held buttons. Inherited code, found by
  reading it in the trace of the touch-loss observation (section 23); not seen on a device.
  Taken by [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (wave 0).

### Sprint 18a: refactor of the converted code (network, host and input)

**Status: Done and merged.** Planned and started on
2026-11-05, and run to 2026-11-06. Phase card BORE-60, pull request
[#129](https://github.com/magalz/Borealis/pull/129) from `phase/s18a-refactor-network-input`, merged by the
owner on 2026-11-07 (UTC) as merge commit `52069315d`. Every
task card listed under "Cards delivered" is merged into the phase at `91ad89148`; the phase went on to
`09deeab32` (review fixes, shared test rigs and the round results), which #129 merged. BORE-62
only ran a proof and has no commit. The marker counts below are at `91ad89148`: the multi-line search
for `Sprint 1[23]` finds no `(Sprint 12 backlog)` or `(Sprint 13 backlog)` marker, and 52
`(Sprint 18c backlog)` and 13 `(Sprint 18d backlog)` labels stand. The device round ran on 2026-11-06, and its
results are in [section 24 of the device validation](development/device-validation.md#24-results-sprint-18a).

The scope was first set on 2026-10-28. On
2026-11-05 the owner split the sprint in two, run one after the other, each with its own phase
pull request and device round, and added Sprints 18c and 18d before SecOps (see the
[order of the coming sprints](#order-of-the-coming-sprints-owner-decisions-of-2026-10-21-and-2026-10-28)).
The numbers of the later sprints do not change.

- **Sprint 18a** takes the network, host and input code: the structural places of the Sprint 12
  and Sprint 13 code, the duplication that Sprint 17b left, and the wave 0 fixes. It ends with a
  device round on the controls and the host flows.
- **Sprint 18b** takes the video, audio and stream-activity code of the Sprint 14 block, and the
  test and tooling items. It ends with a device round on the picture and the sound.

- **Recount** at `3e55b12a1` (the code of the phase base `0929a8bdd`): 162 markers on 161 places in
  44 files (49 `(Sprint 12 backlog)`, 62 `(Sprint 13 backlog)`, 51 `(Sprint 14 backlog)`;
  `WakeOnLanSender` has two markers on one place). The first count of this sprint, 158 markers on
  157 places in 43 files (48, 59 and 51), was wrong: it used a one-line search, and four markers
  are wrapped over two comment lines (`...(Sprint 13` and, on the next line, `// backlog).`). They
  are three in `ControllerHandler` (the `init` block with `DEPRECATION`, `onSensorChanged` and
  `mouseEmulationRunnable.run`, both `LongMethod`) and one in `JmDNSDiscoveryAgent.discover`
  (`NestedBlockDepth`). The 162 of the earlier text (the Sprint 16 count: 49, 62 and 51 after
  wave 2) agrees with it. The 166 of the 2026-10-28 decision is superseded: the difference is the
  places that Sprints 16 and 17 removed. By kind: 100 sit on structural suppressions that a
  refactor can clear (complexity, `ReturnCount` and `ThrowsCount`, `ComplexCondition`,
  `NestedBlockDepth`), 45 are bound to behaviour or to the ABI (`PrintStackTrace` and generic
  catches, deprecated APIs kept on purpose, `@SuppressLint`, JNI and fixed listener signatures,
  `PLATFORM_CLASS_MAPPED_TO_KOTLIN`), and 16 are whole-class `LargeClass` and `TooManyFunctions`.
  The exit check is now a multi-line search:
  `rg -n -U "Sprint 1[234][ \t]*(\n[ \t]*//[ \t]*)?backlog" apps/android`.
- **Markers left at the phase head `91ad89148`**, by the same multi-line search for each label:
  - No `(Sprint 12 backlog)` or `(Sprint 13 backlog)` marker is left: the multi-line search for
    `Sprint 1[23]` finds nothing.
    BORE-84, the relabel sweep, took the last 14 (at `66f61bde8`): it moved 10 to 18c (the three
    `ComputerDatabaseManager` places, the `ControllerHandler` `init` block, `VideoDecoderRenderer`
    and the five `@SuppressLint("ViewConstructor")` virtual-controller elements) and 4 to 18d
    (`ShortcutHelper`, `NvConnectionListener`, `RelativeTouchContext` and `AbsoluteTouchContext`),
    and it moved `ControllerHandler.handleAxisSet` from 18c to 18d (decision D13).
  - 51 `(Sprint 14 backlog)` markers, none touched by 18a: they are the work of
    [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling).
  - 52 `(Sprint 18c backlog)` and 13 `(Sprint 18d backlog)` labels, placed by the 18a tasks and
    counted as label occurrences (a comment that names both labels counts in both: four class-header
    comments do, one bullet for each label, so those four places are counted twice). They wait for
    [Sprint 18c](#sprint-18c-the-behaviour-bound-places-of-the-converted-code) and
    [Sprint 18d](#sprint-18d-splitting-the-large-converted-classes).
- **Marker rule** (applies to 18a and 18b): each place a task touches ends done (its structural
  suppression entries deleted, detekt green, marker removed), or it is relabeled
  `(Sprint 18c backlog)` (behaviour or ABI) or `(Sprint 18d backlog)` (class split), with a
  one-line reason. A mixed place loses its structural entries and is relabeled 18c for the rest.
  18a ends with no `(Sprint 12 backlog)` or `(Sprint 13 backlog)` marker.
- **Wave 0, fixes first** (owner: the refactor keeps no known defect). Each one is test-first, and
  all are done in the phase:
  - BORE-54: a pad that leaves while a button is held in mouse emulation leaves the PC's mouse
    button down.
  - BORE-43: a battery poll after destroy can mark a freed controller number.
  - BORE-42 with BORE-63: the USB rumble stop, so that there is one timeout, the writes report
    failure, and the unbind does not block a second time.
  - BORE-39: the Xbox One rumble shift, checked against the GIP range first.
  - BORE-51: the TV focus after Hide or Forget goes to the neighbour card, not to the rail item
    "Hosts".
  - Three found-by-agent bugs joined wave 0 under the same rule (decisions D1, D2 and D9 below):
    BORE-89 (turning the gamepad mouse off while A or B is held leaves the PC's click down),
    BORE-90 (a race on the lists of pads, behind the flaky test) and BORE-95 (the on-screen
    controller's click stays down when a pad's mouse mode ends).
- **Scope** (the cards are listed under "Cards delivered" below):
  - the structural places of the Sprint 12 and Sprint 13 code: `ControllerHandler` (in five
    tasks), `NvConnection`, `NvHTTP` and `PairingManager`, `ComputerManagerService`, the identity,
    Wake-on-LAN and crypto places, `TvChannelHelper` and `PosterContentProvider`,
    `PreferenceConfiguration` and mDNS, the USB drivers, the on-screen controller, the capture
    providers and `KeyboardTranslator.translate`;
  - BORE-49, the duplication that Sprint 17b left: `RestoreOpenerFocus` (now one function, in
    `library/focus/OpenerFocus.kt`), the pad fusing block, the traversal-order modifier,
    `motorByte` and the test helpers;
  - K6, the Windows `VK_*` codes declared three times in `:borealis:stream` (moved here by
    Sprint 16). Done (BORE-70): one set of 23 codes in `keys/VirtualKeys.kt`;
  - C4, the controller-input fusing block of `ControllerHandler`, written out three times (moved
    here by Sprint 16; it is the fusing block of BORE-49). Done (BORE-65): `fuse` and
    `fuseIfOnNumber`;
  - the deletion of `StreamConfiguration.continuousAudio` and its query in `NvHTTP` (owner,
    2026-11-05: delete it; it has no caller since Sprint 17a turned continuous audio off). Done
    (BORE-75): the field, the Builder setter, the query and its constant are gone, and
    `LaunchRequestTest` pins that a launch carries no `continuousAudio`;
  - a relabel sweep for the Sprint 12 and Sprint 13 markers that no task removed (BORE-84).
- **Two deviations from the split, stated.** The flaky `ControllerNumberLimitTest` and the
  `MenuChordDetector.update` complexity refactor are in 18a, not 18b, because both are input code.
  - **A flaky controller test**, from Sprint 17a (seen once each in three task gates of the phase).
    `ControllerNumberLimitTest`, "a number that frees up goes to the pad that was left out", fails
    with an NPE at `ControllerHandler.kt:244` and depends on the order of the tests. Make it
    deterministic. Result: the flake was a production race, not a test defect: the lists of pads
    were read off the main thread while the main thread changed them. BORE-90 fixed it, and
    BORE-62 then ran the proof (20 of 20 runs alone, 5 of 5 in order, and 0 of 1500 under load).
  - **`MenuChordDetector.update`** (`borealis/stream/.../input/MenuChordDetector.kt`), from the
    Sprint 9 quality review: a complexity refactor. Cyclomatic complexity 13 and cognitive
    complexity 18, seven mutable fields, a repeated expression, and an order dependency with no
    comment. Done (BORE-71): a table of about 60 cases pins it, and the chord state moved into a
    private nested `Chord`.
- **Method:** behaviour does not change outside wave 0. Characterization tests come first where a
  refactored method has none. A refactored place loses its suppression and its marker.
- **Cards delivered** (subtasks of BORE-60; all are merged into the phase at `91ad89148`):
  - The roadmap split of Sprint 18: BORE-61.
  - Wave 0 fixes: BORE-54, BORE-51, BORE-39, BORE-43, BORE-42 (the driver side, in two parts) and
    BORE-63 (the handler side of BORE-42), and, found on the way, BORE-90, BORE-62 (the proof of
    the fix, no commit of its own), BORE-95 and BORE-89.
  - `ControllerHandler`, in five tasks: BORE-64 to BORE-68 (CH-1 early returns and complex
    conditions, with the relabels; CH-2 controller numbers, the fusing block, remapping and the
    axes; CH-3 button down and up, the touchpad event and the mouse-emulation tick; CH-4 the
    device context factory and the controller arrival; CH-5 the battery, the rumble, the motion
    request and the sensor listener).
  - The duplication of BORE-49 and the input and UI helpers: BORE-49 itself (one `RestoreOpenerFocus`
    and one `resetWindowFocus()`), BORE-69 (the traversal-order modifier pair), BORE-70 (K6),
    BORE-71 (`MenuChordDetector.update`), BORE-72 (the Settings fit test helpers and
    `assumeNormalSpacing`) and BORE-73 (the shared motion test helpers and the `AppsViewModel`
    snapshot builder).
  - Network and host: BORE-74 (the `NvConnection` start), BORE-75 (`NvHTTP`, `PairingManager` and
    the deletion of `continuousAudio`), BORE-76 (`ComputerManagerService`), BORE-77 (identity,
    Wake-on-LAN and crypto), BORE-78 (`TvChannelHelper` and `PosterContentProvider`), BORE-79
    (preferences and mDNS) and BORE-96 (the jmDNS discovery loop, added for a wrapped marker).
  - Pads and input: BORE-80 (`UsbDriverService` and `AbstractXboxController`, in two parts),
    BORE-81 (the Xbox drivers: the shared claim rule, `handleRead`, `doInit` and the 360 dongle
    start, in two parts), BORE-82 (the on-screen controller) and BORE-83 (the capture providers
    and `KeyboardTranslator`).
  - The close: BORE-84 (the relabel sweep) and BORE-85 (these docs).
- **Owner decisions of 2026-11-05** for this sprint:
  - Known bugs first: "Wave 0 fixes first (Recommended)". Wave 0 is BORE-39, BORE-42, BORE-43 and
    BORE-54, and BORE-51 ("18a wave 0, then merge").
  - Size and execution: split 18a and 18b, and run it with `/phase-loop` and fresh lane sessions.
  - The places that cannot change without changing behaviour: "create another sprint before s19
    just to do those and any behavior changing leftover" (18c). The large classes: another sprint
    before SecOps, after 18c (18d).
  - `continuousAudio`: delete the field and the query. BORE-50: defer to Sprint 19, SecOps.
- **Decisions under the owner's night delegation (2026-11-06).** Before going to sleep the owner
  wrote that, if the main session had to ask something, it should "investigue 4 possibilidades e
  escolha a recomendada" (investigate four options and choose the recommended one), that the owner
  authorized it, and that the owner wanted a summary of these decisions at the end. For each
  question the main session listed four options, took the recommended one, and recorded it in the
  sprint ledger. Merges to `main`, the device round on the TV, messages to other people and
  deleting folders outside the sprint's own worktrees stayed outside the delegation. The owner
  reviews these decisions with the phase pull request:
  - **D1, BORE-89:** turning the gamepad mouse off while A or B is held leaves the click down. It
    goes into wave 0, after BORE-63 and before CH-1, like the other known bugs.
  - **D2, BORE-62, BORE-90:** the flaky `ControllerNumberLimitTest` is a production race, so the
    fix goes to a new wave-0 bug card (BORE-90) and BORE-62 only runs the proof. A test gate that
    would hide the race was rejected.
  - **D3, BORE-90:** a copy-on-write `@Volatile` snapshot of each list of pads, with no new lock and
    no thread change. A list with more than one writing thread (the USB input thread) is written
    under the existing `inputLock`, and reads stay lock-free (D3a, from the advisor's review). One
    lock, confining the work to the main thread and a concurrent collection were rejected.
  - **D4, BORE-81:** split in two. The shared claim rule goes into a new file,
    `driver/UsbInterfaceMatch.kt`, and not into `AbstractController`.
  - **D5, BORE-91:** the "Server version malformed" check of `NvConnection` can never run. It waits
    for 18c, because removing it is a refactor and returning null is a behaviour change.
  - **D6, BORE-91:** two more unreachable checks (`tryPollIp`, "Polling returned no UUID!", and
    `ApplistPoller`, "Null app list received") join the same 18c card.
  - **D7, BORE-92:** unmarked suppressions in `NvConnection`, `NvHTTP` and `ComputerManagerService`
    escape the marker sweeps. Only one of the six is structural (`NvConnection.quitAndLaunch`,
    `ReturnCount`); the other five suppress other rules (see the 18b entry for BORE-92). The
    structural kind gets an 18b sweep card, and 18a stays at its marker scope.
  - **D8, BORE-93, BORE-94:** the identity-loss bugs and the crypto load oddities that BORE-77
    found go to 18c, where changing behaviour is the point, and not into 18a.
  - **D9, BORE-95:** an on-screen-controller click that stays down when a pad's mouse mode ends is
    fixed in wave 0, as in D1.
  - **D10, BORE-95:** the click comes up when the pad's mouse mode ends, unless another context
    still in mouse mode on that number holds it. The on-screen controller never counts as a holder,
    so after the end its A is a gamepad A.
  - **D11, BORE-95:** two pads in mouse mode on one number can send one extra button up after the
    other's release. It is balanced and a no-op on the PC, so it is accepted and recorded.
  - **D12, BORE-96, BORE-84:** four markers are wrapped over two lines, and each goes to the task
    that covers its area (BORE-96 is new, for the jmDNS one). The exit check is multi-line.
  - **D13, BORE-84:** `handleAxisSet` (`LongParameterList`) is relabeled 18d, not 18c: its only
    caller passes the axis values as separate floats, and the class split reshapes the axis path.
  - **D14, BORE-73:** it also removed the `TIME` copies of `PenFallbackTest` and `ThreeFingerTest`
    (same folder, same duplication). Accepted.
  - **D15, BORE-60:** the Memtrace quota ran out (13,122 queries used of a monthly 1,000, resetting
    on 2026-12-06). The remaining tasks ran on the LSP, Grep and mutation checks of the
    characterization tests. At 14:34 on 2026-11-06 the owner added credits and the daemon was
    restarted, and Memtrace was required again; CH-4 had started before that and kept the fallback.
- **Cross-lane decisions** (main session, 2026-11-06):
  - BORE-42 owns five one-line edits of test fakes outside its lane (the `Boolean` return of
    `rumble` and `rumbleTriggers` in `UsbDriverServiceTest`, `ControllerHandlerRig`,
    `HandlerStopTest`, `FeedbackSupport` and `SessionSupport`), and lane C is merged into the phase
    before BORE-63.
  - BORE-42 is split under one card: 42a is the shared `USB_WRITE_TIMEOUT_MS`, the `Boolean` rumble
    writes and the five fakes, and 42b is `AbstractXboxController.stop()` skipping `rumble(0, 0)`
    after a failed write.
- **Where the leftovers went.** Each one is in the section of its sprint:
  [18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling)
  (BORE-92 and the test notes on BORE-86),
  [18c](#sprint-18c-the-behaviour-bound-places-of-the-converted-code) (BORE-91, BORE-93 and
  BORE-94), [18d](#sprint-18d-splitting-the-large-converted-classes) (the notes on BORE-88) and
  [Sprint 19](#sprint-19-secops) (BORE-50, BORE-97 and the CodeQL alerts of `PosterContentProvider`).
- **Ends with a device round** on the controls and the host flows: pads on USB and Bluetooth,
  rumble, mouse emulation, touch, the on-screen controller, the keyboard, the menu chord, the TV
  focus after Hide and Forget, Add host, pairing, wake and shortcuts. The round ran on 2026-11-06. Its
  checklist, from the notes of every task, and its results are
  [section 24 of the device validation](development/device-validation.md#24-results-sprint-18a).

### Sprint 18b: refactor of the converted code (video, audio and the stream activity) and test tooling

**Status: Done and merged.** Started on 2026-11-11, in two pull requests, with both Phase cards: BORE-105 for
18b-1 and BORE-86 for 18b-2. 18b-1 was merged by the owner on 2026-11-12 as #134 (`1820fef40`). 18b-2 was merged
by the owner on 2026-12-23 as [#139](https://github.com/magalz/Borealis/pull/139) (merge commit `e42bf8c9f`); its
last code change is `d44b4292e`, and the docs (BORE-166) came after it. The sprint paused from 2026-11-14 to
2026-12-23 on a usage limit, with only its docs left. On 2026-12-23 the owner reported that the picture-and-sound
device round passed (see below). Split from Sprint 18 by the owner on 2026-11-05; see
[Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input).

Owner decisions of 2026-11-11: Sprint 18b runs as two pull requests, the test and tooling first.

- **18b-1, test and tooling:** Phase card BORE-105, pull request #134, branch `phase/s18b1-test-tooling`, cut from `main` at `52069315d`. CI checks it alone.
- **18b-2, the refactor:** Phase card BORE-86, branch `phase/s18b2-refactor-video-audio-game`, was cut from the head of 18b-1 and kept up to date with it by merges. Pull request #139, merge commit `e42bf8c9f`.
- **Lanes:** 18b-2 ran in two sessions of its own besides the main session: lane G (`Game.kt`) and lane V (video and audio).
- **Wave 0 of 18b-2** fixed known bugs before the refactor: BORE-52 (the audio delay line of the overlay said 0 ms while the PC played no sound) and BORE-121 (the decoder recovery race, below). BORE-33 stays in the backlog, and BORE-102 stays in [Sprint 18c](#sprint-18c-the-behaviour-bound-places-of-the-converted-code).
- **Extras** are only the small ones, inside the tasks that already touch the place. The Java-facing annotations (`@JvmStatic`, `@JvmField`, `@JvmOverloads`, `@Throws`) go to [Sprint 18d](#sprint-18d-splitting-the-large-converted-classes). The six stateless helpers of `Game` stay members until the class split of 18d.

- **The Sprint 14 markers that a refactor can clear**, under the marker rule, in `Game.kt`,
  `binding/video/MediaCodecDecoderRenderer.kt`, `binding/video/MediaCodecHelper.kt` and
  `binding/audio/AndroidAudioRenderer.kt` (all under `apps/android/app/src/main/kotlin/com/limelight/`).
  The whole-class `LargeClass` and `TooManyFunctions` markers of these files go to
  [Sprint 18d](#sprint-18d-splitting-the-large-converted-classes).
- **MoonBridge and VideoDecoderRenderer** (`nvstream/jni/MoonBridge.kt`, 8 places, and
  `nvstream/av/video/VideoDecoderRenderer.kt`, 1 place) are bound to the JNI, so they are relabeled
  `(Sprint 18c backlog)` and not refactored. See [Sprint 18c](#sprint-18c-the-behaviour-bound-places-of-the-converted-code).
  **Done in Sprint 18b-2 (BORE-92).** In `MoonBridge`, six places carry `(Sprint 18c backlog)`, the class header
  `(Sprint 18d backlog)`, and the rename to `capabilitySlicesPerFrame` cleared one. The class header of
  `VideoDecoderRenderer` was still a `(Sprint 14 backlog)` marker and is now `(Sprint 18c backlog)`; its
  decode-unit callback had been relabeled by BORE-84 in 18a.
- **The count.** 51 `(Sprint 14 backlog)` markers were left at the end of 18a, none touched by it (the
  multi-line search of the [recount](#sprint-18a-refactor-of-the-converted-code-network-host-and-input)).
  **Done in Sprint 18b-2 (51 to 0).** At `d44b4292e` the same multi-line search finds no `(Sprint 12 backlog)`,
  `(Sprint 13 backlog)` or `(Sprint 14 backlog)` marker. It finds 81 `(Sprint 18c backlog)` labels in 29 files
  and 17 `(Sprint 18d backlog)` labels in 16 files, counted as label occurrences as in 18a.
- **BORE-92: the structural suppressions that carry no marker.** Sprint 18a found six suppressions in
  the network code that no marker sweep sees (decision D7), at lines 777, 371 and 1342 of
  `NvConnection.kt`, 69 and 895 of `NvHTTP.kt` and 528 of `ComputerManagerService.kt` when lane B found
  them (still at those lines at `91ad89148`; read them again). Only one is structural:
  `NvConnection.quitAndLaunch` (`ReturnCount`). The other five suppress rules that are not structural,
  so the card's scope does not take them: `PrintStackTrace` in `NvConnection.resolveServerAddress`,
  `PrintStackTrace` and `TooGenericExceptionThrown` in `NvConnection.generateRiAesKey`,
  `UNUSED_PARAMETER` and `UnusedPrivateProperty` on the `uniqueId` parameter of the `NvHTTP`
  constructor, `VarCouldBeVal` on `NvHTTP.verbose`, and `TooGenericExceptionCaught` in
  `ComputerManagerService.addDiscoveredComputer`. No marker sweep finds the structural kind, so sweep
  every unmarked structural suppression in `:app`, under the marker rule. **Done in Sprint 18b-2 (BORE-92).** The
  sweep relabeled the `MoonBridge` and `VideoDecoderRenderer` places for 18c or 18d, because they are bound to the
  JNI; renamed `MoonBridge.CAPABILITY_SLICES_PER_FRAME` to `capabilitySlicesPerFrame`; and removed the
  `ForbiddenComment` suppressions of the inherited TODO and FIXME notes. Four Borealis-native structural
  suppressions carry a "Kept (BORE-92)" reason (`StreamSessionFactory`, `GameStreamActions`,
  `ComputerHostRepository` and `LibraryAdapterModule`). Every structural suppression left in the main code of
  `:app` (`app/src/main`) carries an 18c or 18d label, or "Kept".
- **A8**, moved here by Sprint 16: a comment on the 7.1 mask `0x18FC` of `AndroidAudioRenderer`
  still says that the constant is hardcoded for Lollipop. Only the value is pinned, by
  `AudioRendererSetupCharacterizationTest`, "8 channels ask for the 7 point 1 surround mask".
  **Done in Sprint 18b-2 (BORE-135).** The stale Lollipop comment is gone, and the platform constant is used.
- **Test and tooling items.** Moved here from the [backlog](#backlog-not-scheduled) (owner,
  2026-10-28), except the two items that 18a takes: `ControllerNumberLimitTest` and
  `MenuChordDetector.update`.
  - **Notes from Sprint 18a**, recorded on BORE-86:
    - the Wake-on-LAN test sends to the streaming ports, and no test runs the rethrow branch of the
      sender: the test that reaches it skips on a machine with a network. **Done in Sprint 18b-1
      (BORE-108).** The sender opens its socket through a function that the tests replace, so they send
      nothing to the network, and both rethrow branches are tested on every machine;
    - `LaunchRequestTest` keeps a test that is now redundant ("continuous audio is off by default, so a
      LuminalShine launch and resume send none", which the test that pins no `continuousAudio` in the
      query repeats), and the name of its GFE test still mentions continuous audio. **Done in Sprint 18b-1
      (BORE-110).** The redundant test is gone; the GFE test is renamed "a GFE host gets the same launch and
      resume request as before";
    - `AppsRouteTest` has its own private `snapshot(...)` builder, beside the shared one of
      `AppsViewModelTestBase` that BORE-73 made (decision D14). **Done in Sprint 18b-1 (BORE-110).** One
      top-level `snapshot` builder in `library/testing/Fixtures.kt` serves it and the `AppsViewModel*Test`
      classes.
  - item (c) of the block "From the Sprint 14 conversion", in four parts:
    - `GameWiringTest` keeps 6 tests that read text (3 read `NvConnection.kt`, 3 read `src/main/res`).
      **Done in Sprint 18b-1 (BORE-107).** The three resource tests read the compiled `R` classes. The
      three `NvConnection.kt` text tests are gone: two are covered by existing start tests, and one is
      replaced by three behaviour tests of a refused, broken or unanswered quit (`StartConflictTest`);
    - test code repeats across modules (`MainDispatcherRule`, `WorkerDispatcherRule` and the device
      qualifiers). **Done in Sprint 18b-1 (BORE-117 and BORE-118).** Both rules are declared once, in the
      test fixtures of `:borealis:logging`. `PHONE` and `TV` are declared once, in the design system's test
      fixtures (`apps/android/borealis/designsystem/src/testFixtures/kotlin/io/github/magalz/borealis/designsystem/testing/Devices.kt`),
      with three more constants for values that several modules shared: `PHONE_LANDSCAPE`, `HANDHELD` and
      `HANDHELD_NO_TOUCH`. Other values keep their own names in their own files: the taller settings
      screenshots, the background frame export, and a 360 dp high handheld in five design system tests. A
      list of all 1,310 qualifier uses, resolved to their strings, is identical before and after, and the
      screenshot verify of the four Compose modules passed with no re-recording. A few literals and file
      constants equal to the shared handheld and landscape values are left as they were, and the App tests
      were not touched by BORE-118 (one App literal still equals `TV`);
    - the smaller leftovers (`ANDROID_NS`, the `@Config(sdk = [30])` literals, the name of
      `BorealisCoverageTest`, and line 16 of `apps/android/borealis/README.md`). **Done in Sprint 18b-1
      (BORE-110).** One `ANDROID_NS`; 27 numeric levels in 12 files use the `AndroidLevels` constants, with
      a new `ANDROID_15`; the coverage test is named "the converted stream classes are counted"; the README
      line says what Spotless formats today;
    - the Robolectric limit. **Done in Sprint 18b-1 (BORE-119),** see the Robolectric sandbox limit below.
  - the open entries of item (c) of the block "From the Sprint 13 conversion": the wall-clock test
    (`ButtonTimingCharacterizationTest`) and the Robolectric sandbox limit. Its entries marked
    "Done in Sprint 14" are done:
    - the wall-clock test. **Done in Sprint 18b-1 (BORE-109).** The release wait goes through an injectable
      sleeper (default `Thread.sleep`), and the test asserts the requested wait;
    - the Robolectric sandbox limit. **Done in Sprint 18b-1 (BORE-119).** Counted from a real run on
      2026-11-12: `:app` 24 sandboxes of the 42 that Robolectric 4.17 keeps (the text count of Sprint 14's
      method still gives 39; the difference is not explained). The build guide records the key of a
      sandbox, the counts and the rule for a new configuration;
  - **Test fixtures and the Reduced glass values**, from [Sprint 15](#sprint-15-the-stream-screens-and-glass)
    (the reviews of #104): other tests that end on a screen outside the game with the default look
    (the default background style, which moves) have the order hazard that `StreamBackTest` had, so
    consider a background Off default in the test fixtures; and `VideoGlassSpec.kt`
    (`:borealis:stream`) repeats the Reduced values (85 percent, 48 dp) that `GlassRules` keeps
    private, with a comment that points at ADR 0057, so keep them in one place. **Done in Sprint 18b-1
    (BORE-111 and BORE-115).** The stream test fixtures build their session with no background, and the
    tests that need the moving one ask for it (BORE-111). The design system exposes the Reduced values (85
    percent, 48 dp), and `VideoGlassSpec.kt` reads them (BORE-115).
  - **Two flaky tests and the duplicated pixel helpers**, from Sprint 15 (the gates and reviews of
    the phase; the owner listed them for the backlog on 2026-10-30):
    - `StreamChromeHostFrozenFrameTest` failed once under load with a Robolectric `NullPointerException`
      before the body of the test. **Not reproduced in Sprint 18b-1 (BORE-112), and nothing changed:**
      2,100 loaded runs and 20 runs of the class had no failure, after the still background of BORE-111.
      Each timing suspect was read, and none can cross from one test into the next.
    - `StreamBackTest` "back opens the menu…" failed once on the timing of `menuHintShown`. **Moved to
      Backlog card BORE-154.** BORE-111 made it wait for the menu hint instead of a fixed window. The
      original failure was not reproduced, and the moving default background was shown to stall a second
      run of the test. It failed once more on 2026-11-12, after that change, in an unrelated probe run.
    - The stream tests also repeat pixel helpers: `ui/glass/PixelSupport.kt` against the private copies in
      `DialogOverBackgroundTest` and `DialogOverBackgroundApi30Test`, and the private `assertNear` copies in
      four stream tests. **Done in Sprint 18b-1 (BORE-113).** `distanceFrom`, the farthest-pixel search,
      `assertNear` and `near` are declared once, in the stream test support.
  - **The Failed phase of `StreamChromeHost.handleBack` and two untested branches**, from Sprint 15
    (the known limits): the branch is unreachable while the popup is composed, and `FrozenFrame.kt`
    (the copy worked but the view has no bounds when it ends) and `VideoSource.kt` (a refused
    `PixelCopy` request) have no test. **Done in Sprint 18b-1 (BORE-114), with a correction.** The Failed
    entry is reachable: a Back that arrives right after the failure, before the error popup is drawn,
    reaches it, and an existing test covers that way in. The plan's idea that it is reached after a stop
    and a start with the popup up is wrong, because the popup still takes Back. So the branch was not
    removed: it stays, with a direct test. The two other branches have tests now: `FrozenFrame.kt` (a copy
    that worked but ends with the video gone), and `VideoSource.kt` (a refused `PixelCopy` request, with a
    stand-in that refuses, which adds one Robolectric configuration to the stream tests).
  - **The test heap of `:borealis:library` and `:borealis:settings`**, from Sprint 15: under load
    (two Gradle runs at once on 2026-10-29) their accessibility tests ran out of memory. **Done in Sprint 18b-1 (BORE-119).** Measured on
    2026-11-12, Library used 449 MB and Settings 753 MB after a collection (on the 512 MB default they
    passed with almost no margin). They now get 1 GB and 1.5 GB through `BorealisUnitTestHeap`
    (`build-logic`), and `:app` gets 3 GB (BORE-161, Sprint 18b-2). Follow-up BORE-155 stays open for Stream and
    Design system only, which run near the default; its `:app` part is done by BORE-161.
  - **A flaky renderer test**, from Sprint 16 (the gates of #113): `RendererRecoveryTest`, "three
    seconds after the first failure that is not recovered …", failed once in a full gate under
    load, and passed 5 times out of 5 alone at the base and at the head of the batch. Make it
    deterministic. **Done in Sprint 18b-1 (BORE-37), with two findings:**
    - The first flaky case ("the stream goes on after a recovery, with buffers of the restarted codec")
      was a gap of the fake codec in the tests, not of the app: after a restart it handed out an input
      buffer that was not cleared. The fake is fixed.
    - A third case ("a renderer that crashed throws the same exception again and tells nobody twice")
      failed once in the CI of #134 (BORE-152). Under load it was reproduced after about 3,540 passes, and
      its cause is a defect of the app: the decoder recovery race, BORE-121.
    - The two flaky cases now run on an opt-in stepped renderer thread, with no sleep or poll. BORE-152
      moved two more recovery cases to it: the third case above, and "after ten recoveries a failure is not
      recovered but held back for three seconds".
  - **The `menu_glass_*` Roborazzi references**, from Sprint 17a. Four of the eight under
    `apps/android/borealis/stream/src/test/screenshots/` (`menu_glass_handheld`,
    `menu_glass_phone`, `menu_glass_phone_white-frame`, `menu_glass_tv_focused`) changed when two
    tasks re-recorded the module on Windows, with no change to the menu; the tasks kept the
    committed ones, and the verify passes with them. **Research done in Sprint 18b-1 (BORE-116), with no
    change.** 25 recordings (ten plain, the rest under load, in a full module run and after 1 to 32 copies
    of the video) gave one image per reference: the copy loop does not move the capture. The only pixels
    that differ from four committed references are the anti-aliased edges of two chevron icons, by one
    colour level. The likely cause is the machine's rounding of the icon edges (not confirmed). The verify
    passes. Open for the owner: a deliberate compare threshold, or one fixed recording machine, if the
    references must never move.
- **18b-2 ends with a picture-and-sound device round.** Its checklist covers the S22 and the TV. On 2026-12-23
  the owner reported that the round had run and everything passed, with nothing to report; no result was kept per
  item, and the devices were not recorded. The record is
  [section 25 of the device validation](development/device-validation.md#25-results-sprint-18b-2) (BORE-168).
- **Cards delivered** (subtasks of BORE-86, merged into the phase at `d44b4292e`):
  - wave 0: BORE-52 and BORE-121;
  - lane V, behaviour unchanged: BORE-135 to BORE-150;
  - lane G, behaviour unchanged: BORE-123 to BORE-134;
  - BORE-92 (the relabel sweep) and BORE-161 (the heap of the App unit tests).
- **Checks.** Each task had an independent review, each lane an independent merge review, and a whole-phase review
  of the phase against `main` found nothing blocking. The App unit tests were 5,139 on lane V (`7447986ba`) and 5,236 on
  lane G (`b4b534cdf`), with 0 failures. On 2026-11-14 the load entry of `RendererRecoveryTest` ran 2,000 passes of
  its recovery cases on `d44b4292e` with no failure (BORE-121).
- **New findings.**
  - **BORE-121, the decoder recovery race** (Bug, fixed first in 18b-2, wave 0): when a second recovery is
    asked for right as the first ends, a waiting thread stays in the wait of the old recovery without
    marking itself again, and the decoder threads wait for ever. For the user, a frozen picture with no
    crash report after two decoder errors close together. It was read from the code while 18b was planned,
    then observed twice: once in the CI of #134, and once under load (BORE-152).
  - **BORE-151, a CI flake, found and fixed in 18b-1 (task K18).** Twice in about fifteen runs of the Android
    job, 127 Library activity tests failed at once because the Hilt test components were not generated: the
    code generation step of the Library unit tests ran and produced nothing. A survey of every Android job
    log from 2026-10-30 found it twice in 15 jobs with KSP 2.3.13 and never in about 60 with 2.3.12. KSP's
    maintainers mark 2.3.13 as "Defect in release" (google/ksp#3286: concurrent KSP runs in one build can
    silently generate nothing); the fix is merged upstream but not released. KSP is back on 2.3.12, and
    Dependabot skips 2.3.13 only, so the next release is proposed as usual.
  - **BORE-153** (Bug, for 18c): a decoder crash loses its crash text when the H.264 decoder throws for its
    capabilities.
  - **Found by the refactor of 18b-2, all in the itsaplan Backlog.** Candidates for 18c, because each changes
    behaviour. None was seen on a device.
    - **BORE-157** (Bug): the app can crash when a stream ends while a decoder recovery is pending
      (`handleDecoderException` reads the recovery type after `prepareForStop` cleared it). Read from the code;
      inherited.
    - **BORE-158** (Bug): the stylus dead zones never apply when the stream view is offset in the window (the points
      compared are in two frames). Inherited.
    - **BORE-160** (Bug): a quick tap within about 300 ms after a third finger goes down leaves the PC's right mouse
      button held. Inherited.
    - **BORE-165** (Feature, needs an owner decision): a stylus event that reaches the activity outside the stream
      view is sent as a mouse, not as a pen.
  - **Tests and tooling, in the backlog with no sprint assigned:** BORE-159 (three one-line changes in
    `submitDecodeUnit` that no renderer test catches), BORE-162 (allocations on every key, pen and touch event
    outside the refactored code), BORE-163 (a unit test that hangs holds a build slot until someone stops it; the
    test tasks need a timeout), BORE-164 (low notes on the `Game` tests) and BORE-167 (test helpers that 18b-2 duplicated).

### Sprint 18c: the behaviour-bound places of the converted code

**Status: done.** Both pull requests were merged on 2026-12-24, and the device round passed on
2026-12-25, after the merges. Owner decision of 2026-11-05: the places that a refactor cannot clear
without changing behaviour or the ABI get their own sprint, after 18a and 18b and before the class
splits of 18d.

Owner decisions of 2026-12-23: all known bugs go into this sprint; two pull requests and one device
round at the end of 18c-2; the pen outside the picture stays a mouse (BORE-165); the checks that
never ran are removed (BORE-91); `getAllNetworks` stays, because it finds the network under a VPN.

- **18c-1, the known bugs and the CI:** phase card BORE-173, pull request
  [#152](https://github.com/magalz/Borealis/pull/152), merged on 2026-12-24 as merge
  commit `8a937035d`. Its body lists the cards.
- **18c-2, the places and the records:** phase card BORE-87, pull request
  [#153](https://github.com/magalz/Borealis/pull/153), merged on 2026-12-24 as merge
  commit `4890cf68b`.
  - [ADR 0062](adr/0062-log-handled-exceptions-and-settle-the-behaviour-bound-places.md) (BORE-177):
    a handled exception is one `BorealisLog` record, the class only for HOST, PAIR and LAUNCH, and
    the `Kept` form for a place that stays.
  - [ADR 0063](adr/0063-save-the-client-identity-through-temporary-files.md) (BORE-93, BORE-94,
    BORE-179): how the client identity is saved and recovered. A failed read of the identity keeps
    the saved pair (BORE-179).
  - [ADR 0064](adr/0064-count-a-quit-as-done-when-the-check-fails.md) (BORE-102): a quit counts as
    done when the check after it fails at the network level.
  - All 66 `printStackTrace` calls are gone, each replaced by a `BorealisLog` record or removed (ADR
    0062, decision 1).
  - The 81 `(Sprint 18c backlog)` labels are gone. Each place is changed, or kept with a
    `// Kept (BORE-N): <reason>` line (ADR 0062, decision 7).
  - Open from the lane reviews: the `VIRTUAL_KEYS` table of `KeyboardTranslator` is sized to F24 and
    filled by index, so an entry for a key code above F24 would throw when the class initializes. The
    lookup at translate already uses `getOrElse`.
  - Full screen through the window insets API on Android 11 and later (BORE-183). Android 9 and 10
    keep the window flags. On Android 15 and later the system draws an app under its bars whatever
    the app asks, so in split screen the picture can be under a bar there, as before this change.
    The round compared both builds (steps 1 and 10) and saw nothing under a bar in split screen, so
    no follow-up is needed.
  - Left open, as cards: BORE-171 (a flaky test), BORE-174 (the TV stall with a USB pad), BORE-175
    and BORE-176 (a test that fails and tests that are slow on one machine), BORE-185 (pairing with
    an unreadable certificate closes the app), BORE-186 (the unused client id), and BORE-187 (a poll
    answer with a number that cannot be read closes the app).
  - No change: a USB pad whose start fails uses up an internal id of `UsbDriverService`. It is not
    the player number, so nothing depends on it being gapless.
- **The round:**
  [section 3.34 of the device validation](development/device-validation.md#334-sprint-18c-checks),
  on the Samsung Galaxy S22 and the Google TV Streamer. It ran on 2026-12-25 and passed
  ([results](development/device-validation.md#26-results-sprint-18c), BORE-189). Not run: the pen
  (steps 14 and 15), Wake-on-LAN (29), HDR (part of 23) and the optional stall trace (33). It found
  no defect of this sprint. One research card came out of it: BORE-188, the 8BitDo Pro 3 receiver.

### Sprint 18d: splitting the large converted classes

**Status: in progress.** Started on 2026-12-25 from `010f0d896`. Phase card BORE-88. Owner decision of
2026-11-05. The rules of the split are in [ADR 0065](adr/0065-split-the-large-converted-classes.md).

Owner decisions of 2026-12-25:

- The split goes as deep as it can without a regression that is hard to trace. The separable parts
  go first and the three cores last, each core in a pull request of its own. A core that does not
  pass its checks stays, with a reason.
- As many pull requests as the work needs. For the pull requests of this sprint only, the main
  session waits for the CI, merges and goes on, so this sprint is an exception to the rules that
  only the owner merges and that one phase is one pull request.
- BORE-185, BORE-187 and BORE-190, three old bugs in the code to split, are fixed first.
- The unused client id goes away with its code (BORE-186). The file that an install already has
  stays on the device, unread.

| Pull request | Content |
| --- | --- |
| 1. Base | The three bugs, BORE-186, ADR 0065, and the test support of BORE-176 and BORE-192 |
| 2. Network | `NvConnection`, `NvHTTP`, `ComputerManagerService`, `PairingManager`, `PreferenceConfiguration`, `ShortcutHelper`, `NvConnectionListener`, `MoonBridge` and `StreamConfiguration.Builder` |
| 3. Pads | `ControllerHandler` without its core, the touch contexts and the on-screen controller |
| 4. Video | `MediaCodecHelper`, and `MediaCodecDecoderRenderer` without its core |
| 5. Stream screen | The separable parts of `Game`, then a short check on the S22 and the TV |
| 6 to 8. Cores | The pad packets, the decoder's input and recovery, and the connection of `Game` |
| 9. Annotations | BORE-122, then the final device round |
| 10. Record | The results of the round |

- **Scope:** the 16 whole-class `LargeClass` and `TooManyFunctions` markers, relabeled
  `(Sprint 18d backlog)`, among them `ControllerHandler` (about 4,300 lines, first), `Game`,
  `MediaCodecDecoderRenderer`, `MediaCodecHelper`, `ComputerManagerService`, `NvConnection`,
  `NvHTTP` and `PreferenceConfiguration`. The label search at `d44b4292e` finds 17 `(Sprint 18d backlog)` labels in
  16 files, counted as label occurrences; `ControllerHandler` has two of them.
- Characterization tests carry each split. The `com.limelight` names, the JNI and the manifest stay.
- **Notes from Sprint 18a**, recorded on BORE-88:
  - `ControllerHandler`: the rule that decides whether two pads are fused is written twice
    (`fuseIfOnNumber` and `isFusedWith`), and the invariant of `FusedPacket`, the one packet that
    `inputLock` guards, goes with the split; `keyState` builds a `Triple` twice per key event (it
    boxes above 127), an old allocation on the hot path; `ContextList` publishes its snapshot only
    on `put` and `delete`, so any other `SparseArray` mutator that someone starts to use must
    publish too.
  - `UsbDriverService` and `AndroidNativePointerCaptureProvider` sit at the `TooManyFunctions` limit
    of 11, so a new helper goes to a companion or to a new type. `StreamConfiguration.Builder` (20
    functions against that limit) is relabeled for this sprint.
  - Tests that reach into internals: `ConnectionTypeBranchesTest` calls the private
    `detectServerConnectionType` by reflection, a test of the Xbox driver reads the private
    `inputThread` by reflection, and `NativePointerCaptureCharacterizationTest` reaches Robolectric's
    `InputManagerGlobal.mInputDevices` (maintain it on a Robolectric upgrade). A split moves what
    these reach.
  - `handleAxisSet` (`LongParameterList`) is relabeled 18d by BORE-84 (decision D13): its caller
    passes the axis values as eight separate floats.
  - **The unused client id** (left open by 18c-2) is gone with BORE-186, and `IdentityManager` with
    it. Requests send the fixed id `0123456789ABCDEF`, as before. The app no longer makes, reads or
    changes the `uniqueid` file; one that an install already has stays where it is.
- **Ends with a device round** on the S22 and the TV, after pull request 9.

### Sprint 19: SecOps

Owner decision of 2026-10-20: a whole sprint on security comes before the
release. Sprint 19 is hardening and security testing.

- It comes after the migration (owner decision of 2026-10-21), and after the fixes, the general
  fixes and the refactor of the converted code (owner decisions of 2026-10-28), so it audits the
  Kotlin code that ships.
- The sprint starts with a survey of the attack surface, which sets its scope. The
  candidate areas are the network and pairing code, the certificates and stored
  keys, the vendored C (`core/fuzz` has the fuzzers), the exported components in
  the manifest, the logs, and the dependencies.
- **`RiskyLibrary` lint check.** It stays on, as a security alert, although it reads
  the Google Play SDK Index and so can fail a build with no code change, like the
  version checks that were turned off (owner, 2026-10-20). Review it in this sprint,
  before the release.
- **Dependency updates.** Update Gradle 9.8.1 to 9.8.2 and kotlinx-serialization
  1.11.0 to 1.12.0, if Dependabot has not opened them. Dependabot should open the
  two updates.
- **AGP version check.** AGP has no new-version notice. Dependabot ignores it until
  it has a single source, and the lint check is off.
- **LuminalShine wrong-PIN fix, as a contribution to the host.** Added at the
  Sprint 10 UAT (2026-10-21). Filed upstream on 2026-10-29 as
  [NortheBridge/luminalshine#216](https://github.com/NortheBridge/luminalshine/issues/216), where
  the owner plans to make fixes A and C; the owner confirms the scope at planning. On
  LuminalShine 26.10.0-beta.1, a wrong PIN keeps the pairing session for 5
  minutes, and a retry gets 409 until it expires. The owner saw the same symptom
  again in the Sprint 12 round (2026-10-24): a retry shows a new PIN for a moment,
  then the "try again" screen. The app log shows twelve attempts one after another,
  each answered 409 within 0.1 s, about 0.7 to 21 s apart; who started each is not
  recorded. Whether the client should wait on 409 `IN_PROGRESS` is for planning. On
  2026-10-28 (Sprint 14 UAT) the owner saw the lockout as a loop: each Try again, or a
  tap on the card, shows a PIN for about 1 s and then "Another pairing is already in
  progress on the PC."; the log has one request for each attempt, none automatic. The
  fix:
  - Fix A: a fresh phase 1 from the same peer address and the same client
    certificate, after the PIN was applied, ends the old exchange as FAILED and
    starts a new one that needs a new PIN.
  - Fix C: a session stalled after the PIN expires after 30 s instead of 5 min.
    5 min stays for a session still waiting for its PIN.
  - Not chosen: option D, where Borealis sends phase 4 with an invalid secret
    after a wrong PIN, so the host deletes the session at once. The owner has
    not chosen it.
  - An independent review recommended against a `/unpair` cancel route.
  - See [host contract, section 4.3](host-contract/luminalshine.md#43-pairing-status-codes)
    and the [host-side table](#host-side-items-luminalshine).
- **BORE-50, from Sprint 17b: "already paired" cannot be reached with LuminalShine.** The owner's
  choice, a reworded message or a pairing over HTTPS on re-add, is weighed with the pairing review
  of this sprint (owner, 2026-11-05). See [section 23](development/device-validation.md#23-results-sprint-17b), finding 1.
- **BORE-97, from the Sprint 18a phase review: `IdentityManager` logs the client's unique id at INFO.**
  The `init` block of `IdentityManager` writes `UID is now: <id>`, so the client's unique id reaches
  the log. It predates Sprint 18a (the line is inherited), and the review found it at `91ad89148`.
  Acceptance: no log line holds the unique id, and a test covers it. It is the "UID is now"
  observation listed below.
  Settled in 18c-1 (`dc503f2a2`): the line reads `UID is ready` and holds no id, and
  `IdentityManagerCharacterizationTest` checks that no log line holds the generated or the loaded id.
  Both are gone since Sprint 18d (BORE-186).
- **Security observations from the Sprint 12 conversion.** Paths are under
  `apps/android/app/src/main/kotlin/`. Each one is a finding to audit, not a fix.
  - Pinning accepts any certificate the platform trusts; the pin only limits the
    untrusted ones (`com/limelight/nvstream/http/NvHTTP.kt`).
  - A failed identity save is only printed, and a corrupt or missing identity is
    regenerated silently, so every host pairs again with no signal
    (`com/limelight/binding/crypto/AndroidCryptoProvider.kt`).
    Settled in 18c-2 (ADR 0063): a failed save is one WARN record (tag PAIR), and a failed read
    keeps the saved pair, with one WARN per process and path. A corrupt or missing pair is still
    replaced, so every host pairs again; the replacement is logged with `LimeLog` lines (tag
    UPSTREAM), but nothing reaches the user.
  - The PIN hash is compared with `Arrays.equals`, which is not constant time
    (`com/limelight/nvstream/http/PairingManager.kt`).
  - `hexToBytes` is lenient (non-hex characters and Unicode digits), and a short host
    answer is zero-padded (`com/limelight/nvstream/http/PairingManager.kt`). Since BORE-185
    (Sprint 18d) text that is not hex and answers that are too short to read are refused. Digits of
    other scripts are still read. A challenge answer can still be up to 16 bytes short: with SHA-256
    the whole challenge of the PC is then zeros.
  - Every client sends the constant `uniqueid` `0123456789ABCDEF`
    (`com/limelight/nvstream/http/NvHTTP.kt`).
  - A failed HTTPS serverinfo for a pinned host falls back to plain HTTP
    (`com/limelight/nvstream/http/NvHTTP.kt`).
  - The client id is logged at INFO with "UID is now" (`com/limelight/computers/IdentityManager.kt`;
    BORE-97).
    Sprint 16 did not change that line, which still holds the whole id; the warning that P14 added
    does not hold it.
    Settled in 18c-1 (BORE-97): the line reads `UID is ready` and holds no id.
  - `printStackTrace` writes to stderr, and can carry host names or addresses; the
    Wake-on-LAN sender is one case (`com/limelight/nvstream/wol/WakeOnLanSender.kt`).
    Settled in 18c-2 (ADR 0062): no `printStackTrace` call is left under `apps/`, and the
    Wake-on-LAN sender logs the class of its error.
  - The `FileNotFoundException` message carries the full URL; a debug log can show it
    (`com/limelight/nvstream/http/NvHTTP.kt`).
  - `defaultNetworkLock` has no `try`/`finally`, so an exception under a VPN wedges
    discovery (`com/limelight/computers/ComputerManagerService.kt`). Fixed in Sprint 16 (S12-14,
    #112).
  - `waitForPollingStopped` spins and prints stack traces while it is interrupted during
    a poll (`com/limelight/computers/ComputerManagerService.kt`). Not reachable today. Fixed in
    Sprint 16 (S12-12, #112). Its `printStackTrace` call is gone in 18c-2 (ADR 0062).
  - Not listed: the debug URL logging of the HTTP client. The `JulBridge` and the
    `Redactor` mask `rikey`, the salt and the client certificate.
- **The log rule of ADR 0062, from Sprint 18c.**
  - `StartFailureLog`
    (`apps/android/app/src/main/kotlin/io/github/magalz/borealis/stream/StartFailureLog.kt`) writes
    a failed start as a WARN with the tag LAUNCH, with the class and the message of the exception
    and its stack trace. The message can hold the address of the PC, and the log masks it only when
    "Mask addresses" is on. ADR 0062, decision 4, asks for the class only in LAUNCH records, so this
    does not follow the rule yet.
  - The debug-only URL log of `NvHTTP` (`verbose`, which is `BuildConfig.DEBUG`) goes through
    `BorealisLog`, and the `Redactor` replaces the query values of every key that is not on its allow
    list, among them `rikey`, `salt`, `clientcert` and `uniqueid`. The host of the URL stays unless
    "Mask addresses" is on.
  - ADR 0062, decision 4, keeps the HOST, PAIR and LAUNCH records to the class of the exception,
    because the message of a network exception can hold an address. When the `Redactor` masks public
    and Tailscale addresses (see "Addresses in the logs" below), decision 4 can be lifted.
  - BORE-185 and BORE-187, left open by 18c-2, were fixed at the start of Sprint 18d: an answer that
    cannot be read is a failed request.
  - BORE-218: the id that a PC sends is used as a file name without a check.
- **Addresses in the logs (owner, 2026-10-24).** Local addresses may stay in the logs;
  public addresses, and those of internet overlays such as Tailscale, may not. In every
  line and export, mask the addresses outside 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16,
  loopback and link-local: public IPv4, the CGNAT range 100.64.0.0/10, global IPv6 and the
  Tailscale ULA `fd7a:115c:a1e0::/48`. The central place is the `Redactor` of the
  logging module. moonlight-common-c lines go straight to logcat, unredacted, when the
  forward to `BorealisLog` fails (before it is set up, or on a JNI error): the fallback
  in `BridgeClLogMessage` (`app/src/main/jni/moonlight-core/callbacks.c`) must be
  covered too. The STUN print in `simplejni.c` is dead code since ADR 0050. Host names
  stay visible, and the "Mask addresses" switch still masks every address and the host
  names it recognises. See
  [device-validation section 17](development/device-validation.md#17-results-sprint-12), P2. From the
  Sprint 17a round (2026-11-02): the S22 log prints a public IPv6 address in the mDNS line "Ignoring
  non-matching global address" ([section 22](development/device-validation.md#22-results-sprint-17a), finding 7).
- **`findExternalAddressIP4` with a VPN.** Moved here from item (d) of the Sprint 14 block of
  the backlog (owner, 2026-10-28), because this sprint already masks the Tailscale addresses.
  The native is not reached on the LAN: `ComputerManagerService.populateExternalAddress` calls
  it only when the active network is a VPN (the same structure as the inherited Java and
  upstream), so the Sprint 14 round did not reach it (see
  [device-validation section 3.27](development/device-validation.md#327-sprint-14-checks),
  step 10). Test it with a VPN on the device (Tailscale is a VPN on Android): the Library finds
  the host, and the log has no JNI error.
- **CodeQL `java/path-injection` on `PosterContentProvider`.** CodeQL flags the box-art
  file path of the exported provider, on the Java file on `main` and on the converted
  Kotlin file (pull request #70). The host id is checked by `PosterRequest.checkedAppId`,
  which CodeQL does not see as a sanitizer. Owner decision of 2026-10-24: the alerts stay
  open until this sprint, which makes the check visible to CodeQL or dismisses them with
  the reason. Sprint 16 moved here, to be looked at with the alerts, the Sprint 12 entry P9:
  `PosterContentProvider.openFile` serves any three-segment path as box art. On the draft pull
  request of Sprint 18a CodeQL reports two high alerts as new, at `PosterContentProvider.kt:33` and
  `:46`: they are these alerts, moved by BORE-78 (CodeQL is not a required check), and are looked
  at here.
- **From Sprint 16.** Moved here, or found by the reviews of the fixes of the converted code
  (2026-10-31):
  - **The video and audio start cannot report a failure.** B4 made the JNI bridges check, log and
    clear a Java exception, but `DrStart` and `ArStart` return nothing: their typedefs in the
    vendored `Limelight.h` are `void`, and moonlight-common-c ignores any result. A start that
    throws is logged and cleared, and the stream goes on. Owner decision of 2026-10-31: keep the
    log and clear, and look at it again with the audit of the JNI code in this sprint. A real
    failure needs the vendored typedefs changed.
  - **`ExceptionDescribe` bypasses the log redactor.** The B4 checks call `ExceptionDescribe`, which
    writes the Java stack trace to logcat through `System.err`, outside `BorealisLog` and its
    redactor.
  - **The dead code of `simplejni.c`.** The Sprint 14 entry B3: the bodies after the early returns of
    `findExternalAddressIP4` and `testClientConnectivity` are unreachable since
    [ADR 0050](adr/0050-diagnostics-audit-and-interim-settings.md). The triage found that this is
    a Borealis change of ADR 0050, not a defect of the conversion. It holds the STUN print named
    under "Addresses in the logs" above.

### Sprint 20: release preparation

- The root and Android READMEs.
- An install (Obtainium) and pairing guide.
- The compatibility note. It cites LuminalShine 26.10.x once that is stable.
- Show `LuminalShineVersion` from the HTTPS `/serverinfo` in Host details. The
  26.10.0-beta.1 host sends it (#199, release notes), and the client still shows
  the protocol version `7.1.431.-1`. Added from Sprint 16 (2026-10-30): the client parses no
  `LuminalShine*` field yet. Parse `LuminalShineVersion`, and `LuminalShineApiLevel` and
  `LuminalShineCapabilities` once the host sends them (the owner's draft
  [NortheBridge/luminalshine#237](https://github.com/NortheBridge/luminalshine/pull/237), from
  discussion #222), into the host capabilities line. In verbose mode, log `/serverinfo` only when its
  body changes: today it is never logged, because `NvHTTP.kt` skips it, an inherited control of the
  noise of the polls.
- **Host details mapping.** Backlog item from the Sprint 9 quality review. Do it
  with the `LuminalShineVersion` item above, because both change the same mapping.
  `ComputerDetails.toDetailsFacts` in `ComputerHostRepository.kt` (in `:app`) maps
  the whole `Host` with `toHost()` to read one name, the running app. It holds a
  third copy of the online, offline and unknown mapping, and the code has three
  definitions of "no MAC address".
- **LibraryActivity task root.** When the task root is not the launcher intent (for
  example a pinned shortcut opened first), opening the app from the launcher stacks
  a new Library instance. `LibraryActivity` has the standard launch mode; only
  `Game` is `singleTask`. Seen on the Streamer after a start with `am start -n`,
  whose intent has no action or category.
- [PRIVACY.md](../PRIVACY.md).
- The release certificate fingerprint.
- [CONTRIBUTING.md](../CONTRIBUTING.md) and the release docs.
- Curated release notes.
- The dry run on the tag commit, and the release smoke test. See the
  [release procedure](development/release.md).
- **Document the native pad modes.** As part of the install and pairing guide.
  The Pro 3 in Switch mode and the Ultimate 2 in D-input, for the 8BitDo pads.
  See Sprint 7, item 3. On the S22, the Ultimate 2 over Bluetooth LE shows as
  `2dc8:6012`, and the Pro 3 over classic Bluetooth as `057e:2009`. See the
  [Bluetooth pad round](development/device-validation.md#bluetooth-pad-round-and-handheld-fix-2026-10-17).
- **Core CI job.** Move the job back to `ubuntu-latest` after the clang-tidy
  findings in `core/src/pair.cpp` are fixed. The job is pinned to
  `ubuntu-24.04` in `.github/workflows/ci.yml`.
- **Use cases for behaviour that has none.** Owner decision of 2026-10-18. Write
  use cases for:
  - wake and forget a host;
  - pinned host and app shortcuts;
  - the gamepad mouse;
  - the quit combo;
  - the handheld layout.

### First release: `android-v0.1.0`

The owner creates the tag. See the [release procedure](development/release.md).

### Sprint 21: translation and opt-in crash reporting

- **Translation sprint.** The app is English only until this sprint
  ([ADR 0055](adr/0055-settings-storage-and-the-phase-2-settings-screen.md)).
- **Opt-in crash reporting.** Planned, not implemented. See
  [PRIVACY.md](../PRIVACY.md) and [ADR 0022](adr/0022-crash-reporting-and-privacy.md).
- **Joined strings for the translation sprint.** The `groupLabel` of
  `SegmentedControl`, the `HostCard` sentence and the description of a text field
  join their parts with ", " and ". ".

## Later phases

- **Phase 3: LuminalShine REST features.** Several documents mark these as
  Phase 3. See the [Phase 3 extension points](ux/phase-2-proposal.md#phase-3-extension-points).
  The phase starts with a survey of what is unique to LuminalShine and could
  become a Borealis feature, ranked by value.
  - **Why:** the [host contract](host-contract/luminalshine.md) maps LuminalShine
    for compatibility, that is, what the client must do. It does not cover new
    features.
  - **Sources:** the REST API, the per-client settings, the per-client virtual
    display, the session monitor, the codec options, and what changed after the
    analysed release.
  - **Result:** the survey sets the scope of Phase 3 before any code is written.
    Owner's decision of 2026-10-17.
  - **Box art:** the Library screens show no box art until Phase 3, although
    the app already caches it for pinned shortcut icons and the TV channel. The
    Apps screen shows the initials of each app. App covers are one of the
    [Phase 3 extension points](ux/phase-2-proposal.md#phase-3-extension-points).
    The owner confirmed this on 2026-10-24, after the Sprint 12 round. The host serves
    each app's image at `/appasset`, and a default `box.png` for an app with none. The
    owner chooses what such an app shows after seeing the covers in the grid.
- **Phase 4: PyroWave.** See the [host contract](host-contract/pyrowave.md).
  The official LuminalShine build ships experimental PyroWave, opt-in and
  needing Vulkan 1.3, in 26.10.0-beta.1 (release notes).
- **Phase 5: stores.** Google Play and Amazon Appstore. See the
  [release policy](policies/release.md) and
  [ADR 0045](adr/0045-store-publishing-automation.md), which is proposed.
- **Phase 6: Windows client.** Post-MVP. Most PC handhelds run Windows. Its order
  relative to Phases 3 to 5 is not decided.

## Backlog, not scheduled

On 2026-10-28 the owner moved nearly all of this backlog to
[Sprint 17](#sprint-17-general-fixes) (general fixes) and
[Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (refactor of the converted code, split into 18a to 18d on 2026-11-05). Each
block below says where its entries went. The conversion blocks keep their lists (a), (b) and (c) in
place, because the sprints that take them point here.

- **Deferred RTSP parser rework.** The moonlight-common-c rework `aeba988` is
  deferred by the owner. See the [third-party notes](../core/third_party/README.md).

The combined font scales above 2.0 at Normal moved to [Sprint 17](#sprint-17-general-fixes)
(owner, 2026-10-28).

From the Sprint 9 quality review. None of these changes behaviour. Sprint 10 (item 11) took the
deprecated `FocusProperties.enter`, the copied spacing constants and the two background defaults.
The test size item moved to Sprint 14, the quit wording to Sprint 15 and the host details to
Sprint 20. The `MenuChordDetector.update` complexity refactor moved to
[Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) (owner, 2026-10-28; in 18a since the split of 2026-11-05). Nothing is left
here.

From the Sprint 9 device round, 2026-10-19. Sprint 10 took the Back from Apps focus, the About
Version row and links (items 9 and 10), and the licence text and the `AuditScreen.kt` `Detail` order
(item 12). The Gradle and AGP items moved to Sprint 19, the `RiskyLibrary` check to Sprint 19, and
the `LibraryActivity` item to Sprint 20. The two layout items (the touch handheld with only
`KEYBOARD | DPAD`, and the Esc row of the stream keyboard in a narrow window) moved to
[Sprint 17](#sprint-17-general-fixes) (owner, 2026-10-28). Nothing is left here.

From the Sprint 10 reviews and its device round (2026-10-21). The other items moved to Sprints 11,
12, 15 and 21. The check of the halo and the tint-only glass on API 28 to 30 moved to
[Sprint 17](#sprint-17-general-fixes) (owner, 2026-10-28). Nothing is left here.

From the Sprint 10 UAT (2026-10-21). The refresh button on Hosts moved to
[Sprint 17](#sprint-17-general-fixes) on 2026-10-28, with the forgotten-host item; the owner
had put it after SecOps (Sprint 19), or post-MVP. The look at why the list does not update moved to
Sprint 15 on 2026-10-28, merged into the item "A forgotten host is not found again until the app
restarts", and from there to Sprint 17 the same day. The list code (`ComputerManagerService`) is
Kotlin from Sprint 12 on. Nothing is left here.

From the Sprint 12 conversion (2026-10-23). Item (a) is scheduled for
[Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input) and item (b) for
[Sprint 16](#sprint-16-fixes-of-the-converted-code) (owner, 2026-10-28). Item (c) is listed under
[Sprint 19](#sprint-19-secops), and item (d) went to Sprints 17 and 19. Paths are under
`apps/android/app/src/main/kotlin/com/limelight/`, except `HeldStageFailures.kt`,
`library/UpstreamHostShortcuts.kt` and `library/ComputerManagerConnection.kt`, which are under
`apps/android/app/src/main/kotlin/io/github/magalz/borealis/`.

- **(a) Refactor the converted code.** The 49 places marked `(Sprint 12 backlog)` each
  hold one suppression annotation (detekt rules, and in two places a lint check or a
  compiler warning), so the converted code keeps the shape of the
  inherited Java (ADR 0059, rule 6). Most are structural rules (`ReturnCount`,
  `CyclomaticComplexMethod`, `NestedBlockDepth`, `LongMethod` and similar). Some suppress
  `PrintStackTrace`, where the Java wrote to stderr, and a few suppress `ThrowsCount`,
  `TooGenericExceptionThrown` or `TrulyRandom`. Some comments say that a fix would be a
  behaviour change. By file, with the count:
  - `PosterContentProvider.kt`: 1
  - `binding/crypto/AndroidCryptoProvider.kt`: 5
  - `computers/ComputerDatabaseManager.kt`: 2
  - `computers/ComputerManagerService.kt`: 9
  - `computers/IdentityManager.kt`: 2 (one wraps over two lines)
  - `nvstream/NvConnection.kt`: 5
  - `nvstream/NvConnectionListener.kt`: 1
  - `nvstream/StreamConfiguration.kt`: 1
  - `nvstream/av/video/VideoDecoderRenderer.kt`: 1
  - `nvstream/http/NvHTTP.kt`: 4
  - `nvstream/http/PairingManager.kt`: 2
  - `nvstream/mdns/JmDNSDiscoveryAgent.kt`: 1
  - `nvstream/mdns/MdnsDiscoveryAgent.kt`: 1
  - `nvstream/mdns/NsdManagerDiscoveryAgent.kt`: 1
  - `nvstream/wol/WakeOnLanSender.kt`: 3
  - `preferences/PreferenceConfiguration.kt`: 3
  - `utils/ShortcutHelper.kt`: 1
  - `utils/TvChannelHelper.kt`: 6

  That is 49 suppressions in 18 files. Sprint 16 recount, at `5c364487c`: still 49 in 18 files.
  `computers/ComputerDatabaseManager.kt` has 3 (P12 added one), `computers/ComputerManagerService.kt`
  has 8 (S12-12 removed one), and the marker of `computers/IdentityManager.kt` no longer wraps
  (P14).
- **(b) Bugs found during the Sprint 12 conversion.** Only the first was fixed before Sprint 16. The
  conversion keeps behaviour (ADR 0059, rule 10). [Sprint 16](#sprint-16-fixes-of-the-converted-code)
  took the other 34. Each entry now ends with its triage id (S12-01 to S12-20, P1 to P14) and what
  Sprint 16 did: 32 fixed, P4 closed and P9 moved. The batches are #111 (network, discovery,
  preferences and support) and #112 (the host store).
  - **Priority, fixed by issue #69:** `utils/ShortcutHelper.kt`, `reapShortcutsForDynamicAdd`,
    looped forever when the dynamic shortcut list was full and `forceAdd` was true, because
    it never re-read the list. `library/UpstreamHostShortcuts.kt`, `reportHostOpened`, runs
    it inside `synchronized(publishing)`, so publishing blocked. The upstream code has the same
    loop. The loop now re-reads the list after each removal and stops if a removal does not
    shrink it.
  - `nvstream/http/ComputerDetails.kt`: `update()` overwrites `state`, `name`, `uuid`,
    `rawAppList` and other fields without a condition. `library/ComputerManagerConnection.kt`
    works around it with `withListFrom`. **S12-01, Sprint 16:** fixed (#112). An update keeps the
    app list and the name that the new details do not have. `withListFrom` stays, because the
    service and `ComputerManagerConnection.addComputer` still publish fresh details with no list
    for a known host.
  - `nvstream/http/ComputerDetails.kt`: `AddressTuple` is mutable, and its `hashCode`
    depends on the mutable fields. A latent hazard, not a live bug. **S12-02, Sprint 16:** fixed
    (#112). The port is final, and an update with an external port above 0 replaces the remote
    tuple instead of changing it in place.
  - `HeldStageFailures.kt` (`io/github/magalz/borealis/`): does not forward
    `launchRetrying`, `launchStarting` or `launchConflict`. Unreachable today. **S12-03,
    Sprint 16:** fixed (#111). It forwards the three.
  - `preferences/PreferenceConfiguration.kt`: `readPreferences` throws
    `NumberFormatException` on a bad stored `list_fps`, width or height, and no caller
    catches it. **P1, Sprint 16:** fixed (#111). A value that cannot be read is the default, and
    nothing is written back.
  - `preferences/PreferenceConfiguration.kt`: a stored resolution with no "x" that is not a
    legacy name (for example `"Native"`) is silently rewritten as 1280x720. **P2, Sprint 16:**
    fixed (#111). The stream uses the default, and the stored value is not written back.
  - `preferences/PreferenceConfiguration.kt`: `checkbox_51_surround=true` overwrites a
    user-chosen `list_audio_config`. When it is false, the legacy key stays forever. **P3,
    Sprint 16:** fixed (#111). `LegacyMigrations` migrates the key at app start: true gives 5.1
    only when no audio choice is stored, and the key is removed either way.
  - `preferences/PreferenceConfiguration.kt`: the legacy `seekbar_bitrate` is read but never
    migrated; only the streaming-settings reset removes it. **P4, Sprint 16:** closed. The entry
    was wrong: `LegacyMigrations` migrates `seekbar_bitrate`. Only the name of its test changed.
  - `preferences/PreferenceConfiguration.kt`: `isSquarishScreen(0, y)` gives NaN or
    Infinity, and so returns false. **P5, Sprint 16:** fixed (#111). An explicit guard answers
    false for a zero or negative side.
  - `utils/TvChannelHelper.kt`: uses the logo width as its height. The logo is always square.
    **P6, Sprint 16:** fixed (#111). The height comes from its own dimension (80 dp, as before).
  - `grid/assets/DiskAssetLoader.kt`: `LoaderTuple` has `equals` without `hashCode`. **P7,
    Sprint 16:** fixed (#111).
  - `utils/ShortcutHelper.kt`: `disableComputerShortcut` matches by prefix, so a host `ab`
    catches the shortcuts of host `abc`. **P8, Sprint 16:** fixed (#111). A shortcut matches when
    its id is the host's id, or the host's id and then the digits of an app id (with one leading
    minus sign for a negative id).
  - `PosterContentProvider.kt`: `openFile` serves any three-segment path as box art. **P9,
    Sprint 16:** moved to [Sprint 19](#sprint-19-secops), with the CodeQL alert on the same
    provider.
  - `utils/TvChannelHelper.kt`: `setIntentUri` is unused. `requestChannelOnHomeScreen`
    queries the provider twice. **P10, Sprint 16:** fixed (#111). `setIntentUri` is deleted, and
    the request queries the provider once.
  - `computers/ComputerDatabaseManager.kt`: `updateComputer` throws
    `SQLiteConstraintException` for a null name. **P11, Sprint 16:** fixed (#112). It returns
    false with a log.
  - `computers/ComputerDatabaseManager.kt`: `getAllComputers` throws on one bad row and hides
    the whole list. `ComputerManagerService.onCreate` calls it without a guard. **P12,
    Sprint 16:** fixed (#112). The list skips a row it cannot read, with a log, and the service
    starts when the list cannot be read.
  - `computers/ComputerDatabaseManager.kt`: a row with a null uuid is stored and can never be
    deleted. **P13, Sprint 16:** fixed (#112). A host without a uuid is not saved, and a delete
    without a uuid removes the rows that have none.
  - `computers/IdentityManager.kt`: "UID written to disk" is logged before the flush. The
    client id file has no hex check. **P14, Sprint 16:** fixed (#112). The line is logged after
    the file is flushed and closed. A client id that is not hex is kept, with a warning that does
    not hold the id (owner choice: a new id would unpair the client from every host).
  - `nvstream/mdns/NsdManagerDiscoveryAgent.kt`: leaks a `ServiceInfoCallback` when a service
    is found twice. Its executor is never shut down, and `DiscoveryService.kt` has no
    `onDestroy`. **S12-04, Sprint 16:** fixed (#111). A service found again unregisters its old
    callback. The agent has a `close` that stops discovery and shuts its executor down, and
    `DiscoveryService.onDestroy` calls it. A callback whose registration failed is forgotten, and
    the unregister tolerates a callback that the platform already dropped.
  - `nvstream/wol/WakeOnLanSender.kt`: the port maths overflows above an HTTP port of about
    65514. The `IllegalArgumentException` that follows aborts the whole send. **S12-05,
    Sprint 16:** fixed (#111). A port out of range is skipped with a log, and the other packets
    are sent.
  - `nvstream/mdns/MdnsDiscoveryAgent.kt`: the IPv6-only add and notify run outside
    `synchronized(computers)`. **S12-06, Sprint 16:** fixed (#111). Both paths add under the lock
    and notify after it.
  - `nvstream/mdns/JmDNSDiscoveryAgent.kt`: a dead `catch (UnsupportedEncodingException)`.
    **S12-07, Sprint 16:** deleted (#111).
  - `nvstream/http/NvHTTP.kt`, kept as they are: an app id above `Int.MAX_VALUE` is dropped;
    `status_code` is truncated to 32 bits; text before the first `<App>` throws an unchecked
    `NoSuchElementException`; the release path uses the platform default charset. **S12-08,
    Sprint 16:** the last two are fixed (#111): text before the first app is ignored, and the app
    list is read as UTF-8. The first two stay as they are, as intended.
  - `nvstream/NvConnection.kt`: `stop()` releases a semaphore permit even when the connection
    never took one, and a failed `startConnection` releases one too. Permits can exceed 1, so
    two connections could start together. **S12-09, Sprint 16:** fixed (#111). The triage found
    that a failed start is balanced; only `stop()` added a permit. `stop()` now gives back only a
    place its connection took. It also cancels a start that is still on its way, and the start
    checks the cancel again under the bridge monitor. A connection is single-use.
  - `nvstream/NvConnection.kt`: a start whose app has no id finds the app by name but launches
    with `appid=0`. `Game` always passes an id. **S12-10, Sprint 16:** fixed (#111). The launch and
    the conflict prompt use the app that the lookup found.
  - `nvstream/NvConnection.kt`: the `HostHttpResponseException` catch of the start thread does
    not check `launchCancelled`. The 470 and 525 messages also apply to errors while
    resolving a conflict (Join). **S12-11, Sprint 16:** fixed (#111). The catch checks
    `launchCancelled`. The 470 and 525 messages stay, the same text as for a resume.
  - `computers/ComputerManagerService.kt`: `waitForPollingStopped` spins and prints stack
    traces while it is interrupted during a poll. Not reachable today. **S12-12, Sprint 16:**
    fixed (#112). An interrupted wait ends with the exception, and a cancelled pause interrupts
    it.
  - `computers/ComputerManagerService.kt`: `getLocalDatabaseReference` is a non-atomic
    check-then-increment. `runPoll` leaks a database reference if the listener or the
    database throws. **S12-13, Sprint 16:** fixed (#112). The count is checked and raised in one
    step, and a poll gives its reference back in a `finally`.
  - `computers/ComputerManagerService.kt`: `populateExternalAddress` leaks `defaultNetworkLock`
    when STUN throws, and has a redundant condition. **S12-14, Sprint 16:** fixed (#112). The
    triage found that STUN does not throw; the calls that can are the network queries and
    `bindProcessToNetwork`. A `finally` releases the lock and the process binding, and the
    redundant condition is gone.
  - `computers/ComputerManagerService.kt`: an offline host is re-notified every fourth failed
    poll, and the OFFLINE write counts as a success for the TTL. **S12-15, Sprint 16:** fixed
    (#112), an owner choice. An OFFLINE poll no longer refreshes the TTL, so a host that stayed
    offline shows UNKNOWN after a re-open, and the Library hears OFFLINE once. ONLINE is still
    told at every poll, by design.
  - `computers/ComputerManagerService.kt`: `addComputerBlocking` adds a preset-ONLINE computer
    without a uuid, so the next `addTuple` hits an NPE. **S12-16, Sprint 16:** fixed (#112). A host
    is added when a poll answered, and a host without a uuid is left out of the list.
  - `computers/ComputerManagerService.kt`: `startPolling` without discovery throws after it has
    already changed its state. `invalidateStateForComputer` blocks for the length of an
    in-flight poll. **S12-17, Sprint 16:** fixed (#112). `startPolling` reads the discovery binder
    before it changes anything, and still throws `IllegalStateException` without it. The wait of
    `invalidateStateForComputer` stays.
  - `computers/ComputerManagerService.kt`: the mDNS `notifyComputerAdded` polls on the agent's
    single executor. **S12-18, Sprint 16:** fixed (#112). The add runs on an executor of the
    service, so the agent's thread never waits for a poll.
  - `computers/ComputerManagerService.kt` (low): calling `ApplistPoller.start()` twice orphans
    the first thread. `lastSuccessfulPollMs` is read under a different lock than the one it is
    written under. **S12-19, Sprint 16:** fixed (#112). A second `start` does nothing, and the
    field is `@Volatile`.
  - `computers/ComputerManagerService.kt`: `ReachabilityTuple` is dead code. The conversion kept
    it. **S12-20, Sprint 16:** deleted (#112).
- **(c) For SecOps (Sprint 19).** The security observations of the conversion are listed
  under [Sprint 19](#sprint-19-secops), one line each, with their files.
- **(d) From the Sprint 12 device round (2026-10-23).**
  - The bridged upstream log lines (`Borealis.UPSTREAM`, from `LimeLog`) carry host names
    and IP addresses in clear, as the inherited code always did. This is not a regression.
    The owner decided on 2026-10-24: host names stay, and public and overlay addresses are
    masked in Sprint 19 (see Sprint 19). See
    [device-validation section 17](development/device-validation.md#17-results-sprint-12), P2.
  - Optional feature: send `continuousAudio=1` in `/launch`. Merged into the "Audio runs" entry
    of item (d) of the Sprint 14 block, which moved to [Sprint 17](#sprint-17-general-fixes) (owner, 2026-10-28).
    Sprint 17a measured it on 2026-11-02 and turned it off: it made the audio runs worse, so Borealis
    does not send it. Sprint 18a deleted the unused field and its query.

From the Sprint 13 conversion (2026-10-25). Item (a) is scheduled for
[Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input), item (b) for
[Sprint 16](#sprint-16-fixes-of-the-converted-code), the open entries of item (c) for
[Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling) and item (d) for
[Sprint 17](#sprint-17-general-fixes) (owner, 2026-10-28). None of the bugs was fixed by the
conversion: it keeps behaviour (ADR 0059, rule 10). [Sprint 16](#sprint-16-fixes-of-the-converted-code)
took item (b), and each of its entries now ends with its triage id and what Sprint 16 did. Paths are under
`apps/android/app/src/main/kotlin/com/limelight/binding/input/`, unless an item says otherwise.

- **(a) Refactor the converted code.** The 65 places marked `(Sprint 13 backlog)` sit in 22
  files. 64 of them are next to a suppression annotation. The one in `driver/AbstractController.kt`
  marks the never-assigned `supportedButtonFlags`, which is a bug (see (b)). Most suppress
  structural rules (`ReturnCount`, `LongMethod`, `ComplexCondition`, `CyclomaticComplexMethod`,
  `TooManyFunctions`, `LoopWithTooManyJumpStatements`, `LongParameterList`, `NestedBlockDepth`
  and `LargeClass`). Some suppress `PrintStackTrace`, where the Java wrote to stderr, and seven
  suppress `DEPRECATION`. A few suppress `TooGenericExceptionCaught`, `UnusedPrivateProperty`,
  `ObjectLiteralToLambda` or `AbstractClassCanBeConcreteClass`. Ten of the marked places carry
  an Android lint suppression instead: `@SuppressLint("ViewConstructor")` on the seven
  on-screen controller views, `@SuppressLint("InlinedApi")` on two declarations (one in
  `ControllerHandler.kt`, one in `KeyboardTranslator.kt`) and
  `@SuppressLint("UnspecifiedRegisterReceiverFlag")` on the receiver of `UsbDriverService.kt`.
  A third `InlinedApi`, on the button map of `ControllerHandler.kt` (`ANDROID_TO_LI_BUTTON_MAP`,
  line 3866), has no marker. By file, with the count:
  - `ControllerHandler.kt`: 28 (three of its markers wrap over two lines)
  - `KeyboardTranslator.kt`: 1
  - `capture/AndroidNativePointerCaptureProvider.kt`: 2
  - `capture/InputCaptureProvider.kt`: 1
  - `driver/AbstractController.kt`: 1
  - `driver/AbstractXboxController.kt`: 2
  - `driver/UsbDriverListener.kt`: 1
  - `driver/UsbDriverService.kt`: 6
  - `driver/Xbox360Controller.kt`: 1
  - `driver/Xbox360WirelessDongle.kt`: 2
  - `driver/XboxOneController.kt`: 3
  - `touch/AbsoluteTouchContext.kt`: 1
  - `touch/RelativeTouchContext.kt`: 1
  - `virtual_controller/AnalogStick.kt`: 2
  - `virtual_controller/DigitalButton.kt`: 2
  - `virtual_controller/DigitalPad.kt`: 2
  - `virtual_controller/LeftAnalogStick.kt`: 1
  - `virtual_controller/LeftTrigger.kt`: 1
  - `virtual_controller/RightAnalogStick.kt`: 1
  - `virtual_controller/RightTrigger.kt`: 1
  - `virtual_controller/VirtualControllerConfigurationLoader.kt`: 4
  - `virtual_controller/VirtualControllerElement.kt`: 1

  That is 65 places in 22 files. Sprint 16 recount, at `5c364487c`: 63 places in 21 files. The
  marker of `driver/AbstractController.kt` went with the U1 fix, and `virtual_controller/DigitalButton.kt`
  has 1 after the O8 deletion. Wave 2 removed the `UnusedPrivateProperty` place of
  `ControllerHandler.kt` with C5, which leaves 62 places (27 in `ControllerHandler.kt`) at
  `4e1985c6f`.
- **(b) Bugs and oddities found during the conversion, by area.** Each one was kept as it was. In
  Sprint 16, 44 are fixed, 5 are recorded with no change, U10 is closed, and K6, C4 and C18 are
  moved. The batches are #109 (keyboard, capture, touch and the on-screen controller) and #108
  (the USB drivers and `ControllerHandler`).
  - **Keyboard and capture** (`KeyboardTranslator.kt`, `capture/`):
    - A negative key code for a device with a layout throws `ArrayIndexOutOfBoundsException` in
      `translate` and `hasNormalizedMapping`: only the upper bound is checked. **K1, Sprint 16:**
      fixed (#109). A negative key code is ignored.
    - A key code above `KeyEvent.getMaxKeyCode()` from a device crashes the `KeyboardMapping`
      constructor. **K2, Sprint 16:** fixed (#109). A layout place outside the key code range is
      left out of the mapping.
    - The delayed pointer-capture request (500 ms) checks for a capture device when it fires,
      not whether capture is still on. `disableCapture()` within those 500 ms still ends with
      `requestPointerCapture()`. **K3, Sprint 16:** fixed (#109). The delayed request is dropped
      when capture ended or the cursor is shown.
    - `hideCursor()` and `showCursor()` register and unregister the device listener
      unconditionally. `showCursor()` releases a capture that was never requested (harmless).
      **K4, Sprint 16:** fixed (#109). The listener is registered once, and only what was hidden
      is released.
    - `InputCaptureManager` logs "Android O+ native mouse capture", though there is one provider.
      **K5, Sprint 16:** fixed (#109). The line reads "Using the native pointer capture".
    - The Windows `VK_*` codes are duplicated in `borealis/stream/.../KeyboardLayout.kt`. **K6,
      Sprint 16:** moved to [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input).
      **Sprint 18a:** done (BORE-70). One set of 23 codes lives in `keys/VirtualKeys.kt`, and the
      keyboard and the shortcuts read them from there.
  - **Touch** (`touch/`):
    - `RelativeTouchContext`: the release runnables of the middle, X1 and X2 buttons are
      unreachable, because `getMouseButtonIndex` gives only left or right. **T1, Sprint 16:**
      deleted (#109).
    - A view of width or height 0 gives an infinite scale factor, so a delta becomes -1. **T2,
      Sprint 16:** fixed (#109). The trackpad sends no move or scroll while the view has no size.
    - In a two-finger scroll, an x-only move sends `sendMouseHighResScroll(0)`. **T3, Sprint 16:**
      fixed (#109). A zero scroll is not sent.
    - `AbsoluteTouchContext.lastTouchLocationX` is written and never read. **T4, Sprint 16:**
      deleted (#109).
    - A first tap within 250 ms of time 0 near (0,0) skips the reposition (unreachable with uptime).
      **T5, Sprint 16:** fixed (#109). A first tap has no double-tap window.
  - **USB drivers** (`driver/`):
    - `AbstractController.supportedButtonFlags` is never assigned, so a USB pad's arrival reports
      0 supported buttons to the host. **U1, Sprint 16:** fixed (#108). The Xbox drivers set the
      buttons they support.
    - An Xbox One pad shows Guide pressed in its first reports, until a 0x07 report. **U2,
      Sprint 16:** fixed (#108) by the change of U1, with the owner's OK (2026-10-30): the
      constructor had set the all-buttons mask on the live button flags, so a pad now starts with
      no button down. The triage had listed U2 as intended.
    - `stop()` sends `rumble(0, 0)`, which keeps the Xbox One trigger motors running. A host of
      LuminalShine 26.10.0 or later can send trigger rumble (control message 0x5500, from the VHF
      backend; [contract, section 12](host-contract/luminalshine.md#12-control-stream)), so
      this path can run now. The VHF round of 2026-10-28 did not test trigger rumble. **U3,
      Sprint 16:** fixed (#108), an owner choice. The trigger motors are zeroed when the driver
      stops and at stream end (`ControllerHandler.stop()`). The triage found that only GIP pads (Xbox
      One and Series) have trigger motors: the owner's 8BitDo `2DC8:310B` uses the Xbox 360 driver,
      whose `rumbleTriggers` does nothing.
    - Races: `stopped` is not volatile, and `controllers` is not synchronized while `stop()` on
      the input thread re-enters `deviceRemoved`. A `ConcurrentModificationException` or a
      skipped entry is possible. **U4, Sprint 16:** fixed (#108). The stop flag is volatile and
      flips with `compareAndSet`, the controllers are a copy-on-write list, and the stop works on
      a snapshot.
    - An attach broadcast with no device throws a `NullPointerException` after 1 s on the main
      looper; a permission broadcast with no device throws at once. **U5, Sprint 16:** fixed
      (#108). Both are ignored with a log.
    - `Xbox360WirelessDongle.start()` always returns false, so its `stop`, `rumble` and
      `rumbleTriggers` never run, and the `else` of the claim chain is unreachable. **U6,
      Sprint 16:** the dead `else` is deleted (#108); the dongle is the last branch, and its
      `start()` still returns false.
    - Y axes: `~raw / 32767f` gives about -1.00003 at the extreme. The Xbox One triggers are not
      clamped: values above 1023 or negative pass through. **U7, Sprint 16:** the triggers are
      clamped to 0 and 1 in the driver (#108). The Y axis is recorded with no change: the triage
      found that it gives no packet out of range.
    - A blocked `bulkTransfer` ignores `interrupt()`, so after `stop()` the input thread lingers
      up to the 3 s timeout. **U8, Sprint 16:** recorded, no change (#108). Not a defect: `stop()`
      never waits for the thread, and a read is bounded by the 3 s timeout.
    - `onCreate`, `onDestroy` and `onReceive` of the service do not call `super`. **U9,
      Sprint 16:** fixed (#108). `onCreate` and `onDestroy` call `super`; `onReceive` has none to
      call.
    - The Kotlin reads `listener` once where the Java read it twice. The review accepted this:
      a race that threw on the input thread no longer throws. **U10, Sprint 16:** closed. The
      Kotlin is the fixed form.
  - **On-screen controller** (`virtual_controller/`):
    - The Y button's flag `0x8000` is sign-extended from a `short` into `reportOscState(int)`,
      so the packet carries `0xFFFF8000`. This is latent: `moonlight-common-c` masks negative
      button flags with `0xFFFF` (`core/third_party/moonlight-common-c/src/InputStream.c`, lines
      1012 to 1021). **O1, Sprint 16:** fixed (#109). Y reaches the handler as `0x8000`.
    - A finger exactly above or below the stick's centre gets the opposite angle. One pixel off
      is right. **O2, Sprint 16:** fixed (#109).
    - The first stick touch within 350 ms of time 0 is a double click. **O3, Sprint 16:** fixed
      (#109). The first press is a click.
    - A stick whose way is 0 pixels gives NaN (0/0), sent as `(short)NaN = 0`. **O4, Sprint 16:**
      fixed (#109). It sends no movement.
    - MOVE or UP with no DOWN inside the stick's circle sends revoke and a movement of (0,0). **O5,
      Sprint 16:** fixed (#109). A stick that was not pressed says nothing.
    - The right-down line of the pad starts 5 px further out than the other lines. **O6,
      Sprint 16:** fixed (#109). It starts at the same margin.
    - A second finger is answered true even when the element refuses it. **O7, Sprint 16:**
      recorded, no change: the second finger is consumed on purpose.
    - The icon branch of `DigitalButton` is unreachable: `setIcon` is always -1. **O8, Sprint 16:**
      deleted (#109).
    - A corrupt saved-layout entry applies its earlier numbers before the `JSONException`. **O9,
      Sprint 16:** fixed (#109). The entry's four numbers are read before the element moves.
    - `keyLong` is always 0 in `createDigitalButton`, so a long click only resends the same state.
      **O10, Sprint 16:** the inert long-click path is removed (#109), an owner choice. A held
      button sends its press and three resends, and nothing at 3 s.
    - `createDefaultLayout` reads and writes the default preferences on every call. **O11,
      Sprint 16:** fixed (#109). The layout is built from a configuration that the caller reads
      once per build. `refreshLayout` still reads the preferences at each rebuild (see
      [Sprint 17](#sprint-17-general-fixes), Input).
  - **ControllerHandler** (events, devices and feedback):
    - Combining: `x |= maxByMagnitude(x, v)` can send bits of two pads on one controller number.
      Ties take the later pad. **C1, Sprint 16:** recorded, no change: the combining is intended.
    - `handleSetMotionEventState` stops after the first pad with a matching controller number
      that has a sensor manager (a matching pad without one is skipped with `continue`). So when
      two pads on one number both have a sensor manager, only the first gets the state. **C2,
      Sprint 16:** fixed (#108). Every pad on the number gets the state, and one pad of a number
      reports each motion type to the host (a choice of the batch's review).
    - `handleRumbleTriggers` passes a possibly null `vibratorManager` to `rumbleQuadVibrators`.
      A host of LuminalShine 26.10.0 or later (VHF backend) can send trigger rumble now, so
      this path can run. The VHF round of 2026-10-28 did not test trigger rumble. **C3,
      Sprint 16:** fixed (#108) with `?.let`. The triage found no null path today: a pad is marked
      quad only with a manager.
    - The controller-input fusing block is written out three times (about lines 1479 to 1514 of
      the Java). **C4, Sprint 16:** moved to [Sprint 18a](#sprint-18a-refactor-of-the-converted-code-network-host-and-input).
      **Sprint 18a:** done (BORE-65). The block is `fuse` and `fuseIfOnNumber`; the rule that decides
      whether two pads are fused is still written twice, a note for
      [Sprint 18d](#sprint-18d-splitting-the-large-converted-classes).
    - The `gestures` constructor property is stored and never read. **C5, Sprint 16:** deleted in
      wave 2 (#108), with its argument at the `Game` call site and in the test rigs.
    - `(byte)(lt * 0xFF)` turns negative above 0.5; `(short)(x * 0x7FFE)` wraps past plus or
      minus 1. **C6, Sprint 16:** fixed (#108). Triggers compare as unsigned bytes, and stick and
      trigger values past 1 are held at the limit.
    - The held-time `(int)` cast: a hold of 2^32 + 10 ms looks like 10 ms. A hold of 2^31 ms or
      more makes the sleep negative, and `handleButtonUp` throws `IllegalArgumentException`.
      **C7, Sprint 16:** fixed (#108). The wait is worked out in long arithmetic and held to 0 to
      25 ms.
    - An unknown paddle scan code makes the whole handler return false: no packet, and no
      emulation checks. **C8, Sprint 16:** fixed (#108). The unknown paddle is ignored and the
      event goes on.
    - The raw D-pad codes 704 to 707 are tried first, so 0x2c3 is Down on a pad with paddles.
      **C9, Sprint 16:** recorded, no change. The defect it describes does not exist: 707 is not a
      paddle code.
    - A zero-width touchpad range divides by zero and sends NaN coordinates. **C10, Sprint 16:**
      fixed (#108). The coordinate is 0.
    - A key up for a button that is not down still sends a packet, and key repeats resend.
      **C11, Sprint 16:** fixed (#108). A key event that changes nothing sends no packet.
    - `onInputDeviceChanged` forgets the held buttons and turns the gamepad mouse off for that
      device. **C12, Sprint 16:** fixed (#108). A device change keeps the held buttons, the
      triggers, the gamepad mouse and the button timings of the pad.
    - Removing a pad that shares controller 0 zeroes it for the pad that is left. **C13,
      Sprint 16:** fixed (#108). The pad that is left keeps the number, and the host gets what
      that pad holds.
    - The 17th pad shares controller 0 without reserving it. The mask is `1 << count` and wraps
      at 16. **C14, Sprint 16:** fixed (#108). A pad past the sixteenth number gets none and is not
      reported.
    - `isExternal` matches `gpio`, `joy_key` and `keypad` case-sensitively; the other names are not.
      **C15, Sprint 16:** fixed (#108). The match ignores the case.
    - A Shield comment says small stick deadzones, but the code only sets `searchIsMode` and
      `hasMode`. **C16, Sprint 16:** fixed (#108). The comment says what the code does.
    - ADT-1 and ASUS set the trigger deadzone with no trigger axes. ADT-1 forces `hasSelect` and
      `hasMode`; Thrustmaster Score A forces `hasMode = false`; the Xbox One S firmware check
      tests only gas. **C17, Sprint 16:** recorded, no change: these device fix-ups are intended.
      The triage corrected the entry: ADT-1 sets `hasSelect = true` and `hasMode = false`.
    - Any non-PlayStation pad with a sensor manager is reported as UNKNOWN, shows a toast and
      gets clickpad emulation. **C18, Sprint 16:** moved to the open owner decision under Pads in
      [Sprint 17](#sprint-17-general-fixes).
    - Sensors: a first all-zero reading is dropped as a repeat; a negative rate gives a negative
      period; a second pad on the same number gets no sensor registration; `destroy()` leaves the
      listeners set, so a later `disableSensors()` sends a stationary gyro event. **C19,
      Sprint 16:** fixed (#108). The first reading is never a repeat; the report rate is read as
      an unsigned 16-bit value and capped at 200, so it is never negative; `destroy()` clears the
      listeners. The second pad is C2, fixed there.
    - Battery: the percentage goes through a float and a truncating byte (53 becomes 52, 59
      becomes 58; out of range wraps). A host of LuminalShine 26.10.0 or later accepts a battery
      state for a DualShock 4, a DualSense or a Switch Pro Controller
      ([contract, section 13](host-contract/luminalshine.md#13-input)), so a value can reach a
      game now. Android showed no battery for either pad in the VHF round of 2026-10-28, so
      the path did not run. `LI_BATTERY_STATE_NOT_PRESENT` is never used, and an
      unknown status is retried at every poll. **C20, Sprint 16:** fixed (#108). The percentage is
      rounded and kept in 0 to 100. From Android 12, a pad that claimed a battery in its arrival
      and has none tells the host so once, unless another pad that claims a battery shares its
      number.
      The retry of an unknown status was not reproduced: the triage found that it is not retried.
    - Rumble: small motors truncate to an amplitude of 0 and cancel the vibration.
      `sceManager.rumble` gets sign-extended shorts (0xC000 arrives as -16384), which is probably
      a bug. A USB pad that sent no input answers to controller 0. **C21, Sprint 16:** fixed (#108).
      A motor that is not zero keeps an amplitude of at least 1, and only a real zero cancels; the
      SHIELD service gets the motor values unsigned; rumble reaches only the pads that have a
      controller number.
- **(c) Test and tooling items.**
  - **Done in Sprint 14 (`s14-format`, merge `728aae024`).** Spotless (ktfmt) covered
    `borealis/**` and `build-logic/**`, tests included. Of `:app`, only `app/src/main/kotlin`
    was formatted, so `app/src/test` was not. Detekt covers the tests. Spotless now formats
    `app/src/test` and `app/src/androidTest` too.
  - **Done in Sprint 14 (`s14-format`, merge `728aae024`).** `.gitattributes` marked
    `apps/android/**` as `-text`, so the Borealis Kotlin under `app/src` mixed CRLF and LF line
    endings. `apps/android/app/src/**/*.kt` is now `text eol=lf`.
  - **Done in Sprint 14 (`s14-tests-app`, merge `0e709993e`).** Test helpers repeated across the
    Sprint 13 test packages (rigs, `MoonBridge` shadows and the `ANDROID_xx` constants). They are
    folded: the `MoonBridge` shadows went from 7 to 2, and the shared `testing/` package holds
    the API level constants, the `LimeLog` capture, the pad-context injection, the coroutine
    helpers and the rule that closes what a test owns.
  - **Done in Sprint 14 (`s14-tests-app`, merge `0e709993e`).** About 300 idle
    `HandlerThread("ControllerHandler")` threads stayed alive in the test JVM, because tests
    rarely called `destroy()`. The tests destroy the handlers they start: the probe found 705
    idle threads among 777 at the end of the `:app` suite, and finds none now.
  - One wall-clock test: `ButtonTimingCharacterizationTest` compares real sleep times with a
    25 ms threshold. It failed in two runs of the phase review, because on Windows a 1 ms sleep
    can take a whole 15.6 ms timer tick. The phase fixes loosened it, and the `waited` test pins
    the same threshold without the clock. **Done in Sprint 18b-1 (BORE-109).**
  - Robolectric caches its sandboxes up to a limit (3 times the supported SDK levels, 42 in
    Robolectric 4.17) and evicts the least recently used one. Each distinct
    `@Config(shadows = ...)` set and SDK level needs a sandbox. The phase review counted 32
    distinct sandboxes at `895d0419a`, and the `:app` test heap peaked at 1.17 GB of its 2 GB
    then (the heap was 2 GB from Sprint 13 until BORE-161 raised it to 3 GB in Sprint 18b-2). **Done in Sprint 18b-1 (BORE-119).**
- **(d) Found in the Sprint 13 device round (2026-10-26), on the S22.** None is a Sprint 13
  regression. The results are in
  [device-validation section 18](development/device-validation.md#18-results-sprint-13).
  The four entries (the trackpad drag, direct touch, Alt+Tab, and the Ultimate 2 with Home held)
  moved to [Sprint 17](#sprint-17-general-fixes), under Input (owner, 2026-10-28).

From the Sprint 14 conversion (2026-10-27). The owner decided on 2026-10-27 that the defects
of item (b) are fixed after Sprint 14. On 2026-10-28 the owner scheduled item (a) for
[Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling), [18c](#sprint-18c-the-behaviour-bound-places-of-the-converted-code)
and [18d](#sprint-18d-splitting-the-large-converted-classes), item (b) for
[Sprint 16](#sprint-16-fixes-of-the-converted-code), item (c) for
[Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling) and item (d) for Sprints 17
and 19, as item (d) says. None of the defects was fixed by the conversion: it keeps behaviour (ADR
0059, rule 10), and each one was kept as it was and pinned by a test that passes on the Java and on
the Kotlin, so a fix changes that test on purpose. [Sprint 16](#sprint-16-fixes-of-the-converted-code)
took item (b): 37 are fixed, G-M5 and R2 are closed, and A8 and B3 are moved. Each entry now ends
with its triage id and what Sprint 16 did. The batches are #110 (the stream activity, the audio
renderer and `MoonBridge`, with G-S2 and B1 in wave 2), #113 (video and the JNI callbacks) and #109
(G-M7). Paths are under
`apps/android/app/src/main/kotlin/com/limelight/`, unless an item says otherwise. A pinning test is
named by its class and its test. The tests are under `apps/android/app/src/test/kotlin/`: in
`io/github/magalz/borealis/stream/game/` for `Game` (the folders `keys/`, `motion/` and `session/`,
and the files of the folder itself), in `com/limelight/binding/video/` for the renderer and
`MediaCodecHelper`, in `com/limelight/binding/audio/` and in `com/limelight/nvstream/jni/`. Where no
test is named, none pins the item.

- **(a) Refactor the converted code.** Sprint 18b-2 cleared it: no `(Sprint 14 backlog)` marker is left at
  `d44b4292e`, and each place was refactored or relabeled for 18c or 18d under the marker rule. The 52 places
  marked `(Sprint 14 backlog)` each sit next
  to a suppression annotation, so the converted code keeps the shape of the inherited Java
  (ADR 0059, rule 6). Most suppress structural rules (`CyclomaticComplexMethod`, `LongMethod`,
  `ReturnCount`, `NestedBlockDepth`, `ComplexCondition`, `LoopWithTooManyJumpStatements`,
  `LongParameterList`, `LargeClass` and `TooManyFunctions`). Some suppress `PrintStackTrace`,
  where the Java wrote to stderr, and `TooGenericExceptionCaught`. Four suppress
  `ForbiddenComment`, for the inherited TODOs. One place each suppresses `FunctionNaming`,
  `UnusedPrivateFunction` (the parked touch path), `SwallowedException`,
  `AbstractClassCanBeInterface`, and `ThrowsCount` with `TooGenericExceptionThrown`. A few carry a
  compiler warning (`DEPRECATION`, `OVERRIDE_DEPRECATION` and
  `PLATFORM_CLASS_MAPPED_TO_KOTLIN`) or an Android lint suppression
  (`SourceLockedOrientationActivity`, `InlinedApi` and `ClickableViewAccessibility`). By file,
  with the count:
  - `Game.kt`: 17
  - `binding/video/MediaCodecDecoderRenderer.kt`: 13
  - `binding/video/MediaCodecHelper.kt`: 12
  - `nvstream/jni/MoonBridge.kt`: 8
  - `binding/audio/AndroidAudioRenderer.kt`: 1
  - `nvstream/av/video/VideoDecoderRenderer.kt`: 1

  That is 52 places in 6 files. Sprint 16 recount, at `5c364487c`: 51 places in 6 files, with 11 in
  `binding/video/MediaCodecHelper.kt` after the H6 fix. Also:
  - `Game.setMetaKeyCaptureState` has no caller outside `Game` (the tests reach it through the
    grab), so it could be private.
  - The `@SuppressLint("InlinedApi")` on `hideSystemUi` is probably not needed, because `minSdk`
    is 28.
  - Six helpers of `Game` were `private static` in the Java and are private instance methods now
    (`normalizeValueInRange`, `getPressureOrDistance`, `getRotationDegrees`, `polarToCartesian`,
    `cartesianToR` and `convertToolTypeToStylusToolType`). They use no state of `Game`.
  - `VideoDecoderRenderer` could become an interface (its `AbstractClassCanBeInterface`
    suppression). `MediaCodecDecoderRenderer` extends it and calls its constructor, so the two
    change together.
  - `MediaCodecHelper.getAdrenoVersionString` keeps `trim { it <= ' ' }`, which a lint hint
    (`TrimLambda`) would replace. The Java `trim()` removes every character up to the space, not
    only whitespace, so the lambda keeps the behaviour.
  - `SettingsRepository.setNow` (`borealis/settings`) has no caller outside the tests. The owner
    decides whether it goes.
  - No Java is left, so the Java-facing annotations that converted classes kept for Java callers
    (`@JvmStatic`, `@JvmField`, `@JvmOverloads` and `@Throws`) are not needed for them any more.
    At `a74266ec1` the app Kotlin holds 151, 205, 2 and 61 of them, `MoonBridge.kt` 57 `@JvmStatic`
    and 5 `@JvmField`. Dropping one is not mechanical:
    - The C code calls only static methods of `MoonBridge`, by name and descriptor
      (`GetStaticMethodID` in `callbacks.c` and `borealis_log.c`; it looks up no field), and the
      natives are `@JvmStatic external fun`. Keep those.
    - `MoonBridgeStaticInitializerTest` reads the `AUDIO_CONFIGURATION_*` fields, and
      `channelCount` and `channelMask`, by name, so they keep `@JvmField`.
    - Five reflection tests pin the Java-visible API: `InputJavaVisibleApiTest`,
      `ComputerStoreJavaVisibleApiTest`, `JavaVisibleApiTest` (crypto), `NvHttpJavaApiTest` and
      `SupportJavaVisibleApiTest`. A commit that drops an annotation changes or removes the
      matching test in the same commit.
    - Other tests use reflection too (`ControllerHandlerRig` and `OscRig`).
- **(b) Bugs and oddities found during the conversion, by area.** Each one was kept as it was.
  - **Keys** (`Game.kt`):
    - `onWindowFocusChanged` clears `modifierFlags` but not `specialKeyCode` and
      `waitingForAllModifiersUp`. After a focus change the next key can quit, toggle the grab or
      toggle the cursor. A real defect, low. Fix: reset both. Pinned by `GameSpecialKeysTest`, "a
      chord that waits is done by the next key when the focus change forgot the modifiers".
      **G-K1, Sprint 16:** fixed (#110). A focus change drops the chord that waits.
    - A code point above U+FFFF from a hardware keyboard is narrowed to 16 bits (U+1F600 arrives
      as U+F600). Latent, very low. Pinned by `GameKeySendTest`, "a character is sent as UTF-8
      text, and one outside the basic plane loses its high bits". **G-K2, Sprint 16:** fixed
      (#110). The character is sent whole.
    - The key ups of a chord that waits for the modifiers go through to the host, which sees the
      key up of a key whose key down it never saw. Pinned by `GameSpecialKeysTest`, "while the
      chord waits for the modifiers, the keys down are eaten and the keys up go through". **G-K3,
      Sprint 16:** fixed (#110). The ups of the keys that the chord ate are eaten too, and the
      chord forgets them when the stream menu takes the input. The key that arms the chord is
      still open (see [Sprint 17](#sprint-17-general-fixes), Input).
  - **Motion** (`Game.kt`):
    - `ACTION_CANCEL` from a mouse or a stylus sends a pen `CANCEL_ALL` and returns before the
      buttons and `lastButtonState`. Pinned by `PenEventsTest`, "a cancel of a mouse is a pen
      cancel too, whatever the tool". **G-M1, Sprint 16:** fixed (#110). The cancel releases the
      mouse buttons.
    - Grouped buttons press the shared host button again at every change: releasing one while
      the other is down sends a press. Pinned by `MouseButtonsTest`, "two buttons of a group
      share the host button, which is pressed again at every change". **G-M2, Sprint 16:** fixed
      (#110). The host button changes only when the group does.
    - On Samsung DeX, `ACTION_DOWN` adds the primary button, so a right click is left plus
      right. Pinned by `MouseButtonsTest`, "the DeX touchpad right click comes with the left
      button that it did not send". **G-M3, Sprint 16:** fixed (#110). The right click no longer
      adds a left click.
    - A mouse event that reaches the activity itself (`onGenericMotionEvent`) has no view, so
      the position is not sent, and the buttons still are. Pinned by `MouseMovementTest`, "the
      activity itself has no view and does not place the pointer" (the position) and "the
      activity itself still sends the buttons". **G-M4, Sprint 16:** fixed (#110). The pointer is
      placed for such an event too.
    - `controllerHandler.handleMotionEvent` always answers true, so the `return false` after it
      in `handleMotionEvent` is dead. Pinned for a known pad by `MotionGateTest`, "a joystick
      source goes to the controller handler, which sends the stick to the host". **G-M5,
      Sprint 16:** closed. The `return false` is reachable for other sources.
    - `getStreamViewRelativeNormalizedXY` divides by the width and the height of the stream view
      without a guard. No test pins it. **G-M6, Sprint 16:** fixed (#110). No pen or touch event
      is sent while the stream view has no size (the touch path is parked, so only the pen half
      acts today).
    - On the trackpad, a tap of two fingers presses the right button only when the second finger
      lifts first, and it does so at that lift. When the first finger lifts first, nothing is
      sent. Pinned by `FingerTouchTest`, "when the second of two fingers lifts, the first goes on
      moving the pointer from where it was" and "when the first of two fingers lifts, the second
      takes its place as the finger that moves". **G-M7, Sprint 16:** fixed (#109), an owner
      choice: a two-finger tap is one right click whichever finger lifts first. The triage found
      that the tap lives in `RelativeTouchContext`, not in `Game`. Its gaps are in
      [Sprint 17](#sprint-17-general-fixes), Input.
  - **Session** (`Game.kt`):
    - `onUsbPermissionPromptCompleted` can arrive without a matching starting call:
      `UsbDriverService.kt` calls its listener with `?.`, so `Game` can get a completed call for
      a prompt whose starting call reached no listener. `suppressPipRefCount` then goes to -1,
      and the auto-enter of picture-in-picture stays off until a dialog opens. Fix: clamp it at
      0. Pinned by `GameUsbServiceTest`, "a dialog that closes without having opened leaves the
      count below zero". **G-S1, Sprint 16:** fixed (#110). The count stays at 0.
    - Leaving before the connection starts skips the end of the audit session and `conn.stop`,
      and delays the stop of the controller handler, because `stopConnection` acts only when
      `connected` (the `connecting` flag was removed as never true). `onDestroy` still stops the
      controller handler, so for it this is a delay, not a leak. The effect on a device is not
      checked.
      Pinned by `GameStopTest`, "onStop leaves the controller handler of a stream that never
      connected to onDestroy" and "onStop leaves the native library alone when no connection
      started". **G-S2, Sprint 16:** fixed in wave 2 (#110). Leaving before the connection starts
      stops the controller handler and the connection. A `connectionStarted` that arrives after the
      stop does nothing, so it opens no audit session. A stage that fails after the stop is not
      reported: `Game.stageFailed` returns at once, so a Disconnect from the Starting screen no
      longer waits for the connectivity test. The audit session is not ended on that path, a
      decision accepted at the merge (2026-10-31): no session of the activity can be open there,
      because `connected` and the start of the audit session happen together, and the audit session
      is process-wide. With
      it, `NvConnection.stop()` makes the native calls (`interruptConnection`, `stopConnection` and
      `cleanupBridge`) only for a bridge that its own connection set up, and a failed native start
      runs `cleanupBridge` itself. A GFE start cancelled before its first `/launch` sends none; a
      LuminalShine host was already covered by the retry runner, which keeps its
      `launch_attempt` audit line with the result `cancelled`.
  - **Renderer** (`binding/video/`):
    - `stop()` and `cleanup()` throw a `NullPointerException` before `start()` and `setup`
      (`stop()` first tells the decoder to stop). Pinned by `RendererLifecycleTest`, "stop before
      start fails with a null pointer after it has told the decoder to stop" and "cleanup before
      setup fails with a null pointer". **R1, Sprint 16:** fixed (#113). Both do nothing before
      `start()` and `setup`.
    - `getPreferredColorSpace` is a constant (Rec. 709). Pinned by `RendererCapabilitiesTest`,
      "the preferred colour space is Rec 709". **R2, Sprint 16:** closed. The Rec. 601 branch
      needs an SDK below O, under the `minSdk` of 28.
    - The wait of the codec recovery has no check for `stopping`. The comment in the code says
      why: a thread that gives up in a half-quiesced state leaves the others asleep. The wait
      ends when the recovery is done, when `prepareForStop` cancels it or when the thread is
      interrupted, so the risk is a recovery whose other threads never come, with no stop
      (a deadlock). The closest pin is `RendererThreadsTest`, "a thread that is interrupted while
      it waits for the others gives up the recovery", which covers the interrupt path only.
      **R3, Sprint 16:** fixed (#113). The triage found the trigger of the hang: a recovery step
      that throws skipped the wake-up, so the other threads waited until a stop. Now the waiting
      threads wake and the renderer stops (`stopping` stays true, so a woken thread does not touch
      the released decoder). The crash of an `IllegalStateException` is reported before the throw,
      as before; another exception that escapes (a null pointer, a `CryptoException` or a wrapped
      `IOException`) is not reported that way, and stays a loud uncaught failure.
    - `VideoStats.add` takes a minimum host latency of 0 when the newer window has none. Pinned
      by `RendererStatsTest`, "the lowest host latency reads zero when the newer window has none".
      **R4, Sprint 16:** fixed (#113). A window without host latency does not lower the lowest.
    - `replaySps` always writes profile 100 (High), and `needsBaselineSpsHack` is cleared before
      the replay. Pinned by `RendererSubmitH264Test`, "the replay after the baseline hack says
      High profile whatever the stream said" and "the baseline hack is used once". **R5,
      Sprint 16:** fixed (#113). The replay says the profile of the stream, and a failed replay is
      tried again at the next IDR frame.
    - `replaySps` calls `fetchNextInputBuffer()` and ignores its result. The call finds the
      buffer that the queue call before it already fetched, so it does nothing. The owner
      removed its failure check on 2026-10-27 and kept the call. No test pins it. **R6,
      Sprint 16:** fixed (#113). The triage found that the call is not a no-op: the removed check
      is the check of the fetch result that 12.2 had. It is restored, so a failed fetch makes the
      replay answer false. The failing fetch is not reachable through the public API, as the entry
      said, so the new test calls `replaySps` by reflection.
    - `numFramesIn` counts a frame before the check for an oversize decode unit, so the crash
      text counts the frame that crashed. Pinned by `RendererCrashTest`, "the text lists the
      decoders, the formats, the device and the counters" (`Frames in-out: 1, 0`). **R7,
      Sprint 16:** fixed (#113). A frame is counted after it was found to fit.
    - `setHdrMode` before `setup` also marks a codec restart, before any codec exists. Only the
      format is pinned: `RendererHdrTest`, "HDR metadata set before setup goes into the format as
      a static info of 25 bytes". **R8, Sprint 16:** fixed (#113). A restart is marked only when a
      codec exists and the renderer is not stopping, and the HDR metadata and the decoder are
      `@Volatile`.
    - A frame number of 0 never flips the stats window, because the window start is set again
      while `lastFrameNumber` is 0. No test pins it (the tests start at 1). **R9, Sprint 16:**
      fixed (#113).
    - `RendererException.getMessage` can be null. Pinned by `RendererCrashTest`, "the exception
      has no message of its own, only its text". **R10, Sprint 16:** fixed (#113). The message is
      its text.
    - A redundant `else if (!e.isRecoverable)` in `handleDecoderException` follows
      `if (e.isRecoverable)`. It changes no behaviour, so no test pins it. **R11, Sprint 16:** it is
      a plain `else` now (#113).
  - **MediaCodecHelper** (`binding/video/`):
    - `initialize` sets `initialized` only at its end, so a retry after an exception adds the
      Amazon entries again. No test pins it. **H1, Sprint 16:** fixed (#113). A retry adds the
      lists once.
    - The Adreno pattern takes the last three digits of the renderer text, so "6400" gives 400
      (no test pins this), and an "Adreno" with no three-digit model counts as another GPU
      (pinned by `MediaCodecHelperInitializeTest`, "the Adreno model decides the Qualcomm HEVC
      decoders"). **H2, Sprint 16:** fixed (#113). The model is the whole number after "Adreno".
    - `findKnownSafeDecoder` asks for `getCapabilitiesForType` twice for a decoder in the first
      round (its own call, and `decoderSupportsAndroidRLowLatency`). No test pins it. **H3,
      Sprint 16:** fixed (#113). The capabilities are read once per round.
    - Two checks return before the check for `initialized`, so they answer before `initialize`
      where the others throw. Pinned by `MediaCodecHelperUninitializedTest`, "a decoder that
      answers without a list also answers before initialize" and "the decisions on a decoder
      throw before initialize unless they answer first". **H4, Sprint 16:** fixed (#113). Every
      public decision throws before `initialize`.
    - The "sw" checks are case sensitive. Pinned by `MediaCodecHelperCapabilityDecisionsTest`, "a
      decoder with sw in its name is never whitelisted for HEVC" (its row "the match is case
      sensitive"). **H5, Sprint 16:** fixed (#113). The check ignores the case.
    - The search for the required profile is skipped when `findKnownSafeDecoder` throws for a
      decoder: the search goes to the first decoder. Pinned by `MediaCodecHelperSelectionTest`,
      "a decoder that throws for its capabilities sends the search to the first decoder". **H6,
      Sprint 16:** fixed (#113). The decoder that throws is skipped, and the search goes on with
      the profile. A device whose only HEVC or AV1 decoder throws now gets none for that codec
      (see [Sprint 17](#sprint-17-general-fixes), Video and the stream screens).
  - **Audio** (`binding/audio/AndroidAudioRenderer.kt`):
    - A `release()` that throws keeps the track, and setup answers 0 with a track that never
      played. Pinned by `AudioRendererSetupCharacterizationTest`, "a track that cannot be
      released stays, and setup answers 0 without a track that played". **A1, Sprint 16:** fixed
      (#110). The failed track is dropped even when its release fails, and setup answers the
      failure.
    - A second setup leaks the first track. Pinned by `AudioRendererSetupCharacterizationTest`,
      "a second setup creates another track and leaves the first one alone". **A2, Sprint 16:**
      fixed (#110). A second setup releases the first track.
    - `getMinBufferSize` is asked even when both low latency attempts are skipped. Pinned by
      `AudioRendererSetupCharacterizationTest`, "a hardware rate that is not the rate of the
      stream skips both low latency attempts". **A3, Sprint 16:** fixed (#110). A skipped attempt
      does not ask.
    - A packet of no samples (`samplesPerFrame` 0) throws `ArithmeticException` in the second
      attempt. Pinned by `AudioRendererSetupCharacterizationTest`, "a packet of no samples makes
      the second attempt divide by zero". **A4, Sprint 16:** fixed (#110). Setup refuses it with an
      explicit error.
    - `cleanup` does not set the track to null, so a second cleanup is refused by the platform.
      Pinned by `AudioRendererPlaybackCharacterizationTest`, "cleanup keeps the released track,
      so a second cleanup is refused by the platform". **A5, Sprint 16:** fixed (#110), an owner
      choice. A second cleanup does nothing, and the release runs in a `finally`.
    - The pending duration is read twice when it is too long: once for the check and once for
      the log. Pinned by `AudioRendererPlaybackCharacterizationTest`, "40 milliseconds of pending
      audio drops the samples and logs the duration read again". **A6, Sprint 16:** fixed (#110).
      It is read once per packet.
    - `track` is not `@Volatile`, though the native threads of the audio stream use it. A
      memory-model matter, so no test pins it. **A7, Sprint 16:** fixed (#110), with the TDD
      exemption for memory visibility.
    - A comment on the 7.1 mask `0x18FC` still says that the constant is hardcoded for Lollipop.
      Only the value is pinned: `AudioRendererSetupCharacterizationTest`, "8 channels ask for the
      7 point 1 surround mask". **A8, Sprint 16:** moved to
      [Sprint 18b](#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling).
      **Done in Sprint 18b-2 (BORE-135).**
  - **MoonBridge** (`nvstream/jni/MoonBridge.kt` and `app/src/main/jni/moonlight-core/`):
    - `VIDEO_FORMAT_MASK_10BIT` is `0x2200` in Kotlin and `0xAA00` in `Limelight.h`, which also
      counts the 4:4:4 formats. It has no effect today, because the client never asks for them.
      Pinned by `MoonBridgeJniContractTest`, "the constants that Limelight h defines have the same
      value in MoonBridge" (this is its only difference) and "the 10-bit video mask of MoonBridge
      keeps the two 10-bit formats the client asks for". **B1, Sprint 16:** fixed in wave 2
      (#110), an owner choice. The mask is `0xAA00`, as in `Limelight.h`, and so is `MASK_10BIT`
      of `SessionAudit` (`borealis/host`). Nothing changes while the client never asks for 4:4:4.
    - `AudioConfiguration.equals` compares `toInt()`, so `AudioConfiguration(0x100, 0)` equals
      `AudioConfiguration(0, 1)`. Pinned by `AudioConfigurationTest`, "equality is decided by the
      packed int, not by the two fields". **B2, Sprint 16:** fixed (#110). Two configurations are
      equal when their channel count and mask are. `hashCode` still uses the packed int, which
      keeps the contract.
    - `simplejni.c` keeps unreachable code after the early returns of `findExternalAddressIP4` and
      `testClientConnectivity` (ADR 0050). It is C that the unit tests do not run, so no test
      pins it. **B3, Sprint 16:** moved to [Sprint 19](#sprint-19-secops). The triage found that it
      is a Borealis change of ADR 0050, not a defect of the conversion.
    - Ten bridges of `callbacks.c` do not check for a Java exception after the call: the start,
      stop and cleanup of the video and the audio renderer, the three stage ones and
      `BridgeClConnectionStarted`. This is upstream code, and no test runs it. **B4, Sprint 16:**
      fixed (#113), with the TDD exemption: no unit test runs that C, and the NDK build and the
      device round check it. The ten bridges check, log and clear a Java exception after the call,
      and so do `BridgeDrSetup`, `BridgeArInit` and the cleanup call inside `BridgeArInit`. The
      video and audio start cannot return a failure, because their typedefs in the vendored
      `Limelight.h` return `void`: the owner decided on 2026-10-31 that they log and clear, and
      [Sprint 19](#sprint-19-secops) looks at it again with the JNI audit.
- **(c) Test and tooling items.**
  - `GameWiringTest` (`io/github/magalz/borealis/stream/`) keeps 6 tests that read text: 3 read
    `NvConnection.kt` and 3 read `src/main/res`. Replace them with behaviour tests. **Done in Sprint 18b-1
    (BORE-107).**
  - Test code repeats across modules, and sharing it needs `testFixtures` build changes:
    `MainDispatcherRule` is in `:borealis:library` and `:borealis:settings`,
    `WorkerDispatcherRule` is in `:borealis:diagnostics`, `:borealis:settings` and `:app`, and
    the `PHONE`, `TV` and `HANDHELD` device qualifiers are declared in each module that uses them.
    **Done in Sprint 18b-1 (BORE-117 and BORE-118).** The App tests were not touched by BORE-118.
  - Smaller leftovers:
    - `ANDROID_NS` is declared in 3 test files of `:app` (`BackOptOutTest`,
      `ManifestActivitiesTest` and `ShortcutIconTest`). **Done in Sprint 18b-1 (BORE-110).**
    - 24 literals of the form `@Config(sdk = [30])` remain in the `:app` tests, and could use the
      constants of `AndroidLevels`. **Done in Sprint 18b-1 (BORE-110).**
    - The `BorealisCoverageTest` test (in `build-logic`) is named "the Java that sprint 14
      converts is counted", and no Java is left. **Done in Sprint 18b-1 (BORE-110).**
    - `apps/android/borealis/README.md`, line 16, says that "Upstream Java/Groovy/C is never
      formatted". **Done in Sprint 18b-1 (BORE-110).**
  - Robolectric has 39 distinct configurations at the end of Sprint 14 (41 before `s14-tests-app`).
    The limit is 42 sandboxes, so a new one needs a look at what the tests share. **Done in Sprint 18b-1
    (BORE-119).**
- **(d) Found in the Sprint 14 device round (2026-10-28).** The owner put these in the backlog on
  2026-10-28: the audio runs and `findExternalAddressIP4` from the agent part, the rest from the
  owner's part and the UAT. The owner organized them the same day, in two steps. First, four moved
  to [Sprint 15](#sprint-15-the-stream-screens-and-glass) (the "Audio effects" text, the Add
  host field keyboard, a sample vibration and the TV focus after the host Options sheet), and the
  `findExternalAddressIP4` test with a VPN moved to [Sprint 19](#sprint-19-secops). Then,
  later the same day, all of the rest went to [Sprint 17](#sprint-17-general-fixes): the audio
  runs and the audio behind the picture (Audio), the pad battery and the pad gyro (Pads), and the
  four of the first step (Library and Settings). Nothing is left here, and none is a Sprint 14
  regression. The results are in
  [device-validation section 19](development/device-validation.md#19-results-sprint-14);
  each entry names its source there (the rows of the table, and the findings U1 to U12).

## Host-side items (LuminalShine)

These are proposals and known issues in the LuminalShine host. The client works
without them. On 2026-10-31 every item of the table was read again with `gh`, and the owner's pull
request #226 was added: the states are unchanged, #194, #202, #204 and #205 are closed, the other
issues, the pull requests #213, #215, #226 and #227 and the discussions #221 to #225 are open, and
the owner's #237 (from #222) is a draft. #199, #200 and #203 were merged
on 2026-10-20, and 26.10.0-beta.1 (a prerelease of 2026-10-20) ships them
(release notes). #194 and #202 are fixed on the host (release notes). On 2026-10-29 the owner
closed #204 (as a duplicate of #212) and #205 (as fixed), and filed five issues, #216 to #220,
and five discussions in the Ideas category, #221 to #225, from the findings of Borealis. The
open ones are #198, #201, #212, #214, #216 to #220, the owner's pull
requests #213, #215, #226 and #227, and the owner's draft pull request #237 (#198 and #201 were
checked again on 2026-10-29 and are
still open). The rows add what the Sprint 15 round saw on 2026-10-29 and 2026-10-30
([device-validation section 20](development/device-validation.md#20-results-sprint-15)); those
observations were not read from GitHub.

The Sprint 16 round on 2026-11-01, on LuminalShine 26.10.1
([device-validation section 21](development/device-validation.md#21-results-sprint-16)), saw two host-side
things, neither filed: the host no longer knew the TV as a paired client at the start of the round
(cause not known; the owner paired it again), and after each rollback of an unclaimed launch the host
ran `Virtual display recovery` 2 to 5 times, each attempt failing to apply the display configuration,
with no crash (31 error lines in the round).

| Item | Kind | Summary |
| --- | --- | --- |
| [NortheBridge/luminalshine#194](https://github.com/NortheBridge/luminalshine/issues/194) | Issue | Stray bytes after a 404 response. Fixed on the host by #200, in 26.10.0-beta.1 (release notes). See the [host contract](host-contract/README.md). |
| [NortheBridge/luminalshine#198](https://github.com/NortheBridge/luminalshine/issues/198) | Issue | Teardown hang after a disconnect. Open. The owner's fix is #226 (open, read on 2026-10-31). See the [host contract](host-contract/README.md). |
| [NortheBridge/luminalshine#199](https://github.com/NortheBridge/luminalshine/pull/199) | PR | Reports the LuminalShine release in `/serverinfo`, so the client can show the host version. Shipped in 26.10.0-beta.1 (release notes). The client shows it in Sprint 20. |
| [NortheBridge/luminalshine#200](https://github.com/NortheBridge/luminalshine/pull/200) | PR | Sends a single response for unknown GameStream paths. Fix for #194. Shipped in 26.10.0-beta.1 (release notes). |
| [NortheBridge/luminalshine#201](https://github.com/NortheBridge/luminalshine/issues/201) | Issue | A second client leaving a shared app ends the first client's session (per-client virtual display). Open. See [UC-003](use-cases/0003-join-or-replace-a-running-app.md). On 2026-10-29 a run with two clients on a diagnostics build of the host (a nightly, `0.0.5-nightly`, not 26.10.1) saw the first client keep streaming through three Disconnects of the second, and the second client's Quit stop both sessions with `reason=explicit_cancel` (the first client then dropped with -1). It does not say whether the case of the issue is fixed. On 2026-10-30 the owner's fix, [#227](https://github.com/NortheBridge/luminalshine/pull/227) (open; a nightly, `0.0.7-nightly`, `4b55352e`), was run with the same two clients: the second client joined into an isolated capture at once, without the 5 s ring stall, the first kept 56 to 60 fps with a video playing, a Quit from the second stopped only its own session (`Cancel scope: requester_only`), and a Quit from the Apps sheet with no live session was a full teardown. See [Sprint 17](#sprint-17-general-fixes), Video and the stream screens, for what Borealis then shows on the second device. |
| [NortheBridge/luminalshine#202](https://github.com/NortheBridge/luminalshine/issues/202) | Issue | A long `/launch` blocks every other HTTPS GameStream request until it finishes. Fixed on the host by #203, in 26.10.0-beta.1 (release notes). See the [host contract](host-contract/luminalshine.md). |
| [NortheBridge/luminalshine#203](https://github.com/NortheBridge/luminalshine/pull/203) | PR | Fix for #202. Merged on 2026-10-20 and shipped in 26.10.0-beta.1 (release notes). |
| [NortheBridge/luminalshine#204](https://github.com/NortheBridge/luminalshine/issues/204) | Issue | The host process crashes after the virtual display cleanup of an ended session. Closed on 2026-10-29 as a duplicate of #212: the same exception (`0x20474343`), at the same offset in `KERNELBASE.dll`, right after the same log line. The crash is not fixed: see #212. It was seen twice on 2026-10-28 on 26.10.0-beta.1, at 06:58:56 and 09:16:06, in the Sprint 14 round ([device-validation section 19](development/device-validation.md#19-results-sprint-14)). See the [host contract](host-contract/luminalshine.md). |
| [NortheBridge/luminalshine#205](https://github.com/NortheBridge/luminalshine/issues/205) | Issue | A second client's resume fails the RTSP tag check while the first client's launch is still setting up. Closed on 2026-10-29 as completed, with a comment: seen on 26.09.1, fixed in 26.10.0 by #188 (a retryable 409 while another client's launch is pending) and #203. The issue is to be reopened if it reproduces on 26.10.1 or later. Borealis keeps its retries (the 3-attempt `/serverinfo` read, the 3 s wait before `/resume` and the single restart after an RTSP -1): 26.09.1 has neither fix, and the race was not tested on a host that has them. See the [host contract](host-contract/luminalshine.md). |
| [NortheBridge/luminalshine#212](https://github.com/NortheBridge/luminalshine/issues/212) | Issue | The host crashes with an unhandled C++ exception right after "Virtual display cleanup: finished" on a client disconnect: 3 times in about 35 disconnects on 2026-10-28 on 26.10.1, and twice that day on 26.10.0-beta.1. The cause, from the minidumps: the display-helper watchdog joins its own thread. It happened again on 2026-10-30 at 00:21:40 on 26.10.1, and at 06:51:15 on the `0.0.7-nightly` of #227, each time right after the same line; the owner's comment on #212 of 2026-10-30 records the second and says that build does not include #213. It voided the agent's retest of "another app" in the Sprint 15 round. Open; the fix is #213. See the [host contract](host-contract/luminalshine.md), section 7.3. |
| [NortheBridge/luminalshine#213](https://github.com/NortheBridge/luminalshine/pull/213) | PR | The owner's fix for #212: the watchdog no longer joins itself on teardown. Open. |
| [NortheBridge/luminalshine#214](https://github.com/NortheBridge/luminalshine/issues/214) | Issue | Hardens the display-helper watchdog start and stop: the thread object is not synchronized, and the watchdog's "never reap" rule has no test. Follow-up to #212. Open. |
| [NortheBridge/luminalshine#215](https://github.com/NortheBridge/luminalshine/pull/215) | PR | The owner's fix for #214, stacked on #213. Open. |
| [NortheBridge/luminalshine#226](https://github.com/NortheBridge/luminalshine/pull/226) | PR | The owner's fix for #198, opened on 2026-10-30: "Derive the display-cleanup teardown deadline from the cleanup's bounded waits". The display-cleanup phase of the teardown had a fixed 30 s deadline, the same as the wait for the display helper's revert, so the watchdog restarted the host before the cleanup's recovery could run. The deadline now covers the cleanup's bounded waits (155 s with a display restore, 30 s otherwise). Open (read on 2026-10-31). |
| [NortheBridge/luminalshine#227](https://github.com/NortheBridge/luminalshine/pull/227) | PR | The owner's fix for #201: a client that joins a shared app no longer ends or slows the first client's stream. Open; validated on two clients on 2026-10-30 (see the #201 row). On 2026-11-02 two builds passed the shared Quit of the device round, `0.0.158-nightly` and `0.0.167-nightly`, and the Quit of the device that started the app passed with the Borealis fix `fc815b85a`. The Borealis result [comment](https://github.com/NortheBridge/luminalshine/issues/227#issuecomment-6585863114) also asks whether an explicit "Quit and relaunch" should keep the `requester_only` scope (owner, 2026-11-02); the wording of the Borealis dialog follows the answer (Sprint 17b). |
| [NortheBridge/luminalshine#231](https://github.com/NortheBridge/luminalshine/pull/231) | PR | The owner's pull request for the pairing retry after a wrong PIN (the case of #216). Tested on `0.0.159-nightly` on 2026-11-02: the retry with the right PIN paired ([comment](https://github.com/NortheBridge/luminalshine/issues/231#issuecomment-6585862199)). |
| [NortheBridge/luminalshine#232](https://github.com/NortheBridge/luminalshine/pull/232) | PR | Sends the graceful termination (`0x80030023`, code 0) before it disconnects a cancelled session, as #218 asks. Stacked on #227. Tested on `0.0.160-nightly` on 2026-11-02, with the Borealis fix `4539b943b` ([section 22](development/device-validation.md#22-results-sprint-17a)). The comment is pending: the owner holds it until the round ends. |
| [NortheBridge/luminalshine#237](https://github.com/NortheBridge/luminalshine/pull/237) | PR | The owner's draft: the API level and the capabilities in `/serverinfo`, from #222. Smoke-tested as `0.0.164-nightly` on 2026-11-02, nothing broke; Borealis does not read the fields yet ([Sprint 20](#sprint-20-release-preparation)) ([comment](https://github.com/NortheBridge/luminalshine/issues/237#issuecomment-6585863796)). |
| [NortheBridge/luminalshine#216](https://github.com/NortheBridge/luminalshine/issues/216) | Issue | Wrong-PIN lockout, filed 2026-10-29 (it was the finding "Wrong-PIN lockout on 26.10.0-beta.1", not filed until then): after a wrong PIN, the host keeps the pairing session, and every retry gets 409 for up to 5 minutes. Restarting LuminalShine clears it. Seen live on 2026-10-21 and 2026-10-24 and checked in source at `dba21a9e` (the lines are the same since 26.10.0-beta.1). The owner plans to fix it: a new phase 1 from the same peer and certificate ends the old exchange (A), and a session stalled after the PIN expires after 30 s (C). Open. See the [host contract](host-contract/luminalshine.md) and [Sprint 19](#sprint-19-secops). |
| [NortheBridge/luminalshine#217](https://github.com/NortheBridge/luminalshine/issues/217) | Issue | `/cancel` answers 5 to 17 s after a quit, and the client cannot tell a slow quit from a hung one. Filed 2026-10-29 with the list of what `/cancel` waits on. The owner plans to fix it. On 26.10.1 on 2026-10-29, each of three Quits on the TV took 5.6 to 6.0 s in `/cancel`, and about 5 s of it was the display helper's transactional revert (4.83 to 5.35 s) in the join of the last session. Open. See the [host contract](host-contract/luminalshine.md), section 7.6, and [Sprint 15](#sprint-15-the-stream-screens-and-glass). |
| [NortheBridge/luminalshine#218](https://github.com/NortheBridge/luminalshine/issues/218) | Issue | `/cancel` drops the control stream without the termination message, so clients report error -1 for the user's own Quit. Filed 2026-10-29. The owner plans to fix it. Open. Borealis handles the user's own Quit on its side (Sprint 15). See the [host contract](host-contract/luminalshine.md), section 7.6. |
| [NortheBridge/luminalshine#219](https://github.com/NortheBridge/luminalshine/issues/219) | Issue | The 4:4:4 fallback says it tells the client about the chroma change, but nothing is sent. Filed 2026-10-29; it is proposal P4. The owner starts with the comments. Open. See the [host contract](host-contract/luminalshine.md), sections 9.1 and 20. |
| [NortheBridge/luminalshine#220](https://github.com/NortheBridge/luminalshine/issues/220) | Issue | The host's `architecture.md` (line 103) says `/cancel` does not pop the pending launch; it does. Filed 2026-10-29. The owner plans to fix it. Open. See the appendix of the [host contract](host-contract/luminalshine.md). |
| [NortheBridge/luminalshine#221](https://github.com/NortheBridge/luminalshine/discussions/221) | Discussion | Let a paired client know whether the running app is its own session: a launch id, or an "opened by you" flag, in the HTTPS `/serverinfo`. Filed 2026-10-29 (Ideas); proposal P6. It would close the risk that stays after Sprint 15's second-device rule. See the [host contract](host-contract/luminalshine.md), sections 7.6 and 20. |
| [NortheBridge/luminalshine#222](https://github.com/NortheBridge/luminalshine/discussions/222) | Discussion | An API level and a capability list in `/serverinfo`. Filed 2026-10-29 (Ideas); the rest of proposal P1. |
| [NortheBridge/luminalshine#223](https://github.com/NortheBridge/luminalshine/discussions/223) | Discussion | PyroWave: honour the client's bitrate as an upper bound. Filed 2026-10-29 (Ideas); proposal P2. |
| [NortheBridge/luminalshine#224](https://github.com/NortheBridge/luminalshine/discussions/224) | Discussion | PyroWave: a capability attribute for KEEP-frame replenishment. Filed 2026-10-29 (Ideas); proposal P3. |
| [NortheBridge/luminalshine#225](https://github.com/NortheBridge/luminalshine/discussions/225) | Discussion | Document the launch and resume status codes, and add `Retry-After` to the retryable 409 and 503. Filed 2026-10-29 (Ideas); proposal P5. |
