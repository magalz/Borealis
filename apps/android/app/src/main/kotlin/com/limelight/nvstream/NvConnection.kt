package com.limelight.nvstream

import android.app.ActivityManager
import android.content.Context
import com.limelight.LimeLog
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.LimelightCryptoProvider
import com.limelight.nvstream.http.NvApp
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.HeldStageFailures
import io.github.magalz.borealis.host.failure.CauseKind
import io.github.magalz.borealis.host.failure.FailureCauses
import io.github.magalz.borealis.host.failure.StartSteps
import io.github.magalz.borealis.host.launch.AppNameLookup
import io.github.magalz.borealis.host.launch.ConflictActions
import io.github.magalz.borealis.host.launch.ConflictJoin
import io.github.magalz.borealis.host.launch.ConflictPrompt
import io.github.magalz.borealis.host.launch.HostError
import io.github.magalz.borealis.host.launch.HostErrorExtractor
import io.github.magalz.borealis.host.launch.LaunchAttempt
import io.github.magalz.borealis.host.launch.LaunchConflicts
import io.github.magalz.borealis.host.launch.LaunchHooks
import io.github.magalz.borealis.host.launch.LaunchOutcome
import io.github.magalz.borealis.host.launch.LaunchRequest
import io.github.magalz.borealis.host.launch.LaunchRetries
import io.github.magalz.borealis.host.launch.RequestedApp
import io.github.magalz.borealis.host.launch.ResumeCollisions
import io.github.magalz.borealis.host.launch.RetryProgress
import io.github.magalz.borealis.host.launch.RunningAppReader
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.StartFailureLog
import io.github.magalz.borealis.stream.Utf8Text
import java.io.IOException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.xmlpull.v1.XmlPullParserException

// The markers of the import groups of the Java, which ktfmt sorts together:
// BOREALIS: standard UTF-8 for typed text (stream.keyframe)
// BOREALIS: typed failure causes (host.failure)
// BOREALIS: LuminalShine launch retries (host.launch)

// What is left of the inherited Java's suppressions waits for later sprints:
// - TooManyFunctions, LargeClass and LongParameterList: the class waits for its split
//   (Sprint 18d backlog).
@Suppress("TooManyFunctions", "LargeClass", "LongParameterList")
open class NvConnection(
    // Context parameters
    appContext: Context,
    host: ComputerDetails.AddressTuple?,
    httpsPort: Int,
    config: StreamConfiguration?,
    private val cryptoProvider: LimelightCryptoProvider?,
    serverCert: X509Certificate?,
) {
    private val context = ConnectionContext()
    private val isMonkey: Boolean

    // BOREALIS: set by cancelLaunch() when the user leaves before the stream started, and by stop()
    // too. Nothing resets it: a stopped NvConnection is never started again, one serves one stream
    // (host.launch)
    @Volatile private var launchCancelled = false

    // BOREALIS: one resolution of "an app is already running" per launch (host.launch)
    private val conflicts =
        LaunchConflicts(BooleanSupplier { launchCancelled }, Runnable { cancelLaunch() })

    // BOREALIS: wait, then restart once, when a /resume collides with another device's launch
    // (host.launch)
    private val collisions =
        ResumeCollisions(
            BooleanSupplier { launchCancelled },
            RetryProgress { c, a, m, d -> context.listener.launchRetrying(c, a, m, d) },
            Supplier<String?> { checkNotNull(context.serverAddress).address },
        )

    private val connectionType = ServerConnectionType(appContext, context)

    private val negotiation = HostNegotiation(context, collisions, connectionType)

    // BOREALIS: why the last start failed, for the connection error screen (host.failure)
    @Volatile private var lastFailureCause = CauseKind.NONE
    @Volatile private var lastHttpCode = 0
    @Volatile private var launchRetried = false

    // BOREALIS: the HTTP step of the start that is under way, the stage word of a failure's
    // raw code (host.failure)
    @Volatile private var startStep: String = StartSteps.SERVER_INFO

    // BOREALIS: true only between a started connection and stop(); written under the MoonBridge
    // lock (stream.keyframe)
    @Volatile private var connected = false

    // BOREALIS: true from the moment this connection takes the bridge until it gave it back: the
    // native calls are process-global, so stop() makes them only while this holds, and never for a
    // connection that did not set the bridge up (or whose bridge another connection may own by
    // now). Written under the MoonBridge monitor and under bridgeFlagLock (host.launch)
    @Volatile private var bridgeSetUp = false

    // BOREALIS: orders the read of bridgeSetUp and the interrupt that stop() makes on it against
    // every write of the flag. The interrupt flag of the native library is process-global and the
    // next start clears it: an interrupt that was decided while this connection had the bridge must
    // be made before the flag goes false and the place goes back, or it lands on the start of the
    // next connection. Held only for those steps, never across a native call that can block, so a
    // stop can still interrupt a start that runs; taken inside the MoonBridge monitor, never the
    // other way round (host.launch)
    private val bridgeFlagLock = Any()

    // BOREALIS: true while this connection holds the place of connectionAllowed, from the acquire
    // of its start until stop(), or a start that ends without a stream, gives it back (host.launch)
    private val holdsPlace = AtomicBoolean(false)

    // BOREALIS: the client of the /launch that the host accepted, until the native stream started:
    // what a leave before the stream asks to /cancel. Only for a launch (a resume may join the app
    // of another device, and a refused launch started nothing) and not for a GFE host (host.launch)
    @Volatile private var acceptedLaunch: NvHTTP? = null

    // BOREALIS: the launch generation that the accepted /launch took, meaningful while
    // acceptedLaunch is set (host.launch)
    @Volatile private var acceptedGeneration = 0L

    // BOREALIS: the /cancel of an abandoned launch is sent once per connection (host.launch)
    private val launchCancelSent = AtomicBoolean(false)

    // BOREALIS: the app that this start asks for: the configured one, or the one that the lookup by
    // name found when the configuration came without an id; set by startApp, on the start thread
    // (host.launch)
    private lateinit var appToStart: NvApp

    init {
        context.serverAddress = host
        context.httpsPort = httpsPort
        context.streamConfig = config
        context.serverCert = serverCert

        // This is unique per connection
        context.riKey = generateRiAesKey()
        context.riKeyId = generateRiKeyId()

        isMonkey = ActivityManager.isUserAMonkey()
    }

    fun stop() {
        // BOREALIS: first, so that a start still on its way ends without a stream that nobody
        // would stop: the start thread checks it after it got the place and again under the bridge
        // monitor, which the stop below takes after this (host.launch)
        cancelLaunch()
        connected = false // BOREALIS: no new keyframe request from here on (stream.keyframe)
        // Interrupt any pending connection. This is thread-safe.
        // BOREALIS: only a connection that set the bridge up. The cancel above is written before
        // this read, and the start thread writes the flag before it reads the cancel: either it
        // sees the cancel and never begins, or this sees the flag and interrupts. The opposite
        // order on the start side would let a start begin after a stop that skipped the interrupt
        // (host.launch)
        synchronized(bridgeFlagLock) {
            if (bridgeSetUp) {
                MoonBridge.interruptConnection()
            }
        }

        // Moonlight-core is not thread-safe with respect to connection start and stop, so
        // we must not invoke that functionality in parallel.
        synchronized(MoonBridge::class.java) {
            // BOREALIS: the flag is consumed, so that a second stop makes no native call either:
            // by then another connection may own the bridge (host.launch)
            val setUp =
                synchronized(bridgeFlagLock) {
                    bridgeSetUp.also { bridgeSetUp = false }
                }
            if (setUp) {
                MoonBridge.stopConnection()
            }
            // BOREALIS: the start thread may have set it again before it saw the interrupt
            // (stream.keyframe)
            connected = false
            if (setUp) {
                MoonBridge.cleanupBridge()
            }
        }

        // Now a pending connection can be processed
        releasePlace()
    }

    // BOREALIS: gives the place back once, and only when this connection holds it: stop() of a
    // connection that never took one, or a second stop(), must not add a place (host.launch)
    private fun releasePlace() {
        if (holdsPlace.compareAndSet(true, false)) {
            connectionAllowed.release()
        }
    }

    // BOREALIS: ends the retry wait of start() without stop(): a stream's place is only given back
    // by stop() (host.launch)
    fun cancelLaunch() {
        launchCancelled = true
    }

    // BOREALIS: the start failed because another device was starting its stream (host.launch)
    open fun endedByResumeCollision(): Boolean = collisions.collided()

    open fun lastFailureCause(): CauseKind = lastFailureCause

    // BOREALIS: the status of the host's answer when lastFailureCause() is HTTP, otherwise 0
    // (host.failure)
    open fun lastHttpCode(): Int = lastHttpCode

    // BOREALIS: the host kept asking to retry /launch or /resume (409 or 503) until the client gave
    // up (host.failure)
    open fun launchRetriesExhausted(): Boolean =
        FailureCauses.retriesExhausted(
            launchRetried,
            if (lastFailureCause == CauseKind.HTTP) lastHttpCode else null,
        )

    // BOREALIS: records why the start failed (host.failure)
    private fun recordStartFailure(e: Throwable) {
        val httpCode: Int? = if (e is HostHttpResponseException) e.errorCode else null
        lastHttpCode = httpCode ?: 0
        lastFailureCause = FailureCauses.of(e, httpCode)
    }

    // BOREALIS: asks the host for a new keyframe; does nothing before the stream started or
    // after it stopped (stream.keyframe)
    fun requestKeyframe() {
        if (connected) {
            MoonBridge.requestIdrFrame()
        }
    }

    // BOREALIS: /launch and /resume through the host.launch retry runner (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    private fun launchWithRetry(h: NvHTTP, verb: String, appId: Int): LaunchOutcome {
        startStep = verb // BOREALIS: host.failure
        context.listener.launchStarting("resume" == verb) // BOREALIS: host.failure
        // BOREALIS: a stop or a cancel during /serverinfo, /applist or the connection-type
        // detection must keep the first request from being sent. Only a GFE host needs it here: its
        // request is made at once, while the runner below checks the cancel before the first
        // request to any other host, and records it in the audit trail, which this return would
        // skip. The callers take CANCELLED as "the user left, nothing to report" (host.launch)
        if (context.isNvidiaServerSoftware && launchCancelled) {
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
                BooleanSupplier { launchCancelled },
                RetryProgress { c, a, m, d ->
                    launchRetried = true
                    context.listener.launchRetrying(c, a, m, d)
                },
                BooleanSupplier { conflicts.isOpen() },
            ),
        )
    }

    // BOREALIS: Join: /resume of the running app, with upstream's message when the host answers 200
    // without resuming. When it is the app that this start asked for, it waits for a busy host and
    // lets a failed RTSP handshake right after it restart the start, as the chosen resume does
    // (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    private fun joinRunning(h: NvHTTP, context: ConnectionContext, appId: Int): LaunchOutcome {
        val askedFor = appId == appToStart.appId
        if (askedFor && !collisions.settleBeforeResume()) {
            return LaunchOutcome.CANCELLED
        }
        val joined = launchWithRetry(h, "resume", appId)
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
    private fun conflictActions(h: NvHTTP, context: ConnectionContext): ConflictActions {
        val listener = context.listener
        return ConflictActions(
            ConflictPrompt { runningId, runningName, requestedId, requestedName, answer ->
                listener.launchConflict(runningId, runningName, requestedId, requestedName, answer)
            },
            LaunchAttempt { launchNotRunningApp(h, context) },
            ConflictJoin { id -> joinRunning(h, context, id) },
            LaunchAttempt { quitAndLaunch(h, context) },
        )
    }

    private fun requestedApp(context: ConnectionContext): RequestedApp {
        val streamConfig = checkNotNull(context.streamConfig)
        return RequestedApp(appToStart.appId, appToStart.appName, streamConfig.resumeChosen)
    }

    // BOREALIS: another app is running although /serverinfo said none, or a launch was refused
    // because an app runs: wait for it to end, then ask, once (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    private fun resolveConflict(h: NvHTTP, context: ConnectionContext): Boolean =
        conflicts.resolve(
            RunningAppReader { h.getCurrentGame(h.getServerInfo(true)) },
            AppNameLookup { id -> h.getAppById(id)?.appName },
            requestedApp(context),
            conflictActions(h, context),
            checkNotNull(context.serverAddress).address,
        )

    // BOREALIS: /serverinfo has just shown the app that this start asked for, and the user did not
    // choose to resume it: ask at once, once (host.launch)
    @Throws(IOException::class, XmlPullParserException::class)
    private fun askAboutRunning(h: NvHTTP, context: ConnectionContext, runningAppId: Int): Boolean =
        conflicts.askAbout(
            runningAppId,
            AppNameLookup { id -> h.getAppById(id)?.appName },
            requestedApp(context),
            conflictActions(h, context),
            checkNotNull(context.serverAddress).address,
        )

    @Throws(XmlPullParserException::class, IOException::class)
    private fun startApp(): Boolean {
        val h =
            NvHTTP(
                checkNotNull(context.serverAddress),
                context.httpsPort,
                context.serverCert,
                checkNotNull(cryptoProvider),
            )

        val serverInfo = negotiation.readServerInfo(h)
        if (!negotiation.acceptServer(h, serverInfo)) {
            return false
        }

        val streamConfig = checkNotNull(context.streamConfig)
        if (!negotiation.negotiateStream(h, serverInfo, streamConfig)) {
            return false
        }

        //
        // Video stream format will be decided during the RTSP handshake
        //

        return launchOrResume(h, serverInfo, streamConfig)
    }

    /** Finds the app to start, then resumes it when it runs and launches it when it does not. */
    @Throws(IOException::class, XmlPullParserException::class)
    private fun launchOrResume(
        h: NvHTTP,
        serverInfo: String,
        streamConfig: StreamConfiguration,
    ): Boolean {
        val app = lookUpApp(h, checkNotNull(streamConfig.app)) ?: return false
        appToStart = app // BOREALIS: launch and ask with the id that was found

        // If there's a game running, resume it
        return if (h.getCurrentGame(serverInfo) != 0) {
            resumeRunningApp(h, serverInfo, streamConfig)
        } else {
            launchNotRunningApp(h, context)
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
            LaunchOutcome.FALLBACK_TO_LAUNCH -> launchNotRunningApp(h, context)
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
        if (h.getCurrentGame(serverInfo) != appToStart.appId) {
            // BOREALIS: ask before quitting another device's app; a restart never quits it
            return collisions.differentAppRunning(LaunchAttempt { resolveConflict(h, context) })
        }
        // BOREALIS: nothing tells this session from another device's: ask, unless the user chose
        // Resume or Continue for this app (host contract 7.6). A restart went through that already
        val restart = collisions.isRestart()
        if (!restart && !streamConfig.resumeChosen) {
            return askAboutRunning(h, context, appToStart.appId)
        }
        if (!restart) {
            conflicts.joinedByChoice(checkNotNull(context.serverAddress).address, appToStart.appId)
        }
        return null
    }

    // BOREALIS: wait while the host is busy; retries, cancellation and the no-app fallback
    @Throws(IOException::class, XmlPullParserException::class)
    private fun requestResume(h: NvHTTP): LaunchOutcome {
        val resumed =
            if (collisions.settleBeforeResume()) {
                launchWithRetry(h, "resume", appToStart.appId)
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

    @Throws(IOException::class, XmlPullParserException::class)
    protected open fun quitAndLaunch(h: NvHTTP, context: ConnectionContext): Boolean {
        // BOREALIS: the user left, possibly with the answer Quit: the host's app, which may belong
        // to another device, is not ended for a stream that nobody watches (host.launch)
        if (launchCancelled) {
            return false
        }
        startStep = StartSteps.QUIT // BOREALIS: host.failure
        // false when the host did not take the quit or refused it, both already told to the
        // listener
        val ended =
            try {
                h.quitApp() || quitNotTaken(context)
            } catch (e: HostHttpResponseException) {
                refusedQuit(e, context)
            }

        // BOREALIS: left while the host ended the app: no launch, and no word to the listener
        // (host.launch)
        if (!ended || launchCancelled) {
            return false
        }
        return launchNotRunningApp(h, context)
    }

    private fun quitNotTaken(context: ConnectionContext): Boolean {
        context.listener.displayMessage(
            "Failed to quit previous session! You must quit it manually"
        )
        return false
    }

    // The host refused the quit. One of its statuses has a message of its own; any other one goes
    // up to the start.
    private fun refusedQuit(e: HostHttpResponseException, context: ConnectionContext): Boolean {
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
    private fun launchNotRunningApp(h: NvHTTP, context: ConnectionContext): Boolean {
        // Launch the app since it's not running
        // BOREALIS: retries and cancellation
        return when (launchWithRetry(h, "launch", appToStart.appId)) {
            LaunchOutcome.CANCELLED -> false
            // BOREALIS: ask the user once
            LaunchOutcome.CONFLICT -> resolveConflict(h, context)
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

    fun start(
        audioRenderer: AudioRenderer?,
        videoDecoderRenderer: VideoDecoderRenderer?,
        connectionListener: NvConnectionListener?,
    ) {
        Thread {
            runStart(audioRenderer, videoDecoderRenderer, connectionListener)
            cancelAbandonedLaunch() // BOREALIS: host.launch
        }
            .start()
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
    private fun cancelAbandonedLaunch() {
        val h = acceptedLaunch ?: return
        if (
            !launchCancelled ||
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

    // BOREALIS: sets the flag that says this connection has the bridge, and takes it back when the
    // user already left: the start is then not to begin. The flag is written before the cancel is
    // read, and the read of the stop (which writes the cancel and then reads the flag) is the same
    // step against this one: the stop never sees the flag of a start that did not begin, and sees
    // it, and interrupts, for one that did (host.launch)
    private fun setBridgeUpUnlessCancelled(): Boolean =
        synchronized(bridgeFlagLock) {
            bridgeSetUp = true
            val cancelled = launchCancelled
            if (cancelled) {
                bridgeSetUp = false
            }
            !cancelled
        }

    // BOREALIS: the native start answered: a stream that started has nothing left to cancel on the
    // host (host.launch)
    private fun nativeStartEnded(ret: Int) {
        if (ret == 0) {
            acceptedLaunch = null
        }
    }

    /** What the thread of [start] does. */
    private fun runStart(
        audioRenderer: AudioRenderer?,
        videoDecoderRenderer: VideoDecoderRenderer?,
        connectionListener: NvConnectionListener?,
    ) {
        context.connListener = connectionListener
        // A null renderer or listener fails here, in the thread, at its first use, as in the Java.
        context.videoCapabilities = checkNotNull(videoDecoderRenderer).getCapabilities()

        val appName = checkNotNull(checkNotNull(context.streamConfig).app).appName

        lastFailureCause = CauseKind.NONE // BOREALIS: host.failure
        lastHttpCode = 0 // BOREALIS
        launchRetried = false // BOREALIS
        acceptedLaunch = null // BOREALIS: host.launch
        startStep = StartSteps.SERVER_INFO // BOREALIS

        context.listener.stageStarting(appName)

        if (!startOnHost(appName)) {
            return
        }

        // BOREALIS: before the semaphore, whose place a stream gives back only by stop()
        if (launchCancelled) {
            return
        }

        val ib = ByteBuffer.allocate(RI_IV_SIZE)
        ib.putInt(context.riKeyId)

        if (!takePlace()) {
            return
        }

        // Moonlight-core is not thread-safe with respect to connection start and stop, so
        // we must not invoke that functionality in parallel.
        synchronized(MoonBridge::class.java) {
            startNative(audioRenderer, videoDecoderRenderer, connectionListener, ib.array())
        }
    }

    /**
     * The part of the start that talks to the host, up to the stage that is complete. False when
     * the start is over: the host or the user ended it, and the listener has been told, unless the
     * user left.
     */
    private fun startOnHost(appName: String?): Boolean =
        try {
            if (startApp()) {
                context.listener.stageComplete(appName)
                true
            } else {
                // BOREALIS: the user left, nothing to report
                if (!launchCancelled) {
                    // BOREALIS: the step, not the app name
                    context.listener.stageFailed(startStep, 0, 0)
                }
                false
            }
        } catch (e: HostHttpResponseException) {
            failedOnTheHost(e)
            false
        } catch (e: XmlPullParserException) {
            failedOnTheNetwork(e)
            false
        } catch (e: IOException) {
            failedOnTheNetwork(e)
            false
        }

    /**
     * Takes the place of the connection semaphore, to have only one connection going at once. False
     * when the start is over: it was interrupted while it waited, or the user left.
     */
    private fun takePlace(): Boolean {
        try {
            connectionAllowed.acquire()
        } catch (e: InterruptedException) {
            // BOREALIS: the exception text goes to the log only
            StartFailureLog.failed(startStep, e)
            // BOREALIS: the step, not the app name
            context.listener.stageFailed(startStep, 0, 0)
            return false
        }
        // BOREALIS: before the cancel check, so that a stop() from here on gives the place back
        // too (host.launch)
        holdsPlace.set(true)
        // BOREALIS: left while waiting for the semaphore
        if (launchCancelled) {
            releasePlace()
            return false
        }
        return true
    }

    /** The native start, which [runStart] calls with the monitor of the bridge held. */
    private fun startNative(
        audioRenderer: AudioRenderer?,
        videoDecoderRenderer: VideoDecoderRenderer?,
        connectionListener: NvConnectionListener?,
        iv: ByteArray,
    ) {
        // BOREALIS: a whole stop() may have come since the check above, and the native start
        // would reset its interrupt: the start is either complete before the stop takes the
        // monitor, and the stop then stops it, or it never begins. The flag is written before
        // the cancel is read: stop() writes the cancel and then reads the flag outside the
        // monitor to decide on the interrupt, so either this sees the cancel and never begins,
        // or the stop sees the flag and interrupts. The opposite order would let the start
        // begin after a stop that skipped the interrupt (host.launch)
        if (!setBridgeUpUnlessCancelled()) {
            releasePlace()
            return
        }
        // BOREALIS: hold an RTSP failure that collides with another device
        MoonBridge.setupBridge(
            videoDecoderRenderer,
            audioRenderer,
            HeldStageFailures(checkNotNull(connectionListener), collisions),
        )
        val ret = startNativeConnection(iv)
        connected = ret == 0 // BOREALIS: stream.keyframe
        nativeStartEnded(ret) // BOREALIS: host.launch
        if (ret != 0) {
            failedNativeStart(audioRenderer, videoDecoderRenderer, connectionListener)
        }
    }

    private fun startNativeConnection(iv: ByteArray): Int {
        val streamConfig = checkNotNull(context.streamConfig)
        return MoonBridge.startConnection(
            checkNotNull(context.serverAddress).address,
            context.serverAppVersion,
            context.serverGfeVersion,
            context.rtspSessionUrl,
            context.serverCodecModeSupport,
            context.negotiatedWidth,
            context.negotiatedHeight,
            streamConfig.refreshRate,
            streamConfig.bitrate,
            context.negotiatedPacketSize,
            context.negotiatedRemoteStreaming,
            checkNotNull(streamConfig.audioConfiguration).toInt(),
            streamConfig.supportedVideoFormats,
            streamConfig.clientRefreshRateX100,
            checkNotNull(context.riKey).encoded,
            iv,
            context.videoCapabilities,
            streamConfig.colorSpace,
            streamConfig.colorRange,
        )
    }

    /**
     * The native start answered with an error: cleans the bridge up, gives the place back and
     * restarts the start at most once.
     */
    private fun failedNativeStart(
        audioRenderer: AudioRenderer?,
        videoDecoderRenderer: VideoDecoderRenderer?,
        connectionListener: NvConnectionListener?,
    ) {
        // LiStartConnection() failed, so the caller is not expected
        // to stop the connection themselves. We need to release their
        // semaphore count for them.
        // BOREALIS: and the bridge: LiStartConnection undid its own work, so what is left
        // is the renderers and the listener of this start, which must not outlive it. The
        // flag goes before the place, because another connection may start right after
        // this one gave it back, and a late stop() of this one must then make no native
        // call; a restart sets it again. A stop that read the flag has made its interrupt
        // by the time the lock lets the clear through, so it cannot land on the start of
        // the connection that takes the place next (host.launch)
        MoonBridge.cleanupBridge()
        synchronized(bridgeFlagLock) { bridgeSetUp = false }
        releasePlace()
        // BOREALIS: restart the whole start once
        if (collisions.restartAfterFailure()) {
            start(audioRenderer, videoDecoderRenderer, connectionListener)
        }
    }

    /** The host answered a request of the start with a status that is not 200. */
    private fun failedOnTheHost(e: HostHttpResponseException) {
        // BOREALIS: the user left during the request, nothing to report
        if (launchCancelled) {
            return
        }
        // BOREALIS: the log masks addresses; the screen never shows the exception text
        StartFailureLog.failed(startStep, e)
        recordStartFailure(e) // BOREALIS: host.failure
        // BOREALIS: the step, not the app name
        context.listener.stageFailed(startStep, 0, e.errorCode)
    }

    /** The XML of the host, or the connection to it, failed during the start. */
    private fun failedOnTheNetwork(e: Exception) {
        // BOREALIS: the user left during the /serverinfo retry, nothing to report
        if (launchCancelled) {
            return
        }
        // BOREALIS: the log masks addresses; the screen never shows the exception text
        StartFailureLog.failed(startStep, e)
        recordStartFailure(e) // BOREALIS: host.failure
        // BOREALIS: the step, not the app name
        context.listener.stageFailed(
            startStep,
            MoonBridge.ML_PORT_FLAG_TCP_47984 or MoonBridge.ML_PORT_FLAG_TCP_47989,
            0,
        )
    }

    open fun sendMouseMove(deltaX: Short, deltaY: Short) {
        if (!isMonkey) {
            MoonBridge.sendMouseMove(deltaX, deltaY)
        }
    }

    fun sendMousePosition(x: Short, y: Short, referenceWidth: Short, referenceHeight: Short) {
        if (!isMonkey) {
            MoonBridge.sendMousePosition(x, y, referenceWidth, referenceHeight)
        }
    }

    fun sendMouseMoveAsMousePosition(
        deltaX: Short,
        deltaY: Short,
        referenceWidth: Short,
        referenceHeight: Short,
    ) {
        if (!isMonkey) {
            MoonBridge.sendMouseMoveAsMousePosition(deltaX, deltaY, referenceWidth, referenceHeight)
        }
    }

    open fun sendMouseButtonDown(mouseButton: Byte) {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.PRESS_EVENT, mouseButton)
        }
    }

    open fun sendMouseButtonUp(mouseButton: Byte) {
        if (!isMonkey) {
            MoonBridge.sendMouseButton(MouseButtonPacket.RELEASE_EVENT, mouseButton)
        }
    }

    open fun sendControllerInput(
        controllerNumber: Short,
        activeGamepadMask: Short,
        buttonFlags: Int,
        leftTrigger: Byte,
        rightTrigger: Byte,
        leftStickX: Short,
        leftStickY: Short,
        rightStickX: Short,
        rightStickY: Short,
    ) {
        if (!isMonkey) {
            MoonBridge.sendMultiControllerInput(
                controllerNumber,
                activeGamepadMask,
                buttonFlags,
                leftTrigger,
                rightTrigger,
                leftStickX,
                leftStickY,
                rightStickX,
                rightStickY,
            )
        }
    }

    fun sendKeyboardInput(keyMap: Short, keyDirection: Byte, modifier: Byte, flags: Byte) {
        if (!isMonkey) {
            MoonBridge.sendKeyboardInput(keyMap, keyDirection, modifier, flags)
        }
    }

    open fun sendMouseScroll(scrollClicks: Byte) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll((scrollClicks * WHEEL_DELTA).toShort())
        }
    }

    open fun sendMouseHScroll(scrollClicks: Byte) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll((scrollClicks * WHEEL_DELTA).toShort())
        }
    }

    open fun sendMouseHighResScroll(scrollAmount: Short) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResScroll(scrollAmount)
        }
    }

    open fun sendMouseHighResHScroll(scrollAmount: Short) {
        if (!isMonkey) {
            MoonBridge.sendMouseHighResHScroll(scrollAmount)
        }
    }

    fun sendTouchEvent(
        eventType: Byte,
        pointerId: Int,
        x: Float,
        y: Float,
        pressureOrDistance: Float,
        contactAreaMajor: Float,
        contactAreaMinor: Float,
        rotation: Short,
    ): Int =
        if (!isMonkey) {
            MoonBridge.sendTouchEvent(
                eventType,
                pointerId,
                x,
                y,
                pressureOrDistance,
                contactAreaMajor,
                contactAreaMinor,
                rotation,
            )
        } else {
            MoonBridge.LI_ERR_UNSUPPORTED
        }

    fun sendPenEvent(
        eventType: Byte,
        toolType: Byte,
        penButtons: Byte,
        x: Float,
        y: Float,
        pressureOrDistance: Float,
        contactAreaMajor: Float,
        contactAreaMinor: Float,
        rotation: Short,
        tilt: Byte,
    ): Int =
        if (!isMonkey) {
            MoonBridge.sendPenEvent(
                eventType,
                toolType,
                penButtons,
                x,
                y,
                pressureOrDistance,
                contactAreaMajor,
                contactAreaMinor,
                rotation,
                tilt,
            )
        } else {
            MoonBridge.LI_ERR_UNSUPPORTED
        }

    open fun sendControllerArrivalEvent(
        controllerNumber: Byte,
        activeGamepadMask: Short,
        type: Byte,
        supportedButtonFlags: Int,
        capabilities: Short,
    ): Int =
        MoonBridge.sendControllerArrivalEvent(
            controllerNumber,
            activeGamepadMask,
            type,
            supportedButtonFlags,
            capabilities,
        )

    open fun sendControllerTouchEvent(
        controllerNumber: Byte,
        eventType: Byte,
        pointerId: Int,
        x: Float,
        y: Float,
        pressure: Float,
    ): Int =
        if (!isMonkey) {
            MoonBridge.sendControllerTouchEvent(
                controllerNumber,
                eventType,
                pointerId,
                x,
                y,
                pressure,
            )
        } else {
            MoonBridge.LI_ERR_UNSUPPORTED
        }

    open fun sendControllerMotionEvent(
        controllerNumber: Byte,
        motionType: Byte,
        x: Float,
        y: Float,
        z: Float,
    ): Int =
        if (!isMonkey) {
            MoonBridge.sendControllerMotionEvent(controllerNumber, motionType, x, y, z)
        } else {
            MoonBridge.LI_ERR_UNSUPPORTED
        }

    fun sendControllerBatteryEvent(
        controllerNumber: Byte,
        batteryState: Byte,
        batteryPercentage: Byte,
    ) {
        MoonBridge.sendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage)
    }

    fun sendUtf8Text(text: String?) {
        if (!isMonkey) {
            // BOREALIS: JNI needs standard UTF-8, not Java's modified UTF-8
            MoonBridge.sendUtf8Text(Utf8Text.bytes(requireNotNull(text)))
        }
    }

    companion object {
        private val connectionAllowed = Semaphore(1)

        // BOREALIS: counts the /launch and /resume requests of every connection of the process, one
        // more right before each goes out (host.launch)
        private val launchGeneration = AtomicLong()

        private const val AES_KEY_BITS = 128
        private const val RI_IV_SIZE = 16
        private const val WHEEL_DELTA = 120
        private const val STATUS_NOT_YOUR_SESSION = 470
        private const val STATUS_MINIMIZED = 525
        private const val STATUS_NOT_YOUR_SESSION_TO_QUIT = 599

        private fun generateRiAesKey(): SecretKey {
            val keyGen = KeyGenerator.getInstance("AES")

            // RI keys are 128 bits
            keyGen.init(AES_KEY_BITS)

            return keyGen.generateKey()
        }

        private fun generateRiKeyId(): Int = SecureRandom().nextInt()

        @JvmStatic
        fun findExternalAddressForMdns(stunHostname: String?, stunPort: Int): String? =
            MoonBridge.findExternalAddressIP4(stunHostname, stunPort)
    }
}
