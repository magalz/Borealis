package com.limelight

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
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
import android.view.Display
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.limelight.binding.PlatformBinding
import com.limelight.binding.audio.AndroidAudioRenderer
import com.limelight.binding.input.ControllerHandler
import com.limelight.binding.input.KeyboardTranslator
import com.limelight.binding.input.capture.InputCaptureManager
import com.limelight.binding.input.capture.InputCaptureProvider
import com.limelight.binding.input.driver.UsbDriverService
import com.limelight.binding.input.touch.TouchContext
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
import com.limelight.nvstream.input.MouseButtonPacket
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
import io.github.magalz.borealis.stream.AudioOutput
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
import io.github.magalz.borealis.stream.StreamNotice
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.StreamSession
import io.github.magalz.borealis.stream.StreamSessionFactory
import io.github.magalz.borealis.stream.SurroundLayout
import io.github.magalz.borealis.stream.TouchContexts
import io.github.magalz.borealis.stream.TouchMode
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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
    private var lastButtonState = 0

    // BOREALIS: the Back button of the mouse, held for BACK_HOLD_MS, opens the in-game menu and
    // sends nothing to the PC; a shorter press is X1, sent when the button comes up (stream)
    private val openMenuFromBackHold = Runnable {
        sideBack.eat()
        streamSession.openMenu()
    }

    // BOREALIS: the side buttons of the mouse. Back is X1 with "Mouse back and forward buttons"
    // on and the right button with it off; Forward is X2 with it on and nothing with it off
    // (stream)
    private val sideBack =
        SideButton(
            navHost = MouseButtonPacket.BUTTON_X1,
            plainHost = MouseButtonPacket.BUTTON_RIGHT,
            navSentOnRelease = true,
        )
    private val sideForward =
        SideButton(
            navHost = MouseButtonPacket.BUTTON_X2,
            plainHost = null,
            navSentOnRelease = false,
        )

    // Only 2 touches are supported
    private val touchContextMap = arrayOfNulls<TouchContext>(2)
    private var threeFingerDownTime: Long? = null

    // BOREALIS: true once the host refused a touch event; its answer holds for the whole stream
    // (stream)
    private var nativeTouchRefused = false

    // BOREALIS: true while a finger that the host took may still be down on the PC (stream)
    private var nativeTouchDown = false

    // STYLUS_DOWN_DEAD_ZONE_DELAY, STYLUS_DOWN_DEAD_ZONE_RADIUS, STYLUS_UP_DEAD_ZONE_DELAY,
    // STYLUS_UP_DEAD_ZONE_RADIUS and THREE_FINGER_TAP_THRESHOLD are in the companion object.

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
    private var desiredRefreshRate = 0f
    // BOREALIS: the configuration that the settings asked for, when the stream asked the host for
    // stereo because the output has two channels; null when it asked for what the settings say.
    // Decided at the start; the notices of the stream read it (audio)
    internal var stereoFallback: MoonBridge.AudioConfiguration? = null
        private set

    // BOREALIS: the audio went to a Bluetooth output when the stream started (audio)
    internal var startedOnBluetooth = false
        private set

    // BOREALIS: the audio goes to a Bluetooth output now. The route listener sets it on the main
    // thread; the perf sink reads it on the video thread (audio)
    @Volatile private var audioOnBluetooth = false

    // BOREALIS: where the audio goes; while the stream runs it tells when that moves to a Bluetooth
    // output (audio)
    private lateinit var audioOutputs: AudioOutputs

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
    private var lastAbsTouchUpTime = 0L
    private var lastAbsTouchDownTime = 0L
    private var lastAbsTouchUpX = 0f
    private var lastAbsTouchUpY = 0f
    private var lastAbsTouchDownX = 0f
    private var lastAbsTouchDownY = 0f

    private var isHidingOverlays = false
    private lateinit var notificationOverlayView: TextView
    private var requestedNotificationOverlayVisibility = View.GONE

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

        private const val STYLUS_DOWN_DEAD_ZONE_DELAY = 100
        private const val STYLUS_DOWN_DEAD_ZONE_RADIUS = 20

        private const val STYLUS_UP_DEAD_ZONE_DELAY = 150
        private const val STYLUS_UP_DEAD_ZONE_RADIUS = 50

        private const val THREE_FINGER_TAP_THRESHOLD = 300

        // The named values of numbers that the Java wrote inline.
        private const val THREE_FINGER_COUNT = 3
        private const val SAMSUNG_DEX_MOUSE_SOURCE = 12290
        private const val HIGH_RES_SCROLL_UNIT = 120
        private const val FULL_CIRCLE_DEGREES = 360
        private const val VIRTUAL_KEY_MASK = 0xFF
        private const val CONNECTION_TEST_PORT = 443
        private const val MAX_PACKET_SIZE = 1392
        private const val X100 = 100
        private const val SLOW_CONNECTION_BITRATE_KBPS = 5000
        private const val REFRESH_RATE_TOLERANCE = 3
        private const val BOGUS_REFRESH_RATE_LIMIT = 49
        private const val MAX_SAFE_DISPLAY_WIDTH = 4096
        private const val UHD_WIDTH = 3840
        private const val HIGH_FPS = 60
        private const val QUARTER_TURN_DIVISOR = 4
        private const val HIDE_UI_AFTER_MULTI_WINDOW_MS = 50
        private const val HIDE_UI_AFTER_CONNECT_MS = 1000
        private const val HIDE_UI_AFTER_UI_CHANGE_MS = 2000
        private const val TOGGLE_GRAB_DELAY_MS = 250L
        private const val INPUT_GRAB_DELAY_MS = 500L
        private const val BACK_HOLD_MS = 1000L

        // A side button that comes up within SIDE_PULSE_MS is a pulse. Back and Forward within
        // SIDE_CHORD_MS of each other open the menu, and a pulse waits that long.
        private const val SIDE_PULSE_MS = 25L
        private const val SIDE_CHORD_MS = 250L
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
        tombstonePrefs = getSharedPreferences("DecoderTombstone", 0)

        // Enter landscape unless we're on a square screen
        setPreferredOrientationForCurrentDisplay()

        if (
            prefConfig.stretchVideo ||
                shouldIgnoreInsetsForResolution(prefConfig.width, prefConfig.height)
        ) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                window.attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun bindStreamViews() {
        // Listen for non-touch events on the game surface
        streamView = findViewById(R.id.surfaceView)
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

        notificationOverlayView = findViewById(R.id.notificationOverlay)

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this)

        streamView.setOnCapturedPointerListener { view, motionEvent ->
            handleMotionEvent(view, motionEvent)
        }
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

    // Whether the user enabled HDR and the display lists HDR10; the user is told when it does not.
    private fun displaySupportsHdr10(): Boolean {
        if (!prefConfig.enableHdr) {
            return false
        }

        // Start our HDR checklist
        val display = ContextCompat.getDisplayOrDefault(this)
        val hdrCaps = display.hdrCapabilities

        // We must now ensure our display is compatible with HDR10
        if (hdrCaps != null) {
            // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
            // Kept (BORE-183): the types of the display mode, which Android 14 offers instead,
            // still list the HDR types that the user turned off.
            @Suppress("DEPRECATION")
            for (hdrType in hdrCaps.supportedHdrTypes) {
                if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                    return true
                }
            }
        }

        // Nope, no HDR for us :(
        Toast.makeText(this, "Display does not support HDR10", Toast.LENGTH_LONG).show()
        return false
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

    // The frame rate to ask the host for. A capped frame rate changes the pacing to balanced when
    // the display cannot take it.
    private fun chooseFrameRate(displayRefreshRate: Float): Int {
        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        val roundedRefreshRate = Math.round(displayRefreshRate)
        var chosenFrameRate = prefConfig.fps
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + REFRESH_RATE_TOLERANCE) {
                    // Use frame drops when rendering above the screen frame rate
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED
                    LimeLog.info("Using drop mode for FPS > Hz")
                } else if (roundedRefreshRate <= BOGUS_REFRESH_RATE_LIMIT) {
                    // Let's avoid clearly bogus refresh rates and fall back to legacy rendering
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED
                    LimeLog.info("Bogus refresh rate: $roundedRefreshRate")
                } else {
                    chosenFrameRate = roundedRefreshRate - 1
                    LimeLog.info("Adjusting FPS target for screen to $chosenFrameRate")
                }
            }
        }

        return chosenFrameRate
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
        audioOutputs = AudioOutputs(applicationContext)
        val audioOutput = audioOutputs.current()
        startedOnBluetooth = audioOutput.bluetooth
        audioOnBluetooth = startedOnBluetooth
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
            .setAudioConfiguration(audioConfigurationFor(audioOutput))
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
            touchContextMap,
            0,
            touchContextMap.size,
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
                    touchContextMap,
                    streamView,
                    { streamSession.closePanel() },
                    { mode -> TouchContexts.build(mode, conn, streamView, prefConfig) },
                    { done -> stopConnectionThen(done) },
                ),
                heldKeys,
            )
        streamActions.touchModeChange = ::touchModeChanging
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
            streamSession.onPerf(it.copy(audioBluetooth = audioOnBluetooth))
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

        val displayHdr = displaySupportsHdr10()
        createDecoderRenderer(displayHdr, glPrefs.glRenderer)
        val streamHdr = checkDecoderFormats(displayHdr)
        val supportedVideoFormats = videoFormatMask(streamHdr)

        val gamepadMask = attachedGamepadMask()

        // Set to the optimal mode for streaming
        val displayRefreshRate = prepareDisplayForRendering()
        LimeLog.info("Display refresh rate: $displayRefreshRate")

        // BOREALIS: audited as negotiated, not as requested (host.launch)
        streamFrameRate = chooseFrameRate(displayRefreshRate)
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

    // Kept (BORE-182): locking the orientation is behaviour that the user sees.
    @SuppressLint("SourceLockedOrientationActivity")
    private fun setPreferredOrientationForCurrentDisplay() {
        val display = ContextCompat.getDisplayOrDefault(this)

        // For semi-square displays, we use more complex logic to determine which orientation to use
        // (if any)
        if (PreferenceConfiguration.isSquarishScreen(display)) {
            var desiredOrientation = Configuration.ORIENTATION_UNDEFINED

            // OSC doesn't properly support portrait displays, so don't use it in portrait mode by
            // default
            if (prefConfig.onscreenController) {
                desiredOrientation = Configuration.ORIENTATION_LANDSCAPE
            }

            // For native resolution, we will lock the orientation to the one that matches the
            // specified resolution
            if (PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)) {
                desiredOrientation =
                    if (prefConfig.width > prefConfig.height) {
                        Configuration.ORIENTATION_LANDSCAPE
                    } else {
                        Configuration.ORIENTATION_PORTRAIT
                    }
            }

            if (desiredOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            } else if (desiredOrientation == Configuration.ORIENTATION_PORTRAIT) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            } else {
                // If we don't have a reason to lock to portrait or landscape, allow any orientation
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            }
        } else {
            // For regular displays, we always request landscape
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)

        // Set requested orientation for possible new screen size
        setPreferredOrientationForCurrentDisplay()

        // Refresh layout of OSC for possible new screen size
        virtualController?.refreshLayout()

        // Hide on-screen overlays in PiP mode
        if (isInPictureInPictureMode) {
            noteHiding(true)

            virtualController?.hide()

            hide()

            // Disable sensors while in PiP mode
            controllerHandler.disableSensors()

            // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
            UiHelper.notifyStreamEnteringPiP(this)
        } else {
            noteHiding(false)

            // Restore overlays to previous state when leaving PiP

            virtualController?.show()

            show()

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
        this.modifierFlags = 0
        // BOREALIS: and drop a chord that waits for them, or the next key would do it
        specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
        waitingForAllModifiersUp = false
        keysEatenByChord.clear()

        // BOREALIS: the release of a side button of the mouse may come while another window has
        // the focus (stream)
        if (!hasFocus) cancelSideButtons()

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus)
    }

    private fun isRefreshRateEqualMatch(refreshRate: Float): Boolean {
        return refreshRate >= prefConfig.fps &&
            refreshRate <= prefConfig.fps + REFRESH_RATE_TOLERANCE
    }

    private fun isRefreshRateGoodMatch(refreshRate: Float): Boolean {
        return refreshRate >= prefConfig.fps &&
            Math.round(refreshRate) % prefConfig.fps <= REFRESH_RATE_TOLERANCE
    }

    private fun shouldIgnoreInsetsForResolution(width: Int, height: Int): Boolean {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false
        }

        val display = ContextCompat.getDisplayOrDefault(this)
        for (candidate in display.supportedModes) {
            // Ignore insets if this is an exact match for the display resolution
            if (isModeSize(width, height, candidate)) {
                return true
            }
        }

        return false
    }

    /** Whether [width] x [height], or the same size turned the other way round, is [mode]'s. */
    private fun isModeSize(width: Int, height: Int, mode: Display.Mode): Boolean =
        (width == mode.physicalWidth && height == mode.physicalHeight) ||
            (height == mode.physicalWidth && width == mode.physicalHeight)

    private fun mayReduceRefreshRate(): Boolean {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
            prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
            (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED &&
                prefConfig.reduceRefreshRate)
    }

    // BOREALIS: a 2-channel output gets stereo from the host when the settings ask for 5.1 or
    // 7.1: a track for more channels on it leaves the fast path of the audio mixer and adds
    // latency. The setting is kept when the output has more channels or does not say (audio)
    private fun audioConfigurationFor(output: AudioOutput): MoonBridge.AudioConfiguration? {
        val asked = prefConfig.audioConfiguration
        val stereo = MoonBridge.AUDIO_CONFIGURATION_STEREO
        val channels = output.channelCount
        val stereoOutput = channels != null && channels <= stereo.channelCount
        if (asked == null || !stereoOutput || asked.channelCount <= stereo.channelCount) {
            return asked
        }

        stereoFallback = asked
        val label =
            when (asked) {
                MoonBridge.AUDIO_CONFIGURATION_51_SURROUND -> "5.1"
                MoonBridge.AUDIO_CONFIGURATION_71_SURROUND -> "7.1"
                else -> "${asked.channelCount} channels"
            }
        BorealisLog.i(
            LogTag.APP,
            "audio output has two channels, stereo asked of the host",
            "asked" to label,
            "used" to "stereo",
        )
        return stereo
    }

    // BOREALIS: tells the viewer what the audio start decided and, while the stream runs, each
    // time the sound moves to a Bluetooth output. Called once, on the main thread, when the
    // connection is up and the stop has not run: the card of a notice waits for the stream on
    // screen, so nothing is lost by giving the notices before the first frame. The listener reads
    // the session when it runs, and a stop closes it. It also keeps audioOnBluetooth, which the
    // snapshots of the overlay carry (audio)
    private fun announceAudio() {
        stereoFallback?.let {
            streamSession.notify(StreamNotice.StereoFallback(surroundLayout(it)))
        }
        if (startedOnBluetooth) streamSession.notify(StreamNotice.BluetoothOutput)
        audioOutputs.onChange { output ->
            if (stopRan) return@onChange
            if (output.bluetooth && !audioOnBluetooth) {
                streamSession.notify(StreamNotice.BluetoothOutput)
            }
            audioOnBluetooth = output.bluetooth
        }
    }

    // The configurations that the settings offer above stereo are 5.1 and 7.1
    private fun surroundLayout(asked: MoonBridge.AudioConfiguration): SurroundLayout =
        if (asked == MoonBridge.AUDIO_CONFIGURATION_71_SURROUND) {
            SurroundLayout.SURROUND_7_1
        } else {
            SurroundLayout.SURROUND_5_1
        }

    private fun prepareDisplayForRendering(): Float {
        val display = ContextCompat.getDisplayOrDefault(this)

        val bestMode = pickBestDisplayMode(display)

        applyDisplayMode(display, bestMode)

        val displayRefreshRate = bestMode.refreshRate

        sizeStreamView()

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate

        return reportedRefreshRate(displayRefreshRate)
    }

    // Pick the optimal display mode explicitly
    private fun pickBestDisplayMode(display: Display): Display.Mode {
        var bestMode = display.mode

        LimeLog.info(
            "Current display mode: ${bestMode.physicalWidth}x${bestMode.physicalHeight}x${bestMode.refreshRate}"
        )

        for (candidate in display.supportedModes) {
            LimeLog.info(
                "Examining display mode: ${candidate.physicalWidth}x" +
                    "${candidate.physicalHeight}x${candidate.refreshRate}"
            )

            if (
                rejectsResolution(display, candidate, bestMode) ||
                    rejectsRefreshRate(candidate, bestMode)
            ) {
                continue
            }

            bestMode = candidate
        }

        LimeLog.info(
            "Best display mode: ${bestMode.physicalWidth}x${bestMode.physicalHeight}x${bestMode.refreshRate}"
        )

        return bestMode
    }

    // Whether the resolution of the candidate rules it out, whatever its refresh rate
    private fun rejectsResolution(
        display: Display,
        candidate: Display.Mode,
        bestMode: Display.Mode,
    ): Boolean {
        if (
            candidate.physicalWidth > MAX_SAFE_DISPLAY_WIDTH &&
                prefConfig.width <= MAX_SAFE_DISPLAY_WIDTH
        ) {
            // Avoid resolutions options above 4K to be safe
            return true
        }

        // On non-4K streams, we force the resolution to never change unless it's above
        // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
        // or it's a native resolution stream.
        if (
            prefConfig.width < UHD_WIDTH &&
                prefConfig.fps <= HIGH_FPS &&
                !PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)
        ) {
            if (
                display.mode.physicalWidth != candidate.physicalWidth ||
                    display.mode.physicalHeight != candidate.physicalHeight
            ) {
                return true
            }
        }

        val resolutionReduced =
            candidate.physicalWidth < bestMode.physicalWidth ||
                candidate.physicalHeight < bestMode.physicalHeight
        val resolutionFitsStream =
            candidate.physicalWidth >= prefConfig.width &&
                candidate.physicalHeight >= prefConfig.height

        // Make sure the resolution doesn't regress unless if it's over 60 FPS
        // where we may need to reduce resolution to achieve the desired refresh rate.
        return resolutionReduced && !(prefConfig.fps > HIGH_FPS && resolutionFitsStream)
    }

    // Whether the refresh rate of the candidate rules it out, given the best mode so far
    private fun rejectsRefreshRate(candidate: Display.Mode, bestMode: Display.Mode): Boolean {
        if (
            mayReduceRefreshRate() &&
                isRefreshRateEqualMatch(bestMode.refreshRate) &&
                !isRefreshRateEqualMatch(candidate.refreshRate)
        ) {
            // If we had an equal refresh rate and this one is not, skip it. In min latency
            // mode, we want to always prefer the highest frame rate even though it may cause
            // microstuttering.
            return true
        }

        if (isRefreshRateGoodMatch(bestMode.refreshRate)) {
            return rejectsAgainstGoodMatch(candidate, bestMode)
        }

        // We didn't have a good match. If this one isn't good either, just don't reduce the
        // refresh rate. If it is good, prefer it even if it reduces the refresh rate: lowering
        // the refresh rate can be beneficial when streaming a 60 FPS stream on a 90 Hz device.
        // We want to select 60 Hz to match the frame rate even if the active display mode is
        // 90 Hz.
        return !isRefreshRateGoodMatch(candidate.refreshRate) &&
            candidate.refreshRate < bestMode.refreshRate
    }

    // Whether the candidate is ruled out when the best mode so far is already a good match
    private fun rejectsAgainstGoodMatch(candidate: Display.Mode, bestMode: Display.Mode): Boolean {
        // We've already got a good match, so if this one isn't also good, it's not
        // worth considering at all.
        if (!isRefreshRateGoodMatch(candidate.refreshRate)) {
            return true
        }

        return if (mayReduceRefreshRate()) {
            // User asked for the lowest possible refresh rate, so don't raise it if we
            // have a good match already
            candidate.refreshRate > bestMode.refreshRate
        } else {
            // User asked for the highest possible refresh rate, so don't reduce it if we
            // have a good match already
            candidate.refreshRate < bestMode.refreshRate
        }
    }

    // Only apply new window layout parameters if we've actually changed the display mode
    private fun applyDisplayMode(display: Display, bestMode: Display.Mode) {
        if (display.mode.modeId != bestMode.modeId) {
            // If we only changed refresh rate and we're on an OS that supports
            // Surface.setFrameRate() use that instead of using preferredDisplayModeId to avoid the
            // possibility of triggering bugs that can cause the system to switch from 4K60 to 4K24
            // on Chromecast 4K.
            if (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    display.mode.physicalWidth != bestMode.physicalWidth ||
                    display.mode.physicalHeight != bestMode.physicalHeight
            ) {
                // Apply the display mode change
                val windowLayoutParams = window.attributes
                windowLayoutParams.preferredDisplayModeId = bestMode.modeId
                window.attributes = windowLayoutParams
            } else {
                LimeLog.info(
                    "Using setFrameRate() instead of preferredDisplayModeId due to matching resolution"
                )
            }
        } else {
            LimeLog.info("Current display mode is already the best display mode")
        }
    }

    private fun sizeStreamView() {
        if (prefConfig.stretchVideo) {
            // Set the surface to the size of the video
            streamView.holder.setFixedSize(prefConfig.width, prefConfig.height)
        } else {
            // Set the surface to scale based on the aspect ratio of the stream
            streamView.setDesiredAspectRatio(
                prefConfig.width.toDouble() / prefConfig.height.toDouble()
            )
        }
    }

    private fun reportedRefreshRate(displayRefreshRate: Float): Float {
        // Kept (BORE-183): a device may declare the television feature and not the leanback one.
        @Suppress("DEPRECATION") val television = PackageManager.FEATURE_TELEVISION
        return if (
            packageManager.hasSystemFeature(television) ||
                packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        ) {
            // TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // Inherited note: improve this.
            displayRefreshRate
        } else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            min(ContextCompat.getDisplayOrDefault(this).refreshRate, displayRefreshRate)
        }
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
        cancelSideButtons() // BOREALIS: the release of a mouse side button may never come (stream)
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
                showLatencyToast(videoFormat)
            }

            clearTombstoneAfterCleanStop()
        }

        // BOREALIS: every exit that finished the activity already asks once (leave)
        if (!isFinishing) finish()
    }

    // The post-stream toast: the latency of the stream and the video codec it used. A stream that
    // decoded no frame has no latency, and shows nothing.
    private fun showLatencyToast(videoFormat: Int) {
        val latency = latencyText() ?: return
        Toast.makeText(this, "$latency [${codecLabel(videoFormat)}]", Toast.LENGTH_LONG).show()
    }

    // The latency of the stream from the end-to-end and the decoder averages, or null when the
    // stream has neither.
    private fun latencyText(): String? {
        val averageEndToEndLat = decoderRenderer.getAverageEndToEndLatency()
        val averageDecoderLat = decoderRenderer.getAverageDecoderLatency()
        var message: String? = null
        if (averageEndToEndLat > 0) {
            message =
                resources.getString(R.string.conn_client_latency) + " " + averageEndToEndLat + " ms"
            if (averageDecoderLat > 0) {
                message +=
                    " (" +
                        resources.getString(R.string.conn_client_latency_hw) +
                        " " +
                        averageDecoderLat +
                        " ms)"
            }
        } else if (averageDecoderLat > 0) {
            message =
                resources.getString(R.string.conn_hardware_latency) +
                    " " +
                    averageDecoderLat +
                    " ms"
        }
        return message
    }

    // The video codec of the stream for the post-stream toast, with HDR for a 10-bit stream.
    private fun codecLabel(videoFormat: Int): String {
        val codec =
            if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                "H.264"
            } else if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                "HEVC"
            } else if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                "AV1"
            } else {
                "UNKNOWN"
            }
        if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0) {
            return "$codec HDR"
        }
        return codec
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
        grabbedBeforeCapture = grabbedInput
        // The chrome gets the up of a finger that the host took, so the PC would keep it pressed
        cancelNativeTouch()
        // The PC is never left holding a button. The side buttons are not in this: the ones that
        // went to the PC are released with the grab (cancelSideButtons), and the others, which it
        // never saw, must not get a release
        streamActions.releaseHeldInput(
            lastButtonState and (MotionEvent.BUTTON_BACK or MotionEvent.BUTTON_FORWARD).inv()
        )
        lastButtonState = 0
        // A modifier that comes up while the chrome has the keys is never seen here
        modifierFlags = 0
        specialKeyCode = KeyEvent.KEYCODE_UNKNOWN
        waitingForAllModifiersUp = false
        // The key up of a key that the chord ate comes to the chrome, so it never clears the entry
        keysEatenByChord.clear()
        setInputGrabState(false)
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
            cancelSideButtons()
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab)

        grabbedInput = grab
    }

    // BOREALIS: the side buttons of the mouse stop waiting: the pointer is no longer ours, so the
    // release of a button may never be seen. A pulse that waited for the other button is dropped,
    // and a button that the PC has down is released (stream)
    private fun cancelSideButtons() {
        window.decorView.removeCallbacks(openMenuFromBackHold)
        sideBack.cancel()
        sideForward.cancel()
        lastButtonState =
            lastButtonState and (MotionEvent.BUTTON_BACK or MotionEvent.BUTTON_FORWARD).inv()
    }

    // BOREALIS: Back or Forward of the mouse went down, at [eventTime]. The result is true when it
    // is the second of the two within SIDE_CHORD_MS: the chord opens the menu, and the caller opens
    // it when it has noted the state of the buttons (stream)
    private fun sideButtonDown(button: SideButton, eventTime: Long): Boolean {
        // The repeats of a key that stays down are the press that is down already
        if (button.isDown) return false
        val other = if (button === sideBack) sideForward else sideBack
        if (other.armed) {
            window.decorView.removeCallbacks(openMenuFromBackHold)
            other.eat()
            button.joinChord()
            return true
        }
        button.down(eventTime, prefConfig.mouseNavButtons)
        if (button === sideBack && prefConfig.mouseNavButtons) {
            window.decorView.postDelayed(openMenuFromBackHold, BACK_HOLD_MS)
        }
        return false
    }

    // BOREALIS: Back or Forward of the mouse came up after [heldMs] (stream)
    private fun sideButtonUp(button: SideButton, heldMs: Long) {
        if (button === sideBack) window.decorView.removeCallbacks(openMenuFromBackHold)
        button.up(heldMs)
    }

    // Returns true if the key is the Back that Android makes of a right click or of the side
    // button of a mouse, or the Forward of a mouse with the setting off, and was taken here.
    // BOREALIS: with the setting off those keys are the side buttons of the chord that opens the
    // menu (Back is the right button of the mouse). The key up says how long the key was down.
    // If the setting is on, handleMotionEvent() takes care of the buttons, and the Forward key
    // goes on as any key (stream)
    private fun handleMouseSideKey(event: KeyEvent, down: Boolean): Boolean {
        val fromMouse =
            event.source == InputDevice.SOURCE_MOUSE ||
                event.source == InputDevice.SOURCE_MOUSE_RELATIVE
        val button =
            when {
                !fromMouse -> null
                event.keyCode == KeyEvent.KEYCODE_BACK -> sideBack
                event.keyCode == KeyEvent.KEYCODE_FORWARD -> sideForward
                else -> null
            }
        val navButtons = prefConfig.mouseNavButtons
        if (button != null && !navButtons) {
            if (!down) {
                sideButtonUp(button, event.eventTime - event.downTime)
            } else if (sideButtonDown(button, event.eventTime)) {
                streamSession.openMenu()
            }
        }
        // Always take the Back key, otherwise the back press will be propagated up to the parent
        // and finish the activity.
        return button === sideBack || (button != null && !navButtons)
    }

    // BOREALIS: Back or Forward of the mouse changed in a motion event; true when it opens the
    // menu, as sideButtonDown says (stream)
    private fun sideButtonMoved(button: SideButton, down: Boolean, eventTime: Long): Boolean {
        if (down) return sideButtonDown(button, eventTime)
        sideButtonUp(button, eventTime - button.pressedAt)
        return false
    }

    // BOREALIS: a side button of the mouse, Back or Forward (stream). The PC never sees a press
    // that may be half of the chord that opens the menu. A press that comes up within
    // SIDE_PULSE_MS is a pulse (the side buttons of the Logi M650 send nothing else): it goes to
    // the PC when SIDE_CHORD_MS have passed since the press, unless the other button joined it by
    // then. A longer press goes on as before: Back is X1, sent when the button comes up (it may be
    // held to open the menu), and Forward is X2, pressed once the press is no pulse and released
    // when it comes up. With the setting off, Back is the right button of the mouse, and Forward
    // goes nowhere.
    private inner class SideButton(
        private val navHost: Byte,
        private val plainHost: Byte?,
        private val navSentOnRelease: Boolean,
    ) {
        private var phase = SidePhase.IDLE
        private var host: Byte? = null
        private var sentOnRelease = false
        private var windowOpen = false

        // When the press went down, for the length of the next release
        var pressedAt = 0L
            private set

        // Whether a press of this button can still be joined by the other button
        val armed: Boolean
            get() = windowOpen

        val isDown: Boolean
            get() =
                phase == SidePhase.PRESSED || phase == SidePhase.HELD || phase == SidePhase.EATEN

        // The press has lasted SIDE_PULSE_MS: no pulse
        private val settle = Runnable {
            phase = SidePhase.HELD
            if (!sentOnRelease) host?.let { conn.sendMouseButtonDown(it) }
        }

        // The window of the chord is over: a pulse that waited goes to the PC
        private val windowEnds = Runnable {
            windowOpen = false
            if (phase == SidePhase.PULSED) {
                phase = SidePhase.IDLE
                click()
            }
        }

        fun down(eventTime: Long, navButtons: Boolean) {
            if (phase == SidePhase.PULSED) {
                // An earlier pulse still waits: it goes now, and this is another press
                clearTimers()
                click()
            }
            host = if (navButtons) navHost else plainHost
            sentOnRelease = navButtons && navSentOnRelease
            pressedAt = eventTime
            phase = SidePhase.PRESSED
            windowOpen = true
            window.decorView.postDelayed(settle, SIDE_PULSE_MS)
            window.decorView.postDelayed(windowEnds, SIDE_CHORD_MS)
        }

        // [heldMs] is how long the button was down, from the times of the events
        fun up(heldMs: Long) {
            if (phase == SidePhase.PRESSED) {
                window.decorView.removeCallbacks(settle)
                if (heldMs < SIDE_PULSE_MS) {
                    // A pulse: it waits for the window to end
                    phase = SidePhase.PULSED
                    return
                }
                // The task that settles the press has not run yet, but the press is no pulse
                settle.run()
            }
            if (phase == SidePhase.HELD) {
                if (sentOnRelease) click() else host?.let { conn.sendMouseButtonUp(it) }
            }
            if (phase != SidePhase.PULSED) {
                clearTimers()
                phase = SidePhase.IDLE
            }
        }

        // The other button joined this one: the chord takes this press, and the PC gets no more
        // of it than it has got
        fun eat() {
            release()
            clearTimers()
            phase = if (phase == SidePhase.PULSED) SidePhase.IDLE else SidePhase.EATEN
        }

        // This press is the second of the chord, which takes it
        fun joinChord() {
            phase = SidePhase.EATEN
        }

        fun cancel() {
            release()
            clearTimers()
            phase = SidePhase.IDLE
        }

        // The PC has the press of this button down: let it go
        private fun release() {
            if (phase == SidePhase.HELD && !sentOnRelease) {
                host?.let { conn.sendMouseButtonUp(it) }
            }
        }

        private fun click() {
            host?.let {
                conn.sendMouseButtonDown(it)
                conn.sendMouseButtonUp(it)
            }
        }

        private fun clearTimers() {
            window.decorView.removeCallbacks(settle)
            window.decorView.removeCallbacks(windowEnds)
            windowOpen = false
        }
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
            KeyEvent.KEYCODE_Z -> {
                val h = window.decorView.handler
                if (h != null) {
                    h.postDelayed(toggleGrab, TOGGLE_GRAB_DELAY_MS)
                }
            }

            // Disconnect (BOREALIS: the flow of the menu's Disconnect, with its screen and its
            // notice, not a finish)
            KeyEvent.KEYCODE_Q -> streamSession.disconnect()

            // BOREALIS: open the in-game menu
            KeyEvent.KEYCODE_M -> streamSession.openMenu()

            // Toggle cursor visibility
            KeyEvent.KEYCODE_C -> {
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

            else -> {}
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
        if (handleMouseSideKey(event, down = true) || padTookKey(event, down = true)) return true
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
        if (handleMouseSideKey(event, down = false) || padTookKey(event, down = false)) return true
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

    private fun getTouchContext(actionIndex: Int): TouchContext? {
        return if (actionIndex < touchContextMap.size) {
            touchContextMap[actionIndex]
        } else {
            null
        }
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

    private fun getLiTouchTypeFromEvent(event: MotionEvent): Byte {
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> MoonBridge.LI_TOUCH_EVENT_DOWN

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> {
                if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
                    MoonBridge.LI_TOUCH_EVENT_CANCEL
                } else {
                    MoonBridge.LI_TOUCH_EVENT_UP
                }
            }

            MotionEvent.ACTION_MOVE -> MoonBridge.LI_TOUCH_EVENT_MOVE

            // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
            // rather than CANCEL. For a single pointer cancellation, that's indicated via
            // FLAG_CANCELED on a ACTION_POINTER_UP.
            // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
            MotionEvent.ACTION_CANCEL -> MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL

            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> MoonBridge.LI_TOUCH_EVENT_HOVER

            MotionEvent.ACTION_HOVER_EXIT -> MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE

            MotionEvent.ACTION_BUTTON_PRESS,
            MotionEvent.ACTION_BUTTON_RELEASE -> MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY

            else -> -1
        }
    }

    private fun streamViewHasSize(): Boolean = streamView.width > 0 && streamView.height > 0

    private fun getStreamViewRelativeNormalizedXY(
        view: View,
        event: MotionEvent,
        pointerIndex: Int,
    ): FloatArray {
        var normalizedX = event.getX(pointerIndex)
        var normalizedY = event.getY(pointerIndex)

        // For the containing background view, we must subtract the origin
        // of the StreamView to get video-relative coordinates.
        if (view != streamView) {
            normalizedX -= streamView.x
            normalizedY -= streamView.y
        }

        normalizedX = max(normalizedX, 0.0f)
        normalizedY = max(normalizedY, 0.0f)

        normalizedX = min(normalizedX, streamView.width.toFloat())
        normalizedY = min(normalizedY, streamView.height.toFloat())

        normalizedX /= streamView.width
        normalizedY /= streamView.height

        return floatArrayOf(normalizedX, normalizedY)
    }

    private fun normalizeValueInRange(value: Float, range: InputDevice.MotionRange): Float {
        return (value - range.min) / range.range
    }

    private fun getPressureOrDistance(event: MotionEvent, pointerIndex: Int): Float {
        val dev = event.device
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> {
                // Hover events report distance
                if (dev != null) {
                    val distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.source)
                    if (distanceRange != null) {
                        return normalizeValueInRange(
                            event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex),
                            distanceRange,
                        )
                    }
                }
                return 0.0f
            }

            // Other events report pressure
            else -> return event.getPressure(pointerIndex)
        }
    }

    private fun getRotationDegrees(event: MotionEvent, pointerIndex: Int): Short {
        val dev = event.device
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.source) != null) {
                var rotationDegrees =
                    Math.toDegrees(event.getOrientation(pointerIndex).toDouble()).toInt().toShort()
                if (rotationDegrees < 0) {
                    rotationDegrees = (rotationDegrees + FULL_CIRCLE_DEGREES).toShort()
                }
                return rotationDegrees
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN
    }

    private fun polarToCartesian(r: Float, theta: Float): FloatArray {
        return floatArrayOf(
            (r * cos(theta.toDouble())).toFloat(),
            (r * sin(theta.toDouble())).toFloat(),
        )
    }

    private fun cartesianToR(point: FloatArray): Float {
        return sqrt(point[0].toDouble().pow(2) + point[1].toDouble().pow(2)).toFloat()
    }

    private fun getStreamViewNormalizedContactArea(
        event: MotionEvent,
        pointerIndex: Int,
    ): FloatArray {
        val orientation: Float

        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it
        // by X and Y scaling factors evenly.
        if (
            event.device == null ||
                event.device.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.source) == null
        ) {
            orientation = (Math.PI / QUARTER_TURN_DIVISOR).toFloat()
        } else {
            orientation = event.getOrientation(pointerIndex)
        }

        val contactAreaMajor: Float
        val contactAreaMinor: Float
        when (event.actionMasked) {
            // Hover events report the tool size
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> {
                contactAreaMajor = event.getToolMajor(pointerIndex)
                contactAreaMinor = event.getToolMinor(pointerIndex)
            }

            // Other events report contact area
            else -> {
                contactAreaMajor = event.getTouchMajor(pointerIndex)
                contactAreaMinor = event.getTouchMinor(pointerIndex)
            }
        }

        // The contact area major axis is parallel to the orientation, so we simply convert
        // polar to cartesian coordinates using the orientation as theta.
        val contactAreaMajorCartesian = polarToCartesian(contactAreaMajor, orientation)

        // The contact area minor axis is perpendicular to the contact area major axis (and thus
        // the orientation), so rotate the orientation angle by 90 degrees.
        val contactAreaMinorCartesian =
            polarToCartesian(contactAreaMinor, (orientation + (Math.PI / 2)).toFloat())

        // Normalize the contact area to the stream view size
        contactAreaMajorCartesian[0] =
            min(abs(contactAreaMajorCartesian[0]), streamView.width.toFloat()) / streamView.width
        contactAreaMinorCartesian[0] =
            min(abs(contactAreaMinorCartesian[0]), streamView.width.toFloat()) / streamView.width
        contactAreaMajorCartesian[1] =
            min(abs(contactAreaMajorCartesian[1]), streamView.height.toFloat()) / streamView.height
        contactAreaMinorCartesian[1] =
            min(abs(contactAreaMinorCartesian[1]), streamView.height.toFloat()) / streamView.height

        // Convert the normalized values back into polar coordinates
        return floatArrayOf(
            cartesianToR(contactAreaMajorCartesian),
            cartesianToR(contactAreaMinorCartesian),
        )
    }

    private fun sendPenEventForPointer(
        view: View,
        event: MotionEvent,
        eventType: Byte,
        toolType: Byte,
        pointerIndex: Int,
    ): Boolean {
        // BOREALIS: before the first layout the stream view has no size to place the pen on
        if (!streamViewHasSize()) return true
        var penButtons: Byte = 0
        if ((event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons = (penButtons.toInt() or MoonBridge.LI_PEN_BUTTON_PRIMARY.toInt()).toByte()
        }
        if ((event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons = (penButtons.toInt() or MoonBridge.LI_PEN_BUTTON_SECONDARY.toInt()).toByte()
        }

        var tiltDegrees = MoonBridge.LI_TILT_UNKNOWN
        val dev = event.device
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.source) != null) {
                tiltDegrees =
                    Math.toDegrees(
                            event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex).toDouble()
                        )
                        .toInt()
                        .toByte()
            }
        }

        val normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex)
        val normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex)
        return conn.sendPenEvent(
            eventType,
            toolType,
            penButtons,
            normalizedCoords[0],
            normalizedCoords[1],
            getPressureOrDistance(event, pointerIndex),
            normalizedContactArea[0],
            normalizedContactArea[1],
            getRotationDegrees(event, pointerIndex),
            tiltDegrees,
        ) != MoonBridge.LI_ERR_UNSUPPORTED
    }

    private fun convertToolTypeToStylusToolType(event: MotionEvent, pointerIndex: Int): Byte {
        return when (event.getToolType(pointerIndex)) {
            MotionEvent.TOOL_TYPE_ERASER -> MoonBridge.LI_TOOL_TYPE_ERASER
            MotionEvent.TOOL_TYPE_STYLUS -> MoonBridge.LI_TOOL_TYPE_PEN
            else -> MoonBridge.LI_TOOL_TYPE_UNKNOWN
        }
    }

    // Sends each stylus pointer of a move to the host, in index order, and stops at the first
    // that the host refuses (false). True when the event had a stylus pointer, false when it had
    // none.
    private fun sendPenMove(view: View, event: MotionEvent, eventType: Byte): Boolean {
        var handledStylusEvent = false
        for (i in 0 until event.pointerCount) {
            val toolType = convertToolTypeToStylusToolType(event, i)
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus pointer, so skip it
                continue
            }
            // This pointer is a stylus, so we'll report that we handled this event
            handledStylusEvent = true

            if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                // Pen events aren't supported by the host
                return false
            }
        }
        return handledStylusEvent
    }

    private fun trySendPenEvent(view: View, event: MotionEvent): Boolean {
        val eventType = getLiTouchTypeFromEvent(event)
        if (eventType < 0) {
            return false
        }

        return when (event.actionMasked) {
            // Move events may impact all active pointers
            MotionEvent.ACTION_MOVE -> sendPenMove(view, event, eventType)
            // Cancel impacts all active pointers
            MotionEvent.ACTION_CANCEL ->
                conn.sendPenEvent(
                    MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
                    MoonBridge.LI_TOOL_TYPE_UNKNOWN,
                    0,
                    0f,
                    0f,
                    0f,
                    0f,
                    0f,
                    MoonBridge.LI_ROT_UNKNOWN,
                    MoonBridge.LI_TILT_UNKNOWN,
                ) != MoonBridge.LI_ERR_UNSUPPORTED
            // Up, Down, and Hover events are specific to the action index
            else -> {
                val toolType = convertToolTypeToStylusToolType(event, event.actionIndex)
                // A pointer that is no stylus is no pen event
                toolType != MoonBridge.LI_TOOL_TYPE_UNKNOWN &&
                    sendPenEventForPointer(view, event, eventType, toolType, event.actionIndex)
            }
        }
    }

    private fun sendTouchEventForPointer(
        view: View,
        event: MotionEvent,
        eventType: Byte,
        pointerIndex: Int,
    ): Boolean {
        // BOREALIS: before the first layout the stream view has no size to place the touch on
        if (!streamViewHasSize()) return true
        val normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex)
        val normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex)
        return conn.sendTouchEvent(
            eventType,
            event.getPointerId(pointerIndex),
            normalizedCoords[0],
            normalizedCoords[1],
            getPressureOrDistance(event, pointerIndex),
            normalizedContactArea[0],
            normalizedContactArea[1],
            getRotationDegrees(event, pointerIndex),
        ) != MoonBridge.LI_ERR_UNSUPPORTED
    }

    // BOREALIS: sends the fingers to the host as touch events (the Native touch mode). False when
    // the touch contexts take the event: it is no touch of a finger, the host refused it before
    // (nativeTouchRefused) or refuses it now, which puts the session in Direct (stream)
    private fun trySendTouchEvent(view: View, event: MotionEvent): Boolean {
        val eventType = getLiTouchTypeFromEvent(event)
        if (nativeTouchRefused || eventType < 0) {
            return false
        }

        val taken = sendTouchEvents(view, event, eventType)
        if (taken) {
            noteNativeTouch(event)
        } else {
            fallBackToDirectTouch()
        }
        return taken
    }

    // BOREALIS: a finger that the host took is down until its up or cancel (stream)
    private fun noteNativeTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> nativeTouchDown = true

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> nativeTouchDown = false
        }
    }

    // BOREALIS: the host takes no touch events (LI_ERR_UNSUPPORTED). What a host supports does not
    // change during a stream, so the session goes to Direct for the rest of it, where the pen
    // events ask the host again each time (stream)
    private fun fallBackToDirectTouch() {
        nativeTouchRefused = true
        // A host that refused took no finger: nothing to cancel when the mode changes
        nativeTouchDown = false
        BorealisLog.i(LogTag.INPUT, "the host takes no touch events, the touch mode is direct")
        showDirectTouch()
    }

    // BOREALIS: Direct stands for the Native that the host refused, and the notice says so (stream)
    private fun showDirectTouch() {
        streamSession.setTouchMode(TouchMode.DIRECT)
        streamSession.notify(StreamNotice.NativeTouchRefused)
    }

    // BOREALIS: cancels the finger the host took, once, when its up can no longer come (stream)
    private fun cancelNativeTouch() {
        if (!nativeTouchDown) return
        nativeTouchDown = false
        sendCancelAllTouches()
    }

    // BOREALIS: asked before the contexts change; false for a Native that was refused, which is
    // Direct again (stream)
    private fun touchModeChanging(mode: TouchMode): Boolean {
        val refused = mode == TouchMode.NATIVE && nativeTouchRefused
        if (mode != TouchMode.NATIVE) cancelNativeTouch()
        if (refused) showDirectTouch()
        return !refused
    }

    private fun sendCancelAllTouches(): Int =
        conn.sendTouchEvent(
            MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
            0,
            0f,
            0f,
            0f,
            0f,
            0f,
            MoonBridge.LI_ROT_UNKNOWN,
        )

    // Sends each pointer of a move to the host, in index order, and stops at the first that the
    // host refuses (false).
    private fun sendTouchMove(view: View, event: MotionEvent, eventType: Byte): Boolean {
        for (i in 0 until event.pointerCount) {
            if (!sendTouchEventForPointer(view, event, eventType, i)) {
                return false
            }
        }
        return true
    }

    // True when the host took the event, false when it answered that touch is not supported.
    private fun sendTouchEvents(view: View, event: MotionEvent, eventType: Byte): Boolean =
        when (event.actionMasked) {
            // Move events may impact all active pointers
            MotionEvent.ACTION_MOVE -> sendTouchMove(view, event, eventType)
            // Cancel impacts all active pointers
            MotionEvent.ACTION_CANCEL -> sendCancelAllTouches() != MoonBridge.LI_ERR_UNSUPPORTED
            // Up, Down, and Hover events are specific to the action index
            else -> sendTouchEventForPointer(view, event, eventType, event.actionIndex)
        }

    // Always update the position before sending any button events. If we're dealing with a stylus
    // without hover support, our position might be significantly different than before.
    // True when the host took the event as a pen event: nothing else is sent for it.
    private fun placePointer(view: View?, event: MotionEvent): Boolean {
        when {
            inputCaptureProvider.eventHasRelativeMouseAxes(event) -> sendRelativeMove(event)
            (event.source and InputDevice.SOURCE_CLASS_POSITION) != 0 -> sendTouchpadPosition(event)
            view != null && trySendPenEvent(view, event) -> {
                // If our host supports pen events, send it directly
                // BOREALIS: a cancel ends the mouse buttons too, or the host keeps them down
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    releaseMouseButtons()
                }
                return true
            }
            // Otherwise send absolute position based on the view for SOURCE_CLASS_POINTER
            view != null -> updateMousePosition(view, event)
            else -> updateMousePositionInWindow(event)
        }
        return false
    }

    // Send the deltas straight from the motion event
    private fun sendRelativeMove(event: MotionEvent) {
        val deltaX = inputCaptureProvider.getRelativeAxisX(event).toInt().toShort()
        val deltaY = inputCaptureProvider.getRelativeAxisY(event).toInt().toShort()

        if (deltaX.toInt() != 0 || deltaY.toInt() != 0) {
            if (prefConfig.absoluteMouseMode) {
                // NB: view may be null, but we can unconditionally use streamView
                // because we don't need to adjust relative axis deltas for the position
                // of the streamView within the parent's coordinate system.
                conn.sendMouseMoveAsMousePosition(
                    deltaX,
                    deltaY,
                    streamView.width.toShort(),
                    streamView.height.toShort(),
                )
            } else {
                conn.sendMouseMove(deltaX, deltaY)
            }
        }
    }

    // If this input device is not associated with the view itself (like a trackpad), we'll convert
    // the device-specific coordinates to use to send the cursor position. This really isn't ideal
    // but it's probably better than nothing.
    //
    // Trackpad on newer versions of Android (Oreo and later) should be caught by the relative axes
    // case of the caller. If we get here, we're on an older version that doesn't support pointer
    // capture.
    private fun sendTouchpadPosition(event: MotionEvent) {
        val device = event.device
        if (device == null) {
            return
        }
        val xRange = device.getMotionRange(MotionEvent.AXIS_X, event.source)
        val yRange = device.getMotionRange(MotionEvent.AXIS_Y, event.source)
        if (xRange == null || yRange == null) {
            return
        }

        // All touchpads coordinate planes should start at (0, 0)
        if (xRange.min != 0f || yRange.min != 0f) {
            return
        }

        val xMax = xRange.max.toInt()
        val yMax = yRange.max.toInt()

        // Touchpads must be smaller than (65535, 65535)
        if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
            conn.sendMousePosition(
                event.x.toInt().toShort(),
                event.y.toInt().toShort(),
                xMax.toShort(),
                yMax.toShort(),
            )
        }
    }

    // BOREALIS: an event that reaches the activity itself has window coordinates; place it on the
    // stream view
    private fun updateMousePositionInWindow(event: MotionEvent) {
        val origin = IntArray(2)
        streamView.getLocationInWindow(origin)
        val onStreamView = MotionEvent.obtain(event)
        onStreamView.offsetLocation(-origin[0].toFloat(), -origin[1].toFloat())
        updateMousePosition(streamView, onStreamView)
        onStreamView.recycle()
    }

    // BOREALIS: the buttons of a mouse event as the host knows them. The DeX touchpad on the Fold 4
    // sends proper right click events using BUTTON_SECONDARY, but doesn't send BUTTON_PRIMARY for
    // a regular click. Instead it sends ACTION_DOWN/UP, so we need to fix that up to look like a
    // sane input event to process it correctly.
    private fun mouseButtonState(event: MotionEvent): Int {
        val buttonState = event.buttonState
        if (event.source != SAMSUNG_DEX_MOUSE_SOURCE) return buttonState
        return when {
            // BOREALIS: only a plain touch down is the missing left click; a right click comes down
            // with its own button
            event.actionMasked == MotionEvent.ACTION_DOWN && buttonState == 0 ->
                buttonState or MotionEvent.BUTTON_PRIMARY
            event.action == MotionEvent.ACTION_UP ->
                buttonState and MotionEvent.BUTTON_PRIMARY.inv()
            // We may be faking the primary button down from a previous event, so be sure to add
            // that bit back into the button state.
            else -> buttonState or (lastButtonState and MotionEvent.BUTTON_PRIMARY)
        }
    }

    // The vertical scroll packet, then the horizontal one
    private fun sendMouseScroll(event: MotionEvent) {
        conn.sendMouseHighResScroll(
            (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * HIGH_RES_SCROLL_UNIT).toInt().toShort()
        )
        conn.sendMouseHighResHScroll(
            (event.getAxisValue(MotionEvent.AXIS_HSCROLL) * HIGH_RES_SCROLL_UNIT).toInt().toShort()
        )
    }

    private fun sendMouseButton(button: Byte, down: Boolean) {
        if (down) {
            conn.sendMouseButtonDown(button)
        } else {
            conn.sendMouseButtonUp(button)
        }
    }

    // The host buttons that changed, left, right, then middle. Mouse secondary or stylus primary is
    // right click (stylus down is left click); mouse tertiary or stylus secondary is middle click.
    // BOREALIS: the two of a group share one host button, which changes only when the group does
    private fun sendMouseButtons(buttonState: Int, changedButtons: Int) {
        if ((changedButtons and MotionEvent.BUTTON_PRIMARY) != 0) {
            sendMouseButton(
                MouseButtonPacket.BUTTON_LEFT,
                (buttonState and MotionEvent.BUTTON_PRIMARY) != 0,
            )
        }

        val rightGroup = MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_STYLUS_PRIMARY
        if (groupChanged(buttonState, rightGroup)) {
            sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, (buttonState and rightGroup) != 0)
        }

        val middleGroup = MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_STYLUS_SECONDARY
        if (groupChanged(buttonState, middleGroup)) {
            sendMouseButton(MouseButtonPacket.BUTTON_MIDDLE, (buttonState and middleGroup) != 0)
        }
    }

    // BOREALIS: Back waits to see whether it is held, and Back and Forward wait to see whether the
    // other joins them. True when the chord of the two was completed: the caller opens the menu
    // once it has noted the buttons (stream)
    private fun sideButtonsChanged(
        buttonState: Int,
        changedButtons: Int,
        eventTime: Long,
    ): Boolean {
        if (!prefConfig.mouseNavButtons) return false
        var sideChord = false
        if ((changedButtons and MotionEvent.BUTTON_BACK) != 0) {
            sideChord =
                sideButtonMoved(
                    sideBack,
                    (buttonState and MotionEvent.BUTTON_BACK) != 0,
                    eventTime,
                )
        }

        if ((changedButtons and MotionEvent.BUTTON_FORWARD) != 0) {
            sideChord =
                sideButtonMoved(
                    sideForward,
                    (buttonState and MotionEvent.BUTTON_FORWARD) != 0,
                    eventTime,
                ) || sideChord
        }
        return sideChord
    }

    // Handle stylus presses: a stylus is left click and an eraser is right click, and the place and
    // time of the press and of the release keep the pointer out of the dead zones around them
    private fun noteStylusPress(view: View?, event: MotionEvent) {
        if (event.pointerCount != 1 || event.actionIndex != 0) return
        val action = event.actionMasked
        val down = action == MotionEvent.ACTION_DOWN
        if (!down && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) return
        val button =
            when (event.getToolType(0)) {
                MotionEvent.TOOL_TYPE_STYLUS -> MouseButtonPacket.BUTTON_LEFT
                MotionEvent.TOOL_TYPE_ERASER -> MouseButtonPacket.BUTTON_RIGHT
                else -> return
            }
        // BOREALIS: in the frame of the stream view, where updateMousePosition compares them
        val (originX, originY) = streamViewOrigin(view)
        val x = event.getX(0) - originX
        val y = event.getY(0) - originY
        if (down) {
            lastAbsTouchDownTime = event.eventTime
            lastAbsTouchDownX = x
            lastAbsTouchDownY = y
        } else {
            lastAbsTouchUpTime = event.eventTime
            lastAbsTouchUpX = x
            lastAbsTouchUpY = y
        }
        sendMouseButton(button, down)
    }

    // BOREALIS: where the origin of the stream view is in the frame of the event of [view]: the
    // window with no view, the background view for any view but the stream view
    private fun streamViewOrigin(view: View?): Pair<Float, Float> =
        when (view) {
            streamView -> 0f to 0f
            null -> {
                val origin = IntArray(2)
                streamView.getLocationInWindow(origin)
                origin[0].toFloat() to origin[1].toFloat()
            }
            else -> streamView.x to streamView.y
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
            eventSource == SAMSUNG_DEX_MOUSE_SOURCE // Samsung DeX mode desktop mouse
    }

    // This case is for mice and non-finger touch devices. The result is true: the event is taken
    // even when it is ignored, because otherwise Android may synthesize d-pad events from it.
    private fun handleMouseEvent(view: View?, event: MotionEvent): Boolean {
        val buttonState = mouseButtonState(event)
        val changedButtons = buttonState xor lastButtonState

        // Ignore mouse input if we're not capturing from our input source
        if (!inputCaptureProvider.isCapturingActive()) {
            return true
        }

        if (placePointer(view, event)) {
            return true
        }

        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            sendMouseScroll(event)
        }

        sendMouseButtons(buttonState, changedButtons)
        val sideChord = sideButtonsChanged(buttonState, changedButtons, event.eventTime)
        noteStylusPress(view, event)

        lastButtonState = buttonState
        // BOREALIS: the menu opens once the buttons are noted, so the chrome that takes the
        // input clears them (stream)
        if (sideChord) streamSession.openMenu()
        return true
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
                    handleMouseEvent(view, event)
                } else {
                    handleFingerEvent(view, event)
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

    // BOREALIS: whether the Native touch mode sends this finger to the host as a touch event and
    // the host takes it; a host that refuses puts the session in Direct (stream)
    private fun hostTookTouch(touchMode: TouchMode, view: View?, event: MotionEvent): Boolean =
        touchMode == TouchMode.NATIVE && view != null && trySendTouchEvent(view, event)

    // Three fingers are down: notes when, and cancels the first and second touches to avoid
    // erroneous events
    private fun startThreeFingerGesture(event: MotionEvent) {
        threeFingerDownTime = event.eventTime
        for (aTouchContext in touchContextMap) {
            touchContextEntry(aTouchContext).cancelTouch()
        }
    }

    // A finger went down: every touch context learns how many fingers are down, then the context of
    // this finger starts its touch.
    private fun fingerDown(context: TouchContext, event: MotionEvent, eventX: Int, eventY: Int) {
        for (touchContext in touchContextMap) {
            touchContextEntry(touchContext).setPointerCount(event.pointerCount)
        }
        context.touchDownEvent(eventX, eventY, event.eventTime, true)
    }

    // The last finger lifts soon after the third went down, and the gesture is still on: a tap of
    // three fingers. Android 13 marks a lift that it cancelled; before that a lift is a lift.
    private fun endsThreeFingerTap(event: MotionEvent): Boolean {
        val downTime = threeFingerDownTime ?: return false
        return event.pointerCount == 1 &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                (event.flags and MotionEvent.FLAG_CANCELED) == 0) &&
            event.eventTime - downTime < THREE_FINGER_TAP_THRESHOLD
    }

    // A finger lifted: its touch ends (cancelled when Android cancelled it), then every touch
    // context learns how many fingers are left.
    private fun liftFinger(context: TouchContext, event: MotionEvent, eventX: Int, eventY: Int) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (event.flags and MotionEvent.FLAG_CANCELED) != 0
        ) {
            context.cancelTouch()
        } else {
            context.touchUpEvent(eventX, eventY, event.eventTime)
        }

        for (touchContext in touchContextMap) {
            touchContextEntry(touchContext).setPointerCount(event.pointerCount - 1)
        }
    }

    // The first finger lifted and a second one is left: the original secondary touch now becomes
    // primary.
    private fun promoteSecondFinger(
        context: TouchContext,
        event: MotionEvent,
        xOffset: Float,
        yOffset: Float,
    ) {
        if (event.actionIndex == 0 && event.pointerCount > 1 && !context.isCancelled) {
            context.touchDownEvent(
                (event.getX(1) + xOffset).toInt(),
                (event.getY(1) + yOffset).toInt(),
                event.eventTime,
                false,
            )
        }
    }

    // ACTION_MOVE is special because it always has actionIndex == 0, so the move handlers of all
    // indexes are called here: the historical samples first, oldest first, then the current values.
    private fun moveFingers(event: MotionEvent, xOffset: Float, yOffset: Float) {
        for (i in 0 until event.historySize) {
            for (aTouchContextMap in touchContextMap) {
                val touch = touchContextEntry(aTouchContextMap)
                if (touch.actionIndex < event.pointerCount) {
                    touch.touchMoveEvent(
                        (event.getHistoricalX(touch.actionIndex, i) + xOffset).toInt(),
                        (event.getHistoricalY(touch.actionIndex, i) + yOffset).toInt(),
                        event.getHistoricalEventTime(i),
                    )
                }
            }
        }

        for (aTouchContextMap in touchContextMap) {
            val touch = touchContextEntry(aTouchContextMap)
            if (touch.actionIndex < event.pointerCount) {
                touch.touchMoveEvent(
                    (event.getX(touch.actionIndex) + xOffset).toInt(),
                    (event.getY(touch.actionIndex) + yOffset).toInt(),
                    event.eventTime,
                )
            }
        }
    }

    // The gesture was cancelled or a tap of three fingers ended: every touch ends, no finger is
    // down and no gesture of three fingers is on.
    private fun cancelFingers() {
        threeFingerDownTime = null
        for (aTouchContext in touchContextMap) {
            touchContextEntry(aTouchContext).cancelTouch()
            touchContextEntry(aTouchContext).setPointerCount(0)
        }
    }

    // BOREALIS: a finger of the touch screen (the other sources of the pointer class are the mouse
    // and its kin). True when the event was consumed.
    private fun handleFingerEvent(view: View?, event: MotionEvent): Boolean {
        val controllerMode = virtualController?.controllerMode
        if (
            controllerMode == VirtualController.ControllerMode.MoveButtons ||
                controllerMode == VirtualController.ControllerMode.ResizeButtons
        ) {
            // Ignore presses when the virtual controller is being configured
            return true
        }

        // BOREALIS: the touch mode of the stream session; Off ignores the touch screen
        val touchMode = TouchContexts.mode(streamSession, prefConfig)

        // BOREALIS: the Native touch mode sends every finger to the host as a touch event, the
        // third one too, and the code below takes what the host refuses. A tap of three fingers
        // that opens the keyboard is theirs: a finger that went to the host does not reach it
        // (stream)
        return when {
            touchMode == TouchMode.OFF || hostTookTouch(touchMode, view, event) -> true

            // Special handling for 3 finger gesture
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
                event.pointerCount == THREE_FINGER_COUNT -> {
                startThreeFingerGesture(event)
                true
            }

            else -> sendToTouchContexts(view, event, touchMode)
        }
    }

    // Sends the finger to the touch contexts, which are fetched now: the attempt to send it to
    // the host can have rebuilt them. False when there is no context for the pointer, or the
    // action is no touch.
    private fun sendToTouchContexts(
        view: View?,
        event: MotionEvent,
        touchMode: TouchMode,
    ): Boolean {
        // If this is the parent view, we'll offset our coordinates to appear as if they
        // are relative to the StreamView like our StreamView touch events are.
        val xOffset: Float
        val yOffset: Float
        if (view != streamView && touchMode != TouchMode.TRACKPAD) {
            xOffset = -streamView.x
            yOffset = -streamView.y
        } else {
            xOffset = 0f
            yOffset = 0f
        }

        val actionIndex = event.actionIndex

        val eventX = (event.getX(actionIndex) + xOffset).toInt()
        val eventY = (event.getY(actionIndex) + yOffset).toInt()

        val context = getTouchContext(actionIndex) ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> fingerDown(context, event, eventX, eventY)

            MotionEvent.ACTION_DOWN -> {
                // A new touch is no part of an earlier gesture of three fingers
                threeFingerDownTime = null
                fingerDown(context, event, eventX, eventY)
            }

            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP -> {
                if (endsThreeFingerTap(event)) {
                    // This is a 3 finger tap to bring up the keyboard
                    cancelFingers()
                    toggleKeyboard()
                } else {
                    liftFinger(context, event, eventX, eventY)
                    promoteSecondFinger(context, event, xOffset, yOffset)
                }
            }

            MotionEvent.ACTION_MOVE -> moveFingers(event, xOffset, yOffset)

            MotionEvent.ACTION_CANCEL -> cancelFingers()

            else -> return false
        }
        return true
    }

    // The Java dereferenced the entries of the touch context array without a check: an entry that
    // was never filled is a NullPointerException at the call.
    private fun touchContextEntry(entry: TouchContext?): TouchContext {
        return entry ?: throw NullPointerException("The touch contexts have not been built")
    }

    // BOREALIS: releases the host buttons that the mouse holds, and forgets them
    private fun releaseMouseButtons() {
        if ((lastButtonState and MotionEvent.BUTTON_PRIMARY) != 0) {
            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
        }
        if (
            (lastButtonState and
                (MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0
        ) {
            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT)
        }
        if (
            (lastButtonState and
                (MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0
        ) {
            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE)
        }
        // The side buttons, which cancelSideButtons lets go of if the PC has them down. With "Mouse
        // back and forward buttons" on, the PC has Forward (X2) down once it has been down for
        // SIDE_PULSE_MS, and Back (X1) sent nothing yet, since it waits to see whether it is held.
        // With it off, the PC has the right button down once Back has been down for SIDE_PULSE_MS,
        // and Forward sends nothing
        cancelSideButtons()
        lastButtonState = 0
    }

    // BOREALIS: whether any button of a group that shares a host button is down now and was not
    // before, or the other way round
    private fun groupChanged(buttonState: Int, group: Int): Boolean =
        ((buttonState and group) != 0) != ((lastButtonState and group) != 0)

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event)
    }

    // Only one stylus or eraser on its own has the dead zones of updateMousePosition
    private fun isLoneStylus(event: MotionEvent): Boolean =
        event.pointerCount == 1 &&
            event.actionIndex == 0 &&
            (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS)

    private fun updateMousePosition(touchedView: View, event: MotionEvent) {
        // X and Y are already relative to the provided view object
        var eventX: Float
        var eventY: Float

        // For our StreamView itself, we can use the coordinates unmodified.
        if (touchedView == streamView) {
            eventX = event.getX(0)
            eventY = event.getY(0)
        } else {
            // For the containing background view, we must subtract the origin
            // of the StreamView to get video-relative coordinates.
            eventX = event.getX(0) - streamView.x
            eventY = event.getY(0) - streamView.y
        }

        if (isLoneStylus(event)) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_EXIT,
                MotionEvent.ACTION_HOVER_MOVE -> {
                    if (
                        event.eventTime - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            sqrt(
                                (eventX - lastAbsTouchUpX).toDouble().pow(2) +
                                    (eventY - lastAbsTouchUpY).toDouble().pow(2)
                            ) <= STYLUS_UP_DEAD_ZONE_RADIUS
                    ) {
                        // Enforce a small deadzone between touch up and hover or touch down to
                        // allow more precise double-clicking
                        return
                    }
                }

                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_UP -> {
                    if (
                        event.eventTime - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            sqrt(
                                (eventX - lastAbsTouchDownX).toDouble().pow(2) +
                                    (eventY - lastAbsTouchDownY).toDouble().pow(2)
                            ) <= STYLUS_DOWN_DEAD_ZONE_RADIUS
                    ) {
                        // Enforce a small deadzone between touch down and move or touch up to allow
                        // more precise double-clicking
                        return
                    }
                }
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and
        // ACTION_HOVER_EXIT. Normalize these to the view size. We can't just drop them because we
        // won't always get an event right at the boundary of the view, so dropping them would
        // result in our cursor never really reaching the sides of the screen.
        eventX = min(max(eventX, 0f), streamView.width.toFloat())
        eventY = min(max(eventY, 0f), streamView.height.toFloat())

        conn.sendMousePosition(
            eventX.toInt().toShort(),
            eventY.toInt().toShort(),
            streamView.width.toShort(),
            streamView.height.toShort(),
        )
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
        if (::audioOutputs.isInitialized) audioOutputs.close()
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
        runOnUiThread { update(connectionStatus) }
    }

    private fun update(connectionStatus: Int) {
        if (prefConfig.disableWarnings) {
            return
        }

        if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
            if (prefConfig.bitrate > SLOW_CONNECTION_BITRATE_KBPS) {
                notificationOverlayView.text = resources.getString(R.string.slow_connection_msg)
            } else {
                notificationOverlayView.text = resources.getString(R.string.poor_connection_msg)
            }

            requestedNotificationOverlayVisibility = View.VISIBLE
        } else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
            requestedNotificationOverlayVisibility = View.GONE
        }

        if (!isHidingOverlays) {
            notificationOverlayView.visibility = requestedNotificationOverlayVisibility
        }
    }

    private fun noteHiding(hiding: Boolean) {
        isHidingOverlays = hiding
    }

    private fun hide() {
        notificationOverlayView.visibility = View.GONE
    }

    private fun show() {
        notificationOverlayView.visibility = requestedNotificationOverlayVisibility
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
            announceAudio() // BOREALIS: the notices of the sound (audio)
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
        val desiredFrameRate: Float

        surfaceCreated = true

        // Android will pick the lowest matching refresh rate for a given frame rate value, so we
        // want to report the true FPS value if refresh rate reduction is enabled. We also report
        // the true FPS value if there's no suitable matching refresh rate. In that case, Android
        // could try to select a lower refresh rate that avoids uneven pull-down (ex: 30 Hz for a 60
        // FPS stream on a display that maxes out at 50 Hz).
        if (mayReduceRefreshRate() || desiredRefreshRate < prefConfig.fps) {
            desiredFrameRate = prefConfig.fps.toFloat()
        } else {
            // Otherwise, we will pretend that our frame rate matches the refresh rate we picked in
            // prepareDisplayForRendering(). This will usually be the highest refresh rate that our
            // frame rate evenly divides into, which ensures the lowest possible display latency.
            desiredFrameRate = desiredRefreshRate
        }

        // Tell the OS about our frame rate to allow it to adapt the display refresh rate
        // appropriately
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // We want to change frame rate even if it's not seamless, since
            // prepareDisplayForRendering() will not set the display mode on S+ if it only differs
            // by the refresh rate. It depends on us to trigger the frame rate switch here.
            holder.surface.setFrameRate(
                desiredFrameRate,
                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                Surface.CHANGE_FRAME_RATE_ALWAYS,
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            holder.surface.setFrameRate(
                desiredFrameRate,
                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
            )
        }

        // Disable producer throttling on the underlying surface for reduced latency
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            holder.surface.setProducerThrottlingEnabled(false)
        }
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

// BOREALIS: where a side button of the mouse is: up, down for less than SIDE_PULSE_MS, down longer,
// up again within that time and waiting for the other button, or taken by the chord (stream)
private enum class SidePhase {
    IDLE,
    PRESSED,
    HELD,
    PULSED,
    EATEN,
}
