package de.shyim.idea1password.gradle

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import de.shyim.idea1password.EnvSecrets
import org.jetbrains.plugins.gradle.service.task.GradleTaskExecutionContext
import org.jetbrains.plugins.gradle.service.task.GradleTaskManagerExtension
import org.jetbrains.plugins.gradle.settings.GradleExecutionSettings

/** Puts 1Password secrets into the environment variables of a Gradle task. */
class OnePasswordGradleExtension : GradleTaskManagerExtension {
    override fun configureTasks(settings: GradleExecutionSettings, context: GradleTaskExecutionContext) {
        val changed = EnvSecrets.resolve(context.project, settings.env)
            .getOrElse { stop(context.project, it) }
        changed.forEach(settings::addEnvironmentVariable)
    }

    // The platform logs and drops every other exception of this hook, and the task would run.
    private fun stop(project: Project, failure: Throwable): Nothing {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("1Password")
            .createNotification(failure.message.orEmpty(), NotificationType.WARNING)
            .notify(project)
        throw ProcessCanceledException(failure)
    }
}
