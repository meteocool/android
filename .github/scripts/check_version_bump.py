#!/usr/bin/env python3
"""Check that a pull request bumps the app version the way AGENTS.md asks.

Compares app/build.gradle at the base commit (the tip of main) with the PR
head. The bump the PR needs is the highest one asked for by its title, its
body and every commit it brings:

  breaking (`!` or a BREAKING CHANGE footer)   -> major
  feat                                          -> minor
  fix, perf, refactor, build, dep, revert       -> patch
  docs, ci, test, style, chore                  -> none

A PR that changes nothing that ships in the app needs no bump, whatever its
type, and must leave versionName alone. One that does change the app needs at
least a patch bump.

The new version must be exactly one step from main (next patch, minor or major,
lower parts reset to 0). It may be a bigger step than the PR itself needs, so a
PR can catch up on changes that reached main without a bump.

versionCode goes up by one with every new versionName and stays put otherwise.
F-Droid only builds a tag whose versionCode is higher than the last one.

Usage: check_version_bump.py BASE_SHA HEAD_SHA
PR_TITLE and PR_BODY come from the environment.
"""

import os
import re
import subprocess
import sys

GRADLE_FILE = "app/build.gradle"

NONE, PATCH, MINOR, MAJOR = range(4)
LEVEL_NAMES = ["none", "patch", "minor", "major"]

TYPE_LEVELS = {
    "feat": MINOR,
    "fix": PATCH,
    "perf": PATCH,
    "refactor": PATCH,
    "build": PATCH,
    "dep": PATCH,
    "deps": PATCH,
    "revert": PATCH,
}

SUBJECT = re.compile(r"^(?P<type>[A-Za-z]+)(?:\([^)]*\))?(?P<bang>!)?: \S")
BREAKING_FOOTER = re.compile(r"^BREAKING[ -]CHANGE: ", re.MULTILINE)
VERSION_NAME = re.compile(r'^\s*versionName\s+"([^"]+)"', re.MULTILINE)
VERSION_CODE = re.compile(r"^\s*versionCode\s+(\d+)", re.MULTILINE)
SEMVER = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$")


def ships_in_app(path: str) -> bool:
    """True when a changed file affects what is built into the app."""
    if path.startswith("app/src/"):
        source_set = path.split("/")[2]
        return not (source_set.startswith("test") or source_set.startswith("androidTest"))
    return path in {
        "app/build.gradle",
        "app/proguard-rules.pro",
        "build.gradle",
        "settings.gradle",
        "gradle.properties",
        "gradle/libs.versions.toml",
    }


def level_of(message: str) -> int:
    """The bump one Conventional Commit message asks for."""
    subject, _, body = message.strip().partition("\n")
    match = SUBJECT.match(subject)
    if BREAKING_FOOTER.search(body) or (match and match["bang"]):
        return MAJOR
    if not match:
        return NONE
    return TYPE_LEVELS.get(match["type"].lower(), NONE)


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def version_at(rev: str) -> tuple:
    """versionName and versionCode in build.gradle at a commit."""
    text = git("show", f"{rev}:{GRADLE_FILE}")
    name, code = VERSION_NAME.search(text), VERSION_CODE.search(text)
    if not name or not code:
        sys.exit(f"::error file={GRADLE_FILE}::no {'versionCode' if name else 'versionName'} found at {rev}")
    return name[1], int(code[1])


def parse(version: str, where: str) -> tuple:
    match = SEMVER.match(version)
    if not match:
        sys.exit(f"::error file={GRADLE_FILE}::versionName \"{version}\" on {where} is not MAJOR.MINOR.PATCH")
    return tuple(int(part) for part in match.groups())


def step(base: tuple, level: int) -> tuple:
    major, minor, patch = base
    if level == MAJOR:
        return (major + 1, 0, 0)
    if level == MINOR:
        return (major, minor + 1, 0)
    return (major, minor, patch + 1)


def fmt(version: tuple) -> str:
    return ".".join(map(str, version))


def main() -> int:
    base_sha, head_sha = sys.argv[1], sys.argv[2]
    title = os.environ.get("PR_TITLE", "")
    body = os.environ.get("PR_BODY", "") or ""

    if not SUBJECT.match(title):
        print(f"::error::PR title is not a Conventional Commit: \"{title}\"")
        return 1

    changed = git("diff", "--name-only", f"{base_sha}...{head_sha}").split()
    app_files = [path for path in changed if ships_in_app(path)]

    commits = [c for c in git("log", "--no-merges", "--format=%B%x00", f"{base_sha}..{head_sha}").split("\0") if c.strip()]
    reasons = [(level_of(title + "\n\n" + body), f"PR title: {title}")]
    reasons += [(level_of(c), f"commit: {c.strip().splitlines()[0]}") for c in commits]

    if app_files:
        required = max(PATCH, *(level for level, _ in reasons))
    else:
        required = NONE

    base_name, base_code = version_at(base_sha)
    head_name, head_code = version_at(head_sha)
    base = parse(base_name, "main")
    head = parse(head_name, "this PR")
    actual = next((level for level in (MAJOR, MINOR, PATCH) if step(base, level) == head), None)
    if head == base:
        actual = NONE

    print(f"version on main:    {fmt(base)} ({base_code})")
    print(f"version in this PR: {fmt(head)} ({head_code})")
    print(f"files that ship in the app: {len(app_files)}")
    for path in app_files[:20]:
        print(f"  {path}")
    print(f"required bump: {LEVEL_NAMES[required]}")
    for level, reason in reasons:
        if level and app_files:
            print(f"  {LEVEL_NAMES[level]:<5} <- {reason}")

    expected = fmt(step(base, required)) if required else fmt(base)

    if actual is None:
        print(f"::error file={GRADLE_FILE}::versionName {fmt(head)} is not one semver step from main's {fmt(base)}. "
              f"Expected {expected}. Rebase onto main if it moved.")
        return 1
    if required == NONE and actual != NONE:
        print(f"::error file={GRADLE_FILE}::This PR changes nothing that ships in the app, "
              f"so versionName must stay {fmt(base)}.")
        return 1
    if actual < required:
        print(f"::error file={GRADLE_FILE}::This PR needs a {LEVEL_NAMES[required]} bump: "
              f"versionName {expected}, not {fmt(head)}.")
        return 1
    expected_code = base_code + (1 if actual else 0)
    if head_code != expected_code:
        why = "goes up by one with every new versionName" if actual else "only changes together with versionName"
        print(f"::error file={GRADLE_FILE}::versionCode {why}: expected {expected_code}, not {head_code}.")
        return 1
    if actual > required:
        print(f"::notice file={GRADLE_FILE}::Bumped {LEVEL_NAMES[actual]} where {LEVEL_NAMES[required]} "
              f"would do; fine when catching up on unbumped changes on main.")
    print(f"OK: {fmt(base)} ({base_code}) -> {fmt(head)} ({head_code}), {LEVEL_NAMES[actual]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
