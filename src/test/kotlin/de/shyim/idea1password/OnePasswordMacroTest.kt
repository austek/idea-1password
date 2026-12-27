package de.shyim.idea1password

import com.intellij.ide.macro.Macro
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.ex.ApplicationManagerEx
import com.intellij.openapi.util.Computable
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.concurrency.AppExecutorUtil
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Checks the value and the error of [OnePasswordMacro.expand] inside a read action. */
class OnePasswordMacroTest : BasePlatformTestCase() {
    private lateinit var dir: File

    override fun setUp() {
        super.setUp()
        dir = kotlin.io.path.createTempDirectory("fake-op").toFile()
        val fake = File("src/test/testData/fake-op/op").copyTo(dir.resolve("op"))
        fake.setExecutable(true)
        OPManager.executable = fake.path
        MacroConsent.allow(project, "op://v/i/f")
    }

    override fun tearDown() {
        try {
            OPManager.executable = "op"
            MacroConsent.forget()
            OnePasswordSettings.getInstance(project).loadState(OnePasswordState())
            dir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testExpandsInsideAReadAction() {
        assertEquals("secret-value", expandInReadAction().getOrThrow())
    }

    fun testKeepsTheErrorOfOpInsideTheMacro() {
        dir.resolve("fail").createNewFile()

        val failure = expandInReadAction().exceptionOrNull()

        assertTrue(failure is Macro.ExecutionCancelledException)
        assertTrue(dir.resolve("calls.log").readText().contains("[read] [-n] [op://v/i/f]"))
    }

    fun testReadsWithTheApprovedAccountWhenTheSettingChangesBeforeTheRead() {
        val settings = OnePasswordSettings.getInstance(project)
        settings.setAccount("approved")
        MacroConsent.allow(project, "op://v/i/f")

        expandInReadAction(macroThatChangesTheAccountBeforeTheRead()).getOrThrow()

        assertTrue(dir.resolve("calls.log").readText().contains("OP_ACCOUNT=approved\n"))
    }

    private fun macroThatChangesTheAccountBeforeTheRead() = OnePasswordMacro { reference, account ->
        OnePasswordSettings.getInstance(project).setAccount("other-account")
        OPManager.readPath(reference, account)
    }

    fun testReadsOutsideTheReadAction() {
        var readAccess: Boolean? = null
        val macro = OnePasswordMacro { _, _ ->
            readAccess = ApplicationManager.getApplication().isReadAccessAllowed
            "value"
        }

        assertEquals("value", expandInReadAction(macro).getOrThrow())

        assertEquals(false, readAccess)
    }

    fun testSendsTheReferenceAndTheAccount() {
        OnePasswordSettings.getInstance(project).loadState(OnePasswordState().apply { account = "work" })
        MacroConsent.allow(project, "op://v/i/f")

        assertEquals("secret-value", expandInReadAction().getOrThrow())

        assertEquals(
            "ARGV: [read] [-n] [op://v/i/f]\nOP_ACCOUNT=work\nSTDIN:\n",
            dir.resolve("calls.log").readText(),
        )
    }

    fun testReadsOnceWhenAWriteActionWaits() {
        val reads = AtomicInteger()
        val writeWaited = AtomicBoolean()
        val macro = macroWithAWaitingWrite(reads, writeWaited)
        val expand = Callable { macro.expand(SimpleDataContext.getProjectContext(project), "op://v/i/f") }

        val value = ReadAction.nonBlocking(expand).submit(AppExecutorUtil.getAppExecutorService())

        assertEquals("value", PlatformTestUtil.waitForFuture(value, 10_000))
        assertEquals(1, reads.get())
        assertTrue("No write action waited during the read", writeWaited.get())
    }

    private fun macroWithAWaitingWrite(reads: AtomicInteger, writeWaited: AtomicBoolean) = OnePasswordMacro { _, _ ->
        if (reads.incrementAndGet() == 1) {
            val application = ApplicationManagerEx.getApplicationEx()
            application.invokeLater { application.runWriteAction {} }
            writeWaited.set(waitUntil(seconds = 5) { application.isWriteActionPending })
            giveACancellableWaitTimeToReadAgain(reads)
        }
        "value"
    }

    private fun giveACancellableWaitTimeToReadAgain(reads: AtomicInteger) = waitUntil(seconds = 1) { reads.get() > 1 }

    private fun waitUntil(seconds: Long, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(10)
        return condition()
    }

    private fun expandInReadAction(macro: OnePasswordMacro = OnePasswordMacro()): Result<String?> {
        val application = ApplicationManager.getApplication()
        val expand = Computable {
            macro.expand(SimpleDataContext.getProjectContext(project), "op://v/i/f")
        }
        // The platform logs an exception that leaves a pooled thread, so it travels as a value.
        return application.executeOnPooledThread<Result<String?>> {
            runCatching { application.runReadAction(expand) }
        }.get()
    }
}
