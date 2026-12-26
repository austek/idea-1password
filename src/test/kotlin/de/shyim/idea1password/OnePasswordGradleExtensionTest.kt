package de.shyim.idea1password

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.LoggedErrorProcessor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.gradle.OnePasswordGradleExtension
import org.jetbrains.plugins.gradle.service.task.GradleTaskExecutionContext
import org.jetbrains.plugins.gradle.service.task.GradleTaskManager
import org.jetbrains.plugins.gradle.service.task.GradleTaskManagerExtension
import org.jetbrains.plugins.gradle.settings.GradleExecutionSettings
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException

/** Checks that a Gradle task gets secrets in its environment variables. */
class OnePasswordGradleExtensionTest : BasePlatformTestCase() {
    private lateinit var dir: File

    // The answers outlive a test, so each test reads its own reference.
    private val marker get() = "\$1Password(op://v/i/$name)\$"

    override fun setUp() {
        super.setUp()
        dir = kotlin.io.path.createTempDirectory("fake-op").toFile()
        val fake = File("src/test/testData/fake-op/op").copyTo(dir.resolve("op"))
        fake.setExecutable(true)
        OPManager.executable = fake.path
        answer(ALLOW)
    }

    override fun tearDown() {
        try {
            TestDialogManager.setTestDialog(TestDialog.DEFAULT)
            OPManager.executable = "op"
            MacroConsent.forget()
            dir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testSetsTheSecretInTheSettings() {
        val settings = settings()

        OnePasswordGradleExtension().configureTasks(settings, context())

        assertEquals("secret-value", settings.env["SECRET"])
    }

    // The platform caller drops every exception of a hook except a cancellation.
    fun testARefusalStopsTheTask() {
        answer(DENY)
        val settings = settings()

        val failure = runCatching { configureAsThePlatformDoes(settings) }.exceptionOrNull()

        assertTrue(failure.toString(), failure is ProcessCanceledException)
        assertEquals(marker, settings.env["SECRET"])
    }

    // Other hooks fail on the fake context. The platform logs that and goes on, and so must the test.
    private fun configureAsThePlatformDoes(settings: GradleExecutionSettings) =
        LoggedErrorProcessor.executeWith<Throwable>(
            object : LoggedErrorProcessor() {
                override fun processError(
                    category: String,
                    message: String,
                    details: Array<out String>,
                    t: Throwable?,
                ): Set<Action> = Action.NONE
            },
        ) { GradleTaskManager.configureTasks(settings, context()) }

    fun testAStoppedTaskSaysWhy() {
        answer(DENY)
        val shown = notifications()

        runCatching { OnePasswordGradleExtension().configureTasks(settings(), context()) }

        assertTrue(shown.toString(), shown.single().content.contains("did not start"))
    }

    fun testAnUnexpectedExceptionStopsTheTask() = assertStopsWithoutTheCause(IllegalStateException("boom-detail"))

    fun testAnUnexpectedErrorStopsTheTask() = assertStopsWithoutTheCause(AssertionError("boom-detail"))

    fun testACancelledLaunchShowsNothing() {
        TestDialogManager.setTestDialog { _ -> throw CancellationException() }
        val shown = notifications()

        val failure = runCatching { OnePasswordGradleExtension().configureTasks(settings(), context()) }

        assertTrue(failure.toString(), failure.exceptionOrNull() is CancellationException)
        assertEmpty(shown)
    }

    fun testARunThatCannotAskShowsOneNotification() {
        val shown = notifications()
        val work = Callable {
            ReadAction.compute<Result<Unit>, Throwable> {
                runCatching { OnePasswordGradleExtension().configureTasks(settings(), context()) }
            }
        }

        val failure = PlatformTestUtil.waitForFuture(AppExecutorUtil.getAppExecutorService().submit(work), 30_000)

        assertTrue(failure.toString(), failure.exceptionOrNull() is ProcessCanceledException)
        assertEquals("Allow", shown.single().actions.single().templateText)
    }

    private fun assertStopsWithoutTheCause(thrown: Throwable) {
        TestDialogManager.setTestDialog { _ -> throw thrown }
        val shown = notifications()

        val failure = runCatching { configureAsThePlatformDoes(settings()) }.exceptionOrNull()

        assertTrue(failure.toString(), failure is ProcessCanceledException)
        assertNull(failure!!.cause)
        assertTrue(shown.toString(), shown.any { "did not start" in it.content })
        assertFalse(shown.toString(), shown.any { "boom-detail" in it.content })
    }

    private fun notifications(): List<Notification> {
        val shown = mutableListOf<Notification>()
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    shown.add(notification)
                }
            },
        )
        return shown
    }

    fun testIsRegistered() =
        assertTrue(GradleTaskManagerExtension.EP_NAME.extensionList.any { it is OnePasswordGradleExtension })

    private fun settings() = GradleExecutionSettings().apply { addEnvironmentVariable("SECRET", marker) }

    // The hook only asks the context for its project.
    private fun context() = Proxy.newProxyInstance(
        javaClass.classLoader,
        arrayOf(GradleTaskExecutionContext::class.java),
    ) { _, method, _ -> project.takeIf { method.name == "getProject" } } as GradleTaskExecutionContext

    private fun answer(option: Int) {
        TestDialogManager.setTestDialog { _ -> option }
    }

    private companion object {
        const val ALLOW = 0
        const val DENY = 1
    }
}
