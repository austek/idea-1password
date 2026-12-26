package de.shyim.idea1password

import com.intellij.execution.ExecutionException
import com.intellij.ide.macro.Macro.ExecutionCancelledException
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil

/**
 * A launch must not start: the message names what was not read, never a secret.
 * [notified] is true when a notification already shows the message.
 */
internal class SecretUnavailable(message: String, val notified: Boolean = false) : Exception(message)

/** Replaces `$1Password(op://…)$` markers in environment variables. */
internal object EnvSecrets {
    private const val PREFIX = "\$1Password("
    private val MARKER = Regex("""\$1Password\((op://(?:(?!\$1Password\().)+?)\)\$""")

    /** The variables that hold a marker, well formed or not. */
    fun marked(env: Map<String, String>): Map<String, String> = env.filterValues { PREFIX in it }

    /** Returns only the variables that held a marker. A failure holds [SecretUnavailable]; other errors are thrown. */
    fun resolve(
        project: Project,
        env: Map<String, String>,
        reader: SecretReader = SecretReader(MacroConsent::requireWithoutNotice, OPManager::readPath),
    ): Result<Map<String, String>> =
        try {
            Result.success(replaceAll(project, marked(env), reader))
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
            throw cannotAsk(project, reference)
        } catch (failure: CommandExecutionFailed) {
            throw readFailed(reference, failure)
        } catch (failure: ExecutionException) {
            throw readFailed(reference, failure)
        }
    }

    // Only the class is logged: the message can hold the raw error output of `op`.
    private fun readFailed(reference: String, failure: Exception): SecretUnavailable {
        thisLogger().warn("Could not read a secret: ${failure.javaClass.name}")
        val messageKey = when (failure) {
            is CommandTimedOut -> "envSecretReadTimedOut"
            is ExecutionException -> "envSecretOpNotStarted"
            else -> "envSecretReadFailed"
        }
        return unavailable(messageKey, reference)
    }

    private fun cannotAsk(project: Project, reference: String): SecretUnavailable {
        MacroConsent.tellCannotAsk(project, reference)
        return unavailable("envSecretCannotAsk", reference, notified = true)
    }

    private fun requireAllowedOrAskable(project: Project, reference: String) {
        val account = OnePasswordSettings.getInstance(project).getAccount()
        if (MacroConsent.isAllowed(project, reference, account) || MacroConsent.canAsk()) return
        throw cannotAsk(project, reference)
    }

    private fun unavailable(messageKey: String, subject: String, notified: Boolean = false) =
        SecretUnavailable(OnePassword.message(messageKey, StringUtil.escapeXmlEntities(subject)), notified)
}
