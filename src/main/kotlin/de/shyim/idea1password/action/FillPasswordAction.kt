package de.shyim.idea1password.action

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.project.DumbAwareAction
import de.shyim.idea1password.OnePassword
import javax.swing.JPasswordField

class FillPasswordAction : DumbAwareAction(OnePassword.message("fillPasswordAction"), "", OnePassword.ICON) {
    init {
        enableInModalLoginAndSettingsDialogs()
    }

    private fun enableInModalLoginAndSettingsDialogs() {
        isEnabledInModalContext = true
    }

    override fun getActionUpdateThread() = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = target(e) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val field = target(e) ?: return
        PasswordFill(e.project, field, PasswordPrompts(e.project, field)).start()
    }

    private fun target(e: AnActionEvent): JPasswordField? =
        (e.getData(PlatformCoreDataKeys.CONTEXT_COMPONENT) as? JPasswordField)?.takeIf { it.isEditable && it.isEnabled }
}
