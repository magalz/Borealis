package io.github.magalz.borealis.stream.game

import android.app.Application
import android.app.PictureInPictureParams
import android.util.Rational
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.AuditType
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.stream.StartStage
import io.github.magalz.borealis.stream.StreamPhase
import io.github.magalz.borealis.stream.game.session.GameModeRecorder
import io.github.magalz.borealis.stream.game.session.GameModes
import io.github.magalz.borealis.testing.ANDROID_12
import io.github.magalz.borealis.testing.ANDROID_15
import java.lang.reflect.Proxy
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * The check that Android makes on the ratio of a picture-in-picture window, which Robolectric does
 * not make: outside the limits that AOSP ships, the call throws, with the text of Android. A
 * [failure] is thrown instead by every call, and a check that is not [armed] lets every call pass.
 */
internal class AndroidRatioLimits {
    val refused = CopyOnWriteArrayList<Rational>()
    var armed = true
    var failure: RuntimeException? = null

    fun check(call: String, params: PictureInPictureParams) {
        if (!armed) return
        failure?.let { throw it }
        val ratio = ratioOf(params)
        if (ratio.toFloat() !in NARROWEST..WIDEST) {
            refused += ratio
            throw IllegalArgumentException(
                String.format(
                    Locale.ROOT,
                    "%s: Aspect ratio is too extreme (must be between %f and %f).",
                    call,
                    NARROWEST,
                    WIDEST,
                )
            )
        }
    }

    companion object {
        private const val NARROWEST = 0.41841004184f
        private const val WIDEST = 2.39f

        /** By the field: before Android 13 the getter of this name answers a float. */
        fun ratioOf(params: PictureInPictureParams): Rational =
            ReflectionHelpers.getField(params, "mAspectRatio")
    }
}

/**
 * A stream size that Android refuses as the ratio of the window, from Android 12, where the
 * connection, the USB permission prompt and the stop each set the parameters.
 */
@Config(sdk = [ANDROID_12, ANDROID_15])
internal class GamePictureInPictureRefusalTest : GameTestBase() {
    @get:Rule val log = RecordingLog()

    private val android = AndroidRatioLimits()

    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    /** The rig stops the stream as it ends, which sets the parameters once more. */
    @After
    fun letTheRigEnd() {
        android.armed = false
    }

    /**
     * Sets up a stream of [resolution] with picture-in-picture on, and answers the parameters that
     * Android accepted.
     */
    private fun pictureInPictureAt(resolution: String): List<PictureInPictureParams> {
        rig.preference("checkbox_enable_pip", true)
        rig.preference("list_resolution", resolution)
        val accepted = rig.recordPictureInPicture()
        refuseByRatio()
        return accepted
    }

    /** Puts [android] in front of the stand-in of the rig, which records what passes. */
    private fun refuseByRatio() {
        val singleton =
            ReflectionHelpers.getStaticField<Any>(
                Class.forName("android.app.ActivityClient"),
                "INTERFACE_SINGLETON",
            )
        val record = ReflectionHelpers.getField<Any>(singleton, "mInstance")
        val contract = Class.forName("android.app.IActivityClientController")
        val refusing =
            Proxy.newProxyInstance(contract.classLoader, arrayOf(contract)) { _, method, args ->
                if (method.name == "setPictureInPictureParams") {
                    android.check(method.name, args[1] as PictureInPictureParams)
                }
                method.invoke(record, *args.orEmpty())
            }
        ReflectionHelpers.setField(singleton, "mInstance", refusing)
    }

    private fun assertWarnings(count: Int) {
        val warnings =
            log.records.filter { it.tag == LogTag.APP && "picture-in-picture" in it.message }
        assertThat(warnings.map { it.level to it.message })
            .isEqualTo(List(count) { LogLevel.WARN to REFUSED })
        warnings.forEach {
            assertThat(it.stackTrace).startsWith("java.lang.IllegalArgumentException")
            assertThat(it.stackTrace).contains("Aspect ratio is too extreme")
        }
    }

    private fun assertConnectsWithoutParameters(resolution: String, ratio: Rational) {
        val accepted = pictureInPictureAt(resolution)
        rig.create()

        val connection = runCatching { rig.game.connectionStarted() }

        assertThat(connection.exceptionOrNull()).isNull()
        assertThat(rig.phase).isEqualTo(StreamPhase.Starting(StartStage.FIRST_FRAME))
        assertThat(rig.audit.map { it.type }).containsExactly(AuditType.SESSION_START)
        assertThat(android.refused).containsExactly(ratio)
        assertThat(accepted).isEmpty()
        assertWarnings(1)
    }

    @Test
    fun `a stream too wide for the window connects, and no parameters are accepted`() {
        assertConnectsWithoutParameters("2316x904", Rational(2316, 904))
    }

    @Test
    fun `a stream too tall for the window connects, and no parameters are accepted`() {
        assertConnectsWithoutParameters("904x2316", Rational(904, 2316))
    }

    @Test
    fun `a USB permission prompt before the connection leaves a refused window alone`() {
        val accepted = pictureInPictureAt("2316x904")
        rig.create()

        val prompt = runCatching {
            rig.game.onUsbPermissionPromptStarting()
            rig.game.onUsbPermissionPromptCompleted()
        }

        assertThat(prompt.exceptionOrNull()).isNull()
        assertThat(android.refused).hasSize(2)
        assertThat(accepted).isEmpty()
        assertWarnings(2)
    }

    @Test
    fun `a USB permission prompt during the stream leaves a refused window alone`() {
        val accepted = pictureInPictureAt("2316x904")
        rig.create()

        val prompt = runCatching {
            rig.game.connectionStarted()
            rig.game.onUsbPermissionPromptStarting()
            rig.game.onUsbPermissionPromptCompleted()
        }

        assertThat(prompt.exceptionOrNull()).isNull()
        assertThat(android.refused).hasSize(3)
        assertThat(accepted).isEmpty()
        assertWarnings(3)
    }

    @Test
    @Config(sdk = [ANDROID_15])
    fun `the stop of a stream with a refused window runs to its end`() {
        val accepted = pictureInPictureAt("2316x904")
        rig.streaming()
        val modes = GameModeRecorder().also { it.install(rig.game) }

        val stop = runCatching { rig.stop() }

        assertThat(stop.exceptionOrNull()).isNull()
        // Both come after the parameters in the stop: the game mode and the connection thread.
        assertThat(modes.calls).contains(GameModes.ENDED)
        assertThat(ShadowRecordingBridge.named("stopConnection")).hasSize(1)
        assertThat(android.refused).hasSize(2)
        assertThat(accepted).isEmpty()
        assertWarnings(2)
    }

    @Test
    fun `a stream that Android takes as a ratio sets its parameters`() {
        val accepted = pictureInPictureAt("1920x1080")
        rig.create()

        rig.game.connectionStarted()

        assertThat(accepted.map { AndroidRatioLimits.ratioOf(it) to it.isAutoEnterEnabled })
            .containsExactly(Rational(16, 9) to true)
        assertWarnings(0)
    }

    @Test
    fun `a failure of another kind from setting the parameters is not swallowed`() {
        pictureInPictureAt("1920x1080")
        rig.create()
        android.failure = IllegalStateException(OTHER_FAILURE)

        val thrown =
            assertThrows(IllegalStateException::class.java) { rig.game.connectionStarted() }

        assertThat(thrown).hasMessageThat().isEqualTo(OTHER_FAILURE)
    }

    private companion object {
        const val REFUSED = "Cannot set the picture-in-picture parameters."
        const val OTHER_FAILURE = "the activity cannot enter picture-in-picture"
    }
}
