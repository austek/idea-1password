package de.shyim.idea1password.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.RunConfigurationExtension
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunnerSettings
import de.shyim.idea1password.EnvSecrets
import de.shyim.idea1password.MacroConsent
import de.shyim.idea1password.OnePassword

/** Puts 1Password secrets into the environment variables of a Java or Kotlin run. */
class OnePasswordRunExtension : RunConfigurationExtension() {
    override fun isApplicableFor(configuration: RunConfigurationBase<*>): Boolean = true

    override fun <T : RunConfigurationBase<*>> updateJavaParameters(
        configuration: T,
        params: JavaParameters,
        runnerSettings: RunnerSettings?,
    ) {
        val marked = EnvSecrets.marked(params.env)
        if (marked.isEmpty()) return
        val prepared = PreparedSecrets.take(configuration)?.let { EnvSecrets.fill(marked, it) }
        val secrets = prepared ?: readNow(configuration, marked)
        // The old map belongs to the saved configuration, so it must keep its markers.
        params.env = params.env + secrets
    }

    private fun readNow(configuration: RunConfigurationBase<*>, marked: Map<String, String>): Map<String, String> {
        // A test run holds the read lock here, and `op` must not run under it.
        if (!MacroConsent.canAsk()) stopForMissingStep(configuration)
        return EnvSecrets.resolve(configuration.project, marked).getOrElse { throw ExecutionException(it.message) }
    }

    private fun stopForMissingStep(configuration: RunConfigurationBase<*>): Nothing {
        ReadSecretsBeforeRunProvider.tellStepMissing(configuration)
        throw ExecutionException(OnePassword.message("envSecretNeedsStep"))
    }
}
