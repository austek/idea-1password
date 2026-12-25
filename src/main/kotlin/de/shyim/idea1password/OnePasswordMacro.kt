package de.shyim.idea1password

import com.intellij.ide.macro.MacroWithParams
import com.intellij.ide.macro.PromptingMacro
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange

// A PromptingMacro is expanded outside a read action, so it can show the consent dialog.
class OnePasswordMacro internal constructor(
    private val read: (Project?, String) -> String,
) : PromptingMacro(), MacroWithParams {
    constructor() : this(OPManager::readPath)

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
        // It might be a bug but in the Java application run config,
        // we get access to the Project from the "Program Args" but not from VM Options
        val project = CommonDataKeys.PROJECT.getData(dataContext)
        MacroConsent.require(project, args[0])
        return readOffThread(project, args[0])
    }

    override fun promptUser(context: DataContext, label: String?, defaultValue: String?): String? = null

    // A caller can hold a read action, and the platform reports an error if a process starts there.
    // Keep the wait non-cancellable: a cancelled read action runs again and would start `op` again.
    // The caller stays blocked until `op` ends or times out, and the platform does not report it.
    private fun readOffThread(project: Project?, reference: String): String {
        val result = ApplicationManager.getApplication().executeOnPooledThread<Result<String>> {
            runCatching { read(project, reference) }
        }
        return result.get().getOrThrow()
    }
}
