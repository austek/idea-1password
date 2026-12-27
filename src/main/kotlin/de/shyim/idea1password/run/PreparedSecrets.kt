package de.shyim.idea1password.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.ExecutionListener
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.configurations.WrappingRunConfiguration
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.util.Key
import de.shyim.idea1password.MacroConsent
import de.shyim.idea1password.OnePassword
import de.shyim.idea1password.OnePasswordSettings

/** Secrets read before a launch, by reference, held in memory only and handed out once. */
internal object PreparedSecrets {
    private val KEY = Key.create<Prepared>("onepassword.preparedSecrets")

    private class Prepared(val account: String, val secrets: Map<String, String>)

    /** [account] is the account setting from before the secrets were read. */
    @Synchronized
    fun put(
        configuration: RunConfigurationBase<*>,
        secrets: Map<String, String>,
        account: String = account(configuration),
    ) = configuration.putUserData(KEY, Prepared(account, secrets))

    /**
     * Returns null when nothing is prepared. The secrets are removed.
     * Throws [ExecutionException] when the account or an approval changed after the read.
     */
    @Synchronized
    fun take(configuration: RunConfigurationBase<*>): Map<String, String>? {
        val prepared = configuration.getUserData(KEY) ?: return null
        clear(configuration)
        if (!isCurrent(configuration, prepared)) {
            throw ExecutionException(OnePassword.message("envSecretApprovalChanged"))
        }
        return prepared.secrets
    }

    @Synchronized
    fun clear(configuration: RunConfigurationBase<*>) = configuration.putUserData(KEY, null)

    fun account(configuration: RunConfigurationBase<*>): String =
        OnePasswordSettings.getInstance(configuration.project).getAccount()

    private fun isCurrent(configuration: RunConfigurationBase<*>, prepared: Prepared): Boolean =
        account(configuration) == prepared.account &&
            prepared.secrets.keys.all { MacroConsent.isAllowed(configuration.project, it, prepared.account) }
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
