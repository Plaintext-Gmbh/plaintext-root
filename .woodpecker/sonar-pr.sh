#!/bin/bash
# Builds the reactor without tests and scans it into the throwaway SonarQube of sonar-pr.yml (card 3230).
set -euo pipefail
API=http://sonarqube:9000/api
# Default login of a fresh server that only this pipeline can reach, not a secret.
sq() { curl -fsS -u admin:admin "$@"; }

git config --global --add safe.directory "$PWD"
ZIEL=${CI_COMMIT_TARGET_BRANCH:-master}
git fetch -q origin "+refs/heads/$ZIEL:refs/remotes/origin/$ZIEL"
mvn -B -q install -DskipTests

until curl -s "$API/system/status" | grep -q '"UP"'; do
  [ "$SECONDS" -lt 150 ] || { echo "SonarQube ist nach ${SECONDS} s nicht bereit, siehe Dienst sonarqube."; exit 1; }
  sleep 2
done
echo "SonarQube bereit nach ${SECONDS} s"
for sprache in java xml; do
  sq -X POST "$API/qualityprofiles/set_default" --data-urlencode "language=$sprache" \
    --data-urlencode "qualityProfile=Sonar way comprehensive"
done
TOKEN=$(sq -X POST "$API/user_tokens/generate" -d name=pr | sed 's/.*"token":"\([^"]*\)".*/\1/')

mvn -B -q sonar:sonar -Dsonar.host.url=http://sonarqube:9000 -Dsonar.token="$TOKEN" \
  -Dsonar.projectKey=pr -Dsonar.qualitygate.wait=true
# Written last: the step befunde takes the file as proof that the scan is complete.
mkdir -p target
git -c core.quotePath=false diff -U0 "origin/$ZIEL...HEAD" > target/sonar-pr.diff
echo "Scan fertig nach ${SECONDS} s"
