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
    private val require: (Project?, String) -> String = MacroConsent::require,
    private val read: (String, String) -> String,
) : PromptingMacro(), MacroWithParams {
    constructor() : this(read = OPManager::readPath)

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
        return readApproved(project, args[0])
    }

    private tailrec fun readApproved(project: Project?, reference: String): String {
        val account = require(project, reference)
        return readOffThread(project, reference, account) ?: readApproved(project, reference)
    }

    override fun promptUser(context: DataContext, label: String?, defaultValue: String?): String? = null

    // A caller can hold a read action, and the platform reports an error if a process starts there.
    // Keep the wait non-cancellable: a cancelled read action runs again and would start `op` again.
    // The caller stays blocked until `op` ends or times out, and the platform does not report the block.
    private fun readOffThread(project: Project?, reference: String, account: String): String? {
        val result = ApplicationManager.getApplication().executeOnPooledThread<Result<String?>> {
            runCatching { readIfStillAllowed(project, reference, account) }
        }
        return result.get().getOrThrow()
    }

    // Forget Allowed Secrets can run after the answer. A null result makes the caller ask again.
    private fun readIfStillAllowed(project: Project?, reference: String, account: String): String? =
        if (MacroConsent.isAllowed(project, reference, account)) read(reference, account) else null
}
