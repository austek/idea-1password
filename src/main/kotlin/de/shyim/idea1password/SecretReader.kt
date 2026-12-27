package de.shyim.idea1password

import com.intellij.execution.ExecutionException
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project

/** Returns the message key that tells the user why a read did not give a secret. */
internal fun readFailureKey(failure: Exception): String =
    when (failure) {
        is CommandTimedOut -> "envSecretReadTimedOut"
        is ExecutionException -> "envSecretOpNotStarted"
        else -> "envSecretReadFailed"
    }

/** Reads a secret reference that the user allowed, outside any read action. */
internal class SecretReader(
    private val require: (Project?, String) -> String,
    private val read: (String, String) -> String,
) {
    tailrec fun read(project: Project?, reference: String): String {
        val account = require(project, reference)
        return readOffThread(project, reference, account) ?: read(project, reference)
    }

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
