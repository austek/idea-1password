package de.shyim.idea1password

import com.intellij.execution.ExecutionException
import com.intellij.ide.macro.MacroWithParams
import com.intellij.ide.macro.PromptingMacro
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange

// A PromptingMacro is expanded outside a read action, so it can show the consent dialog.
class OnePasswordMacro internal constructor(
    require: (Project?, String) -> String = MacroConsent::require,
    read: (String, String) -> String,
) : PromptingMacro(), MacroWithParams {
    constructor() : this(read = OPManager::readPath)

    private val secrets = SecretReader(require, read)

    override fun getName(): String {
        return "1Password"
    }

    override fun getDescription(): String {
        return OnePassword.message("macroDescription")
    }

    // PromptingMacro does not parse `$1Password(reference)$` by itself.
    override fun getRangeForSuffix(s: CharSequence, from: Int, to: Int): TextRange? {
        if (s[to] != '(') return super.getRangeForSuffix(s, from, to)
        val end = s.indexOf(")$", to)
        return if (end < 0) null else TextRange.create(from, end + 2)
    }

    override fun expandOccurence(context: DataContext, occurence: String): String? {
        if (!occurence.endsWith(")$")) return null
        return expand(context, occurence.substringAfter('(').removeSuffix(")$"))
    }

    override fun expand(dataContext: DataContext, vararg args: String): String? {
        if (args.size != 1) return null
        // Java run configurations give no project for VM Options, so calls without one share an answer per reference.
        val project = CommonDataKeys.PROJECT.getData(dataContext)
        return read(project, args[0])
    }

    // The IDE reports a read failure that leaves a macro as an error of the plugin.
    private fun read(project: Project?, reference: String): String =
        try {
            secrets.read(project, reference)
        } catch (failure: CommandExecutionFailed) {
            MacroConsent.stopAfterFailedRead(project, reference, failure)
        } catch (failure: ExecutionException) {
            MacroConsent.stopAfterFailedRead(project, reference, failure)
        }

    override fun promptUser(context: DataContext, label: String?, defaultValue: String?): String? = null
}
