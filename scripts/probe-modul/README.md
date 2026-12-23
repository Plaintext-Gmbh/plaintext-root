# Synthetic probe module for `scripts/lader-probe.sh` (card 1563)

Without access to the Maven repository there is no released module jar to test the loader with. This directory builds a
small module jar that exercises the same mechanisms:

- `ch/plaintext/probe1563/ProbeMcpTools.java` — a `@Component` with one `@McpTool` (`probe_1563_echo`), found by the
  shell's component scan of `ch.plaintext` and by the MCP scanner (`Registered tools` +1).
- `db/migration/V1800000000__probe_1563.sql` — a Flyway migration that only this module brings along.

Build it (JDK 25, the jars from `~/.m2` after an `mvn install`):

```
scripts/probe-modul/bauen.sh            # writes target/probe-modul-1.0.0.jar
```

Run the probe locally (empty database `plaintext_probe` on 127.0.0.1:5432, user plaintext/plaintext):

```
DB_URL=jdbc:postgresql://127.0.0.1:5432/plaintext_probe \
PROBE_PSQL=postgresql://plaintext:plaintext@127.0.0.1/plaintext_probe \
scripts/lader-probe.sh --modul-jar scripts/probe-modul/target/probe-modul-1.0.0.jar --root-min 1.780.0
```

`--root-min` is given by hand here because the synthetic jar has no parent chain. For a real module (`--modul-gav`) the
script derives the value from the jar.
