package de.shyim.idea1password

import com.intellij.ide.macro.Macro
import com.intellij.ide.macro.MacroWithParams
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project

class OnePasswordMacro : Macro(), MacroWithParams {
    override fun getName(): String {
        return "1Password"
    }

    override fun getDescription(): String {
        return OnePassword.message("macroDescription")
    }

    override fun expand(dataContext: DataContext, vararg args: String): String? {
        return if (args.size == 1) {
            // It might be a bug but in the Java application run config,
            // we get access to the Project from the "Program Args" but not from VM Options
            val project = CommonDataKeys.PROJECT.getData(dataContext)
            readOffThread(project, args[0])
        } else null;
    }

    override fun expand(dataContext: DataContext): String? {
        return null
    }

    // The platform expands macros inside a read action and reports an error if a process starts there.
    // Keep the wait non-cancellable: a cancelled read action runs again and would start `op` again.
    private fun readOffThread(project: Project?, reference: String): String {
        val read = ApplicationManager.getApplication().executeOnPooledThread<Result<String>> {
            runCatching { OPManager.readPath(project, reference) }
        }
        return read.get().getOrThrow()
    }
}
