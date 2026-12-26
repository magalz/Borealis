package com.limelight.binding.input

import android.os.SystemClock
import com.limelight.binding.input.ControllerHandler.GenericControllerContext

internal fun interface PadInputSender {
    fun send(context: GenericControllerContext, eventTime: Long, changed: Boolean)

    fun send(context: GenericControllerContext) {
        send(context, SystemClock.uptimeMillis(), true)
    }
}
