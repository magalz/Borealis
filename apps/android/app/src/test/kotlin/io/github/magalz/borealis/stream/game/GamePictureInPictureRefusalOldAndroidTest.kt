package io.github.magalz.borealis.stream.game

import android.app.Activity
import android.app.Application
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.util.Rational
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.Game
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.ANDROID_10
import io.github.magalz.borealis.testing.ANDROID_11
import io.github.magalz.borealis.testing.ANDROID_9
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowActivity
import org.robolectric.shadows.ShadowLooper

/**
 * A stream size that Android refuses as the ratio of the window, before Android 12, where the
 * activity enters picture-in-picture itself.
 */
@Config(
    sdk = [ANDROID_11],
    shadows =
        [
            ShadowRecordingBridge::class,
            GamePictureInPictureRefusalOldAndroidTest.LimitedActivity::class,
        ],
)
internal class GamePictureInPictureRefusalOldAndroidTest : GameTestBase() {
    @get:Rule val log = RecordingLog()

    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        LimitedActivity.android = AndroidRatioLimits()
    }

    @After
    fun letTheRigEnd() {
        LimitedActivity.android.armed = false
    }

    private fun connectedAt(resolution: String): Game {
        rig.preference("checkbox_enable_pip", true)
        rig.preference("list_resolution", resolution)
        rig.feature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        val game = rig.create()
        game.connectionStarted()
        ShadowLooper.idleMainLooper()
        return game
    }

    private fun assertOneWarning() {
        val warning =
            log.records.single { it.tag == LogTag.APP && "picture-in-picture" in it.message }
        assertThat(warning.level).isEqualTo(LogLevel.WARN)
        assertThat(warning.message).isEqualTo("Cannot enter picture-in-picture mode.")
        assertThat(warning.stackTrace).startsWith("java.lang.IllegalArgumentException")
        assertThat(warning.stackTrace).contains("Aspect ratio is too extreme")
    }

    private fun assertRequestLeavesTheStreamAlone(resolution: String, ratio: Rational) {
        val game = connectedAt(resolution)

        val request = runCatching { game.onPictureInPictureRequested() }

        assertThat(request.exceptionOrNull()).isNull()
        assertThat(request.getOrNull()).isTrue()
        assertThat(game.isInPictureInPictureMode).isFalse()
        assertThat(LimitedActivity.android.refused).containsExactly(ratio)
        assertOneWarning()
    }

    @Test
    fun `on Android 11 a request for a window too wide is answered yes and does not enter`() {
        assertRequestLeavesTheStreamAlone("2316x904", Rational(2316, 904))
    }

    @Test
    fun `on Android 11 a request for a window too tall is answered yes and does not enter`() {
        assertRequestLeavesTheStreamAlone("904x2316", Rational(904, 2316))
    }

    @Test
    fun `on Android 11 a request for a window that Android takes enters`() {
        val game = connectedAt("1920x1080")

        assertThat(game.onPictureInPictureRequested()).isTrue()

        assertThat(game.isInPictureInPictureMode).isTrue()
    }

    @Test
    fun `on Android 11 a failure of another kind from entering is not swallowed`() {
        val game = connectedAt("1920x1080")
        LimitedActivity.android.failure = IllegalStateException(OTHER_FAILURE)

        val thrown =
            assertThrows(IllegalStateException::class.java) { game.onPictureInPictureRequested() }

        assertThat(thrown).hasMessageThat().isEqualTo(OTHER_FAILURE)
    }

    @Test
    @Config(sdk = [ANDROID_9, ANDROID_10])
    fun `before Android 11 leaving with a window too wide is warned once and does not enter`() {
        val game = connectedAt("2316x904")

        game.onUserLeaveHint()

        assertThat(game.isInPictureInPictureMode).isFalse()
        assertThat(LimitedActivity.android.refused).containsExactly(Rational(2316, 904))
        assertOneWarning()
    }

    /** The activity of Robolectric, which enters only a window that Android takes. */
    @Implements(Activity::class)
    class LimitedActivity : ShadowActivity() {
        @Implementation
        override fun enterPictureInPictureMode(params: PictureInPictureParams): Boolean {
            android.check("enterPictureInPictureMode", params)
            return super.enterPictureInPictureMode(params)
        }

        companion object {
            var android = AndroidRatioLimits()
        }
    }

    private companion object {
        const val OTHER_FAILURE = "the activity cannot enter picture-in-picture"
    }
}
