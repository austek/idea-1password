package de.shyim.idea1password

import com.intellij.openapi.externalSystem.model.ExternalSystemException
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.gradle.OnePasswordGradleExtension
import org.jetbrains.plugins.gradle.service.task.GradleTaskExecutionContext
import org.jetbrains.plugins.gradle.service.task.GradleTaskManagerExtension
import org.jetbrains.plugins.gradle.settings.GradleExecutionSettings
import java.io.File
import java.lang.reflect.Proxy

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

    fun testARefusalStopsTheTask() {
        answer(DENY)
        val settings = settings()

        val failure = runCatching { OnePasswordGradleExtension().configureTasks(settings, context()) }
            .exceptionOrNull()

        assertTrue(failure.toString(), failure is ExternalSystemException)
        assertEquals(marker, settings.env["SECRET"])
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
