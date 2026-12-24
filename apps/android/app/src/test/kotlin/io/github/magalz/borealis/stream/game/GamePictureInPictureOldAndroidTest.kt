package io.github.magalz.borealis.stream.game

import android.app.Activity
import android.app.Application
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.ANDROID_9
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
 * Leaving the stream before Android 11, where the activity enters picture-in-picture itself, in
 * `onUserLeaveHint`.
 */
@Config(
    sdk = [ANDROID_9],
    shadows =
        [
            ShadowRecordingBridge::class,
            GamePictureInPictureOldAndroidTest.RefusingPictureInPicture::class,
        ],
)
internal class GamePictureInPictureOldAndroidTest : GameTestBase() {
    @get:Rule val log = RecordingLog()

    @Before
    fun grantTheReceiverPermission() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(application)
            .grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    @Test
    fun `picture-in-picture that the system refuses on leaving is a warning, not a crash`() {
        rig.preference("checkbox_enable_pip", true)
        rig.feature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        rig.create()
        rig.game.connectionStarted()
        ShadowLooper.idleMainLooper()
        assertThat(rig.field<Boolean>("autoEnterPip")).isTrue()
        log.records.clear()

        rig.game.onUserLeaveHint()

        val record = log.records.single { it.tag == LogTag.APP && it.level >= LogLevel.WARN }
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.message).isEqualTo("Cannot enter picture-in-picture mode.")
        assertThat(record.stackTrace).startsWith("java.lang.IllegalStateException")
        assertThat(record.stackTrace).contains(REFUSAL)
    }

    /**
     * The activity of Robolectric, except that entering picture-in-picture throws, as it has on
     * some Samsung devices.
     */
    @Implements(Activity::class)
    class RefusingPictureInPicture : ShadowActivity() {
        @Implementation
        override fun enterPictureInPictureMode(params: PictureInPictureParams): Boolean =
            throw IllegalStateException(REFUSAL)
    }

    private companion object {
        const val REFUSAL = "the device refuses picture-in-picture"
    }
}
