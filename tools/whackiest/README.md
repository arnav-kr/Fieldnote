# wHACKiest repo tools

Two pieces that work in any git repository:

- **Commit classification hooks.** `prepare-commit-msg` reads the staged diff, picks a wHACKiest prefix and writes `<prefix>: <description>`. `commit-msg` rejects messages without a valid prefix.
- **README workflow.** A GitHub Action that regenerates `README.md` from the repository contents and the hackathon problem statement in `.whackiest/problem.md`.

Both need only `git` and Python 3.9 or later. There is nothing to install with pip or npm.

| Prefix | Use for |
| --- | --- |
| `whack` | New features |
| `unbreak` | Bug fixes |
| `polish` | UI/UX improvements |
| `brainwave` | AI/ML implementations |
| `experiment` | Experiments and prototypes |
| `blueprint` | Architecture and refactoring |
| `scribble` | Documentation |
| `tune` | Performance improvements |
| `checkpoint` | Testing and validation |

## Install the hooks

In a clone of a repository that already contains `tools/whackiest`:

```sh
tools/whackiest/install.sh
```

To add the tools to another repository, run the installer from this copy and point it at the other repository. It copies `tools/whackiest` there, writes `.githooks/` and sets `git config core.hooksPath .githooks`:

```sh
path/to/tools/whackiest/install.sh ../other-repo            # hooks only
path/to/tools/whackiest/install.sh ../other-repo --with-action   # hooks, README workflow and a problem.md template
```

`core.hooksPath` is a local git setting, so every contributor runs `tools/whackiest/install.sh` once after cloning. The installer will not replace a hook it did not write unless you pass `--force`.

## Using the hook

Export a Gemini API key for model-written messages. A free key from [Google AI Studio](https://aistudio.google.com/app/apikey) is enough:

```sh
export GEMINI_API_KEY=...
```

Stage your changes and commit as usual. In a terminal the hook shows its suggestion and waits:

```text
wHACKiest commit suggestion  [gemini (gemini-3.5-flash-lite)]
  unbreak: reject empty operands in add
  [a]ccept  [e]dit  [r]egenerate  [o]ffline rules  [q]uit commit >
```

- **a** uses the message. **e** opens it in your git editor. **r** asks for a different message. **o** switches to the rule-based classifier. **q** cancels the commit.
- When the changes span several categories, the dominant one becomes the prefix, the others are listed in the body, and very mixed changes come with a suggested split by file.
- `git commit -m "fix the timeout"` keeps your wording and adds the prefix, for example `unbreak: fix the timeout`. A message that already has a valid prefix is left alone, as are merges, amends, squashes and rebases.
- Without a terminal (IDE commits, scripts, CI) the suggestion is written to the message without prompting.
- Without `GEMINI_API_KEY`, or when the network or the model is unavailable, the rule-based classifier decides from file paths, extensions, renames and diff keywords. The hook never blocks a commit because of its own errors.

| Variable | Effect |
| --- | --- |
| `GEMINI_API_KEY` | Enables Gemini suggestions |
| `WHACKIEST_GEMINI_MODEL` | Pins a model. By default the hook lists the available models and tries current flash models first |
| `WHACKIEST_OFFLINE=1` | Always use the rule-based classifier |
| `WHACKIEST_INTERACTIVE=0` | Never prompt, only prefill |
| `WHACKIEST_TIMEOUT` | Seconds to wait for Gemini before falling back (default 25) |
| `WHACKIEST_SKIP=1` | Leave the message untouched |

Preview a suggestion without committing:

```sh
python3 tools/whackiest/commit_hook.py suggest            # Gemini when available
python3 tools/whackiest/commit_hook.py suggest --offline  # rules only
```

Bypass both hooks for one commit with `git commit --no-verify`.

## Add the README workflow

1. Copy `tools/whackiest/templates/readme.yml` to `.github/workflows/readme.yml`, or run the installer with `--with-action`. Add other branches to `on.push.branches` if needed.
2. Write the problem statement in `.whackiest/problem.md`.
3. In the repository on GitHub, open **Settings → Secrets and variables → Actions** and add a secret named `GEMINI_API_KEY`.
4. Under **Settings → Actions → General → Workflow permissions**, allow read and write permissions if your organisation defaults to read-only. The workflow asks for `contents: write` to push the README.

The workflow runs on pushes that change code or `.whackiest/` and can be started by hand from the Actions tab. Changes to Markdown files alone do not trigger it, and its own commits do not either, so it cannot loop. It commits as `github-actions[bot]` with a `scribble:` message. When the secret is missing it leaves the README alone and explains why in the run summary. Run it by hand with `mode=fallback` to refresh only a generated snapshot block without a model.

The generator detects the project category from the problem statement and repository (AI/ML, health, mobile, fintech, web app, developer tool, data, IoT, blockchain or game) and asks for sections that fit, such as models and evaluation for AI/ML, transaction workflows and security for fintech, or commands and integrations for developer tools. It passes in the existing README so accurate content is kept, removes links to files that do not exist, and copies hand-written blocks back verbatim:

```markdown
<!-- whackiest:keep credits -->
Anything here is copied into every generated README unchanged.
<!-- /whackiest:keep -->
```

Run it locally:

```sh
python3 tools/whackiest/readme_gen.py --dry-run        # print the README instead of writing it
python3 tools/whackiest/readme_gen.py --print-context  # show what the model is given
python3 tools/whackiest/readme_gen.py --mode fallback  # no model
```
