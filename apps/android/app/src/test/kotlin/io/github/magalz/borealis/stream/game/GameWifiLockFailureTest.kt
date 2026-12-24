package io.github.magalz.borealis.stream.game

import android.net.wifi.WifiManager
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import org.junit.Rule
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWifiManager

/**
 * A Wi-Fi lock that the device refuses, as some Samsung devices do although the app has the
 * permission: the stream is built without it, and the refusal is logged.
 */
@Config(shadows = [ShadowRecordingBridge::class, GameWifiLockFailureTest.RefusingWifiLock::class])
internal class GameWifiLockFailureTest : GameTestBase() {
    @get:Rule val log = RecordingLog()

    @Test
    fun `a Wi-Fi lock that is refused is a warning, and the activity goes on and ends`() {
        rig.create()

        val record = log.records.single { it.tag == LogTag.APP && it.level >= LogLevel.WARN }
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.message).isEqualTo("Cannot acquire the Wi-Fi locks.")
        assertThat(record.stackTrace).startsWith("java.lang.SecurityException")
        assertThat(record.stackTrace).contains(REFUSAL)
        assertThat(rig.game.isFinishing).isFalse()

        rig.destroyActivity()
    }

    /** The lock of Robolectric, except that it cannot be taken. */
    @Implements(WifiManager.WifiLock::class)
    class RefusingWifiLock : ShadowWifiManager.ShadowWifiLock() {
        @Implementation override fun acquire(): Unit = throw SecurityException(REFUSAL)
    }

    private companion object {
        const val REFUSAL = "the device refuses the lock"
    }
}
