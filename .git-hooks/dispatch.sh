#!/bin/bash
# `./gradlew installGitHook` installs this file as .git/hooks/pre-commit and .git/hooks/pre-push.
# Every worktree shares that one .git/hooks, so instead of a copy of one checkout's hooks, it holds
# this dispatcher: it runs the hook of the same name from the .git-hooks/ of the checkout git is
# working in. Git runs hooks from the top of that checkout, so each worktree runs its own branch's
# hook, and a hook change needs no reinstall.
hook=".git-hooks/$(basename "$0")"
if [ ! -f "$hook" ]; then
    echo "No $hook in this checkout: skipping it."
    exit 0
fi
exec bash "$hook" "$@"
