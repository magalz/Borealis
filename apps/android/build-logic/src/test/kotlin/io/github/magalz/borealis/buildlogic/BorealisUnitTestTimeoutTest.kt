package io.github.magalz.borealis.buildlogic

import com.google.common.truth.Truth.assertThat
import java.time.Duration
import org.gradle.api.Describable
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.TestDescriptor
import org.gradle.api.tasks.testing.TestFailure
import org.gradle.api.tasks.testing.TestResult
import org.gradle.api.tasks.testing.TestResult.ResultType
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class BorealisUnitTestTimeoutTest {
    @get:Rule val folder = TemporaryFolder()

    private val bound = Duration.ofMinutes(40)

    /** The unit-test tasks of the module at [path] under a Gradle root, e.g. `borealis:library`. */
    private fun testTasksOf(path: String): List<Test> {
        var project = ProjectBuilder.builder().withProjectDir(folder.newFolder("android")).build()
        for (name in path.split(":")) {
            project = ProjectBuilder.builder().withName(name).withParent(project).build()
        }
        val debug = project.tasks.register("testDebugUnitTest", Test::class.java)
        val release = project.tasks.register("testReleaseUnitTest", Test::class.java)

        project.configureUnitTestTimeout()

        return listOf(debug.get(), release.get())
    }

    @org.junit.Test
    fun `every unit-test task of the app stops after 40 minutes`() {
        assertThat(testTasksOf("app").map { it.timeout.orNull }).containsExactly(bound, bound)
    }

    @org.junit.Test
    fun `every unit-test task of a library module stops after 40 minutes`() {
        assertThat(testTasksOf("borealis:host").map { it.timeout.orNull })
            .containsExactly(bound, bound)
    }

    private class FakeTest(private val testName: String, private val testClass: String?) :
        TestDescriptor {
        override fun getName() = testName

        override fun getDisplayName() = testName

        override fun getClassName() = testClass

        override fun isComposite() = false

        override fun getParent(): TestDescriptor? = null
    }

    private fun result(type: ResultType, endTime: Long) =
        object : TestResult {
            override fun getResultType() = type

            override fun getException(): Throwable? = null

            override fun getFailures(): List<TestFailure> = emptyList()

            override fun getExceptions(): List<Throwable> = emptyList()

            override fun getAssumptionFailure(): TestFailure? = null

            override fun getStartTime() = 0L

            override fun getEndTime() = endTime

            override fun getTestCount() = 1L

            override fun getSuccessfulTestCount() = 0L

            override fun getFailedTestCount() = 0L

            override fun getSkippedTestCount() = 1L
        }

    private val minute = Duration.ofMinutes(1).toMillis()

    /** A task that started at 0 ms and whose tests report to [lines]. */
    private fun listener(lines: MutableList<String>): TimedOutTests {
        val listener = TimedOutTests(bound, lines::add) { 0L }
        listener.start()
        return listener
    }

    @org.junit.Test
    fun `a test that is cut off when the task reaches its time limit is named`() {
        val lines = mutableListOf<String>()
        val hung = FakeTest("a test that sleeps", "com.example.SleepTest")

        listener(lines).afterTest(hung, result(ResultType.SKIPPED, endTime = 40 * minute))

        assertThat(lines).hasSize(1)
        assertThat(lines.single()).contains("com.example.SleepTest")
        assertThat(lines.single()).contains("a test that sleeps")
        assertThat(lines.single()).contains("40 minutes")
    }

    @org.junit.Test
    fun `a test that is skipped early in the run is not reported`() {
        val lines = mutableListOf<String>()

        listener(lines)
            .afterTest(
                FakeTest("ignored", "com.example.IgnoredTest"),
                result(ResultType.SKIPPED, 3_000),
            )

        assertThat(lines).isEmpty()
    }

    @org.junit.Test
    fun `a test that passes or fails near the time limit is not reported`() {
        val lines = mutableListOf<String>()
        val listener = listener(lines)

        listener.afterTest(
            FakeTest("passes", "com.example.A"),
            result(ResultType.SUCCESS, 40 * minute),
        )
        listener.afterTest(
            FakeTest("fails", "com.example.B"),
            result(ResultType.FAILURE, 40 * minute),
        )

        assertThat(lines).isEmpty()
    }

    @org.junit.Test
    fun `a test is named although the root suite started minutes after the task`() {
        val lines = mutableListOf<String>()
        var now = 0L
        val listener = TimedOutTests(bound, lines::add) { now }
        listener.start()
        now = 2 * minute
        listener.beforeSuite(FakeTest("Gradle Test Run :app:testDebugUnitTest", null))

        listener.afterTest(
            FakeTest("a test that sleeps", "com.example.SleepTest"),
            result(ResultType.SKIPPED, endTime = 40 * minute),
        )

        assertThat(lines).hasSize(1)
    }

    private fun actionNames(task: Test): List<String?> =
        task.actions.map { (it as? Describable)?.displayName }

    private fun unitTestTask(configure: Project.() -> Unit): Test {
        val project = ProjectBuilder.builder().withProjectDir(folder.newFolder("module")).build()
        val test = project.tasks.register("testDebugUnitTest", Test::class.java)
        project.configure()
        return test.get()
    }

    @org.junit.Test
    fun `the clock of the listener starts in an action of the task`() {
        val task = unitTestTask { configureUnitTestTimeout() }

        assertThat(actionNames(task)).contains("Execute $START_UNIT_TEST_CLOCK")
    }

    @org.junit.Test
    fun `the clock starts before the temporary folder of the test jvm is emptied`() {
        val task = unitTestTask { configureUnitTests() }

        val names = actionNames(task)
        assertThat(names).contains("Execute $CLEAR_TEST_TEMP_DIR_BEFORE")
        assertThat(names.indexOf("Execute $START_UNIT_TEST_CLOCK"))
            .isLessThan(names.indexOf("Execute $CLEAR_TEST_TEMP_DIR_BEFORE"))
    }
}
