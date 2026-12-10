#!/usr/bin/env bash
# ══════════════════════════════════════════════════════════════════════════════
#  release-vollstaendig.sh — meldet halbe Releases (Karte 1281)
#
#  WARUM ES DAS GIBT
#  -----------------
#  Der Release-Lauf laedt die Modul-Artefakte NACHEINANDER hoch (kein deployAtEnd,
#  siehe pom.xml). Bricht der Lauf mittendrin ab, liegt ein TEIL der Module im
#  Paket-Repo und der Rest nicht. Das sieht von aussen aus wie ein fertiges
#  Release: `plaintext-root-parent` ist da, also schlaegt Renovate die Version vor
#  und `mvn` findet sie — bis jemand das fehlende Modul braucht.
#
#  Gemessen am 19.09.2026 (Karte 1281), Woodpecker-Repo 6:
#    1.698.0  Lauf 228, `killed` bei Reactor-Modul  5/26 ->  9 von 51 Dateien oben
#    1.700.0  Lauf 234, `killed` bei Reactor-Modul 25/26 -> 47 von 51 Dateien oben
#  Beide Laeufe wurden von Woodpecker abgeschossen, weil der naechste master-Push
#  eintraf: 228 starb 23 s nach dem Anlegen von 230, 234 starb 25 s nach dem Anlegen
#  von 236. Ursache ist die Repo-Einstellung `cancel_previous_pipeline_events`,
#  die `push` enthielt — root released auf JEDEN master-Push.
#
#  AUFRUF
#  ------
#    scripts/release-vollstaendig.sh <version>
#    scripts/release-vollstaendig.sh              # = letzter Tag (git describe)
#    scripts/release-vollstaendig.sh --letzte N   # die N juengsten Release-Tags
#
#  Exit 0  alle Artefakte liegen im Repo
#  Exit 1  mindestens eines fehlt  (die fehlenden werden namentlich aufgezaehlt)
#  Exit 2  die Version gibt es gar nicht (kein einziges Artefakt) — das ist KEIN
#          halbes Release, sondern eine saubere Abwesenheit
#  Exit 3  NICHT BEURTEILBAR: Vorprobe nicht 200, Antworten unklar, keine Version,
#          GitHub verlangt, aber nicht pruefbar. Fail closed (Karte 1603): wer nicht
#          gezaehlt hat, darf nicht gruen sein. Bis 1603 war das Exit 0 — und der
#          CI-Schritt meldete bei jedem Release "kein Befund", ohne je zu zaehlen.
#
#  UMGEBUNG
#  --------
#    REPOSILITE_BASIS   Standard https://maven.plaintext.ch/releases
#    PRUEFE_GITHUB=1    prueft zusaetzlich GitHub Packages (braucht GITHUB_TOKEN)
#    MINDESTALTER_S     Standard 1800. Tags, die juenger sind, werden im Modus
#                       --letzte uebersprungen: ihr Release laeuft moeglicherweise
#                       noch und waere sonst ein Fehlalarm. Gemessen 19.09.2026:
#                       ein vollstaendiger root-Release-Lauf braucht vom Tag bis
#                       zum letzten Upload 14 min (1.699.0: 15:06:35 -> 15:20:51).
#
#  Die Modulliste kommt aus der pom.xml DES GEPRUEFTEN TAGS (`git show <tag>:pom.xml`),
#  nicht aus einer gepflegten Liste und nicht aus dem Arbeitsverzeichnis. Eine
#  gepflegte Liste veraltet beim naechsten neuen Modul; das Arbeitsverzeichnis
#  faerbt umgekehrt die Vergangenheit rot, sobald ein Modul dazukommt.
# ══════════════════════════════════════════════════════════════════════════════
set -uo pipefail

REPOSILITE_BASIS="${REPOSILITE_BASIS:-https://maven.plaintext.ch/releases}"
# Ueberschreibbar nur fuer Tests gegen eine Attrappe (Karte 1563); im Betrieb bleibt es dieser Wert.
GITHUB_BASIS="${GITHUB_BASIS:-https://maven.pkg.github.com/Plaintext-Gmbh/plaintext-mvn}"
# Karte 1563: Gruppenpfad und Tag-Praefix sind Umgebung mit Standard, kein Festwert mehr.
# plaintext-root veroeffentlicht unter ch/plaintext (Karte 2787: v2-uebergang/ ist abgebaut)
# und taggt präfixfrei (3.x-Tags seit dem Schnitt 08.11.2026). Ohne die beiden
# Variablen verhaelt sich das Skript genau wie vorher (ch/plaintext, Tags ohne Praefix).
#   GRUPPE_PFAD   Standard: groupId der Wurzel-pom des geprueften Standes, Punkte -> Schraegstriche
#   TAG_PRAEFIX   Standard leer; "v2-" -> Tags v2-X.Y.Z, Version im Aufruf ohne Praefix
TAG_PRAEFIX="${TAG_PRAEFIX:-}"

# Absoluten Pfad VOR dem cd merken: der Modus --letzte ruft das Skript je Tag
# erneut auf, und ein relatives $0 zeigt nach dem cd ins Leere.
SELBST="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"
cd "$(dirname "$SELBST")/.." || exit 1

MINDESTALTER_S="${MINDESTALTER_S:-1800}"

# ── Modus --letzte N: ruft sich selbst je Tag auf und sammelt die Befunde ──────
if [ "${1:-}" = "--letzte" ]; then
  ANZAHL="${2:-10}"
  TAGS="$(git tag --sort=-creatordate 2>/dev/null | grep -E "^${TAG_PRAEFIX}[0-9]+\.[0-9]+\.[0-9]+$" | sed "s/^${TAG_PRAEFIX}//" | head -n "$ANZAHL")"
  [ -n "$TAGS" ] || { echo "release-vollstaendig: keine Release-Tags gefunden — uebersprungen."; exit 0; }
  JETZT="$(date -u +%s)"
  SCHLECHT=""
  for t in $TAGS; do
    tzeit="$(git log -1 --format=%ct "${TAG_PRAEFIX}$t" 2>/dev/null || echo 0)"
    alter=$((JETZT - tzeit))
    if [ "$alter" -lt "$MINDESTALTER_S" ]; then
      echo "  $t  uebersprungen (${alter}s alt, Grenze ${MINDESTALTER_S}s — Release laeuft evtl. noch)"
      continue
    fi
    if "$SELBST" "$t" > /tmp/rv.$$ 2>&1; then
      echo "  $t  vollstaendig"
    else
      rc=$?
      if [ "$rc" = "2" ]; then
        echo "  $t  nicht im Repo (kein halbes Release)"
      elif [ "$rc" = "3" ]; then
        echo "  $t  NICHT BEURTEILBAR"; SCHLECHT="$SCHLECHT $t"
        sed 's/^/      /' /tmp/rv.$$
      else
        echo "  $t  HALB"; SCHLECHT="$SCHLECHT $t"
        sed 's/^/      /' /tmp/rv.$$
      fi
    fi
    rm -f /tmp/rv.$$
  done
  if [ -n "$SCHLECHT" ]; then
    echo "HALBE ODER NICHT BEURTEILBARE RELEASES:$SCHLECHT"
    echo "Erst aufraeumen (Karte 1281), dann weiter releasen."
    echo "Notausgang, wenn es bewusst so bleiben soll: '[halbe-release-ok]' in die Commit-Zeile."
    exit 1
  fi
  echo "Alle geprueften Release-Tags sind vollstaendig."
  exit 0
fi

VERSION="${1:-}"
if [ -z "$VERSION" ]; then
  VERSION="$(git describe --tags --abbrev=0 --match "${TAG_PRAEFIX}[0-9]*" 2>/dev/null | sed "s/^${TAG_PRAEFIX}//")"
fi
case "$VERSION" in
  ''|*SNAPSHOT*)
    echo "release-vollstaendig: keine Release-Version bestimmbar (bekommen: '${VERSION:-<leer>}') — NICHT BEURTEILBAR."
    exit 3
    ;;
esac

# ── Modulliste — AUS DEM STAND DES TAGS, nicht aus dem Arbeitsverzeichnis ──────
#  Das ist keine Feinheit. Die erste Fassung las immer die aktuelle pom.xml und
#  meldete daraufhin 27 alte Releases (1.662.0 bis 1.688.0) als halb — sie kennen
#  `plaintext-root-watch` nicht, weil es das Modul damals noch nicht gab. Ein
#  Waechter, der bei jedem neuen Modul die gesamte Vergangenheit rot faerbt, wird
#  nach dem zweiten Fehlalarm abgeschaltet und prueft dann gar nichts mehr.
#  Also: liegt ein Tag mit dieser Version vor, kommt die Modulliste aus dem Tag.
if git rev-parse -q --verify "refs/tags/${TAG_PRAEFIX}$VERSION" >/dev/null 2>&1; then
  QUELLE="${TAG_PRAEFIX}$VERSION"
  hole() { git show "${TAG_PRAEFIX}$VERSION:$1" 2>/dev/null; }
else
  QUELLE="Arbeitsverzeichnis"
  hole() { cat "$1" 2>/dev/null; }
fi

WURZEL="$(hole pom.xml)"
[ -n "$WURZEL" ] || { echo "release-vollstaendig: pom.xml aus '$QUELLE' nicht lesbar." >&2; exit 1; }

# Erste artifactId NACH dem </parent>-Block (auch wenn beides auf einer Zeile steht); ohne
# <parent> die erste artifactId der Datei. Dieselbe Funktion wie in release-nachliefern.sh.
eigene_artifact_id() {
  local pom
  pom="$(cat)"
  # Kein `printf | grep -q`: grep -q endet beim ersten Treffer, printf stirbt an SIGPIPE, und
  # pipefail macht daraus "kein </parent>" -> PARENT_ID = spring-boot-starter-parent, Vorprobe 404.
  # Im CI-Image 200 von 200 Mal so, lokal 0 von 200 (Karte 1603; release-nachliefern.sh: 1596).
  if [[ "$pom" == *'</parent>'* ]]; then
    printf '%s' "$pom" | sed -n '/<\/parent>/,$p' | sed '1s/.*<\/parent>//' | grep -m1 -oE '<artifactId>[^<]+' | sed 's/<artifactId>//'
  else
    printf '%s' "$pom" | grep -m1 -oE '<artifactId>[^<]+' | sed 's/<artifactId>//'
  fi
}
PARENT_ID="$(printf '%s' "$WURZEL" | eigene_artifact_id)"
[ -n "$PARENT_ID" ] || { echo "release-vollstaendig: artifactId aus pom.xml nicht lesbar." >&2; exit 1; }
if [ -z "${GRUPPE_PFAD:-}" ]; then
  GRUPPE_PFAD="$(printf '%s' "$WURZEL" | sed -n '/<\/parent>/,$p' | grep -m1 -oE '<groupId>[^<]+' | sed 's/<groupId>//' | tr . /)"
fi
[ -n "$GRUPPE_PFAD" ] || { echo "release-vollstaendig: groupId aus pom.xml nicht lesbar." >&2; exit 1; }

MODULE="$(printf '%s' "$WURZEL" | grep -oE '<module>[^<]+' | sed 's/<module>//')"
[ -n "$MODULE" ] || { echo "release-vollstaendig: keine <module>-Eintraege in pom.xml." >&2; exit 1; }

# artefakt|dateiendung  — pom-Module haben kein Jar
ZU_PRUEFEN="$(printf '%s|pom\n' "$PARENT_ID")"
for m in $MODULE; do
  MPOM="$(hole "$m/pom.xml")"
  [ -n "$MPOM" ] || { echo "release-vollstaendig: $m/pom.xml fehlt in '$QUELLE'." >&2; exit 1; }
  aid="$(printf '%s' "$MPOM" | eigene_artifact_id)"
  [ -n "$aid" ] || aid="$m"
  pack="$(printf '%s' "$MPOM" | grep -m1 -oE '<packaging>[^<]+' | sed 's/<packaging>//')"
  if [ "$pack" = "pom" ]; then
    ZU_PRUEFEN="$ZU_PRUEFEN
$aid|pom"
  else
    ZU_PRUEFEN="$ZU_PRUEFEN
$aid|pom
$aid|jar"
  fi
done

kopf() { printf '%s\n' "────────────────────────────────────────────────────────────────"; }

kopf
echo "Release-Vollstaendigkeit  Version $VERSION"
echo "Repo: $REPOSILITE_BASIS/$GRUPPE_PFAD"
echo "Modulliste aus: $QUELLE"
kopf

# Erreichbarkeitsprobe VOR der Zaehlung. Ohne sie wird ein Netzhaenger zu einem
# Befund: beim Vollzug ueber alle 163 Tags am 19.09.2026 meldete genau ein Tag
# (1.599.0) "0 von 49 da" — die Nachmessung eine Minute spaeter ergab 49 von 49.
# Ein Waechter, der bei jedem Schluckauf Alarm schlaegt, wird abgeschaltet.
PROBE="$(curl -s -o /dev/null -w '%{http_code}' --max-time 30 --retry 3 --retry-delay 5 \
         "$REPOSILITE_BASIS/$GRUPPE_PFAD/$PARENT_ID/maven-metadata.xml")"
if [ "$PROBE" != "200" ]; then
  echo "Reposilite nicht erreichbar (Vorprobe auf maven-metadata.xml gab $PROBE)."
  echo "NICHT BEURTEILBAR — nichts gezaehlt, also auch keine Entwarnung (Exit 3)."
  exit 3
fi

DA=0; FEHLT=0; UNKLAR=0; FEHLLISTE=""
while IFS='|' read -r aid endung; do
  [ -n "$aid" ] || continue
  url="$REPOSILITE_BASIS/$GRUPPE_PFAD/$aid/$VERSION/$aid-$VERSION.$endung"
  code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 30 --retry 2 --retry-delay 3 -I "$url")"
  case "$code" in
    200) DA=$((DA + 1)) ;;
    404) FEHLT=$((FEHLT + 1))
         FEHLLISTE="$FEHLLISTE  404  $aid-$VERSION.$endung"$'\n' ;;
    # Nur 404 heisst "fehlt". 000 (Verbindung weg), 5xx, 429 heissen "gerade nicht
    # feststellbar" — daraus darf kein halbes Release werden.
    *)   UNKLAR=$((UNKLAR + 1))
         echo "  $code bei $aid-$VERSION.$endung — weder da noch weg, nicht gewertet." ;;
  esac
done <<< "$ZU_PRUEFEN"

GESAMT=$((DA + FEHLT + UNKLAR))
echo "Reposilite: $DA von $GESAMT Dateien da, $FEHLT fehlen, $UNKLAR unklar."
if [ "$GESAMT" -eq 0 ] || { [ "$UNKLAR" -gt 0 ] && [ "$FEHLT" -eq 0 ]; }; then
  echo "NICHT BEURTEILBAR ($UNKLAR von $GESAMT Antworten unklar) — keine Entwarnung (Exit 3)."
  exit 3
fi

# ── optional dasselbe gegen GitHub Packages ───────────────────────────────────
#  WICHTIG: nur 404 heisst "fehlt". maven.pkg.github.com antwortet auf HEAD und auf
#  ein Token ohne read:packages mit 401 — wer das als "fehlt" zaehlt, meldet ein
#  halbes Release, wo nur die Anmeldung fehlt (gemessen 19.09.2026: das gh-CLI-Token
#  liefert 401 auf ALLE 51 Dateien der vollstaendigen Version 1.701.0).
GH_FEHLT=0; GH_DA=0; GH_OFFEN=0
if [ "${PRUEFE_GITHUB:-0}" = "1" ] && [ -n "${GITHUB_TOKEN:-}" ]; then
  # Token nie in argv (sichtbar in ps, Karte 1602): curl liest den Header per --config aus
  # /dev/shm (Verzeichnis 0700, Datei 0600, beim Ende geschreddert). Wert mit \ und " maskiert.
  GH_TMP="$(mktemp -d -p /dev/shm 2>/dev/null || mktemp -d)"
  chmod 700 "$GH_TMP"
  trap 'shred -u "$GH_TMP/lese" 2>/dev/null; rm -rf "$GH_TMP"' EXIT
  ( umask 077
    printf 'header = "%s"\n' "$(printf '%s' "Authorization: Bearer $GITHUB_TOKEN" | sed 's/[\\"]/\\&/g')" > "$GH_TMP/lese" )
  # -L ist Pflicht: maven.pkg.github.com antwortet auf vorhandene Dateien mit 302
  # auf ein CDN. Ohne -L waere jede existierende Datei ein 302 und damit "unklar".
  probe="$(curl -sL -o /dev/null -w '%{http_code}' --max-time 30 \
           --config "$GH_TMP/lese" \
           "$GITHUB_BASIS/$GRUPPE_PFAD/$PARENT_ID/maven-metadata.xml")"
  if [ "$probe" != "200" ]; then
    echo "GitHub Packages: NICHT BEURTEILBAR (Vorprobe auf maven-metadata.xml gab $probe)."
    echo "                 Token braucht read:packages. Kein Befund, keine Entwarnung."
    GH_OFFEN=1
  else
    GH_DA=0; GH_UNKLAR=0
    while IFS='|' read -r aid endung; do
      [ -n "$aid" ] || continue
      url="$GITHUB_BASIS/$GRUPPE_PFAD/$aid/$VERSION/$aid-$VERSION.$endung"
      code="$(curl -sL -o /dev/null -w '%{http_code}' --max-time 30 \
              --config "$GH_TMP/lese" "$url")"
      case "$code" in
        200) GH_DA=$((GH_DA + 1)) ;;
        404) GH_FEHLT=$((GH_FEHLT + 1))
             FEHLLISTE="$FEHLLISTE  GH 404  $aid-$VERSION.$endung"$'\n' ;;
        *)   GH_UNKLAR=$((GH_UNKLAR + 1))
             echo "  GitHub $code bei $aid-$VERSION.$endung — weder da noch weg, nicht gewertet." ;;
      esac
    done <<< "$ZU_PRUEFEN"
    echo "GitHub Packages: $GH_DA von $GESAMT da, $GH_FEHLT fehlen, $GH_UNKLAR unklar."
    [ "$GH_UNKLAR" -eq 0 ] || GH_OFFEN=1
  fi
elif [ "${PRUEFE_GITHUB:-0}" = "1" ]; then
  echo "GitHub Packages: uebersprungen (kein GITHUB_TOKEN) — keine Entwarnung."
  GH_OFFEN=1
fi

if [ "$FEHLT" -eq 0 ] && [ "$GH_FEHLT" -eq 0 ]; then
  if [ "$GH_OFFEN" -eq 1 ]; then
    echo "NICHT BEURTEILBAR — Reposilite vollstaendig, GitHub Packages verlangt, aber nicht gezaehlt (Exit 3)."
    exit 3
  fi
  echo "OK — Release $VERSION ist vollstaendig."
  exit 0
fi

# "Gar nicht da" gilt nur, wenn KEIN Repo etwas hat. Sonst verdeckt ein geraeumtes
# Reposilite ein halbes GitHub Packages — genau der Zustand am 19.09.2026 nach dem
# Aufraeumen: Reposilite 0 von 51, GitHub Packages 47 von 51. Das ist ein halbes
# Release, kein sauberes Fehlen.
if [ "$DA" -eq 0 ] && [ "$GH_DA" -eq 0 ]; then
  kopf
  echo "Version $VERSION liegt GAR NICHT im Repo ($GESAMT Dateien fehlen)."
  echo "Das ist kein halbes Release. mvn und Renovate sehen die Version nicht."
  kopf
  exit 2
fi

kopf
echo "HALBES RELEASE: $VERSION ist unvollstaendig."
printf '%s' "$FEHLLISTE"
kopf
cat <<'HINWEIS'
Gefahr: wer auf diese Version pinnt, baut gruen, bis er das fehlende Modul
braucht. Renovate schlaegt sie vor, weil das Parent-Artefakt vorhanden ist.

Zu tun:
  1. Pruefen, ob irgendein Repo schon darauf pinnt
     (pom.xml der Consumer nach der Versionsnummer durchsuchen).
  2. Pinnt niemand darauf: die Version aus BEIDEN Paket-Repos entfernen und die
     maven-metadata.xml der betroffenen Artefakte neu schreiben — eine Version,
     die in der Metadatei steht, wird weiter vorgeschlagen.
  3. Pinnt jemand darauf: nicht loeschen, sondern die fehlenden Module
     nachliefern.
Ursache und Vorgehen: Karte 1281.
HINWEIS
exit 1
