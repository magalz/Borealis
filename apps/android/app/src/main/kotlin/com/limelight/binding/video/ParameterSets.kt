package com.limelight.binding.video

import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.host.video.HdrRestartReuse
import io.github.magalz.borealis.host.video.HevcSpsMonitor
import java.nio.ByteBuffer

/** The VPS, SPS and PPS held for an IDR frame, and whether the codec has them. */
internal class ParameterSets(
    private val stream: VideoStreamParameters,
    private val patcher: H264SpsPatcher,
    private val spsMonitor: HevcSpsMonitor,
) {
    private val vpsBuffers = ArrayList<ByteArray>()
    private val spsBuffers = ArrayList<ByteArray>()
    private val ppsBuffers = ArrayList<ByteArray>()
    private var submittedCsd = false

    var numSpsIn = 0
        private set

    var numPpsIn = 0
        private set

    var numVpsIn = 0
        private set

    /**
     * Holds a parameter set of an IDR frame, to go to the codec together with the others, and says
     * whether [type] was one. The H.264 SPS is patched for low latency on the way. Runs for every
     * unit of an IDR frame.
     */
    fun holdParameterSet(data: ByteArray?, length: Int, type: Int): Boolean {
        if (
            type == MoonBridge.BUFFER_TYPE_SPS &&
                (stream.videoFormat and MoonBridge.VIDEO_FORMAT_MASK_H264) != 0
        ) {
            // H264 SPS
            numSpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            spsBuffers.add(patcher.patchH264Sps(data.orNpe("The decode unit data"), length))
        } else if (type == MoonBridge.BUFFER_TYPE_VPS) {
            numVpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            vpsBuffers.add(copyUnit(data, length))
        } else if (type == MoonBridge.BUFFER_TYPE_SPS) {
            // Only the HEVC SPS hits this path (H.264 is handled above)
            numSpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            val naluBuffer = copyUnit(data, length)
            // BOREALIS: HEVC SPS diagnostics
            spsMonitor.onSps(naluBuffer, 0, naluBuffer.size)
            spsBuffers.add(naluBuffer)
        } else if (type == MoonBridge.BUFFER_TYPE_PPS) {
            numPpsIn++

            // Batch this to submit together with other CSD per AOSP docs
            ppsBuffers.add(copyUnit(data, length))
        } else {
            return false
        }
        return true
    }

    /** A copy of the first [length] bytes of the data of a decode unit. */
    private fun copyUnit(data: ByteArray?, length: Int): ByteArray {
        val naluBuffer = ByteArray(length)
        System.arraycopy(data.orNpe("The decode unit data"), 0, naluBuffer, 0, length)
        return naluBuffer
    }

    /**
     * Whether the CSD of an IDR frame goes in an input buffer of its own: for H.264 and HEVC, the
     * first time and every time for a decoder that does not take fused IDR frames.
     */
    fun submitsCsdAlone(fusedIdrFrame: Boolean): Boolean =
        (stream.videoFormat and
            (MoonBridge.VIDEO_FORMAT_MASK_H264 or MoonBridge.VIDEO_FORMAT_MASK_H265)) != 0 &&
            (!submittedCsd || !fusedIdrFrame)

    /** Puts the held VPS, SPS and PPS, in that order, into the input buffer. */
    fun putInto(buffer: ByteBuffer) {
        for (vpsBuffer in vpsBuffers) {
            buffer.put(vpsBuffer)
        }
        for (spsBuffer in spsBuffers) {
            buffer.put(spsBuffer)
        }
        for (ppsBuffer in ppsBuffers) {
            buffer.put(ppsBuffer)
        }
    }

    /** Forgets the held VPS, SPS and PPS. */
    fun clear() {
        vpsBuffers.clear()
        spsBuffers.clear()
        ppsBuffers.clear()
    }

    /** A new or reconfigured codec has none of the parameter sets. */
    fun resetForNewCodec() {
        submittedCsd = false
        clear()
    }

    fun markSubmitted() {
        submittedCsd = true
    }

    fun forgetSubmitted() {
        submittedCsd = false
    }

    fun snapshotTo(reuse: HdrRestartReuse) {
        reuse.snapshot(vpsBuffers, spsBuffers, ppsBuffers)
    }

    fun restoreFrom(reuse: HdrRestartReuse): Boolean =
        reuse.restoreForRetry(vpsBuffers, spsBuffers, ppsBuffers)
}
