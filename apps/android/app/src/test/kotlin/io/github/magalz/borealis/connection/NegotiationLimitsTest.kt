package io.github.magalz.borealis.connection

import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The edges and the order of what the host and the client agree on: which side counts as above 4K,
 * which of two messages comes first, and what is read of a host before it is known to be paired.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    shadows =
        [
            ShadowRecordingBridge::class,
            ShadowMonkeyActivityManager::class,
            ShadowLoadedNativeLibrary::class,
            ShadowHostRules::class,
        ]
)
class NegotiationLimitsTest {
    @get:Rule val rig = ConnectionRig()

    private val listener
        get() = rig.listener

    private fun startAndFail(connection: NvConnection) {
        rig.start(connection)
        listener.await("stageFailed")
        listener.awaitEnded()
    }

    /** Starts [connection] and returns the width and the height of the native connection. */
    private fun negotiatedSize(connection: NvConnection): List<Any?> {
        rig.start(connection)
        val args = ShadowRecordingBridge.await("startConnection").args
        listener.awaitEnded()
        return args.subList(WIDTH_ARG, HEIGHT_ARG + 1)
    }

    @Test
    fun `a height above 4K is above 4K, whatever the width`() {
        val config = rig.config { setResolution(2560, 4320) }

        startAndFail(rig.connection(config))

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "message Your streaming device must support HEVC or AV1 to stream at resolutions above 4K.",
                "stageFailed serverinfo ports=0 error=0",
            )
            .inOrder()
    }

    @Test
    fun `a width of 4096 is not above 4K`() {
        val config = rig.config { setResolution(4096, 1716) }

        assertThat(negotiatedSize(rig.connection(config))).containsExactly(4096, 1716).inOrder()
        assertThat(listener.events("message")).isEmpty()
    }

    @Test
    fun `a height of 4096 is not above 4K`() {
        // From 2160 lines on the host must be GFE 3 too.
        rig.script.gfeVersion = "3.20.0"
        val config = rig.config { setResolution(1716, 4096) }

        assertThat(negotiatedSize(rig.connection(config))).containsExactly(1716, 4096).inOrder()
        assertThat(listener.events("message")).isEmpty()
    }

    @Test
    fun `a PC without HDR is told so before it is told about 4K`() {
        rig.script.codecSupport = "1"
        val config = rig.config {
            setResolution(3840, 2160)
            setSupportedVideoFormats(
                MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265_MAIN10
            )
        }

        negotiatedSize(rig.connection(config))

        assertThat(listener.events("transient"))
            .containsExactly(
                "transient Your PC GPU does not support streaming HDR. The stream will be SDR.",
                "transient You must update GeForce Experience to stream in 4K. The stream will be 1080p.",
            )
            .inOrder()
    }

    @Test
    fun `above 4K a GFE host without support is named before a device without HEVC`() {
        rig.script.state = HostScript.GFE_FREE
        val config = rig.config { setResolution(5120, 2880) }

        startAndFail(rig.connection(config))

        assertThat(listener.events("message"))
            .containsExactly(
                "message Your host PC does not support streaming at resolutions above 4K."
            )
    }

    @Test
    fun `a PC that is not paired is told so, even when its codec support cannot be read`() {
        rig.script.paired = false
        rig.script.codecSupport = "unreadable"

        startAndFail(rig.connection())

        assertThat(listener.events)
            .containsExactly(
                "stageStarting $DESKTOP_NAME",
                "message Device not paired with computer",
                "stageFailed serverinfo ports=0 error=0",
            )
            .inOrder()
    }

    private companion object {
        const val WIDTH_ARG = 5
        const val HEIGHT_ARG = 6
    }
}
