package io.github.magalz.borealis.stream.game

import android.content.ContextWrapper
import com.google.common.truth.Truth.assertThat
import com.limelight.DisplayModeChooser
import com.limelight.preferences.PreferenceConfiguration
import org.junit.Test

/** What the rules of the display modes ask of the system, which the activity cannot show. */
internal class DisplayModeChooserTest : GameTestBase() {
    @Test
    fun `a standard resolution keeps the insets without asking for the display`() {
        val chooser = DisplayModeChooser(PreferenceConfiguration.readPreferences(rig.application))
        val context =
            object : ContextWrapper(rig.application) {
                override fun getSystemService(name: String): Any? = error("asked for $name")

                override fun getDisplay() = error("asked for the display")
            }

        assertThat(chooser.shouldIgnoreInsetsForResolution(context, 1920, 1080)).isFalse()
    }
}
