package com.limelight

import android.app.Activity
import android.view.View
import android.widget.TextView
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration

// The text over the stream that warns of a poor connection, and whether picture in picture hides
// it.
internal class ConnectionWarning(
    private val activity: Activity,
    private val prefConfig: PreferenceConfiguration,
    private val notificationOverlayView: TextView,
) {
    private var isHidingOverlays = false
    private var requestedNotificationOverlayVisibility = View.GONE

    fun update(connectionStatus: Int) {
        if (prefConfig.disableWarnings) {
            return
        }

        if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
            if (prefConfig.bitrate > SLOW_CONNECTION_BITRATE_KBPS) {
                notificationOverlayView.text =
                    activity.resources.getString(R.string.slow_connection_msg)
            } else {
                notificationOverlayView.text =
                    activity.resources.getString(R.string.poor_connection_msg)
            }

            requestedNotificationOverlayVisibility = View.VISIBLE
        } else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
            requestedNotificationOverlayVisibility = View.GONE
        }

        if (!isHidingOverlays) {
            notificationOverlayView.visibility = requestedNotificationOverlayVisibility
        }
    }

    fun noteHiding(hiding: Boolean) {
        isHidingOverlays = hiding
    }

    fun hide() {
        notificationOverlayView.visibility = View.GONE
    }

    fun show() {
        notificationOverlayView.visibility = requestedNotificationOverlayVisibility
    }

    private companion object {
        const val SLOW_CONNECTION_BITRATE_KBPS = 5000
    }
}
