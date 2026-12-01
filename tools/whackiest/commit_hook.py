#!/usr/bin/env python3
"""wHACKiest commit classification.

Subcommands
  prepare MSG_FILE [SOURCE [SHA]]   prepare-commit-msg hook entry point
  check MSG_FILE                    commit-msg hook entry point (validates the prefix)
  suggest [--offline] [--json]      print a suggestion for the staged changes

Environment
  GEMINI_API_KEY          enables Gemini classification (falls back to rules without it)
  WHACKIEST_OFFLINE=1     force the rule-based classifier
  WHACKIEST_INTERACTIVE=0 never prompt, only prefill the message
  WHACKIEST_SKIP=1        leave the message untouched
  WHACKIEST_GEMINI_MODEL  pin a model instead of discovering one
"""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import PurePosixPath

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gemini  # noqa: E402

PREFIXES = {
    "whack": "New features",
    "unbreak": "Bug fixes",
    "polish": "UI/UX improvements",
    "brainwave": "AI/ML implementations",
    "experiment": "Experiments and prototypes",
    "blueprint": "Architecture and refactoring",
    "scribble": "Documentation",
    "tune": "Performance improvements",
    "checkpoint": "Testing and validation",
}
PREFIX_RE = re.compile(r"^(%s)(\([\w./-]+\))?!?: \S.*" % "|".join(PREFIXES))
PASSTHROUGH_RE = re.compile(r"^(Merge |Revert |fixup! |squash! |amend! )")
MAX_SUBJECT = 72
TRAILING_WORDS = {"a", "an", "the", "and", "or", "on", "in", "to", "for", "of", "with", "by", "when", "from"}

# ---------------------------------------------------------------------------
# Staged change collection
# ---------------------------------------------------------------------------


@dataclass
class FileChange:
    path: str
    status: str  # A, M, D, R
    added: int = 0
    removed: int = 0
    old_path: str | None = None
    plus: list[str] = field(default_factory=list)
    minus: list[str] = field(default_factory=list)
    binary: bool = False
    contexts: list[str] = field(default_factory=list)


def git(*args: str) -> str:
    return subprocess.run(["git", *args], capture_output=True, text=True,
                          errors="replace").stdout


def staged_changes() -> list[FileChange]:
    files: dict[str, FileChange] = {}
    for line in git("diff", "--cached", "--name-status", "-M").splitlines():
        parts = line.split("\t")
        if len(parts) < 2:
            continue
        status = parts[0][0]
        path = parts[-1]
        files[path] = FileChange(path, status, old_path=parts[1] if status == "R" else None)
    for line in git("diff", "--cached", "--numstat", "-M").splitlines():
        parts = line.split("\t")
        if len(parts) < 3:
            continue
        path = parts[-1]
        if " => " in path:  # rename shown as a/{x => y}/z
            path = re.sub(r"\{[^{}]* => ([^{}]*)\}", r"\1", path).replace("//", "/")
            path = path.split(" => ")[-1]
        change = files.get(path)
        if change is None:
            continue
        if parts[0] == "-":
            change.binary = True
        else:
            change.added, change.removed = int(parts[0]), int(parts[1])
    current = None
    for line in git("diff", "--cached", "-M", "--unified=0").splitlines():
        if line.startswith("+++ "):
            name = line[4:]
            current = files.get(name[2:] if name.startswith("b/") else name)
        elif current is None or line.startswith("--- "):
            continue
        elif line.startswith("@@"):
            name = enclosing_declaration(current, line)
            if name and name not in current.contexts:
                current.contexts.append(name)
        elif line.startswith("+"):
            current.plus.append(line[1:])
        elif line.startswith("-"):
            current.minus.append(line[1:])
    return list(files.values())


_blob_cache: dict[str, list[str]] = {}


def enclosing_declaration(change: FileChange, hunk_header: str) -> str | None:
    """Name of the function or class around a hunk, read from the staged file."""
    m = re.match(r"@@ -\d+(?:,\d+)? \+(\d+)", hunk_header)
    if not m or change.status == "D":
        return None
    if change.path not in _blob_cache:
        _blob_cache[change.path] = git("show", f":{change.path}").splitlines()
    lines = _blob_cache[change.path]
    for index in range(min(int(m.group(1)), len(lines)) - 1, -1, -1):
        decl = DECL_RE.match(lines[index])
        if decl and re.search(r"\b(fun|def|function|class|object|interface|struct|fn|func)\s",
                              lines[index]):
            return decl.group(1)
    return None


def staged_diff_text(limit: int = 14000) -> str:
    diff = git("diff", "--cached", "-M", "--stat") + "\n" + git("diff", "--cached", "-M", "--unified=2")
    if len(diff) > limit:
        diff = diff[:limit] + "\n... (diff truncated)"
    return diff


# ---------------------------------------------------------------------------
# Rule-based classifier (works offline, also used as a hint for Gemini)
# ---------------------------------------------------------------------------

DOC_EXT = {".md", ".rst", ".txt", ".adoc"}
DOC_NAMES = {"license", "changelog", "contributing", "authors", "notice", "readme", "agents"}
UI_EXT = {".css", ".scss", ".sass", ".less", ".svg", ".html", ".vue", ".svelte", ".png",
          ".jpg", ".jpeg", ".webp", ".ttf", ".otf", ".woff", ".woff2"}
CODE_EXT = {".kt", ".kts", ".java", ".py", ".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx",
            ".go", ".rs", ".rb", ".php", ".swift", ".c", ".cc", ".cpp", ".h", ".cs", ".dart",
            ".scala", ".sh", ".lua", ".ex", ".exs"}
BUILD_NAMES = {"build.gradle", "build.gradle.kts", "settings.gradle.kts", "settings.gradle",
               "package.json", "pyproject.toml", "setup.py", "setup.cfg", "cargo.toml",
               "go.mod", "pom.xml", "makefile", "dockerfile", "docker-compose.yml",
               "gradle.properties", "requirements.txt", "tsconfig.json", "libs.versions.toml"}

KEYWORDS = {
    "unbreak": r"\b(fix(es|ed)?|bug|crash|null(able)?|npe|exception|error|catch|guard|"
               r"regression|wrong|incorrect|broken|edge case|off.by.one|race|leak|"
               r"isNullOrEmpty|\?\.|\?:|orEmpty|getOrNull|try\s*\{|except\b|raise|throw|is None|"
               r"[!=]= ?null|require\(|check\(|invalid|missing|validate|sanitize|\w*Error\b)",
    "brainwave": r"\b(gemini|openai|gpt|llm|claude|ollama|prompt|embedding|inference|"
                 r"tensorflow|torch|keras|sklearn|model(s)?\b|neural|tokeni[sz]e|"
                 r"litert|tflite|onnx|classif(y|ier)|predict(ion)?|train(ing)?\b|rag\b)",
    "tune": r"\b(cache[ds]?|caching|memoi[sz]e|optimi[sz]e|perf(ormance)?|latency|faster|"
            r"speed ?up|lazy|debounce|throttle|batch(ed|ing)?|index(ed)?|parallel|"
            r"coroutine|async|pool(ing)?|throughput|benchmark|allocation)",
    "polish": r"\b(padding|margin|color|colour|font|typography|layout|theme|icon|animation|"
              r"spacing|align(ment)?|@Composable|Modifier\.|onClick|button|tooltip|"
              r"dark ?mode|a11y|accessib|contentDescription|ux|ui)\b",
    "experiment": r"\b(experiment(al)?|prototype|spike|poc|proof of concept|sandbox|"
                  r"feature ?flag|playground|try(ing)? out|scratch)\b",
    "blueprint": r"\b(refactor|rename|extract|interface|abstract|architecture|module|"
                 r"dependency injection|restructure|split|move[ds]?|cleanup|clean up)\b",
    "checkpoint": r"\b(assert\w*|expect\(|@Test|describe\(|it\(|pytest|unittest|"
                  r"mock|fixture|test(s|ing)?)\b",
}
KEYWORD_RE = {k: re.compile(v, re.I) for k, v in KEYWORDS.items()}
DECL_RE = re.compile(
    r"^\s*(?:export\s+)?(?:public\s+|private\s+|internal\s+|override\s+|suspend\s+|"
    r"async\s+|static\s+|data\s+|sealed\s+|open\s+)*"
    r"(?:fun|def|function|class|object|interface|enum class|struct|fn|func|const|val)\s+"
    r"([A-Za-z_][A-Za-z0-9_]*)")


def path_categories(change: FileChange) -> dict[str, float]:
    p = PurePosixPath(change.path.lower())
    parts = set(p.parts)
    name, ext = p.name, p.suffix
    stem = p.stem
    scores: dict[str, float] = defaultdict(float)
    if ext in DOC_EXT or (stem in DOC_NAMES and ext in DOC_EXT | {""}) or parts & {"docs", "doc"}:
        scores["scribble"] += 3
    if (parts & {"test", "tests", "__tests__", "spec", "androidtest", "qa", "e2e"}
            or re.search(r"(^test_|_test\.|\.test\.|\.spec\.|test\.kt$|tests?\.py$|test\.java$)", name)):
        scores["checkpoint"] += 3
    if (ext in UI_EXT or parts & {"res", "styles", "css", "assets", "design", "ui", "theme",
                                  "components", "layout", "drawable", "font"}):
        scores["polish"] += 2
    if (ext in {".ipynb", ".tflite", ".onnx", ".pt", ".h5", ".pkl"} or
            parts & {"ml", "models", "model", "training", "inference", "notebooks", "ai"} or
            re.search(r"(model|prompt|inference|llm|intelligence|agent)", stem)):
        scores["brainwave"] += 2
    if parts & {"experiments", "experiment", "prototype", "prototypes", "sandbox", "playground",
                "spike", "poc", "scratch"}:
        scores["experiment"] += 3
    if name in BUILD_NAMES or ".github" in parts or "ci" in parts or ext in {".gradle"}:
        scores["blueprint"] += 2
    if change.status == "R":
        scores["blueprint"] += 3
    if "bench" in stem or "benchmark" in parts:
        scores["tune"] += 3
    return scores


def classify_rules(changes: list[FileChange]) -> dict:
    weights: dict[str, float] = defaultdict(float)
    per_file: dict[str, str] = {}
    for change in changes:
        size = max(1, change.added + change.removed)
        weight = min(size, 400) ** 0.5  # dampen huge files
        scores = path_categories(change)
        plus_text = "\n".join(change.plus)
        minus_text = "\n".join(change.minus)
        is_code = PurePosixPath(change.path).suffix.lower() in CODE_EXT
        if not scores.get("scribble") and not scores.get("checkpoint"):
            for cat, rx in KEYWORD_RE.items():
                if cat == "checkpoint" or (cat == "unbreak" and change.status == "A"):
                    continue  # a brand-new file adds code rather than fixing it
                hits = len(rx.findall(plus_text)) + 0.5 * len(rx.findall(minus_text))
                if hits:
                    scores[cat] += min(3.0, 0.6 * hits ** 0.5 * 2)
            if change.status == "A" and is_code:
                scores["whack"] += 3
            elif is_code and (change.added or change.removed):
                new_decls = [m.group(1) for m in map(DECL_RE.match, change.plus) if m]
                old_decls = {m.group(1) for m in map(DECL_RE.match, change.minus) if m}
                fresh = [d for d in new_decls if d not in old_decls]
                if fresh and change.added > 2 * change.removed:
                    scores["whack"] += 1.5 + min(1.5, 0.5 * len(fresh))
                if change.removed and 0.5 <= change.added / max(1, change.removed) <= 2 and size < 60:
                    scores["unbreak"] += 1.0
                elif not fresh and size < 40:
                    scores["unbreak"] += 0.8
                if change.removed > change.added * 2 and change.removed > 20:
                    scores["blueprint"] += 1.5
            if change.status == "D":
                scores["blueprint"] += 1.5
        if change.status == "M" and size < 30:
            # a small edit to an AI or UI file is usually a fix, not new AI or UI work
            for cat in ("brainwave", "polish"):
                if cat in scores:
                    scores[cat] *= 0.4
        if not scores:
            scores["whack" if change.status == "A" else "blueprint"] += 0.5
        best = max(scores.items(), key=lambda kv: kv[1])[0]
        per_file[change.path] = best
        total = sum(scores.values())
        for cat, value in scores.items():
            weights[cat] += weight * value / total
    if not weights:
        return {"prefix": "checkpoint", "weights": {}, "per_file": {}}
    ranked = sorted(weights.items(), key=lambda kv: kv[1], reverse=True)
    total = sum(weights.values())
    shares = {cat: round(w / total, 3) for cat, w in ranked}
    return {"prefix": ranked[0][0], "shares": shares, "per_file": per_file}


VERBS = {
    "whack": "add", "unbreak": "fix", "polish": "improve", "brainwave": "add",
    "experiment": "prototype", "blueprint": "restructure", "scribble": "update",
    "tune": "speed up", "checkpoint": "add tests for",
}


def _subject_name(path: str) -> str:
    p = PurePosixPath(path)
    if p.name.lower() in BUILD_NAMES or p.stem.lower() in DOC_NAMES:
        # README.md alone says little in a repo with several of them; name its folder
        return f"{p.parent.name}/{p.name}" if p.parent.name else p.name
    return p.stem if p.suffix else p.name


def describe_rules(prefix: str, changes: list[FileChange], per_file: dict[str, str]) -> str:
    focus = [c for c in changes if per_file.get(c.path) == prefix] or changes
    focus.sort(key=lambda c: c.added + c.removed, reverse=True)
    names = []
    for c in focus:
        n = _subject_name(c.path)
        if n not in names:
            names.append(n)
    if len(names) == 1:
        target = names[0]
    elif len(names) == 2:
        target = f"{names[0]} and {names[1]}"
    else:
        dirs = {str(PurePosixPath(c.path).parent) for c in focus}
        target = (f"{PurePosixPath(dirs.pop()).name or 'repo root'} ({len(names)} files)"
                  if len(dirs) == 1 else f"{names[0]}, {names[1]} and {len(names) - 2} more")
    decls = []
    for c in focus[:3]:
        for line in c.plus:
            m = DECL_RE.match(line)
            if m and m.group(1) not in decls and len(m.group(1)) > 2:
                decls.append(m.group(1))
    verb = VERBS[prefix]
    if prefix in ("brainwave", "whack") and not any(c.status == "A" for c in focus):
        verb = "improve" if prefix == "brainwave" else "extend"
    if prefix == "whack" and all(c.status == "A" for c in focus):
        text = f"add {target}"
        if len(names) == 1 and decls:
            text += " with " + " and ".join(decls[:2])
    elif prefix == "whack" and decls:
        text = f"add {decls[0]} to {names[0]}"
    elif prefix == "blueprint" and all(c.status == "R" for c in focus):
        if len(focus) == 1 and focus[0].old_path:
            old, new = PurePosixPath(focus[0].old_path), PurePosixPath(focus[0].path)
            text = (f"rename {old.name} to {new.name}" if old.parent == new.parent
                    else f"move {old.name} to {new.parent}/")
        else:
            text = f"move {target}"
    elif prefix == "blueprint" and all(c.status == "D" for c in focus):
        text = f"remove {target}"
    elif prefix == "scribble" and all(c.status == "A" for c in focus):
        text = f"add {target}"
    elif prefix == "checkpoint":
        tested = re.sub(r"(?i)^test_|_?tests?$|\.test$|\.spec$", "", names[0])
        text = f"add tests for {tested}" if len(names) == 1 else f"update tests in {target}"
        if all(c.status != "A" for c in focus):
            text = f"update tests in {target}"
    elif prefix in ("unbreak", "tune", "polish", "brainwave") and len(names) == 1 and (focus[0].contexts or decls):
        fn = (focus[0].contexts or decls)[0]
        text = f"{verb} {fn} in {names[0]}"
    else:
        text = f"{verb} {target}"
    return text


def suggest_split(shares: dict[str, float], per_file: dict[str, str]) -> list[str] | None:
    significant = [c for c, s in shares.items() if s >= 0.2]
    if len(significant) >= 3 or (len(significant) == 2 and max(shares.values()) < 0.5):
        groups = defaultdict(list)
        for path, cat in per_file.items():
            groups[cat].append(path)
        if len(groups) < 2:
            return None
        return [f"{cat}: {', '.join(paths[:4])}{' ...' if len(paths) > 4 else ''}"
                for cat, paths in sorted(groups.items(), key=lambda kv: -len(kv[1]))]
    return None


# ---------------------------------------------------------------------------
# Gemini classifier
# ---------------------------------------------------------------------------

SYSTEM = (
    "You write git commit messages that follow the wHACKiest convention: "
    "'<prefix>: <description>'. Prefixes: "
    + "; ".join(f"{k} = {v}" for k, v in PREFIXES.items())
    + ". The description starts with a lower-case imperative verb, keeps identifiers in their "
    "original case, is specific to what the diff actually does, "
    "has no trailing period, and keeps the whole subject line under 72 characters. "
    "Prefer unbreak when the diff corrects wrong behaviour (wrong values, double counting, "
    "crashes, missing guards) even if it adds code; use whack only for capabilities that did not "
    "exist before. Never invent changes that are not in the diff."
)


def classify_gemini(changes: list[FileChange], rules: dict, nudge: str = "",
                    budget: float = 25.0) -> dict:
    files = "\n".join(f"{c.status} {c.path} (+{c.added}/-{c.removed})" for c in changes)
    prompt = f"""Classify these staged changes and write a commit message.

Files:
{files}

A rule-based pre-classifier estimated these category shares (a hint, not a rule):
{json.dumps(rules.get('shares', {}))}

Staged diff:
{staged_diff_text()}

Answer with JSON only:
{{"prefix": one of {list(PREFIXES)},
  "description": "imperative summary, no prefix, at most 60 characters",
  "body": "1-3 short sentence-case lines explaining what and why, or empty",
  "secondary": [list of other prefixes that clearly also apply],
  "split": null or a list of strings like "polish: file1, file2" when the changes are unrelated enough to deserve separate commits}}
Pick the prefix for the dominant intent of the change. {nudge}"""
    text, model = gemini.generate(prompt, system=SYSTEM, json_mode=True,
                                  temperature=0.9 if nudge else 0.2, budget_seconds=budget,
                                  request_timeout=12, prefer_lite=True,
                                  verbose=os.environ.get("WHACKIEST_DEBUG") == "1")
    data = gemini.parse_json(text)
    prefix = str(data.get("prefix", "")).strip().lower()
    if prefix not in PREFIXES:
        raise gemini.GeminiError(f"model returned unknown prefix {prefix!r}")
    desc = re.sub(r"^(%s)(\([^)]*\))?:\s*" % "|".join(PREFIXES), "",
                  str(data.get("description", "")).strip()).rstrip(".")
    if not desc:
        raise gemini.GeminiError("model returned an empty description")
    secondary = [s for s in data.get("secondary") or [] if s in PREFIXES and s != prefix]
    split = data.get("split") or None
    if split and not isinstance(split, list):
        split = [str(split)]
    body = str(data.get("body") or "").strip()
    body = body[:1].upper() + body[1:]  # models often start the body in lower case
    return {"prefix": prefix, "description": desc, "body": body,
            "secondary": secondary, "split": split, "engine": f"gemini ({model})"}


# ---------------------------------------------------------------------------
# Suggestion assembly
# ---------------------------------------------------------------------------


def lower_first(text: str) -> str:
    return text[:1].lower() + text[1:] if text and not text[:2].isupper() else text


def build_suggestion(changes: list[FileChange], offline: bool = False, nudge: str = "",
                     user_text: str = "") -> dict:
    rules = classify_rules(changes)
    shares = rules.get("shares", {})
    suggestion = None
    note = ""
    if not offline and gemini.available():
        try:
            if user_text:
                nudge += f" The developer wrote this description; keep its meaning: {user_text!r}."
            suggestion = classify_gemini(changes, rules, nudge,
                                         budget=float(os.environ.get("WHACKIEST_TIMEOUT", "25")))
        except (gemini.GeminiError, ValueError) as exc:
            note = f"Gemini unavailable ({str(exc)[:120]}); used rule-based classifier"
    elif not offline and os.environ.get("WHACKIEST_OFFLINE") in ("1", "true"):
        note = "WHACKIEST_OFFLINE is set; used rule-based classifier"
    elif not offline:
        note = "GEMINI_API_KEY not set; used rule-based classifier"
    if suggestion is None:
        prefix = rules["prefix"]
        secondary = [c for c, s in shares.items() if c != prefix and s >= 0.15]
        desc = lower_first(user_text) if user_text else describe_rules(prefix, changes, rules["per_file"])
        body = ""
        if secondary:
            parts = []
            for c in secondary:
                owned = ", ".join(_subject_name(p) for p, k in rules["per_file"].items() if k == c)
                parts.append(f"{c} ({owned[:60]})" if owned else c)
            body = "Secondary categories: " + ", ".join(parts) + "."
        suggestion = {"prefix": prefix, "description": desc, "body": body, "secondary": secondary,
                      "split": suggest_split(shares, rules["per_file"]), "engine": "rules"}
    elif user_text:
        suggestion["description"] = lower_first(user_text)
    if suggestion["secondary"] and "Secondary" not in suggestion["body"]:
        line = "Secondary categories: " + ", ".join(suggestion["secondary"]) + "."
        suggestion["body"] = (suggestion["body"] + "\n\n" + line).strip()
    subject = f"{suggestion['prefix']}: {suggestion['description']}"
    if len(subject) > MAX_SUBJECT:
        words = subject[:MAX_SUBJECT].rsplit(" ", 1)[0].rstrip(",;:").split(" ")
        while len(words) > 3 and words[-1].lower() in TRAILING_WORDS:
            words.pop()
        subject = " ".join(words).rstrip(",;:")
    suggestion["subject"] = subject
    suggestion["note"] = note
    suggestion["shares"] = shares
    return suggestion


def render(s: dict) -> str:
    return s["subject"] + ("\n\n" + s["body"] if s["body"] else "")


# ---------------------------------------------------------------------------
# Hook entry points
# ---------------------------------------------------------------------------


class Tty:
    """The controlling terminal, opened separately for reading and writing (it is not seekable)."""

    def __init__(self):
        self.reader = open("/dev/tty", "r", encoding="utf-8", errors="replace")
        self.writer = open("/dev/tty", "w", encoding="utf-8")

    def write(self, text: str) -> None:
        self.writer.write(text)

    def flush(self) -> None:
        self.writer.flush()

    def readline(self) -> str:
        self.writer.flush()
        return self.reader.readline()

    def close(self) -> None:
        self.reader.close()
        self.writer.close()


def open_tty():
    if os.environ.get("WHACKIEST_INTERACTIVE", "1") == "0" or os.environ.get("CI"):
        return None
    try:
        tty = Tty()
    except OSError:
        return None
    if not tty.reader.isatty():
        tty.close()
        return None
    return tty


def show(s: dict, out) -> None:
    out.write("\n\033[1mwHACKiest commit suggestion\033[0m  [" + s["engine"] + "]\n")
    if s.get("note"):
        out.write(f"  note: {s['note']}\n")
    out.write("  " + render(s).replace("\n", "\n  ") + "\n")
    if s.get("split"):
        out.write("  These changes look mixed. Consider splitting them:\n")
        for line in s["split"]:
            out.write(f"    - {line}\n")
    out.flush()


def edit_message(text: str) -> str:
    import shlex
    import tempfile
    # git exports GIT_EDITOR=: to hooks when it will not open an editor itself (-m, -F),
    # so look the real editor up without that override.
    env = {k: v for k, v in os.environ.items() if not (k == "GIT_EDITOR" and v.strip() == ":")}
    editor = subprocess.run(["git", "var", "GIT_EDITOR"], capture_output=True, text=True,
                            env=env).stdout.strip()
    if not editor or editor == ":":
        editor = os.environ.get("VISUAL") or os.environ.get("EDITOR") or "vi"
    with tempfile.NamedTemporaryFile("w+", suffix=".COMMIT_SUGGESTION", delete=False) as fh:
        fh.write(text + "\n")
        path = fh.name
    try:
        with open("/dev/tty", "rb") as tty_in, open("/dev/tty", "wb") as tty_out:
            subprocess.run(f"{editor} {shlex.quote(path)}", shell=True, stdin=tty_in, stdout=tty_out)
        with open(path) as fh:
            lines = [ln for ln in fh.read().splitlines() if not ln.startswith("#")]
        return "\n".join(lines).strip()
    finally:
        os.unlink(path)


def interactive(s: dict, changes, tty, user_text: str) -> str | None:
    while True:
        show(s, tty)
        tty.write("  [a]ccept  [e]dit  [r]egenerate  [o]ffline rules  [q]uit commit > ")
        tty.flush()
        choice = (tty.readline() or "a").strip().lower()[:1] or "a"
        if choice == "a":
            return render(s)
        if choice == "e":
            edited = edit_message(render(s))
            if not edited:
                tty.write("  empty message, keeping the suggestion\n")
                continue
            if not PREFIX_RE.match(edited.splitlines()[0]):
                tty.write("  warning: first line has no wHACKiest prefix\n")
            return edited
        if choice == "r":
            s = build_suggestion(changes, nudge="Write a different, more specific message than before.",
                                 user_text=user_text)
        elif choice == "o":
            s = build_suggestion(changes, offline=True, user_text=user_text)
        elif choice == "q":
            return None


def cmd_prepare(argv: list[str]) -> int:
    msg_file = argv[0]
    source = argv[1] if len(argv) > 1 else ""
    sha = argv[2] if len(argv) > 2 else ""
    if os.environ.get("WHACKIEST_SKIP") == "1" or source in ("merge", "squash", "commit") or sha:
        return 0
    if os.path.exists(os.path.join(git("rev-parse", "--git-dir").strip(), "rebase-merge")):
        return 0
    with open(msg_file, encoding="utf-8", errors="replace") as fh:
        existing = fh.read()
    lines = existing.splitlines()
    content = [ln for ln in lines if not ln.startswith("#")]
    first = next((ln for ln in content if ln.strip()), "")
    if first and (PREFIX_RE.match(first) or PASSTHROUGH_RE.match(first)):
        return 0  # already follows the convention (e.g. -m "whack: ...")
    changes = staged_changes()
    if not changes:
        return 0
    user_text = first.strip() if source in ("message", "template") else ""
    tty = open_tty()
    if tty:
        tty.write("  classifying staged changes...\r")
        tty.flush()
    s = build_suggestion(changes, user_text=user_text)
    if tty:
        try:
            message = interactive(s, changes, tty, user_text)
        finally:
            tty.write("\n")
            tty.close()
        if message is None:
            print("wHACKiest: commit cancelled.", file=sys.stderr)
            return 1
    else:
        message = render(s)
        print(f"wHACKiest: suggested '{s['subject']}' [{s['engine']}]", file=sys.stderr)
        if s.get("split"):
            print("wHACKiest: mixed changes, consider splitting: " + " | ".join(s["split"]),
                  file=sys.stderr)
    rest = [ln for ln in lines if ln.startswith("#")] if not source else []
    if not source and s.get("split"):
        rest = ["# wHACKiest: these changes look mixed. Consider splitting:"] + \
               [f"#   {ln}" for ln in s["split"]] + rest
    if user_text:
        body_rest = content[content.index(first) + 1:]
        extra = "\n".join(body_rest).strip()
        if extra:
            message = message.split("\n\n")[0] + "\n\n" + extra
    with open(msg_file, "w", encoding="utf-8") as fh:
        fh.write(message.rstrip() + "\n" + ("\n" + "\n".join(rest) + "\n" if rest else ""))
    return 0


def cmd_check(argv: list[str]) -> int:
    with open(argv[0], encoding="utf-8", errors="replace") as fh:
        content = [ln for ln in fh.read().splitlines() if not ln.startswith("#")]
    first = next((ln for ln in content if ln.strip()), "")
    if not first or PASSTHROUGH_RE.match(first) or PREFIX_RE.match(first):
        if first and len(first) > 100:
            print(f"wHACKiest: subject is {len(first)} characters; keep it under {MAX_SUBJECT}.",
                  file=sys.stderr)
        return 0
    print("wHACKiest: commit message must start with '<prefix>: <description>'.\n"
          f"  got:      {first}\n"
          f"  prefixes: {', '.join(PREFIXES)}\n"
          "  example:  unbreak: resolve API timeout issue\n"
          "  (bypass once with --no-verify)", file=sys.stderr)
    return 1


def cmd_suggest(argv: list[str]) -> int:
    changes = staged_changes()
    if not changes:
        print("nothing staged", file=sys.stderr)
        return 1
    s = build_suggestion(changes, offline="--offline" in argv)
    if "--json" in argv:
        print(json.dumps(s, indent=2))
    else:
        show(s, sys.stdout)
    return 0


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    cmd, argv = sys.argv[1], sys.argv[2:]
    try:
        if cmd == "prepare":
            return cmd_prepare(argv)
        if cmd == "check":
            return cmd_check(argv)
        if cmd == "suggest":
            return cmd_suggest(argv)
        if cmd in ("prefixes", "list"):
            for name, purpose in PREFIXES.items():
                print(f"{name:<11} {purpose}")
            return 0
    except KeyboardInterrupt:
        return 1
    except Exception as exc:  # never block a commit because of a hook bug
        print(f"wHACKiest: hook error ignored ({exc.__class__.__name__}: {exc})", file=sys.stderr)
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main())
