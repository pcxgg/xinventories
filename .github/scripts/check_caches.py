#!/usr/bin/env python3
"""Checks that no cache a fork's pull request can restore ever holds the private test kit, and
that the repo.pcx.sh read token stays out of logs.

Any workflow run, a fork's pull request included, can restore a cache entry written on the
default branch (and on the branch a pull request targets), and a fork's pull request runs the
fork's own workflow file, so it can ask for any key. A key namespace protects nothing: what must
hold is that no job that has the kit writes a cache that could contain it. The kit (the pcxgg
plugwright fork and the pcxgg MockBukkit fork) comes from repo.pcx.sh/private with the read token
in the secret PCX_REPO_TOKEN: into ~/.gradle/caches/modules-2 (io.github.drownek*,
org.mockbukkit.mockbukkit), and the e2e runner's tarball into src/test/e2e/.kit, node_modules and
~/.npm. So, in every workflow here and in every action under .github/actions:

- no cache step ever caches the Gradle user home, the whole of ~/.m2, the kit's groups
  (io/github/drownek, plugwright), node_modules, the npm cache or src/test/e2e/.kit, and no
  artifact upload carries one of them;
- a job that has the token (a step passes secrets.PCX_REPO_TOKEN) restores caches with
  actions/cache/restore and saves only with an actions/cache/save step whose `if` requires that
  the kit is absent; the combined actions/cache (which saves in its post step whatever happened)
  is refused; CodeQL's dependency caching is off; actions/setup-node does not cache;
- such a job decides whether it has the token before setup-gradle runs (a step with id `kit` whose
  output `kit` is 'true' or 'false'), its setup-gradle step is read-only whenever that output is
  'true' (cache-read-only names steps.kit.outputs.kit == 'true') or has the cache disabled, so
  ~/.gradle is never saved by it; and it runs the cache-guard action, which lists what the job's
  caches save and fails the job if one would hold the kit;
- the mockbukkit-from-source action (MockBukkit from its public source, saved in a cache) runs only
  when steps.kit.outputs.kit != 'true';
- the token is given only as a step's environment variable to a `run` step (never to an action's
  inputs, never job- or workflow-wide), no `run` script interpolates a secret, and a step with the
  token never runs `set -x` or Gradle with --info, --debug or --scan;
- a step that starts a server (runServer, runPaper, runFolia, runVelocity, plugwrightTest*, e2e*,
  java -jar) never has the token in its environment, and in a job that publishes anything
  (actions/upload-artifact, upload-pages-artifact, or a GitHub release with
  softprops/action-gh-release) no step with the token runs tests (test, check, build,
  jacocoTestReport): their reports and logs are public, and GitHub masks no secret in an artifact
  or a release asset. Such a job resolves its dependencies with the token (resolveDependencies) and
  runs the rest in steps without it;
- the old deploy key (PLUGWRIGHT_KIT_KEY) and the bootstrap-forks action are not used any more.

It prints, per job, what each saving step would save. Run it from anywhere:
python3 .github/scripts/check_caches.py. --self-test first checks that it refuses the patterns it
exists to refuse.
"""
import pathlib
import sys

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]
FORBIDDEN_CACHE_PATHS = ("drownek", "plugwright", "pcx-forks", ".gradle", "runner_temp", "node_modules",
                         ".npm", "_cacache", ".kit", "src/test/e2e")
FORBIDDEN_ARTIFACT_PATHS = ("drownek", "plugwright", ".gradle", ".m2", "node_modules", ".npm", "_cacache",
                            ".kit", "src/test/e2e")
KIT_READ_ONLY = "steps.kit.outputs.kit == 'true'"
KIT_ABSENT = ("steps.kit.outputs.kit != 'true'",)
GUARD = "./.github/actions/cache-guard"
MOCKBUKKIT = "./.github/actions/mockbukkit-from-source"
TOKEN = "secrets.PCX_REPO_TOKEN"
LOUD_GRADLE = ("--info", "--debug", "--scan", " -i ", " -d ", "set -x", "set -o xtrace", "bash -x")
# Steps that make something of the job public: artifacts, a Pages site, a release and its assets.
UPLOADS = ("actions/upload-artifact", "actions/upload-pages-artifact", "softprops/action-gh-release")
# Task name prefixes that start a server (plugwrightCompileTests only compiles the specs).
SERVER_TASKS = ("runServer", "runPaper", "runFolia", "runVelocity", "runWaterfall", "plugwrightTest", "e2e")
TEST_TASKS = ("test", "check", "build", "jacocoTestReport")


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


def artifact_problems(where, steps):
    problems = []
    for step in steps:
        if not uses(step, "actions/upload-artifact"):
            continue
        for path in cache_paths(step):
            if any(word in path.lower() for word in FORBIDDEN_ARTIFACT_PATHS):
                problems.append(f"{where}: step '{step.get('name')}' uploads {path}, which can hold the private "
                                f"test kit")
    return problems


def token_problems(where, job, steps):
    """The token only in a run step's env, no secret in a script, nothing that logs loudly."""
    problems = []
    if TOKEN in str(job.get("env", "")):
        problems.append(f"{where}: the token is in the job's env, so every step and action gets it")
    for step in steps:
        name = step.get("name") or step.get("id") or step.get("uses")
        if TOKEN in str(step.get("with", "")):
            problems.append(f"{where}: step '{name}' passes the token to an action's inputs")
        run = str(step.get("run", ""))
        if "secrets." in run:
            problems.append(f"{where}: step '{name}' interpolates a secret into its script (use env)")
        if TOKEN in str(step.get("env", "")):
            if "uses" in step:
                problems.append(f"{where}: step '{name}' gives the token to an action")
            padded = f" {run} ".replace("\n", " ")
            for loud in LOUD_GRADLE:
                if loud in padded:
                    problems.append(f"{where}: step '{name}' has the token and runs '{loud.strip()}', which can "
                                    f"log it or the requests made with it")
    return problems


def gradle_tasks(run):
    """The Gradle tasks a run script names (the last part of a project path), without -x exclusions."""
    tasks = []
    for line in run.replace("\\\n", " ").splitlines():
        words = line.split()
        for i, word in enumerate(words):
            if not word.endswith("gradlew"):
                continue
            skip = False
            for arg in words[i + 1:]:
                if arg in ("|", "||", "&&", ";", ">", "2>&1"):
                    break
                if skip:
                    skip = False
                elif arg in ("-x", "--exclude-task"):
                    skip = True
                elif not arg.startswith("-"):
                    tasks.append(arg.split(":")[-1])
    return tasks


def public_output_problems(where, steps):
    """No server and, in a job that publishes (artifacts, Pages, a release), no test run in a step
    that has the token."""
    problems = []
    uploads = any(uses(s, action) for s in steps for action in UPLOADS)
    for step in steps:
        if TOKEN not in str(step.get("env", "")):
            continue
        run = str(step.get("run", ""))
        name = step.get("name") or step.get("id") or (run.strip().splitlines() or [""])[0]
        tasks = gradle_tasks(run)
        if any(t.startswith(server) for t in tasks for server in SERVER_TASKS) or "java -jar" in run:
            problems.append(f"{where}: step '{name}' starts a server with the token in its environment (the "
                            f"server and its log get it): resolve dependencies with the token, start the "
                            f"server in a step without it")
        elif uploads and any(t in TEST_TASKS for t in tasks):
            problems.append(f"{where}: step '{name}' runs tests with the token in its environment in a job that "
                            f"publishes artifacts or a release (public, unmasked): resolve dependencies with "
                            f"the token (resolveDependencies), run the tests in a step without it")
    return problems


def job_problems(where, job, report):
    steps = job.get("steps") or []
    has_key = TOKEN in str(job)
    problems = cache_problems(where, steps, has_key, report)
    problems += artifact_problems(where, steps)
    problems += token_problems(where, job, steps)
    problems += public_output_problems(where, steps)
    for step in steps:
        if str(step.get("uses", "")) == MOCKBUKKIT and "steps.kit.outputs.kit != 'true'" not in str(step.get("if", "")):
            problems.append(f"{where}: {MOCKBUKKIT} runs without if: steps.kit.outputs.kit != 'true'")
        if has_key and uses(step, "actions/setup-node") and (step.get("with") or {}).get("cache"):
            problems.append(f"{where}: setup-node caches the npm cache, which holds the private e2e runner")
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
        text = path.read_text()
        doc = yaml.safe_load(text)
        rel = path.relative_to(ROOT) if path.is_relative_to(ROOT) else path
        if "PLUGWRIGHT_KIT_KEY" in text or "bootstrap-forks" in text:
            problems.append(f"{rel}: names the old deploy key or bootstrap-forks (the kit comes from repo.pcx.sh)")
        if TOKEN in str(doc.get("env", "")):
            problems.append(f"{rel}: the token is in the workflow's env, so every job gets it")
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
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
        run: echo
"""
KIT_JOB_TAIL = """
      - run: ./gradlew build
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && secrets.PCX_REPO_TOKEN || '' }}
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
SAFE_KIT_JOB = KIT_JOB_HEAD + READ_ONLY_GRADLE + KIT_JOB_TAIL + GUARD_STEP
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
    "cached node_modules of the e2e workspace": SAFE_KIT_JOB + """
      - uses: actions/cache/restore@x
        with:
          path: src/test/e2e/node_modules
          key: k
""",
    "cached npm cache": """
runs:
  using: composite
  steps:
    - uses: actions/cache/save@x
      with:
        path: ~/.npm
        key: k
""",
    "cached runner tarball": SAFE_KIT_JOB + """
      - uses: actions/cache/restore@x
        with:
          path: src/test/e2e/.kit
          key: k
""",
    "setup-node caching npm in a kit job": SAFE_KIT_JOB + """
      - uses: actions/setup-node@x
        with:
          cache: npm
""",
    "uploaded node_modules": SAFE_KIT_JOB + """
      - uses: actions/upload-artifact@x
        with:
          path: src/test/e2e/node_modules
""",
    "save while the kit may be there": SAFE_KIT_JOB + """
      - uses: actions/cache/save@x
        if: always()
        with:
          path: build/cache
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
    "combined cache in a kit job": SAFE_KIT_JOB + """
      - uses: actions/cache@x
        with:
          path: build/cache
          key: k
""",
    "MockBukkit from source in a job with the token": SAFE_KIT_JOB + """
      - uses: ./.github/actions/mockbukkit-from-source
""",
    "Gradle with --info and the token": SAFE_KIT_JOB + """
      - run: ./gradlew test --info
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
""",
    "set -x with the token": SAFE_KIT_JOB + """
      - run: |
          set -x
          ./gradlew test
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
""",
    "a secret interpolated into a script": SAFE_KIT_JOB + """
      - run: curl -u "ci:${{ secrets.PCX_REPO_TOKEN }}" https://repo.pcx.sh/private/x
""",
    "the token given to an action": SAFE_KIT_JOB + """
      - uses: some/action@x
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
""",
    "the token in an action's inputs": SAFE_KIT_JOB + """
      - uses: some/action@x
        with:
          token: ${{ secrets.PCX_REPO_TOKEN }}
""",
    "the token job-wide": """
jobs:
  build:
    env:
      PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
    steps:
      - run: echo
""",
    "a server started with the token": SAFE_KIT_JOB + """
      - run: timeout 60s ./gradlew runServer --no-daemon 2>&1 | tee server.log || true
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && secrets.PCX_REPO_TOKEN || '' }}
""",
    "the plugwright suite run with the token": SAFE_KIT_JOB + """
      - run: ./gradlew :plugwrightTest
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
""",
    "a jar started with the token": SAFE_KIT_JOB + """
      - run: java -jar paper.jar --nogui
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
""",
    "tests with the token in a job that uploads their reports": SAFE_KIT_JOB + """
      - run: ./gradlew test jacocoTestReport
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && secrets.PCX_REPO_TOKEN || '' }}
      - uses: actions/upload-artifact@x
        with:
          path: build/reports/tests/
""",
    "build (and so test) with the token in a job that uploads": KIT_JOB_HEAD + READ_ONLY_GRADLE + """
      - run: |
          ./gradlew --no-daemon \\
            build -x detekt
        env:
          PCX_REPO_TOKEN: ${{ secrets.PCX_REPO_TOKEN }}
      - uses: actions/upload-artifact@x
        with:
          path: build/reports/
""" + GUARD_STEP,
    "build (and so test) with the token in a job that creates a release": KIT_JOB_HEAD + READ_ONLY_GRADLE + """
      - run: ./gradlew build -x detekt
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && secrets.PCX_REPO_TOKEN || '' }}
      - uses: softprops/action-gh-release@x
        with:
          files: build/libs/x.jar
""" + GUARD_STEP,
    "the old deploy key": SAFE_KIT_JOB + """
      - uses: ./.github/actions/bootstrap-forks
        with:
          plugwright-kit-key: ${{ secrets.PLUGWRIGHT_KIT_KEY }}
""",
}
SAFE = {
    "read-only kit job": SAFE_KIT_JOB,
    "the token only to resolve; tests, server and uploads without it": KIT_JOB_HEAD + READ_ONLY_GRADLE + """
      - run: ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process resolveDependencies
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && secrets.PCX_REPO_TOKEN || '' }}
      - run: ./gradlew --offline test
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && 'offline' || '' }}
      - run: timeout 60s ./gradlew runServer | tee server.log
      - uses: actions/upload-artifact@x
        with:
          path: |
            build/reports/tests/
            server.log
""" + GUARD_STEP,
    "a build with the token in a job that publishes nothing": SAFE_KIT_JOB,
    "a release job: the token only to resolve, the build and the release without it": KIT_JOB_HEAD + READ_ONLY_GRADLE + """
      - run: ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process resolveDependencies
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && secrets.PCX_REPO_TOKEN || '' }}
      - run: ./gradlew --offline build -x detekt
        env:
          PCX_REPO_TOKEN: ${{ steps.kit.outputs.kit == 'true' && 'offline' || '' }}
      - uses: softprops/action-gh-release@x
        with:
          files: build/libs/x.jar
""" + GUARD_STEP,
    "a kit job that saves only without the kit": SAFE_KIT_JOB + """
      - uses: actions/cache/restore@x
        with:
          path: build/cache
          key: k
      - uses: actions/cache/save@x
        if: steps.kit.outputs.kit != 'true'
        with:
          path: build/cache
          key: k
""",
    "MockBukkit from source only without the token": SAFE_KIT_JOB + """
      - uses: ./.github/actions/mockbukkit-from-source
        if: steps.kit.outputs.kit != 'true'
""",
    "the MockBukkit cache of the action": """
runs:
  using: composite
  steps:
    - uses: actions/cache/restore@x
      with:
        path: ~/.m2/repository/org/mockbukkit
        key: k
    - uses: actions/cache/save@x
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
