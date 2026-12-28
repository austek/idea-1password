package de.shyim.idea1password

import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.testFramework.LoggedErrorProcessor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.action.FillPasswordAction
import de.shyim.idea1password.action.FillPrompts
import de.shyim.idea1password.action.PasswordFill
import de.shyim.idea1password.dict.VaultItemField
import de.shyim.idea1password.dict.VaultListItem
import java.io.File
import javax.swing.JComponent
import javax.swing.JPasswordField
import javax.swing.JTextField

class PasswordFillTest : BasePlatformTestCase() {
    private lateinit var dir: File
    private val field = JPasswordField("old")
    private val prompts = Prompts()
    private var open = true

    override fun setUp() {
        super.setUp()
        dir = kotlin.io.path.createTempDirectory("fake-op").toFile()
        val fake = File("src/test/testData/fake-op/op").copyTo(dir.resolve("op"))
        fake.setExecutable(true)
        OPManager.executable = fake.path
    }

    override fun tearDown() {
        try {
            OPManager.executable = "op"
            dir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testFillsTheFieldAndReplacesItsText() {
        fill()

        assertEquals("secret-value", text())
        assertEquals(emptyList<String>(), prompts.errors)
    }

    fun testAOneTimePasswordFieldFillsTheCodeNotTheSeed() {
        prompts.beforeItemPick = {
            dir.resolve("output").writeText(
                """{"id":"i1","title":"db","fields":[{"id":"o","type":"OTP","label":"otp","reference":"op://v/i/otp"}]}""",
            )
        }
        prompts.beforeFieldPick = { dir.resolve("output").delete() }

        fill()

        assertTrue(calls(), "[op://v/i/otp?attribute=otp]" in calls())
    }

    fun testAnOrdinaryFieldIsReadByItsPlainReference() {
        fill()

        assertTrue(calls(), "[op://Private/db/password]" in calls())
    }

    fun testAnEmptyValueIsRefused() {
        prompts.beforeFieldPick = { dir.resolve("output").writeText("") }

        fill()

        assertEquals("old", text())
        assertEquals(listOf(OnePassword.message("fillPasswordEmpty")), prompts.errors)
    }

    fun testAFillWorksAgainAfterAnUnexpectedError() {
        var reads = 0
        val read = { _: String, _: String -> if (reads++ == 0) error("boom") else "secret-value" }
        val fill = PasswordFill(project, field, prompts, read) { open }
        LoggedErrorProcessor.executeAndReturnLoggedError {
            fill.start()
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        }

        fill.start()
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEquals("secret-value", text())
    }

    fun testReadsWithTheAccountOfTheProject() {
        val settings = OnePasswordSettings.getInstance(project)
        settings.setAccount("work")
        try {
            fill()
        } finally {
            settings.setAccount("")
        }

        assertTrue(calls(), Regex("\\[read].*\nOP_ACCOUNT=work") in calls())
    }

    fun testFillsWithoutAProject() {
        PasswordFill(null, field, prompts) { open }.start()
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEquals("secret-value", text())
    }

    fun testAFailedReadLeavesTheField() {
        prompts.beforeFieldPick = { dir.resolve("fail").createNewFile() }

        fill()

        assertEquals("old", text())
        assertTrue(prompts.errors.single(), "fake failure" in prompts.errors.single())
    }

    fun testAMissingOpIsReported() {
        OPManager.executable = "/nonexistent/op"

        fill()

        assertEquals(listOf(OnePassword.message("fillPasswordOpNotStarted")), prompts.errors)
    }

    fun testAClosedDialogReadsNothing() {
        prompts.beforeFieldPick = { open = false }

        fill()

        assertEquals("old", text())
        assertFalse("[read]" in calls())
    }

    fun testADialogClosedDuringTheReadKeepsTheField() {
        fillWhileTheReadRuns { open = false }

        assertEquals("old", text())
    }

    fun testAFieldDisabledDuringTheReadIsNotWritten() {
        fillWhileTheReadRuns { field.isEnabled = false }

        assertEquals("old", text())
    }

    fun testAFieldMadeReadOnlyDuringTheReadIsNotWritten() {
        fillWhileTheReadRuns { field.isEditable = false }

        assertEquals("old", text())
    }

    fun testAMultiLineValueIsRefused() {
        prompts.beforeFieldPick = { dir.resolve("output").writeText("a\nb") }

        fill()

        assertEquals("old", text())
        assertEquals(listOf(OnePassword.message("fillPasswordMultiline")), prompts.errors)
    }

    fun testAnItemWithoutFieldsIsReported() {
        prompts.beforeItemPick = { dir.resolve("output").writeText("""{"id":"i1","title":"db","fields":[]}""") }

        fill()

        assertEquals(listOf(OnePassword.message("fillPasswordNoFields")), prompts.errors)
        assertEquals(0, prompts.fieldLists)
    }

    fun testASecondStartWhileRunningDoesNothing() {
        keepingTasksAsynchronousInHeadlessIde {
            passwordFill().start()
            passwordFill().start()
            PlatformTestUtil.waitWithEventsDispatching("no password written", { text() == "secret-value" }, 30)
        }

        assertEquals(1, prompts.itemLists)
        assertEquals(1, calls().split("[item] [list]").size - 1)
    }

    fun testEnabledOnlyOnAnEditablePasswordField() {
        assertTrue(isEnabledOn(JPasswordField()))
        assertFalse(isEnabledOn(JTextField()))
        assertFalse(isEnabledOn(JPasswordField().apply { isEditable = false }))
    }

    private fun keepingTasksAsynchronousInHeadlessIde(test: () -> Unit) =
        PlatformTestUtil.withSystemProperty<RuntimeException>("intellij.progress.task.ignoreHeadless", "true") { test() }

    private fun passwordFill() = PasswordFill(project, field, prompts) { open }

    private fun fill() {
        passwordFill().start()
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
    }

    private fun fillWhileTheReadRuns(change: () -> Unit) {
        val read = { _: String, _: String ->
            change()
            "secret-value"
        }
        PasswordFill(project, field, prompts, read) { open }.start()
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
    }

    private fun text() = String(field.password)

    private fun calls() = dir.resolve("calls.log").readText()

    private fun isEnabledOn(component: JComponent): Boolean {
        val action = FillPasswordAction()
        val context = SimpleDataContext.getSimpleContext(PlatformCoreDataKeys.CONTEXT_COMPONENT, component)
        val event = TestActionEvent.createTestEvent(action, context)
        action.update(event)
        return event.presentation.isEnabled
    }

    private class Prompts : FillPrompts {
        val errors = mutableListOf<String>()
        var itemLists = 0
        var fieldLists = 0
        var beforeItemPick: () -> Unit = {}
        var beforeFieldPick: () -> Unit = {}

        override fun chooseItem(items: List<VaultListItem>, onPick: (VaultListItem) -> Unit) {
            itemLists++
            beforeItemPick()
            onPick(items.first())
        }

        override fun chooseField(fields: List<VaultItemField>, onPick: (VaultItemField) -> Unit) {
            fieldLists++
            beforeFieldPick()
            onPick(fields.first())
        }

        override fun error(message: String) {
            errors.add(message)
        }
    }
}
