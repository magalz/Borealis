package com.limelight.nvstream

import com.limelight.LimeLog
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvApp
import com.limelight.nvstream.http.NvHTTP
import io.github.magalz.borealis.host.launch.AppNameLookup
import io.github.magalz.borealis.host.launch.ConflictActions
import io.github.magalz.borealis.host.launch.ConflictJoin
import io.github.magalz.borealis.host.launch.ConflictPrompt
import io.github.magalz.borealis.host.launch.LaunchAttempt
import io.github.magalz.borealis.host.launch.LaunchConflicts
import io.github.magalz.borealis.host.launch.LaunchOutcome
import io.github.magalz.borealis.host.launch.RequestedApp
import io.github.magalz.borealis.host.launch.ResumeCollisions
import io.github.magalz.borealis.host.launch.RunningAppReader
import java.io.IOException
import java.util.function.BooleanSupplier
import org.xmlpull.v1.XmlPullParserException

internal class AppLaunch(
    private val context: ConnectionContext,
    private val state: LaunchState,
    private val conflicts: LaunchConflicts,
    private val collisions: ResumeCollisions,
    private val cancelled: BooleanSupplier,
) {
    // BOREALIS: the app that this start asks for: the configured one, or the one that the lookup by
    // name found when the configuration came without an id; set on the start thread (host.launch)
    lateinit var appToStart: NvApp
        private set

    fun asksFor(app: NvApp) {
        appToStart = app // BOREALIS: launch and ask with the id that was found
    }

    // BOREALIS: Join: /resume of the running app, with upstream's message when the host answers 200
    // without resuming. When it is the app that this start asked for, it waits for a busy host and
    // lets a failed RTSP handshake right after it restart the start, as the chosen resume does
    // (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    private fun joinRunning(h: NvHTTP, appId: Int): LaunchOutcome {
        val askedFor = appId == appToStart.appId
        if (askedFor && !collisions.settleBeforeResume()) {
            return LaunchOutcome.CANCELLED
        }
        val joined = state.launchWithRetry(h, "resume", appId)
        if (joined == LaunchOutcome.FAILED) {
            context.listener.displayMessage("Failed to resume existing session")
        }
        if (joined == LaunchOutcome.SUCCEEDED && askedFor) {
            collisions.resumeAccepted(context.isNvidiaServerSoftware)
        }
        return joined
    }

    // BOREALIS: what the user can answer about the app that is running: Join, Quit and relaunch or
    // Cancel (host.launch)
    private fun conflictActions(h: NvHTTP): ConflictActions {
        val listener = context.listener
        return ConflictActions(
            ConflictPrompt { runningId, runningName, requestedId, requestedName, answer ->
                listener.launchConflict(runningId, runningName, requestedId, requestedName, answer)
            },
            LaunchAttempt { launchNotRunningApp(h) },
            ConflictJoin { id -> joinRunning(h, id) },
            LaunchAttempt { quitAndLaunch(h) },
        )
    }

    private fun requestedApp(): RequestedApp {
        val streamConfig = checkNotNull(context.streamConfig)
        return RequestedApp(appToStart.appId, appToStart.appName, streamConfig.resumeChosen)
    }

    // BOREALIS: another app is running although /serverinfo said none, or a launch was refused
    // because an app runs: wait for it to end, then ask, once (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    fun resolveConflict(h: NvHTTP): Boolean =
        conflicts.resolve(
            RunningAppReader { h.getCurrentGame(h.getServerInfo(true)) },
            AppNameLookup { id -> h.getAppById(id)?.appName },
            requestedApp(),
            conflictActions(h),
            checkNotNull(context.serverAddress).address,
        )

    // BOREALIS: /serverinfo has just shown the app that this start asked for, and the user did not
    // choose to resume it: ask at once, once (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    fun askAboutRunning(h: NvHTTP, runningAppId: Int): Boolean =
        conflicts.askAbout(
            runningAppId,
            AppNameLookup { id -> h.getAppById(id)?.appName },
            requestedApp(),
            conflictActions(h),
            checkNotNull(context.serverAddress).address,
        )

    @Throws(IOException::class, XmlPullParserException::class)
    private fun quitAndLaunch(h: NvHTTP): Boolean {
        // BOREALIS: the user left, possibly with the answer Quit: the host's app, which may belong
        // to another device, is not ended for a stream that nobody watches (host.launch)
        if (cancelled.asBoolean) {
            return false
        }
        state.quitStarts() // BOREALIS: host.failure
        // false when the host did not take the quit or refused it, both already told to the
        // listener
        val ended =
            try {
                h.quitApp() || quitNotTaken()
            } catch (e: HostHttpResponseException) {
                refusedQuit(e)
            }

        // BOREALIS: left while the host ended the app: no launch, and no word to the listener
        // (host.launch)
        if (!ended || cancelled.asBoolean) {
            return false
        }
        return launchNotRunningApp(h)
    }

    private fun quitNotTaken(): Boolean {
        context.listener.displayMessage(
            "Failed to quit previous session! You must quit it manually"
        )
        return false
    }

    // The host refused the quit. One of its statuses has a message of its own; any other one goes
    // up to the start.
    private fun refusedQuit(e: HostHttpResponseException): Boolean {
        if (e.errorCode != STATUS_NOT_YOUR_SESSION_TO_QUIT) {
            throw e
        }
        context.listener.displayMessage(
            "This session wasn't started by this device," +
                " so it cannot be quit. End streaming on the original " +
                "device or the PC itself. (Error code: " +
                e.errorCode +
                ")"
        )
        return false
    }

    @Throws(IOException::class, XmlPullParserException::class)
    fun launchNotRunningApp(h: NvHTTP): Boolean {
        // Launch the app since it's not running
        // BOREALIS: retries and cancellation
        return when (state.launchWithRetry(h, "launch", appToStart.appId)) {
            LaunchOutcome.CANCELLED -> false
            // BOREALIS: ask the user once
            LaunchOutcome.CONFLICT -> resolveConflict(h)
            // BOREALIS: was !h.launchApp(context, "launch", ...)
            LaunchOutcome.SUCCEEDED -> {
                LimeLog.info("Launched new game session")
                true
            }
            else -> {
                context.listener.displayMessage("Failed to launch application")
                false
            }
        }
    }

    private companion object {
        const val STATUS_NOT_YOUR_SESSION_TO_QUIT = 599
    }
}
