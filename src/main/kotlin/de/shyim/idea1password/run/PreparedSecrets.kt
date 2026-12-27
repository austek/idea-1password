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

/**
 * Secrets read before a launch, by reference, held in memory only until that launch starts or fails.
 * When the platform reports neither, they stay as long as the configuration does.
 */
internal object PreparedSecrets {
    private val KEY = Key.create<OpenLaunches>("onepassword.preparedSecrets")

    private class Prepared(val account: String, val secrets: Map<String, String>)

    private class OpenLaunches(val prepared: Map<Long, Prepared> = emptyMap(), val taken: Int = 0)

    /** [account] is the account setting from before the secrets were read, [launch] the execution id. */
    @Synchronized
    fun put(
        configuration: RunConfigurationBase<*>,
        secrets: Map<String, String>,
        account: String = account(configuration),
        launch: Long = 0,
    ) {
        clear(configuration, launch)
        val open = configuration.getUserData(KEY) ?: OpenLaunches()
        val prepared = open.prepared + (launch to Prepared(account, secrets))
        configuration.putUserData(KEY, OpenLaunches(prepared, open.taken))
    }

    /**
     * Returns the secrets of all open launches, because the platform does not tell which launch asks.
     * Returns null when nothing is prepared or the secrets were taken once for each open launch.
     * Throws [ExecutionException] when the account or an approval changed after every read.
     */
    @Synchronized
    fun take(configuration: RunConfigurationBase<*>): Map<String, String>? {
        val open = configuration.getUserData(KEY)?.takeIf { it.taken < it.prepared.size } ?: return null
        configuration.putUserData(KEY, OpenLaunches(open.prepared, open.taken + 1))
        val current = open.prepared.values.filter { isCurrent(configuration, it) }
        if (current.isEmpty()) throw ExecutionException(OnePassword.message("envSecretApprovalChanged"))
        return current.map { it.secrets }.reduce { older, newer -> older + newer }
    }

    /** Drops the secrets of [launch] and keeps those of other launches. */
    @Synchronized
    fun clear(configuration: RunConfigurationBase<*>, launch: Long) {
        val open = configuration.getUserData(KEY)?.takeIf { launch in it.prepared } ?: return
        val others = open.prepared - launch
        val taken = (open.taken - 1).coerceAtLeast(0)
        configuration.putUserData(KEY, if (others.isEmpty()) null else OpenLaunches(others, taken))
    }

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
        (unwrap(env.runProfile) as? RunConfigurationBase<*>)?.let { PreparedSecrets.clear(it, env.executionId) }
    }
}
