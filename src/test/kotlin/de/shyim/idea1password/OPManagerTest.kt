package de.shyim.idea1password

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.io.File

/** Checks the arguments, account handling and error reporting of each `op` call against a fake `op`. */
class OPManagerTest : BasePlatformTestCase() {
    private lateinit var dir: File
    private val inheritedAccount = System.getenv("OP_ACCOUNT") ?: "<unset>"

    override fun setUp() {
        super.setUp()
        dir = kotlin.io.path.createTempDirectory("fake-op").toFile()
        val fake = File("src/test/testData/fake-op/op").copyTo(dir.resolve("op"))
        fake.setExecutable(true)
        OPManager.executable = fake.path
        configure(account = "")
    }

    override fun tearDown() {
        try {
            OPManager.executable = "op"
            OPManager.timeoutMillis = 30_000
            configure(account = "", vault = "", recipe = "letters,digits,symbols,32")
            dir.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testPreviewPassesTheFilePath() {
        val source = source()

        assertEquals("resolved", OPManager.preview(project, source))

        assertCall("ARGV: [inject] [--in-file] [${source.path}]", inheritedAccount)
    }

    fun testPreviewSendsTheAccount() {
        configure(account = "work")
        val source = source()

        OPManager.preview(project, source)

        assertCall("ARGV: [inject] [--in-file] [${source.path}]", "work")
    }

    fun testListItemsReadsTheConfiguredVault() {
        val items = OPManager.listItemsInVault(project)

        assertEquals(listOf("i1/db/Private"), items.map { "${it.id}/${it.title}/${it.vaultName}" })
        assertCall("ARGV: [item] [list] [--format] [json] [--vault] [Team]", inheritedAccount)
    }

    fun testUnconfiguredVaultSearchesAllVaults() {
        OnePasswordSettings.getInstance(project).loadState(OnePasswordState())

        OPManager.listItemsInVault(project)

        assertCall("ARGV: [item] [list] [--format] [json]", inheritedAccount)
    }

    fun testListItemsSendsTheAccount() {
        configure(account = "work")

        OPManager.listItemsInVault(project)

        assertCall("ARGV: [item] [list] [--format] [json] [--vault] [Team]", "work")
    }

    fun testGetItemReturnsFieldReferences() {
        val item = OPManager.getItem(project, "i1")

        assertEquals("i1/db", "${item.id}/${item.title}")
        val fields = item.fields.map { "${it.label} ${it.type} ${it.reference}" }
        val expected = listOf(
            "password CONCEALED op://Private/db/password",
            "Host name STRING op://Private/db/Host name",
            "x2 STRING op://Private/db/x2",
        )
        assertEquals(expected, fields)
        assertCall("ARGV: [item] [get] [i1] [--format] [json] [--vault] [Team]", inheritedAccount)
    }

    fun testRepeatedFieldLabelsNameTheSectionOrId() {
        val labels = OPManager.getItem(project, "repeated").fields.map { it.label }

        val expected = listOf("user (staging)", "user (prod)", "token (c)", "token (d)", "user (e)", "token (c) (f)")
        assertEquals(expected, labels)
    }

    fun testLabelSharedByTwoFieldsNamesTheSectionOrId() {
        val labels = OPManager.getItem(project, "paired").fields.map { it.label }

        assertEquals(listOf("user (staging)", "user (b)"), labels)
    }

    fun testItemRowsNameTheVault() {
        assertEquals(listOf("db" to "Private"), OPManager.listItemsInVault(project).map { it.title to it.vaultName })
    }

    fun testAOneTimePasswordReferenceAsksForTheCodeNotTheSeed() {
        dir.resolve("output").writeText(
            """{"id":"i1","title":"db","fields":[{"id":"o","type":"OTP","label":"otp","reference":"op://v/i/otp"}]}""",
        )

        assertEquals("op://v/i/otp?attribute=otp", OPManager.getItem(project, "i1").fields.single().reference)
    }

    fun testGetItemSendsTheAccount() {
        configure(account = "work")

        OPManager.getItem(project, "i1")

        assertCall("ARGV: [item] [get] [i1] [--format] [json] [--vault] [Team]", "work")
    }

    fun testListItemsReadsAListOfSeveralHundredItems() {
        dir.resolve("many-items").createNewFile()

        assertEquals((0 until 600).map { "i$it" }, OPManager.listItemsInVault(project).map { it.id })
    }

    fun testAnExitCodeOtherThanOneIsAFailure() {
        dir.resolve("fail").writeText("6")

        val error = runCatching { OPManager.readPath("op://v/i/f", "") }.exceptionOrNull()

        assertTrue(error is CommandExecutionFailed)
        assertEquals("fake failure\n", error?.message)
    }

    fun testGeneratePasswordPassesTheRecipeAndPipesNoInput() {
        assertEquals("op://Private/db/password", OPManager.generatePassword(project, "DB prod"))

        assertCall(CREATE, inheritedAccount)
    }

    fun testTheNullDeviceDependsOnTheSystem() {
        assertEquals(File("NUL"), OPManager.nullDevice(isWindows = true))
        assertEquals(File("/dev/null"), OPManager.nullDevice(isWindows = false))
    }

    fun testGeneratePasswordSendsTheAccount() {
        configure(account = "work")

        OPManager.generatePassword(project, "DB prod")

        assertCall(CREATE, "work")
    }

    fun testGeneratePasswordOmitsABlankTitle() {
        for (title in listOf("", "   ")) {
            dir.resolve("calls.log").delete()

            assertEquals("op://Private/db/password", OPManager.generatePassword(project, title))

            assertCall(CREATE.replace(" [--title=DB prod]", ""), inheritedAccount)
        }
    }

    fun testReadPathSendsTheAccount() {
        configure(account = "work")

        assertEquals("secret-value", OPManager.readPath("op://v/i/f", "work"))

        assertCall("ARGV: [read] [-n] [op://v/i/f]", "work")
    }

    fun testEveryCallReportsStderrOnFailure() {
        dir.resolve("fail").createNewFile()
        val source = source()
        val calls = listOf<() -> Any>(
            { OPManager.preview(project, source) },
            { OPManager.listItemsInVault(project) },
            { OPManager.getItem(project, "i1") },
            { OPManager.generatePassword(project, "DB prod") },
            { OPManager.readPath("op://v/i/f", "") },
        )

        for (call in calls) {
            val error = runCatching { call() }.exceptionOrNull()
            assertTrue(error is CommandExecutionFailed)
            assertEquals("fake failure\n", error?.message)
        }
    }

    fun testEveryCallReportsATimeout() {
        dir.resolve("slow").createNewFile()
        OPManager.timeoutMillis = 200
        val source = source()
        val calls = listOf<() -> Any>(
            { OPManager.preview(project, source) },
            { OPManager.listItemsInVault(project) },
            { OPManager.getItem(project, "i1") },
            { OPManager.generatePassword(project, "DB prod") },
            { OPManager.readPath("op://v/i/f", "") },
        )

        for (call in calls) {
            val error = runCatching { call() }.exceptionOrNull()
            assertTrue(error is CommandTimedOut)
            assertEquals("`op` did not finish within 200 ms", error?.message)
        }
    }

    fun testUnreadableOutputIsNeverRepeatedInTheError() {
        val truncated = """{"fields":[{"id":"password","value":"$MARKER"""
        val unexpected = """{"fields":"$MARKER"}"""
        val calls = listOf<() -> Any>(
            { OPManager.listItemsInVault(project) },
            { OPManager.getItem(project, "i1") },
            { OPManager.generatePassword(project, "DB prod") },
        )

        for (output in listOf(truncated, unexpected)) {
            dir.resolve("output").writeText(output)
            for (call in calls) {
                val error = runCatching { call() }.exceptionOrNull()!!
                assertFalse(error.stackTraceToString(), MARKER in error.stackTraceToString())
                // The actions show this type to the user instead of letting the IDE log it.
                assertTrue(error.toString(), error is CommandExecutionFailed)
                assertEquals("Unreadable response from `op`", error.message)
            }
        }
    }

    fun testWithoutAProjectOpUsesItsDefaults() {
        configure(account = "work")

        OPManager.listItemsInVault(null)

        assertCall("ARGV: [item] [list] [--format] [json]", inheritedAccount)
    }

    fun testGetItemWithoutAProjectUsesTheDefaults() {
        configure(account = "work")

        OPManager.getItem(null, "i1")

        assertCall("ARGV: [item] [get] [i1] [--format] [json]", inheritedAccount)
    }

    // Non-default values prove that the settings reach the command.
    private fun configure(account: String, vault: String = "Team", recipe: String = "letters,digits,20") {
        val settings = OnePasswordSettings.getInstance(project)
        settings.setAccount(account)
        settings.setVault(vault)
        settings.setUsePasswordRecipe(recipe)
    }

    private fun source() = dir.resolve("config.env").apply { writeText("A=op://v/i/f\n") }

    private fun assertCall(argv: String, account: String, stdin: String = "") {
        val expected = "$argv\nOP_ACCOUNT=$account\nSTDIN:$stdin\n"
        assertEquals(expected, dir.resolve("calls.log").readText())
    }

    private companion object {
        const val MARKER = "not-a-real-secret"
        const val CREATE = "ARGV: [item] [create] [--format] [json] [--category=login]" +
            " [--generate-password=letters,digits,20] [--title=DB prod] [--vault] [Team]"
    }
}
