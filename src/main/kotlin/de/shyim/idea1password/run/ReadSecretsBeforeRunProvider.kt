package de.shyim.idea1password.run

import com.intellij.execution.BeforeRunTask
import com.intellij.execution.BeforeRunTaskProvider
import com.intellij.execution.CommonJavaRunConfigurationParameters
import com.intellij.execution.CommonProgramRunConfigurationParameters
import com.intellij.execution.RunManagerEx
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.configurations.RunConfigurationBase
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import de.shyim.idea1password.EnvSecrets
import de.shyim.idea1password.OnePassword
import de.shyim.idea1password.SecretUnavailable

class ReadSecretsTask : BeforeRunTask<ReadSecretsTask>(ReadSecretsBeforeRunProvider.ID)

/** Reads the secrets of a run configuration before the launch, outside any read action. */
class ReadSecretsBeforeRunProvider : BeforeRunTaskProvider<ReadSecretsTask>() {
    override fun getId(): Key<ReadSecretsTask> = ID

    override fun getName(): String = OnePassword.message("beforeRunStepName")

    override fun createTask(runConfiguration: RunConfiguration): ReadSecretsTask? =
        if (getsSecrets(runConfiguration)) ReadSecretsTask() else null

    private fun getsSecrets(configuration: RunConfiguration) =
        configuration is CommonJavaRunConfigurationParameters && configuration.type.id !in SKIP_RUN_EXTENSIONS

    override fun executeTask(
        context: DataContext,
        configuration: RunConfiguration,
        environment: ExecutionEnvironment,
        task: ReadSecretsTask,
    ): Boolean {
        val target = unwrap(configuration) as? RunConfigurationBase<*> ?: return true
        PreparedSecrets.clear(target, environment.executionId)
        val marked = EnvSecrets.marked((target as? CommonProgramRunConfigurationParameters)?.envs.orEmpty())
        return marked.isEmpty() || prepare(target, marked, environment.executionId)
    }

    private fun prepare(target: RunConfigurationBase<*>, marked: Map<String, String>, launch: Long): Boolean {
        val account = PreparedSecrets.account(target)
        return EnvSecrets.secrets(target.project, marked)
            .onSuccess { PreparedSecrets.put(target, it, account, launch) }
            .onFailure { tell(target.project, it) }
            .isSuccess
    }

    private fun tell(project: Project, failure: Throwable) {
        if ((failure as? SecretUnavailable)?.notified == true) return
        warning(failure.message.orEmpty()).notify(project)
    }

    companion object {
        val ID: Key<ReadSecretsTask> = Key.create("onepassword.readSecrets")

        // These Java run types start without calling any RunConfigurationExtension.
        private val SKIP_RUN_EXTENSIONS =
            setOf("GroovyScriptRunConfiguration", "LiquibaseConfigurationType", "FlywayConfigurationType")

        /** Adds the step as the last one, or enables the step that is already there. */
        fun addTo(configuration: RunConfigurationBase<*>) {
            val manager = RunManagerEx.getInstanceEx(configuration.project)
            val tasks = manager.getBeforeRunTasks(configuration)
            val present = tasks.filterIsInstance<ReadSecretsTask>().firstOrNull()
            val step = present ?: ReadSecretsTask()
            step.isEnabled = true
            manager.setBeforeRunTasks(configuration, if (present == null) tasks + step else tasks)
        }

        fun tellStepMissing(configuration: RunConfigurationBase<*>) {
            val add = NotificationAction.createSimpleExpiring(OnePassword.message("envSecretAddStep")) {
                addTo(configuration)
            }
            warning(OnePassword.message("envSecretNeedsStep")).addAction(add).notify(configuration.project)
        }

        private fun warning(content: String) =
            NotificationGroupManager.getInstance()
                .getNotificationGroup("1Password")
                .createNotification(content, NotificationType.WARNING)
    }
}
