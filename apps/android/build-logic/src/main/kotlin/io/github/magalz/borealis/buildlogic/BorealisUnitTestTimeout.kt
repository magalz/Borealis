package io.github.magalz.borealis.buildlogic

import java.time.Duration
import org.gradle.api.Project
import org.gradle.api.tasks.testing.TestListener

internal val UNIT_TEST_TIMEOUT: Duration = Duration.ZERO

/** Names the tests that were still running when a unit-test task hit its timeout. */
internal class TimedOutTests(
    private val timeout: Duration,
    private val log: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) : TestListener

internal fun Project.configureUnitTestTimeout() = Unit
