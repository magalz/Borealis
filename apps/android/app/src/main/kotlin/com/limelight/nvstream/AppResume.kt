package com.limelight.nvstream

import com.limelight.LimeLog
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvApp
import com.limelight.nvstream.http.NvHTTP
import io.github.magalz.borealis.host.launch.LaunchAttempt
import io.github.magalz.borealis.host.launch.LaunchConflicts
import io.github.magalz.borealis.host.launch.LaunchOutcome
import io.github.magalz.borealis.host.launch.ResumeCollisions
import java.io.IOException
import org.xmlpull.v1.XmlPullParserException

internal class AppResume(
    private val context: ConnectionContext,
    private val state: LaunchState,
    private val launch: AppLaunch,
    private val conflicts: LaunchConflicts,
    private val collisions: ResumeCollisions,
) {
    /** Finds the app to start, then resumes it when it runs and launches it when it does not. */
    @Throws(IOException::class, XmlPullParserException::class)
    fun launchOrResume(
        h: NvHTTP,
        serverInfo: String,
        streamConfig: StreamConfiguration,
    ): Boolean {
        val app = lookUpApp(h, checkNotNull(streamConfig.app)) ?: return false
        launch.asksFor(app)

        // If there's a game running, resume it
        return if (h.getCurrentGame(serverInfo) != 0) {
            resumeRunningApp(h, serverInfo, streamConfig)
        } else {
            launch.launchNotRunningApp(h)
        }
    }

    // If the client did not provide an exact app ID, do a lookup with the applist
    @Throws(IOException::class, XmlPullParserException::class)
    private fun lookUpApp(h: NvHTTP, configuredApp: NvApp): NvApp? {
        if (configuredApp.isInitialized) {
            return configuredApp
        }
        LimeLog.info(
            "Using deprecated app lookup method - " +
                "Please specify an app ID in your StreamConfiguration instead"
        )
        val found = h.getAppByName(configuredApp.appName)
        if (found == null) {
            context.listener.displayMessage(
                "The app " + configuredApp.appName + " is not in GFE app list"
            )
        }
        return found
    }

    @Throws(IOException::class, XmlPullParserException::class)
    private fun resumeRunningApp(
        h: NvHTTP,
        serverInfo: String,
        streamConfig: StreamConfiguration,
    ): Boolean {
        // BOREALIS: kept outside the try so the fallback launch is not handled as a resume error
        val resumed: LaunchOutcome
        try {
            val answer = askBeforeResume(h, serverInfo, streamConfig)
            if (answer != null) {
                return answer
            }
            resumed = requestResume(h)
        } catch (e: HostHttpResponseException) {
            return refusedResume(e)
        }
        return when (resumed) {
            // BOREALIS: the user left, or the host did not take the /resume
            LaunchOutcome.CANCELLED,
            LaunchOutcome.FAILED -> false
            // BOREALIS: nothing to resume, launch instead
            LaunchOutcome.FALLBACK_TO_LAUNCH -> launch.launchNotRunningApp(h)
            else -> {
                collisions.resumeAccepted(context.isNvidiaServerSoftware) // BOREALIS
                LimeLog.info("Resumed existing game session")
                true
            }
        }
    }

    // BOREALIS: the answer of the question about the app that runs, which ends the start; null when
    // the start goes on to the /resume (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    private fun askBeforeResume(
        h: NvHTTP,
        serverInfo: String,
        streamConfig: StreamConfiguration,
    ): Boolean? {
        if (h.getCurrentGame(serverInfo) != launch.appToStart.appId) {
            // BOREALIS: ask before quitting another device's app; a restart never quits it
            return collisions.differentAppRunning(LaunchAttempt { launch.resolveConflict(h) })
        }
        // BOREALIS: nothing tells this session from another device's: ask, unless the user chose
        // Resume or Continue for this app (host contract 7.6). A restart went through that already
        val restart = collisions.isRestart()
        if (!restart && !streamConfig.resumeChosen) {
            return launch.askAboutRunning(h, launch.appToStart.appId)
        }
        if (!restart) {
            conflicts.joinedByChoice(
                checkNotNull(context.serverAddress).address,
                launch.appToStart.appId,
            )
        }
        return null
    }

    // BOREALIS: wait while the host is busy; retries, cancellation and the no-app fallback
    @Throws(IOException::class, XmlPullParserException::class)
    private fun requestResume(h: NvHTTP): LaunchOutcome {
        val resumed =
            if (collisions.settleBeforeResume()) {
                state.launchWithRetry(h, "resume", launch.appToStart.appId)
            } else {
                LaunchOutcome.CANCELLED
            }
        // BOREALIS: was !h.launchApp(context, "resume", ...)
        if (resumed == LaunchOutcome.FAILED) {
            context.listener.displayMessage("Failed to resume existing session")
        }
        return resumed
    }

    // The host refused the resume. Two of its statuses have a message of their own; any other one
    // goes up to the start.
    private fun refusedResume(e: HostHttpResponseException): Boolean {
        val message =
            when (e.errorCode) {
                // This is the error you get when you try to resume a session that's not yours.
                // Because this is fairly common, we'll display a more detailed message.
                STATUS_NOT_YOUR_SESSION ->
                    "This session wasn't started by this device," +
                        " so it cannot be resumed. End streaming on the original " +
                        "device or the PC itself and try again. (Error code: " +
                        e.errorCode +
                        ")"
                STATUS_MINIMIZED ->
                    "The application is minimized. Resume it on the PC manually or " +
                        "quit the session and start streaming again."
                else -> throw e
            }
        context.listener.displayMessage(message)
        return false
    }

    private companion object {
        const val STATUS_NOT_YOUR_SESSION = 470
        const val STATUS_MINIMIZED = 525
    }
}
