package de.shyim.idea1password.gradle

import com.intellij.openapi.externalSystem.model.ExternalSystemException
import de.shyim.idea1password.EnvSecrets
import org.jetbrains.plugins.gradle.service.task.GradleTaskExecutionContext
import org.jetbrains.plugins.gradle.service.task.GradleTaskManagerExtension
import org.jetbrains.plugins.gradle.settings.GradleExecutionSettings

/** Puts 1Password secrets into the environment variables of a Gradle task. */
class OnePasswordGradleExtension : GradleTaskManagerExtension {
    override fun configureTasks(settings: GradleExecutionSettings, context: GradleTaskExecutionContext) {
        val changed = EnvSecrets.resolve(context.project, settings.env)
            .getOrElse { throw ExternalSystemException(it.message) }
        changed.forEach(settings::addEnvironmentVariable)
    }
}
