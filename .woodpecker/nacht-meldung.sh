#!/bin/sh
# Karte 3262: a red nightly run has no pull request on which anyone would see it. Same way as in sonar.yml.
if [ -z "$PUSHOVER_APP_TOKEN" ] || [ -z "$PUSHOVER_USER_KEY" ]; then
  echo "FEHLER: keine Pushover-Zugangsdaten, der rote Nachtlauf bleibt ungemeldet." >&2
  exit 1
fi
curl -sS -f -o /dev/null --max-time 20 https://api.pushover.net/1/messages.json \
  --form-string "token=$PUSHOVER_APP_TOKEN" \
  --form-string "user=$PUSHOVER_USER_KEY" \
  --form-string "title=Nachtlauf rot: plaintext-root ($CI_WORKFLOW_NAME)" \
  --form-string "message=Der Nachtlauf auf master ist im Workflow $CI_WORKFLOW_NAME fehlgeschlagen." \
  --form-string "priority=-1" \
  --form-string "url=$CI_PIPELINE_URL" \
  --form-string "url_title=Lauf ansehen"
