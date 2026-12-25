package de.shyim.idea1password

import com.intellij.ide.macro.Macro.ExecutionCancelledException
import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.text.StringUtil

/** Remembers which secret references the user lets the macro read. */
internal object MacroConsent {
    private const val DENY = 1

    /**
     * Returns when [reference] may be read, asking the user if needed.
     * Throws after a refusal, or when the caller cannot show a dialog.
     */
    fun require(project: Project?, reference: String) {
        if (reference in allowed(project)) return
        if (!canAsk()) {
            tell(project, "macroConsentCannotAsk", reference)
            // A background read action retries for ever on a cancellation, so the launch may go on without the secret.
            throw ExecutionCancelledException()
        }
        if (!ask(project, reference)) {
            tell(project, "macroConsentRefused", reference)
            // The platform starts the program anyway after an ExecutionCancelledException.
            throw ProcessCanceledException()
        }
        allow(project, reference)
    }

    fun allow(project: Project?, reference: String) {
        PropertiesComponent.getInstance().setList(key(project), allowed(project) + reference)
    }

    /** Forgets the answers for [project], or those given without a project. */
    fun forget(project: Project?) {
        PropertiesComponent.getInstance().setList(key(project), emptyList())
    }

    private fun allowed(project: Project?): List<String> =
        PropertiesComponent.getInstance().getList(key(project)).orEmpty()

    // Stored for the application: a cloned project can ship project files that hold answers.
    private fun key(project: Project?) = "1password.macro.allowed.${project?.locationHash}"

    private fun canAsk(): Boolean {
        val application = ApplicationManager.getApplication()
        return application.isDispatchThread || !application.isReadAccessAllowed
    }

    private fun ask(project: Project?, reference: String): Boolean {
        var answer = DENY
        ApplicationManager.getApplication().invokeAndWait {
            answer = Messages.showDialog(
                project,
                question(project, reference),
                OnePassword.message("macroConsentTitle"),
                arrayOf(OnePassword.message("macroConsentAllow"), OnePassword.message("macroConsentDeny")),
                DENY,
                Messages.getWarningIcon(),
            )
        }
        return answer == 0
    }

    private fun question(project: Project?, reference: String): String {
        val key = if (project == null) "macroConsentQuestionEveryProject" else "macroConsentQuestion"
        return OnePassword.message(key, StringUtil.escapeXmlEntities(reference))
    }

    private fun tell(project: Project?, messageKey: String, reference: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("1Password")
            .createNotification(
                OnePassword.message(messageKey, StringUtil.escapeXmlEntities(reference)),
                NotificationType.WARNING,
            )
            .notify(project)
    }
}
