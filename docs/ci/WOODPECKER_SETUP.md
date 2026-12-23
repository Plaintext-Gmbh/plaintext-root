# Setting up Woodpecker CI for a repository

A runbook for wiring a repository of this family to the Woodpecker instance at
`ci.plaintext.ch`. Written to be executed by an AI agent working on the
repository, so it states what to *verify* after each step, not just what to
type — a CI pipeline that reports green without having run is worse than none.

## 1. What you are connecting to

A Woodpecker server at `https://ci.plaintext.ch` and agents with the Docker backend: every step is a container of its own.
The Maven cache is mounted into every step by the agent. How many workflows run at once is a setting of the agent.

The stack itself is defined in a private operations repository and must not be deployed by a Woodpecker pipeline: that would
replace the agent running it.

## 2. Files a repository needs

```
.ci-engine                 one word: github | woodpecker
.woodpecker/waechter.sh    guard, sourced first by every step
.woodpecker/build.yml      pull requests: compile + tests
.woodpecker/deploy.yml     push to master: release, publish, deploy
.woodpecker/<extra>.yml    optional: playwright.yml, sonar.yml, secret-scan.yml
```

Two constraints that are easy to get wrong:

- **`.woodpecker/` may contain files only, no subdirectories.** A folder there
  makes the server refuse the whole repository with
  `configFetcher: fallback did not find config: .woodpecker/lib is a folder not
  a file use Dir(..)` — and, because the pipeline never starts, GitHub shows no
  status at all. Shared shell code goes into a sibling directory such as
  `ci-lib/` (this is why plaintext-config and plaintext-dockercompose have one).
- **Every step sources the guard first**, as its first command:
  `- . .woodpecker/waechter.sh`. The guard reads `.ci-engine`; if it says
  `github`, the step exits 0 without doing anything. That is what makes the
  switch a commit you can revert, instead of a setting on the server.

## 3. Wiring a new repository

1. **Enable the repository** in the Woodpecker UI (`ci.plaintext.ch` → Add
   repository). Nothing in the repo has any effect before this.
2. **Grant trust only if the pipeline mounts volumes.** Without it such a pipeline fails at parse time with
   `Insufficient trust level to use volumes`. Trusted volumes are all-or-nothing: the pipeline of a pull request could then
   mount anything on the agent, the Docker socket included. plaintext-root does without; keep it that way for a public
   repository.
3. **Add the secrets** under the exact names the pipeline files reference (`from_secret:`). In a public repository remember
   that a pull request runs with *its own* version of the pipeline files: give such secrets the smallest scope that works.
4. **Create the crons** the pipelines filter on. `when: event: cron` matches by
   **name**, not by expression, so a pipeline waiting for `cron: nightly` never
   runs until a cron with exactly that name exists. In use: `nightly` and
   `wochenanalyse`. Crons can only be created in the UI or through the API —
   there is no file for them in the repository.
5. **Copy the pipeline files** from the closest sibling repository and adapt
   module names and targets. plaintext-root is the simplest that still releases (build, deploy, playwright, sonar).
6. **Flip `.ci-engine` to `woodpecker`** and, in the same pull request, delete
   or disable the GitHub workflow it replaces. Leaving both live means two
   engines deploying the same commit.
7. **Verify** — see section 5. Do not treat "the pull request is green" as
   proof: a pipeline that never started also shows no red mark.

## 4. Pitfalls, each one paid for

**`${...}` inside a YAML comment breaks the pipeline.** Woodpecker expands
variables before parsing and does not skip comments. A comment mentioning
`${plaintext-app.version}` produced `missing closing brace` in plaintext-guild
and the pipeline errored **without a single step and without a GitHub status**,
which reads exactly like "no CI configured". Escape as `$${...}` or, better,
write the property name in prose.

**A pipeline `error` produces no commit status.** `failure` (a step failed) is
reported to GitHub; `error` (the config could not be parsed) is not. If a
repository seems to have stopped building, look at the pipeline list in the UI
— the pull request will look clean.

**The Maven build cache outlives the run.** On a cache hit a module is "restored" as a jar only: there is no
`target/test-classes` (Failsafe then reports `No tests matching pattern ... were executed`), and files unpacked during
`prepare-package` are missing from `target/classes`. Any step that runs against `target/` after `mvn install` needs
`-Dmaven.build.cache.enabled=false` on both Maven invocations.

**The build cache also swallows the test *reports*.** A restored module has no fresh `target/surefire-reports` either.
plaintext-root switches the cache off in `build.yml` for that reason, see [CI pipeline](../CI.md#test-reports).

**A manual run starts EVERY workflow of the repository with `event: manual`, not the one you meant.** A restart also inherits
the variables of the original run. A release or deploy workflow must therefore have no manual trigger (card 1919), and an
expensive one should demand a variable (`analyse = voll` in `sonar.yml`).

**`[skip-ci]` with a hyphen means nothing to Woodpecker.** It honours the
GitHub spellings `[skip ci]` and `[ci skip]`. A release commit tagged
`[skip-ci]` still triggers a run — harmless here, but do not rely on it to
suppress one.

**Testcontainers needs a Docker socket the step does not have.** Mounting it means trusted volumes for the whole repository.
Prefer a service container or an embedded PostgreSQL, as plaintext-root does.

**Service containers start at the same time as the steps.** Woodpecker has no
`--health-cmd` gate, so a step that needs PostgreSQL must wait for it. The
established shape is a `for i in $(seq 1 60)` loop against `/dev/tcp/postgres/5432`
with a clear error message after 120 seconds — otherwise the run fails two
minutes later inside the tests and looks like a test problem.

## 5. Verifying the setup

Run these after wiring a repository. Each one fails loudly if the pipeline is
not actually doing its job.

```bash
# 1. Does the repository build at all? Open a pull request with a trivial change
#    and check that a Woodpecker status appears on the commit.
gh pr checks <nr> | grep woodpecker      # expect: ci/woodpecker/pr/<pipeline>

# 2. Did the steps run, or did the guard skip them?
#    The step log must contain the line from waechter.sh:
#    "CI-Motor: woodpecker — dieser Step ist zustaendig und laeuft."

# 3. Negative control: set .ci-engine to "github" on a scratch branch and push.
#    The pipeline must go green WITHOUT running the build — if it still builds,
#    the guard is not being sourced.
```

For a repository that releases, additionally: after the first merge to master,
check that the artifact really landed
(`curl -s -o /dev/null -w '%{http_code}' https://maven.plaintext.ch/releases/ch/plaintext/<artifact>/<version>/<artifact>-<version>.jar`
must be `200`) and that the deployed version endpoint reports the new number.

## 6. Reading logs

Woodpecker logs never reach GitHub; the commit status is only a link. Read them in the UI, or through the API with a personal
token. A single application build produces on the order of 15 000 log lines, so search for `<<< FAILURE`, `<<< ERROR`,
`Caused by` and `BUILD` rather than reading it whole.

## 7. Running a pipeline locally

Useful for checking pipeline mechanics before pushing:

```bash
brew install woodpecker-cli
DOCKER_HOST=unix:///var/run/docker.sock woodpecker-cli exec \
  --local --repo-path "$PWD" --repo-trusted-volumes \
  --pipeline-event pull_request --commit-branch master \
  --volumes "$HOME/.m2-woodpecker:/root/.m2" --timeout 3h \
  .woodpecker/build.yml
```

`--repo-trusted-volumes` is required as soon as the pipeline mounts anything;
without it the run stops at `Insufficient trust level to use volumes`. Copy your
`settings.xml` into the mounted cache directory, otherwise the private Maven
repository is unreachable.

What this proves and what it does not: it exercises the clone, the service
containers and the Maven steps. It does **not** work for Testcontainers-based
tests on macOS — the socket the container sees belongs to the Podman VM and the
step gets `AccessDenied` on `/var/run/docker.sock`, with or without the rootless
socket. Those tests can only be verified on the real agent.

## 8. Checklist

- [ ] Repository enabled in the Woodpecker UI
- [ ] Trusted → Volumes granted only if a step really needs a mount
- [ ] Secrets present under the exact names the pipeline references
- [ ] Crons created with the names the pipelines filter on
- [ ] `.woodpecker/` contains files only, no subdirectory
- [ ] Every step sources `.woodpecker/waechter.sh` as its first command
- [ ] No `${...}` inside YAML comments
- [ ] `.ci-engine` says `woodpecker`
- [ ] The GitHub workflow it replaces is deleted or disabled
- [ ] A pull request shows a Woodpecker status, and the log proves the steps ran
- [ ] Negative control done: `.ci-engine=github` skips the steps
