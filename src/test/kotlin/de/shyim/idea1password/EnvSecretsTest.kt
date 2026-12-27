package de.shyim.idea1password

import com.intellij.ide.macro.Macro
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.LoggedErrorProcessor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.Callable

/** Checks the replacement of 1Password markers in environment variables. */
class EnvSecretsTest : BasePlatformTestCase() {
    private val questions = mutableListOf<String>()
    private val fakeReader = SecretReader(MacroConsent::require) { reference, _ -> "<$reference>" }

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

    fun testReadsARepeatedReferenceOnce() {
        val reads = mutableListOf<String>()
        val reader = SecretReader(MacroConsent::require) { read, _ -> "<$read>".also { reads.add(read) } }
        val env = mapOf("A" to marker(reference), "B" to "${marker(reference)}:${marker(reference)}")

        val resolved = EnvSecrets.resolve(project, env, reader)

        assertEquals(mapOf("A" to "<$reference>", "B" to "<$reference>:<$reference>"), resolved.getOrThrow())
        assertEquals(listOf(reference), reads)
    }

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
        assertEquals(OnePassword.message("envSecretNotAllowed", reference), failure?.message)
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
        assertEquals(OnePassword.message("envSecretOpNotStarted", reference), failure?.message)
    }

    fun testTheQuestionNamesThePlugin() {
        resolve("A" to marker(reference))

        assertFalse(questions.toString(), questions.single().contains("macro", ignoreCase = true))
    }

    fun testARefusalShowsNoNotificationOfItsOwn() {
        keepAReadWithoutConsentAwayFromTheRealOp()
        answer(DENY)
        val shown = notifications()

        val failure = EnvSecrets.resolve(project, mapOf("A" to marker(reference))).exceptionOrNull()

        assertEquals(OnePassword.message("envSecretNotAllowed", reference), failure?.message)
        assertEquals(1, questions.size)
        assertEmpty(shown)
    }

    fun testALostChanceToAskOffersAllow() {
        val shown = notifications()
        val reader = SecretReader({ _, _ -> throw Macro.ExecutionCancelledException() }) { _, _ -> "" }

        EnvSecrets.resolve(project, mapOf("A" to marker(reference)), reader)

        assertEquals("Allow", shown.single().actions.single().templateText)
    }

    fun testAMissingOpProgramSaysSo() {
        OPManager.executable = "/nonexistent/op"

        val failure = EnvSecrets.resolve(project, mapOf("A" to marker(reference))).exceptionOrNull()

        assertTrue(failure!!.message, "could not be started" in failure.message!!)
    }

    fun testATimeoutSaysSo() {
        val failure = resolveWithFailingOp(CommandTimedOut("slow")).exceptionOrNull()

        assertTrue(failure!!.message, "did not answer in time" in failure.message!!)
    }

    fun testAFailedReadLogsOnlyTheFailureType() {
        val warnings = mutableListOf<String>()

        LoggedErrorProcessor.executeWith<Throwable>(
            object : LoggedErrorProcessor() {
                override fun processWarn(category: String, message: String, t: Throwable?): Boolean {
                    warnings.add("$message ${t?.message.orEmpty()}")
                    return false
                }
            },
        ) { resolveWithFailingOp(CommandExecutionFailed("stderr-detail")) }

        assertTrue(warnings.toString(), warnings.any { "CommandExecutionFailed" in it })
        assertFalse(warnings.toString(), warnings.any { "stderr-detail" in it })
    }

    fun testABrokenSecondVariableAsksNothing() {
        val failure = resolve("A" to marker(reference), "B" to "\$1Password(x").exceptionOrNull()

        assertEquals(OnePassword.message("envSecretBadMarker", "B"), failure?.message)
        assertEmpty(questions)
    }

    fun testReadsAReferenceWithSpacesAndParentheses() {
        val spaced = "op://My Vault/item (prod)/$name"

        assertEquals("<$spaced>", resolve("A" to marker(spaced)).getOrThrow()["A"])
    }

    fun testEscapesMarkupInAMessage() {
        answer(DENY)

        val failure = resolve("A" to marker("$reference<b>")).exceptionOrNull()

        assertTrue(failure!!.message, "&lt;b&gt;" in failure.message!!)
    }

    private fun keepAReadWithoutConsentAwayFromTheRealOp() {
        OPManager.executable = "/nonexistent/op"
    }

    private fun resolveWithFailingOp(failure: Exception) =
        EnvSecrets.resolve(
            project,
            mapOf("A" to marker(reference)),
            SecretReader(MacroConsent::require) { _, _ -> throw failure },
        )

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
        assertEquals("<$reference>", resolveInAReadActionOffTheUiThread().getOrThrow()["A"])
    }

    fun testADenyAfterTheAllowButtonAllowsNothing() {
        val shown = notifications()
        resolveInAReadActionOffTheUiThread()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        answer(DENY)

        Notification.fire(shown.single(), shown.single().actions.single(), null)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(1, questions.size)
        assertFalse(MacroConsent.isAllowed(project, reference, ""))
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
