<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# intellij-1password Changelog

## [Unreleased]
- Requires a 2026.3 or later IDE
- "Get from 1Password" inserts a one-time password reference that reads the current code, not the 2FA seed
- Press Ctrl+Alt+Shift+O (Cmd+Option+Shift+O on macOS) in a password field, such as the GitHub token login, to fill it from 1Password. A field that is disabled or read-only by then stays unchanged
- Environment variables of Java, Kotlin and Gradle run configurations can hold `$1Password(op://vault/item/field)$`, and the secret is read at launch
- A secret that several of these variables use is read once per launch
- A run with such a variable does not start when you do not allow the secret or 1Password cannot read it
- When 1Password cannot read a secret for the macro, a notification says why instead of an IDE error
- JUnit and TestNG runs with such a variable need the before-launch step "Read 1Password secrets", which the notification can add
- The before-launch step "Read 1Password secrets" is offered only for run types that get the secrets, so not for NW.js, Kotlin/Native, Groovy script, Liquibase or Flyway runs. A step saved in such a run configuration is removed
- Two launches of the same run configuration at the same time no longer take or drop each other's secrets
- The 1Password macro asks before it reads a secret reference for the first time, separately for each account setting, and names the account
- An answer that the macro asks for without a project, such as for Java VM Options, counts for all projects
- A "Forget Allowed Secrets" button in the settings withdraws the answers of all projects and says how many approvals it forgot
- Where the macro cannot show the question, it does not read the secret, and the program can start without it
- The 1Password macro stays empty where the IDE expands macros without asking the user, such as Database Tools scripts
- The plugin description warns that secrets passed with the macro can be read by other programs
- An unreadable 1Password CLI response no longer puts its content, which can include passwords, into the IDE log
- The item and field lists show names that look like HTML as plain text
- Error popups show `op` messages as plain text
- Fixed the IDE error that the 1Password macro raised in run configurations on 2026.3
- Fixed preview with resolved secrets and password generation with current 1Password CLI versions
- The 1Password macro uses the configured account
- Field lists show field labels, and fields without a reference are skipped. Repeated labels also show the section or field ID
- The item list shows the vault of each item
- The item list is a searchable, sortable table with a vault column
- Fixed the item list failing with a few hundred items (updated `jettison` to 1.5.8)
- The vault setting is empty by default and searches all vaults. A vault left at the old `Private` default moves to all vaults
- Fixed the deprecated action update thread warning
- Fixed the empty error message when an `op` call times out

## [0.0.10]
- Fixed deprecations in newer versions

## [0.0.9]
- Marked compatible to 2024.1 IDE version

## [0.0.8]
- Add support for latest EAP

## [0.0.7]

## [0.0.6]