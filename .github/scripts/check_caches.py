#!/usr/bin/env python3
"""Checks that no cache a fork's pull request can restore ever holds the private test kit.

Any workflow run, a fork's pull request included, can restore a cache entry written on the
default branch (and on the branch a pull request targets), and a fork's pull request runs the
fork's own workflow file, so it can ask for any key. A key namespace protects nothing: what must
hold is that no job that has the kit writes a cache that could contain it. So, in every workflow
here and in every action under .github/actions:

- no cache step ever caches the kit's mavenLocal publication (io/github/drownek), its checkout
  ($RUNNER_TEMP/pcx-forks), the Gradle user home or the whole of ~/.m2;
- where the kit can be present (a job that passes PLUGWRIGHT_KIT_KEY to bootstrap-forks, or the
  bootstrap-forks action itself), a cache is restored with actions/cache/restore and saved only by
  an actions/cache/save step whose `if` requires that the kit is absent; the combined
  actions/cache (which saves in its post step whatever happened) is refused;
- CodeQL's dependency caching is off in such a job;
- such a job decides whether it has the kit before setup-gradle runs (a step with id `kit` whose
  output `kit` is 'true' or 'false'), its setup-gradle step is read-only whenever that output is
  'true' (cache-read-only names steps.kit.outputs.kit == 'true') or has the cache disabled, so
  ~/.gradle, which then holds the kit's instrumented plugin jars, is never saved by it; and it
  runs the cache-guard action, which lists what the job's caches save and fails the job if one
  would hold the kit.

It prints, per job, what each saving step would save. Run it from anywhere:
python3 .github/scripts/check_caches.py. --self-test first checks that it refuses the patterns it
exists to refuse.
"""
import pathlib
import sys

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
FORBIDDEN_CACHE_PATHS = ("drownek", "plugwright", "pcx-forks", ".gradle", "runner_temp")
KIT_READ_ONLY = "steps.kit.outputs.kit == 'true'"
# The bootstrap-forks action's own kit step answers `available`; a workflow job's answers `kit`.
KIT_ABSENT = ("steps.kit.outputs.available != 'true'", "steps.kit.outputs.kit != 'true'")
GUARD = "./.github/actions/cache-guard"


def uses(step, action):
    return str(step.get("uses", "")).split("@")[0] == action


def cache_paths(step):
    return [p.strip() for p in str((step.get("with") or {}).get("path", "")).splitlines() if p.strip()]


def cache_problems(where, steps, kit_possible, report):
    problems = []
    for step in steps:
        combined = uses(step, "actions/cache")
        saving = combined or uses(step, "actions/cache/save")
        if not (saving or uses(step, "actions/cache/restore")):
            continue
        name = step.get("name")
        for path in cache_paths(step):
            low = path.lower()
            if any(word in low for word in FORBIDDEN_CACHE_PATHS) or low.rstrip("/") in ("~/.m2", "~/.m2/repository"):
                problems.append(f"{where}: step '{name}' caches {path}, which can hold the private test kit")
        if not saving:
            continue
        condition = str(step.get("if", ""))
        if kit_possible and combined:
            problems.append(f"{where}: step '{name}' uses actions/cache, which saves even in a job with the "
                            f"test kit: restore with actions/cache/restore, save with actions/cache/save")
        elif kit_possible and not any(absent in condition for absent in KIT_ABSENT):
            problems.append(f"{where}: step '{name}' saves a cache without requiring that the test kit is "
                            f"absent (its if must name {' or '.join(KIT_ABSENT)})")
        report.append(f"{where}: '{name}' saves {', '.join(cache_paths(step))}"
                      + (f" only if {condition}" if condition else ""))
    return problems


def job_problems(where, job, report):
    steps = job.get("steps") or []
    bootstrap = [i for i, s in enumerate(steps) if str(s.get("uses", "")).endswith("/bootstrap-forks")]
    has_key = any("PLUGWRIGHT_KIT_KEY" in str((steps[i].get("with") or {}).get("plugwright-kit-key", ""))
                  for i in bootstrap)
    problems = cache_problems(where, steps, has_key, report)
    gradle = [i for i, s in enumerate(steps) if uses(s, "gradle/actions/setup-gradle")]
    for i in gradle:
        options = steps[i].get("with") or {}
        if str(options.get("cache-disabled", "")).lower() == "true":
            report.append(f"{where}: setup-gradle saves nothing (cache disabled)")
        else:
            read_only = str(options.get("cache-read-only", "")) or "false"
            report.append(f"{where}: setup-gradle saves ~/.gradle unless {read_only}")
    if not has_key:
        return problems
    kit = [i for i, s in enumerate(steps) if s.get("id") == "kit"]
    if not kit:
        problems.append(f"{where}: no step with id 'kit' decides whether the job has the test kit")
    for step in steps:
        if uses(step, "github/codeql-action/init") and \
                str((step.get("with") or {}).get("dependency-caching", "")).lower() not in ("false", "none"):
            problems.append(f"{where}: CodeQL's dependency caching could save ~/.gradle and ~/.m2 with the "
                            f"test kit in them (set dependency-caching: false)")
    for i in gradle:
        options = steps[i].get("with") or {}
        if str(options.get("cache-disabled", "")).lower() == "true":
            continue
        if KIT_READ_ONLY not in str(options.get("cache-read-only", "")):
            problems.append(f"{where}: setup-gradle may save ~/.gradle with the test kit in it "
                            f"(cache-read-only must name {KIT_READ_ONLY})")
        if str(options.get("cache-write-only", "")).lower() not in ("", "false"):
            problems.append(f"{where}: setup-gradle is write-only")
        if kit and i < kit[0]:
            problems.append(f"{where}: setup-gradle runs before the step that decides whether the job has the kit")
    if gradle:
        guard = [i for i, s in enumerate(steps) if str(s.get("uses", "")) == GUARD]
        if not guard or guard[-1] < max(gradle) or "always()" not in str(steps[guard[-1]].get("if", "")):
            problems.append(f"{where}: no {GUARD} step with if: always() after setup-gradle")
    return problems


def check(files, report=None):
    report = [] if report is None else report
    problems = []
    for path in files:
        doc = yaml.safe_load(path.read_text())
        rel = path.relative_to(ROOT) if path.is_relative_to(ROOT) else path
        if "runs" in doc:
            steps = doc["runs"].get("steps") or []
            kit_possible = any(s.get("id") == "kit" for s in steps)
            problems += cache_problems(str(rel), steps, kit_possible, report)
        for name, job in (doc.get("jobs") or {}).items():
            problems += job_problems(f"{rel} job {name}", job, report)
    return problems


KIT_JOB_HEAD = """
jobs:
  build:
    steps:
      - id: kit
        run: echo
"""
KIT_JOB_TAIL = """
      - uses: ./.github/actions/bootstrap-forks
        with:
          plugwright-kit-key: ${{ secrets.PLUGWRIGHT_KIT_KEY }}
"""
READ_ONLY_GRADLE = """
      - uses: gradle/actions/setup-gradle@x
        with:
          cache-read-only: ${{ steps.kit.outputs.kit == 'true' }}
"""
GUARD_STEP = """
      - uses: ./.github/actions/cache-guard
        if: always()
"""
LEAKY = {
    "cached kit": """
runs:
  using: composite
  steps:
    - uses: actions/cache@x
      with:
        path: ~/.m2/repository/io/github/drownek
        key: k
""",
    "cached Gradle home": """
runs:
  using: composite
  steps:
    - uses: actions/cache/save@x
      with:
        path: ~/.gradle/caches
        key: k
""",
    "combined cache in the action that holds the kit": """
runs:
  using: composite
  steps:
    - id: kit
      run: echo
    - uses: actions/cache@x
      with:
        path: ~/.m2/repository/org/mockbukkit
        key: k
""",
    "save while the kit may be there": """
runs:
  using: composite
  steps:
    - id: kit
      run: echo
    - uses: actions/cache/save@x
      if: inputs.mockbukkit-ref != ''
      with:
        path: ~/.m2/repository/org/mockbukkit
        key: k
""",
    "writable gradle home": KIT_JOB_HEAD + """
      - uses: gradle/actions/setup-gradle@x
""" + KIT_JOB_TAIL + GUARD_STEP,
    "kit decided too late": """
jobs:
  build:
    steps:
""" + READ_ONLY_GRADLE + """
      - id: kit
        run: echo
""" + KIT_JOB_TAIL + GUARD_STEP,
    "no guard": KIT_JOB_HEAD + READ_ONLY_GRADLE + KIT_JOB_TAIL,
    "CodeQL dependency caching in a kit job": KIT_JOB_HEAD + KIT_JOB_TAIL + """
      - uses: github/codeql-action/init@x
        with:
          languages: java-kotlin
""",
    "combined cache in a kit job": KIT_JOB_HEAD + READ_ONLY_GRADLE + KIT_JOB_TAIL + """
      - uses: actions/cache@x
        with:
          path: build/cache
          key: k
""" + GUARD_STEP,
}
SAFE = {
    "read-only kit job": KIT_JOB_HEAD + READ_ONLY_GRADLE + KIT_JOB_TAIL + GUARD_STEP,
    "save without the kit": """
runs:
  using: composite
  steps:
    - id: kit
      run: echo
    - uses: actions/cache/restore@x
      with:
        path: ~/.m2/repository/org/mockbukkit
        key: k
    - uses: actions/cache/save@x
      if: steps.kit.outputs.available != 'true'
      with:
        path: ~/.m2/repository/org/mockbukkit
        key: k
""",
}


def self_test():
    import tempfile
    failed = False
    with tempfile.TemporaryDirectory() as tmp:
        path = pathlib.Path(tmp, "w.yml")
        for name, text in LEAKY.items():
            path.write_text(text)
            if not check([path]):
                print(f"self-test: '{name}' was not refused")
                failed = True
        for name, text in SAFE.items():
            path.write_text(text)
            problems = check([path])
            if problems:
                print(f"self-test: '{name}' was refused: {problems}")
                failed = True
    return failed


def main():
    if "--self-test" in sys.argv:
        if self_test():
            sys.exit(1)
        print(f"self-test: {len(LEAKY)} leaky patterns refused, {len(SAFE)} safe ones accepted")
    files = sorted((ROOT / ".github/workflows").glob("*.y*ml")) + sorted((ROOT / ".github/actions").glob("*/action.y*ml"))
    report = []
    problems = check(files, report)
    print("What each saving step would save:")
    for line in report:
        print(f"  {line}")
    for problem in problems:
        print(f"::error::{problem}")
    if problems:
        sys.exit(1)
    print(f"caches: no cache of {len(files)} workflow and action files can hold the test kit")


if __name__ == "__main__":
    main()
