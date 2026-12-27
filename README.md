# 1Password Integration for IDEA

![Build](https://github.com/shyim/intellij-1password/workflows/Build/badge.svg)
[![Version](https://img.shields.io/jetbrains/plugin/v/19698.svg)](https://plugins.jetbrains.com/plugin/19698)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/19698.svg)](https://plugins.jetbrains.com/plugin/19698)

<!-- Plugin description -->

1Password for IDEA provides you with a set of tools to integrate your development workflow with 1Password, powered by the [1Password CLI](https://developer.1password.com/docs/cli/).

## Quick Start
1. **Set up the CLI** - v2.4.0 or greater of the 1Password CLI needs to be [installed on your system](https://developer.1password.com/docs/cli/get-started#install).
2. **Enable biometric unlock** - You must have [biometric unlock](https://developer.1password.com/docs/cli/about-biometric-unlock) enabled. If you don't have a biometric device, you'll still be able to use your device user password.
3. **Install this plugin** - You can download [this plugin](https://plugins.jetbrains.com/plugin/19698-1password) from the Jetbrains Marketplace

## Features

- Preview your Secrets: You can right-click any file or editor to see the preview of your secrets
- Generate new Passwords: You can generate using the Generate menu new secrets and insert the reference to it
- Choose a Secret from your Vault: You can search in your Vault and insert the reference to the item
- Fill a password field in any IDE dialog: press Ctrl+Alt+Shift+O (Cmd+Option+Shift+O on macOS) and pick an item and a field.
- Pass secrets as command line arguments into Run Configurations with macros. The macro asks before it reads a secret for the first time.
  Other programs on your computer can read command line arguments and VM options, and the run console can show them.
  Do not use the macro for secrets on a shared computer. Check a project's run configurations before you run them.
- Use a secret in an environment variable of a Java, Kotlin or Gradle run configuration: set the value to `$1Password(op://vault/item/field)$`. The secret is read at launch.
  The plugin asks before it reads a secret for the first time. One Allow for a secret covers every run configuration of the project, so check them before you run them.
  If you do not allow the secret, or 1Password cannot read it, the run does not start.
  Programs of your user account can read environment variables. The Gradle daemon can keep the value after the run.
  With debug logging on for `GeneralCommandLine`, the IDE writes the environment variables of a launch to `idea.log`.
  A Gradle build script that reads the variable during configuration can store it in the configuration cache.
  A JUnit or TestNG run with the IntelliJ test runner needs the before-launch step "Read 1Password secrets". Without it, the run does not start, and the **Add step** button in the notification adds it.
<!-- Plugin description end -->
