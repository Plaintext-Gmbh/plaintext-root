# History: analysis of plaintext-root as the basis for v2 (card 1563)

> **Historical, as of 22 October 2026** (root 1.789.0). The findings describe the reactor, the pipelines and the loader
> of that day and are kept only as the reasoning behind the [v2 line](README.md). Today's state is in
> [ARCHITECTURE.md](../ARCHITECTURE.md), [MODULE_REFERENCE.md](../MODULE_REFERENCE.md) and [CI.md](../CI.md).

## 1. Reactor

32 modules plus the parent. All Maven coordinates with `ch.plaintext` in the 33 POMs pointed at artifacts of the reactor
itself; `META-INF/spring/*.imports`, `spring.factories`, `application.yml` and `faces-config.xml` contain class names and
packages, not coordinates.

Consequence: the groupId could be renamed mechanically (33 files, 189 lines) while the Java packages stayed the same, and
a module jar built elsewhere still fitted into the shell.

Measured merge behaviour: a release changes the `<version>` line in every POM. It sits two lines below the renamed
`<groupId>` line, and `git merge` resolved that cleanly. A version change of v2's own would have collided in all 33 POMs,
so v2 committed no versions while it was still being synchronised.

## 2. Pipelines

The release of that time committed the version, tagged, deployed, staged the jar on a server over SSH and committed the
next snapshot. For v2 the version commits, the tag without a prefix and the staging were unusable. That is why
`scripts/release.sh` exists: it pushes the tag first, never commits the release version and touches no server.

The weekly analysis (SonarQube, OWASP, SpotBugs, quality gate) and the browser smoke tests were taken over unchanged.

## 3. Loader (`plaintext-root-lader`)

The loader already had the checks v2 needed, with positive and negative unit tests (`ModulPruefungTest`): it rejects jars
that bring an `application*.yml`/`.properties` or `bootstrap*`, and classes that exist twice or are already in the shell.
v2 added the same cases as a run against the real executable jar (`scripts/lader-probe.sh`).

A module must be built against at least the root version in the manifest attribute `Plaintext-Root-Kompatibel-Ab`
(1.767.0); otherwise the loader refuses it. The probe therefore uses the latest release of a module and derives `root-min`
from the jar's parent chain.

## 4. Version basis

The shared release function only recognises tags of the form `x.y.z`. Prefixed tags were invisible to it, which was
intended as long as both lines existed.
