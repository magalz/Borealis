package com.limelight.binding.input.reflection

import com.google.common.truth.Truth.assertThat
import com.limelight.binding.input.ControllerHandler
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogTag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The hidden `isExternal` of Android 9, asked of classes that fail in each way the reflected call
 * can. They live outside the handler's package, so that a class that is not public is out of its
 * reach, as it would be for the framework's.
 */
@RunWith(RobolectricTestRunner::class)
class ReflectedExternalTest {
    @get:Rule val log = RecordingLog()

    class Answering {
        fun isExternal(): Boolean = false
    }

    class Without

    private class Hidden {
        @Suppress("unused") fun isExternal(): Boolean = false
    }

    class Failing {
        fun isExternal(): Boolean = error("cannot say")
    }

    class Wordy {
        fun isExternal(): String = "no"
    }

    private fun assertCountsAsExternal(device: Any, exception: String) {
        assertThat(ControllerHandler.externalByReflection(device)).isTrue()

        val record = log.records.single()
        assertThat(record.tag).isEqualTo(LogTag.INPUT)
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.stackTrace).contains(exception)
    }

    @Test
    fun `an answer is taken as it is, and nothing is logged`() {
        assertThat(ControllerHandler.externalByReflection(Answering())).isFalse()
        assertThat(log.records).isEmpty()
    }

    @Test
    fun `a class without the method counts as external, with a warning`() {
        assertCountsAsExternal(Without(), "NoSuchMethodException")
    }

    @Test
    fun `a method out of reach counts as external, with a warning`() {
        assertCountsAsExternal(Hidden(), "IllegalAccessException")
    }

    @Test
    fun `a method that throws counts as external, with a warning`() {
        assertCountsAsExternal(Failing(), "InvocationTargetException")
    }

    @Test
    fun `an answer that is not a boolean counts as external, with a warning`() {
        assertCountsAsExternal(Wordy(), "ClassCastException")
    }
}
