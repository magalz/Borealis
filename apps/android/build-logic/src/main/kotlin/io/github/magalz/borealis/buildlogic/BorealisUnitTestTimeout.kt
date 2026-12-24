package io.github.magalz.borealis.buildlogic

import java.time.Duration
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.TestResult.ResultType

/**
 * How long a unit-test task may run before Gradle stops it and fails it. The slowest legitimate
 * runs are the full `:app` suite, which took 10 to 15 minutes with three builds on one machine and
 * up to 25 minutes on CI. The bound leaves 15 minutes above that, and the CI job (60 minutes) ends
 * after it. A test that hangs, such as one that waits for an animation that never ends, otherwise
 * holds its build slot until someone stops it (Sprint 18b-2).
 */
internal val UNIT_TEST_TIMEOUT: Duration = Duration.ofMinutes(40)

internal const val START_UNIT_TEST_CLOCK = "Start the clock of the unit-test timeout"

internal fun Project.configureUnitTests() = Unit

/** How long before the timeout a test that ends skipped counts as cut off by it. */
private val TIMEOUT_MARGIN: Duration = Duration.ofSeconds(30)

/**
 * Names the tests that were still running when a unit-test task hit its timeout. Gradle's own
 * message names the task only. When it stops the test JVMs, it ends the tests they were running as
 * skipped, so a test that ends skipped in the last moments of the timeout is one that was cut off.
 * A normal run, with its ignored and assumption-skipped tests, prints nothing.
 */
internal class TimedOutTests(
    private val timeout: Duration,
    private val log: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) : TestListener {
    @Volatile private var startedAt = Long.MAX_VALUE

    fun start() = Unit

    override fun beforeSuite(suite: TestDescriptor) {
        if (suite.parent == null) startedAt = clock()
    }

    override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {
        val cutOff = (timeout - TIMEOUT_MARGIN).toMillis()
        if (result.resultType == ResultType.SKIPPED && result.endTime - startedAt >= cutOff) {
            val test =
                listOfNotNull(testDescriptor.className, testDescriptor.name).joinToString(".")
            log(
                "$test was still running when the task reached its time limit of ${timeout.toMinutes()} minutes."
            )
        }
    }
}

/** Gives every unit-test task of this module the bound [UNIT_TEST_TIMEOUT]. */
internal fun Project.configureUnitTestTimeout() {
    tasks.withType(Test::class.java).configureEach {
        timeout.set(UNIT_TEST_TIMEOUT)
        addTestListener(TimedOutTests(UNIT_TEST_TIMEOUT, logger::error))
    }
}
