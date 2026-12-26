package de.shyim.idea1password.run

import com.intellij.execution.ExecutionListener
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.configurations.WrappingRunConfiguration
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.util.Key

/** Secrets read before a launch, by reference, held in memory only and handed out once. */
internal object PreparedSecrets {
    private val KEY = Key.create<Map<String, String>>("onepassword.preparedSecrets")

    @Synchronized
    fun put(configuration: RunConfigurationBase<*>, secrets: Map<String, String>) =
        configuration.putUserData(KEY, secrets)

    /** Returns null when nothing is prepared. The secrets are removed. */
    @Synchronized
    fun take(configuration: RunConfigurationBase<*>): Map<String, String>? =
        configuration.getUserData(KEY).also { clear(configuration) }

    @Synchronized
    fun clear(configuration: RunConfigurationBase<*>) = configuration.putUserData(KEY, null)
}

// A rerun of failed tests passes a wrapper that has no environment variables of its own.
internal tailrec fun unwrap(profile: RunProfile): RunProfile =
    if (profile is WrappingRunConfiguration<*>) unwrap(profile.peer) else profile

/** Drops the secrets of a finished launch attempt, so that no later launch can use them. */
class DropPreparedSecrets : ExecutionListener {
    override fun processNotStarted(executorId: String, env: ExecutionEnvironment) = drop(env)

    override fun processStarted(executorId: String, env: ExecutionEnvironment, handler: ProcessHandler) = drop(env)

    private fun drop(env: ExecutionEnvironment) {
        (unwrap(env.runProfile) as? RunConfigurationBase<*>)?.let(PreparedSecrets::clear)
    }
}
