#!/bin/bash
# PreToolUse gate: source rules a script can check, so AGENTS.md need not spell them out.
#
# Fires on `git push` (Bash tool) and on the create_pull_request MCP tool, and runs:
#   unicode_controls_check.py  no raw bidi or zero-width characters in sources
#   icon_font_check.py         both icon fonts match the Kotlin that draws from them
#   package_cycle_check.py     the import cycle in commons / commonsUI does not grow
#   split_module_gates_check.py  commonsBase and each feature module are in the test and lint gates
# Each script's docstring says what it checks and how to fix a hit. The git pre-push hook
# and CI's lint job run the same scripts.
set -uo pipefail

hook_dir="$(cd "$(dirname "$0")" && pwd)"
# Shared by Claude Code (.claude/settings.json) and Codex (.codex/hooks.json):
# resolve the repo from this script, not from either tool's env vars.
cd "$hook_dir/../.." || exit 0

payload="$(cat)"

# Only a payload mentioning a push or the PR tool can match, and this runs on every Bash call.
case "$payload" in
  *push*|*pull_request*) ;;
  *) exit 0 ;;
esac

printf '%s' "$payload" | python3 "$hook_dir/lib/git_push_gate.py" || exit 0

# The scans exit non-zero on a hit, but a PreToolUse hook only blocks the call on exit 2
# (the Claude Code contract that Codex hooks follow), so map any failure to 2.
status=0
python3 "$hook_dir/unicode_controls_check.py" || status=2
python3 "$hook_dir/icon_font_check.py" || status=2
python3 "$hook_dir/package_cycle_check.py" || status=2
python3 "$hook_dir/split_module_gates_check.py" || status=2
exit "$status"
