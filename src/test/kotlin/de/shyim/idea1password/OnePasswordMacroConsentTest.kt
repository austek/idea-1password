package de.shyim.idea1password

import com.intellij.ide.macro.Macro
import com.intellij.ide.macro.MacroManager
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import java.io.File
import javax.swing.JButton
import javax.swing.JLabel

/** Checks that [OnePasswordMacro] asks the user before it reads a secret. */
class OnePasswordMacroConsentTest : BasePlatformTestCase() {
    private val questions = mutableListOf<String>()
    private val reads = mutableListOf<String>()
    private val macro = OnePasswordMacro { reference, _ ->
        reads.add(reference)
        "value"
    }

    private val reference get() = "op://v/i/$name"
    private val inProject get() = SimpleDataContext.getProjectContext(project)
    private var fakeOpDir: File? = null

    override fun tearDown() {
        try {
            TestDialogManager.setTestDialog(TestDialog.DEFAULT)
            OPManager.executable = "op"
            MacroConsent.forget()
            fakeOpDir?.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testAsksBeforeTheFirstRead() {
        answer(ALLOW)

        assertEquals("value", macro.expand(inProject, reference))

        assertEquals(1, questions.size)
        assertTrue(questions.single().contains(reference))
        assertEquals(listOf(reference), reads)
    }

    fun testDoesNotAskAgainForAnAllowedReference() {
        answer(ALLOW)

        macro.expand(inProject, reference)
        macro.expand(inProject, reference)

        assertEquals(1, questions.size)
        assertEquals(2, reads.size)
    }

    fun testAsksAgainForAnotherReference() {
        answer(ALLOW)

        macro.expand(inProject, reference)
        macro.expand(inProject, "$reference-other")

        assertEquals(2, questions.size)
    }

    fun testARefusalStopsTheLaunchWithoutARead() {
        answer(DENY)

        val failure = runCatching { macro.expand(inProject, reference) }.exceptionOrNull()

        assertTrue(failure is ProcessCanceledException)
        assertEmpty(reads)
    }

    fun testARefusalIsNotRemembered() {
        answer(DENY)

        expandRefused(reference)
        expandRefused(reference)

        assertEquals(2, questions.size)
    }

    fun testARefusalTellsTheUser() {
        val shown = notifications()
        answer(DENY)

        expandRefused(reference)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(OnePassword.message("macroConsentRefused", reference), shown.single().content)
    }

    fun testOneAnswerWithoutAProjectCoversEveryLaterReadWithoutAProject() {
        answer(ALLOW)

        macro.expand(DataContext.EMPTY_CONTEXT, reference)
        macro.expand(DataContext.EMPTY_CONTEXT, reference)

        assertEquals(1, questions.size)
    }

    fun testAnAnswerForAProjectDoesNotCoverAReadWithoutAProject() {
        answer(ALLOW)

        macro.expand(inProject, reference)
        macro.expand(DataContext.EMPTY_CONTEXT, reference)

        assertEquals(2, questions.size)
    }

    fun testSaysWhenTheAnswerCoversEveryProject() {
        answer(ALLOW)

        macro.expand(inProject, reference)
        macro.expand(DataContext.EMPTY_CONTEXT, reference)

        assertFalse(questions.first().contains(EVERY_PROJECT))
        assertTrue(questions.last().contains(EVERY_PROJECT))
    }

    fun testTheSettingsButtonForgetsTheAnswersOfThisProject() {
        answer(ALLOW)
        macro.expand(inProject, reference)

        clickForgetButton()
        macro.expand(inProject, reference)

        assertEquals(2, questions.size)
    }

    fun testTheSettingsButtonForgetsTheAnswersWithoutAProject() {
        answer(ALLOW)
        macro.expand(DataContext.EMPTY_CONTEXT, reference)

        clickForgetButton()
        macro.expand(DataContext.EMPTY_CONTEXT, reference)

        assertEquals(2, questions.size)
    }

    fun testTheSettingsButtonForgetsTheAnswersOfOtherProjects() {
        val inOtherProject = SimpleDataContext.getProjectContext(ProjectManager.getInstance().defaultProject)
        answer(ALLOW)
        macro.expand(inOtherProject, reference)

        clickForgetButton()
        macro.expand(inOtherProject, reference)

        assertEquals(2, questions.size)
    }

    fun testSaysThatTheProgramCanStartWithoutTheSecret() {
        val shown = notifications()
        val application = ApplicationManager.getApplication()

        application.executeOnPooledThread {
            runCatching { application.runReadAction<String?, Throwable> { macro.expand(inProject, reference) } }
        }.get()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(shown.single().content.contains("can start without it"))
    }

    fun testAsksAgainAfterTheAccountChanges() {
        val settings = OnePasswordSettings.getInstance(project)
        answer(ALLOW)
        macro.expand(inProject, reference)

        try {
            settings.setAccount("other-account")
            macro.expand(inProject, reference)
        } finally {
            settings.setAccount("")
        }

        assertEquals(2, questions.size)
    }

    fun testTheQuestionNamesTheAccount() {
        val settings = OnePasswordSettings.getInstance(project)
        answer(ALLOW)

        try {
            settings.setAccount("work<b>")
            macro.expand(inProject, reference)
        } finally {
            settings.setAccount("")
        }

        assertTrue(questions.single().contains("work&lt;b&gt;"))
    }

    fun testATabInAFieldDoesNotMatchAnotherAnswer() {
        val settings = OnePasswordSettings.getInstance(project)
        MacroConsent.allow(project, "x\t$reference", "work")
        answer(ALLOW)

        try {
            settings.setAccount("work\tx")
            macro.expand(inProject, reference)
        } finally {
            settings.setAccount("")
        }

        assertEquals(1, questions.size)
    }

    fun testAsksAgainWhenTheAnswerIsForgottenBeforeTheRead() {
        MacroConsent.allow(project, reference)
        answer(DENY)

        val failure = runCatching { macroThatForgetsAfterTheCheck().expand(inProject, reference) }.exceptionOrNull()

        assertTrue(failure is ProcessCanceledException)
        assertEquals(1, questions.size)
        assertEmpty(reads)
    }

    private fun macroThatForgetsAfterTheCheck(): OnePasswordMacro {
        var checks = 0
        return OnePasswordMacro({ project, reference ->
            MacroConsent.require(project, reference).also { if (checks++ == 0) MacroConsent.forget() }
        }) { reference, _ ->
            reads.add(reference)
            "value"
        }
    }

    fun testTheQuestionNamesTheDefaultAccount() {
        answer(ALLOW)

        macro.expand(inProject, reference)

        assertTrue(questions.single().contains("the default account of the 1Password CLI"))
    }

    fun testAsksForTheNewAccountWhenItChangesWhileTheQuestionIsOpen() {
        val settings = OnePasswordSettings.getInstance(project)
        answerAllowAndChangeTheAccount()

        try {
            macro.expand(inProject, reference)
        } finally {
            settings.setAccount("")
        }
        macro.expand(inProject, reference)

        assertEquals(2, questions.size)
        assertTrue(questions.last().contains("other-account"))
    }

    fun testAForgetThatFollowsTheAnswerIsNotUndone() {
        answerAllowAndThenForget()
        val expansion = ApplicationManager.getApplication()
            .executeOnPooledThread<String?> { macro.expand(inProject, reference) }
        PlatformTestUtil.waitForFuture(expansion)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        answer(ALLOW)
        macro.expand(inProject, reference)

        assertEquals(2, questions.size)
    }

    fun testTheSettingsButtonSaysThatItForgotOneApproval() {
        MacroConsent.forget()
        MacroConsent.allow(project, reference)

        assertContainsElements(clickForgetButton(), "Forgot 1 approval.")
    }

    fun testTheSettingsButtonSaysHowManyApprovalsItForgot() {
        MacroConsent.forget()
        MacroConsent.allow(project, reference)
        MacroConsent.allow(project, "op://vault/item/other")

        assertContainsElements(clickForgetButton(), "Forgot 2 approvals.")
    }

    fun testTheSettingsButtonSaysThatThereWasNothingToForget() {
        MacroConsent.forget()

        assertContainsElements(clickForgetButton(), "There were no approvals to forget.")
    }

    /** Returns the texts that the settings page shows in its labels after the click. */
    private fun clickForgetButton(): List<String> {
        val page = OnePasswordConfigurable(project)
        try {
            val panel = page.createComponent()
            val button = UIUtil.findComponentOfType(panel, JButton::class.java)
            assertNotNull(button)
            button!!.doClick()
            return UIUtil.findComponentsOfType(panel, JLabel::class.java).mapNotNull { it.text }
        } finally {
            page.disposeUIResources()
        }
    }

    fun testMarkupInAReferenceIsShownAsText() {
        answer(DENY)

        expandRefused("op://v/<b>i</b>/f")

        assertTrue(questions.single().contains("op://v/&lt;b&gt;i&lt;/b&gt;/f"))
    }

    fun testABackgroundReadActionCannotAskAndDoesNotRead() {
        answer(ALLOW)
        val application = ApplicationManager.getApplication()

        val failure = application.executeOnPooledThread<Throwable?> {
            runCatching { application.runReadAction<String?, Throwable> { macro.expand(inProject, reference) } }
                .exceptionOrNull()
        }.get()

        // A ProcessCanceledException here would make a background read action retry for ever.
        assertTrue(failure is Macro.ExecutionCancelledException)
        assertEmpty(questions)
        assertEmpty(reads)
    }

    fun testThePlatformExpandsTheMacroSyntax() {
        useFakeOp()
        answer(ALLOW)

        val expanded = MacroManager.getInstance()
            .expandMacrosInString("-p \$1Password($reference)\$ -q", true, inProject)

        assertEquals("-p secret-value -q", expanded)
        assertEquals(1, questions.size)
    }

    fun testSilentExpansionNeitherAsksNorReads() {
        val fakeOp = useFakeOp()
        answer(ALLOW)

        val expanded = MacroManager.getInstance()
            .expandSilentMacros("\$1Password($reference)\$", true, inProject)

        assertEquals("", expanded)
        assertFalse(fakeOp.resolve("calls.log").exists())
        assertEmpty(questions)
    }

    fun testTheMacroWithoutAReferenceReadsNothing() {
        answer(ALLOW)

        assertNull(macro.expandOccurence(inProject, "\$1Password\$"))

        assertEmpty(questions)
        assertEmpty(reads)
    }

    fun testAFailedReadStopsTheLaunchAndTellsTheUser() {
        useFakeOp().resolve("fail").createNewFile()

        assertLaunchStoppedWith("envSecretReadFailed")
    }

    fun testAMissingCliStopsTheLaunchAndTellsTheUser() {
        OPManager.executable = "/nonexistent/op"

        assertLaunchStoppedWith("envSecretOpNotStarted")
    }

    fun testAFailedReadThatCannotStopTheLaunchSaysSo() {
        useFakeOp().resolve("fail").createNewFile()
        MacroConsent.allow(project, reference)
        val shown = notifications()
        val application = ApplicationManager.getApplication()

        val failure = application.executeOnPooledThread<Throwable?> {
            runCatching { application.runReadAction<String?, Throwable> { OnePasswordMacro().expand(inProject, reference) } }
                .exceptionOrNull()
        }.get()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(failure is Macro.ExecutionCancelledException)
        assertEquals(OnePassword.message("macroReadFailedCannotStop", reference), shown.single().content)
    }

    private fun assertLaunchStoppedWith(messageKey: String) {
        val shown = notifications()
        answer(ALLOW)

        val failure = runCatching { OnePasswordMacro().expand(inProject, reference) }.exceptionOrNull()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(failure.toString(), failure is ProcessCanceledException)
        assertEquals(OnePassword.message(messageKey, reference), shown.single().content)
    }

    private fun expandRefused(reference: String) {
        assertTrue(runCatching { macro.expand(inProject, reference) }.isFailure)
    }

    private fun answer(option: Int) {
        TestDialogManager.setTestDialog { message ->
            questions.add(message)
            option
        }
    }

    private fun answerAllowAndChangeTheAccount() {
        TestDialogManager.setTestDialog { message ->
            questions.add(message)
            OnePasswordSettings.getInstance(project).setAccount("other-account")
            ALLOW
        }
    }

    private fun answerAllowAndThenForget() {
        TestDialogManager.setTestDialog { message ->
            questions.add(message)
            // Forgets once: the macro asks again if the Forget runs before its read.
            if (questions.size == 1) {
                ApplicationManager.getApplication().invokeLater({ MacroConsent.forget() }, ModalityState.any())
            }
            ALLOW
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

    private fun useFakeOp(): File {
        val dir = kotlin.io.path.createTempDirectory("fake-op").toFile().also { fakeOpDir = it }
        val fake = File("src/test/testData/fake-op/op").copyTo(dir.resolve("op"))
        fake.setExecutable(true)
        OPManager.executable = fake.path
        return dir
    }

    private companion object {
        const val ALLOW = 0
        const val DENY = 1
        const val EVERY_PROJECT = "all projects"
    }
}
