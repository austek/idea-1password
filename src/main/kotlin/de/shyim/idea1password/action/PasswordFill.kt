package de.shyim.idea1password.action

import com.intellij.execution.ExecutionException
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import de.shyim.idea1password.CommandExecutionFailed
import de.shyim.idea1password.OPManager
import de.shyim.idea1password.OnePassword
import de.shyim.idea1password.OnePasswordSettings
import de.shyim.idea1password.dict.VaultItemField
import de.shyim.idea1password.dict.VaultListItem
import javax.swing.JPasswordField

private const val RUNNING = "1password.fill.running"

internal val JPasswordField.acceptsInput: Boolean
    get() = isEditable && isEnabled

private var JPasswordField.isFillRunningFromAnyShortcutPress: Boolean
    get() = getClientProperty(RUNNING) != null
    set(running) = putClientProperty(RUNNING, running.takeIf { it })

internal interface FillPrompts {
    fun chooseItem(items: List<VaultListItem>, onPick: (VaultListItem) -> Unit)

    fun chooseField(fields: List<VaultItemField>, onPick: (VaultItemField) -> Unit)

    /** Shows [message] as plain text. */
    fun error(message: String)
}

/** Lets the user pick an item and a field, and writes the value of that field into [field]. */
internal class PasswordFill(
    private val project: Project?,
    private val field: JPasswordField,
    private val prompts: FillPrompts,
    private val read: (reference: String, account: String) -> String = OPManager::readPath,
    private val isOpen: () -> Boolean = field::isShowing,
) {
    private lateinit var modality: ModalityState

    fun start() {
        modality = ModalityState.stateForComponent(field)
        call({ OPManager.listItemsInVault(project) }) { prompts.chooseItem(it, ::pickItem) }
    }

    private fun pickItem(item: VaultListItem) =
        call({ OPManager.getItem(project, item.id).fields }) { fields ->
            if (fields.isEmpty()) prompts.error(OnePassword.message("fillPasswordNoFields"))
            else prompts.chooseField(fields, ::pickField)
        }

    private fun pickField(picked: VaultItemField) {
        val account = project?.let { OnePasswordSettings.getInstance(it).getAccount() }.orEmpty()
        call({ read(picked.reference, account) }, ::write)
    }

    private fun write(value: String) =
        when {
            !field.acceptsInput -> Unit
            value.isEmpty() -> prompts.error(OnePassword.message("fillPasswordEmpty"))
            value.wouldBeAlteredByAPasswordField() -> prompts.error(OnePassword.message("fillPasswordMultiline"))
            else -> field.text = value
        }

    private fun String.wouldBeAlteredByAPasswordField() = '\n' in this || '\r' in this

    private fun <T> call(op: () -> T, then: (T) -> Unit) {
        if (!isOpen() || field.isFillRunningFromAnyShortcutPress) return
        field.isFillRunningFromAnyShortcutPress = true
        object : Task.Backgroundable(project, OnePassword.message("fillPasswordAction"), false) {
            override fun run(indicator: ProgressIndicator) = releaseFieldEvenIfThrown { attempt(op, then) }
        }.queue()
    }

    private fun releaseFieldEvenIfThrown(attempt: () -> () -> Unit) {
        var next: () -> Unit = {}
        try {
            next = attempt()
        } finally {
            ApplicationManager.getApplication().invokeLater({ releaseFieldThenRun(next) }, modality)
        }
    }

    private fun <T> attempt(op: () -> T, then: (T) -> Unit): () -> Unit =
        try {
            val result = op()
            ({ then(result) })
        } catch (e: CommandExecutionFailed) {
            ({ prompts.error(e.message.orEmpty()) })
        } catch (_: ExecutionException) {
            ({ prompts.error(OnePassword.message("fillPasswordOpNotStarted")) })
        }

    private fun releaseFieldThenRun(next: () -> Unit) {
        field.isFillRunningFromAnyShortcutPress = false
        if (isOpen()) next()
    }
}
