package de.shyim.idea1password

import com.intellij.execution.ExecutionException
import com.intellij.execution.application.ApplicationConfiguration
import com.intellij.execution.application.ApplicationConfigurationType
import com.intellij.execution.configurations.JavaCommandLineState
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.run.OnePasswordRunExtension
import java.io.File

/** Checks that a Java run gets secrets in its environment variables. */
class OnePasswordRunExtensionTest : BasePlatformTestCase() {
    private lateinit var dir: File

    // The answers outlive a test, so each test reads its own reference.
    private val reference get() = "op://v/i/$name"
    private val marker get() = "\$1Password($reference)\$"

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

    fun testSetsTheSecretInTheJavaParameters() =
        assertEquals("secret-value", parameters(configuration()).env["SECRET"])

    fun testTheSavedConfigurationKeepsTheMarker() {
        val configuration = configuration()

        parameters(configuration)

        assertEquals(marker, configuration.envs["SECRET"])
    }

    fun testARefusalThrowsExecutionException() {
        answer(DENY)

        val failure = runCatching { parameters(configuration()) }.exceptionOrNull()

        assertTrue(failure.toString(), failure is ExecutionException)
    }

    fun testOneFailedVariableLeavesTheParametersUnchanged() {
        val env = mapOf("A" to marker, "B" to "\$1Password($reference-refused)\$")
        val params = JavaParameters()
        params.env = env
        TestDialogManager.setTestDialog { question -> if ("-refused" in question) DENY else ALLOW }

        val failure = runCatching { extend(params) }.exceptionOrNull()

        assertTrue(failure.toString(), failure is ExecutionException)
        assertEquals(env, params.env)
    }

    private fun extend(params: JavaParameters) =
        OnePasswordRunExtension().updateJavaParameters(configuration(), params, null)

    private fun configuration(): ApplicationConfiguration {
        val configuration = ApplicationConfiguration("run", project, ApplicationConfigurationType.getInstance())
        configuration.mainClassName = "Main"
        configuration.isAlternativeJrePathEnabled = true
        configuration.alternativeJrePath = System.getProperty("java.home")
        configuration.envs = mutableMapOf("SECRET" to marker)
        return configuration
    }

    private fun parameters(configuration: ApplicationConfiguration): JavaParameters {
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, configuration).build()
        return (configuration.getState(executor, environment) as JavaCommandLineState).javaParameters
    }

    private fun answer(option: Int) {
        TestDialogManager.setTestDialog { _ -> option }
    }

    private companion object {
        const val ALLOW = 0
        const val DENY = 1
    }
}
