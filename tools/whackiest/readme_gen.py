#!/usr/bin/env python3
"""Generate or update a project-specific README.

  python3 tools/whackiest/readme_gen.py [--repo DIR] [--problem FILE] [--out FILE]
                                        [--mode auto|ai|fallback] [--dry-run] [--print-context]

Reads the repository (file tree, manifests, docs, source declarations) and the
hackathon problem statement (.whackiest/problem.md), detects the project category
and stack, and asks Gemini (GEMINI_API_KEY) for a README whose sections fit that
category. Hand-written blocks wrapped in

    <!-- whackiest:keep NAME -->
    ...
    <!-- /whackiest:keep -->

are copied back verbatim. Without a key, --mode auto/fallback refreshes only a
generated "project snapshot" block and leaves the rest of the README untouched.
Exit codes: 0 written or unchanged, 3 AI required but unavailable.
"""

from __future__ import annotations

import argparse
import difflib
import json
import os
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gemini  # noqa: E402

KEEP_RE = re.compile(r"<!--\s*whackiest:keep\s+([\w.-]+)\s*-->.*?<!--\s*/whackiest:keep\s*-->", re.S)
SNAP_RE = re.compile(r"<!--\s*whackiest:snapshot:start\s*-->.*?<!--\s*whackiest:snapshot:end\s*-->", re.S)
HEADER = ("<!-- This README is maintained by the wHACKiest README workflow (tools/whackiest). "
          "Wrap hand-written sections in whackiest:keep markers to keep them verbatim. -->")

MANIFESTS = ["package.json", "pyproject.toml", "requirements.txt", "setup.py", "setup.cfg",
             "Cargo.toml", "go.mod", "pom.xml", "build.gradle", "build.gradle.kts",
             "settings.gradle.kts", "settings.gradle", "gradle/libs.versions.toml", "Gemfile",
             "composer.json", "pubspec.yaml", "Dockerfile", "docker-compose.yml", "Makefile",
             "app/build.gradle.kts", "app/build.gradle", "deno.json", "vite.config.ts",
             "next.config.js", "AndroidManifest.xml"]
CODE_EXT = {".kt", ".kts", ".java", ".py", ".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx", ".go",
            ".rs", ".rb", ".php", ".swift", ".dart", ".c", ".cc", ".cpp", ".cs", ".scala", ".sh",
            ".vue", ".svelte", ".sol", ".ex"}
LANG = {".kt": "Kotlin", ".kts": "Kotlin", ".java": "Java", ".py": "Python", ".js": "JavaScript",
        ".mjs": "JavaScript", ".cjs": "JavaScript", ".ts": "TypeScript", ".tsx": "TypeScript",
        ".jsx": "JavaScript", ".go": "Go", ".rs": "Rust", ".rb": "Ruby", ".php": "PHP",
        ".swift": "Swift", ".dart": "Dart", ".c": "C", ".cc": "C++", ".cpp": "C++", ".cs": "C#",
        ".scala": "Scala", ".sh": "Shell", ".vue": "Vue", ".svelte": "Svelte", ".sol": "Solidity",
        ".html": "HTML", ".css": "CSS"}
DECL_RE = re.compile(r"^\s*(?:@\w+\s+)*(?:export\s+)?(?:(?:public|private|internal|override|suspend|"
                     r"async|static|data|sealed|open|abstract|default)\s+)*"
                     r"(?:fun|def|function|class|object|interface|enum class|struct|fn|func|"
                     r"const\s+\w+\s*=\s*(?:async\s*)?\(|router\.\w+|app\.(?:get|post|put|delete))\b.*")
SKIP_DIRS = {".git", "node_modules", "build", "dist", "out", ".gradle", ".idea", "__pycache__",
             "venv", ".venv", "target", "coverage", ".next"}

CATEGORIES = {
    "ai-ml": {
        "signals": r"\b(llm|gemini|openai|claude|ollama|prompt|inference|embedding|model(s)?|"
                   r"tensorflow|torch|keras|sklearn|transformers|litert|tflite|onnx|"
                   r"machine learning|neural|dataset|fine-?tun)\b",
        "sections": "models and providers used, where data for prompts comes from, the inference "
                    "pipeline, datasets or evaluation metrics if the repo has them, limitations",
    },
    "health": {
        "signals": r"\b(health|fitness|sleep|steps|heart ?rate|wellbeing|workout|calorie|"
                   r"health connect|healthkit|wearable|smartwatch|habit)\b",
        "sections": "which health and activity signals are collected and from where, what insights "
                    "the user gets, privacy and data ownership, a not-medical-advice note",
    },
    "mobile": {
        "signals": r"\b(android|ios|jetpack|compose|swiftui|flutter|react native|apk|"
                   r"androidmanifest|gradle|xcode|kotlin)\b",
        "sections": "supported OS versions and devices, permissions requested, build and install "
                    "steps, app screens and architecture",
    },
    "fintech": {
        "signals": r"\b(payment|ledger|transaction|invoice|wallet|bank|upi|stripe|razorpay|"
                   r"credit|loan|portfolio|kyc|fraud)\b",
        "sections": "the financial use case, transaction workflows, security and compliance "
                    "considerations",
    },
    "web-app": {
        "signals": r"\b(react|next\.js|vue|svelte|angular|express|django|flask|fastapi|"
                   r"tailwind|frontend|backend|rest api|graphql|vite)\b",
        "sections": "features, architecture, installation, usage, deployment",
    },
    "dev-tool": {
        "signals": r"\b(cli|command[- ]line|git hook|pre-commit|github action|linter|sdk|"
                   r"plugin|extension|developer tool|mcp)\b",
        "sections": "installation, commands and options, configuration, integrations",
    },
    "data": {
        "signals": r"\b(pandas|dataframe|etl|pipeline|warehouse|dashboard|analytics|sql|"
                   r"jupyter|notebook|visuali[sz]ation)\b",
        "sections": "data sources, pipeline stages, outputs and dashboards, how to reproduce",
    },
    "iot": {
        "signals": r"\b(arduino|esp32|raspberry|sensor|mqtt|firmware|bluetooth|ble)\b",
        "sections": "hardware, wiring or pairing, firmware flashing, data flow",
    },
    "blockchain": {
        "signals": r"\b(solidity|smart contract|ethereum|web3|wallet connect|nft|blockchain)\b",
        "sections": "contracts, networks, deployment, security",
    },
    "game": {
        "signals": r"\b(unity|godot|game|sprite|level|player|score)\b",
        "sections": "gameplay, controls, build targets, assets",
    },
}


def git_files(repo: Path) -> list[str]:
    try:
        out = subprocess.run(["git", "-C", str(repo), "ls-files"], capture_output=True, text=True,
                             check=True).stdout.splitlines()
        if out:
            return out
    except (subprocess.CalledProcessError, FileNotFoundError):
        pass
    files = []
    for path in repo.rglob("*"):
        if path.is_file() and not (set(path.relative_to(repo).parts) & SKIP_DIRS):
            files.append(str(path.relative_to(repo)))
    return sorted(files)


def read(path: Path, limit: int) -> str:
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""
    return text if len(text) <= limit else text[:limit] + "\n... (truncated)"


def tree(files: list[str], max_lines: int = 220) -> str:
    groups: dict[str, list[str]] = {}
    for f in files:
        parent = os.path.dirname(f)
        groups.setdefault(parent, []).append(os.path.basename(f))
    lines = []
    for parent in sorted(groups):
        names = groups[parent]
        if len(names) > 12:
            exts = Counter(Path(n).suffix or n for n in names)
            summary = ", ".join(f"{c}x {e}" for e, c in exts.most_common(5))
            lines.append(f"{parent or '.'}/  [{len(names)} files: {summary}]")
        else:
            lines.append(f"{parent or '.'}/  " + ", ".join(sorted(names)))
    if len(lines) > max_lines:
        lines = lines[:max_lines] + [f"... {len(lines) - max_lines} more directories"]
    return "\n".join(lines)


def declarations(text: str, limit: int = 60) -> list[str]:
    found = []
    for line in text.splitlines():
        if DECL_RE.match(line) and len(found) < limit:
            found.append(line.strip()[:160])
    return found


def gather(repo: Path, problem_file: Path | None) -> dict:
    files = git_files(repo)
    exts = Counter(Path(f).suffix.lower() for f in files)
    languages = Counter()
    for ext, count in exts.items():
        if ext in LANG:
            languages[LANG[ext]] += count
    manifests = {}
    for f in files:
        if f in MANIFESTS or os.path.basename(f) in {"package.json", "pyproject.toml",
                                                      "AndroidManifest.xml", "Cargo.toml", "go.mod"}:
            if len(manifests) < 14:
                manifests[f] = read(repo / f, 5000)
    readme_path = next((repo / n for n in ("README.md", "readme.md", "Readme.md") if (repo / n).exists()), None)
    existing = readme_path.read_text(encoding="utf-8") if readme_path else ""
    docs = {}
    for f in files:
        low = f.lower()
        if (low.endswith((".md", ".rst")) and f != (readme_path.name if readme_path else "")
                and not low.startswith(".whackiest/") and len(docs) < 16):
            docs[f] = read(repo / f, 6000)
    workflows = [f for f in files if f.startswith(".github/workflows/")]
    sources = {}
    budget = int(os.environ.get("WHACKIEST_CONTEXT_CHARS", "220000"))
    own = ("tools/whackiest/", ".githooks/")
    code_files = [f for f in files if Path(f).suffix.lower() in CODE_EXT and not f.startswith(own)]

    def priority(f: str) -> tuple:
        low = f.lower()
        test = any(t in low for t in ("test", "spec", "qa/", "e2e"))
        design = any(t in low for t in ("design/", "assets/", "example", "sample", "vendor"))
        return (test, design, f.count("/") > 6, f)

    code_files.sort(key=priority)
    for f in code_files:  # whole files first, while the budget lasts
        text = read(repo / f, 60000)
        if len(text) <= budget and not priority(f)[0]:
            sources[f] = f"--- {f}\n{text}"
            budget -= len(text)
    for f in code_files:  # then first lines and declarations for the rest
        if f in sources:
            continue
        text = read(repo / f, 400000)
        head = "\n".join(text.splitlines()[:8])
        decls = declarations(text, 30)
        chunk = f"--- {f} ({len(text.splitlines())} lines, excerpt)\n{head}\n" + \
                ("declarations:\n  " + "\n  ".join(decls) if decls else "")
        if budget - len(chunk) < 0:
            sources[f] = f"--- {f} (omitted for length)"
            continue
        budget -= len(chunk)
        sources[f] = chunk
    problem = ""
    if problem_file and problem_file.exists():
        problem = problem_file.read_text(encoding="utf-8").strip()
    return {"files": files, "tree": tree(files), "languages": languages.most_common(8),
            "manifests": manifests, "readme": existing, "readme_path": str(readme_path or repo / "README.md"),
            "docs": docs, "workflows": workflows, "sources": sources, "problem": problem,
            "name": repo.resolve().name}


def detect(ctx: dict) -> dict:
    corpus = "\n".join([ctx["problem"] * 3, ctx["readme"], "\n".join(ctx["files"]),
                        "\n".join(ctx["manifests"].values()), "\n".join(ctx["sources"].values())]).lower()
    scores = {}
    for name, spec in CATEGORIES.items():
        hits = len(re.findall(spec["signals"], corpus))
        problem_hits = len(re.findall(spec["signals"], ctx["problem"].lower()))
        scores[name] = hits + 25 * problem_hits
    total = sum(scores.values()) or 1
    ranked = sorted(scores.items(), key=lambda kv: kv[1], reverse=True)
    primary = [n for n, s in ranked if s / total >= 0.12][:3] or [ranked[0][0]]
    stack = [lang for lang, _ in ctx["languages"]]
    manifest_text = "\n".join(ctx["manifests"].values())
    frameworks = {
        "Jetpack Compose": r"compose", "Android": r"com\.android\.application|AndroidManifest",
        "Node.js": r"\"(engines|scripts)\"|node", "React": r"\"react\"", "Next.js": r"\"next\"",
        "FastAPI": r"fastapi", "Flask": r"flask", "Django": r"django", "PyTorch": r"torch",
        "TensorFlow": r"tensorflow", "LiteRT-LM": r"litertlm", "Express": r"\"express\"",
    }
    for label, rx in frameworks.items():
        if re.search(rx, manifest_text, re.I):
            stack.append(label)
    weaker = [n for n, sc in ranked if n not in primary and sc / total >= 0.02]
    return {"categories": primary, "weaker": weaker, "scores": dict(ranked), "stack": stack}


def split_keep_blocks(readme: str) -> tuple[str, dict[str, str]]:
    blocks = {}

    def repl(match: re.Match) -> str:
        blocks[match.group(1)] = match.group(0)
        return f"<!-- whackiest:keep {match.group(1)} -->"

    return KEEP_RE.sub(repl, readme), blocks


def restore_keep_blocks(text: str, blocks: dict[str, str]) -> str:
    for name, block in blocks.items():
        placeholder = re.compile(r"<!--\s*whackiest:keep\s+%s\s*-->(?:.*?<!--\s*/whackiest:keep\s*-->)?"
                                 % re.escape(name), re.S)
        if placeholder.search(text):
            text = placeholder.sub(lambda _m: block, text, count=1)
        else:
            text = text.rstrip() + "\n\n" + block + "\n"
    return text


def fix_links(text: str, repo: Path) -> tuple[str, list[str]]:
    broken = []

    def check(match: re.Match) -> str:
        label, target = match.group(1), match.group(2)
        if re.match(r"^(https?:|mailto:|#|data:)", target):
            return match.group(0)
        path = target.split("#")[0].split("?")[0]
        if path and not (repo / path).exists():
            broken.append(target)
            return label if not match.group(0).startswith("!") else ""
        return match.group(0)

    return re.sub(r"!?\[([^\]]*)\]\(([^)\s]+)\)", check, text), broken


def build_prompt(ctx: dict, info: dict, body_without_keep: str, keep_names: list[str]) -> str:
    sections = "\n".join(f"- {c}: {CATEGORIES[c]['sections']}" for c in info["categories"] + info["weaker"])
    docs = "\n\n".join(f"### {k}\n{v}" for k, v in ctx["docs"].items())
    manifests = "\n\n".join(f"### {k}\n{v}" for k, v in ctx["manifests"].items())
    sources = "\n\n".join(ctx["sources"].values())
    keep = ("\nThe existing README contains protected blocks shown as placeholder comments: "
            + ", ".join(f"<!-- whackiest:keep {n} -->" for n in keep_names)
            + ". Copy each placeholder line exactly once, unchanged, where it fits best.") if keep_names else ""
    return f"""Write the README.md for the repository "{ctx['name']}".

Hackathon problem statement the project answers:
{ctx['problem'] or '(none provided)'}

Detected project categories (most relevant first): {', '.join(info['categories'])}
Weaker signals: {', '.join(info['weaker']) or 'none'}. Cover them too where the material clearly shows them.
Detected stack: {', '.join(info['stack'])}
CI workflows: {', '.join(ctx['workflows']) or 'none'}

Structure the README around what matters for these categories:
{sections}
Choose section names and order that fit this specific project instead of a generic template.
Typical order: one-paragraph pitch, how it answers the problem statement, key features, then the
category sections, setup and run, tests, project layout, license.

Rules:
- Only describe features, commands, files, settings and integrations that appear in the material
  below. If something is not shown, leave it out. Do not invent metrics, screenshots, URLs, badges,
  version numbers or roadmap items.
- Preserve the existing README's accurate content: logo and badges, commands, UI labels in bold,
  environment variables, port numbers, links and the license. Reword only to fit the new structure.
- Use relative links only to files and folders that exist in the file tree.
- Do not add tool, IDE or OS version names, API-level-to-release mappings, example values or
  guarantees (such as "no telemetry") unless the material states them.
- Be concise: aim for roughly 120 to 220 lines. Prefer short paragraphs and tables.
- Plain GitHub-flavoured Markdown. No emoji. No HTML except what the existing README already uses.
- Do not mention how the README was written. tools/whackiest and .githooks hold repository
  tooling (commit-message hooks and the README workflow); mention them at most in one short
  contributing note that links to tools/whackiest/README.md.{keep}
- Output only the README content, without a surrounding code fence.

=== Existing README ===
{body_without_keep or '(none)'}

=== Other docs ===
{docs or '(none)'}

=== Manifests ===
{manifests or '(none)'}

=== File tree ===
{ctx['tree']}

=== Source files (whole files, then excerpts) ===
{sources}
"""


def snapshot_block(ctx: dict, info: dict) -> str:
    top = Counter(f.split("/")[0] for f in ctx["files"] if "/" in f)
    rows = "\n".join(f"| [{d}]({d}/) | {n} files |" for d, n in sorted(top.items()) if not d.startswith("."))
    problem = ctx["problem"].splitlines()
    problem_line = " ".join(ln.strip("# ").strip() for ln in problem if ln.strip())[:600]
    return f"""<!-- whackiest:snapshot:start -->
## Project snapshot

- **Category:** {', '.join(info['categories'])}
- **Stack:** {', '.join(info['stack']) or 'unknown'}
- **Problem statement:** {problem_line or 'not provided (add .whackiest/problem.md)'}

| Directory | Size |
| --- | --- |
{rows}
<!-- whackiest:snapshot:end -->"""


def fallback_readme(ctx: dict, info: dict) -> str:
    block = snapshot_block(ctx, info)
    readme = ctx["readme"]
    if SNAP_RE.search(readme):
        return SNAP_RE.sub(lambda _m: block, readme)
    if readme.strip():
        return readme.rstrip() + "\n\n" + block + "\n"
    return f"# {ctx['name']}\n\n{block}\n"


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--repo", default=".")
    ap.add_argument("--problem", default=None, help="defaults to REPO/.whackiest/problem.md")
    ap.add_argument("--out", default=None, help="defaults to the existing README path")
    ap.add_argument("--mode", choices=["auto", "ai", "fallback"], default="auto")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--no-review", action="store_true", help="skip the fact-check pass")
    ap.add_argument("--print-context", action="store_true")
    args = ap.parse_args()

    repo = Path(args.repo).resolve()
    problem = Path(args.problem) if args.problem else repo / ".whackiest" / "problem.md"
    ctx = gather(repo, problem)
    info = detect(ctx)
    print(f"categories: {', '.join(info['categories'])}  stack: {', '.join(info['stack'])}", file=sys.stderr)
    if not ctx["problem"]:
        print("warning: no problem statement found at " + str(problem), file=sys.stderr)

    body, blocks = split_keep_blocks(ctx["readme"].replace(HEADER, "").strip())
    prompt = build_prompt(ctx, info, body, list(blocks))
    if args.print_context:
        print(prompt)
        return 0

    mode = args.mode
    if mode == "auto":
        mode = "ai" if gemini.available() else "fallback"
    if mode == "ai" and not gemini.available():
        print("error: GEMINI_API_KEY is not set. Add it as a repository secret "
              "(Settings > Secrets and variables > Actions) or run with --mode fallback.", file=sys.stderr)
        return 3

    if mode == "ai":
        system = ("You are a meticulous technical writer. You document only what the provided "
                  "repository material shows, and you keep existing accurate documentation.")
        try:
            text, model = gemini.generate(prompt, system=system, temperature=0.3,
                                          budget_seconds=float(os.environ.get("WHACKIEST_TIMEOUT", "300")),
                                          request_timeout=180, verbose=True)
        except gemini.GeminiError as exc:
            print(f"error: Gemini request failed: {exc}", file=sys.stderr)
            return 4
        print(f"model: {model}", file=sys.stderr)
        if not args.no_review:
            review = (f"Below is the repository material, then a draft README.\n\n"
                      f"Check every factual statement in the draft against the material: features, "
                      f"UI labels, commands, file names, permissions, versions, numbers, providers and "
                      f"behaviour. Delete or correct any statement the material does not directly "
                      f"support. Keep the structure, the placeholder comments and everything that is "
                      f"supported. Return only the corrected README.\n\n"
                      f"=== Material ===\n{prompt}\n\n=== Draft README ===\n{text}")
            try:
                checked, review_model = gemini.generate(
                    review, system=system, temperature=0.1, request_timeout=180, verbose=True,
                    budget_seconds=float(os.environ.get("WHACKIEST_TIMEOUT", "300")))
                checked = re.sub(r"^```(?:markdown|md)?\s*\n(.*)\n```\s*$", r"\1", checked.strip(), flags=re.S)
                closer_to_old = (body and difflib.SequenceMatcher(None, checked, body).quick_ratio()
                                 > difflib.SequenceMatcher(None, checked, text).quick_ratio() + 0.05)
                if len(checked) < 0.4 * len(text) or closer_to_old:
                    # the checker sometimes echoes the old README from the material instead of the draft
                    print("warning: fact-check output looked wrong, keeping the draft", file=sys.stderr)
                else:
                    text = checked
                    print(f"fact check: {review_model}", file=sys.stderr)
            except gemini.GeminiError as exc:
                print(f"warning: fact-check pass skipped: {exc}", file=sys.stderr)
        text = re.sub(r"^```(?:markdown|md)?\s*\n(.*)\n```\s*$", r"\1", text.strip(), flags=re.S)
        text = text.replace(HEADER, "").strip()
        text = restore_keep_blocks(text, blocks)
        text, broken = fix_links(text, repo)
        for link in broken:
            print(f"warning: removed link to missing path {link}", file=sys.stderr)
        for cmd in re.findall(r"`([^`\n]{6,})`", ctx["readme"]):
            if cmd.startswith(("./", "node ", "python", "npm ", "pip ")) and cmd not in text:
                print(f"note: command no longer in README: {cmd}", file=sys.stderr)
        result = HEADER + "\n" + text.rstrip() + "\n"
    else:
        result = fallback_readme(ctx, info).rstrip() + "\n"

    out = Path(args.out) if args.out else Path(ctx["readme_path"])
    if args.dry_run:
        sys.stdout.write(result)
        return 0
    if out.exists() and out.read_text(encoding="utf-8") == result:
        print("README unchanged", file=sys.stderr)
        return 0
    out.write_text(result, encoding="utf-8")
    print(f"wrote {out} ({mode})", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
