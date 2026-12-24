package io.github.magalz.borealis.buildlogic

import java.time.Duration
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestListener
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.TestResult.ResultType

/** How long a unit-test task may run before Gradle fails it; see docs/development/building.md. */
internal val UNIT_TEST_TIMEOUT: Duration = Duration.ofMinutes(40)

internal const val START_UNIT_TEST_CLOCK = "Start the clock of the unit-test timeout"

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

    /** Starts the clock, in the first action of the task: Gradle counts its timeout from there. */
    fun start() {
        startedAt = clock()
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
        val timedOut = TimedOutTests(UNIT_TEST_TIMEOUT, logger::error)
        addTestListener(timedOut)
        doFirst(START_UNIT_TEST_CLOCK) { timedOut.start() }
    }
}

/**
 * Configures the unit-test tasks of this module. The timeout comes last because `doFirst` puts its
 * action ahead of the earlier ones, and its clock must start before the temporary folder is
 * emptied.
 */
internal fun Project.configureUnitTests() {
    configureTestTempDir()
    configureUnitTestHeap()
    configureUnitTestTimeout()
}
