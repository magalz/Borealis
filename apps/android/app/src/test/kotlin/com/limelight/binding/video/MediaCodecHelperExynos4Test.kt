package com.limelight.binding.video

import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.LimeLogCapture
import java.io.File
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Characterizes how `decoderCanDirectSubmit` finds an Exynos 4: in `/proc/cpuinfo` first, then in
 * the names under `/sys/devices/system`. No machine that runs the tests is one, so the copy of the
 * helper under test reads two paths of the test in place of those two.
 */
@RunWith(RobolectricTestRunner::class)
class MediaCodecHelperExynos4Test : MediaCodecHelperTestBase() {
    @get:Rule val folder = TemporaryFolder()

    @get:Rule val recorded = RecordingLog()

    /** What the question answered, and what it wrote to `LimeLog` and to the Borealis log. */
    private data class Probe(
        val directSubmit: Boolean,
        val lines: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
    )

    /**
     * An initialized helper on a device whose CPU file holds [cpuinfo] and whose system directory
     * has [entries]; null is a file or a directory that is not there.
     */
    private fun helperOn(cpuinfo: String?, entries: List<String>?): HelperHandle {
        val root = folder.newFolder()
        val cpuinfoFile = File(root, "cpuinfo")
        cpuinfo?.let { cpuinfoFile.writeText(it) }
        val system = File(root, "system")
        entries?.let { names ->
            check(system.mkdir())
            names.forEach { check(File(system, it).mkdir()) }
        }
        buildFacts.set(DeviceBuild())
        val loaded =
            HelperHandle.load(
                mapOf(
                    "/proc/cpuinfo" to cpuinfoFile.path,
                    "/sys/devices/system" to system.path,
                )
            )
        setGl(GlFacts(), fireTv = false)
        loaded.initialize(context, GlFacts().renderer)
        return loaded
    }

    private fun probe(helper: HelperHandle, decoder: String = DECODER): Probe {
        recorded.records.clear()
        return LimeLogCapture().start().use { capture ->
            val answer = helper.canDirectSubmit(decoder)
            val warnings =
                recorded.records
                    .filter { it.tag == LogTag.VIDEO && it.level == LogLevel.WARN }
                    .map { it.message }
            Probe(answer, capture.messages, warnings)
        }
    }

    @Test
    fun `an Exynos 4 in the CPU file stops direct submit`() {
        val rows = Rows()

        rows.check("an SMDK4 board", Probe(false, listOf(FOUND_SMDK4))) {
            probe(helperOn("Hardware\t: smdk4210\n", emptyList()))
        }
        rows.check("the Exynos 4 name", Probe(false, listOf(FOUND_EXYNOS_4))) {
            probe(helperOn("Processor\t: EXYNOS 4412\n", emptyList()))
        }
        rows.check("both, and the board answers first", Probe(false, listOf(FOUND_SMDK4))) {
            probe(helperOn("Exynos 4\nHardware\t: SMDK4x12\n", listOf("exynos4")))
        }

        rows.verify()
    }

    @Test
    fun `an Exynos 4 in the system directory stops direct submit`() {
        val rows = Rows()

        rows.check("a CPU file that names another chip", Probe(false, listOf(FOUND_IN_SYSTEM))) {
            probe(helperOn(EXYNOS_5, listOf("cpu", "EXYNOS4-bus")))
        }
        rows.check(
            "a CPU file that cannot be read",
            Probe(false, listOf(FOUND_IN_SYSTEM), listOf(NO_CPUINFO)),
        ) {
            probe(helperOn(null, listOf("exynos4210")))
        }

        rows.verify()
    }

    @Test
    fun `another chip keeps direct submit`() {
        val rows = Rows()

        rows.check("an Exynos 5", Probe(true)) {
            probe(helperOn(EXYNOS_5, listOf("cpu", "exynos5")))
        }
        rows.check("no system directory", Probe(true)) { probe(helperOn(EXYNOS_5, null)) }

        rows.verify()
    }

    @Test
    fun `a decoder that is not in the list reads no CPU file`() {
        val rows = Rows()

        rows.check("a missing CPU file is not tried", Probe(false)) {
            probe(helperOn(null, listOf("exynos4")), "OMX.MTK.VIDEO.DECODER.AVC")
        }
        rows.check("an Exynos 4 CPU file is not looked at", Probe(false)) {
            probe(helperOn("SMDK4\n", emptyList()), "OMX.MTK.VIDEO.DECODER.AVC")
        }

        rows.verify()
    }

    // A log handler that throws stands in for the system, which no test can make refuse the list.
    @Test
    fun `a system directory that may not be listed is one warning and keeps direct submit`() {
        val helper = helperOn(EXYNOS_5, listOf("exynos4"))
        val logger = Logger.getLogger("com.limelight.LimeLog")
        val refusing =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.message == FOUND_IN_SYSTEM) throw SecurityException("refused")
                }

                override fun flush() = Unit

                override fun close() = Unit
            }
        recorded.records.clear()

        logger.addHandler(refusing)
        val directSubmit =
            try {
                helper.canDirectSubmit(DECODER)
            } finally {
                logger.removeHandler(refusing)
            }

        assertThat(directSubmit).isTrue()
        val record = recorded.records.single { it.tag == LogTag.VIDEO }
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.message)
            .isEqualTo("Could not list /sys/devices/system to detect Exynos 4")
        assertThat(record.stackTrace).contains("java.lang.SecurityException: refused")
    }

    private companion object {
        const val DECODER = "OMX.Exynos.AVC.Decoder"
        const val EXYNOS_5 = "Hardware\t: SMDK5250 Exynos 5\n"
        const val FOUND_SMDK4 = "Found SMDK4 in /proc/cpuinfo"
        const val FOUND_EXYNOS_4 = "Found Exynos 4 in /proc/cpuinfo"
        const val FOUND_IN_SYSTEM = "Found exynos4 in /sys/devices/system"
        const val NO_CPUINFO = "Could not read /proc/cpuinfo to detect Exynos 4"
    }
}
