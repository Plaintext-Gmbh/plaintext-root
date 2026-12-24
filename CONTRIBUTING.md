# Contributing to Plaintext Root

- **Bugs and ideas:** open an [issue](https://github.com/Plaintext-Gmbh/plaintext-root/issues), for a bug with the steps, what you expected and
  what happened.
- **Security problems:** no public issue, see [SECURITY.md](SECURITY.md).
- **Code:** fork, branch from `master`, `mvn clean install`, pull request against `master`. What CI does with it:
  [CI pipeline](docs/CI.md).

Build and start: [README](README.md#start-it-in-five-minutes). The tests need no database and no Docker, they start an embedded PostgreSQL.

## Commit messages

Nothing is generated from them, the content matters:

- **Subject:** one line, what changed. The maintainers write German; English is fine.
- **Body:** the *why*: the observation, the wrong assumption, the alternative you rejected.
- What a consumer can notice also goes under `[Unreleased]` in [CHANGELOG.md](CHANGELOG.md), in English. The release
  renames that block and writes its own commit; do not do either by hand.

## Tests

```bash
mvn clean test                  # unit tests + JaCoCo coverage
mvn clean verify                # additionally the integration tests (embedded PostgreSQL, no Docker)
mvn clean verify -DskipITs      # skip the integration tests
```

### Playwright UI tests

The `*PlaywrightIT` classes in `plaintext-root-webapp` drive the real application in a
headless Chromium. CI runs the ones listed in `.woodpecker/playwright.yml`; add a new
class there. To run them locally you
need the Chromium build that Playwright downloads into `~/.cache/ms-playwright`
— once per machine:

```bash
# 1. Install the internal SNAPSHOT modules so the classpath below resolves
mvn -B -q -DskipTests install

# 2. Let Playwright fetch its Chromium (CI uses an image that already contains it)
mvn -B -q dependency:build-classpath -Dmdep.outputFile=/tmp/cp.txt \
    -pl plaintext-root-webapp -am
java -cp "$(cat /tmp/cp.txt):plaintext-root-webapp/target/classes" \
    com.microsoft.playwright.CLI install --with-deps chromium

# 3. Run the UI tests (Failsafe boots the app on a random port itself)
mvn -pl plaintext-root-webapp failsafe:integration-test failsafe:verify \
    -Dit.test='SelfServicePlaywrightIT,RootPagesPlaywrightIT'
```

No separately started application is needed — the IT classes start Spring Boot
against the embedded PostgreSQL themselves.

## Reading the code

- **«Karte NNN»** or «card NNN» names a card on the internal board of the maintainers. You never need access to it; refer to GitHub issues
  (`#123`) yourself.
- Domain terms in the code are German (`Mandat`, `Rollenzuteilung`): [glossary](docs/GERMAN_TERMS.md).

## Code style

- Follow the code around you. Code, comments in new files and documentation are English, the wording of the UI is German.
- A failing ArchUnit test from `plaintext-root-archtests` points at a convention, it is no flake.
- Every JSF form carries the CSRF token (`CsrfFormInvariantTest`), see [menu and pages](docs/MENU_SYSTEM.md#a-jsf-page).
- Migrations: [Flyway migrations](docs/FLYWAY_MIGRATIONS.md).
- New Java files start with the license header. The license applies through [LICENSE](LICENSE) also where the header is missing:

```java
/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
```

## License

By contributing, you agree that your contributions will be licensed under the MPL 2.0 license.
