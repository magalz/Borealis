package com.limelight

import android.app.Activity
import android.app.PictureInPictureParams
import android.graphics.Rect
import android.os.Build
import android.util.Rational
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ui.StreamView
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag

internal class PictureInPicture(
    private val activity: Activity,
    private val prefConfig: PreferenceConfiguration,
    private val streamView: StreamView,
    private val appName: String?,
    private val pcName: String?,
    private val connected: () -> Boolean,
) {
    private var autoEnterPip = false
    private var suppressPipRefCount = 0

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

    fun updatePipAutoEnter() {
        if (!prefConfig.enablePip) {
            return
        }

        val autoEnter = connected() && suppressPipRefCount == 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val params = getPictureInPictureParams(autoEnter)
            try {
                activity.setPictureInPictureParams(params)
            } catch (e: IllegalArgumentException) {
                BorealisLog.w(LogTag.APP, "Cannot set the picture-in-picture parameters.", e)
            }
        } else {
            autoEnterPip = autoEnter
        }
    }

    // Kept (BORE-182): Samsung devices have thrown undocumented exceptions from entering
    // picture-in-picture, so every exception is eaten and recorded.
    @Suppress("TooGenericExceptionCaught")
    fun userLeaves() {
        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    activity.enterPictureInPictureMode(getPictureInPictureParams(false))
                } catch (e: Exception) {
                    BorealisLog.w(LogTag.APP, "Cannot enter picture-in-picture mode.", e)
                }
            }
        }
    }

    fun requested(): Boolean {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val params = getPictureInPictureParams(false)
            try {
                activity.enterPictureInPictureMode(params)
            } catch (e: IllegalArgumentException) {
                BorealisLog.w(LogTag.APP, "Cannot enter picture-in-picture mode.", e)
            }
        }
        return true
    }

    fun promptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++
        updatePipAutoEnter()
    }

    fun promptCompleted() {
        // BOREALIS: a completion can come without its starting call (the service tells its
        // listener with ?.), so the count stops at zero
        suppressPipRefCount = (suppressPipRefCount - 1).coerceAtLeast(0)
        updatePipAutoEnter()
    }
}
