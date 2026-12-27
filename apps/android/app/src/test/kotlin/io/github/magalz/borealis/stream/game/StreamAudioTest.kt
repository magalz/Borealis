package io.github.magalz.borealis.stream.game

import com.google.common.truth.Truth.assertThat
import com.limelight.StreamAudio
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.stream.AudioOutput
import io.github.magalz.borealis.stream.AudioOutputs
import org.junit.Rule
import org.junit.Test

/**
 * What [StreamAudio] does with audio settings that the settings screen never gives the activity.
 */
internal class StreamAudioTest : GameTestBase() {
    @get:Rule val log = RecordingLog()

    private val twoChannels = AudioOutput(channelCount = 2, bluetooth = false)

    private fun askedOfTheHost(setting: MoonBridge.AudioConfiguration?) =
        StreamAudio(
                AudioOutputs(rig.application),
                twoChannels,
                PreferenceConfiguration().apply { audioConfiguration = setting },
                session = { error("The configuration reads no session") },
                stopRan = { false },
            )
            .audioConfigurationFor(twoChannels)

    @Test
    fun `settings that name no audio ask the host for none`() {
        assertThat(askedOfTheHost(null)).isNull()
    }

    @Test
    fun `a fallback from a layout of 4 channels logs how many channels were asked for`() {
        val asked = askedOfTheHost(MoonBridge.AudioConfiguration(QUAD_CHANNELS, QUAD_MASK))

        assertThat(asked).isSameInstanceAs(MoonBridge.AUDIO_CONFIGURATION_STEREO)
        assertThat(log.records.single().fields)
            .containsExactly("asked" to "4 channels", "used" to "stereo")
    }

    private companion object {
        const val QUAD_CHANNELS = 4
        const val QUAD_MASK = 0x33
    }
}
