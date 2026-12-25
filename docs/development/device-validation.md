# Device validation runbook

This runbook checks Borealis Phase 1 and Sprints 2 to 18c on two devices against
LuminalShine 26.09.1, 26.10.0-beta.1 and 26.10.1 running on the owner's Windows PC. It is
for the owner and for the orchestrator who runs the checks. Run the steps in
order and record the results as a new section with a table, like sections 7 to
10. Sections 6 to 25 hold the results of Phase 1 and Sprints 2 to 18b, in that
order. The rounds of Sprints 18a and 18b-2 have no checks section (3.x) of
their own: section 24 holds the checklist of 18a with its results, and section
25 links to the checklist of 18b-2.

Sources: [host contract](../host-contract/luminalshine.md) (cited as "contract"),
[Borealis Android README](../../apps/android/borealis/README.md),
[building guide](building.md) and the source files named in each step. Anything
that the repository does not confirm is marked `TODO(verify)`; check it on the
device before relying on it.

Placeholders: `<host>` is the LAN address of the PC, `<host-id>` is the unique
ID of a host (section 3.21 step 7), `<serial-s22>` is the ADB serial of the S22,
`<serial-tv>` is the serial that `adb devices` shows for the Google TV Streamer
(`<ip>:<port>` or an mDNS name), `<serial>` is the serial of whichever of the
two devices a command runs on, and `<apk>` is the debug APK. Never type real
addresses, PINs, certificates or pairing codes into this file or into any
capture that is committed.

## 1. Prerequisites

### 1.1 Device setup

1. On the S22, open Settings, About phone, Software information and tap Build
   number seven times to enable Developer options. `TODO(verify)`: menu names
   depend on the One UI version.
2. On the S22, open Developer options and turn on USB debugging. Connect the
   phone with a USB cable and accept the debugging prompt on the phone.
3. On the PC, run `adb devices` and note the S22 serial as `<serial-s22>`. The
   S22 can use Wireless debugging instead of USB, as the Streamer does in steps
   5 to 9. Its serial is then `<ip>:<port>` or an mDNS name, as for the
   Streamer.
4. On the Google TV Streamer, connect it to the same LAN as the PC. Open
   Settings, System, About and select Android TV OS build seven times to enable
   Developer options. `TODO(verify)`: menu names depend on the Google TV version.
5. On the Streamer, open Developer options and turn on Wireless debugging.
6. Open Pair device with pairing code. The screen shows an IP address, a
   pairing port and a six-digit code. Do not copy them into any file. On the
   PC, run `adb pair <ip>:<pairing-port>` and type the code when asked.
7. Back on the Wireless debugging screen, read the connect port. It differs
   from the pairing port. On the PC, run `adb connect <ip>:<connect-port>`.
8. Run `adb devices` and note the Streamer as `<serial-tv>`, the serial that
   `adb devices` shows: `<ip>:<connect-port>`, or an mDNS name such as
   `adb-<id>._adb-tls-connect._tcp`. Pass it to `-s` exactly as shown.
9. Reconnect after the Streamer sleeps or reboots, or after Wireless debugging
   is switched off and on. The connect port changes each time, and a plain
   `adb connect <ip>:5555` no longer answers (as of 2026-10-18). Run
   `adb mdns services`: it lists the Streamer with its current address and
   connect port. Connect to that address, or use the mDNS serial that
   `adb devices` shows, and note `<serial-tv>` again. If the list is empty,
   read the new connect port on the Wireless debugging screen, as in step 7.

### 1.2 Build and install the debug APK

1. Follow the toolchain setup of [building.md](building.md) (JDK 17 and the
   Android SDK).
2. From the repository root, run:

   ```sh
   cd apps/android
   ./gradlew assembleDebug
   ```

3. The debug APK is
   `apps/android/app/build/outputs/apk/debug/app-debug.apk`
   (checked on the 2026-10-17 Sprint 8 branch build); it is `<apk>` below.
4. The debug build has the application id `io.github.magalz.borealis.debug` and
   the label `Borealis Debug` (`build-logic`, `BorealisAndroidApplicationPlugin`).
5. Install on the S22:

   ```sh
   adb -s <serial-s22> install -r <apk>
   ```

6. Install on the Streamer:

   ```sh
   adb -s <serial-tv> install -r <apk>
   ```

7. Check the installed build on each device. Record the `versionName` and the
   git commit of the tested tree:

   ```sh
   adb -s <serial> shell dumpsys package io.github.magalz.borealis.debug
   ```

### 1.3 Host

1. Start LuminalShine 26.09.1 on the PC. The tested build is the one that
   carries the fixtures in `core/tests/fixtures/luminalshine/26.09.1/`, with
   PyroWave off (default configuration, see its `PROVENANCE.md`).
2. Record the LuminalShine release from the host installation. `TODO(verify)`:
   `/serverinfo` does not carry the release version (contract section 1 and
   proposal P1), so the version in the Host details dialog is the protocol
   version `7.1.431.-1`, not `26.09.1`. On 26.10.0-beta.1 the HTTPS
   `/serverinfo` carries `LuminalShineVersion` (#199; verified in the source at
   `46f6936d`, see the [host contract](../host-contract/luminalshine.md)). The client does not show it yet
   (Sprint 20), so Host details still shows `7.1.431.-1` there too, and must
   show no error because of the new field. The Sprint 10 checks (section 3.23)
   run against 26.10.0-beta.1; its plain-HTTP captures are in
   `core/tests/fixtures/luminalshine/26.10.0-beta.1/`.
3. Open `https://<host>:47990` (the Web UI) in a browser on the PC and check
   that it loads. Accept a self-signed certificate warning if the browser shows
   one. `TODO(verify)`: whether the browser warning appears.
4. Make sure the PC firewall lets the devices reach the ports of contract
   section 2: TCP 47984 (HTTPS), 47989 (HTTP), 47990 (Web UI) and 48010 (RTSP),
   and UDP 47998 (video), 47999 (control) and 48000 (audio). If the PC has
   firewall block rules for the Web UI ports scoped to the `Internet` remote
   address keyword, the Wi-Fi network must use the Private profile: on a
   Public profile Windows applied them to the LAN, and pairing failed at the
   HTTPS phase with a connect timeout on TCP 47984.
5. Keep the host log open. Its location is the owner's choice; this runbook
   refers to it as "the host log" only.
6. At the start of each scenario, no app runs on the host unless the scenario
   says so. Use the Web UI or Apps to quit a running app.

### 1.4 Logcat capture

Use one capture per device and per scenario. Clear the buffer before each
scenario so that the lines belong to it:

```sh
adb -s <serial> logcat -c
adb -s <serial> logcat -v time Borealis.APP:V Borealis.HOST:V Borealis.PAIR:V Borealis.LAUNCH:V Borealis.RTSP:V Borealis.VIDEO:V Borealis.AUDIO:V Borealis.PYROWAVE:V Borealis.INPUT:V Borealis.REST:V Borealis.CORE:V Borealis.UPSTREAM:V Borealis.COMMONC:V moonlight-common-c:V *:S > <capture-outside-repo>.log
```

Borealis logs use the tag `Borealis.<TAG>` (`LogcatSink`). The debug build logs
at DEBUG and above; release logs at INFO (`BorealisApplication.onCreate`). The
upstream native library (moonlight-common-c) logs under `Borealis.COMMONC`:
`BridgeClLogMessage` in `callbacks.c` hands each line to `BorealisLog`, so it is
redacted and also reaches the log file and the diagnostic bundle. `COMMONC` is rate
limited (a burst of 100 lines, then 10 lines per second); a line `N lines suppressed`
marks what was left out, so a frame-loss burst shows as that line plus a counter,
not as every loss. The old logcat tag `moonlight-common-c` still appears for lines
that are not forwarded: those logged before `BorealisLog` is initialised, those where
forwarding fails, and the direct `__android_log_print` calls in `simplejni.c`; keep
both tags in the filter. The upstream logger `LimeLog` (Kotlin since Sprint 12) is
forwarded to `Borealis.UPSTREAM` (`JulBridge`).

Log lines are `message key=value`, for example
`host asked to retry category=PENDING attempt=1 max=K delay_ms=N`
(`LogFormatter.formatBody`). Values with spaces are quoted.

## 2. Instrumented tests on each device

These tests need a device or an emulator. They run the packaged native libraries
through JNI and check the golden vectors of `core/tests/fixtures/vectors/`.

1. From `apps/android`, select one device with `ANDROID_SERIAL` and run the
   tests:

   ```sh
   cd apps/android
   ANDROID_SERIAL=<serial-s22> ./gradlew :borealis:native:connectedDebugAndroidTest :app:connectedDebugAndroidTest
   ```

2. Run the same command with `ANDROID_SERIAL=<serial-tv>`.
3. AGP honours `ANDROID_SERIAL`: the connected tasks run only on that device
   (checked 2026-10-14). In PowerShell, set it with
   `$env:ANDROID_SERIAL = "<serial>"`. On Windows, a device connected over
   ADB Wi-Fi with an `<ip>:<port>` serial reports `There were failing tests`
   from the connected task even when every test passed (it cannot write the
   result file named after that serial). `TODO(verify)`: whether the task
   passes for an mDNS serial, which has no port. For such a device, install the
   test APKs and run the instrumentation directly, then check that every test
   reports `INSTRUMENTATION_STATUS_CODE: 0` and the run ends with
   `INSTRUMENTATION_CODE: -1`. The connected task of step 1 builds the test
   APKs. From the repository root, they are (the app tests also need the debug
   APK of 1.2 on the device):
   - native module:
     `apps/android/borealis/native/build/outputs/apk/androidTest/debug/native-debug-androidTest.apk`
   - app:
     `apps/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`

   ```sh
   adb -s <serial-tv> install -r apps/android/borealis/native/build/outputs/apk/androidTest/debug/native-debug-androidTest.apk
   adb -s <serial-tv> install -r apps/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
   adb -s <serial-tv> shell am instrument -r -w -e expectedCoreVersion 0.1.0 io.github.magalz.borealis.nativecore.test/androidx.test.runner.AndroidJUnitRunner
   adb -s <serial-tv> shell am instrument -r -w -e expectedCoreVersion 0.1.0 io.github.magalz.borealis.debug.test/androidx.test.runner.AndroidJUnitRunner
   ```

4. Expected: all 10 tests pass. They are:
   - `BorealisCoreInstrumentedTest.versionIsTheCoreProjectVersion`: the core
     version equals the one in `core/CMakeLists.txt` (`0.1.0` at this revision).
   - `GoldenVectorsInstrumentedTest`: `hostCapsVectorsMatch`,
     `launchDecisionVectorsMatch`, `pairClassifyVectorsMatch` and
     `launchFpsVectorsMatch` replay `host_caps.tsv`, `launch_decide.tsv`,
     `pair_classify.tsv` and `launch_fps.tsv` through `NativeHostRules`.
   - `JniGuardsInstrumentedTest`: `parseCapsRejectsAnAppVersionOver64Bytes`,
     `decideLaunchRejectsAMessageOver256Bytes` and
     `classifyPairingRejectsAMessageOver256Bytes` (the JNI length guards).
   - `NativeBridgeInstrumentedTest` in `:app`:
     `ndkBuildBridgeSeesTheCoreProjectVersion` and `bridgeAndModuleApiAgree`.
5. Record the Gradle result and the serial. If a test fails, stop the scenarios
   on that device and report the failure first.

## 3. End-to-end scenarios

Each scenario lists the steps, the expected result and the evidence to record.
Run each one on both devices unless it says otherwise. Record the logcat capture
of section 1.4 for each scenario.

### 3.1 Pairing

Pairing runs on the Pairing screen of the Library (Compose). The 12.2 PC menu
entry is gone.

1. On the device, open Hosts and choose the PC. Its card shows "Found on this
   network" and the Pair action. Choose Pair.
2. Read the Pairing screen. It shows the PIN, the note "The PIN stays valid for
   5 minutes." and four numbered steps:
   - "Open the LuminalShine Web UI at this address." The address,
     `https://<host>:47990`, is shown under the step. When the address is not
     known, the step reads "Open the LuminalShine Web UI on your PC." The
     address is the HTTP port plus 1 (`PairingHints.webUiUrl`).
   - "Go to the Clients page."
   - "Enter this PIN and a device name, for example "`<name>`". The suggested
     name is the device model without "xbox" and "webos", or `Borealis`
     (`PairingHints.suggestedDeviceName`).
   - "Avoid "xbox" or "webos" in the name. The host treats those devices
     differently." The name must not contain "xbox" or "webos" (contract 10.2).
   Do not copy the PIN into any file.
3. On the PC, open the Web UI at the address of step 2, go to the Clients page,
   and enter the PIN and the device name. `TODO(verify)`: the Web UI page and
   control names on the 26.09.1 build.
4. Expected: after the PIN is accepted, the device pairs and the Apps of the PC
   open. The Web UI lists the device under the name that was typed (contract
   4.1: the host takes the name from the Web UI, not from the device). The
   Sprint 5 full pairing on the S22 showed this result.
5. Evidence: a screenshot of the Pairing screen with the PIN and the Web UI
   address cropped out (the screen shows both), a Web UI screenshot with the PIN
   and the address hidden, and the logcat capture.

### 3.2 Wrong PIN

1. Start pairing as in 3.1 and read the PIN on the device.
2. In the Web UI, enter a different four-digit PIN and any name.
3. Expected: the Pairing screen shows "The PIN was wrong." (the `PIN_WRONG`
   failure). It must not show the 404 text of the host or the generic "Pairing
   failed.".
4. Expected in logcat: a WARN line `unpair not confirmed status=404` on
   `Borealis.PAIR`. The best-effort `/unpair` after a wrong PIN ignores its
   outcome, so the 404 does not replace "The PIN was wrong.".
   `TODO(verify)`: that this line still appears on the Compose pairing path.
   Expected in the audit trail (3.15): a `PAIRING_FAILURE` entry with
   `reason=wrong_pin` (`PairingAudit`).
5. Start pairing again as in 3.1. The PC may answer 400 `Out of order call to
   getservercert`, because it keeps the pairing session after the wrong PIN
   (section 6). Expected: the Pairing screen shows the note "The PC cleared an
   unfinished pairing. Use this new PIN." once, with a new PIN. Enter the new
   PIN in the Web UI. Expected: the device pairs.
6. If the restarted attempt fails too, expected: a normal failure message and no
   second new PIN. The scenario must not loop. Record the message.
7. If the PC answers another pairing error, expected: a specific message, not
   the generic "Pairing failed.". Record the message.
8. If the device is not paired at the end of the scenario, run 3.1 with the
   correct PIN.
9. Evidence: a screenshot of each message, the logcat capture and the audit
   entry of each rejected pairing (scrubbed).

### 3.3 Unpair

Two places remove the pairing. The Forget option in the host Options of the PC
on the device removes the PC from this device. Removing the device in the
LuminalShine Web UI (Clients page) ends the pairing on the PC. LuminalShine does
not route `/unpair` (contract sections 3 and 18, item 4), so the device must be
removed in the Web UI.

1. Open Hosts and open the host Options of the PC: long-press its card on a
   phone; on a TV, hold OK, or press X or Menu on a pad. Choose Forget and read
   the dialog.
2. Expected: the dialog reads "Forget `<name>` on this device? The PC may keep
   trusting this device until you remove it in the LuminalShine Web UI (Clients
   page)." Choose Forget. Expected: the PC
   is no longer listed on this device.
3. Expected on the PC: the device is still paired, because `/unpair` is not
   routed. Sprint 5 (S22 full pairing) recorded the host answer 404 and the audit
   entry `UNPAIR_NOT_CONFIRMED` with `reason=host_status_404`.
4. Expected in logcat: a WARN line `unpair not confirmed status=404` on
   `Borealis.PAIR`. `TODO(verify)`: that the line still appears after Forget.
5. Remove the device in the LuminalShine Web UI (Clients page). Record whether the
   PC still shows as paired after the Web UI removal. `TODO(verify)`: the
   device-side state after a Web UI removal. To pair again, add the PC by its
   address (Add host). Expected: the card shows "Not paired" and the Pair action.
6. Evidence: a screenshot of the Forget dialog, a Web UI screenshot with the
   device list hidden, and the logcat capture.

### 3.4 PC details dialog

1. The PC details dialog went away with `PcView` in Sprint 5. Its content is
   back in the Host details dialog. With the device paired, open Hosts, open
   the host Options of the PC (long-press its card on a phone; on a TV, hold OK,
   or press X or Menu on a pad) and choose Details. The card itself shows the
   address and the codec and HDR tags.
2. The dialog starts with plain lines that `HostDetailsText` builds: Name,
   Status, Address, Other addresses, Paired, MAC address (for wake) and Running.
   A line whose value is not known is left out, except Status, which reads
   "Checking…" until the host has answered. An address shows its port only when
   it is not the default HTTP port. The lines hold no UUID and no HTTPS port. The
   capability block, which `HostInfoText` builds, follows after a blank line. The
   diagnostic bundle does not hold either: it has only the `host capabilities`
   log line of step 4.
3. Expected for the 26.09.1 capture (`serverinfo-http.xml`, codec mask
   `0x001C0301`, codec flags `0x13` in `host_caps.tsv`), in the block of the
   dialog:
   - `Host software: Sunshine-compatible, version 7.1.431.-1`
     (`host_info_software_version`; the version is the `appversion` of
     `/serverinfo`, not the LuminalShine release)
   - `Video: HEVC, HEVC 10-bit, 4:4:4` (no AV1 entry)
   - `PyroWave: off` (`host_info_pyrowave_off`)
   - `Ports: HTTP 47989, HTTPS 47984` (`host_info_ports`; the HTTP port is the
     one the client stores, the HTTPS port comes from `HttpsPort`)
4. Expected in logcat: one INFO line `host capabilities` on `Borealis.HOST` with
   the fields `family`, `version`, `hevc`, `hevc_main10`, `av1`, `av1_main10`,
   `yuv444`, `pyrowave`, `http_port` and `https_port` (`HostInfoReader.log`).
   The reader runs on every `/serverinfo` poll and logs a host only when its
   information changes, so the line does not repeat while nothing changes.
5. Evidence: a screenshot of the dialog and the logcat capture. The dialog
   shows the name, the addresses and the MAC address of the PC: hide them
   (section 5).

### 3.5 Two devices launching at the same time

1. Pair both devices with the host (3.1). Make sure no app runs on the host.
2. Start the same app on the S22 from Apps.
3. Within about 2 s, start the same app on the Streamer. The host holds a pending
   launch until it is claimed by RTSP or until `ping_timeout` (10 s by default,
   contract 7.5), so the second request must arrive inside that window to get
   the 409.
4. Expected for the second request: the host answers 409 "Another client launch
   is already pending; retry the connection." (contract 7.5). The device shows
   "Another device is starting a stream on this host. Retrying in N s (retry M of
   K)." (`launch_retry_pending`). The retries have the category `PENDING`. The
   host runs `/launch`, `/resume` and `/cancel` one at a time on its launch
   worker (#203, contract 7.3), so the second request waits until the first
   launch ends. In the round of 2026-10-28, on 26.10.0-beta.1, the second device
   then got the dialog of step 6, not the 409, which needs a request inside a
   narrow window (see [section 19](#19-results-sprint-14)).
5. Expected end of the retries, one of:
   - the device streams, or
   - the device shows a clear failure after the retry budget (60 s,
     `DEFAULT_BUDGET_MS` in `LaunchRetryRunner`). `TODO(verify)`: the exact text
     of the final failure dialog.
6. Expected for a 400 "An app is already running on this host" (the Phase 1
   result on the Streamer, section 6): Borealis re-reads `/serverinfo` for up to
   3 s. If no app runs any more, it launches again. Otherwise it shows the dialog
   "An app is already running" with the buttons Join, Quit and relaunch, and
   Cancel (`apps/android/borealis/stream/src/main/res/values/strings_conflict.xml`).
   Focus starts on Cancel. The text warns that quitting ends the session on the
   other device (since Sprint 9 the warning differs for Desktop and for a game; see
   section 3.22, step 5). In the round of 2026-10-28, on 26.10.0-beta.1, this was
   the outcome of step 3: see step 4 and [section 19](#19-results-sprint-14).
7. Run the three answers, each in a new attempt. Start the same app on the
   Streamer while the S22 runs it, and answer the dialog as follows:
   - Join: the device joins the running session and streams.
   - Quit and relaunch: the S22 session ends and the app starts on the Streamer.
   - Cancel: the device returns to Apps with no error dialog.
8. Expected: the client sends no `/cancel` request during the retries. The retry
   code never calls it (README, `host.launch`), and a refused launch is not
   accepted, so nothing follows it. Since Sprint 17a, a leave after a `/launch`
   that the host accepted, and whose session never started, sends one `/cancel`
   (3.32, step 5). `TODO(verify)`: the host log line that a `/cancel` request
   writes, so that the owner can check for it.
9. Caveat: if the second device asks for a different app while the first one
   streams, Moonlight cancels and then launches (contract 7.6). That is the
   upstream behaviour and not a retry. Record it as a separate observation.
10. Evidence: the logcat line `host asked to retry category=PENDING attempt=1 max=K
    delay_ms=N` (fields as in `LaunchRetryRunner`), the final result of each
    answer in step 7, and the host log.

### 3.6 Relaunch right after quitting

1. Stream an app on the device (3.9 steps 1 and 2 apply).
2. Quit the app on the PC, in one of two ways:
   - in the in-game menu, choose "Quit `<app>`" (`stream_menu_quit`) and
     confirm; the screen shows "Quitting `<app>`…" until the host answers;
   - or leave the stream, open Apps, open the actions of the running app, choose
     "Quit `<app>`" (`apps_action_quit`), confirm, and wait for the message "App
     quit." (`apps_message_quit_done`).
3. Immediately launch the same app again from Apps.
4. Expected: either the launch succeeds at once, or the device shows "The host is
   still restoring the display after the previous stream. Retrying in N s (retry
   M of K)." (`launch_retry_restoring_display`) and then streams. The host answers
   503 "The previous stream is still restoring the display; retry the connection."
   after up to 8 s of waiting (contract 7.5).
5. The 503 depends on timing. If no retry happens, record the time between the
   quit and the launch and mark the scenario "not reproduced". This is not a
   failure.
6. Evidence: the logcat line `host asked to retry category=RESTORING_DISPLAY ...`,
   the time between quit and launch, and a screenshot of the retry text on the
   Starting screen (no stream picture, section 5).

### 3.7 Frame pacing "cap FPS" at the display rate

1. In Settings, set "Frame pacing" to "Balanced with fps limit"
   (value `cap-fps`, `settings_choice_pacing_balanced_cap`).
2. Set the stream frame rate to the refresh rate of the device. Record that rate.
   The mismatch of contract 7.4 comes from a selected rate at or up to 3 Hz above
   the refresh rate.
3. Launch an app and stream for at least 30 s.
4. Expected in the host log: `Requested display mode reconciled: HTTP and RTSP
   agree at <width>x<height>@<fps>Hz.` (INFO, `rtsp.cpp:80`). This line needs a
   virtual display and no per-client display mode override (`rtsp.cpp:78-79`).
5. Expected in the host log: no line that starts with `Requested display mode
   changed between HTTP launch (` (WARN, `rtsp.cpp:86`). That line means the
   client sent two different modes and the host rebuilt the virtual display.
6. If the host uses a physical display, neither line appears. Record the scenario
   as "not applicable" with that note.
7. Evidence: the host log lines with their time, and the device refresh rate.

### 3.8 Cancel during a launch retry with Back, then launch again

1. Produce a retry as in 3.5 or 3.6, so that the Starting screen shows the retry
   text. The screen shows the four steps of the start, a "Host busy" line (shown
   in capitals, "HOST BUSY") with the retry text, and Cancel with the focus.
2. Press Back while the Starting screen is shown.
3. Expected: the launch ends without a stream. No further `host asked to retry`
   line appears in logcat after Back. The client sends no `/cancel` while the
   launch is refused, as in 3.5 step 8. After a `/launch` that the host accepted,
   it sends one (3.32, step 5). `Game` calls `cancelLaunch()` from `onStop` and `onDestroy`
   (`Game.kt`, README `host.launch`).
4. Launch the same app again from Apps when the host is free.
5. Expected: the second launch proceeds and reaches the first frame (3.9). A
   launch that hangs on the Starting screen with no retry line and no stream is
   a failure. It would point to a permit that was not released.
6. Evidence: the logcat capture across both launches, with the first-frame line
   of 3.9 for the second one, and a screenshot of the Starting screen with the
   "HOST BUSY" line. Take no screenshot of the first frame: it shows the PC
   screen (section 5).

### 3.9 First frame

1. Start a stream from a host with no app running. Note the start time.
2. Expected: the Starting screen covers the stream from the start until the
   first video frame. Its steps say where the start is, and its step "Preparing
   the display" (`stream_starting_step_display`) is the only place that says so.
   No overlay text "The host is preparing the display." shows at any time:
   Sprint 9 removed it (issue #31), because it was never visible under the
   Starting screen.
3. Expected in logcat: one line `Received first video packet after N ms` with
   tag `Borealis.COMMONC` (`VideoStream.c`, the `Limelog` call). Note the N.
   `N` is measured inside moonlight-common-c, so it is not the same as the
   wall-clock time that you note.
4. The contract says the first frame can need about 18 s on a slow host
   (contract 10.1). The watchdog ends a stream with no frame after 45 s (README,
   `host.video`). If it does, the message gets the hint "LuminalShine may still be
   preparing its display or encoder. Try again. If it keeps happening, restart
   the host or check its virtual display settings." (`stream_luminalshine_hint`).
5. Evidence: the N value, the wall-clock time to the picture, a screenshot of the
   Starting screen (not of the stream, section 5) and the logcat capture.

### 3.10 Stream end and reconnect

1. Stream an app for about one minute.
2. End the stream from the device: open the in-game menu and choose "Disconnect"
   (`stream_menu_disconnect`). The app keeps running on the PC.
3. Wait until the Library is shown, then launch the same app again.
4. Expected: the app still runs on the host, so the client resumes it (`/resume`)
   and the stream starts. If the host answers "No running app to resume" (503),
   the client falls back to `/launch` (contract 7.5, `FALLBACK_TO_LAUNCH`).
5. Evidence: the logcat capture and the first-frame line of 3.9. Take no
   screenshot of the stream (section 5).

### 3.11 H.264 and HEVC

1. In Settings, Video, set the row "Codec" to "H.264" (`neverh265`) and stream
   for one minute. Then set "HEVC" (`forceh265`) and stream for one minute. Use
   the same app. The choices are "Automatic" (summary "Recommended", the default,
   `auto`), "AV1" (summary "Experimental", `forceav1`), "HEVC" and "H.264".
2. Expected for H.264: the stream plays. Logcat has no `HEVC SPS` line.
3. Expected for HEVC: the stream plays. Logcat has one line in the form
   `HEVC SPS: profile=<name> chroma=<name> depth=<luma>/<chroma>` on
   `Borealis.VIDEO` (`HevcSpsInfo.describe` and `HevcSpsMonitor`). For an 8-bit SDR
   stream the line is `HEVC SPS: profile=Main chroma=4:2:0 depth=8/8`.
4. AV1: not applicable to this host. The 26.09.1 capture does not advertise AV1
   (codec mask `0x001C0301` has no AV1 bits, and the Host details dialog has no
   AV1 entry). Do not test the Codec choice "AV1" ("Experimental") against this
   host and record it as "not applicable".
5. Evidence: the logcat lines of step 3. Take no screenshot of the playing stream
   (section 5); a crop of the performance overlay or of the in-game menu is
   enough if you want one.

### 3.12 HDR and HEVC Main10

S22 only. The "HDR" row is hidden on a display that does not report HDR10, as on
the TV attached to the Streamer (section 11, item A5). Record the Streamer as
"not applicable" unless its row shows.

1. In Settings, Video, turn on "HDR" (`settings_hdr_title`) and set Codec to
   "HEVC". Stream an HDR-capable app. `TODO(verify)`: the app and the
   HDR-capable display of the S22. The 26.09.1 capture advertises HEVC Main10
   (codec flag `0x02`).
2. Expected: a line `HEVC SPS: profile=Main10 chroma=4:2:0 depth=10/10` on
   `Borealis.VIDEO` (or the chroma name that the host sends).
3. Expected: no WARN line `the stream is 10-bit but the decoder does not declare
   HEVC Main10: expect a black screen or wrong colours`. If it appears, the device
   does not declare Main10 and HDR fails on that device.
4. Expected with HDR off: an INFO line `the session did not request HDR but the
   HEVC stream is 10-bit (the host may be sending 10-bit SDR)` appears only when
   the host sends 10-bit SDR (contract 9.2). Record it when it appears.
5. Check the colours on screen. Borealis logs do not show the HDR state from the
   host (contract 9.3 says to trust control message `0x010e`). `TODO(verify)`:
   how to check the state on the device.
6. Evidence: the logcat lines of steps 2 to 4 and the device model. Take no
   screenshot of the stream (section 5).

### 3.13 Settings

1. Phone: on Hosts, tap the gear, then Settings. TV and handheld: in the rail,
   choose Settings. The groups are on the left and their rows on the right.
2. Expected: the groups are Stream, Video, Input, Gamepad, On-screen controls,
   Audio, Advanced, Appearance, Privacy and diagnostics, and About. The Appearance
   group holds the Background row (3.22). The On-screen controls
   group is shown only on a phone (a device with a touchscreen). A group the
   device does not use is not in the list. On a phone, Privacy and diagnostics
   is a link row.
3. Expected: each row shows its current value. A row that another setting
   disables can be focused on a TV. It cannot be changed, and its note says why.
4. On a TV, the D-pad Right enters the rows of the selected group and Left
   returns to the groups. Back leaves the screen from the rows and from the
   groups.
5. Expected in "Privacy and diagnostics": on a TV the group shows its rows in the
   right pane. On a phone, the link row opens the Privacy screen. Its Audit trail
   row opens the viewer (3.15). The rows are described in 3.14.
6. Expected in "About":
   - the Version row shows the version name and the commit, and cannot be clicked;
   - "Source code" opens `https://github.com/magalz/Borealis`;
   - "Open-source licences" shows the NOTICE and LICENSE texts in a dialog, which
     a D-pad can scroll;
   - "Privacy policy" opens `https://github.com/magalz/Borealis/blob/main/PRIVACY.md`.
   A link that no app can open shows its address as text in a dialog.
7. Evidence: screenshots without addresses, and the version line.
   `TODO(verify)`: the exact version text on each device.

### 3.14 Export diagnostics

The screen is "Privacy and diagnostics": Settings, then the link row on a phone
or the group on a TV, then the row "Export diagnostic bundle". Steps 1 to 6 are
for the phone, steps 7 and 8 for the TV, steps 9 to 11 for both, and step 12
for the TV. Never put a bundle from a real run into the repository.

1. On the phone, choose "Export diagnostic bundle" (its summary reads "Logs,
   decoders and the audit trail, already redacted"). A progress dialog
   "Creating the diagnostic bundle…" appears, then the share sheet. Back closes
   the progress dialog, and the export goes on.
2. Send the zip to a test target (Files or Drive). Unzip it on the PC.
3. Expected: the layout is `manifest.json`, `decoders.json`, `audit.jsonl` and
   `logs/*`.
4. Expected: no PIN, token or key appears in any entry. Search for the PIN of 3.1
   and for any `token`, `key` or `cert` value.
5. Expected with "Mask addresses in logs and diagnostics" on: no IP address
   appears in any entry. Host names are masked only in the host part of a URL and
   in the fields `host`, `hostname`, `computer` and `computerName`
   ([privacy-and-logging.md](../policies/privacy-and-logging.md)), so the PC's
   host name can still appear in free text, such as an upstream `LimeLog` line.
   Search for it and record where it appears.
6. Expected: `decoders.json` lists the H.264, HEVC and AV1 decoders with profile
   names, and the display HDR types.
7. On the TV, choose "Export diagnostic bundle" (its summary reads "Saves it to
   Downloads and offers Send to phone"). The progress dialog appears, then the
   "Diagnostics saved" dialog. It shows the file name, the location in Downloads
   and the `adb pull` command under "To copy it to a computer, run". The share
   sheet must not open by itself. Close has the focus.
8. On the PC, run the `adb pull` command of the dialog, or:

   ```sh
   adb -s <serial-tv> pull /sdcard/Download/borealis-diagnostics-<timestamp>.zip
   ```

   Expected: the zip opens and has the layout of step 3. On Android 9 (API 28) the
   file is in the app's files directory instead, and the dialog shows the
   matching `adb pull /sdcard/Android/data/<package>/files/...` command. Use the
   package name of the build that you installed.
9. Export twice. Expected: only the newest bundle remains (in `cacheDir` and in
   Downloads). Files of other apps in Downloads are not touched.
10. Choose "Export diagnostic bundle" twice quickly. Expected: the second choice
    does nothing while the first bundle is built.
11. Leave the screen (Back) while the bundle is built. Expected: no crash in the
    logcat capture (no `FATAL EXCEPTION` line).
12. Send to phone (TV only). In the "Diagnostics saved" dialog, choose "Send to
    phone". Expected: a QR code and the link text, the file name and size, and a
    countdown. Scan the QR code with the phone, and download the zip. Expected on
    the TV: "Downloaded. The link is closed." Then check the two failure states:
    the link expired ("The link expired. Try again for a new one.") and a device
    that is not on a local network ("...Use the adb command below instead.").
    The phone has no Send to phone entry: export on a phone shares the zip.
13. Evidence: the unzipped layout (a listing, no contents), the logcat capture, and
    a screenshot of the dialog or the share sheet.

### 3.15 Audit trail

The viewer is in Settings, then "Privacy and diagnostics", then "Audit trail".

1. Pair the S22 with the PC (3.1), launch an app (3.9 steps 1 and 2), stream it
   for about one minute, and then quit it from the actions of the running app in
   Apps. Quit asks for confirmation.
2. Export a bundle (3.14, steps 1 and 2).
3. Expected in `audit.jsonl`: entries of the types PAIRING_*, LAUNCH_* and
   SESSION_START and SESSION_END, with the fields documented in
   [privacy-and-logging.md](../policies/privacy-and-logging.md) (section "Audit
   trail").
4. Expected: no PIN, token, key or certificate in any entry. With "Mask addresses"
   on, no IP address and no host name.
5. Open the Audit trail on the device. Expected: the entries are listed newest
   first. Each entry shows its time, its title in plain words, its event code and
   a short detail. A host certificate change has its title in the warning colour.
   An empty trail says "No events recorded yet.". On a TV, the first entry has
   the focus, Down and Up move from entry to entry, and OK opens the entry. On a
   phone, a tap opens the entry. The opened entry shows its time, title, code,
   result, host and detail. Back closes the opened entry before it leaves the
   screen.
6. With "Mask addresses in logs and diagnostics" on, the host and the detail of
   each entry show no full IP address.
7. Open "Erase audit trail" (Privacy and diagnostics). Expected: a confirmation
   "Erase the audit trail?" with Cancel focused. Choose Cancel first: nothing is
   erased. Then open it again and choose "Erase": "Audit trail erased" appears.
8. Export a bundle. Expected: `audit.jsonl` has no entries from before the erase.
   The bundle exported in step 2 is not changed.
9. Evidence: the unzipped `audit.jsonl` (scrubbed), and screenshots of the list,
   an opened entry and the erase dialog, without addresses.

### 3.16 Stream logs

1. Start a stream as in 3.9 steps 1 and 2, with the logcat capture of 1.4.
2. Expected in logcat: lines with the tag `Borealis.COMMONC`, such as
   `Received first video packet after N ms`. A line `N lines suppressed` can
   appear during frame loss, because `COMMONC` is rate limited.
3. Export a bundle (3.14, steps 1 and 2). Expected: `logs/borealis.log` contains
   the `COMMONC` lines.
4. Evidence: the logcat lines and the matching lines of the log file, scrubbed.

### 3.17 Network privacy

1. Start the logcat capture of 1.4. Choose Add host and enter the address of the
   PC. Let the add finish or fail.
2. Expected: no "blocked ports" connection test result and no delay beyond the
   normal timeout. The lookup of an external address and the connection test
   return at once, because their JNI entry points are disabled
   (`simplejni.c`, README `:borealis:settings`).
3. Expected: the host Options of the PC are Details, Wake (for an offline host)
   and Forget, with no "Test network connection" entry.
4. Connect to a PC that is off or blocked. Expected: the normal error message, with
   no "blocked ports" result.
5. `TODO(verify)`: how the owner can confirm on the PC that no DNS or HTTP request
   reaches `moonlight-stream.org`, for example with a firewall or DNS log.
6. Evidence: the logcat capture, the screenshots and the check of step 5.

### 3.18 Release build smoke test

1. Get the R8 release APK from the release dry run (artifact
   `DRY-RUN-not-a-release`, [release.md](release.md) section 3). It is signed with a
   throwaway key. Uninstall it before you install any real release. The package is
   `io.github.magalz.borealis`, with the label "Borealis". Call the file
   `<release-apk>` below.
2. Install it next to Moonlight (`com.limelight`) and the debug build
   (`io.github.magalz.borealis.debug`):

   ```sh
   adb -s <serial> install <release-apk>
   ```

3. Expected: the install succeeds, the three apps are installed side by side, and
   Borealis starts.
4. With the release build, pair (3.1), stream (3.9) and export diagnostics (3.14).
   Expected: each step works as in the debug build.
5. `TODO(verify)`: whether this smoke test runs on both devices.
6. Evidence: `adb -s <serial> shell dumpsys package io.github.magalz.borealis`
   (the `versionName` and the commit), the logcat capture and a screenshot (see
   section 5).

### 3.19 Sprint 6 checks

Run these on the S22 phone and the Google TV Streamer with the Sprint 6 build.
Record each item as `pass`, `fail` or `not applicable`, with a short note for
each `fail`.

1. Settings, every row: the D-pad two-pane layout on the TV, and the phone list.
   - The Resolution and Frame rate lists match the device.
   - Changing Resolution or Frame rate returns Bitrate to "Automatic".
   - Turning Unlock all frame rates on and off changes the Frame rate list.
   - HDR shows only on HDR displays.
   - The On-screen controls group appears only on the phone: check Opacity, and
     that Reset layout asks first.
   - Codec, Flip face buttons, Deadzone and Play audio on the PC take effect in a
     stream.
2. Upgrade: Verbose logging and Mask addresses, switched on in the Sprint 5 build,
   are still on after installing the Sprint 6 build.
3. Privacy and diagnostics:
   - phone: Export opens the share sheet;
   - TV: Export saves, and the "Diagnostics saved" dialog shows the location and
     the `adb pull` command;
   - Send to phone: scan the QR code with the phone and download, and check the
     Expired and No network states;
   - Audit trail: lists pairing, launch and stream events, masks addresses with
     Mask addresses on, and Erase asks first.
4. Follow-ups:
   - (a) On the TV, the Add host keyboard opens on OK, not when the field gets
     focus. The comment of `AddHostScreen` says so. Sprint 5 (section 10, R1)
     saw it open on focus. Whether `SoftwareKeyboardController.show()` opens the
     Google TV keyboard is checked on the device. UC-008 wants the keyboard to
     open on OK on a TV.
   - (b) An RTSP -1 failure shows no firewall hint.
   - (d) With the USB driver setting off, the USB attach dialog does not appear.
   - (e) The pinned app shortcut icon: the app's box art when the PC sent it,
     otherwise the Borealis monitor icon.
   - (f) A pinned app shows its box art.
   - (g) The performance overlay shows a decode time on the Streamer.
   - (h) An 8BitDo pad on the TV, with the Windows game controller panel (joy.cpl)
     open on the PC:
     - Start or Select alone reaches the PC about 60 ms late;
     - holding Select and Start opens the menu, and no stray press reaches the PC;
     - the quit combo and the Start-hold gamepad mouse still work.
   - (i) Two pads: the menu's Gamepad mouse row shows On when either pad emulates
     the mouse.

The UI is in English on a phone set to Portuguese, because translations were
removed (ADR 0055). Expected: no Portuguese text.

### 3.20 Sprint 7 checks

Run these with the Sprint 7 build on the S22 phone and the Google TV Streamer.
Where a step names one device, run it there only. Record each item as `pass`,
`fail` or `not applicable`, with a short note for each `fail`. For a
USB-driver pad, turn USB driver for Xbox controllers on in Settings, Gamepad.
For a system pad, turn it off. Say which kind each run used.

1. Pointer speed, on the Streamer with a pad. Turn Gamepad mouse on. Keep
   Gamepad mouse speed at 50 % for the first runs. Open the PC's Windows game
   controller panel (joy.cpl) when a step checks that no button reaches the PC.
   - Default: move the left stick slowly, then to full deflection. Expected: the
     pointer moves smoothly from the first move, with no jump at the start.
   - Deadzone: push the stick just past the deadzone and hold it. Expected: the
     pointer moves slowly, and does not stay still.
   - Slow diagonal: hold the stick at a slow diagonal. Expected: the pointer
     moves on both axes and keeps the diagonal.
   - RB precision: hold the stick at full deflection, then hold RB as well.
     Expected: the pointer moves at about a quarter of the speed while RB is
     held. No button press shows in joy.cpl.
   - Slider: in Settings, Input, set Gamepad mouse speed to 10 %, then to 200 %,
     and start a stream each time. Expected: the pointer is slow at 10 % and
     fast at 200 %. A change made during a stream does not change that stream.
   - Menu row: open the menu with Back. Expected: Pointer speed shows under
     Gamepad mouse. Choose Slow, then Normal, then Fast, and move the stick at
     each. Expected: about half, the setting, and twice the speed. Turn Gamepad
     mouse off in the menu: the row goes. End the stream and start a new one:
     the row shows Normal.
2. Right-stick scrolling, with Analog scrolling at Right (the default). In a
   PC app that scrolls, such as a browser page, hold the right stick up and
   down. Expected: the page scrolls. Compare Slow and Fast in the menu row.
   Expected: Fast scrolls faster than Slow, as the pointer does.
3. The quit combo.
   - USB-driver pad: press Start, Select, LB and RB together, then let all four
     go. Expected: the stream ends once all four are let go. Hold Start alone
     for the combo: the gamepad mouse must not turn on. Check on the PC that the
     app still runs; the combo leaves the stream only.
   - System pad: the same four buttons, then let all four go. Expected: the
     stream ends. Then check the Start and Select taps of 3.19 (h).
4. The decode time.
   - On the Google TV Streamer (MediaTek decoder) and on the S22: turn the
     Performance overlay on, in Settings or in the menu, and start a stream.
     Expected: the decode time shows a number in milliseconds with one
     decimal ("Decode 0.4 ms"), not "—". Record the number.
   - Verbose logging: in Settings, Privacy and diagnostics, turn Verbose logging
     on. Start the logcat capture of 1.4 and run a stream for about 10 seconds.
     Expected: a `Decoder window` line at DEBUG, about once a second, with the
     tag `Borealis.VIDEO`. Its fields are `codec`, `in`, `out`, `exact`,
     `truncated`, `zero`, `ahead`, `older`, `unmatched`, `decoded`,
     `decode_avg_us`, `decode_min_us` and `decode_max_us`. Record `in`, `out`,
     `exact` and the three decode values. A decoder that echoes the timestamps
     has `exact` equal to `out`.
5. Visual refinement. Run on the Google TV Streamer, and on the S22 where a
   step says so. Record each item as `pass`, `fail` or `not applicable`.
   - Dialogs share one frame: Compact 420 dp, Standard 560 dp and Wide 720 dp
     on a TV. On a phone the width is the window less 16 dp on each side, when
     that is narrower. Open Forget, Erase (in Privacy and diagnostics), Saved
     with Send to phone, About, Host details and App details, one at a time.
     Expected: each dialog has one of the three widths. Simple confirmations are
     Compact, with the focus on the safe action. For Erase, the safe action is
     Cancel, and Erase is in the danger tone.
   - Settings gear and rail: on the TV, the Hosts rail is 220 dp wide and shows
     the Settings gear. Expected: the gear opens Settings.
   - Back arrows and chevrons: open a screen with a back arrow and a Settings row
     that opens something. Expected: the back arrow and the chevron look the
     same on every screen.
   - Host cards: a host card is one focus stop, with no action button. OK, or a
     tap, runs its action: open when the host is online and paired, pair when it
     is not paired, and wake when it is offline. Hold OK, or long-press the card,
     to open its options. On the TV, also press X or Menu on a pad: the options
     open. Expected: each action runs as described, and the options open only
     from the hold, the long press, X or Menu. On the TV, the cards have equal height
     (at least 176 dp, `size.host-card.height-tv` in `design/tokens.json`), so a
     row lines up. On a handheld and on a phone, the cards size to their content
     (Sprint 9, issue #25; checked in 3.22 step 10). With a pad connected in
     landscape, the S22 is a handheld (step 7).
   - Aurora loader: open Hosts, Apps and Pairing while each one loads. Expected:
     the same aurora loader on all three.
   - Pairing check: on Pairing, the PIN is centred with its line below it. When
     the pairing succeeds, "Paired" is centred and the check is drawn once.
   - Error actions: force a connection error. Expected: on the S22 the actions
     stack, in two rows. On the TV they stay in one row.
   - TV keyboard row: open the keyboard from the Add host field. Expected: the
     command row under the keys is centred.
   - Held keys, on the TV. Hold OK on an app tile in Library, Apps, and keep it
     held while the app actions sheet opens. Expected: the sheet stays open when
     OK is let go, and nothing runs. A fresh press of OK then chooses an option.
     Then, in a stream, open the in-game menu and hold OK in the open menu, then
     let it go. Expected: nothing runs on the release. A fresh press of OK acts
     on the focused row.
   - Held keys on a host card: on an online, paired host card, press OK. Expected:
     the app list opens. Then hold OK on a host card. Expected: only the host
     options open, and the release runs nothing.
   - Held keys are not consumed for the system keys (volume, media, channel,
     mute, headset). Press one while a sheet is open. Expected: the key still
     works.
6. The USB dialog on the Streamer (R5a). Fixed in Sprint 7 (issue #16, merge
   `0ad99565`). On a TV the attach dialog is not offered. The permission dialog
   is asked once, only after the stream shows its first frame. Check each step
   with the USB driver on.
   - Clear the logcat buffer and start the capture of 1.4 on the Streamer, with
     the USB driver on.
   - In the Library, plug in the 8BitDo receiver, or switch the pad on and off.
     Expected: no attach dialog appears. The receiver changes its identity by
     itself (idle `2dc8:6013`, active `2dc8:310b` XInput). The attach lines can
     still appear in logcat. They are logged by Android's system server with the
     tag `UsbHostManager` ("USB device attached", "Removed device at"); it is not
     a Borealis class.
   - Start a stream. Expected: the USB permission dialog appears only once the
     picture shows, not before.
   - During the stream, switch the pad off and on. Expected: one dialog, the
     permission dialog. Accept it. Expected: the pad works after the accept.
   - End the stream. Expected: no attach or remove line appears at the end of the
     stream.
   - On a phone, the attach dialog is unchanged. Note what it shows, if it does.
7. The handheld with a Bluetooth pad, on the S22 in landscape. A window 600 dp
   or wider is a handheld while a game controller is connected. Use a pad that
   has a hat D-pad, such as the 8BitDo Pro 3 or the 8BitDo Ultimate 2, paired
   over Bluetooth. A Bluetooth pad is always a system pad: the USB driver
   setting does not apply to it.
   - Layout: with the pad off, open the Library. Switch the pad on. Expected:
     the Library switches to the handheld layout, with a rail of Hosts, Add
     host and Settings, and host cards that size to their content (Sprint 9).
     Switch the pad off.
     Expected: the phone layout returns. Neither change needs the app to be
     reopened.
   - Stream: start a stream with the pad only, on a host card, then Desktop.
     Expected: the stream starts. Hold Select and Start: the menu opens.
     Expected: Gamepad mouse on shows the Pointer speed row, with Slow, Normal
     and Fast. Move the pointer with the stick and hold RB: the pointer moves
     at a lower speed while RB is held. Scroll with the right stick in a PC app
     that scrolls. Expected: the page scrolls. Open the keyboard. Expected: it
     shows over the video, not docked under it.
   - Quit: press Start, Select, LB and RB together, then let all four go.
     Expected: the stream ends. No capture is taken during the stream, because
     it would show the PC screen.

### 3.21 Sprint 8 checks

Run these with the Sprint 8 build on the S22 phone and the Google TV Streamer.
Sprint 8 removed and reworked code that these paths use, so this is a smoke
round, not a full pass. Record each item as `pass`, `fail` or `not applicable`,
with a short note for each `fail`. Where a step names one device, run it there
only.

1. Library. Open Hosts and Apps on each device. Expected: both screens load,
   and the host cards and app tiles respond as they did in Sprint 7.
2. Start and end a stream. Start an app from the Library, wait for the first
   frame, then end the stream from the in-game menu. Expected: the stream starts
   and ends as in 3.9 and 3.10.
3. Pads. Stream with a system pad, then with a USB-driver pad (turn USB driver
   for Xbox controllers on in Settings, Gamepad). Press Start, Select, LB and RB
   together, then let all four go. Expected: the stream ends for both pads, as
   in 3.20 step 3.
4. Mouse capture. On a stream with a mouse, move the pointer. Expected: the
   pointer is captured and moves the PC pointer. End the stream. Expected: the
   pointer is released. Only the native pointer capture provider remains.
5. On-screen keyboard. In a stream, open the Borealis keyboard from the in-game
   menu, and type a few keys. Type only into a test file on the PC, for example
   an open Notepad file (section 5). Expected: the keys reach the PC.
6. Decode overlay. Turn the Performance overlay on, start a stream, and read the
   decode time. Expected: a number in milliseconds, as in 3.20 step 4.
7. TV channel and box art (Streamer only). The Apps screen shows initials until
   Phase 3, so check the posters through the provider. `<host-id>` below is the
   unique ID of the host, not its address (`<host>` is the address), and
   `<app-id>` is the number of an app. The debug build has the package
   `io.github.magalz.borealis.debug`.
   - Find the IDs of the cached posters. The first command lists the host IDs,
     the second lists the files `<app-id>.png` of one host:

     ```sh
     adb -s <serial-tv> shell run-as io.github.magalz.borealis.debug ls cache/boxart
     adb -s <serial-tv> shell run-as io.github.magalz.borealis.debug ls cache/boxart/<host-id>
     ```

   - Read the poster of a cached app through the provider. Expected: the PNG of
     the cache file, byte for byte. Check it by comparing the md5 of what
     `content read` returns with the md5 of the cache file read through
     `run-as`. The two sums must be equal:

     ```sh
     adb -s <serial-tv> shell "content read --uri content://poster.io.github.magalz.borealis.debug/boxart/<host-id>/<app-id> | md5sum"
     adb -s <serial-tv> shell run-as io.github.magalz.borealis.debug md5sum cache/boxart/<host-id>/<app-id>.png
     ```

   - Expected: a `FileNotFoundException` for an app ID that is not a number.
   - Google TV home screen: section 11 found that it shows no third-party
     channels, so no Borealis channel is expected there. If one shows, its
     posters load too.

   `PosterContentProvider` and `DiskAssetLoader` changed in Sprint 8.
8. Decoder crash notice. There is no safe way to make the decoder crash on
   purpose, so this step runs only if the notice appears by itself. Expected: it
   has an OK button and no Help button. `UpstreamSeamsTest` covers it in the
   unit tests.
9. Debug APK. Install the debug APK over the installed build with
   `adb -s <serial> install -r <apk>`, without uninstalling. Expected: the
   install succeeds, the package is `io.github.magalz.borealis.debug`, and the
   launcher label is `Borealis Debug`, as in 1.2 step 4.
10. Evidence: for each item, the note above. A screenshot is taken only where
    it shows no address, host name, PIN or PC screen (section 5), and the logcat
    capture of 1.4.

### 3.22 Sprint 9 checks

Run these with the Sprint 9 build on the Google TV Streamer and on the S22 in
landscape with a pad. The S22 with a pad is the owner's handheld. Sprint 9
reworked Settings, added the background and changed Quit and the pad rules, so
this is a full pass of those paths. Record each item as `pass`, `fail` or `not
applicable`, with a short note for each `fail`. Where a step names one device, run
it there only. The Streamer shows nine Settings groups, because it has no
touchscreen and so no On-screen controls group. The S22 shows ten.

A debug build that was just installed runs slower until the JIT has warmed up.
Before the Settings steps, open Settings and move through every group a few
times. Section 14 says how the group switch was measured.

Steps 1 to 9 start on the Streamer; steps 5 and 9 also use the S22. Steps 10 to
17 run on the S22 in landscape with a Bluetooth pad, which is a system pad,
except where a step says otherwise.

1. Settings, opening and groups.
   - Open Settings from the rail with the D-pad. Expected: focus lands on the
     Stream group, not on the rail item.
   - Expected: the list shows Stream, Video, Input, Gamepad, Audio, Advanced,
     Appearance, Privacy and diagnostics and About, all whole inside the window,
     with no scrolling. Moving down the groups does not scroll the list.
   - Press Left on the group. Expected: focus returns to the Settings item of the
     rail.
2. Settings, moving between groups.
   - Press Down and Up over the groups. Expected: the pane changes together with
     focus, and a switch feels instant. There is no wait.
   - Hold Down over the groups, through Privacy and diagnostics to About, and
     back with Up. Expected: no stutter. Privacy and diagnostics may take a
     moment the first time, because its pane is built when it is selected (about
     230 ms in section 14).
   - Press Down once and then Right at once. Expected: Right enters the first row
     of the new group, not of the group left behind, and focus is not lost.
   - In a group with several rows, press Right and scroll down with the D-pad.
     Move to another group and back. Expected: the group opens at its top.
   - Change a switch in one group and move to another group. Expected: the
     switches of the other group show their own state, and no thumb slides.
   - Left from a row returns to the selected group.
3. Appearance, Background.
   - Select the Appearance group, then the Background row. Expected: the row shows
     Aurora curtains. Its list offers, in this order, Aurora curtains, Soft glow,
     Northern lights, Light mist, Flowing light, Starfield and Off, with Aurora
     curtains focused.
   - Choose each of the seven styles in turn. Expected: the background behind
     Settings changes at once, with no restart. Off is the plain page colour. The
     four clips (Northern lights, Light mist, Flowing light and Starfield) play and
     loop without a visible seam. Their still shows until the clip plays. Aurora
     curtains and Soft glow move slowly. Record any stutter, and the style.
   - Choose Starfield, leave Settings and come back, then stop the app (`adb -s
     <serial-tv> shell am force-stop io.github.magalz.borealis.debug`) and open it
     again. Expected: the choice is kept.
   - Set the style back to Aurora curtains.
4. The background across the screens, and not in a stream.
   - Choose Northern lights. Open Hosts, Apps, Add host, Settings and Privacy and
     diagnostics, then the Audit trail. Expected: the background shows behind
     each of them. The rail keeps its own colour. No screen shows a page colour of
     its own.
   - Move between the screens. Expected: the screen that is left goes at once and
     the next one fades in over about 150 ms, with no frame that shows two
     screens one over the other.
   - Start a stream. Expected: no background shows on the Starting screen or in
     the stream, and the stream runs as before. During the stream the Library is
     stopped, so no player of the background runs (`adb -s <serial-tv> shell
     dumpsys activity activities` shows `LibraryActivity` as stopped;
     `TODO(verify)`: the exact line). End the stream. Expected: the background
     plays again.
   - Turn the system animations off (Developer options, Animator duration scale
     off, or `adb -s <serial-tv> shell settings put global animator_duration_scale
     0`). Stop the app and open it again. Expected: Aurora curtains is one still
     frame, and a clip style shows its still, with no movement. Turn the
     animations back on (`1`).
5. Quit texts. Run the game part first, then the Desktop part. The owner picks
   the game (an app that is not Desktop) and ends it in their own way, saving
   first, before the Desktop part.
   - Game, in the stream: start the game on the Streamer and open the in-game
     menu. Expected: "Quit `<game>`" with "Closes `<game>` on the PC." and
     "Unsaved progress in it is lost." on two lines. Choose it. Expected: the
     confirmation is titled "Quit `<game>`?" with the same two lines as its body,
     and Cancel has the focus. Choose Cancel; do not confirm. Disconnect is
     unchanged ("`<game>` keeps running on the PC"). Leave with Disconnect.
   - Game, in Apps: open the actions of the running game. Expected: Quit has the
     two game lines. Then open the actions of another app. Expected: "Quit
     `<game>` and start `<other>`" says "Closes `<game>` on the PC first." and
     "Unsaved progress in it is lost." Its confirmation is titled "Quit
     `<game>`?" with the consequence as its body. Choose Cancel.
   - Game, conflict dialog: with the game still running, start another app of the
     same host on the S22. Expected: "An app is already running", and the warning
     reads "Quitting ends the stream on the other device and closes the app." and,
     on a second line, "Unsaved progress in it is lost." Cancel has the focus.
     Choose Cancel. The owner then ends the game.
   - Desktop, in the stream: start Desktop on the Streamer and open the in-game
     menu. Expected: "Quit Desktop" with "Ends the stream." and "The display and
     controls go back to the PC." on two lines. The confirmation is titled "Quit
     Desktop?" with the same body. Choose Cancel, then leave with Disconnect.
   - Desktop, in Apps: open the actions of Desktop. Expected: Quit has the two
     Desktop lines. Open the actions of another app. Expected: "Quit Desktop and
     start `<other>`" says "Ends the stream first." and "Nothing is lost." Choose
     Cancel.
   - Desktop, conflict dialog: with Desktop still running, start another app on
     the S22. Expected: the warning reads "Quitting ends the stream on the other
     device." only. Choose Cancel.
   - Finally, on the Streamer, quit Desktop and confirm. Expected: "Quitting
     Desktop…", then the Library with "Nothing running".
6. Host details. Open the host options of the PC and choose Details. Expected:
   - plain lines: `Name`, `Status`, `Address`, `Other addresses` when the host has
     any besides the one in use, `Paired`, `MAC address (for wake)` and
     `Running` while an app runs. A line whose value is not known is missing. The
     status is `Online`, `Offline` or `Checking…`;
   - the address has no port when it is the default HTTP port;
   - no UUID, and no `null` or `OFFLINE` text;
   - the capability block follows after a blank line, with its ports (3.4).

   The dialog shows addresses and the MAC address of the PC: hide them in any
   capture (section 5).
7. The Starting screen. Start a stream. Expected: the Starting screen shows its
   steps, including "Preparing the display", and no "The host is preparing the
   display." text appears over it or over the stream at any time (3.9 step 2).
8. Send to phone, the two states that no round has run. Export the bundle (3.14
   step 7) and choose Send to phone, then do not download.
   - Expired: wait 5 minutes. Expected: "The link expired. Try again for a new
     one."
   - No network: the owner turns the Wi-Fi of the Streamer off, then opens Send to
     phone again. Expected: the dialog says "This device is not on a local network,
     so a phone cannot reach it. Use the adb command below instead." and shows the
     adb command. ADB runs over Wi-Fi, so the connection drops: read the
     result on the screen, then turn the Wi-Fi on and connect again (1.1 step 9).
     Do not change any other network setting.
9. The rows of section 12 that no round recorded (F15 and F16). Run the visual
   items of 3.20 step 5 for them: the dialog frames of Forget, Saved with Send to
   phone, About, Host details and App details, on the Streamer; and the Aurora
   loader, the PIN and "Paired", the error actions, the TV keyboard row and the
   phone host cards at their content size, on the Streamer and the S22.
10. Host cards and the phone bar gap.
    - Connect the pad and open Hosts. Expected: the layout is the handheld layout,
      with the rail, and the host cards follow their content: no card has empty
      space under its last line. Compare with the Streamer, where the cards of a
      row have equal height (at least 176 dp).
    - Switch the pad off and turn the phone to portrait. Open Apps, Settings,
      Privacy and diagnostics and the Audit trail. Expected: the back arrow, the
      title and the actions have the same 4 dp between them on all four. The title
      starts at the same distance from the arrow on each.
11. Fn 123. In a stream, open Keyboard from the in-game menu. Expected: the
    bottom row reads Ctrl, Win, Alt, Space, Tab and "Fn 123". Tap it. Expected: the
    digits 1 to 0, F1 to F10 and the arrows with Home, End, PgUp, PgDn and Del
    show, and "Fn 123" shows as on. Tap it again. Expected: the letters return. Type
    only into a test file on the PC (section 5).
12. A keyboard alone. Pair the AULA F75Max over Bluetooth and keep the pad off, in
    landscape.
    - Open the Library. Expected: the phone layout stays, with no rail. Connect and
      disconnect the keyboard: the layout does not change.
    - Clear logcat, start a stream and end it. Expected: no line `Creating
      controller context for device: AULA` with the tag `Borealis.UPSTREAM`.
    - Switch the pad on. Expected: the layout becomes the handheld layout, and a
      stream creates a controller context for the pad only.
13. The quit combo, in the order that Sprint 8 found. Turn Gamepad mouse on in
    Settings, Input, so that a long Start hold could toggle it. Start a stream
    with the pad, a system pad. Press Start, Select, LB and RB together.
    - Let go of LB and RB first, keep Start and Select held for more than a
      second, then let go of them. Expected: the stream ends once all four are
      let go. The menu does not open. Steam does not open on the PC. "Mouse
      emulation is: ON" does not show.
    - Repeat, and let go of Start and Select soon after the bumpers, one before
      the other. Expected: no Guide tap reaches the PC, so Steam does not open.
    - Repeat three more times with different orders of letting go. Expected: the
      same.
    - Hold Select and Start alone for one second. Expected: the menu still opens.
14. The Gamepad mouse speed slider. In Settings, Input, set Gamepad mouse speed
    to 10 %, start a stream, and move the pointer with the stick. Repeat at 200 %.
    Expected: the pointer is slow at 10 % and fast at 200 %. A change made during a
    stream does not change that stream (3.20 step 1).
15. The quit combo on a pad that the app's USB driver holds, on the final build.
    Plug the 8BitDo receiver into the S22, with ADB over Wi-Fi, and turn USB driver
    for Xbox controllers on in Settings, Gamepad. Press Start, Select, LB and RB
    together, then let all four go, once with the bumpers first. Expected: the
    stream ends, the menu does not open, Steam does not open, and the gamepad mouse
    does not turn on or off.
16. The battery saver. Turn the battery saver on and open the Library with a
    clip style chosen. Expected: the clip does not play and its still shows. Turn
    the saver off. Expected: the clip plays. With Aurora curtains, the saver stops
    the movement, and turning it off starts it again.
17. Evidence: for each item, the note above. A screenshot is taken only where it
    shows no address, host name, PIN or PC screen (section 5), and the logcat
    capture of 1.4. Take no capture during a stream, because it would show the PC
    screen.

### Re-check after the follow-ups

Run these on the final build, `5025614e`, and record the results in
[section 14](#14-results-sprint-9). Record each
item as `pass`, `fail` or `not applicable`, as in section 3.22.

1. S22 in landscape, with the pad or the receiver named in each item.
   - (a) With a pad on the USB driver (receiver in XInput mode, the USB driver on):
     open the in-game menu with Select and Start held. Down lands on Keyboard.
     Open it with A. Expected: the covering keyboard opens, and D-pad, A and B
     work. The row ends wrap. B closes it.
   - (b) With the receiver in its other mode (a system pad), switched on after the
     stream started: open the keyboard from the menu. Expected: the keyboard opens
     covering, and the pad navigates it.
   - (c) With the Bluetooth pad: Right on the last key of a letter row, of an Fn
     123 row and of the bottom row goes to the first key. Left on the first key
     goes to the last key. Expected: the same in each row.
   - (d) With the phone in portrait and a pad connected: the keyboard covers the
     stream. While the covering keyboard is open, touches do not reach the stream.
   - (e) The AULA F75Max alone, in landscape: the phone layout, as at `83a6aa66`.
2. Streamer.
   - (f) Settings, About, Open-source licences: Up from Close focuses the text and
     shows its outline. Down and Up scroll it. Down at the end returns to Close.
   - (g) atrace with Aurora curtains (the method of section 14): the work frames
     come about every 33 ms.
   - (h) Settings group switch: still one frame of about 50 to 60 ms.
3. End with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the
   Streamer.

### 3.23 Sprint 10 checks

Run these with the Sprint 10 build on the Google TV Streamer and on the S22,
against LuminalShine 26.10.0-beta.1. Sprint 10 added the glass, the Accessibility
group, the phone Settings sections, OK entering a pane, the rail footer, the quit
notice, the About fixes, the focus after Back from Apps and TalkBack support. The
Streamer shows 10 Settings groups, because it has no touchscreen and so no
On-screen controls group. The S22 shows 11, as sections in portrait and as groups
in landscape with a pad. For the rail, the S22 with a pad is the handheld.
Record each item as `pass`, `fail`, `owner check` or `not applicable`, with a short
note for each `fail`. Where a step names one device, run it there only.

Not runnable: API 28 to 30 (no device), where the halo and the glass with a tint
and no blur have been drawn in tests only. A visual item (the look of the glass,
the halo, the dot shapes, the thickness of an outline) needs a capture or the
owner's eyes. A capture is taken only where it shows no address, host name, PIN
or PC screen (section 5). If a capture is refused, mark the item `owner check`.

A debug build that was just installed runs slower until the JIT has warmed up.
Before the frame-time steps, open Settings and move through every group a few
times. After a fresh install, walk the groups about 12 times (some 200 moves)
before reading the group-move figures of step 2. The morning smoke of section 15
had a median of about 100 ms after two walks, and it settled near 65 ms only
after about 12.

**Frame-time method.** The steps that name a frame rate or a frame time use
`gfxinfo` on the debug package, `io.github.magalz.borealis.debug`:

1. Put the app on the screen to measure, and run
   `adb -s <serial> shell dumpsys gfxinfo io.github.magalz.borealis.debug reset`.
2. Leave the screen at rest for about 8 s, or press the keys of the move.
3. Run `adb -s <serial> shell dumpsys gfxinfo io.github.magalz.borealis.debug framestats`.
   Android keeps only the last 120 frames of a window, so for a sequence of moves
   read it every few moves (the round of section 15 read it every 3 moves, 1.1 s
   apart) and merge the readings by `IntendedVsync`.
4. Parse the output. Each window is a `Window:` line, then a `---PROFILEDATA---`
   line, a header of column names separated by commas, one row of integers (in
   nanoseconds) per frame, and a closing `---PROFILEDATA---` line. Keep the rows
   that have as many fields as the header and `Flags` equal to 0.
   - The duration of a frame is `FrameCompleted` minus `IntendedVsync`. Report its
     p50 (and the p90 and the maximum), in milliseconds.
   - The rate is the number of rows less one over the time from the first to the
     last `IntendedVsync`. On a 60 Hz output, 24 fps alternates frame intervals of
     33.3 ms and 50 ms, so the median interval flips between them: report the rate
     and the mean interval instead.
   - The longest frame after a key is the longest duration among the frames that
     start within 700 ms of a frame that handled input (`InputEventId` not 0; a
     cluster of such frames within 400 ms is one move).
5. The reference figures are in
   [ADR 0057](../adr/0057-glass-surfaces-and-the-accessibility-settings.md): on the
   Streamer with the glass at Standard, Hosts 34.8 ms and Settings 37.0 ms, against
   the budget of 41.7 ms at 24 fps. No script is committed; any parser that does
   the above will do.

Steps:

1. Glass on all seven styles, at each level (Streamer; the S22 for a quick look).
   - Set the background to each of Aurora curtains, Soft glow, Northern lights,
     Light mist, Flowing light, Starfield and Off, and for each look at Hosts and
     Settings with Transparency Standard, Reduced and Off, and with High
     contrast. Expected: the cards, the panels and the rail show the blurred
     background under a tint at Standard and Reduced. Under Off, under High
     contrast and on the plain page (the background Off) they are solid. The
     new panels (the Settings panes, the Privacy card, the Audit panel and the
     Privacy row) are solid `surface` there too.
   - Expected: the Glass tint and Glass blur rows are disabled with "High
     contrast is on in Accessibility", or "Transparency is set to Reduced in
     Accessibility" or "...to Off...".
   - Text is readable on every style. Record the style of any text that is not.
2. Frame time and the pace of the drawn background (Streamer).
   - Aurora curtains at Standard, on Hosts and on Settings at rest. Expected: 24
     fps, with a frame p50 under the budget of 41.7 ms (reference 34.8 and 37.0
     ms).
   - Set Transparency to Off, and then to Reduced. Expected: Off is 30 fps (no
     blur is drawn); Reduced blurs at 48 dp, so it is 24 fps.
   - A clip plays at its own rate, also with Transparency Off, so the 30 fps pace
     of Off applies to the drawn styles only (Aurora curtains and Soft glow). The
     clips of Northern lights and Light mist are 24 fps, and those of Flowing
     light and Starfield are 30 fps, so those two run at 30 fps at Standard too
     ([design/backgrounds](../../design/backgrounds/README.md)).
   - Move between Settings groups with Down and Up, 6 and 6, 1.1 s apart.
     Expected: the longest frame after a move is about the Sprint 9 figure of 47
     to 60 ms. Section 15 measured 64 ms at the median in the night round, and
     about 65 ms at Standard in the morning smoke, against 50 to 54 ms with
     Transparency Off.
3. Dialogs and sheets over the blurred window (Streamer, S22).
   - Open the options of a host (hold OK, or long-press). Expected: no scrim, the
     window behind it is blurred, the panel is in the glass tint, and the
     background is frozen: `gfxinfo` shows no frames while the sheet is open.
     Back closes it, the focus returns to the card, and the frames resume.
4. The Settings groups (Streamer, S22).
   - Streamer: 10 groups, Stream to About, all whole inside the window with no
     scrolling, and no On-screen controls group.
   - S22 in landscape with a pad: 11 groups. In portrait, 11 sections.
5. OK enters the pane (Streamer; the S22 with a pad).
   - On Video press OK, then Enter, then the A button of a gamepad. Expected: each
     moves the focus to the first row, Codec. Left returns to the group.
   - A touch tap on a group (S22) selects it and leaves the focus where it is.
   - Back on a row of the pane leaves Settings for Hosts. It does not return to the
     group. This is by design (`SettingsTvTest`: "Back leaves the screen from the
     rows and from the groups").
6. The rail footer (Streamer, S22 with a pad).
   - Expected: the logo, the name and the version at the bottom of the rail. It
     takes no focus: Down at the end of the rail stays on Settings. In a window too
     short for it, it is not shown. TalkBack reads one sentence, "Borealis, version
     `<version>`".
7. About (Streamer).
   - The Version row has no chevron, and OK on it starts nothing and logs nothing.
   - Open Privacy policy. Expected: it opens in a task of its own, and Back returns
     to Borealis where the browser lets Back leave. The Streamer has only the
     third-party Downloader app as a handler, which keeps Back: use Home and open
     Borealis again, which comes back on the About pane. This is a limit of that
     environment.
8. The licence text in a short window (S22 in split screen).
   - Open Settings, About, Open-source licences. Expected: the text stays above
     Close, and scrolls with the D-pad on a TV.
9. Back from Apps (Streamer, S22).
   - Streamer: open the apps of the second host and press Back. Expected: that card
     has the focus. Repeat after pairing a host, after a rotation of the S22 with a
     pad, after Cancel on Add host (it focuses the card that had the focus), and
     when the host was forgotten meanwhile (the first card).
   - S22, handheld: a tap on a card is enough to focus it on Back. On a phone in
     touch mode no card is focused.
10. Notices (Streamer, S22).
    - A snackbar is as wide as its text, centred, not full width.
    - Start Desktop and open the menu. Quit is the last row of the menu, which
      opens with the focus on "Back to stream": reach Quit with repeated DOWN, or
      select it by its label, and do not count on a fixed number of presses. Then
      OK. The confirmation opens with Cancel focused, so RIGHT and OK confirm.
      Expected: "Quitting Desktop…" shows, the stream ends, and the Library shows
      "App quit." once. It is shown once and not again. "Quitting `<app>`…" stays
      on screen until `/cancel` answers: about 17 s once in the night round of
      2026-10-21, and 5.5 to 6.7 s in the morning smoke (5 to 7 s on 26.09.1).
11. The phone sections (S22, portrait).
    - Settings opens with all 11 sections collapsed. Open two, go into Privacy and
      diagnostics and press Back. Expected: the same scroll position, and the two
      sections still open. Rotate the phone. Expected: they are still open.
12. The Accessibility settings, live (Streamer, S22).
    - Change each of Reduce motion, Transparency, Thicker focus outline, Text
      size, High contrast and Colour-blind palette in turn. Expected: the Library
      and Settings change at once. High contrast disables Transparency, Thicker
      focus outline, Glass tint and Glass blur with a note. Text size 130 % grows
      the text and the lists scroll or wrap, and no text runs out of its card.
      Reduce motion On stops the background (0 frames in 8 s).
    - Loose text over the background (titles, section labels, counts, hints) has the
      halo and stays readable. The icons on the background (the back arrow, the
      Hosts bar actions, the show-hidden toggle) have it too. The Address field of
      Add host is a glass field with its outline.
    - Set every setting back as it was.
13. The High contrast dim over a clip (Streamer).
    - Choose Northern lights, then turn High contrast on. Expected: the clip keeps
      playing, dimmed, and the text over it is readable.
14. TalkBack (S22 and Streamer; the owner).
    - Headings: the titles of Hosts, Apps, Add host, Pairing, the Audit trail and
      Settings, and the section labels, are read as headings and TalkBack's heading
      navigation reaches them.
    - A sheet, a dialog, the in-game menu and the keyboard say what they are when
      they open; the options of a host say its name.
    - A host card is read as one sentence, with its status and "Running Desktop"
      when an app runs. A pairing step is read as one thing. A wrong PIN is
      announced when it appears.
    - The two Off segments of the menu are told apart by their row.
    - Large text: set the system font size to the largest that the device offers
      (the tests use a scale of 2.0). Expected: no text of the Library, Settings,
      Privacy or the Audit trail is cut off.
    - Touch targets on the S22 are at least 48 dp. The keys of the keyboard on the
      phone are an accepted exception.
    - The segments and the keys are still lifted when focused, so the order in which
      TalkBack goes through a row of them may differ from the drawn order. Record
      what it does.
15. LuminalShine 26.10.0-beta.1 (Streamer, S22).
    - Pairing: a new device pairs, with a wrong PIN once. Expected: the new request
      identities and the exact 4-digit PIN check do not change what the user sees.
    - A second device during a launch (#203): start an app on the Streamer, and
      open the same host on the S22 while the launch is setting up. Expected: the
      S22 lists the apps, and neither device logs a retry, the 3 s wait before
      `/resume` or a 503. Record whether the `/serverinfo` retry (3 attempts in
      about 25 s) and the 3 s wait still trigger on this host.
    - Teardown and reconnect (#198, #204): end a stream with Disconnect and with
      Quit, and start again at once. Record any hang, and whether the host process
      stays up.
    - Forget a host that is paired. Expected: Forget completes, and the client still
      handles the host's answer to `/unpair` for an unknown path (according to its
      release notes, #200 makes the host send one framed response; 26.09.1 sent
      stray bytes after it).
    - Host details: unchanged (Status, Paired, `Host software: Sunshine-compatible,
      version 7.1.431.-1`, the codecs), with no error because of
      `LuminalShineVersion`.
16. End with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the
    Streamer.

### 3.24 Sprint 11 checks

Run these with the Sprint 11 build on the Google TV Streamer and on the S22. Sprint 11
changed the TV text size, the fonts, the accent colour, the Online dot, the background
intensity, the About links on a TV, the text spacing, the card density and the Sprint 10
follow-ups. Steps 8 and 9 cover the text spacing and the card density.
Record each item as `pass`, `fail`, `owner check` or `not applicable`, with a short
note for each `fail`. Where a step names one device, run it there only.

Not runnable: API 28 to 30 (no device). A visual item (the look of a font, the accent,
the dot shadow, the dimming of the background) needs a capture or the owner's eyes. A
capture is taken only where it shows no address, host name, PIN or PC screen (section
5). If a capture is refused, mark the item `owner check`. The frame-time method of
section 3.23 applies to any step that names a frame rate.

Steps:

1. TV text size (Streamer).
   - Expected: on the TV, body text is 16 sp and the smallest text is 13 sp. Hosts,
     Settings and the rail read at those sizes.
   - Settings on the TV: the list scrolls with the focus where the groups do not fit
     the window, and the focused group stays in view. Down from Stream to About moves
     through every group.
   - Handheld (S22 in landscape with a pad): the text keeps the handheld sizes, 15 sp
     for body text and 12 sp for the smallest. Owner check.
2. Font choice (Streamer, S22).
   - Settings, Appearance, Font. Expected: seven choices, IBM Plex Sans (the default),
     Atkinson Hyperlegible Next, Luciole, Lexend, Andika, B612 and the system font.
     Each has a purpose line under its name, and each name is drawn in its own font.
   - Choose each font in turn. Expected: the Library and Settings change font at once,
     with no restart, and no text is cut or ends in an ellipsis.
   - The codes use the font's monospaced companion (Atkinson Hyperlegible Mono,
     B612 Mono, or IBM Plex Mono for the others): the PIN on Pairing, the host
     addresses, the chips, the performance overlay and the adb command. Owner check.
   - The on-screen keyboard (S22, in a stream): the keys use the text font, and the key
     shortcut chips use the codes font.
   - Open About, Open-source licences. Expected: the licence of every font is listed,
     and NOTICE credits them.
   - Set the font back to IBM Plex Sans.
3. Accent colour (Streamer, S22).
   - Settings, Appearance, Accent colour. Expected: Violet (the default), Teal and
     White. Choose Teal, then White, then Violet.
   - Expected: the selected labels (segment, chip, rail item, Settings group, choice
     sheet), the text button label, the current step number, the latched key label and
     the focus outline follow the accent. The drawn backgrounds keep the violet.
   - White: the selected item has a 3 dp bar at its start edge (left in left-to-right
     layouts, right in right-to-left). Owner check.
   - Where a snackbar with an action shows, its action is in `accent-inverse`. Owner
     check.
   - Set the accent back to Violet.
4. The Online dot shadow (Streamer, S22).
   - Hosts with an online host: the dot has a soft dark shadow round the dot and on
     the card glass. On the S22 it is in the page colour and shows on the glass, and
     not on the Apps title, where the dot sits on the page. On the Streamer it is
     black and a little wider (10.75 dp from the centre of the dot), because the TV
     glass is darker, and it shows faintly on the Apps title over the page. Expected
     on the Streamer: a dark ring about as clear as the S22's, that ends before the
     "Online" text. The shadow does not move. The owner confirms the look by eye.
   - Set High contrast on. Expected: the shadow is not drawn. Set it off again. Owner
     check.
   - Known limitation to note, not a fail: the Apps title dot on the animated background
     has no glass, and its 3:1 there is not measured.
5. Background intensity (Streamer, S22).
   - Settings, Appearance, Background intensity: 100, 75, 50 and 25 %. Expected: the
     background darkens at each step, at once, with no restart.
   - At 25 %, text on the background and on the glass is readable. Owner check.
   - With High contrast on, the steps change nothing: its dim of 0.85 is stronger than
     every veil.
   - Set the intensity back to 100 %.
6. About links on a TV (Streamer).
   - About, then a link (Source code or Privacy policy). Expected: a dialog opens with
     the URL and a QR code. No browser opens on the TV.
   - Read the QR code with a phone camera (S22). Expected: it opens the same URL.
   - Back closes the dialog, and the focus returns to the link.
   - Owner check for the size and the quiet zone of the code.
7. Sprint 10 follow-ups (Streamer, S22).
   - The ATF check of Hosts with a snackbar is in the test suite. It has no device step.
   - The rail footer with the version: section 3.23, step 6.
   - The repeated paths in `design/icon/generate.py` are build tooling. They have no
     device step.
8. Text spacing (Streamer, S22).
   - Settings, Accessibility, Text spacing: Normal, Wide and Wider. Choose Wide, then
     Wider. Expected: the words of Hosts, Settings and Privacy sit further apart than
     their letters, and the chips, the step numbers, the performance overlay, the rail
     version and the font picker preview take the spacing too. No text is cut or ends in
     an ellipsis. Owner check.
   - Expected at Wider: a value row of Settings stacks its value under the text when the
     longest word does not fit, and a slider value takes at most 40 % of its row.
   - Stream on a narrow phone at Wider, at the largest text: the keyboard's chips go under
     the shortcuts when they would leave less than a quarter of the row, and the
     performance overlay scales down to the room it has. Both stay readable. Owner check.
   - Expected: the text fields show no word spacing while typing; their labels do.
   - Set Text spacing back to Normal.
9. Card density (Streamer, S22).
   - Settings, Appearance, Card density: Comfortable, Compact and Dense. Expected: Hosts
     and Apps show one column more at Compact and at Dense: 4 hosts and 6 apps on the
     TV, against 3 and 5 at Comfortable.
   - Dense: the card padding is smaller, the Continue cover on Hosts is 44 dp, and the
     cards of a row on the TV have the same height. The gutter of the screen is the same.
     Owner check.
   - Change the density with a card focused. Expected: the screen re-lays out at once and
     the focus stays on the same card.
   - S22 at the largest text in Dense: the host detail line wraps, and a Running badge
     with no room for its label shows its dot alone. Known limitation, not a fail: an app
     name under a cover stays one line with an ellipsis, so a long name is cut at the
     largest text on a 4-column phone.
   - Set Card density back to Comfortable.
10. End with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

### 3.25 Sprint 12 checks

Run these on the Google TV Streamer, with the owner's OK, and on the S22. Sprint 12
converted the inherited Java to Kotlin for the network, host, support and stream
connection code. A conversion keeps behaviour (ADR 0059), so the steps check that
the behaviour kept. Record each item as `pass`, `fail`, `owner check` or `not applicable`, with a
short note for each `fail`.

Not runnable: nothing in this section needs a device that is not listed. Add host
manual entry and the pairing and Wake-on-LAN steps need the owner, because they need
the host and its PIN. Do not record a host name, an address, a MAC address or a PIN.

Steps:

1. Upgrade in place (Streamer, S22). Do this first, and it matters most.
   - Install the `main` build, with data. Pair one host and pin one shortcut, and
     note the settings. Install the phase build over it without clearing the data.
   - Expected: the saved hosts are still there and still paired, with no PIN asked.
   - Expected: the host still sees the same client. Its identity is the certificate;
     since Sprint 18d the app neither reads nor sends a stored client id.
   - Expected: the settings (resolution, bitrate, frame pacing and the others) are
     unchanged.
   - Expected: the pinned shortcuts and the TV channel entries still start the right
     game. The Google TV Streamer shows no app channels (section 11), so on it the
     channel entries do not apply, and only the posters are checked, through the
     provider (3.21, step 7).
2. Discovery (Streamer, S22).
   - Expected: mDNS finds the host on the local network.
   - Add host manual entry: owner check.
3. App list and box art (Streamer, S22).
   - Expected: the app list of a paired host loads, and the box art shows for each app.
     Until Phase 3 the Apps grid shows each app's initials instead (owner, 2026-10-24).
4. Short stream (Streamer, S22).
   - Launch an app, then Resume it, then Quit. Expected: each step works, with no error
     dialog.
   - Expected: the performance overlay shows the chosen resolution, fps and bitrate.
   - Expected: input works in the stream from a keyboard, from a pad and from touch.
   - To check audio, play a sound on the PC during the stream: the host sends no audio
     while the PC is silent.
5. Logs (Streamer, S22).
   - Expected: the output of `LimeLog` still reaches `BorealisLog`, as seen in the
     logcat capture of section 1.4.
   - Expected: the log has no PIN, token, key, certificate, address or host name.
     Owner, 2026-10-24: local addresses and host names may appear; public and overlay
     addresses may not, and are masked from Sprint 19.
6. Owner UAT (owner).
   - Pairing, including a wrong PIN on `26.10.0-beta.1`.
   - Forget, then pair again.
   - Wake-on-LAN.
7. End with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

### 3.26 Sprint 13 checks

Run these on the Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for
the TV. Sprint 13 converted the inherited input code to Kotlin: the keyboard and mouse
capture, the touch contexts, the USB drivers, the on-screen controller and
`ControllerHandler` (ADR 0059). A conversion keeps behaviour, so the steps check that the
behaviour kept. Record each item as `pass`, `fail`, `owner check` or `not applicable`, with
a short note for each `fail`.

The physical actions need the owner: the pads, the keyboard and the touch. Do not record a
host name, an address, a MAC address or a PIN.

Two corrections from the round are applied below:

- The touch mode defaults to the trackpad, because the setting is on by default.
- The trackpad drag is a press and hold of about 650 ms without moving, then a move
  (`DRAG_TIME_THRESHOLD` in `RelativeTouchContext.kt`). It is not a double tap and hold.

Superseded in Sprint 17b: see 3.33, step 14 (double tap and hold).

Steps:

1. Update in place (S22, TV).
   - Install the phase build over the Sprint 12 build, with the data kept.
   - Expected: the Library opens, and the startup log reads `commit=` with the revision
     of the build.
2. Touch, absolute (direct) mode (S22).
   - Set Touch to direct in Settings, not in the stream menu. A choice in the stream menu
     lasts for that session only. Leave the setting, then start a new stream.
   - Expected: tap is a left click, long press is a right click, two-finger scroll works,
     and a drag moves the pointer.
3. Touch, trackpad mode (S22).
   - This is the default. Expected: tap, two-finger scroll and drag work. A drag is a
     press and hold without moving for about 650 ms, then a move. Check the pointer speed.
4. On-screen controller (S22).
   - Expected: shown in the stream. A, B, X, Y (the sign-extension case: the host sees Y),
     the D-pad in 8 directions, both sticks (move, centre, click), LT and RT, LB and RB,
     Start, Select and Guide all work. A long hold (3 s) on a button works.
5. On-screen controller edit (S22).
   - Move and resize one element, leave, and reopen the stream. Expected: the layout is
     kept. The opacity setting changes the look.
6. Keyboard and mouse (S22, if available).
   - Expected: typing in a host text field works, and so do Esc, the arrows and the
     modifiers. Mouse capture, the buttons, the wheel and the release with the menu work.
7. 8BitDo Pro 3 (Switch mode, `057E:2009`), on the S22 and the TV.
   - Expected: every button, both sticks, the triggers and the D-pad work. Rumble works
     (a host test, for example Steam's controller test). Motion works if the host shows
     it. The arrival, with its controller type, is in the host log if it is visible.
8. 8BitDo Ultimate 2 (`2DC8:6012` in D-input over BLE on the S22; `2DC8:310B` through the
   receiver on the TV, through the USB driver, with the permission held until the first
   frame).
   - Expected: buttons, sticks, triggers, Guide and rumble work.
9. Gamepad mouse (S22).
   - Expected: toggle it from the menu row. Check the pointer speed, the RB precision and
     right-stick scroll. A pad that joins while it is on joins silently.
10. Menu chord (Select and Start held for 1 s), on the S22.
    - Expected: the menu opens, the capture is released and restored, and the quit combo
      works.
11. Two pads at once (S22, TV).
    - Expected: the two controllers are numbers 0 and 1 on the host. Unplug one during the
      stream. Expected: the other keeps working.
12. Connect a pad during the stream, then disconnect and reconnect it (S22, TV).
13. Logs (S22, TV).
    - Watch the app's logcat for exceptions from `com.limelight.binding.input`. Keep the
      captures masked, as in [section 17](#17-results-sprint-12).
14. End (TV, S22).
    - Quit the app on the S22. Then end with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP`
      on the Streamer.

### 3.27 Sprint 14 checks

Run these on the Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for
the TV. Sprint 14 converted the last inherited Java to Kotlin: `MoonBridge` (the JNI bridge),
`MediaCodecHelper`, the video renderer, `AndroidAudioRenderer` and `Game`, the stream activity
(ADR 0059 and [ADR 0060](../adr/0060-convert-moonbridge-to-a-kotlin-object.md)). A conversion
keeps behaviour, so the steps check that the behaviour was kept. What only a device shows is JNI:
the system links a native method at its first call, and the C code finds each callback by
its name and descriptor, so a fault shows only when the call happens, and a rarely called
native shows it last. Record each item as `pass`, `fail`, `owner check` or `not applicable`,
with a short note for each `fail`.

The physical actions need the owner: the pad, the keyboard, the second device, the touch and
the USB prompt. Do not record a host name, an address, a MAC address or a PIN, and take no
screenshot of the stream (section 5).

One change is accepted, so it is not a `fail`: the log lines "needs SPS bitstream restrictions
fixup" and "is on Exynos 4" of the video renderer are gone (the roadmap, Sprint 14).

Steps:

1. Builds (the build machine, then both devices).
   - Debug build with CheckJNI on. Install the debug APK (1.2) and start the app. The debug build
     is debuggable, so ART turns CheckJNI on by itself: no `setprop` is needed. Expected: the
     line `Late-enabling -Xcheck:jni` (its tag is the name of the app process) appears each time
     the app starts, the steps below run, and the logcat has no
     `JNI DETECTED ERROR IN APPLICATION` (tag `art`). Source: the casts in `callbacks.c` that
     satisfy CheckJNI (lines 323, 366 and 387).
   - R8 release minify. From `apps/android`, run `./gradlew :app:minifyReleaseWithR8` (the release
     build needs an `android-vX.Y.Z` tag in the history, see [building.md](building.md)). Expected:
     the build passes.
   - `MoonBridge` in the dex. Build the release APK (`./gradlew assembleRelease`) and run
     `apkanalyzer dex packages --defined-only <release-apk>`, as `.github/scripts/check-apk.sh`
     does, or start the release dry run ([release.md](release.md), section 3), which runs that
     script. Expected: `com.limelight.nvstream.jni.MoonBridge` is listed. Source:
     `apps/android/app/proguard-rules.pro` (`-keep class com.limelight.nvstream.jni.* {*;}`).
   - Install the release APK of the dry run next to the debug build (3.18) and stream with it for
     a minute. Expected: the stream plays, because R8 kept the callbacks that the C code looks up
     by name. An older release build that is already installed with a higher `versionCode` blocks
     the install (`INSTALL_FAILED_VERSION_DOWNGRADE`): the owner decides whether to uninstall it.
     The release build has its own identity, so the host shows it as not paired: pair it (3.1,
     with the owner's PIN) before it streams.
2. Upgrade in place (S22, TV). Do this before the other steps.
   - Install the `main` debug build. Pair one host, change two settings (for example Codec and
     Frame pacing), and note them. Start one stream and end it normally, and note the codec and
     the decoder name in the Detailed overlay (step 4).
   - With the app stopped, set `CrashCount` to 1 in `shared_prefs/DecoderTombstone.xml`. Use 1: a
     count of 3 would reset the streaming settings (`UiHelper.showDecoderCrashDialog`). The file
     does not exist until a crash has happened, so write the whole file, not a lone element
     (SharedPreferences cannot parse that):

     ```xml
     <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
     <map>
         <int name="CrashCount" value="1" />
     </map>
     ```

     Push it to `/data/local/tmp`, then copy it in with
     `adb -s <serial> shell run-as io.github.magalz.borealis.debug cp /data/local/tmp/<file> shared_prefs/DecoderTombstone.xml`.
     That command worked on both devices. The decoder crash notice cannot be triggered by hand
     (3.21, item 8), so this stands in for a crash.
   - Install the phase build over it with `adb install -r`, without uninstalling. Read the file
     again before you open the app. Expected: `CrashCount` is still 1, and
     `LastNotifiedCrashCount` is unchanged.
   - Open the app. Expected: the first open of the Library shows the decoder crash notice
     ("Video Decoder Crashed"), with an OK button and no Help button (3.21, item 8). Expected: the
     host is still paired with no PIN asked, and the two settings are as noted. Dismiss the notice
     and read the file. Expected: `LastNotifiedCrashCount` is 1.
   - Start a stream. Expected: the log has "Disabling RFI due to previous crash"
     (`MediaCodecDecoderRenderer.kt`: an odd count turns reference frame invalidation off for that
     stream). End the stream normally. Expected: `CrashCount` and `LastNotifiedCrashCount` read 0
     (`Game.kt`, `onStop`, "Clear the tombstone count if we terminated normally"), and the decoder
     name and the codec in the overlay are the ones of the `main` build.
3. Video, each codec (S22, TV).
   - In Settings, Video, set Codec to H.264, then HEVC, then AV1 ("Experimental") where the host
     offers it (the Host details dialog then lists AV1). Stream about one minute with each, with
     the same app, as in 3.11. Expected: each plays. Expected: the `HEVC SPS` line of 3.11 for HEVC.
     AV1 is `not applicable` when the host does not offer it, as in 3.11 step 4.
   - Expected: the decoder name in the overlay is the one of step 2 for the same codec. Source:
     the decoder choice in `MediaCodecDecoderRenderer.kt` and the lists in `MediaCodecHelper.kt`.
   - HDR (S22 only; the row is hidden on the Streamer's TV, so that is `not applicable`): as 3.12,
     with HEVC, and with AV1 where the host offers it. Expected: as 3.12, the picture is not
     black or washed out, and the overlay codec line reads "10-bit HDR".
4. Performance overlay (S22, TV). In a stream, open the in-game menu, set Overlay to Detailed,
   and close the menu (3.20, step 4).
   - Expected: the resolution and the frame rate, the codec, the decoder name, the host
     processing time (min, avg and max), and the Network line with the round-trip time and its
     variance, the loss and the bitrate. The decode time is a number of milliseconds with one
     decimal. The round-trip time comes from the native `getEstimatedRttInfo`: it is a number
     that moves a little, and it does not stay empty. Set Compact and check the line
     `fps · host ms · net ms`. The menu's choice lasts for that stream only
     (`GameStreamActions.setOverlay` does nothing); only Settings, Video, Performance overlay
     writes the setting (`borealis_perf_overlay`). Source: `strings_overlay.xml` of
     `:borealis:stream`, `MoonBridge.getEstimatedRttInfo`.
5. Audio (S22, TV). Play a sound on the PC during the stream: the host sends no audio while the
   PC is silent (3.25, step 4).
   - Stereo (Settings, Audio, Channels, Stereo (2.0)). Expected: the line
     `Received first audio packet`, sound in both channels, no crackle, and no delay that grows
     over a minute. Expected: no run of `Too much pending audio data` lines (the check of
     `getPendingAudioDuration`, with a limit of 100 ms, `PENDING_AUDIO_LIMIT_MS`; it was 40 ms
     before Sprint 17a). Short runs of that line at the first
     packet after silence and while the stream ends are not a `fail`. They show on both devices:
     on the S22 the pending time goes from about 90 ms down to 40 ms, and the `main` build does
     the same; the TV shows them with the continuous audio of a game (45 to 65 ms in the round of
     2026-10-28). The item is in
     [Sprint 17](../roadmap.md#sprint-17-general-fixes) of the roadmap, Audio, "Audio runs".
   - 5.1 surround, if the host offers it, and 7.1 likewise. Expected: the speaker test of the PC
     plays each speaker in its place. The PC offers 5.1 and 7.1 through the virtual audio sink of
     the host, which switches to the layout that the client asks for at a launch; on a resume it
     does not (3.28, the Channels note of "How a block runs"). The logcat has
     `Audio channel config: 0xFC` for 5.1 and `0x18FC` for 7.1. For 5.1, the host log has
     `Changed virtual audio sink format to [S16 48000 5.1]` and
     `Opus initialized: 48 kHz, 6 channels`. Record `not applicable` where the host does not
     offer it. Source: `AndroidAudioRenderer.kt` (the channel masks).
6. The Starting and Quitting screens, and a second device (S22, TV).
   - Launch an app. Expected: the Starting screen covers the stream from the start until the
     first video frame (3.9). Quit it from the in-game menu ("Quit `<app>`", confirm). Expected:
     "Quitting `<app>`…" shows until the host answers, then the Library (3.6, step 2).
   - A second device during a launch: as 3.5, steps 2 to 4. Start the app on the S22, and within
     about 2 s on the Streamer. Expected: the second device shows "Another device is starting a
     stream on this host. Retrying in N s", then streams, or shows a clear failure after the
     retry budget. Source: `Game.kt` (`launchStarting`, `launchRetrying` and `stageStarting`).
     The host runs `/launch`, `/resume` and `/cancel` one at a time on its launch worker (#203,
     contract 7.3), so the request of the second device waits until the first launch ends. In the
     round of 2026-10-28, on 26.10.0-beta.1, the second device got the "An app is already
     running" dialog of 3.5, step 6, not the 409 retry, which needs a request inside a narrow
     window. Both are a `pass` (Cancel returns to Apps with no error).
7. Picture-in-picture (S22). Turn on Settings, Advanced, Picture-in-picture (off by default).
   - Enter and leave. In a stream, go Home. Expected: the window enters picture-in-picture at
     once (Android 12 and later enter on their own), shows only the stream (no menu and no
     on-screen controller), and the stream goes on. Tap the window to expand it. Expected: the
     same session, with the on-screen controller back. Enter again and close the window.
     Expected: the stream ends and the app keeps running on the host. The buttons of the small
     window hide quickly, so expand and close it by hand: an ADB tap is too slow. With a pad that
     has motion sensors, the motion stops while the window is small and works again after the
     expand.
   - The USB prompt. Turn USB driver for Xbox controllers on (Settings, Gamepad) and plug the
     8BitDo receiver into the S22 (3.22, item 15). In a stream, switch the pad off and on, so that
     Android asks for the USB permission. With the dialog open, press Home. Expected: the window
     does not enter picture-in-picture while the prompt is open. Answer the dialog, go back to the
     stream, and press Home. Expected: the window enters picture-in-picture. This case cannot be
     held open with the 8BitDo receiver, so whether Home also closes the dialog was not
     seen: on 2026-10-28 the receiver closed the dialog itself in about 0.2 s, by switching
     its USB identity (R5a), and unit tests cover the case
     ([section 19](#19-results-sprint-14)). Source: `Game.kt` (`updatePipAutoEnter`,
     `onUsbPermissionPromptStarting` and `onUsbPermissionPromptCompleted`).
8. Background, return and Quit (S22, TV where it applies).
   - With Picture-in-picture off, go Home during a stream. Expected: the stream ends on the
     device (`Game.onStop`), the app keeps running on the host, and opening Borealis again shows
     the Library. Start the app again. Expected: the client resumes it with no conflict screen
     (3.10, and the owner items of [section 17](#17-results-sprint-12)).
   - Quit from the in-game menu. Expected: as step 6. Then launch the app again at once. Expected:
     it launches, or retries as 3.6 describes.
9. Samsung keyboard capture (S22, with a hardware keyboard on Bluetooth or USB). Source:
   `Game.setMetaKeyCaptureState`, which calls the Samsung `SemWindowManager.requestMetaKeyEvent`,
   or the keyboard capture of the platform from Android 16 QPR2 (API 36.1).
   - In a stream, with the input grabbed (the menu closed), press the Windows key. Expected: the
     Start menu opens on the PC, and the S22 does nothing. Press Alt+Tab. Expected: the key
     reaches the PC, not the S22. Since the `main` build the first Tab of Alt+Tab is lost and
     Windows opens its Alt menu (section 18, finding 4): record what the PC does, and fail the
     item only if the keys reach the S22.
   - Release the grab: press Ctrl+Alt+Shift+Z, or open the in-game menu. Expected: the Windows
     key and Alt+Tab act on the S22 again. Grab again, and the PC gets them again.
10. The rare natives (S22, TV where it applies). JNI links each one at its first call, so a wrong
    name or descriptor shows only here. Expected for all of them: no `NoSuchMethodError`, no
    `UnsatisfiedLinkError` and no `JNI DETECTED ERROR` in the logcat.
    - `testClientConnectivity`. Provoke a connection termination or a failed start: for example,
      end the app on the PC from the host's Web UI during a stream, or block the stream ports on
      the PC before a launch. The native runs on every connection termination
      (`connectionTerminated`), not only on a failed start (`stageFailed`), so another device
      that joins the stream and quits the app reaches it too (section 19). Expected: the stream
      ends. A failure screen shows only for a non-graceful error (`ML_ERROR_GRACEFUL_TERMINATION`
      skips it), and its text has no "blocked ports" result. The native returns
      `ML_TEST_RESULT_INCONCLUSIVE` at once, with no delay (ADR 0050, 3.17). Source: `Game.kt`
      (`stageFailed` and `connectionTerminated`), `simplejni.c`.
    - `findExternalAddressIP4`. `populateExternalAddress` calls it only when the active network
      is a VPN (`NetHelper.isActiveNetworkVpn`), the same structure as the inherited Java and
      upstream. On the LAN it is never reached: record `not applicable` and write "not reached".
      To reach it, turn on a VPN on the device (Tailscale is a VPN on Android; the item is in
      SecOps, [roadmap](../roadmap.md#sprint-19-secops)), then
      open the Library and let mDNS find the host (3.25, step 2). Expected: the host appears with
      its local address, and gets no remote address: the native returns `NULL` at once and sends
      no STUN request (3.17). The logcat has no JNI error. Source: `ComputerManagerService.kt`
      (`populateExternalAddress`).
    - `sendUtf8Text`. In a stream, open the in-game menu, then Keyboard, then System keyboard, and
      type or paste a short text with an accented letter into a test file on the PC (Notepad;
      section 5). Expected: the text arrives whole. `TODO(verify)`: whether the Android keyboard
      sends it as an `ACTION_MULTIPLE` event, which is the case that reaches the native. A hardware
      key with no key mapping and a character (an AltGr character, for example) takes the same
      native. Source: `Game.kt` (`handleKeyMultiple`).
    - `guessControllerType`, `guessControllerHasPaddles`, `guessControllerHasShareButton` and
      `sendControllerBatteryEvent`. Connect the 8BitDo Pro 3 (Switch mode) or the Ultimate 2 and
      stream. Expected: the arrival works, with its controller type (3.26, steps 7 and 8). With the
      motion sensors setting on (Android 12 and later) and a host test that shows the gyro (for
      example Steam's controller test), the motion works. The battery state goes to the host
      only when Android reports a battery for the pad (`sendControllerBatteryPacket` returns
      otherwise), and the host showed none in the round of 2026-10-28: with the default
      emulation it makes the pad an Xbox 360 controller, which has no battery, and with
      DualShock 4 emulation the virtual pad is wired (ViGEmBus), so it has none either
      ([section 19](#19-results-sprint-14), finding U7). Source: `ControllerHandler.kt`.
    - `getPendingAudioDuration`. Reached by every audio packet: step 5.
    - `requestIdrFrame`. In the in-game menu, choose "Refresh the picture". Expected: the menu
      closes, the stream goes on, and no error shows. The app log has the native line
      `IDR frame request sent`, and a new SPS follows. The host log has
      `Debug: type [IDX_REQUEST_IDR_FRAME]`, followed by
      `Video worker: issued one immediate bounded recovery IDR`. Source:
      `NvConnection.requestKeyframe`.
    - `bridgeClLogMessage` (the native log forwarding). Expected: lines with the tag
      `Borealis.COMMONC` appear during the stream, such as `Received first video packet after N
      ms` (3.9 and 3.16). If the lookup of the callback failed, forwarding would turn off
      silently, and the lines would show only under the old tag `moonlight-common-c`. Source:
      `borealis_log.c`.
    - A pen. If a device with a pen is at hand, draw with it in the stream. Expected: the pen
      moves the PC pointer and presses. `not applicable` on the S22, which has no pen. Source:
      `Game.kt` (`trySendPenEvent`), with `sendPenEvent`.
11. Logs (S22, TV). Keep the capture of 1.4, with `art:E AndroidRuntime:E` added to its filter.
    - Expected: the `LimeLog` texts are the ones of the `main` build, in `Borealis.UPSTREAM` (the
      two lines named above are the only ones gone), and no crash (`AndroidRuntime`). Search the
      capture for `NoSuchMethodError`, `UnsatisfiedLinkError` and `JNI DETECTED ERROR`.
      Expected: none. Keep the captures masked, as in [section 17](#17-results-sprint-12).
12. End (TV, S22). Quit the app on the S22. End with
    `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

### 3.28 Owner's 30-minute gameplay UAT (Sprint 14)

This is the owner's end-of-migration run, by hand, after the checks of 3.27. The whole app is Kotlin
now, so the run plays one real game while the stream options change (Part A, at least 30 minutes of
play), then runs the flows around the stream (Part B): pairing, a wrong PIN, Add host, Forget,
Wake-on-LAN, the pinned shortcut, the TV channel, resume and Quit. Run it on the Google TV Streamer,
with the owner's OK, and on the S22, against LuminalShine on the owner's PC. It needs the owner's
hands and ears: the pad, the keyboard, the mouse, the touch, the PIN in the Web UI and the PC
asleep. The orchestrator reads the logcat afterwards. Do not record a host name, an address, a MAC
address or a PIN, and take no screenshot of the stream (section 5): write the figures that you read
on the overlay in the results table.

Before you start:

1. Install the same build on both devices (1.2). Both are paired with the host, and the host is
   Online. Part B undoes the pairing, so run Part A first.
2. Pick one game that makes sound, takes a pad and a keyboard and mouse, restarts in about a minute
   and has moving scenes (a still desktop sends few frames, section 17, O2). Quit closes it and
   loses unsaved progress, so pick a game where that costs nothing.
3. Baseline settings on both devices (3.13, step 1). They are the defaults with one change, Video,
   Performance overlay: Detailed. That is Stream: Resolution 720p (1280x720), Frame rate 60 fps,
   Bitrate Automatic (10 Mbps), Frame pacing Lowest latency; Video: Codec Automatic, HDR off; Input:
   Touch Trackpad; Audio: Channels Stereo (2.0); Advanced: Picture-in-picture off; On-screen
   controls off.
4. Look at the AV1 tag of the host: the tags of its card, or Host details, Video (3.4). With no AV1
   tag, AV1 is `not applicable` (3.11, step 4).
5. Start one logcat capture per device (1.4) with `art:E AndroidRuntime:E` added to the filter. Keep
   it masked and outside the repository (section 17, P2).
6. Keep a stopwatch. It runs while you play, from the first frame until you leave the stream. It
   does not run for the Starting screen, for Quit or for Settings.

How a block runs:

- A stream reads the stream settings once, when it starts (`Game.onCreate`,
  `PreferenceConfiguration.readPreferences`). A change never reaches a stream that runs, and the
  stream has no Settings screen. Of the stream settings, the in-game menu changes only Overlay,
  Touch (with no pad), Gamepad mouse and Pointer speed, and only for that session.
- So a block is: leave the stream, change one group in Settings, launch the game from Apps, play and
  check. Leave with Quit (menu, "Quit `<game>`", confirm: the game closes and the next start is
  fresh) or with Disconnect (menu: the game keeps running and the next start resumes it).
- Quit before a block that changes Resolution, Frame rate, HDR or Channels. The host builds the
  virtual display at `/launch`, and a resume keeps the old display and rebuilds it at the RTSP mode
  (contract 7.3 and 7.4). The client sends `mode`, `hdrMode`, `surroundAudioInfo` and
  `localAudioPlayMode` on `/resume` too (`NvHTTP.launchApp`), but the host applies a new Channels
  value on a resume only in part: on 2026-10-28 it switched its encoder to 6 channels and left its
  virtual audio sink as it was ([section 19](#19-results-sprint-14)). So Quit before a Channels
  change stays the rule. Disconnect before every other block.
- If the Library reads "Nothing running" after a Disconnect, the host restarted (section 17, D1) and
  the next launch starts the game anew. Record it: it is not a `fail`.
- Choosing a Resolution or a Frame rate returns Bitrate to Automatic (3.19, step 1).
- Open the in-game menu with Back on the TV, with a pull of the handle or Back on the S22, and with
  Select and Start held when a pad is on the S22 (`strings_hint.xml`). Left and Right can make the
  menu lose its focus outline (roadmap, Sprint 15): use Up and Down.
- Each start takes 10 to 20 s, while the host builds the display (section 17, O1).

Where to read the evidence (`PerfFormat.kt`, `strings_overlay.xml`, `SessionAudit.kt`):

- The Detailed overlay: `W×H · fps · codec`, where W×H is the selected resolution (`prefs.width` and
  `prefs.height`, `StreamSessionFactory.sessionInfo`) and the frame rate, the codec and the HDR
  format are the negotiated ones (a 10-bit codec reads "HEVC 10-bit HDR"), `Decoder <name>`,
  `Host processing`, `Network` (the round trip, its variance, the loss, then the measured Mbps) and
  `Decode`.
- The Compact overlay: `fps · host ms · net ms · codec`, where fps is the rate that arrives.
- Menu, Session info: the same video, codec and decoder, and `Bitrate`, the measured rate of the
  limit in Mbps.
- Settings, Privacy and diagnostics, Audit trail (3.15): each stream has a SESSION_START (`codec`,
  `hdr`, `resolution`, `fps`) and a SESSION_END (`reason`, `duration_s`). The durations add up to a
  check on the stopwatch.

#### Part A: the game, with the stream options changing

Planned play is 44 minutes. If AV1, 5.1 and HDR do not apply, it is still 37. The minute marks below
are the plan; the total is what the stopwatch shows.

- **A1. Baseline (TV, 0 to 2).**
  - Launch the game with the baseline settings and play with the pad, with the sound on.
  - Expected: the Starting screen, then the picture (3.9). The overlay reads `1280×720 · 60 fps`,
    with a codec, a decoder name and a steady round trip. The Bitrate row in Settings reads
    "Automatic (10 Mbps)" and Session info reads "of 10 Mbps". Write down the codec, the decoder,
    the round trip and the measured Mbps: the other blocks compare with them. Logcat has
    `Audio channel config: 0xC` and `Received first audio packet` (stereo).
- **A2. Resolution (TV, 2 to 6).**
  - Quit before each change. Settings, Stream, Resolution: "1080p (1920x1080)", play 2 minutes, then
    "4K (3840x2160)", play 2 minutes.
  - Expected: the overlay reads `1920×1080 · 60 fps`, then `3840×2160 · 60 fps`. The Bitrate row in
    Settings reads "Automatic (20 Mbps)", then "Automatic (80 Mbps)" (`DefaultBitrate.kt`). The
    picture stays smooth, `Decode` stays a few ms and the loss stays near 0 %. A "Slow connection to
    PC" notice at 80 Mbps is a finding: record it. The TV reports one 1920x1080 mode (section 11,
    A3), so 4K is decoded and scaled: this tests the decoder and the network, not the sharpness.
    4K at 60 fps plays on the Streamer: on 2026-10-28 the overlay read `3840×2160 · 60 fps · HEVC`,
    with host processing of 17.7, 27.1 and 35.2 ms, a network line of 6 ms ± 4 ms, loss 0.0 %,
    47.2 Mbps and a decode time of 15.7 ms (section 19).
- **A3. Codec (TV, 6 to 12).**
  - Quit, then Resolution back to 1080p (Bitrate: Automatic, 20 Mbps). Settings, Video, Codec:
    H.264, then AV1 ("Experimental") where the host offers it, then HEVC, 2 minutes each, with a
    Disconnect between them.
  - Expected: the overlay names "H.264", "AV1" and "HEVC", and the decoder name changes with the
    codec: record each. Logcat has `Using codec <decoder> for hardware decoding` with `video/avc`,
    `video/av01` and `video/hevc` (`MediaCodecDecoderRenderer.kt`), and for HEVC the line
    `HEVC SPS: profile=Main chroma=4:2:0 depth=8/8`, which H.264 does not have (3.11, steps 2 and
    3).
  - AV1: the toast "No AV1 decoder found" means the device has none: `not applicable`. The Streamer
    has hardware AV1 decoders (`c2.mtk.av1.decoder.lowlatency`) but logged "No AV1 decoder found" in
    Sprint 2 (section 7). `findAv1Decoder` enables a decoder that is not on the whitelist when AV1
    is forced. `TODO(verify)`: what the Streamer does.
- **A4. Frame pacing (TV, 12 to 16).**
  - Disconnect between the modes, and set Codec back to Automatic first. Settings, Stream, Frame
    pacing: Lowest latency, Balanced, Balanced with fps limit and Smoothest video, 1 minute each.
  - Expected: each mode plays with no freeze. Smoothest video adds a delay between the pad and the
    picture (its row says "May add a lot of latency"). With Balanced with fps limit on a 60 Hz TV
    the overlay reads 59 fps, and logcat has `Adjusting FPS target for screen to 59` (`Game.kt`;
    section 17, 720p at 59 fps). The host log lines of that mode are in 3.7.
- **A5. Audio (TV, 16 to 19).**
  - Frame pacing back to Lowest latency, then Settings, Audio, Channels: "5.1 surround" (Quit
    first), 2 minutes. Then "Play audio on the PC" on (off by default), 1 minute, after a
    Disconnect. `TODO(verify)`: whether a resume applies it (contract 7.1: `/resume` updates
    `localAudioPlayMode` only when it is present and no session is active); Quit instead if the
    sound does not also play on the PC. The game must make sound: the host sends no audio while the
    PC is silent (3.25, step 4).
  - Expected: with 5.1, logcat has `Audio channel config: 0xFC` (`AudioFormat.CHANNEL_OUT_5POINT1`)
    and the speaker test of the PC plays each speaker in its place. 3.27, step 5, says how the PC
    offers 5.1: through the virtual audio sink of the host. `not applicable` where it does not. In
    both, the sound has no crackle and no delay that grows, and logcat has no run of
    `Too much pending audio data` after the first seconds. With Play audio on the PC, the sound
    also plays on the PC.
- **A6. Pad (TV, 19 to 23).**
  - Channels and Play audio on the PC stay as A5 left them: this block does not depend on them.
    Settings, Gamepad, Motion sensors on (the default; the row is hidden below Android 12). Connect
    the 8BitDo Pro 3 in Switch mode (3.26, step 7). Play 4 minutes: every button, both sticks, the
    triggers and the D-pad; a rumble in the game; gyro aim, or a host test of the gyro (Steam's
    controller test); the battery, where the host shows it.
  - Hold Select and Start for 1 s: the menu opens, and B closes it. Hold Start: the gamepad mouse
    turns on or off (3.19, item (h); 3.22, step 13). Leave with the quit combo: Start, Select, LB
    and RB together, then let all four go (3.20, step 3).
  - Expected: the inputs are right and no button sticks. The rumble is felt, and the gyro moves what
    it should. The host shows no battery for the pad, and the gyro did not reach it on the TV
    (3.27, step 10; section 19, findings U7 and U8). The combo ends the stream with the menu closed
    and Steam not opened (3.22, step 13), and the game keeps running on the PC.
- **A7. Bitrate (TV, 23 to 27).**
  - Settings, Stream, Bitrate (a slider; one D-pad press moves 5 Mbps): 5 Mbps, then 60 Mbps, 2
    minutes each, with a Disconnect between them. Then Quit.
  - Expected: Session info reads "of 5 Mbps", then "of 60 Mbps". The measured Mbps of the Network
    line stays at or under the limit. In a fast scene the picture smears or blocks at 5 Mbps and is
    clean at 60 Mbps. The loss stays near 0 %. A "Poor connection to PC" or "Slow connection to PC"
    notice means the link could not carry the rate (`Game.connectionStatusUpdate`): record it with
    the loss.
- **A8. Pad (S22, 27 to 29).**
  - Pair the 8BitDo Pro 3 over Bluetooth: the S22 in landscape becomes a handheld (3.20, step 7).
    Launch the game and play 2 minutes: rumble, gyro and battery.
  - Expected: as A6. Section 18, step 7, did not report the rumble and the motion of the Pro 3 on
    their own on the S22: record them here. Switch the pad off afterwards: the phone layout returns.
- **A9. Keyboard and mouse (S22, 29 to 32).**
  - Open a Notepad test file on the PC before the block (section 5). Connect a keyboard and a mouse,
    on Bluetooth or USB. Play 3 minutes with them: move, aim, click and the wheel. Switch to the
    test file with Alt+Tab (hold Alt and press Tab again if the first Tab is lost), type a short
    text, use Esc and the arrows, and switch back. Then, as in 3.27, step 9: with the input grabbed,
    press the Windows key; release the grab with Ctrl+Alt+Shift+Z and press the Windows key and
    Alt+Tab again; grab again.
  - Expected: the typing and the mouse are right (3.26, step 6). The Windows key and Alt+Tab reach
    the PC while the grab is on, and act on the S22 once it is released (3.27, step 9). The first
    Tab of Alt+Tab is lost and Windows opens its Alt menu: known (section 18, finding 4). Record
    what the PC does; it is a `fail` only if the keys reach the S22.
- **A10. Touch (S22, 32 to 36).**
  - Pad off. Settings, Input, Touch: Trackpad (the default), then Direct, 2 minutes each, with a
    Disconnect between them. Set it in Settings: a choice in the menu lasts for that session only
    (3.26, step 2).
  - Expected: Trackpad: a tap clicks, two fingers scroll, and a drag is a press and hold of about
    650 ms without moving, then a move (section 18, finding 2; 3.26, step 3). Direct: a tap is a
    left click, a long press is a right click, two fingers scroll and a drag moves the pointer. A
    long press followed by a move selects text on the PC instead of dragging (section 18, finding 3;
    3.26, step 2).
  - Superseded in Sprint 17b: see 3.33, step 14 (double tap and hold).
- **A11. On-screen controller (S22, 36 to 38).**
  - Settings, On-screen controls, Show on-screen controls on (off by default; the group is on the
    phone only). Play 2 minutes with it: A, B, X, Y, the D-pad, both sticks, the triggers, the
    bumpers, Start, Select, Guide and a hold of 3 s. Change Opacity once (90 % by default) in the
    same visit.
  - Expected: as 3.26, steps 4 and 5; the known limits of section 18 apply. Turn the controls off
    afterwards.
- **A12. Frame rate (S22, 38 to 41).**
  - Quit before each change. Settings, Stream, Frame rate: 30 fps, play 1 minute, then 120 fps, play
    2 minutes. 90 and 120 fps are offered when One UI's Motion smoothness is Adaptive (up to 120
    Hz), or when Advanced, Unlock all frame rates is on (section 11, A4 and A7).
  - Expected: the overlay reads `1280×720 · 30 fps`, then `1280×720 · 120 fps`. The Bitrate row in
    Settings reads "Automatic (5 Mbps)", then "Automatic (14 Mbps)". The Compact overlay shows the
    rate that arrives, near the set one in a moving scene. The host's virtual display follows the
    set rate: on 2026-10-28 it ran at 120 Hz and 116 to 123 frames a second arrived (30 fps: 30 Hz
    and 31 frames; section 19).
- **A13. HDR (S22, 41 to 44).**
  - Quit first. Settings: Stream, Frame rate back to 60 fps (the S22 is at 120 fps after A12);
    Video, HDR on (the row is hidden on the Streamer's TV, which is `not applicable`) and Codec HEVC
    (3.12). Play 3 minutes in a game with HDR on the PC (`TODO(verify)`: which game; 3.12, step 1).
  - Expected: the overlay reads "HEVC 10-bit HDR" and 60 fps. Logcat has
    `HEVC SPS: profile=Main10 chroma=4:2:0 depth=10/10` and no WARN
    `the stream is 10-bit but the decoder does not declare HEVC Main10`. No toast "Display does not
    support HDR10" or "Decoder does not support HDR10 profile" shows, and the picture is not black
    or washed out. The overlay shows the negotiated 10-bit format, not the host's HDR state
    (contract 9.2 and 9.3). To check that state, read the client logcat line
    `Display HDR mode: enabled` (or `disabled`; tag `Borealis.UPSTREAM`), and the host log line
    `Sent HDR mode: true` (or `false`). With AV1, where the host offers it: as 3.27, step 3. Then
    Quit.

#### Part B: the flows around the stream

The stream time of Part B does not count for Part A. Run B1 to B4 in this order, because each one
leaves the state that the next one needs.

- **B1. Forget (TV, S22).**
  - Hosts, the host Options of the PC (long-press its card on the S22; on the TV hold OK, or press X
    or Menu on a pad), Forget (3.3, steps 1 and 2).
  - Expected: the dialog reads "Forget `<name>` on this device? The PC may keep trusting this device
    until you remove it in the LuminalShine Web UI (Clients page)." The card goes. The host may not
    come back as "Found on this network" until the app is closed and opened again: known (roadmap,
    Sprint 17), so add it with B2. The log has `unpair not confirmed status=404` (3.3, steps 3 and
    4).
  - Owner: remove the device in the Web UI, on the Clients page (3.3, step 5), so that B4 pairs from
    scratch.
- **B2. Add host, manual entry (TV, S22).**
  - Owner: Hosts, Add host, type the address of the PC (do not record it), Add host. On the TV, OK
    on the field opens the keyboard (section 11, D1). On the S22 the keyboard opens at once.
  - Expected: "Adding host", then Hosts with the message "`<host>` added. Pair it to see its apps."
    and the card of the PC: "Not paired", with Pair. A host that is already paired on its first poll
    gets "`<host>` added. It is already paired." A host that is already in the list gets "`<host>` is
    already added." (offline, by its saved address) or "`<host>` is already added and paired." (Sprint
    17b, BORE-7; [3.33](#333-sprint-17b-checks), step 5).
  - Errors, one try each (`strings_addhost.xml`): an empty field gives "Enter an IP address or a
    host name."; a typo gives "Unable to resolve this address. Check it for typos."; a LAN address
    that no device uses gives "Unable to connect to the specified computer. Make sure the required
    ports are allowed through the firewall." (section 10).
- **B3. Wrong PIN (S22; the TV is optional).**
  - Owner: Pair on the card and read the PIN on the device. In the Web UI, on the Clients page,
    enter another four-digit PIN (3.2, steps 1 to 3).
  - Expected: "The PIN was wrong.", with no 404 text and no "Pairing failed.". Logcat has
    `unpair not confirmed status=404` (it still appears: on 2026-10-28 both app logs have it right
    before `state=PIN_WRONG`; section 19). The Audit trail has PAIRING_FAILURE with `reason=wrong_pin`.
  - Choose "Try again". On 26.10.0-beta.1 the host keeps the failed session for up to 5 minutes, so
    today the retry shows a new PIN for a moment and then "Another pairing is already in progress on
    the PC." with Try again (section 17: the same as before Sprint 12). This is the host's issue,
    planned for Sprint 19 (roadmap, "LuminalShine wrong-PIN fix"): not a `fail`. Record the texts,
    and that the app does not loop (3.2, step 6).
  - Owner: restart LuminalShine on the PC, or wait 5 minutes, before B4.
  - Open point of section 17 (S22, night of 2026-10-24): after a wrong PIN the S22 once paired a few
    minutes later with no PIN entered. Enter no PIN after the failure. After the restart, turn the
    screen off and on once and read the card before B4. Expected: "Not paired". If it pairs, record
    the time.
- **B4. Pairing (TV, S22).**
  - Owner: Pair on the card, read the PIN, enter it in the Web UI with a device name that has no
    "xbox" or "webos" (3.1, steps 1 to 3). Do not copy the PIN.
  - Expected: "Paired", then the Apps of the PC open, and the Web UI lists the device under the
    typed name (3.1, step 4). The Audit trail has PAIRING_SUCCESS.
- **B5. Wake-on-LAN (S22; the TV is optional).**
  - The PC must wake on a magic packet, and the app must know its MAC address: Host details lists
    "MAC address (for wake)" once the app has seen the PC on (3.4). Do not record it. The wake
    settings of the owner's PC could not be tested on 2026-10-28: the PC is on Wi-Fi, and when it
    sleeps it wakes again at once and drops the Wi-Fi link, so no magic-packet wake can be checked
    (section 19). The test needs the PC on Ethernet, or Wi-Fi wake support, and a sleep that
    holds.
  - Owner: put the PC to sleep. Wait until its card reads "Offline" (how long that takes was not
    measured: see above). Then press OK on the card, or tap it: the action is Wake. Or open the
    host Options and choose Wake ("Send a Wake-on-LAN packet to the PC.").
  - Expected: the message "Wake-up sent. The PC can take a minute to appear.", then the PC wakes and
    the card turns Online with no restart of the app. Record the time. "Could not send the wake-up."
    is a `fail`. Without a known MAC address the message is "Borealis does not know this PC's
    network address yet. Pair it once while it is on." (`strings_hosts.xml`).
- **B6. Pinned shortcut (S22).**
  - Apps, long-press the tile of the game, "Add to home screen" ("Put a shortcut to `<game>` on your
    home screen."), then confirm in the launcher. "Your launcher did not add the shortcut." is a
    `fail`.
  - Expected: the icon is the box art of the game when the PC sent it, otherwise the Borealis
    monitor icon (3.19, items (e) and (f)).
  - The dynamic host shortcut: long-press the Borealis icon in the launcher. Expected: a shortcut
    for the host with the Borealis monitor icon (`ic_pc_scut`; section 11, B4). Tap it: it opens the
    Apps of that host (the old PC shortcut, section 10).
  - With Borealis running: tap the pinned shortcut. Expected: the stream screen opens at once, on
    the right game (section 17).
  - With Borealis not running (swipe it out of Recents): tap the pinned shortcut. Expected today:
    the toast "Computer is offline" and no stream, and a second try inside the app starts it. This
    is the known fault of the launch request (roadmap, Sprint 17, "A pinned app shortcut fails
    when Borealis is not running"): not a `fail`.
  - TV: `not applicable` unless its launcher takes the pin. Not tested on 2026-10-28: the S22
    was used.
- **B7. TV channel (Streamer).**
  - The Streamer's launcher shows no third-party preview-channel rows (section 11, TV channel spike;
    section 17), so there is no Borealis entry to open: `not applicable`. A device whose launcher
    shows app channels would open the stream of the right host from the entry; none is at hand.
  - Instead, check the box art through the provider (3.21, step 7). Expected, as in section 17: the
    poster read through the provider has the md5 of the cache file; an app ID that is not a number
    gives `FileNotFoundException: not an app id`; a host ID with `../` gives `not a host id`.
- **B8. Resume from another session (TV, then S22).**
  - Start the game on the TV, play 1 minute and Disconnect (3.10). On the S22, Hosts shows the
    Continue row, "Running on `<host>`", with Resume; or open Apps and choose Resume on the tile of
    the running game.
  - Expected: no conflict screen. The stream resumes where the game is (`/resume`, "Resumed existing
    game session"), with the first frame about 2 s after the host answers. The host takes 10 to 20 s
    to answer (section 17, O1). If the Library reads "Nothing running", the host restarted (section
    17, D1): record it.
  - On the S22, go Home with Picture-in-picture off. Expected: the stream ends, the game keeps
    running, Borealis opens on the Library, and a new resume works with no conflict screen (3.27,
    step 8). Picture-in-picture and the USB prompt are 3.27, step 7.
- **B9. Quit (TV, S22).**
  - In a stream, open the menu. Expected: "Quit `<game>`" with "Closes `<game>` on the PC." and
    "Unsaved progress in it is lost."; its confirmation is "Quit `<game>`?", with Cancel focused
    (3.22, step 5). Choose Cancel once, then Quit.
  - Expected: "Quitting `<game>`…" until the host answers, then the Library with "Nothing running".
    Record the time: 5 to 17 s on 26.10.0-beta.1 (section 17, O4; roadmap, Sprint 15). Logcat shows
    `Connection terminated: -1` at error level from `Borealis.UPSTREAM`. With the tag
    `ActivityTaskManager` added to the 1.4 filter (optional), it also shows the system's
    `Duplicate finish request`. Both are known (roadmap, Sprint 15), not a `fail`.
  - From Apps: start the game, leave with Disconnect, open the actions of its tile (long-press on
    the S22, hold OK on the TV), choose Quit `<game>` and confirm. Expected: "App quit." and
    "Nothing running" (3.6, step 2).
  - Launch the game again at once. Expected: it starts, or shows "The host is still restoring the
    display after the previous stream. Retrying in N s (retry M of K)." and then starts (3.6). No
    retry is "not reproduced", not a `fail`.

At the end:

- Read the Audit trail on each device (3.15, step 5). Expected: a SESSION_START and a SESSION_END
  for each stream, with the codec, the resolution and the frame rate of its block; PAIRING_FAILURE,
  PAIRING_SUCCESS and UNPAIR_NOT_CONFIRMED for B1 to B4; no PIN.
- Put the settings back: Resolution and Frame rate to the baseline (this returns Bitrate to
  Automatic), Codec Automatic, HDR off, Frame pacing Lowest latency, Channels Stereo, Play audio on
  the PC off, Touch Trackpad, On-screen controls off, and the Performance overlay as it was. Remove
  the pinned shortcut if it is not wanted.
- End with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

#### Results of 3.28

Record the result in this table, one row for each block and step you ran. Use `pass`, `fail` or
`not applicable`, and write what you saw in the notes, with the figures that you read on the
overlay. A `fail` needs a note.

| Block or step | Device | Expected | Seen | Pass or fail | Notes |
| --- | --- | --- | --- | --- | --- |
| A1 Baseline | TV | 720p, 60 fps, 10 Mbps; codec and decoder noted | | | |
| A2 Resolution | TV | 1080p at 20 Mbps, 4K at 80 Mbps, smooth | | | |
| A3 Codec | TV | H.264, AV1 where offered, HEVC; a decoder for each | | | |
| A4 Frame pacing | TV | four modes play; 59 fps with the limit | | | |
| A5 Audio | TV | stereo, 5.1 (`0xFC`), sound on the PC | | | |
| A6 Pad | TV | inputs, rumble, gyro, battery; menu; quit combo | | | |
| A7 Bitrate | TV | 5 Mbps blocky, 60 Mbps clean | | | |
| A8 Pad | S22 | as A6, Bluetooth | | | |
| A9 Keyboard and mouse | S22 | typing, mouse, Windows key and grab | | | |
| A10 Touch | S22 | Trackpad and Direct gestures | | | |
| A11 On-screen controller | S22 | all controls, Opacity | | | |
| A12 Frame rate | S22 | 30 and 120 fps; 5 and 14 Mbps | | | |
| A13 HDR | S22 | "HEVC 10-bit HDR", right colours | | | |
| Total play time | TV, S22 | at least 30 minutes (stopwatch, and the SESSION_END durations) | | | |
| B1 Forget | TV, S22 | dialog text; the card goes | | | |
| B2 Add host | TV, S22 | "Not paired" card; the three errors | | | |
| B3 Wrong PIN | S22 | "The PIN was wrong."; known 409 retry | | | |
| B4 Pairing | TV, S22 | "Paired"; Apps open | | | |
| B5 Wake-on-LAN | S22 | "Wake-up sent."; the card turns Online | | | |
| B6 Pinned shortcut | S22 | opens when running; known toast when not | | | |
| B7 TV channel | TV | `not applicable`; the poster provider checks | | | |
| B8 Resume | TV, S22 | no conflict screen; Home and resume | | | |
| B9 Quit | TV, S22 | "Quitting…", then "Nothing running"; retry text | | | |

### 3.29 Sprint 15 checks

Run these on the Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for the TV,
against LuminalShine 26.10.1 on the owner's PC. Sprint 15 changed the screens of the stream
([roadmap](../roadmap.md#sprint-15-the-stream-screens-and-glass),
[ADR 0061](../adr/0061-glass-and-the-animated-background-in-the-stream.md)): the Quit popup and the
Quitting and Disconnecting screens, the in-game menu without lateral movement, the keyboard and mouse
combos, the question a second device asks, the background and the glass, and the error of a dropped stream as
a popup over its last frame. Record each item as `pass`, `fail`, `owner check` or `not applicable`, with a
short note for each `fail`. The owner's own run is [3.30](#330-owners-20-minute-uat-sprint-15).

The physical actions need the owner: the pad, the keyboard and the mouse, the second device and the eye. Do
not record a host name, an address, a MAC address or a PIN, and take no screenshot of the stream (section
5). The text of a popup can be read with `uiautomator dump`, as on 2026-10-29. What the frozen frame and the
glass look like is the owner's judgement (`owner check`).

Before you start:

1. Install the build of the phase head on both devices (1.2). Both are paired with the host, and the host is
   Online. The app ids below are those of the debug build, `io.github.magalz.borealis.debug`.
2. Keep one logcat capture per device (1.4), with `ActivityTaskManager:I` added to its filter so that
   `Duplicate finish request` shows. Clear it before each step. Keep it masked and outside the repository
   (section 17, P2). Keep the host log open (1.3, step 5), and note the time of each Quit.
3. Pick two apps on the host: Desktop, which has no process to close, and a game, which has the host's
   `exit-timeout` (10 s by default). Quit closes the game and loses unsaved progress, so pick a game where
   that costs nothing.

Steps:

1. Quit (TV, S22). Source: `StreamSession.quitApp`, `NvHTTP.quitApp`, `GameStreamActions.quitApp`.
   - Stream the game. Open the in-game menu (Back on the TV; a pull of the handle or Back on the S22),
     choose "Quit `<game>`". Expected: the Quit popup "Quit `<game>`?" is centred in the stream, over the
     glass, with "Closes `<game>` on the PC." and "Unsaved progress in it is lost."; Cancel has the focus. The
     game shows around it under a light scrim (the page at 35 %), and the panel is firmer than the menu
     behind it (an `owner check`, since the UAT of 2026-10-30). B or Back closes only the popup, and the focus
     returns to the Quit row. On the S22 a tap outside the popup is Cancel. With TalkBack on (S22),
     opening the popup announces its title and its body.
   - Choose Quit. Expected: "Quitting `<game>`…" shows at once, at the confirmation, over the user's
     background, with the Borealis loader. It does not wait for the stream to end. Then the Library shows
     "App quit." and "Nothing running".
   - Expected in logcat, one of each (the order of the stream end and of the answer is the host's: it ends
     the stream before it answers the cancel):

     ```text
     I Borealis.APP: quit accepted
     I Borealis.HOST: quit cancel sent
     I Borealis.APP: quit stream ended code=-1 since_quit_ms=N
     I Borealis.APP: connection stop done ms=N
     I Borealis.HOST: quit cancel answered ms=N
     I Borealis.HOST: quit check answered ms=N
     I Borealis.APP: activity finished
     ```

     Expected: no `E Borealis.UPSTREAM: Connection terminated: -1`, no `ActivityTaskManager: Duplicate
     finish request` for `com.limelight.Game`, one `activity finished` and no `Frozen frame requested` (a
     Quit gets no copy of the last frame). The `-1` of the user's own Quit is the `quit stream ended` line
     at info; the host side is [#218](https://github.com/NortheBridge/luminalshine/issues/218).
   - Quit at least 3 times on each device, Desktop and the game, and record for each Quit: the seconds from
     the confirmation to the Library, `since_quit_ms`, `cancel answered ms` and `check answered ms`. Earlier
     rounds measured 5 to 7 s, and about 17 s once (section 15). A Quit over 10 s is a finding for
     [#217](https://github.com/NortheBridge/luminalshine/issues/217), not a `fail` of Borealis.
   - Read the host log for each Quit from the first info line after the client's `quit cancel sent` time.
     The clocks of the PC and the device can differ by a second or so, so compare the spans between the
     host lines, not the wall times. Do not anchor on `CLIENT DISCONNECTED`: a user's Quit probably never
     writes it, because `/cancel` removes the peer with `enet_peer_disconnect_now`, which raises no event
     (from the source, not run). The lines that say where the time went (contract 7.6) are:
     - `Session ended`, which closes the join of the last session (the first stage of `/cancel`).
     - `Successfully requested the app to exit. Waiting up to N seconds for it to close.`, then
       `All app processes have successfully exited.` or `App did not fully exit within the timeout.
       Terminating the app's remaining processes.`
     - `Executing Undo Cmd: [...]` (do not copy the command: it can hold a path) and `Undo command
       timed out after N seconds`.
     - `Display helper: transactional REVERT completed and helper exited after verification.`
     - `Virtual display cleanup: begin` and `Virtual display cleanup: finished`, and `Virtual display
       cleanup: helper restore was not verified; restarting the helper and retrying.` A Quit of a live
       stream can log the begin and finished pair more than once: with the reason `rtsp_session_end` from
       the join of the last session, before the app exits (30 s deadline); with the reason
       `app_termination` after the app is terminated, followed by `Virtual display cleanup completed
       after app termination.`; and with the reason `cancel`, only when a virtual display is still
       active.

     A Desktop has no process to close, so its exit lines can be missing. The host logs no answer time at
     info. Use the last `Virtual display cleanup: finished` line, whatever its reason: in the usual case it
     is the last info line of the teardown (the config revert after it logs nothing), so it stands for the
     end of `/cancel`. With no virtual display to clean, the last of the other lines stands. Expected: the
     time of each Quit is accounted for by the span from the first line to that one, and the client's
     `cancel answered ms` agrees with it to about a second.
   - From Apps, with the game left running by a Disconnect: open its actions and choose Quit. Expected:
     "App quit.", with the lines `quit cancel sent`, `quit cancel answered ms=N` and `quit check answered
     ms=N` and none of the stream lines. On the TV on 2026-10-29, with no stream running, `/cancel` answered
     in 466 ms and the check in 74 ms.
2. Disconnect (TV, S22). Source: `GameStreamActions.disconnect`.
   - Stream the game, open the menu and choose Disconnect. Expected: "Disconnecting from `<game>`…" shows over
     the user's background for at least about 1 s, then the Library says "Disconnected. `<game>` is still
     running on the PC.", and the game is still running (its Continue row reads "Running on `<host>`").
   - Expected in logcat: `I Borealis.APP: disconnect accepted`, `I Borealis.APP: connection stop done
     ms=N` and one `I Borealis.APP: activity finished`. The time from `disconnect accepted` to `activity
     finished` is about 1 s when the stop is quick, right after `connection stop done` when the stop takes
     1 to 5 s, and about 5 s, before `connection stop done`, when the stop takes longer. No `Duplicate
     finish request`, no error screen.
3. The menu with no lateral movement (TV, S22 with a pad). Source: `:borealis:stream` menu, issue #98.
   - Open the menu. On every row (Back to stream, Keyboard, the Send keys chips, the option rows of the
     layout, Refresh the picture, Session info, Disconnect and Quit), press Left and Right on the D-pad
     of the remote or the pad, and push the left stick left and right. Expected: the focus outline stays on
     the row, no value changes and the menu does not close.
   - Press OK (or A) on an option row: Overlay, and Gamepad mouse on the TV and the handheld layout (Pointer
     speed shows once it is on), or Touch on the phone layout. Expected: the value changes to the next one,
     and after the last it goes back to the first.
   - Press Down from the top to Quit and Up back to the top. Expected: every row and every Send keys chip is
     reached once, in one order (the chips are a vertical list).
   - The sequence of D4 of the Sprint 12 round, adapted. The round pressed 25 Downs, OK, Right, OK on the
     S22 and 14 Downs on the TV. Quit was not reached on the S22; on the TV those keys reached it (section
     17, D4). Press Down to Send keys, OK (its chips open), Right, OK (they close), then Down to Quit.
     Expected: Quit is reached, and OK opens the popup of step 1 (the tests `InGameMenuFocusTest` and
     `UsbChromeMenuFocusTest` pin this form).
   - S22, touch: tap a segment of Overlay and Touch (the phone layout, no pad), and with a pad of Gamepad
     mouse and Pointer speed. Expected: the tapped value is chosen.
4. Combos (S22, with a keyboard and a mouse; the set-up of 3.28, A9; a Notepad test file open on the PC,
   section 5). Source: `Game.kt` (`handleSpecialKeys`, the Back hold of the mouse), issue #102.
   - With the input grabbed, press Ctrl+Alt+Shift+M and release the keys. Expected: the menu opens when
     the keys are released, and Notepad shows nothing (the modifiers reach the PC; only the M is eaten). Close
     the menu. Release the grab with Ctrl+Alt+Shift+Z and repeat. Expected: the same.
   - Press Ctrl+Alt+Shift+Q. Expected: the flow of step 2 (Disconnecting, then the Library notice), with
     `disconnect accepted` in the log.
   - Settings, Input, "Mouse back and forward buttons": On. In a stream, hold the Back (side) button of
     the mouse. Expected: the menu opens after about 1 s, and the PC gets no Back. Press the button briefly.
     Expected: the PC gets Back on release (use a browser on the PC that has gone through two pages).
     Hold the right click for 2 s. Expected: the Borealis menu does not open, and the PC gets a held right
     click (the context menu of Notepad opens when you release it). With the setting Off, holding the side
     button opens no menu either.
     A game that uses the side button as push-to-talk opens the menu after 1 s: known.
   - The hint, once. It shows the first time for six seconds, or until a panel opens, and the app remembers
     it (`menu_hint_shown` in `shared_prefs/BorealisStream.xml`). To see it again, stop the app and run
     `adb -s <serial> shell am force-stop io.github.magalz.borealis.debug`, then
     `adb -s <serial> shell run-as io.github.magalz.borealis.debug rm shared_prefs/BorealisStream.xml`.
     With the keyboard and the mouse attached and no pad, and the setting Off, expected: "Press
     Ctrl+Alt+Shift+M or press the mouse Back and Forward buttons together for the menu". With the setting
     On, expected: "Press Ctrl+Alt+Shift+M, hold the mouse Back button, or press Back and Forward together
     for the menu" (Sprint 17b, BORE-18; [3.33](#333-sprint-17b-checks), step 22). Without a keyboard or a mouse, expected: "Pull the handle down or press Back
     for the menu" on the phone, and "Press Back for the menu" on the TV.
5. A second device (TV and S22, in both orders). Source: `NvConnection.askAboutRunning`,
   `LaunchConflicts`, issue #101, [UC-003](../use-cases/0003-join-or-replace-a-running-app.md). Read the
   Audit trail of the second device afterwards (3.15, step 5): the `LAUNCH_CONFLICT` event reads
   `choice=<join|quit|cancel> running_app=<id> entry=<asked|chosen>`.
   - **Same app, a choice of the user.** Start Desktop on device 1 and Disconnect. On device 2, tap the
     tile of Desktop in Apps (it reads running), or choose Resume in its actions, or use the Continue row of
     Hosts. Expected: no Conflict dialog, the stream resumes, the log has `running app joined on the user's
     choice` (`Borealis.LAUNCH`), and the audit reads `choice=join` and `entry=chosen`.
   - **Same app, no choice (S22).** Pin a shortcut of the game on the S22 (3.28, B6). Start the game on the
     TV, Disconnect, and tap the shortcut on the S22 with Borealis running. Expected: the Conflict dialog
     "An app is already running" says that `<game>` is already running and can be joined or quit and started
     again, with Join, Quit and relaunch, and Cancel, and Cancel has the focus. The log has no `quit cancel
     sent` before the answer. Answer each in a new attempt. Join: the stream resumes (`entry=asked`). Quit
     and relaunch: the game restarts, and the TV's stream, if it still ran, ends (`choice=quit`). Cancel:
     the S22 returns to Apps with no error, and `quit cancel sent` never appears (`choice=cancel`). The
     Streamer has no shortcut or poster to launch from (3.28, B7): `not applicable` there.
   - **Another app, both orders.** With Desktop running from device 1, open the actions of the game on device
     2 (a long press on the S22, hold OK on the TV) and choose Start. Expected: the Conflict dialog says that
     Desktop is already running and can be joined, or quit and `<game>` started, with Join, Quit and start,
     and Cancel focused. Nothing is quit before the answer: `quit cancel sent` appears only after Quit and
     start. Run it with the TV first and the S22 second, then the other way round.
   - **Try again.** Cause a drop as in step 7 while the game runs. Restore the network, then choose Try again
     on the popup (with the network still blocked the start only fails again). Expected: the Library opens
     on that game and the stream resumes it with no dialog (`entry=chosen`). Then drop a stream, quit the
     game on the PC, restore the network and choose Try again. Expected: the game is launched anew, with no
     dialog. The choice is used once: a pinned shortcut tapped afterwards asks.
   - Known limit, not a `fail`: if another device restarted the app that the Library shows running, Resume
     enters it without asking (the host gives no session id; discussion
     [#221](https://github.com/NortheBridge/luminalshine/discussions/221)). Record it if you see it.
6. The background and the glass (TV, S22). Source: ADR 0061, issues #103 and #104. Settings, Appearance has
   "Background" (the style) and "Stream menu style" (Blurred or Solid; Blurred is the default). It has no row
   for the background before and after the stream: those screens follow the Background, as the Library does
   (the owner dropped that row on 2026-10-30). Accessibility has Reduce motion, Transparency, High contrast
   and Thicker focus outline.
   - TV, a clip style (Northern lights). Launch the game. Expected: the Starting screen shows its steps
     on a glass panel over the background. The clip plays during the first steps and shows its still from
     "Preparing the display" on, where the stream holds its decoder. The background goes when the stream
     shows, with no frame of it over the first frame. The log has no `W Borealis.APP: Background video failed`, and the start
     reaches its first frame within the spread of the runs with the background Off (10.5 to 18 s in the
     comparison of 2026-10-28). Record the time from OK to the first frame, three starts with the clip style and
     three with the style Off. Quit: the Quitting screen shows the still of the clip while the stream stops, and the clip
     plays again once the connection has stopped.
   - TV, Aurora curtains. Expected: the background keeps moving on the Starting screen and the Quitting
     screen, as it moves in the Library. Set Reduce motion to On: it stands still on every screen, as it does
     in the Library. Set Background to Off: the screens stand on the plain page. Put the settings back.
   - Every screen outside the game stands on that background: Starting, the Conflict dialog (step 5), the
     error popup (step 7), Quitting and Disconnecting.
   - S22, an HDR stream (Settings, Video, HDR on and Codec HEVC; 3.12). Open the menu. Expected, as an
     `owner check`: the menu stands on a blurred, live copy of the stream, the colour of the copy is right
     (no green or purple cast) and no large patch of colour shows on the panel (the spike saw one for a
     moment, once), and the glass changes with the video. The first copy after the menu opens was slow in the
     spike (129.7 ms on the S22): note whether the menu opens with a visible delay.
   - Over a bright frame (a white window on the PC) and a dark one, open the menu and the Quit popup.
     Expected: every text keeps its contrast through its halo, the focus outline is visible through its
     casing (also with Thicker focus outline on, where 0.5 dp of the casing is cut at the edges of the panel:
     known), and the segmented controls (Touch, Pointer speed, Overlay) sit on a solid container with
     readable labels.
   - Set Reduce motion On. Expected: the menu glass is solid (no copy of the stream) and the background is
     still. Set Transparency Off, then High contrast: the menu and the popups are solid. Set Stream menu style
     to Solid: the same. Put the settings back.
7. The failed popup (TV, S22). Source: `Game.connectionTerminated`, `FrozenFrame`, issue #105. This needs a drop of
   the stream that keeps adb up.
   - TV: block the network of the app only. The block takes about 3 s to bite (on 2026-10-29 the video kept
     decoding until then). Run:

     ```sh
     adb -s <serial-tv> shell cmd connectivity set-chain3-enabled true
     adb -s <serial-tv> shell cmd connectivity set-package-networking-enabled false io.github.magalz.borealis.debug
     ```

     Restore it as soon as the popup shows:

     ```sh
     adb -s <serial-tv> shell cmd connectivity set-package-networking-enabled true io.github.magalz.borealis.debug
     adb -s <serial-tv> shell cmd connectivity set-chain3-enabled false
     ```

     S22: the same commands (not tried there), or disconnect the client from the host's Web UI, which gave
     an ENet -1 and a copy of the frame on 2026-10-29.
   - Stream the game, then drop it. Expected in logcat: `I Borealis.VIDEO: Frozen frame requested
     width=<w> height=<h>` (a quarter of the video size), before `E Borealis.UPSTREAM: Connection
     terminated: -1`, and then `I Borealis.VIDEO: Frozen frame copied ms=N`, with `I Borealis.APP:
     connection stop done ms=N` between them or after. On the TV on 2026-10-29 the request came 16 ms before
     `Connection terminated`, the stop was done 231 ms after it, and the copy, which ended after the stop,
     took 314 ms. A `W Borealis.VIDEO: Frozen frame failed reason=copy` means the copy failed: the popup then
     stands on the background. Record it, with the time between the request and `connection stop done`.
   - Expected on the screen: a centred popup "`<game>` stopped" with "The stream ended. The PC may have quit
     the app, or the connection dropped.", the line "Error -1", and the buttons Try again (focused),
     Diagnostics and Close (Wake PC where the host is offline, Pair again where the certificate changed). Read
     the text with `adb -s <serial> shell uiautomator dump /sdcard/borealis-ui.xml`, pull it, read it and
     delete it from the device and from your disk. Behind the popup, as an `owner check`: the last frame of the
     stream, frozen and blurred, under a light scrim (the page at 35 %), and the panel firm (85 % of the
     surface with Blurred). A tap outside the popup does nothing (S22). Back (or
     B on a pad) closes the popup and opens the Library, which shows the game still running. Diagnostics
     opens the diagnostics, and Close does what Back does. While the copy is pending, for about 0.1 to 0.3 s (76 ms
     on the S22, 314 ms on the TV), the popup is on black with a solid panel, then on the frame.
   - The panel follows the Stream menu style: glass with Blurred, solid with Solid, Transparency Off or High contrast.
     On a phone in landscape the actions stack, and with a large text size the panel scrolls (S22). A
     rotation after the drop leaves the frozen frame at its old place: known.
   - A drop before the first frame. Start a stream and block the network while the Starting screen shows (the
     start takes 10 to 20 s). Expected: the popup stands on the user's background, with its text, and the log
     has no `Frozen frame` line (the copy is asked for only after the first frame). Restore the network.
   - A Quit and a Disconnect (steps 1 and 2) leave no `Frozen frame` line. A stream that ends with the
     graceful code gets no copy and no popup: the activity finishes. Whether ending the app on the PC from
     the host's Web UI arrives as the graceful code or as a `-1` has not been observed (3.27, step 10):
     record the code of `E Borealis.UPSTREAM: Connection terminated: <code>`. A `-1` with no Quit pending
     is a drop, with a copy and the popup of this step; it is not a `fail`.
8. End. Put the Appearance and Accessibility settings back, and remove the pinned shortcut if it is not
   wanted. Quit the app on the S22, and end with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on
   the Streamer.

The results are in [section 20](#20-results-sprint-15).

### 3.30 Owner's 20-minute UAT (Sprint 15)

This is the owner's run by hand, after the checks of 3.29, on the Google TV Streamer (with the owner's OK) and
on the S22, against LuminalShine on the owner's PC. It needs no sound: nothing in it depends on audio. It
needs the owner's hands and eyes: the remote, a pad, the keyboard and the mouse, the second device and the
frozen frame. The orchestrator reads the logcat afterwards. Do not record a host name, an address or a PIN,
and take no screenshot of the stream (section 5).

Before you start: the same build is on both devices, both are paired, the host is Online, and no app runs.
The orchestrator has the drop commands of 3.29, step 7, ready for the TV and the S22. Settings are the
defaults: "Stream menu style" Blurred, Reduce motion Follow system, Transparency Standard.

Steps, with the minutes that the plan gives them:

- **U1. Quit and the popup (TV, 3 min).** Stream a game. Open the menu with Back and choose Quit. Look at the
  popup: is it centred, readable over the glass, with Cancel focused? Press Back once (only the popup
  closes), open it again and choose Quit. Look at the Quitting screen: does it appear at once? Does it stay
  quiet over the background? Note how long it takes to reach the Library, and whether anything looks like an
  error.
- **U2. The menu without lateral movement (TV, 2 min).** Stream again. In the menu, press Left and Right on
  the remote on a few rows, then OK on Overlay and Gamepad mouse. Does the focus stay? Do the values change on OK
  and wrap? Press Down and Up through every row to Quit. Press Back to leave the menu.
- **U3. Disconnect (TV, 1 min).** Menu, Disconnect. Is "Disconnecting from `<game>`…" long enough to read?
  Does the Library say that the game is still running?
- **U4. The look (S22, 5 min).** In Settings, Appearance, look at "Stream menu style" (Blurred or Solid).
  There is no row for the background before and after the stream: those screens follow the Background of the
  Library. Start a stream with Reduce motion on Follow system. Look at the Starting screen (does the
  background move, as it does in the Library?), the menu (is the glass blurred, live, with the right colour;
  is the text readable over a bright window on the PC?), and the Quitting screen. Then set Stream menu style
  to Solid, and Reduce motion to On, and look again (does the background stand still?). Put them back.
- **U5. The dropped stream (S22, 3 min).** Stream a game. The orchestrator drops the connection. Look at the
  popup: is the last frame of the stream behind it, frozen and blurred, under a light scrim, with a firm panel
  that does not look like a hole, and does it look right? A tap outside does nothing. Press Back: does the
  Library show the game still running? This is the check that no capture can make: the judgement is yours.
- **U6. A second device (TV and S22, 4 min).** Start the game on the S22 and Disconnect. On the TV, tap the
  running game: it resumes with no question. Disconnect on the TV. On the S22, tap the pinned shortcut of the
  game (or, if you have none, choose Start on another app): does the dialog ask, with Cancel focused? Choose
  Cancel, then try Join once.
- **U7. The keyboard and the mouse (S22, 2 min).** With a keyboard and a mouse attached, stream, press
  Ctrl+Alt+Shift+M and release: does the menu open? Close it. Set "Mouse back and forward buttons" to On, and
  hold the Back button of the mouse for a second: does the menu open? Press it briefly: does the PC go back?
  Put the setting back to what it was.

At the end, put the Appearance and Accessibility settings back to the defaults named above, quit the game on
the S22, and end with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

Record the result in this table, one row for each step. Use `pass`, `fail` or `not applicable`, and write
what you saw in the notes. A `fail` needs a note.

| Step | Device | Expected | Seen | Pass or fail | Notes |
| --- | --- | --- | --- | --- | --- |
| U1 Quit and the popup | TV | popup centred and readable; Quitting at once; the Library | | | |
| U2 The menu without lateral movement | TV | Left and Right do nothing; OK cycles; Quit reached | | | |
| U3 Disconnect | TV | the screen is readable; "still running" notice | | | |
| U4 The look | S22 | the background moves and, with Reduce motion, stands still; Blurred, Solid; readable text | | | |
| U5 The dropped stream | S22 | last frame frozen and blurred behind the popup; Back to the Library | | | |
| U6 A second device | TV, S22 | a tap on the running game resumes; the shortcut asks | | | |
| U7 The keyboard and the mouse | S22 | the chord opens the menu; the Back hold opens it; a short press goes back | | | |

### 3.31 Sprint 16 checks

Run these on the Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for the TV,
against LuminalShine on the owner's PC. Sprint 16 fixed the defects that the conversions of Sprints 12
to 14 had kept ([roadmap](../roadmap.md#sprint-16-fixes-of-the-converted-code); issues #108 to #113).
The steps check the fixes that change what a device does. Each step names its entries, which are the
triage ids of item (b) of the three conversion blocks of the roadmap. Record each item as `pass`,
`fail`, `owner check` or `not applicable`, with a short note for each `fail`. A finding goes to
Sprint 17 unless it is a Sprint 16 regression.

Steps 1 to 8 need no hands on the devices beyond `adb`; the picture and the sound of steps 4, 5
and 7 are `owner check` items for the owner's eye and ear. Steps 9 to 17 need the owner: a mouse, a
keyboard, a stylus, a pad, the fingers on the screen, the host asleep or stopped, a new pairing, or
Samsung DeX. Do
not record a host name, an address, a MAC address or a PIN, and take no screenshot of the stream
(section 5).

Before you start:

1. Install the build of the phase head on both devices (1.2). Both are paired with the host, and the host is
   Online. The app ids are those of the debug build, `io.github.magalz.borealis.debug`.
2. Keep one logcat capture per device (1.4). Clear it before each step. Keep it masked and outside the
   repository (section 17, P2). Keep the host log open (1.3, step 5).

Steps:

1. The app list after polls (S22, TV). Entry S12-01. Source: `ComputerDetails.update`.
   - Open the Apps screen of the host and leave it open for several minutes, so that many polls run.
     Expected: the app list stays whole, with no empty state between polls.
   - Start an app, Disconnect, and resume it from the Library. Expected: the app name comes from the
     cached list, and an HDR app still starts in HDR.
2. mDNS discovery after leaving the app (S22). Entries S12-04 and S12-18. Source:
   `NsdManagerDiscoveryAgent`, `DiscoveryService.onDestroy`, `ComputerManagerService`.
   - Open the Library, press Home, wait about a minute, and open the app again. Do it three times.
     Expected: the host is found each time, and logcat has no `RejectedExecutionException`. Note any
     warning `NSD: Service info callback of <service> is gone already: <message>`: the agent
     tolerates a callback that the platform already dropped, so it is not a `fail`.
   - Open Add host, add the host by its address, then try an address where nothing answers.
     Expected: the host that answers is added; the address that does not answer adds no host; the
     Library still lists the host that mDNS found.
3. A cancel during a start, and a leave on the Connecting screen (S22, TV). Entries S12-09, S12-11
   and G-S2, with the wave 2 changes of `NvConnection.stop()`. Source: `NvConnection.stop`,
   `Game.stopConnection`.
   - Start a stream and press Back on the Connecting screen, before the stream starts. Expected: the
     Library, with no failure screen and no error popup, and no `<stage> failed` line at error level
     in logcat. The pad is released (the controller handler stopped), and the audit trail (3.15)
     has no `SESSION_START` left open.
   - Start the same app again at once. Expected: it starts, with no hang. Leave it and start a second
     stream right after. Expected: it starts too.
   - In the host log, check the first leave. Expected: if the leave came before the launch request, the
     host launched nothing. On a GFE host, if one is at hand, cancel before the launch too. Expected:
     the host launches nothing (`not applicable` without a GFE host).
   - Back out during a launch retry, while the host answers 409 or 503 (a second device holding the
     host, as in 3.5 and 3.8). Expected: no ANR, and the next stream starts.
   - Start a stream and choose Disconnect on the Starting screen. Expected: the Library within 1 to
     5 s (`GameStreamActions` keeps the Disconnecting screen at least 1 s and waits for the stop at
     most 5 s).
   - If a native start fails (a stage failure), leave, then start again. Expected: the next stream
     starts.
4. HDR and the decoder start (S22, TV). Entries B1, H2, H6 and R8. Source: `MediaCodecHelper`,
   `MediaCodecDecoderRenderer`, `MoonBridge.VIDEO_FORMAT_MASK_10BIT`.
   - Start an HDR stream, as in 3.12, on each device that supports it, with HEVC Main10 and with AV1
     Main10 where the device and the host support it, and a stream with HDR off. Expected: HDR starts
     as before Sprint 16, and the picture is right (an `owner check`).
   - In logcat, note the decoder names, any `Found Adreno GPU` line, and any `Skipping
     decoder that throws for its capabilities` line. A skipped decoder for HEVC or AV1 is a finding
     for the Sprint 17 item on H6, not a `fail`.
5. A stream stop and restart (S22, TV). Entries B4, R1 and R3. Source: `callbacks.c`,
   `MediaCodecDecoderRenderer.stop` and `cleanup`.
   - Start a stream, Disconnect, start it again, and Quit. Do it twice on each device. Expected: each
     start shows video and plays audio (an `owner check`), and each stop reaches the Library.
   - Expected in logcat: no line with `the Java call threw an exception` and no Java stack trace from
     the bridges.
6. The host latency in the stats overlay (S22). Entry R4. Source: `VideoStats.add`.
   - Turn the performance overlay on, stream for a minute. Expected: the host latency line shows
     values above zero, and its lowest value does not drop to 0 while the host sends latency.
7. Audio start, stop and restart (S22, TV). Entries A1 to A7. Source: `AndroidAudioRenderer`.
   - Start a stream with sound playing on the PC, Disconnect, and start it again. Expected: the sound
     plays after each start (an `owner check`), and logcat has no exception from the audio renderer
     at the stop.
8. The upgrade with the legacy 5.1 switch (S22). Entry P3. Source: `LegacyMigrations`.
   - Put `checkbox_51_surround` = true in the default preferences of the installed debug build (with
     `run-as`, the app stopped), with `list_audio_config` set to 7.1 (`71`). Start the app. Expected:
     the audio setting reads 7.1, and the legacy key is gone after the first start.
   - Again with `checkbox_51_surround` = true and no `list_audio_config`. Expected: the audio setting
     reads 5.1, and the key is gone.
   - Put back the audio setting that the device had.
9. The Library offline state after a re-open (S22). Entry S12-15. Needs the owner to stop
   LuminalShine. Source: `ComputerManagerService`.
   - With the Library open, the owner stops the host. Expected: the host shows Offline and stays
     Offline.
   - Close the app, wait more than 30 s, and open it again. Expected: the host shows Unknown, then
     Offline after its first poll. The owner starts the host again. Expected: it comes back Online.
10. Wake-on-LAN (S22). Entry S12-05. Needs the owner to put the PC to sleep. Source:
    `WakeOnLanSender`.
    - Wake the host from its Options. Expected: the PC wakes, and the host comes back Online. A port
      out of range needs an HTTP port above 65514 and is not checked here.
11. A host list with a forgotten host (S22). Entries P11 to P13 and S12-16. Needs the owner to pair
    the host again afterwards. Source: `ComputerDatabaseManager`, `ComputerManagerService`.
    - Forget the host from its Options, close the app and open it again. Expected: the Library opens
      with no error, any other saved host is listed, and the forgotten host is no longer a saved host.
    - Pair the host again (3.1), close the app and open it again. Expected: the host is listed once,
      Online.
12. Pointer capture on focus changes, and the external keyboard (S22, with a mouse and a keyboard).
    Entries K3, K4, K5 and G-K1. Source: `AndroidNativePointerCaptureProvider`, `Game.onWindowFocusChanged`.
    - Stream with the input grabbed. Pull down the notification shade and close it, three times.
      Expected: the mouse is captured again after each, and logcat has `Using the native pointer
      capture`.
    - Press Ctrl+Alt+Shift+Q and keep Ctrl, Alt and Shift held. Pull down the shade, close it,
      release the keys, and press a letter in the Notepad test file (section 5). Expected: the
      letter is typed, and the stream does not disconnect.
13. The mouse and stylus buttons (S22). Entries G-M1, G-M2 and G-M4. Source: `Game.handleMotionEvent`.
    - With a mouse: click, right-click, middle-click and drag on the PC. Expected: each button acts
      once, and no button stays down.
    - With a stylus that has a button, if one is at hand: press with the button held, release the
      button while the tip stays down, then lift. Expected: no host button stays down, and none is
      pressed twice.
14. The on-screen controller (S22). Entries O1 to O6, O9 and O10. Source: `virtual_controller/`.
    - Turn the on-screen controller on, with no pad. Touch the left stick straight above its centre,
      then straight below. Expected: the stick moves up, then down.
    - Look at the D-pad. Expected: its four lines start at the same distance from the centre (an
      `owner check`).
    - Touch a stick once, right after the stream starts. Expected: it is not taken for a double
      click. This is a smoke check only: the window that O3 fixed is at an uptime of 0, which a
      device does not reach. Hold a button for more than 3 s. Expected: nothing happens at 3 s, and the release
      reaches the host.
    - Press Y while a pad is on the same controller number. Expected: Y works, and the pad's paddles
      and touchpad are not changed.
    - A corrupt saved layout: with the layout edited and saved, remove the height of one element from
      the saved entry (with `run-as`), and start a stream. Expected: that element is at its default
      place, and the others keep their saved places.
15. The two-finger trackpad tap and scroll (S22, trackpad mode). Entries G-M7 and T3. Source:
    `RelativeTouchContext`.
    - Tap with two fingers, lifting the second finger first, then lifting the first finger first.
      Expected: one right click each time.
    - A tap with the second finger landing about 150 ms late, in both lift orders. Expected: one right
      click each time. A long two-finger hold gives no click. Sprint 17b (BORE-21, BORE-22); the
      cases are in [3.33](#333-sprint-17b-checks), step 15.
    - Scroll with two fingers, drifting sideways. Expected: no scroll for the sideways drift; a slow
      vertical drift still scrolls.
16. Pads (S22, and the TV with the owner's OK). Entries U3, C12, C20 and C21. Needs the owner's pads.
    Source: `ControllerHandler`, `driver/`.
    - Weak rumble: in a game with light rumble, or the host's controller test, on a pad that rumbles
      through the phone's fallback or through Android. Expected: a weak rumble is felt, not dropped.
    - Battery: on a pad for which Android reports a battery (`dumpsys input`), with the host making a
      DualShock 4, a DualSense or a Switch Pro Controller. Expected: the battery level reaches the PC,
      rounded, from 0 to 100 (the owner picks where to read it on the PC).
    - A device change: hold a button and a trigger while Android reports a change of the pad (a
      change of the same device, not a removal and a new pad; how to cause one on these pads is
      open, so note what was tried). Expected: the host does not see the held button released by the
      change, and the gamepad mouse, if it was on, stays on.
    - Trigger motors at stream end: only with a GIP pad (Xbox One or Series) on USB. Start trigger
      rumble in a game, then Quit. Expected: the trigger motors stop. The owner's 8BitDo
      `2DC8:310B` uses the Xbox 360 driver, which has no trigger motors: `not applicable` without a
      GIP pad.
17. The DeX right click (S22 in Samsung DeX, with its touchpad). Entry G-M3. Needs the owner's DeX
    set-up. Source: `Game.handleMotionEvent`.
    - Right-click on the desktop of the PC with the DeX touchpad. Expected: the context menu opens,
      with no left click before it (no selection change).

At the end, put back the settings that the steps changed, quit the stream, and end with
`adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

### 3.32 Sprint 17a checks

Run these on the Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for the TV,
against LuminalShine on the owner's PC. Sprint 17a fixed the stream session, the renderers and the
audio ([roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes); issues #116 to #119). The audio
results are in [Audio measurement, Sprint 17a](#audio-measurement-sprint-17a-2026-11-02).

Record each item as `pass`, `fail`, `owner check` or `not applicable`, with a short note for each
`fail`. The sound and the picture of steps 2 and 13 are `owner check` items, for the owner's ear and eye.
Steps 10 to 12 need the owner: a Bluetooth device, the owner's PC with a LuminalShine build, and a real
keyboard. Do not record a host name, an address, a MAC address
or a PIN, and take no screenshot of the stream (section 5).

1. Install the phase build on the S22 and on the TV. Expected: `logcat -b crash` is empty at the start
   and at the end of the round.
2. Audio by ear on both devices (1080p, Balanced, and Balanced with fps limit). Expected: no run of sound
   in the middle of play. Note the start burst on the S22, if there is one.
3. Detailed overlay on both devices. Expected: the "Audio delay" line is the last line and shows a number
   of tens of ms. A dash is right until the audio track has a timestamp.
4. Stereo fallback. On the TV, on a 2-channel HDMI output, set 7.1. Expected: the stereo notice shows once,
   at the first frame, and the log has `audio output has two channels, stereo asked of the host`, with no
   device name.
5. Leave during the start, on a host with nothing running.
   - Back on the Connecting screen after the host accepted the launch. Expected: the host log shows one
     `/cancel` (the client logs `launch cancel sent`), and no rollback 10 s later. The 10 s check applies to
     `/launch` rows only. A `/launch` that never gets an answer is not cancelled, by design.
   - With Desktop already running (a `/resume`). Expected: no `/cancel`, by design.
   - Leave and start again at once. Expected: the second stream reaches video.
6. Error popup, then rotate the S22, split the screen and leave picture-in-picture. Expected: the frozen
   frame follows the video.
7. Decoder start logs on both devices. Expected: the HEVC decoder is the same as in section 21.
8. Home, picture-in-picture and Disconnect during a stream. Expected: no error popup for any of them.
9. The Sprint 15 open checks, as the roadmap lists them:
   - the start with a clip style on the TV (3.29, step 6, first bullet): three starts with the clip and
     three with the style Off, and no `Background video failed`;
   - Disconnect on the S22 (3.29, step 2);
   - the combos other than Ctrl+Alt+Shift+M (3.29, step 4): Z, Q, a short press of the mouse Back button
     and a held right click;
   - the taps on the segments of the menu, with touch and with a pad on the S22 (3.29, step 3);
   - the second-device question (U6, 3.29, step 5): with a pinned shortcut, and with Start on another app
     while one runs, the Conflict dialog should ask;
   - the error popup on a phone in landscape, with large text (a test and a reference cover it);
   - four render checks that Robolectric cannot make: the offscreen layer of the halo across frames, bitmap
     reuse against the hardware renderer, the colour of an HDR copy on the S22, and the delay of the first
     copy after the menu opens;
   - the new scrim and panel of the popups, and the screens that follow the Library.
10. Owner: the Bluetooth notice on the TV, with the owner's Bluetooth device. Expected: the notice shows at
    the start, and once when the output changes to Bluetooth in the middle of a stream.
11. Owner: the shared-app Quit on a LuminalShine build with NortheBridge/luminalshine#227. The owner installs
    it and rolls back to 26.10.1 after the test. Two devices: the second joins Desktop and quits. Expected:
    the Library notice, and the app still runs on the first device. On 26.10.1 the same Quit shows its 599
    toast about 5 s late (TODO(verify): the 5 s is the design of the held answer, not measured on 26.10.1).
12. Owner: Back with a real keyboard while the in-game menu is open on the S22. Expected: the menu closes.
    Record the result as in the roadmap's Sprint 17a item; code is only changed if it reproduces.
13. Owner's eye on the TV, with the decoder log on: watch for the purple and cyan line at the bottom edge of
    the video. Record the decoder log of any stream that shows it.
14. End: put back the settings that the steps changed, quit the stream, and end with
    `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

### 3.33 Sprint 17b checks

Run these on the Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for the TV,
against LuminalShine on the owner's PC. Sprint 17b changed the Library and Settings, the input and pad
code, and the Compose screens ([roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes)). The steps
run by device first, and the owner's steps come last, because they need the pads, the mouse and the
keyboard.

Record each item as `pass`, `fail`, `owner check` or `not applicable`, with a short note for each
`fail`. An item marked `known` is recorded and is not a `fail`: its card is in the backlog. Do not record
a host name, an address, a MAC address or a PIN, and take no screenshot of the stream (section 5).

Set-up, and put back at the end:

- The PC's network profile is Private, and ports 47984 and 47989 are reachable from the S22. A Public
  profile with the rule "Bloquear Sunshine WebUI Externa" blocks 47984 from the internet side, and then
  pairing fails and the host looks offline ([section 23](#23-results-sprint-17b), the pairing finding).
- On the S22: the system font at its largest (2.0) and Borealis text size Largest, a combined 2.6 as the
  roadmap states. Split screen and 3-button navigation are set for the steps that name them. Keep the
  screen awake with `adb shell svc power stayon <source>`, the source the phone is on (`ac`, `usb` or
  `true`), and set it back to `false` at the end.
- The build is the phase head at the time of the round, with the Native fix of BORE-30 (branch
  `fix/BORE-30-native-send-fix1`) merged in. Step 36 needs that fix.

1. Install the phase build on the S22 and on the TV. Expected: `logcat -b crash` is empty at the start
   and at the end of the round.
2. S22, pinned shortcut from a cold start (BORE-3). Borealis is not running, and a shortcut to an app of
   a host that answers is pinned. Tap it. Expected: the stream starts after the host's first poll. With
   a host that does not answer (block the app's network, as in 3.29, step 7, and restore it at once),
   expected: the offline message, and no stream.
3. S22 and TV, Try again from another device (BORE-4). On the TV, get "Desktop stopped" while the S22
   runs Desktop, then tap Try again. Expected: "An app is already running" with Join, Quit and relaunch,
   and Cancel, and no join without that question. With nothing running on the host, Try again starts the
   app. Repeat in the other order.
4. S22, the header after a Disconnect (BORE-5). Start a stream of Desktop and Disconnect it. Watch the app
   page header from the first frame after the Disconnect. Expected: "Checking…" or the running app, never
   "Nothing running" while the host's state is unknown. Section 23 did not observe the first 9 to 12
   seconds after a Disconnect, so note what the header shows from the first frame.
5. S22, Add host texts (BORE-7). Use Add host in each case and read the message. A host that was paired,
   forgotten and added again by its address: "`<host>` added. It is already paired." A host never paired:
   "`<host>` added. Pair it to see its apps." A host already in the list and offline, added by its saved
   address: "`<host>` is already added." A host already in the list and paired: "`<host>` is already added
   and paired." An empty field and a typo give the errors of 3.28, step B2. Check the keyboard of the
   address field: `.`, `/` and `:` should be at hand (`KeyboardType.Uri`), and a host name must still be
   typeable. Record what the keyboard gives; the owner decides the type.
6. S22, forget and stay on Hosts (BORE-6). Forget a paired host and stay on Hosts. Expected: the host comes
   back as "Found on this network" within the mDNS period, with no app restart. Leave Hosts, then check the
   log for the discovery stop. The JmDNS path of Android 9 to 13 is not checked in this round, covered by
   unit tests: the S22 runs Android 16 and the TV Android 14, and no device of the round runs below 14.
7. S22, Back from Apps to Hosts (BORE-8). Use a slow, a complete, a cancelled and a quick Back swipe from
   Apps. Expected: the screen fades like the other Library screens. A cancelled swipe may show a few blank
   frames: the owner accepted them, so record them and do not fail. Repeat the Back with Reduce motion on.
   Privacy and diagnostics on the phone also fade.
8. S22, Reduce motion (BORE-10). Settings, Accessibility, Reduce motion on. Start Add host to an address
   that does not answer, and an export from Privacy. Expected: both indicators stand still. TalkBack reads
   "Adding host" with no percentage.
9. S22, the Apps screen at 2.6 (BORE-27). Open the Apps screen of a host with a long name. Expected: the
   title and "Desktop running" fit, and the title is stacked above the Show hidden button. Known: in the
   unit runs, Wide at 2.6 still overflows in 3 of 16 runs (TV Luciole and Andika, phone Andika). Handheld
   was not tested at 2.6, so record no handheld result.
10. S22, Audio effects (BORE-11). Settings, Audio. Expected: the summary reads "Lets the device's equalizer
    and sound effects change the stream's sound. Uses a slower audio path, which adds latency." It fits at
    the largest text.
11. S22, sample vibration (BORE-12). Turn on Vibrate in the on-screen controller settings, then Vibrate
    fallback. Expected: a pulse of about 60 ms when the switch turns on, and one when the strength slider is
    released. A device without a vibrator does nothing. The owner's calls on the pulse are in step 39.
12. S22, the stream keyboard in split screen with a pad (BORE-13). Expected: the Esc key is first, and the
    focus starts on Q. A wide landscape phone with a pad keeps the TV row.
13. S22, TalkBack on the stream keyboard (BORE-14). Focus the middle key (T) of the keyboard, and a middle
    segment of the menu. Expected: each is read in screen order, and the focused item is no longer read last.
14. S22, the Trackpad double tap and hold (BORE-20). Expected: a double tap and hold drags, starting within
    the 250 ms window. A tap and a swipe within 250 ms drag. A tap, a tap and a hold act as a triple-click
    drag. A double click and drag selects words in an editor on the PC. A press and hold with no tap before
    it no longer starts a drag.
15. S22, the two-finger tap in Trackpad (BORE-21, BORE-22). Expected, each one:
    - a still two-finger tap is a right click;
    - the second finger lands about 150 ms late: a right click in both lift orders, whichever finger lifts
      first;
    - a long two-finger hold gives no click;
    - a first finger resting still, then a quick tap of a second finger: a right click in both orders;
    - move the pointer, keep the first finger down, and tap a second finger that lifts first: a right click,
      even with 1 or 2 px of jitter (a pre-existing 5-unit scroll may come with it);
    - the second finger slides 20 px or more while the first stays and lifts first: no click;
    - a first finger scrolls 20 px or more while a second finger taps: no click.

    Known, for BORE-44 (backlog): a new finger at index 0 after the first lifted restarts the shared time, and
    a second-finger tap during a double-tap drag still right-clicks unless the dragging finger moved 20 px or
    more. After a pointer move, the order in which the first finger lifts first gives no click.
16. S22, the Touch row in Settings and the Touch sheet (BORE-29). Expected: Trackpad, Direct and Native are
    offered (Off is only in the in-game menu), and Native has its purpose line, "Sends real touch to the PC, as
    on a touchscreen. Needs a host with touch support." The sheet fits at the largest text. Start a stream in
    Native: it starts in Native.
17. S22, Native touch on the PC (BORE-30). On a page or a text editor of the PC, check a tap, a long press, a
    drag and a scroll. Expected: each reaches the PC as touch, as on a touchscreen. A three-finger tap in
    Native sends the fingers to the PC, and the menu still opens the keyboard.
18. S22, the in-game menu's Touch row in a narrow split-screen window (BORE-48, backlog). Known: the Off
    segment is cut at the default size in a 360 dp window (BORE-48). Record it; do not fail. Then, on the S22
    with 3-button navigation, at the largest text size: the Touch row (Trackpad, Direct, Native, Off) has every
    segment inside the panel. The panel loses the end inset of the system bar (up to 48 dp) with 3-button
    navigation, which narrows it (BORE-48, known). Record it; do not fail.
19. S22, the Native segment of the in-game menu (BORE-29). Open the menu in a stream and check the Touch row:
    Trackpad, Direct, Native and Off. Expected: the segment that is active is the one applied.
20. S22, the on-screen controller (BORE-17). Rotate and enter picture-in-picture mid-stream. Expected: the
    layout stays. Move a button in configure mode, then rotate. Expected: the moved place survives. A setting
    changed mid-stream applies at the next stream start.
21. S22 and TV, the chord key with a keyboard (BORE-16). Hold Ctrl+Alt+Shift and press Z, Q, C or M. Release
    the modifiers first, then the key, and then the reverse. Also hold Z first, add the three modifiers, then
    release. Expected: the PC gets no lone key up.
22. S22 portrait, the menu hint with a keyboard and a normal mouse, and no pad (BORE-18). With "Mouse back and
    forward buttons" Off, expected: "Press Ctrl+Alt+Shift+M or press the mouse Back and Forward buttons together
    for the menu". With it On, expected: "Press Ctrl+Alt+Shift+M, hold the mouse Back button, or press Back and
    Forward together for the menu". The On text is about 100 characters and wraps to two lines in the pill;
    check that it reads well. Clear the hint memory as in 3.29, step 4.
23. S22, the Audio delay line with a Bluetooth output (BORE-19). Plug in and unplug a Bluetooth output in the
    middle of a stream. Expected: "(Bluetooth)" shows on the Audio delay line of the Detailed overlay and goes
    away within about 1 second. Compact is unchanged, and the longer line fits in landscape on the S22.
    The text comes in three stages, in this order: "Audio delay —" until the first performance snapshot, about
    1 second after the overlay shows; then, on Bluetooth, "Audio delay — (Bluetooth)" until the delay is
    measured; then the measured delay in ms with "(Bluetooth)", for example "Audio delay 235 ms (Bluetooth)". Known: below Android 13, any
    connected Bluetooth output counts.
24. TV, the Apps screen and the Settings row at 2.6 (BORE-27, BORE-28). Expected: the Apps title fits, and on
    Settings, Stream, the Bitrate row shows "Bitrate" and "10 Mbps" without a cut. Known: at 2.6 on the TV, the
    grid keeps about 60 dp with a host name of 56 characters in Andika (round note of BORE-27).
25. TV, the Audio effects summary at 2.6 (BORE-28). Expected: the summary fits on the TV.
26. TV, the focus after the host Options sheet (BORE-9). Open the Options of a host that is not the first card:
    Options then Back, Wake, Details then Close, and Forget then Cancel. Expected: the focus returns to the card
    each time. Open the sheet, scroll the opener away, and close it. Expected: no crash.
27. TV, the focus after each app sheet action (BORE-34). Do each of these from the app's sheet: Back; an action that
    keeps the screen; Details, then Close; Quit and start. Expected: the focus returns to the app's card each
    time. After Hide, note where the focus lands. Back on a real TV remote works from the sheet.
28. TV, the Back fade and the remote Back from Apps (BORE-8). Expected: the Back from Apps to Hosts fades, and the
    remote Back does the same.
29. TV, forget and stay on Hosts (BORE-6). Expected: as step 6, on the TV.
30. TV, Add host texts and the keyboard (BORE-7). Repeat step 5 on the TV. The TV keyboard may ignore
    `KeyboardType.Uri`: record what it gives, and whether `.`, `/` and `:` are at hand.
31. TV, a pinned shortcut from a cold start (BORE-3). Known: BORE-35 (backlog) says that a TV shortcut to Steam
    Big Picture opens Hosts and starts nothing. Record the result as `known`.
32. TV, the menu hint with a keyboard and a mouse, the setting On and Off (BORE-18). The texts are those of step 22.
33. Owner: the pads, the Ultimate 2 and the Pro 3 (BORE-23, BORE-24, BORE-25, BORE-26). The owner's steps, 33 to 41, come last. PH1: two pads on one
    controller number, with multi-controller off, or a pad plus the on-screen controller, push the same trigger
    or stick: the host gets the stronger value. PH2: a pad without a battery and a pad with one on the same
    number: the host shows the real battery, with no flicker. After the pad with the battery leaves, the host
    shows "no battery" within 120 s. PH3: a USB pad that does not answer at the end of a stream: the stop ends
    in a short time. Only unit tests cover it so far. PD1: a USB Xbox 360 or Xbox One pad with low motor values
    gives a weak rumble, and a host zero stops it. Record `not applicable` for a pad that is not at hand.
34. Owner: the pad battery and a device change while a pad is held (C20 and C12, deferred from 3.32). Hold a
    button and a trigger while Android reports a change of the same pad, and note what was tried. The host must
    not see the held button released by the change.
35. Owner: the Logi M650 and a normal mouse, with "Mouse back and forward buttons" On and Off (BORE-18). With the
    setting On: Back and Forward within 250 ms, in either order, open the menu, and neither reaches the PC; a lone
    Back or Forward pulse reaches the PC within 250 ms; the 1 s Back hold works on the normal mouse. With the
    setting Off, the chord uses the mouse's KEYCODE_BACK and KEYCODE_FORWARD keys: check it on the S22. A Back that
    is a right click while the setting is Off is by design: record it. The M650 side buttons send pulses, so its
    Back hold does not work (section 22, finding 3): record it.
36. Owner, on the PC, with the S22 in Native (BORE-29, BORE-30): set `native_pen_touch` to off for this step, and on
    again after it (step 42). Start a stream in Native. Expected: the notice "This PC does not take touch; using
    Direct", once, and the Touch row of the menu shows Direct. Also: a finger held when the menu opens is released
    on the PC, and choosing Native again after a refusal shows Direct and the notice again, once the first notice
    has gone. The notice stays for about 4 s; a re-pick while it is still up shows no second card, by design of
    `StreamSession.notify`, which drops a notice equal to the one showing. Record whether the refusal state
    survives a recreated Game screen (ledger note, one more ask).
37. Owner, TalkBack on the S22 menu segments (BORE-15). Each segment is read with its selected state, and the active
    one is marked. The phone tree cannot be dumped in landscape, so the owner checks it.
38. Owner, TalkBack on the Library: the app cards read the app name, the double-tap and tap actions and the state,
    and the host cards read the name, the status, the address and the chips such as HDR and HEVC. Record what
    TalkBack reads. Known: the app cards have no text in the accessibility tree, but the owner's TalkBack reads
    the names (2026-11-04).
39. Owner, the sample vibration (BORE-12). The owner decides the strength: 100 % maps to amplitude 127, which is
    weaker than a strong stream rumble. Note that the on-screen controller samples use the default sample, that the
    sample uses the media usage on API 33 and later (it plays with touch haptics off), and that a D-pad key held on
    the strength slider pulses once per repeat. Record the owner's choice, not a `fail`.
40. Owner, the Ultimate 2 Home button held (record only): does the held Home act as Win+Tab on the PC, as Windows
    does for a long press of the Xbox button? Record the result.
41. Owner, Alt+Tab on the S22 with a keyboard (record only, BORE-47). Record whether the first Alt+Tab opens the PC's
    Alt menu, as section 23 found.
42. End: put back the settings the steps changed (the Touch row, the hint setting, the S22 system font and Borealis
    text size, split screen, 3-button navigation, `svc power stayon false`, the host's `native_pen_touch` of step 36).
    Quit the stream, and end with `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

### 3.34 Sprint 18c checks

Run these on the Samsung Galaxy S22 (Android 16) and on the Google TV Streamer (Android 14), with
the owner's OK for the TV, against LuminalShine on the owner's PC. Sprint 18c changed the client
identity, the quit of a game, the logs of the converted code, the window and the pads
([roadmap, Sprint 18c](../roadmap.md#sprint-18c-the-behaviour-bound-places-of-the-converted-code)).
The steps run in blocks: the steps of a block need the same set-up, and block A needs two builds.

Record each item as `pass`, `fail`, `known` or `not applicable`, with a short note for each `fail`.
An item marked `known` is recorded and is not a `fail`: its card is in the backlog. Do not record a
host name, an address, a MAC address or a PIN, and take no screenshot of the stream (section 5).

Builds, and set-up:

- Two release builds, each made in `apps/android` with `./gradlew assembleRelease`. The release
  variant is minified (`minifyEnabled true` in `apps/android/app/build.gradle`), so the round tests
  the release code. Its application id is `io.github.magalz.borealis`. The debug build adds `.debug`
  to it, so a release build does not update a debug install, and no debug build is used here.
- Sign both builds with the same key: set the four `BOREALIS_*` values (`BOREALIS_KEYSTORE_FILE`,
  `BOREALIS_KEYSTORE_PASSWORD`, `BOREALIS_KEY_ALIAS` and `BOREALIS_KEY_PASSWORD`, see the
  [Borealis module README](../../apps/android/borealis/README.md)) to the same keystore for both.
  Android refuses an update that is signed with another key. An unsigned build cannot be installed,
  and a dry-run APK is signed with a discarded key, so neither is used.
- A release build needs an `android-vMAJOR.MINOR.PATCH` git tag in its history, or it stops. Tag
  `0b9b96e54` locally, once, for both builds, as [building.md](building.md) describes
  (`git tag android-v0.0.1 0b9b96e54`, never pushed, deleted after the round). The builds then share the version code, and Android refuses only an
  install with a lower one.
- The old build is `0b9b96e54` (main before 18c-1). Build it in its own checkout, not in the phase
  worktree.
- The new build is the phase head at the time of the round, with BORE-183 merged in; block B needs
  it.
- The PC's network profile is Private, and ports 47984 and 47989 are reachable from the S22, as in
  3.33.
- On the S22, keep the screen awake with `adb shell svc power stayon <source>`, with the source the
  phone is on (`ac`, `usb` or `true`), as in 3.33. Set it back to `false` at the end.
- Turn Verbose logging on (Settings, Privacy and diagnostics) after the first install of the new
  build, so the DEBUG records of the round are kept. Leave "Mask addresses" off for the whole round,
  or step 32 passes trivially.

1. **Block A, update (S22): the old build first, then the new build over it.** S22, old build:
   install it with `adb -s <serial-s22> install <old APK>`, pair the PC, start a stream of Desktop,
   and put the stream in split screen with another app. Expected: the stream starts. Note whether
   the picture or the in-game menu is under a system bar: step 10 compares with that note. End the
   stream.
2. S22, new build over the old one: `adb -s <serial-s22> install -r <new APK>`, without
   uninstalling. Expected: the install succeeds, and the app keeps its data.
3. S22, start a stream of Desktop. Expected: it starts with no pairing prompt, and the PC still
   lists the phone as paired.
4. S22, close the app and open it again. Expected: the PC is still paired, and the Library shows its
   apps.
5. **Block B, full screen (S22, then the TV), with the new build.** S22, start a stream. Expected:
   no status bar and no navigation bar are shown.
6. S22, swipe in from an edge during the stream. Expected: the bars show for a moment, then go away.
7. S22, open and close the stream keyboard, the Android keyboard and the in-game menu. Expected:
   each opens and closes, the picture does not move or change size, and no bar is left on the
   screen a few seconds after each closes.
8. S22, rotate the phone 180 degrees, then lock and unlock it. Expected: the picture fills the
   screen after each change, with no bar over it.
9. S22, picture-in-picture in and out. Expected: the stream comes back full screen.
10. S22, split screen in and out. Note whether the picture or the in-game menu is under a bar, and
   compare with the note of step 1 in the same split screen. Then start a stream while the app is
   already in split screen. Expected: no bar over the picture or the menu, or the same as the old
   build (record which), and full screen with no bar after the app leaves split screen.
11. S22, with 3-button navigation, repeat steps 5 and 6. Expected: as in steps 5 and 6.
12. S22, a stream resolution that fills the display cutout. Expected: the picture reaches the
   cutout, with no bar over it.
13. TV, start a stream and open and close the in-game menu. Expected: the picture fills the TV
   screen, and the menu opens and closes.
14. **Block C, touch and pen (S22). Steps 14 and 15 need a stylus; if none is at hand, record them
   as `not applicable`.** S22, bring the stylus to the edge of the picture, with the picture offset
   in the window. Expected: the pointer on the PC is where the stylus is within the picture, at the
   edge too.
15. S22, the stylus outside the picture. Expected: it moves the PC's pointer as a mouse.
   Known: BORE-165 (owner decision of 2026-12-23: the pen outside the picture stays a mouse).
16. S22, a three-finger gesture, then a quick tap right after it. Expected: the tap is a click, and
   the right button is not held on the PC.
17. **Block D, pads and motion (S22; step 18 on the TV).** S22, with two pads. In Settings, turn off
   Multiple controllers, so that both pads share one number, and turn on Gamepad mouse. Start a
   stream of Desktop, and hold Start on each pad for a second, so that both move the pointer. Hold A
   on both pads over a window's title bar, move the pointer, release A on one pad, then on the
   other. Expected: the window follows the pointer while one pad holds A, and is dropped when the
   last pad lets go. With one pad only, record the step as `not applicable`. Turn Multiple
   controllers on again after it.
18. TV, with a pad and Gamepad mouse on in Settings. Hold Start for a second in a stream, then open
   the in-game menu (a phone has no Gamepad mouse row, so this step is on the TV). Expected: the row
   shows On. Choose Off and close the menu: the pad no longer moves the pointer. BORE-99 is about a
   pad that Android reports as device 0, which cannot be made on demand; unit tests cover it.
19. S22, Settings, Gamepad, turn on Motion sensors and Motion fallback, and use a pad without motion
   sensors as the first gamepad: the phone's own sensors then stand in for it. Stream, open a host
   test that shows the gyro (for example Steam's controller test), and turn the phone in landscape
   and in reverse landscape. Turn auto-rotate on first: the stream follows the phone's rotation lock,
   and the picture must turn over with the phone. Expected: the gyro follows the phone, in the same
   direction in both.
20. S22, plug in a USB pad. Expected: the permission prompt appears, and the pad rumbles. Then
   unplug the pad while it rumbles. Expected: the rumble stops, and the stream goes on.
21. S22, after the mouse was used, close the in-game menu and move the mouse. Expected: the mouse
   moves the PC's pointer again, so the pointer capture is taken again.
22. **Block E, stream and picture.** S22, stop a stream during its start, then end a stream and
   start it again. Expected: the stop ends the start with no crash, and the second start works.
   `adb -s <serial-s22> logcat -b crash` stays empty.
23. TV, a stream with HDR on and the refresh rate set in the stream settings. Expected: the TV shows
   HDR at the refresh rate set in the stream settings.
24. TV, a stream with 5.1 sound, then with stereo sound. Expected: the sound follows each setting.
25. S22, send the app to the background during a stream, then bring it back. Expected: the stream
   picks up again, or ends with its message; no crash.
   Then, on the S22 and on the TV, a stream with Settings, Frame pacing set to Balanced. Expected:
   the picture is smooth, and `adb -s <serial> logcat -d -s ContextCompat` shows no warning.
26. **Block F, network (S22).** S22, quit from the in-game menu (Quit, then Quit again to confirm).
   Expected: the stream ends, and the app shows the Library with no error screen.
   Note (ADR 0064): a quit whose check fails at the network level counts as done, so another
   client's game may show as ended while it still runs. That is the accepted rule, not a `fail`.
27. S22, start a game from the Library while another game of the PC runs. Expected: the running game
   ends, the new one starts, and no "Try again" screen shows. The note of step 26 holds here too.
28. S22, open the Apps screen of the PC, then stop LuminalShine on the PC (the PC awake). Expected:
   after three failed polls (up to about 40 s) the app goes back to Hosts with "This PC is
   offline.", and the PC shows Offline. Then tap the PC. Expected: "Wake-up sent. The PC can take a
   minute to appear." for a PC that can be woken, or "This host is offline. Wake it or check that
   LuminalShine is running." for one that cannot.
29. S22, with the PC asleep, wake it from Hosts. Expected: "Wake-up sent. The PC can take a minute
   to appear.", then the PC appears when it is awake.
30. S22, turn Wi-Fi off and on again, then look at Hosts. Expected: the PC is online again. A PC
   that is not paired shows "Found on this network" in its detail line; a paired PC shows its
   address.
31. **Block G, TV.** TV, after a game was started, go to the home screen. Expected: the app's TV
   channel shows, with its artwork.
32. **Block H, the log (S22).** S22, with Verbose logging on (Settings, Privacy and diagnostics),
   export the diagnostic bundle after the round (Export diagnostic bundle). Look at the failure
   records of the HOST, PAIR and LAUNCH tags, for example `quit check failed`, `poll of a PC
   failed`, `app list poll failed`, `could not reach this address, trying the next` and `could not
   send a Wake-on-LAN packet`. Expected: each has the class of the error and nothing else: no
   address, host name, unique id, PIN, key or certificate, and no stack trace. A local address may
   stay in the other lines (owner rule of 2026-10-24). A poll that fails at the network level writes
   no record, so a PC that is only offline leaves no `poll of a PC failed`.
   Known: `StartFailureLog` writes the message and the stack trace of a failed start. The message
   can hold an address, which the log masks only when "Mask addresses" is on (Sprint 19).
33. **Block I, optional (TV).** TV, optional: with a USB pad, reproduce the TV stall of BORE-174,
   then export the diagnostic bundle right after it. Expected: the bundle holds the log lines of the
   stall, which is the trace that BORE-174 needs. Record the stall as `known`.
   Known: BORE-174, the TV stall with a USB pad attached.
34. End: put back the settings that the steps changed (Verbose logging, the stream's HDR and sound
   settings, and `adb shell svc power stayon false`), quit any stream, and end with
   `adb -s <serial-tv> shell input keyevent KEYCODE_SLEEP` on the Streamer.

## 4. Results templates

Copy one table per device. Use `pass`, `fail` or `not applicable`, and add a
short note for each `fail`. The tables list sections 2 to 3.12. Add a row for
every scenario you ran, such as 3.13 to 3.23 (one row per item for the sprint
checks 3.19 to 3.23).

### 4.1 Samsung Galaxy S22 (USB or wireless ADB)

| Scenario | Result | Evidence | Notes |
| --- | --- | --- | --- |
| 2. Instrumented tests | | Gradle result, serial | |
| 3.1 Pairing | | | |
| 3.2 Wrong PIN | | | |
| 3.3 Unpair | | | |
| 3.4 PC details dialog | | | |
| 3.5 Two devices launching at the same time | | | |
| 3.6 Relaunch right after quitting | | | |
| 3.7 Frame pacing "cap FPS" at the display rate | | | |
| 3.8 Cancel during a launch retry with Back, then launch again | | | |
| 3.9 First frame | | | |
| 3.10 Stream end and reconnect | | | |
| 3.11 H.264 and HEVC | | | |
| 3.12 HDR and HEVC Main10 | | | |

### 4.2 Google TV Streamer (ADB over Wi-Fi)

| Scenario | Result | Evidence | Notes |
| --- | --- | --- | --- |
| 2. Instrumented tests | | Gradle result, serial | |
| 3.1 Pairing | | | |
| 3.2 Wrong PIN | | | |
| 3.3 Unpair | | | |
| 3.4 PC details dialog | | | |
| 3.5 Two devices launching at the same time | | | |
| 3.6 Relaunch right after quitting | | | |
| 3.7 Frame pacing "cap FPS" at the display rate | | | |
| 3.8 Cancel during a launch retry with Back, then launch again | | | |
| 3.9 First frame | | | |
| 3.10 Stream end and reconnect | | | |
| 3.11 H.264 and HEVC | | | |
| 3.12 HDR and HEVC Main10 | | | |

### 4.3 Compatibility row

Copy this row into the compatibility table of
[upstream-sync.md](upstream-sync.md) after the run. The Moonlight Android value
is that of the existing row of that table. The moonlight-common-c value is the
vendored source commit, as the table of that file asks from 2026-10-15: the
revision that [core/third_party/README.md](../../core/third_party/README.md)
records for `moonlight-common-c/` (`591bddf` at this revision), not the fork
tag.

| Borealis tree | Moonlight Android | moonlight-common-c | LuminalShine versions tested | Notes |
| --- | --- | --- | --- | --- |
| `<commit tested>` | 12.2 | `<vendored source commit>` | 26.09.1 (and 26.10.0-beta.1 where the Sprint 10 round of section 15 ran on it) | Samsung Galaxy S22 (USB or wireless ADB) and Google TV Streamer (ADB over Wi-Fi) on `<date>`; instrumented tests `<pass/fail>`; scenarios `<n pass, n fail, n not applicable>`; see the results of this runbook. |

## 5. Data hygiene

1. Before a capture goes into the repository, replace the host name with
   `LUMINALSHINE-HOST`, the `uniqueid` with `00000000-0000-0000-0000-000000000001`,
   the MAC address with `00:00:00:00:00:00`, IPv4 addresses with an address in
   `192.0.2.0/24` and IPv6 addresses with an address in `2001:db8::/32`
   (`core/tests/fixtures/README.md`).
2. Also replace the Web UI address, the ADB serials and the Streamer's IP and
   port in every log and screenshot. The Borealis `Redactor` masks PINs, tokens and
   certificates, but IP masking is opt-in (README, `:borealis:logging`).
3. Never paste PINs, certificates, pairing secrets, `rikey` values or session
   URLs. Crop them out of screenshots.
4. Keep raw captures outside the repository. Commit only scrubbed excerpts and
   the filled templates.
5. A capture must not keep the PC screen. Capture only the overlay or the menu
   of the app, crop or shrink the image so that nothing on the PC is readable,
   and delete it after you have read it. Take no screenshot of a playing stream:
   the logcat lines and the notes are the evidence.
6. Type only into a test file on the PC, for example a Notepad file, so that a
   test never sends keys to another window.

## 6. Results: Phase 1, 2026-10-14

Tested tree: `phase/1-luminalshine-compat` at `d6b3116e` (debug APK), against
LuminalShine 26.09.1 on Windows 11 25H2 with an NVIDIA RTX 3080 Ti, per-client
virtual display, PyroWave off. Devices: Samsung Galaxy S22 (SM-S901E, Android 16,
USB and later ADB Wi-Fi) and Google TV Streamer (Android 14, ADB Wi-Fi, 32-bit
`armeabi-v7a` user space).

| Scenario | Galaxy S22 | Google TV Streamer | Evidence and notes |
| --- | --- | --- | --- |
| 2 Instrumented tests | Pass, 8 of 8 | Pass, 8 of 8 (direct `am instrument`) | Golden vectors and JNI guards through the packaged libraries on both ABIs in use. |
| 3.1 Pairing with the PIN hint | Pass | Pass | Needed the Private network profile (section 1.3). |
| 3.2 Wrong PIN | Pass | Not run | "Incorrect PIN"; `Borealis.PAIR` logged `unpair not confirmed status=404`. The next attempt got 400 `Out of order call to getservercert`: the host keeps the pairing session after the client aborts on a wrong PIN, because `/unpair` is not routed; the attempt after that succeeds (NortheBridge/luminalshine discussion 196). |
| 3.4 PC details dialog | Pass | Pass | Sunshine-compatible 7.1.431.-1; HEVC, HEVC 10-bit, 4:4:4; PyroWave off; HTTP 47989, HTTPS 47984. |
| 3.5 Two devices at once | Started | Failed with 400 `An app is already running on this host` | The host queued the second `/launch` until the first session had started, then answered 400, not 409. No retry is expected for 400. The 409 window (between the `/launch` answer and the RTSP claim) is too short to hit by hand. |
| 3.6 Relaunch right after quitting | Pass, several times | Not run | 503 `restoring the display` was not reproduced. |
| 3.7 Cap FPS | Pass | Not run | Host: `raw_http='1280x720x59'` and `Requested display mode reconciled: HTTP and RTSP agree at 1280x720@59Hz`. |
| 3.8 Cancel during a retry | Not reached | Not reached | No 409 or 503 occurred; covered by `LaunchRetryRunnerTest` and the instrumented golden vectors. |
| 3.9 First frame | Pass | Pass | Preparing message shown until the first frame; first video packet 900 ms after the video stream started (S22, 720p60). |
| 3.11 HEVC | Pass | Pass | `HEVC SPS: profile=Main chroma=4:2:0 depth=8/8`. |
| 3.12 HDR and Main10 | Not run | Not run | Next validation round. |

Host findings, reported upstream:

- Every session that ended with a client disconnect (Back, not "Quit Session")
  wedged in teardown phase "post-join cleanup (5)", and the host restarted 30 to
  60 s later (`Fatal: Hang detected!`); "Quit Session" ended cleanly
  (NortheBridge/luminalshine issue 198).
- Unknown GET paths such as `/unpair` get a second, header-less response on the
  same connection (NortheBridge/luminalshine issue 194).

Follow-ups for the next sprint: a specific message (or one automatic restart)
for the 400 `Out of order call` pairing answer; an option to join the running
session after 400 `An app is already running on this host`; HDR and Main10;
audio check on a longer S22 session (the first 7 s session logged no audio
traffic, while the TV received audio).

## 7. Results: Sprint 2, 2026-10-14

Builds:

- **Galaxy S22:** debug APK built from `3583ffeb`. Release dry-run APK `0.1.0` (versionCode 1000, R8, throwaway signing key) from release workflow run 38651807419 at `a7e0017b`.
- **Google TV Streamer:** debug APK built from `20cfaf09` and, for the final export check, from `26b81a70`.

Host: LuminalShine 26.09.1, as in section 6. Both devices used ADB over Wi-Fi.

| Scenario | Galaxy S22 | Google TV Streamer | Evidence and notes |
| --- | --- | --- | --- |
| 2 Instrumented tests | pass, 10 of 10 | pass, 10 of 10 | Direct `am instrument` on both devices. Includes the new `pairClassifyVectorsMatch` and `classifyPairingRejectsAMessageOver256Bytes`. |
| 3.2 Wrong PIN (changed) | pass | not run | Wrong PIN, then the next attempt got 400 `Out of order call to getservercert`. Logged `category=STALE_SESSION action=RESTART_ONCE`. The pairing reopened with a new PIN and paired. The release build behaved the same. |
| 3.3 Unpair from the PC menu | not applicable | not applicable | Moonlight 12.2 shows no "Unpair" entry; see 3.3. |
| 3.5 Two devices launching at the same time (changed) | pass (first device) | partial | The second device joined through `/resume`, and both streamed at the same time. The 400 conflict dialog could not be reached by hand: while the host builds the first device's virtual display (about 14 s) it does not answer the second device's HTTPS `/serverinfo`, so the second device timed out after 7 s with a connection error (code 0). The dialog branches are covered by unit tests. Host findings below. |
| 3.6 Relaunch right after quitting | - | pass | No 503. Each `/launch` takes about 12 to 14 s because the host builds the virtual display before answering. |
| 3.7 Frame pacing "cap FPS" at the display rate | - | pass | `mode=1280x720x59`. Host: `HTTP and RTSP agree at 1280x720@59Hz`. |
| 3.12 HDR and HEVC Main10 | pass | not applicable | `hdrMode=1`, `HEVC SPS: profile=Main10 chroma=4:2:0 depth=10/10`, `Display HDR mode: enabled`. The picture looked right. The TV attached to the Streamer reports no HDR types (`decoders.json`). |
| 3.13 Borealis settings screen | pass | pass | Switches, version with commit, licences text, and privacy link (browser on the S22, URL text on the TV). The Streamer was driven by the D-pad only. |
| 3.14 Export diagnostics | pass | pass after fix | S22: share sheet, and the zip was saved to Downloads. Streamer: the first build offered the zip to VLC, because VLC accepts any `ACTION_SEND`. Fixed: a TV now saves to `Download/` and shows the `adb pull` command, with no Share button. `adb pull /sdcard/Download/<name>` worked. |
| 3.15 Audit trail | pass | pass | S22 trail: wrong PIN, `STALE_SESSION` restart, pairing success, launches and sessions with codec, resolution and duration. "Erase audit trail" removed entries 1 to 17; only the later sessions remained. |
| 3.16 Stream logs | pass | pass | `Borealis.COMMONC` lines, including "Received first video packet after N ms", in logcat and in the exported `logs/borealis.log`. |
| 3.17 Network privacy | pass | pass | No STUN, WAN-address or connection-test lines in logcat or in either bundle. The "Test network connection" menu entry is gone. |
| 3.18 Release build smoke test | pass | not run | Installed next to the debug build. It started, paired (again through the automatic restart), streamed HEVC and exported diagnostics. |

Secret scan of both exported bundles: no PEM block, salt, rikey, client certificate, pairing secret, uniqueid value or PIN.

Host findings (LuminalShine 26.09.1):

- A second device that resumes a running app joins the first device's per-client virtual display. When either device leaves, the host tears that display down and ends both sessions. On the first join the host also dropped both sessions about 6 s after the second device connected, with `Control stream connection failed: 4` and "No audio traffic was ever received from the host" on both clients.
- While the host builds a virtual display for one `/launch`, about 14 s, it does not answer another client's HTTPS `/serverinfo`.
- The teardown hang of NortheBridge/luminalshine issue 198 recurred after these sessions ended, and the host restarted each time.

Follow-ups for the next sprint:

- Transfer the diagnostic bundle from a TV to a phone with a QR code and a temporary local link.
- Retry `/serverinfo` when it times out while another client's launch holds the host.
- Touch trackpad and mouse input did not work on the S22 with the release build. Compare with stock Moonlight.
- The Streamer has hardware AV1 decoders (`c2.mtk.av1.decoder.lowlatency`), but the upstream decoder selection logged "No AV1 decoder found".
- The first HDR frame on the S22 logged `Trying to restart decoder after CodecException` before the stream settled. Handled in S3-T3: the first IDR now goes to the restarted decoder instead of being dropped.
- The audit `SESSION_START` records the requested frame rate (60), not the negotiated one (59).

## 8. Results: Sprint 3, 2026-10-15

Builds: debug APKs from `a30cc3d4` (instrumented tests and the first transfer
check) and `589b22dd` (all other rows). Host: LuminalShine 26.09.1 as before.
On 2026-10-15 the owner enabled the host's `mouse` setting, which had been
`disabled`; `keyboard` is still `disabled`. Both devices used ADB over Wi-Fi.

| Scenario | Galaxy S22 | Google TV Streamer | Evidence and notes |
| --- | --- | --- | --- |
| 2 Instrumented tests | pass, 10 of 10 | pass, 10 of 10 | Direct `am instrument` at `a30cc3d4`. |
| Touch and trackpad (Sprint 2 follow-up) | pass | not applicable | Works once the host's `mouse` setting is enabled. The Borealis input code is the same as Moonlight 12.2; see [host contract, section 13](../host-contract/luminalshine.md#13-input). The keyboard was not tested, because the host's `keyboard` is disabled. |
| HDR start (S3-T3) | pass, 3 of 3 | not applicable | `Restarting the decoder to apply HDR metadata`, then the first output 155, 107 and 137 ms after the first video packet, with no `Requesting IDR frame on behalf of DR` and a real picture. Before the change (`fce19dc4`) the same start stalled 2.2 s, and 7 s in Sprint 2. An SDR start is unchanged: output 53 ms after the first packet, no restart. |
| Cap FPS in the audit (S3-T2) | not run | pass | "Balanced with FPS limit" on the 60 Hz Streamer: `SESSION_START` detail `codec=HEVC hdr=false resolution=1280x720 fps=59`. |
| Two devices, `/serverinfo` retry (S3-T2) | first device streams | partial | The Streamer opened the same app 1 s after the S22 started it. It logged `server info timed out, retrying attempt=2 max=3` and then sent `/resume` instead of failing with error 0. The host then rejected its RTSP handshake (host `Failed to verify RTSP message tag`; client `Failed to decrypt RTSP response`, RTSP error -1). With a 4 s gap, `/serverinfo` answered after 6.7 s without a retry, and the same RTSP failure followed. The conflict dialog was not reached. |
| Send to phone (S3-T4) | pass (phone side) | pass | The S22 camera read the code. The page opened, the zip downloaded, and the Streamer showed "Downloaded". The phone's file has the same SHA-256 as the copy in the Streamer's `Download/` (72,359 bytes). Chrome's preconnect produced one 408 after the download, which is harmless. From a PC on the same network: the page answers 200 without consuming the link, a wrong token gets 404, HEAD gets 405, the zip 200, the next request 410, and then the port closes. The token never appears in logcat, and the bundle holds only redacted secret fields. The first build clipped the status line at 1080p; fixed in `f401d7b8` and checked on the device. 720p was checked only in Robolectric. |
| AV1 (Sprint 2 follow-up) | not applicable | not applicable | No client change. Moonlight 12.2 uses AV1 only when "force AV1" is set, and the test host's GPU has no AV1 encoder (`av1_nvenc` is not supported); see [host contract, section 9](../host-contract/luminalshine.md#9-codec-advertisement). |

Host findings (LuminalShine 26.09.1):

- The host process crashed right after the virtual display cleanup of a
  session that had just ended: `Fatal: CRASH: unhandled exception 0x20474343
  ... KERNELBASE.dll`, minidump written. It restarted about 9 s later. A
  `/resume` sent in that window got a connection reset. The two other session
  ends in this round did not crash.
- A second client whose `/resume` is accepted while the first client's
  `/launch` is still setting up fails its RTSP handshake, as described in the
  two-device row.
- While the host builds a virtual display for one client, other HTTPS requests
  still wait: 6.7 s and more than 7 s in this round (luminalshine#202).

Follow-ups:

- A second device that joins during another device's launch: after the
  `/serverinfo` retry, the RTSP handshake fails. The host side needs an issue.
  On the client, consider waiting until the first session is streaming before
  `/resume`, or retrying the start once.
- In that case the RTSP error -1 text points to firewall ports, which is
  misleading.
- Check the Send to phone dialog on the Streamer at 720p output.

## 9. Results: Sprint 4, 2026-10-15

Build: the debug APK from the phase branch at `f84d89c5`, installed on both
devices with `adb install -r` (data kept). Earlier smoke tests used `c21276fd`
and the builds of the two fixes listed under "Defects found and fixed". Host:
LuminalShine 26.09.1 on the PC, with the `mouse` and `keyboard` settings
enabled. The owner enabled `keyboard` on 2026-10-15. Both devices used ADB over
Wi-Fi.

| Scenario | Galaxy S22 | Google TV Streamer | Evidence and notes |
| --- | --- | --- | --- |
| Launcher (Sprint 4, S4-T7) | pass | pass | The package manager resolves the launcher activity to `LibraryActivity`: MAIN and LAUNCHER on the S22, LEANBACK_LAUNCHER on the TV. One icon on each device. The TV banner is unchanged. `am start -W` total time is 2.4 s on the S22 and about 4.0 s on the TV. |
| Decoder setup kept (GL probe) | not checked | pass | TV logcat shows `GL renderer cached` with the renderer name on the first launch of the new launcher. |
| Dark system bars | pass | not applicable | The S22 status bar icons are light on the dark page. |
| Hosts | pass | pass | Both show the paired PC as online and openable. Both also show an unpaired host with a Pair action, a warning mark and no running-app mark. TV: the rail is on the left, focus starts on the first card, and D-pad Right and OK open the host. |
| Cold start loading state | not checked | pass | The TV shows a progress indicator first, then the hosts at about 4.6 s from process start. Before the crypto warm-up moved off the connect path, this took about 9.2 s. No focusable Add host button is shown while loading. |
| Apps | pass | pass | The app list shows within one poll on both devices. TV: a five-column grid beside the rail, with the first tile focused. |
| Start a stream from Apps | pass | pass | Tapping or pressing OK on a desktop app sends `/launch`, and the host reports a new session. The picture appears. |
| Continue row and resume | pass | not run | After leaving a stream with Back, the Continue row on Hosts shows the running app. Resume sends `/resume`, which the host accepts, and the picture returns. Apps marks the app as running. |
| App actions and Quit | pass | not run | A long-press on the running app opens Resume, Quit and Details, each with a line that states the consequence. Quit asks for confirmation. After Quit, the host reports that nothing is running. |
| Hide and show hidden apps | pass | not run | A hidden app leaves the list. Show hidden apps lists it dimmed, and it returns to the list when restored. |
| Add host (UC-008) | pass | not run | The address field has focus and the keyboard opens at once (UC-008-T1). An address on another subnet is rejected with the wrong-subnet message. An address on the local subnet is added, and the screen returns to Hosts. The unreachable-host case was not run. |
| Pairing screen (UC-001) | pass (screen and Cancel only) | not run | Pair on the unpaired host opens the pairing screen. It shows the PIN digits, the 5-minute validity, and four steps, including the Web UI address and the note about `xbox` and `webos`. Cancel returns to Hosts. A full pairing was not run, because there was no unpaired host that the owner wanted to pair. Expiry is covered by unit tests only. |
| Settings | pass | not run | The Settings action opens the upstream stream settings. Back returns to Hosts. |
| Scenario 3.5: second device joins during another device's launch | first device streams | pass | With a 1 s gap, the TV logged `server info timed out, retrying attempt=2 max=3`, then `host busy, waiting before resume serverinfo_ms=9429 wait_ms=3000`, then `/resume`. The RTSP handshake completed and the picture appeared. The host logged `Virtual display already active`, `[active sessions: 2]` and `CLIENT CONNECTED` twice, and no `Failed to verify RTSP message tag`. With a 4 s gap, the TV waited 3 s (`serverinfo_ms=6255`), then resumed. The RTSP handshake completed, and the host logged two active sessions. No restart was needed in either run. The automatic restart and the new error text were not exercised on a device; unit tests cover them. |
| Send to phone at 720p (Sprint 3 follow-up) | not applicable | not run | Needs the TV output at 720p. Covered only by Robolectric tests. |
| Keyboard input in a stream | not run | not run | The host keyboard is enabled. Not tested, to avoid typing into the PC's foreground app unattended. |
| Handheld layout | not run | not run | No handheld device. Covered by the Roborazzi `*_handheld_*` screenshots. |

Defects found and fixed:

- The Apps screen stayed on its loading indicator on the TV. Upstream
  `ComputerDetails.update()` resets the stored app list on each host poll. The
  adapter now keeps the last list the service published for the host
  (`7d8484e4`).
- On a cold start, the empty "looking for hosts" state with a focusable Add
  host button showed for 7 to 10 s. An unpaired host showed a running-app mark
  for a fake app. The connect path also waited about 4.5 s for the client
  keypair (BouncyCastle) before it listed the known hosts. The Hosts screen now
  shows a loading state until the first report (`dbd44015`), and the known
  hosts are reported without waiting for the crypto warm-up (`ced6afc0`).

Follow-ups:

- Test the unreachable add-host case, and a full pairing from start to end, on
  a device.
- Test keyboard input in a stream, Send to phone at 720p, and a handheld
  device.
- Done in Sprint 5: the launcher shortcuts open the Library
  (`ShortcutTrampoline` starts `LibraryActivity`), and `PcView` and `AppView`
  are removed.
- The host card does not yet show the detail line (version and address) or the
  codec and HDR chips. The state does not hold them yet.
- The app start time on the TV (about 4 s to the first frame of the activity)
  is unchanged. It is outside this sprint.

## 10. Results: Sprint 5, 2026-10-16

Build: the debug APK from the phase branch at `c1c4455a`, installed with
`adb install -r` (data kept). The code is the same as `1ce73b9f`; only docs
changed after it. The re-check ran on build `df093832`. The fixes for O1 and D6
came later and are covered by unit tests. Host: LuminalShine 26.09.1 on the PC,
with the `mouse` and `keyboard` settings enabled. Keyboard tests typed into a
test file open in Notepad on the PC. The first round used ADB over Wi-Fi on both
devices. The re-check used USB on the S22 and ADB over Wi-Fi on the TV.

The final round, the fixes after it and the later re-checks ran on newer
builds. The subsections "Final round", "Fixes after the final round" and
"Re-checks" at the end of this section name the build of each part.

TV (Google TV Streamer, Android 14):

| Scenario | Result | Evidence and notes |
| --- | --- | --- |
| Hosts cards | pass | The paired PC shows its address and the tags HEVC 10-bit and 4:4:4. An unpaired host shows "Found on this network" and Pair. |
| Starting stream screen | pass | Four stages: "Connecting" done, "Starting Desktop" current, the 15 s note, and Cancel focused. First video packet about 1.6 s after the request. |
| First-run hint | pass | "Press Back for the menu" appears over the stream and then goes away. |
| Back opens the menu (UC-004-T1) | pass | Remote Back opened the side panel. The stream kept playing behind the scrim, with focus on "Back to stream". |
| Overlay Detailed (UC-004-T6) | pass | Real figures: 1280x720, 59 fps, HEVC, decoder name, host processing min, avg and max, network RTT with variance, loss and bitrate. The overlay stays after the menu closes. Decode time read 0.0 ms on the MediaTek low-latency decoder (D5). |
| Refresh the picture | pass | The log shows "IDR frame request sent" and the menu closes. |
| Borealis keyboard | pass | Focus starts on Q. D-pad and OK typed letters. A latched Shift and then A typed "A". An adb-injected Y deleted a character, and an adb-injected B closed the keyboard. |
| Disconnect (UC-004-T4) | pass | Back to the Library. Desktop still runs on the PC. The audit has SESSION_END with reason=disconnect. |
| Quit with confirmation (UC-004-T5) | partial | The confirmation "Quit Desktop? Unsaved work is lost." opened with Cancel focused, and Quit ended the app (Library shows "Nothing running"). Defect D2: the host ends the stream with -1 right after `/cancel` and answers `/cancel` 7 s later. The error screen showed for about 7 s, and the audit read reason=error code=-1 instead of reason=quit. |
| Gamepad menu chord (Select+Start held) | not run | adb-injected events come from a virtual device that the client does not treat as a gamepad. A real controller is needed. |
| Resume after Disconnect | note | The next `/resume` waited about 11 s at `/serverinfo`. This is host teardown after a disconnect (NortheBridge/luminalshine#198). Back during Starting cancelled correctly. |
| Old PC shortcut (trampoline) | pass | A launcher-style intent (NEW_TASK and CLEAR_TASK flags) with the 12.2 PC shortcut extras opened Apps for that PC. Back went to Hosts. Without the flags `am start` only brought the existing task to the front. |
| Old game shortcut | pass | The 12.2 game shortcut extras launched Desktop through the Library (`/launch`, first video 1.6 s later). |

Galaxy S22:

| Scenario | Result | Evidence and notes |
| --- | --- | --- |
| Hosts cards | pass | Address and tags as on the TV. |
| Continue row on a cold start | defect | The row showed "An app is running" instead of the app name, although the cached app list on disk names it (D4). |
| Stream hint and handle | pass | "Pull the handle down or press Back for the menu". A downward drag on the handle opened the menu (UC-004-T3). |
| Back opens the menu | pass | KEYCODE_BACK during the stream opened the side panel. |
| Touch mode switch | pass | Direct mode was chosen in the menu. A tap moved the PC cursor to the touched point and placed the caret. |
| Docked Borealis keyboard (UC-005-T5) | pass | Typed "hi" into the test file. The stream stayed visible above the panel. |
| System keyboard and UTF-8 | pass | The Android keyboard opened over the stream. Accented text and an emoji typed into the test file arrived correctly on the PC. |
| Add host, unreachable address (S4 follow-up) | pass | An address on the LAN that no device uses (`192.0.2.x` in this file) gave "Unable to connect to the specified computer. Make sure the required ports are allowed through the firewall." |
| App actions | pass | Resume, Quit Desktop, Details and Add to home screen. Quit asked for confirmation and ended the app. Pinning the shortcut was not tried. |
| Scenario 3.5 with the TV | pass | The S22 `/launch` took about 10 s on the host. The TV started one second later and logged `server info timed out, retrying attempt=2`, then `host busy, waiting before resume serverinfo_ms=9390 wait_ms=3000`, then `/resume`. The RTSP handshake completed and both devices showed first video. |

Re-check after the fixes (build `df093832`; S22 over USB, TV over ADB Wi-Fi):

| Defect | Result | Evidence and notes |
| --- | --- | --- |
| D1 Back in a segmented control | fixed | TV: Overlay set to Detailed, and one Back closed the menu. |
| D2 Quit | fixed | TV: "Quitting Desktop..." with a spinner for about 5 s, no error screen, then the Library. The audit has SESSION_END with reason=quit. |
| D3 placeholder name | fixed | Resume from Continue shows "Desktop" with the PC's name in the menu on the TV and the S22, not the placeholder. |
| D4 cold start | fixed | TV and S22 after a cold start: Continue shows "Desktop" and "Running on" the PC's name. The card shows HEVC 10-bit, HDR, 4:4:4 and the running app. |
| D5 decode time | fixed (display) | The Detailed overlay shows "Decode — ms" on the MediaTek decoder. The decoder likely does not report usable timestamps. |
| O1 rail on Add host | fixed (TV, rail-fix build) | Fixed in S5-T17. A screen recording of Hosts to Add host shows the rail fixed in place for the whole transition, with "Add host" selected. Only the content changes, about 0.6 s after OK. |
| D6 starting steps | seen, not re-checked | Seen on the TV in a resume recording: the steps went from "Preparing the display" back to "Starting Desktop". Fixed in S5-T17 (`3173152b`). Not re-checked on a device. |
| D6 starting steps | not in the re-check | Fixed in S5-T17 and covered by unit tests. Pending a device check. |

Defects found and fixed:

- D1: Back with focus inside a segmented control in the menu first moved the
  focus out of the control (Compose focus exit). A second Back closed the menu.
  Fix: Back closes the in-game menu and the keyboard at once from any focus
  (`e2b84755`, S5-T16).
- D2: Quit showed the error screen for about 7 s, and the audit read
  reason=error. The host ends the stream with -1 before it answers `/cancel`.
  Fix: while a quit is pending, the session shows a quiet "Quitting" screen
  and the audit records reason=quit for any termination code. A quit that then
  fails shows the failure screen (`7ab51daa`, S5-T16).
- D3: a resume started from the Continue row with an unknown app name showed
  the internal placeholder in the menu header and in "Quit app". Fix: the
  stream never shows the placeholder name of a resumed app (`dfd3f850`,
  S5-T16).
- D4: on a cold start the Hosts screen had no app list until the Apps screen
  polled it. The Continue row said "An app is running", and the HDR tag was
  missing, although the cached list on disk had the name and HDR support. Fix:
  a host first seen without an app list is seeded from the cached list
  (`7b0ab738`, S5-T16).
- D5: the Detailed overlay showed "Decode 0.0 ms" on the MediaTek decoder. Fix:
  the overlay shows a dash when the decoder reports no decode time
  (`c01fe7cb`, S5-T16). The value is shown as "—" (see Follow-ups).
- O1: on the TV, choosing Add host made the rail disappear first, and the
  content re-laid out full width. The Add host screen appeared about 1.2 s
  later, without the rail, so the movement looked truncated. Fix: the rail stays
  on Hosts, Apps, Add host and Pairing on the TV and the handheld layout. The
  content cross-fades in 150 ms instead of 700 ms (`8a17989d`, S5-T17).
- D6: the starting steps could go backwards. A TV recording of a resume showed
  the steps go from "Preparing the display" back to "Starting Desktop". Cause:
  the app stage was reported before `/launch` and mapped to the display stage.
  Fix: the app-name stage is the start of the app, and the later stream stages
  prepare the display. `StreamSession.onStage` ignores a step before the current
  one (`3173152b`, S5-T17). Not re-checked on a device.

Not run (after the final round):

- A8, the conflict dialog during a stream (Game side): the race did not happen
  on the devices. The dialog is covered by the Compose tests only.
- O8 on a device: the transfer line after "Downloaded" is fixed and covered by
  tests. It was not checked on a device.
- The gyro: no pad exposed motion sensors to Android, so the gyro zeroing was
  not checked (C9).
- Error states carried over from the first round: certificate changed and
  blocked ports. They were not reproduced without changing the PC's settings;
  unit and screenshot tests cover them.

Follow-ups:

- The TV's USB attach dialog has no "use by default" option (R5a). The dialog
  returns on each re-attach.
- A system pad can leak the first of Start or Select for a few ms before the
  chord holds it back, because its two key-downs arrive as separate events. The
  review of the D17 fix found it, and the tests pin the packets. It was not seen
  on the device.
  Done in Sprint 6: a system pad's Select or Start waits up to 60 ms for the
  other button, so a lone press no longer reaches the PC (section 11, C1).
- On the TV the system keyboard opens when the Add host field gets focus (R1),
  while the comment in `AddHostScreen` says it opens on OK. Align the comment or
  the behaviour.
  Done in Sprint 6: on the TV, OK opens the keyboard on the Add host field, and
  focus alone does not (section 11, A12 and D1).
- The menu's Gamepad mouse row follows the last pad that toggled the mouse
  (D18), so with two pads it shows the state of the last toggle.
  Done in Sprint 6: the row shows On while either pad emulates the mouse
  (section 11, C2).
- Done in Sprint 6: with the USB driver setting off, the USB attach dialog does
  not appear (section 11, C4).
- The host items stay: the slow `/resume` after a disconnect
  (NortheBridge/luminalshine#198), and the `/cancel` delay after a quit. The
  host ends the stream before it answers `/cancel`, so the Quitting screen waits
  about 7 s.
- The MediaTek decoder decode time, shown as "—" (D5).
- Done in Sprint 6: the TV channel prompt after pairing was dropped, because
  Google TV shows no app channels (section 11).
- Done in Sprint 6: the pinned app shortcut icon (box art, or the Borealis
  monitor icon).
- Done in Sprint 6: the `PairingHints` dead code. `pinHint` and `unpairHint` are
  removed, and `PairingHints` keeps `webUiUrl` and `suggestedDeviceName`, which
  the Library pairing uses (see the Borealis Android README).

### Final round

Build: the debug APK from `b32b8678`. Its code is identical to the phase head
`65958388`. The S22 used USB and the TV used ADB over Wi-Fi. Recordings were
timed with the real frame timestamps (ffprobe), because `screenrecord` writes
variable-rate video.

#### Block A

| # | Scenario | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| A1 | D6, starting steps only move forward: launch | TV | pass | Connecting done, Starting Desktop (about 11 s while the host answers `/launch`), Preparing the display. First video 2.1 s after `/launch`. |
| A1 | D6, resume | TV | pass | Starting Desktop, Preparing the display, Waiting for the first frame, then the stream. No step went back. |
| A1 | D6, resume | S22 | pass | Same order, after the rotation to landscape. |
| A1 | D6, launch | S22 | pass | Starting Desktop (about 10 s), Waiting for the first frame, then the stream. |
| A2 | Add host field and rail | TV | pass | Filled field: 12 Left presses only moved the caret to the start. Empty field: Left reached the rail. OK on the rail's Add host while on Add host: no transition; the typed text stayed. Up and Down did not leave the field (D7). |
| A3 | Disconnect from the menu | S22 | pass | Library with Continue showing Desktop as running. Audit `SESSION_END reason=disconnect`. |
| A3 | Quit from the menu | S22 | pass | Confirmation "Quit Desktop? Unsaved work is lost." with Cancel and Quit. "Quitting Desktop…" with a spinner for about 7.5 s (the host answered `/cancel` after 7.3 s), no error screen, then the Library. Audit `reason=quit`. |
| A4 | Old PC shortcut | S22 | pass | A launcher-style start with the 12.2 PC shortcut extras opened Apps for that PC. Back went to Hosts. |
| A4 | Old game shortcut | S22 | pass | Shortcut, then Library, then the stream (`/resume`, first video 2.1 s later). |
| A5 | Real back gesture | S22 | pass | Gesture navigation. In the stream's immersive mode the first edge swipe only shows the system bars (system behaviour). The second is a real back and opens the menu. With the menu open, one edge swipe closes it. |
| A6 | Picture-in-picture with the menu open | S22 | pass | App PiP option on. In the PiP window only the stream shows (no menu, no on-screen controller, no handle). Expand: the same session (no `SESSION_END`), the menu open again, and the scrim dims the stream and the controller as a normal menu does. |
| A7 | Rotation with the on-screen controller | S22 | pass | Rotated 90°, 270°, 90°, 270°, 90°. The handle stayed on top of the controller, and the menu panel covered it. A tap on a controller button under the scrim only closed the menu. |
| A8 | Conflict dialog in the stream | TV and S22 | not reproduced | Two races (the S22 2 s and 1.4 s after the TV). LuminalShine holds `/serverinfo` while it builds the first display, then reports Desktop as running. The second device joined instead of launching, and the TV kept streaming. The first S22 attempt was also blocked by a system panel. Covered by the Compose tests only. |

Also seen: the Game window appears 1.5 s after OK for a launch and 0.8 s for a
resume on the TV, so the Library stays unchanged for that long. Inherited
decoder probing runs in `onCreate`.

#### Block B

| # | Scenario | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| B1 | Host offline | TV | pass | LuminalShine was stopped, and a watcher pressed OK on Desktop when the HTTP port closed. Three 5 s connect timeouts (about 19 s), then the title "Can't reach" with the host name and "The PC is off, asleep, or on another network.", the raw line, the port hint, and the buttons Try again (focused), Wake PC, Diagnostics and Close. After the restart, Try again went through the Library and started the stream (`/launch`, first video). The raw line named the app at this run (O5). |
| B2 | Full pairing | S22 | pass | Forget sent `/unpair`. The host answered 404, because LuminalShine has no such route (audit `UNPAIR_NOT_CONFIRMED reason=host_status_404`). The owner removed the S22 in the Web UI. Add host with the PC's address gave the card "Not paired". Pair opened the PIN screen (the PIN read digit by digit for accessibility, "valid for 5 minutes", the Web UI steps, and the `xbox` and `webos` warning). The owner entered the PIN: `pairing ended state=PAIRED`, audit `PAIRING_START attempt=1` and `PAIRING_SUCCESS`, and Apps opened. The TV stayed paired. |
| B3 | Send to phone at 720p | TV and S22 | pass | adb could not change the TV's mode (`cmd display` refused with a SecurityException, and nothing changed). The owner set 720p in the TV menu. "Diagnostics saved" and "Send to phone" fit at 1280x720. The status line showed in full ("Expires in", "Waiting for the phone…"), then "Downloaded". The S22 has the zip, the same size as the TV copy. |

Findings in Block B are in "Fixes after the final round": D9, O4 to O8.

#### Block C

Hardware: two 8BitDo controllers, each with its own 2.4 GHz receiver. The 8BitDo
Pro 3 was in Switch mode, where it reports the Switch Pro USB id. It is an
8BitDo pad, not a Nintendo controller. The 8BitDo Ultimate 2 Wireless for PC was
tested in XInput and D-input mode. The Windows game controller panel (joy.cpl)
on the PC showed what reached the host.

| # | Scenario | Result | Evidence and notes |
| --- | --- | --- | --- |
| C1 | Select+Start held 1 s opens the menu | pass | Both pads (Pro 3, and Ultimate 2 in D-input mode). Nothing was left held in joy.cpl. |
| C2 | Quick Select+Start passes through | pass | Back+Start reached the PC, and the menu did not open. Both pads have a Guide button, so the Guide-tap path (a pad with Select and no Guide button) is covered by unit tests only. |
| C3 | Nothing reaches the PC while the menu is open | pass | Sticks, A, B, X, Y and triggers on both pads: joy.cpl stayed still, and nothing stayed held after B closed the menu. The D-pad and A work in the menu. |
| C4 | Gamepad mouse from the menu | pass | On: the stick moves the PC's mouse. Off: the pad is a gamepad again. Holding Start also toggles it ("Mouse emulation is: ON", inherited). |
| C5 | Borealis keyboard with the pad | pass | A types, Y deletes, B closes (typed into the test file). |
| C6 | Two pads | pass | Both pads open the menu, and neither reaches the PC while it is open. |
| C7 | Exit combo Start+Select+LB+RB | pass | The stream ended. Audit `SESSION_END reason=user`. |
| C8 | USB-driver pad (Ultimate 2 in XInput mode, "Override native Xbox gamepad support" on) | partial | Android asked for USB permission, and the owner accepted. The driver took the pad as controller 1. The chord opened the menu and the D-pad navigated, but A, B, X and Y did nothing in the menu, the stick did not navigate, and holding Start did not toggle the mouse. See D10, D12 and F2. |
| C9 | Gyro zeroing | not applicable | Neither pad exposes motion sensors to Android here. See Not run. |

Findings in Block C are in "Fixes after the final round": D10 to D13, D15, O9
and F2. O10 (the Ultimate 2 in Switch mode did not work while the Pro 3 receiver
was also in Switch mode) was not investigated.

Also in Block C, the owner asked for a menu row with options to change its
option on OK or A, without moving into the segments (D11).

### Fixes after the final round

The task column gives the branch and the merge or commit on the phase branch.
The `S5-T` number is given only where the round notes give it.

| ID | Found | Fix | Task |
| --- | --- | --- | --- |
| D7 | Add host field with text and the keyboard closed: Up and Down only moved the caret, so the buttons and the rail could not be reached by remote. | Up and Down leave the field, Left at caret 0 goes to the rail, and the text is kept. | `task/s5-libfix` (239fbb5b), S5-T21 |
| D8 | A stream that ran and then ended with -1 showed "Couldn't start". | Such a stream shows "`<app>` stopped" with its explanation. The audit still records `reason=error code=-1`. | `task/s5-errorfix` (0198716a), S5-T20 |
| D9 | A raw Android toast with an address and the exception text showed over the error screen. | Start messages stay off the screen, and the stack trace goes to the log. | `task/s5-errorfix` (0198716a, 4929a2bb), S5-T20 |
| D10 | With the menu open, the Select+Start chord did not close it. Start activated the focused row. | The chord toggles the menu on every pad. Start and Select never activate a row. | `task/s5-padmenu` (aa7313d6), S5-T18 |
| D11 | Touch, Gamepad mouse and Overlay rows did nothing on OK or A. | OK or A on an option row changes its option, as a tap does. The row's click label says "Change" and the option's title. | `task/s5-menurows` (4f3fa2bc), S5-T19 |
| D12 | USB-driver pads: A, B, Y and Start did not act in the menu, and the stick did not navigate. | Their buttons and the stick send the same keys as a system pad (`UsbChromeInput`). | `task/s5-padmenu` (aa7313d6), S5-T18 |
| D13 | The PC's foreground window seemed to lose focus when the menu opened with joy.cpl open. | Not reproduced, and no fix. Watched in the re-checks (R4). | none |
| D15 | Holding Start on a USB-driver pad toggled the gamepad mouse on the driver thread, and the inherited toast crashed the app. | The toggle is posted to the main thread. | `task/s5-padmenu` (bedb8a2c, d7d584dc), S5-T18 |
| D17 | Holding Select+Start with mouse emulation off opened Steam on the PC and took its focus. | Start and Select are held back from the PC on every pad while the chord is pending. A quick tap is sent on release. | `task/s5-padmenu` (09ba717b), S5-T18 |
| D18 | The Gamepad mouse row showed the opposite state after a Start-hold toggle. | The row follows each toggle. | `task/s5-padmenu` (09ba717b), S5-T18 |
| F1 | A different app running at start could be quit without asking when the Library had not seen it. | A different app running at start always asks: Cancel, Join, and Quit and start. A restart never quits another device's app. | `task/s5-launchfix` (1510bb2a), S5-T22 |
| F2 | By default the USB driver did not claim the Ultimate 2 dongle in XInput mode. Its keyboard interface has the same VID and PID, so it counted as native support. | Native support counts only a game controller for Android (a gamepad, or a joystick with X and Y axes) with the same VID and PID. The dongle's keyboard and mouse interfaces do not block the driver. Joystick axes were added in 93ea9331. | `task/s5-launchfix` (1510bb2a, 93ea9331), S5-T22 |
| O3 | D-pad Left into the rail focused the nearest item (Settings, from the Apps grid or the Add host field), not the selected one. | The rail is entered on the selected item. | `task/s5-libfix` (239fbb5b, 923646fb), S5-T21 |
| O4 | While `/serverinfo` retried against an unreachable host, the steps showed "Connecting" done and "Starting Desktop" current, with the 15 s note. | "Connecting" stays current until the host answers, and the 15 s note does not show during the retries. | `task/s5-errorfix` (dbdbfa8f, 0198716a), S5-T20 |
| O5 | The raw line used the app name as the step ("Error 0 · Desktop"). | The raw line names the step: `serverinfo`, `launch`, `resume` or `quit`. | `task/s5-errorfix` (7b5c1390, 4929a2bb), S5-T20 |
| O6 | Forget said the device would need to pair again, but LuminalShine keeps trusting it. | The Forget text says the PC may keep trusting the device until it is removed in the LuminalShine Web UI (Clients page). | `task/s5-libfix` (239fbb5b), S5-T21 |
| O7 | Export diagnostics showed no progress for about 30 s before "Diagnostics saved". | A progress dialog shows "Creating the diagnostic bundle…". Back closes it, and the export goes on. | `task/s5-libfix` (239fbb5b, 923646fb), S5-T21 |
| O8 | After "Downloaded", the transfer dialog kept an empty line where "Expires in" was. | The status line is shown whole. Not checked on a device (see Not run). | `task/s5-libfix` (239fbb5b), S5-T21 |
| O9 | The keyboard always showed uppercase labels, so the case of the next letter was not visible. | Letters are lowercase unless Shift is latched. The keyboard has no Caps key. | `task/s5-menurows` (4f3fa2bc), S5-T19 |

D16 is not an app defect. The S22 stayed in landscape after a stream. The cause
is `uiautomator dump`, which runs as the shell (uid 2000) and freezes the current
rotation on a phone. It wrote `user_rotation` through the system server while
the stream was in landscape. The same trace showed a `wm_user_rotation_changed`
event for that process. A stream without the tool returns to portrait. Never run
`uiautomator dump` while a stream is in landscape.

### Re-checks

#### Build aa7313d6

S22 over USB, TV over ADB Wi-Fi. Items R1 to R4 use this build.

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| R1 | O3 rail entry | TV | pass | Left from the Hosts cards and from the Apps grid focuses Hosts (the selected item), not Settings. |
| R1 | D7 Add host field | TV | pass | With text and the keyboard closed, Down focuses the Add host button. Left moves the caret, and at caret 0 goes to the rail's Add host item. The text is kept. On the TV the system keyboard opened when the field got focus, also when focus came back to it with Up; the screen's comment says it opens on OK (see Follow-ups). |
| R1 | O7 export progress | TV | pass | "Export diagnostics" dialog with "Creating the diagnostic bundle…". Back closes it, and the export goes on. "Diagnostics saved" appeared 34 s later. |
| R1 | O6 Forget copy | TV | pass | The Forget text says: the PC may keep trusting this device until it is removed in the LuminalShine Web UI (Clients page). |
| R2 | F1 different app | TV and S22 | pass | The TV launched Desktop. 1.4 s later the S22 started another app and showed "An app is already running", with Cancel, Join, and Quit and start. Cancel went back to the Library. Audit `LAUNCH_CONFLICT choice=cancel`. The TV kept streaming, and nothing was quit or started. |
| R2 | D8 stopped | TV | pass | The S22 quit Desktop while the TV streamed. The TV showed "Desktop stopped", "The stream ended. The PC may have quit the app, or the connection dropped.", and the raw line "Error -1". The audit still reads `reason=error code=-1`. |
| R3 | D9, O4, O5 host offline | TV | pass | LuminalShine stopped. The steps kept "Connecting" current, with no 15 s note, during the retries. Then the title "Can't reach" with the host name, and the raw line "Error 0 · serverinfo". No toast in a 30 s recording. The log has the start failure with its stack trace. |
| R4 | F2 claim | TV | pass | Ultimate 2 in XInput mode (Start+A), with the override OFF. The log counts two gamepads (Pro 3 and Ultimate 2), and the dongle is counted once. The Android USB prompt appeared. |
| R4 | D10 chord in menu | TV | pass | Pro 3: with focus on Quit Desktop, the chord closed the menu with no confirmation. Holding on did not reopen it. No mouse toggle. |
| R4 | D11 option rows | TV | pass | Pro 3: A on the Overlay row cycles Off, Compact, Detailed, Off. Focus stays on the row. |
| R4 | D12 USB pad in the menu | TV | pass | Ultimate 2 (USB driver): the chord opens the menu, the left stick and the D-pad move focus, and B closes it. |
| R4 | D12 USB Start hold | TV | crash, then fixed | Holding Start on the USB pad crashed the app (D15). Fixed in `bedb8a2c`, with the toggle posted to the main thread. Re-checked in R5. |
| R4 | D13 watch | PC | not reproduced | With joy.cpl open, the foreground switches were the owner's Alt+Tab between joy.cpl and another app. |

#### Re-check R5, build 97328e42

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| R5a | USB attach dialog (S5-T23) | TV | partial | Switching the Ultimate 2 to Start+A shows the TV's own dialog for the pad, with OK and Cancel only. This Google TV has no "use by default" option. After OK, UsbAttachActivity runs and finishes, and the stream starts with no permission prompt. |
| R5b | USB pad keyboard | TV | pass | A opens the keyboard from the menu and types. Y deletes, and B closes it. |
| R5b | USB pad Start hold | TV | pass | No crash (D15 fixed). The stick moves the PC's mouse. Closing the menu with the chord does not toggle the mouse. |
| R5c | Win+Tab (S5-T24) | TV | pass | Task View opens. A third window is reachable with the arrow keys and Enter. |

#### Final check, build 09ba717b

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| R5d | Confirm-key guard after a system window (S5-T24) | TV | pass | After a reinstall, the USB permission prompt appeared over the start. The owner accepted it and pressed OK once more. The start continued (one Game, no finish), and the first video came 2 s after `/launch`. |
| Pad | Pad attached during a stream (S5-T23) | TV | pass | The dongle re-attached mid-stream. Android launched UsbAttachActivity, and the stream kept running. |
| D17 | Chord hold | TV | pass | Pro 3 and Ultimate 2: the 1 s hold opens the menu, and Steam on the PC does not open. |
| D17 | Quick tap | TV | pass | joy.cpl shows Back+Start briefly, and the menu does not open. |
| D18 | Gamepad mouse row | TV | pass | After a Start hold the row shows On. After the next one it shows Off. |
| Quit | Quit from the TV menu | TV | pass | Audit `SESSION_END reason=quit`. Nothing was running on the PC afterwards. |

The captures were deleted from the TV and locally. Diagnostic zips stay in the
Download folders of both devices for the owner to delete.

## 11. Results: Sprint 6

This section holds the Sprint 6 results. It starts with the TV channel spike,
run with the Sprint 5 debug build that was on the TV (code of `09ba717b`). The
device round of 2026-10-17 follows it.

### TV channel spike, 2026-10-16

Device: Google TV Streamer, Android 14, launcher `launcherx` 1.0.994451607.

- The launcher handles the "add channel" request (`REQUEST_CHANNEL_BROWSABLE`)
  with its own activity.
- No third-party preview-channel row appears on the Home or Apps tabs. Only
  Google-curated rows and YouTube's appear. VLC and Globoplay, which publish
  channels, have no row.
- Decision: no channel prompt after pairing. The existing channel code stays for
  Android TV launchers that show channels.

### Device round, 2026-10-17

#### Setup

- Builds:
  - the debug APK from phase head `e9e66849` first;
  - then `c02fdafb` (decode-time FIFO reverted), on the S22 only;
  - then `c3f1ce75` (merge of the device fixes, with the revert). The re-checks
    ran on `c3f1ce75`, and the final keyboard check on the TV on `02f7b18b`.
- Install: `install -r`, keeping data.
- Devices:
  - Galaxy S22: USB, phone language pt-BR.
  - Google TV Streamer: ADB over Wi-Fi, pt-BR, Android 14, Gboard for TV.
- Host: LuminalShine 26.09.1 on the PC.
- Pads on the TV:
  - 8BitDo Pro 3 in Switch mode (a system pad);
  - 8BitDo Ultimate 2 for PC in XInput mode (the app's USB driver).
- The Windows game controller panel (joy.cpl) was open on the PC.

#### Block A (no owner action)

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| A1 | Upgrade: the two logging switches move to DataStore | TV | pass | Set `borealis_mask_addresses=true` in the Sprint 5 build (verbose was already on). After installing the Sprint 6 build, `files/datastore/borealis_settings.preferences_pb` holds verbose=1 and mask=1, and SharedPreferences has no `borealis_` keys left. Mask was set back off afterwards, to the owner's value. |
| A2 | Settings opens from the rail, two panes, TV groups | TV | pass | Groups: Stream, Video, Input, Gamepad, Audio, Advanced, Privacy and diagnostics, About. No On-screen controls group, because there is no touchscreen. The motion fallback and vibration rows are hidden. |
| A3 | Resolution list, bitrate automatic | TV | pass | 360p to 4K. The TV reports one 1920x1080 mode with no HDR, but its 4K decoder raises the limit, as in upstream. No native entries on a TV. Picking 1080p gives "Automatic (20 Mbps)" with no bitrate key stored. |
| A4 | Frame rates and Unlock all frame rates | TV | pass | 30 and 60 fps at 60 Hz. Unlock gives 30, 60, 90 and 120. Picking 120 gives "Automatic (28 Mbps)". Turning Unlock off steps the frame rate to 60 and returns the bitrate to automatic (the review fix). |
| A5 | HDR row | TV, S22 | pass | Hidden on the TV (`supportedHdrTypes=[]`). Shown on the S22. |
| A6 | Phone list | S22 | pass | Complete list with headers. "Native (2259x1080)" and "Native fullscreen (2340x1080)". The On-screen controls group, vibration rows, USB rows, Privacy link row and About are shown. |
| A7 | Frame rates on the S22 | S22 | pass | With One UI "Motion smoothness: Standard", only 30 and 60 fps. After the owner switched to Adaptive (up to 120 Hz): 30, 60, 90 and 120. Same rule as upstream. |
| A8 | Privacy pane on TV | TV | pass | It renders inside the two panes with no crash, and the switches show the migrated values. |
| A9 | Export on TV | TV | pass | Progress shows on the Export row (about 25 s), then "Diagnostics saved" with the file, size, location and `adb pull` command. Close has the focus, and Send to phone is offered. |
| A10 | Export on phone | S22 | pass | The system share sheet opened with the zip, and it was cancelled. |
| A11 | Audit trail | TV, S22 | pass | Newest first, with plain-words titles and codes. With Mask on, the host shows as `[HOST]`. With Mask off, the host name and address show. Switching re-maps without a database change. |
| A12 | Add host keyboard on focus | TV | pass | Focusing the Address field does not open the keyboard. |
| A13 | English UI on a pt-BR device | S22, TV | pass after D2 | All texts are English. Only the audit weekday was in Portuguese ("sex."): D2. |

#### Defects found and fixed

Task `s6-devfix` (S6-T23) was merged as `c3f1ce75`. D5 was a regression from
the decode-time FIFO (S6-T7).

| # | Defect | Fix | Re-check |
| --- | --- | --- | --- |
| D1 | TV: OK on Add host never opened the keyboard. `onStartInput` had `inputType=0`: the state-based field with `showKeyboardOnFocus=false` starts no input session, so Gboard refused (`onFailed at PHASE_IME_ON_SHOW_SOFT_INPUT_TRUE`). The first fix (`showSoftInput`) failed the same way. | On TV and handheld, the D-pad focus lands on a wrapper that draws the field. OK moves the focus into the real field, which opens the keyboard through the normal path. Done returns to the wrapper. | Pass: Gboard shows (`inputType=Uri`, `onShown`) and "abc" was typed. Back closes the keyboard, Down goes to Add host, and Up returns to the field without the keyboard. |
| D2 | The audit weekday was in the device language. | The audit times are formatted in English, with the device time zone. | Pass: "Fri 19:33". |
| D3 | TV: Back from the Audit trail left the focus on the rail. | The focus returns to the "Audit trail" row. | Pass. |
| D4 | One bundle showed "196 KB" in Send to phone and "201 kB" in "Diagnostics saved". | One formatter (`Formatter.formatShortFileSize`). | Code and test, recorded. |
| D5 regression | The decode-time FIFO (S6-T7) gave "Decode — ms" on both the TV (MediaTek) and the S22 (Qualcomm). | Reverted on the phase (`c02fdafb`). | The S22 shows a number again ("Decode 0.2 ms"). The MediaTek "—" stays a known limitation. |

#### Block B (with the owner)

| # | Item | Result | Evidence and notes |
| --- | --- | --- | --- |
| B1 | Send to phone | pass | The QR code was scanned with the S22 camera. The zip downloaded (200,866 bytes). The TV log: request 200, download 200, `stopped reason=DOWNLOADED`. "Downloaded" stayed until the owner pressed Close. |
| B2 | A setting takes effect in a stream | pass | Codec H.264. The overlay shows "H.264" and `c2.mtk.avc.decoder.lowlatency`. |
| B3 | Overlay Detailed | pass | TV and S22, three-state setting. |
| B4 | Pinned app shortcut | pass | "Add to home screen" on Desktop, confirmed by the owner. The shortcut icon is a bitmap (the box art from the PC). The host shortcut uses the Borealis monitor icon (`ic_pc_scut`). |
| B5 | Hide an app disables its shortcut | pass | Hide gives `Disabled: by app`. Show again enables it. |

#### Block C (pads, joy.cpl)

| # | Item | Result | Evidence and notes |
| --- | --- | --- | --- |
| C1 | Lone Start or Select reaches the PC; Select and Start held opens the menu, and nothing reaches the PC | pass | Pro 3 (system pad) and Ultimate 2 (USB driver), as the owner watched in joy.cpl. |
| C2 | Mouse row with two pads | pass | The Pro 3 held Start (mouse on), and the Ultimate 2 chord opened the menu. The "Gamepad mouse" row showed On. |
| C3 | Quit combo Start, Back, LB and RB | partial | It ends the stream on the Pro 3 (system pad). Not on the Ultimate 2 (USB driver): the combo is detected only in the system-pad key path (`pendingExit`), never in `reportControllerState`. This is upstream behaviour, not a regression. Sprint 5 C7 was on the Pro only. Follow-up for the next sprint. |
| C4 | USB driver off: no attach dialog | pass | `UsbAttachActivity` is in disabledComponents. The owner re-plugged the dongle and no dialog appeared. The driver was set back on afterwards, and the component is enabled again. |
| C5 | After the stream with the USB driver on, Android asked for USB access again | known | The R5a limitation: Google TV's dialog has no "use by default" option. |

#### Not run

- (b) The RTSP -1 hint: it needs a host failure, so only unit tests cover it.
- Handheld: no device.
- The Expired and No network Send to phone states on a device: only unit and
  screenshot tests cover them.

#### Follow-ups

- The MediaTek decode time still shows "—" (D5). Investigate it next sprint
  with input and output counters. The FIFO approach failed on both decoders.
- The quit combo is not detected for USB-driver pads (`reportControllerState`).
  This is an upstream limitation.
- The Google TV USB dialog repeats while the USB driver is on (R5a, section 10).
  Fixed in Sprint 7 (merge `0ad99565`); see [section 12](#12-results-sprint-7).
- Feature request from the owner, for the new-features phase: a setting for
  the pointer speed of the gamepad mouse. Today the pointer moves so fast that
  it jumps across the screen, and precise control needs a very light touch on
  the stick.

#### Clean-up

- The round's zips on the TV were deleted.
- The settings changed for the round were restored on the TV: 720p, codec auto,
  overlay off, USB driver on, stretch off, unlock off.
- The S22 overlay was set back off, and the zip the S22 downloaded was deleted.
- `/sdcard/ui.xml` was deleted from the S22.
- The local screenshots were deleted.

## 12. Results: Sprint 7

This section holds the Sprint 7 results: the setup, the USB spike, the decode
check made in the middle of the sprint, the final round, and the Bluetooth pad
round with the handheld fix. The checks follow the steps of
[section 3.20](#320-sprint-7-checks).

### Setup

- Builds:
  - `7cbc60ea`: the decode check, with verbose logging on;
  - `903e399d`: the quit combo, checked by the owner;
  - `60d5bfd5`: the decode fix, the held OK on an app tile, and the S22 host
    details;
  - `fe6273c7`: the final round, for the visual checks and the pointer. The round
    notes record the build gate and the Roborazzi verify as green on this build.
  - `4726c010` (the phase head, with the host card and the TV USB merges): the
    final checks of the host card and the USB dialog.
  - `975bee9f`: the Bluetooth pad probe, before the handheld fix.
  - `dd3d383f`: the handheld fix for a connected game controller, merged as
    `89b46c5b` (same tree). Checked on the S22 in landscape.
- Devices:
  - Google TV Streamer: ADB over Wi-Fi, at an address that changes with DHCP.
  - Galaxy S22: USB.
- Host: LuminalShine 26.09.1 on the PC, the same version throughout. The owner
  did not update it during the sprint.
- Pads:
  - 8BitDo Pro 3, a system pad: the first pointer round.
  - 8BitDo Ultimate 2 for PC, XInput on the app's USB driver: the second pointer
    round, and the quit combo.
  - 8BitDo Ultimate 2 over Bluetooth LE, and 8BitDo Pro 3 over classic
    Bluetooth, both as system pads on the S22: the Bluetooth pad round.
- Screen captures: each capture was read and then deleted. Some showed part of
  the PC screen. The host details capture showed host addresses and an ID. No
  capture is kept in the repository.

### Spike: scrolling and the USB dialog (R5a), 2026-10-17

- Scrolling: right-stick scrolling works on both pads in a PC app that scrolls.
  The owner found it good. The earlier report that scrolling did not work was
  not a defect. The high-resolution scroll deltas are kept, and the speed
  setting scales them.
- USB identity: the 8BitDo Ultimate 2 receiver changes its USB identity by
  itself. It shows as `2dc8:6013` while idle, and as `2dc8:310b` (XInput) when a
  pad connects. Each change is a new attachment with a new device number. The
  Pro 3 receiver does the same.
- Dialogs: each attachment shows Android's attach dialog while the USB driver is
  on. At 12:06 the owner declined it, because accepting looked as if it would
  close the current app. The stream start then showed the USB permission dialog,
  which the owner accepted. The grant lasts one attachment.
- Double dialog during a stream: a pad that woke during a stream showed two
  dialogs. At 17:08:06.588 the Ultimate 2 changed from `2dc8:6013` to
  `2dc8:310b`. At 17:08:06.673 the attach dialog (`TvUsbConfirmActivity`) came
  up. At 17:08:07.652, one second later, the USB driver service asked for
  permission (`TvUsbPermissionActivity`). The build was `fe6273c7`.
- Fix: merge `0ad99565` (issue #16). On a TV the attach activity is not offered,
  because `UsbAttachGate` also requires a device that is not a leanback device.
  The USB permission dialog is held until the stream shows its first frame. A
  pad that wakes during the stream asks at once, so it shows one dialog. Phones
  are unchanged.
- Stream end: the hypothesis that ending the stream makes the receiver
  re-enumerate is not confirmed in this run. No attach or remove line appeared
  during the stream, at its end, or in the 30 seconds after it.
- The follow-up is closed by the fix above. See the
  [roadmap](../roadmap.md#sprint-7-follow-ups-and-backlog) (Sprint 7, item 3).

### Decode time check, 2026-10-17

Before the fix (build `7cbc60ea`, verbose logging on):

| Device | Decoder | Input and output | Result |
| --- | --- | --- | --- |
| Google TV Streamer | `c2.mtk.hevc.decoder.lowlatency`, 720p | Every window: in = out = exact. Truncated, zero, ahead, older and unmatched are all 0. | Pairing works. The overlay still showed "Decode —". |
| Galaxy S22 | `c2.qti.hevc.decoder.low_latency` | 353 in, 353 exact, nothing else | Pairing works. Only the measure needs fixing. |

Finding: the pairing of inputs and outputs is correct on both decoders. The dash
comes from the measure. The delta is computed in whole milliseconds from a
timestamp based on the first frame's submit time (`baseTimestampUs`). A decode
under one millisecond, or a base that runs slightly ahead, gives a delta of 0 or
less. That leaves the decode time at 0, and the overlay shows "—". This closes
the MediaTek follow-up of [section 11](#11-results-sprint-6) (D5).

Fix: merge `967487ea` (issue #14). Each input keeps its queue time in
nanoseconds. The decode time is the output time less the queue time, in
nanoseconds, and the fraction reaches the overlay in microseconds.

After the fix (build `60d5bfd5`):

| Device | Decoder | Input and output | Result |
| --- | --- | --- | --- |
| Google TV Streamer | MediaTek decoder, 720p | Every window exact. `decode_avg_us` is about 4200 in steady state. The first window is about 25 ms, at the stream start. | Pass. The overlay shows "Decode 4.2 ms". The decode is about 4 ms, not under 1 ms. |
| Galaxy S22 | `c2.qti.hevc.decoder.low_latency`, 720p | Every window exact. `decode_avg` 4.7 to 5.4 ms. | Pass. The overlay shows "Decode 5.2 ms". The old measure showed "0.2 ms", an underestimate from the same timestamp base. |

The overlay corners were captured, read and deleted. The S22 capture showed part
of the PC screen.

### Final round, builds `fe6273c7` and `4726c010`

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| F1 | Hosts rail at 220 dp, with the Settings gear | TV | pass | Build `fe6273c7`. |
| F2 | Host cards of equal height | TV | pass | Build `fe6273c7`. The card's action button was removed in `4726c010`; see F17. |
| F3 | Settings in two panes, with the chevrons from BorealisIcons | TV | pass | Build `fe6273c7`. |
| F4 | Erase audit trail: Compact dialog, Cancel focused, Erase in the danger tone | TV | pass | Build `fe6273c7`. Back cancelled it, and nothing was erased. |
| F5 | Host details as the Standard dialog. The scrim dims the app content. | S22, landscape | pass | Build `60d5bfd5`. The system bar icons stay bright, as with any app dim. No undimmed strip was seen. |
| F6 | Gamepad mouse at 50 %: smooth from the first move | TV, Pro 3, then Ultimate 2 | pass | Build `fe6273c7`. The owner rated the default speed great on the first pad, and the second pad was "perfect" too. |
| F7 | RB precision | TV, both pads | pass | Build `fe6273c7`. The owner rated it perfect on the first pad, and the second pad was perfect too. |
| F8 | Pointer speed row in the menu: Slow, Normal, Fast | TV, Pro 3 | pass | Build `fe6273c7`. All three speeds were good to the owner. The notes do not record this row for the second pad. |
| F9 | Right-stick scrolling | TV, both pads | pass | Build `fe6273c7`. |
| F10 | Held OK in the open in-game menu, then released | TV, remote | pass | Build `fe6273c7`. Nothing ran on the release. A fresh press worked. |
| F11 | Held OK on the Desktop tile in Library, Apps | TV, remote | pass | Build `60d5bfd5`. The app actions sheet stayed open, and nothing ran on the release. A fresh press picked an option. |
| F12 | Quit combo (Start, Select, LB, RB) on the USB-driver pad | TV, Ultimate 2 | pass | Build `903e399d`, checked by the owner. The stream ended. Not repeated on `fe6273c7`. |
| F13 | Quit combo on the system pad | TV, Pro 3 | not run in Sprint 7 | The system-pad path did not change; Sprint 6 (§11, C3) covered it. |
| F14 | Movement just past the deadzone and a slow diagonal; the slider at 10 % and 200 % | TV, both pads | pass, slider extremes not run | The owner moved the stick lightly, diagonally and fully with both pads: "Tudo 10". The slider was left at its 50 % default; only the menu row's three speeds were tried. |
| F15 | Dialog frames for Forget, Saved with Send to phone, About, Host details and App details | TV | not recorded | Only F4 and the S22 check of F5 are in the notes. |
| F16 | Aurora loader, PIN and "Paired", connection error actions, TV keyboard row, phone host cards at their content size | TV, S22 | not recorded | Not in the round notes. |
| F17 | Host card is one focus stop: OK opens the app list, holding OK opens only the options | TV | pass | Build `4726c010`, checked by the owner. The card has no Open button to hold. |
| F18 | Ultimate 2 off and on in the Library: no USB dialog | TV | pass | Build `4726c010`, checked by the owner. `UsbAttachActivity` is disabled on the TV. |
| F19 | Stream start: the USB permission dialog appears only once the picture shows | TV | pass | Build `4726c010`, checked by the owner. |
| F20 | Pad off and on during the stream: one dialog (permission). The pad works after accepting. | TV | pass | Build `4726c010`, checked by the owner. |

### Bluetooth pad round and handheld fix, 2026-10-17

Before the fix, on the S22 in landscape (`w780dp`, build `975bee9f`), each pad
was probed with `dumpsys input` (the device sources), `am get-config` (the
configuration's touch and navigation) and a capture of the Library for each
mode. Each capture was read and then deleted, because it showed host addresses.

| Pad and mode | Link | ID | Android sources | Configuration | Layout |
| --- | --- | --- | --- | --- | --- |
| 8BitDo Ultimate 2, Start+A, B, X and Y | Bluetooth LE (HID over GATT) | `2dc8:6012` every time | KEYBOARD, GAMEPAD, JOYSTICK | finger, nonav | Phone |
| 8BitDo Pro 3, switch on D and on S | Classic Bluetooth | `057e:2009` (Nintendo Switch Pro Controller), class EXTERNAL | KEYBOARD, GAMEPAD, JOYSTICK | finger, nonav | Phone |

- On the S22, the Ultimate 2 reconnected after each combo with the same
  identity. Its mode combos change nothing over Bluetooth there.
- The Pro 3's kernel device has D-pad keys (`BTN_DPAD_*`), but Android's key
  layout for it (`Vendor_057e_Product_2009.kl`) gives it no DPAD source.
- Focus navigation with both pads worked: the hat D-pad moved the focus. Only
  the form factor missed them.

Cause: the form factor read only the configuration. Android sets
`navigation = dpad` only for a device with the DPAD source, so a pad whose
D-pad is a hat axis never sets it. The owner decided to fix this in Sprint 7.

Fix (merge `89b46c5b`, task commits `748f688c`, the test first, and `dd3d383f`):

- A window 600 dp or wider is a handheld while a game controller is connected.
  The controller counts when it is not virtual and has the GAMEPAD source, or
  the JOYSTICK source with X and Y axes.
- The layout goes back to the phone layout when the controller disconnects.
- At the stream start, the docked keyboard follows the same rule
  (`StreamChromeHost.isPhone`; since Sprint 9, `StreamChromeHost.dockedKeyboard`,
  decided when the keyboard opens).
- Limitation: a pad claimed by the app's USB driver is no Android input device
  while it is claimed, so the form factor cannot see it.

After the fix, on build `dd3d383f` (same tree as merge `89b46c5b`), checked with
the owner on the S22 in landscape. The steps are in
[section 3.20, step 7](#320-sprint-7-checks).

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| F21 | The Library switches to the handheld layout when the pad connects, without reopening the app | S22, landscape, Pro 3 | pass | Build `dd3d383f`. Rail with Hosts, Add host and Settings, and host cards of equal height. |
| F22 | The Library returns to the phone layout when the pad disconnects | S22, landscape, Pro 3 | pass | Build `dd3d383f`. |
| F23 | Stream start with the pad only: a host card, then Desktop | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. The notes do not record which of the two pads was used. |
| F24 | Menu opens by holding Select and Start | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. |
| F25 | Pointer speed row: Slow, Normal, Fast | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. Shows with Gamepad mouse on. |
| F26 | Pointer and RB precision | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. |
| F27 | Right-stick scrolling | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. |
| F28 | Keyboard shows over the video, not docked under it | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. |
| F29 | Quit combo (Start, Select, LB, RB) on a Bluetooth pad, a system pad | S22, landscape, Bluetooth pad | pass | Build `dd3d383f`. The stream ended. The notes do not record which pad was used. |

The notes do not record rows F21 and F22 for the Ultimate 2. No capture was
taken during the stream, because it would show the PC screen.

### Not run

- Handheld: no dedicated handheld device. The S22 in landscape was checked as a
  handheld with a Bluetooth pad, in rows F21 to F29 above.
- Send to phone, the Expired and No network states: only unit and screenshot
  tests cover them.
- Items F13 to F16 and the other items of [section 3.20](#320-sprint-7-checks)
  that are not in the table above. The round notes do not record them.

### Follow-ups and backlog

- Sprint 7 item 3, the USB dialog, is fixed in this sprint (merge `0ad99565`).
  See the spike above.
- Backlog, from this round: the native pad modes, the smoother D-pad moves in
  Settings on a TV, the quit warning for Desktop, and the host details text. See
  the [roadmap, Sprint 9](../roadmap.md#sprint-9-ux-polish-and-the-handheld). The
  native pad modes are documented in Sprint 20, not in Sprint 13
  ([roadmap, Sprint 20](../roadmap.md#sprint-20-release-preparation)).
- The Sprint 6 quit combo follow-up for USB-driver pads is done in `5416a79c`.
  See the [roadmap](../roadmap.md#sprint-7-follow-ups-and-backlog), item 2.
- Backlog, from the Bluetooth pad round: the handheld host card height. On the
  S22 as a handheld (360 dp tall), the equal host card height (176 dp, from the
  TV token) leaves a lot of empty space. The owner wants the card adapted for a
  handheld in a later refinement session. See the
  [roadmap, Sprint 9](../roadmap.md#sprint-9-ux-polish-and-the-handheld).

## 13. Results: Sprint 8

This section holds the Sprint 8 results. The checks follow the steps of
[section 3.21](#321-sprint-8-checks).

### Setup

- Build: the phase debug APK built from `50854eda`. The later phase commits
  change only docs and the Memtrace ignore file. It was installed over the
  previous build with `adb install -r`, without uninstalling.
- Host: LuminalShine 26.09.1.
- Devices: the Google TV Streamer over wireless ADB, and the Galaxy S22 over
  wireless ADB in part 1b and over USB in part 3.
- Rounds, all on 2026-10-18:
  - **Part 1:** the TV, without a controller, while the owner was away. Only
    steps that send nothing to the PC's foreground app.
  - **Part 1b:** the S22, without a controller.
  - **Part 2:** the TV, with the owner, for the pads, the mouse and typing.
  - **Part 3:** the S22, with the owner, for a Bluetooth pad, the mouse and a
    Bluetooth keyboard.
- Evidence: logcat and `dumpsys input` over ADB. Captures were cropped to the
  menu or overlay, or reduced to unreadable thumbnails, so the PC screen was not
  kept. All captures were deleted after use.

### Results

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| 1 | Library | TV, S22 | pass | Rail, two host cards and the online host on the TV. The phone layout on the S22, where Apps uses the shared phone bar (back, title, eye). |
| 2 | Start and end a stream | TV, S22 | pass | Desktop started on the TV (first video packet after 1.4 s) and on the S22. Quit Desktop from the menu: `/cancel` 200, back to the Library with "Nothing running". |
| 3 | System pad and USB-driver pad: quit combo | TV, S22 | pass | TV: the 8BitDo Ultimate 2 in four set-ups, below. The combo ended the stream in every set-up where the pad works. S22: the Ultimate 2 over Bluetooth, twice; the combo ended the stream both times. Once, Steam opened on the PC as the stream ended (see the follow-ups). The S22 has no USB-driver case, because its port held the ADB cable. |
| 4 | Mouse capture | TV, S22 | pass | Logi M650 L over Bluetooth. During the stream `dumpsys input` showed "Pointer Capture: Enabled" for the stream window, and the owner moved and clicked on the PC. The S22 released the capture while the menu was open and took it back after. After the stream, on both devices: "Pointer Capture: Disabled", no window holding it, and the mouse worked in the Library. |
| 5 | On-screen keyboard | TV, S22 | pass | It opens from the menu on both devices; docked under the stream on the phone. The owner typed on both devices and the keys reached the PC. The digits are on the Fn layer of the keyboard and the owner did not find them, so they are hard to discover (see the follow-ups). |
| 6 | Decode overlay | TV, S22 | pass | "Decode 4.5 ms" on the TV (`c2.mtk.hevc.decoder.lowlatency`) and "Decode 5.5 ms" on the S22 (`c2.qti.hevc.decoder.low_latency`). Log windows with `unmatched=0`. The overlay was set back to Off. |
| 7 | TV channel and box art | TV | pass | Checked through the provider. `content read` on `content://poster.io.github.magalz.borealis.debug/boxart/<host>/<app>` returned both cached PNGs, byte for byte equal to the cache files. These requests failed with `FileNotFoundException` and returned 0 bytes: the app IDs `abc`, `-1` and `..%2F..%2Fshared_prefs`, a malformed host ID, a missing app and an extra path segment. The Google TV home screen was not checked. The Apps screen shows initials until Phase 3, as designed. |
| 8 | Decoder crash notice has no Help button | — | not applicable | It cannot be triggered safely; `UpstreamSeamsTest` covers it. |
| 9 | Debug APK: same ID and label | TV, S22 | pass | Installed over the previous build on both devices: same package, label and version (`0.0.0-dev`). |

No crash or ANR appeared in logcat in any part.

### Item 3: the pad set-ups

| Case | Link and mode | USB driver | Android sees | Result |
| --- | --- | --- | --- | --- |
| A | Receiver, XInput (`2dc8:310b`) | on | Nothing. The USB driver holds the pad. | pass. The combo ended the stream from the client; Desktop kept running. |
| B | Receiver, XInput (`2dc8:310b`) | off | Only the receiver's HID "Keyboard" and "Mouse" (KEYBOARD, DPAD, STYLUS, JOYSTICK; no GAMEPAD). | Not applicable, as expected. The pad does nothing in the stream, because Android on the Streamer has no driver for this XInput device. |
| C | Receiver, the other mode (`2dc8:6012`) | on | A system pad (GAMEPAD, JOYSTICK). The USB driver leaves it alone. | pass. |
| D | Bluetooth LE ("8BitDo Ultimate 2 Wireless"), receiver idle (`2dc8:6013`) | on | A system pad (GAMEPAD, JOYSTICK, battery). | pass. |

- The USB permission prompt appeared once, after the first frame, and the owner
  accepted it. The next stream on the same attachment did not ask again: the
  grant lasts one attachment, as in Sprint 7.
- Each combo exit logged a harmless `Duplicate finish request` for the stream
  activity in `ActivityTaskManager`.
- A Bluetooth keyboard (AULA F75Max-2) moves the Library focus with its arrow
  keys.

### Follow-ups

- **Digits on the Borealis keyboard are hard to discover.** The owner did not
  find them in the round. They are behind the Fn key, on the Fn layer: 1 to 0,
  F1 to F10, the arrows, and Home, End, PgUp, PgDn and Del (`KeyboardLayout`,
  `functionRows`; the layer exists since Sprint 5). The problem is
  discoverability, not a missing feature. Added to Sprint 9.
- **Keyboards that count as game controllers.** The AULA F75Max keyboard
  reports a JOYSTICK source with X and Y axes (on the S22, through a "System
  Multi Axis" part; it also uses Apple's vendor ID, `05ac:024f`). The Sprint 7
  controller rule (GAMEPAD, or JOYSTICK with X and Y) therefore counts it as a
  game controller. Confirmed on the S22 in landscape: with only the keyboard
  connected, the Library switches to the handheld layout, and it switches back
  when the keyboard disconnects. In the stream, the inherited controller code
  created a controller context for the keyboard on each device change, but gave
  it no controller number, so the PC saw no extra pad. Added to Sprint 9.
- **Steam opened after a quit combo.** On the S22, once in two tries, Steam
  opened on the PC as the combo ended the stream. The likely cause is the menu
  chord of Sprint 5. When LB and RB are released before Start and Select, Start
  and Select alone start the one-second chord again. Released early, they reach
  the PC as a Guide tap on a pad with Select and no Mode button, and Steam opens
  on the Guide button. Released together, the order of the events decides, which
  is why it happens only sometimes. Not a Sprint 8 change. The owner chose to
  fix it in Sprint 9, test first.

## 14. Results: Sprint 9

This section holds the Sprint 9 results. The checks follow the steps of
[section 3.22](#322-sprint-9-checks). The TV measurement is recorded. The device
round ran on 2026-10-19. Its results are in the table below, with the follow-up
fixes that the round led to. Some fixes were re-checked on the S22 after the
round. The final re-check ran on 2026-10-20, on `5025614e`, with the steps in
[section 3.22, re-check after the follow-ups](#re-check-after-the-follow-ups). Its
results are in [Final re-check](#final-re-check) below.

### Setup

- Build: the round ran on `51de8e07`, installed with `adb install -r`: on the TV
  at 20:23 and on the S22 at 20:48 on 2026-10-19. The S22 re-check ran on
  `83a6aa66` at 23:30. The final re-check runs on `5025614e`, whose gate and
  four-module Roborazzi verify passed on 2026-10-20; the commits after it change
  docs only.
- Host: LuminalShine 26.09.1, as in Sprint 8 (confirmed by the owner). The app
  reports "Sunshine-compatible, version 7.1.431", the `appversion` of the 26.09.1
  fixtures in `core/tests/fixtures/luminalshine/26.09.1`.
- Devices: the Google TV Streamer over wireless ADB, and the Samsung Galaxy S22
  over wireless ADB.
- Pads and keyboard:
  - the 8BitDo Ultimate 2 over Bluetooth, a system pad;
  - the same pad through its 2.4 GHz receiver, in XInput mode `2dc8:310b` (held
    by the app's USB driver) and in the other mode `2dc8:6012` (a system pad);
  - the AULA F75Max keyboard over Bluetooth.
- Rounds:
  - 2026-10-19, from about 20:20 to 22:00, for the round;
  - 2026-10-19, at 23:30, for the S22 re-check;
  - 2026-10-20, from about 08:35 to 09:10, for the final re-check (S22, then the
    Streamer).
- Evidence: logcat and `dumpsys` over ADB. Captures are cropped to the menu or the
  overlay, or reduced to unreadable thumbnails, and deleted after use (section 5).

### TV measurement: moving between Settings groups

The Google TV Streamer, debug builds, with the app warmed up. A freshly installed
debuggable build runs slower until the JIT has warmed up, so open Settings and
move through the groups a few times before measuring.

The method, for each move between two groups:

- Start the trace with `atrace --async_start -a <package> gfx view input`.
- Move focus with the D-pad, stop the trace and pull it.
- For each `deliverInputEvent`, take the `Choreographer#doFrame` that follows it.
  That frame draws the effect of the key. Its length is the group switch frame.
  The time from the key to the frame that shows focus and the pane is the second
  figure.

The scripts that ran the trace and read the frame times are not in the repository.

| Build | Group switch frame | Focus and pane shown after the key |
| --- | --- | --- |
| S8, before (the phase base `68a8972a`: selection followed focus, and each move built the whole pane) | 87 to 169 ms | focus and pane 120 to 400 ms |
| Keyed pane, rejected (the pane keyed by its group, `191b0268`) | 254 to 464 ms | not recorded |
| Tabs (a pane composed once per group, `95bd5feb`, with a 150 ms wait before the pane follows focus) | 58 to 78 ms | focus about 25 ms, pane about 240 ms with the 150 ms wait |
| Stacked v1 (the panes laid out and stacked, `6b9f2eb2`, with a 30 ms wait) | about 70 ms | pane about 110 ms |
| **Final** (a switch changes layers with no wait, `1f2d9769`, merge `1b6d651f`) | **about 50 ms** | **focus and pane together 55 to 100 ms** |
| Round build `51de8e07` (2026-10-19, 12 moves) | 48 to 60 ms (median 58) | focus shown 60 ms (median) after the key |
| Final re-check build `5025614e` (2026-10-20, 12 moves) | 47 to 52 ms between ordinary groups; 207 to 333 ms on entering Privacy and diagnostics, about 95 ms on leaving it | focus shown 80 ms (median) after the key |

- Settings has no regression since the final stacked build.
- An intermediate build that updated the rows in place, before the pane was kept
  per group, measured about 209 ms of pane frame and about 430 ms until the pane
  showed (message of `95bd5feb`).
- Privacy and diagnostics takes about 230 ms on entry, because its pane is built
  when it is selected. About takes about 100 ms.
- Opening Settings: the first frame takes about 340 ms. Then the panes of the
  other groups are built one per frame, in frames of 110 to 250 ms over about
  1.2 s.

**Background pacing.** On `51de8e07`, the Aurora curtains work frames came every
50 ms (20 fps) at 60 Hz, as atrace showed on the Streamer. `31dc1335` fixed this:
the frames now come about every 33 ms (30 fps). Re-measured on `5025614e` on
2026-10-20, with Settings at rest for 5 s: a work frame every 33.3 ms (33.2 to
33.5), 30.2 per second, about 10 ms each. Each work frame is still followed by an
empty frame from the UI dispatcher, which draws nothing.

### Device round

The round ran on 2026-10-19, on build `51de8e07` unless a row says otherwise. One
row per step of [section 3.22](#322-sprint-9-checks), with the result, the device,
the evidence and a note for each failure.

| # | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| 1 | Settings, opening and groups | TV | pass | Focus on Stream on open. Nine groups, all whole, with no scrolling. Left goes to the rail's Settings. |
| 2 | Settings, moving between groups | TV | pass | Switch frame 48 to 60 ms. Down then Right (one input command) enters the first row of the new group, 6 times. Each group opens at its top. Switches show their own state. Left from a row returns to the group. Holding Down over the groups gave no stutter. |
| 3 | Appearance, Background (the seven styles) | TV | pass | List order with Aurora curtains focused. All seven styles apply live. One ExoPlayer per style (Release and Init in logcat), no errors. Starfield is kept across leaving, returning and a force-stop. Off is a uniform page colour. |
| 4 | The background across the screens, and not in a stream | TV | pass | The background shows behind Hosts, Add host, Apps, Settings, Privacy and diagnostics, and the Audit trail. The rail keeps its own colour. The owner saw clean transitions and checked reduced motion. No background on the Starting screen or in the stream; the Library is stopped and the player is released at the stream start. Observation: the activity transition into the stream crossfades Apps and Starting for one frame. This is the system animation. |
| 5 | Quit texts | TV, S22 | pass | Game (Steam Big Picture): the menu Quit lines are on two lines; the confirmation "Quit `<game>`?" has Cancel focused; Disconnect is unchanged; Apps Quit and Quit-and-start; the conflict dialog, from a race (TV start, then S22 1.2 s later), with Cancel, and the TV kept streaming. Desktop: the conflict dialog shows one line; the menu, its confirmation and Apps Quit-and-start ("Ends the stream first." and "Nothing is lost.") are as specified. Finding: the final Quit of Desktop ends in "Nothing running", and "Quitting Desktop…" was too quick to read (done in Sprint 10, item 7, issue #39: see the [roadmap](../roadmap.md#sprint-10-ux-and-accessibility)). |
| 6 | Host details | TV | pass | Offline host: Name, Status Offline, and Other addresses (a non-default port in brackets). Online host: Name, Online, the address without its port, Other addresses, Paired Yes, MAC address (for wake), a blank line and the capability block. "Running: `<app>`" while the game ran. No UUID and no "null". |
| 7 | The Starting screen | TV | pass | The steps include "Preparing the display". No overlay text appears. |
| 8 | Send to phone: Expired and No network | TV | pass | Expired: "The link expired. Try again for a new one." after 5 minutes. No network: the message and the adb command, read from the owner's photo. The wireless debugging dropped with the Wi-Fi; the owner turned it on again. |
| 9 | Rows F15 and F16 of section 12 | TV | partial | Frames checked: Forget and Erase are Compact with Cancel focused; Host details, App details, Saved and the licences are Standard; Send to phone is Wide. The TV keyboard row is centred. Not run: the Aurora loader, the PIN and "Paired" (no unpaired host), and the error actions. The S22 part was not run. Finding: the licence text could not be scrolled, fixed in `3eed2dee`. |
| 10 | Host cards and the phone bar gap | S22 | pass | With a pad, the handheld layout. The cards follow their content (90 dp and 111 dp, each with 18 dp under its last line). In portrait, Apps, Settings, Privacy and the Audit trail put the title at the same distance from the back arrow. |
| 11 | Fn 123 | S22 | pass | Layer and toggle pass. Finding (owner): the row ends did not wrap; fixed in `39c4648c`. The wrap is checked in [section 3.22](#re-check-after-the-follow-ups), step (c). |
| 12 | A keyboard alone | S22 | fail, then fixed | The AULA alone in landscape gave the handheld layout, because of the D-pad navigation from the keyboard. The stream part passed (no controller context for the AULA). Fixed in `83a6aa66`; the re-check on `83a6aa66` passed. |
| 13 | The quit combo, bumpers first | S22 | pass | Five combos in different release orders. The stream ended each time, with no Steam, no menu and no mouse toast. Select and Start held for 1 s open the menu. |
| 14 | The Gamepad mouse speed slider at 10 % and 200 % | S22 | pass | 10 % is slow and 200 % is fast. The speed was set back to 50 %. |
| 15 | The quit combo on a USB-driver pad, final build | S22 | pass, after fixes | Receiver in XInput mode, the USB driver on, and "always allow" set on the S22. The combo with the bumpers first ended the stream. Finding: the menu did not navigate with the USB pad on the phone; fixed in `e3a29236`, and the re-check passed for D-pad, A and B, also as the first key. Then the keyboard opened docked and out of reach; fixed in `5025614e`, and the final re-check passed ([Final re-check](#final-re-check), items (a) and (b)). |
| 16 | The battery saver | S22 | pass | Northern lights moves. With the saver on: no movement, the still is shown and the player is released. Aurora curtains is still with the saver on. With the saver off, the player starts again. |

Follow-ups, merged after the round, in this order:

- `39c4648c`: the on-screen keyboard wraps at the end of a row. Right on the last
  key goes to the first key, and Left on the first key goes to the last, in both
  layers and in the bottom row. There is no vertical wrap.
- `f2682e2c`: lint no longer fails when a newer version comes out.
  `NewerVersionAvailable`, `GradleDependency`, `AndroidGradlePluginVersion` and
  `OutdatedLibrary` are off in both convention plugins. Dependabot reports new
  versions instead, except for AGP.
- `e3a29236`: a USB-driver pad navigates the in-game menu on a phone.
  `StreamChromeHost.dispatchUsbPadKey` leaves touch mode before a key while the
  chrome is modal. The first key also acts, as on a TV.
- `83a6aa66`: on a touch device, only a connected game controller makes a wide
  window a handheld. A keyboard's D-pad navigation no longer counts. ADR 0052 is
  amended. This is the first symptom of issue #28.
- `31dc1335`: the drawn backgrounds update about every 33 ms, which is 30 fps at
  30, 60, 90 and 120 Hz. Before, they ran at 20 fps at 60 Hz.
- `3eed2dee`: on a TV, Up from Close reaches the licence text, Up and Down scroll
  it, and Down at its end returns to Close. The text shows the focus outline.
- `5025614e`: the stream keyboard type (docked or covering) is decided each time
  the keyboard opens. A pad held by the USB driver counts, and a phone with any
  pad gets the covering keyboard, also in portrait.

### Final re-check

The steps of [section 3.22, re-check after the follow-ups](#re-check-after-the-follow-ups),
on build `5025614e`, on 2026-10-20.

| Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| (a) USB-driver pad and the keyboard | S22 | pass | Receiver in XInput mode. Down lands on Keyboard, A opens it covering the stream, and the D-pad, A, B and the row ends work. B closes it. The owner keeps the first key acting (it lands on the second menu item). |
| (b) A system pad switched on during the stream | S22 | pass | The receiver was switched to its other mode with the stream running; its controller context was created after the start. The keyboard opened covering, and the pad navigated it. |
| (c) Row ends with the Bluetooth pad | S22 | pass | Right on the last key and Left on the first key wrap, in a letter row, an Fn 123 row and the bottom row. The owner also switched the pad between XInput, the other mode and Bluetooth during one stream: the keyboard worked in every mode. |
| (d) Portrait with a pad | S22 | not applicable | `Game` locks a regular phone display to landscape, so the stream never runs in portrait there. The narrow case arises only in split screen; `StreamChromeHostPhoneTest` covers the rule. |
| (e) The AULA F75Max alone in landscape | S22 | pass | Checked on `83a6aa66`. The form factor code did not change after it. |
| (f) Licence text | TV | pass | Up from Close focuses the text and shows its outline. Down scrolls it, and Down at its end moves to Close, which shows its outline again. |
| (g) Background pacing | TV | pass | See "Background pacing" above: a work frame every 33.3 ms, 30.2 per second. |
| (h) Settings group switch | TV | pass | See the table above: 47 to 52 ms between ordinary groups. |

The Streamer was put to sleep with `KEYCODE_SLEEP` at the end.

Observation: a key press on the About "Privacy policy" row, which the Library had
restored, opened the link in the Streamer's Downloader app inside the Borealis
task. Back does not leave that browser, so the Library stayed hidden until the
task was started again with `FLAG_ACTIVITY_CLEAR_TASK`. Fixed in Sprint 10
(#41, `1fc7fc0c`): the About links open in a task of their own, so Back returns to
Borealis wherever the browser lets Back leave. The Streamer's Downloader app still
keeps Back ([section 15](#15-results-sprint-10), problem 3).

## 15. Results: Sprint 10

This section holds the results of the Sprint 10 device round, which ran on
2026-10-21 from 02:00 to 03:05. The steps are those of
[section 3.23](#323-sprint-10-checks). The round ran over ADB on build
`8d5e8332`. The permission system refused `screencap`, so no capture was taken
and every visual item is marked `owner check`, or as passed by the owner in the
user acceptance test (UAT) of the same day, which is below. The final re-check on
the final build is below.

### Setup

- Build: `app-debug.apk` from `8d5e8332`, the phase head at the time. The startup
  log reads `commit=8d5e83324000`, and About shows `0.0.0-dev (commit
  8d5e83324000)`. It was installed with `adb install -r` on the TV from 02:01:27
  to 02:01:33 and on the S22 from 02:01:33 to 02:01:50, both `Success`.
- Host: LuminalShine 26.10.0-beta.1, as the round brief says; the app does not show that
  string: Host details shows `Host software: Sunshine-compatible, version
  7.1.431.-1`.
- Hosts: 2 paired hosts, 1 online and 1 offline.
- Devices:
  - the Google TV Streamer (kirkwood), Android 14 (API 34), 1920 x 1080 at 60 Hz;
  - the Samsung Galaxy S22 (SM-S901E), Android 16 (API 36), in portrait
    (`ROTATION_0`) all night, unlocked at the start. Its system font scale reads
    0.8 in the configuration; it was not touched.
- Round: from 02:00 to 03:05, with two short streams of Desktop. The TV was put to
  sleep at 03:04:55 (`mWakefulness=Asleep`), and the S22 was locked with
  `KEYCODE_SLEEP`.
- How the screen was read:
  - `uiautomator dump /dev/tty`, streamed to a parser that masks addresses and
    prints only text, bounds and state. No dump file was written.
  - Frame times from `dumpsys gfxinfo <package> framestats`, parsed as in section
    3.23. On a 60 Hz output, 24 fps alternates 33.3 ms and 50 ms, so the table gives
    the rate and the mean interval where the median would flip.
  - The parsers are not in the repository. No capture, dump or log with a host name
    or an address was kept.

### Results

One row per item of the round, with the step of [section 3.23](#323-sprint-10-checks)
that it belongs to.

| Step | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| - | Install and start | TV, S22 | pass | Each starts on Hosts. `logcat -b crash` is empty at the start and at the end. |
| 1 | Glass on the seven styles | TV | passed by the owner (UAT) | The glass is visual. All seven styles apply, and text nodes are present on every style. At rest on Settings and on Hosts: Northern lights 24.0 and 23.8 fps, Light mist 24.0 and 24.2, Flowing light 30.0 and 30.0, Starfield 30.0 and 29.8, Soft glow 24.0 and 24.2, Aurora curtains 24.0 and 24.0, Off 0 frames (the plain page, nothing redraws). |
| 2 | Frame time, Aurora curtains, Standard | TV | pass | Hosts: 24.0 fps, mean interval 41.6 ms, p50 29.6 ms, p90 30.0 ms (reference 34.8 ms). Settings: 24.0 fps, 41.7 ms, p50 34.5 ms, p90 34.9 ms (reference 37.0 ms). |
| 2 | Frame time, Aurora curtains, Transparency Off | TV | pass | Hosts: 30.0 fps, 33.3 ms, p50 24.6 ms, p90 25.0 ms. Settings: 30.0 fps, 33.3 ms, p50 26.1 ms, p90 26.4 ms. |
| 2 | Frame time, one clip (Northern lights) | TV | pass, with a note | Standard: Hosts 23.8 fps (42.0 ms), p50 18.5 ms, p90 18.9 ms; Settings 24.0 fps (41.6 ms), p50 23.6 ms, p90 24.0 ms. Off: still 24 fps (Hosts p50 14.8 ms, Settings p50 16.9 ms). A clip plays at its own rate (`BorealisBackground.kt`: "a clip plays at its own"), so the 30 fps of Off holds for the drawn styles only. The clips of Flowing light and Starfield are 30 fps, so they run at 30 fps even at Standard. |
| 2 | Moving between Settings groups | TV | fail (slower than the reference) | Aurora curtains, Standard, 12 moves between Stream and Appearance, the longest frame within 700 ms of each move. Run 1: median 64.5 ms, maximum 71.1 ms. Run 2: median 63.6 ms, maximum 71.8 ms. The Sprint 9 figure is 47 to 60 ms. The frame p50 during the moves is 34.8 ms. See problem 2. |
| 3 | The options sheet over the blurred window | TV | pass (look passed by the owner, UAT) | Long-press OK, or Menu, on a card opens Details and Forget. 0 frames in 8 s while it is open. Back closes it, the focus returns to the card, and the frames resume at 24 fps. The missing scrim and the blur are visual. |
| 4 | The groups | TV | pass | 10 groups, Stream to About. Bounds y 150 to 921 inside 1080, no scrollable node, no On-screen controls group. |
| 4 | The groups | S22 | not run | The phone was in portrait, and rotating is the owner's. In portrait the list has the 11 sections, ON-SCREEN CONTROLS included. |
| 5 | OK enters the pane | TV | pass | On Video, DPAD_CENTER, ENTER, BUTTON_A (`input keyevent`, keyboard source), BUTTON_A (`input gamepad keyevent`, gamepad source) and RIGHT each move the focus to the first row, Codec. LEFT returns to Video. An injected A comes from the virtual device (id -1), so the physical pad was checked by the owner (UAT). |
| 5 | Back from a row of the pane | TV | pass (by design) | Back on a row leaves Settings for Hosts, seen 3 times. This is what `SettingsTvTest` asserts ("Back leaves the screen from the rows and from the groups"). The step as first planned expected a return to the group; section 3.23 says what the app does. See problem 1. |
| 6 | The rail footer | TV | pass (footer and logo passed by the owner, UAT) | The footer node has `content-desc="Borealis, version 0.0.0-dev"`, bounds `[24,992][416,1056]`, and is not focusable. DOWN at the end of the rail stays on Settings, on Hosts and on Settings. The logo is not a node of its own. |
| 7 | About: the Version row | TV | pass (chevron owner check) | The row is focusable and not clickable, with no button node. OK leaves the focus there: no activity starts and nothing is logged. |
| 7 | About: a link and Back | TV | fail (environment) | Privacy policy sends a `VIEW` intent for the PRIVACY.md page on GitHub (`NEW_TASK`). The only handler on this TV is the third-party Downloader app (`com.esaba.downloader`, a WebView). Three Backs stayed in Downloader. Home, then the launcher intent, brought Borealis back on the About pane with the focus on Privacy policy. See problem 3. |
| 9 | Back from Apps | TV | pass | OK on the online card opens Apps. Back puts the focus on that card, bounds `[964,266][1396,618]`. |
| 9 | Back from Apps | S22 | pass | A tap on the online card opens Apps. Back returns to Hosts with no node focused (touch mode). |
| 10 | Notices and Quit | TV | pass (snackbar width owner check) | Back opens the in-game menu over ADB (3 app frames were drawn). Then DOWN to Quit, OK (the confirmation, Cancel focused), RIGHT, OK. In stream 2, "App quit." is a TextView at `[1120,957][1241,996]`, read 3 s after the Library resumed and gone 5 s later (shown once). Its centre, x=1180, is the centre of the content area to the right of the rail (440 to 1920). Only the text bounds were read, so the width of the snackbar is an owner check. The read of stream 1 came about 14 s late and saw nothing. See problem 4. |
| 11 | The phone sections | S22 | pass | Settings opens with all 11 sections collapsed (twice). VIDEO and INPUT were opened, then Privacy and diagnostics, then Back: the same scroll position, and VIDEO and INPUT still open. |
| 12 | High contrast on | TV | pass (look passed by the owner, UAT) | The Transparency and Thicker focus outline rows, and the Glass tint and Glass blur rows of Appearance, are disabled with "High contrast is on in Accessibility". Settings drops to 30.0 fps (the blur is no longer drawn). |
| 12 | Text size 130 % | TV | pass | The text grows (the title from 62 to 69 px high). The Settings group list becomes scrollable, "Privacy and diagnostics" wraps to 2 lines, and About scrolls into view on focus. On Hosts every card text stays inside its card (the tags of the online card wrap). The tree cannot show an ellipsis. |
| 12 | Colour-blind palette | TV | passed by the owner (UAT) | Red-green and Blue-yellow apply with no crash. The status dot has no node in the tree, so its colour and shape are visual. |
| 12 | Thicker focus outline | TV | passed by the owner (UAT) | The switch toggles. The outline is visual. |
| 12 | Reduce motion On | TV | pass | 0 frames in 8 s on Settings, 1 frame in 8 s on Hosts. |
| 1, 12 | Transparency Reduced, then Off | TV | pass | Reduced: 24.0 fps, and the glass rows are disabled with "Transparency is set to Reduced in Accessibility". Off: 30.0 fps, and the note says Off. |
| 12 | Quick pass | S22 | pass | High contrast: Glass tint, Glass blur, Transparency and Thicker focus outline are disabled with the note, and the rate at rest is 30.0 fps. At 130 % no Settings text runs past the content edge, and the texts of Hosts stay inside their cards. Reduce motion On: 0 frames in 8 s. |
| 12 | Set back | TV, S22 | pass | Both read back as at the start: Background Aurora curtains, tint 40 %, blur 8 dp; Reduce motion Follow system, Transparency Standard, the outline off, text 100 %, High contrast off, palette Off. |
| 12 | Text field and icons | S22 | passed by the owner (UAT; structure passes) | Add host: an EditText `[48,321][1032,489]` with its label "Address" inside it `[96,350][206,389]`, and the button "Back to Hosts". Cancel closes it with no host added. The glass look and the halo are visual. |
| 12 | The halo | TV | passed by the owner (UAT) | Visual, and the capture was refused. |
| 13 | The High contrast dim over a clip | TV | pass (dim and readability passed by the owner, UAT) | Northern lights with High contrast on: Settings 24.0 fps, p50 17.1 ms; Hosts 24.2 fps, p50 15.2 ms. The clip keeps playing. |
| 15 | Launch and reconnect | TV | pass | Two launches: `/launch` answered about 21 s and 22 s after OK, and frames decoded at about 60 fps. No `Borealis.LAUNCH` retry line, no `/serverinfo` retry and no 503. |
| 15 | A second device during a launch (#203) | TV, S22 | pass | The TV pressed OK at 02:56:27, and `/launch` answered at 02:56:49. The S22 opened the same host at 02:56:32, and its `/applist` ran at 02:56:34. The list loaded (Desktop, Steam Big Picture, "Nothing running"), and the host polls of the S22 succeeded throughout. Neither device logged a retry, "host busy, waiting before resume" (the 3 s wait) or a 503. |
| 15 | Host details | TV | pass | Status Online, Paired Yes, `Host software: Sunshine-compatible, version 7.1.431.-1`, Video HEVC, HEVC 10-bit, 4:4:4, PyroWave off. No error. |

Not run: step 8 (the licence text in split screen), step 14 (TalkBack, the
owner's), the S22 groups in landscape, pairing, teardown and `/unpair` on
26.10.0-beta.1 (step 15), and API 28 to 30 (no device).

### Problems found

#### 1. Back on a row of a Settings pane leaves Settings (TV)

The round brief expected Back to return to the group. The app goes back to Hosts,
and `SettingsTvTest` asserts it ("Back leaves the screen from the rows and from
the groups"), so this is the designed behaviour and not a defect. The log has no
line for it, only `W WindowOnBackDispatcher: sendCancelIfRunning:
isInProgress=false`.

1. Hosts, the rail, Settings, OK.
2. DOWN to Video, OK: the focus is on Codec.
3. Back: Hosts shows, with the focus on the first host card.

#### 2. Moving between Settings groups is slower than in Sprint 9 (TV)

The longest frame after a move has a median of about 64 ms and a maximum of about
72 ms in two runs, against 47 to 60 ms in Sprint 9. The frames at rest are
unchanged (p50 34.5 to 34.8 ms). With the blur drawn a frame at rest is about 9 ms
longer, which ADR 0057 recorded. There is no log excerpt, only frame data.

1. Settings, Aurora curtains, Transparency Standard, after the warm-up.
2. `dumpsys gfxinfo <package> reset`.
3. DPAD_DOWN 6 times and DPAD_UP 6 times, 1.1 s apart, reading `framestats` every 3
   moves.
4. Take the longest `FrameCompleted - IntendedVsync` within 700 ms of each input
   frame.

#### 3. A link from About cannot be left with Back on this TV

The only web handler on the Streamer is the third-party Downloader app, and its
WebView keeps Back. This is a limit of the environment. The user has to press Home
and open Borealis again, which comes back on the About pane.

1. Settings, About, Privacy policy, OK.
2. Downloader opens on the GitHub page.
3. Back three times: still in Downloader.

```text
I ActivityTaskManager: START u0 {act=android.intent.action.VIEW dat=https://github.com/... flg=0x10000000 cmp=com.esaba.downloader/.ui.main.MainActivity} with LAUNCH_MULTIPLE from uid 10126
I ActivityTaskManager: Displayed com.esaba.downloader/.ui.main.MainActivity for user 0: +461ms
```

#### 4. Quit takes about 17 s and logs a connection error (TV)

After the confirmation the stream stops at once, but "Quitting Desktop…" stays on
screen until `/cancel` answers, about 17 s later (5 to 7 s on 26.09.1). The user's
own Quit is logged as an error, `Connection terminated: -1`, and the system reports
a duplicate finish of the stream activity. The Library then shows "App quit."
correctly. It was seen in both streams. It is not known whether the 17 s are host
time (LuminalShine giving the display back) or a client wait: the client logs
nothing in between. [Sprint 15](../roadmap.md#sprint-15-the-stream-screens-and-glass) of the roadmap has it. The
final re-check of this section measured 5.5 and 6.7 s to the Library in the
morning smoke of the same day, so the 17 s did not repeat.

1. Hosts, the online host, Desktop, OK.
2. Wait for the stream.
3. Back, then DOWN to Quit, OK, RIGHT to Quit, OK.

```text
02:57:19.322 E Borealis.UPSTREAM: Connection terminated: -1 logger=com.limelight.LimeLog
02:54:37.435 I Borealis.COMMONC: Control stream received unexpected disconnect event   (stream 1, same moment)
02:57:35.485 I Borealis.UPSTREAM: the /cancel request answered 200 with <cancel>1</cancel>
02:57:36.154 W ActivityTaskManager: Duplicate finish request for r=ActivityRecord{... io.github.magalz.borealis.debug/com.limelight.Game ...}
```

### Observations

These are not counted as problems.

- **Launch time.** About 21 s from OK until `/launch` answers, with no client log
  in between. That is consistent with the host moving the monitor to the virtual
  display. There was no retry.
- **Host version.** Host details shows the protocol version `7.1.431.-1` as
  "Sunshine-compatible", not "LuminalShine 26.10.0-beta.1". The client shows the
  host version in Sprint 20
  ([roadmap, Sprint 20](../roadmap.md#sprint-20-release-preparation)).
- **The offline host.** Its card alternates between "Offline" and "Checking…".
- **A navigation slip.** One OK landed on the card of the offline host, after Left
  from the online card moved to the other card and not to the rail. The options of
  that card have no Wake entry (its action is "none"), so OK only showed a message.
  Nothing was sent and nothing changed.
- **A read during the quit.** One read at 02:54:52 showed "Quitting Desktop…" in
  the stream activity, while the video, audio and control streams had already
  stopped at 02:54:37.7. No read or capture was taken while a stream was running.
- **No instruction to act.** Nothing on the screen or in a log asked the round to do
  anything outside its brief.

### Final re-check

This is the smoke of the morning of 2026-10-21 on build `20861a28`, the phase
head. The S22 steps ran at 07:00 to 07:04, over USB, in portrait, after the owner
freed the phone (see the S22 rows). No capture, dump or log with a host name or
an address was kept, and the raw frame data is not in the repository.

- Build: `app-debug.apk` from `20861a28`. The startup log reads
  `commit=20861a286ded`. `adb install -r` ran on the TV from 06:26:38 to 06:26:43
  and on the S22 from 06:53:30 to 06:55:57, both `Success`. The round ran from
  06:25 to 06:58.
- The S22 had moved to a new wireless-debugging port, so the serial of the brief
  did not answer. The device was found again over mDNS. Its address is not
  recorded.
- The TV was asleep at the start and woken with `KEYCODE_WAKEUP`. Frame data came
  from `dumpsys gfxinfo framestats`, parsed as in section 3.23, and the tree from
  `uiautomator dump`, with no screenshot.

| Step | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| 1 | Install and start | TV | pass | Starts on Hosts. `logcat -b crash` is empty before and after the round. |
| 1 | Install and start | S22 | pass | `install -r` succeeded. The app was started at 07:00 for the steps below, and `logcat -b crash` is empty at the end. |
| 2 | Group moves, Aurora curtains, Standard, warm | TV | fail against Sprint 9 (see problem 1) | Median 80.8 ms (maximum 84.8) on the first warm run, then 65.1 (77.1) and 65.7 (74.1). Night round: 64 and 72. Sprint 9 range: 47 to 60 ms. |
| 2 | Group moves, Transparency Off | TV | pass | Medians 51.8, 49.9 and 54.1 ms over three runs, inside the Sprint 9 range. Run 1 read 10 of 12 moves, because the buffer overflowed at 30 fps. |
| 2 | Glass cost | TV | measured | About 12 to 15 ms per move (65 against 50 to 54 ms at the median). Layout (about 17 ms) and draw recording (about 15 ms) are the same in both modes. The difference is GPU time (about 25 ms against 17 ms) and swap-to-complete (about 13 ms against 7 ms). |
| 2 | Frames at rest, Hosts, Aurora curtains, Standard | TV | pass | Two windows of 4.5 s: 24.0 and 23.9 fps; mean interval 41.6 and 41.9 ms; p50 29.8 and 29.7 ms; p90 30.2 and 30.1 ms. |
| 3 | The options sheet over the window | TV | pass | Long-press OK on a host card opens Details and Forget. 0 frames in 8 s while it is open. Back closes it, the focus returns to the same card, and frames resume at 24.1 fps. |
| 1, 12 | High contrast on | TV | pass | The thicker outline, Transparency, Glass tint and Glass blur rows are disabled with "High contrast is on in Accessibility". The disabled rows still take D-pad focus. |
| 12 | High contrast off | TV | pass | The outline and Transparency are enabled again. The outline reads as its stored value, not checked. |
| 1, 12 | Transparency notes | TV | pass | Reduced: Glass tint and Glass blur are disabled with "Transparency is set to Reduced in Accessibility". Off: the same with "...set to Off...". The row summary reads "Reduced and Off override Glass tint and Glass blur." At Standard both rows are enabled with no note. |
| 10 | Stream 1 | TV | fail (procedure, see problem 3) | First video packet 10.2 s after OK. The stream ran about 3.5 min. Quit: `/cancel` answered 200 5.2 s after the confirmation, and the Library resumed at 5.5 s. "App quit." was not seen, because the read came 15 s late. |
| 10 | Stream 2 | TV | pass | OK at 06:50:10.5, first video packet 10.7 s later. Menu: Back, DOWN 14 times to Quit, OK, RIGHT, OK. Quit confirmed at 06:50:37.1; `/cancel` answered 200 at 06:50:42.9 (5.8 s); the Library was focused at 06:50:43.9 (6.7 s). "App quit." was seen once, 3.3 s after the Library came back, and not again in 30 s. Apps showed "Nothing running" after the stream. |
| 4, 11 | Settings sections | S22 | pass | Portrait, over USB, at 07:00 to 07:04. The list opens with every section collapsed: the nine headers that fit the window (Stream, Video, Input, Gamepad, On-screen controls, Audio, Advanced, Appearance and Accessibility) are listed in order, with nothing between them; Privacy and diagnostics and About are below them. A tap on the Stream header opens it (Resolution, Frame rate, Bitrate and Frame pacing appear), and a second tap closes it. The expanded or collapsed state is not visible in a uiautomator dump, so it stays covered by `CollapsibleSectionTest`. |
| 9 | Add host | S22 | pass | Over USB, in portrait, at 07:00 to 07:04. The editable field has focus when the screen opens, the "Address" label sits inside the field's bounds, and the keyboard is shown (`mInputShown=true`). Cancel returns to Hosts. |
| End | Settings set back | TV | pass | Read back as at the start: Background Aurora curtains, Glass tint 40 %, Glass blur 8 dp; Reduce motion Follow system, Transparency Standard, outline off, text 100 %, High contrast off, palette Off. |
| End | Home and sleep | TV | pass | The launcher showed on Home. `KEYCODE_SLEEP`; `mWakefulness=Asleep` at 06:57:42. |
| End | Home and lock | S22 | Home pass; lock not done | The phone was returned to its home screen. It was not locked, because the owner was using it. |

### Problems in the final re-check

#### 1. Moving between Settings groups is still slower with the glass (TV)

Warm, at Standard, the longest frame after a move has a median of about 65 ms and
a maximum of 74 to 77 ms. That is above the Sprint 9 range of 47 to 60 ms, and
it matches the night round. With Transparency Off the median is 50 to 54 ms,
inside the range, so the glass costs about 12 to 15 ms per move. The phase split
puts the cost in GPU and swap time; layout and drawing are the same in both
modes. There is no log excerpt, only frame data. The owner accepted this cost on
2026-10-21 (see the UAT subsection below).

The method is the one of problem 2 of section 15: after the warm-up, six DOWN and
six UP from Stream, 1.1 s apart, with the framestats read every 3 moves (every 2
at Transparency Off).

#### 2. The warm-up of step 2 is too short for a fresh install

After a fresh `install -r` and two walks of the groups, a move measured about
100 ms at the median. The figure settled near 65 ms only after about 12 walks
(about 200 moves). The app runs from the APK, so this is the JIT. Step 2 of
section 3.23 now asks for the longer warm-up.

#### 3. Stream 1 broke the procedure (TV)

The menu opens with the focus on "Back to stream", and Quit is the last row. One
DOWN reached "Keyboard", so the next OK opened the stream keyboard. Then:

- RIGHT and OK, at 06:45:21 and 06:45:22, went to the on-screen keyboard. One key
  may have reached the PC. Which key is not known, and the client logs nothing for
  it. The owner may want to check the PC desktop.
- Six `uiautomator dump` reads ran from 06:46:15 to 06:46:37 while the stream was
  still in front. That breaks the rule of section 15, Observations: no read or
  capture while a stream runs. Nothing was saved to disk.
- The stream ran about 3.5 min (first frame 06:44:54, stopped 06:48:22), over the
  one-minute limit of the smoke.

Stream 2 used the menu sequence of step 10 and kept within the rules. Step 10 now
says where Quit is.

#### 4. Quit timing and logs (TV)

Quit to the Library took 5.5 s in stream 1 and 6.7 s in stream 2, against about
17 s once in the night round. The 17 s did not repeat, and its cause is still not
known. Both quits log the following:

```text
E Borealis.UPSTREAM: Connection terminated: -1
W ActivityTaskManager: Duplicate finish request for r=ActivityRecord{... com.limelight.Game ...}
```

Stream 1 also logs `I Borealis.COMMONC: Control stream received unexpected disconnect event`
at the moment of the quit. Both streams log `I Borealis.COMMONC: No audio traffic was ever received from the host!`
when they stop. The night results do not say whether that line appeared then, so
compare the next round before treating it as new.

### Owner checks (UAT), 2026-10-21

The owner ran the user acceptance test (UAT) of Sprint 10 after the night round,
on 2026-10-21, on build `20861a28`, on the Google TV Streamer and the Galaxy S22.
The rows of the night round and of the smoke that the UAT covered are marked
"passed by the owner (UAT)" in the tables above. The owner's decisions are in
[ADR 0057](../adr/0057-glass-surfaces-and-the-accessibility-settings.md), amended
on 2026-10-21, and in the [roadmap](../roadmap.md#sprint-10-ux-and-accessibility).

| Check | Device | Result |
| --- | --- | --- |
| Glass on the seven background styles. The owner's comment: "Light mist is beautiful" | TV | pass |
| The halo, the rail footer and the options sheet | TV | pass |
| High contrast, including over a playing clip | TV | pass |
| Both colour-blind palettes, the Thicker focus outline and text at 130 % | TV | pass |
| Gamepad A on a Settings group, and the focus outline with the controller | TV | pass |
| Moving between Settings groups, which feels fine with the glass | TV | pass; the cost is accepted (trade-off 5 below) |
| Add host field, handheld group list, stream menu and keyboard, maximum system font and split screen | S22 | pass |
| TalkBack | S22 and TV | pass |
| About link opens the Downloader app, and Back does not leave it | TV | finding 1 |
| Forget, then the Hosts list does not update until the app restarts | TODO(verify): device not stated | finding 2 |
| Wrong PIN locks pairing for 5 minutes on 26.10.0-beta.1 | S22 | finding 3 |

The owner accepted the five trade-offs of Sprint 10 as they are:

1. The Add host field is a filled glass field with its own outline.
2. On a handheld, the Settings group entries are 48 dp, so the list scrolls. At
   800 × 480 dp, 6 of the 11 groups show.
3. The docked phone keyboard is 24 dp taller, and its keys stay under 48 dp.
4. Phone buttons stay 40 dp and menu rows 44 dp.
5. A move between Settings groups on the TV costs about 12 to 15 ms more with
   the glass: about 65 ms, against 50 to 54 ms with Transparency Off.

Findings:

1. **An About link on the Streamer.** The link opens the third-party Downloader
   app, and Back does not leave it (problem 3 of the device round above). The
   owner prefers that the TV shows the link inside Borealis, as a QR code or the
   URL in a dialog. This goes to Sprint 11.
2. **The Hosts list after Forget.** After Forget, the Hosts list does not update
   until the app is restarted. The owner wants a refresh button on Hosts, and a
   look at why the list does not update by itself. Schedule: after SecOps
   (Sprint 19), or post-MVP. The look at why moved to Sprint 15 on 2026-10-28, and the refresh button and
   the look moved to Sprint 17 later the same day. See the
   [roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes).
3. **A wrong PIN locks pairing for 5 minutes on LuminalShine 26.10.0-beta.1.**
   Seen live on the S22. It was checked in the host source at `e2662a44`, the
   commit of the beta tag. `src/nvhttp.cpp` there is the same as upstream `main`
   at `236aff9a`.
   - **What happens:** the client runs phases 1 to 3, detects the wrong PIN after
     phase 3 (`serverchallengeresp`), and stops, as every Moonlight client does.
     It then sends `/unpair`, which LuminalShine does not route, so it gets a 404.
   - **Evidence, client log:** `pairing ended state=PIN_WRONG`, then 409
     `IN_PROGRESS` on each retry.
   - **Evidence, host log:** the log ends at "Pairing PIN delivered; awaiting
     client proof" (`src/nvhttp.cpp:2499`).
   - **Effect:** every new phase 1 from the same client gets 409 `Pairing exchange
     already in progress` at once (`src/nvhttp.cpp:2227-2250`), until the session
     expires 5 minutes after its last update (`kPairingSessionTtl`,
     `src/nvhttp.cpp:918`). Restarting the app does not help; restarting
     LuminalShine clears it.
   - **What Borealis shows:** "the host holds another session (it expires after
     5 minutes)", with no restart.
   - **Decision:** the owner chose to leave Borealis as it is, and to fix the host
     in Sprint 19 (proposed), as a contribution to LuminalShine. Fix A and Fix C
     are in the [roadmap](../roadmap.md#sprint-19-secops). An independent review
     recommended against a `/unpair` cancel route. Option D, sending phase 4 with
     an invalid secret after a wrong PIN, is not chosen.
   - **Filed upstream on 2026-10-29** as
     [NortheBridge/luminalshine#216](https://github.com/NortheBridge/luminalshine/issues/216). The
     host-side table of the roadmap has the row.

## 16. Results: Sprint 11

This section holds the results of the Sprint 11 device round, which ran on
2026-10-22 from 05:16 to 07:20. The steps are those of
[section 3.24](#324-sprint-11-checks), numbered as in the table below. The round
ran over ADB on build `d5af7bfc`, on the Google TV Streamer only. The S22 was not on
ADB, so every S22 item is left for the owner. The paired host showed as Offline on
the TV, so the stream, the Online dot and the cover count did not run (P1). Every
visual verdict is `owner check`. The final checks of the phase ran at `fc6a64ae`,
after the round; see [Final checks](#final-checks).

### Setup

- Build: `app-debug.apk` from `d5af7bfc`, the phase head at the time. The About pane
  on the TV shows `0.0.0-dev (commit d5af7bfc89a5)`. The package is
  `io.github.magalz.borealis.debug`, and `adb install -r` on the TV at 05:17:51
  returned `Success`.
- Host: LuminalShine 26.10.0-beta.1, as the round brief says. The host process ran
  on the PC. The app does not show that string.
- Devices:
  - the Google TV Streamer, Android 14 (API 34), 1920 x 1080 at 320 dpi, on ADB for
    the whole round;
  - the Samsung Galaxy S22 (SM-S901E), API 36 per the brief, not on ADB. Its connects
    were refused at 05:17 and at 07:17. It was not installed, its settings were not
    changed and it was not locked by the round.
- Hosts on the TV: the paired host card reads Offline, so the app shows no version for
  it. The same PC shows as a second card, "Found on this network / Not paired". Its
  Host details read `Host software: Sunshine-compatible, version 7.1.431.-1`,
  `Status: Online`, `Paired: No` and `Ports: HTTP 47989, HTTPS 47984`.
- Start values on the TV, restored at the end and read back from the panes:
  - Appearance: font IBM Plex Sans; accent Violet; background Aurora curtains at
    100 %; card density Comfortable; glass tint 40 %; glass blur 8 dp.
  - Accessibility: Reduce motion Follow system; Transparency Standard; thicker focus
    outline off; text size 100 %; text spacing Normal; High contrast off;
    colour-blind palette off.
- Warm-up: every group and pane of Settings was walked twice before anything was
  measured.
- How the screen was read:
  - `uiautomator dump`, parsed to text, bounds and state. Compose gives the full text,
    not the text as drawn, so the "ends in ..." check only catches literal ellipses.
    The round therefore also took screenshots of the panes and of the host cards for
    each font and spacing. They are kept outside the repository.
  - Frame times from `dumpsys gfxinfo <package> framestats`, with 120 frames per
    window, the most that `framestats` keeps. On a 60 Hz output the intervals alternate
    between 33.3 and 50 ms, so the table gives the mean interval where the median would
    flip.

### Numbering

The round numbered its own rows 1 to 12. Those numbers do not match section 3.24, so
the table below uses the numbers of section 3.24:

- round 2 (text size) is step 1; round 3 (fonts) is step 2; round 5 (background
  intensity) is step 5; round 6 (text spacing) is step 8; round 7 (card density) is
  step 9; round 8 (About on a TV) is step 6; round 12 (Online dot) is step 4;
- round 4 (accent colour) is step 3, except for the segmented control and the
  snackbar, which are in round 9 (stream chrome) and which need a stream;
- round 1 (install and start), round 10 (frame time) and round 11 (the icon) have no
  step in section 3.24, so the table shows them as `-`;
- section 3.24 step 7 (the Sprint 10 follow-ups) was not run in the round, and step 10
  (sleep) is the end state of the round.

### Results

One row per item, with the step of [section 3.24](#324-sprint-11-checks) that it
belongs to.

| Step | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| - | Install and start | TV | pass | Cold start 5226 ms (`am start -W`). `logcat -b crash` is empty after the start and at the end of the round (0 lines). |
| - | Install and start | S22 | not run | Not on ADB. The connects were refused at 05:17 and 07:17. |
| 1 | Body text size | TV | pass (bounds); look owner check | All 10 groups and their panes were walked: 0 text nodes outside their parent and 0 overlaps. Body text nodes are 42 px tall at 320 dpi, the 16 sp line box (15 sp would give 39 px). Secondary values are 38 px (14.5 sp). The 13 sp smallest text was not measured. Input, Gamepad, Appearance and Accessibility scroll with the focus. The 10 groups fit with no scrolling. The Stream focus outline is not clipped at the top (screenshot). |
| 1 | Handheld text sizes | S22 | not run | Not on ADB. Owner check, in landscape with a pad. |
| 2 | Font choice | TV | pass (bounds); look owner check | The picker lists 7 fonts, each with a purpose line: IBM Plex Sans, Atkinson Hyperlegible Next, Luciole, Lexend, Andika, B612 and System font. For each font: Hosts 5 of 5 focus targets reached, Settings 10 of 10 groups, Appearance 7 rows, About 4 rows; 0 text nodes outside their parent, 0 overlaps. Nothing is cut in the screenshots. The only text that ends in "..." is the "Checking..." status label, which is not a truncation. See O1 for Luciole. |
| 2 | Licences of the fonts | TV | pass | The round recorded the OFL texts for IBM Plex, Atkinson Hyperlegible Next and Mono, Lexend, Andika, and B612 and B612 Mono, and the CC BY 4.0 credit of Luciole. The NOTICE file is not a device check: the phase review at `d5af7bfc` confirmed that it credits every bundled font. |
| 2 | Monospaced codes font | TV | not run | Not in the round's recorded checks. The look is an owner check: PIN, addresses, chips, the performance overlay and the adb command. |
| 2 | Font choice | S22 | not run | Not on ADB. |
| 3 | Accent colour, rail and font picker | TV | pass; the white bar is an owner check | Violet, Teal and White each give a clear selection. The rail's Settings item and the selected group carry the accent tint. In the font picker the selected row has an accent fill, its name in the accent colour and a check mark, and stays distinct from the focused row. With White, a white bar marks the selected rail item and the selected group (screenshot). The background aurora stays violet with Teal and White. |
| 3 | Segmented control and snackbar | TV | not run | The only segmented control is in the in-game menu, which needs a stream. A stream needs a paired online host, which is P1. The snackbar was not raised: no trigger was available without a side effect. |
| 3 | Accent colour | S22 | not run | Not on ADB. |
| 4 | Online dot shadow | TV | not run | No paired host is online on the TV (P1). |
| 4 | Online dot shadow | S22 | not run | Not on ADB. |
| 5 | Background intensity, brightness | TV | pass | Mean luma of the background beside the panes, with the 99th percentile in brackets, at 100, 75, 50 and 25 %. Aurora curtains: 17.6 (36), 17.0 (31), 16.8 (26), 16.3 (21). Northern lights clip: 20.9 (76), 19.8 (64), 18.0 (47), 16.9 (30). The clip kept playing: 120 frames in each 5 s window at every step. With High contrast on, over the clip: 16.7 (25) at all four steps, so the steps change nothing. |
| 5 | Readability at 25 % | TV | owner check | The round kept screenshots of the glass panels at 100 % over the clip and at 25 %. The readability verdict is the owner's. |
| 5 | Background intensity | S22 | not run | Not on ADB. |
| 6 | About: Source code and Privacy policy | TV | pass | Each opens a dialog with the title, a QR code, "Scan with your phone to open this link.", the URL and Close, with the focus on Close (screenshot). Back and Close both return the focus to the link. `topResumedActivity` stays Borealis's LibraryActivity, so no other app came to the front. Open-source licences opens an in-app screen, and Back returns to its link. |
| 6 | QR code size and quiet zone | TV | owner check | Visual. The round did not judge the code at a distance. |
| 6 | QR code scanned with the S22 camera | S22 | not run | Not on ADB, and the scan needs the owner's phone. |
| 7 | Sprint 10 follow-ups (rail footer) | TV | not run | Not in the round's steps. Section 3.23, step 6, covers the footer. |
| 8 | Text spacing, Wide and Wider | TV | pass (bounds); look owner check | B612 at Wide and at Wider, then Andika at Wider: Hosts 5 of 5, Settings 10 of 10, Appearance 7, About 4, with 0 problems. The gaps between words are clearly wider than the gaps between letters (crops of Source code and Open-source licences). At Wider, "Privacy and diagnostics" wraps to two lines. With Andika and Wider the group list no longer fits: it scrolls with the focus, and every group stays reachable. See P2 for Wider with Compact or Dense. |
| 8 | Value rows, slider values and text fields at Wider | TV | not run | Not in the round's recorded checks. |
| 8 | Stream keyboard, performance overlay and narrow phone at Wider | S22 | not run | Not on ADB. |
| 8 | Text spacing | S22 | not run | Not on ADB. |
| 9 | Card density, host cards | TV | pass (widths and padding); look owner check | Host card width: Comfortable 432 px and Compact 318 px, with a 24 px gap, so 3 and then 4 columns. Dense also gives 4. Dense card padding is 24 px (12 dp), against 36 px (18 dp) at Compact. The grid starts at the same place in both (left 508, top 296). The focus outline is not clipped on either card at Dense (screenshot). |
| 9 | Covers per row | TV | not run | No paired host is online (P1), so the TV shows no app list. Expected from section 3.24: 3 hosts and 5 apps at Comfortable, 4 hosts and 6 apps at Compact and Dense. |
| 9 | Dense cover size, row heights and focus kept on a density change | TV | not run | Not in the round's recorded checks. |
| 9 | Card density | S22 | not run | Not on ADB. The Running badge at the largest text in Dense is an owner check. |
| 10 | TV asleep at the end | TV | pass | The TV is on Home and asleep at 07:17 (`mWakefulness=Asleep`). |
| - | Frame time, default look | TV | pass | Two 8 s windows of 120 frames each. Hosts p50 29.5 / 29.5 ms, p90 30.1 / 29.9 ms; Settings p50 34.5 / 34.5 ms, p90 34.8 / 34.9 ms. With Andika, Wider and Dense: Hosts p50 29.3 / 29.4 ms, p90 29.7 / 29.8 ms; Settings p50 34.3 / 34.4 ms, p90 34.6 / 34.7 ms. Mean interval 41.3 to 41.7 ms (24 fps). The Sprint 10 references are 34.8 ms (Hosts) and 37.0 ms (Settings) at p50; both are lower now. |
| - | The round icon | TV | owner check | "Borealis Debug" shows as a round icon in "Your apps": a deep violet sky with stars, two aurora bands and a dark mountain line. The upper band is teal (sampled #4e908e, hue about 178 degrees, so not green) and the lower band is violet (screenshot). The home screen shows no banner, only the round icon. |

The stream steps (the in-game menu of step 3 and the stream checks in the owner
items), the Online dot on the TV (step 4), the covers (step 9) and every S22 item
were not run in the round. Each of them is an owner item below, or waits for the
host to be fixed (P1).

### Problems found

#### P1. TV: the paired host shows Offline while the host runs

This blocks the Online dot (step 4), the covers (step 9) and the stream menu (step 3).
It is a finding of the round, not a check of section 3.24.

- What: the paired host card on the TV stays Offline, and its polls fail every time.
  The same PC shows as a separate card, "Found on this network / Not paired", which
  the app reports as Online.
- Details:
  - The Host details of the paired card list its stored addresses, one of them an IPv6
    address on port 65050.
  - The host process listens on TCP 47984, 47989, 47990 and 48010. Its
    `sunshine.conf` sets no port and no name.
  - The discovered card reads "Paired: No" and "Ports: HTTP 47989, HTTPS 47984".
  - So the pairing record on the TV no longer matches the host as it runs now. A
    port or identity change on the host since pairing, or the 26.10.0-beta.1 update,
    would explain it. The round did not check further, because that would mean
    changing pairing or host settings.
- Steps to reproduce: wake the TV, open Borealis and look at Hosts. Open the menu on
  each card (Menu key), then Details.
- Logcat (masked; `Borealis.UPSTREAM`, `logger=com.limelight.LimeLog`):

  ```text
  I Borealis.UPSTREAM: Starting parallel poll for <host> (<ip>, null, null, [<ipv6>]:65050)
  I Borealis.UPSTREAM: Parallel poll for <host> returned address: null
  W Borealis.UPSTREAM: <host> is offline (try 2)
  I Borealis.UPSTREAM: Starting parallel poll for <host> (<ip>, null, null, [<ipv6>]:47989)
  I Borealis.UPSTREAM: Parallel poll for <host> returned address: <ip>
  ```

  The first three lines are the paired card; the last two are the discovered card.
- Owner: check the host and its paired clients in the LuminalShine web UI, and pair
  the TV again from the "Not paired" card if needed. The expected result is one card,
  Online.

#### P2. TV: with Wider at Compact or Dense, words on the host cards break in the middle

- What: at Compact and at Dense with Wider text spacing, the second card's host name
  breaks inside a word. That name is 14 characters with one hyphen.
  - With Andika and Wider at Compact, the IPv4 address also wraps before its last
    digit, and the "HEVC 10-bit" chip wraps to two lines inside its pill.
  - Nothing is cut, and every line stays visible, but a split address reads wrong.
  - Not seen with IBM Plex at Normal and Compact, nor with B612 at Wider and
    Comfortable. Seen with IBM Plex at Wider and Compact (name only), and with Andika
    at Wider and Dense (name only).
- Steps to reproduce: Settings, Accessibility, Text spacing, Wider. Then Appearance,
  Card density, Compact (or Dense). Open Hosts. Optionally set Appearance, Font, Andika.
- Logcat: none. It is a layout effect, and nothing is logged.
- Verdict: the owner's. It may be the accepted cost of Wider in a 4-column card.
- Status at `fc6a64ae`: not re-run (see Final checks).

### Observations

These are not counted as problems.

- O1. Luciole draws tight lines. In Luciole the text lines are 28 to 31 px tall, against
  42 px in IBM Plex at the same size. Two-line descriptions in the panes sit close
  together. Nothing overlaps or is cut. The owner judges this at 3 m (section 3.24,
  step 2).

### Notes on the round

These are not app problems.

- At about 06:00 the TV went to sleep through HDMI (CEC, `mLastSleepReason=hdmi`). The
  round woke it with `KEYCODE_WAKEUP`, and the app process stayed alive.
- Between 06:42 and 06:51 Back presses on the Hosts screen closed Borealis, and the
  home screen then started the ambient screensaver. The round relaunched Borealis and
  left Hosts through the rail from then on. The two density settings applied in that
  time were set again and measured again.

### Owner items

The owner ran a 22-step script of the round, which is not in the repository. These
items are the ones the round did not run, with the step of section 3.24 they match.

- Host (P1): check the host and pair the TV again if needed, so that one card shows
  Online. The stream and Online dot items below depend on it.
- TV, fonts at 3 m with Wider (steps 2 and 8): all 7 fonts, and the Luciole line
  spacing (O1).
- TV, TalkBack on the font picker (not in section 3.24): the owner turns TalkBack on
  and off, and each font reads its name and purpose line once.
- TV, stream with an online host (not in section 3.24): the "Starting" screen in B612
  with Wider; then the in-game menu and Quit, which must end the host app and leave
  nothing running on the PC. Keep the stream under one minute.
- TV, the in-game menu with each accent (step 3): the segmented control with Violet,
  Teal and White, and a snackbar if one is easy to raise.
- TV, the Online dot shadow with High contrast on and off (step 4).
- TV, the covers per row at each density (step 9): 5 apps at Comfortable, 6 at Compact
  and Dense.
- TV, the verdict on P2 (steps 8 and 9).
- TV, the round icon: the upper band is teal, not green (no step in section 3.24).
- S22, steps 1 to 9 of section 3.24 in portrait, over USB or wireless ADB as the owner
  chooses. The owner script gives these portrait counts: 1 host card and 3 covers per
  row at Comfortable, then 2 and 4 at Compact and Dense. These are the values of
  `hostGridColumns` and `appGridColumns` for a phone narrower than 600 dp.
- S22, the Online dot and the Running badge at 4 columns (steps 4 and 9).
- S22, TalkBack on the font picker (not in section 3.24).
- S22 and TV, the QR codes of the About dialog, scanned with the S22 camera (step 6).
- S22, the system font at its largest size with Wider in Borealis, on Hosts, Settings
  and About (not in section 3.24; the owner checks it).
- Both devices, at the end: set Borealis back to the start values listed in Setup,
  press Home, put the TV to sleep (step 10), and lock the S22.

### Final checks

- The final checks of the phase ran at `fc6a64ae`. The build changed after the round
  at `d5af7bfc` only by the review fixes:
  - `09325b4d5` keeps the ink of a host card off its border at Wide and Wider, by
    keeping room at the end of the card's text (`HostCard.kt`, Wide and Wider only),
    with `6dee8f401` as its test;
  - `d1c51da30` and `d4764781d` correct KDocs and documentation.
- The host card change was not measured on a device. The TV host-card checks at Wide
  and Wider (steps 8 and 9) were taken at `d5af7bfc`. They are repeated with the
  owner's check on the final build.
- The change keeps the ink off the border. It does not change how a word breaks, so
  P2 is not fixed. It waits for the owner's decision.
- The results of the final checks at `fc6a64ae`, on Windows:
  - the Android gate (`spotlessCheck detekt lint testDebugUnitTest :build-logic:test
    assembleDebug licensee koverXmlReportBorealis`): BUILD SUCCESSFUL;
  - the four-module Roborazzi verify: BUILD SUCCESSFUL;
  - `python -I -m unittest discover -s design/accessibility`: 327 tests OK;
  - markdownlint with the CI globs: 0 issues in 124 files.

### Part 2, morning of 2026-10-22, build `257357fb`

This part ran after part 1 on the same day, on the TV and the S22, on build
`257357fb`. The owner's UAT of that build followed it, and its decisions are in the
next subsection. Part 3 (build `29b40741`) and the owner's final UAT come after that.
The labels P1, P2 and O1 to O4 keep the numbering of part 1, so P1 here is the
update of part 1's P1.

#### Setup

- Build: `257357fb`, `app-debug.apk` (SHA-256 starts `723b4e75cdbf31a8`), package
  `io.github.magalz.borealis.debug`, versionName `0.0.0-dev`, versionCode 1. About on the
  S22 reads `0.0.0-dev (commit 257357fb0a4b)`.
- Install with `adb install -r`, both `Success`: TV 07:59:41 to 07:59:49, S22 07:59:49
  to 07:59:53.
- Devices:
  - the Google TV Streamer, API 34, 1920 x 1080 at 320 dpi, over wireless debugging;
  - the Samsung Galaxy S22 (SM-S901E), API 36, 1080 x 2340 at 480 dpi, over USB as
    `<serial-s22>`, in portrait (`ROTATION_0`) for every action.
- S22 lock: the phone dozed after the install and showed its lock screen. The keyguard
  is secure, but the trust agent kept the device unlocked. The round ran
  `wm dismiss-keyguard`, which opened it with no PIN, pattern or biometric. Nothing was
  typed.
- Host state, as the app shows it, the same on both devices:
  - the paired host is Online in one card, with "Paired: Yes" and
    `Host software: Sunshine-compatible, version 7.1.431.-1` (the app does not show the
    26.10.0-beta.1 string);
  - a second card is the old pairing record, Offline or "Checking…" (P1).
- Start values, the same on both devices, restored at the end and read back from the
  panes:
  - Appearance: font IBM Plex Sans; accent Violet; background Aurora curtains at 100 %;
    card density Comfortable; glass tint 40 %; glass blur 8 dp;
  - Accessibility: Reduce motion Follow system; Transparency Standard; thicker focus
    outline off; text size 100 %; text spacing Normal; High contrast off; colour-blind
    palette off.
- Warm-up: the TV walked every Settings group and pane twice by keys. The S22 read the
  Appearance, Accessibility and About sections in every pass. No frame time was measured.
- Method notes:
  - Compose gives uiautomator the full text, so the screenshots were checked for "…" and
    for cut text. Every screenshot was deleted after it was viewed.
  - Logcat from both streams is kept masked, and a check found no host name, IPv4, IPv6
    or MAC address in it.
- The step numbers in the table are the round's own. They are not the numbers of
  [section 3.24](#324-sprint-11-checks).

#### Results

| Step | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| 1 | Install and start | TV | pass | Cold start 5503 ms (`am start -W`). `logcat -b crash` is empty at the start and at the end. No `FATAL EXCEPTION` or ANR for the package since 07:59. |
| 2 | Host state (P1) | TV and S22 | pass, with a leftover | The paired host is Online in one card. The old pairing record is a second card, Offline. Nothing was re-paired or forgotten. |
| 3 | Stream chrome, B612 and Wider | TV | pass for the text; look owner check; stream too long (D1) | One dump of the Starting screen at 08:30:06, before the first frame at 08:30:14.9: "Starting Desktop", the four steps, the 15 s note and Cancel. At Wider with B612, "Preparing the display" is 436 px wide and "Waiting for the first frame" 576 px, and both fit. At Normal the same texts are about 300 and 370 px. In-game menu, then Quit and its confirmation: `/cancel` answered `cancel=1`, the Library came back at 08:31:18.9 and Apps read "Nothing running". Font and spacing were set back afterwards. |
| 4 | Segmented control, each accent | TV | pass for the menu and Quit; look owner check | Teal (stream A) and White (stream B): the menu opened, Quit and its confirmation worked, and `/cancel` answered `cancel=1` both times. Both devices then read "Nothing running". No capture was taken. |
| 5 | Online dot | TV | owner check (described) | The dot is 20 px (10 dp). The shadow takes the glass from about 22 luma to 17 at the dot's edge, and the glass level returns about 8 px (4 dp) out: a thin, faint dark ring. With High contrast on, the ring is flat, as designed. High contrast was set back to Off. |
| 6 | P2 on this build | TV | still present; verdict owner | IBM Plex at Wider: the name breaks inside a word after 10 characters at Compact and after 11 at Dense. Andika at Wider and Compact: the name breaks after 9 characters, the IPv4 address wraps before its last digit, and the "HEVC 10-bit" chip takes two lines. No ink comes near the card border; the text ends 28 to 41 px from the card's edge. The fix of `09325b4d5` holds. |
| 7 | Covers per row | TV | pass | Comfortable: covers 250 px with a 24 px gap, 5 per row. Compact and Dense: 204 px, 6 per row. The host has two apps, so the right edge of a row was not tested. The focus outline is not clipped at any density. "Steam Big Picture" shows as "Steam Big P…" at Compact and Dense (known limitation). |
| 8 | Install and start | S22 | pass | Cold start 1144 ms (LAUNCHER intent). `logcat -b crash` is empty at the start and at the end. |
| 9 | Fonts | S22 | pass | All 7 fonts. For each: Appearance 7 rows, Accessibility 7 rows and the Privacy link, About 4 rows, Hosts 2 cards with Add host and Settings. 0 text outside its parent and 0 overlaps. Nothing is cut; only "Checking…" ends in "…". "Atkinson Hyperlegible Next" wraps to two lines as a value. Luciole draws tight lines (O1). See O2. |
| 10 | Accent, font picker | S22 | pass for the picker row; White bar not run | The selected row of the font picker shows its accent fill, name and check mark for Teal, Violet and White. The White bar is drawn only on the rail, the two-pane Settings groups and the segmented controls. In portrait none of them shows outside a stream, so the bar was not checked. |
| 11 | Text spacing | S22 | pass | Normal, Wide and Wider on Hosts, Settings and About: 0 problems, and every row was reached. Word gaps are clearly wider than letter gaps at Wide and Wider. Nothing is cut. At Wider, the Text size description ends close to its "100 %" value. |
| 12 | Card density, portrait | S22 | pass | Host cards: 1 per row at Comfortable (984 px); 2 per row at Compact and Dense (474 px, gap 36). Covers: 3 per row at Comfortable (304 px); 4 per row at Compact and Dense (219 px, 73 dp). Text inset of a card: 42 px at Comfortable and Compact, 30 px at Dense. The two cards of a row differ in height (229 and 351 px at Compact), see O4. |
| 13 | Running badge at 4 columns | S22 | pass for the badge; the "running" state is not in the dump | On the host's Apps at Compact, the S22 header reads "Desktop running" while the TV streams. A capture of the Desktop cover shows the dot in its ring in the bottom-start corner, uncut. The state description "Running" is not exported by uiautomator, so TalkBack has to confirm it. TV stream B: started 09:16:40, first frame 09:16:52, Quit sent 09:17:12, Library back 09:17:20. |
| 14 | Online dot | S22 | owner check (described) | The dot is 30 px (10 dp). The shadow takes the glass from about 30 luma to 18 or 19 at the dot's edge, and the glass level returns about 15 px (5 dp) out. It is clearly more visible than on the TV. |
| End | Settings and state | Both | pass | Settings restored and read back. Home on both. TV `mWakefulness=Asleep` at 09:22. S22 locked (`KEYCODE_SLEEP`, `Dozing`, `isKeyguardShowing=true`). |

#### Problems found

##### P1 (update). The host is Online, but the old pairing record stays as a second card

- What: both devices list two cards for the PC. The current pairing is Online. The record
  from before the host changed has another, shorter name and the same IPv4 address. It
  polls a stored IPv6 address on port 65050 and stays Offline or "Checking…".
- Effect: a dead card stays on Hosts. Its menu has Forget.
- Steps to reproduce: open Hosts, then each card's menu (Menu key on the TV), then
  Details.
- Logcat (masked; `Borealis.UPSTREAM`):

  ```text
  I Borealis.UPSTREAM: Starting parallel poll for <host> (<ip>, null, null, [<ip6>]:65050)
  I Borealis.UPSTREAM: Parallel poll for <host> returned address: null
  W Borealis.UPSTREAM: <host> is offline (try 1)
  ```

- Owner: decide whether to Forget the old card on each device. The round did not do it,
  because Forget removes pairing data. Whether it was done later is not recorded.

##### P2. With Wider at Compact or Dense, host names still break inside a word (`257357fb`)

- What:
  - IBM Plex at Wider: at Compact the name breaks after 10 of its 14 characters, and at
    Dense after 11. It never breaks at its hyphen.
  - Andika at Wider and Compact: the name breaks after 9 characters, the IPv4 address
    wraps before its last digit, and the "HEVC 10-bit" chip takes two lines.
  - No ink comes near the card border.
- Steps to reproduce: Settings, Accessibility, Text spacing, Wider. Then Appearance, Card
  density, Compact (or Dense). Open Hosts. Optionally, Appearance, Font, Andika.
- Logcat: none. It is a layout effect.
- Verdict: the owner's. The decision is in the UAT below. Part 3 fixed it on the offline
  cards at `29b40741` (its P2).

##### D1. Round deviation: stream A ran about 76 s, over the one-minute limit

- The driver waited for the first-frame line with a `logcat -T` time filter that was
  quoted wrongly. Every poll failed, so it waited through 40 polls before it opened the
  menu.
- Timeline: the stream started at 08:30:03, the first frame came at 08:30:14.9, Quit was
  sent at 08:31:12 and the Library was back at 08:31:18.9. That is about 57 s of video.
- The driver was fixed before stream B, which took 40 s.
- Both streams ended with the in-game menu's Quit. The host answered `cancel=1` both
  times, and nothing was left running.

#### Observations

These are not counted as problems.

- O1 (part 1, also on the S22). Luciole draws tight lines. Its two-line descriptions in
  Settings nearly touch the row title above them. Nothing overlaps in the bounds, and
  nothing is cut.
- O2. On the S22, choosing a font collapses the other open Settings sections
  (Accessibility and About), and only Appearance stays open. The UAT below records that
  it was not reproduced, and a guard test was added.
- O3. After Quit, the stream screen stays up about 6 to 7 s before the Library returns.
  The host ends the stream at once (logged as "Connection terminated: -1"), but it answers
  `/cancel` about 6.5 s later. The app holds the Quitting phase until that answer, as its
  code intends. The owner's later UAT raised no issue with it.
- O4. The S22's host cards in one row had different heights at Compact and Dense. The
  rule that the cards of a row share a height covered the TV only. The UAT below extends
  it to every form factor.

#### Notes on the round

- The screenshots taken for P2 and for the look passes show host names and addresses.
  They were deleted after they were viewed, and none is kept in the repository.
- My first TV dump printed the old card's name raw, because its status "Checking…" was not
  yet recognised by the masker. The masker was fixed at once. No output of it is in a file.
- Old dump files from earlier rounds remain on the devices and were left untouched. They
  may hold host names. This round's own dumps were removed after each read.
- End state: both devices on Home. The TV is asleep, and the S22 is locked. The Borealis
  settings are back at the start values on both.

### Owner UAT of build `257357fb`, 2026-10-22

The owner ran the user acceptance test (UAT) of build `257357fb` on the TV and the S22
after part 2. The decisions below came from it. Each was built and merged before part 3.
They are recorded in [ADR 0058](../adr/0058-appearance-and-reading-options.md).

1. The accent adapts to the colour-blind palettes. Violet becomes a pale rose under
   Red-green and a lighter violet under Blue-yellow. White's soft accent gets a trace of
   cyan under Blue-yellow. Teal does not change.
2. With Wider, Compact and Dense keep the Comfortable columns (P2).
3. The host cards of a row share the tallest height on every form factor (O4).
4. The TV's Online shadow is black and a little wider.
5. Key captions at Wider draw at Wide.
6. Wider is drawn as Wide from a combined font scale of 2.0, with a dialog. Layout fixes on
   Pairing (TV), the rail footer and the Audit row came first.
7. The keyboard chip threshold stays at a quarter.
8. O2 was not reproduced, in Robolectric or on the S22. A guard test was added.

### Part 3, evening of 2026-10-22, build `29b40741`

This part ran after the UAT above, on the phase head `29b40741`. The host showed Offline on
both devices for the whole part, while the host PC was on a Wi-Fi network with the Windows
"Public" profile (P3). No stream was started, as the round's brief asked, so the stream and
covers checks that need an online host were not run here.

#### Setup

- Build: `29b40741`, the phase head, `app-debug.apk` (SHA-256 starts `075b7a28a324f4fe`),
  package `io.github.magalz.borealis.debug`, versionName `0.0.0-dev`, versionCode 1.
  Nothing was built for the round.
- Install with `adb install -r`, both `Success`: TV 21:51:55 to 21:52:05; S22 22:38:18 to
  22:38:24. The S22 was not touched before 22:37.
- Devices:
  - the Google TV Streamer, API 34, 1920 x 1080 at 320 dpi, over wireless debugging, system
    `font_scale` 1.0;
  - the Samsung Galaxy S22 (SM-S901E), API 36, 1080 x 2340 at 480 dpi, over USB as
    `<serial-s22>`, system `font_scale` 0.8, in portrait (`ROTATION_0`). The scripts
    checked the rotation and the focused window before every tap, key press and capture,
    and refused to act when Borealis was not focused.
- S22 lock: at 22:37 the phone was awake on its launcher with no keyguard showing. Nothing
  was dismissed and nothing was typed.
- Start values on the TV, read from the panes at 21:53:
  - Appearance: font IBM Plex Sans; accent Teal; background Aurora curtains at 100 %;
    card density Dense; glass tint 40 %; glass blur 8 dp;
  - Accessibility: Reduce motion Follow system; Transparency Standard; thicker focus outline
    off (its own value, which the row shows as on while High contrast is on); text size
    100 %; text spacing Normal; High contrast on; colour-blind palette off.
- Start values on the S22, read at 22:39:
  - Appearance: font System font; accent Violet; background Aurora curtains at 100 %; card
    density Comfortable; glass tint 40 %; glass blur 8 dp;
  - Accessibility: Reduce motion Follow system; Transparency Standard; thicker focus outline
    on; text size 100 %; text spacing Normal; High contrast off; colour-blind palette off.
- Warm-up: on the TV, every Settings group and pane was walked twice by keys (22:01 to
  22:06), and the values were read back unchanged. On the S22, Appearance and Accessibility
  were read in full before the checks. No frame time was measured.
- Method notes:
  - Columns come from the bounds: (right edge minus the left of the first card, plus the
    gap) divided by (card width plus gap). On the TV the right edge is that of the "2 hosts"
    label, at 1852 px.
  - Colours are sampled from `screencap` images: the colour of the strongest ink in the
    label's box, and the near-white column of the White bar. Every full screenshot was
    deleted after it was viewed. The six kept images show no host name and no address.
  - High contrast was set Off on the TV for check 5, because it was On at the start.

#### Results

| Step | Item | Device | Result | Evidence and notes |
| --- | --- | --- | --- | --- |
| 1 | Install and start | TV | pass | Cold start 5115 ms (`am start -W`, LEANBACK_LAUNCHER). `logcat -b crash` is empty at the start and at 22:37:14. No `FATAL EXCEPTION` or ANR for the package. |
| 2 | Columns follow Wider, Hosts | TV | pass | Host cards: Normal and Dense 318 px, gap 24, so 4 per row. Normal and Compact 318 px, 4 per row. Wider and Compact 432 px, 3 per row. Wider and Dense 432 px, 3 per row. Andika, Wider and Compact 432 px, 3 per row. The grid starts at 508 px in every case, and the cards of a row have the same height. |
| 2 | Columns follow Wider, Apps | TV | not run (P3) | The covers need the Apps of an online host. The host was still Offline at 23:43. |
| 3 | P2 again | TV | pass for names and addresses; codec chip not run (P3) | IBM Plex at Wider, Compact and Dense, and Andika at Wider and Compact: each name and each address is on one line, and the longer name ends 52 to 87 px from the card's right edge. No word breaks in the screenshots. An offline card draws no codec chips, so the chip was not checked. |
| 4 | Online dot on a TV | TV | not run (P3) | No card was Online and no Apps title could be opened, from 21:52 to 22:37 and again at 23:43. |
| 5 | Accents under the palettes | TV | pass against the tokens; look owner check (O5) | Rail item, group and font picker row. Violet under Red-green and Blue-yellow, White under Blue-yellow, and Teal under all three palettes. In each case the three labels have the same ink. The values are in O5 and match `AccentPaletteVariantsTest`. Crops are kept outside the repository. |
| 6 | No limit dialog at the TV's sizes | TV | pass | `font_scale` 1.0. Text spacing Wider, then Text size 130 %: no dialog. Then Wide and Wider again at 130 %: no dialog. The focused window stayed `LibraryActivity`, no text with "limit" or "drawn as" appeared, and the Text spacing row reads "Wider" with no note. Text size was set back to 100 %. |
| 7 | Equal heights | S22 | pass; weak evidence | Compact: 2 cards per row (474 px, gap 36), heights 217 and 217 px. Dense: 2 per row, heights 193 and 193 px. Both cards were offline with the same one-line texts, so the rule was not tested with uneven content here. At Compact with Wider and 130 %, the S22 shows 1 card per row (984 px), heights 252 and 252 px, so the Wider fallback to the Comfortable columns applies on the phone too. |
| 8 | Accents under the palettes | S22 | pass against the tokens (O5) | Font picker, selected row ("System font"): Violet under Red-green, Violet under Blue-yellow, White under Blue-yellow, Teal under Blue-yellow, Red-green and Off, and Violet with no palette. The values are the same as on the TV. |
| 9 | No limit dialog at the S22's sizes | S22 | pass | `font_scale` 0.8. Text spacing Wider, then Text size 130 %: no dialog. Then Wide and Wider again at 130 %: no dialog. The focused window stayed `LibraryActivity`, with no "limit" or "drawn as" text, and the Text spacing row reads "Wider" with no note. |
| End | Settings and state | S22 | pass | Settings read back at 22:54, all at the start values. `logcat -b crash` is empty, with no `FATAL EXCEPTION` or ANR for the package. Home, then `KEYCODE_SLEEP`: `mWakefulness=Dozing` and `isKeyguardShowing=true` (22:55). |
| End | Settings and state | TV | pass | Settings set back and read back from the panes at 23:49, all at the start values. `logcat -b crash` is empty, and no `FATAL EXCEPTION` or ANR for the package. Home, then `KEYCODE_SLEEP`: `mWakefulness=Asleep` at 23:49:30. |

#### Problems found

##### P3. Both host cards are Offline on both devices, caused by the PC's firewall profile

- What: from 21:52 to 22:55 on the S22 and the TV, and again on the TV at 23:43, both cards
  on Hosts showed "Checking…" and then "Offline".
  - The first card is the old pairing record of part 2 (P1). It still polls a stored IPv6
    address on port 65050.
  - The second card is the current pairing. It was Online on both devices in part 2. Its
    Details now read "Status: Offline" and still list its other addresses and a MAC address
    for wake.
- What the round checked, read only: the host process ran on the PC and listened on TCP
  47984, 47989, 47990 and 48010. From the TV, a TCP connection to port 47989 opened, and a
  plain `GET /serverinfo` answered `HTTP/1.1 200 OK`. The host also answered a ping from
  the TV. The paired card's poll still returned no address.
- The round's own guess was a failure of the HTTPS poll with the client certificate, or a
  changed host certificate. That guess was not the cause.
- Cause, found from the host log, the TV's logcat, the Windows firewall rules and the network profile log: the host PC had moved to a Wi-Fi network with the Windows
  "Public" profile. On that profile, the PC's existing firewall rules that block the host's
  web UI from the Internet also blocked TCP 47984 from the local network. So the clients
  showed the host Offline, and pairing stopped at the HTTPS `pairchallenge` step. This is
  the case that [section 1.3](#13-host), step 4 describes.
- Fix, by the owner: the PC was moved back to a Private network. TCP 47984 and 47989 were
  then reachable from the TV, and the hosts came back Online without re-pairing (see the
  final UAT).
- Logcat (masked; `Borealis.UPSTREAM`, `logger=com.limelight.LimeLog`, TV, 21:53):

  ```text
  I Borealis.UPSTREAM: Starting parallel poll for <host> (<ip>, null, null, [<ip6>]:47989)
  I Borealis.UPSTREAM: Parallel poll for <host> returned address: null
  W Borealis.UPSTREAM: <host> is offline (try 0)
  I Borealis.UPSTREAM: Starting parallel poll for <host> (<ip>, null, null, [<ip6>]:65050)
  I Borealis.UPSTREAM: Parallel poll for <host> returned address: null
  W Borealis.UPSTREAM: <host> is offline (try 0)
  W Borealis.UPSTREAM: Auto-discovered PC failed to respond: Name: <host> State: OFFLINE ...
  ```

##### P2. Fixed on offline cards (`29b40741`)

- With Wider at Compact and at Dense, the TV now uses the Comfortable width (432 px, 3 per
  row). No name breaks inside a word, and no address wraps, with IBM Plex and with Andika
  (step 3 above).
- The codec chip could not be checked here, because an offline card draws no chips. The
  final UAT covered it.

#### Observations

- O5. The selection draws in the soft tone of each variant, not in the `accent` hex that
  the brief names.
  - The selected labels and the check mark use `accentSoft`: Violet under Red-green is
    `#FCC3C8`, and Violet under Blue-yellow is `#C8BBFE`. The variant's `accent` shows
    only in the tint of the selected fill.
  - White under Blue-yellow matches the brief: the soft tone is `#F3FCFF`, and the bar is
    `#EFF3FF`. Teal does not change, and its soft tone is `#A2FCE8`.
  - Violet under Blue-yellow (`#C8BBFE`) is close to Violet with no palette (`#C4B5FD`).
    On screen the labels look almost the same, and the pinker tone shows mainly in the
    faint fill.
  - All values match `AccentPaletteVariantsTest`. The owner's final UAT accepted this as
    it is.
- O6 (round note). The first pass of Violet under Blue-yellow on the TV, at about 22:27,
  sampled the Teal colours everywhere, so the accent had not been applied when it was
  sampled. Either the driver's timing or a remote-control input caused it. The second pass,
  at 22:34 to 22:36, measured `#C8BBFE`, and the kept crop comes from it.

#### Notes on the round

- The TV pause and release:
  - At 22:36:29 Borealis left the foreground, and the owner used the TV. Borealis was
    stopped, not finished. The round's driver never sends Home.
  - The accent script's next case then pressed Back when Borealis was not in front, up to
    four times between about 22:36:30 and 22:36:45, before it stopped with an error. Some
    of those presses may have reached the owner's home screen or app.
  - Four app settings were left changed: Accent Violet (start Teal), Colour-blind palette
    Blue-yellow (start Off), High contrast Off (start On) and Card density Compact (start
    Dense).
  - At 23:42 the owner's other app was in front. The round brought Borealis back with the
    launcher intent, and at 23:44, before any change, read the same four values. Nothing
    else had moved, so the Back presses changed no app setting.
  - All the values were set back at 23:49 and read back from the panes. Every Appearance
    and Accessibility value equals its start value.
- Logcat buffers: `logcat -c` ran on the TV at 21:52 and on the S22 at 22:38, before the
  launches. On the S22 it also cleared an older crash record of another app, which was not
  Borealis.
- Host names appear in the round's session transcript only, not in any file. The
  screenshots viewed for step 3 showed names and an address, and every one was deleted. A
  leak check of this file and of the owner's script found no host name, IPv4, IPv6 or MAC
  address. The name hashes that the masker used were deleted afterwards.
- Dump files: the driver removed `/sdcard/x.xml` after every read. It is gone on both
  devices.

### Owner's final UAT on build `29b40741`, 2026-10-22

The owner ran the final UAT script on build `29b40741`, on the TV and the S22. Every item
of the script passed:

| Item | Device | Result |
| --- | --- | --- |
| The hosts are Online again, without re-pairing (P3) | TV and S22 | pass |
| Pairing at Text size 130 % with Wider | TV | pass |
| Covers per row at Wider, with Compact and Dense | TV and S22 | pass |
| The codec chip on one line (part 3, P2) | TV and S22 | pass |
| The black Online shadow on the card and on the Apps title | TV and S22 | pass |
| Equal heights with an online and an offline card | S22 | pass |
| The limit dialog at the S22's largest system font | S22 | pass |
| Key captions at Wider in a stream | TV and S22 | pass |

- The O5 observation was accepted as it is. Violet's selected label under Blue-yellow
  (`#C8BBFE`) looks almost like Violet's own `#C4B5FD`, and the variant shows mostly in the
  fill.
- The owner ran the script on both devices ("tested on both, all OK"), so the table shows
  "TV and S22" where an item applies to both.
- Whether the old pairing card (P1 of part 2) was forgotten is not recorded.

## 17. Results: Sprint 12

This section holds the results of the Sprint 12 device round, which ran on
2026-10-23: on the Samsung Galaxy S22 from 21:04 to 21:17, and on the Google TV
Streamer from 21:23 to 21:55. A follow-up audio test ran on the Streamer from
22:10 to 22:16 the same evening. The steps are those of
[section 3.25](#325-sprint-12-checks). The round tested build `9fe2e6b05`, the
phase commit (the startup log reads `commit=9fe2e6b059fe`). The head at the
time, `0fedee3d0`, adds only docs and `apps/android/borealis/README.md`. The
round used wireless ADB on both devices. The S22 dropped off ADB at 21:17, so its
later items are left for the owner (`owner check`).

### Setup

- Build: `app-debug.apk` built 2026-10-23 20:52 from `9fe2e6b05` (SHA-256 starts
  `e885cfe36949634c`). The package is `io.github.magalz.borealis.debug`,
  `versionName` `0.0.0-dev`, `versionCode` 1. The round did not build anything.
- Old build on the devices: the Sprint 11 build of 2026-10-22, replaced in place.
- Devices:
  - Samsung Galaxy S22 (SM-S901E), API 36. The keyguard was not locked
    (trusted), so `wm dismiss-keyguard` was used. Nothing was typed.
  - Google TV Streamer, API 34.
- Host: LuminalShine 26.10.0-beta.1 on the owner's PC. The app shows the protocol
  version `7.1.431.-1`, not the LuminalShine release. The host binary is dated
  2026-10-20.
- Scope: reduced by the owner during the round. On the S22: the update in place,
  the shortcut counts and one touch stream. On the TV: the full brief, plus other
  stream settings, frame pacing and codec, refresh and reload, the box art cache
  and a cold start after a force-stop.
- Method:
  - Private files were compared by name, size and SHA-256 through `run-as`. The
    full hashes were kept outside the repository.
  - The `Computers` rows were counted in memory, because `sqlite3` is not
    available through `run-as`. Nothing was written to disk and no value was
    printed.
  - Shared preferences: key names with value hashes. Values are shown only for
    the stream settings.
  - UI: masked `uiautomator` dumps, taken outside streams and deleted after
    reading. Screenshots: crops of the TV covers only, deleted after viewing.
  - Logs: the app's logcat lines, masked into the kept files (host names and
    IPv4, IPv6 and MAC addresses replaced). See P2 for what the raw captures
    hold.
- Files and identity, before and after the update:
  - `files/uniqueid`, `files/client.crt`, `files/client.key`: the same on both
    devices, before and after the install.
  - The default preferences file, `GlPreferences.xml`, `BorealisStream.xml`,
    `HiddenApps.xml` and the datastore: the same. The cache folders, read on the TV
    only: the same. On the TV the
    default preferences file was still byte-identical to the baseline at the end
    of the round, after the settings were changed and set back.
  - `databases/computers4.db`: 2 rows in `Computers` on both devices. On the S22 the
    hash differs from the baseline, which was taken before the A4 run; that run
    rewrites host state. On the TV the hash is the same across the install.
  - Shortcuts (dynamic / pinned): 1 / 0 before and after on both devices. No
    shortcut was pinned.

### Results

One row per item, with the step of [section 3.25](#325-sprint-12-checks) that it
belongs to.

| Step | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| 1 Upgrade in place | TV | pass | `adb install -r`: Success, 21:26:01 to 21:26:11. Identity and settings unchanged. Still 2 hosts; the paired host is Online, and its app list opened with no PIN asked. |
| 1 Upgrade in place | S22 | pass | `adb install -r`: Success, 21:06:25 to 21:06:48. Identity and settings unchanged. Still 2 hosts; the paired host is Online, and its app list opened with no PIN asked. |
| - First start | TV | pass | Cold start after the install. Crash buffer 0. The startup log reads `commit=9fe2e6b059fe`. |
| - First start | S22 | pass | Cold start 947 ms. Crash buffer 0. |
| 1 Pinned shortcut and TV channel | TV, S22 | owner check | No shortcut was pinned on either device, so the pinned-shortcut item was not tested. The TV channel row was not read (no permission to query it). |
| 2 Discovery (mDNS) | TV | pass | On each cold start: `NSD: Service discovery started`, the machine appeared and resolved, and the mDNS address lines, all on `Borealis.UPSTREAM` (`logger=com.limelight.LimeLog`), as on the old build. |
| 2 Discovery (mDNS) | S22 | not run | The S22 showed the same 2 hosts at start. Its discovery lines were not read (reduced S22 scope). |
| 2 Add host manual entry | TV, S22 | owner check | Not run: it needs the host's address. |
| 3 App list | TV | pass | `/applist` answered 200 with two apps. No parse error. |
| 3 App list | S22 | pass | The app list of the paired host opened with no PIN asked. |
| 3 Box art | TV | pass, as designed | The Apps grid draws monogram tiles on both builds; the grid does not use box art. The first stream cached a 600 x 800 PNG (8231 B) in `cache/boxart`. Step 3 expects box art for each app, but the owner confirmed on 2026-10-24 that the grid keeps the initials until Phase 3 (roadmap, Phase 3). |
| 3 Box art | S22 | not run | Not read (reduced S22 scope). |
| 4 Short stream: launch, Resume, Quit | TV | pass | Launch 21:29:12, first frame 21:29:34.5, Quit ended with `cancel=1` at 21:30:11.4, and the Library came back. Resume: OK on Desktop at 21:33:34.7, `<resume>1</resume>` at 21:33:50.6, first frame 21:33:52.6, with no 409 and no conflict screen; Quit at 21:34:02. No crash in the crash buffer. |
| 4 Short stream: launch, Resume, Quit | S22 | owner check | Stream 1 (21:09:54) reached its first frame at 21:10:09.98, and ended with Home at 21:12:32, not with Quit (D1). Stream 2 (21:15:58) had no first frame before the S22 left ADB (D2). Resume and Quit were not run on the S22; the menu, Resume and Quit are owner items. |
| 4 Input: keyboard, pad, touch | TV | owner check | Keys sent by `adb` (`DPAD_RIGHT`, `SHIFT_LEFT`) caused no crash, and the stream went on. A physical keyboard and a pad were not tested. |
| 4 Input: keyboard, pad, touch | S22 | owner check | No touch was sent (D1, D2). |
| 4 Performance overlay | TV | owner check | Logcat matches the set 1280x720 at 59 fps (cap FPS on a 60 Hz display). The bitrate is not in logcat, and the overlay was not read on screen. |
| 4 Performance overlay | S22 | owner check | Not read (D1, D2). |
| - 1080p, 30 fps, 25 Mbps | TV | pass | mode=1920x1080x30, decoder 1920x1080 at 30 fps, about 31 frames a second received. The bitrate is not in logcat. Set back to 720p and 60 fps, which returned the bitrate to Automatic. |
| - Frame pacing "Lowest latency", codec H.264 | TV | pass | mode=1280x720x60 with no "Adjusting FPS" line; `video/avc` on the low-latency decoder. Set back to "Balanced with fps limit" and Automatic. |
| - Refresh and reload | TV | pass | On Apps, `/applist` was fetched again every 30 s. Hosts were polled, and NSD discovery restarted after a stream. |
| - Cold start after a force-stop | TV | pass | COLD, 5374 ms. Both hosts back, the paired one Online, discovery lines present, crash buffer 0. |
| 4 Audio in the stream (added note) | TV | pass in the follow-up | The round's streams had a silent PC and received no audio. In the follow-up, with a sound playing on the PC, the first audio packet arrived after 6300 ms from the stream start. Not a regression: see P1. The audible output is an owner check. |
| 4 Audio in the stream (added note) | S22 | owner check | The round's stream had a silent PC and logged no `Received first audio packet` line. Audio with a sound playing was not tested on the S22. See P1. |
| 5 Logs: LimeLog reaches BorealisLog | TV | pass | `Borealis.UPSTREAM` lines with `logger=com.limelight.LimeLog`, and `Borealis.APP`, `Borealis.CORE` and `Borealis.HOST` at process start. |
| 5 Logs: LimeLog reaches BorealisLog | S22 | not run | The S22 lines were scanned for secrets (next row), but the bridge was not checked on its own. |
| 5 Logs: no PIN, token, key or certificate | TV, S22 | pass | A scan of 1457 `Borealis.*` lines found no unredacted `rikey`, `rikeyid`, `salt`, `clientcert`, pairing challenge, `uniqueid`, PIN or PEM block. They show `[REDACTED]`. |
| 5 Logs: no address or host name | TV, S22 | fail, P2 | Addresses and host names appear in clear in `Borealis.UPSTREAM` lines. The old build does the same. See P2. |
| 6 Owner UAT: pairing, Forget, Wake-on-LAN | one device | owner check | Not run in the round. |
| 7 End: TV asleep | TV | pass | Home, then `KEYCODE_SLEEP`: `mWakefulness=Asleep` at 21:55:37. Crash buffer 0. |
| 7 End: S22 | S22 | owner check | Unreachable over ADB since 21:17, so not locked or sent Home by the round (D3). |

### Problems found

#### P1. No audio in the round: not a regression

- What: no stream of the round received audio. On the TV, all five streams logged
  `Borealis.COMMONC: No audio traffic was ever received from the host!`. On the S22,
  its stream of about 2.5 minutes logged no `Received first audio packet` line.
  The video worked in every stream that reached a first frame: all five TV streams
  and S22 stream 1.
- Launch parameters: the same as in the Sprint 11 capture (`localAudioPlayMode=0`,
  `surroundAudioInfo=196610`, audio port 48000, audio channel config `0xC`).
- Cause: the host sends audio only while something plays on the PC, and the PC was
  silent during the round's streams.
  - In LuminalShine, a capture timeout writes silence only when the client asks for
    `continuousAudio` (`src/platform/windows/audio.cpp:569`). `/launch` reads that
    argument with a default of 0 (see the [host contract](../host-contract/luminalshine.md#14-audio),
    section 14), and silent frames are
    skipped (`src/audio.cpp:276`). Neither the Sprint 11 build nor the Sprint 12
    build sends `continuousAudio`.
- A/B test on the TV, 2026-10-23 22:10 to 22:16:
  - With the PC silent, neither the Sprint 11 build nor the Sprint 12 build
    received audio.
  - With a Windows sound playing on the PC, both received their first audio packet
    about 1 s after the sound started: "Received first audio packet after 6200 ms"
    (Sprint 11) and "after 6300 ms" (Sprint 12), counted from the stream start.
  - The launch parameters were byte-identical. Both builds logged about 35
    `Too much pending audio data` lines when the sound started.
  - The identity was unchanged across all five snapshots: `uniqueid`,
    `client.crt`, `client.key`, the preferences, the datastore, the host database
    rows (2) and the shortcuts (1 dynamic, 0 pinned).
- Verdict: not a regression. The Sprint 12 build behaves as the Sprint 11 build
  does. Asking for `continuousAudio` was an optional feature in the backlog; on 2026-10-28 it
  joined the audio runs item in [Sprint 17](../roadmap.md#sprint-17-general-fixes). To check
  audio, play a sound on the PC during the
  stream (see the note in [section 3.25](#325-sprint-12-checks), step 4).
- Steps to reproduce: start Desktop on the TV, play a sound on the PC, then quit.
  Check logcat for `Received first audio packet`.
- Audio on the S22 with a sound playing: checked in the follow-up of 2026-10-24
  (pass).

#### P2. The upstream logger writes host addresses and host names in clear

- What: `Borealis.UPSTREAM` lines (LimeLog, bridged by `JulBridge`) carry IPv4 and
  IPv6 addresses and host names. For example:
  - `Starting parallel poll for <host> (<ip>, null, null, [<ipv6>]:47989)`;
  - `https://<ip>/launch?...`;
  - `NSD: Machine appeared: <host>`.
- Scale: in the round's log captures, scanned before they were masked, IPv4 or IPv6
  addresses appear in clear in 519 `Borealis.UPSTREAM` lines, and host names in 632
  lines. The old build does the same, so this is not a regression of the conversion.
  Secrets are redacted.
- Against the checklist: [section 3.25](#325-sprint-12-checks), step 5, expects no
  address or host name in the log. The logging README
  (`apps/android/borealis/README.md`) says address masking is off by default, and
  that host names in free text, the upstream `LimeLog` lines included, are not
  masked even with "Mask addresses" on.
- Decision (owner, 2026-10-24): local addresses may stay in the logs; public
  addresses, and those of internet overlays such as Tailscale, may not. Host names
  stay visible. The change is planned in Sprint 19 (roadmap, Sprint 19).

### Deviations

- D1 (S22 stream 1):
  - The round's rotation check read `ROTATION_90` as `ROTATION_9`, so no touch was sent.
  - The TV's menu key sequence (Back, 14 times Down, OK, Right, OK) did not quit on
    the phone. The keys reached the window, but the stream went on; its OK, Right,
    OK went to an unknown menu item.
  - Checked afterwards: no persisted setting changed. Whether a key reached the PC
    (for example through "Send keys") is not known.
  - The stream ended with Home at 21:12:32, not with Quit. It ran 2 min 40 s, over
    the one-minute limit.
  - The host restarted 20 s after the client disconnected. That is the known host
    behaviour after a client disconnect (NortheBridge/luminalshine issue 198).
    Apps then read "Nothing running".
- D2 (S22 touch): the second stream (21:15:58) showed no first frame within 30 s.
  The S22 then dropped off ADB, and no key was sent. At 21:22 the host had no
  session. Touch on the S22 is untested: owner script.
- D3 (S22 end): the S22 was not locked by the round. Its last known state, at 21:16,
  was Borealis with the keyguard dismissed. The owner should check it and lock it.
- Audio follow-up: the A/B test of P1 played a Windows sound on the PC during its
  streams, on 2026-10-23 from 22:10 to 22:16. The round itself had the PC silent.
  For the A/B, the Sprint 11 build was installed over the Sprint 12 build on the TV,
  then the Sprint 12 build was installed again (22:13), with the data kept and the
  identity snapshots compared at each step. The TV ended on the Sprint 12 build and
  asleep.
- D4 (S22 in-game menu by keys): see the follow-up on the S22 below.

### Observations

- O1: the host takes 16 to 20 s to answer `/launch` or `/resume` (for example, start
  21:29:12, answer 21:29:32.6). The Sprint 11 round took about 11 s from start to
  first frame. The first video packet then comes after 1.1 to 1.4 s.
- O2: the first TV stream (720p59, static desktop) received about 20 frames a second.
  Later streams received 59 to 61 (720p60) and 31 (1080p30). This is likely the host
  skipping unchanged frames. It is not a client error.
- O3: each cold start logs `Starting parallel poll for null` and `Parallel poll for
  null returned address: null` for the mDNS-discovered host. This is upstream
  behaviour, not a failure: `pollComputer` logs `activeAddress` before it copies the
  polled details in, in the old Java and in the Kotlin. No "Auto-discovered PC failed
  to respond" line follows.
- O4: after Quit, the host answers `/cancel` 15 to 17 s after it ends the stream. The
  Library returns only then. In the Sprint 11 round this took about 6.5 s.

### Owner items

The follow-up on the S22 of 2026-10-24 ran the S22 items of this list; the items
left after it are listed at its end. The owner has a script for these items, which is
not in the repository. These are
the items the round did not run, with the step of section 3.25 they match.

- S22 (owner check): wireless ADB may need to be re-enabled. Look at the screen, and
  leave any stream with Back. Expected: no stream running, and the paired host
  Online (step 1 and D3). Then lock the phone.
- S22 touch (step 4, D2): in a short stream, with the phone in landscape, tap and
  drag. Expected: the PC cursor moves, and taps become clicks. Quit from the in-game
  menu.
- S22 in-game menu (step 4, D1): open the menu with Back. Expected: "Back to stream"
  has the focus, and Quit ends the stream.
- Gamepad (step 4): a short stream with a pad, if one is at hand. Expected: buttons
  and the D-pad work, and B closes the menu.
- Overlay, S22 and TV (step 4): in a stream, menu, Overlay, Detailed. Expected:
  720p, about 60 fps, and the bitrate of the setting. Set the overlay back to Off
  before Quit.
- Audio, S22 and TV (P1): play a sound on the PC during a stream on each device.
  Expected: the `Received first audio packet` line, and the sound on the device.
- TV channel (step 1): the Borealis entry on the Google TV home screen should open
  the Desktop stream on the right host. The round could not read the provider.
- Pinned shortcut (step 1): pin a game shortcut on the S22 (press and hold the
  Borealis icon in the launcher), open it, and check that it starts the right
  stream. No shortcut is pinned on either device today.
- Keyboard (step 4): a short stream with a physical keyboard, if one is at hand.
- S22 Resume (step 4): start a stream, press Home, reopen the app and resume the
  running app. Expected: the stream comes back with no conflict screen.
- Pairing on one device (section 3.25, step 6): a wrong PIN first, then the right one, on
  `26.10.0-beta.1`. Forget, then pair again. Add host by address. Wake-on-LAN with
  the PC asleep.
- Clean-up: put back any setting that was changed. The TV's values at the end of the
  round match the baseline. Press Home on both devices and put the TV to sleep (the
  TV was left asleep after the audio follow-up).

### Follow-up on the S22 (2026-10-24)

The owner turned wireless debugging on again, and the S22 items of the round ran on
2026-10-24 from 10:12 to 10:28, on the same build (`9fe2e6b05`). The PC was not silent:
the audio check played a Windows sound. A small test window on the PC, with one button
that logs each click, was the target of the touch check: before each tap the PC cursor
was moved onto the button. In the first stream the button's position was out of date,
so that one tap clicked once at another spot of the PC's screen. The phone's clock ran
about 2.4 s ahead of the PC's; the times below are the phone's.

| Step | Result | Evidence and notes |
| --- | --- | --- |
| 1 Identity | pass | `uniqueid`, `client.crt`, `client.key`, the preferences and the datastore are the same as after the update and across the follow-up. `computers4.db` and two framework files changed (host state and framework writes). |
| 1 Pinned shortcut | pass for the pin; owner check to open it | "Add to home screen" in the app's actions, then the launcher's confirmation: the package has 1 pinned and 1 dynamic shortcut. The new icon was not on the visible home page, so opening it is left to the owner. |
| - First start | pass | Cold start 685 ms. The startup log reads `commit=9fe2e6b059fe`. Crash buffer 0. |
| 2 Discovery (mDNS) | pass | `NSD: Service discovery started`, the machine appeared and resolved, and the mDNS address counts, all on `Borealis.UPSTREAM` with `logger=com.limelight.LimeLog`. |
| 3 App list | pass | Desktop and Steam Big Picture. After a stream left with Home: "Desktop running", with the Running badge. |
| 4 Short stream: launch | pass | Desktop: the host answered `/launch` 11 s after the tap, faster than in O1, and the first frame came 13 s after the tap. HEVC on the low-latency decoder, in landscape. |
| 4 Input: touch (trackpad) | pass | A one-finger drag moved the PC cursor. In the resumed stream, two taps each logged a click on the test button. A tap in the first stream missed the button and clicked once elsewhere on the PC's screen: the host had added a virtual display for the S22, and the button's position read before the stream was out of date. |
| 4 Audio in the stream | pass | With a Windows sound playing on the PC, `Received first audio packet after 11800 ms` from the stream start, about 0.4 s after the sound began. |
| 4 Resume | pass | `/resume` answered "Resumed existing game session" 10 s after the tap, and the first frame came 2 s later, with no conflict screen. |
| 4 Quit from the in-game menu by keys | fail, D4 | The keys did not reach Quit. See D4. |
| 4 Quit from the Apps screen | pass | A long press on Desktop, "Quit Desktop", then Quit: `/cancel` answered, and Apps read "Nothing running". |
| 4 Performance overlay | owner check | Not read: it shows only on screen, and no capture is taken during a stream. |
| 5 Logs | pass for the bridge and secrets; P2 for addresses | 605 of the 823 `Borealis.*` lines are `Borealis.UPSTREAM` with `logger=com.limelight.LimeLog`. No unredacted secret. IPv4 addresses in 348 and IPv6 addresses in 207 upstream lines (P2). |
| - No crash | pass | Crash buffer 0; no `FATAL EXCEPTION` or ANR. |

- D4 (S22, first stream): the in-game menu was opened with Back and driven with keys
  (25 times Down, OK, Right, OK; the TV takes the same keys with 14 Downs). The keys
  reached the stream window, but the stream did not end. It was left with Home 1 min
  41 s after its first frame, over the one-minute limit. The host ended the session and
  did not restart. On the TV these keys reach Quit; on the phone they did not, here and
  in D1. Whether a pad or a keyboard on the
  phone reaches Quit is an owner check.

Owner items left after the follow-up (the evening results below close most of them):

- The S22 in-game menu with a pad, if one is at hand (D4).
- The performance overlay on the TV.
- The TV channel.
- A physical keyboard and a pad in a stream.
- Hearing the sound on each device: the logs show the audio packets.
- Pairing, Forget, Add host and Wake-on-LAN (step 6).

End of the follow-up: the S22 was left on its home screen, unlocked, with the owner at
hand; the test window on the PC had closed itself. Crash buffer 0.

Owner results on the S22, 2026-10-24 (11:06 to 11:07, phone clock, read from logcat
afterwards):

- The performance overlay: pass (owner).
- The in-game menu by touch: Back, then Quit and Quit, ended the stream; the host
  answered `/cancel`. Pass (owner).
- The pinned Desktop shortcut:
  - Opened with Borealis not running, it showed the toast "Computer is offline" and
    started nothing. The shortcut's launch request fires once the app list loads from
    the cache, about 0.6 s after the app started (0.9 s after the tap), before the
    first poll gives the host an address: `ServerHelper.doStart` then sees no active
    address. The first poll answered 0.7 s later. A second try inside the app started
    the stream.
  - Opened with Borealis running, it started the stream screen at once. Pass.
  - The first case is a bug of the Library's launch request path, not of the Sprint 12
    conversion. The request came in `636fb7a6b` (2026-10-15), and `7b0ab7380`
    (2026-10-16) seeds the app list from the cache, so the list is ready before the
    first poll. The Java at `2f321dc77` read the hosts from the database with the same
    unknown state and no address (read in the code, not run on that build). The owner
    put the fix in Sprint 15, and moved it to Sprint 17 on 2026-10-28 (roadmap, Sprint 17).
- Leaving a stream while it starts: about 2 s after the second shortcut start, the
  stream activity closed and the phone went to Recents and another app. About 7 s
  later the system destroyed the app's sockets, so the `/launch` still waiting for
  the host failed with "Software caused connection abort". The host rolled the
  launch back after its timeout. On this phone Samsung's freezer froze the app from
  then on, and `dumpsys netpolicy` read afterwards showed its network blocked as
  `APP_BACKGROUND`. This is the system's background rule; no client defect was found
  in this round.

Results of the evening of 2026-10-24 (owner and orchestrator, same build):

- Performance overlay on the TV: pass (owner).
- Sound: heard on both devices (owner). On the S22 during the follow-up's sound. On the
  TV in a stream at 23:18 with a Windows sound playing on the PC: the first audio
  packet after 5700 ms, the stream left with Quit, crash buffer 0. As in the A/B of
  P1, the log has many `Too much pending audio data` lines when the sound starts.
- A physical keyboard and a pad in a stream: pass, with one finding below (owner).
  The owner answered the item "the S22 in-game menu with a pad"; the device and
  whether the pad reached Quit in the menu were not recorded.
- TV channel: not applicable on this device. The Google TV Streamer shows no
  third-party preview-channel rows (section 11, the TV channel spike of Sprint 6).
  The posters were checked through the provider instead, as in the Sprint 8 checks
  (3.21, step 7), all pass, and the crash buffer stayed at 0:
  - the poster read through `PosterContentProvider` has the same md5 as the cache file
    read with `run-as`;
  - an app ID that is not a number gives `FileNotFoundException: not an app id`;
  - a host ID with `../` in it gives `FileNotFoundException: not a host id`;
  - an app with no cached poster gives `FileNotFoundException`.
- Add host by hand on the S22: pass (orchestrator). The address of the paired host was entered
  without showing it. The app recognised the known host: no duplicate card, and the
  paired host stayed Online. The message "`<host>` added. Pair it to see its apps."
  shows for any added host, a paired one too. The owner put the wording in Sprint 15, and moved it to
  Sprint 17 on 2026-10-28. This is the Sprint 17 record; Sprint 17b (BORE-7) gives a paired host, and a
  host already in the list, their own texts ([3.33](#333-sprint-17b-checks), step 5).
- Wrong PIN on 26.10.0-beta.1 (owner): the same as before Sprint 12. After a wrong
  PIN, a retry shows a new PIN for a moment, then the "try again" screen. This is
  the same symptom as before Sprint 12, and it matches the host keeping the failed
  pairing session (409 on a retry; roadmap, Sprint 19, the LuminalShine wrong-PIN
  fix). The logcat of this try was not read.
- New finding (owner): in the in-game menu, Left or Right, on the D-pad or the
  analog stick, makes the focus outline disappear, and it does not come back until
  the menu is closed (B or Back) and opened again. It happens often with the analog
  stick. The owner put it in Sprint 15, with the in-game menu work. D4 may have the
  same cause (its key sequence had Right in it); where the focus goes is not yet
  known.

Owner items left: Forget and pair again, Wake-on-LAN with the PC asleep, and whether a
pad on the S22 reaches Quit in the in-game menu (D4).

Results of the night of 2026-10-24 (owner, with the S22 logs read afterwards):

- A pad on the S22 reaches Quit through the in-game menu (owner). D4 is closed for a
  pad; the keys sent by `adb` stay as recorded.
- Unpair (the owner's word), then pair again, on the TV: pass (owner).
- Pairing on the S22 after the wrong PIN. The owner stopped trying while the S22 was
  not paired, and found the host paired a few minutes later. Three records were read
  afterwards: the app's own log (`no_backup/logs/borealis.log`, through `run-as`,
  masked), the system's activity history, and the host log. Times are local, on the
  phone's clock unless marked "host"; that night the host's clock ran about 1.4 s
  behind the phone's.
  - 23:22:04 to 23:22:16: an attempt waits for the PIN; a PIN is entered in the host's
    Web UI; the attempt ends as `PIN_WRONG` (the test). The `/unpair` in its teardown
    answers 404, as the host contract says (no `/unpair` route).
  - 23:22:19 to 23:23:37: twelve attempts, each answered 409 `IN_PROGRESS` within
    0.1 s, about 0.7 to 21 s apart, the last four within about 2.3 s. Who started each is not
    recorded.
  - Host 23:23:24: an unpair request is posted to the Web UI's API. Host 23:23:48 to
    23:23:58: LuminalShine quits from the system tray and starts again. Who did it is
    not recorded. This ended the failed pairing session (inferred: the next attempt was
    not answered 409).
  - 23:24:07 to 23:24:23: the phone's screen goes off and on, and the app comes back
    (its polling restarts at 23:24:23.07).
  - 23:24:23: an attempt starts; the host logs "Pairing request awaiting PIN" from the
    S22's address. 13 s later the Web UI posts a PIN ("Pairing PIN delivered"), and at
    23:24:37 all five pairing requests answer 200: `pairing ended state=PAIRED`. The
    app makes a new random PIN for each attempt, so the PIN delivered was the one the
    S22 made for this attempt.
  - 23:24:41 to 23:25:12: the stream screen is open; `/launch` answers at 23:24:50, the
    connection ends at 23:25:06, and `/cancel` answers 200 at 23:25:12. Who started
    it is not recorded.

  So the S22 paired because a PIN was entered in the host's Web UI for its pending
  request (host 23:24:35). By the code, an attempt starts only when the pairing screen
  opens, on "Get new PIN", or once more by itself after `RestartNeeded` (not taken
  here). The log shows one app process through the window, so no state was restored.
  What started the 23:24:23 attempt, 0.8 s after the app came back, is not recorded.
  The owner does not recall entering that PIN. A try the same night, with logcat
  recorded from 23:52 to 00:17, did not reproduce it: after a screen off and on at
  23:59, no attempt started until the next one at 00:04:39. It stays open for a later
  try.
- New findings (owner):
  - Back from the Apps screen to the Hosts screen plays a "shrinking" animation
    (TV and phone), while other screens just fade.
  - After Forget, the host does not come back as "Found on this network" until the
    app is closed and opened again.

  Both were put in Sprint 15, and moved to Sprint 17 on 2026-10-28 (roadmap).

Owner items left: Wake-on-LAN with the PC asleep.

## 18. Results: Sprint 13

This section holds the results of the Sprint 13 device round, which ran on 2026-10-26: on
the Samsung Galaxy S22 from about 10:33 to 12:27, and on the Google TV Streamer from 12:08
to 12:14. The steps are those of [section 3.26](#326-sprint-13-checks). The round tested
build `9af270c73` (the startup log reads `commit=9af270c7390a`). It found no regression of
Sprint 13. Four items went to the backlog, see
[roadmap, Backlog, not scheduled](../roadmap.md#backlog-not-scheduled), item (d); on 2026-10-28
they moved to [Sprint 17](../roadmap.md#sprint-17-general-fixes).

### Setup

- Build: `app-debug.apk` built 2026-10-26 09:04 from `9af270c73` (SHA-256 starts
  `a4b7c5f6a8459d9c`). The package is `io.github.magalz.borealis.debug`, `versionName`
  `0.0.0-dev`, `versionCode` 1. The round did not build anything.
- Old build on the devices: the Sprint 12 build of 2026-10-23 (section 17), replaced in
  place.
- Comparison build: at 12:25 the main build (`ded969bdb`, Sprint 12 code with Dependabot
  #79) was installed on the S22 for the Alt+Tab check (finding 4). The Sprint 13 build was
  installed again afterwards.
- Devices:
  - Samsung Galaxy S22 (SM-S901E), API 36, connected over USB.
  - Google TV Streamer, API 34, connected over wireless ADB.
- Host: the LuminalShine release was not recorded in this round. The app showed the protocol
  version `7.1.431.-1`: the S22 log at 11:09:42 reads `host capabilities family=SUNSHINE
  version=7.1.431.-1`.
- Method:
  - The owner operated the pads, the keyboard and the touch. The app's logcat was read
    after each item.
  - The raw logs were deleted after the round, because they held host addresses. The
    results below are the owner's results and what the logs showed, with times.
- Corrections to [section 3.26](#326-sprint-13-checks), found in the round:
  - The touch mode defaults to the trackpad, because the setting is on by default. The
    owner's first touch check ran in trackpad mode.
  - The trackpad drag is a press and hold of about 650 ms without moving, then a move. It
    is not a double tap and hold.

### Results

One row per item, with the step of [section 3.26](#326-sprint-13-checks) that it belongs
to. The round's notes numbered the pad items differently. On the S22, items 3 to 7 are steps
7 to 11. On the TV, item 8 is step 8 (the Ultimate 2), item 9 is step 7 (the Pro 3), and item
10 covers steps 9 to 11 (the menu chord, the quit combo, the gamepad mouse and both pads).

| Step | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| 1 Update in place | S22 | pass | Installed in place at 10:33. The Library opened. The startup log reads `commit=9af270c7390a`. |
| 1 Update in place | TV | pass | Installed in place at 10:33 (round notes). Launched at 12:08:40 with the `LEANBACK_LAUNCHER` intent. The startup log reads `commit=9af270c7390a`, SDK 34. |
| 2 Touch, absolute (direct) | S22 | pass, backlog 2 | Direct touch set in Settings was used by a new stream (clean run, 12:20, finding 1). Long press and move select text on the PC instead of dragging. Tap, long press and two-finger scroll are not recorded separately. |
| 3 Touch, trackpad (default) | S22 | pass, backlog 1 | Tap, move and two-finger scroll work. The drag is a press and hold of about 0.65 s, then a move. Pointer speed is not recorded. |
| 4 On-screen controller | S22 | pass | Owner: all buttons, the D-pad, the sticks, the triggers, the bumpers, Start, Select, Guide and the 3 s hold work. No app exception in the log. |
| 5 On-screen controller edit | S22 | pass | Owner: the layout edit was kept, and the opacity changed the look. |
| 6 Keyboard and mouse | S22 | pass, backlog 3 | Owner: keyboard and mouse work. The first Tab of Alt+Tab is lost (finding 4). |
| 7 8BitDo Pro 3 (Switch mode) | S22 | pass | Owner: "finalizado", and "funcionou em todos os modos" for the shared items. Buttons, sticks, triggers and D-pad by the owner. Rumble and motion were not reported separately for the Pro 3: the rumble lines in the S22 log are for controller 0, the Ultimate 2 at that time. Log: "Nintendo Switch Pro Controller" counted, "Enumerated 1 gamepads", stream launched at 11:09:46, no input error or exception. |
| 7 8BitDo Pro 3 (Switch mode) | TV | pass | Owner: passed (round item 9, the Pro 3 through the receiver in Switch mode). Log: the Pro 3 was assigned controller 1 at 12:13:04. |
| 8 8BitDo Ultimate 2 | S22 | pass | Owner: "flawless" in the four modes. Four connects, each assigned controller 0 and released on removal. Rumble reached the pad. No exception. |
| 8 8BitDo Ultimate 2 | TV | pass | Owner: passed (round item 8, the Ultimate 2 through the receiver in XInput, through the USB driver). The USB driver counted the receiver and assigned controller 0 at 12:12:20. |
| 9 Gamepad mouse | S22 | pass | Owner: "funcionou os dois", covering the pointer speed, the RB precision and the right-stick scroll, and both pads in mouse mode at once. A pad that joins while it is on joins silently. |
| 9 Gamepad mouse | TV | pass | Owner: passed (round item 10). |
| 10 Menu chord and quit combo | S22 | pass | Owner: work in every mode. |
| 10 Menu chord and quit combo | TV | pass | Owner: passed (round item 10: menu chord, quit combo, gamepad mouse and both pads together on the TV). |
| 11 Two pads at once | S22 | pass | Ultimate 2 took controller 0 and Pro 3 took controller 1. Each number was released on its disconnect, and the other pad kept working (owner: "perfeitamente"). Rumble reached controller 0. |
| 11 Two pads at once | TV | pass, unplug not run | Both pads together on the TV: pass (owner, round item 10). The unplug of one pad as a separate step was not run. The log shows the USB pad removed at 12:13:51, after the stream ended at 12:13:45: a device I/O error, a rumble transfer failure, and controller 0 released. This is the receiver going away (observation 1). |
| 12 Connect and disconnect | S22 | pass | The Ultimate 2 connected four times during the stream (input devices 27 to 30). Controller 0 was assigned and released each time, with "Controller number 0 is now available" after each disconnect. In round item 7 the owner turned a pad off and on again during the stream: pass (owner). |
| 12 Connect and disconnect | TV | owner check | The receiver left at 12:13:51, after the stream had ended at 12:13:45 (observation 1). The reconnect is not recorded. |
| 13 Logs: exceptions | S22 | pass | No exception from `com.limelight.binding.input`, and no `FATAL` line. The app process restarted between items (deviation 2). |
| 13 Logs: exceptions | TV | pass | No exception. |
| 14 End: TV asleep | TV | pass | The TV returned home and was put to sleep. |
| 14 End: S22 | S22 | not run | The Sprint 13 build was installed again at 12:27, after the Alt+Tab comparison. The app was left on the Library screen. The step's Quit was not run. |

### Findings

#### 1. Touch setting: a mistake in the test, not a defect

- The first report was that the touch setting did not reach the stream. The stored value
  read at 11:08 was `true` (trackpad), which matched the owner's last choice in Settings.
- The owner's report came from a mistake in the test: another option had been changed.
- The clean run at 12:20 set Touch to Direct in Settings and left it there. The stored
  `checkbox_touchscreen_trackpad` was `false`, and the new stream started in direct touch.
  This is not a defect.

#### 2. Backlog 1: the trackpad drag is a press and hold (S22)

- Device: S22, touch in trackpad mode (the default).
- What happens: a drag starts when the finger stays still for about 650 ms
  (`DRAG_TIME_THRESHOLD` in `RelativeTouchContext.kt`), and then moves. Tap, move and
  two-finger scroll work.
- The owner expected the usual trackpad gesture, a double tap and hold. This is filed as
  a backlog item, not as a bug.

#### 3. Backlog 2: direct touch does not drag like a phone (S22)

- Device: S22, touch in direct mode, set in Settings.
- What happens: a long press and a move select text on the PC instead of dragging, as they
  do on a phone.
- The owner found this hard to reproduce on a desktop. It is filed as "full mobile
  behaviour".
- A choice made in the stream menu lasts for that session only. A new stream returns to the
  trackpad mode, unless Settings was changed (see finding 1).

#### 4. Backlog 3: the first Tab of Alt+Tab is lost (S22)

- Device: S22, keyboard, in a stream.
- What happens: with Alt held, the first Tab is lost, and Windows opens its Alt menu. Tabs
  pressed later, with Alt still held, work. The WindowManager log shows no system window
  taking focus during the streams.
- Comparison, 12:25: the main build (`ded969bdb`) showed the same problem on the S22. The
  problem is therefore not from Sprint 13. The Sprint 13 build was installed again after
  the check.

#### 5. Backlog 4: Home held on the Ultimate 2 acts as Win+Tab (S22)

- Device: S22, 8BitDo Ultimate 2, with or without the gamepad mouse.
- What happens: holding Home makes the PC act as if Win+Tab was pressed. The app sends the
  Guide button for as long as the pad's Mode or Home button is held (`GuideChord`). Nothing
  in the input code maps it to Win+Tab.
- Probably Windows' own long press of the Xbox button. To verify on the host.

### Deviations

1. The S22 stream ended at 12:07:05. The log reads "Control stream received unexpected
   disconnect event", then "Connection terminated: -1". It came right after two Back presses
   and taps in the menu. It is not recorded whether it was a Quit. The host closed the
   session.
2. The S22 app process restarted between 11:10 and 11:55 (process 16603, then 849). The logs
   show no `FATAL` or crash line. The cause was not recorded.

### Observations

1. TV, at 12:13:51, six seconds after the stream ended: "Detected device I/O error" and
   "Rumble transfer failed: -1", then "Removed controller: 0" and "Controller number 0 is now
   available". The USB receiver went away or changed identity. The pad stopped and released
   its number. No exception.
2. With both pads off, the Touch row came back in the stream menu. The row is shown only
   without a pad, which is expected.
3. The S22 log still reads "Using Android O+ native mouse capture". This text is already in
   the Sprint 13 backlog, item (b). Sprint 16 changed the line to "Using the native pointer
   capture" (K5).
4. S22 rumble on the Ultimate 2: "Rumble on gamepad 0: 0000 7f00", then "0000 0000".

### Owner items and open points

- Not run: the unplug of one pad on the TV as a separate step (step 11), and a reconnect of
  the receiver on the TV (step 12).
- Not recorded: the trackpad pointer speed (step 3). The Quit of the S22 at its end (step 14)
  was not run.

## 19. Results: Sprint 14

This section holds the results of the Sprint 14 device round, which ran on 2026-10-28 on the
Samsung Galaxy S22 and on the Google TV Streamer, with the owner's OK for the TV. The agent
part ran from about 06:24 to 07:06. The owner's part of the same steps and the owner's UAT
([section 3.28](#328-owners-30-minute-gameplay-uat-sprint-14)) followed the same day, with the
owner at the devices and the orchestrator reading the logs and running some steps. The steps
are those of [section 3.27](#327-sprint-14-checks), plus three items of 3.28 that the agent
part answered. The round found no regression of Sprint 14. The owner's findings went to Sprint 15, to
Sprint 17 (general fixes) and to Sprint 19 (SecOps); the owner first put some of them in the
backlog, and organized them the same day. See the findings below, and
[roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes). The audio findings have a follow-up
of the same day: [Audio follow-up, 2026-10-28](#audio-follow-up-2026-10-28). The pads have one too:
[VHF gamepad round, 2026-10-28](#vhf-gamepad-round-2026-10-28).

### Setup

- Builds:
  - The `main` debug build, `b205ef3fc` (SHA-256 starts `ff70e584c079f600`), and the phase
    debug build, `e6475ef4c` (SHA-256 starts `0f092c103870fcd1`). Both were built in fresh
    detached worktrees, with `--no-daemon`.
  - The release build: the local R8 build of `728aae024`, signed with the Android debug key.
    It stands in for the dry-run artifact, which is also signed with a throwaway key.
- Devices:
  - Samsung Galaxy S22 (SM-S901E), API 36, connected over USB.
  - Google TV Streamer, API 34, connected over wireless ADB.
- Host: LuminalShine 26.10.0-beta.1, with NVENC for H.264 and HEVC. The GPU has no AV1
  encoder.
- Settings: read before the round and restored byte for byte at the end (the default
  preferences, `BorealisStream.xml` and the DataStore), on both devices, after the owner's part
  as well.
- The owner's part:
  - The owner played one game for Part A: a turn-based RPG through Steam Big Picture. The agent
    ran A12, B8, B9 (from Apps) and C4 by ADB, with the owner's OK, and read the logs of the
    whole run.
  - Host gamepad emulation: the default (Automatic, an Xbox 360 controller) for A6. The owner
    switched it to DualShock 4 for C5, and back to Automatic before the pairing at 11:47.
  - The release build of `728aae024` was installed again on the TV and paired (C1). It stays
    installed and paired. The pinned Steam Big Picture shortcut stays on the S22 launcher, and
    the owner decides about it.
  - No address, host name, PIN or serial is recorded here, and no screenshot of a stream is
    added.
- Corrections to [section 3.27](#327-sprint-14-checks), found in the round and made in it:
  - CheckJNI needs no `setprop`: the debug build is debuggable, so ART turns it on by itself.
  - The release APK can fail to install over an older release build, and it has its own
    identity.
  - The tombstone is written by a push to `/data/local/tmp`, then a `run-as ... cp`.
  - The audio runs at the start and the end of a stream show on both devices, and are not a
    `fail`. The PC offers 5.1 and 7.1 through the virtual audio sink of the host.
  - The second device can get the conflict dialog instead of the retry (3.5 too).
  - The buttons of the small PiP window hide quickly, so expand and close it by hand.
  - `testClientConnectivity` runs on every termination, `findExternalAddressIP4` needs a VPN,
    and the host log line of a keyframe request is known.

### Results

One row per item, with the step of [section 3.27](#327-sprint-14-checks) that it belongs
to. The rows that start with 3.28 are items of
[section 3.28](#328-owners-30-minute-gameplay-uat-sprint-14).

| Step | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| 1 CheckJNI | both | pass | The debug build is debuggable, so ART turns CheckJNI on by itself: `Late-enabling -Xcheck:jni` at every start. No `setprop` needed. No `JNI DETECTED ERROR` in any capture. |
| 1 R8, MoonBridge in the dex | build | pass | The phase verification at `728aae024`, in the body of PR #93. |
| 1 Release APK install | TV | pass | Installed next to the debug build and Moonlight. It starts, `commit=728aae024a60`, no crash. The host shows "Not paired" (its own identity). The owner had uninstalled it, so it was installed again, paired at 09:54:04 and streamed from 09:54:22 to 09:55:43, with no error (UAT step C1). |
| 1 Release APK install | S22 | blocked | `INSTALL_FAILED_VERSION_DOWNGRADE`: the 0.1.0 dry-run build of 2026-10-14 (`versionCode` 1000) is installed. The owner decides whether to uninstall it. |
| 2 Upgrade in place | both | pass | `main` installed, Codec HEVC, Frame pacing Balanced and Overlay Detailed set, one stream each (TV `c2.mtk.hevc.decoder.lowlatency`, S22 `c2.qti.hevc.decoder.low_latency`). `CrashCount` 1 written with the app stopped (a push to `/data/local/tmp`, then `run-as ... cp`). After `install -r` of the phase build: `CrashCount` still 1, the settings kept, the host still paired. First open: "Video Decoder Crashed", with only OK. Dismissed: `LastNotifiedCrashCount` 1. Next stream: `Disabling RFI due to previous crash`, the same decoder as `main`. After it both counts are 0. |
| 3 H.264 | both | pass | TV `c2.mtk.avc.decoder.lowlatency` ("Patching num_ref_frames in SPS"), S22 `c2.qti.avc.decoder.low_latency`. |
| 3 HEVC | both | pass | The decoders of step 2. |
| 3 AV1 | both | not applicable | The host GPU has no AV1 encoder. The S22 log also says "No AV1 decoder found". |
| 3 HDR | S22 | pass | `Display HDR mode: enabled`, `Restarting the decoder to apply HDR metadata`, `HEVC SPS: profile=Main10 chroma=4:2:0 depth=10/10`. The owner saw "HEVC 10-bit HDR" in the overlay and the picture was fine (UAT step A13). TV: not applicable (the row is hidden). |
| 4 Overlay Detailed | TV | pass | `1280×720 · 60 fps · HEVC`, the decoder name, the host processing time (min, avg and max), `Network 3 ms · 1 ms · loss 0.0 % · 0.2 Mbps` and `Decode 4.2 ms`. The round-trip time is present and moves (3 to 5 ms). |
| 4 Overlay Compact | TV | pass | `61 fps · host 3.1 ms · net 3 ms · HEVC`. |
| 4 Overlay | S22 | not run | No UI dump in a landscape stream on the S22, and the owner did not report the figures. Only the codec line was seen, "HEVC 10-bit HDR" in A13. |
| 5 Stereo | TV | pass, backlog U2, U3 | `Audio channel config: 0xC`, the first audio packet, no `Too much pending` in the agent part. The owner heard normal sound at the 720p baseline (A1). Later in the UAT the owner heard stutters at 1080p, a loss in the first seconds of each stream, and the audio late against the picture, in stereo too (findings U2 and U3). |
| 5 Stereo | S22 | pass (log); hearing not reported | The first audio packet. Short runs of `Too much pending audio data` (90 to 40 ms) at the first packet after silence and while the stream ends. The `main` build does the same (lines per stream: `main` 14 and 14; phase 14, 40 and 21, the extra ones after Home). Not from Sprint 14 (finding 2). |
| 5 5.1 | TV | pass (log); speaker positions not reported | `0xFC`, track 5760. Host log: "Changed virtual audio sink format to [S16 48000 5.1]" and "Opus initialized: 48 kHz, 6 channels". On a resume (UAT step A5) the host switched its Opus encoder to 6 channels but did not change its virtual audio sink. |
| 5 7.1 | TV | pass (log); speaker positions not reported | `0x18FC`. In the UAT (A5) it was a new launch (the host had restarted). |
| 6 Starting and Quitting | TV | pass | Starting: the steps, the 15 s note and Cancel. Quitting: "Quitting Desktop…", then the Library. |
| 6 Starting and Quitting | S22 | not run | The menu Quit on the phone, by touch: the owner did not report it. Quit from Apps passed (UAT step B9). |
| 6 Second device | S22 + TV | pass (other outcome) | The S22 started Desktop, and the TV 2.3 s later. The host held the requests of the TV until the S22 launch ended (`Launched` at 06:54:28.8, the `/launch` of the TV at 06:54:29.1), so the TV got "An app is already running" (Join, Quit and relaunch, Cancel): the outcome of 3.5, step 6, not the 409 retry. Cancel returned to Apps with no error. Join and Quit and relaunch not run. |
| 7 PiP enter and leave | S22 | pass | Home: the windowing mode is `pinned` at once, and decoding goes on (about 40 to 60 frames/s in the decoder window log). Expand, by the owner: the same session, full screen. Enter again and close, by the owner: the stream stopped cleanly, no crash. ADB taps were too slow for the PiP buttons (the owner noted that they hide quickly). |
| 7 USB prompt | S22 | not run | The case "PiP held while the prompt is open" cannot be held open with this receiver: the system's USB dialog opened at 12:06:32.438 and the receiver detached at 12:06:32.667, which closed it. The 8BitDo receiver switches its USB identity by itself (R5a). Unit tests cover the case. The stream after it played normally (HEVC Main10, HDR enabled). On the TV the receiver's permission prompt appeared at the start of the stream (owner). |
| 8 Home, return, resume | both | pass | The stream ends on the device and the app keeps running on the host. Reopening shows Apps with "Desktop running". Start resumes (`Resumed existing game session`), with no conflict. The TV also resumed the session of the S22. |
| 8 Quit, launch at once | TV | pass | `Launched new game session` about 12 s later, no retry needed. |
| 9 Samsung keyboard capture | S22 | pass | The owner, with a hardware keyboard and mouse (UAT step A9): the Windows key with the grab and without it (released with Ctrl+Alt+Shift+Z) was all right, and so was Alt+Tab. Whether the first Tab of Alt+Tab was lost was not reported. |
| 10 testClientConnectivity | S22 | pass | Reached through `connectionTerminated`: while the S22 streamed, the TV joined and quit. S22 `Connection terminated: -1`, no JNI error. The S22 screen showed "Steam Big Picture stopped", "The stream ended. The PC may have quit the app, or the connection dropped.", "Error -1", and Try again, Diagnostics and Close. It had no "blocked ports" text (UAT step C4). |
| 10 findExternalAddressIP4 | both | not applicable (not reached) | `ComputerManagerService.populateExternalAddress` runs the STUN call only when the active network is a VPN (the structure of the inherited Java and of upstream). On the LAN it is never called. The test needs a VPN on the device (finding 3). |
| 10 sendUtf8Text | S22 | pass | The owner typed "ação café" through the in-game menu, Keyboard, System keyboard (UAT step A9), and it arrived right. Whether it reached the native through `ACTION_MULTIPLE` was not read from the log. |
| 10 Controller natives | TV, S22 | pass, backlog U7, U8 | The 8BitDo Pro 3 arrived on both devices, and no JNI error showed. On the TV (Switch mode) the buttons, sticks, triggers, rumble, menu chord, gamepad mouse and quit combo worked (A6). On the S22 (Bluetooth, 8BitDo mode) the layout responded to the pad (A8). The host showed no battery and no gyro (findings U7 and U8). |
| 10 getPendingAudioDuration | both | pass | Step 5. |
| 10 requestIdrFrame | TV | pass | The menu "Refresh the picture": the menu closes, `IDR frame request sent`, and a new SPS follows. Host log: `Debug: type [IDX_REQUEST_IDR_FRAME]`, then "Video worker: issued one immediate bounded recovery IDR". |
| 10 bridgeClLogMessage | both | pass | `Borealis.COMMONC` lines in every stream, such as `Received first video packet after N ms`. |
| 10 Pen | S22 | not applicable | No pen. |
| 11 Logs | both | pass | 23 captures: no `NoSuchMethodError`, `UnsatisfiedLinkError`, `JNI DETECTED` or `FATAL EXCEPTION`, and the crash buffer is 0 on both. The `LimeLog` texts, `main` against the phase on the TV: only the lines of the scenario differ (launch or resume, RFI off, one offline poll, one slow dequeue). |
| 3.28 B7 TV channel | TV | pass | The provider `content read` md5 equals the md5 of the cache file. `abc` gives `FileNotFoundException: not an app id`. |
| 3.28 B8 Resume | both | pass | Step 8, and the TV joining the session of the S22. |
| 3.28 B9 Quit | TV | pass | Step 8. |

### Findings

#### 1. A second device during a launch gets the conflict dialog

- Device: S22 and TV, as in the row of step 6.
- What happens: the host runs `/launch`, `/resume` and `/cancel` one at a time on its launch
  worker (#203, contract 7.3), so the second request waits until the first launch ends. On
  26.10.0-beta.1 the TV then got "An app is already running", not the 409 retry of 3.5. Both
  outcomes are a `pass`.
- The owner decided on 2026-10-28: fix the runbook now (3.5 and 3.27, step 6), and put the
  question whether the same app should join without asking in Sprint 15
  ([roadmap](../roadmap.md#sprint-15-the-stream-screens-and-glass)).

#### 2. Backlog: audio runs on the S22 and on the TV

- Device: S22, stereo, at the first packet after silence and while the stream ends: short runs
  of `Too much pending audio data`, from about 90 ms down to 40 ms.
- The `main` build does the same, so it is not from Sprint 14. The TV did not show it in the
  agent part. It does in the owner's UAT, with the audio of a game (finding U2, below).
- The owner put it in the backlog on 2026-10-28, item (d) of the Sprint 14 block, and moved it to
  [Sprint 17](../roadmap.md#sprint-17-general-fixes) (Audio) the same day.

#### 3. SecOps: `findExternalAddressIP4` with a VPN

- The native is not reached on the LAN (the row of step 10), so this round did not run it.
- The owner put a device test with a VPN on in the backlog on 2026-10-28, and moved it to
  [Sprint 19](../roadmap.md#sprint-19-secops) (SecOps) the same day.

### Owner's UAT (3.28), 2026-10-28

The owner ran the end-of-migration UAT of
[section 3.28](#328-owners-30-minute-gameplay-uat-sprint-14) on the TV and on the S22. The
orchestrator read the logs and ran some steps (marked as agent steps in the notes of a row).
Part A played a turn-based RPG through Steam Big Picture. The UAT found no regression of
Sprint 14. The UAT captures also hold no E-level `AndroidRuntime`, FATAL or JNI line on either
device. The `AndroidRuntime` I and D lines in the S22 capture are the shell `am` and `input` VMs
exiting with result code 0, not app crashes.

#### Block and step results

The rows are the blocks A1 to A13 and the steps B1 to B9 of 3.28, and the owner's extra steps of
the day: C1 (the release build on the TV), C3 (picture-in-picture and the USB prompt), C4 (the
S22 screen when another device quits) and C5 (the gyro and the battery with DualShock 4
emulation). C2, the release build on the S22 (optional), was not reported: see the row of step
1 above. The findings are numbered U1 to U12, to tell them from findings 1 to 3 above.

| Block or step | Device | Expected | Seen | Result | Notes |
| --- | --- | --- | --- | --- | --- |
| A1 Baseline | TV | 720p, 60 fps, 10 Mbps; codec and decoder noted | 720p at 60 fps, HEVC, decoder `c2.mtk.hevc.decoder.lowlatency`, round trip 3 ± 3 ms, loss 0. Session info reads "of 10 Mbps". The sound was normal. | pass, backlog U2 | The overlay was read on a static Steam page, so its measured rate (0.2 Mbps) and its host time ("—") say nothing. The log has audio runs at the start and the end of the stream. |
| A2 Resolution | TV | 1080p at 20 Mbps, 4K at 80 Mbps, smooth | 1080p, Automatic 20 Mbps: host 5.4, 5.7 and 8.2 ms (min, avg and max), round trip 4 ± 1 ms, 12.7 Mbps. 4K, Automatic 80 Mbps: the overlay read `3840×2160 · 60 fps · HEVC`, host 17.7, 27.1 and 35.2 ms, round trip 6 ± 4 ms, loss 0.0 %, 47.2 Mbps, decode 15.7 ms. | pass, backlog U2 | The 4K stream was a resume after a Disconnect, not a start after a Quit. The owner heard audio stutters at 1080p. The log has runs at 07:57:52 to 07:58:04 and at 07:58:16 to 07:58:21 (pending 45 to 65 ms), with no loss. |
| A3 Codec | TV | H.264, AV1 where offered, HEVC; a decoder for each | H.264: `c2.mtk.avc.decoder.lowlatency`, host 4.4, 6.4 and 7.6 ms, round trip 4 ± 1 ms, 11.7 Mbps, decode 6.5 ms. HEVC: host 5.2, 5.5 and 7.6 ms, round trip 3 ± 1 ms, 14.0 Mbps, decode 6.7 ms. | pass, backlog U2 | AV1: not applicable (the host GPU has no AV1 encoder). The owner hears audio loss in the first seconds of each stream (the start run in the log). |
| A4 Frame pacing | TV | four modes play; 59 fps with the limit | Balanced: 60 fps. Balanced with fps limit: 59 fps and the log line "Adjusting FPS target for screen to 59". Smoothest video: 60 fps. No freeze. | pass, backlog U2 | Lowest latency was the baseline of A1. The log has a mid-play audio run at 08:20:00 to 08:20:12, in Balanced. |
| A5 Audio | TV | stereo, 5.1 (`0xFC`), sound on the PC | 5.1: `0xFC`. 7.1: `0x18FC`. Play audio on the PC: `localAudioPlayMode=1` sent. | pass (log), backlog U3; speaker positions and whether the PC also played the sound not reported | On a resume the host switched its Opus encoder to 6 channels but not its virtual audio sink, so Quit before a Channels change stays the rule. 7.1 was a new launch (the host had restarted). The owner: the audio lags the picture in every mode, stereo too. |
| A6 Pad | TV | inputs, rumble, gyro, battery; menu; quit combo | The 8BitDo Pro 3 in Switch mode: buttons, sticks, triggers, rumble, menu chord, gamepad mouse and quit combo all worked. The host emulated an Xbox 360 controller (the default), so it showed no battery and no gyro. | pass, backlog U7, U8 | Gyro and battery were checked again with DualShock 4 emulation in C5. |
| A7 Bitrate | TV | 5 Mbps blocky, 60 Mbps clean | Host log: "Client configured bitrate is 5000 Kbps" (video 2909 Kbps), then 60000 Kbps (video 45452 Kbps). Quality and latency changed as expected. | pass | No "Poor connection to PC" or "Slow connection to PC" notice. Channels stayed 7.1 from A5. |
| A8 Pad | S22 | as A6, Bluetooth | The Pro 3 over Bluetooth arrived in 8BitDo mode, as controller 0, and the layout responded to the pad (owner). Host log: "Gamepad 0 is emulating a DualShock 4 controller, but the client gamepad doesn't have motion sensors active", then "DS4 gyro stale". | pass (pad arrives, layout responds); rumble, overlay figures and battery not reported; gyro not delivered, U8 | No game with rumble at hand. The streams at 10:29 and 10:35 were meant for the Motion fallback check, but no pad reached the host in them, so the fallback path was not exercised. |
| A9 Keyboard and mouse | S22 | typing, mouse, Windows key and grab | Typing, the mouse, Alt+Tab and the Windows key, with the grab and without it (released with Ctrl+Alt+Shift+Z), were all right (owner). "ação café" through the in-game menu, Keyboard, System keyboard (`sendUtf8Text`) arrived right. | pass, backlog U10 | Whether the first Tab of Alt+Tab was lost was not reported. |
| A10 Touch | S22 | Trackpad and Direct gestures | Trackpad and Direct gestures work (owner). | pass | The owner found the game hard to play by touch. |
| A11 On-screen controller | S22 | all controls, Opacity | Works perfectly (owner). | pass | |
| A12 Frame rate | S22 | 30 and 120 fps; 5 and 14 Mbps | 30 fps: host `effective_display_fps` 30, "Client configured bitrate is 5000 Kbps", 31 frames a second in the decoder window. 120 fps: the host display at 120 Hz, 14000 Kbps, 116 to 123 frames a second. | pass | Run by the agent while the owner was away, on Steam Big Picture with no game launched. |
| A13 HDR | S22 | "HEVC 10-bit HDR", right colours | The stream of 11:04 had `hdrMode=1`: SPS Main10, depth 10/10, `Display HDR mode: enabled`, the decoder restarted for the HDR metadata, no Main10 warning. The owner saw "HEVC 10-bit HDR" in the overlay, and the picture was fine. | pass | Two earlier streams (10:56 and 10:58) had no `hdrMode`, because HDR was not on yet. |
| Total play time | TV, S22 | at least 30 minutes (stopwatch, and the SESSION_END durations) | No stopwatch figure was recorded. A1 to A7 (TV) were played. A12 (S22) was run by the agent while the owner was away, on Steam Big Picture with no game. | not run | The notes give no total, and the SESSION_END durations were not added up. |
| B1 Forget | TV, S22 | dialog text; the card goes | TV: the texts were right, and the log has `unpair not confirmed status=404`. S22 (11:41): Forget worked, and the log has `unpair not confirmed status=404` at 11:41:30. | pass | On the TV the host came back only after the app was killed: the known Sprint 17 item. On the S22 Add host (B2) brought the forgotten host back. |
| B2 Add host | TV, S22 | "Not paired" card; the three errors | TV: the three error texts, and "added. Pair it" with the "Not paired" card, were right. S22: Add host worked, and the forgotten host came back through it. | pass, backlog U5, U6 | The three error texts are reported for the TV only. |
| B3 Wrong PIN | S22; TV optional | "The PIN was wrong."; known 409 retry | TV: the log has `unpair not confirmed status=404` at 09:57:31.472, then `PIN_WRONG` at 09:57:31.486, and the screen has no 404 text. Try again twice gave 409 `IN_PROGRESS`, with no loop. S22: `unpair not confirmed status=404` at 11:44:43.491, then `PIN_WRONG` at 11:44:43.493, with no 404 text on the screen. Each Try again, or a tap on the card, showed a PIN for about 1 s and then "Another pairing is already in progress on the PC." The log has one 409 `IN_PROGRESS` request for each attempt (11:44:46, 11:44:47 and 11:44:59), none automatic. | pass, backlog U12 | The known host lockout (Sprint 19). The owner saw it as a loop. After the screen went off and on, the card stayed "Not paired": this closes the open point of section 17 (a pairing with no PIN). |
| B4 Pairing | TV, S22 | "Paired"; Apps open | TV: paired again after the wait and the restart. S22: the owner set the host emulation back to Automatic (the host restarted), then paired: PAIRED at 11:47:11. | pass | The Apps screen after the pairing was not reported. |
| B5 Wake-on-LAN | S22 | "Wake-up sent."; the card turns Online | Not testable in this setup: the PC is on Wi-Fi, and when it sleeps it wakes again at once and drops the Wi-Fi link, so no magic-packet wake can be checked. | not applicable | The test needs the PC on Ethernet (or Wi-Fi wake support) and a sleep that holds. |
| B6 Pinned shortcut | S22 | opens when running; known toast when not | Apps, Add to home screen: the launcher's own dialog (in Portuguese) offered "Steam Big Picture (`<host>`)", and Okay pinned it (`dumpsys shortcut`: pinned for the launcher). The owner: the shortcut works. | pass | The icon, the tap with Borealis not running (the known toast) and the host shortcut were not reported. The TV was not tested (the S22 was used). |
| B7 TV channel | TV | `not applicable`; the poster provider checks | The agent part has it (the row "3.28 B7 TV channel" above): the provider read equals the cache file, and an app ID that is not a number gives `FileNotFoundException`. | pass | From the agent part; the owner's notes have no separate result for it. |
| B8 Resume | TV, S22 | no conflict screen; Home and resume | TV: resumed Steam Big Picture from the Continue row ("Resumed existing game session"), and Disconnect from the menu returned to the Library with "Running on `<host>`". S22: the Continue row read "Running on `<host>`", and Resume resumed it with no conflict. Home with Picture-in-picture off ended the stream and the app kept running, and a new Resume worked. | pass | Run by the agent. |
| B9 Quit | TV, S22 | "Quitting…", then "Nothing running"; retry text | S22, from Apps: a long press on the tile offered "Quit Steam Big Picture" with the line "Unsaved progress in it is lost.". The dialog "Quit Steam Big Picture?" had Cancel and Quit. Quit gave "App quit." and, after 1 s, "Nothing running". Launching again at once gave "Launched new game session", with no retry. | pass | Run by the agent. The menu Quit by touch (owner) was not reported. The TV: see the rows of step 8 and the row "3.28 B9 Quit" above. |
| C1 Release build | TV | pairs and streams for a minute, no error | The release build of `728aae024`, installed again (the owner had uninstalled it), paired at 09:54:04 and streamed from 09:54:22 to 09:55:43. | pass | No error. |
| C3 Picture-in-picture and the USB prompt | S22 | PiP enters, expands and closes; no PiP while the USB prompt is open | PiP: enter, expand and close worked (step 7 above). On the TV the receiver's permission prompt appeared at the start of the stream (owner). On the S22 the system's USB dialog opened at 12:06:32.438, and the receiver detached at 12:06:32.667, which closed it. The stream after it was normal (HEVC Main10, HDR enabled). | pass; held-open case not run | The 8BitDo receiver switches its USB identity by itself (R5a), so "PiP while the prompt is open" cannot be held open with it. Unit tests cover the case. |
| C4 The S22 screen when another device quits | S22 | the stream-ended screen, with no "blocked ports" text | While the S22 streamed Steam Big Picture, the TV joined and quit. S22: `Connection terminated: -1` (the `testClientConnectivity` path), and the screen "Steam Big Picture stopped", "The stream ended. The PC may have quit the app, or the connection dropped.", "Error -1", with Try again, Diagnostics and Close. | pass | No "blocked ports" text. Run by the agent on both devices, with the owner's OK. The screenshot was deleted after it was read. |
| C5 Gyro and battery with DualShock 4 emulation | TV | the gyro moves; the host shows the battery | The host's `gamepad` setting `ds4` took effect. The gyro was not delivered: host log "DS4 gyro stale ... re-requesting motion events". The TV sees the Pro 3 through the USB receiver as a plain HID gamepad with no sensor (`dumpsys input`: no SENSOR class). ViGEmBus emulates a wired (USB) pad, so no battery reaches the host game. | not applicable, backlog U7, U8 | The DualShock 4 emulation worked. The gyro and the battery did not reach the PC because of limits of the device (the gyro) and of the host (the battery), not a change of Sprint 14. The S22 side of the gyro is in A8. |

#### The host

LuminalShine 26.10.0-beta.1 crashed twice on 2026-10-28, with exception `0x20474343`, after the
virtual display cleanup of an ended session: at 06:58:56 (inside the agent part) and at 09:16:06.
Windows wrote a minidump each time, and the host restarted itself. This is the known issue
[luminalshine#204](https://github.com/NortheBridge/luminalshine/issues/204), see the
[roadmap, host-side items](../roadmap.md#host-side-items-luminalshine).

#### Findings for the backlog

The owner put these in the backlog, or in a sprint, on 2026-10-28. None is a Sprint 14
regression. Each one says where it went in the [roadmap](../roadmap.md).

- **U1. Disconnect gives no feedback.** The Library returns at once, and it looks as if nothing
  happened. The owner wants a "Disconnecting from `<app>`…" screen like the Quitting one.
  [Sprint 15](../roadmap.md#sprint-15-the-stream-screens-and-glass), new bullet.
- **U2. Audio runs, on the TV too.** The owner heard stutters at 1080p (A2) and a loss in the
  first seconds of each stream (A3). The log has the runs at the start and the end of a stream,
  and runs in mid-play: A2 (07:57:52 to 07:58:04 and 07:58:16 to 07:58:21, pending 45 to
  65 ms) and A4 (08:20:00 to 08:20:12, Balanced). The network loss stays 0. Roadmap,
  [Sprint 17](../roadmap.md#sprint-17-general-fixes), Audio, "Audio runs". The follow-up of the same day measured them: [Audio follow-up](#audio-follow-up-2026-10-28).
- **U3. Audio behind the picture on the TV.** In every channel layout, stereo too (A5). The owner
  put it in the backlog, with no A/B against `main` ("the aim now is to see that everything
  works as before"). Roadmap, [Sprint 17](../roadmap.md#sprint-17-general-fixes), Audio. The follow-up found the cause, the Bluetooth
  output: [Audio follow-up](#audio-follow-up-2026-10-28).
- **U4. The "Audio effects" text is unclear.** Moved from item (d) to
  [Sprint 15](../roadmap.md#sprint-15-the-stream-screens-and-glass) on 2026-10-28, and from there to
  [Sprint 17](../roadmap.md#sprint-17-general-fixes) (Library and Settings) later the same day.
- **U5. Add host for a host that is already added or paired.** The message does not say so.
  Sprint 17 (Library and Settings), in the existing "Pair it" bullet. It was in Sprint 15 until later
  the same day.
- **U6. The Add host field opens the full keyboard.** A keyboard with `.`, `/` and `:` at hand
  would fit an address better. Moved from item (d) to Sprint 15 on 2026-10-28, and from there to
  Sprint 17 later the same day, in the existing "Pair it" bullet.
- **U7. No pad battery reaches the PC.** The host makes an Xbox 360 controller by default, which
  has no battery, and ViGEmBus emulates a wired DualShock 4. To investigate: first whether Android
  reports a battery for the pad, then the host side. Roadmap, [Sprint 17](../roadmap.md#sprint-17-general-fixes), Pads.
  Later the same day the owner put the VHF driver on the host, which changes the host side:
  [VHF gamepad round, 2026-10-28](#vhf-gamepad-round-2026-10-28).
- **U8. No pad gyro.** The gyro of the Pro 3 works on Windows (Steam's test), but neither device
  exposes it: the Streamer does not, through the USB receiver, and the S22 does not, in the
  pad's 8BitDo mode. To try: Switch mode over Bluetooth on the S22, and the Motion fallback check with a pad
  connected. Roadmap, [Sprint 17](../roadmap.md#sprint-17-general-fixes), Pads. The VHF round of the same
  day looked at both pads again: [VHF gamepad round, 2026-10-28](#vhf-gamepad-round-2026-10-28).
- **U9. A vibration option gives no sample.** When a vibration option is turned on in Settings,
  a short sample vibration would show what it does. Moved from item (d) to Sprint 15 on
  2026-10-28, and from there to Sprint 17 later the same day.
- **U10. No keyboard and mouse combo opens the in-game menu.** Sprint 15, new bullet.
- **U11. TV focus after the host Options sheet.** After Back closed the sheet over the Apps
  screen, no node had focus and the D-pad did nothing until another Back. The owner had left the
  sheet open in B1 and B4. It is Library code, not Sprint 14. Moved from item (d) to Sprint 15 on
  2026-10-28, and from there to Sprint 17 later the same day.
- **U12. The wrong-PIN lockout looks like a loop.** Each Try again, or a tap on the card, showed a
  PIN for about 1 s and then "Another pairing is already in progress on the PC." The log has one
  request for each attempt, none automatic. [Sprint 19](../roadmap.md#sprint-19-secops), the
  wrong-PIN item.

The forgotten host that came back only after the app was killed (B1, TV) is the existing
Sprint 17 item "A forgotten host is not found again until the app restarts"; it has no new entry.
It was a Sprint 15 item until later the same day.

### Audio follow-up, 2026-10-28

The owner put the audio runs (U2) and the audio behind the picture (U3) in the backlog, and asked
for an investigation first, without code changes: an A/B with the build before Sprint 14 on the TV,
and a reading of the code. The orchestrator ran it the same day on the Google TV Streamer, with the
owner's OK, against LuminalShine, on Desktop. No code changed. The decisions that followed are in
the [roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes), under Audio.

#### Method

- Builds: the Sprint 14 debug build from `main` (`a66472e29`), and the debug build of `main` before
  Sprint 14 (`b205ef3fc`). They were installed over each other, with the data kept.
- In each stream the PC played eight short beeps with 3 s of silence between them, then a 60 s tone.
  `dumpsys media.audio_flinger` and `dumpsys audio` were read during the tone. One stream for each row
  of the table, so each figure is from one stream.
- The track path (the fast path, or the normal mixer), the track buffer and the track latency are
  Android's own figures for the track of the app, read from those two dumps. They are not a measure
  of what the ear hears.
- Drops are the lines "Too much pending audio data". Each is a decoded packet of 5 ms that
  `AndroidAudioRenderer` dropped by its 40 ms rule.
- No address, host name or serial is recorded here.

#### Streams

| Build | Output | Video, pacing, channels | Track path | Track buffer (frames) | Track latency (Android) | Drops |
| --- | --- | --- | --- | --- | --- | --- |
| Sprint 14 | Bluetooth A2DP | 720p, fps limit, stereo | fast | 1,024 | 291 ms | 0 |
| Sprint 14 | Bluetooth A2DP | 1080p, Balanced, 7.1 | normal | 16,448 | 615 ms | 103 (101 at the opening of the in-game menu at the end) |
| Sprint 14 | HDMI | 1080p, Balanced, 7.1 | normal | 11,286 | 405 ms | 67 |
| Sprint 14 | HDMI | 720p, fps limit, stereo | fast | 1,024 | 155 ms | 0 |
| Sprint 14 | HDMI | 1080p, Balanced, stereo | fast | 1,024 | 152 ms | 118 |
| Sprint 14 | HDMI | 1080p, fps limit, stereo | fast | 1,024 | 151 ms | 39, all at the first sound |
| Before Sprint 14 | HDMI | 1080p, Balanced, stereo | fast | 1,024 | 163 ms | 378, with a 13 s run in the middle of the tone |

#### What the follow-up found

- **The audio behind the picture is the Bluetooth output.** With the owner's Bluetooth audio device
  connected, the Streamer sent the audio of the stream to Bluetooth A2DP, whose output thread
  reported 270 to 281 ms of latency, against 141 ms for HDMI. The owner turned Bluetooth off and
  judged the sync good ("without the Bluetooth it is great"), in the 1080p, Balanced, 7.1 stream on
  HDMI. Other apps hold their video to match the audio; a game stream does not. Whether the morning
  UAT ran on Bluetooth is not recorded.
- **7.1 on a 2-channel output leaves the fast path (5.1 was not measured).** The track goes to the normal mixer, with
  a buffer 11 to 16 times larger (11,286 and 16,448 frames, against 1,024), which adds about 250 to
  320 ms by Android's figures: 405 ms against 151 to 163 ms on HDMI, and 615 ms against 291 ms on
  Bluetooth.
- **The audio runs are older than Sprint 14.** The build before Sprint 14 dropped three times as
  much in the same condition (1080p, Balanced, stereo, HDMI: 378 drops against 118). The runs follow
  1080p, and Balanced most: there are none at 720p. They come when sound starts again after silence:
  the host sends no audio while the PC is silent (LuminalShine's `continuousAudio` launch option, off
  by default, would send silence). One was a 13 s run in the middle of a sound. Also seen: 101 drops
  when the in-game menu opened, at the end of the 7.1 Bluetooth stream.

#### Code facts

Read in the source at `a66472e29`:

- moonlight-common-c drops the first 500 ms of the audio that it receives. In `AudioReceiveThreadProc`
  (`core/third_party/moonlight-common-c/src/AudioStream.c`), `packetsToDrop = 500 / AudioPacketDuration`.
  A receive timeout after the first packet sets the counter to 0, because it means that the host has no
  queued audio.
- `AndroidAudioRenderer` tries a low-latency track with a buffer of 2 packets first, then a larger
  low-latency buffer, then the same two buffers in standard mode. It skips the low-latency attempts
  when the hardware sample rate is not the one of the stream, or when audio effects are on. It drops
  a packet while 40 ms or more are pending (`PENDING_AUDIO_LIMIT_MS`). Since Sprint 17a the
  limit is 100 ms (see [Audio measurement, Sprint 17a](#audio-measurement-sprint-17a-2026-11-02)).
- Borealis does not send `continuousAudio`: the `/launch` request of `NvHTTP.kt` has
  `localAudioPlayMode` and `surroundAudioInfo`, and not that argument. From Sprint 17a the field
  `StreamConfiguration.continuousAudio` existed, off by default with no caller, so the request still
  did not carry it. Sprint 18a deleted the field, its setter and the query (BORE-75).
- Nothing in the client syncs audio and video. A search of `apps/android/app/src/main` and
  `apps/android/borealis` for `getTimestamp`, `getLatency` and `AudioTimestamp` finds nothing, and
  `AndroidAudioRenderer` is the only code that uses `AudioTrack`.

### Audio measurement, Sprint 17a, 2026-11-02

The before and after runs of the audio runs (roadmap, Sprint 17a, Audio). The method is the one of the
follow-up above, with these details: the streams start from a pinned shortcut to the Library and then
to Desktop, the PC plays the beeps and the tone from one file, and the second half of the day ran with
both devices at volume 1, set by the owner.

#### Method

- Stream: stereo, 1080p, Desktop, LuminalShine 26.10.1. One stream for each row, so each figure is from
  one stream. The PC played eight short beeps (0.2 s, 1 kHz) with 3 s of silence between them, then a
  60 s tone (440 Hz).
- The drops are the lines "Too much pending audio data" in logcat. The track figures are Android's
  dumps (`dumpsys media.audio_flinger` at +55 s into the stream), read on the TV only.
- Builds: the baseline is the debug build of `812fe6831`, the code of `main` before the phase. The
  after rows are the spike APKs and the phase build of `b5dce2dcb` (the limit, and `continuousAudio`
  on or off, as the matrix says), and the final rows are the phase build `8e378ac11` (a 100 ms limit,
  `continuousAudio` off).
- Volume: the baseline rows ran with the output not muted. The owner set both devices to volume 1 in
  the second half of the day, and the after rows ran at volume 1. Muting the output does not change the
  client's drop rule (the orchestrator's note).
- The TV was on HDMI. Its Bluetooth state was not recorded in the baseline. The S22 ran on Wi-Fi.
- No address, host name or serial is recorded here.

#### Baseline (`812fe6831`, 2026-11-02, 04:00 to 04:13 UTC)

| Device | Row | Drops | Clusters (s after the start of play) | Track (TV only) |
| --- | --- | --- | --- | --- |
| TV | 1080p, Balanced | 146 | 69 at the first beep (+6 to +7), 73 in the tone (+36 to +40), the rest singles | fast path, 1,024 of 1,024 frames, 242 ms |
| TV | 1080p, fps limit | 64 | singles across the beeps, 45 at +72 to +74 (tone) | fast path, 1,024 frames, 242 ms |
| S22 | 1080p, Balanced | 140 | 26 at the first beep, 89 at +16 to +17 (beep), the rest singles | not read from the Samsung dump |
| S22 | 1080p, fps limit | 33 | 23 at the first beep, the rest singles | not read |

#### TV matrix (1080p, stereo, volume 1, one row each)

| Build | `continuousAudio` | Limit | Balanced | fps limit |
| --- | --- | --- | --- | --- |
| spike APK v1 | off | 40 ms | 263 | 154 |
| phase build `b5dce2dcb` | on | 40 ms | 406 (133 at the start) | 222 (89 at the start) |
| spike APK v2 | off | 100 ms | 14 | 1 |
| spike APK v3 | on | 100 ms | 37 (31 at the start) | 0 |

On the TV Balanced row, `continuousAudio=1` raised the drops at both limits (263 to 406 at 40 ms, 14 to
37 at 100 ms). At 40 ms the two rows also had runs in the tone: a 9 s run in the Balanced row, and 118
drops in one run in the fps limit row. Owner decision (2026-11-02): the limit at 100 ms, and
`continuousAudio` off.

#### Final rows (phase build `8e378ac11`: 100 ms, `continuousAudio` off, volume 1)

| Device | Baseline Balanced | Baseline fps limit | Final Balanced | Final fps limit |
| --- | --- | --- | --- | --- |
| TV | 146 | 64 | 4 | 1 |
| S22 | 140 | 33 | 15 (11 at +4 s) | 29 (17 at one second, at the start) |

On the S22 Balanced row the owner heard four crackles when the mouse started to move, and then none.
Most of the S22 drops come at the start of the stream (11 of 15, and 17 of 29).

#### Repeated rows

- Baseline, S22 Balanced: the first attempt did not start the stream (the tap missed). The rerun is
  the valid row.
- After rows, TV (`b5dce2dcb`): both first attempts did not start the stream, because the 8 s wait
  after a fresh install was too short. The run script then waits 14 s.
- Final rows, S22 fps limit: the first attempt was invalid, because the owner left the stream by
  accident with the sound on the PC.
- Final rows, TV Balanced: the first attempt did not start the stream.
- The S22 went offline at the end of its last row, before its settings were restored. The owner
  reconnected it, the settings were restored to 720p with frame pacing "cap FPS", and the test
  finished.

### VHF gamepad round, 2026-10-28

LuminalShine 26.10.0 replaced the ViGEm gamepad bus with a new virtual gamepad driver, VHF
(Nonary's `libvirtualgamepad`), and 26.10.1, the version the PC runs, keeps it. See the
[host contract, section 13](../host-contract/luminalshine.md#13-input). The owner installed the
driver on 2026-10-28, and the orchestrator ran a pad round the same day on the Galaxy S22 and on
the Google TV Streamer, with the owner operating the pads and the devices, against LuminalShine
26.10.1. The builds were debug builds of the Sprint 14 code, and no code changed. The round did
not repeat the steps of [section 3.27](#327-sprint-14-checks): it looked at what the new host does
with the pads that the earlier rounds used. The decisions that followed are in the
[roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes), under Pads.

#### Setup

- The driver is VHF driver 0.1.0.53 (protocol 2). The owner installed it with Windows PowerShell
  5.1 (`powershell.exe`), after an attempt in PowerShell 7 failed with "Class not registered"
  from `Get-WindowsDriver`. For a portable package the host's driver guide asks for elevated
  64-bit Windows PowerShell (`docs/virtual-gamepad-driver.md:23-27` at `dba21a9e`); the round
  did not record whether the owner used that package or the installer.
- After a restart of the host, at 16:07, its log read "virtual gamepad driver is available (up
  to 16 controllers; offers Xbox Series, Xbox One, DualSense, DualShock 4, Switch Pro)".
  ViGEmBus stayed installed and was not used.
- The pads: an 8BitDo Ultimate 2 (USB ID `2DC8:6012` in D-input, on its 2.4G receiver or over
  Bluetooth) and an 8BitDo Pro 3 on its 2.4G receiver in Switch mode (`057E:2009`, "Nintendo
  Switch Pro Controller").
- No address, host name, serial or MAC is recorded here.

#### Galaxy S22

- **Ultimate 2 over Bluetooth.** Android sees a generic HID gamepad: `Has Vibrator` is false, and
  there is no sensor and no battery. The host created "VHF gamepad 0 as an Xbox Series
  controller on the XInput path". PC pad testers name it "Xbox 360 Controller (XInput STANDARD
  GAMEPAD)", the XInput API's own name for the pad, not the profile the host created. The owner
  found that the buttons, the sticks, the triggers, the D-pad, Home (short and held), the Select and
  Start menu, the Start hold and the quit combo all pass. Rumble from a game (Steam) reaches the
  client ("Rumble on gamepad 0: 7d70 7d70") and vibrates the phone, because the fallback is on, as
  before. Chrome's pad tester produced no rumble at all (inconclusive).
- **Pro 3 on its receiver, in Switch mode.** Android: `Has Vibrator` false, no sensor and no
  battery. The host created "VHF gamepad 0 as a Switch Pro Controller". Rumble reaches the
  client ("ae13 ae13") and vibrates the phone. Everything else passes (owner).
- **Why the pads do not vibrate themselves.** The kernel of the S22 has `CONFIG_HID_NINTENDO=y`
  without `NINTENDO_FF`, and the Ultimate 2 over Bluetooth is a generic HID device. The kernel does
  have `XPAD_FF=y` and `PLAYSTATION_FF=y`, so an XInput pad or a PlayStation pad would vibrate. It
  is not a change of Borealis or of the VHF host.
- **Unrelated.** One stream ended at 16:22, when the S22 switched networks by itself: the client
  logged "Resetting PC state for new available network", then an ENet unexpected disconnect, and
  the host logged "CLIENT DISCONNECTED" and did not restart.
- **Seen again.** Bursts of "Too much pending audio data" on the S22 at 720p. They belong to the
  audio item of [Sprint 17](../roadmap.md#sprint-17-general-fixes).

#### Google TV Streamer

- **Ultimate 2 on its receiver, with the pad in D-input.** The receiver shows `2DC8:6012`
  ("8BitDo Ultimate 2 Wireless Controller for PC"). Android: `Has Vibrator` false, no sensor and no
  battery. The Borealis USB driver does not claim it, because it takes XInput devices only. The host
  created "VHF gamepad 0 as an Xbox One controller on the XInput path". It is Xbox One here, and it
  was Xbox Series on the S22 with the same pad over Bluetooth. The source returns Xbox One only
  for the host setting `gamepad = xbox_one`, and the round did not read that setting (see the
  [host contract, section 13](../host-contract/luminalshine.md#13-input)). Rumble reaches the client
  many times ("7d70 7d70") and is lost: Android exposes no vibrator for the pad, and the TV has none.
- **The TV remote.** The remote (Google TV Remote Keyboard) got a controller context and "Assigned
  as controller 0" when it was pressed during the stream. This is the broad stream rule of
  Sprint 13.
- **The owner's note.** The Pro 3 receiver has no XInput mode, and XInput pads do not work in the
  rest of Android (other apps), so the owner keeps the pads in D-input or Switch mode.

#### Kernel facts

The kernel configuration of each device:

| Device | `HID_NINTENDO` and `NINTENDO_FF` | XInput (`xpad`) force feedback | `PLAYSTATION_FF` |
| --- | --- | --- | --- |
| Galaxy S22 | `HID_NINTENDO=y`, `NINTENDO_FF` not set | `XPAD_FF=y` | `y` |
| Google TV Streamer | `HID_NINTENDO=y`, `NINTENDO_FF` not set | `JOYSTICK_XPAD=y`, `XPAD_FF` not set | `y` |

So only PlayStation pads get rumble from Android on the TV. XInput rumble on the TV works only
through the Borealis USB driver, with the receiver in XInput mode (`2DC8:310B`), as in earlier
rounds. On the S22 an XInput pad or a PlayStation pad would vibrate, and a Nintendo pad would not.

#### Not tested

- The XInput receiver in this round, and two pads together.
- Trigger rumble, and keyboard and mouse on the TV.
- Battery and gyro: Android reported no battery and no sensor for any of the pads, so the
  client had nothing to send. The host made an Xbox Series, an Xbox One and a Switch Pro
  Controller, not a DualShock 4 or a DualSense.
- The Win+Tab check against Windows' Task View on purpose, for Home held, is still to do
  ([roadmap, Sprint 17](../roadmap.md#sprint-17-general-fixes), Input).

#### Backlog item (owner, 2026-10-28)

The owner sent this to the backlog sprint, Sprint 17 (Pads), the same day. Pads in D-input or Switch
mode get no rumble on Android: the S22 and TV kernels have no `NINTENDO_FF`, the TV has no
`XPAD_FF`, and the 8BitDo D-input identity is generic HID. Rumble reaches Borealis and then goes to
the phone (the fallback) or nowhere (the TV). XInput mode gives rumble only through the Borealis USB
driver, and the owner says XInput pads do not work in other Android apps. A possible fix to
investigate: extend the Borealis userspace USB driver to the Switch Pro receiver (`057E:2009`, the
Pro 3 dongle; rumble, and maybe gyro and battery from the `0x30` reports) and maybe to the 8BitDo
D-input receiver (`2DC8:6012`), the way it handles XInput today. Also check why the XInput receiver
(`2DC8:310B`) is not usable outside Borealis on the TV (the `xpad` device match on that kernel).

### Incidents

Borealis was opened over Instagram once on the S22, because the script did not check the focus
before `am start`; the scripts check it now. A script pressed OK on "Show hidden apps" on the
TV; it was toggled back at once, and `HiddenApps.xml` is empty and unchanged.

### Not run and owner items

- Not run, or not reported, in the owner's part:
  - The overlay figures on the S22 (only the codec line of A13 was seen), and the menu Quit on
    the S22 by touch.
  - The USB prompt held open while Picture-in-picture is asked for: the 8BitDo receiver closes
    the dialog itself (C3). Unit tests cover the case.
  - The speaker positions of 5.1 and 7.1, whether the PC also played the sound with Play audio on
    the PC (A5), and the hearing on the S22.
  - The rumble and the overlay figures of A8 (no game with rumble at hand), and the Motion
    fallback check with a pad connected (finding U8).
  - The Wake-on-LAN of B5: the PC needs Ethernet, or Wi-Fi wake support, and a sleep that holds.
  - The icon, the cold start toast and the host shortcut of B6, and B6 on the TV.
  - The total play time: no stopwatch figure was recorded.
- The Join and Quit and relaunch answers of the second device (3.5, step 7).
- `findExternalAddressIP4`: it needs a VPN on the device (finding 3).
- The release APK on the S22: blocked by the dry-run build that is installed (C2 was not
  reported). The owner decides whether to uninstall that build.
- Left on the devices, for the owner: the release build, installed and paired on the TV, and the
  pinned Steam Big Picture shortcut on the S22 launcher.

## 20. Results: Sprint 15

This section holds the results of the Sprint 15 device round and of the owner's acceptance test (UAT). The
agent part ran on the Google TV Streamer on 2026-10-29, with the owner's OK: the drop check of #105 at about
19:40, and the TV part of [section 3.29](#329-sprint-15-checks) at about 21:35. A run with two clients for
LuminalShine #201 followed at about 23:31, on both devices. The owner's UAT
([section 3.30](#330-owners-20-minute-uat-sprint-15)) ran by hand on the TV and the S22, late on 2026-10-29 and
on 2026-10-30. No step failed outright. Every step of the UAT passed except two partial results, U6 and U7, and
three decisions of the owner, which changed the code afterwards (see the UAT below). The head of the phase,
`4429af309`, holds those three changes, and its only device check so far is a look at the Appearance rows on the
TV. The findings went to [Sprint 17](../roadmap.md#sprint-17-general-fixes) and
[Sprint 18b](../roadmap.md#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling), and the host data to the
[host-side items](../roadmap.md#host-side-items-luminalshine) of the roadmap.

### Setup

- Builds:
  - The debug build of `2e76dfcfb` for the drop check of #105 on the TV.
  - The debug build of `1455bcf0a` for the TV part of 3.29, for the #201 run and for the owner's UAT. It was
    on both devices: installed on the TV on 2026-10-29 at about 21:35, and on the S22 at about 22:44 (the package
    manager's `lastUpdateTime`, 22:44:38, read right after the install; the S22 log of the #201 run starts the
    app on `commit=1455bcf0ac18` at 23:29). It is
    the phase head after the docs of wave 4. Its Kotlin differs from `2e76dfcfb` only in comments, so it
    behaves as that build.
  - The TV got both builds with `install -r`, so its data stayed, and the embedded commit was checked.
- Devices: the Google TV Streamer over wireless ADB, and the Samsung Galaxy S22 (adb over Wi-Fi in the #201
  run). They are the two devices of [section 19](#19-results-sprint-14).
- Host:
  - LuminalShine 26.10.1 for the drop check and the TV part of 3.29.
  - From 2026-10-29 22:30 to 2026-10-30 00:04 the PC ran a diagnostics nightly of LuminalShine
    (`0.0.5-nightly`, commit `2f3da177`), which changes the logs only, with the per-client display and the
    debug log. The #201 run was on it. From 00:04 the PC ran 26.10.1 again, and the crash at 00:21:40 was on
    26.10.1. The owner's UAT ran around those hours, so its host was 26.10.1 and, before 00:04, the nightly.
  - The TV clock ran about 2.9 s ahead of the host's, so the spans between host lines are compared, not the
    wall times.
- The drop method, as in 3.29, step 7:
  - TV: the networking of the app alone was blocked with `cmd connectivity set-chain3-enabled true` and
    `cmd connectivity set-package-networking-enabled false <package>`, so adb stayed up, and it was restored
    right after the popup showed. The video kept decoding for about 3 s after the block.
  - S22: a host-side end. In the #201 run, the Quit of the second client stopped the first client's session.
    On 2026-10-29 a Disconnect of the client from the host's Web UI gave an ENet error -1 and a copy of the
    frame ([ADR 0061](../adr/0061-glass-and-the-animated-background-in-the-stream.md), the measurements).
- No capture of the stream was made. The screen was read with `uiautomator dump`, and the rest from logcat
  and the host log. The TV was put to sleep with `KEYCODE_SLEEP` at the end.
- No address, host name, serial, PIN or client name is recorded here.

### Results

The agent part on the TV, one row for each step of [section 3.29](#329-sprint-15-checks) that it ran.

| Step | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| 1 Quit popup | TV | pass | "Quit Desktop?" with the wording for Desktop. Cancel had the focus. Back closed only the popup, and the focus returned to the Quit row. |
| 1 Quit, Desktop (twice) and Steam Big Picture (once) | TV | pass | "Quitting `<app>`…" at the confirmation, then the Library with "App quit." and "Nothing running". The stage lines came in order. No `E … Connection terminated: -1`, no `Duplicate finish request`, no `Frozen frame` line, and one `activity finished` for each. |
| 1 Quit from the Apps sheet, no stream | TV | pass | `quit cancel answered ms=599`, `quit check answered ms=72`, no stream lines. On 2026-10-29 at 19:45, in the drop check, `/cancel` answered in 466 ms and the check in 74 ms. |
| 2 Disconnect | TV | pass | Steam Big Picture. `disconnect accepted` to `activity finished` took 1.03 s (the stop took 281 ms, so the floor of 1 s held). The Library said "Disconnected. Steam Big Picture is still running on the PC.", and the app kept running. The dump takes over a second, so the Disconnecting screen itself was not caught. |
| 3 The menu with no lateral movement | TV | pass (D-pad); owner check for OK | Right and Left on "Back to stream" and on Gamepad mouse left the focus where it was. Down walked every row in order to Quit. Whether OK cycles an option is not visible in the view tree (no selected state), so it is an owner check. |
| 7 The failed popup | TV | pass (build `2e76dfcfb`); the frame is an owner check | See the drop check below. The code is unchanged since, apart from comments. |
| 8 End | TV | done | `KEYCODE_SLEEP`. |

Quit timings on the TV, from the client log, on 26.10.1:

| App | `since_quit_ms` | Stop, ms | `cancel answered ms` | `check answered ms` | Confirmation to the Library |
| --- | --- | --- | --- | --- | --- |
| Desktop | 304 | 209 | 5931 | 123 | about 6.1 s |
| Steam Big Picture | 183 | 231 | 5603 | 188 | about 5.8 s |
| Desktop | 177 | 337 | 5960 | 82 | about 6.1 s |

On the host, the join of the last session ran the `rtsp_session_end` virtual display cleanup in each Quit,
and its `Display helper: transactional REVERT` took 5.08 s, 4.83 s and 5.35 s, which is most of the time of
`/cancel`. `Session ended` followed within about 0.2 s. The Quit of Steam Big Picture then ran its undo command
(`steam://close/bigpicture`), which returned at once. There was no `Successfully requested the app to exit` line
(Desktop has no process, and Big Picture is closed by its undo command) and no second cleanup
(`app_termination` or `cancel`). The host did not crash in these four session ends. This is the data for
[luminalshine#217](https://github.com/NortheBridge/luminalshine/issues/217): on 26.10.1 each Quit took 5.6 to
6.0 s in `/cancel`, and about 5 s of it was the revert of the display helper in the join of the last session.
It is under the 10 s limit of 3.29, step 1.

#### The drop check of #105 on the TV (2026-10-29, build `2e76dfcfb`)

Desktop over HEVC, decoder `c2.mtk.hevc.decoder.lowlatency`. The popup stood over the stream after the
networking of the app was blocked.

- The block was made at 19:42:41, and the video kept decoding until 19:42:44.278.
- `Frozen frame requested width=480 height=270` was logged 16 ms before `Connection terminated: -1`. The stop
  of input, audio, video and control took 231 ms (`connection stop done ms=231`). `Frozen frame copied ms=314`
  came after the stop of the decoder, and the copy still worked.
- The popup read "Desktop stopped", with "The stream ended. The PC may have quit the app, or the connection
  dropped.", "Error -1", Try again (focused), Diagnostics and Close. Back closed it, and the Library showed
  Desktop running. Quit Desktop from the actions sheet followed (the row above).
- The frame behind the popup was not captured, so what it looked like was left to the owner.

#### The run with two clients for luminalshine#201 (2026-10-29)

The agent ran it on a diagnostics build of the host to look at
[#201](https://github.com/NortheBridge/luminalshine/issues/201), with the build of `1455bcf0a` on both devices:
client A on the S22 and client B on the TV, both on Desktop. It was not a step of 3.29, and it is a host
observation, not a check of Borealis. The issue was open on 2026-10-29, and this run does not decide whether
the case it describes is fixed.

| Step | Result |
| --- | --- |
| A starts Desktop | A streams. |
| B joins from the Library tile (the user's resume choice) and chooses Disconnect, three times, each stream 10 to 60 s | A did not drop on any of the three. The host stopped only B's session each time (`enet_disconnect`, active sessions 1), and A's decoder kept running. |
| B joins again and chooses Quit (`/cancel`) | The host stopped both sessions with `reason=explicit_cancel`, and `/cancel` answered in 5706 ms. A dropped with `Connection terminated: -1` at the moment the cancel stopped its session, and showed the error popup over the frozen frame ("Desktop stopped", Error -1) until the agent pressed Back. |

For #105 on the S22, in that drop: `Frozen frame requested` came 8 ms before `Connection terminated: -1`, and
`Frozen frame copied ms=76`.

### Owner's UAT (3.30), 2026-10-30

The owner ran the 20-minute UAT of [section 3.30](#330-owners-20-minute-uat-sprint-15) by hand on the TV and the
S22, on the build of `1455bcf0a`, which was on both devices (see the setup). Every step passed except two partial
results, U6 and U7, and the owner made three decisions, which are in the code now
([ADR 0061](../adr/0061-glass-and-the-animated-background-in-the-stream.md), decision 11), and the owner's review
of the 53 screenshot references of the phase (gate G1) made no other mark.

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| U1 Quit and the popup | TV | pass, with decision 1 | The Quit popup looked like a hole: see decision 1 below. |
| U2 The menu without lateral movement | TV | pass | No note. |
| U3 Disconnect | TV | pass | No note. |
| U4 The look | S22 | pass, with decisions 2 and 3 | The row for the background before and after the stream is dropped, and the other row is renamed: see decisions 2 and 3 below. |
| U5 The dropped stream | S22 | pass | The popup over the frame and Back were right, in the owner's words. |
| U6 A second device | TV, S22 | partial | A tap on the running app entered directly. That is a resume choice and the design ([3.29](#329-sprint-15-checks), step 5, first bullet), so that part passes. The path that asks (a pinned shortcut, or Start on another app while one runs) is not confirmed: the owner said it "just entered directly", and it is not known which entry they used. The agent's retest of the question for another app is void: the host crashed and the running app was gone (see The host below). A device check in Sprint 17. |
| U7 The keyboard and the mouse | S22 | partial | Ctrl+Alt+Shift+M opens the menu: pass. The Back hold of the mouse did not work with the owner's mouse: its side Back button arrives as a right click, which is finding (b) below. It is not known whether "Mouse back and forward buttons" was on. The raw-event capture is in Sprint 17. |

The three decisions:

1. **The popups over the game.** The Quit popup looked like a hole (U1): its panel of 40 % glass was almost
   transparent, and the scrim of 72 % turned the background black. The owner chose, separately, to change the
   error popup over the frozen frame the same way, because it shares `StreamDialog`. Now the scrim of a
   popup over the game is the page at 35 % (`STREAM_SCRIM_ALPHA`, the scrim of the side panel), and the panel
   is 85 % of the surface (`POPUP_TINT_PERCENT`), solid where the rules say. Over the background outside the
   game, ADR 0057 decision 8 is unchanged. On the 85 % panel over white, the text keeps 4.5:1 without any halo
   (ink 9.50:1, ink-2 6.74:1, accent-soft 6.20:1, danger-ink 5.01:1). The halo stays, and the owner may drop it
   later.
2. **The option "Background before and after the stream" is dropped.** The screens outside the game follow the
   Background of the Library: its style, Off, Reduce motion and the battery saver. A clip still shows its still
   while the stream holds the decoder, and every style is held still under the conflict dialog and the error
   popup, where the host blurs. A value stored under the old key is ignored and stays in the DataStore file.
3. **"Menu glass in the stream" is "Stream menu style", Blurred or Solid.** The stored ids and the default are
   the same.

The code of these three changes is the merges `4dabac9db` (decision 1) and `1d73bc0b7` (decisions 2 and 3), and
the phase head `4429af309`. The only device check of them is the Appearance rows on the TV (see Not run), so the
owner's next device check looks at the new scrim, the new panel and the screens that now follow the Library.

### The host

LuminalShine 26.10.1 crashed again on 2026-10-30 at 00:21:40, right after the line "Virtual display cleanup:
finished": the signature of [luminalshine#212](https://github.com/NortheBridge/luminalshine/issues/212). The
owner has the fix pull requests #213 and #215. The agent's retest of "another app" in 3.29, step 5, was void
because of the crash, so that step has no valid device result in this round.

### Findings for the backlog

The owner listed these for the backlog on 2026-10-30: (a) and (b) from the UAT, (c) to (f) from the gates and
reviews of the phase. Each one says where it went in the [roadmap](../roadmap.md).

- **(a) A line at the bottom edge of the video on the TV.** A purple and cyan line with white blocks showed at
  the bottom edge of the video, once, with Steam Big Picture, and went away by itself. The owner has a photo. The
  stream that showed the line has no log. The decoder log of the #105 stream on the TV shows an input crop of
  319 x 239 and then a format change to 1280 x 720 at its start, and the four streams of the TV part of 3.29
  start with the same input crop, so the crop change is no sign by itself. The cause is not known.
  [Sprint 17](../roadmap.md#sprint-17-general-fixes), Video and the stream screens.
- **(b) The side Back button of the owner's mouse arrives as a right click.** It is why the Back hold of U7 did
  not work with that mouse. The inherited path turns a Back key from a mouse source into a right click while
  "Mouse back and forward buttons" is off. With it on, only a real `BUTTON_BACK` opens the menu after 1 s. It is
  not known whether the setting was on in U7. A raw capture of the events of that mouse is needed. Roadmap,
  [Sprint 17](../roadmap.md#sprint-17-general-fixes), Input.
- **(c) Two flaky tests, seen once each under load.** `StreamChromeHostFrozenFrameTest` (a Robolectric
  `NullPointerException` before the body of the test) and `StreamBackTest` "back opens the menu…" (the timing of
  `menuHintShown`). Roadmap, [Sprint 18b](../roadmap.md#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling), test and
  tooling items.
- **(d) Duplicated pixel helpers in the tests.** `ui/glass/PixelSupport.kt` and the private copies in
  `DialogOverBackgroundTest` and `DialogOverBackgroundApi30Test`, and the copies of `assertNear`. Roadmap,
  [Sprint 18b](../roadmap.md#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling), test and tooling items.
- **(e) The orphan DataStore key of the dropped option.** `borealis_stream_background` stays in the file where an
  earlier build stored it, and nothing reads it. Roadmap, [Sprint 17](../roadmap.md#sprint-17-general-fixes),
  Library and Settings.
- **(f) The known limits of the code of Sprint 15.** The focus casing cut by the scroll clip, the faint tail
  of the halo, the frozen frame after a rotation, the pending copy with no time cap, a phone in landscape, the
  checks that Robolectric cannot make, `handleBack` for the Failed phase and the two untested branches, and the
  test fixtures. Each has a place now: roadmap, [Sprint 15](../roadmap.md#sprint-15-the-stream-screens-and-glass),
  "Known limits of the code", which names the sprint of each.

### Not run and owner items

- No result is recorded here for these steps of 3.29, which the TV part of the agent did not run and the UAT
  does not repeat. They are for the owner's next device check, and the owner decides which to run:
  - the start with a clip style on the TV (step 6, first bullet): three starts with the clip and three with the
    style Off, and no `W Borealis.APP: Background video failed`. It is the check of the risk that the clip
    competes with the decoder of the stream;
  - Disconnect on the S22 (step 2);
  - the combos other than Ctrl+Alt+Shift+M (step 4): Ctrl+Alt+Shift+Z and Q, a short press of the mouse Back
    button, and a held right click;
  - the taps on the segments of the menu with touch and with a pad on the S22 (step 3);
  - the S22 Quit with TalkBack and its tap outside, and the S22 Quit timings;
  - the hint with the keyboard and the mouse;
  - the second device in both orders and the Try again flows;
  - Transparency Off, High contrast and an HDR stream by eye;
  - the drop before the first frame, and a drop on the S22 by `cmd connectivity`.
- The question for another app (step 5, third bullet), because of the host crash.
- The path of the second device that asks (a pinned shortcut, or Start on another app while one runs), which U6
  did not confirm.
- The Back hold of the mouse with a mouse that sends a real `BUTTON_BACK` (U7).
- The look of `4429af309`, which holds the UAT adjustments, on a device. It was checked on the TV only for the
  Appearance rows: the TV shows "Stream menu style", Blurred, and no stream background row. The new scrim and
  panel, and the screens that follow the Library, are the owner's next device check.
- Left on the devices: the S22 has the build of `1455bcf0a`, and the TV has the debug build of `4429af309`, which
  was installed for the check of the Appearance rows on 2026-10-30 (the TV log reads `commit=4429af30927e`).

## 21. Results: Sprint 16

This section holds the Sprint 16 device round, [section 3.31](#331-sprint-16-checks), on the Google TV Streamer
and the Samsung Galaxy S22, on the debug build of `baf64f5dc`. The agent part ran on 2026-11-01 from 10:35 to
11:45, and at 17:48 for the 409/503 run of step 3. The owner listened to the sound of steps 5 and 7 with the agent
from 17:55 to 18:08, and reported the other owner steps later the same day.

No step failed on the client side. In short:

- Pass: steps 1 to 9, 12, 14 and 15; step 11 except the retry after a wrong PIN; the mouse part of step 13; the pad
  buttons and the rumble on the XInput dongle of step 16. The picture of steps 4 and 5 was judged perfect by the
  owner. The sound of steps 5 and 7 plays after each start, with crackling on the S22 (finding 4).
- Not run: the leave before the launch request and the start after a failed native start (step 3); Wake-on-LAN
  (step 10), because the PC does not go to sleep; the stylus part of step 13 (no stylus reported); the battery
  and the device change of step 16 (not reported).
- Not applicable: the 409/503 retry of step 3, for which LuminalShine 26.10.1 answers 400; HDR on the TV, whose
  display has no HDR; AV1 Main10 on both devices; the GFE part of step 3; the trigger motors of step 16 (no GIP
  pad); DeX (step 17), which the owner does not have.
- Known, host side: the retry after a wrong PIN in step 11,
  [luminalshine#216](https://github.com/NortheBridge/luminalshine/issues/216).
- Findings: the TV started the round unpaired, host side (1); a leave during the start does not stop the first
  launch request, Sprint 17 (2); the host retries a virtual display after each unclaimed-launch rollback, host
  side (3); the S22 sound crackles, the known audio runs of Sprint 17 (4). None is a Sprint 16 regression.

### Setup

- Build: the debug build of `baf64f5dc`, made in the task worktree with `:app:assembleDebug`. It was installed with
  `install -r`, so the data stayed: on the TV at 10:38:48 and on the S22 at 10:59:01. The first log line reads
  `commit=baf64f5dc136` on both devices. Before the round both had earlier debug builds, installed on 2026-10-30.
- Devices: the Google TV Streamer over wireless ADB, and the S22 over USB.
- Host: LuminalShine 26.10.1, commit `dba21a9e` (the log header). Its log segment began on 2026-10-31 at 13:23:50,
  and the host did not restart or crash during the round.
- Clocks: the TV ran about 2.4 s ahead of the PC, and the S22 about 3.3 s ahead (each measured with five
  `date` reads over adb). Host and device times below are each in their own clock.
- Sound: a Windows sound was played on the PC in a loop during the streams of steps 5 and 7.
- Method: logcat was captured whole (not only the tags of 1.4) and grepped. The screen was read with masked
  `uiautomator` dumps on the TV, and on the S22 only in portrait. Inside an S22 stream, the stream was driven
  by keys (Ctrl+Alt+Shift+Q to disconnect) and checked from logcat. Quit on the S22 used the Apps sheet after a
  Disconnect (see the observations). The audit trail was read from the app's `audit.db` with `run-as`. No capture
  of a stream was made.
- Crash buffers: `logcat -b crash` was cleared at each install and was empty on both devices at 11:47.
- No address, host name, serial, PIN or client name is recorded here.

### Results

| Step | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| 1 App list after polls | TV | pass | Apps open for 3 min 19 s: 12 dumps from 10:42:30 to 10:45:49 all list Desktop and Steam Big Picture. 7 app-list polls ran in that time. |
| 1 App list after polls | S22 | pass | 12 dumps from 10:59:45 to 11:02:40, all whole. |
| 1 Resume from the Library | TV | pass | After Disconnect, a tap on Desktop showed "Starting Desktop" (the name of the cached list), the choice was logged as `running app joined on the user's choice`, and `/resume` started the stream. |
| 1 An HDR app resumes in HDR | S22 | pass | With HDR on, the start and the resume after Disconnect both logged `Display HDR mode: enabled` and `HEVC SPS: profile=Main10 chroma=4:2:0 depth=10/10`. The audit reads `hdr=true` for both `SESSION_START` entries. |
| 2 mDNS after leaving the app, three times | S22 | pass | Home, 60 s, then open again, three times from 11:33 to 11:37. Each time: `NSD: Service discovery stopped`, then `started`, and the host appeared and resolved within 0.1 s. The host was Online each time. There was no `RejectedExecutionException` and no `is gone already` warning. |
| 2 Add host by address | S22 | pass | The address of the PC: the poll found the host, and it merged into the existing record (same UUID). The list still shows the host once, Online. |
| 2 Add host, no answer | S22 | pass | An address where nothing answers: "Unable to connect to the specified computer…" under the field, and no host was added (the database still holds 2 records). The host that mDNS found stays listed. |
| 3 Back on the Connecting screen | TV, S22 | pass for the client | The Library, with no failure screen, no error popup and no `<stage> failed` line. The audit has a `LAUNCH_ATTEMPT` with no `SESSION_START` for each leave. No pad was connected, so the controller handler had nothing to release. See finding 2 for the request that still reached the host. |
| 3 The host launched nothing | TV, S22 | not run | A leave before the launch request could not be produced: the request reached the host 0.5 to 0.8 s after the stream activity started, before any Back sent by adb. In each of the five leaves of the round the host launched the app and rolled it back 10 s later (finding 2). No GFE host is at hand: `not applicable` for the GFE part. |
| 3 Start again at once, then a second stream | TV, S22 | pass | TV: the next start at 10:52:13 showed its first video 14 s after the tap, then Disconnect and a resume started too. S22: the same at 11:30:12 and 11:30:45. No hang. |
| 3 Leave during a 409 or 503 retry | TV, S22 | not applicable on this host; the conflict path passes | The TV was in use from 11:02 (the Home key, then another app opened from the launcher, with the Borealis process alive), so this ran at 17:48 with the owner's OK, the S22 over wireless ADB. The S22 started Desktop and left, so the host held an unclaimed launch, and the TV started Desktop 3.8 s after the S22. The host answered the TV's `/launch` within 2 s with 400 "An app is already running on this host", not 409 or 503, as in [section 19](#19-results-sprint-14), finding 1. The TV showed "An app is already running" with Cancel focused; Cancel returned to Apps (`choice=CANCEL`), with no error and no `/cancel`. The next TV start, at 17:50:04, streamed (first video about 7 s later), and its Quit ended in the Library. No ANR, and the crash buffers were empty on both devices. |
| 3 Disconnect on the Starting screen | TV, S22 | pass, with a note | The Starting screen offers Cancel only, and Ctrl+Alt+Shift+Q does nothing before the stream starts. Back while the host prepared `/resume`: the Library within about 0.5 s on the TV (10:53:39) and in 11 ms on the S22 (11:31:27), with no failure screen. |
| 3 Start after a failed native start | TV, S22 | not run | No stage failure happened in the round. |
| 4 HDR and the decoder start | S22 | pass; the owner judged the picture perfect | HEVC Main10 with HDR on; HDR off gave `Display HDR mode: disabled` and an 8-bit Main stream. Decoder `c2.qti.hevc.decoder.low_latency`, `Found Adreno GPU: 730`, `No AV1 decoder found`, no `Skipping decoder that throws for its capabilities`. The HDR start restarts the decoder for the HDR metadata, as since Sprint 3 (`Restarting the decoder to apply HDR metadata`). |
| 4 HDR and the decoder start | TV | not applicable for HDR; decoder pass | The TV display reports no HDR types (`mSupportedHdrTypes=[]`), and HDR is off in its settings. Decoders `c2.mtk.hevc.decoder.lowlatency` and `c2.mtk.avc.decoder.lowlatency`, `No AV1 decoder found`, no Adreno line (PowerVR GPU), no skipped decoder. |
| 4 AV1 Main10 | TV, S22 | not applicable | The host has no AV1 encoder (`av1_nvenc` is not supported on this GPU), and neither device has an AV1 decoder. |
| 5 Stop and restart, twice | TV | pass; sound and picture confirmed by the owner | Two cycles of start, Disconnect, start again and Quit (10:46 to 10:48:55, 10:49:21 to 10:51:01). Each start showed video, each stop reached the Library. Disconnect: `disconnect accepted` to `activity finished` in about 1.0 s. Quit: `quit cancel answered` in 5647 and 5585 ms, as in Sprint 15. |
| 5 Stop and restart, twice | S22 | pass for the stops and the picture; the sound crackles (finding 4) | Two cycles from 11:03 to 11:29: start, Disconnect, start again, then Disconnect and Quit from the Apps sheet (`quit cancel answered` in 707 and 577 ms). |
| 5 No exception from the bridges | TV, S22 | pass | No `the Java call threw an exception`, no `AndroidRuntime` or `FATAL` line and no Java stack trace for the app processes, in the whole capture of each device. |
| 6 Host latency in the overlay | TV | pass | The overlay was on (Detailed). It read "Host processing 2.8 / 3.1 / 3.5 ms (min/avg/max)" at 10:46 and "2.8 / 3.0 / 3.3" at 10:48: the lowest value stayed above 0. Read from the menu's dump, which shows the overlay text. |
| 6 Host latency in the overlay | S22 | pass | Reported by the owner: the overlay works. The agent took no dump or capture of it in landscape. |
| 7 Audio start, stop and restart | TV | pass; the owner heard the sound after each start | `Received first audio packet` after each start with the sound playing: 5200 ms at a launch, 300 ms at a resume (and 33500 ms in a resume where the sound started late). No exception from the audio renderer at the stops. |
| 7 Audio start, stop and restart | S22 | pass for the start and stop; the sound crackles (finding 4) | First audio packet after 0 and 200 ms (HDR on), 0 and 100 ms (HDR off). No exception at the stops. |
| 8 Upgrade with the legacy 5.1 switch | S22 | pass | With `checkbox_51_surround` = true and `list_audio_config` = `71`: after the start the value stays `71` and the legacy key is gone. With the key and no `list_audio_config`: after the start `list_audio_config` = `51`, the key is gone, and Settings shows "Channels: 5.1 surround". The preferences file was then put back byte for byte from a copy taken before the step. |
| 9 The Library offline state after a re-open | S22 | pass | Reported by the owner: pass in every scenario. |
| 10 Wake-on-LAN | S22 | not run | The owner's PC does not go to sleep, so it cannot be woken. |
| 11 A host list with a forgotten host | S22 | pass, except the retry after a wrong PIN (known, host side, [luminalshine#216](https://github.com/NortheBridge/luminalshine/issues/216)) | Reported by the owner: pairing, unpairing, a pairing with a wrong PIN (its error) and forgetting the host pass. |
| 12 Pointer capture and the external keyboard | S22 | pass | Reported by the owner (mouse and keyboard). |
| 13 The mouse buttons | S22 | pass | Reported by the owner (mouse and keyboard). |
| 13 The stylus buttons | S22 | not run | No stylus was reported. |
| 14 The on-screen controller | S22 | pass | Reported by the owner. |
| 15 The two-finger trackpad tap and scroll | S22 | pass | Reported by the owner: it works as it should. |
| 16 Pad buttons | S22, TV | pass | Reported by the owner: the pad buttons work. |
| 16 Weak rumble (C21) | S22, TV | pass for the rumble on the XInput dongle; the weak level was not judged separately | Rumble works only with the owner's 8BitDo `2DC8:310B` in XInput mode through its dongle, on the Borealis USB driver (Xbox 360 driver). In the other modes there is no rumble: the known [Sprint 17](../roadmap.md#sprint-17-general-fixes) item "Rumble for pads in D-input or Switch mode" (these kernels have no `NINTENDO_FF` or `XPAD_FF`). Not a Sprint 16 regression. |
| 16 Battery (C20) | S22, TV | not run | Not reported by the owner. |
| 16 A device change while held (C12) | S22, TV | not run | Not reported by the owner. |
| 16 Trigger motors at stream end (U3) | S22, TV | not applicable | No GIP pad. |
| 17 The DeX right click | S22 | not applicable | The owner has no DeX set-up. |

### Findings

#### 1. The TV started the round unpaired (not a Sprint 16 regression)

After the install the TV showed the PC as "Not paired" (Found on this network). The app still kept its record of
the host, unchanged, but from the TV's first request at 10:39:02 the host treated the TV as a client it did not
know. The host's client list was last written on 2026-10-30 at 19:58, before the round. The owner paired the TV
again at 10:41 (`pairing ended state=PAIRED` at 10:41:57). The S22, on the same build, stayed paired and Online
for the whole round. The cause is on the host side, so it is not a regression. Why the host lost this client is not
known.

#### 2. A leave during the start does not stop the first launch request (Sprint 17)

In each of the five leaves of the round (TV 10:51, 10:53 and 10:56; S22 11:29 and 11:31), the host received the
`/launch` or `/resume`, launched the app or joined it, and rolled it back 10 s later (`Unclaimed launch rollback`,
then `Rolled back unclaimed RTSP launch after timeout`). The first request reached the host 0.5 to 0.8 s after the
stream activity started, so no key sent by adb came before it:

- On the S22 the stream activity started at 11:29:33.48, the host received `/launch` at 11:29:33.97 (in the phone's
  clock), and the Back reached `Game.onKeyDown` at 11:29:35.04. The leave came 1.1 s after the request.
- On the TV, in the TV's clock: at 10:51 the activity started at 10:51:20.13, the host received `/launch` at about
  10:51:20.9, and the Back was sent at about 10:51:22.4. At 10:56 the activity started at 10:56:45.71, and the
  request reached the host and the activity finished within 0.1 s of each other, at about 10:56:46.5. The resume
  of 10:53 was left about 5 s after the host had its request.
- The only stop of the connection after such a leave is `connection stop done ms=0`, logged about 0.6 s after
  `activity finished`. That matches 3.8: `Game` calls `cancelLaunch()` from `onStop` and `onDestroy`. A Back that
  comes before the request is therefore seen by the cancel check of Sprint 16 only if `onStop` runs before the
  request is sent.

Every leave of the round came after its request, or with it, so the client did what the code says, and nothing
here is a regression. Whether a leave before the request keeps the host from launching is not shown. It goes to
Sprint 17, "The stream session", with the host's rollback as the case to cover.

#### 3. The host retries a virtual display after each rollback (host side)

After each of the five rollbacks, LuminalShine 26.10.1 ran `Virtual display recovery` for 2 to 5 attempts, about 10 s
apart. Each attempt failed with `Display helper reported APPLY failure: Display configuration failed validation` and
`stage 1/3 failed; Windows did not activate the LuminalVGD target`, and the loop ended with `requested capture
reinit`. That makes 31 error lines in the round. The host did not crash. The PC display was back at its own mode
both times it was checked during a loop, and a stream started during a loop worked (10:52). This is the host's
behavior after an unclaimed launch, for the [host-side items](../roadmap.md#host-side-items-luminalshine).

#### 4. Crackling in the S22 sound: the known audio runs (Sprint 17, not a regression)

After the round the owner reported a lot of crackling in the S22 sound, in the owner's words, in the streams the
owner ran alone. There is no log of those streams: the S22 was no longer on ADB, so their drops were not counted.
In the owner's sound check with the agent, the S22 sound had occasional clicks: "the sound seems good, but now and then
there is a crackle, not constant, just a few clicks". In the same stream the log has 22 lines of
`Too much pending audio data` (40 to 55 ms), in short runs (for example four at 18:07:09.85 and five at
18:07:31.67). Each line is a decoded packet of 5 ms that `AndroidAudioRenderer` dropped by its 40 ms rule
(`PENDING_AUDIO_LIMIT_MS`). The PC played one Windows sound in a loop, so the sound stopped and started again
every few seconds. Sprint 16 did not change the rule: it only reads the pending duration once, so the log shows
the value that the check saw. These are the "Audio runs on the S22 and on the TV" of
[Sprint 17](../roadmap.md#sprint-17-general-fixes), Audio. On the TV the owner heard clean sound, with 20 such
lines over its two streams.

### Owner's sound check, 2026-11-01

The owner listened on each device while the PC played a Windows sound in a loop, with the debug build of
`baf64f5dc`. The S22 was on wireless ADB.

| Device | Stream | What the owner heard | Log |
| --- | --- | --- | --- |
| TV | Start at 17:55:06 | Sound and picture good | First audio packet after 300 ms. |
| TV | Resume after Disconnect, 17:56:02 | Sound and picture good | First audio packet after 200 ms. Quit then ended in the Library. |
| S22 | Start at 17:57:19 and resume at 17:58:00, on the Wi-Fi link with MLO | Crackling | The owner put it down to the phone's MLO link, which works badly on the S22, and moved the S22 to the 5 GHz band. The checks were run again. |
| S22 | Start at 18:02:13, 5 GHz | First two sounds at once, crackling; then clean, with the picture good | The agent had started a second sound loop by mistake while the first still played. With one sound, the owner heard it clean. |
| S22 | Resume after Disconnect, 18:06:41, 5 GHz | Good, with a few clicks now and then | Finding 4. |
| S22 | The owner's own streams, later | A lot of crackling | No log (the S22 was off ADB). Finding 4. |

- The S22 Quit from the in-game menu by touch (step 5): the owner quit two streams by touch, at 18:03:00 and
  18:07:34. Each logged `quit accepted`, and the Library came back after `quit cancel answered` in 3496 and
  3918 ms. Pass.
- No crash on either device (empty crash buffers at 18:09). The TV was put to sleep again at 18:10.
- Deviation: at 18:05 the agent's script sent the Disconnect keys and one tap to the S22 while the owner had
  another app in front (the script read the focus but did not stop). The owner was told at once.

### Observations

- Both devices still list an old host record with a custom port, Offline. It is polled every few seconds
  (`<host> is offline (try n)`). It predates Sprint 16. Removing it is the owner's choice (step 11 forgets a
  host).
- After each stop, a second `connection stop done ms=0` follows `activity finished`. It is the duplicate log of a
  second stop, already listed in the follow-ups of wave 2.
- On the S22, Ctrl+Alt+Shift+M opened the in-game menu, but D-pad and Enter keys sent with `input keyevent` 30 ms
  apart did not reach Quit. An injected `KEYCODE_BACK` then reached `Game.onKeyDown` and did not close the menu,
  while the owner's own Back closed it. The cause is not known; it may be the injection. A Back key from a real
  keyboard with the menu open is worth a check in Sprint 17. Because of this, the HDR stream of 11:03 stayed open
  for 22 minutes, with the menu open, until the owner answered.

### Not run and owner items

- Step 3, the leave during a 409 or 503 retry: LuminalShine 26.10.1 answers 400 instead, so the retry needs a host that
  answers 409 or 503.
- Step 3, the leave before the launch request (finding 2) and the start after a failed native start.
- Not run: Wake-on-LAN (step 10, the PC does not go to sleep), the stylus part of step 13 (no stylus reported), and
  the battery (C20) and the device change (C12) of step 16 (not reported).
- Every owner step has a result. The owner reported the picture, the S22 overlay of step 6 and steps 9 to 17; step
  11 last.
- The TV was in use from 11:02 to the owner's OK at 17:48 (the same app was already in front at 10:37, before the
  round started on the TV). After the run of 17:48 the TV was put to sleep with `KEYCODE_SLEEP` at 17:51
  (`mWakefulness=Asleep`), again after the sound check at 18:10, and at the end of the round at 23:32, after the
  owner's pad checks.
- Left on the devices: the debug build of `baf64f5dc` on both, paired, with the S22 preferences as before the round.

## 22. Results: Sprint 17a

This section holds the Sprint 17a device round, [section 3.32](#332-sprint-17a-checks), on the Google TV
Streamer and the Samsung Galaxy S22. The round ran on 2026-11-02, with the owner for the owner steps. It used
the debug build of `a59162b5b` and, after the fixes, the debug builds of `4539b943b` and `fc815b85a`, against LuminalShine
26.10.1, except where a table names another host build. A power cut at about 14:00 local time restarted the PC,
and the owner authorized adb again on the TV afterwards.

The round found two client defects in the shared Quit, both with the host builds of the pull requests: the
graceful end (finding 2, fixed in `4539b943b`) and the Quit of the device that started the app (finding 9, fixed
in `fc815b85a`). Both retests passed. The other findings are for Sprint 17b and Sprint 19.

### Steps of section 3.32

| Step | Device | Result | Evidence and notes |
| --- | --- | --- | --- |
| 1 Install and crash buffer | TV, S22 | pass | Installed on both. The crash buffer was cleared at the install. The S22 showed no lines at the end, and the round's last note reads 0 for both crash buffers. |
| 2 Audio by ear | TV, S22 | pass, with the S22 start burst | On the S22 the owner heard four crackles when the mouse started to move at the start of a stream, and none after. Three runs per row on the S22, at 1080p with Balanced and with the fps limit: see finding 1. The owner reported nothing for the TV. |
| 3 Detailed overlay | TV, S22 | pass | S22: "Audio delay" showed 0 ms with the PC silent and 33 ms during the tone. TV, after the power cut and on a Bluetooth output: a dash before the first data, 0 ms while silent and 235 ms during the tone. The TV was paused by the owner before its first run. |
| 4 Stereo fallback | TV, S22 | pass | The log has `audio output has two channels, stereo asked of the host asked=7.1 used=stereo` on both devices. The S22 showed the notice "This output has 2 channels: streaming stereo instead of 7.1." The TV showed the same notice after the power cut. |
| 5 Leave during the start | TV, S22 | pass | TV: a Back 3 s after the start, with nothing running. The `/launch` answered 11 s later, `launch cancel sent` followed, and `/cancel` answered after 6.7 s. The host log has `Virtual display cleanup ... reason=cancel`, and no rollback followed. S22: a Back before the request sent nothing. A Back after `/resume` sent no `/cancel`, as designed. A restart at once reached video. |
| 6 Error popup, rotation, split screen, picture-in-picture | S22 | pass for rotation and split screen; picture-in-picture not run (off in the S22 settings) | The owner cut the host's network, and the error popup showed over the frozen frame. The owner tested a rotation through 180 degrees and split screen, and both passed. The stream activity is locked to landscape on a phone (`Game.kt`, inherited), so a rotation goes from landscape to reverse landscape. Not run on the TV. Closing LuminalShine on the PC ended the stream with `Connection terminated: 0`, and the client went back to Hosts with no popup, as intended. |
| 7 Decoder start logs | TV, S22 | pass | The HEVC decoders are the ones of section 21: TV `c2.mtk.hevc.decoder.lowlatency`, S22 `c2.qti.hevc.decoder.low_latency`. The AVC decoders are TV `c2.mtk.avc.decoder.lowlatency` and S22 `c2.qti.avc.decoder.low_latency`. Neither device has an AV1 decoder. |
| 8 Home, picture-in-picture and Disconnect | S22 | pass for Home and Disconnect; picture-in-picture not run (off in the S22 settings) | Home: `connection stop done`, with no failure. Disconnect: the notice "Disconnected. Desktop is still running on the PC.", with no failure. The app page header read "Nothing running" right after the Disconnect (finding 6). |
| 9 Sprint 15 open checks | TV, S22 | see the table below | |
| 10 Bluetooth notice (owner) | S22 | pass (owner) | With a Bluetooth device, the owner changed the output to Bluetooth in the middle of a stream, and the notice showed. The round ran this step on the S22, and the runbook names the TV. On the TV after the power cut, the notice showed at the start of the stream. |
| 11 Shared Quit on the #227 build (owner) | TV, S22 | pass | On `0.0.158-nightly` (see the pull request builds), a Quit of the S22 alone ended the stream with -1 and left cleanly. In a shared Quit, the S22 joined the TV's Desktop and quit. The stream ended with -1, the Library showed "Desktop keeps running for another device.", and the TV kept streaming. The end came before the 599 answer. |
| 12 Back with a real keyboard (owner) | S22 | pass, no change | Esc closes the in-game menu. Backspace does not, and Backspace is not Back. The owner kept the behaviour as it is, so no code changed. |
| 13 Purple and cyan line (owner's eye) | TV | not seen | The owner reported no line in the round, and none of the TV captures shows it. The cause stays unknown. |
| 14 End | TV, S22 | done | The S22 settings were put back: 720p, cap FPS, stereo, overlay off, and stay awake off. The TV's `list_audio_config` was put back to 2, its original value. Both crash buffers were empty at the end. The host went back to 26.10.1 (its log reads `LuminalShine version: 26.10.1`), and the TV was put to sleep with `KEYCODE_SLEEP`. |

### Open checks of earlier rounds

The checks of Sprint 15 and Sprint 16 that the round ran, and the owner items of the same rounds.

| Check | Device | Result | Notes |
| --- | --- | --- | --- |
| Clip vs Off starts ([3.29](#329-sprint-15-checks), step 6, first bullet) | TV | pass | Three starts with the background `aurora_curtains`, and three with the background Off, set in Settings. No `Background video failed`, and all six reached the stream. One extra start landed on the Library after a Settings visit, and is not counted. |
| Disconnect on the S22 (3.29, step 2) | S22 | pass | The Library notice was shown. |
| Ctrl+Alt+Shift+Z (3.29, step 4) | S22 | pass | Toggles pointer capture. `dumpsys input` read "Pointer Capture Requested" true, false, then true. |
| Ctrl+Alt+Shift+Q (3.29, step 4) | S22 | pass | Disconnects the stream. |
| Mouse Back button, short press (3.29, step 4) | S22 | pass | Sent Back to the PC. |
| Mouse right click, held 2.2 s (3.29, step 4) | S22 | pass | No Borealis menu. The PC's context menu opened on release. |
| Mouse Back button, held (3.29, step 4) | S22 | not working on this mouse | No menu opened. The raw events show the side buttons as instant pulses (finding 3). |
| Menu segments by touch (3.29, step 3) | S22 | pass | Direct touch and Overlay Compact were selected and applied, and then Trackpad and Off were restored. The segments report no selected state (finding 4). |
| Menu segments with a pad (3.29, step 3) | S22 | pass (owner) | Listed in the owner's checks below. The agent did not check it. |
| Second device, pinned shortcut (3.29, step 5, U6) | TV | pass | With Desktop running for the TV, the pinned shortcut to Steam Big Picture opened the Library sheet "Quit Desktop and start Steam Big Picture", which asks before it quits. The sheet was not tapped, so the TV's Desktop kept running. |
| Second device, start on another app while one runs (3.29, step 5, U6) | S22 | pass | The same Library sheet as the row above: with Desktop running, starting Steam Big Picture offers "Quit Desktop and start Steam Big Picture" first. |
| Second device, order 1: S22 first, TV 2 s later | TV | pass | The TV showed "An app is already running" after the host's 400, with Join, Quit and relaunch, and Cancel. Join sent `/resume`, and both devices streamed. |
| Second device, order 2: TV first, S22 2 s later | S22 | pass | The same dialog. Quit and relaunch sent `/cancel` (6134 ms) and then `/launch`, which answered 200, and the S22 streamed. The TV showed "Desktop stopped" with Error -1, as the dialog warned. |
| Try again after that | TV | pass, with a product question | Try again joined the S22's running Desktop at once, with no question (finding 5). |
| Error popup on a phone in landscape (3.32, step 9) | S22 | pass (owner) | Seen by the owner in step 6, with the rotation and the split screen. Large text was not recorded. |
| Render checks of Sprint 15 (3.32, step 9) | S22 | not measured | Only the times of the menu glass copies were logged. The slowest was 4 to 42 ms in the S22 logs. |
| Scrim and panel of the popups (3.32, step 9) | TV, S22 | pass (owner) | The owner saw the Quit dialog and the error popup, and had no remark. |
| Owner checks: TalkBack Quit and a tap outside, the hint with keyboard and mouse, Transparency Off, High contrast, HDR by eye, a pad on the menu segments | S22, TV | pass (owner) | The owner reported that all were fine. Most had been seen before. |

### LuminalShine pull request builds

The owner asked for these builds on 2026-11-02. Each was installed over LuminalShine 26.10.1 with the owner's
OK, and the host ran it for the test shown here.

| Pull request | Build (version, commit) | What ran | Result |
| --- | --- | --- | --- |
| [#232](https://github.com/NortheBridge/luminalshine/pull/232), graceful end of a cancelled session | `0.0.160-nightly`, `882a92c4` (the PR head `eceb6021` merged into `dba21a9e`; the PR stacks on #227) | A simple Quit on the S22. A shared Quit: the S22 joined the TV's Desktop, then quit. A Quit and relaunch from the S22 with no session of its own. The retest of the shared Quit with the client build `4539b943b`. | The simple Quit ended with termination `0x80030023` and code 0, and left cleanly. The shared Quit left cleanly, but showed the 599 toast ("This session wasn't started by this device, so it cannot be quit...") instead of the notice (finding 2). With `4539b943b` the notice showed and the toast did not. The Quit and relaunch logged `Cancel scope: requester_only`, and the TV kept streaming. |
| [#231](https://github.com/NortheBridge/luminalshine/pull/231), pairing retry | `0.0.159-nightly`, `67cb6cfe` | The S22 was unpaired, then paired with a wrong PIN, then paired again with the right PIN. The TV was also unpaired by this test, and the owner paired it again. | Paired on the retry. The host log has `Pairing exchange replaced by retry`. This is the case of [#216](https://github.com/NortheBridge/luminalshine/issues/216) that the S16 round left open. |
| [#227](https://github.com/NortheBridge/luminalshine/pull/227), shared app Quit, first build | `0.0.158-nightly`, `457edfbf` (the PR head `4b55352e` merged into `dba21a9e`), installed at 14:35 local | Step 11 of the round, as above. | Pass. The joined device left cleanly, the notice showed, and the first device kept streaming. |
| [#227](https://github.com/NortheBridge/luminalshine/pull/227), shared app Quit, later head | `0.0.167-nightly`, `d30f0841` (the PR head `9ac3c3fa`) | The TV started Desktop, the S22 joined it, and the S22 quit. Then the TV started Desktop, the S22 joined it, and the TV quit, on `a59162b5b` and again on `fc815b85a`. | The S22's Quit passed: the `/cancel` took 161 ms, the Quit was logged as a leave of a shared app, the notice showed, and the TV kept streaming. The TV's Quit on `a59162b5b` showed "Desktop stopped" with Error -1 while the S22 kept streaming (finding 9). On `fc815b85a` the TV left cleanly with the notice "Desktop keeps running for another device.", and the S22 kept streaming. The "Quit and relaunch" question is asked on the pull request. |
| [#237](https://github.com/NortheBridge/luminalshine/pull/237), API level and capabilities (draft) | `0.0.164-nightly`, `e7adc705` | A poll from the S22, the host capabilities line, `/launch` (200), and a Quit. | Smoke pass. Nothing broke. Borealis does not read the new fields yet ([Sprint 20](../roadmap.md#sprint-20-release-preparation)). |

### Findings

Each finding says where it goes. Findings 1, 3, 4, 5, 6 and 8 go to Sprint 17b, and finding 7 to Sprint 19.
Findings 2 and 9 are fixed in this sprint.

#### 1. A small burst of audio at the start of a stream on the S22

On build `a59162b5b`, at 1080p, stereo and volume 1, the S22 dropped audio packets at the start of each stream.
With Balanced, three runs dropped 12, 8 and 10 packets. With the fps limit, three runs dropped 10, 18 and 11.
The peak of the pending audio was 105 to 135 ms. Most drops came at the first sound, about 3 s after the start.
The burst is about ten packets of 5 ms. It is not a regression. The earlier measurements of the same kind are in
[the audio measurement of Sprint 17a](#audio-measurement-sprint-17a-2026-11-02). Roadmap, Sprint 17b, Audio.

#### 2. The graceful end of a shared Quit (fixed in 4539b943b)

With [#232](https://github.com/NortheBridge/luminalshine/pull/232), the host ends a cancelled session with the
graceful termination (`0x80030023`, code 0). On build `a59162b5b`, the Borealis code took the end of a stream
as the Quit's end only when its code was -1. So a shared Quit showed the 599 toast, instead of the notice that the
app keeps running for another device. The fix, `4539b943b` (`StreamSession`), takes either end, and the retest
passed (the table of the pull request builds). Sprint 17a, no later sprint.

#### 9. The Quit of the device that started a shared app (fixed in fc815b85a)

With [#227](https://github.com/NortheBridge/luminalshine/pull/227), the host cancels only the caller's session
whenever another client is live, whoever started the app. On build `a59162b5b` the shared-Quit inference applied
only to a session that had joined a running app (`/resume`). So when the TV, which had started Desktop with
`/launch`, quit while the S22 was joined, its quit check got the 599 and the TV showed "Desktop stopped" with
Error -1. The fix, `fc815b85a` (`StreamSession`), drops the joined-session condition: any Quit answered with 599
whose stream ended with the Quit's end is a clean leave with the notice. On 26.10.1 the Quit of the device that
started the app always quits it, so its check never answers 599 and nothing changes there. The retest on the
`0.0.167-nightly` build passed. Sprint 17a, no later sprint.

#### 3. The side buttons of the Logi M650 send instant pulses

The side buttons of the owner's Logi M650 mouse send instant pulses. In the raw events, the Back button goes down
and up 6.6 ms apart, and the other side button 8 ms apart, even when the button is held. The right button, held
for 2.18 s, shows a real hold. So a hold of a side button cannot be seen with this mouse, and the Back hold does
not work with it. A short press still sends Back. This explains finding (b) of Sprint 15. Roadmap, Sprint 17b,
Input: the Back hold needs another trigger for such mice.

#### 4. The segments of the menu report no selected state

The accessibility tree reports `selected=false` and `checked=false` for every segment of the in-game menu. TalkBack
probably cannot tell the active segment. Touch works (step 3 above). Roadmap, Sprint 17b, Accessibility and layout.

#### 5. Try again joins an app that another device started, without asking

After "Desktop stopped" on the TV, Try again joined the Desktop that the S22 had started, at once and with no
question. The Library's Resume follows the same design. The question for the product owner is whether Try again
should ask first. Roadmap, Sprint 17b, Library and Settings.

#### 6. The "Nothing running" header after a Disconnect

After a Disconnect on the S22, the app page header said "Nothing running", while the Library notice said that
Desktop was still running on the PC. Roadmap, Sprint 17b, Library and Settings.

#### 7. A public IPv6 address in the S22 log

The S22 log prints a public IPv6 address in the mDNS line "Ignoring non-matching global address". The line comes
from the inherited mDNS code. Roadmap, Sprint 19, with the address masking item.

#### 8. The cards of the host's app page have no text in the accessibility tree

The cards of the host's app page have no text in the accessibility tree. The automation found it, and it now taps
Resume or the first card by position. Roadmap, Sprint 17b, Accessibility and layout.

### Not run and owner items

- The pad battery (C20) and a device change while a pad is held (C12). The owner deferred both until pads are at
  hand.
- The stylus.
- Wake-on-LAN. The PC does not sleep, so it cannot be woken.
- The start after a failed native start. No stage failure happened in the round.
- A leave during a 409 or 503 retry. The host answers 400, as in [section 21](#21-results-sprint-16).
- The shared Quit with the 599 answer before the end. Only the unit tests cover it.
- The render checks of Sprint 15. Only the times of the menu glass copies were logged.
- Picture-in-picture (steps 6 and 8): it is off in the S22 settings, and the round did not turn it on. Unit tests
  cover the lost surface in picture-in-picture.
- Left on the devices: the debug build of `fc815b85a` on both, paired, and the settings as before the round. The
  host is back on 26.10.1.

## 23. Results: Sprint 17b

This section holds the device reads of Sprint 17b, which ran before the device round, and the round itself,
[section 3.33](#333-sprint-17b-checks). The reads ran on 2026-11-02 to 2026-11-04 on the Samsung Galaxy S22
and the Google TV Streamer, against LuminalShine 26.10.1, with the owner for the owner's steps. The round
ran on 2026-11-04 against LuminalShine 26.11.0; its results are in "Device round" below.

### Device reads

| Read | Device | Result | Notes and cards |
| --- | --- | --- | --- |
| R1, native touch on the host | PC, S22 | The host's Windows input code injects touch events, and it advertises the pen and touch capability when `native_pen_touch` is on. The default is on in 26.10.1, and the owner's configuration does not set it. MoonBridge has no getter for the flag; a refused send comes back as `LI_ERR_UNSUPPORTED`. | The stream check, that the host sends the capability in a real stream, runs in the round (3.33, steps 16 and 17). |
| R2, Pro 3 over Bluetooth in Switch mode | S22, TV | On the S22 Android reads the pad as "Nintendo Switch Pro Controller" on Bluetooth (vendor 057E, product 2009), through the uhid driver, with keys and four axes. It has no sensor device, no battery in `dumpsys input` or the power supply, and no sensor in the sensor service. The TV reads the Switch Pro receiver as plain HID, with no sensor. So Android exposes no Nintendo sensor on either device. | The open decision on a Nintendo pad with sensors does not arise on these devices: BORE-46 (research, backlog). A userspace driver for the Switch Pro receiver (rumble, and maybe gyro and battery from the `0x30` reports) is larger than size M: BORE-45 (feature, backlog), owner decision of 2026-11-04. |
| R3, Alt+Tab with a keyboard | S22 | On One UI 8.0 (Android 16, SDK 36.0), with a Bluetooth keyboard in a Desktop stream, every Alt and Tab reaches the kernel. At each Tab down the phone's window manager takes the key as a gesture, and the input dispatcher drops it for the game window. The client's keyboard capture call needs SDK 36.1; on SDK 36.0 only the Samsung call for the Meta key runs. The owner saw the first Alt+Tab open the Alt menu of the PC, and the second one work. | BORE-47 (research, backlog, found by the agent). The round records it only (3.33, step 41). |
| R4, S22 audio A/B | S22 | On USB, 1080p, stereo, three runs of each row with the method of Sprint 17a. At 100 ms: Balanced 14, 12 and 13 drops (peak 140 to 145 ms); the fps limit row gave one invalid run (the stream did not start), then 24 and 0. With a limit of 160 ms for the first 2 s after the first packet, and 100 ms after: Balanced 0, 12 and 16 drops; the fps limit 26, 0 and 0. In 3 of the 6 spike rows the burst moved to about 2.5 s, the end of the window, with peaks of 125 to 140 ms. The queue does not drain, so a start window only moves the drop. | A1 (BORE-31) is canceled by the owner. The question is research: BORE-33 (backlog). The S22 was restored to its settings after the runs. |
| R5, "Nothing running" after a Disconnect | S22 | Not reproduced. Three Disconnects, one of them on a fresh launch from "Nothing running". The first frame that was observed, 9 to 12 seconds after the Disconnect, and the frames up to 40 seconds after it, read "Desktop running". The first 9 to 12 seconds after the Disconnect were not observed. Each return to the Library logged "Timing out polled state": the poll state turns UNKNOWN after its time to live, and the next poll follows about 0.1 s later. | BORE-5: for an UNKNOWN host the header shows "Checking…" when no running app is known, and a known running app is still named. Round step 4 checks the header from the first frame. |
| R6, accessibility reads | S22, TV | Library cards on the S22, in portrait (2026-11-02): the clickable node of an app card has no text or content description. The name is the content description of a non-clickable child with the same bounds, and host cards have the same shape. The owner's TalkBack on the S22 (2026-11-04) reads the app name, the actions and the state. Menu segments on the TV (2026-11-03, with the owner's OK): each segment is checkable, the active one is checked and not clickable, and its text child reports `checked=false`, which is what the Sprint 17a read saw. The segments are not merged into the row. | No card change for the names. BORE-15 pins the selected state on the segment nodes, with a test. The owner's TalkBack check of the segments is round step 37. |

Decisions taken from the reads, by the owner on 2026-11-03 and 2026-11-04: A1 canceled, with research BORE-33
in the backlog; the Pro 3 driver and the Nintendo pad type as BORE-45 and BORE-46, both in the backlog.

### Side finding: pairing on a Public network

After the PC's Wi-Fi network came back as Public, pairing failed on the S22, and the desktop looked offline
for it. The rule "Bloquear Sunshine WebUI Externa" blocks TCP 47984 from the internet side of a Public
profile. The owner set the network back to Private, and ports 47984 and 47989 were then open from the S22.
This is a setting of the host's PC, not a client defect. The set-up of 3.33 checks it before a round.

### Device round

The round ran on 2026-11-04 on the Samsung Galaxy S22 (Android 16) and the Google TV Streamer (Android 14).
The host was LuminalShine 26.11.0, not the 26.10.1 that the reads above name. The build on both devices was
the debug build of the phase head `8396b3fa8`. The fix of BORE-7 (fix 2, `721ccbc8a`) came after that head, so
the round did not test it. The hands-free checks ran over adb. The owner ran the steps that need the pads, the
mouse, the keyboard, TalkBack and the screens by eye, in blocks A to I of the owner's script. The owner's
passes are as the orchestrator recorded them; the owner's own wording is not in the repository.

#### Steps of section 3.33

Results: `pass`, `partly` (the part that ran passed, and the rest is not run), `pass (owner)` for a step the owner
ran, `recorded` for a read-only step, and `known` where a backlog card covers the result.

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| 1 Crash buffer | S22, TV | pass | No Borealis crash at the start or the end. The S22 buffer held one third-party crash from before the round. |
| 2 Pinned shortcut, cold start | S22 | partly | Online: pass. The stream started after the host's first poll answered. Offline: not run (it needs the app's network blocked, and no host was offline). |
| 3 Try again from another device | S22, TV | pass | In both orders, Try again asked when the other device ran Desktop. With nothing running, it started with no question. |
| 4 Header after a Disconnect | S22 | pass | "Desktop running" from the first Library frame, about 1.8 s after the Disconnect, to 25 s. Never "Nothing running". |
| 5 Add host texts | S22 | partly | Empty, already added, and already added and paired: pass. The misspelled name and the auto-correct: findings 2 and 3. Paired, forgotten and added again: not run (finding 1, BORE-50). A host never paired: not reachable. The keyboard was recorded. |
| 6 Forget, stay on Hosts | S22 | partly | Pass for an unpaired host: it came back as "Found on this network" with no restart, and discovery stopped on leaving Hosts. A paired host: not run (finding 1). |
| 7 Back from Apps | S22 | pass (owner) | The screen fades with the swipe and does not shrink; with Reduce motion on it is one cut, with no fade. A cancelled swipe shows blank frames, which the owner accepted. |
| 8 Reduce motion indicators | S22 | pass (owner) | Both indicators stand still with Reduce motion on and move with it off. The owner checked what TalkBack reads (block C.1). |
| 9 Apps screen at 2.6 | S22 | pass (owner) | At 1.04 (system font 0.8, Borealis text 130 %) the title and "Nothing running" fit. The owner checked 2.6 (block A.1). |
| 10 Audio effects summary | S22 | pass (owner) | The summary is exact and fits at 1.04. The owner checked 2.6 (block A.2). |
| 11 Sample vibration | S22 | pass | A 60 ms pulse when the switch turns on, when the fallback turns on, and when the slider is released. Off gives no pulse. |
| 12 Stream keyboard in split screen with a pad | S22 | pass (owner) | Block D.1. |
| 13 TalkBack on the stream keyboard | S22 | pass (owner) | Block C.2. |
| 14 Trackpad double tap and hold | S22 | pass (owner) | Block F.1. |
| 15 Two-finger tap | S22 | pass (owner) | Block F.2. |
| 16 Touch row and sheet | S22 | pass | Trackpad, Direct and Native are offered, with no Off, and the Native line is exact. A stream started in Native shows Native. The sheet fits at 1.04; the owner checked 2.6 (block A.3). |
| 17 Native touch on the PC | S22 | pass (owner) | Block F.3. An uncontrolled touch also reached the PC in Native (see "Notes on the round"). |
| 18 Menu Touch row width | S22 | pass (owner) | Block A.4, with 3-button navigation and in split screen. The Off segment is cut in a 360 dp split-screen window: known (BORE-48). |
| 19 Native segment of the menu | S22 | pass | The active segment matches the mode applied: Trackpad, then Native. |
| 20 On-screen controller, rotation, picture-in-picture | S22 | pass (owner) | Block F.5. |
| 21 Chord key with a keyboard | S22, TV | pass (owner) | Block E.3. |
| 22 Menu hint with a keyboard and a mouse | S22 | pass (owner) | Block E.2. |
| 23 Audio delay line with a Bluetooth output | S22 | pass (owner) for "(Bluetooth)"; value: BORE-52 | "(Bluetooth)" showed when the owner connected a Bluetooth output on purpose during the hands-free part, and the owner's block G passed. The hands-free reads, with the PC silent, showed "0 ms" (finding 4). |
| 24 TV Apps and Bitrate at 2.6 | TV | pass (owner) | Block B.1. At 1.3 the Bitrate value "Automatic (10 Mbps)" wraps to two lines, and is not cut. |
| 25 TV Audio effects summary at 2.6 | TV | pass (owner) | Block B.2. |
| 26 TV focus after the host Options sheet | TV | partly | Back, Details then Close, and Forget then Cancel return the focus to the card. Wake: not run (it needs an offline host). The scroll-away check: not run (it needs a third host or larger text). |
| 27 TV focus after the app sheet actions | TV | pass (owner) with finding 5 | Back, Details then Close, and Quit Desktop keep the focus on the card. After Hide the focus lands on the rail item "Hosts" (finding 5). Quit and start: not run (it would start another app). |
| 28 TV Back fade | TV | pass (owner) | Block H.2. No shrink. The fade itself is not in the screen capture; the owner judged it by eye. |
| 29 TV forget, stay on Hosts | TV | partly | Pass for an unpaired host: back after 0.25 s, and discovery stopped on leaving Hosts. Paired and offline cases: not run. |
| 30 TV Add host texts and the keyboard | TV | partly | The same results as step 5. The TV keyboard ignores the URI layout: `/` and `:` only through ?123. Recorded, not a fail. |
| 31 TV pinned shortcut, cold start | TV | partly | With Desktop the shortcut starts after the first poll. The poll took 9.7 s (finding 8). Steam Big Picture (BORE-35): not tried, known. |
| 32 TV menu hint with a keyboard and a mouse | TV | pass (owner) | Block E.2. With no keyboard, the hint reads "Press Back for the menu". |
| 33 Pads: PH1, PH2, PH3, PD1 | owner | pass (owner) | Block D.2. |
| 34 Pad battery and a device change while a pad is held | owner | pass (owner) | Block D.2. |
| 35 Logi M650 and a normal mouse | owner | pass (owner) | Block E.4. The M650 side buttons send pulses, so its Back hold does not work (section 22, finding 3). |
| 36 Native with `native_pen_touch` off on the PC | owner | pass (owner) | Block F.4. |
| 37 TalkBack on the menu segments | owner | pass (owner) | Block C.3. |
| 38 TalkBack on the Library | owner | recorded | Block C.4. The owner's TalkBack reads the app name, the actions and the state (read R6 of section 23 above). |
| 39 Sample vibration strength | owner | recorded | Block I.1. The owner reported every block as passed and asked for no change: the strength stays (100 % is amplitude 127). |
| 40 Ultimate 2 Home button held | owner | recorded | Block D.3. The owner reported the block as passed; whether the PC got Win+Tab was not recorded. |
| 41 Alt+Tab with a keyboard | S22 | recorded, BORE-47 | The first Alt+Tab opened the PC's Alt menu, and the second one worked (read R3 above). |
| 42 End | S22, TV | partly | At the end of the hands-free part the TV was asleep (`KEYCODE_SLEEP`) and every stream was quit; the S22 was not sent home (Settings was in front). The owner's blocks came after; see "Left on the devices". |

#### Findings and their cards

1. **"Already paired" cannot be reached with LuminalShine 26.11.0: BORE-50 (Backlog).** Forget deletes the saved
   row and its pinned server certificate. A host added again polls the server over plain HTTP, and LuminalShine
   26.11.0 reports the pairing state only over HTTPS. So the host comes back "Not paired", and it needs a PIN.
   The fix needs an owner decision: reword the message, or pair over HTTPS on re-add. Running that case would also
   have removed the host's launcher shortcuts and TV programs, and its hidden-app list.
2. **A misspelled host name showed the firewall text.** The name did not resolve, and the message was "Unable to
   connect to the specified computer. Make sure the required ports are allowed through the firewall." The
   "Check it for typos" text appeared only for input that OkHttp rejects. Fixed in the phase (BORE-7, fix 2,
   `721ccbc8a`). The round ran before the fix and did not retest it.
3. **The address field auto-corrected input.** The field carries the auto-correct flag. With the keyboard of the
   round, 4 of 13 entries came out wrong: a space after a dot, lost characters, and swapped characters. The
   adb entry may explain part of it; the owner's typing is the test. Fixed in
   the phase (BORE-7, fix 2: auto-correct is off for the address field). The owner typed addresses by hand on the round
   build, before the fix, and reported no problem (block H).
4. **The audio delay reads "0 ms" with a silent PC: BORE-52 (Backlog).** On the S22 and on the TV, every read was
   "0 ms", on Bluetooth and on the speaker, while the PC was silent. The track was idle, and the value clamps at 0.
   The three stages of step 23 need sound on the PC. Whether "—" fits an idle track better is for BORE-52.
5. **After Hide or Forget, the TV focus goes to the rail item "Hosts": BORE-51 (Backlog).** The focus does not go
   to the next card. It stays on "Hosts" when the forgotten host comes back.
6. **The stream's notices leave the screen too soon: BORE-53 (Backlog, low).** The owner asked for them to stay
   longer; a notice card shows for 4 s today.
7. **Observation, no card.** LuminalShine 26.11.0 lets two devices stream the same Desktop at once. Joining from
   the second device did not end the first stream. So "Desktop stopped" on the other device needs a Quit or a
   Quit and relaunch. The Quit took about 7 s on each device. The open question on the Quit and relaunch scope is
   in [section 22](#22-results-sprint-17a) (luminalshine#227).
8. **Observation, no card.** The TV's first poll after a cold start took 9.7 s, with "Checking…" until then. The
   S22's first poll took 1.0 s.
9. **Minor, no card.** In the TV's in-game menu, the disabled "Display for next launch" row takes the D-pad focus.
   On the S22, Settings to Hosts keeps Settings until the gesture is released, while Apps and Privacy fade with
   the gesture. A warm `am start` of the shortcut trampoline with only `NEW_TASK` does nothing, and it works with
   `NEW_TASK` and `CLEAR_TASK`. A launcher starts a shortcut with `CLEAR_TASK`, which was not checked. A warm tap of
   a real pinned shortcut is worth one owner check (BORE-36 context).

#### Observation, recorded only

The owner's report: after the pad or the mouse was turned off, no direct touch worked on the S22 in any mode, and
the PC's pointer was not visible. The owner did not reproduce it, and suspects Windows. A code trace found nothing
from Sprint 17b. The inherited candidates are the pointer capture kept by the Samsung touchpad device
(`AndroidNativePointerCaptureProvider.hasCaptureCompatibleInputDevice`), the grab not restored after two chrome
changes in one main-thread turn (`Game.chromeCaptured` and `Game.chromeReleased`), and a host-side input stall.
There is no card. Next time, check whether the in-game menu answers touch, whether opening and closing the menu
brings touch back, and whether the keyboard still reaches the PC.

#### Notes on the round

- During the hands-free checks, other apps came to the front on the S22, and touches that the automation did not
  send landed on the phone. The automation checked before each tap that Borealis was in front. One dump showed
  another app's screen, and one menu capture kept a readable piece of the PC screen; both were deleted at once.
- One touch reached the PC in Native mode: LuminalShine logged the creation of a virtual touch input device. It
  was not a controlled test. Step 17 rests on the owner's block F.3.
- During the S22 checks, the owner connected a Bluetooth output on purpose to test the overlay. The automation did
  not touch Bluetooth.

#### Not run

- Step 2 offline, and steps 5, 6, 29 and 30 for a host that is offline or never paired (no host was offline).
- The paired host forgotten and added again (step 5, and step 6 for a paired host): BORE-50.
- Step 26, Wake (needs an offline host); step 27, Quit and start (it would start another app).
- Step 31 with Steam Big Picture (BORE-35): not tried.
- The JmDNS path of BORE-6 below Android 14: no device of the round runs below 14. Unit tests cover it.

#### Left on the devices

At the end of the hands-free part, before the owner's blocks (which used both devices; for block E the main session
cleared only the `menu_hint_shown` key on both, so the hint shows again):

- Borealis settings: the S22 preferences hold `borealis_touchscreen_native=false`, which is the default in effect.
  The TV's hidden-apps file holds an empty set for the Desktop host, where it held an empty map. A Desktop launch
  should put back the TV program that Hide removed (not checked on the TV home channel).
- Both devices: the Desktop host holds a manual address from the add-host checks, equal to its LAN address.
- The S22 is reachable only over wireless adb. Its system font, Borealis text size and navigation mode were set
  for the owner's block A and put back, as the script asks.
- The TV is asleep. Streams are quit. The Desktop host is paired on both devices, and the other host is unpaired,
  as at the start.

## 24. Results: Sprint 18a

Sprint 18a refactored the network, host and input code without changing behaviour, after it fixed the known
bugs of its wave 0 ([roadmap](../roadmap.md#sprint-18a-refactor-of-the-converted-code-network-host-and-input)).
This section is the checklist of its device round and its results; the round ran on 2026-11-06. The
Notes column holds what the task reports asked the round to check, with the card that asked, then the result. A row stays on the
list although a unit test covers the same code, because only a device shows a USB write, a focus change or a
real network.

The round has no runbook section of its own (3.34 is the round of Sprint 18c). The rows below are the steps, in the order of
the groups. Fill the Result column with `pass` (the whole row ran and passed), `partly` (what ran passed, and
the row names what did not run), `fail`, `known` (a backlog card covers it) or `not run`, and add the findings, the steps not run and what was left on the devices under the tables, as
sections 22 and 23 do.

### Setup

- **Build:** the debug build of `22b585b1b`, the head of `phase/s18a-refactor-network-input` after the two
  waves of the whole-phase review, installed over the build of 2026-11-04.
- **Host:** LuminalShine (it reports `7.1.431.-1`). No GFE host, so the GFE row of F3 was not run.
- **Devices:** the Samsung Galaxy S22 on USB (free to use) and the Google TV Streamer (ask first). Name the pads that the round uses: an Xbox One pad, an Xbox One S pad, a wired Xbox 360 pad, the
  Xbox 360 wireless dongle, a pad with a touchpad (DualShock 4), a pad with a hat, and a pad over Bluetooth.
- **Data hygiene:** [section 5](#5-data-hygiene) applies. Use `<host>` for the host address and `<applicationId>` for the
  package name in every note.

### Reads before the round

| Read | Device | Result | Notes and cards |
| --- | --- | --- | --- |
| R1, Xbox One rumble range | none (source) | The Linux `xpad` driver turns the 16-bit strong value into 0 to 0x7F (it divides by 512), and SDL turns it into 1 to 100 (it divides by 655). The card settled the range of the Xbox One driver from that: the shift is unsigned (a strong value of 0x8000 or more is no longer read as negative), and `motorByte(motor, shift)` is the one place that works it out, with a motor that is not zero never rounded down to 0. | BORE-39, from the card comment, which names the revisions that were read. Row A1 checks it on a pad. |

### A. Pads, USB and Bluetooth

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| A1 Strong rumble | S22 (USB) | not run | An Xbox One pad on the USB driver: a strong rumble of 0x8000 or more is felt as strong (the driver sends 0x40 to 0x7F for it), never weak and never wrapped to a low value. BORE-39. Result: No Xbox One pad in the round. |
| A2 Rumble stops when the stream ends | S22 (USB) | pass | A wired Xbox One pad: end a stream while the main and the trigger motors rumble. Both stop. BORE-63. Result: On the TV, an 8BitDo Ultimate 2 in XInput mode (`2dc8:310b`) held by the USB driver: the host's rumble reached the pad, and a Disconnect during a rumble stopped the motors. |
| A3 Unbind with a stuck pad | S22 (USB) | partly | The unbind adds no second 100 ms wait for each pad on the main thread, and the pads that are fine stop rumbling at the unbind. BORE-42, BORE-63. Result: No stuck pad to test. A healthy pad: one of two Disconnects logged that the pad did not take the zero of its motors, after a 1.2 to 1.4 s app stall; the host had zeroed the motors 0.4 s before, so nothing kept rumbling. The driver's write, its timeout and its stop zero are the same at `0929a8bdd`, and the cause of the stall is open: [BORE-103](#findings-steps-not-run-and-what-was-left-on-the-devices). |
| A4 A pad leaves while A is held in the gamepad mouse | S22 (USB, Bluetooth) | partly | Hold A in the gamepad mouse, then unplug a USB pad, drop a Bluetooth pad, or put the app in the background: the PC's button comes up. A device change while A is held keeps the click. BORE-54. Result: The owner, on the TV with the 8BitDo on the USB driver: the receiver unplugged with A held in the gamepad mouse, and the PC's button came up. Bluetooth and the background were not run. |
| A5 The gamepad mouse turned off with A or B held | S22 (USB, system pad) | partly | Turn the gamepad mouse off with a Start hold while A or B is held, on a pad of the system and on a USB pad: the PC's button comes up once. BORE-89. Result: The owner, on the TV with the USB pad. The system pad part was not run. |
| A6 A pad in mouse mode and the on-screen controller | S22 | not run | A pad in mouse mode while the on-screen controller holds A. End the mouse mode with the menu row, with the Start hold and by the pad leaving: the PC gets one button up each time. BORE-95. Result: The S22 had no pad to share a number with the on-screen controller. |
| A7 A pad that reports as device 0, in the gamepad mouse | S22 | not run | A pad that Android reports as device 0, or with no device: a Start hold turns the gamepad mouse on, A is held, and a Start hold turns the mouse off. The PC's left button comes up once. BORE-95, the fix that came out of the whole-phase review: the default context's own held click was counted as held by others, so the click stayed down. Result: No pad that reports as device 0. Unit tests cover the fix (`DefaultContextMouseOffTest`). |
| A8 Start hold, shoulder buttons and the quit combo | S22 | partly | A Start hold of more than 750 ms toggles the gamepad mouse, and a shorter one does not. Start with LB acts as Select. Select with LB acts as the clickpad on a PS4 pad. The gamepad mouse with RB held, under each scroll setting. The quit combo. BORE-66. Result: The owner, on the TV with the USB pad: the Start hold, Start with LB, and the quit combo. The PS4 clickpad was not run (no PS4 pad). |
| A9 Touchpad of a DualShock | S22 | not run | The touchpad touches and the clickpad, with the touchpad as a mouse on and off. BORE-66. Result: No DualShock. |
| A10 Keys held through the capture, and a hat | S22 | not run | A key held through the capture, and the D-pad keys of a pad with a hat, behave as before the sprint. BORE-66. Result: Not in the owner's steps, and no pad with a hat. |
| A11 Battery | S22 (USB, Bluetooth) | not run | A pad that reports a battery still sends it to the host while it is connected, and a pad that has left sends nothing more. No task report holds a device note for this: the row comes from the plan of the round (battery) and from BORE-43 and BORE-68. Result: No pad of the round reports a battery: the wired Xbox 360 protocol has none, and Android gave none to the system pads seen. |
| A12 Xbox One S init | S22 (USB) | not run | The init of the Xbox One S pad and the acknowledgement of the Guide mode report. BORE-81. Result: No Xbox One S pad. |
| A13 Xbox 360 wireless dongle | S22 (USB) | not run | The LED shows the slot of each pad. BORE-81. Result: No Xbox 360 wireless dongle. |
| A14 Attach and unplug of wired pads | S22 (USB) | pass | A wired Xbox 360 and a wired Xbox One pad are announced about 1 s after they are attached, input flows, and the unplug gives one removal. BORE-80. Result: The owner, on the TV: the 8BitDo receiver in XInput mode attached and unplugged; the USB driver counted the pad and enumerated one gamepad. |

### B. The on-screen controller

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| B1 Layout, D-pad and sticks | S22 | pass | The layout of the on-screen controller, the drawing and the press of the D-pad, and the direction of each stick in all four quarters. BORE-82. Result: The owner, on the S22. |

### C. Touch and keyboard

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| C1 Keyboard keys | S22 | not run | Keys of a keyboard reach the PC as before. `KeyboardTranslator.translate` was refactored, and the merge review compared it with the old code over the key codes -1000 to 1999 with no mismatch, so a wrong key is not expected. BORE-83. Result: No physical keyboard. |
| C2 Pointer capture | S22 | not run | The capture works with a mouse and with a touchpad, and a touchscreen device does not capture. BORE-83. Result: No mouse or touchpad. |
| C3 Touch | S22 | pass | A pass over the touch modes (tap, double tap and hold, two-finger scroll). No task of 18a changed touch code (BORE-73 shared the test helpers), so this row comes from the plan of the round. Result: The owner, on the S22 in trackpad mode. |

### D. The menu chord

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| D1 Select and Start held for one second | S22, TV | partly | The chord opens the menu. On a pad that reports Start and Select as separate events, Start or Select pressed alone is held back from the PC for 60 ms (`LONE_WAIT_MS`). Let go in that time, it reaches the PC as a short press. Still held when the 60 ms are over, or with a button other than its partner pressed in that time, it reaches the PC at that moment, while it is still held. The first button of a chord reaches the PC only if the other button comes later than the 60 ms, and the chord still starts then. A pad that reports them differently is not marked failed for the hold-back. No task report holds a device note for this: the row comes from the plan of the round and from the `MenuChordDetector` KDoc. BORE-71. Result: The owner, on the TV with the USB pad. The S22 part was not run. |

### E. TV focus (Hosts and Apps)

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| E1 Back from a window | TV | partly | Back from the options, the details or the Forget confirmation of a host, and from the actions, the quit confirmation or the details of an app: the focus returns to the card or tile that opened it. BORE-49. Result: TV. Back from the host options, details and Forget confirmation, and from the app actions and details, returns the focus to the card or tile. The quit confirmation of the Apps screen was not run. |
| E2 Forget a host | TV | partly | Forget a host in the middle and the last host: the focus goes to the neighbour card (the previous one when the last went). Forget the only host: no card is left, so the focus goes where Compose puts it, and the row records where it lands. BORE-51. Result: TV. Forgetting the first of two hosts (an unpaired host found on the network) moved the focus to the next card, and mDNS found the host again at once. The last card and the only host were not run: the only other host is the paired PC. |
| E3 Hide an app | TV | pass | Hide a tile in the middle and the last tile, with the hidden apps not shown: the focus goes to the neighbour tile. BORE-51. Result: TV. Hiding the first tile moves the focus to the next tile, and hiding the last tile to the previous one. Both apps were shown again. |
| E4 Hide with the hidden apps shown | TV | pass | The focus stays on the tile. BORE-51. Result: TV. The focus stays on the tile. |

### F. Host flows

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| F1 Pairing | S22, TV | not run | A right PIN pairs, and a wrong PIN fails. BORE-75. Result: No host to pair in the round. |
| F2 `serverinfo` | S22 | partly | The request goes over HTTPS with the pinned certificate, and falls back to HTTP after the certificate changed. BORE-75. Result: Every request went over HTTPS to the pinned host. The fallback to HTTP after a certificate change was not run. |
| F3 Launch and resume | S22, TV | partly | Launch and resume on LuminalShine. On a GFE host: a resolution that is not a standard one. BORE-75. Result: LuminalShine: a launch on the TV and on the S22, and a resume on the S22. A quit from the menu: see F5. The GFE row was not run (no GFE host). |
| F4 Start and resume | S22 | partly | A start; a resume (asked, and remembered); a resume that the host refuses with 470 or 525. BORE-74. Result: S22: a start, a Disconnect, and a resume with no prompt (remembered). The query carries no `continuousAudio`. A resume refused with 470 or 525 was not run. |
| F5 Another app is running, leaving, a failed start | S22 | partly | A different app is running: Join, Quit and relaunch, and Cancel. Leave at each stage of the start. A failed native start restarts once. BORE-74. Result: S22: with Desktop running, the Steam sheet offers to quit Desktop and start Steam Big Picture; Back cancels, and the option asks to confirm, sends `/cancel`, then launches. TV: Cancel pressed while `/launch` waited on the host finished the activity at once, no RTSP started, and the client sent `/cancel` when the launch answered. The Game-side Join dialog is not reachable from the Library flow. One quit from the menu ended on the error screen although the PC had quit the app: [BORE-102](#findings-steps-not-run-and-what-was-left-on-the-devices). |
| F6 Connection types | S22 | partly | With `remote=auto`: on Wi-Fi, on a VPN (Tailscale), on cellular, and on NAT64. BORE-74. Result: The owner, on the S22: Wi-Fi, Tailscale (the host Imanix, paired by its Tailscale address) and cellular. NAT64 was not run. |
| F7 Poll, discovery and wake | S22, TV | partly | A host goes offline and comes back. STUN for a host added by its LAN address. A host with several addresses. The app list refreshes. A host is woken and found again. BORE-76. Result: The poll returns the LAN address, the app list refreshes every 30 s, and a forgotten host was found again. Offline and back, STUN and the wake were not run: the PC does not stay asleep (the B5 note of section 19). |
| F8 Wake-on-LAN | S22, TV | not run | A sleeping host wakes by its local address and by a manual address. BORE-77. Result: The PC does not stay asleep (the B5 note of section 19). |
| F9 Identity after an update | S22, TV | partly | A host that was paired stays paired after the update (the same `client.crt`, `client.key` and unique id). A fresh install pairs. BORE-77. Result: An update over the build of 2026-11-04 on the TV and the S22: `client.crt`, `client.key` and the unique id stay byte for byte the same, and the PC stays paired. A fresh install was not run. |
| F10 TV channel: request and first launch | TV | partly | Pairing shows the request to add the channel. The first launch of a game adds its program with the poster (`content://poster.<applicationId>/boxart/...`). BORE-78. Result: TV. `content read` of both posters equals the cache files; `abc`, `-1` and `..%2F..%2Fshared_prefs` give `FileNotFoundException: not an app id`. The program rows are not observable: the shell cannot read another app's rows, and the Streamer shows no third-party channel rows (section 11). |
| F11 TV channel: relaunch and removal | TV | not run | A relaunch updates the program and adds no copy. A program that was removed is added again on a relaunch. BORE-78. Result: Not observable on the Streamer (see F10). |
| F12 TV channel: hide and delete | TV | not run | Hiding an app removes its program. Deleting the host removes its channel. BORE-78. Result: Not observable on the Streamer (see F10). |
| F13 Settings | S22, TV | partly | A stream reads every setting as before. An upgrade with the old `list_resolution_fps` setting migrates it. BORE-79. Result: TV and S22: settings of 1280x720 and 60 fps; the launch asked `1280x720x59` on both. The migration of the old `list_resolution_fps` was not run (no such setting left to migrate). |
| F14 IPv6 discovery | S22, TV | partly | Discovery over IPv6 on Android 14 and later (NSD), and below it (JmDNS); NSD started and stopped again. No device of earlier rounds runs below Android 14, so the JmDNS part may stay `not run`. BORE-79, BORE-96. Result: S22 (Android 16) and TV (Android 14): NSD started, stopped and started again, and resolved the PC with one IPv4 and five IPv6 addresses. JmDNS was not run (no device below Android 14). |
| F15 Add host and shortcuts | S22, TV | pass | Add a host, pin a shortcut and start from it. This row comes from the plan of the round: 18a changed the code behind them, with no behaviour change. Result: The owner, on the S22: Add to home screen, and the shortcut opened the stream. |

### Findings, steps not run, and what was left on the devices

- **BORE-102, a quit that the host accepted can end on the error screen.** One quit from the stream
  menu on the S22: `/cancel` answered `cancel=1` after 6.4 s, then the check that follows it
  (`getServerInfo(true)`) timed out on connect after 5 s, so the quit was reported as failed and the
  error screen offered "Try again". Nothing ran on the PC. The other quits did the check in 43 ms.
  The path is the same at `0929a8bdd`, and a failed check leaves no log line. Planned for 18c.
- **BORE-103, a USB pad's stop on the TV.** One of two Disconnects logged that the pad did not take
  the zero of its motors, after an ART thread-flip stall of 1.2 to 1.4 s (72 frames skipped); the
  same stall shows mid-stream (2.2 s and 0.6 s) while the USB pad is attached. Each stop also posts
  to the input handler after its thread quit (`releaseControllerNumber`), and the message is
  dropped. The driver's 100 ms write, its stop zero and the post are the same at `0929a8bdd`, and no
  18a change found explains the stall, whose cause is open. Planned for 18c.
- **BORE-101, rumble for pads that Android handles natively without force feedback.** On the TV,
  the kernel gives no vibrator to the 8BitDo Ultimate 2 in its Android mode (`2dc8:6012`) or to an
  8BitDo Pro 3 receiver in Switch mode (`057e:2009`), and the Ultimate 2 in Switch mode gets no
  input device at all. Only the XInput mode (`2dc8:310b`) rumbles, through Borealis's USB driver.
  A new feature card.
- **The modes of the 8BitDo Ultimate 2 receiver on the TV:**
  - `2dc8:310b`, XInput: Android sees only a HID mouse and keyboard, and the pad goes to the USB
    driver;
  - `2dc8:6012`: a system gamepad, with no vibrator and no battery;
  - `057e:2009`, for the Switch mode and for the fourth mode: a USB HID device with no input device;
  - `2dc8:6013`, for about 3 s while the mode changes.
- **Logcat shows host addresses.** "Starting parallel poll" writes the host's IPv4 and IPv6
  addresses unmasked. This is by design: logcat skips redaction until export
  ([ADR 0050](../adr/0050-diagnostics-audit-and-interim-settings.md)). The line is the same at
  `0929a8bdd`.
- **Two slips of the round's driver, with no effect left.** A wrong key on the TV started Steam Big
  Picture, which was quit from the menu. A tap on the S22 meant for the starting screen landed on
  the stream as one click on the PC.
- **Not run, for lack of hardware or host:** A1, A6, A7, A9 to A13, C1, C2, F1, F8, F11 and F12, and
  the parts named in each row.
- **Left on the devices:** the S22 keeps the home-screen shortcut of F15, which is the owner's to
  keep. The apps hidden for E3 and E4 were shown again, and Show hidden apps is off. The TV was put
  to sleep at the end.

## 25. Results: Sprint 18b-2

Sprint 18b-2 refactored the video, audio and stream-activity code without changing behaviour, after it fixed
the two known bugs of its wave 0 ([roadmap](../roadmap.md#sprint-18b-refactor-of-the-converted-code-video-audio-and-the-stream-activity-and-test-tooling)).
Sprint 18b-1 changed tests and tooling, with test seams and shared constants in a few app classes and no change
in behaviour, so it had no device round.

**Result: passed, as the owner reported it.** On 2026-12-23, before pull request 139 was merged, the owner
said that the round had already run, that everything was OK, and that there was nothing to report.

The report was made from memory, some time after the round. So this section has no table, and it must not be read as a
`pass` for each step. These were not recorded:

- the date of the round, the devices, and the build and the host version it ran on;
- a result for each step, or which steps did not run for lack of hardware (for example a pen, DeX or a
  surround system);
- whether the known issues of the checklist (BORE-153, BORE-157, BORE-158, BORE-160 and BORE-165) were seen. They
  stay open.

The round's steps are the
[checklist on pull request 139](https://github.com/magalz/Borealis/pull/139#issuecomment-6881341316), posted on
2026-11-14 for the Galaxy S22 and the Google TV Streamer. It covers the start and the end of a stream, the
picture and the decoder recovery, touch, pen, keyboard and mouse, the audio, and the display modes, HDR and
gamepads on the TV.

No card came out of the round. A later round that needs a result for one of these steps runs that step again.

## 26. Results: Sprint 18c

Sprint 18c settled the places of the converted code that change behaviour, and the known bugs
([roadmap](../roadmap.md#sprint-18c-the-behaviour-bound-places-of-the-converted-code)). Its round is
[section 3.34](#334-sprint-18c-checks). It ran on 2026-12-25, after the merge of pull request 153.

**Result: passed.** No step failed, no defect of Sprint 18c was found, and the crash buffer stayed
empty on both devices. Steps 14, 15, 29 and 33 did not run, nor did the HDR part of step 23.

### Setup of the round

- **Builds:** the release builds of `0b9b96e54` (old) and `4890cf68b` (new, the merge commit of pull
  request 153), signed with the same key.
- **Devices:** the Samsung Galaxy S22 (Android 16) on USB and the Google TV Streamer (Android 14) on
  wireless ADB. The S22 ran both builds. The TV ran the new one.
- **Host:** LuminalShine 26.12.0 on Windows 11.
- **How the steps were read:** the bars from the list of composed layers (`dumpsys SurfaceFlinger`),
  with no capture of the stream. "Owner" marks what the owner did by hand or judged.
- **Virtual pads and mouse:** steps 17, 19 and 21 used devices made on the S22 with
  `/system/bin/hid`, and a program on the PC that read the pointer, a test window or the gyro. In
  step 19 the motion came from the real sensors of the phone. This cannot make a USB pad, so step 20
  needs a real one.

### Steps of section 3.34

| Step | Device | Result | Notes |
| --- | --- | --- | --- |
| 1 Old build, split screen | S22 | pass | Nothing of the picture or the menu is under a bar. |
| 2 Update over the old build | S22 | pass | |
| 3 Stream after the update | S22 | pass | No pairing prompt. |
| 4 Close and open the app | S22 | pass | |
| 5 Full screen | S22 | pass | The navigation bar shows while the stream connects and is gone about 1 s after. The old build does the same. |
| 6 Swipe the bars in | S22 | pass | |
| 7 Keyboards and menu | S22 | pass (owner) | |
| 8 Rotation, lock and unlock | S22 | pass (owner) | |
| 9 Picture-in-picture | S22 | pass (owner) | |
| 10 Split screen | S22 | pass | The same frames as step 1, so BORE-183 needs no follow-up for split screen. |
| 11 3-button navigation | S22 | pass | |
| 12 Display cutout | S22 | pass | 2340x1080, from edge to edge. |
| 13 Picture and menu | TV | pass | |
| 14 Pen at the edge | S22 | not run | No result was reported. |
| 15 Pen outside the picture | S22 | not run | No result was reported. Known: BORE-165. |
| 16 Three fingers, then a tap | S22 | pass (owner) | |
| 17 Two pads on one number | S22 | pass | The window followed the pointer while one pad held A, and was dropped when the last pad let go. |
| 18 Gamepad mouse row | TV | pass (owner) | |
| 19 Phone sensors for a pad | S22 | pass | Each gyro axis matches the change of gravity, with the same sign and scale in both landscapes. The first try stayed in one landscape, because auto-rotate was off. |
| 20 USB pad, rumble and unplug | TV | pass (owner) | On the TV, because the cable held the USB port of the S22. The 8BitDo Ultimate 2 in XInput: the prompt appeared, the pad rumbled, the receiver was pulled during a rumble, and the stream went on. |
| 21 Mouse after the menu | S22 | pass | The capture was released with the menu open and taken again after it closed. |
| 22 Stop during a start | S22 | pass | |
| 23 HDR and refresh rate | TV | partly | A 60 fps stream ran. HDR is not applicable: the TV reports no HDR type, and the app hides the row. |
| 24 5.1, then stereo | TV | pass (owner) | The TV's output has two channels, so the app asked the host for stereo and logged it. |
| 25 Background, and Balanced | S22, TV | pass (owner) | No stutter seen, and no `ContextCompat` warning. |
| 26 Quit from the menu | S22 | pass | |
| 27 Start over a running game | S22 | pass | |
| 28 LuminalShine stopped | S22 | pass | Offline in about 40 s. "This PC is offline." was read with the Wi-Fi off, which takes the same path. The script expected another text for this PC and is corrected. |
| 29 Wake the PC | S22 | not run | The PC does not sleep. Left to a test with beta testers. |
| 30 Wi-Fi off and on | S22 | pass | Online about 4 s after the Wi-Fi came back. |
| 31 TV channel | TV | not applicable | The Streamer's home screen shows no rows of third-party apps. |
| 32 Diagnostic bundle | S22 | pass | No address, host name, key or stack trace in the HOST, PAIR and LAUNCH records. The bundle held no failure record, so their form was not seen on a device. |
| 33 Stall with a USB pad | TV | not run | Optional. BORE-174 stays open. |
| 34 End | S22, TV | partly | See "What was left on the devices". |

### Findings of the round

- **The virtual Xbox pads of the host send no buttons to games (not Borealis).** With the emulated
  gamepad type set to Xbox One or Xbox Series, Windows shows the right buttons and sticks through
  its joystick API, and zeros through XInput. Both builds do the same. With DS4 the buttons work in
  Steam, and the rumble of the PC reaches the app. The cause, in the host's driver or in Windows, is
  not known.
- **BORE-188, the receiver of the 8BitDo Pro 3.** On the TV it shows up in XInput (`2dc8:310b`), leaves
  after about 1.2 s and comes back as a Switch Pro Controller (`057e:2009`), which has no vibrator
  there, in each mode of the pad. The USB driver waits 1 s before it looks at a new device. Whether
  the receiver would stay in XInput if the app took it at once is not tested.
- **A pad that connects again starts as a mouse** when Gamepad mouse is on in that stream, by the menu
  or by a held Start. The owner saw it over Bluetooth, and the code explains it: the setting holds for
  the whole stream and for each pad, in the old build too. Whether to change it is the owner's
  decision.
- **Multiple controllers off keeps a pad on the PC** after the real one is switched off. That is what the
  option says it does. With it on, the PC's pad goes away in 1 to 3 s.
- **A public IPv6 address in the bundle,** in a line of the inherited code, with "Mask addresses" off.
  Sprint 19 covers the mask.

### What was left on the devices

- **S22:** the new build. Verbose logging and Picture-in-picture were still on when the phone was
  switched off, before the end of step 34.
- **TV:** the new build, its settings put back, asleep.
- **PC:** the emulated gamepad type is DS4. It was Xbox One.
