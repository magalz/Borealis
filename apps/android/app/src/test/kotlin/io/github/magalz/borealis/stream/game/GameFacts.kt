package io.github.magalz.borealis.stream.game

import android.os.Looper
import android.os.Message
import com.google.common.truth.Truth.assertThat
import com.limelight.nvstream.ConnectionContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.StreamConfiguration
import io.github.magalz.borealis.stream.RecordingStreamActions
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.StreamSession
import io.github.magalz.borealis.stream.streamingSession
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers

/** The stream session that the activity reports to. */
internal val GameRig.session: StreamSession
    get() = field("streamSession")

/**
 * Puts a streaming session whose actions only record in the place of the session of the activity,
 * and returns the actions. The real actions send the quit or the disconnect to the host through
 * Hilt, which the rig does not have.
 */
internal fun GameRig.recordSession(): RecordingStreamActions =
    RecordingStreamActions().also {
        ReflectionHelpers.setField(game, "streamSession", streamingSession(actions = it))
    }

/** What the stream chrome shows now. */
internal val GameRig.phase: StreamPhase
    get() = session.state.value.phase

/** The connection that the activity built. */
internal val GameRig.connection: NvConnection
    get() = field("conn")

/**
 * What the connection knows about the start it will make: the host, the certificate, the stream.
 */
internal val GameRig.connectionContext: ConnectionContext
    get() = ReflectionHelpers.getField(connection, "context")

/** The stream that the activity asked the connection for. */
internal val GameRig.streamConfiguration: StreamConfiguration
    get() = checkNotNull(connectionContext.streamConfig)

/** How many messages of the USB driver service wait in the queue of the main looper. */
internal fun serviceMessagesPending(): Int {
    var pending = 0
    var message = ReflectionHelpers.getField<Message?>(Looper.getMainLooper().queue, "mMessages")
    while (message != null) {
        if (message.callback?.javaClass?.name?.contains("UsbDriverService") == true) pending++
        message = ReflectionHelpers.getField<Message?>(message, "next")
    }
    return pending
}

/** The toasts that were shown, as a whole: no other, and each one with this text. */
internal fun assertToasts(vararg texts: String) {
    assertThat(ShadowToast.shownToastCount()).isEqualTo(texts.size)
    texts.forEach { assertThat(ShadowToast.showedToast(it)).isTrue() }
}
