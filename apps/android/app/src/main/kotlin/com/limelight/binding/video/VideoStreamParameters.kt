package com.limelight.binding.video

import android.media.MediaFormat
import com.limelight.nvstream.jni.MoonBridge

/** What `setup` was told about the stream. */
internal class VideoStreamParameters {
    var videoFormat = 0
        private set

    var initialWidth = 0
        private set

    var initialHeight = 0
        private set

    var refreshRate = 0
        private set

    fun set(format: Int, width: Int, height: Int, redrawRate: Int) {
        initialWidth = width
        initialHeight = height
        videoFormat = format
        refreshRate = redrawRate
    }

    // The type of the stream's video format, or null for a format that no decoder is known for.
    fun activeMimeType(): String? =
        when {
            (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H264) != 0 -> MIME_AVC
            (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H265) != 0 -> MIME_HEVC
            (videoFormat and MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0 -> MIME_AV1
            else -> null
        }

    fun createBaseMediaFormat(
        mimeType: String,
        adaptivePlayback: Boolean,
        colorRange: Int,
        colorSpace: Int,
    ): MediaFormat {
        val format = MediaFormat.createVideoFormat(mimeType, initialWidth, initialHeight)

        format.setInteger(MediaFormat.KEY_FRAME_RATE, refreshRate)

        // Populate keys for adaptive playback
        if (adaptivePlayback) {
            format.setInteger(MediaFormat.KEY_MAX_WIDTH, initialWidth)
            format.setInteger(MediaFormat.KEY_MAX_HEIGHT, initialHeight)
        }

        format.setInteger(
            MediaFormat.KEY_COLOR_RANGE,
            if (colorRange == MoonBridge.COLOR_RANGE_FULL) {
                MediaFormat.COLOR_RANGE_FULL
            } else {
                MediaFormat.COLOR_RANGE_LIMITED
            },
        )

        // If the stream is HDR-capable, the decoder will detect transitions in color standards
        // rather than us hardcoding them into the MediaFormat.
        if ((videoFormat and MoonBridge.VIDEO_FORMAT_MASK_10BIT) == 0) {
            // Set color format keys when not in HDR mode, since we know they won't change
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            when (colorSpace) {
                MoonBridge.COLORSPACE_REC_709 ->
                    format.setInteger(
                        MediaFormat.KEY_COLOR_STANDARD,
                        MediaFormat.COLOR_STANDARD_BT709,
                    )
            }
        }

        return format
    }
}
