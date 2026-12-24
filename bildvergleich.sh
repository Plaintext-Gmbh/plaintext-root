#!/usr/bin/env bash
# Picture comparison of the sample pages (Karte 3153) as in the CI: same image, same fonts. Needs Docker and a
# finished `mvn install -DskipTests`.
#   ./bildvergleich.sh            compare, result in plaintext-root-webapp/target/bildvergleich
#   ./bildvergleich.sh abnehmen   take the current look as the accepted one, then check the pictures in git
set -euo pipefail
cd "$(dirname "$0")"
image=$(sed -n 's/^ *image: \(mcr.microsoft.com\/playwright\/java:.*\)/\1/p' .woodpecker/playwright.yml | head -1)
name=bildvergleich-$$
trap 'docker rm -f "$name-pg" >/dev/null 2>&1 || true; docker network rm "$name" >/dev/null 2>&1 || true' EXIT
docker network create "$name" >/dev/null
docker run -d --name "$name-pg" --network "$name" --network-alias postgres \
    -e POSTGRES_DB=plaintext_root -e POSTGRES_USER=plaintext -e POSTGRES_PASSWORD=plaintext postgres:18-alpine >/dev/null
docker run --rm --network "$name" -v "$PWD:$PWD" -w "$PWD" -v "$HOME/.m2:/root/.m2" \
    -e SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/plaintext_root \
    -e SPRING_DATASOURCE_USERNAME=plaintext -e SPRING_DATASOURCE_PASSWORD=plaintext \
    -e JAVA_TOOL_OPTIONS="-XX:MaxRAM=4g -XX:ActiveProcessorCount=4" "$image" \
    mvn -B -o -pl plaintext-root-webapp -Dmaven.build.cache.enabled=false failsafe:integration-test failsafe:verify \
    -Dit.test=MusterBilderPlaywrightIT ${1:+-Dbilder.abnehmen=true}
