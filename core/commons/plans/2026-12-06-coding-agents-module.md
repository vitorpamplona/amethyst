# Move the coding agents and devices out of `commons` / `commonsUI`

**Date:** 2026-12-06
**Status:** shipped on this branch

## Why

`commons` (302k lines of commonMain) and `commonsUI` (442k) are the two compiles that fill the
6 GB Kotlin daemon: CI's macOS leg already compiles in the Gradle daemon because of it
(`.github/workflows/build.yml`), and in a cloud container a `:desktopApp:compileKotlin
:cli:installDist --rerun-tasks` lost the Kotlin daemon in `:commonsUI:compileKotlinJvm` while
`:cli:compileKotlin` ran beside it. Splitting both modules is the long-term fix. This is the first,
cheapest step: the desktop-only coding-agent and device code, a leaf with no other users.

## What

Two plain Kotlin/JVM modules, like `desktopApp`:

| Module | Holds | Came from |
|---|---|---|
| `:features:codingAgents` | `claudecode/` (58 files, 26.3k lines), `devices/` (17, 5.2k), `agent-image`/`agent-network` resources, their tests (60 files) | `core/commons/src/jvmMain`, `jvmTest` |
| `:features:codingAgentsUI` | `ui/screen/loggedIn/claudecode/` (28, 11.4k), `devices/ui` (6, 2.2k), `DesktopOnlyDestinations`, their tests (11 files) | `core/commonsUI/src/jvmMain`, `jvmTest` |

Packages are unchanged (`git mv`, no import edits), so only build files moved. `:features:codingAgents` is
`api` on `:commons` and the four clients (`claudeCodeClient`, `codexClient`, `androidDeviceClient`,
`iosSimulatorClient`), which `:commons` no longer exports; `:features:codingAgentsUI` is `api` on it and on
`:commonsUI`, and `:desktopApp` depends on `:features:codingAgentsUI`. Strings stay in `commonsUI`'s single
`Res`. `:commons` also drops `okhttp-tls`. Two `commonsUI` helpers the screens call lost
`internal` (`pickFiles`, `rememberGitProposalTarget`). `GitPatchSendTest` moved with
`GitWorkspace`, which it drives.

Only `jvmMain` code moved, so Android and iOS compile exactly what they did before.

## Measured

Container: 4 CPUs, 15 GB, Gradle 6g, Kotlin daemon 6g. `./gradlew :desktopApp:compileKotlin
:cli:installDist --rerun-tasks -Dorg.gradle.workers.max=1 --no-parallel` after `./gradlew --stop`,
times from `--profile`, one run each:

| Task | Before | After |
|---|---|---|
| `:commons:compileKotlinJvm` | 167.7 s | 126.7 s |
| `:commonsUI:compileKotlinJvm` | 365.5 s | 327.5 s |
| `:features:codingAgents:compileKotlin` | (in commons) | 16.4 s |
| `:features:codingAgentsUI:compileKotlin` | (in commonsUI) | 23.3 s |
| `:desktopApp:compileKotlin` | 32.0 s | 23.0 s |
| `:cli:compileKotlin` | 27.3 s | 28.3 s |
| Wall | 675 s | 617 s |
| Kotlin daemon peak RSS | 7.1 GB | 7.2 GB |

The critical path of a parallel build (`commons` → `commonsUI` → `desktopApp`, with the agents
beside `commonsUI`) drops from about 565 s to about 500 s.

Adding one public function to a `claudecode` file, then the same two tasks: **25 s → 6 s**. Before,
`commons`, `commonsUI`, `desktopApp` and `cli` recompiled; now only the two agent modules and
`desktopApp` do, and `cli` stays up to date.

`amy`'s `installDist` went from 97 MB / 100 jars to 93 MB / 93 jars: the four clients,
`agentCore`, `deviceClientCore` and `okhttp-tls` are gone, and `commons-jvm.jar` went from 32.9 MB
to 29.0 MB.

**Not changed:** the peak memory. `commonsUI` is still the largest single compile and still takes
the daemon to its ceiling, so this step does not fix the daemon loss. That needs `commonsUI` split
(`ui/note`, the screen groups, the shell) and `commons` untangled (`Account` and `relayClient` ↔
`model`, which put 91% of commonMain in one package cycle).

## Checks

The 488 moved tests pass in their new modules (`:features:codingAgents:test`, `:features:codingAgentsUI:test`; 13
`PushGuardTest` cases skip where git has no config hooks, as before), and `:commons:jvmTest`,
`:commonsUI:jvmTest` and `:cli:test` stay green. The desktop app, run headless, opens Agentic Coding and Devices from the
drawer. CI runs `:features:codingAgents:test` on all three desktop legs (its tests touch processes, file
permissions and git hooks), and the pre-push hook runs both suites.
