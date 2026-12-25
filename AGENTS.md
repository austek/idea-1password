# 1Password Integration for IDEA

IntelliJ plugin written in Kotlin that drives the 1Password CLI (`op`). Contributors: see [`.github/CONTRIBUTING.md`](.github/CONTRIBUTING.md).

# Layout
- `src/main/kotlin/de/shyim/idea1password`: the plugin. `OPManager` is the only class that starts `op`.
- `src/main/resources/META-INF/plugin.xml`: actions, settings page and macro registration.
- `src/test/kotlin`: platform tests. `src/test/testData/fake-op/op` is the shell script that stands in for `op`.
- `gradle.properties`: plugin version, platform version and compatibility range.

# Build
- JDK 25.
- `./gradlew check buildPlugin` runs the tests and builds the plugin ZIP.
- `./gradlew verifyPlugin` runs the Plugin Verifier, the structure check and the configuration check.

# Rules
- Never start `op` inside a read action or on the UI thread. Headless tests do not report it, so check changes in `./gradlew runIde` and read `idea.log`.
- Tests never call the real `op`. Never put a real secret or `op://` value of a real vault into a test or a log.
- A user-visible change gets a line under `[Unreleased]` in `CHANGELOG.md`.
- Never edit a test to make it pass.
- This fork tracks `AGENTS.md`, `CLAUDE.md` and `.claude/settings.json` on purpose: on 2026-12-25 the fork owner waived the rule against tracking agent files in forks. Leave them out of pull requests to `shyim/idea-1password`.
