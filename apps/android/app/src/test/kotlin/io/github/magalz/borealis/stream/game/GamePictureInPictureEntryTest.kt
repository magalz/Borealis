package io.github.magalz.borealis.stream.game

import android.app.Application
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.limelight.Game
import io.github.magalz.borealis.testing.ANDROID_10
import io.github.magalz.borealis.testing.ANDROID_11
import io.github.magalz.borealis.testing.ANDROID_12
import io.github.magalz.borealis.testing.ANDROID_15
import io.github.magalz.borealis.testing.ANDROID_9
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The way to picture-in-picture on each Android version: the activity enters when the user leaves
 * on Android 9 and 10 and when the system asks on Android 11, and from Android 12 the system enters
 * by the parameters that the activity sets.
 */
internal class GamePictureInPictureEntryTest : GameTestBase() {
    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    private fun created(): Game {
        rig.preference("checkbox_enable_pip", true)
        rig.feature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        return rig.create()
    }

    private fun connected(): Game {
        val game = created()
        game.connectionStarted()
        ShadowLooper.idleMainLooper()
        return game
    }

    @Test
    @Config(sdk = [ANDROID_9, ANDROID_10])
    fun `before Android 11 leaving a connected stream enters`() {
        val game = connected()

        game.onUserLeaveHint()

        assertThat(game.isInPictureInPictureMode).isTrue()
    }

    @Test
    @Config(sdk = [ANDROID_9])
    fun `leaving before the stream connected does not enter`() {
        val game = created()

        game.onUserLeaveHint()

        assertThat(game.isInPictureInPictureMode).isFalse()
    }

    @Test
    @Config(sdk = [ANDROID_9])
    fun `leaving does not enter while a USB permission prompt is up, and does once it closed`() {
        val game = connected()
        game.onUsbPermissionPromptStarting()

        game.onUserLeaveHint()

        assertThat(game.isInPictureInPictureMode).isFalse()
        game.onUsbPermissionPromptCompleted()
        game.onUserLeaveHint()
        assertThat(game.isInPictureInPictureMode).isTrue()
    }

    @Test
    @Config(sdk = [ANDROID_11])
    fun `on Android 11 leaving does not enter, and the request of the system does`() {
        val game = connected()

        game.onUserLeaveHint()

        assertThat(game.isInPictureInPictureMode).isFalse()
        assertThat(game.onPictureInPictureRequested()).isTrue()
        assertThat(game.isInPictureInPictureMode).isTrue()
    }

    @Test
    @Config(sdk = [ANDROID_11])
    fun `on Android 11 a request before the stream connected is answered yes and does not enter`() {
        val game = created()

        assertThat(game.onPictureInPictureRequested()).isTrue()
        assertThat(game.isInPictureInPictureMode).isFalse()
    }

    @Test
    @Config(sdk = [ANDROID_12])
    fun `on Android 12 the connection sets parameters that let the system enter`() {
        rig.preference("checkbox_enable_pip", true)
        val parameters = rig.recordPictureInPicture()
        rig.create()

        val connection = runCatching { rig.game.connectionStarted() }

        assertThat(connection.exceptionOrNull()).isNull()
        assertThat(parameters.map { it.isAutoEnterEnabled }).containsExactly(true)
    }

    @Test
    @Config(sdk = [ANDROID_9, ANDROID_11, ANDROID_15])
    fun `an activity without an app id takes the calls of the window and of USB and is destroyed`() {
        rig.preference("checkbox_enable_pip", true)
        rig.create(GameIntent(appId = null))

        val calls = runCatching {
            rig.game.onUserLeaveHint()
            rig.game.onPictureInPictureRequested()
            rig.game.onMultiWindowModeChanged(true, Configuration())
            rig.game.onMultiWindowModeChanged(false, Configuration())
            rig.game.onUsbPermissionPromptStarting()
            rig.game.onUsbPermissionPromptCompleted()
            rig.destroyActivity()
        }

        assertThat(calls.exceptionOrNull()).isNull()
        assertThat(rig.game.isDestroyed).isTrue()
    }
}
