package de.shyim.idea1password

import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.LangDataKeys
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.progress.impl.CoreProgressManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import de.shyim.idea1password.action.GetFromOnePasswordAction
import de.shyim.idea1password.action.PreviewFileAction
import java.io.File

/** Checks that an action does not run `op` on the UI thread. */
class ActionBackgroundTest : BasePlatformTestCase() {
    private lateinit var dir: File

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

    fun testPreviewDoesNotRunOpOnTheUiThread() = assertRunsOpOffTheUiThread(PreviewFileAction())

    fun testListingItemsDoesNotRunOpOnTheUiThread() = assertRunsOpOffTheUiThread(GetFromOnePasswordAction())

    private fun assertRunsOpOffTheUiThread(action: AnAction) {
        myFixture.configureByText("config.env", "A=op://v/i/f\n")
        dir.resolve("hold").createNewFile()

        action.actionPerformed(event())

        waitFor("holding")
        // A UI thread that runs `op` gets here only after the fake gives up and leaves `released`.
        val blocked = dir.resolve("released").exists()
        dir.resolve("hold").delete()
        waitFor("released")
        // The action queues its popup or editor as it ends, and the editor must still be open then.
        PlatformTestUtil.waitWithEventsDispatching(
            "The task did not end",
            { CoreProgressManager.getCurrentIndicators().isEmpty() },
            20,
        )
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertFalse("`op` ran on the UI thread", blocked)
    }

    private fun waitFor(marker: String) =
        PlatformTestUtil.waitWithEventsDispatching("`op` left no $marker file", { dir.resolve(marker).exists() }, 20)

    private fun event(): AnActionEvent {
        val context = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, project)
            .add(LangDataKeys.EDITOR, myFixture.editor)
            .add(LangDataKeys.VIRTUAL_FILE, myFixture.file.virtualFile)
            .build()

        return AnActionEvent.createEvent(context, null, "", ActionUiKind.NONE, null)
    }
}
