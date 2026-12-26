package com.limelight

import android.app.Activity
import android.widget.Toast
import com.limelight.binding.video.MediaCodecDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge

// The post-stream toast: the latency of the stream and the video codec it used. A stream that
// decoded no frame has no latency, and shows nothing.
internal fun showLatencyToast(
    activity: Activity,
    renderer: MediaCodecDecoderRenderer,
    videoFormat: Int,
) {
    val latency = latencyText(activity, renderer) ?: return
    Toast.makeText(activity, "$latency [${codecLabel(videoFormat)}]", Toast.LENGTH_LONG).show()
}

// The latency of the stream from the end-to-end and the decoder averages, or null when the
// stream has neither.
private fun latencyText(activity: Activity, renderer: MediaCodecDecoderRenderer): String? {
    val averageEndToEndLat = renderer.getAverageEndToEndLatency()
    val averageDecoderLat = renderer.getAverageDecoderLatency()
    var message: String? = null
    if (averageEndToEndLat > 0) {
        message =
            activity.resources.getString(R.string.conn_client_latency) +
                " " +
                averageEndToEndLat +
                " ms"
        if (averageDecoderLat > 0) {
            message +=
                " (" +
                    activity.resources.getString(R.string.conn_client_latency_hw) +
                    " " +
                    averageDecoderLat +
                    " ms)"
        }
    } else if (averageDecoderLat > 0) {
        message =
            activity.resources.getString(R.string.conn_hardware_latency) +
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
