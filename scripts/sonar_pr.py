# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
"""
Zeigt die Sonar-Befunde auf den geaenderten Zeilen eines PR (Karte 3230), aufgerufen von .woodpecker/sonar-pr.yml.

  python3 -I scripts/sonar_pr.py <sonar-url> <datei mit git diff -U0>
  python3 -I scripts/sonar_pr.py --selbsttest
"""
import base64
import json
import os
import re
import sys
import urllib.request


def geaenderte_zeilen(diff):
    """Datei -> Zeilennummern im neuen Stand."""
    zeilen, datei = {}, None
    for z in diff.splitlines():
        if z.startswith("+++ "):
            datei = z[6:].strip()
        elif m := re.match(r"@@ -\S+ \+(\d+)(?:,(\d+))? @@", z):
            ab = int(m[1])
            zeilen.setdefault(datei, set()).update(range(ab, ab + int(m[2] or 1)))
    return zeilen


def auf_geaenderten(befunde, zeilen):
    treffer = []
    for b in befunde:
        datei, bereich = b["component"].split(":", 1)[-1], b.get("textRange")
        if not bereich and datei in zeilen:   # gilt der ganzen Datei, Zeile 0
            treffer.append((datei, 0, b["severity"], b["rule"], b["message"]))
        elif bereich and zeilen.get(datei, set()) & set(range(bereich["startLine"], bereich["endLine"] + 1)):
            treffer.append((datei, bereich["startLine"], b["severity"], b["rule"], b["message"]))
    return sorted(treffer)


def lade(url):
    """Alle offenen Befunde; die API liefert hoechstens 500 je Seite."""
    befunde, seite = [], 1
    while True:
        anfrage = urllib.request.Request(f"{url}/api/issues/search?components=pr&resolved=false&ps=500&p={seite}",
                                         headers={"Authorization": "Basic " + base64.b64encode(b"admin:admin").decode()})
        with urllib.request.urlopen(anfrage, timeout=15) as r:
            antwort = json.load(r)
        befunde += antwort["issues"]
        if not antwort["issues"] or len(befunde) >= antwort["paging"]["total"]:
            return befunde
        seite += 1


def selbsttest():
    diff = "+++ b/a/X.java\n@@ -3,0 +4,2 @@\n+x\n+y\n@@ -9 +11 @@\n-a\n+b\n@@ -20,2 +21,0 @@\n-weg\n+++ b/Y.java\n@@ -1 +1 @@\n+z\n"
    zeilen = geaenderte_zeilen(diff)
    assert zeilen == {"a/X.java": {4, 5, 11}, "Y.java": {1}}, zeilen

    def befund(datei, von, bis):
        return {"component": "pr:" + datei, "textRange": {"startLine": von, "endLine": bis},
                "severity": "MAJOR", "rule": "java:S1", "message": "m"}
    treffer = auf_geaenderten([befund("a/X.java", 5, 5), befund("a/X.java", 6, 10), befund("a/X.java", 9, 12),
                               befund("Z.java", 1, 1), {**befund("Y.java", 1, 1), "textRange": None},
                               {**befund("Z.java", 1, 1), "textRange": None}], zeilen)
    assert [t[:2] for t in treffer] == [("Y.java", 0), ("a/X.java", 5), ("a/X.java", 9)], treffer


def main(url, diffdatei):
    if not os.path.exists(diffdatei):
        sys.exit("Der Scan ist nicht fertig geworden.")
    with open(diffdatei, encoding="utf-8", errors="replace") as f:
        zeilen = geaenderte_zeilen(f.read())
    befunde = lade(url)
    if not befunde:
        sys.exit("Der Scan hat gar keine Befunde geliefert, das ist kein gueltiges Ergebnis.")
    treffer = auf_geaenderten(befunde, zeilen)
    print(f"Sonar: {len(treffer)} Befunde auf {sum(map(len, zeilen.values()))} geaenderten Zeilen "
          f"({len(befunde)} im ganzen Projekt).")
    for datei, zeile, schwere, regel, text in treffer:
        print(f"{datei}:{zeile or 'ganze Datei'}  {schwere}  {regel}  {text}")
    if treffer:
        print("Nur Anzeige. Nach dem Merge macht jeder davon das Quality-Gate rot, "
              "ausser ein Befund zur ganzen Datei war schon vorher da.")


if __name__ == "__main__":
    selbsttest() if sys.argv[1:] == ["--selbsttest"] else main(*sys.argv[1:])
