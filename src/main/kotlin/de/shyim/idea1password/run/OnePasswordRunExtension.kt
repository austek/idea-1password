package de.shyim.idea1password.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.RunConfigurationExtension
import com.intellij.execution.configurations.JavaParameters
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunnerSettings
import de.shyim.idea1password.EnvSecrets

/** Puts 1Password secrets into the environment variables of a Java or Kotlin run. */
class OnePasswordRunExtension : RunConfigurationExtension() {
    override fun isApplicableFor(configuration: RunConfigurationBase<*>): Boolean = true

    override fun <T : RunConfigurationBase<*>> updateJavaParameters(
        configuration: T,
        params: JavaParameters,
        runnerSettings: RunnerSettings?,
    ) {
        val changed = EnvSecrets.resolve(configuration.project, params.env)
            .getOrElse { throw ExecutionException(it.message) }
        // The old map belongs to the saved configuration, so it must keep its markers.
        params.env = params.env + changed
    }
}
