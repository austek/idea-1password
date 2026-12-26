package de.shyim.idea1password.run

import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.openapi.util.Key

/** Secrets read before a launch, held in memory only and handed out once. */
internal object PreparedSecrets {
    private class Entry(val marked: Map<String, String>, val values: Map<String, String>)

    private val KEY = Key.create<Entry>("onepassword.preparedSecrets")

    @Synchronized
    fun put(configuration: RunConfigurationBase<*>, marked: Map<String, String>, values: Map<String, String>) =
        configuration.putUserData(KEY, Entry(marked, values))

    /** Returns null when nothing was prepared for exactly [marked]. The entry is removed either way. */
    @Synchronized
    fun take(configuration: RunConfigurationBase<*>, marked: Map<String, String>): Map<String, String>? {
        val entry = configuration.getUserData(KEY)
        clear(configuration)
        return entry?.takeIf { it.marked == marked }?.values
    }

    @Synchronized
    fun clear(configuration: RunConfigurationBase<*>) = configuration.putUserData(KEY, null)
}
