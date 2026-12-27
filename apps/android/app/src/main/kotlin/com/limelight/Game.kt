package com.limelight

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Rect
import android.hardware.input.InputManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Rational
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.limelight.binding.PlatformBinding
import com.limelight.binding.audio.AndroidAudioRenderer
import com.limelight.binding.input.ControllerHandler
import com.limelight.binding.input.KeyboardTranslator
import com.limelight.binding.input.capture.InputCaptureManager
import com.limelight.binding.input.capture.InputCaptureProvider
import com.limelight.binding.input.driver.UsbDriverService
import com.limelight.binding.input.virtual_controller.VirtualController
import com.limelight.binding.video.CrashListener
import com.limelight.binding.video.MediaCodecDecoderRenderer
import com.limelight.binding.video.MediaCodecHelper
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.StreamConfiguration
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.input.KeyboardPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.GlPreferences
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ui.StreamView
import com.limelight.utils.ServerHelper
import com.limelight.utils.ShortcutHelper
import com.limelight.utils.UiHelper
import io.github.magalz.borealis.host.failure.FailureKind
import io.github.magalz.borealis.host.failure.StreamFailure
import io.github.magalz.borealis.host.launch.ConflictAnswer
import io.github.magalz.borealis.host.launch.ConflictChoice
import io.github.magalz.borealis.host.launch.SessionAudit
import io.github.magalz.borealis.host.video.StreamStartupGuard
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.AudioOutputs
import io.github.magalz.borealis.stream.ChromeMode
import io.github.magalz.borealis.stream.GameStreamActions
import io.github.magalz.borealis.stream.GamepadMouseSync
import io.github.magalz.borealis.stream.ImeKeyGate
import io.github.magalz.borealis.stream.PerfGate
import io.github.magalz.borealis.stream.StartStage
import io.github.magalz.borealis.stream.StreamControls
import io.github.magalz.borealis.stream.StreamFailures
import io.github.magalz.borealis.stream.StreamKeyboards
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.StreamSession
import io.github.magalz.borealis.stream.StreamSessionFactory
import io.github.magalz.borealis.stream.TouchContexts
import io.github.magalz.borealis.stream.host.HeldKeys
import io.github.magalz.borealis.stream.host.InputRoute
import io.github.magalz.borealis.stream.host.StreamChromeHost
import java.io.ByteArrayInputStream
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

// LargeClass and TooManyFunctions stay because the class waits for its split (Sprint 18d backlog).
@Suppress("LargeClass", "TooManyFunctions")
class Game :
    ComponentActivity(),
    SurfaceHolder.Callback,
    View.OnGenericMotionListener,
    View.OnTouchListener,
    NvConnectionListener,
    StreamView.InputCallbacks,
    UsbDriverService.UsbDriverStateListener,
    View.OnKeyListener {
    private lateinit var controllerHandler: ControllerHandler
    private lateinit var keyboardTranslator: KeyboardTranslator
    private var virtualController: VirtualController? = null

    private lateinit var prefConfig: PreferenceConfiguration
    // BOREALIS: the frame rate negotiated with the host, for the audit trail (host.launch)
    private var streamFrameRate = 0
    private lateinit var tombstonePrefs: SharedPreferences

    private lateinit var conn: NvConnection
    // BOREALIS: the stream chrome (stream) shows the start, the conflict and the failures
    private lateinit var streamSession: StreamSession
    private lateinit var streamActions: GameStreamActions
    private lateinit var chromeHost: StreamChromeHost
    private val heldKeys = HeldKeys()
    private val chromeInput = InputRoute(::currentChromeMode)
    // BOREALIS: while the Android keyboard shows, a gamepad's D-pad, Enter and Back are for it
    // (stream)
    private val imeKeys = ImeKeyGate { ImeKeyGate.isImeVisible(window.decorView) }
    private var displayedFailureDialog = false
    private var connected = false
    // BOREALIS: which of the status and navigation bars the last insets of the window showed
    // (Android 11 and later)
    private var shownSystemBars = 0
    // BOREALIS: the stop ran: a start callback that the connection thread posted before it must not
    // open a stream that nobody ends, and a stage that fails after it is the failure that the stop
    // caused. Written on the main thread only; volatile because stageFailed reads it on the native
    // start thread (leave)
    @Volatile private var stopRan = false
    // BOREALIS: the connection stops once: a surface that goes away, the end of the stream and
    // onStop each ask for a stop, and a second one only waits for the first (leave)
    private val stopClaimed = AtomicBoolean(false)
    private val connectionStopped = CompletableFuture<Unit>()
    // BOREALIS: the first frame was on screen, so an ending stream "stopped" and did not fail to
    // start (stream)
    @Volatile private var firstFrameShown = false
    // BOREALIS: the last fixed text of a failed start, shown on the error screen instead of as a
    // toast (stream)
    @Volatile private var startNote: String? = null
    private var autoEnterPip = false
    private var surfaceCreated = false
    private var attemptedConnection = false
    private var suppressPipRefCount = 0
    private var pcName: String? = null
    private var appName: String? = null
    private lateinit var app: NvApp
    private lateinit var streamAudio: StreamAudio
    private lateinit var streamDisplay: StreamDisplay
    private lateinit var geometry: PointerGeometry
    private lateinit var stylus: StylusInput
    private lateinit var sideButtons: MouseSideButtons
    private lateinit var mouse: MouseInput
    private lateinit var nativeTouch: NativeTouch
    private lateinit var fingerTouch: FingerTouch

    private lateinit var inputCaptureProvider: InputCaptureProvider
    private var modifierFlags = 0
    private var grabbedInput = true
    // BOREALIS: whether the input was grabbed when the chrome took it
    private var grabbedBeforeCapture = true
    private var cursorVisible = false
    private var waitingForAllModifiersUp = false
    private var specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
    // BOREALIS: keys whose key down a waiting chord ate, so their key up is eaten too
    private val keysEatenByChord = mutableSetOf<Int>()
    private lateinit var streamView: StreamView

    private lateinit var connectionWarning: ConnectionWarning

    private lateinit var decoderRenderer: MediaCodecDecoderRenderer

    // BOREALIS: made with the decoder renderer, so that the overlay of the decoder can read the
    // audio delay of it (audio)
    private lateinit var audioRenderer: AndroidAudioRenderer

    // BOREALIS: first-frame watchdog (host.video)
    private val startupGuard =
        StreamStartupGuard({ connectionTerminated(MoonBridge.ML_ERROR_NO_VIDEO_FRAME) })
    private var reportedCrash = false

    private var highPerfWifiLock: WifiManager.WifiLock? = null
    private var lowLatencyWifiLock: WifiManager.WifiLock? = null

    private var connectedToUsbDriverService = false
    // BOREALIS: the driver service waits for the first frame before it shows a permission dialog
    @Volatile private var usbDriverBinder: UsbDriverService.UsbDriverBinder? = null
    private val usbDriverServiceConnection: ServiceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(componentName: ComponentName, iBinder: IBinder) {
                val binder = iBinder as UsbDriverService.UsbDriverBinder
                binder.setListener(controllerHandler)
                binder.setStateListener(this@Game)
                binder.start()
                connectedToUsbDriverService = true
                // BOREALIS: set the binder first, then read the flag: the first-frame listener does
                // the reverse
                usbDriverBinder = binder
                if (firstFrameShown) {
                    binder.onStreamReady()
                }
            }

            override fun onServiceDisconnected(componentName: ComponentName) {
                connectedToUsbDriverService = false
                usbDriverBinder = null // BOREALIS
            }
        }

    // The EXTRA_ constants are the persistent format of the intent that starts the stream.
    companion object {
        const val EXTRA_HOST = "Host"
        const val EXTRA_PORT = "Port"
        const val EXTRA_HTTPS_PORT = "HttpsPort"
        const val EXTRA_APP_NAME = "AppName"
        const val EXTRA_APP_ID = "AppId"
        const val EXTRA_PC_UUID = "UUID"
        const val EXTRA_PC_NAME = "PcName"
        const val EXTRA_APP_HDR = "HDR"
        const val EXTRA_SERVER_CERT = "ServerCert"

        // BOREALIS: true when the user chose Resume or Continue for the app that runs (Try again
        // asks instead); absent, as in an older shortcut, it is false (stream)
        const val EXTRA_RESUME_CHOSEN = "ResumeChosen"

        internal const val STOP_THREAD_NAME = "Borealis stream stop"

        // The modifiers that start the chords of the client: Ctrl, Alt and Shift
        private const val CHORD_MODIFIERS =
            KeyboardPacket.MODIFIER_CTRL.toInt() or
                KeyboardPacket.MODIFIER_ALT.toInt() or
                KeyboardPacket.MODIFIER_SHIFT.toInt()

        // The named values of numbers that the Java wrote inline.
        private const val VIRTUAL_KEY_MASK = 0xFF
        private const val CONNECTION_TEST_PORT = 443
        private const val MAX_PACKET_SIZE = 1392
        private const val X100 = 100
        private const val HIDE_UI_AFTER_MULTI_WINDOW_MS = 50
        private const val HIDE_UI_AFTER_CONNECT_MS = 1000
        private const val HIDE_UI_AFTER_UI_CHANGE_MS = 2000
        private const val TOGGLE_GRAB_DELAY_MS = 250L
        private const val INPUT_GRAB_DELAY_MS = 500L
    }

    private fun setUpWindow() {
        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        // Full-screen
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startFullScreenWithInsets()
        } else {
            startFullScreenWithFlags()
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)

        // Change volume button behavior
        volumeControlStream = AudioManager.STREAM_MUSIC

        // Inflate the content
        setContentView(R.layout.activity_game)
    }

    // The status bar is hidden from the start; the navigation bar waits for the connection.
    @RequiresApi(Build.VERSION_CODES.R)
    private fun startFullScreenWithInsets() {
        // The picture takes the whole window, under where the bars are
        fitWindowToSystemBars(false)

        val decorView = window.decorView
        val controller = checkNotNull(decorView.windowInsetsController)
        controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsets.Type.statusBars())

        decorView.setOnApplyWindowInsetsListener(::onSystemBarsInsets)
    }

    // Kept (BORE-183): Android 11 to 14 fit the window to the system bars only as this says; later
    // versions ignore it.
    @RequiresApi(Build.VERSION_CODES.R)
    @Suppress("DEPRECATION")
    private fun fitWindowToSystemBars(fit: Boolean) {
        window.setDecorFitsSystemWindows(fit)
    }

    // Kept (BORE-183): before Android 11 only these flags hide the bars and tell when they are
    // back.
    @Suppress("DEPRECATION")
    private fun startFullScreenWithFlags() {
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        // If we're going to use immersive mode, we want to have
        // the entire screen
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        // Listen for UI visibility events
        window.decorView.setOnSystemUiVisibilityChangeListener { visibility ->
            // Don't do anything if we're not connected. The first flag is set for all devices.
            if (
                connected &&
                    (visibility and View.SYSTEM_UI_FLAG_FULLSCREEN == 0 ||
                        visibility and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION == 0)
            ) {
                hideSystemUi(HIDE_UI_AFTER_UI_CHANGE_MS)
            }
        }
    }

    // Bars that come back during the stream are hidden again. The system also sends insets that
    // change no bar, which must not put off a hide that waits.
    @RequiresApi(Build.VERSION_CODES.R)
    private fun onSystemBarsInsets(view: View, insets: WindowInsets): WindowInsets {
        val shown =
            intArrayOf(WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars())
                .filter(insets::isVisible)
                .sum()
        if (shown != shownSystemBars) {
            shownSystemBars = shown
            if (shown != 0 && connected && !isInMultiWindowMode) {
                hideSystemUi(HIDE_UI_AFTER_UI_CHANGE_MS)
            }
        }
        // Nothing is consumed: the stream chrome reads these insets
        return view.onApplyWindowInsets(insets)
    }

    private fun readSettingsAndFitWindow() {
        // Read the stream preferences
        prefConfig = PreferenceConfiguration.readPreferences(this)
        streamDisplay = StreamDisplay(this, prefConfig)
        tombstonePrefs = getSharedPreferences("DecoderTombstone", 0)

        // Enter landscape unless we're on a square screen
        streamDisplay.setPreferredOrientationForCurrentDisplay()

        streamDisplay.fitPictureUnderCutout()
    }

    private fun bindStreamViews() {
        // Listen for non-touch events on the game surface
        streamView = findViewById(R.id.surfaceView)
        geometry = PointerGeometry(streamView)
        stylus = StylusInput({ conn }, geometry)
        streamView.setOnGenericMotionListener(this)
        streamView.setOnKeyListener(this)
        streamView.setInputCallbacks(this)

        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        val backgroundTouchView = findViewById<View>(R.id.backgroundTouchView)
        backgroundTouchView.setOnTouchListener(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Request unbuffered input event dispatching for all input classes we handle here.
            // Without this, input events are buffered to be delivered in lock-step with VBlank,
            // artificially increasing input latency while streaming.
            streamView.requestUnbufferedDispatch(
                InputDevice.SOURCE_CLASS_BUTTON or // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK or // Gamepads
                    InputDevice
                        .SOURCE_CLASS_POINTER or // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION or // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            )
            backgroundTouchView.requestUnbufferedDispatch(
                InputDevice.SOURCE_CLASS_BUTTON or // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK or // Gamepads
                    InputDevice
                        .SOURCE_CLASS_POINTER or // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION or // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            )
        }

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this)
        sideButtons = MouseSideButtons({ conn }, window.decorView, prefConfig) { streamSession }
        mouse =
            MouseInput(
                { conn },
                { inputCaptureProvider },
                MousePointer({ conn }, streamView, { inputCaptureProvider }, prefConfig),
                stylus,
                sideButtons,
            ) {
                streamSession
            }

        streamView.setOnCapturedPointerListener { view, motionEvent ->
            handleMotionEvent(view, motionEvent)
        }

        connectionWarning =
            ConnectionWarning(this, prefConfig, findViewById(R.id.notificationOverlay))
    }

    private fun warnIfMetered() {
        // Warn the user if they're on a metered connection
        val connMgr = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (connMgr.isActiveNetworkMetered) {
            displayTransientMessage(resources.getString(R.string.conn_metered))
        }
    }

    private fun acquireWifiLocks() {
        // Make sure Wi-Fi is fully powered up
        val wifiMgr = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        try {
            // Kept (BORE-183): Android 9 has no other mode to hold; from Android 10 this lock is
            // held beside the low-latency one.
            @Suppress("DEPRECATION")
            val highPerf =
                wifiMgr.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "Moonlight High Perf Lock",
                )
            highPerfWifiLock = highPerf
            highPerf.setReferenceCounted(false)
            highPerf.acquire()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val lowLatency =
                    wifiMgr.createWifiLock(
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY,
                        "Moonlight Low Latency Lock",
                    )
                lowLatencyWifiLock = lowLatency
                lowLatency.setReferenceCounted(false)
                lowLatency.acquire()
            }
        } catch (e: SecurityException) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            BorealisLog.w(LogTag.APP, "Cannot acquire the Wi-Fi locks.", e)
        }
    }

    private fun readServerCertificate(): X509Certificate? {
        val derCertData = intent.getByteArrayExtra(EXTRA_SERVER_CERT) ?: return null
        return try {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(derCertData)) as X509Certificate
        } catch (e: CertificateException) {
            BorealisLog.w(
                LogTag.APP,
                "Cannot read the server certificate of the stream.",
                "error" to e.javaClass.simpleName,
            )
            null
        }
    }

    // The decoder is built with what the display says about HDR, before the checks that may turn
    // HDR off for the stream.
    private fun createDecoderRenderer(displayHdr: Boolean, glRenderer: String) {
        decoderRenderer =
            MediaCodecDecoderRenderer(
                this,
                prefConfig,
                object : CrashListener {
                    override fun notifyCrash(e: Exception) {
                        // The MediaCodec instance is going down due to a crash
                        // let's tell the user something when they open the app again

                        // We must use commit because the app will crash when we return from this
                        // function
                        tombstonePrefs.edit(commit = true) {
                            putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1)
                        }
                        reportedCrash = true
                    }

                    // BOREALIS: the codec refused the surface, which stopped the renderer. The
                    // renderer calls this on the thread that recovers the codec, while the other
                    // threads wait for it, so it only posts (stream)
                    override fun surfaceLost() {
                        Handler(Looper.getMainLooper()).post { endStreamForLostSurface() }
                    }
                },
                tombstonePrefs.getInt("CrashCount", 0),
                displayHdr,
                glRenderer,
            )
        // BOREALIS: first rendered frame ends the watchdog
        decoderRenderer.firstFrameSignal.listener = Runnable {
            firstFrameShown = true // BOREALIS
            val usbBinder = usbDriverBinder // BOREALIS
            if (usbBinder != null) {
                usbBinder.onStreamReady()
            }
            startupGuard.onFirstFrame()
            streamSession.onFirstFrame()
        }
    }

    // Warns about what the decoder cannot do; the answer is whether the stream may use HDR.
    private fun checkDecoderFormats(displayHdr: Boolean): Boolean {
        var streamHdr = displayHdr

        // Don't stream HDR if the decoder can't support it
        if (
            streamHdr &&
                !decoderRenderer.isHevcMain10Hdr10Supported() &&
                !decoderRenderer.isAv1Main10Supported()
        ) {
            streamHdr = false
            Toast.makeText(this, "Decoder does not support HDR10 profile", Toast.LENGTH_LONG).show()
        }

        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (
            prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC &&
                !decoderRenderer.isHevcSupported()
        ) {
            Toast.makeText(this, "No HEVC decoder found", Toast.LENGTH_LONG).show()
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (
            prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 &&
                !decoderRenderer.isAv1Supported()
        ) {
            Toast.makeText(this, "No AV1 decoder found", Toast.LENGTH_LONG).show()
        }

        return streamHdr
    }

    private fun videoFormatMask(streamHdr: Boolean): Int {
        // H.264 is always supported
        var supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats = supportedVideoFormats or MoonBridge.VIDEO_FORMAT_H265
            if (streamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats = supportedVideoFormats or MoonBridge.VIDEO_FORMAT_H265_MAIN10
            }
        }
        if (decoderRenderer.isAv1Supported()) {
            supportedVideoFormats = supportedVideoFormats or MoonBridge.VIDEO_FORMAT_AV1_MAIN8
            if (streamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats = supportedVideoFormats or MoonBridge.VIDEO_FORMAT_AV1_MAIN10
            }
        }

        return supportedVideoFormats
    }

    private fun attachedGamepadMask(): Int {
        var gamepadMask = ControllerHandler.getAttachedControllerMask(this).toInt()
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1
        }
        if (prefConfig.onscreenController) {
            // If we're using OSC, always set at least gamepad 1.
            gamepadMask = gamepadMask or 1
        }

        return gamepadMask
    }

    // What the intent says about the app. The other extras are read where they are used: the intent
    // does not change while the stream is built.
    private fun readStreamIntent() {
        appName = intent.getStringExtra(EXTRA_APP_NAME)
        pcName = intent.getStringExtra(EXTRA_PC_NAME)

        val appId = intent.getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID)
        val appSupportsHdr = intent.getBooleanExtra(EXTRA_APP_HDR, false)

        app = NvApp(appName ?: "app", appId, appSupportsHdr)
    }

    // The stream to ask the host for. The frame rate is the one that streamFrameRate holds.
    private fun buildStreamConfiguration(
        videoFormats: Int,
        gamepadMask: Int,
        displayRefreshRate: Float,
    ): StreamConfiguration {
        // BOREALIS: the output that the audio goes to when the stream starts decides the audio that
        // the host is asked for (audio)
        val audioOutputs = AudioOutputs(applicationContext)
        val audioOutput = audioOutputs.current()
        streamAudio =
            StreamAudio(audioOutputs, audioOutput, prefConfig, { streamSession }, { stopRan })
        // BOREALIS: absent, as in a shortcut of an older version, it is false (stream)
        val resumeChosen = intent.getBooleanExtra(EXTRA_RESUME_CHOSEN, false)

        return StreamConfiguration.Builder()
            .setResolution(prefConfig.width, prefConfig.height)
            .setLaunchRefreshRate(prefConfig.fps)
            .setRefreshRate(streamFrameRate)
            .setApp(app)
            .setBitrate(prefConfig.bitrate)
            .setEnableSops(prefConfig.enableSops)
            .enableLocalAudioPlayback(prefConfig.playHostAudio)
            .setMaxPacketSize(MAX_PACKET_SIZE)
            // NvConnection will perform LAN and VPN detection
            .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO)
            .setSupportedVideoFormats(videoFormats)
            .setAttachedGamepadMask(gamepadMask)
            .setClientRefreshRateX100((displayRefreshRate * X100).toInt())
            .setAudioConfiguration(streamAudio.audioConfigurationFor(audioOutput))
            .setColorSpace(decoderRenderer.getPreferredColorSpace())
            .setColorRange(decoderRenderer.getPreferredColorRange())
            .setPersistGamepadsAfterDisconnect(!prefConfig.multiController)
            .setResumeChosen(resumeChosen) // BOREALIS: host.launch
            .build()
    }

    private fun createConnection(config: StreamConfiguration, serverCert: X509Certificate?) {
        val host = intent.getStringExtra(EXTRA_HOST)
        val port = intent.getIntExtra(EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT)
        val httpsPort = intent.getIntExtra(EXTRA_HTTPS_PORT, 0) // 0 is treated as unknown

        // Initialize the connection
        conn =
            NvConnection(
                applicationContext,
                ComputerDetails.AddressTuple(host, port),
                httpsPort,
                config,
                PlatformBinding.getCryptoProvider(this),
                serverCert,
            )
    }

    private fun createTouchAndPads() {
        controllerHandler = ControllerHandler(this, conn, prefConfig)
        keyboardTranslator = KeyboardTranslator()

        val inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
        inputManager.registerInputDeviceListener(keyboardTranslator, null)

        nativeTouch = NativeTouch(conn, geometry) { streamSession }
        fingerTouch =
            FingerTouch(
                streamView,
                prefConfig,
                { streamSession },
                nativeTouch,
                { virtualController?.controllerMode },
                ::toggleKeyboard,
            )

        // Initialize touch contexts
        // BOREALIS: the contexts of the touch mode the settings start with; the menu can change it
        // (stream)
        System.arraycopy(
            TouchContexts.build(
                TouchContexts.initialMode(prefConfig),
                conn,
                streamView,
                prefConfig,
            ) ?: throw NullPointerException("The initial touch mode has no touch contexts"),
            0,
            fingerTouch.touchContextMap,
            0,
            fingerTouch.touchContextMap.size,
        )

        if (prefConfig.onscreenController) {
            // create virtual onscreen controller
            val onscreenController =
                VirtualController(
                    controllerHandler,
                    streamView.parent as FrameLayout?,
                    this,
                    prefConfig,
                )
            virtualController = onscreenController
            onscreenController.refreshLayout()
            onscreenController.show()
        }

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(
                Intent(this, UsbDriverService::class.java),
                usbDriverServiceConnection,
                Service.BIND_AUTO_CREATE,
            )
        }
    }

    private fun createStreamChrome() {
        // BOREALIS: the stream chrome over the stream view shows the start, the conflict and the
        // failures (stream)
        streamActions =
            GameStreamActions(
                this,
                conn,
                StreamControls(
                    controllerHandler,
                    fingerTouch.touchContextMap,
                    streamView,
                    { streamSession.closePanel() },
                    { mode -> TouchContexts.build(mode, conn, streamView, prefConfig) },
                    { done -> stopConnectionThen(done) },
                ),
                heldKeys,
            )
        streamActions.touchModeChange = nativeTouch::touchModeChanging
        streamSession =
            StreamSessionFactory.create(
                this,
                prefConfig,
                appName,
                pcName,
                streamActions,
                controllerHandler::hasUsbPad,
            )
        chromeHost =
            StreamChromeHost(
                this,
                streamSession,
                streamView,
                ::chromeCaptured,
                ::chromeReleased,
                StreamSessionFactory.look(this),
            )
        addContentView(
            chromeHost,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun wireStreamSession() {
        // BOREALIS: the controller opens the menu and navigates the chrome; the decoder numbers and
        // the gamepad mouse follow the session (stream)
        controllerHandler.setMenuChordListener(streamSession::openMenu)
        controllerHandler.setChromeKeySink(chromeHost::dispatchUsbPadKey)
        // BOREALIS: each snapshot says whether the audio goes out over Bluetooth (audio)
        decoderRenderer.setPerfSink {
            streamSession.onPerf(it.copy(audioBluetooth = streamAudio.audioOnBluetooth))
        }
        audioRenderer = AndroidAudioRenderer(this, prefConfig.enableAudioFx)
        decoderRenderer.setAudioDelaySource(audioRenderer::audioDelayMs)
        PerfGate.bind(lifecycleScope, streamSession, decoderRenderer::setPerfEnabled)
        GamepadMouseSync.bind(lifecycleScope, streamSession) {
            controllerHandler.isMouseEmulationOnAnyPad
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setUpWindow()
        readSettingsAndFitWindow()
        bindStreamViews()
        warnIfMetered()
        acquireWifiLocks()

        readStreamIntent()

        val serverCert = readServerCertificate()

        if (app.appId == StreamConfiguration.INVALID_APP_ID) {
            finish()
            return
        }

        // Initialize the MediaCodec helper before creating the decoder
        val glPrefs = GlPreferences.readPreferences(this)
        MediaCodecHelper.initialize(this, glPrefs.glRenderer)

        val displayHdr = streamDisplay.displaySupportsHdr10()
        createDecoderRenderer(displayHdr, glPrefs.glRenderer)
        val streamHdr = checkDecoderFormats(displayHdr)
        val supportedVideoFormats = videoFormatMask(streamHdr)

        val gamepadMask = attachedGamepadMask()

        // Set to the optimal mode for streaming
        val displayRefreshRate = streamDisplay.prepareDisplayForRendering(streamView)
        LimeLog.info("Display refresh rate: $displayRefreshRate")

        // BOREALIS: audited as negotiated, not as requested (host.launch)
        streamFrameRate = streamDisplay.chooseFrameRate(displayRefreshRate)
        val config =
            buildStreamConfiguration(supportedVideoFormats, gamepadMask, displayRefreshRate)

        createConnection(config, serverCert)
        createTouchAndPads()
        createStreamChrome()
        wireStreamSession()

        if (!decoderRenderer.isAvcSupported()) {
            // If we can't find an AVC decoder, we can't proceed
            streamSession.onFailed(
                StreamFailure(FailureKind.GENERIC, "No hardware accelerated H.264 decoder", null)
            )
            return
        }

        // The connection will be started when the surface gets created
        streamView.holder.addCallback(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        // Set requested orientation for possible new screen size
        streamDisplay.setPreferredOrientationForCurrentDisplay()

        // Refresh layout of OSC for possible new screen size
        virtualController?.refreshLayout()

        // Hide on-screen overlays in PiP mode
        if (isInPictureInPictureMode) {
            connectionWarning.noteHiding(true)

            virtualController?.hide()

            connectionWarning.hide()

            // Disable sensors while in PiP mode
            controllerHandler.disableSensors()

            // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
            UiHelper.notifyStreamEnteringPiP(this)
        } else {
            connectionWarning.noteHiding(false)

            // Restore overlays to previous state when leaving PiP

            virtualController?.show()

            connectionWarning.show()

            // Enable sensors again after exiting PiP
            controllerHandler.enableSensors()

            // Update GameManager state to indicate we're out of PiP (gaming, non-interruptible)
            UiHelper.notifyStreamExitingPiP(this)
        }
    }

    private fun getPictureInPictureParams(autoEnter: Boolean): PictureInPictureParams {
        val builder =
            PictureInPictureParams.Builder()
                .setAspectRatio(Rational(prefConfig.width, prefConfig.height))
                .setSourceRectHint(
                    Rect(streamView.left, streamView.top, streamView.right, streamView.bottom)
                )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (appName != null) {
                builder.setTitle(appName)
                if (pcName != null) {
                    builder.setSubtitle(pcName)
                }
            } else if (pcName != null) {
                builder.setTitle(pcName)
            }
        }

        return builder.build()
    }

    private fun updatePipAutoEnter() {
        if (!prefConfig.enablePip) {
            return
        }

        val autoEnter = connected && suppressPipRefCount == 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setPictureInPictureParams(getPictureInPictureParams(autoEnter))
        } else {
            autoEnterPip = autoEnter
        }
    }

    private fun setMetaKeyCaptureState(enabled: Boolean) {
        // Android has native keyboard capture support starting in API 36.1
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
        ) {
            val windowLayoutParams = window.attributes
            windowLayoutParams.setKeyboardCaptureEnabled(enabled)
            window.attributes = windowLayoutParams
        } else {
            // This uses custom APIs present on some Samsung devices to allow capture of
            // meta key events while streaming.
            try {
                val semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager")
                val getInstanceMethod = semWindowManager.getMethod("getInstance")
                val manager = getInstanceMethod.invoke(null)

                if (manager != null) {
                    val requestMetaKeyEventMethod =
                        semWindowManager.getDeclaredMethod(
                            "requestMetaKeyEvent",
                            ComponentName::class.java,
                            java.lang.Boolean.TYPE,
                        )
                    requestMetaKeyEventMethod.invoke(manager, this.componentName, enabled)
                } else {
                    LimeLog.warning("SemWindowManager.getInstance() returned null")
                }
            } catch (ignored: ClassNotFoundException) {} catch (e: ReflectiveOperationException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.APP,
                    "Cannot change the capture of the meta keys.",
                    throwable = e,
                )
            }
        }
    }

    // Kept (BORE-182): Samsung devices have thrown undocumented exceptions from entering
    // picture-in-picture, so every exception is eaten and recorded.
    @Suppress("TooGenericExceptionCaught")
    public override fun onUserLeaveHint() {
        super.onUserLeaveHint()

        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    enterPictureInPictureMode(getPictureInPictureParams(false))
                } catch (e: Exception) {
                    BorealisLog.w(LogTag.APP, "Cannot enter picture-in-picture mode.", e)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onPictureInPictureRequested(): Boolean {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(getPictureInPictureParams(false))
        }
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        // We can't guarantee the state of modifiers keys which may have
        // lifted while focus was not on us. Clear the modifier state.
        // BOREALIS: and drop a chord that waits for them, or the next key would do it
        reset()

        // BOREALIS: the release of a side button of the mouse may come while another window has
        // the focus (stream)
        if (!hasFocus) mouse.cancelSideButtons()

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus)
    }

    private val hideSystemUi = Runnable {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applySystemBarsWithInsets()
        } else {
            applySystemBarsWithFlags()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun applySystemBarsWithInsets() {
        // In multi-window mode the window is fitted again, or the picture is drawn under the system
        // bars. Android 15 and later ignore this, and draw under them.
        fitWindowToSystemBars(isInMultiWindowMode)

        val controller = checkNotNull(window.decorView.windowInsetsController)
        val bars = WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
        if (isInMultiWindowMode) controller.show(bars) else controller.hide(bars)
    }

    // Kept (BORE-183): before Android 11 only these flags hide the bars.
    @Suppress("DEPRECATION")
    private fun applySystemBarsWithFlags() {
        // In multi-window mode on N+, we need to drop our layout flags or we'll
        // be drawing underneath the system UI.
        if (isInMultiWindowMode) {
            this.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        } else {
            // Use immersive mode
            this.window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun hideSystemUi(delay: Int) {
        val h = window.decorView.handler
        if (h != null) {
            h.removeCallbacks(hideSystemUi)
            h.postDelayed(hideSystemUi, delay.toLong())
        }
    }

    override fun onMultiWindowModeChanged(
        isInMultiWindowMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)

        // This function will also be called for PiP so we can cover
        // that case here too.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            setFullScreenFlag(!isInMultiWindowMode)
        }

        // Show or hide the system bars for the new mode
        hideSystemUi(HIDE_UI_AFTER_MULTI_WINDOW_MS)
    }

    // In multi-window, we don't want to use the full-screen layout flag. It will cause us to
    // collide with the system UI.
    // Kept (BORE-183): before Android 11 only this flag does that.
    @Suppress("DEPRECATION")
    private fun setFullScreenFlag(fullScreen: Boolean) {
        if (fullScreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        startupGuard.cancel() // BOREALIS: first-frame watchdog
        // BOREALIS: end the launch retries (host.launch)
        if (::conn.isInitialized) {
            conn.cancelLaunch()
        }

        if (::controllerHandler.isInitialized) {
            controllerHandler.destroy()
        }
        if (::keyboardTranslator.isInitialized) {
            val inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
            inputManager.unregisterInputDeviceListener(keyboardTranslator)
        }

        lowLatencyWifiLock?.release()
        highPerfWifiLock?.release()

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection)
        }

        // Destroy the capture provider
        inputCaptureProvider.destroy()
    }

    override fun onPause() {
        if (isFinishing) {
            // Stop any further input device notifications before we lose focus (and pointer
            // capture)
            if (::controllerHandler.isInitialized) {
                controllerHandler.stop()
            }

            // Ungrab input to prevent further input device notifications
            setInputGrabState(false)
        }

        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        startupGuard.cancel() // BOREALIS: first-frame watchdog
        // BOREALIS: the release of a mouse side button may never come (stream)
        mouse.cancelSideButtons()
        // BOREALIS: a pending "app already running" question is a cancel (host.launch)
        if (::streamSession.isInitialized) {
            streamSession.answerConflict(ConflictChoice.CANCEL)
        }

        virtualController?.hide()

        if (::conn.isInitialized) {
            val videoFormat = decoderRenderer.getActiveVideoFormat()

            conn.cancelLaunch() // BOREALIS: end the launch retries (host.launch)
            displayedFailureDialog = true
            stopConnection()

            if (prefConfig.enableLatencyToast) {
                showLatencyToast(this, decoderRenderer, videoFormat)
            }

            clearTombstoneAfterCleanStop()
        }

        // BOREALIS: every exit that finished the activity already asks once (leave)
        if (!isFinishing) finish()
    }

    // Clear the tombstone count if we terminated normally
    private fun clearTombstoneAfterCleanStop() {
        if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
            tombstonePrefs.edit {
                putInt("CrashCount", 0)
                putInt("LastNotifiedCrashCount", 0)
            }
        }
    }

    // BOREALIS: who gets the input, from the stream session; the stream gets it until the session
    // exists
    private fun currentChromeMode(): ChromeMode {
        return if (::streamSession.isInitialized) streamSession.chromeMode else ChromeMode.IDLE
    }

    // BOREALIS: the chrome takes the input: release what is held and drop the pointer capture
    private fun chromeCaptured() {
        // The gamepad is zeroed and the game gets nothing from it
        controllerHandler.setCaptured(true)
        noteBeforeCapture()
        // The chrome gets the up of a finger that the host took, so the PC would keep it pressed
        nativeTouch.cancelNativeTouch()
        // The PC is never left holding a button. The side buttons are not in this: the ones that
        // went to the PC are released with the grab (cancelSideButtons), and the others, which it
        // never saw, must not get a release
        streamActions.releaseHeldInput(mouse.heldButtons)
        mouse.forgetButtons()
        // A modifier that comes up while the chrome has the keys is never seen here
        // The key up of a key that the chord ate comes to the chrome, so it never clears the entry
        reset()
        setInputGrabState(false)
    }

    private fun reset() {
        modifierFlags = 0
        specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
        waitingForAllModifiersUp = false
        keysEatenByChord.clear()
    }

    private fun noteBeforeCapture() {
        grabbedBeforeCapture = grabbedInput
    }

    // BOREALIS: the chrome gives the input back: capture the pointer again once the stream is up,
    // unless the user had released it (Ctrl+Alt+Shift+Z) before the chrome took the input
    private fun chromeReleased() {
        controllerHandler.setCaptured(false)
        if (connected && grabbedBeforeCapture) {
            setInputGrabState(true)
        }
    }

    private fun setInputGrabState(grab: Boolean) {
        // BOREALIS: no grab while the chrome is modal
        if (grab && currentChromeMode() == ChromeMode.MODAL) {
            return
        }

        // Grab/ungrab the mouse cursor
        if (grab) {
            inputCaptureProvider.enableCapture()

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor()
            }
        } else {
            inputCaptureProvider.disableCapture()
            mouse.cancelSideButtons()
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab)

        grabbedInput = grab
    }

    private val toggleGrab = Runnable { setInputGrabState(!grabbedInput) }

    // Returns true if the key stroke was consumed
    private fun handleSpecialKeys(androidKeyCode: Int, down: Boolean, repeat: Boolean): Boolean {
        val modifierMask = modifierMaskOf(androidKeyCode)

        if (down) {
            this.modifierFlags = this.modifierFlags or modifierMask
        } else {
            this.modifierFlags = this.modifierFlags and modifierMask.inv()
        }

        // BOREALIS: the host never saw the key down of a key that a waiting chord ate, so its key
        // up is eaten too
        val eatenKeyUp = !down && keysEatenByChord.remove(androidKeyCode)

        // A key that goes down again while no chord waits came up without this code seeing it (the
        // chrome or another window had the keys): its earlier key up is lost, and this key down is
        // the host's, so its key up is too
        val chordWaits = waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN
        if (down && !repeat && !chordWaits) {
            keysEatenByChord.remove(androidKeyCode)
        }

        // Handle the special combos on the key up
        if (chordWaits) {
            return keyWhileChordWaits(androidKeyCode, down, repeat, eatenKeyUp)
        }

        // Not a special combo
        if (!isChordStart(androidKeyCode, down, modifierMask)) {
            return eatenKeyUp
        }

        // Ctrl+Alt+Shift is down when a non-modifier key is pressed
        return when (androidKeyCode) {
            KeyEvent.KEYCODE_Z,
            KeyEvent.KEYCODE_Q,
            KeyEvent.KEYCODE_C,
            KeyEvent.KEYCODE_M -> {
                armChord(androidKeyCode)
                true
            }

            // This isn't a special combo that we consume on the client side
            else -> false
        }
    }

    // A key event while a chord waits for its modifiers to come up; returns what
    // handleSpecialKeys returns
    private fun keyWhileChordWaits(
        androidKeyCode: Int,
        down: Boolean,
        repeat: Boolean,
        eatenKeyUp: Boolean,
    ): Boolean {
        if (specialKeyCode == androidKeyCode) {
            // If this is a key up for the special key itself, eat that because the host never saw
            // the original key down (BOREALIS: a key down of it eats its key up too, which may
            // come after the modifiers)
            if (down) {
                keysEatenByChord.add(androidKeyCode)
            }
            return true
        }
        if (modifierFlags != 0) {
            // While we're waiting for modifiers to come up, eat all key downs and allow all key
            // ups to pass (BOREALIS: except those of the keys whose key down was eaten here; a
            // repeat is of a key whose first key down the host saw)
            if (down && !repeat) {
                keysEatenByChord.add(androidKeyCode)
            }
            return down || eatenKeyUp
        }

        // When all modifiers are up, perform the special action
        runChord()

        // Reset special key state
        specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
        waitingForAllModifiersUp = false
        return eatenKeyUp
    }

    private fun runChord() {
        when (specialKeyCode) {
            // Toggle input grab
            KeyEvent.KEYCODE_Z -> toggleLater()

            // Disconnect (BOREALIS: the flow of the menu's Disconnect, with its screen and its
            // notice, not a finish)
            KeyEvent.KEYCODE_Q -> streamSession.disconnect()

            // BOREALIS: open the in-game menu
            KeyEvent.KEYCODE_M -> streamSession.openMenu()

            // Toggle cursor visibility
            KeyEvent.KEYCODE_C -> toggleCursor()

            else -> {}
        }
    }

    private fun toggleLater() {
        val h = window.decorView.handler
        if (h != null) {
            h.postDelayed(toggleGrab, TOGGLE_GRAB_DELAY_MS)
        }
    }

    private fun toggleCursor() {
        if (!grabbedInput) {
            inputCaptureProvider.enableCapture()
            grabbedInput = true
        }
        cursorVisible = !cursorVisible
        if (cursorVisible) {
            inputCaptureProvider.showCursor()
        } else {
            inputCaptureProvider.hideCursor()
        }
    }

    // The bit of the modifier that a key code is a key of, or 0 for any other key
    private fun modifierMaskOf(keyCode: Int): Int =
        when (keyCode) {
            KeyEvent.KEYCODE_CTRL_LEFT,
            KeyEvent.KEYCODE_CTRL_RIGHT -> KeyboardPacket.MODIFIER_CTRL.toInt()
            KeyEvent.KEYCODE_SHIFT_LEFT,
            KeyEvent.KEYCODE_SHIFT_RIGHT -> KeyboardPacket.MODIFIER_SHIFT.toInt()
            KeyEvent.KEYCODE_ALT_LEFT,
            KeyEvent.KEYCODE_ALT_RIGHT -> KeyboardPacket.MODIFIER_ALT.toInt()
            KeyEvent.KEYCODE_META_LEFT,
            KeyEvent.KEYCODE_META_RIGHT -> KeyboardPacket.MODIFIER_META.toInt()
            else -> 0
        }

    // A key down of a non-modifier key while Ctrl, Alt and Shift are held starts a chord
    private fun isChordStart(androidKeyCode: Int, down: Boolean, modifierMask: Int): Boolean =
        (modifierFlags and CHORD_MODIFIERS) == CHORD_MODIFIERS &&
            (down && modifierMask == 0 && androidKeyCode != KeyEvent.KEYCODE_UNKNOWN)

    private fun armChord(code: Int) {
        // Remember that a special key combo was activated, so we can consume all key events until
        // the modifiers come up
        specialKeyCode = code
        waitingForAllModifiersUp = true
        // BOREALIS: the host never sees this key down, so its key up is eaten even when it comes
        // after the modifiers, which end the chord
        keysEatenByChord.add(code)
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    private fun getModifierState(event: KeyEvent): Byte {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        var modifier = getModifierState()
        if (event.isShiftPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_SHIFT.toInt()).toByte()
        }
        if (event.isCtrlPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_CTRL.toInt()).toByte()
        }
        if (event.isAltPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_ALT.toInt()).toByte()
        }
        if (event.isMetaPressed) {
            modifier = (modifier.toInt() or KeyboardPacket.MODIFIER_META.toInt()).toByte()
        }
        return applyKeySpecificModifiers(event.keyCode, modifier)
    }

    private fun applyKeySpecificModifiers(keyCode: Int, modifier: Byte): Byte {
        var result = modifier
        if (keyCode == KeyEvent.KEYCODE_PLUS) {
            // The host protocol has a single US =/+ virtual key, so Android's semantic plus key
            // needs Shift.
            result = (result.toInt() or KeyboardPacket.MODIFIER_SHIFT.toInt()).toByte()
        }
        return result
    }

    private fun getModifierState(): Byte {
        return modifierFlags.toByte()
    }

    // Whether the key is left to the chrome, the Android keyboard or the system, not the stream.
    private fun keyIsNotForStream(event: KeyEvent): Boolean =
        // BOREALIS: the chrome takes the keys while it is modal
        chromeInput.toChrome(event) ||
            // BOREALIS: the Android keyboard keeps a gamepad's D-pad, Enter and Back
            imeKeys.toIme(event) ||
            // Pass-through virtual navigation keys
            (event.flags and KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0

    // Always try the controller handler first, unless it's an alphanumeric keyboard device.
    // Otherwise, controller handler will eat keyboard d-pad events.
    private fun padTookKey(event: KeyEvent, down: Boolean): Boolean =
        ControllerHandler.isGameControllerDevice(event.device) &&
            if (down) controllerHandler.handleButtonDown(event)
            else controllerHandler.handleButtonUp(event)

    // Make sure it has a valid Unicode representation and it's not a dead character (which we
    // don't support): then it can be sent as UTF-8 text.
    private fun isTextChar(unicodeChar: Int): Boolean =
        (unicodeChar and KeyCharacterMap.COMBINING_ACCENT) == 0 &&
            (unicodeChar and KeyCharacterMap.COMBINING_ACCENT_MASK) != 0 &&
            Character.isValidCodePoint(unicodeChar)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // BOREALIS: the hardware Escape key acts as Back while the chrome is modal
        if (chromeInput.actsAsBack(event)) return true
        return handleKeyDown(event) || super.onKeyDown(keyCode, event)
    }

    override fun handleKeyDown(event: KeyEvent): Boolean {
        if (keyIsNotForStream(event)) return false

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click. This event WILL repeat if
        // the right mouse button is held down, so we ignore those.
        if (sideButtons.handleMouseSideKey(event, down = true) || padTookKey(event, down = true))
            return true
        return keyDownForHost(event)
    }

    // A key down that no pad took: the special keys, then the host as a key or as text. Returns
    // whether the key was handled.
    private fun keyDownForHost(event: KeyEvent): Boolean {
        // Let this method take duplicate key down events
        if (handleSpecialKeys(event.keyCode, true, event.repeatCount > 0)) {
            return true
        }

        // Pass through keyboard input if we're not grabbing
        if (!grabbedInput) {
            return false
        }

        // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
        // as UTF-8 text (if it's a printable character).
        val translated = keyboardTranslator.translate(event.keyCode, event.deviceId)
        return if (translated.toInt() == 0) {
            keyDownAsText(event)
        } else {
            sendKeyDown(event, translated)
            true
        }
    }

    // NB: We need to be sure this happens before the repeatCount check because UTF-8 events
    // don't auto-repeat on the host side.
    private fun keyDownAsText(event: KeyEvent): Boolean {
        val unicodeChar = event.unicodeChar
        if (!isTextChar(unicodeChar)) return false
        // BOREALIS: the whole code point, as a surrogate pair outside the basic plane
        conn.sendUtf8Text(String(Character.toChars(unicodeChar)))
        return true
    }

    private fun sendKeyDown(event: KeyEvent, translated: Short) {
        // Eat repeat down events
        if (event.repeatCount > 0) return

        conn.sendKeyboardInput(
            translated,
            KeyboardPacket.KEY_DOWN,
            getModifierState(event),
            if (keyboardTranslator.hasNormalizedMapping(event.keyCode, event.deviceId)) 0
            else MoonBridge.SS_KBE_FLAG_NON_NORMALIZED,
        )
        // BOREALIS: keys held down are released when the chrome takes the input
        heldKeys.down(translated.toInt() and VIRTUAL_KEY_MASK)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        // BOREALIS: the hardware Escape key acts as Back while the chrome is modal
        if (chromeInput.actsAsBack(event)) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return handleKeyUp(event) || super.onKeyUp(keyCode, event)
    }

    override fun handleKeyUp(event: KeyEvent): Boolean {
        if (keyIsNotForStream(event)) return false

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click.
        if (sideButtons.handleMouseSideKey(event, down = false) || padTookKey(event, down = false))
            return true
        return keyUpForHost(event)
    }

    // A key up that no pad took: the special keys, then the host as a key. Returns whether the key
    // was handled.
    private fun keyUpForHost(event: KeyEvent): Boolean {
        if (handleSpecialKeys(event.keyCode, false, false)) {
            return true
        }

        // Pass through keyboard input if we're not grabbing
        if (!grabbedInput) {
            return false
        }

        val translated = keyboardTranslator.translate(event.keyCode, event.deviceId)
        return if (translated.toInt() == 0) {
            // If we sent this event as UTF-8 on key down, also report that it was handled
            // when we get the key up event for it.
            isTextChar(event.unicodeChar)
        } else {
            sendKeyUp(event, translated)
            true
        }
    }

    private fun sendKeyUp(event: KeyEvent, translated: Short) {
        conn.sendKeyboardInput(
            translated,
            KeyboardPacket.KEY_UP,
            getModifierState(event),
            if (keyboardTranslator.hasNormalizedMapping(event.keyCode, event.deviceId)) 0
            else MoonBridge.SS_KBE_FLAG_NON_NORMALIZED,
        )
        // BOREALIS: keys held down are released when the chrome takes the input
        heldKeys.up(translated.toInt() and VIRTUAL_KEY_MASK)
    }

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        return handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event)
    }

    private fun handleKeyMultiple(event: KeyEvent): Boolean {
        // BOREALIS: the chrome takes the keys while it is modal
        if (chromeInput.toChrome(event)) return false
        return textForHost(event)
    }

    private fun textForHost(event: KeyEvent): Boolean {
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        // Kept (BORE-183): no other call gives the text of an event that has no key code.
        @Suppress("DEPRECATION") val characters = event.characters
        if (event.keyCode != KeyEvent.KEYCODE_UNKNOWN || characters == null) {
            return false
        }

        conn.sendUtf8Text(characters)
        return true
    }

    fun toggleKeyboard() {
        LimeLog.info("Toggling keyboard overlay")
        // BOREALIS: hides the Android keyboard when it shows, else toggles the Borealis keyboard;
        // the Android one opens from it
        StreamKeyboards.toggle(
            streamSession,
            { ImeKeyGate.isImeVisible(window.decorView) },
            { ImeKeyGate.hideIme(window.decorView) },
        )
    }

    // The mouse, the stylus and the DeX desktop mouse; the other pointers are fingers
    private fun isMouseOrStylusEvent(event: MotionEvent): Boolean {
        val eventSource = event.source
        return eventSource == InputDevice.SOURCE_MOUSE ||
            (eventSource and InputDevice.SOURCE_CLASS_POSITION) != 0 || // SOURCE_TOUCHPAD
            eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ||
            (event.pointerCount >= 1 &&
                (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
                    event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)) ||
            eventSource == MouseInput.SAMSUNG_DEX_MOUSE_SOURCE // Samsung DeX mode desktop mouse
    }

    // The event goes by its source: the controller handler for a joystick, then for the touchpad of
    // a joystick device, then the mouse or the finger handler for a pointer. A joystick event that
    // the handler does not take is not consumed; neither is a source of another class.
    private fun routeMotionEvent(view: View?, event: MotionEvent): Boolean {
        val eventSource = event.source
        val deviceSources = if (event.device != null) event.device.sources else 0
        return when {
            (eventSource and InputDevice.SOURCE_CLASS_JOYSTICK) != 0 ->
                controllerHandler.handleMotionEvent(event)
            (deviceSources and InputDevice.SOURCE_CLASS_JOYSTICK) != 0 &&
                controllerHandler.tryHandleTouchpadEvent(event) -> true
            (eventSource and InputDevice.SOURCE_CLASS_POINTER) != 0 ||
                (eventSource and InputDevice.SOURCE_CLASS_POSITION) != 0 ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ->
                if (isMouseOrStylusEvent(event)) {
                    mouse.handleMouseEvent(view, event)
                } else {
                    fingerTouch.handleFingerEvent(view, event)
                }
            else -> false
        }
    }

    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    private fun handleMotionEvent(view: View?, event: MotionEvent): Boolean {
        // BOREALIS: the chrome takes the input while it is modal
        if (chromeInput.toChrome(event)) return false
        // Pass through mouse/touch/joystick input if we're not grabbing
        if (!grabbedInput) {
            return false
        }
        return routeMotionEvent(view, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event)
    }

    override fun onGenericMotion(view: View, event: MotionEvent): Boolean {
        return handleMotionEvent(view, event)
    }

    // Kept (BORE-182): the background touch view handles its touches itself and has no click
    // action.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            view.requestUnbufferedDispatch(event)
        }

        return handleMotionEvent(view, event)
    }

    override fun stageStarting(stage: String?) {
        // BOREALIS: the chrome shows the stage
        runOnUiThread {
            streamSession.onStage(
                StreamSessionFactory.startStage(
                    stage ?: throw NullPointerException("The stage has no name"),
                    app.appName ?: throw NullPointerException("The app has no name"),
                )
            )
        }
    }

    // BOREALIS: /launch or /resume is about to be requested: the chrome shows the "starting app"
    // stage (host.failure)
    override fun launchStarting(resume: Boolean) {
        runOnUiThread { streamSession.onStage(StartStage.STARTING_APP) }
    }

    override fun stageComplete(stage: String?) {
        // The inherited Java did nothing when a stage completed
    }

    // BOREALIS: another app is running on the host: Join, Quit and relaunch or Cancel (host.launch)
    override fun launchConflict(
        runningAppId: Int,
        runningAppName: String?,
        requestedAppId: Int,
        requestedAppName: String?,
        answer: ConflictAnswer,
    ) {
        val requested = requestedAppName ?: appName.orEmpty()
        runOnUiThread {
            streamSession.onConflict(
                runningAppName,
                requested,
                runningAppId == requestedAppId,
                answer,
            )
        }
    }

    // BOREALIS: retry progress of a LuminalShine 409/503 answer on the chrome (host.launch)
    override fun launchRetrying(category: Int, attempt: Int, maxAttempts: Int, delayMs: Int) {
        runOnUiThread {
            streamSession.onLaunchRetry(
                StreamSessionFactory.launchRetry(category, attempt, maxAttempts, delayMs)
            )
        }
    }

    // BOREALIS: stops the connection and runs [done] once it has stopped, from the thread that
    // stopped it; a connection that never connected is stopped too. When another exit stopped it
    // first, [done] runs when that stop ends, or at once, on the caller's thread if it ended
    // (leave)
    internal fun stopConnectionThen(done: Runnable) = stopConnection(done)

    private fun stopConnection(done: Runnable? = null) {
        stopRan = true // BOREALIS: no stream starts after this (leave)
        // BOREALIS: the audio output tells nobody after the stop; closing twice is no harm (audio)
        if (::streamAudio.isInitialized) streamAudio.close()
        if (!stopClaimed.compareAndSet(false, true)) {
            // BOREALIS: the stop of a Disconnect after another exit still gets its callback (leave)
            done?.let { connectionStopped.thenRun(it) }
            return
        }
        startupGuard.cancel() // BOREALIS: first-frame watchdog
        if (connected) {
            connected = false
            SessionAudit.stopped() // BOREALIS: audit trail
            updatePipAutoEnter()

            controllerHandler.stop()

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this)
        } else if (::controllerHandler.isInitialized) {
            // BOREALIS: a stop before the connection started (the Connecting screen, a launch
            // retry) stops the handler now, not in onDestroy, and the connection below (leave)
            controllerHandler.stop()
        }

        // Stop may take a few hundred ms to do some network I/O to tell
        // the server we're going away and clean up. Let it run in a separate
        // thread to keep things smooth for the UI. Inside moonlight-common,
        // we prevent another thread from starting a connection before and
        // during the process of stopping this one.
        object : Thread(STOP_THREAD_NAME) {
                override fun run() {
                    try {
                        val stopStarted = System.nanoTime() // BOREALIS: leave log
                        conn.stop()
                        BorealisLog.i(
                            LogTag.APP,
                            "connection stop done",
                            "ms" to TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - stopStarted),
                        )
                        // BOREALIS: a start that failed after the decoder stage holds a decoder
                        // and no connection (stream)
                        tellConnectionStopped()
                        done?.run()
                    } finally {
                        // BOREALIS: a second stop gets its callback from here (leave)
                        connectionStopped.complete(Unit)
                    }
                }
            }
            .start()
    }

    // BOREALIS: the stream's decoder is released with the connection, so a clip of the background
    // plays again; from any thread, run on the main one (stream)
    private fun tellConnectionStopped() {
        if (::streamSession.isInitialized) runOnUiThread { streamSession.onConnectionStopped() }
    }

    override fun stageFailed(stage: String, portFlags: Int, errorCode: Int) {
        // BOREALIS: the stop interrupts a start in flight, and the interrupted start reports its
        // stage as failed; that failure is the stop's own, so no port test (during a native stage
        // this thread holds the bridge monitor, which the stop waits for) and no failure on the
        // chrome (leave)
        if (stopRan) return

        // BOREALIS: the last frame, copied before the connectivity test; a stage fails after the
        // first frame only rarely. The first frame was shown, so the chrome host exists (stream)
        if (firstFrameShown) chromeHost.freezeFrame()

        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        val portTestResult =
            MoonBridge.testClientConnectivity(
                ServerHelper.CONNECTION_TEST_SERVER,
                CONNECTION_TEST_PORT,
                portFlags,
            )

        runOnUiThread {
            if (!displayedFailureDialog) {
                displayedFailureDialog = true
                LimeLog.severe("$stage failed: $errorCode")

                // If video initialization failed and the surface is still valid, display extra
                // information for the user
                if (stage.contains("video") && streamView.holder.surface.isValid) {
                    Toast.makeText(
                            this,
                            resources.getText(R.string.video_decoder_init_failed),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                }

                // BOREALIS: the chrome shows the classified failure (stream)
                val portBlocked =
                    portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0
                streamSession.onFailed(
                    StreamFailures.failure(
                        this,
                        StreamFailures.facts(
                            stage,
                            errorCode,
                            portFlags,
                            StreamFailures.SessionState(firstFrameShown, startNote, conn),
                        ),
                        portBlocked,
                    )
                )
            }
        }
    }

    override fun connectionTerminated(errorCode: Int) {
        // BOREALIS: the host ends the stream when it gets the Quit that the user confirmed, and the
        // control stream reports the ENet disconnect (-1), or the graceful termination (0) when the
        // host sends it before it disconnects a cancelled session; that end is the quit's, so no
        // connectivity test and no error. Any other code is a network drop (leave)
        val endedByQuit = ::streamSession.isInitialized && streamSession.endedByQuit(errorCode)

        // BOREALIS: the last frame of a stream that ended in error is copied now, from this native
        // thread: the decoder is released a fraction of a second from here, and the connectivity
        // test and the stop come later. The first frame was shown, so the chrome host exists. The
        // popup of the error stands on the copy (stream)
        if (
            firstFrameShown && !endedByQuit && errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION
        ) {
            chromeHost.freezeFrame()
        }

        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        val portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode)
        val portTestResult =
            if (endedByQuit) {
                MoonBridge.ML_TEST_RESULT_INCONCLUSIVE
            } else {
                MoonBridge.testClientConnectivity(
                    ServerHelper.CONNECTION_TEST_SERVER,
                    CONNECTION_TEST_PORT,
                    portFlags,
                )
            }

        runOnUiThread {
            startupGuard.cancel() // BOREALIS: first-frame watchdog
            // BOREALIS: audit trail. The end that the session took for the quit's is the quit's
            // here too, whether the host answered the cancel before or after it: the answer of a
            // shared app (599) clears the quit that the audit waits for, and the end of the stream
            // that follows is no error
            if (endedByQuit) SessionAudit.quit() else SessionAudit.terminated(errorCode)

            releaseWindowAndInput()

            if (!displayedFailureDialog) {
                displayedFailureDialog = true
                if (!endedByQuit) LimeLog.severe("Connection terminated: $errorCode")
                // BOREALIS: a Disconnect does not mark the failure screen as shown, but its stop
                // ran already: the end of the stream that the user left is no failure (leave)
                val leaving = stopRan
                stopConnection()

                // Display the error dialog if it was an unexpected termination.
                // Otherwise, just finish the activity immediately.
                if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION && !leaving) {
                    // BOREALIS: the chrome shows the classified failure (stream)
                    val portBlocked =
                        portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE &&
                            portTestResult != 0
                    streamSession.onFailed(
                        StreamFailures.failure(
                            this,
                            StreamFailures.facts(
                                null,
                                errorCode,
                                portFlags,
                                StreamFailures.SessionState(firstFrameShown, startNote, conn),
                            ),
                            portBlocked,
                        )
                    )
                } else {
                    finishWithoutFailure(endedByQuit, errorCode)
                }
            }
        }
    }

    // BOREALIS: the stream ended with no failure to report. A graceful end that was the quit's
    // tells the session, so that the 599 answer that waits for the end leaves now, with the notice
    // for the Library, before the activity finishes (stream)
    private fun finishWithoutFailure(endedByQuit: Boolean, errorCode: Int) {
        if (endedByQuit && errorCode == MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
            streamSession.onGracefulEnd()
        }
        // BOREALIS: another exit may have finished the activity already (leave)
        if (!isFinishing) finish()
    }

    // BOREALIS: the stream is over, whatever ended it: the display may sleep, the controller input
    // stops and the pointer goes free, before the chrome shows what happened (stream)
    private fun releaseWindowAndInput() {
        // Let the display go to sleep now
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Stop processing controller input
        controllerHandler.stop()

        // Ungrab input
        setInputGrabState(false)
    }

    // BOREALIS: the video surface was lost: the picture is gone and nothing else says so. On the
    // main thread, a stream that runs ends as an error termination does: the chrome shows the
    // failure over the last frame, and the connection stops. Picture in picture keeps the stream
    // running, so it ends too, and the chrome shows the failure when the window grows back. A
    // stream that is ending already (the stop ran, a failure is shown, the activity is finishing)
    // has said what there is to say, so this only warns. The checks run here, not where the report
    // was posted, so a leave that came after the post counts (stream)
    private fun endStreamForLostSurface() {
        if (streamEndsAlready()) {
            BorealisLog.w(LogTag.VIDEO, "video surface lost while the stream is ending")
            return
        }
        displayedFailureDialog = true
        LimeLog.severe("The video surface was lost")
        // The last frame is copied before the connection stops and the decoder goes
        if (firstFrameShown) chromeHost.freezeFrame()
        // The audit says how the stream ended before the stop of the connection says that the user
        // left. While the user's Quit is under way the end is the quit's, as it is for a
        // termination of any code; the answer of the quit that comes later ends nothing more
        if (streamSession.state.value.phase is StreamPhase.Quitting) {
            SessionAudit.quit()
        } else {
            SessionAudit.failed("video_surface_lost")
        }
        releaseWindowAndInput()
        stopConnection()
        streamSession.onFailed(
            StreamFailure(
                if (firstFrameShown) FailureKind.STOPPED else FailureKind.GENERIC,
                "The video surface was lost",
                null,
            )
        )
    }

    // BOREALIS: the stop ran, a failure is on the screen, or the activity is going away (stream)
    private fun streamEndsAlready(): Boolean =
        stopRan || displayedFailureDialog || isFinishing || isDestroyed

    override fun connectionStatusUpdate(connectionStatus: Int) {
        runOnUiThread { connectionWarning.update(connectionStatus) }
    }

    override fun connectionStarted() {
        runOnUiThread {
            // BOREALIS: posted before the stop and run after it: nothing would end this stream, and
            // the audit trail would keep a session that the stop never saw (leave)
            if (stopRan) return@runOnUiThread
            connected = true
            updatePipAutoEnter()
            // BOREALIS: the chrome waits for the first frame
            streamSession.onConnectionStarted(
                StreamSessionFactory.sessionInfo(
                    prefConfig,
                    streamFrameRate,
                    decoderRenderer.getActiveVideoFormat(),
                    decoderRenderer.getDecoderName(),
                )
            )
            startupGuard.onConnectionStarted() // BOREALIS: first-frame watchdog
            streamAudio.announceAudio() // BOREALIS: the notices of the sound (audio)
            // BOREALIS: audit trail
            SessionAudit.started(
                pcName,
                intent.getStringExtra(EXTRA_HOST),
                decoderRenderer.getActiveVideoFormat(),
                prefConfig.width,
                prefConfig.height,
                streamFrameRate,
            )

            // Hide the mouse cursor now after a short delay.
            // Doing it before dismissing the spinner seems to be undone
            // when the spinner gets displayed. On Android Q, even now
            // is too early to capture. We will delay 500 ms to allow
            // the spinner to dismiss before capturing.
            val h = Handler(Looper.getMainLooper())
            h.postDelayed({ setInputGrabState(true) }, INPUT_GRAB_DELAY_MS)

            // Keep the display on
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            // Update GameManager state to indicate we're in game
            UiHelper.notifyStreamConnected(this)

            hideSystemUi(HIDE_UI_AFTER_CONNECT_MS)
        }

        // Report this shortcut being used (off the main thread to prevent ANRs)
        val computer = ComputerDetails()
        computer.name = pcName
        computer.uuid = intent.getStringExtra(EXTRA_PC_UUID)
        val shortcutHelper = ShortcutHelper(this)
        shortcutHelper.reportComputerShortcutUsed(computer)
        if (appName != null) {
            // This may be null if launched from the "Resume Session" PC context menu item
            shortcutHelper.reportGameLaunched(computer, app)
        }
    }

    override fun displayMessage(message: String) {
        // BOREALIS: the error screen shows it under the raw code, not a toast over the screen
        startNote = message
    }

    override fun displayTransientMessage(message: String) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
        }
    }

    override fun rumble(controllerNumber: Short, lowFreqMotor: Short, highFreqMotor: Short) {
        LimeLog.info(
            String.format(
                null as Locale?,
                "Rumble on gamepad %d: %04x %04x",
                controllerNumber,
                lowFreqMotor,
                highFreqMotor,
            )
        )

        controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor)
    }

    override fun rumbleTriggers(controllerNumber: Short, leftTrigger: Short, rightTrigger: Short) {
        LimeLog.info(
            String.format(
                null as Locale?,
                "Rumble on gamepad triggers %d: %04x %04x",
                controllerNumber,
                leftTrigger,
                rightTrigger,
            )
        )

        controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger)
    }

    override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) {
        LimeLog.info("Display HDR mode: " + (if (enabled) "enabled" else "disabled"))
        decoderRenderer.setHdrMode(enabled, hdrMetadata)
    }

    override fun setMotionEventState(
        controllerNumber: Short,
        motionType: Byte,
        reportRateHz: Short,
    ) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz)
    }

    override fun setControllerLED(controllerNumber: Short, r: Byte, g: Byte, b: Byte) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        check(surfaceCreated) { "Surface changed before creation!" }

        if (!attemptedConnection) {
            attemptedConnection = true

            // Update GameManager state to indicate we're "loading" while connecting
            UiHelper.notifyStreamConnecting(this)

            decoderRenderer.setRenderTarget(holder)
            conn.start(audioRenderer, decoderRenderer, this)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceCreated = true

        streamDisplay.setUpSurface(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        check(surfaceCreated) { "Surface destroyed before creation!" }

        if (attemptedConnection) {
            // Let the decoder know immediately that the surface is gone
            decoderRenderer.prepareForStop()

            // BOREALIS: a surface that goes away before the start is a leave too: the start that
            // reports after it finds the stop done and opens no stream that nobody ends (leave)
            stopConnection()
        }
    }

    override fun onUsbPermissionPromptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++
        updatePipAutoEnter()
    }

    override fun onUsbPermissionPromptCompleted() {
        // BOREALIS: a completion can come without its starting call (the service tells its
        // listener with ?.), so the count stops at zero
        suppressPipRefCount = (suppressPipRefCount - 1).coerceAtLeast(0)
        updatePipAutoEnter()
    }

    override fun onKey(view: View, keyCode: Int, keyEvent: KeyEvent): Boolean {
        return when (keyEvent.action) {
            KeyEvent.ACTION_DOWN -> handleKeyDown(keyEvent)
            KeyEvent.ACTION_UP -> handleKeyUp(keyEvent)
            // Kept (BORE-183): software keyboards still send their text with this action.
            @Suppress("DEPRECATION") KeyEvent.ACTION_MULTIPLE -> handleKeyMultiple(keyEvent)
            else -> false
        }
    }
}
