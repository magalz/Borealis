package com.limelight.binding.video

import com.limelight.LimeLog
import java.nio.ByteBuffer
import org.jcodec.codecs.h264.H264Utils
import org.jcodec.codecs.h264.io.model.SeqParameterSet
import org.jcodec.codecs.h264.io.model.VUIParameters

private const val SHORT_START_SEQUENCE_LENGTH = 3
private const val LONG_START_SEQUENCE_LENGTH = 4
private const val PROFILE_BASELINE = 66
private const val PROFILE_HIGH = 100
private const val LOG2_MAX_MV_LENGTH = 16
private const val REPLAYED_SPS_SIZE = 128

/** The H.264 SPS changes a decoder needs, and the SPS kept for the replay. */
internal class H264SpsPatcher {
    var needsBaselineSpsHack = false
        private set

    private var constrainedHighProfile = false

    var refFrameInvalidationActive = false
        private set

    private var savedSps: SeqParameterSet? = null
    // The profile the stream said, before the hack made savedSps say baseline
    private var savedSpsProfileIdc = 0

    fun applyDecoderQuirks(
        mimeType: String,
        decoderName: String,
        refFrameInvalidation: Boolean,
    ) {
        when (mimeType) {
            MIME_AVC -> {
                // These fixups only apply to H264 decoders
                needsBaselineSpsHack = MediaCodecHelper.decoderNeedsBaselineSpsHack(decoderName)
                constrainedHighProfile =
                    MediaCodecHelper.decoderNeedsConstrainedHighProfile(decoderName)
                if (needsBaselineSpsHack) {
                    LimeLog.info("Decoder " + decoderName + " needs baseline SPS hack")
                }
                if (constrainedHighProfile) {
                    LimeLog.info("Decoder " + decoderName + " needs constrained high profile")
                }

                refFrameInvalidationActive = refFrameInvalidation
            }
            else -> refFrameInvalidationActive = refFrameInvalidation
        }
    }

    private fun doProfileSpecificSpsPatching(sps: SeqParameterSet) {
        // Some devices benefit from setting constraint flags 4 & 5 to make this Constrained
        // High Profile which allows the decoder to assume there will be no B-frames and
        // reduce delay and buffering accordingly. Some devices (Marvell, Exynos 4) don't
        // like it so we only set them on devices that are confirmed to benefit from it.
        if (sps.profileIdc == PROFILE_HIGH && constrainedHighProfile) {
            LimeLog.info("Setting constraint set flags for constrained high profile")
            sps.constraintSet4Flag = true
            sps.constraintSet5Flag = true
        }
    }

    /** The H.264 SPS [data] of a decode unit, patched for low latency and written again. */
    fun patchH264Sps(data: ByteArray, length: Int): ByteArray {
        val spsBuf = ByteBuffer.wrap(data)
        val startSeqLen =
            if (data[2].toInt() == 0x01) {
                SHORT_START_SEQUENCE_LENGTH
            } else {
                LONG_START_SEQUENCE_LENGTH
            }

        // Skip to the start of the NALU data
        spsBuf.position(startSeqLen + 1)

        // The H264Utils.readSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        val sps = H264Utils.readSPS(spsBuf)

        patchSpsForLowLatency(sps)
        applyBaselineHack(sps)

        // Patch the SPS constraint flags
        doProfileSpecificSpsPatching(sps)

        return writePatchedSps(data, startSeqLen, sps, length)
    }

    private fun patchSpsForLowLatency(sps: SeqParameterSet) {
        // TI OMAP4 requires a reference frame count of 1 to decode successfully. Exynos 4
        // also requires this fixup.
        //
        // I'm doing this fixup for all devices because I haven't seen any devices that
        // this causes issues for. At worst, it seems to do nothing and at best it fixes
        // issues with video lag, hangs, and crashes.
        //
        // It does break reference frame invalidation, so we will not do that for decoders
        // where we've enabled reference frame invalidation.
        if (!refFrameInvalidationActive) {
            LimeLog.info("Patching num_ref_frames in SPS")
            sps.numRefFrames = 1
        }

        // The SPS that comes in the current H264 bytestream doesn't set
        // bitstream_restriction_flag or max_dec_frame_buffering which increases decoding
        // latency on Tegra.

        // If the encoder didn't include VUI parameters in the SPS, add them now
        if (sps.vuiParams == null) {
            LimeLog.info("Adding VUI parameters")
            sps.vuiParams = VUIParameters()
        }

        // GFE 2.5.11 started sending bitstream restrictions
        if (sps.vuiParams.bitstreamRestriction == null) {
            LimeLog.info("Adding bitstream restrictions")
            val restriction = VUIParameters.BitstreamRestriction()
            sps.vuiParams.bitstreamRestriction = restriction
            restriction.motionVectorsOverPicBoundariesFlag = true
            restriction.maxBytesPerPicDenom = 2
            restriction.maxBitsPerMbDenom = 1
            restriction.log2MaxMvLengthHorizontal = LOG2_MAX_MV_LENGTH
            restriction.log2MaxMvLengthVertical = LOG2_MAX_MV_LENGTH
            restriction.numReorderFrames = 0
        } else {
            LimeLog.info("Patching bitstream restrictions")
        }

        // Some devices throw errors if maxDecFrameBuffering < numRefFrames
        sps.vuiParams.bitstreamRestriction.maxDecFrameBuffering = sps.numRefFrames

        // log2_max_mv_length_horizontal and log2_max_mv_length_vertical are set to more
        // conservative values by GFE 2.5.11. We'll let those values stand.
    }

    private fun applyBaselineHack(sps: SeqParameterSet) {
        // If we need to hack this SPS to say we're baseline, do so now
        if (needsBaselineSpsHack) {
            LimeLog.info("Hacking SPS to baseline")
            savedSpsProfileIdc = sps.profileIdc
            sps.profileIdc = PROFILE_BASELINE
            savedSps = sps
        }
    }

    /** The bytes of [sps] behind the start sequence and NAL header that [data] begins with. */
    private fun writePatchedSps(
        data: ByteArray,
        startSeqLen: Int,
        sps: SeqParameterSet,
        length: Int,
    ): ByteArray {
        // The H264Utils.writeSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        val escapedNalu = H264Utils.writeSPS(sps, length)

        // Construct the patched SPS
        val naluBuffer = ByteArray(startSeqLen + 1 + escapedNalu.limit())
        System.arraycopy(data, 0, naluBuffer, 0, startSeqLen + 1)
        escapedNalu.get(naluBuffer, startSeqLen + 1, escapedNalu.limit())
        return naluBuffer
    }

    fun endBaselineHack() {
        needsBaselineSpsHack = false
    }

    fun forgetSavedSps() {
        savedSps = null
    }

    /** The saved SPS with the profile that the stream said, written again. */
    fun realSps(): ByteBuffer {
        // Switch the H264 profile back to the one the stream said
        val sps = savedSps.orNpe("The saved SPS")
        sps.profileIdc = savedSpsProfileIdc

        // Patch the SPS constraint flags
        doProfileSpecificSpsPatching(sps)

        // The H264Utils.writeSPS function safely handles
        // Annex B NALUs (including NALUs with escape sequences)
        return H264Utils.writeSPS(sps, REPLAYED_SPS_SIZE)
    }
}
