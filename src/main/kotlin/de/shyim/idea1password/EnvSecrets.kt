package de.shyim.idea1password

import com.intellij.execution.ExecutionException
import com.intellij.ide.macro.Macro.ExecutionCancelledException
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil

/** A launch must not start: the message names what was not read, never a secret. */
internal class SecretUnavailable(message: String) : Exception(message)

/** Replaces `$1Password(op://…)$` markers in environment variables. */
internal object EnvSecrets {
    private const val PREFIX = "\$1Password("
    private val MARKER = Regex("""\$1Password\((op://(?:(?!\$1Password\().)+?)\)\$""")

    /** Returns only the variables that held a marker. A failure holds [SecretUnavailable]; other errors are thrown. */
    fun resolve(
        project: Project,
        env: Map<String, String>,
        reader: SecretReader = SecretReader(MacroConsent::require, OPManager::readPath),
    ): Result<Map<String, String>> =
        try {
            Result.success(replaceAll(project, env.filterValues { PREFIX in it }, reader))
        } catch (failure: SecretUnavailable) {
            Result.failure(failure)
        }

    private fun replaceAll(project: Project, marked: Map<String, String>, reader: SecretReader): Map<String, String> {
        // Every value is checked first, so that a broken marker asks and reads nothing.
        marked.forEach { (name, value) -> requireWellFormed(name, value) }
        return marked.mapValues { (_, value) ->
            MARKER.replace(value) { read(project, it.groupValues[1], reader) }
        }
    }

    private fun requireWellFormed(name: String, value: String) {
        if (PREFIX in MARKER.replace(value, "")) throw unavailable("envSecretBadMarker", name)
    }

    private fun read(project: Project, reference: String, reader: SecretReader): String {
        requireAllowedOrAskable(project, reference)
        return try {
            reader.read(project, reference)
        } catch (_: ProcessCanceledException) {
            throw unavailable("envSecretNotAllowed", reference)
        } catch (_: ExecutionCancelledException) {
            throw unavailable("envSecretCannotAsk", reference)
        } catch (_: CommandExecutionFailed) {
            throw unavailable("envSecretReadFailed", reference)
        } catch (_: ExecutionException) {
            throw unavailable("envSecretReadFailed", reference)
        }
    }

    private fun requireAllowedOrAskable(project: Project, reference: String) {
        val account = OnePasswordSettings.getInstance(project).getAccount()
        if (MacroConsent.isAllowed(project, reference, account) || MacroConsent.canAsk()) return
        MacroConsent.tellCannotAsk(project, reference)
        throw unavailable("envSecretCannotAsk", reference)
    }

    private fun unavailable(messageKey: String, subject: String) =
        SecretUnavailable(OnePassword.message(messageKey, StringUtil.escapeXmlEntities(subject)))
}
