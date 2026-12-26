#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# scripts/test-release-spiegel.sh — Selbsttest fuer Abschnitt 2b in scripts/release.sh (Karte 3267)
#
# Fuehrt den Abschnitt samt der Funktion aus ./build wirklich aus. Attrappen, kein Netz: git leitet
# plaintext-mvn auf ein lokales Repository um, ein mvn im PATH legt die Datei ab wie deploy-file.
# HOME ist leer: die Artefakte liegen nur im Ordner des Laufs (MAVEN_LOCAL_REPO, Karte 3107).
# Aufruf: scripts/test-release-spiegel.sh   Exit 0 = gruen.
set -euo pipefail
cd "$(dirname "$0")/.."
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT

export HOME="$T/home" MAVEN_LOCAL_REPO="$T/lauf" GITHUB_TOKEN=attrappe NEU=9.9.9
export GIT_CONFIG_NOSYSTEM=1
unset XDG_CONFIG_HOME GIT_CONFIG_GLOBAL
mkdir -p "$HOME" "$T/bin"
# plaintext-mvn liegt im Attrappen-Ordner, alles ausser file:// ist gesperrt: nie eine Verbindung nach aussen.
git config --global "url.file://$T/.insteadOf" "https://x-access-token:attrappe@github.com/Plaintext-Gmbh/"
git config --global protocol.allow never
git config --global protocol.file.allow always
git init -q --bare "$T/plaintext-mvn.git"
git -C "$T/plaintext-mvn.git" symbolic-ref HEAD refs/heads/master
git init -q "$T/start"
git -C "$T/start" -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m Start
git -C "$T/start" push -q "file://$T/plaintext-mvn.git" HEAD:master

for modul in root-parent root-interfaces; do
    mkdir -p "$MAVEN_LOCAL_REPO/ch/plaintext/$modul/$NEU"
    touch "$MAVEN_LOCAL_REPO/ch/plaintext/$modul/$NEU/$modul-$NEU.pom"
done
touch "$MAVEN_LOCAL_REPO/ch/plaintext/root-interfaces/$NEU/root-interfaces-$NEU.jar"

cat > "$T/bin/mvn" <<'MVN'
#!/usr/bin/env bash
for a in "$@"; do case "$a" in -Durl=file://*) ziel="${a#-Durl=file://}";; -Dfile=*) datei="${a#-Dfile=}";; esac; done
mkdir -p "$ziel/ch/plaintext" && cp "$datei" "$ziel/ch/plaintext/"
MVN
chmod +x "$T/bin/mvn"
export PATH="$T/bin:$PATH"

sag() { echo "release: $*"; }
ABSCHNITT="$(sed -n '/^# ── 2b\. /,/^# ── 2c\. /p' scripts/release.sh)"
case "$ABSCHNITT" in *$'\n# ── 2c. '*) ;; *) echo "FEHLER: Ende von Abschnitt 2b in scripts/release.sh nicht gefunden." >&2; exit 1;; esac
eval "$ABSCHNITT"

SOLL="$(printf 'ch/plaintext/%s\n' "root-interfaces-$NEU.jar" "root-parent-$NEU.pom")"
IST="$(git -C "$T/plaintext-mvn.git" ls-tree -r --name-only master)"
if [ "$IST" != "$SOLL" ]; then
    printf 'FEHLER: scripts/release.sh spiegelt nicht nach plaintext-mvn.\nerwartet:\n%s\nim Spiegel:\n%s\n' "$SOLL" "$IST" >&2
    exit 1
fi
echo "Spiegel-Test gruen."
