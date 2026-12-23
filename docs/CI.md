# CI pipeline

What runs when you open a pull request, what runs on `master`, and what is different in this repository than in the
applications built on it. The pipeline files are the source; this page explains the reasons.

> **Engine: Woodpecker** (`https://ci.plaintext.ch`). The file `.ci-engine` in the repository root holds one word and
> decides who is in charge. To wire up another repository, see [Setting up Woodpecker](ci/WOODPECKER_SETUP.md).

## The switch

```
.ci-engine        →  woodpecker
```

Every Woodpecker step sources `.woodpecker/waechter.sh` as its first command. The guard reads that file: on `github` it
exits 0 immediately, so the pipeline reports success without having done anything. Two consequences:

- Switching engines is a **commit**: you can see it in the log and revert it.
- A green pipeline alone is not proof that anything ran. When you care, look for the guard's line in the step log:
  `CI-Motor: woodpecker — dieser Step ist zustaendig und laeuft.`

A typo in `.ci-engine` fails the step on purpose. Neither engine releasing is the safe outcome; both releasing the same
commit is not.

Two GitHub Actions workflows remain, and neither builds or releases: `repo-lint.yaml` (Flyway version numbers across the
repositories of the family, on pull requests and daily) and `renovate.yml` (dependency updates, weekly).

## Pull requests

`.woodpecker/build.yml` runs on pull requests, manually and on the cron `nightly`:

| Step | What it does |
|---|---|
| `koordinaten` | syntax check of the release scripts; refuses the retired groupId `ch.plaintext.v2` |
| `purge-tests` | tests of the clean-up script for old releases |
| `flyway-dubletten` | duplicate or incompatible Flyway migrations, also against `master` |
| `build-und-test` | `mvn clean install -DskipITs`: all modules, unit tests, coverage gate, ArchUnit |
| `lader-probe`, `lader-probe-flyway` | starts the built shell with the module loader and one released module against an empty PostgreSQL, then checks that the module's migrations were applied |
| `coverage-uebersicht` | JaCoCo summary, also on failure |
| `testbericht` | Allure report, also on failure, see [Test reports](#test-reports) |

`plaintext-root-webapp` runs Surefire **twice**: the second execution, `kontext-ohne-abwaehlbare-module`, starts the context
without the [optional modules](OPTIONAL_MODULES.md).

`.woodpecker/playwright.yml` runs a fixed list of browser tests on pull requests and manually. They start the whole
application on a random port and drive it with Chromium. The list is the `-Dit.test=…` argument in that file; a new
`*PlaywrightIT` has to be added there or it never runs in CI. Integration tests without a browser do not run in CI.

Two gates are **armed here that consuming applications may switch off**:

- **JaCoCo**: `jacoco.halt-on-failure=true` at `jacoco.coverage.minimum=0.40`. A module below 40 % turns the build red. The
  remedy is tests or a documented, dated minimum for that module, never `0`.
- **The shared ArchUnit rules** from `plaintext-root-archtests`. This repository ships them and is its own first consumer.

## Master: every push is a release

plaintext-root is a framework, not a deployable application. Its artifacts are what counts: `plaintext-root-parent` is the
parent POM of the applications, and the Spring Boot version reaches them through it.

`.woodpecker/deploy.yml` runs on a push to `master` **only**. There is deliberately no manual trigger (card 1919). Its three
steps are `release`, `aufraeumen` (clean-up of old releases) and `vollstaendigkeit` (are all files of the release there?).
No container is deployed, and no server is accessed over SSH.

`scripts/release.sh` does the release, in this order:

1. Compute the version: highest tag plus one minor, or the version in the POM if its major is higher.
2. **Push the tag.** It has no prefix, e.g. `3.183.0`.
3. `mvn clean deploy` with unit tests. The release version itself is never committed.
4. If the deploy fails halfway: `scripts/release-nachliefern.sh --runden <version>` uploads what is missing, file by file.
5. Mirror to `plaintext-mvn`, copy for the module loader's file store if configured, GitHub release (all best effort).
6. Rename the `[Unreleased]` block in `CHANGELOG.md`, commit `Prepare next development iteration <version>-SNAPSHOT [skip ci]`.

The POM on `master` therefore carries the number that has **just been released**, with `-SNAPSHOT`.

Markers in the subject of a merge commit:

| Marker | Effect |
|---|---|
| `[skip ci]` | no run at all, hence no release |
| `[fast]` | release without tests |
| `[halbe-release-ok]` | skips the check whether earlier releases are complete |

### One release, several destinations

| Destination | Driven by |
|-------------|-----------|
| GitHub Packages (`maven.pkg.github.com/Plaintext-Gmbh/plaintext-mvn`) | `<distributionManagement>` |
| Reposilite (`maven.plaintext.ch/releases`) | profile `dual-publish-nas`, switched on by `.mvn/maven.config` (`-Droot.dual.publish=true`) and not by the pipeline, so that it holds for every build |
| `Plaintext-Gmbh/plaintext-mvn` (git-backed, readable without a login) | `mirror_to_plaintext_mvn()` in `build`, called by the release script |

> **`deployAtEnd` does not work here.** The deploy plugin has two executions. With `deployAtEnd` the second one hit a 409
> and left half a release behind (1.636.0). The order stays as it is.

### Half a release

A single hanging upload once left both repositories with about half of the modules (card 1563). Since then:

- The release step sets a request timeout of 5 minutes and explicit retries for the Maven resolver (`MAVEN_ARGS` in
  `deploy.yml`). Retries cover connection failures only, never a read timeout.
- `scripts/release-nachliefern.sh` probes each file, never touches an existing one, builds the modules the reactor did not
  reach and verifies both repositories. A 409 on a file the probe did not see is an error.
- `scripts/release-vollstaendig.sh` counts the files of a release in the repositories. It fails closed: whatever cannot be
  judged gives exit 3, never 0.

Self-tests with mock servers: `scripts/test-release-nachliefern.sh`, `scripts/test-release-vollstaendig.sh`.

### How the applications follow

root does not push into the applications. Each one raises its parent version in its own pipeline, builds as a check and merges the green pull request itself; background:
[ADR 0006](adr/0006-releases-und-konsumenten-pins.md). There is no `verify-dev` or `verify-prod` here because there is no
environment to verify.

## Tests need a database, but no Docker

There are no Testcontainers tests in this repository (card 451). `EmbeddedPg` (`plaintext-root-testsupport`,
`io.zonky.test:embedded-postgres`) starts a server of its own **only when `SPRING_DATASOURCE_URL` is absent**. In the
pipeline the variable points at the PostgreSQL service, and every test class gets its own database there. Locally you need
nothing.

## Test reports

Woodpecker has no artifact store and no report tab. The step `testbericht` therefore builds an **Allure** report from the
JUnit XML, without an adapter in the test code, and hands it to a separate report service. The URL is printed at the end of
the step log; reading it needs a login.

- **Trend.** Each run fetches the history of the previous report first, so the report shows how the numbers moved.
- **Clean-up** happens in the report service.
- **A missing upload is not silent.** Without the token the step says so and goes green; a failing upload turns it red,
  because an old report would otherwise look like the current run.

`build.yml` runs Maven with `-Dmaven.build.cache.enabled=false` (card 1864): with the cache, unchanged modules would show an
old result as the current one. `build.yml` and `playwright.yml` do not share a workspace, so the report covers the unit
tests.

## The weekly full analysis

`.woodpecker/sonar.yml` runs on the cron `wochenanalyse`:

```
SonarQube  →  OWASP dependency check (CVE)  →  SpotBugs  →  quality gate
```

The last step commits `quality/quality-gate.properties` back with `[skip ci]`. If a step fails, the maintainers are notified.

- **The CVE scan needs a persistent NVD data set.** Without one it downloads everything, runs into the timeout and writes no
  report. The step therefore aborts early if it has neither a data set nor an API key.
- **A manual run has to say it means it.** `.woodpecker/analyse-freigabe.sh` demands the variable `analyse = voll`; otherwise
  every step ends successfully having done nothing. The "Run pipeline" button starts *every* file with `event: manual`.
- **Crons have to be switched on.** A cron created through the API may be disabled although a next run is displayed. Read the
  `enabled` field back after creating one.

## When something is red

1. Open the pipeline from the commit status (`ci/woodpecker/pr/build`).
2. If there is **no status at all**, the configuration failed to parse: a Woodpecker `error` produces no GitHub status. Look at
   the pipeline list in the Woodpecker UI.
3. Logs do not reach GitHub; read them in the Woodpecker UI.

Common causes: a module below the JaCoCo minimum; an ArchUnit rule from `plaintext-root-archtests`; the second Surefire
execution failing where the first passed (a bean that only exists when an optional module is present); `${...}` inside a YAML
comment breaking the parse.
