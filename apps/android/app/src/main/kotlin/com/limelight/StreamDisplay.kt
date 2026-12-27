package com.limelight

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ui.StreamView
import kotlin.math.min

internal class StreamDisplay(
    private val activity: Activity,
    private val prefConfig: PreferenceConfiguration,
) {
    private val displayModeChooser = DisplayModeChooser(prefConfig)
    private var desiredRefreshRate = 0f

    // Whether the user enabled HDR and the display lists HDR10; the user is told when it does not.
    fun displaySupportsHdr10(): Boolean {
        if (!prefConfig.enableHdr) {
            return false
        }

        // Start our HDR checklist
        val display = ContextCompat.getDisplayOrDefault(activity)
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
        Toast.makeText(activity, "Display does not support HDR10", Toast.LENGTH_LONG).show()
        return false
    }

    // The frame rate to ask the host for. A capped frame rate changes the pacing to balanced when
    // the display cannot take it.
    fun chooseFrameRate(displayRefreshRate: Float): Int {
        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        val roundedRefreshRate = Math.round(displayRefreshRate)
        var chosenFrameRate = prefConfig.fps
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (
                    prefConfig.fps > roundedRefreshRate + DisplayModeChooser.REFRESH_RATE_TOLERANCE
                ) {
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

    fun prepareDisplayForRendering(streamView: StreamView): Float {
        val display = ContextCompat.getDisplayOrDefault(activity)

        val bestMode = displayModeChooser.pickBestDisplayMode(display)

        applyDisplayMode(display, bestMode)

        val displayRefreshRate = bestMode.refreshRate

        sizeStreamView(streamView)

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate

        return reportedRefreshRate(displayRefreshRate)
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
                val windowLayoutParams = activity.window.attributes
                windowLayoutParams.preferredDisplayModeId = bestMode.modeId
                activity.window.attributes = windowLayoutParams
            } else {
                LimeLog.info(
                    "Using setFrameRate() instead of preferredDisplayModeId due to matching resolution"
                )
            }
        } else {
            LimeLog.info("Current display mode is already the best display mode")
        }
    }

    private fun sizeStreamView(streamView: StreamView) {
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
            activity.packageManager.hasSystemFeature(television) ||
                activity.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        ) {
            // TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // Inherited note: improve this.
            displayRefreshRate
        } else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            min(ContextCompat.getDisplayOrDefault(activity).refreshRate, displayRefreshRate)
        }
    }

    // Kept (BORE-182): locking the orientation is behaviour that the user sees.
    @SuppressLint("SourceLockedOrientationActivity")
    fun setPreferredOrientationForCurrentDisplay() {
        val display = ContextCompat.getDisplayOrDefault(activity)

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
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            } else if (desiredOrientation == Configuration.ORIENTATION_PORTRAIT) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            } else {
                // If we don't have a reason to lock to portrait or landscape, allow any orientation
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            }
        } else {
            // For regular displays, we always request landscape
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        }
    }

    fun fitPictureUnderCutout() {
        if (
            prefConfig.stretchVideo ||
                displayModeChooser.shouldIgnoreInsetsForResolution(
                    activity,
                    prefConfig.width,
                    prefConfig.height,
                )
        ) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.window.attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                activity.window.attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun setUpSurface(holder: SurfaceHolder) {
        val desiredFrameRate: Float

        // Android will pick the lowest matching refresh rate for a given frame rate value, so we
        // want to report the true FPS value if refresh rate reduction is enabled. We also report
        // the true FPS value if there's no suitable matching refresh rate. In that case, Android
        // could try to select a lower refresh rate that avoids uneven pull-down (ex: 30 Hz for a 60
        // FPS stream on a display that maxes out at 50 Hz).
        if (displayModeChooser.mayReduceRefreshRate() || desiredRefreshRate < prefConfig.fps) {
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

    private companion object {
        const val BOGUS_REFRESH_RATE_LIMIT = 49
    }
}
