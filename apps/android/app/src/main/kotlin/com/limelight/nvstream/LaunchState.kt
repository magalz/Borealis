package com.limelight.nvstream

import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvHTTP
import io.github.magalz.borealis.host.failure.StartSteps
import io.github.magalz.borealis.host.launch.HostError
import io.github.magalz.borealis.host.launch.HostErrorExtractor
import io.github.magalz.borealis.host.launch.LaunchAttempt
import io.github.magalz.borealis.host.launch.LaunchConflicts
import io.github.magalz.borealis.host.launch.LaunchHooks
import io.github.magalz.borealis.host.launch.LaunchOutcome
import io.github.magalz.borealis.host.launch.LaunchRequest
import io.github.magalz.borealis.host.launch.LaunchRetries
import io.github.magalz.borealis.host.launch.RetryProgress
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.function.BooleanSupplier
import org.xmlpull.v1.XmlPullParserException

internal class LaunchState(
    private val context: ConnectionContext,
    private val conflicts: LaunchConflicts,
    private val cancelled: BooleanSupplier,
) {
    // BOREALIS: whether the last start was retried, for the connection error screen (host.failure)
    @Volatile
    var launchRetried = false
        private set

    // BOREALIS: the HTTP step of the start that is under way, the stage word of a failure's
    // raw code (host.failure)
    @Volatile
    var startStep: String = StartSteps.SERVER_INFO
        private set

    // BOREALIS: the client of the /launch that the host accepted, until the native stream started:
    // what a leave before the stream asks to /cancel. Only for a launch (a resume may join the app
    // of another device, and a refused launch started nothing) and not for a GFE host (host.launch)
    @Volatile private var acceptedLaunch: NvHTTP? = null

    // BOREALIS: the launch generation that the accepted /launch took, meaningful while
    // acceptedLaunch is set (host.launch)
    @Volatile private var acceptedGeneration = 0L

    // BOREALIS: the /cancel of an abandoned launch is sent once per connection (host.launch)
    private val launchCancelSent = AtomicBoolean(false)

    // BOREALIS: /launch and /resume through the host.launch retry runner (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    fun launchWithRetry(h: NvHTTP, verb: String, appId: Int): LaunchOutcome {
        startStep = verb // BOREALIS: host.failure
        context.listener.launchStarting("resume" == verb) // BOREALIS: host.failure
        // BOREALIS: a stop or a cancel during /serverinfo, /applist or the connection-type
        // detection must keep the first request from being sent. Only a GFE host needs it here: its
        // request is made at once, while the runner below checks the cancel before the first
        // request to any other host, and records it in the audit trail, which this return would
        // skip. The callers take CANCELLED as "the user left, nothing to report" (host.launch)
        if (context.isNvidiaServerSoftware && cancelled.asBoolean) {
            return LaunchOutcome.CANCELLED
        }
        return LaunchRetries.run(
            LaunchRequest(
                context.isNvidiaServerSoftware,
                verb,
                checkNotNull(context.serverAddress).address,
            ),
            LaunchAttempt {
                // BOREALIS: right before the request goes out, so that a cancel that is late can
                // tell that another connection asked the host for a session after this one
                // (host.launch)
                val generation = launchGeneration.incrementAndGet()
                val accepted = h.launchApp(context, verb, appId, context.negotiatedHdr)
                // BOREALIS: what a leave before the stream cancels (host.launch)
                if (accepted && verb == "launch" && !context.isNvidiaServerSoftware) {
                    acceptedGeneration = generation
                    acceptedLaunch = h
                }
                accepted
            },
            LaunchHooks(
                HostErrorExtractor { e ->
                    if (e is HostHttpResponseException) HostError(e.errorCode, e.errorMessage)
                    else null
                },
                cancelled,
                RetryProgress { c, a, m, d ->
                    launchRetried = true
                    context.listener.launchRetrying(c, a, m, d)
                },
                BooleanSupplier { conflicts.isOpen() },
            ),
        )
    }

    // BOREALIS: the start ended because the user left, after the host accepted its /launch and
    // before a stream came: the host would start the app and roll it back later, so it is asked to
    // cancel it, once, off the main thread (this runs on the thread of the start). A refused
    // request is only logged: the rollback of the host is what is left. Not when another connection
    // asked the host for a session since: every connection sends the same unique id and the host's
    // cancel ends the session of whoever asks, so it would end the stream that the user started
    // next. The generation is read right before the request. What is left is the time from that
    // read until the host handles the cancel: a /launch or /resume of another connection that the
    // host handles in it is ended too, and only a cancel that names its session could close that
    // (host.launch)
    fun cancelAbandonedLaunch() {
        val h = acceptedLaunch ?: return
        if (
            !cancelled.asBoolean ||
                !launchCancelSent.compareAndSet(false, true) ||
                launchGeneration.get() != acceptedGeneration
        ) {
            return
        }
        try {
            h.cancelApp()
        } catch (e: IOException) {
            BorealisLog.w(LogTag.LAUNCH, "launch cancel failed", "error" to e.javaClass.simpleName)
        } catch (e: XmlPullParserException) {
            BorealisLog.w(LogTag.LAUNCH, "launch cancel failed", "error" to e.javaClass.simpleName)
        }
    }

    // BOREALIS: the native start answered: a stream that started has nothing left to cancel on the
    // host (host.launch)
    fun nativeStartEnded(ret: Int) {
        if (ret == 0) {
            acceptedLaunch = null
        }
    }

    fun beginStart() {
        launchRetried = false // BOREALIS
        acceptedLaunch = null // BOREALIS: host.launch
        startStep = StartSteps.SERVER_INFO // BOREALIS
    }

    fun quitStarts() {
        startStep = StartSteps.QUIT // BOREALIS: host.failure
    }

    private companion object {
        // BOREALIS: counts the /launch and /resume requests of every connection of the process, one
        // more right before each goes out (host.launch)
        val launchGeneration = AtomicLong()
    }
}
