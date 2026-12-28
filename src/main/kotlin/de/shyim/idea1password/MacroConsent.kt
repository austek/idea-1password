package de.shyim.idea1password

import com.intellij.ide.macro.Macro.ExecutionCancelledException
import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.text.StringUtil

/** Remembers which secret references the user lets the macro read. */
internal object MacroConsent {
    private const val DENY = 1

    // Stored for the application: a cloned project can ship project files that hold answers.
    private const val ALLOWED = "1password.macro.allowed"

    /**
     * Returns the account that [reference] may be read with, asking the user if needed.
     * Throws [ProcessCanceledException] after a refusal.
     * Throws [ExecutionCancelledException] when the caller cannot show a dialog.
     */
    fun require(project: Project?, reference: String): String {
        val account = account(project)
        if (isAllowed(project, reference, account)) return account
        request(project, account, reference)
        // The account can change while the dialog is open, and the new account needs its own answer.
        return if (account(project) == account) account else require(project, reference)
    }

    private fun request(project: Project?, account: String, reference: String) {
        if (!canAsk()) {
            tell(project, "macroConsentCannotAsk", reference)
            // A background read action retries for ever on a ProcessCanceledException, so do not throw one here.
            throw ExecutionCancelledException()
        }
        if (!askAndRemember(project, account, reference)) {
            tell(project, "macroConsentRefused", reference)
            // A refusal must stop the launch, and the platform starts the program after an ExecutionCancelledException.
            throw ProcessCanceledException()
        }
    }

    fun isAllowed(project: Project?, reference: String, account: String): Boolean =
        entry(project, account, reference) in allowed()

    fun allow(project: Project?, reference: String, account: String = account(project)) {
        PropertiesComponent.getInstance().setList(ALLOWED, allowed() + entry(project, account, reference))
    }

    /** Forgets the answers of every project, and those given without a project, and returns how many there were. */
    fun forget(): Int {
        val count = allowed().distinct().size
        PropertiesComponent.getInstance().setList(ALLOWED, emptyList())
        return count
    }

    private fun allowed(): List<String> = PropertiesComponent.getInstance().getList(ALLOWED).orEmpty()

    // Another account can hold another secret under the same reference.
    private fun entry(project: Project?, account: String, reference: String) =
        listOf(project?.locationHash, account, reference).joinToString("\t") { escape(it.orEmpty()) }

    // Keeps the separator out of a field, so that different fields never join into the same entry.
    private fun escape(field: String) = field.replace("\\", "\\\\").replace("\t", "\\t")

    private fun account(project: Project?): String =
        project?.let { OnePasswordSettings.getInstance(it).getAccount() }.orEmpty()

    private fun canAsk(): Boolean {
        val application = ApplicationManager.getApplication()
        return application.isDispatchThread || !application.isReadAccessAllowed
    }

    private fun askAndRemember(project: Project?, account: String, reference: String): Boolean {
        var allowed = false
        ApplicationManager.getApplication().invokeAndWait {
            allowed = ask(project, account, reference)
            // Saved on the UI thread, as the Forget button is, so a later click cannot be overwritten.
            if (allowed) allow(project, reference, account)
        }
        return allowed
    }

    private fun ask(project: Project?, account: String, reference: String): Boolean =
        Messages.showDialog(
            project,
            question(project, account, reference),
            OnePassword.message("macroConsentTitle"),
            arrayOf(OnePassword.message("macroConsentAllow"), OnePassword.message("macroConsentDeny")),
            DENY,
            Messages.getWarningIcon(),
        ) == 0

    private fun question(project: Project?, account: String, reference: String): String {
        val key = if (project == null) "macroConsentQuestionEveryProject" else "macroConsentQuestion"
        return OnePassword.message(key, StringUtil.escapeXmlEntities(reference), accountName(account))
    }

    private fun accountName(account: String): String =
        if (account.isEmpty()) OnePassword.message("macroConsentDefaultAccount")
        else OnePassword.message("macroConsentNamedAccount", StringUtil.escapeXmlEntities(account))

    /**
     * Reports that [reference] could not be read and stops the caller.
     * Throws [ProcessCanceledException]. In a background read action, throws [ExecutionCancelledException],
     * and the program can start.
     */
    fun stopAfterFailedRead(project: Project?, reference: String, failure: Exception): Nothing {
        // Only the class is logged: the message can hold the raw error output of `op`.
        thisLogger().warn("Could not read a secret: ${failure.javaClass.name}")
        if (!canAsk()) {
            tell(project, "macroReadFailedCannotStop", reference)
            throw ExecutionCancelledException()
        }
        tell(project, readFailureKey(failure), reference)
        throw ProcessCanceledException()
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
