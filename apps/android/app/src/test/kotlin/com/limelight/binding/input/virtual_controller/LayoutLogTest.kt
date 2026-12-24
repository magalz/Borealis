package com.limelight.binding.input.virtual_controller

import android.graphics.Canvas
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import io.github.magalz.borealis.connection.ShadowRecordingBridge
import io.github.magalz.borealis.library.RecordingLog
import io.github.magalz.borealis.logging.LogLevel
import io.github.magalz.borealis.logging.LogRecord
import io.github.magalz.borealis.logging.LogTag
import io.github.magalz.borealis.testing.OwnedResources
import org.json.JSONException
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the log says when the saved layout of the on-screen controller cannot be read or written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowRecordingBridge::class])
class LayoutLogTest {
    @get:Rule val owned = OwnedResources()
    @get:Rule val log = RecordingLog()
    private val rig = owned.own(OscRig())

    private fun refresh() {
        rig.settings()
        rig.controller.refreshLayout()
    }

    private fun inputRecords(): List<LogRecord> = log.records.filter { it.tag == LogTag.INPUT }

    @Test
    fun `a saved element that is not JSON is a warning with the exception, and only that one goes`() {
        rig.saved
            .edit()
            .putString("1", """{"LEFT":11,"TOP":22,"WIDTH":33,"HEIGHT":44}""")
            .putString("6", "not json")
            .commit()

        refresh()

        val record = inputRecords().single()
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.stackTrace).contains("JSONException")
        assertThat(rig.saved.all.keys).containsExactly("1")
        assertThat(rig.layout().first { it.id == 1 }).isEqualTo(Placed(1, 11, 22, 33, 44))
        assertThat(rig.layout().first { it.id == 6 })
            .isEqualTo(
                GoldenLayouts.of(OscRig.PHONE, onlyL3R3 = false, guide = true).first { it.id == 6 }
            )
    }

    @Test
    fun `an element that cannot write its place is a warning with the exception`() {
        refresh()
        val unwritable =
            object : VirtualControllerElement(rig.controller, rig.activity, UNWRITABLE_ID) {
                override fun onElementDraw(canvas: Canvas) = Unit

                override fun onElementTouchEvent(event: MotionEvent) = true

                override fun getConfiguration(): JSONObject = throw JSONException("no place")
            }
        rig.controller.addElement(unwritable, 1, 2, 3, 4)

        VirtualControllerConfigurationLoader.saveProfile(rig.controller, rig.activity)

        val record = inputRecords().single()
        assertThat(record.level).isEqualTo(LogLevel.WARN)
        assertThat(record.stackTrace).contains("JSONException: no place")
    }

    private companion object {
        const val UNWRITABLE_ID = 99
    }
}
