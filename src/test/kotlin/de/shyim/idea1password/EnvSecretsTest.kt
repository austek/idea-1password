package de.shyim.idea1password

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.Callable

/** Checks the replacement of 1Password markers in environment variables. */
class EnvSecretsTest : BasePlatformTestCase() {
    private val questions = mutableListOf<String>()
    private val fakeReader = SecretReader(MacroConsent::require) { reference, _ -> "<$reference>" }

    // The answers outlive a test, so each test reads its own reference.
    private val reference get() = "op://v/i/$name"

    override fun setUp() {
        super.setUp()
        answer(ALLOW)
    }

    override fun tearDown() {
        try {
            TestDialogManager.setTestDialog(TestDialog.DEFAULT)
            OPManager.executable = "op"
            MacroConsent.forget()
        } finally {
            super.tearDown()
        }
    }

    fun testReplacesAMarker() =
        assertEquals(mapOf("A" to "<$reference>"), resolve("A" to marker(reference), "B" to "plain").getOrThrow())

    fun testReplacesEveryMarkerAndKeepsOtherText() =
        assertEquals(
            "x=<$reference>&y=<$reference-2>;z",
            resolve("A" to "x=${marker(reference)}&y=${marker("$reference-2")};z").getOrThrow()["A"],
        )

    fun testKeepsSpecialCharactersOfASecret() {
        val secret = "a\$1\\b)\$c"
        val reader = SecretReader(MacroConsent::require) { _, _ -> secret }

        val resolved = EnvSecrets.resolve(project, mapOf("A" to marker(reference)), reader)

        assertEquals(secret, resolved.getOrThrow()["A"])
    }

    fun testRefusalFailsAndNamesTheReference() {
        answer(DENY)

        val failure = resolve("A" to marker(reference)).exceptionOrNull()

        assertTrue(failure is SecretUnavailable)
        assertTrue(failure!!.message!!.contains(reference))
    }

    fun testOpFailureFailsWithoutTheErrorOutput() {
        val reader = SecretReader(MacroConsent::require) { _, _ -> throw CommandExecutionFailed("stderr-detail") }

        val failure = EnvSecrets.resolve(project, mapOf("A" to marker(reference)), reader).exceptionOrNull()

        assertTrue(failure is SecretUnavailable)
        assertTrue(failure!!.message!!.contains(reference))
        assertFalse(failure.message!!.contains("stderr-detail"))
    }

    fun testAnUnfinishedMarkerFails() {
        val nested = "\$1Password($reference ${marker(reference)}"
        for (broken in listOf("\$1Password($reference", "\$1Password()\$", "${marker(reference)} \$1Password(x", nested)) {
            val failure = resolve("A" to broken).exceptionOrNull()

            assertTrue(broken, failure is SecretUnavailable)
        }
        assertEmpty(questions)
    }

    fun testAMissingOpProgramFails() {
        OPManager.executable = "/nonexistent/op"
        val reader = SecretReader(MacroConsent::require, OPManager::readPath)

        val failure = EnvSecrets.resolve(project, mapOf("A" to marker(reference)), reader).exceptionOrNull()

        assertTrue(failure.toString(), failure is SecretUnavailable)
    }

    fun testInAReadActionOffTheUiThreadOffersAllow() {
        val shown = notifications()

        val failure = resolveInAReadActionOffTheUiThread().exceptionOrNull()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(failure is SecretUnavailable)
        assertEmpty(questions)
        val notification = shown.single()
        assertEquals("Allow", notification.actions.single().templateText)

        Notification.fire(notification, notification.actions.single(), null)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(MacroConsent.isAllowed(project, reference, ""))
    }

    private fun resolveInAReadActionOffTheUiThread(): Result<Map<String, String>> {
        val work = Callable {
            ReadAction.compute<Result<Map<String, String>>, Throwable> { resolve("A" to marker(reference)) }
        }
        return PlatformTestUtil.waitForFuture(AppExecutorUtil.getAppExecutorService().submit(work), 30_000)
    }

    private fun resolve(vararg env: Pair<String, String>) = EnvSecrets.resolve(project, mapOf(*env), fakeReader)

    private fun marker(reference: String) = "\$1Password($reference)\$"

    private fun answer(option: Int) {
        TestDialogManager.setTestDialog { message ->
            questions.add(message)
            option
        }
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

    private companion object {
        const val ALLOW = 0
        const val DENY = 1
    }
}
