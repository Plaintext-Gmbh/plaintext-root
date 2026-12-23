# History: the plaintext-root-v2 line (card 1621)

> **Historical.** Between November and December 2026 root was developed in a repository named `plaintext-root-v2` with
> the groupId `ch.plaintext.v2`. Since root **3.144.0** (7 December 2026) the groupId is `ch.plaintext` again, and the
> repository is called `plaintext-root` (card 2787). Nothing here has to be followed today. Current coordinates and the
> release procedure: [CI pipeline](../CI.md) and [ADR 0006](../adr/0006-releases-und-konsumenten-pins.md).

What is still useful to know when reading old tags, artifacts or comments:

- **Coordinates.** From 3.0.0 to 3.143.x the artifacts were published as `ch.plaintext.v2`. A transitional directory
  `v2-uebergang/` (substitute parent and relocation POMs, card 2750) let modules that had not switched yet keep
  building; it was removed with card 2787. A reactor POM with `ch.plaintext.v2` is an error today: the CI step
  `koordinaten` and `scripts/release.sh` refuse it.
- **Java packages** stayed `ch.plaintext.…` throughout.
- **Tags** have had no prefix since 3.0.0. Tags of the form `v2-2.x` belong to the transitional period.
- **The jump to 3.0.0** marks the switch from the old repository, which is archived read-only.
- **Scripts** of the transitional period (`v2/sync.sh`, `v2/transformation.sh`, …) no longer exist.

The analysis from that time: [analyse.md](analyse.md).
