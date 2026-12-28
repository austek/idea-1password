package de.shyim.idea1password

import com.intellij.execution.BeforeRunTask
import com.intellij.execution.CommonJavaRunConfigurationParameters
import com.intellij.execution.CommonProgramRunConfigurationParameters
import com.intellij.execution.ExecutionManager
import com.intellij.execution.application.ApplicationConfiguration
import com.intellij.execution.application.ApplicationConfigurationType
import com.intellij.execution.configurations.ConfigurationTypeBase
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.WrappingRunConfiguration
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.impl.RunManagerImpl
import com.intellij.execution.process.NopProcessHandler
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.run.OnePasswordRunExtension
import de.shyim.idea1password.run.PreparedSecrets
import de.shyim.idea1password.run.ReadSecretsBeforeRunProvider
import de.shyim.idea1password.run.ReadSecretsTask
import java.io.File
import javax.swing.Icon

/** Checks the before-launch step that reads secrets ahead of a test run. */
class ReadSecretsBeforeRunProviderTest : BasePlatformTestCase() {
    private lateinit var dir: File
    private val shown = mutableListOf<Notification>()

    private val reference get() = "op://v/i/$name"
    private val marker get() = "\$1Password($reference)\$"
    private val marked get() = mapOf("SECRET" to marker)

    override fun setUp() {
        super.setUp()
        dir = kotlin.io.path.createTempDirectory("fake-op").toFile()
        val fake = File("src/test/testData/fake-op/op").copyTo(dir.resolve("op"))
        fake.setExecutable(true)
        OPManager.executable = fake.path
        answer(ALLOW)
        listen()
    }

    override fun tearDown() {
        try {
            TestDialogManager.setTestDialog(TestDialog.DEFAULT)
            OPManager.executable = "op"
            MacroConsent.forget()
            OnePasswordSettings.getInstance(project).setAccount("")
            dir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testTheStepIsOfferedForAJavaRun() =
        assertNotNull(ReadSecretsBeforeRunProvider().createTask(configuration()))

    fun testTheStepIsNotOfferedForARunOutsideJava() {
        val java = configuration()
        val other = object : CommonProgramRunConfigurationParameters by java, RunConfiguration by java {
            override fun getProject() = java.project
        }

        assertNull(ReadSecretsBeforeRunProvider().createTask(other))
    }

    fun testTheStepIsNotOfferedForJavaRunsThatNeverGetTheSecrets() {
        for (id in listOf("GroovyScriptRunConfiguration", "LiquibaseConfigurationType", "FlywayConfigurationType")) {
            assertNull(id, ReadSecretsBeforeRunProvider().createTask(javaRunOfType(id)))
        }
    }

    fun testWithoutAMarkerTheStepSucceedsAndAsksNothing() {
        var questions = 0
        TestDialogManager.setTestDialog { _ -> ALLOW.also { questions++ } }
        val configuration = configuration()
        configuration.envs = mutableMapOf("PLAIN" to "value")

        assertTrue(execute(configuration))

        assertEquals(0, questions)
    }

    fun testTheStepPreparesTheSecret() {
        val configuration = configuration()

        assertTrue(execute(configuration))

        assertEquals(mapOf(reference to "secret-value"), PreparedSecrets.take(configuration))
    }

    fun testARefusalStopsTheRunWithOneNotification() {
        answer(DENY)
        val configuration = configuration()

        assertFalse(execute(configuration))

        assertEquals(1, shown.size)
        assertNull(PreparedSecrets.take(configuration))
    }

    fun testAFailedReadClearsOlderValues() {
        val configuration = configuration()
        PreparedSecrets.put(configuration, mapOf(reference to "old"))
        OPManager.executable = dir.resolve("missing").path

        assertFalse(execute(configuration))

        assertNull(PreparedSecrets.take(configuration))
    }

    fun testAddToTwiceLeavesOneStep() {
        val configuration = configuration()

        ReadSecretsBeforeRunProvider.addTo(configuration)
        ReadSecretsBeforeRunProvider.addTo(configuration)

        assertEquals(1, steps(configuration).size)
    }

    fun testAddToEnablesADisabledStep() {
        val configuration = configuration()
        ReadSecretsBeforeRunProvider.addTo(configuration)
        steps(configuration).single().isEnabled = false

        ReadSecretsBeforeRunProvider.addTo(configuration)

        assertTrue(steps(configuration).single().isEnabled)
    }

    fun testTheMissingStepNotificationOffersAddStep() {
        val configuration = configuration()
        val params = JavaParameters()
        params.env = marked

        offTheUiThread {
            runReadAction {
                runCatching { OnePasswordRunExtension().updateJavaParameters(configuration, params, null) }
            }
        }

        val action = shown.single().actions.single()
        assertEquals("Add step", action.templateText)
        Notification.fire(shown.single(), action, null)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals(1, steps(configuration).size)
    }

    fun testARerunWrapperPreparesTheSecretForItsPeer() {
        val configuration = configuration()

        assertTrue(execute(rerunOf(configuration)))

        assertEquals(mapOf(reference to "secret-value"), PreparedSecrets.take(configuration))
    }

    fun testAMacroBesideTheMarkerStillGetsThePreparedSecret() {
        val configuration = configuration()
        configuration.envs = mutableMapOf("SECRET" to "\$HOME\$/x:$marker")
        assertTrue(execute(configuration))

        val launched = launch(configuration, "/home/me/x:$marker")

        assertEquals("/home/me/x:secret-value", launched.getOrThrow())
    }

    fun testALaunchThatDoesNotStartDropsThePreparedSecret() {
        val configuration = configuration()
        assertTrue(execute(configuration))

        executionEvents().processNotStarted("Run", environment(configuration))

        assertTrue(launch(configuration, marker).isFailure)
    }

    fun testAStartedRerunDropsThePreparedSecretOfItsPeer() {
        val configuration = configuration()
        assertTrue(execute(configuration))

        executionEvents().processStarted("Run", environment(rerunOf(configuration)), NopProcessHandler())

        assertTrue(launch(configuration, marker).isFailure)
    }

    fun testAFailedLaunchKeepsTheSecretOfAnother() {
        val configuration = configuration()
        assertTrue(execute(configuration, FIRST))
        OPManager.executable = dir.resolve("missing").path

        assertFalse(execute(configuration, SECOND))
        executionEvents().processNotStarted("Run", environment(configuration, SECOND))

        assertEquals("secret-value", launch(configuration, marker).getOrThrow())
    }

    fun testAStartedLaunchKeepsTheSecretOfAnother() {
        for (started in listOf(FIRST, SECOND)) {
            val configuration = configuration()
            assertTrue(execute(configuration, FIRST))
            assertTrue(execute(configuration, SECOND))

            assertEquals("secret-value", launch(configuration, marker).getOrThrow())
            executionEvents().processStarted("Run", environment(configuration, started), NopProcessHandler())

            assertEquals("secret-value", launch(configuration, marker).getOrThrow())
            assertTrue(launch(configuration, marker).isFailure)
        }
    }

    fun testALaunchKeepsItsSecretWhenALaterOneReadsAnother() {
        val configuration = configuration()
        assertTrue(execute(configuration, FIRST))
        configuration.envs = mutableMapOf("SECRET" to "\$1Password($reference-2)\$")

        assertTrue(execute(configuration, SECOND))

        assertEquals("secret-value", launch(configuration, marker).getOrThrow())
    }

    fun testALaunchCancelledAfterItsReadKeepsTheSecretOfAnother() {
        val configuration = configuration()
        assertTrue(execute(configuration, FIRST))
        assertTrue(execute(configuration, SECOND))

        executionEvents().processNotStarted("Run", environment(configuration, SECOND))

        assertEquals("secret-value", launch(configuration, marker).getOrThrow())
        assertTrue(launch(configuration, marker).isFailure)
    }

    fun testOnlySecretsOfTheCurrentAccountAreHandedOut() {
        val configuration = configuration()
        assertTrue(execute(configuration, FIRST))
        OnePasswordSettings.getInstance(project).setAccount("other")
        configuration.envs = mutableMapOf("SECRET" to "\$1Password($reference-2)\$")

        assertTrue(execute(configuration, SECOND))

        assertEquals(setOf("$reference-2"), PreparedSecrets.take(configuration)?.keys)
    }

    fun testForgettingAfterTheReadStopsTheLaunch() {
        val configuration = configuration()
        assertTrue(execute(configuration))

        MacroConsent.forget()

        assertStoppedByAChange(launch(configuration, marker))
    }

    fun testAnAccountChangeAfterTheReadStopsTheLaunch() {
        val configuration = configuration()
        assertTrue(execute(configuration))

        OnePasswordSettings.getInstance(project).setAccount("other")

        assertStoppedByAChange(launch(configuration, marker))
    }

    private fun assertStoppedByAChange(launched: Result<String?>) =
        assertEquals(OnePassword.message("envSecretApprovalChanged"), launched.exceptionOrNull()?.message)

    private fun executionEvents() =project.messageBus.syncPublisher(ExecutionManager.EXECUTION_TOPIC)

    private fun environment(profile: RunConfiguration, launch: Long = 0) =
        ExecutionEnvironmentBuilder.create(DefaultRunExecutor.getRunExecutorInstance(), profile).build()
            .also { it.executionId = launch }

    private fun rerunOf(configuration: ApplicationConfiguration): RunConfiguration =
        object : WrappingRunConfiguration<ApplicationConfiguration>, RunConfiguration by configuration {
            override fun getPeer() = configuration
        }

    private fun javaRunOfType(id: String): RunConfiguration {
        val java = configuration()
        return object : CommonJavaRunConfigurationParameters by java, RunConfiguration by java {
            override fun getProject() = java.project
            override fun getType() = object : ConfigurationTypeBase(id, id, id, null as Icon?) {}
        }
    }

    /** Runs the extension under the read lock, as a test launch does. */
    private fun launch(configuration: ApplicationConfiguration, value: String): Result<String?> {
        val params = JavaParameters()
        params.env = mapOf("SECRET" to value)
        return offTheUiThread {
            runReadAction {
                runCatching {
                    OnePasswordRunExtension().updateJavaParameters(configuration, params, null)
                    params.env["SECRET"]
                }
            }
        }
    }

    private fun configuration(): ApplicationConfiguration {
        val configuration = ApplicationConfiguration("run", project, ApplicationConfigurationType.getInstance())
        configuration.envs = mutableMapOf("SECRET" to marker)
        return configuration
    }

    private fun steps(configuration: RunConfiguration): List<BeforeRunTask<*>> =
        RunManagerImpl.getInstanceImpl(project).getBeforeRunTasks(configuration).filterIsInstance<ReadSecretsTask>()

    private fun execute(configuration: RunConfiguration, launch: Long = 0): Boolean {
        val environment = environment(configuration(), launch)
        return offTheUiThread {
            ReadSecretsBeforeRunProvider()
                .executeTask(DataContext.EMPTY_CONTEXT, configuration, environment, ReadSecretsTask())
        }
    }

    private fun <T> offTheUiThread(work: () -> T): T =
        PlatformTestUtil.waitForFuture(ApplicationManager.getApplication().executeOnPooledThread(work), 30_000)

    private fun listen() {
        shown.clear()
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    shown.add(notification)
                }
            },
        )
    }

    private fun answer(option: Int) {
        TestDialogManager.setTestDialog { _ -> option }
    }

    private companion object {
        const val ALLOW = 0
        const val DENY = 1
        const val FIRST = 1L
        const val SECOND = 2L
    }
}
