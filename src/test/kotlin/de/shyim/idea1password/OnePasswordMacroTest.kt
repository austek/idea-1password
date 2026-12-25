package de.shyim.idea1password

import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.Computable
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.io.File

/** Checks the value and the error of the macro when the platform expands it inside a read action. */
class OnePasswordMacroTest : BasePlatformTestCase() {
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

    fun testExpandsInsideAReadAction() {
        assertEquals("secret-value", expandInReadAction().getOrThrow())
    }

    fun testReportsTheErrorOfOp() {
        dir.resolve("fail").createNewFile()

        val failure = expandInReadAction().exceptionOrNull()

        assertEquals(CommandExecutionFailed::class.java, failure?.javaClass)
        assertEquals("fake failure\n", failure?.message)
    }

    private fun expandInReadAction(): Result<String?> {
        val application = ApplicationManager.getApplication()
        val expand = Computable {
            OnePasswordMacro().expand(SimpleDataContext.getProjectContext(project), "op://v/i/f")
        }
        // The platform logs an exception that leaves a pooled thread, so it travels as a value.
        return application.executeOnPooledThread<Result<String?>> {
            runCatching { application.runReadAction(expand) }
        }.get()
    }
}
