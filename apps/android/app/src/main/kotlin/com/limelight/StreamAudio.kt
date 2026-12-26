package com.limelight

import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import io.github.magalz.borealis.logging.BorealisLog
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.AudioOutput
import io.github.magalz.borealis.stream.AudioOutputs
import io.github.magalz.borealis.stream.StreamNotice
import io.github.magalz.borealis.stream.StreamSession
import io.github.magalz.borealis.stream.SurroundLayout

// Where the sound of this stream goes and what the viewer is told about it.
internal class StreamAudio(
    // BOREALIS: where the audio goes; while the stream runs it tells when that moves to a Bluetooth
    // output (audio)
    private val audioOutputs: AudioOutputs,
    startOutput: AudioOutput,
    private val prefConfig: PreferenceConfiguration,
    private val session: () -> StreamSession,
    private val stopRan: () -> Boolean,
) {
    // BOREALIS: the configuration that the settings asked for, when the stream asked the host for
    // stereo because the output has two channels; null when it asked for what the settings say.
    // Decided at the start; the notices of the stream read it (audio)
    private var stereoFallback: MoonBridge.AudioConfiguration? = null

    // BOREALIS: the audio went to a Bluetooth output when the stream started (audio)
    private val startedOnBluetooth = startOutput.bluetooth

    // BOREALIS: the audio goes to a Bluetooth output now. The route listener sets it on the main
    // thread; the perf sink reads it on the video thread (audio)
    @Volatile
    var audioOnBluetooth = startedOnBluetooth
        private set

    // BOREALIS: a 2-channel output gets stereo from the host when the settings ask for 5.1 or
    // 7.1: a track for more channels on it leaves the fast path of the audio mixer and adds
    // latency. The setting is kept when the output has more channels or does not say (audio)
    fun audioConfigurationFor(output: AudioOutput): MoonBridge.AudioConfiguration? {
        val asked = prefConfig.audioConfiguration
        val stereo = MoonBridge.AUDIO_CONFIGURATION_STEREO
        val channels = output.channelCount
        val stereoOutput = channels != null && channels <= stereo.channelCount
        if (asked == null || !stereoOutput || asked.channelCount <= stereo.channelCount) {
            return asked
        }

        stereoFallback = asked
        val label =
            when (asked) {
                MoonBridge.AUDIO_CONFIGURATION_51_SURROUND -> "5.1"
                MoonBridge.AUDIO_CONFIGURATION_71_SURROUND -> "7.1"
                else -> "${asked.channelCount} channels"
            }
        BorealisLog.i(
            LogTag.APP,
            "audio output has two channels, stereo asked of the host",
            "asked" to label,
            "used" to "stereo",
        )
        return stereo
    }

    // BOREALIS: tells the viewer what the audio start decided and, while the stream runs, each
    // time the sound moves to a Bluetooth output. Called once, on the main thread, when the
    // connection is up and the stop has not run: the card of a notice waits for the stream on
    // screen, so nothing is lost by giving the notices before the first frame. The listener reads
    // the session when it runs, and a stop closes it. It also keeps audioOnBluetooth, which the
    // snapshots of the overlay carry (audio)
    fun announceAudio() {
        stereoFallback?.let {
            session().notify(StreamNotice.StereoFallback(surroundLayout(it)))
        }
        if (startedOnBluetooth) session().notify(StreamNotice.BluetoothOutput)
        audioOutputs.onChange { output ->
            if (stopRan()) return@onChange
            if (output.bluetooth && !audioOnBluetooth) {
                session().notify(StreamNotice.BluetoothOutput)
            }
            audioOnBluetooth = output.bluetooth
        }
    }

    // The configurations that the settings offer above stereo are 5.1 and 7.1
    private fun surroundLayout(asked: MoonBridge.AudioConfiguration): SurroundLayout =
        if (asked == MoonBridge.AUDIO_CONFIGURATION_71_SURROUND) {
            SurroundLayout.SURROUND_7_1
        } else {
            SurroundLayout.SURROUND_5_1
        }

    fun close() = audioOutputs.close()
}
