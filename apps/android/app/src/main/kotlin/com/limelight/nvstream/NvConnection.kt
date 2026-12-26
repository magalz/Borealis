package com.limelight.nvstream

import android.app.ActivityManager
import android.content.Context
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.LimelightCryptoProvider
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.HeldStageFailures
import io.github.magalz.borealis.host.failure.CauseKind
import io.github.magalz.borealis.host.failure.FailureCauses
import io.github.magalz.borealis.host.launch.LaunchConflicts
import io.github.magalz.borealis.host.launch.ResumeCollisions
import io.github.magalz.borealis.host.launch.RetryProgress
import io.github.magalz.borealis.stream.StartFailureLog
import io.github.magalz.borealis.stream.Utf8Text
import java.io.IOException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier
import java.util.function.Supplier
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.xmlpull.v1.XmlPullParserException

// The markers of the import groups of the Java, which ktfmt sorts together:
// BOREALIS: standard UTF-8 for typed text (stream.keyframe)
// BOREALIS: typed failure causes (host.failure)
// BOREALIS: LuminalShine launch retries (host.launch)

// Kept (BORE-217): 18 of the 38 functions are the input calls of the stream; the others start and
// stop it, ask for a keyframe and tell why a start failed.
@Suppress("TooManyFunctions")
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

    private val cancelled = BooleanSupplier { launchCancelled }
    private val launchState = LaunchState(context, conflicts, cancelled)
    private val appLaunch = AppLaunch(context, launchState, conflicts, collisions, cancelled)
    private val appResume = AppResume(context, launchState, appLaunch, conflicts, collisions)

    // BOREALIS: why the last start failed, for the connection error screen (host.failure)
    @Volatile private var lastFailureCause = CauseKind.NONE
    @Volatile private var lastHttpCode = 0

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
            launchState.launchRetried,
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

        return appResume.launchOrResume(h, serverInfo, streamConfig)
    }

    fun start(
        audioRenderer: AudioRenderer?,
        videoDecoderRenderer: VideoDecoderRenderer?,
        connectionListener: NvConnectionListener?,
    ) {
        Thread {
            runStart(audioRenderer, videoDecoderRenderer, connectionListener)
            launchState.cancelAbandonedLaunch() // BOREALIS: host.launch
        }
            .start()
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
        launchState.beginStart() // BOREALIS: host.launch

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
                    context.listener.stageFailed(launchState.startStep, 0, 0)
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
            StartFailureLog.failed(launchState.startStep, e)
            // BOREALIS: the step, not the app name
            context.listener.stageFailed(launchState.startStep, 0, 0)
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
        launchState.nativeStartEnded(ret) // BOREALIS: host.launch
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
        StartFailureLog.failed(launchState.startStep, e)
        recordStartFailure(e) // BOREALIS: host.failure
        // BOREALIS: the step, not the app name
        context.listener.stageFailed(launchState.startStep, 0, e.errorCode)
    }

    /** The XML of the host, or the connection to it, failed during the start. */
    private fun failedOnTheNetwork(e: Exception) {
        // BOREALIS: the user left during the /serverinfo retry, nothing to report
        if (launchCancelled) {
            return
        }
        // BOREALIS: the log masks addresses; the screen never shows the exception text
        StartFailureLog.failed(launchState.startStep, e)
        recordStartFailure(e) // BOREALIS: host.failure
        // BOREALIS: the step, not the app name
        context.listener.stageFailed(
            launchState.startStep,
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

    // Kept (BORE-217): these are the parameters of the native call; an object for them would be
    // made for each input event.
    @Suppress("LongParameterList")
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

    // Kept (BORE-217): these are the parameters of the native call; an object for them would be
    // made for each input event.
    @Suppress("LongParameterList")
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

    // Kept (BORE-217): these are the parameters of the native call; an object for them would be
    // made for each input event.
    @Suppress("LongParameterList")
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

    // Kept (BORE-217): these are the parameters of the native call; an object for them would be
    // made for each input event.
    @Suppress("LongParameterList")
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

        private const val AES_KEY_BITS = 128
        private const val RI_IV_SIZE = 16
        private const val WHEEL_DELTA = 120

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
