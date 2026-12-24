/** Created by Karim Mreisi. */
package com.limelight.binding.input.virtual_controller

import android.content.Context
import androidx.core.content.edit
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import org.json.JSONException
import org.json.JSONObject

object VirtualControllerConfigurationLoader {
    const val OSC_PREFERENCE = "OSC"

    private const val GRID_ROWS = 72
    private const val ASPECT_WIDTH = 16
    private const val ASPECT_HEIGHT = 9

    private const val TRIGGER_L_BASE_X = 1
    private const val TRIGGER_R_BASE_X = 92
    private const val TRIGGER_DISTANCE = 23
    private const val TRIGGER_BASE_Y = 31
    private const val TRIGGER_WIDTH = 12
    private const val TRIGGER_HEIGHT = 9

    // Face buttons are defined based on the Y button (button number 9)
    private const val BUTTON_BASE_X = 106
    private const val BUTTON_BASE_Y = 1
    private const val BUTTON_SIZE = 10

    private const val DPAD_BASE_X = 4
    private const val DPAD_BASE_Y = 41
    private const val DPAD_SIZE = 30

    private const val ANALOG_L_BASE_X = 6
    private const val ANALOG_L_BASE_Y = 4
    private const val ANALOG_R_BASE_X = 98
    private const val ANALOG_R_BASE_Y = 42
    private const val ANALOG_SIZE = 26

    private const val L3_R3_BASE_Y = 60

    private const val START_X = 83
    private const val BACK_X = 34
    private const val START_BACK_Y = 64
    private const val START_BACK_WIDTH = 12
    private const val START_BACK_HEIGHT = 7

    // Make the Guide Menu be in the center of START and BACK menu
    private const val GUIDE_X = START_X - BACK_X
    private const val GUIDE_Y = START_BACK_Y

    // A finger slid from one button presses only the buttons of its own layer
    private const val START_LAYER = 3

    // The Java did `inputMap |= flag` and `inputMap &= ~flag` on a short, which narrows the
    // result back to a short.
    private fun VirtualController.ControllerInputContext.setFlag(
        flag: Int,
        pressed: Boolean,
    ) {
        val map = inputMap.toInt()
        inputMap = (if (pressed) map or flag else map and flag.inv()).toShort()
    }

    // The default controls are specified using a grid of 128*72 cells at 16:9
    private fun screenScale(units: Int, height: Int): Int =
        (height.toFloat() / GRID_ROWS.toFloat() * units.toFloat()).toInt()

    private fun createDigitalPad(controller: VirtualController, context: Context): DigitalPad {
        val digitalPad = DigitalPad(controller, context)
        digitalPad.addDigitalPadListener { direction ->
            val inputContext = controller.controllerInputContext

            inputContext.setFlag(
                ControllerPacket.LEFT_FLAG,
                (direction and DigitalPad.DIGITAL_PAD_DIRECTION_LEFT) != 0,
            )
            inputContext.setFlag(
                ControllerPacket.RIGHT_FLAG,
                (direction and DigitalPad.DIGITAL_PAD_DIRECTION_RIGHT) != 0,
            )
            inputContext.setFlag(
                ControllerPacket.UP_FLAG,
                (direction and DigitalPad.DIGITAL_PAD_DIRECTION_UP) != 0,
            )
            inputContext.setFlag(
                ControllerPacket.DOWN_FLAG,
                (direction and DigitalPad.DIGITAL_PAD_DIRECTION_DOWN) != 0,
            )

            controller.sendControllerInputContext()
        }

        return digitalPad
    }

    private fun createLeftTrigger(
        layer: Int,
        text: String,
        controller: VirtualController,
        context: Context,
    ): DigitalButton {
        val button = LeftTrigger(controller, layer, context)
        button.setText(text)
        return button
    }

    private fun createRightTrigger(
        layer: Int,
        text: String,
        controller: VirtualController,
        context: Context,
    ): DigitalButton {
        val button = RightTrigger(controller, layer, context)
        button.setText(text)
        return button
    }

    private fun createLeftStick(controller: VirtualController, context: Context): AnalogStick =
        LeftAnalogStick(controller, context)

    private fun createRightStick(controller: VirtualController, context: Context): AnalogStick =
        RightAnalogStick(controller, context)

    // The elements of the default layout, in groups. Each group helper adds its elements in the
    // order they have in the layout, and its places are the grid scaled to the height of the
    // screen.
    // NOTE: Some of these screenScale() expressions seem like they can be combined into a single
    // call. Due to floating point rounding, this isn't actually possible.
    private class DefaultLayout(
        private val controller: VirtualController,
        private val context: Context,
        private val config: PreferenceConfiguration,
    ) {
        private val screen = context.resources.displayMetrics

        private val height = screen.heightPixels

        // Displace controls on the right by this amount of pixels to account for different aspect
        // ratios
        private val rightDisplacement =
            screen.widthPixels - screen.heightPixels * ASPECT_WIDTH / ASPECT_HEIGHT

        fun addElements() {
            if (!config.onlyL3R3) {
                addDigitalPad()
                addFaceButtons()
                addTriggersAndBumpers()
                addSticks()
                addBackAndStart()
            } else {
                addStickClicks()
            }

            if (config.showGuideButton) {
                addGuide()
            }
        }

        private fun digitalButton(
            elementId: Int,
            keyShort: Int,
            layer: Int,
            text: String,
        ): DigitalButton {
            val button = DigitalButton(controller, elementId, layer, context)
            button.setText(text)

            button.addDigitalButtonListener(
                object : DigitalButton.DigitalButtonListener {
                    override fun onClick() {
                        controller.controllerInputContext.setFlag(keyShort, true)

                        controller.sendControllerInputContext()
                    }

                    override fun onRelease() {
                        controller.controllerInputContext.setFlag(keyShort, false)

                        controller.sendControllerInputContext()
                    }
                }
            )

            return button
        }

        private fun addDigitalPad() {
            controller.addElement(
                createDigitalPad(controller, context),
                screenScale(DPAD_BASE_X, height),
                screenScale(DPAD_BASE_Y, height),
                screenScale(DPAD_SIZE, height),
                screenScale(DPAD_SIZE, height),
            )
        }

        private fun addFaceButtons() {
            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_A,
                    if (!config.flipFaceButtons) ControllerPacket.A_FLAG
                    else ControllerPacket.B_FLAG,
                    1,
                    if (!config.flipFaceButtons) "A" else "B",
                ),
                screenScale(BUTTON_BASE_X, height) + rightDisplacement,
                screenScale(BUTTON_BASE_Y + 2 * BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
            )

            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_B,
                    if (config.flipFaceButtons) ControllerPacket.A_FLAG
                    else ControllerPacket.B_FLAG,
                    1,
                    if (config.flipFaceButtons) "A" else "B",
                ),
                screenScale(BUTTON_BASE_X + BUTTON_SIZE, height) + rightDisplacement,
                screenScale(BUTTON_BASE_Y + BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
            )

            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_X,
                    if (!config.flipFaceButtons) ControllerPacket.X_FLAG
                    else ControllerPacket.Y_FLAG,
                    1,
                    if (!config.flipFaceButtons) "X" else "Y",
                ),
                screenScale(BUTTON_BASE_X - BUTTON_SIZE, height) + rightDisplacement,
                screenScale(BUTTON_BASE_Y + BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
            )

            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_Y,
                    if (config.flipFaceButtons) ControllerPacket.X_FLAG
                    else ControllerPacket.Y_FLAG,
                    1,
                    if (config.flipFaceButtons) "X" else "Y",
                ),
                screenScale(BUTTON_BASE_X, height) + rightDisplacement,
                screenScale(BUTTON_BASE_Y, height),
                screenScale(BUTTON_SIZE, height),
                screenScale(BUTTON_SIZE, height),
            )
        }

        private fun addTriggersAndBumpers() {
            controller.addElement(
                createLeftTrigger(1, "LT", controller, context),
                screenScale(TRIGGER_L_BASE_X, height),
                screenScale(TRIGGER_BASE_Y, height),
                screenScale(TRIGGER_WIDTH, height),
                screenScale(TRIGGER_HEIGHT, height),
            )

            controller.addElement(
                createRightTrigger(1, "RT", controller, context),
                screenScale(TRIGGER_R_BASE_X + TRIGGER_DISTANCE, height) + rightDisplacement,
                screenScale(TRIGGER_BASE_Y, height),
                screenScale(TRIGGER_WIDTH, height),
                screenScale(TRIGGER_HEIGHT, height),
            )

            controller.addElement(
                digitalButton(VirtualControllerElement.EID_LB, ControllerPacket.LB_FLAG, 1, "LB"),
                screenScale(TRIGGER_L_BASE_X + TRIGGER_DISTANCE, height),
                screenScale(TRIGGER_BASE_Y, height),
                screenScale(TRIGGER_WIDTH, height),
                screenScale(TRIGGER_HEIGHT, height),
            )

            controller.addElement(
                digitalButton(VirtualControllerElement.EID_RB, ControllerPacket.RB_FLAG, 1, "RB"),
                screenScale(TRIGGER_R_BASE_X, height) + rightDisplacement,
                screenScale(TRIGGER_BASE_Y, height),
                screenScale(TRIGGER_WIDTH, height),
                screenScale(TRIGGER_HEIGHT, height),
            )
        }

        private fun addSticks() {
            controller.addElement(
                createLeftStick(controller, context),
                screenScale(ANALOG_L_BASE_X, height),
                screenScale(ANALOG_L_BASE_Y, height),
                screenScale(ANALOG_SIZE, height),
                screenScale(ANALOG_SIZE, height),
            )

            controller.addElement(
                createRightStick(controller, context),
                screenScale(ANALOG_R_BASE_X, height) + rightDisplacement,
                screenScale(ANALOG_R_BASE_Y, height),
                screenScale(ANALOG_SIZE, height),
                screenScale(ANALOG_SIZE, height),
            )
        }

        private fun addBackAndStart() {
            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_BACK,
                    ControllerPacket.BACK_FLAG,
                    2,
                    "BACK",
                ),
                screenScale(BACK_X, height),
                screenScale(START_BACK_Y, height),
                screenScale(START_BACK_WIDTH, height),
                screenScale(START_BACK_HEIGHT, height),
            )

            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_START,
                    ControllerPacket.PLAY_FLAG,
                    START_LAYER,
                    "START",
                ),
                screenScale(START_X, height) + rightDisplacement,
                screenScale(START_BACK_Y, height),
                screenScale(START_BACK_WIDTH, height),
                screenScale(START_BACK_HEIGHT, height),
            )
        }

        private fun addStickClicks() {
            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_LSB,
                    ControllerPacket.LS_CLK_FLAG,
                    1,
                    "L3",
                ),
                screenScale(TRIGGER_L_BASE_X, height),
                screenScale(L3_R3_BASE_Y, height),
                screenScale(TRIGGER_WIDTH, height),
                screenScale(TRIGGER_HEIGHT, height),
            )

            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_RSB,
                    ControllerPacket.RS_CLK_FLAG,
                    1,
                    "R3",
                ),
                screenScale(TRIGGER_R_BASE_X + TRIGGER_DISTANCE, height) + rightDisplacement,
                screenScale(L3_R3_BASE_Y, height),
                screenScale(TRIGGER_WIDTH, height),
                screenScale(TRIGGER_HEIGHT, height),
            )
        }

        private fun addGuide() {
            controller.addElement(
                digitalButton(
                    VirtualControllerElement.EID_GDB,
                    ControllerPacket.SPECIAL_BUTTON_FLAG,
                    1,
                    "GUIDE",
                ),
                screenScale(GUIDE_X, height) + rightDisplacement,
                screenScale(GUIDE_Y, height),
                screenScale(START_BACK_WIDTH, height),
                screenScale(START_BACK_HEIGHT, height),
            )
        }
    }

    // The caller passes in the configuration, which the stream already holds: no settings are read.
    @JvmStatic
    fun createDefaultLayout(
        controller: VirtualController,
        context: Context,
        config: PreferenceConfiguration,
    ) {
        DefaultLayout(controller, context, config).addElements()

        controller.setOpacity(config.oscOpacity)
    }

    @JvmStatic
    fun saveProfile(controller: VirtualController, context: Context) {
        context.getSharedPreferences(OSC_PREFERENCE, Context.MODE_PRIVATE).edit {
            for (element in controller.elements) {
                val prefKey = element.elementId.toString()
                try {
                    putString(prefKey, element.getConfiguration().toString())
                } catch (e: JSONException) {
                    BorealisLog.w(
                        LogTag.INPUT,
                        "Could not save an element of the on-screen controller",
                        e,
                    )
                }
            }
        }
    }

    @JvmStatic
    fun loadFromPreferences(controller: VirtualController, context: Context) {
        val pref = context.getSharedPreferences(OSC_PREFERENCE, Context.MODE_PRIVATE)

        for (element in controller.elements) {
            val prefKey = element.elementId.toString()

            val jsonConfig = pref.getString(prefKey, null)
            if (jsonConfig != null) {
                try {
                    element.loadConfiguration(JSONObject(jsonConfig))
                } catch (e: JSONException) {
                    BorealisLog.w(
                        LogTag.INPUT,
                        "Removing a saved element of the on-screen controller that cannot be read",
                        e,
                    )

                    // Remove the corrupt element from the preferences
                    pref.edit { remove(prefKey) }
                }
            }
        }
    }
}
