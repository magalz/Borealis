package com.limelight.binding.input

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.hardware.BatteryState
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.input.InputManager
import android.hardware.lights.LightState
import android.hardware.lights.LightsManager
import android.hardware.lights.LightsRequest
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.os.Build
import android.os.CombinedVibration
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.SparseArray
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.util.size
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.binding.input.driver.AbstractController
import com.limelight.binding.input.driver.UsbDriverListener
import com.limelight.binding.input.driver.UsbDriverService
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.utils.Vector2d
import io.github.magalz.borealis.designsystem.adaptive.hasControllerJoystickAxes
import io.github.magalz.borealis.designsystem.adaptive.isStreamControllerDevice
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.input.ButtonState
import io.github.magalz.borealis.stream.input.CaptureEnd
import io.github.magalz.borealis.stream.input.ChromeKeySink
import io.github.magalz.borealis.stream.input.GamepadChrome
import io.github.magalz.borealis.stream.input.GuideChord
import io.github.magalz.borealis.stream.input.HeldSinceCapture
import io.github.magalz.borealis.stream.input.MenuChordDetector
import io.github.magalz.borealis.stream.input.MenuChordListener
import io.github.magalz.borealis.stream.input.PixelDelta
import io.github.magalz.borealis.stream.input.PointerMotion
import io.github.magalz.borealis.stream.input.PointerSpeed
import io.github.magalz.borealis.stream.input.QuitCombo
import io.github.magalz.borealis.stream.input.StartHold
import io.github.magalz.borealis.stream.input.UsbChromeInput
import java.lang.reflect.InvocationTargetException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.cgutman.shieldcontrollerextensions.SceChargingState
import org.cgutman.shieldcontrollerextensions.SceConnectionType
import org.cgutman.shieldcontrollerextensions.SceManager

// Converted as is from the inherited Java; LargeClass and TooManyFunctions stay because the class
// waits for its split (Sprint 18d backlog).
@Suppress("LargeClass", "TooManyFunctions")
class ControllerHandler(
    private val activityContext: Activity,
    private val conn: NvConnection,
    private val prefConfig: PreferenceConfiguration,
) : InputManager.InputDeviceListener, UsbDriverListener, GamepadChrome {

    private val inputVector = Vector2d()

    // The main thread alone writes the first list. The second one is written by the threads of the
    // USB driver and by the main thread, so its writes are under inputLock.
    private val inputDeviceContexts = ContextList<InputDeviceContext>()
    private val usbDeviceContexts = ContextList<UsbDeviceContext>()

    // A test runs this at each step of a loop over the contexts, before the step reads its context,
    // to hold a reader there; it is null in the app
    @VisibleForTesting internal var deviceListStep: Runnable? = null

    // How the wait before a short press goes up blocks; a test swaps it to see the wait asked for
    @VisibleForTesting internal var sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) }

    private val stickDeadzone: Double
    private val defaultContext = InputDeviceContext()
    private val inputManager: InputManager
    private val deviceVibrator: Vibrator
    private val deviceVibratorManager: VibratorManager?
    private val deviceSensorManager: SensorManager?
    private val sceManager: SceManager
    private val mainThreadHandler: Handler
    private val backgroundHandlerThread: HandlerThread
    private val backgroundThreadHandler: Handler
    private var stopped = false
    @Volatile private var menuChordListener: MenuChordListener? = null
    @Volatile private var chromeKeySink: ChromeKeySink? = null

    // While the chrome owns the gamepad nothing from any pad, or the on-screen controller, may
    // reach the PC
    @Volatile private var captured = false
    private val captureEnd = CaptureEnd()
    @Volatile private var mouseEmulationEnabled = false

    // The speed of the gamepad mouse for this session, as a factor of the setting
    @Volatile private var pointerSpeedFactor = 1f
    private val inputLock = Any()
    private var controllersWithInput = 0 // guarded by inputLock
    private val fusedPacket = FusedPacket() // guarded by inputLock

    private var currentControllers: Short = 0
    private var initialControllers: Short = 0

    // Whether the last battery report that went to the host for each controller number said that
    // no battery is present: the host keeps one battery per number, whichever pad it came from, and
    // the pads on the number come and go. Only the background thread reads and writes it.
    private val numberHasNoBattery = BooleanArray(MAX_GAMEPADS.toInt())

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager =
                activityContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                    as VibratorManager
            deviceVibratorManager = vibratorManager
            deviceVibrator = vibratorManager.defaultVibrator
        } else {
            deviceVibratorManager = null
            // Converted as is from the inherited Java; VIBRATOR_SERVICE stays for the API levels
            // before VibratorManager (Sprint 18c backlog).
            @Suppress("DEPRECATION")
            deviceVibrator = activityContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        deviceSensorManager =
            activityContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager?
        inputManager = activityContext.getSystemService(Context.INPUT_SERVICE) as InputManager
        mainThreadHandler = Handler(Looper.getMainLooper())

        // Create a HandlerThread to process battery state updates. These can be slow enough
        // that they lead to ANRs if we do them on the main thread.
        backgroundHandlerThread = HandlerThread("ControllerHandler")
        backgroundHandlerThread.start()
        backgroundThreadHandler = Handler(backgroundHandlerThread.looper)

        sceManager = SceManager(activityContext)
        sceManager.start()

        var deadzonePercentage = prefConfig.deadzonePercentage

        // 1% is the lowest possible deadzone we support
        if (deadzonePercentage <= 0) {
            deadzonePercentage = 1
        }

        stickDeadzone = deadzonePercentage.toDouble() / PERCENT

        // Initialize the default context for events with no device
        defaultContext.leftStickXAxis = MotionEvent.AXIS_X
        defaultContext.leftStickYAxis = MotionEvent.AXIS_Y
        defaultContext.leftStickDeadzoneRadius = stickDeadzone.toFloat()
        defaultContext.rightStickXAxis = MotionEvent.AXIS_Z
        defaultContext.rightStickYAxis = MotionEvent.AXIS_RZ
        defaultContext.rightStickDeadzoneRadius = stickDeadzone.toFloat()
        defaultContext.leftTriggerAxis = MotionEvent.AXIS_BRAKE
        defaultContext.rightTriggerAxis = MotionEvent.AXIS_GAS
        defaultContext.hatXAxis = MotionEvent.AXIS_HAT_X
        defaultContext.hatYAxis = MotionEvent.AXIS_HAT_Y
        defaultContext.controllerNumber = 0
        defaultContext.assignedControllerNumber = true
        defaultContext.external = false

        // Some devices (GPD XD) have a back button which sends input events
        // with device ID == 0. This hits the default context which would normally
        // consume these. Instead, let's ignore them since that's probably the
        // most likely case.
        defaultContext.ignoreBack = true

        // Get the initially attached set of gamepads. As each gamepad receives
        // its initial InputEvent, we will move these from this set onto the
        // currentControllers set which will allow them to properly unplug
        // if they are removed.
        initialControllers = getAttachedControllerMask(activityContext, prefConfig)

        // Register ourselves for input device notifications
        inputManager.registerInputDeviceListener(this, null)
    }

    override fun onInputDeviceAdded(deviceId: Int) {
        // Nothing happening here yet
    }

    override fun onInputDeviceRemoved(deviceId: Int) {
        val context = inputDeviceContexts.get(deviceId)
        if (context != null) {
            LimeLog.info("Removed controller: ${context.name} ($deviceId)")

            // destroy() takes the listeners away
            val reportedMotion = context.gyroListener != null || context.accelListener != null
            endLeavingMouse(context)
            releaseControllerNumber(context)
            context.destroy()
            inputDeviceContexts.remove(deviceId)

            if (reportedMotion) {
                passMotionToSharers(context)
            }
        }
    }

    // The pads that share the number of a pad that reported its motion hold the rates the host
    // asked for and no listener, and the host does not ask again: their enable runnable picks the
    // next source. It runs at once: the second that enableSensors() waits is for a device that
    // changed, and these did not.
    private fun passMotionToSharers(removed: InputDeviceContext) {
        inputDeviceContexts.forEachValue {
            if (it.assignedControllerNumber && it.controllerNumber == removed.controllerNumber) {
                backgroundThreadHandler.post(it.enableSensorRunnable)
            }
        }
    }

    // This can happen when gaining/losing input focus with some devices.
    // Input devices that have a trackpad may gain/lose AXIS_RELATIVE_X/Y.
    override fun onInputDeviceChanged(deviceId: Int) {
        val device = InputDevice.getDevice(deviceId) ?: return

        // If we don't have a context for this device, we don't need to update anything
        val existingContext = inputDeviceContexts.get(deviceId) ?: return

        LimeLog.info("Device changed: ${existingContext.name} ($deviceId)")

        // Migrate the existing context into this new one by moving any stateful elements
        val newContext = createInputDeviceContextForDevice(device)
        newContext.migrateContext(existingContext)
        inputDeviceContexts.put(deviceId, newContext)
    }

    fun stop() {
        if (stopped) {
            return
        }

        // Stop new device contexts from being created or used
        stopped = true

        // Unregister our input device callbacks
        inputManager.unregisterInputDeviceListener(this)

        // The buttons a pad in mouse mode holds go up before anything that waits on a pad, and the
        // pad's reports that follow send no click
        inputDeviceContexts.forEachValue { endMouse(it) }
        usbDeviceContexts.forEachValue { endMouse(it) }
        endMouse(defaultContext)

        inputDeviceContexts.forEachValue { deviceContext -> deviceContext.destroy() }

        val zeroingStarted = SystemClock.uptimeMillis()
        usbDeviceContexts.forEachValue { deviceContext ->
            deviceContext.device?.let { zeroMotors(it, zeroingStarted) }
            deviceContext.destroy()
        }

        // The default context is not in either list but schedules work too
        defaultContext.destroy()

        deviceVibrator.cancel()
    }

    // The host may never send a zero for the motors at the end of the stream. A write to a pad that
    // does not answer blocks for the timeout of the driver, and the stop runs on the main thread: a
    // pad whose motor write failed or took the better part of that timeout gets no trigger write,
    // and no pad is started once the zeroing has used up its time. The Xbox drivers zero the motors
    // again when the USB driver service stops them, which the unbind of the activity does, unless
    // the last rumble write of the pad failed: a pad that does not answer is left as it is.
    private fun zeroMotors(pad: AbstractController, zeroingStarted: Long) {
        val started = SystemClock.uptimeMillis()
        if (started - zeroingStarted >= USB_ZERO_BUDGET_MS) {
            LimeLog.warning("USB pad ${pad.controllerId} is left to its driver: no time to zero it")
            return
        }
        val motorsWritten = pad.rumble(0, 0)
        if (!motorsWritten || SystemClock.uptimeMillis() - started >= USB_WRITE_STUCK_MS) {
            LimeLog.warning("USB pad ${pad.controllerId} did not take the zero of its motors")
        } else {
            pad.rumbleTriggers(0, 0)
        }
    }

    fun destroy() {
        if (!stopped) {
            stop()
        }

        sceManager.stop()
        backgroundHandlerThread.quit()
    }

    fun disableSensors() {
        // stop() unregistered the sensors, and a stationary gyro would reach a pad that is gone
        if (stopped) {
            return
        }

        inputDeviceContexts.forEachValue { deviceContext -> deviceContext.disableSensors() }
    }

    fun enableSensors() {
        if (stopped) {
            return
        }

        inputDeviceContexts.forEachValue { deviceContext -> deviceContext.enableSensors() }
    }

    private fun releaseControllerNumber(context: GenericControllerContext) {
        // If we reserved a controller number, remove that reservation
        if (context.reservedControllerNumber) {
            LimeLog.info("Controller number ${context.controllerNumber} is now available")
            currentControllers =
                (currentControllers.toInt() and (1 shl context.controllerNumber.toInt()).inv())
                    .toShort()

            // The PC drops the battery of a controller together with it, so the flag of the number
            // starts over: the next pad on the number has to tell the host again that it has none
            val freedNumber = context.controllerNumber.toInt()

            // A poll behind the reset would set the flag again: the pad retires before the reset is
            // queued, and destroy() comes only after the zero packet below
            (context as? InputDeviceContext)?.retired = true
            // A pad can go after the stop, when the thread has quit; no new pad reads the flag then
            if (!stopped) {
                backgroundThreadHandler.post { numberHasNoBattery[freedNumber] = false }
            }

            // The PC drops the controller with the zeroed packet below, so it has no input to
            // release
            synchronized(inputLock) {
                controllersWithInput =
                    controllersWithInput and (1 shl context.controllerNumber.toInt()).inv()
            }
        }

        // If this device sent data as a gamepad, zero the values before removing.
        // We must do this after clearing the currentControllers entry so this
        // causes the device to be removed on the server PC. A pad that only shares its number
        // leaves the number to the others: the zero packet would drop what they hold, so they
        // send their state without what this pad held.
        if (context.assignedControllerNumber) {
            val sharer = if (context.reservedControllerNumber) null else numberSharer(context)
            if (sharer == null) {
                conn.sendControllerInput(
                    context.controllerNumber,
                    getActiveControllerMask(),
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                )
            } else {
                // The context leaves the lists after this call, so the fusion still reads it
                synchronized(inputLock) {
                    context.clearPacketState()
                    if (!captured) {
                        transmitControllerInputLocked(sharer)
                    }
                }
            }
        }
    }

    // Another pad on the controller number of the context, or null; one that is not in mouse mode
    // goes first, since the packet it sends fuses only the pads in its own mode and one in mouse
    // mode would hide what the others hold. The default context is not a sharer: it is the
    // on-screen controller, which is always on number 0.
    private fun numberSharer(context: GenericControllerContext): GenericControllerContext? {
        fun isOnItsNumber(other: GenericControllerContext) =
            other !== context &&
                other.assignedControllerNumber &&
                other.controllerNumber == context.controllerNumber

        val sharers = mutableListOf<GenericControllerContext>()
        inputDeviceContexts.forEachValue { if (isOnItsNumber(it)) sharers += it }
        usbDeviceContexts.forEachValue { if (isOnItsNumber(it)) sharers += it }
        return sharers.firstOrNull { !it.mouseEmulationActive } ?: sharers.firstOrNull()
    }

    private fun isAssociatedJoystick(
        originalDevice: InputDevice?,
        possibleAssociatedJoystick: InputDevice?,
    ): Boolean {
        // This can't be an associated joystick if it's not a joystick
        if (
            possibleAssociatedJoystick == null ||
                (possibleAssociatedJoystick.sources and InputDevice.SOURCE_JOYSTICK) !=
                    InputDevice.SOURCE_JOYSTICK
        ) {
            return false
        }

        val original = checkNotNull(originalDevice)

        // Make sure the device names *don't* match in order to prevent us from accidentally
        // matching on another of the exact same device.
        //
        // Make sure the descriptor matches. This can match in cases where two of the exact same
        // input device are connected, so we perform the name check to exclude that case.
        return possibleAssociatedJoystick.name != original.name &&
            possibleAssociatedJoystick.descriptor == original.descriptor
    }

    // Takes the lowest controller number that no pad holds for the context. False when all
    // MAX_GAMEPADS numbers are taken, which leaves the context without one.
    private fun reserveControllerNumber(context: GenericControllerContext): Boolean {
        for (i in 0 until MAX_GAMEPADS) {
            if ((currentControllers.toInt() and (1 shl i)) == 0) {
                LimeLog.info("Reserving the next available controller number")

                // Found an unused controller value
                currentControllers = (currentControllers.toInt() or (1 shl i)).toShort()

                // Take this value out of the initial gamepad set
                initialControllers = (initialControllers.toInt() and (1 shl i).inv()).toShort()

                context.controllerNumber = i.toShort()
                context.reservedControllerNumber = true
                return true
            }
        }

        return false
    }

    // Called before sending input but after we've determined that this
    // is definitely a controller (not a keyboard, mouse, or something else)
    private fun assignControllerNumberIfNeeded(context: GenericControllerContext) {
        if (context.assignedControllerNumber) {
            return
        }

        // Refused when all MAX_GAMEPADS numbers are taken: the pad gets none, and the host hears
        // nothing of it, until one frees up
        val refused =
            if (context is InputDeviceContext) {
                takeInputDeviceNumber(context)
            } else {
                takeOtherContextNumber(context)
            }

        if (refused) {
            if (!context.refusedControllerNumber) {
                context.refusedControllerNumber = true
                LimeLog.warning(
                    "No controller number is free for device ${context.id}: " +
                        "it sends nothing until one is"
                )
            }
            return
        }

        LimeLog.info("Assigned as controller ${context.controllerNumber}")
        context.assignedControllerNumber = true

        // Report attributes of this new controller to the host
        context.sendControllerArrival()
    }

    // Gives the context of an Android input device its controller number. True when it has to
    // wait for one.
    private fun takeInputDeviceNumber(context: InputDeviceContext): Boolean {
        if (!context.refusedControllerNumber) {
            LimeLog.info("${context.name} (${context.id}) needs a controller number assigned")
        }

        val refused =
            when {
                !context.external -> {
                    LimeLog.info("Built-in buttons hardcoded as controller 0")
                    context.controllerNumber = 0
                    false
                }
                prefConfig.multiController && context.hasJoystickAxes -> {
                    context.controllerNumber = 0
                    !reserveControllerNumber(context)
                }
                !context.hasJoystickAxes -> takeAssociatedNumber(context)
                else -> {
                    LimeLog.info("Not reserving a controller number")
                    context.controllerNumber = 0
                    false
                }
            }

        // A pad that waits for a number is not player 1
        if (!refused) {
            borrowPhoneSensors(context)
        }
        return refused
    }

    // If the gamepad doesn't have motion sensors, use the on-device sensors as a fallback
    // for player 1
    private fun borrowPhoneSensors(context: InputDeviceContext) {
        if (
            prefConfig.gamepadMotionSensorsFallbackToDevice &&
                context.controllerNumber.toInt() == 0 &&
                context.sensorManager == null
        ) {
            context.sensorManager = deviceSensorManager
        }
    }

    // If this device doesn't have joystick axes, it may be an input device associated
    // with another joystick (like a PS4 touchpad). We'll propagate that joystick's
    // controller number to this associated device. True when the joystick has none yet.
    private fun takeAssociatedNumber(context: InputDeviceContext): Boolean {
        context.controllerNumber = 0

        val associatedDevice = findAssociatedJoystick(context) ?: return false
        val associatedDeviceContext = associatedJoystickContext(associatedDevice)
        if (!associatedDeviceContext.assignedControllerNumber) {
            // The joystick has none, so the touchpad waits for one as well
            return true
        }

        // Propagate the associated controller number
        context.controllerNumber = associatedDeviceContext.controllerNumber

        LimeLog.info("Propagated controller number from ${associatedDeviceContext.name}")
        return false
    }

    // For the DS4 case, the associated joystick is the next device after the touchpad.
    // We'll try the opposite case too, just to be a little future-proof.
    private fun findAssociatedJoystick(context: InputDeviceContext): InputDevice? {
        val next = InputDevice.getDevice(context.id + 1)
        if (isAssociatedJoystick(context.inputDevice, next)) {
            return next
        }

        val previous = InputDevice.getDevice(context.id - 1)
        if (isAssociatedJoystick(context.inputDevice, previous)) {
            return previous
        }

        LimeLog.info("No associated joystick device found")
        return null
    }

    // The context of the associated joystick, with a controller number if one is free. It is made
    // here when the joystick has none yet.
    private fun associatedJoystickContext(device: InputDevice): InputDeviceContext {
        var associatedDeviceContext = inputDeviceContexts.get(device.id)

        // Create a new context for the associated device if one doesn't exist
        if (associatedDeviceContext == null) {
            associatedDeviceContext = createInputDeviceContextForDevice(device)
            inputDeviceContexts.put(device.id, associatedDeviceContext)
        }

        // Assign a controller number for the associated device if one isn't assigned
        assignControllerNumberIfNeeded(associatedDeviceContext)
        return associatedDeviceContext
    }

    // Gives a USB pad, or any context that is not an Android input device, its controller number.
    // True when it has to wait for one.
    private fun takeOtherContextNumber(context: GenericControllerContext): Boolean {
        if (!prefConfig.multiController) {
            LimeLog.info("Not reserving a controller number")
            context.controllerNumber = 0
            return false
        }

        context.controllerNumber = 0
        return !reserveControllerNumber(context)
    }

    private fun createUsbDeviceContextForDevice(device: AbstractController): UsbDeviceContext {
        val context = UsbDeviceContext()

        context.id = device.controllerId
        context.device = device
        context.external = true

        context.vendorId = device.vendorId
        context.productId = device.productId

        context.leftStickDeadzoneRadius = stickDeadzone.toFloat()
        context.rightStickDeadzoneRadius = stickDeadzone.toFloat()
        context.triggerDeadzone = DEFAULT_TRIGGER_DEADZONE

        return context
    }

    private fun shouldIgnoreBack(dev: InputDevice): Boolean {
        val devName = dev.name

        // The Serval has a Select button but the framework doesn't
        // know about that because it uses a non-standard scancode.
        //
        // Classify this device as a remote by name if it has no joystick axes
        if (
            devName.contains("Razer Serval") ||
                (!hasJoystickAxes(dev) && devName.lowercase(Locale.getDefault()).contains("remote"))
        ) {
            return true
        }

        // Otherwise, dynamically try to determine whether we should allow this
        // back button to function for navigation.
        //
        // First, check if this is an internal device we're being called on.
        if (!isExternal(dev)) {
            val im = activityContext.getSystemService(Context.INPUT_SERVICE) as InputManager

            var foundInternalGamepad = false
            var foundInternalSelect = false
            for (id in im.inputDeviceIds) {
                val currentDev = im.getInputDevice(id)

                // Ignore external devices
                if (currentDev == null || isExternal(currentDev)) {
                    continue
                }

                // Note that we are explicitly NOT excluding the current device we're examining
                // here, since the other gamepad buttons may be on our current device and that's
                // fine.
                if (currentDev.hasKeys(KeyEvent.KEYCODE_BUTTON_SELECT)[0]) {
                    foundInternalSelect = true
                }

                // We don't check KEYCODE_BUTTON_A here, since the Shield Android TV has a
                // virtual mouse device that claims to have KEYCODE_BUTTON_A. Instead, we rely
                // on the SOURCE_GAMEPAD flag to be set on gamepad devices.
                if (hasGamepadButtons(currentDev)) {
                    foundInternalGamepad = true
                }
            }

            // Allow the back button to function for navigation if we either:
            // a) have no internal gamepad (most phones)
            // b) have an internal gamepad but also have an internal select button (GPD XD)
            // but not:
            // c) have an internal gamepad but no internal select button (NVIDIA SHIELD Portable)
            return !foundInternalGamepad || foundInternalSelect
        } else {
            // For external devices, we want to pass through the back button if the device
            // has no gamepad axes or gamepad buttons.
            return !hasJoystickAxes(dev) && !hasGamepadButtons(dev)
        }
    }

    // The steps read the device in this order: the ones that ask for hardware are guarded by the
    // Android version, and the quirks come last because they override what the axes and the key
    // layout found.
    private fun createInputDeviceContextForDevice(dev: InputDevice): InputDeviceContext {
        val context = InputDeviceContext()
        val devName = dev.name

        LimeLog.info("Creating controller context for device: $devName")
        LimeLog.info("Vendor ID: ${dev.vendorId}")
        LimeLog.info("Product ID: ${dev.productId}")
        LimeLog.info(dev.toString())

        identifyDevice(context, dev)
        chooseVibrator(context, dev)
        chooseSensorManager(context, dev)
        findRgbLed(context, dev)
        readKeyLayout(context, dev)
        readTouchpadRanges(context, dev)
        chooseLeftStick(context, dev)

        // This is hack to deal with the Nvidia Shield's modifications that causes the DS4 clickpad
        // to work as a duplicate Select button instead of a unique button we can handle separately.
        context.isDualShockStandaloneTouchpad =
            context.vendorId == VENDOR_SONY && // Sony
                devName.endsWith(" Touchpad") &&
                dev.sources == (InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_MOUSE)

        chooseTriggerAxes(context, dev)
        chooseRightStick(context, dev)
        chooseHat(context, dev)
        chooseStickDeadzones(context)
        chooseTriggerDeadzone(context, dev)

        // The ADT-1 controller needs a similar fixup to the ASUS Gamepad
        if (dev.vendorId == VENDOR_GOOGLE && dev.productId == PRODUCT_ADT1) {
            context.backIsStart = true
            context.modeIsSelect = true
            context.triggerDeadzone = MAX_TRIGGER_DEADZONE
            context.hasSelect = true
            context.hasMode = false
        }

        context.ignoreBack = shouldIgnoreBack(dev)

        applyNameQuirks(context, dev)

        // Thrustmaster Score A gamepad home button reports directly to android as
        // KEY_HOMEPAGE event on another event channel
        if (dev.vendorId == VENDOR_THRUSTMASTER && dev.productId == PRODUCT_SCORE_A) {
            context.hasMode = false
        }

        LimeLog.info(
            "Analog stick deadzone: ${context.leftStickDeadzoneRadius} ${context.rightStickDeadzoneRadius}"
        )
        LimeLog.info("Trigger deadzone: ${context.triggerDeadzone}")

        return context
    }

    private fun identifyDevice(context: InputDeviceContext, dev: InputDevice) {
        context.inputDevice = dev
        context.name = dev.name
        context.id = dev.id
        context.external = isExternal(dev)

        context.vendorId = dev.vendorId
        context.productId = dev.productId

        // These aren't always present in the Android key layout files, so they won't show up
        // in our normal InputDevice.hasKeys() probing.
        context.hasPaddles =
            MoonBridge.guessControllerHasPaddles(context.vendorId, context.productId)
        context.hasShare =
            MoonBridge.guessControllerHasShareButton(context.vendorId, context.productId)
    }

    // Converted as is from the inherited Java; DEPRECATION stays because the pad's own vibrator
    // comes from InputDevice.getVibrator, deprecated since Android 12 (Sprint 18c backlog).
    @Suppress("DEPRECATION")
    private fun chooseVibrator(context: InputDeviceContext, dev: InputDevice) {
        // Try to use the InputDevice's associated vibrators first
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasQuadAmplitudeControlledRumbleVibrators(dev.vibratorManager)
        ) {
            context.vibratorManager = dev.vibratorManager
            context.quadVibrators = true
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasDualAmplitudeControlledRumbleVibrators(dev.vibratorManager)
        ) {
            context.vibratorManager = dev.vibratorManager
            context.quadVibrators = false
        } else if (dev.vibrator.hasVibrator()) {
            context.vibrator = dev.vibrator
        } else if (!context.external) {
            // If this is an internal controller, try to use the device's vibrator
            chooseDeviceVibrator(context)
        }
    }

    private fun chooseDeviceVibrator(context: InputDeviceContext) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasQuadAmplitudeControlledRumbleVibrators(checkNotNull(deviceVibratorManager))
        ) {
            context.vibratorManager = deviceVibratorManager
            context.quadVibrators = true
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                hasDualAmplitudeControlledRumbleVibrators(checkNotNull(deviceVibratorManager))
        ) {
            context.vibratorManager = deviceVibratorManager
            context.quadVibrators = false
        } else if (deviceVibrator.hasVibrator()) {
            context.vibrator = deviceVibrator
        }
    }

    // On Android 12, we can try to use the InputDevice's sensors. This may not work if the
    // Linux kernel version doesn't have motion sensor support, which is common for third-party
    // gamepads.
    //
    // Android 12 has a bug that causes InputDeviceSensorManager to cause a NPE on a background
    // thread due to bad error checking in InputListener callbacks. InputDeviceSensorManager is
    // created upon the first call to InputDevice.getSensorManager(), so we avoid calling this
    // on Android 12 unless we have a gamepad that could plausibly have motion sensors.
    // https://cs.android.com/android/_/android/platform/frameworks/base/+/8970010a5e9f3dc5c069f56b4147552accfcbbeb
    private fun chooseSensorManager(context: InputDeviceContext, dev: InputDevice) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (mayHaveMotionSensors(context.vendorId) && prefConfig.gamepadMotionSensors) {
                if (
                    dev.sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null ||
                        dev.sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
                ) {
                    context.sensorManager = dev.sensorManager
                }
            }
        }
    }

    // Sony or Nintendo; on Android 13 and later, any pad
    private fun mayHaveMotionSensors(vendorId: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ||
            vendorId == VENDOR_SONY ||
            vendorId == VENDOR_NINTENDO

    // Check if this device has a usable RGB LED and cache that result
    private fun findRgbLed(context: InputDeviceContext, dev: InputDevice) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (light in dev.lightsManager.lights) {
                if (light.hasRgbControl()) {
                    context.hasRgbLed = true
                    break
                }
            }

            // Light.hasRgbControl() was totally broken prior to Android 14.
            // It always returned true because LIGHT_CAPABILITY_RGB was defined as 0,
            // so we will just guess RGB is supported if it's a PlayStation controller.
            if (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    context.vendorId != VENDOR_SONY
            ) {
                context.hasRgbLed = false
            }
        }
    }

    // Detect if the gamepad has Mode and Select buttons according to the Android key layouts.
    // We do this first because other codepaths below may override these defaults.
    private fun readKeyLayout(context: InputDeviceContext, dev: InputDevice) {
        val buttons =
            dev.hasKeys(
                KeyEvent.KEYCODE_BUTTON_MODE,
                KeyEvent.KEYCODE_BUTTON_SELECT,
                KeyEvent.KEYCODE_BACK,
                0,
            )
        context.hasMode = buttons[0]
        context.hasSelect = buttons[1] || buttons[2]
    }

    private fun readTouchpadRanges(context: InputDeviceContext, dev: InputDevice) {
        context.touchpadXRange = dev.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_TOUCHPAD)
        context.touchpadYRange = dev.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_TOUCHPAD)
        context.touchpadPressureRange =
            dev.getMotionRange(MotionEvent.AXIS_PRESSURE, InputDevice.SOURCE_TOUCHPAD)
    }

    private fun chooseLeftStick(context: InputDeviceContext, dev: InputDevice) {
        context.leftStickXAxis = MotionEvent.AXIS_X
        context.leftStickYAxis = MotionEvent.AXIS_Y
        if (
            getMotionRangeForJoystickAxis(dev, context.leftStickXAxis) != null &&
                getMotionRangeForJoystickAxis(dev, context.leftStickYAxis) != null
        ) {
            // This is a gamepad
            context.hasJoystickAxes = true
        }
    }

    private fun chooseTriggerAxes(context: InputDeviceContext, dev: InputDevice) {
        val leftTriggerRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_LTRIGGER)
        val rightTriggerRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RTRIGGER)
        val brakeRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_BRAKE)
        val gasRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_GAS)
        val throttleRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_THROTTLE)
        if (leftTriggerRange != null && rightTriggerRange != null) {
            // Some controllers use LTRIGGER and RTRIGGER (like Ouya)
            context.leftTriggerAxis = MotionEvent.AXIS_LTRIGGER
            context.rightTriggerAxis = MotionEvent.AXIS_RTRIGGER
        } else if (brakeRange != null && gasRange != null) {
            // Others use GAS and BRAKE (like Moga)
            context.leftTriggerAxis = MotionEvent.AXIS_BRAKE
            context.rightTriggerAxis = MotionEvent.AXIS_GAS
        } else if (brakeRange != null && throttleRange != null) {
            // Others use THROTTLE and BRAKE (like Xiaomi)
            context.leftTriggerAxis = MotionEvent.AXIS_BRAKE
            context.rightTriggerAxis = MotionEvent.AXIS_THROTTLE
        } else {
            chooseTriggersOnRxRy(context, dev)
        }
    }

    private fun chooseTriggersOnRxRy(context: InputDeviceContext, dev: InputDevice) {
        val rxRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RX)
        val ryRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RY)
        if (rxRange != null && ryRange != null && dev.name != null) {
            if (dev.vendorId == VENDOR_SONY) { // Sony
                detectDualShock4Mapping(context, dev)
            }

            if (context.isNonStandardDualShock4) {
                // The old DS4 driver uses RX and RY for triggers
                context.leftTriggerAxis = MotionEvent.AXIS_RX
                context.rightTriggerAxis = MotionEvent.AXIS_RY

                // DS4 has Select and Mode buttons (possibly mapped non-standard)
                context.hasSelect = true
                context.hasMode = true
            } else {
                // If it's not a non-standard DS4 controller, it's probably an Xbox controller
                // or other sane controller that uses RX and RY for right stick and Z and RZ for
                // triggers.
                context.rightStickXAxis = MotionEvent.AXIS_RX
                context.rightStickYAxis = MotionEvent.AXIS_RY

                // While it's likely that Z and RZ are triggers, we may have digital trigger
                // buttons instead. We must check that we actually have Z and RZ axes before
                // assigning them.
                if (
                    getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_Z) != null &&
                        getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RZ) != null
                ) {
                    context.leftTriggerAxis = MotionEvent.AXIS_Z
                    context.rightTriggerAxis = MotionEvent.AXIS_RZ
                }
            }

            // Triggers always idle negative on axes that are centered at zero
            context.triggersIdleNegative = true
        }
    }

    private fun detectDualShock4Mapping(context: InputDeviceContext, dev: InputDevice) {
        if (dev.hasKeys(KeyEvent.KEYCODE_BUTTON_C)[0]) {
            LimeLog.info("Detected non-standard DualShock 4 mapping")
            context.isNonStandardDualShock4 = true
        } else {
            LimeLog.info("Detected DualShock 4 (Linux standard mapping)")
            context.usesLinuxGamepadStandardFaceButtons = true
        }
    }

    private fun chooseRightStick(context: InputDeviceContext, dev: InputDevice) {
        if (context.rightStickXAxis == -1 && context.rightStickYAxis == -1) {
            val zRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_Z)
            val rzRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RZ)

            // Most other controllers use Z and RZ for the right stick
            if (zRange != null && rzRange != null) {
                context.rightStickXAxis = MotionEvent.AXIS_Z
                context.rightStickYAxis = MotionEvent.AXIS_RZ
            } else {
                val rxRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RX)
                val ryRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_RY)

                // Try RX and RY now
                if (rxRange != null && ryRange != null) {
                    context.rightStickXAxis = MotionEvent.AXIS_RX
                    context.rightStickYAxis = MotionEvent.AXIS_RY
                }
            }
        }
    }

    // Some devices have "hats" for d-pads
    private fun chooseHat(context: InputDeviceContext, dev: InputDevice) {
        val hatXRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_HAT_X)
        val hatYRange = getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_HAT_Y)
        if (hatXRange != null && hatYRange != null) {
            context.hatXAxis = MotionEvent.AXIS_HAT_X
            context.hatYAxis = MotionEvent.AXIS_HAT_Y
        }
    }

    private fun chooseStickDeadzones(context: InputDeviceContext) {
        if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
            context.leftStickDeadzoneRadius = stickDeadzone.toFloat()
        }

        if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
            context.rightStickDeadzoneRadius = stickDeadzone.toFloat()
        }
    }

    private fun chooseTriggerDeadzone(context: InputDeviceContext, dev: InputDevice) {
        if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
            val ltRange = getMotionRangeForJoystickAxis(dev, context.leftTriggerAxis)
            val rtRange = getMotionRangeForJoystickAxis(dev, context.rightTriggerAxis)

            // It's important to have a valid deadzone so controller packet batching works properly
            context.triggerDeadzone =
                max(abs(checkNotNull(ltRange).flat), abs(checkNotNull(rtRange).flat))

            // For triggers without (valid) deadzones, we'll use 13% (around XInput's default)
            if (
                context.triggerDeadzone < DEFAULT_TRIGGER_DEADZONE ||
                    context.triggerDeadzone > MAX_TRIGGER_DEADZONE
            ) {
                context.triggerDeadzone = DEFAULT_TRIGGER_DEADZONE
            }
        }
    }

    // The first name that matches decides
    private fun applyNameQuirks(context: InputDeviceContext, dev: InputDevice) {
        val devName = dev.name ?: return
        when {
            devName.contains("ASUS Gamepad") -> applyAsusGamepadQuirks(context, dev)
            devName.contains("SHIELD") || devName.contains("NVIDIA Controller") ->
                applyShieldQuirks(context, devName)
            devName.contains("Razer Serval") -> applyServalQuirks(context)
            devName == "Xbox Wireless Controller" -> applyXboxBluetoothQuirks(context, dev)
        }
    }

    // For the Nexus Player (and probably other ATV devices), we should
    // use the back button as start since it doesn't have a start/menu button
    // on the controller
    private fun applyAsusGamepadQuirks(context: InputDeviceContext, dev: InputDevice) {
        val hasStartKey = dev.hasKeys(KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU, 0)
        if (!hasStartKey[0] && !hasStartKey[1]) {
            context.backIsStart = true
            context.modeIsSelect = true
            context.hasSelect = true
            context.hasMode = false
        }

        // The ASUS Gamepad has triggers that sit far forward and are prone to false presses
        // so we increase the deadzone on them to minimize this
        context.triggerDeadzone = MAX_TRIGGER_DEADZONE
    }

    // SHIELD controllers: only the Search button needs a fix-up
    private fun applyShieldQuirks(context: InputDeviceContext, devName: String) {
        // The big Nvidia button on the Shield controllers acts like a Search button. It
        // summons the Google Assistant on the Shield TV. On my Pixel 4, it seems to do
        // nothing, so we can hijack it to act like a mode button.
        if (
            devName.contains("NVIDIA Controller v01.03") ||
                devName.contains("NVIDIA Controller v01.04")
        ) {
            context.searchIsMode = true
            context.hasMode = true
        }
    }

    private fun applyServalQuirks(context: InputDeviceContext) {
        // The Serval has a couple of unknown buttons that are start and select. It also has
        // a back button which we want to ignore since there's already a select button.
        context.isServal = true

        // Serval has Select and Mode buttons (possibly mapped non-standard)
        context.hasMode = true
        context.hasSelect = true
    }

    // The Xbox One S Bluetooth controller has some mappings that need fixing up.
    // However, Microsoft released a firmware update with no change to VID/PID
    // or device name that fixed the mappings for Android. Since there's
    // no good way to detect this, we'll use the presence of GAS/BRAKE axes
    // that were added in the latest firmware. If those are present, the only
    // required fixup is ignoring the select button.
    private fun applyXboxBluetoothQuirks(context: InputDeviceContext, dev: InputDevice) {
        if (getMotionRangeForJoystickAxis(dev, MotionEvent.AXIS_GAS) == null) {
            context.isNonStandardXboxBtController = true

            // Xbox One S has Select and Mode buttons (possibly mapped non-standard)
            context.hasMode = true
            context.hasSelect = true
        }
    }

    // The rules apply in this order: when two fit, the first one decides.
    private fun getContextForEvent(event: InputEvent): InputDeviceContext? =
        when {
            // Don't return a context if we're stopped
            stopped -> null
            // Unknown devices use the default context
            event.deviceId == 0 -> defaultContext
            // During device removal, sometimes we can get events after the
            // input device has been destroyed. In this case we'll see a
            // != 0 device ID but no device attached.
            event.device == null -> null
            // HACK for https://issuetracker.google.com/issues/163120692
            Build.VERSION.SDK_INT == Build.VERSION_CODES.R && event.deviceId == -1 -> defaultContext
            // Return the existing context if it exists, otherwise create a new one
            else -> inputDeviceContexts.get(event.deviceId) ?: createContextForEvent(event)
        }

    private fun createContextForEvent(event: InputEvent): InputDeviceContext {
        val context = createInputDeviceContextForDevice(event.device)
        if (mouseEmulationEnabled) {
            context.setMouseEmulation(true, false)
        }
        inputDeviceContexts.put(event.deviceId, context)

        return context
    }

    // A trigger is an unsigned byte: as a signed one, 0.6 of the travel would lose to 0.45
    private fun maxByMagnitude(a: Byte, b: Byte): Byte {
        return if (a.toUByte() > b.toUByte()) {
            a
        } else {
            b
        }
    }

    private fun maxByMagnitude(a: Short, b: Short): Short {
        val absA = abs(a.toInt())
        val absB = abs(b.toInt())
        return if (absA > absB) {
            a
        } else {
            b
        }
    }

    private fun getActiveControllerMask(): Short {
        return if (prefConfig.multiController) {
            (currentControllers.toInt() or
                    initialControllers.toInt() or
                    (if (prefConfig.onscreenController) 1 else 0))
                .toShort()
        } else {
            // Only Player 1 is active with multi-controller disabled
            1
        }
    }

    // This must not be called on the main thread due to risk of ANRs!
    private fun sendControllerBatteryPacket(context: InputDeviceContext) {
        val reading = readBattery(context)
        if (reading == null) {
            reportNoBattery(context)
            return
        }
        reportBatteryChange(context, reading)
    }

    // What a battery says: a BatteryState status and a capacity from 0 to 1, NaN when unknown
    private class BatteryReading(val status: Int, val capacity: Float)

    // The battery of the pad, or null when it has none to read
    private fun readBattery(context: InputDeviceContext): BatteryReading? {
        val device = context.inputDevice

        // Use the BatteryState object introduced in Android S, if it's available and present.
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                checkNotNull(device).batteryState.isPresent
        ) {
            return BatteryReading(device.batteryState.status, device.batteryState.capacity)
        }
        return if (sceManager.isRecognizedDevice(device)) readSceBattery(device) else null
    }

    // On the SHIELD Android TV, we can use a proprietary API to access battery/charge state. We
    // convert it to the same form used by BatteryState to share code.
    private fun readSceBattery(device: InputDevice?): BatteryReading {
        val batteryPercentage = sceManager.getBatteryPercentage(device)
        val capacity =
            if (batteryPercentage < 0) {
                Float.NaN
            } else {
                batteryPercentage / PERCENT.toFloat()
            }

        val connectionType = sceManager.getConnectionType(device)
        val chargingState = sceManager.getChargingState(device)
        return BatteryReading(
            sceBatteryStatus(batteryPercentage, connectionType, chargingState),
            capacity,
        )
    }

    // We can make some assumptions about charge state based on the connection type. The arguments
    // are nullable because the service is Java: a null is compared like any other answer.
    //
    // Converted as is from the inherited Java; InlinedApi stays because the SHIELD service answers
    // on Android before 12, where the BatteryState statuses are inlined constants (Sprint 18c
    // backlog).
    @SuppressLint("InlinedApi")
    private fun sceBatteryStatus(
        batteryPercentage: Int,
        connectionType: SceConnectionType?,
        chargingState: SceChargingState?,
    ): Int {
        val wired =
            connectionType == SceConnectionType.WIRED || connectionType == SceConnectionType.BOTH
        return when {
            wired && batteryPercentage == PERCENT -> BatteryState.STATUS_FULL
            wired && chargingState == SceChargingState.NOT_CHARGING ->
                BatteryState.STATUS_NOT_CHARGING
            wired -> BatteryState.STATUS_CHARGING
            connectionType == SceConnectionType.WIRELESS ->
                if (chargingState == SceChargingState.CHARGING) {
                    BatteryState.STATUS_CHARGING
                } else {
                    BatteryState.STATUS_DISCHARGING
                }
            // If connection type is unknown, just use the charge state
            batteryPercentage == PERCENT -> BatteryState.STATUS_FULL
            chargingState == SceChargingState.NOT_CHARGING -> BatteryState.STATUS_DISCHARGING
            chargingState == SceChargingState.CHARGING -> BatteryState.STATUS_CHARGING
            else -> BatteryState.STATUS_UNKNOWN
        }
    }

    // The pad has no battery to read. From Android S the system says whether the pad has a
    // battery: tell the host that its number has none, once, if the pad claimed a battery in its
    // arrival (an external pad, see sendControllerArrival): the host has nothing to correct for a
    // pad that did not. The same goes for a device without joystick axes, the touchpad of a pad: it
    // takes the number of its joystick, which owns the battery. With a single controller pads that
    // claimed one share the number, and the host keeps one battery for it: the pad that has none
    // stays silent while another one on the number has reported a battery, or it would wipe it and
    // the poll sends only a change. What the host holds is the number's state, not the pad's: the
    // first pad polled speaks for the number, a pad without a battery speaks again when the pad
    // that had one leaves, and not when it takes the number of a pad that said none. Before S we
    // cannot know, and the pad claims no battery.
    private fun reportNoBattery(context: InputDeviceContext) {
        val speaksForNumber = claimsBattery(context) && !sharesNumberWithBattery(context)
        val number = context.controllerNumber.toInt()
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                speaksForNumber &&
                !numberHasNoBattery[number]
        ) {
            conn.sendControllerBatteryEvent(
                number.toByte(),
                MoonBridge.LI_BATTERY_STATE_NOT_PRESENT,
                MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN,
            )
            numberHasNoBattery[number] = true

            // A battery that comes back with the status it had is a change to the host
            context.lastReportedBatteryStatus = BATTERY_STATUS_NOT_PRESENT
        }
    }

    // The host hears of a battery only when its status or its capacity changed since the last
    // report, and only of a status it has a state for
    private fun reportBatteryChange(context: InputDeviceContext, reading: BatteryReading) {
        if (
            reading.status == context.lastReportedBatteryStatus &&
                areBatteryCapacitiesEqual(reading.capacity, context.lastReportedBatteryCapacity)
        ) {
            return
        }

        val state = batteryStateOf(reading.status) ?: return
        val percentage =
            if (reading.capacity.isNaN()) {
                MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN
            } else {
                (reading.capacity * PERCENT).roundToInt().coerceIn(0, PERCENT).toByte()
            }

        conn.sendControllerBatteryEvent(context.controllerNumber.toByte(), state, percentage)

        numberHasNoBattery[context.controllerNumber.toInt()] = false
        context.lastReportedBatteryStatus = reading.status
        context.lastReportedBatteryCapacity = reading.capacity
    }

    // The state of the host for a BatteryState status, or null for a status it has none for.
    //
    // Converted as is from the inherited Java; InlinedApi stays for the same reason as in
    // sceBatteryStatus (Sprint 18c backlog).
    @SuppressLint("InlinedApi")
    private fun batteryStateOf(status: Int): Byte? =
        when (status) {
            BatteryState.STATUS_UNKNOWN -> MoonBridge.LI_BATTERY_STATE_UNKNOWN
            BatteryState.STATUS_CHARGING -> MoonBridge.LI_BATTERY_STATE_CHARGING
            BatteryState.STATUS_DISCHARGING -> MoonBridge.LI_BATTERY_STATE_DISCHARGING
            BatteryState.STATUS_NOT_CHARGING -> MoonBridge.LI_BATTERY_STATE_NOT_CHARGING
            BatteryState.STATUS_FULL -> MoonBridge.LI_BATTERY_STATE_FULL
            else -> null
        }

    // The pad claimed a battery in its arrival: an external one, not the touchpad of a pad
    private fun claimsBattery(context: InputDeviceContext) =
        context.external && context.hasJoystickAxes

    // Another pad on the controller number of the context that claimed a battery and reported one:
    // its status is a BatteryState value, from 1; 0 is no report yet, and
    // BATTERY_STATUS_NOT_PRESENT is the report that none is present
    private fun sharesNumberWithBattery(context: InputDeviceContext): Boolean {
        fun isOtherOnItsNumber(other: InputDeviceContext) =
            other !== context &&
                other.assignedControllerNumber &&
                other.controllerNumber == context.controllerNumber

        var shared = false
        inputDeviceContexts.forEachValue {
            if (isOtherOnItsNumber(it) && claimsBattery(it) && it.lastReportedBatteryStatus > 0) {
                shared = true
            }
        }
        return shared
    }

    private fun sendControllerInputPacket(context: GenericControllerContext) {
        sendControllerInputPacket(context, SystemClock.uptimeMillis())
    }

    // [changed] is false for a key event that left what the pad sends as it was: the chord still
    // follows the event, and the PC gets no packet for it
    private fun sendControllerInputPacket(
        context: GenericControllerContext,
        eventTime: Long,
        changed: Boolean = true,
    ) {
        if (captured) {
            return
        }

        // Start and Select are held back from the PC on every pad while the chord is pending, and a
        // lone one for 60 ms on a pad that sends them as separate key events
        val chord =
            context.menuChord.update(context.inputMap, eventTime, true, context.holdsLonePress())
        scheduleMenuChordCheck(context)

        // Releasing a button the PC never saw changes nothing for it
        if (!chord.silent && changed) {
            transmitControllerInput(context)
        }

        if (chord.fired) {
            notifyMenuChord()
        } else {
            // A chord that ended early reaches the PC as a short press of what the user pressed
            val tap = context.chordTapButtons(chord)
            if (tap != 0) {
                sendChordTap(context, tap)
            }
        }
    }

    private fun scheduleMenuChordCheck(context: GenericControllerContext) {
        mainThreadHandler.removeCallbacks(context.menuChordCheck)

        val deadline = context.menuChord.deadline()
        if (deadline != MenuChordDetector.NO_DEADLINE) {
            mainThreadHandler.postDelayed(
                context.menuChordCheck,
                max(0L, deadline - SystemClock.uptimeMillis()),
            )
        }
    }

    // The chord can complete on the UI thread (the scheduled check) or on a USB driver thread
    private fun notifyMenuChord() {
        val listener = menuChordListener ?: return

        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener.onMenuChord()
        } else {
            mainThreadHandler.post { listener.onMenuChord() }
        }
    }

    private fun sendChordTap(context: GenericControllerContext, buttons: Int) {
        context.tapButtons = buttons
        transmitControllerInput(context)

        mainThreadHandler.postDelayed(
            {
                context.tapButtons = 0
                transmitControllerInput(context)
            },
            GUIDE_TAP_MS.toLong(),
        )
    }

    fun setMenuChordListener(listener: MenuChordListener?) {
        menuChordListener = listener
    }

    fun setChromeKeySink(sink: ChromeKeySink?) {
        chromeKeySink = sink
    }

    // BOREALIS: whether the USB driver holds a pad, which Android has no input device for (stream)
    fun hasUsbPad(): Boolean {
        return usbDeviceContexts.hasAny()
    }

    override fun setCaptured(captured: Boolean) {
        if (captured == this.captured) {
            return
        }

        this.captured = captured
        if (captured) {
            releaseAllInput()
        } else {
            captureEnd.ended(SystemClock.uptimeMillis())
        }
    }

    // Leaves every pad, and the PC, with no button held and no stick moved. Input can come from
    // the UI thread and from the USB driver threads, so this and the packet send share a lock: a
    // packet cannot land after the neutral ones.
    private fun releaseAllInput() {
        synchronized(inputLock) {
            // The default context is the on-screen controller and devices Android reports without
            // an id
            releaseContextInput(defaultContext)
            inputDeviceContexts.forEachValue { releaseContextInput(it) }
            usbDeviceContexts.forEachValue { releaseContextInput(it) }

            // One neutral packet per controller the PC has heard of
            for (number in 0 until MAX_GAMEPADS) {
                if ((controllersWithInput and (1 shl number)) != 0) {
                    conn.sendControllerInput(
                        number.toShort(),
                        getActiveControllerMask(),
                        0,
                        0,
                        0,
                        0,
                        0,
                        0,
                        0,
                    )
                }
            }
        }
    }

    // Mouse buttons held by a pad in mouse mode would stay down on the PC; of those, only the ones
    // in [only] go up. The lock is the packet send's, so no packet follows the release, and a
    // second release finds the buttons let go.
    private fun releaseMouseButtons(
        context: GenericControllerContext,
        only: Int = MOUSE_BUTTON_FLAGS,
    ) {
        synchronized(inputLock) {
            if (context.mouseEmulationActive) {
                val down = context.mouseEmulationLastInputMap and only
                if ((down and ControllerPacket.A_FLAG) != 0) {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
                }
                if ((down and ControllerPacket.B_FLAG) != 0) {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT)
                }
            }
            context.mouseEmulationLastInputMap = 0
        }
    }

    // A pad that leaves and the stop of the handler release the buttons and end the mouse mode in
    // the same lock section: a report still on its way from the USB driver's thread finds no mouse,
    // so no click goes down after the up. destroy() does not do it, because a changed device
    // destroys its old context and the new one carries the click and the mode over.
    private fun endMouse(
        context: GenericControllerContext,
        only: Int = MOUSE_BUTTON_FLAGS,
    ) {
        synchronized(inputLock) {
            releaseMouseButtons(context, only)
            context.mouseEmulationActive = false
        }
    }

    // A pad that leaves, or whose mouse mode goes off, lets go of the buttons its mouse path
    // pressed, unless another context still in mouse mode on its number holds them, and takes them
    // out of the last state of the pads that stay. That is the fused state of the number, so it
    // holds what this pad held too: left there, the click would hide the next press of those pads,
    // or go up a second time with them. The on-screen controller is fused in but is a gamepad, so
    // what it holds does not keep the click down: it goes up here, because its own release sends
    // no mouse event. The stop lets go of every pad's buttons, so it takes no such care.
    private fun endLeavingMouse(context: GenericControllerContext) {
        synchronized(inputLock) {
            var heldByOthers = 0
            forEachFusedWith(context) {
                if (it.mouseEmulationActive) {
                    heldByOthers = heldByOthers or it.sentInputMap()
                }
            }
            val released =
                if (context.mouseEmulationActive) {
                    context.mouseEmulationLastInputMap and heldByOthers.inv() and MOUSE_BUTTON_FLAGS
                } else {
                    0
                }
            forEachFusedWith(context) {
                it.mouseEmulationLastInputMap = it.mouseEmulationLastInputMap and released.inv()
            }
            // Only the default context is fused whatever its mode, so only it needs this
            if (context === defaultContext) {
                context.mouseEndedButtons = context.sentInputMap() and MOUSE_BUTTON_FLAGS
            }
            endMouse(context, released)
        }
    }

    // A loop over the pads of a list, on the snapshot that was current when it began, on any
    // thread: a pad that is added or leaves meanwhile does not change what the loop sees
    private inline fun <T : GenericControllerContext> ContextList<T>.forEachValue(
        action: (T) -> Unit
    ) {
        val contexts = snapshot
        var i = 0
        while (i < contexts.size) {
            deviceListStep?.run()
            // The snapshot is an Array<Any?> that only publish() writes, with values of type T
            @Suppress("UNCHECKED_CAST") val context = contexts[i] as T
            action(context)
            i++
        }
    }

    // The other contexts on the number of the context, whose buttons are fused into its state: the
    // pads in the same mouse mode, and the default context (the on-screen controller) whatever its
    // mode. Never the context itself, the default one included: what it holds is not held by
    // another. transmitControllerInputLocked picks its own, with the sender among them.
    private inline fun forEachFusedWith(
        context: GenericControllerContext,
        action: (GenericControllerContext) -> Unit,
    ) {
        inputDeviceContexts.forEachValue { if (isFusedWith(context, it)) action(it) }
        usbDeviceContexts.forEachValue { if (isFusedWith(context, it)) action(it) }
        if (
            defaultContext !== context &&
                defaultContext.controllerNumber == context.controllerNumber
        ) {
            action(defaultContext)
        }
    }

    private fun isFusedWith(context: GenericControllerContext, other: GenericControllerContext) =
        other !== context &&
            other.assignedControllerNumber &&
            other.controllerNumber == context.controllerNumber &&
            other.mouseEmulationActive == context.mouseEmulationActive

    private fun releaseContextInput(context: GenericControllerContext) {
        releaseMouseButtons(context)

        context.clearPacketState()
        context.leftStickMotion.reset()
        context.rightStickMotion.reset()
        context.menuChord.reset()
        context.quitCombo.reset()
        mainThreadHandler.removeCallbacks(context.menuChordCheck)

        if (context is InputDeviceContext) {
            val deviceContext: InputDeviceContext = context
            deviceContext.emulatingButtonFlags = 0
            deviceContext.pendingExit = false

            // A gyro that is still reporting would keep the virtual pad moving
            if (deviceContext.gyroListener != null) {
                conn.sendControllerMotionEvent(
                    deviceContext.controllerNumber.toByte(),
                    MoonBridge.LI_MOTION_TYPE_GYRO,
                    0f,
                    0f,
                    0f,
                )
            }

            // A finger on the touchpad would stay down on the PC
            if (deviceContext.touchpadXRange != null && deviceContext.touchpadYRange != null) {
                conn.sendControllerTouchEvent(
                    deviceContext.controllerNumber.toByte(),
                    MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
                    0,
                    0f,
                    0f,
                    0f,
                )
            }
        }
    }

    override fun setMouseEmulation(enabled: Boolean) {
        mouseEmulationEnabled = enabled

        // One notice for the switch, however many pads it reaches
        var notify = true
        inputDeviceContexts.forEachValue { notify = applyMouseEmulation(it, enabled, notify) }
        usbDeviceContexts.forEachValue { notify = applyMouseEmulation(it, enabled, notify) }
        // The default context is also the on-screen controller, so the switch never turns its mouse
        // on; it ends the one that the Start hold of a device-0 pad turned on
        if (!enabled) {
            applyMouseEmulation(defaultContext, false, notify)
        }
    }

    override fun setPointerSpeed(factor: Float) {
        pointerSpeedFactor = factor
    }

    // Whether any pad emulates the mouse, which is what the menu's Gamepad mouse row shows. The
    // pads are the ones setMouseEmulation turns off, the default context included.
    val isMouseEmulationOnAnyPad: Boolean
        get() {
            inputDeviceContexts.forEachValue {
                if (it.mouseEmulationActive) {
                    return true
                }
            }
            usbDeviceContexts.forEachValue {
                if (it.mouseEmulationActive) {
                    return true
                }
            }
            return defaultContext.mouseEmulationActive
        }

    // Returns whether the next change should still show the notice
    private fun applyMouseEmulation(
        context: GenericControllerContext,
        enabled: Boolean,
        notify: Boolean,
    ): Boolean {
        if (context.mouseEmulationActive == enabled) {
            return notify
        }

        context.setMouseEmulation(enabled, notify)
        return false
    }

    private fun transmitControllerInput(originalContext: GenericControllerContext) {
        // Checked inside the lock: once the capture has its neutral packets out, nothing follows
        // them
        synchronized(inputLock) {
            if (!captured) {
                transmitControllerInputLocked(originalContext)
            }
        }
    }

    // The packet of one controller number: the fusion of the contexts that hold it. There is one
    // for the handler, filled again for each packet, so that a packet allocates nothing.
    private class FusedPacket {
        @JvmField var inputMap = 0
        @JvmField var leftTrigger: Byte = 0
        @JvmField var rightTrigger: Byte = 0
        @JvmField var leftStickX: Short = 0
        @JvmField var leftStickY: Short = 0
        @JvmField var rightStickX: Short = 0
        @JvmField var rightStickY: Short = 0

        fun clear() {
            inputMap = 0
            leftTrigger = 0
            rightTrigger = 0
            leftStickX = 0
            leftStickY = 0
            rightStickX = 0
            rightStickY = 0
        }
    }

    // The caller holds inputLock
    private fun transmitControllerInputLocked(originalContext: GenericControllerContext) {
        assignControllerNumberIfNeeded(originalContext)
        if (!originalContext.assignedControllerNumber) {
            return
        }
        controllersWithInput =
            controllersWithInput or (1 shl originalContext.controllerNumber.toInt())
        originalContext.mouseEndedButtons =
            originalContext.mouseEndedButtons and originalContext.sentInputMap()

        // Take the context's controller number and fuse all inputs with the same number
        val controllerNumber = originalContext.controllerNumber
        val fused = fuseControllerInputs(originalContext, controllerNumber)

        if (originalContext.mouseEmulationActive) {
            sendMouseEmulation(originalContext, fused.inputMap)

            conn.sendControllerInput(
                controllerNumber,
                getActiveControllerMask(),
                0,
                0,
                0,
                0,
                0,
                0,
                0,
            )
        } else {
            conn.sendControllerInput(
                controllerNumber,
                getActiveControllerMask(),
                fused.inputMap,
                fused.leftTrigger,
                fused.rightTrigger,
                fused.leftStickX,
                fused.leftStickY,
                fused.rightStickX,
                fused.rightStickY,
            )
        }
    }

    // In order to properly handle controllers that are split into multiple devices,
    // we must aggregate all controllers with the same controller number into a single
    // device before we send it. The buttons are ORed; each trigger and each stick axis takes
    // the value of larger magnitude, the later device's on a tie.
    private fun fuseControllerInputs(
        originalContext: GenericControllerContext,
        controllerNumber: Short,
    ): FusedPacket {
        val fused = fusedPacket
        fused.clear()

        inputDeviceContexts.forEachValue { fuseIfOnNumber(it, controllerNumber, originalContext) }
        usbDeviceContexts.forEachValue { fuseIfOnNumber(it, controllerNumber, originalContext) }

        // The on-screen controller is held to the number alone: it has its number from the start,
        // and its buttons join the packet of a pad in mouse mode as well, but for the click it held
        // when its own mouse mode ended
        if (defaultContext.controllerNumber == controllerNumber) {
            fuse(
                defaultContext,
                if (originalContext.mouseEmulationActive) defaultContext.mouseEndedButtons else 0,
            )
        }
        return fused
    }

    // A pad joins the packet when it has a number, the number of the context that sends and its
    // mouse mode: a pad in mouse mode and one that is not make packets of their own
    private fun fuseIfOnNumber(
        context: GenericControllerContext,
        controllerNumber: Short,
        originalContext: GenericControllerContext,
    ) {
        if (
            context.assignedControllerNumber &&
                context.controllerNumber == controllerNumber &&
                context.mouseEmulationActive == originalContext.mouseEmulationActive
        ) {
            fuse(context)
        }
    }

    private fun fuse(context: GenericControllerContext, ignoredButtons: Int = 0) {
        val fused = fusedPacket
        fused.inputMap = fused.inputMap or (context.sentInputMap() and ignoredButtons.inv())
        fused.leftTrigger = maxByMagnitude(fused.leftTrigger, context.leftTrigger)
        fused.rightTrigger = maxByMagnitude(fused.rightTrigger, context.rightTrigger)
        fused.leftStickX = maxByMagnitude(fused.leftStickX, context.leftStickX)
        fused.leftStickY = maxByMagnitude(fused.leftStickY, context.leftStickY)
        fused.rightStickX = maxByMagnitude(fused.rightStickX, context.rightStickX)
        fused.rightStickY = maxByMagnitude(fused.rightStickY, context.rightStickY)
    }

    // A pad in mouse mode does not send its buttons as a gamepad: A and B are the left and right
    // mouse buttons and the D-pad scrolls. [inputMap] is what the pads on its number hold.
    private fun sendMouseEmulation(originalContext: GenericControllerContext, inputMap: Int) {
        val changedMask = inputMap xor originalContext.mouseEmulationLastInputMap

        originalContext.mouseEmulationLastInputMap = inputMap

        sendMouseButtons(changedMask, inputMap)
        sendDpadScroll(changedMask, inputMap)
    }

    private fun sendMouseButtons(changedMask: Int, inputMap: Int) {
        if ((changedMask and ControllerPacket.A_FLAG) != 0) {
            if ((inputMap and ControllerPacket.A_FLAG) != 0) {
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT)
            } else {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
            }
        }
        if ((changedMask and ControllerPacket.B_FLAG) != 0) {
            if ((inputMap and ControllerPacket.B_FLAG) != 0) {
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT)
            } else {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT)
            }
        }
    }

    // A direction scrolls one click when it goes down, and nothing when it goes up
    private fun sendDpadScroll(changedMask: Int, inputMap: Int) {
        if ((changedMask and ControllerPacket.UP_FLAG) != 0) {
            if ((inputMap and ControllerPacket.UP_FLAG) != 0) {
                conn.sendMouseScroll(1)
            }
        }
        if ((changedMask and ControllerPacket.DOWN_FLAG) != 0) {
            if ((inputMap and ControllerPacket.DOWN_FLAG) != 0) {
                conn.sendMouseScroll(-1)
            }
        }
        if ((changedMask and ControllerPacket.RIGHT_FLAG) != 0) {
            if ((inputMap and ControllerPacket.RIGHT_FLAG) != 0) {
                conn.sendMouseHScroll(1)
            }
        }
        if ((changedMask and ControllerPacket.LEFT_FLAG) != 0) {
            if ((inputMap and ControllerPacket.LEFT_FLAG) != 0) {
                conn.sendMouseHScroll(-1)
            }
        }
    }

    // Return a valid keycode, -2 to consume, or -1 to not consume the event
    // Device MAY BE NULL
    private fun handleRemapping(context: InputDeviceContext, event: KeyEvent): Int {
        // The first step that has an answer ends the remapping: the steps after it never see the
        // key, which keeps the flags of the pad that they would change as they are
        var keyCode = remapSpecialKey(context, event)
        if (keyCode == REMAP_NONE) {
            keyCode = remapByScanCode(context, event)
        }
        if (keyCode == REMAP_NONE) {
            keyCode = fixUpKeyCode(context, event)
        }
        return keyCode
    }

    // The keys that no scan code table decides: Back on a pad that ignores it, the Share button,
    // the clickpad of a Sony pad and the Mode button of an 8BitDo pad. REMAP_NONE for the others
    private fun remapSpecialKey(context: InputDeviceContext, event: KeyEvent): Int =
        when {
            // Don't capture the back button if configured
            context.ignoreBack && event.keyCode == KeyEvent.KEYCODE_BACK -> REMAP_IGNORE

            // If we know this gamepad has a share button and receive an unmapped
            // KEY_RECORD event, report that as a share button press.
            context.hasShare &&
                event.keyCode == KeyEvent.KEYCODE_UNKNOWN &&
                event.scanCode == KEY_RECORD -> KeyEvent.KEYCODE_MEDIA_RECORD

            isSonyClickpadSelect(context, event) -> KeyEvent.KEYCODE_BUTTON_1

            // Override mode button for 8BitDo controllers
            context.vendorId == VENDOR_8BITDO && event.scanCode == BTN_C ->
                KeyEvent.KEYCODE_BUTTON_MODE
            else -> REMAP_NONE
        }

    // The Shield's key layout files map the DualShock 4 clickpad button to
    // BUTTON_SELECT instead of something sane like BUTTON_1 as the standard AOSP
    // mapping does. If we get a button from a Sony device reported as BUTTON_SELECT
    // that matches the keycode used by hid-sony for the clickpad or it's from the
    // separate touchpad input device, remap it to BUTTON_1 to match the current AOSP
    // layout and trigger our touchpad button logic.
    private fun isSonyClickpadSelect(context: InputDeviceContext, event: KeyEvent): Boolean {
        if (context.vendorId != VENDOR_SONY || event.keyCode != KeyEvent.KEYCODE_BUTTON_SELECT) {
            return false
        }
        return event.scanCode == BTN_THUMBL || context.isDualShockStandaloneTouchpad
    }

    // The scan code tables of the pads whose key layout is wrong or missing, in the order they
    // apply: the first table that has an answer ends the search. REMAP_NONE when none has
    private fun remapByScanCode(context: InputDeviceContext, event: KeyEvent): Int {
        var keyCode = if (hasSwitchLayout(context)) switchButton(event.scanCode) else REMAP_NONE
        if (keyCode == REMAP_NONE && context.usesLinuxGamepadStandardFaceButtons) {
            keyCode = linuxFaceButton(event.scanCode)
        }
        if (keyCode == REMAP_NONE) {
            keyCode = remapQuirkyPad(context, event)
        }
        if (keyCode == REMAP_NONE) {
            keyCode = rawDpadButton(context, event)
        }
        return keyCode
    }

    // This mapping was adding in Android 10, then changed based on
    // kernel changes (adding hid-nintendo) in Android 11. If we're
    // on anything newer than Pie, just use the built-in mapping.
    private fun hasSwitchLayout(context: InputDeviceContext): Boolean {
        // The Switch Pro controller
        val switchPro =
            context.vendorId == VENDOR_NINTENDO &&
                context.productId == PRODUCT_SWITCH_PRO &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

        // The HORIPAD for Switch
        val horipad = context.vendorId == VENDOR_HORI && context.productId == PRODUCT_HORIPAD_SWITCH
        return switchPro || horipad
    }

    // The face buttons, the bumpers and the triggers, then the buttons in the middle
    private fun switchButton(scanCode: Int): Int =
        when (scanCode) {
            BTN_SOUTH -> KeyEvent.KEYCODE_BUTTON_A
            BTN_EAST -> KeyEvent.KEYCODE_BUTTON_B
            BTN_C -> KeyEvent.KEYCODE_BUTTON_X
            BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
            BTN_WEST -> KeyEvent.KEYCODE_BUTTON_L1
            BTN_Z -> KeyEvent.KEYCODE_BUTTON_R1
            BTN_TL -> KeyEvent.KEYCODE_BUTTON_L2
            BTN_TR -> KeyEvent.KEYCODE_BUTTON_R2
            else -> switchCenterButton(scanCode)
        }

    private fun switchCenterButton(scanCode: Int): Int =
        when (scanCode) {
            BTN_TL2 -> KeyEvent.KEYCODE_BUTTON_SELECT
            BTN_TR2 -> KeyEvent.KEYCODE_BUTTON_START
            BTN_SELECT -> KeyEvent.KEYCODE_BUTTON_THUMBL
            BTN_START -> KeyEvent.KEYCODE_BUTTON_THUMBR
            BTN_THUMBL -> KeyEvent.KEYCODE_BUTTON_MODE
            else -> REMAP_NONE
        }

    // Android's Generic.kl swaps BTN_NORTH and BTN_WEST
    private fun linuxFaceButton(scanCode: Int): Int =
        when (scanCode) {
            BTN_SOUTH -> KeyEvent.KEYCODE_BUTTON_A
            BTN_EAST -> KeyEvent.KEYCODE_BUTTON_B
            BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
            BTN_WEST -> KeyEvent.KEYCODE_BUTTON_X
            else -> REMAP_NONE
        }

    // At most one quirk applies to a pad, the first that fits, and a quirk whose table has no
    // answer ends the chain: the quirks after it are not tried
    private fun remapQuirkyPad(context: InputDeviceContext, event: KeyEvent): Int =
        when {
            context.isNonStandardDualShock4 -> dualShock4Button(event.scanCode)

            // If this is a Serval controller sending an unknown key code, it's probably
            // the start and select buttons
            context.isServal && event.keyCode == KeyEvent.KEYCODE_UNKNOWN ->
                servalButton(event.scanCode)
            context.isNonStandardXboxBtController -> xboxBluetoothButton(event)
            isAsusKunai(context) -> kunaiButton(event.scanCode)
            else -> REMAP_NONE
        }

    private fun dualShock4Button(scanCode: Int): Int =
        when (scanCode) {
            BTN_SOUTH -> KeyEvent.KEYCODE_BUTTON_X
            BTN_EAST -> KeyEvent.KEYCODE_BUTTON_A
            BTN_C -> KeyEvent.KEYCODE_BUTTON_B
            BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
            BTN_WEST -> KeyEvent.KEYCODE_BUTTON_L1
            BTN_Z -> KeyEvent.KEYCODE_BUTTON_R1
            /*
            **** Using analog triggers instead ****
            case 310:
                return KeyEvent.KEYCODE_BUTTON_L2;
            case 311:
                return KeyEvent.KEYCODE_BUTTON_R2;
            */
            BTN_TL2 -> KeyEvent.KEYCODE_BUTTON_SELECT
            BTN_TR2 -> KeyEvent.KEYCODE_BUTTON_START
            BTN_SELECT -> KeyEvent.KEYCODE_BUTTON_THUMBL
            BTN_START -> KeyEvent.KEYCODE_BUTTON_THUMBR
            BTN_MODE -> KeyEvent.KEYCODE_BUTTON_MODE
            else -> REMAP_CONSUME
        }

    private fun servalButton(scanCode: Int): Int =
        when (scanCode) {
            BTN_SELECT -> KeyEvent.KEYCODE_BUTTON_SELECT
            BTN_START -> KeyEvent.KEYCODE_BUTTON_START
            else -> REMAP_NONE
        }

    private fun xboxBluetoothButton(event: KeyEvent): Int {
        // The buttons that are not here are mapped correctly
        val keyCode =
            when (event.scanCode) {
                BTN_C -> KeyEvent.KEYCODE_BUTTON_X
                BTN_NORTH -> KeyEvent.KEYCODE_BUTTON_Y
                BTN_WEST -> KeyEvent.KEYCODE_BUTTON_L1
                BTN_Z -> KeyEvent.KEYCODE_BUTTON_R1
                BTN_TL -> KeyEvent.KEYCODE_BUTTON_SELECT
                BTN_TR -> KeyEvent.KEYCODE_BUTTON_START
                BTN_TL2 -> KeyEvent.KEYCODE_BUTTON_THUMBL
                BTN_TR2 -> KeyEvent.KEYCODE_BUTTON_THUMBR
                KEY_MENU -> KeyEvent.KEYCODE_BUTTON_MODE
                else -> REMAP_NONE
            }

        // The Xbox button is sent as MENU
        if (keyCode == REMAP_NONE && event.keyCode == KeyEvent.KEYCODE_MENU) {
            return KeyEvent.KEYCODE_BUTTON_MODE
        }
        return keyCode
    }

    private fun isAsusKunai(context: InputDeviceContext) =
        context.vendorId == VENDOR_ASUS && // ASUS
            (context.productId == PRODUCT_KUNAI_USB || // Kunai - USB
                context.productId == PRODUCT_KUNAI_BLUETOOTH) // Kunai - Bluetooth

    // ROG Kunai has special M1-M4 buttons that are accessible via the
    // joycon-style detachable controllers that we should map to Start
    // and Select.
    private fun kunaiButton(scanCode: Int): Int =
        when (scanCode) {
            KUNAI_START_1,
            KUNAI_START_2 -> KeyEvent.KEYCODE_BUTTON_START
            KUNAI_SELECT_1,
            KUNAI_SELECT_2 -> KeyEvent.KEYCODE_BUTTON_SELECT
            else -> REMAP_NONE
        }

    /* FIXME There's no good way to know for sure if xpad is bound
    to this device, so we won't use the name to validate if these
    scancodes should be mapped to DPAD

    context.isXboxController &&
    */
    private fun rawDpadButton(context: InputDeviceContext, event: KeyEvent): Int {
        if (
            context.hatXAxis == -1 &&
                context.hatYAxis == -1 &&
                event.keyCode == KeyEvent.KEYCODE_UNKNOWN
        ) {
            // If there's not a proper Xbox controller mapping, we'll translate the raw d-pad
            // scan codes into proper key codes
            return when (event.scanCode) {
                BTN_TRIGGER_HAPPY1 -> KeyEvent.KEYCODE_DPAD_LEFT
                BTN_TRIGGER_HAPPY2 -> KeyEvent.KEYCODE_DPAD_RIGHT
                BTN_TRIGGER_HAPPY3 -> KeyEvent.KEYCODE_DPAD_UP
                BTN_TRIGGER_HAPPY4 -> KeyEvent.KEYCODE_DPAD_DOWN
                else -> REMAP_NONE
            }
        }
        return REMAP_NONE
    }

    // Past here we can fixup the keycode and potentially trigger another special case so we need
    // to remember what keycode we're using
    private fun fixUpKeyCode(context: InputDeviceContext, event: KeyEvent): Int {
        // This is a hack for (at least) the "Tablet Remote" app
        // which sends BACK with META_ALT_ON instead of KEYCODE_BUTTON_B
        val keyCode = if (isSoftKeyboardBack(event)) KeyEvent.KEYCODE_BUTTON_B else event.keyCode

        return when {
            keyCode == KeyEvent.KEYCODE_BUTTON_START || keyCode == KeyEvent.KEYCODE_MENU -> {
                // Ensure that we never use back as start if we have a real start
                context.backIsStart = false
                keyCode
            }
            keyCode == KeyEvent.KEYCODE_BUTTON_SELECT -> {
                // Don't use mode as select if we have a select
                context.modeIsSelect = false
                keyCode
            }
            // Emulate the start button with back
            context.backIsStart && keyCode == KeyEvent.KEYCODE_BACK -> KeyEvent.KEYCODE_BUTTON_START
            // Emulate the select button with mode
            context.modeIsSelect && keyCode == KeyEvent.KEYCODE_BUTTON_MODE ->
                KeyEvent.KEYCODE_BUTTON_SELECT
            // Emulate the mode button with search
            context.searchIsMode && keyCode == KeyEvent.KEYCODE_SEARCH ->
                KeyEvent.KEYCODE_BUTTON_MODE
            else -> keyCode
        }
    }

    private fun isSoftKeyboardBack(event: KeyEvent) =
        event.keyCode == KeyEvent.KEYCODE_BACK &&
            !event.hasNoModifiers() &&
            (event.flags and KeyEvent.FLAG_SOFT_KEYBOARD) != 0

    private fun handleFlipFaceButtons(keyCode: Int): Int {
        return when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_BUTTON_B
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BUTTON_A
            KeyEvent.KEYCODE_BUTTON_X -> KeyEvent.KEYCODE_BUTTON_Y
            KeyEvent.KEYCODE_BUTTON_Y -> KeyEvent.KEYCODE_BUTTON_X
            else -> keyCode
        }
    }

    // What a key event can change of what a pad sends: its buttons and its two digital triggers
    private fun keyState(context: GenericControllerContext) =
        Triple(context.inputMap, context.leftTrigger, context.rightTrigger)

    private fun populateCachedVector(x: Float, y: Float): Vector2d {
        // Reinitialize our cached Vector2d object
        inputVector.initialize(x, y)
        return inputVector
    }

    // A value past 1 would wrap in the short and flip the stick to the other side
    private fun stickShort(value: Float): Short =
        (value.coerceIn(-1f, 1f) * STICK_MAX).toInt().toShort()

    // The same for a trigger, whose byte would wrap to a small value
    private fun triggerByte(value: Float): Byte =
        (value.coerceIn(0f, 1f) * TRIGGER_MAX).toInt().toByte()

    private fun handleDeadZone(stickVector: Vector2d, deadzoneRadius: Float) {
        if (stickVector.magnitude <= deadzoneRadius) {
            // Deadzone
            stickVector.initialize(0f, 0f)
        }

        // We're not normalizing here because we let the computer handle the deadzones.
        // Normalizing can make the deadzones larger than they should be after the computer also
        // evaluates the deadzone.
    }

    // LongParameterList stays because the only caller, handleMotionEvent, passes the eight axis
    // values as separate floats, and the class split reshapes the axis path (Sprint 18d backlog).
    @Suppress("LongParameterList")
    private fun handleAxisSet(
        context: InputDeviceContext,
        lsX: Float,
        lsY: Float,
        rsX: Float,
        rsY: Float,
        lt: Float,
        rt: Float,
        hatX: Float,
        hatY: Float,
    ) {
        if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
            val leftStickVector = populateCachedVector(lsX, lsY)

            handleDeadZone(leftStickVector, context.leftStickDeadzoneRadius)

            context.leftStickX = stickShort(leftStickVector.x)
            context.leftStickY = stickShort(-leftStickVector.y)
        }

        if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
            val rightStickVector = populateCachedVector(rsX, rsY)

            handleDeadZone(rightStickVector, context.rightStickDeadzoneRadius)

            context.rightStickX = stickShort(rightStickVector.x)
            context.rightStickY = stickShort(-rightStickVector.y)
        }

        if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
            setTriggerValues(context, lt, rt)
        }

        if (context.hatXAxis != -1 && context.hatYAxis != -1) {
            setHatButtons(context, hatX, hatY)
        }

        sendControllerInputPacket(context)
    }

    private fun setTriggerValues(context: InputDeviceContext, lt: Float, rt: Float) {
        var leftTriggerValue = lt
        var rightTriggerValue = rt

        // Android sends an initial 0 value for trigger axes even if the trigger
        // should be negative when idle. After the first touch, the axes will go back
        // to normal behavior, so ignore triggersIdleNegative for each trigger until
        // first touch.
        if (leftTriggerValue != 0f) {
            context.leftTriggerAxisUsed = true
        }
        if (rightTriggerValue != 0f) {
            context.rightTriggerAxisUsed = true
        }
        if (context.triggersIdleNegative) {
            if (context.leftTriggerAxisUsed) {
                leftTriggerValue = (leftTriggerValue + 1) / 2
            }
            if (context.rightTriggerAxisUsed) {
                rightTriggerValue = (rightTriggerValue + 1) / 2
            }
        }

        if (leftTriggerValue <= context.triggerDeadzone) {
            leftTriggerValue = 0f
        }
        if (rightTriggerValue <= context.triggerDeadzone) {
            rightTriggerValue = 0f
        }

        context.leftTrigger = triggerByte(leftTriggerValue)
        context.rightTrigger = triggerByte(rightTriggerValue)
    }

    private fun setHatButtons(context: InputDeviceContext, hatX: Float, hatY: Float) {
        context.inputMap =
            context.inputMap and (ControllerPacket.LEFT_FLAG or ControllerPacket.RIGHT_FLAG).inv()
        if (hatX < -HAT_THRESHOLD) {
            context.inputMap = context.inputMap or ControllerPacket.LEFT_FLAG
            context.hatXAxisUsed = true
        } else if (hatX > HAT_THRESHOLD) {
            context.inputMap = context.inputMap or ControllerPacket.RIGHT_FLAG
            context.hatXAxisUsed = true
        }

        context.inputMap =
            context.inputMap and (ControllerPacket.UP_FLAG or ControllerPacket.DOWN_FLAG).inv()
        if (hatY < -HAT_THRESHOLD) {
            context.inputMap = context.inputMap or ControllerPacket.UP_FLAG
            context.hatYAxisUsed = true
        } else if (hatY > HAT_THRESHOLD) {
            context.inputMap = context.inputMap or ControllerPacket.DOWN_FLAG
            context.hatYAxisUsed = true
        }
    }

    // Normalize the given raw float value into a 0.0-1.0f range; a range with no width puts every
    // value at 0, where the division would make it not a number
    private fun normalizeRawValueWithRange(value: Float, range: InputDevice.MotionRange): Float {
        var normalized = max(value, range.min)
        normalized = min(normalized, range.max)

        normalized -= range.min

        return if (range.range == 0f) 0f else normalized / range.range
    }

    private fun sendTouchpadEventForPointer(
        context: InputDeviceContext,
        event: MotionEvent,
        touchType: Byte,
        pointerIndex: Int,
    ): Boolean {
        val normalizedX =
            normalizeRawValueWithRange(
                event.getX(pointerIndex),
                checkNotNull(context.touchpadXRange),
            )
        val normalizedY =
            normalizeRawValueWithRange(
                event.getY(pointerIndex),
                checkNotNull(context.touchpadYRange),
            )
        val pressureRange = context.touchpadPressureRange
        val normalizedPressure =
            if (pressureRange != null) {
                normalizeRawValueWithRange(event.getPressure(pointerIndex), pressureRange)
            } else {
                0f
            }

        return conn.sendControllerTouchEvent(
            context.controllerNumber.toByte(),
            touchType,
            event.getPointerId(pointerIndex),
            normalizedX,
            normalizedY,
            normalizedPressure,
        ) != MoonBridge.LI_ERR_UNSUPPORTED
    }

    fun tryHandleTouchpadEvent(event: MotionEvent): Boolean {
        // Bail if this is not a touchpad or mouse event
        if (
            event.source != InputDevice.SOURCE_TOUCHPAD && event.source != InputDevice.SOURCE_MOUSE
        ) {
            return false
        }

        // Only get a context if one already exists. We want to ensure we don't report non-gamepads.
        val context = inputDeviceContexts.get(event.deviceId) ?: return false

        return when {
            // The touchpad of a pad the chrome owns reaches neither the controller nor the mouse
            captured -> true
            event.source == InputDevice.SOURCE_MOUSE -> handleMouseSourceEvent(context, event)
            else -> handleTouchpadSourceEvent(context, event)
        }
    }

    // When we're working with a mouse source instead of a touchpad, we're quite limited in
    // what useful input we can provide via the controller API. The ABS_X/ABS_Y values are
    // screen coordinates rather than touchpad coordinates. For now, we will just support
    // the clickpad button and nothing else.
    private fun handleMouseSourceEvent(context: InputDeviceContext, event: MotionEvent): Boolean {
        // Unlike the touchpad where down and up refer to individual touches on the touchpad,
        // down and up on a mouse indicates the state of the left mouse button.
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> setTouchpadButton(context, down = true)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> setTouchpadButton(context, down = false)
            else -> {}
        }

        return !prefConfig.gamepadTouchpadAsMouse
    }

    private fun handleTouchpadSourceEvent(context: InputDeviceContext, event: MotionEvent) =
        when (event.actionMasked) {
            MotionEvent.ACTION_BUTTON_PRESS -> handleClickpadButton(context, event, down = true)
            MotionEvent.ACTION_BUTTON_RELEASE -> handleClickpadButton(context, event, down = false)
            else -> sendTouchpadTouch(context, event)
        }

    // The primary button of a touchpad is the touchpad button of the pad
    private fun handleClickpadButton(
        context: InputDeviceContext,
        event: MotionEvent,
        down: Boolean,
    ): Boolean {
        if (event.actionButton != MotionEvent.BUTTON_PRIMARY) {
            return false
        }

        setTouchpadButton(context, down)
        // Report as unhandled event to trigger mouse handling
        return !prefConfig.gamepadTouchpadAsMouse
    }

    private fun setTouchpadButton(context: InputDeviceContext, down: Boolean) {
        setButtons(context, ControllerPacket.TOUCHPAD_FLAG, down)
        sendControllerInputPacket(context)
    }

    private fun sendTouchpadTouch(context: InputDeviceContext, event: MotionEvent): Boolean {
        // Bail if the user wants gamepad touchpads to control the mouse
        //
        // NB: We do this after processing ACTION_BUTTON_PRESS and ACTION_BUTTON_RELEASE
        // because we want to still send the touchpad button via the gamepad even when
        // configured to use the touchpad for mouse control.
        //
        // If we don't have X and Y ranges, we can't process this event either
        if (
            prefConfig.gamepadTouchpadAsMouse ||
                context.touchpadXRange == null ||
                context.touchpadYRange == null
        ) {
            return false
        }

        // Down and Up events impact the action index pointer
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN ->
                sendTouchpadEventForPointer(
                    context,
                    event,
                    MoonBridge.LI_TOUCH_EVENT_DOWN,
                    event.actionIndex,
                )
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP ->
                sendTouchpadEventForPointer(context, event, touchUpType(event), event.actionIndex)
            MotionEvent.ACTION_MOVE -> sendTouchpadMoves(context, event)
            MotionEvent.ACTION_CANCEL -> sendTouchpadCancelAll(context)
            // Another action is no touch: it is left to the system
            else -> false
        }
    }

    private fun touchUpType(event: MotionEvent): Byte =
        if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
            MoonBridge.LI_TOUCH_EVENT_CANCEL
        } else {
            MoonBridge.LI_TOUCH_EVENT_UP
        }

    // Move events may impact all active pointers
    private fun sendTouchpadMoves(context: InputDeviceContext, event: MotionEvent): Boolean {
        for (i in 0 until event.pointerCount) {
            if (!sendTouchpadEventForPointer(context, event, MoonBridge.LI_TOUCH_EVENT_MOVE, i)) {
                // Controller touch events are not supported by the host
                return false
            }
        }
        return true
    }

    // ACTION_CANCEL applies to *all* pointers in the gesture, so it is CANCEL_ALL rather than
    // CANCEL. For a single pointer cancellation, that's indicated via FLAG_CANCELED on a
    // ACTION_POINTER_UP.
    // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
    private fun sendTouchpadCancelAll(context: InputDeviceContext): Boolean =
        conn.sendControllerTouchEvent(
            context.controllerNumber.toByte(),
            MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL,
            0,
            0f,
            0f,
            0f,
        ) != MoonBridge.LI_ERR_UNSUPPORTED

    fun handleMotionEvent(event: MotionEvent): Boolean {
        val context = getContextForEvent(event) ?: return true

        var lsX = 0f
        var lsY = 0f
        var rsX = 0f
        var rsY = 0f
        var rt = 0f
        var lt = 0f
        var hatX = 0f
        var hatY = 0f

        // We purposefully ignore the historical values in the motion event as it makes
        // the controller feel sluggish for some users.

        if (context.leftStickXAxis != -1 && context.leftStickYAxis != -1) {
            lsX = event.getAxisValue(context.leftStickXAxis)
            lsY = event.getAxisValue(context.leftStickYAxis)
        }

        if (context.rightStickXAxis != -1 && context.rightStickYAxis != -1) {
            rsX = event.getAxisValue(context.rightStickXAxis)
            rsY = event.getAxisValue(context.rightStickYAxis)
        }

        if (context.leftTriggerAxis != -1 && context.rightTriggerAxis != -1) {
            lt = event.getAxisValue(context.leftTriggerAxis)
            rt = event.getAxisValue(context.rightTriggerAxis)
        }

        if (context.hatXAxis != -1 && context.hatYAxis != -1) {
            hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        }

        handleAxisSet(context, lsX, lsY, rsX, rsY, lt, rt, hatX, hatY)

        return true
    }

    // The move a stick makes over the time since the last tick; the motion keeps what is under a
    // pixel
    private fun emulatedMouseDelta(
        motion: PointerMotion,
        x: Short,
        y: Short,
        elapsedMs: Long,
        precision: Boolean,
    ): PixelDelta? {
        if (captured) {
            motion.reset()
            return null
        }
        return motion.step(
            x,
            y,
            elapsedMs,
            PointerSpeed(prefConfig.gamepadMouseSpeed, pointerSpeedFactor, precision),
        )
    }

    private fun sendEmulatedMouseMove(
        motion: PointerMotion,
        x: Short,
        y: Short,
        elapsedMs: Long,
        precision: Boolean,
    ) {
        val delta = emulatedMouseDelta(motion, x, y, elapsedMs, precision)
        if (delta != null && (delta.x != 0 || delta.y != 0)) {
            conn.sendMouseMove(delta.x.toShort(), (-delta.y).toShort())
        }
    }

    private fun sendEmulatedMouseScroll(
        motion: PointerMotion,
        x: Short,
        y: Short,
        elapsedMs: Long,
        precision: Boolean,
    ) {
        val delta = emulatedMouseDelta(motion, x, y, elapsedMs, precision) ?: return
        if (delta.y != 0) {
            conn.sendMouseHighResScroll(delta.y.toShort())
        }
        if (delta.x != 0) {
            conn.sendMouseHighResHScroll(delta.x.toShort())
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun hasDualAmplitudeControlledRumbleVibrators(vm: VibratorManager): Boolean {
        val vibratorIds = vm.vibratorIds

        // There must be exactly 2 vibrators on this device
        if (vibratorIds.size != 2) {
            return false
        }

        // Both vibrators must have amplitude control
        for (vid in vibratorIds) {
            if (!vm.getVibrator(vid).hasAmplitudeControl()) {
                return false
            }
        }

        return true
    }

    // The amplitude (0-255) for a motor value: its high byte, but never 0 for a motor that is not
    // zero, so a weak rumble is not lost and only a real zero cancels the vibration.
    private fun motorAmplitude(motor: Short): Int {
        if (motor.toInt() == 0) {
            return 0
        }
        val highByte = (motor.toInt() shr 8) and 0xFF
        return highByte.coerceAtLeast(1)
    }

    // This must only be called if hasDualAmplitudeControlledRumbleVibrators() is true!
    @RequiresApi(Build.VERSION_CODES.S)
    private fun rumbleDualVibrators(
        vm: VibratorManager,
        lowFreqMotor: Short,
        highFreqMotor: Short,
    ) {
        // Normalize motor values to 0-255 amplitudes for VibrationManager
        val highFreqAmplitude = motorAmplitude(highFreqMotor)
        val lowFreqAmplitude = motorAmplitude(lowFreqMotor)

        // If they're both zero, we can just call cancel().
        if (lowFreqAmplitude == 0 && highFreqAmplitude == 0) {
            vm.cancel()
            return
        }

        // There's no documentation that states that vibrators for FF_RUMBLE input devices will
        // always be enumerated in this order, but it seems consistent between Xbox Series X (USB),
        // PS3 (USB), and PS4 (USB+BT) controllers on Android 12 Beta 3.
        val vibratorIds = vm.vibratorIds
        val vibratorAmplitudes = intArrayOf(highFreqAmplitude, lowFreqAmplitude)

        val combo = CombinedVibration.startParallel()

        for (i in vibratorIds.indices) {
            // It's illegal to create a VibrationEffect with an amplitude of 0.
            // Simply excluding that vibrator from our ParallelCombination will turn it off.
            if (vibratorAmplitudes[i] != 0) {
                combo.addVibrator(
                    vibratorIds[i],
                    VibrationEffect.createOneShot(RUMBLE_DURATION_MS, vibratorAmplitudes[i]),
                )
            }
        }

        val vibrationAttributes = VibrationAttributes.Builder()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrationAttributes.setUsage(VibrationAttributes.USAGE_MEDIA)
        }

        vm.vibrate(combo.combine(), vibrationAttributes.build())
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun hasQuadAmplitudeControlledRumbleVibrators(vm: VibratorManager): Boolean {
        val vibratorIds = vm.vibratorIds

        // There must be exactly 4 vibrators on this device
        if (vibratorIds.size != QUAD_VIBRATOR_COUNT) {
            return false
        }

        // All vibrators must have amplitude control
        for (vid in vibratorIds) {
            if (!vm.getVibrator(vid).hasAmplitudeControl()) {
                return false
            }
        }

        return true
    }

    // This must only be called if hasQuadAmplitudeControlledRumbleVibrators() is true!
    @RequiresApi(Build.VERSION_CODES.S)
    private fun rumbleQuadVibrators(
        vm: VibratorManager,
        lowFreqMotor: Short,
        highFreqMotor: Short,
        leftTrigger: Short,
        rightTrigger: Short,
    ) {
        // Normalize motor values to 0-255 amplitudes for VibrationManager
        val highFreqAmplitude = motorAmplitude(highFreqMotor)
        val lowFreqAmplitude = motorAmplitude(lowFreqMotor)
        val leftTriggerAmplitude = motorAmplitude(leftTrigger)
        val rightTriggerAmplitude = motorAmplitude(rightTrigger)

        // If they're all zero, we can just call cancel().
        val motorsOff = lowFreqAmplitude == 0 && highFreqAmplitude == 0
        val triggersOff = leftTriggerAmplitude == 0 && rightTriggerAmplitude == 0
        if (motorsOff && triggersOff) {
            vm.cancel()
            return
        }

        // This is a guess based upon the behavior of FF_RUMBLE, but untested due to lack of Linux
        // support for trigger rumble!
        val vibratorIds = vm.vibratorIds
        val vibratorAmplitudes =
            intArrayOf(
                highFreqAmplitude,
                lowFreqAmplitude,
                leftTriggerAmplitude,
                rightTriggerAmplitude,
            )

        val combo = CombinedVibration.startParallel()

        for (i in vibratorIds.indices) {
            // It's illegal to create a VibrationEffect with an amplitude of 0.
            // Simply excluding that vibrator from our ParallelCombination will turn it off.
            if (vibratorAmplitudes[i] != 0) {
                combo.addVibrator(
                    vibratorIds[i],
                    VibrationEffect.createOneShot(RUMBLE_DURATION_MS, vibratorAmplitudes[i]),
                )
            }
        }

        val vibrationAttributes = VibrationAttributes.Builder()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrationAttributes.setUsage(VibrationAttributes.USAGE_MEDIA)
        }

        vm.vibrate(combo.combine(), vibrationAttributes.build())
    }

    // We cast the unsigned short value to a signed int before multiplying by the preferred
    // strength. The resulting value is capped at 65534 before we cast it back to a short so it
    // doesn't go above 100%. A motor that is not zero stays at 1 at least, so a weak rumble is not
    // scaled to nothing and cancelled; a strength of 0 still turns the vibration off.
    private fun scaledFallbackMotor(motor: Short, strength: Int): Short {
        val unsigned = motor.toInt() and UNSIGNED_SHORT_MASK
        val scaled = min((unsigned * strength) / PERCENT, Short.MAX_VALUE * 2)
        return if (unsigned != 0 && strength > 0) max(1, scaled).toShort() else scaled.toShort()
    }

    // Converted as is from the inherited Java; DEPRECATION stays for the AudioAttributes overloads
    // of Vibrator.vibrate, which Android before 13 needs (Sprint 18c backlog).
    @Suppress("DEPRECATION")
    private fun rumbleSingleVibrator(
        vibrator: Vibrator,
        lowFreqMotor: Short,
        highFreqMotor: Short,
    ) {
        // Since we can only use a single amplitude value, compute the desired amplitude
        // by taking 80% of the big motor and 33% of the small motor, then capping to 255.
        // NB: This value is now 0-255 as required by VibrationEffect.
        val lowFreqMotorMSB = (lowFreqMotor.toInt() shr 8) and 0xFF
        val highFreqMotorMSB = (highFreqMotor.toInt() shr 8) and 0xFF
        val weightedAmplitude =
            min(255, ((lowFreqMotorMSB * 0.80) + (highFreqMotorMSB * 0.33)).toInt())

        // The weighted amplitude can be 0 even though the inputs are not (ex: lowFreqMotor == 0 &&
        // highFreqMotor == 1). A motor that is not zero never drops to nothing: only a real zero
        // cancels.
        val simulatedAmplitude =
            if (lowFreqMotor.toInt() == 0 && highFreqMotor.toInt() == 0) {
                0
            } else {
                max(1, weightedAmplitude)
            }

        if (simulatedAmplitude == 0) {
            // This case is easy - just cancel the current effect and get out.
            vibrator.cancel()
            return
        }

        // Attempt to use amplitude-based control if we're on Oreo and the device
        // supports amplitude-based vibration control.
        if (vibrator.hasAmplitudeControl()) {
            val effect = VibrationEffect.createOneShot(RUMBLE_DURATION_MS, simulatedAmplitude)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val vibrationAttributes =
                    VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build()
                vibrator.vibrate(effect, vibrationAttributes)
            } else {
                val audioAttributes =
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()
                vibrator.vibrate(effect, audioAttributes)
            }
            return
        }

        // If we reach this point, we don't have amplitude controls available, so
        // we must emulate it by PWMing the vibration. Ick.
        val pwmPeriod = 20L
        val onTime = ((simulatedAmplitude / 255.0) * pwmPeriod).toLong()
        val offTime = pwmPeriod - onTime
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val vibrationAttributes =
                VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build()
            vibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, onTime, offTime), 0),
                vibrationAttributes,
            )
        } else {
            val audioAttributes =
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()
            vibrator.vibrate(longArrayOf(0, onTime, offTime), 0, audioAttributes)
        }
    }

    fun handleRumble(controllerNumber: Short, lowFreqMotor: Short, highFreqMotor: Short) {
        var foundMatchingDevice = false
        var vibrated = false

        if (stopped) {
            return
        }

        inputDeviceContexts.forEachValue { deviceContext ->
            // A pad that has sent no input has no controller number yet, and answers to none
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                foundMatchingDevice = true

                deviceContext.lowFreqMotor = lowFreqMotor
                deviceContext.highFreqMotor = highFreqMotor

                if (rumbleInputDevice(deviceContext)) {
                    vibrated = true
                }
            }
        }

        usbDeviceContexts.forEachValue { deviceContext ->
            // A pad that has sent no input has no controller number yet, and answers to none
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                vibrated = true
                foundMatchingDevice = true
                checkNotNull(deviceContext.device).rumble(lowFreqMotor, highFreqMotor)
            }
        }

        // We may decide to rumble the device for player 1
        if (controllerNumber.toInt() == 0) {
            rumbleDeviceInstead(lowFreqMotor, highFreqMotor, foundMatchingDevice, vibrated)
        }
    }

    // Rumbles a pad of Android's input devices with the best API it has, and answers whether it
    // had one: the motors of the context are the values to rumble
    private fun rumbleInputDevice(deviceContext: InputDeviceContext): Boolean {
        val contextVibratorManager = deviceContext.vibratorManager
        val contextVibrator = deviceContext.vibrator

        // The SHIELD service takes each motor as an unsigned value, like the fallback below
        val sceLowFreqMotor = deviceContext.lowFreqMotor.toInt() and 0xffff
        val sceHighFreqMotor = deviceContext.highFreqMotor.toInt() and 0xffff

        // Prefer the documented Android 12 rumble API which can handle dual vibrators on PS/Xbox
        // controllers
        return if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && contextVibratorManager != null
        ) {
            if (deviceContext.quadVibrators) {
                rumbleQuadVibrators(
                    contextVibratorManager,
                    deviceContext.lowFreqMotor,
                    deviceContext.highFreqMotor,
                    deviceContext.leftTriggerMotor,
                    deviceContext.rightTriggerMotor,
                )
            } else {
                rumbleDualVibrators(
                    contextVibratorManager,
                    deviceContext.lowFreqMotor,
                    deviceContext.highFreqMotor,
                )
            }
            true
        } else if (
            sceManager.rumble(deviceContext.inputDevice, sceLowFreqMotor, sceHighFreqMotor)
        ) {
            // On Shield devices, we can use their special API to rumble Shield controllers
            true
        } else if (contextVibrator != null) {
            // If all else fails, we have to try the old Vibrator API
            rumbleSingleVibrator(
                contextVibrator,
                deviceContext.lowFreqMotor,
                deviceContext.highFreqMotor,
            )
            true
        } else {
            false
        }
    }

    // The vibrator of the device stands in for the pads of player 1 in two cases: the on-screen
    // controls rumbled, or a pad answered and had no rumble
    private fun rumbleDeviceInstead(
        lowFreqMotor: Short,
        highFreqMotor: Short,
        foundMatchingDevice: Boolean,
        vibrated: Boolean,
    ) {
        // If we didn't find a matching device, it must be the on-screen
        // controls that triggered the rumble. Vibrate the device if
        // the user has requested that behavior.
        if (!foundMatchingDevice && vibratesForOnscreenController()) {
            rumbleSingleVibrator(deviceVibrator, lowFreqMotor, highFreqMotor)
        } else if (foundMatchingDevice && !vibrated && prefConfig.vibrateFallbackToDevice) {
            // We found a device to vibrate but it didn't have rumble support. The user
            // has requested us to vibrate the device in this case.

            val strength = prefConfig.vibrateFallbackToDeviceStrength
            rumbleSingleVibrator(
                deviceVibrator,
                scaledFallbackMotor(lowFreqMotor, strength),
                scaledFallbackMotor(highFreqMotor, strength),
            )
        }
    }

    private fun vibratesForOnscreenController() =
        prefConfig.onscreenController && !prefConfig.onlyL3R3 && prefConfig.vibrateOsc

    fun handleRumbleTriggers(controllerNumber: Short, leftTrigger: Short, rightTrigger: Short) {
        if (stopped) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            inputDeviceContexts.forEachValue { deviceContext ->
                if (
                    deviceContext.assignedControllerNumber &&
                        deviceContext.controllerNumber == controllerNumber
                ) {
                    deviceContext.leftTriggerMotor = leftTrigger
                    deviceContext.rightTriggerMotor = rightTrigger

                    if (deviceContext.quadVibrators) {
                        deviceContext.vibratorManager?.let { manager ->
                            rumbleQuadVibrators(
                                manager,
                                deviceContext.lowFreqMotor,
                                deviceContext.highFreqMotor,
                                deviceContext.leftTriggerMotor,
                                deviceContext.rightTriggerMotor,
                            )
                        }
                    }
                }
            }
        }

        usbDeviceContexts.forEachValue { deviceContext ->
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                checkNotNull(deviceContext.device).rumbleTriggers(leftTrigger, rightTrigger)
            }
        }
    }

    // Converted as is from the inherited Java; DEPRECATION stays for WindowManager.defaultDisplay,
    // which the device rotation is read from (Sprint 18c backlog).
    @Suppress("DEPRECATION")
    private fun createSensorListener(
        controllerNumber: Short,
        motionType: Byte,
        needsDeviceOrientationCorrection: Boolean,
    ): SensorEventListener {
        return object : SensorEventListener {
            // Nothing is equal to NaN, so the first reading is never taken for a repeat
            private val lastValues = FloatArray(3) { Float.NaN }

            // The values of the reading as the host takes them: the sensor's own, or turned with
            // the display for the sensors of the phone. It is kept to send a reading without
            // allocating one.
            private val reading = FloatArray(3)

            override fun onSensorChanged(sensorEvent: SensorEvent) {
                if (captured) {
                    return
                }

                if (!differsFromLast(sensorEvent.values)) {
                    return
                }

                if (needsDeviceOrientationCorrection) {
                    val deviceRotation = activityContext.windowManager.defaultDisplay.rotation
                    turnWithDisplay(sensorEvent.values, deviceRotation)
                } else {
                    setReading(sensorEvent.values[0], sensorEvent.values[1], sensorEvent.values[2])
                }

                if (motionType == MoonBridge.LI_MOTION_TYPE_GYRO) {
                    // Convert from rad/s to deg/s
                    conn.sendControllerMotionEvent(
                        controllerNumber.toByte(),
                        motionType,
                        reading[0] * RAD_TO_DEG,
                        reading[1] * RAD_TO_DEG,
                        reading[2] * RAD_TO_DEG,
                    )
                } else {
                    // Pass m/s^2 directly without conversion
                    conn.sendControllerMotionEvent(
                        controllerNumber.toByte(),
                        motionType,
                        reading[0],
                        reading[1],
                        reading[2],
                    )
                }
            }

            // Android will invoke our callback any time we get a new reading,
            // even if the values are the same as last time. Don't report a
            // duplicate set of values to save bandwidth. The values that differ replace the last
            // ones.
            private fun differsFromLast(values: FloatArray): Boolean {
                if (
                    values[0] == lastValues[0] &&
                        values[1] == lastValues[1] &&
                        values[2] == lastValues[2]
                ) {
                    return false
                }

                lastValues[0] = values[0]
                lastValues[1] = values[1]
                lastValues[2] = values[2]
                return true
            }

            // The sensors of the phone give their axes for the phone held upright. The host takes
            // the axes of a pad, so with the display turned two axes swap and the sign of one or
            // two changes.
            private fun turnWithDisplay(values: FloatArray, rotation: Int) {
                when (rotation) {
                    Surface.ROTATION_0 -> setReading(values[0], values[2], -values[1])
                    Surface.ROTATION_90 -> setReading(-values[1], values[2], -values[0])
                    Surface.ROTATION_180 -> setReading(-values[0], values[2], values[1])
                    Surface.ROTATION_270 -> setReading(values[1], values[2], values[0])
                    else -> setReading(values[0], values[1], values[2])
                }
            }

            private fun setReading(x: Float, y: Float, z: Float) {
                reading[0] = x
                reading[1] = y
                reading[2] = z
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                // Nothing to do on an accuracy change
            }
        }
    }

    fun handleSetMotionEventState(controllerNumber: Short, motionType: Byte, reportRateHz: Short) {
        if (stopped) {
            return
        }

        // The host sends the rate as an unsigned short. It is restricted to <= 200 Hz without the
        // HIGH_SAMPLING_RATE_SENSORS permission
        val rateHz =
            (reportRateHz.toInt() and UNSIGNED_SHORT_MASK)
                .coerceAtMost(MAX_SENSOR_RATE_HZ)
                .toShort()

        // One context of the controller number reports a motion type: the readings of several pads
        // would interleave on the one virtual pad of the host
        val source =
            when (motionType) {
                MoonBridge.LI_MOTION_TYPE_ACCEL ->
                    motionSource(controllerNumber, Sensor.TYPE_ACCELEROMETER)
                MoonBridge.LI_MOTION_TYPE_GYRO ->
                    motionSource(controllerNumber, Sensor.TYPE_GYROSCOPE)
                else -> null
            }

        inputDeviceContexts.forEachValue { deviceContext ->
            if (
                deviceContext.assignedControllerNumber &&
                    deviceContext.controllerNumber == controllerNumber
            ) {
                setMotionState(
                    deviceContext,
                    controllerNumber,
                    motionType,
                    rateHz,
                    deviceContext === source,
                )
            }
        }
    }

    // The request of the host for a motion type, as it reaches one pad of the controller number:
    // [reports] is whether the pad is the one that reports the type to the host
    private fun setMotionState(
        deviceContext: InputDeviceContext,
        controllerNumber: Short,
        motionType: Byte,
        rateHz: Short,
        reports: Boolean,
    ) {
        // Store the desired report rate even if we don't have sensors. In some cases,
        // input devices can be reconfigured at runtime which results in a change where
        // sensors disappear and reappear. By storing the desired report rate, we can
        // reapply the desired motion sensor configuration after they reappear.
        when (motionType) {
            MoonBridge.LI_MOTION_TYPE_ACCEL -> deviceContext.accelReportRateHz = rateHz
            MoonBridge.LI_MOTION_TYPE_GYRO -> deviceContext.gyroReportRateHz = rateHz
        }

        backgroundThreadHandler.removeCallbacks(deviceContext.enableSensorRunnable)

        val sm = deviceContext.sensorManager
        if (sm == null) {
            return
        }

        if (
            motionType == MoonBridge.LI_MOTION_TYPE_ACCEL ||
                motionType == MoonBridge.LI_MOTION_TYPE_GYRO
        ) {
            // A pad that does not report the type registers nothing: its rate here is 0
            val registeredRateHz = if (reports) rateHz.toInt() else 0
            replaceMotionListener(deviceContext, sm, controllerNumber, motionType, registeredRateHz)
        }
    }

    // The listener of the accelerometer or the gyroscope of a pad goes, and a new one comes if the
    // sensor exists and [rateHz] is not 0
    private fun replaceMotionListener(
        deviceContext: InputDeviceContext,
        sm: SensorManager,
        controllerNumber: Short,
        motionType: Byte,
        rateHz: Int,
    ) {
        val gyro = motionType == MoonBridge.LI_MOTION_TYPE_GYRO

        val oldListener = if (gyro) deviceContext.gyroListener else deviceContext.accelListener
        if (oldListener != null) {
            sm.unregisterListener(oldListener)
            if (gyro) {
                deviceContext.gyroListener = null
            } else {
                deviceContext.accelListener = null
            }
        }

        // Enable the sensor if requested
        val sensor =
            sm.getDefaultSensor(if (gyro) Sensor.TYPE_GYROSCOPE else Sensor.TYPE_ACCELEROMETER)
        if (rateHz != 0 && sensor != null) {
            val listener =
                createSensorListener(controllerNumber, motionType, sm === deviceSensorManager)
            if (gyro) {
                deviceContext.gyroListener = listener
            } else {
                deviceContext.accelListener = listener
            }
            sm.registerListener(listener, sensor, MICROSECONDS_PER_SECOND / rateHz)
        }
    }

    // The context that reports a sensor type of a controller number to the host, or null. A pad
    // with sensors of its own goes before one that borrows the phone's; pads that have different
    // sensors (the accelerometer on one device, the gyroscope on another) each report the type
    // they have.
    private fun motionSource(controllerNumber: Short, sensorType: Int): InputDeviceContext? {
        var borrowing: InputDeviceContext? = null
        inputDeviceContexts.forEachValue { context ->
            val sm = context.sensorManager
            if (
                context.assignedControllerNumber &&
                    context.controllerNumber == controllerNumber &&
                    sm?.getDefaultSensor(sensorType) != null
            ) {
                if (sm !== deviceSensorManager) {
                    return context
                }
                borrowing = borrowing ?: context
            }
        }
        return borrowing
    }

    fun handleSetControllerLED(controllerNumber: Short, r: Byte, g: Byte, b: Byte) {
        if (stopped) {
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            inputDeviceContexts.forEachValue { deviceContext ->
                // Ignore input devices without an RGB LED
                if (
                    deviceContext.assignedControllerNumber &&
                        deviceContext.controllerNumber == controllerNumber &&
                        deviceContext.hasRgbLed
                ) {
                    // Convert the RGB components into the integer value that LightState uses
                    deviceContext.ledArgbValue =
                        OPAQUE_ALPHA or
                            ((r.toInt() shl RED_SHIFT) and RED_MASK) or
                            ((g.toInt() shl GREEN_SHIFT) and GREEN_MASK) or
                            (b.toInt() and BLUE_MASK)

                    backgroundThreadHandler.removeCallbacks(deviceContext.setLedStateRunnable)
                    backgroundThreadHandler.post(deviceContext.setLedStateRunnable)
                }
            }
        }
    }

    // What a key event did to the pad, for handleButtonDown and handleButtonUp: it changed the
    // buttons, it is a duplicate of an axis that the pad reports (the hat, an analog trigger), or
    // it
    // is none of the buttons the handler knows
    private enum class KeyStep {
        APPLIED,
        SUPPRESSED,
        UNHANDLED,
    }

    fun handleButtonUp(event: KeyEvent): Boolean {
        val context = getContextForEvent(event) ?: return true
        val stateBefore = keyState(context)

        val keyCode = buttonKeyCode(context, event)
        if (keyCode < 0) {
            return (keyCode == REMAP_CONSUME)
        }

        waitBeforeRelease(event)

        val step = releaseKey(context, event, keyCode)
        if (step == KeyStep.APPLIED) {
            endEmulatedSelect(context)

            // Check if we're emulating the special button
            val special = GuideChord.onButtonUp(context.inputMap, context.emulatingButtonFlags)
            context.inputMap = special.inputMap
            context.emulatingButtonFlags = special.emulatingFlags

            endEmulatedClickpad(context)

            sendControllerInputPacket(context, event.eventTime, keyState(context) != stateBefore)

            if (context.pendingExit && context.inputMap == 0) {
                // All buttons from the quit combo are lifted. Finish the activity now.
                activityContext.finish()
            }
        }

        // A suppressed key is taken and sends nothing; a key that is none of the buttons goes on to
        // the system
        return step != KeyStep.UNHANDLED
    }

    fun handleButtonDown(event: KeyEvent): Boolean {
        val context = getContextForEvent(event) ?: return true
        val stateBefore = keyState(context)

        // A key that went down while the chrome had the input does nothing until it is let go
        val keyCode =
            if (captureEnd.began(event.downTime)) REMAP_CONSUME else buttonKeyCode(context, event)
        if (keyCode < 0) {
            return (keyCode == REMAP_CONSUME)
        }

        val step = pressKey(context, event, keyCode)
        if (step == KeyStep.APPLIED) {
            // Start+Back+LB+RB is the quit combo
            if (
                context.inputMap ==
                    (ControllerPacket.BACK_FLAG or
                        ControllerPacket.PLAY_FLAG or
                        ControllerPacket.LB_FLAG or
                        ControllerPacket.RB_FLAG)
            ) {
                // Wait for the combo to lift and then finish the activity
                context.pendingExit = true
            }

            emulateSelectOrClickpad(context, event)

            // If there is a physical select button, we'll use Start+Select as the special button
            // combo otherwise we'll use Start+RB.
            val special =
                GuideChord.onButtonDown(
                    ButtonState(context.inputMap, context.emulatingButtonFlags),
                    context.hasSelect,
                    context.hasMode,
                    event.eventTime,
                    context.lastRbUpTime,
                )
            context.inputMap = special.inputMap
            context.emulatingButtonFlags = special.emulatingFlags

            // A repeat sends nothing when it changes nothing. The platform also sends events that
            // claim to be repeats but come from different devices: each device has its own context,
            // so its first event changes that context.
            sendControllerInputPacket(context, event.eventTime, keyState(context) != stateBefore)
        }

        // A suppressed key is taken and sends nothing; a key that is none of the buttons goes on to
        // the system
        return step != KeyStep.UNHANDLED
    }

    // The key code of an event once the remapping tables and the swap of the face buttons have had
    // it, or a negative REMAP_ value when the event is not a button of the pad
    private fun buttonKeyCode(context: InputDeviceContext, event: KeyEvent): Int {
        val keyCode = handleRemapping(context, event)
        if (keyCode >= 0 && prefConfig.flipFaceButtons) {
            return handleFlipFaceButtons(keyCode)
        }
        return keyCode
    }

    // If the button hasn't been down long enough, sleep for a bit before sending the up event.
    // This allows "instant" button presses (like OUYA's virtual menu button) to work. This path
    // should not be triggered during normal usage.
    private fun waitBeforeRelease(event: KeyEvent) {
        val waitMs = waitBeforeReleaseMs(event.eventTime - event.downTime)
        if (waitMs > 0) {
            // Since our sleep time is so short (<= 25 ms), it shouldn't cause a problem doing this
            // in the UI thread.
            try {
                sleeper(waitMs)
            } catch (e: InterruptedException) {
                BorealisLog.log(
                    LogLevel.DEBUG,
                    LogTag.INPUT,
                    "Interrupted while waiting before a button release",
                    throwable = e,
                )

                // InterruptedException clears the thread's interrupt status. Since we can't
                // handle that here, we will re-interrupt the thread to set the interrupt
                // status back to true.
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun pressKey(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2 -> setDigitalTrigger(context, keyCode, 0xFF.toByte())
            KeyEvent.KEYCODE_UNKNOWN -> setPaddle(context, event.scanCode, down = true)
            else -> pressButton(context, event, keyCode)
        }

    private fun releaseKey(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2 -> setDigitalTrigger(context, keyCode, 0)
            KeyEvent.KEYCODE_UNKNOWN -> setPaddle(context, event.scanCode, down = false)
            else -> releaseButton(context, event, keyCode)
        }

    private fun pressButton(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep {
        val flag = buttonFlag(keyCode)
        if (flag == 0) {
            return KeyStep.UNHANDLED
        }
        if (hatReports(context, keyCode)) {
            // Suppress this duplicate event if we have a hat
            return KeyStep.SUPPRESSED
        }

        notePress(context, event, keyCode)
        setButtons(context, flag, down = true)
        return KeyStep.APPLIED
    }

    private fun releaseButton(context: InputDeviceContext, event: KeyEvent, keyCode: Int): KeyStep {
        val flag = buttonFlag(keyCode)
        if (flag == 0) {
            return KeyStep.UNHANDLED
        }
        if (hatReports(context, keyCode)) {
            // Suppress this duplicate event if we have a hat
            return KeyStep.SUPPRESSED
        }

        if (startUpTogglesMouse(context, event, keyCode)) {
            context.toggleMouseEmulation()
        }
        setButtons(context, flag, down = false)
        noteBumperUp(context, event, keyCode)
        return KeyStep.APPLIED
    }

    private fun setButtons(context: InputDeviceContext, flags: Int, down: Boolean) {
        context.inputMap = if (down) context.inputMap or flags else context.inputMap and flags.inv()
    }

    // Paddles aren't mapped in any of the Android key layout files, so we need to handle the evdev
    // key codes directly. Another scan code is no paddle: it is ignored and the event goes on.
    private fun setPaddle(context: InputDeviceContext, scanCode: Int, down: Boolean): KeyStep {
        if (!context.hasPaddles) {
            return KeyStep.UNHANDLED
        }

        setButtons(context, paddleFlag(scanCode), down)
        return KeyStep.APPLIED
    }

    private fun setDigitalTrigger(context: InputDeviceContext, keyCode: Int, value: Byte): KeyStep {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) {
            if (context.leftTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return KeyStep.SUPPRESSED
            }
            context.leftTrigger = value
        } else {
            if (context.rightTriggerAxisUsed) {
                // Suppress this digital event if an analog trigger is active
                return KeyStep.SUPPRESSED
            }
            context.rightTrigger = value
        }
        return KeyStep.APPLIED
    }

    // What a key down tells the context about the pad: it has a Mode or a Select button, and when
    // Start went down
    private fun notePress(context: InputDeviceContext, event: KeyEvent, keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_MODE -> context.hasMode = true
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_MENU -> {
                if (event.repeatCount == 0) {
                    context.startDownTime = event.eventTime
                }
            }
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BUTTON_SELECT -> context.hasSelect = true
        }
    }

    private fun noteBumperUp(context: InputDeviceContext, event: KeyEvent, keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1 -> context.lastLbUpTime = event.eventTime
            KeyEvent.KEYCODE_BUTTON_R1 -> context.lastRbUpTime = event.eventTime
        }
    }

    // A Start let go after a long hold turns the gamepad mouse on or off, when the setting is on,
    // unless the chrome has the input, the quit combo is armed or the menu chord holds that Start
    private fun startUpTogglesMouse(
        context: InputDeviceContext,
        event: KeyEvent,
        keyCode: Int,
    ): Boolean =
        (keyCode == KeyEvent.KEYCODE_BUTTON_START || keyCode == KeyEvent.KEYCODE_MENU) &&
            startHeldLongEnough(context, event) &&
            mouseEmulationMayToggle(context)

    // Sometimes we'll get a spurious key up event on controller disconnect. Make sure it's real by
    // checking that the key is actually down before taking any action.
    private fun startHeldLongEnough(context: InputDeviceContext, event: KeyEvent): Boolean =
        (context.inputMap and ControllerPacket.PLAY_FLAG) != 0 &&
            event.eventTime - context.startDownTime > START_DOWN_TIME_MOUSE_MODE_MS

    private fun mouseEmulationMayToggle(context: InputDeviceContext): Boolean =
        prefConfig.mouseEmulation &&
            !captured &&
            !context.pendingExit &&
            !context.menuChord.claims(ControllerPacket.PLAY_FLAG)

    // Start+LB acts like select for controllers with one button, and Select+LB acts like the
    // clickpad when we're faking a PS4 controller for motion support
    private fun emulateSelectOrClickpad(context: InputDeviceContext, event: KeyEvent) {
        if (!context.hasSelect) {
            if (withLeftBumper(context, ControllerPacket.PLAY_FLAG, event.eventTime)) {
                context.inputMap =
                    context.inputMap and
                        (ControllerPacket.PLAY_FLAG or ControllerPacket.LB_FLAG).inv()
                context.inputMap = context.inputMap or ControllerPacket.BACK_FLAG

                context.emulatingButtonFlags = context.emulatingButtonFlags or EMULATING_SELECT
            }
        } else if (context.needsClickpadEmulation) {
            if (withLeftBumper(context, ControllerPacket.BACK_FLAG, event.eventTime)) {
                context.inputMap =
                    context.inputMap and
                        (ControllerPacket.BACK_FLAG or ControllerPacket.LB_FLAG).inv()
                context.inputMap = context.inputMap or ControllerPacket.TOUCHPAD_FLAG

                context.emulatingButtonFlags = context.emulatingButtonFlags or EMULATING_TOUCHPAD
            }
        }
    }

    // [button] held with the left bumper, or alone just after the bumper was let go
    private fun withLeftBumper(context: InputDeviceContext, button: Int, eventTime: Long): Boolean =
        context.inputMap == (button or ControllerPacket.LB_FLAG) ||
            (context.inputMap == button &&
                eventTime - context.lastLbUpTime <= MAXIMUM_BUMPER_UP_DELAY_MS)

    // Check if we're emulating the select button
    private fun endEmulatedSelect(context: InputDeviceContext) {
        if ((context.emulatingButtonFlags and EMULATING_SELECT) != 0) {
            // If either start or LB is up, select comes up too
            if (
                (context.inputMap and ControllerPacket.PLAY_FLAG) == 0 ||
                    (context.inputMap and ControllerPacket.LB_FLAG) == 0
            ) {
                context.inputMap = context.inputMap and ControllerPacket.BACK_FLAG.inv()

                context.emulatingButtonFlags =
                    context.emulatingButtonFlags and EMULATING_SELECT.inv()
            }
        }
    }

    // Check if we're emulating the touchpad button
    private fun endEmulatedClickpad(context: InputDeviceContext) {
        if ((context.emulatingButtonFlags and EMULATING_TOUCHPAD) != 0) {
            // If either select or LB is up, touchpad comes up too
            if (
                (context.inputMap and ControllerPacket.BACK_FLAG) == 0 ||
                    (context.inputMap and ControllerPacket.LB_FLAG) == 0
            ) {
                context.inputMap = context.inputMap and ControllerPacket.TOUCHPAD_FLAG.inv()

                context.emulatingButtonFlags =
                    context.emulatingButtonFlags and EMULATING_TOUCHPAD.inv()
            }
        }
    }

    // The buttons of a key code that is one button or two D-pad directions, 0 for the other keys:
    // the face buttons, the bumpers and the stick clicks here, the buttons in the middle of the pad
    // and the D-pad in the next two
    private fun buttonFlag(keyCode: Int): Int =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_B -> ControllerPacket.B_FLAG
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BUTTON_A -> ControllerPacket.A_FLAG
            KeyEvent.KEYCODE_BUTTON_X -> ControllerPacket.X_FLAG
            KeyEvent.KEYCODE_BUTTON_Y -> ControllerPacket.Y_FLAG
            KeyEvent.KEYCODE_BUTTON_L1 -> ControllerPacket.LB_FLAG
            KeyEvent.KEYCODE_BUTTON_R1 -> ControllerPacket.RB_FLAG
            KeyEvent.KEYCODE_BUTTON_THUMBL -> ControllerPacket.LS_CLK_FLAG
            KeyEvent.KEYCODE_BUTTON_THUMBR -> ControllerPacket.RS_CLK_FLAG
            else -> centerButtonFlag(keyCode)
        }

    private fun centerButtonFlag(keyCode: Int): Int =
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_MODE -> ControllerPacket.SPECIAL_BUTTON_FLAG
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_MENU -> ControllerPacket.PLAY_FLAG
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BUTTON_SELECT -> ControllerPacket.BACK_FLAG
            // Xbox Series X Share button
            KeyEvent.KEYCODE_MEDIA_RECORD -> ControllerPacket.MISC_FLAG
            // PS4/PS5 touchpad button (prior to 4.10)
            KeyEvent.KEYCODE_BUTTON_1 -> ControllerPacket.TOUCHPAD_FLAG
            else -> dpadFlag(keyCode)
        }

    private fun dpadFlag(keyCode: Int): Int =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> ControllerPacket.LEFT_FLAG
            KeyEvent.KEYCODE_DPAD_RIGHT -> ControllerPacket.RIGHT_FLAG
            KeyEvent.KEYCODE_DPAD_UP -> ControllerPacket.UP_FLAG
            KeyEvent.KEYCODE_DPAD_DOWN -> ControllerPacket.DOWN_FLAG
            KeyEvent.KEYCODE_DPAD_UP_LEFT -> ControllerPacket.UP_FLAG or ControllerPacket.LEFT_FLAG
            KeyEvent.KEYCODE_DPAD_UP_RIGHT ->
                ControllerPacket.UP_FLAG or ControllerPacket.RIGHT_FLAG
            KeyEvent.KEYCODE_DPAD_DOWN_LEFT ->
                ControllerPacket.DOWN_FLAG or ControllerPacket.LEFT_FLAG
            KeyEvent.KEYCODE_DPAD_DOWN_RIGHT ->
                ControllerPacket.DOWN_FLAG or ControllerPacket.RIGHT_FLAG
            else -> 0
        }

    // Whether the hat of the pad already reports the direction of a D-pad key: the key is a
    // duplicate of it
    private fun hatReports(context: InputDeviceContext, keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> context.hatXAxisUsed
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN -> context.hatYAxisUsed
            KeyEvent.KEYCODE_DPAD_UP_LEFT,
            KeyEvent.KEYCODE_DPAD_UP_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
            KeyEvent.KEYCODE_DPAD_DOWN_RIGHT -> context.hatXAxisUsed && context.hatYAxisUsed
            else -> false
        }

    private fun paddleFlag(scanCode: Int): Int =
        when (scanCode) {
            BTN_TRIGGER_HAPPY5 -> ControllerPacket.PADDLE1_FLAG
            BTN_TRIGGER_HAPPY6 -> ControllerPacket.PADDLE2_FLAG
            BTN_TRIGGER_HAPPY7 -> ControllerPacket.PADDLE3_FLAG
            BTN_TRIGGER_HAPPY8 -> ControllerPacket.PADDLE4_FLAG
            else -> 0
        }

    // Converted as is from the inherited Java; LongParameterList stays because the on-screen
    // controller calls this method with this signature (Sprint 18c backlog).
    @Suppress("LongParameterList")
    fun reportOscState(
        buttonFlags: Int,
        leftStickX: Short,
        leftStickY: Short,
        rightStickX: Short,
        rightStickY: Short,
        leftTrigger: Byte,
        rightTrigger: Byte,
    ) {
        if (captured) {
            return
        }

        defaultContext.leftStickX = leftStickX
        defaultContext.leftStickY = leftStickY

        defaultContext.rightStickX = rightStickX
        defaultContext.rightStickY = rightStickY

        defaultContext.leftTrigger = leftTrigger
        defaultContext.rightTrigger = rightTrigger

        defaultContext.inputMap = buttonFlags

        sendControllerInputPacket(defaultContext)
    }

    override fun reportControllerState(
        controllerId: Int,
        buttonFlags: Int,
        leftStickX: Float,
        leftStickY: Float,
        rightStickX: Float,
        rightStickY: Float,
        leftTrigger: Float,
        rightTrigger: Float,
    ) {
        val context: GenericControllerContext = usbDeviceContexts.find(controllerId) ?: return

        context.chromeInput.report(buttonFlags, leftStickX, leftStickY)
        val filteredButtonFlags = context.heldSinceCapture.filter(buttonFlags, captured)
        if (
            context.startHold.update(filteredButtonFlags, SystemClock.uptimeMillis()) &&
                !captured &&
                startTogglesMouseEmulation(context)
        ) {
            // The USB driver reports from a thread without a looper, and the toggle shows a notice
            if (Looper.myLooper() == Looper.getMainLooper()) {
                context.toggleMouseEmulation()
            } else {
                mainThreadHandler.post { context.toggleMouseEmulation() }
            }
        }
        // While captured the filtered flags are 0, so this only clears an armed combo; the
        // !captured guard keeps a finish from racing setCaptured
        if (context.quitCombo.update(filteredButtonFlags) && !captured) {
            mainThreadHandler.post { activityContext.finish() }
        }
        if (captured) {
            return
        }

        val leftStickVector = populateCachedVector(leftStickX, leftStickY)

        handleDeadZone(leftStickVector, context.leftStickDeadzoneRadius)

        context.leftStickX = stickShort(leftStickVector.x)
        context.leftStickY = stickShort(-leftStickVector.y)

        val rightStickVector = populateCachedVector(rightStickX, rightStickY)

        handleDeadZone(rightStickVector, context.rightStickDeadzoneRadius)

        context.rightStickX = stickShort(rightStickVector.x)
        context.rightStickY = stickShort(-rightStickVector.y)

        val leftTriggerValue = if (leftTrigger <= context.triggerDeadzone) 0f else leftTrigger
        val rightTriggerValue = if (rightTrigger <= context.triggerDeadzone) 0f else rightTrigger

        context.leftTrigger = triggerByte(leftTriggerValue)
        context.rightTrigger = triggerByte(rightTriggerValue)

        context.inputMap = filteredButtonFlags

        sendControllerInputPacket(context)
    }

    // A long Start hold toggles the gamepad mouse when the setting is on, unless that Start belongs
    // to the menu chord or to the quit combo
    private fun startTogglesMouseEmulation(context: GenericControllerContext): Boolean =
        prefConfig.mouseEmulation &&
            !context.menuChord.claims(ControllerPacket.PLAY_FLAG) &&
            !context.quitCombo.pending()

    override fun deviceRemoved(controller: AbstractController) {
        val context = usbDeviceContexts.find(controller.controllerId)
        if (context != null) {
            LimeLog.info("Removed controller: ${controller.controllerId}")
            endLeavingMouse(context)
            releaseControllerNumber(context)
            context.destroy()
            synchronized(inputLock) { usbDeviceContexts.remove(controller.controllerId) }
        }
    }

    override fun deviceAdded(controller: AbstractController) {
        if (stopped) {
            return
        }

        val context = createUsbDeviceContextForDevice(controller)
        if (mouseEmulationEnabled) {
            context.setMouseEmulation(true, false)
        }
        synchronized(inputLock) { usbDeviceContexts.put(controller.controllerId, context) }
    }

    // The pads of one kind by id. A SparseArray is safe only on the thread that writes it: a remove
    // leaves a gc() that moves the entries in place at the next size() or valueAt(), so a thread
    // that reads meanwhile skips a pad or finds a hole. The writers use the SparseArray itself
    // (put, remove, and get by id on the main thread), one at a time. Only put and delete publish a
    // snapshot, an array that nothing changes again, and every other read goes through it, with
    // no lock and no allocation. The other mutators of SparseArray (append, clear, removeAt,
    // setValueAt) do not publish: they must not be used on it.
    private class ContextList<T : GenericControllerContext> : SparseArray<T>() {
        @Volatile
        var snapshot: Array<Any?> = arrayOfNulls(0)
            private set

        override fun put(key: Int, value: T) {
            super.put(key, value)
            publish()
        }

        // remove(key) is the alias of delete(key)
        override fun delete(key: Int) {
            super.delete(key)
            publish()
        }

        private fun publish() {
            snapshot = Array<Any?>(size) { valueAt(it) }
        }

        // The pad with the id, which is its key, for the threads that do not write
        fun find(id: Int): T? {
            for (candidate in snapshot) {
                // The snapshot is an Array<Any?> that only publish() writes, with values of type T
                @Suppress("UNCHECKED_CAST") val context = candidate as T
                if (context.id == id) {
                    return context
                }
            }
            return null
        }

        fun hasAny() = snapshot.isNotEmpty()
    }

    private open inner class GenericControllerContext {
        @JvmField var id = 0
        @JvmField var external = false

        @JvmField var vendorId = 0
        @JvmField var productId = 0

        @JvmField var leftStickDeadzoneRadius = 0f
        @JvmField var rightStickDeadzoneRadius = 0f
        @JvmField var triggerDeadzone = 0f

        @JvmField var assignedControllerNumber = false
        @JvmField var reservedControllerNumber = false

        // All the numbers were taken when the pad asked: it has none and the log said so
        @JvmField var refusedControllerNumber = false
        @JvmField var controllerNumber: Short = 0

        @JvmField var inputMap = 0
        @JvmField var leftTrigger: Byte = 0x00
        @JvmField var rightTrigger: Byte = 0x00
        @JvmField var rightStickX: Short = 0x0000
        @JvmField var rightStickY: Short = 0x0000
        @JvmField var leftStickX: Short = 0x0000
        @JvmField var leftStickY: Short = 0x0000

        @JvmField var mouseEmulationActive = false
        @Volatile @JvmField var mouseEmulationLastInputMap = 0

        // The mouse buttons the default context held when its mouse mode ended: a gamepad button
        // from then on, it does not hold the click of the pads in mouse mode until it lets go
        @JvmField var mouseEndedButtons = 0
        @JvmField val mouseEmulationReportPeriod = 16
        @JvmField var mouseEmulationLastTick = 0L

        // One per stick, whether it moves the pointer or scrolls
        @JvmField val leftStickMotion = PointerMotion()
        @JvmField val rightStickMotion = PointerMotion()

        @JvmField
        val mouseEmulationRunnable: Runnable =
            object : Runnable {
                override fun run() {
                    if (!mouseEmulationActive) {
                        return
                    }

                    val now = SystemClock.uptimeMillis()
                    val elapsedMs = now - mouseEmulationLastTick
                    mouseEmulationLastTick = now

                    // RB held slows the move; the buttons of a pad in mouse mode are not sent to
                    // the PC
                    val precision = (mouseEmulationLastInputMap and ControllerPacket.RB_FLAG) != 0

                    sendEmulatedMouseFromSticks(elapsedMs, precision)

                    // Requeue the callback
                    mainThreadHandler.postDelayed(this, mouseEmulationReportPeriod.toLong())
                }
            }

        // Send mouse events from analog sticks
        private fun sendEmulatedMouseFromSticks(elapsedMs: Long, precision: Boolean) {
            if (
                prefConfig.analogStickForScrolling ==
                    PreferenceConfiguration.AnalogStickForScrolling.RIGHT
            ) {
                sendEmulatedMouseMove(leftStickMotion, leftStickX, leftStickY, elapsedMs, precision)
                sendEmulatedMouseScroll(
                    rightStickMotion,
                    rightStickX,
                    rightStickY,
                    elapsedMs,
                    precision,
                )
            } else if (
                prefConfig.analogStickForScrolling ==
                    PreferenceConfiguration.AnalogStickForScrolling.LEFT
            ) {
                sendEmulatedMouseMove(
                    rightStickMotion,
                    rightStickX,
                    rightStickY,
                    elapsedMs,
                    precision,
                )
                sendEmulatedMouseScroll(
                    leftStickMotion,
                    leftStickX,
                    leftStickY,
                    elapsedMs,
                    precision,
                )
            } else {
                sendEmulatedMouseMove(leftStickMotion, leftStickX, leftStickY, elapsedMs, precision)
                sendEmulatedMouseMove(
                    rightStickMotion,
                    rightStickX,
                    rightStickY,
                    elapsedMs,
                    precision,
                )
            }
        }

        fun toggleMouseEmulation() {
            setMouseEmulation(!mouseEmulationActive, true)
            mouseEmulationEnabled = mouseEmulationActive
        }

        fun setMouseEmulation(enabled: Boolean, notify: Boolean) {
            // The buttons the pad holds in mouse mode would stay down on the PC: they go up in the
            // lock section that ends the mode
            if (!enabled) {
                endLeavingMouse(this)
            } else {
                mouseEndedButtons = 0
            }
            mainThreadHandler.removeCallbacks(mouseEmulationRunnable)
            mouseEmulationActive = enabled
            leftStickMotion.reset()
            rightStickMotion.reset()
            if (notify) {
                Toast.makeText(
                        activityContext,
                        "Mouse emulation is: " + (if (mouseEmulationActive) "ON" else "OFF"),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }

            if (mouseEmulationActive) {
                mouseEmulationLastTick = SystemClock.uptimeMillis()
                mainThreadHandler.postDelayed(
                    mouseEmulationRunnable,
                    mouseEmulationReportPeriod.toLong(),
                )
            }
        }

        open fun destroy() {
            mouseEmulationActive = false
            mainThreadHandler.removeCallbacks(mouseEmulationRunnable)
            mainThreadHandler.removeCallbacks(menuChordCheck)
        }

        open fun sendControllerArrival() {}

        // Select+Start held for a second opens the menu; the logic is in MenuChordDetector
        @JvmField val menuChord = MenuChordDetector()
        @JvmField var tapButtons = 0

        // What the pad does to the chrome while it has the input; the logic is in
        // UsbChromeInput. It has its own main-thread handler because the default context
        // exists before mainThreadHandler
        @JvmField
        val chromeInput =
            UsbChromeInput(Handler(Looper.getMainLooper())) {
                if (captured) chromeKeySink else null
            }

        // The Start hold that turns the gamepad mouse on or off, for pads that give no key events
        @JvmField val startHold = StartHold()

        // The Start+Back+LB+RB quit combo of a pad that gives no key events, as pendingExit is for
        // the others
        @JvmField val quitCombo = QuitCombo()

        // The buttons held since the chrome had the input stay unseen until they are let go
        @JvmField val heldSinceCapture = HeldSinceCapture()

        @JvmField
        val menuChordCheck = Runnable {
            if (!captured) {
                val due = menuChord.due(SystemClock.uptimeMillis())
                if (!due.silent) {
                    transmitControllerInput(this@GenericControllerContext)
                }
                if (due.fired) {
                    notifyMenuChord()
                }
            }
        }

        // Whether a lone Start or Select waits for its partner: only on pads that send them as
        // separate key events and have a Select button. A USB pad reports both in one report.
        open fun holdsLonePress(): Boolean {
            return false
        }

        // No button held, no trigger or stick moved, no short press of a chord pending
        fun clearPacketState() {
            inputMap = 0
            leftTrigger = 0
            rightTrigger = 0
            leftStickX = 0
            leftStickY = 0
            rightStickX = 0
            rightStickY = 0
            tapButtons = 0
            mouseEndedButtons = 0
        }

        // The buttons the PC gets: not the ones the chord holds back, and the short press of an
        // early chord
        fun sentInputMap(): Int {
            return (inputMap and menuChord.hidden().inv()) or tapButtons
        }

        // What an early chord sends the PC as a short press: Guide on pads that stand in for it,
        // Start and Select on the others. Pads that are not input devices have no Guide button.
        open fun chordTapButtons(update: MenuChordDetector.Update): Int {
            return GuideChord.tapButtons(update, true, true)
        }
    }

    private inner class InputDeviceContext : GenericControllerContext() {
        @JvmField var name: String? = null
        @JvmField var vibratorManager: VibratorManager? = null
        @JvmField var vibrator: Vibrator? = null
        @JvmField var quadVibrators = false
        @JvmField var lowFreqMotor: Short = 0
        @JvmField var highFreqMotor: Short = 0
        @JvmField var leftTriggerMotor: Short = 0
        @JvmField var rightTriggerMotor: Short = 0

        @JvmField var sensorManager: SensorManager? = null
        @JvmField var gyroListener: SensorEventListener? = null
        @JvmField var gyroReportRateHz: Short = 0
        @JvmField var accelListener: SensorEventListener? = null
        @JvmField var accelReportRateHz: Short = 0

        @JvmField var inputDevice: InputDevice? = null

        @JvmField var hasRgbLed = false
        @JvmField var lightsSession: LightsManager.LightsSession? = null
        @JvmField var ledArgbValue = 0

        // These are BatteryState values (from 1), not Moonlight values, or
        // BATTERY_STATUS_NOT_PRESENT; the status is 0 until the first report
        @JvmField var lastReportedBatteryStatus = 0
        @JvmField var lastReportedBatteryCapacity = 0f

        @JvmField var leftStickXAxis = -1
        @JvmField var leftStickYAxis = -1

        @JvmField var rightStickXAxis = -1
        @JvmField var rightStickYAxis = -1

        @JvmField var leftTriggerAxis = -1
        @JvmField var rightTriggerAxis = -1
        @JvmField var triggersIdleNegative = false
        @JvmField var leftTriggerAxisUsed = false
        @JvmField var rightTriggerAxisUsed = false

        @JvmField var hatXAxis = -1
        @JvmField var hatYAxis = -1
        @JvmField var hatXAxisUsed = false
        @JvmField var hatYAxisUsed = false

        @JvmField var touchpadXRange: InputDevice.MotionRange? = null
        @JvmField var touchpadYRange: InputDevice.MotionRange? = null
        @JvmField var touchpadPressureRange: InputDevice.MotionRange? = null

        @JvmField var isNonStandardDualShock4 = false
        @JvmField var usesLinuxGamepadStandardFaceButtons = false
        @JvmField var isNonStandardXboxBtController = false
        @JvmField var isServal = false
        @JvmField var backIsStart = false
        @JvmField var modeIsSelect = false
        @JvmField var searchIsMode = false
        @JvmField var ignoreBack = false
        @JvmField var hasJoystickAxes = false
        @JvmField var pendingExit = false
        @JvmField var isDualShockStandaloneTouchpad = false

        @JvmField var emulatingButtonFlags = 0
        @JvmField var hasSelect = false
        @JvmField var hasMode = false
        @JvmField var hasPaddles = false
        @JvmField var hasShare = false
        @JvmField var needsClickpadEmulation = false

        // Used for OUYA bumper state tracking since they force all buttons
        // up when the OUYA button goes down. We watch the last time we get
        // a bumper up and compare that to our maximum delay when we receive
        // a Start button press to see if we should activate one of our
        // emulated button combos.
        @JvmField var lastLbUpTime = 0L
        @JvmField var lastRbUpTime = 0L

        @JvmField var startDownTime = 0L

        override fun chordTapButtons(update: MenuChordDetector.Update): Int {
            return GuideChord.tapButtons(update, hasSelect, hasMode)
        }

        override fun holdsLonePress(): Boolean {
            return hasSelect
        }

        // Set when the pad leaves or the handler stops. A poll that the thread had already taken
        // cannot be cancelled and runs once more: it finds this set, so it neither reports for a
        // number that is no longer the pad's nor queues its next turn
        @JvmField @Volatile var retired = false

        @JvmField
        val batteryStateUpdateRunnable: Runnable =
            object : Runnable {
                override fun run() {
                    if (retired) {
                        return
                    }
                    sendControllerBatteryPacket(this@InputDeviceContext)

                    // Requeue the callback
                    backgroundThreadHandler.postDelayed(
                        this,
                        BATTERY_RECHECK_INTERVAL_MS.toLong(),
                    )
                }
            }

        @JvmField
        val enableSensorRunnable = Runnable {
            // Turn back on any sensors that should be reporting but are currently unregistered
            if (accelReportRateHz.toInt() != 0 && accelListener == null) {
                handleSetMotionEventState(
                    controllerNumber,
                    MoonBridge.LI_MOTION_TYPE_ACCEL,
                    accelReportRateHz,
                )
            }
            if (gyroReportRateHz.toInt() != 0 && gyroListener == null) {
                handleSetMotionEventState(
                    controllerNumber,
                    MoonBridge.LI_MOTION_TYPE_GYRO,
                    gyroReportRateHz,
                )
            }
        }

        // Converted as is from the inherited Java; ObjectLiteralToLambda stays because the run
        // override carries the API level, which a lambda cannot (Sprint 18c backlog).
        @Suppress("ObjectLiteralToLambda")
        @JvmField
        val setLedStateRunnable: Runnable =
            object : Runnable {
                @RequiresApi(Build.VERSION_CODES.S)
                override fun run() {
                    val lightState = LightState.Builder().setColor(ledArgbValue).build()

                    // Set the RGB value for each RGB-controllable LED on the device
                    var hasRgbLight = false
                    val lightsRequestBuilder = LightsRequest.Builder()
                    for (light in checkNotNull(inputDevice).lightsManager.lights) {
                        if (light.hasRgbControl()) {
                            lightsRequestBuilder.addLight(light, lightState)
                            hasRgbLight = true
                        }
                    }

                    if (hasRgbLight) {
                        // Create a new light session if one doesn't already exist
                        if (lightsSession == null) {
                            lightsSession = checkNotNull(inputDevice).lightsManager.openSession()
                        }

                        // Apply the LED changes
                        checkNotNull(lightsSession).requestLights(lightsRequestBuilder.build())
                    }
                }
            }

        // Converted as is from the inherited Java; TooGenericExceptionCaught stays because closing
        // the lights session catches any RuntimeException, as the Java did (Sprint 18c backlog).
        @Suppress("TooGenericExceptionCaught")
        override fun destroy() {
            retired = true
            super.destroy()

            val contextVibratorManager = vibratorManager
            val contextVibrator = vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && contextVibratorManager != null) {
                contextVibratorManager.cancel()
            } else if (contextVibrator != null) {
                contextVibrator.cancel()
            }

            backgroundThreadHandler.removeCallbacks(enableSensorRunnable)
            backgroundThreadHandler.removeCallbacks(setLedStateRunnable)

            // The listeners go with the registration: nothing is left for disableSensors to stop
            val gyro = gyroListener
            if (gyro != null) {
                checkNotNull(sensorManager).unregisterListener(gyro)
                gyroListener = null
            }
            val accel = accelListener
            if (accel != null) {
                checkNotNull(sensorManager).unregisterListener(accel)
                accelListener = null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val session = lightsSession
                if (session != null) {
                    try {
                        session.close()
                    } catch (e: RuntimeException) {
                        LimeLog.warning("Error closing LightsSession: ${e.message}")
                    }
                }
            }

            backgroundThreadHandler.removeCallbacks(batteryStateUpdateRunnable)
        }

        // The arrival is told to the host before the pad's first packet: its type, the buttons it
        // has and what it can do. The battery poll starts after it.
        override fun sendControllerArrival() {
            val device = checkNotNull(inputDevice)
            val type = controllerTypeOf(device)
            val supportedButtonFlags = supportedButtonsOf(device, type)
            val capabilities = capabilitiesOf(device)
            val reportedType = reportedTypeOf(type)

            conn.sendControllerArrivalEvent(
                controllerNumber.toByte(),
                getActiveControllerMask(),
                reportedType,
                supportedButtonFlags,
                capabilities.toShort(),
            )

            // After reporting arrival to the host, send initial battery state and begin monitoring
            backgroundThreadHandler.post(batteryStateUpdateRunnable)
        }

        private fun controllerTypeOf(device: InputDevice): Byte =
            when (device.vendorId) {
                VENDOR_MICROSOFT -> MoonBridge.LI_CTYPE_XBOX // Microsoft
                VENDOR_SONY -> MoonBridge.LI_CTYPE_PS // Sony
                VENDOR_NINTENDO -> MoonBridge.LI_CTYPE_NINTENDO // Nintendo
                // Consult SDL's controller type list to see if it knows
                else -> MoonBridge.guessControllerType(device.vendorId, device.productId)
            }

        private fun supportedButtonsOf(device: InputDevice, type: Byte): Int {
            var supportedButtonFlags = 0
            for (entry in ANDROID_TO_LI_BUTTON_MAP.entries) {
                if (device.hasKeys(entry.key)[0]) {
                    supportedButtonFlags = supportedButtonFlags or entry.value
                }
            }

            // Add non-standard button flags that may not be mapped in the Android kl file
            if (hasPaddles) {
                supportedButtonFlags =
                    supportedButtonFlags or
                        ControllerPacket.PADDLE1_FLAG or
                        ControllerPacket.PADDLE2_FLAG or
                        ControllerPacket.PADDLE3_FLAG or
                        ControllerPacket.PADDLE4_FLAG
            }
            if (hasShare) {
                supportedButtonFlags = supportedButtonFlags or ControllerPacket.MISC_FLAG
            }

            if (getMotionRangeForJoystickAxis(device, MotionEvent.AXIS_HAT_X) != null) {
                supportedButtonFlags =
                    supportedButtonFlags or
                        ControllerPacket.LEFT_FLAG or
                        ControllerPacket.RIGHT_FLAG
            }
            if (getMotionRangeForJoystickAxis(device, MotionEvent.AXIS_HAT_Y) != null) {
                supportedButtonFlags =
                    supportedButtonFlags or ControllerPacket.UP_FLAG or ControllerPacket.DOWN_FLAG
            }

            // Use the platform API or internal heuristics to determine if this has a clickpad: a
            // device without a touchpad has none
            if (hasButtonUnderTouchpad(device, type)) {
                supportedButtonFlags = supportedButtonFlags or ControllerPacket.TOUCHPAD_FLAG
            }

            return supportedButtonFlags
        }

        // The LI_CCAP_ bits as an Int: the host takes them as a Short
        private fun capabilitiesOf(device: InputDevice): Int {
            var capabilities = feedbackCapabilitiesOf(device)

            // Report analog triggers if we have at least one trigger axis
            if (leftTriggerAxis != -1 || rightTriggerAxis != -1) {
                capabilities = capabilities or MoonBridge.LI_CCAP_ANALOG_TRIGGERS.toInt()
            }

            // Report sensors if the input device has them or we're using built-in sensors for a
            // built-in controller
            if (sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
                capabilities = capabilities or MoonBridge.LI_CCAP_ACCEL.toInt()
            }
            if (sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) {
                capabilities = capabilities or MoonBridge.LI_CCAP_GYRO.toInt()
            }

            if ((device.sources and InputDevice.SOURCE_TOUCHPAD) == InputDevice.SOURCE_TOUCHPAD) {
                capabilities = capabilities or MoonBridge.LI_CCAP_TOUCHPAD.toInt()
            }

            return capabilities
        }

        // What the host can send to the pad: rumble, and the battery and LED it can report on
        private fun feedbackCapabilitiesOf(device: InputDevice): Int {
            var capabilities = 0

            // Most of the advanced InputDevice capabilities came in Android S
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (quadVibrators) {
                    capabilities =
                        capabilities or
                            MoonBridge.LI_CCAP_RUMBLE.toInt() or
                            MoonBridge.LI_CCAP_TRIGGER_RUMBLE.toInt()
                } else if (vibratorManager != null || vibrator != null) {
                    capabilities = capabilities or MoonBridge.LI_CCAP_RUMBLE.toInt()
                }

                // Calling InputDevice.getBatteryState() to see if a battery is present
                // performs a Binder transaction that can cause ANRs on some devices.
                // To avoid this, we will just claim we can report battery state for all
                // external gamepad devices on Android S. If it turns out that no battery
                // is actually present, we'll just report that no battery is present.
                if (external) {
                    capabilities = capabilities or MoonBridge.LI_CCAP_BATTERY_STATE.toInt()
                }

                if (hasRgbLed) {
                    capabilities = capabilities or MoonBridge.LI_CCAP_RGB_LED.toInt()
                }
            }

            // We can perform basic rumble with any vibrator
            if (vibrator != null) {
                capabilities = capabilities or MoonBridge.LI_CCAP_RUMBLE.toInt()
            }

            // Shield controllers use special APIs for rumble and battery state
            if (sceManager.isRecognizedDevice(device)) {
                capabilities =
                    capabilities or
                        MoonBridge.LI_CCAP_RUMBLE.toInt() or
                        MoonBridge.LI_CCAP_BATTERY_STATE.toInt()
            }

            return capabilities
        }

        // What the host is told the type is: an Xbox pad whose motion sensors are emulated is not
        // one
        private fun reportedTypeOf(type: Byte): Byte {
            if (type != MoonBridge.LI_CTYPE_PS && sensorManager != null) {
                // Override the detected controller type if we're emulating motion sensors on an
                // Xbox controller
                Toast.makeText(
                        activityContext,
                        activityContext.resources.getText(R.string.toast_controller_type_changed),
                        Toast.LENGTH_LONG,
                    )
                    .show()

                // Remember that we should enable the clickpad emulation combo (Select+LB) for this
                // device
                needsClickpadEmulation = true
                return MoonBridge.LI_CTYPE_UNKNOWN
            }

            // Report the true type to the host PC if we're not emulating motion sensors
            return type
        }

        fun migrateContext(oldContext: InputDeviceContext) {
            // Take ownership of the sensor and light sessions
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                this.lightsSession = oldContext.lightsSession
                oldContext.lightsSession = null
            }
            this.ledArgbValue = oldContext.ledArgbValue
            this.gyroReportRateHz = oldContext.gyroReportRateHz
            this.accelReportRateHz = oldContext.accelReportRateHz

            // destroy() turns the gamepad mouse off, and the pad keeps it across the change
            val mouseEmulation = oldContext.mouseEmulationActive

            // Don't release the controller number, because we will carry it over if it is present.
            // We also want to make sure the change is invisible to the host PC to avoid an
            // add/remove cycle for the gamepad which may break some games.
            oldContext.destroy()

            // Copy over existing controller number state, and whether the log named the pad when
            // it got none
            this.assignedControllerNumber = oldContext.assignedControllerNumber
            this.reservedControllerNumber = oldContext.reservedControllerNumber
            this.refusedControllerNumber = oldContext.refusedControllerNumber
            this.controllerNumber = oldContext.controllerNumber

            // The buttons and triggers the pad holds stay held, with the flags of the buttons it
            // emulates, so the PC does not see them come up; the click the gamepad mouse has down
            // too
            this.inputMap = oldContext.inputMap
            this.leftTrigger = oldContext.leftTrigger
            this.rightTrigger = oldContext.rightTrigger
            this.emulatingButtonFlags = oldContext.emulatingButtonFlags
            this.mouseEmulationLastInputMap = oldContext.mouseEmulationLastInputMap

            // The times that tell a Start held from a Start pressed, and a bumper that went up just
            // before the Start
            this.startDownTime = oldContext.startDownTime
            this.lastLbUpTime = oldContext.lastLbUpTime
            this.lastRbUpTime = oldContext.lastRbUpTime
            if (mouseEmulation) {
                setMouseEmulation(true, false)
            }

            // We may have set this device to use the built-in sensor manager. If so, do that again.
            if (oldContext.sensorManager === deviceSensorManager) {
                this.sensorManager = deviceSensorManager
            }

            // Copy state initialized in reportControllerArrival()
            this.needsClickpadEmulation = oldContext.needsClickpadEmulation

            // Re-enable sensors on the new context
            enableSensors()

            // Refresh the LED state if it's set. We don't know if there was a pending LED state
            // callback when the context was migrated, so we'll reset it just to be safe.
            if (this.lightsSession != null) {
                backgroundThreadHandler.post(setLedStateRunnable)
            }

            // Refresh battery state and start the battery state polling again
            backgroundThreadHandler.post(batteryStateUpdateRunnable)
        }

        fun disableSensors() {
            // Stop any pending enablement
            backgroundThreadHandler.removeCallbacks(enableSensorRunnable)

            // Unregister all sensor listeners
            val gyro = gyroListener
            if (gyro != null) {
                checkNotNull(sensorManager).unregisterListener(gyro)
                gyroListener = null

                // Send a gyro event to ensure the virtual controller is stationary
                conn.sendControllerMotionEvent(
                    controllerNumber.toByte(),
                    MoonBridge.LI_MOTION_TYPE_GYRO,
                    0f,
                    0f,
                    0f,
                )
            }
            val accel = accelListener
            if (accel != null) {
                checkNotNull(sensorManager).unregisterListener(accel)
                accelListener = null

                // We leave the acceleration as-is to preserve the attitude of the controller
            }
        }

        fun enableSensors() {
            // We allow 1 second for the input device to settle before re-enabling sensors.
            // Pointer capture can cause the input device to change, which can cause
            // InputDeviceSensorManager to crash due to missing null checks on the InputDevice.
            backgroundThreadHandler.postDelayed(enableSensorRunnable, SENSOR_ENABLE_DELAY_MS)
        }
    }

    private inner class UsbDeviceContext : GenericControllerContext() {
        @JvmField var device: AbstractController? = null

        override fun destroy() {
            super.destroy()

            // Nothing for now
        }

        override fun sendControllerArrival() {
            val usbDevice = checkNotNull(device)
            conn.sendControllerArrivalEvent(
                controllerNumber.toByte(),
                getActiveControllerMask(),
                usbDevice.type,
                usbDevice.supportedButtonFlags,
                usbDevice.capabilities,
            )
        }
    }

    companion object {
        private const val MAXIMUM_BUMPER_UP_DELAY_MS = 100

        private const val START_DOWN_TIME_MOUSE_MODE_MS = 750

        private const val MINIMUM_BUTTON_DOWN_TIME_MS = 25

        private const val GUIDE_TAP_MS = 50

        private const val EMULATING_SELECT = 0x2
        private const val EMULATING_TOUCHPAD = 0x4

        private const val MAX_GAMEPADS: Short = 16 // Limited by bits in activeGamepadMask

        private const val MOUSE_BUTTON_FLAGS = ControllerPacket.A_FLAG or ControllerPacket.B_FLAG

        private const val BATTERY_RECHECK_INTERVAL_MS = 120 * 1000

        // A write that took this long got no answer: the bulk write of a USB driver gives up after
        // its timeout and can come back some milliseconds early, and a pad that answers takes a few
        private const val USB_WRITE_STUCK_MS = AbstractController.USB_WRITE_TIMEOUT_MS / 2L

        // The stop starts no USB pad once its zeroing has taken this long: the time of two writes
        // that time out, so a pad that does not answer does not take the pads after it with it. The
        // pad started last still makes its writes: the stop takes this time and that pad's.
        private const val USB_ZERO_BUDGET_MS = 2L * AbstractController.USB_WRITE_TIMEOUT_MS

        // Not a BatteryState status: marks a pad that reported that it has no battery
        private const val BATTERY_STATUS_NOT_PRESENT = -1

        private const val REMAP_IGNORE = -1
        private const val REMAP_CONSUME = -2

        // Not a key code: a step of handleRemapping that has no answer for the key
        private const val REMAP_NONE = -3

        private const val SENSOR_ENABLE_DELAY_MS = 1000L
        private const val MAX_SENSOR_RATE_HZ = 200
        private const val MICROSECONDS_PER_SECOND = 1000000
        private const val RUMBLE_DURATION_MS = 60000L
        private const val RAD_TO_DEG = 57.2957795f
        private const val PERCENT = 100
        private const val UNSIGNED_SHORT_MASK = 0xFFFF
        private const val QUAD_VIBRATOR_COUNT = 4
        private const val RED_SHIFT = 16
        private const val RED_MASK = 0xFF0000
        private const val GREEN_SHIFT = 8
        private const val GREEN_MASK = 0xFF00
        private const val BLUE_MASK = 0xFF
        private const val OPAQUE_ALPHA = 0xFF000000.toInt()
        private const val STICK_MAX = 0x7FFE
        private const val TRIGGER_MAX = 0xFF
        private const val HAT_THRESHOLD = 0.5
        private const val DEFAULT_TRIGGER_DEADZONE = 0.13f
        private const val MAX_TRIGGER_DEADZONE = 0.30f

        private const val VENDOR_MICROSOFT = 0x045e
        private const val VENDOR_SONY = 0x054c
        private const val VENDOR_NINTENDO = 0x057e
        private const val VENDOR_8BITDO = 0x2dc8
        private const val VENDOR_HORI = 0x0f0d
        private const val VENDOR_ASUS = 0x0b05
        private const val VENDOR_GOOGLE = 0x18d1
        private const val VENDOR_THRUSTMASTER = 0x044f

        private const val PRODUCT_SWITCH_PRO = 0x2009
        private const val PRODUCT_HORIPAD_SWITCH = 0x00c1
        private const val PRODUCT_KUNAI_USB = 0x7900
        private const val PRODUCT_KUNAI_BLUETOOTH = 0x7902
        private const val PRODUCT_ADT1 = 0x2c40
        private const val PRODUCT_SCORE_A = 0xb328

        // Linux evdev codes (linux/input-event-codes.h): the scan codes of the key events
        private const val KEY_RECORD = 167
        private const val KEY_MENU = 139
        private const val BTN_SOUTH = 0x130
        private const val BTN_EAST = 0x131
        private const val BTN_C = 0x132
        private const val BTN_NORTH = 0x133
        private const val BTN_WEST = 0x134
        private const val BTN_Z = 0x135
        private const val BTN_TL = 0x136
        private const val BTN_TR = 0x137
        private const val BTN_TL2 = 0x138
        private const val BTN_TR2 = 0x139
        private const val BTN_SELECT = 0x13A
        private const val BTN_START = 0x13B
        private const val BTN_MODE = 0x13C
        private const val BTN_THUMBL = 0x13D
        private const val BTN_TRIGGER_HAPPY1 = 0x2C0
        private const val BTN_TRIGGER_HAPPY2 = 0x2C1
        private const val BTN_TRIGGER_HAPPY3 = 0x2C2
        private const val BTN_TRIGGER_HAPPY4 = 0x2C3
        private const val BTN_TRIGGER_HAPPY5 = 0x2C4
        private const val BTN_TRIGGER_HAPPY6 = 0x2C5
        private const val BTN_TRIGGER_HAPPY7 = 0x2C6
        private const val BTN_TRIGGER_HAPPY8 = 0x2C7

        // The special buttons of the ASUS ROG Kunai that map to Start and Select
        private const val KUNAI_START_1 = 264
        private const val KUNAI_SELECT_1 = 265
        private const val KUNAI_START_2 = 266
        private const val KUNAI_SELECT_2 = 267

        @SuppressLint("InlinedApi")
        private val ANDROID_TO_LI_BUTTON_MAP =
            mapOf(
                KeyEvent.KEYCODE_BUTTON_A to ControllerPacket.A_FLAG,
                KeyEvent.KEYCODE_BUTTON_B to ControllerPacket.B_FLAG,
                KeyEvent.KEYCODE_BUTTON_X to ControllerPacket.X_FLAG,
                KeyEvent.KEYCODE_BUTTON_Y to ControllerPacket.Y_FLAG,
                KeyEvent.KEYCODE_DPAD_UP to ControllerPacket.UP_FLAG,
                KeyEvent.KEYCODE_DPAD_DOWN to ControllerPacket.DOWN_FLAG,
                KeyEvent.KEYCODE_DPAD_LEFT to ControllerPacket.LEFT_FLAG,
                KeyEvent.KEYCODE_DPAD_RIGHT to ControllerPacket.RIGHT_FLAG,
                KeyEvent.KEYCODE_DPAD_UP_LEFT to
                    (ControllerPacket.UP_FLAG or ControllerPacket.LEFT_FLAG),
                KeyEvent.KEYCODE_DPAD_UP_RIGHT to
                    (ControllerPacket.UP_FLAG or ControllerPacket.RIGHT_FLAG),
                KeyEvent.KEYCODE_DPAD_DOWN_LEFT to
                    (ControllerPacket.DOWN_FLAG or ControllerPacket.LEFT_FLAG),
                KeyEvent.KEYCODE_DPAD_DOWN_RIGHT to
                    (ControllerPacket.DOWN_FLAG or ControllerPacket.RIGHT_FLAG),
                KeyEvent.KEYCODE_BUTTON_L1 to ControllerPacket.LB_FLAG,
                KeyEvent.KEYCODE_BUTTON_R1 to ControllerPacket.RB_FLAG,
                KeyEvent.KEYCODE_BUTTON_THUMBL to ControllerPacket.LS_CLK_FLAG,
                KeyEvent.KEYCODE_BUTTON_THUMBR to ControllerPacket.RS_CLK_FLAG,
                KeyEvent.KEYCODE_BUTTON_START to ControllerPacket.PLAY_FLAG,
                KeyEvent.KEYCODE_MENU to ControllerPacket.PLAY_FLAG,
                KeyEvent.KEYCODE_BUTTON_SELECT to ControllerPacket.BACK_FLAG,
                KeyEvent.KEYCODE_BACK to ControllerPacket.BACK_FLAG,
                KeyEvent.KEYCODE_BUTTON_MODE to ControllerPacket.SPECIAL_BUTTON_FLAG,

                // This is the Xbox Series X Share button
                KeyEvent.KEYCODE_MEDIA_RECORD to ControllerPacket.MISC_FLAG,

                // This is a weird one, but it's what Android does prior to 4.10 kernels
                // where DualShock/DualSense touchpads weren't mapped as separate devices.
                // https://android.googlesource.com/platform/frameworks/base/+/master/data/keyboards/Vendor_054c_Product_0ce6_fallback.kl
                // https://android.googlesource.com/platform/frameworks/base/+/master/data/keyboards/Vendor_054c_Product_09cc.kl
                KeyEvent.KEYCODE_BUTTON_1 to ControllerPacket.TOUCHPAD_FLAG,

                // FIXME Paddles?
            )

        // How long a key held for heldMs still waits before its release goes out: what is missing
        // of 25 ms, whatever the times of the event say (a key can come up before it went down)
        internal fun waitBeforeReleaseMs(heldMs: Long): Long =
            MINIMUM_BUTTON_DOWN_TIME_MS - heldMs.coerceIn(0L, MINIMUM_BUTTON_DOWN_TIME_MS.toLong())

        private fun getMotionRangeForJoystickAxis(
            dev: InputDevice,
            axis: Int,
        ): InputDevice.MotionRange? {
            // First get the axis for SOURCE_JOYSTICK
            var range = dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK)
            if (range == null) {
                // Now try the axis for SOURCE_GAMEPAD
                range = dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD)
            }

            return range
        }

        private fun hasJoystickAxes(device: InputDevice): Boolean {
            // The rule is in Kotlin: an alphabetic keyboard with joystick axes is no pad.
            return device.hasControllerJoystickAxes()
        }

        private fun hasGamepadButtons(device: InputDevice): Boolean {
            return (device.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        }

        // The stream's rule lives with the layout's, in :borealis:designsystem.
        @JvmStatic
        fun isGameControllerDevice(device: InputDevice?): Boolean = isStreamControllerDevice(device)

        @JvmStatic
        fun getAttachedControllerMask(context: Context): Short {
            return getAttachedControllerMask(
                context,
                PreferenceConfiguration.readPreferences(context),
            )
        }

        private fun getAttachedControllerMask(
            context: Context,
            prefConfig: PreferenceConfiguration,
        ): Short {
            var count = 0
            var mask: Short = 0

            // Count all input devices that are gamepads
            val im = context.getSystemService(Context.INPUT_SERVICE) as InputManager
            for (id in im.inputDeviceIds) {
                val dev = im.getInputDevice(id)
                if (dev == null) {
                    continue
                }

                if (hasJoystickAxes(dev)) {
                    LimeLog.info("Counting InputDevice: ${dev.name}")
                    mask = (mask.toInt() or (1 shl count)).toShort()
                    count++
                }
            }

            // Count all USB devices that match our drivers
            if (prefConfig.usbDriver) {
                val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager?
                if (usbManager != null) {
                    for (dev in usbManager.deviceList.values) {
                        // We explicitly check not to claim devices that appear as InputDevices
                        // otherwise we will double count them.
                        if (
                            UsbDriverService.shouldClaimDevice(dev, false) &&
                                !UsbDriverService.isRecognizedInputDevice(dev)
                        ) {
                            LimeLog.info("Counting UsbDevice: ${dev.deviceName}")
                            mask = (mask.toInt() or (1 shl count)).toShort()
                            count++
                        }
                    }
                }
            }

            if (prefConfig.onscreenController) {
                LimeLog.info("Counting OSC gamepad")
                mask = (mask.toInt() or 1).toShort()
            }

            LimeLog.info("Enumerated $count gamepads")
            return mask
        }

        private fun hasButtonUnderTouchpad(dev: InputDevice, type: Byte): Boolean {
            // It has to have a touchpad to have a button under it
            if ((dev.sources and InputDevice.SOURCE_TOUCHPAD) != InputDevice.SOURCE_TOUCHPAD) {
                return false
            }

            // Landroid/view/InputDevice;->hasButtonUnderPad()Z is blocked after O
            // We can't use the platform API, so we'll have to just guess based on the gamepad type.
            // If this is a PlayStation controller with a touchpad, we know it has a clickpad.
            return type == MoonBridge.LI_CTYPE_PS
        }

        // The names of keys that are part of the device itself, whatever the framework says
        private fun isInternalKeyName(deviceName: String): Boolean =
            // This is the back button on Shield portable consoles
            deviceName.contains("gpio", true) ||
                // These are the gamepad buttons on the Archos Gamepad 2
                deviceName.contains("joy_key", true) ||
                // These are gamepad buttons on the XPERIA Play
                deviceName.contains("keypad", true)

        // The names of gamepads that are part of the device itself, whatever the framework says
        private fun isInternalGamepadName(deviceName: String): Boolean =
            // Gamepad on Shield Portable
            deviceName.equals("NVIDIA Corporation NVIDIA Controller v01.01", true) ||
                // Gamepad on Shield Portable (?)
                deviceName.equals("NVIDIA Corporation NVIDIA Controller v01.02", true) ||
                // Gamepad on Logitech G Cloud
                deviceName.equals("GR0006", true)

        private fun isExternal(dev: InputDevice): Boolean {
            // The ASUS Tinker Board inaccurately reports Bluetooth gamepads as internal,
            // causing shouldIgnoreBack() to believe it should pass through back as a
            // navigation event for any attached gamepads.
            if (Build.MODEL == "Tinker Board") {
                return true
            }

            val deviceName = dev.name
            if (isInternalKeyName(deviceName) || isInternalGamepadName(deviceName)) {
                LimeLog.info("${dev.name} is internal by hardcoded mapping")
                return false
            }

            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Landroid/view/InputDevice;->isExternal()Z is officially public on Android Q
                dev.isExternal
            } else {
                externalByReflection(dev)
            }
        }

        // Android 9 has isExternal only as a hidden method, on the light graylist. A test hands
        // this classes of its own, for the failures that InputDevice cannot be made to have.
        @VisibleForTesting
        internal fun externalByReflection(device: Any): Boolean {
            // Answer true if we don't know
            var external = true
            try {
                external = device.javaClass.getMethod("isExternal").invoke(device) as Boolean
            } catch (e: NoSuchMethodException) {
                warnExternalUnknown(e)
            } catch (e: IllegalAccessException) {
                warnExternalUnknown(e)
            } catch (e: InvocationTargetException) {
                warnExternalUnknown(e)
            } catch (e: ClassCastException) {
                warnExternalUnknown(e)
            }
            return external
        }

        private fun warnExternalUnknown(e: Exception) {
            BorealisLog.w(
                LogTag.INPUT,
                "Could not ask whether a device is external, taking it as external",
                e,
            )
        }

        private fun areBatteryCapacitiesEqual(first: Float, second: Float): Boolean {
            // With no NaNs involved, it is a simple equality comparison.
            if (!first.isNaN() && !second.isNaN()) {
                return first == second
            } else {
                // If we have a NaN in one or both positions, compare NaN-ness instead.
                // Equality comparisons will always return false for NaN.
                return first.isNaN() == second.isNaN()
            }
        }
    }
}
