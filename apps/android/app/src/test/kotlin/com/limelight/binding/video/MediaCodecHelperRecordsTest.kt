package com.limelight.binding.video

import android.media.MediaFormat
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogRecord
import io.github.magalz.borealis.logging.LogTag
import java.io.File
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What `MediaCodecHelper` records when a probe of a decoder throws. The probes go on as if the
 * decoder lacked what they asked for.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowVendorParametersMediaCodec::class])
class MediaCodecHelperRecordsTest : MediaCodecHelperTestBase() {
    @get:Rule val recorded = RecordingLog()

    // Robolectric does not call the resetter of a shadow that a test adds with @Config.
    @Before fun resetShadow() = ShadowVendorParametersMediaCodec.forgetEverything()

    private fun videoRecords(): List<LogRecord> = recorded.records.filter { it.tag == LogTag.VIDEO }

    private fun assertOneWarning(message: String, thrown: String) {
        val record = videoRecords().single()
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.message).isEqualTo(message)
        assertThat(record.stackTrace).contains(thrown)
    }

    @Test
    fun `a low latency feature check that throws is one warning and the options still go on`() {
        val helper = helper()
        val info = codec("c2.vendor.avc") { brokenCapabilities = true }
        val format = MediaFormat.createVideoFormat("video/avc", 1920, 1080)
        recorded.records.clear()

        assertThat(helper.lowLatencyOptions(format, info, 0)).isTrue()

        // The probe answered false, so the other options of the first try were set too.
        assertThat(format.containsKey("vdec-lowlatency")).isTrue()
        assertOneWarning(
            "Could not check FEATURE_LowLatency of c2.vendor.avc",
            "java.lang.IllegalArgumentException: buggy decoder",
        )
    }

    @Test
    @Config(shadows = [ShadowBrokenFeatureCheckCapabilities::class])
    fun `a FEATURE_LowLatency question that throws is one warning and the options still go on`() {
        val helper = helper()
        val info = codec("c2.vendor.avc") { brokenFeatureCheck = true }
        val format = MediaFormat.createVideoFormat("video/avc", 1920, 1080)
        recorded.records.clear()

        assertThat(helper.lowLatencyOptions(format, info, 0)).isTrue()

        assertThat(format.containsKey("vdec-lowlatency")).isTrue()
        assertOneWarning(
            "Could not check FEATURE_LowLatency of c2.vendor.avc",
            "java.lang.IllegalStateException: buggy feature check",
        )
    }

    @Test
    fun `vendor parameters that cannot be read are one warning and the probe answers false`() {
        val helper = helper()
        ShadowVendorParametersMediaCodec.failure = IllegalStateException("no parameters")
        val info = codec("OMX.vendor.hevc.decoder") { mime = "video/hevc" }
        recorded.records.clear()

        assertThat(helper.refFrameInvalidationHevc(info)).isFalse()

        assertOneWarning(
            "Could not read the vendor parameters of OMX.vendor.hevc.decoder",
            "java.lang.IllegalStateException: no parameters",
        )
    }

    @Test
    fun `a fused IDR check that throws is one warning and the probe answers false`() {
        val helper = helper()
        val info = codec("c2.vendor.avc") { brokenCapabilities = true }
        recorded.records.clear()

        assertThat(helper.fusedIdrFrame(info, "video/avc")).isFalse()

        assertOneWarning(
            "Could not check the fused IDR support of c2.vendor.avc",
            "java.lang.IllegalArgumentException: buggy decoder",
        )
    }

    @Test
    fun `an adaptive playback check that throws is one warning and the probe answers false`() {
        val helper = helper()
        val info = codec("c2.vendor.avc") { brokenCapabilities = true }
        recorded.records.clear()

        assertThat(helper.adaptivePlayback(info, "video/avc")).isFalse()

        assertOneWarning(
            "Could not check the adaptive playback support of c2.vendor.avc",
            "java.lang.IllegalArgumentException: buggy decoder",
        )
    }

    // The path is fixed, so the test runs only where it cannot be read, as on Windows.
    @Test
    fun `an unreadable proc cpuinfo is one warning and the decoder stays direct submit`() {
        assumeFalse(File("/proc/cpuinfo").exists())
        val helper = helper()
        recorded.records.clear()

        assertThat(helper.canDirectSubmit("OMX.Exynos.AVC.Decoder")).isTrue()

        assertOneWarning(
            "Could not read /proc/cpuinfo to detect Exynos 4",
            "java.io.FileNotFoundException",
        )
    }
}
