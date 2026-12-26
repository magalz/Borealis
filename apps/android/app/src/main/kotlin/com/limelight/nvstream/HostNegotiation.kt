package com.limelight.nvstream

import com.limelight.nvstream.http.NvHTTP
import com.limelight.nvstream.http.PairingManager
import com.limelight.nvstream.jni.MoonBridge
import io.github.magalz.borealis.host.launch.ResumeCollisions
import io.github.magalz.borealis.host.launch.ServerInfoReader
import io.github.magalz.borealis.host.pairing.CertificateMismatchException
import java.io.IOException
import org.xmlpull.v1.XmlPullParserException

internal class HostNegotiation(
    private val context: ConnectionContext,
    private val collisions: ResumeCollisions,
    private val connectionType: ServerConnectionType,
) {
    @Throws(IOException::class, XmlPullParserException::class)
    fun readServerInfo(h: NvHTTP): String {
        val serverInfo: String =
            try {
                // BOREALIS: retry a timed-out /serverinfo (host.launch)
                collisions.readServerInfo(ServerInfoReader { h.getServerInfo(true) })
            } catch (e: IOException) {
                serverInfoFailed(h, e)
            } catch (e: XmlPullParserException) {
                serverInfoFailed(h, e)
            }
        // BOREALIS: the fallback to HTTP would only say "not paired" (host.failure)
        if (h.sawCertificateMismatch()) {
            throw CertificateMismatchException(null)
        }
        return serverInfo
    }

    // BOREALIS: the HTTP fallback after a mismatch can fail too; the mismatch is the cause
    // (host.failure)
    private fun serverInfoFailed(h: NvHTTP, e: Exception): Nothing {
        if (h.sawCertificateMismatch()) {
            throw CertificateMismatchException(e)
        }
        throw e
    }

    /** Takes in what /serverinfo says of the host; false when the host cannot be streamed from. */
    @Throws(XmlPullParserException::class, IOException::class)
    fun acceptServer(h: NvHTTP, serverInfo: String): Boolean {
        context.serverAppVersion = h.getServerVersion(serverInfo)

        val details = h.getComputerDetails(serverInfo)
        context.isNvidiaServerSoftware = details.nvidiaServer

        // May be missing for older servers
        context.serverGfeVersion = h.getGfeVersion(serverInfo)

        if (h.getPairState(serverInfo) != PairingManager.PairState.PAIRED) {
            context.listener.displayMessage("Device not paired with computer")
            return false
        }

        context.serverCodecModeSupport = h.getServerCodecModeSupport(serverInfo).toInt()
        return true
    }

    /**
     * Decides on the negotiated stream parameters now: HDR, the resolution, the connection type and
     * the packet size. False when the resolution cannot be streamed.
     */
    @Throws(XmlPullParserException::class, IOException::class)
    fun negotiateStream(
        h: NvHTTP,
        serverInfo: String,
        streamConfig: StreamConfiguration,
    ): Boolean {
        context.negotiatedHdr =
            (streamConfig.supportedVideoFormats and MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0
        if ((context.serverCodecModeSupport and HDR_CODEC_MODES) == 0 && context.negotiatedHdr) {
            context.listener.displayTransientMessage(
                "Your PC GPU does not support streaming HDR. The stream will be SDR."
            )
            context.negotiatedHdr = false
        }

        if (!negotiateResolution(h, serverInfo, streamConfig)) {
            return false
        }

        // We will perform some connection type detection if the caller asked for it
        if (streamConfig.remote == StreamConfiguration.STREAM_CFG_AUTO) {
            context.negotiatedRemoteStreaming = connectionType.detectServerConnectionType()
            context.negotiatedPacketSize =
                if (context.negotiatedRemoteStreaming == StreamConfiguration.STREAM_CFG_REMOTE) {
                    REMOTE_PACKET_SIZE
                } else {
                    streamConfig.maxPacketSize
                }
        } else {
            context.negotiatedRemoteStreaming = streamConfig.remote
            context.negotiatedPacketSize = streamConfig.maxPacketSize
        }
        return true
    }

    // Check for a supported stream resolution
    @Throws(XmlPullParserException::class, IOException::class)
    private fun negotiateResolution(
        h: NvHTTP,
        serverInfo: String,
        streamConfig: StreamConfiguration,
    ): Boolean {
        val above4k = streamConfig.width > MAX_H264_SIDE || streamConfig.height > MAX_H264_SIDE
        return when {
            above4k &&
                (h.getServerCodecModeSupport(serverInfo) and CODEC_MODE_ABOVE_4K) == 0L &&
                context.isNvidiaServerSoftware -> {
                context.listener.displayMessage(
                    "Your host PC does not support streaming at resolutions above 4K."
                )
                false
            }
            above4k &&
                (streamConfig.supportedVideoFormats and MoonBridge.VIDEO_FORMAT_MASK_H264.inv()) ==
                    0 -> {
                context.listener.displayMessage(
                    "Your streaming device must support HEVC or AV1 to stream at resolutions above 4K."
                )
                false
            }
            streamConfig.height >= HEIGHT_4K && !h.supports4K(serverInfo) -> {
                // Client wants 4K but the server can't do it
                context.listener.displayTransientMessage(
                    "You must update GeForce Experience to stream in 4K. The stream will be 1080p."
                )

                // Lower resolution to 1080p
                context.negotiatedWidth = WIDTH_1080P
                context.negotiatedHeight = HEIGHT_1080P
                true
            }
            else -> {
                // Take what the client wanted
                context.negotiatedWidth = streamConfig.width
                context.negotiatedHeight = streamConfig.height
                true
            }
        }
    }

    private companion object {
        const val HDR_CODEC_MODES = 0x20200
        const val CODEC_MODE_ABOVE_4K = 0x200L
        const val MAX_H264_SIDE = 4096
        const val HEIGHT_4K = 2160
        const val WIDTH_1080P = 1920
        const val HEIGHT_1080P = 1080
        const val REMOTE_PACKET_SIZE = 1024
    }
}
