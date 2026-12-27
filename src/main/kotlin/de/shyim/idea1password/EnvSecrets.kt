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
        reader: SecretReader = defaultReader(),
    ): Result<Map<String, String>> =
        attempt { replace(wellFormed(env)) { read(project, it, reader) } }

    /** Returns the secret of each reference in [env]. It fails as [resolve] does. */
    fun secrets(
        project: Project,
        env: Map<String, String>,
        reader: SecretReader = defaultReader(),
    ): Result<Map<String, String>> =
        attempt { references(wellFormed(env)).associateWith { read(project, it, reader) } }

    /** [marked] with its markers replaced from [secrets], or null when one cannot be replaced. Reads nothing. */
    fun fill(marked: Map<String, String>, secrets: Map<String, String>): Map<String, String>? {
        if (marked.values.any(::isBroken) || !secrets.keys.containsAll(references(marked))) return null
        return replace(marked, secrets::getValue)
    }

    private fun defaultReader() = SecretReader(MacroConsent::requireWithoutNotice, OPManager::readPath)

    private fun attempt(work: () -> Map<String, String>): Result<Map<String, String>> =
        try {
            Result.success(work())
        } catch (failure: SecretUnavailable) {
            Result.failure(failure)
        }

    // Every value is checked first, so that a broken marker asks and reads nothing.
    private fun wellFormed(env: Map<String, String>): Map<String, String> =
        marked(env).onEach { (name, value) ->
            if (isBroken(value)) throw unavailable("envSecretBadMarker", name)
        }

    private fun isBroken(value: String) = PREFIX in MARKER.replace(value, "")

    private fun references(marked: Map<String, String>): List<String> =
        marked.values.flatMap { value -> MARKER.findAll(value).map { it.groupValues[1] } }.distinct()

    private fun replace(marked: Map<String, String>, secret: (String) -> String): Map<String, String> =
        marked.mapValues { (_, value) -> MARKER.replace(value) { secret(it.groupValues[1]) } }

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
