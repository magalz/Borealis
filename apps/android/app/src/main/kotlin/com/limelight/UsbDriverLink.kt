package com.limelight

import android.app.Activity
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.limelight.binding.input.ControllerHandler
import com.limelight.binding.input.driver.UsbDriverService

internal class UsbDriverLink(
    private val activity: Activity,
    // Kept (BORE-235): detekt does not see the call inside the connection object.
    @Suppress("UnusedPrivateProperty") private val pads: () -> ControllerHandler,
    private val promptListener: UsbDriverService.UsbDriverStateListener,
) {
    // BOREALIS: the first frame was on screen, so an ending stream "stopped" and did not fail to
    // start (stream)
    @Volatile
    var firstFrameShown = false
        private set

    private var connectedToUsbDriverService = false
    // BOREALIS: the driver service waits for the first frame before it shows a permission dialog
    @Volatile private var usbDriverBinder: UsbDriverService.UsbDriverBinder? = null
    private val usbDriverServiceConnection: ServiceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(componentName: ComponentName, iBinder: IBinder) {
                val binder = iBinder as UsbDriverService.UsbDriverBinder
                binder.setListener(pads())
                binder.setStateListener(promptListener)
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

    fun bind() {
        // Start the USB driver
        activity.bindService(
            Intent(activity, UsbDriverService::class.java),
            usbDriverServiceConnection,
            Service.BIND_AUTO_CREATE,
        )
    }

    fun unbind() {
        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            activity.unbindService(usbDriverServiceConnection)
        }
    }

    fun onFirstFrame() {
        firstFrameShown = true // BOREALIS
        val usbBinder = usbDriverBinder // BOREALIS
        if (usbBinder != null) {
            usbBinder.onStreamReady()
        }
    }
}
