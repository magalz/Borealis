package com.limelight.binding.video

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.os.Build
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Characterizes how `MediaCodecHelper` picks a decoder from the list of the device:
 * `findFirstDecoder` takes the first one that is not blacklisted and `findProbableSafeDecoder`
 * prefers a decoder with FEATURE_LowLatency, checks the required profile and falls back to the
 * first decoder when a decoder throws. The rows give the decoders as names and read back the name
 * of the decoder that the helper chose.
 */
@RunWith(RobolectricTestRunner::class)
@Suppress("LargeClass")
class MediaCodecHelperSelectionTest : MediaCodecHelperTestBase() {
    private val avc = "video/avc"
    private val hevc = "video/hevc"

    private fun first(helper: HelperHandle, mime: String = avc) =
        helper.findFirstDecoder(mime)?.name

    private fun probable(helper: HelperHandle, mime: String = avc, profile: Int = -1) =
        helper.findProbableSafeDecoder(mime, profile)?.name

    @Test
    fun `the first decoder is the first one of the type and the list order wins`() {
        val helper = helper()
        val rows = Rows()

        rows.check("an empty list", null) {
            installCodecs()
            first(helper)
        }
        rows.check("the first of two", "c2.vendor.first") {
            installCodecs(codec("c2.vendor.first"), codec("c2.vendor.second"))
            first(helper)
        }
        rows.check("encoders are skipped", "c2.vendor.decoder") {
            installCodecs(codec("c2.vendor.encoder") { encoder = true }, codec("c2.vendor.decoder"))
            first(helper)
        }
        rows.check("another type is skipped", "c2.vendor.avc") {
            installCodecs(codec("c2.vendor.hevc") { mime = hevc }, codec("c2.vendor.avc"))
            first(helper)
        }
        rows.check("no decoder of the type", null) {
            installCodecs(codec("c2.vendor.hevc") { mime = hevc })
            first(helper)
        }
        rows.check("the type ignores the case", "c2.vendor.avc") {
            installCodecs(codec("c2.vendor.avc"))
            first(helper, "VIDEO/AVC")
        }
        rows.check("a second supported type counts", "c2.vendor.both") {
            installCodecs(codec("c2.vendor.both") { mimes = listOf(hevc, avc) })
            first(helper)
        }

        rows.verify()
    }

    @Test
    fun `the first decoder skips aliases from Android 10`() {
        val rows = Rows()
        fun aliasThenReal() =
            installCodecs(
                codec("c2.vendor.alias") { canonicalName = "c2.vendor.real" },
                codec("c2.vendor.real"),
            )

        rows.check("Android 13", "c2.vendor.real") {
            val helper = helper()
            aliasThenReal()
            first(helper)
        }
        rows.check("Android 10", "c2.vendor.real") {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.Q))
            aliasThenReal()
            first(helper)
        }
        rows.check("Android 9 does not look at aliases", "c2.vendor.alias") {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.P))
            aliasThenReal()
            first(helper)
        }

        rows.verify()
    }

    @Test
    fun `the first decoder skips blacklisted decoders and software only decoders`() {
        val rows = Rows()

        rows.check("the Google software decoder", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(codec("OMX.google.h264.decoder"), codec("c2.vendor.avc"))
            first(helper)
        }
        rows.check("the blacklist ignores the case", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(codec("omx.GOOGLE.h264.decoder"), codec("c2.vendor.avc"))
            first(helper)
        }
        rows.check("the AVCDecoder software decoder", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(codec("AVCDecoder"), codec("c2.vendor.avc"))
            first(helper)
        }
        rows.check("ffmpeg before Android 10", "c2.vendor.avc") {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.P))
            installCodecs(codec("OMX.ffmpeg.h264.decoder"), codec("c2.vendor.avc"))
            first(helper)
        }
        rows.check("ffmpeg from Android 10", "OMX.ffmpeg.h264.decoder") {
            val helper = helper()
            installCodecs(codec("OMX.ffmpeg.h264.decoder"), codec("c2.vendor.avc"))
            first(helper)
        }
        rows.check("a software only decoder from Android 10", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(
                codec("c2.android.avc.decoder") { softwareOnly = true },
                codec("c2.vendor.avc"),
            )
            first(helper)
        }
        rows.check("the flag is not looked at before Android 10", "c2.android.avc.decoder") {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.P))
            installCodecs(
                codec("c2.android.avc.decoder") { softwareOnly = true },
                codec("c2.vendor.avc"),
            )
            first(helper)
        }
        rows.check("the only decoder is blacklisted", null) {
            val helper = helper()
            installCodecs(codec("OMX.google.h264.decoder"))
            first(helper)
        }
        rows.check("a blacklisted decoder of two types is skipped whole", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(
                codec("OMX.google.h264.decoder") { mimes = listOf(hevc, avc) },
                codec("c2.vendor.avc"),
            )
            first(helper)
        }

        rows.verify()
    }

    @Test
    fun `Android 10 itself skips a software only decoder`() {
        val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.Q))
        installCodecs(
            codec("c2.android.avc.decoder") { softwareOnly = true },
            codec("c2.vendor.avc"),
        )

        assertThat(first(helper)).isEqualTo("c2.vendor.avc")
    }

    @Test
    fun `an emulator or a Chromebook takes the software decoders`() {
        val rows = Rows()

        listOf(
                DeviceBuild(hardware = "ranchu"),
                DeviceBuild(hardware = "cheets"),
                DeviceBuild(brand = "Android-x86"),
            )
            .forEach { build ->
                rows.check(
                    "${build.hardware}/${build.brand} takes the Google decoder",
                    "OMX.google.h264.decoder",
                ) {
                    val helper = helper(build)
                    installCodecs(codec("OMX.google.h264.decoder") { softwareOnly = true })
                    first(helper)
                }
            }
        rows.check("the Qualcomm HEVC software decoder stays out", "c2.vendor.hevc") {
            val helper = helper(DeviceBuild(hardware = "ranchu"))
            installCodecs(
                codec("OMX.qcom.video.decoder.hevcswvdec") { mime = hevc },
                codec("c2.vendor.hevc") { mime = hevc },
            )
            first(helper, hevc)
        }
        rows.check("the Samsung HEVC software decoder stays out", "c2.vendor.hevc") {
            val helper = helper(DeviceBuild(hardware = "ranchu"))
            installCodecs(
                codec("OMX.SEC.hevc.sw.dec") { mime = hevc },
                codec("c2.vendor.hevc") { mime = hevc },
            )
            first(helper, hevc)
        }

        rows.verify()
    }

    @Test
    fun `an old Adreno blacklists the Qualcomm HEVC decoder that a new one takes`() {
        val rows = Rows()

        rows.check("Adreno 306", "c2.vendor.hevc") {
            val helper = helper(gl = GlFacts(GlFacts.GL_3_0, "Adreno (TM) 306"))
            installCodecs(
                codec("OMX.qcom.video.decoder.hevc") { mime = hevc },
                codec("c2.vendor.hevc") { mime = hevc },
            )
            first(helper, hevc)
        }
        rows.check("Adreno 640", "OMX.qcom.video.decoder.hevc") {
            val helper = helper(gl = GlFacts(GlFacts.GL_3_2, "Adreno (TM) 640"))
            installCodecs(
                codec("OMX.qcom.video.decoder.hevc") { mime = hevc },
                codec("c2.vendor.hevc") { mime = hevc },
            )
            first(helper, hevc)
        }
        rows.check(
            "the blacklist of the old decoder is not for AVC",
            "OMX.qcom.video.decoder.avc",
        ) {
            val helper = helper(gl = GlFacts(GlFacts.GL_3_0, "Adreno (TM) 306"))
            installCodecs(codec("OMX.qcom.video.decoder.avc"))
            first(helper)
        }

        rows.verify()
    }

    @Test
    fun `the probable safe decoder prefers a decoder with FEATURE_LowLatency`() {
        val rows = Rows()

        rows.check("the second has the feature", "c2.vendor.low") {
            val helper = helper()
            installCodecs(codec("c2.vendor.plain"), codec("c2.vendor.low") { lowLatency = true })
            probable(helper)
        }
        rows.check("two with the feature: the first", "c2.vendor.low1") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.plain"),
                codec("c2.vendor.low1") { lowLatency = true },
                codec("c2.vendor.low2") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check("none has it: the first", "c2.vendor.plain1") {
            val helper = helper()
            installCodecs(codec("c2.vendor.plain1"), codec("c2.vendor.plain2"))
            probable(helper)
        }
        rows.check("Android 10 does not look at the feature", "c2.vendor.plain") {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.Q))
            installCodecs(codec("c2.vendor.plain"), codec("c2.vendor.low") { lowLatency = true })
            probable(helper)
        }
        rows.check("no decoder", null) {
            val helper = helper()
            installCodecs()
            probable(helper)
        }
        rows.check("no decoder of the type", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.hevc") {
                    mime = hevc
                    lowLatency = true
                }
            )
            probable(helper)
        }
        rows.check("the type ignores the case", "c2.vendor.low") {
            val helper = helper()
            installCodecs(codec("c2.vendor.low") { lowLatency = true })
            probable(helper, "Video/AVC")
        }
        rows.check("a decoder of two types is found by either type", "c2.vendor.mixed") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.plain"),
                codec("c2.vendor.mixed") {
                    mimes = listOf(hevc, avc)
                    lowLatency = true
                },
            )
            probable(helper)
        }

        rows.verify()
    }

    @Test
    fun `the probable safe decoder skips encoders and aliases`() {
        val rows = Rows()

        rows.check("encoders", "c2.vendor.decoder") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.encoder") {
                    encoder = true
                    lowLatency = true
                },
                codec("c2.vendor.decoder"),
            )
            probable(helper)
        }
        rows.check("aliases from Android 10", "c2.vendor.real") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.alias") {
                    canonicalName = "c2.vendor.real"
                    lowLatency = true
                },
                codec("c2.vendor.real"),
            )
            probable(helper)
        }
        rows.check("aliases are not looked at before Android 10", "c2.vendor.alias") {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.P))
            installCodecs(
                codec("c2.vendor.alias") { canonicalName = "c2.vendor.real" },
                codec("c2.vendor.real"),
            )
            probable(helper)
        }
        rows.verify()
    }

    @Test
    fun `the probable safe decoder skips blacklisted and software only decoders`() {
        val rows = Rows()

        rows.check("the blacklist", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(
                codec("OMX.google.h264.decoder") { lowLatency = true },
                codec("c2.vendor.avc"),
            )
            probable(helper)
        }
        rows.check("software only decoders from Android 10", "c2.vendor.avc") {
            val helper = helper()
            installCodecs(
                codec("c2.android.avc.decoder") {
                    softwareOnly = true
                    lowLatency = true
                },
                codec("c2.vendor.avc"),
            )
            probable(helper)
        }
        rows.check("the emulator takes software only decoders", "c2.android.avc.decoder") {
            val helper = helper(DeviceBuild(hardware = "ranchu"))
            installCodecs(
                codec("c2.android.avc.decoder") {
                    softwareOnly = true
                    lowLatency = true
                }
            )
            probable(helper)
        }
        rows.check("only blacklisted decoders", null) {
            val helper = helper()
            installCodecs(codec("OMX.google.h264.decoder"), codec("AVCDecoder"))
            probable(helper)
        }

        rows.verify()
    }

    @Test
    fun `the probable safe decoder checks the required profile`() {
        val high = CodecProfileLevel.AVCProfileHigh
        val baseline = CodecProfileLevel.AVCProfileBaseline
        val main = CodecProfileLevel.AVCProfileMain
        val rows = Rows()

        rows.check("the second has the profile", "c2.vendor.high") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.baseline") { profiles = listOf(baseline) },
                codec("c2.vendor.high") { profiles = listOf(baseline, high) },
            )
            probable(helper, profile = high)
        }
        rows.check("the first has the profile", "c2.vendor.baseline") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.baseline") { profiles = listOf(baseline, high) },
                codec("c2.vendor.high") { profiles = listOf(high) },
            )
            probable(helper, profile = high)
        }
        rows.check("none has the profile", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.baseline") { profiles = listOf(baseline) },
                codec("c2.vendor.high") {
                    profiles = listOf(high)
                    lowLatency = true
                },
            )
            probable(helper, profile = main)
        }
        rows.verify()
    }

    @Test
    fun `the probable safe decoder takes the profile and the feature together`() {
        val high = CodecProfileLevel.AVCProfileHigh
        val baseline = CodecProfileLevel.AVCProfileBaseline
        val rows = Rows()

        rows.check("without a required profile the first decoder is enough", "c2.vendor.baseline") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.baseline") { profiles = listOf(baseline) },
                codec("c2.vendor.high") { profiles = listOf(high) },
            )
            probable(helper, profile = -1)
        }
        rows.check("the profile of a decoder with the feature comes first", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.plain") { profiles = listOf(high) },
                codec("c2.vendor.low") {
                    profiles = listOf(high)
                    lowLatency = true
                },
            )
            probable(helper, profile = high)
        }
        rows.check(
            "a feature decoder without the profile gives way to the second round",
            "c2.vendor.plain",
        ) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.low") {
                    profiles = listOf(baseline)
                    lowLatency = true
                },
                codec("c2.vendor.plain") { profiles = listOf(high) },
            )
            probable(helper, profile = high)
        }

        rows.verify()
    }

    @Test
    fun `the probable safe decoder reads the capabilities of a decoder once per round`() {
        val rows = Rows()

        rows.check("a decoder with the feature is read once", 1) {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(
                codec("c2.vendor.low") {
                    lowLatency = true
                    capabilityReads = reads
                }
            )
            probable(helper)
            reads.get()
        }
        rows.check("a decoder without it is read once in each of the two rounds", 2) {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(codec("c2.vendor.plain") { capabilityReads = reads })
            probable(helper)
            reads.get()
        }
        rows.check("Android 10 does not look at the feature, so one read in each round", 2) {
            val helper = helper(DeviceBuild(sdk = Build.VERSION_CODES.Q))
            val reads = AtomicInteger()
            installCodecs(codec("c2.vendor.plain") { capabilityReads = reads })
            probable(helper)
            reads.get()
        }
        rows.check("a required profile does not read them again", 1) {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(
                codec("c2.vendor.low") {
                    lowLatency = true
                    capabilityReads = reads
                }
            )
            probable(helper, profile = CodecProfileLevel.AVCProfileHigh)
            reads.get()
        }

        rows.verify()
    }

    // A decoder lists a type once per spelling, so a decoder that lists the type twice lists it in
    // two cases; the framework sorts the types, so the upper case one comes first.
    private val twice = listOf("video/avc", "VIDEO/AVC")

    @Test
    fun `a decoder that lists the type twice is examined once per listing`() {
        val high = CodecProfileLevel.AVCProfileHigh
        val baseline = CodecProfileLevel.AVCProfileBaseline
        val rows = Rows()

        rows.check("a required profile that fails reads each listing in each round", 4) {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(
                codec("c2.vendor.twice") {
                    mimes = twice
                    lowLatency = true
                    profiles = listOf(baseline)
                    capabilityReads = reads
                }
            )
            probable(helper, profile = high)
            reads.get()
        }
        rows.check("a required profile that fails leaves no answer", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.twice") {
                    mimes = twice
                    profiles = listOf(baseline)
                }
            )
            probable(helper, profile = high)
        }
        rows.check("the first listing that qualifies ends the search", 1) {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(
                codec("c2.vendor.twice") {
                    mimes = twice
                    lowLatency = true
                    capabilityReads = reads
                }
            )
            probable(helper)
            reads.get()
        }
        rows.check("a decoder without the feature is read twice in round 1", 3) {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(
                codec("c2.vendor.twice") {
                    mimes = twice
                    capabilityReads = reads
                }
            )
            probable(helper)
            reads.get()
        }

        rows.verify()
    }

    @Test
    fun `a decoder that lists the type in another case is found and read with its own spelling`() {
        val upper = "VIDEO/AVC"
        val high = CodecProfileLevel.AVCProfileHigh
        val rows = Rows()

        rows.check("the first decoder", "c2.vendor.upper") {
            val helper = helper()
            installCodecs(codec("c2.vendor.upper") { mime = upper })
            first(helper)
        }
        rows.check("the probable safe decoder", "c2.vendor.upper") {
            val helper = helper()
            installCodecs(codec("c2.vendor.upper") { mime = upper })
            probable(helper)
        }
        rows.check(
            "the probable safe decoder takes its feature and its profile",
            "c2.vendor.upper",
        ) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.upper") {
                    mime = upper
                    lowLatency = true
                    profiles = listOf(high)
                }
            )
            probable(helper, profile = high)
        }
        rows.check("a decoder that reads leaves no answer when all throw", null) {
            val helper = helper()
            installCodecs(codec("c2.vendor.upper") { mime = upper })
            allThrow(helper)
        }
        rows.check("a decoder that throws is the answer when all throw", "c2.vendor.upper") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.upper") {
                    mime = upper
                    brokenCapabilities = true
                }
            )
            allThrow(helper)
        }

        rows.verify()
    }

    @Test
    fun `a decoder that throws for its capabilities is skipped and the search goes on`() {
        val rows = Rows()

        rows.check("the first decoder is the one that throws", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") { brokenCapabilities = true },
                codec("c2.vendor.low") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check("a later decoder throws and the one after it has the feature", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.plain"),
                codec("c2.vendor.buggy") { brokenCapabilities = true },
                codec("c2.vendor.low") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check("a blacklisted decoder that throws is never asked", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("OMX.google.h264.decoder") { brokenCapabilities = true },
                codec("c2.vendor.low") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check(
            "a blacklisted decoder that throws is skipped before its capabilities are read",
            "c2.vendor.low",
        ) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.plain"),
                codec("OMX.google.h264.decoder") { brokenCapabilities = true },
                codec("c2.vendor.low") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check("a decoder that throws is asked again in the second round", "c2.vendor.plain") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") { brokenCapabilities = true },
                codec("c2.vendor.plain"),
            )
            probable(helper)
        }
        rows.verify()
    }

    @Test
    fun `a decoder that throws for its capabilities is no fallback and keeps the profile`() {
        val high = CodecProfileLevel.AVCProfileHigh
        val baseline = CodecProfileLevel.AVCProfileBaseline
        val rows = Rows()

        rows.check("a decoder that throws is no fallback when the others are blacklisted", null) {
            val helper = helper()
            installCodecs(
                codec("OMX.google.h264.decoder"),
                codec("c2.vendor.avc") { brokenCapabilities = true },
            )
            probable(helper)
        }
        rows.check("the only decoder throws", null) {
            val helper = helper()
            installCodecs(codec("c2.vendor.buggy") { brokenCapabilities = true })
            probable(helper, profile = high)
        }
        rows.check(
            "the search keeps the required profile after a decoder that throws",
            "c2.vendor.high",
        ) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") { brokenCapabilities = true },
                codec("c2.vendor.baseline") { profiles = listOf(baseline) },
                codec("c2.vendor.high") { profiles = listOf(high) },
            )
            probable(helper, profile = high)
        }
        rows.check(
            "a decoder that throws between two without the profile still ends on the third",
            "c2.vendor.high",
        ) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.baseline") { profiles = listOf(baseline) },
                codec("c2.vendor.buggy") { brokenCapabilities = true },
                codec("c2.vendor.high") { profiles = listOf(high) },
            )
            probable(helper, profile = high)
        }

        rows.verify()
    }

    @Test
    fun `a blacklisted decoder is never asked for its capabilities`() {
        val rows = Rows()
        fun readsOfTheBlacklisted(search: (HelperHandle) -> Unit): Int {
            val helper = helper()
            val reads = AtomicInteger()
            installCodecs(codec("OMX.google.h264.decoder") { capabilityReads = reads })
            search(helper)
            return reads.get()
        }

        rows.check("the probable safe decoder", 0) { readsOfTheBlacklisted { probable(it) } }
        rows.check("when all throw", 0) { readsOfTheBlacklisted { allThrow(it) } }

        rows.verify()
    }

    @Test
    fun `the second round reads the codec list of the device again`() {
        val helper = helper()
        installCodecs(codec("c2.vendor.first"))
        // The list changes when the first round skips its only decoder.
        val change =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.message.startsWith("Skipping decoder that lacks")) {
                        installCodecs(codec("c2.vendor.second"))
                    }
                }

                override fun flush() = Unit

                override fun close() = Unit
            }
        val logger = Logger.getLogger("com.limelight.LimeLog")
        logger.addHandler(change)
        val chosen =
            try {
                probable(helper)
            } finally {
                logger.removeHandler(change)
            }

        assertThat(chosen).isEqualTo("c2.vendor.second")
    }

    private fun allThrow(helper: HelperHandle, mime: String = avc) =
        (helper.call("findDecoderWhenAllThrow", mime) as MediaCodecInfo?)?.name

    @Test
    fun `when every decoder of the type throws for its capabilities the first of them is the answer`() {
        val rows = Rows()

        rows.check("the only decoder throws", "c2.vendor.buggy") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") {
                    mime = hevc
                    brokenCapabilities = true
                }
            )
            allThrow(helper, hevc)
        }
        rows.check("the first of two that throw", "c2.vendor.first") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.first") { brokenCapabilities = true },
                codec("c2.vendor.second") { brokenCapabilities = true },
            )
            allThrow(helper)
        }
        rows.check(
            "a blacklisted decoder that reads does not stop the one that throws",
            "c2.vendor.buggy",
        ) {
            val helper = helper()
            installCodecs(
                codec("OMX.google.h264.decoder"),
                codec("c2.vendor.buggy") { brokenCapabilities = true },
            )
            allThrow(helper)
        }

        rows.verify()
    }

    @Test
    fun `a decoder that reads, or that the search never takes, leaves no answer`() {
        val rows = Rows()

        rows.check("a decoder that reads after one that throws", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") { brokenCapabilities = true },
                codec("c2.vendor.reads"),
            )
            allThrow(helper)
        }
        rows.check("a decoder that reads before one that throws", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.reads"),
                codec("c2.vendor.buggy") { brokenCapabilities = true },
            )
            allThrow(helper)
        }
        rows.check("no decoder at all", null) {
            val helper = helper()
            installCodecs()
            allThrow(helper)
        }
        rows.check("only a decoder of another type throws", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.hevc") {
                    mime = hevc
                    brokenCapabilities = true
                }
            )
            allThrow(helper)
        }
        rows.check("an encoder that throws does not count", null) {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.encoder") {
                    encoder = true
                    brokenCapabilities = true
                }
            )
            allThrow(helper)
        }
        rows.check("a blacklisted decoder that throws does not count", null) {
            val helper = helper()
            installCodecs(codec("OMX.google.h264.decoder") { brokenCapabilities = true })
            allThrow(helper)
        }

        rows.verify()
    }

    @Test
    @Config(shadows = [ShadowBrokenFeatureCheckCapabilities::class])
    fun `a decoder whose feature check throws lacks the feature and the search goes on`() {
        val high = CodecProfileLevel.AVCProfileHigh
        val baseline = CodecProfileLevel.AVCProfileBaseline
        val rows = Rows()

        rows.check("the first decoder is the one that throws", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") { brokenFeatureCheck = true },
                codec("c2.vendor.low") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check("a later decoder throws and the one after it has the feature", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.plain"),
                codec("c2.vendor.buggy") { brokenFeatureCheck = true },
                codec("c2.vendor.low") { lowLatency = true },
            )
            probable(helper)
        }
        rows.check("the decoder that throws is the second round's choice", "c2.vendor.buggy") {
            val helper = helper()
            installCodecs(codec("c2.vendor.buggy") { brokenFeatureCheck = true })
            probable(helper)
        }
        rows.check("a decoder that throws leaves the required profile in force", "c2.vendor.low") {
            val helper = helper()
            installCodecs(
                codec("c2.vendor.buggy") {
                    brokenFeatureCheck = true
                    profiles = listOf(high)
                },
                codec("c2.vendor.baseline") {
                    lowLatency = true
                    profiles = listOf(baseline)
                },
                codec("c2.vendor.low") {
                    lowLatency = true
                    profiles = listOf(high)
                },
            )
            probable(helper, profile = high)
        }

        rows.verify()
    }
}
