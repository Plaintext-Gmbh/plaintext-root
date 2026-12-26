# CI pipeline

What runs on a pull request, what runs on `master`, and why. The files in `.woodpecker/` are the source. The engine is Woodpecker
(`https://ci.plaintext.ch`).

```mermaid
graph LR
    PR["pull request"] --> B["build.yml<br/>build, unit tests, rules,<br/>loader probe"]
    B --> P["playwright.yml<br/>browser tests"]
    PR --> Q["sonar-pr.yml<br/>Sonar findings, display only"]
    P --> M["merge to master"]
    M --> D["deploy.yml<br/>tag, artifacts, next snapshot"]
    W["weekly cron"] --> S["sonar.yml<br/>quality, CVE scan"]
```

## The switch

`.ci-engine` holds one word: `woodpecker`. Every step first sources `.woodpecker/waechter.sh`, which reads it; on `github` the step ends
successfully without doing anything. **A green pipeline alone is therefore no proof that something ran.** Look for the line
`CI-Motor: woodpecker — dieser Step ist zustaendig und laeuft.` in the log. A typo in the file fails the step on purpose: no
engine releasing is safe, two engines releasing the same commit is not.

Two GitHub Actions workflows remain, and neither builds or releases: `repo-lint.yaml` (Flyway version numbers across the
repositories of the family, on pull requests and daily) and `renovate.yml` (dependency updates, weekly).

## Pull requests

`.woodpecker/build.yml` runs on pull requests, manually and on the cron `nightly`:

| Step | What it does |
|---|---|
| `koordinaten` | syntax check of the release scripts; refuses the retired groupId `ch.plaintext.v2` |
| `purge-tests` | tests of the clean-up script for old releases |
| `flyway-dubletten` | duplicate or incompatible Flyway migrations, also against `master` |
| `build-und-test` | `mvn clean install -DskipITs`: all modules, unit tests, coverage gate, ArchUnit. Then every `*IT` of `plaintext-root-webapp` without a browser, chosen by pattern |
| `lader-probe`, `lader-probe-flyway` | starts the built shell with the module loader and one released module against an empty PostgreSQL, then checks that the module's migrations were applied |
| `coverage-uebersicht` | JaCoCo summary, also on failure |
| `testbericht` | Allure report, also on failure, see [Test reports](#test-reports) |
| `nacht-meldung` | only when the nightly run is red: Pushover message |

`plaintext-root-webapp` runs Surefire **twice**: the second execution, `kontext-ohne-abwaehlbare-module`, starts the context
without the [optional modules](OPTIONAL_MODULES.md).

`.woodpecker/playwright.yml` runs a fixed list of browser tests on pull requests and manually. They start the whole
application on a random port and drive it with Chromium. The list is `KLASSEN` in that file; a new
`*PlaywrightIT` has to be added there or it never runs in CI. On the cron `nightly` the file runs `DialogeOeffnenPlaywrightIT` instead,
which takes eight minutes. If that run is red, a Pushover message goes out as well.

`.woodpecker/quality-gate.yml` runs on the cron `nightly` only and is red while the last weekly analysis reports a violated gate or is too old.
It stands alone, so that a red gate does not stop the build and the browser test of that night. It sends no message.

`.woodpecker/sonar-pr.yml` runs when a pull request changes a `.java` or `.xml` file. It scans the project into a throwaway SonarQube and lists
the findings on the changed lines, with file and line, in the log of the step `befunde`. It is **display only and always green**, also when the
scan fails or hits its time limit. It only runs on the Mac: while that runner is busy or off the check stays pending, and a merge does not
have to wait for it. Never make it a required check. It does not cover coverage, duplicates, hotspots and findings on unchanged lines; those show up in the
weekly analysis. Its SonarQube image has to be the version of the permanent server, otherwise the rules differ.

Two gates are **armed here that consuming applications may switch off**:

- **JaCoCo**: `jacoco.halt-on-failure=true` at `jacoco.coverage.minimum=0.40`. A module below 40 % turns the build red. The
  remedy is tests or a documented, dated minimum for that module, never `0`.
- **The shared ArchUnit rules** from `plaintext-root-archtests`. This repository ships them and is its own first consumer.

## Master: every push is a release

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

A hanging upload can leave half of the modules in the repositories. `scripts/release-nachliefern.sh` uploads what is missing and never touches
an existing file. `scripts/release-vollstaendig.sh` counts the files of a release; what cannot be judged gives exit 3, never 0. A 409 on
a file the check did not see is an error. Retries cover connection failures only, never a read timeout. Both have
self-tests: `scripts/test-release-*.sh`.

### How the applications follow

Each application raises its parent version in its own pipeline, builds as a check and merges the green pull request itself:
[ADR 0006](adr/0006-releases-und-konsumenten-pins.md).

## Tests need a database, but no Docker

`EmbeddedPg` (`plaintext-root-testsupport`) starts a server of its own **only when `SPRING_DATASOURCE_URL` is absent**. In the pipeline the
variable points at the PostgreSQL service, and every test class gets its own database there. Locally you need nothing.

## Test reports

The step `testbericht` builds an Allure report from the unit tests and uploads it. The URL is at the end of the step log; reading it needs a
login. Without the upload token the step says so and stays green; a failing upload turns it red, because an old report would look like the
current run. The Maven build cache is switched off in `build.yml`, because unchanged modules
would otherwise show an old result as the current one.

## The weekly full analysis

`.woodpecker/sonar.yml` runs on the cron `wochenanalyse`: SonarQube, OWASP dependency check, SpotBugs, quality gate. The result is committed as
`quality/quality-gate.properties` with `[skip ci]`.

- **The CVE scan needs a persistent NVD data set** or an API key; without both it aborts early.
- **Crons have to be switched on.** A cron created through the API may be disabled although a next run is displayed. Read `enabled` back.
- **A manual run needs the variable `analyse = voll`**, because «Run pipeline» starts every file.

## When something is red

1. Open the pipeline from the commit status (`ci/woodpecker/pr/build`).
2. If there is **no status at all**, the configuration failed to parse: a Woodpecker `error` produces no GitHub status. Look at
   the pipeline list in the Woodpecker UI.
3. Logs do not reach GitHub; read them in the Woodpecker UI.

Common causes: a module below the JaCoCo minimum; an ArchUnit rule from `plaintext-root-archtests`; the second Surefire
execution failing where the first passed (a bean that only exists when an optional module is present); `${...}` inside a YAML
comment breaking the parse.
