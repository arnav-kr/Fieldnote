#!/bin/sh
# Install the wHACKiest commit hooks (and optionally the README workflow) in a git repository.
#
#   tools/whackiest/install.sh [TARGET_REPO] [--with-action] [--force]
#
# TARGET_REPO defaults to the current repository. When it is a different repository,
# the tools/whackiest folder is copied into it so the hooks travel with the code.
set -eu

src_dir=$(cd "$(dirname "$0")" && pwd)
target=""
with_action=0
force=0
for arg in "$@"; do
  case "$arg" in
    --with-action) with_action=1 ;;
    --force) force=1 ;;
    -h|--help) sed -n '2,7p' "$0"; exit 0 ;;
    *) target=$arg ;;
  esac
done
[ -n "$target" ] || target=$(pwd)
root=$(git -C "$target" rev-parse --show-toplevel 2>/dev/null) || { echo "not a git repository: $target" >&2; exit 1; }

dest="$root/tools/whackiest"
if [ "$(cd "$src_dir" && pwd -P)" != "$(mkdir -p "$dest" && cd "$dest" && pwd -P)" ]; then
  for f in gemini.py commit_hook.py readme_gen.py install.sh README.md; do
    cp "$src_dir/$f" "$dest/$f"
  done
  mkdir -p "$dest/hooks" "$dest/templates"
  cp "$src_dir/hooks/"* "$dest/hooks/"
  cp "$src_dir/templates/"* "$dest/templates/"
  echo "copied tools/whackiest into $root"
fi

mkdir -p "$root/.githooks"
for hook in prepare-commit-msg commit-msg; do
  if [ -e "$root/.githooks/$hook" ] && [ "$force" -eq 0 ] && ! grep -q wHACKiest "$root/.githooks/$hook"; then
    echo "skipping .githooks/$hook: a different hook already exists (use --force)" >&2
    continue
  fi
  cp "$dest/hooks/$hook" "$root/.githooks/$hook"
  chmod +x "$root/.githooks/$hook"
done
chmod +x "$dest/install.sh" "$dest/commit_hook.py" "$dest/readme_gen.py" 2>/dev/null || true

current=$(git -C "$root" config --get core.hooksPath || true)
if [ -n "$current" ] && [ "$current" != ".githooks" ] && [ "$force" -eq 0 ]; then
  echo "core.hooksPath is already '$current'; copy .githooks/* there or rerun with --force" >&2
else
  git -C "$root" config core.hooksPath .githooks
  echo "hooks enabled: core.hooksPath=.githooks"
fi

if [ "$with_action" -eq 1 ]; then
  mkdir -p "$root/.github/workflows" "$root/.whackiest"
  if [ ! -e "$root/.github/workflows/readme.yml" ] || [ "$force" -eq 1 ]; then
    cp "$dest/templates/readme.yml" "$root/.github/workflows/readme.yml"
    echo "added .github/workflows/readme.yml"
  fi
  if [ ! -e "$root/.whackiest/problem.md" ]; then
    cp "$dest/templates/problem.md" "$root/.whackiest/problem.md"
    echo "added .whackiest/problem.md; replace it with your problem statement"
  fi
fi

if [ -z "${GEMINI_API_KEY:-}" ]; then
  echo "tip: export GEMINI_API_KEY for Gemini suggestions; without it the rule-based classifier is used"
fi
