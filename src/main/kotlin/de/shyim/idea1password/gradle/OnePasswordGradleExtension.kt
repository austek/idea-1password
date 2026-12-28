package de.shyim.idea1password.gradle

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import de.shyim.idea1password.EnvSecrets
import de.shyim.idea1password.OnePassword
import de.shyim.idea1password.SecretUnavailable
import org.jetbrains.plugins.gradle.service.task.GradleTaskExecutionContext
import org.jetbrains.plugins.gradle.service.task.GradleTaskManagerExtension
import org.jetbrains.plugins.gradle.settings.GradleExecutionSettings
import java.util.concurrent.CancellationException

/** Puts 1Password secrets into the environment variables of a Gradle task. */
class OnePasswordGradleExtension : GradleTaskManagerExtension {
    override fun configureTasks(settings: GradleExecutionSettings, context: GradleTaskExecutionContext) {
        resolve(context.project, settings.env).forEach(settings::addEnvironmentVariable)
    }

    private fun resolve(project: Project, env: Map<String, String>): Map<String, String> =
        try {
            EnvSecrets.resolve(project, env).getOrThrow()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: SecretUnavailable) {
            if (!failure.notified) warn(project, failure.message.orEmpty())
            stop()
        } catch (failure: Throwable) {
            // The cause can hold anything, so only its class goes to the log.
            thisLogger().warn("Unexpected ${failure.javaClass.name}")
            warn(project, OnePassword.message("envSecretFailed"))
            stop()
        }

    private fun warn(project: Project, message: String) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("1Password")
            .createNotification(message, NotificationType.WARNING)
            .notify(project)
    }

    // The platform logs and drops every other throwable of this hook, and the task would run.
    private fun stop(): Nothing = throw ProcessCanceledException()
}
