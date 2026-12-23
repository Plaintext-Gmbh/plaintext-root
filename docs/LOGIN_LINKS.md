# Login-Links (Karte 2608)

Jede Instanz (app, folien/slides, shorts, modules, …) versteht auf `/login.html` diese Parameter.
Zusammenstellen und kopieren: **Root > OIDC > «Login-Links erstellen»**.

| Parameter | Werte | Wirkung |
|---|---|---|
| `modus` | `oidc`, `lokal`, `beide` | welche Wege die Seite zeigt. `oidc` mit genau einem aktiven OIDC-Anbieter leitet sofort weiter. Ohne `modus` gilt `plaintext.login.modus` der Instanz (Vorgabe `beide`) bzw. die bisherige Weiterleitung aus dem Setup. |
| `idp` | Keycloak-Alias, z. B. `google`, `microsoft`, `github` | → `kc_idp_hint`: Keycloak springt direkt zum Anbieter. Allein gesetzt bedeutet es `modus=oidc`. |
| `theme` | `hell`, `dunkel` (auch `light`, `dark`) | setzt das Cookie `plaintext-theme` der Instanz und gibt `pt_theme=light|dark` an Keycloak; das Theme `plaintext` übernimmt es, der Umschalter dort bleibt. |
| `lang` | `de`, `en`, `fr`, `it` | Sprache der Login-Seite und → `ui_locales` an Keycloak. |

Beispiele:

- `https://app.plaintext.ch/login.html?modus=lokal` – nur das Formular, keine Weiterleitung.
- `https://folien.plaintext.ch/login.html?modus=oidc&lang=en&theme=dunkel` – direkt zu Keycloak, englisch, dunkel.
- `https://slides.plaintext.ch/login.html?idp=github` – direkt zur GitHub-Anmeldung.

Hinweise:

- Farbe (Karte 3086): kein Link-Parameter. root gibt Keycloak `pt_farbe` mit: letzte Wahl aus dem Cookie
  `plaintext-color`, sonst `plaintext.oberflaeche.login-farbe`. Nur feste Namen (`LoginLink.farbe`), eigene Farben gehen nicht mit.
- Der Modus blendet nur aus; welche Wege es gibt, bestimmen weiter `plaintext.login.form`, das Setup
  (Passwortverwaltung, Magic Link) und die OIDC-Konfigurationen. Ein Link kann nichts freischalten.
- Ungültige Werte fallen still weg (die Parameter kommen aus der URL).
- Nach `?error` oder `?logout` leitet die Seite nie weiter (keine Schleife).
- Eine Umschaltung hell/dunkel auf der Keycloak-Seite gilt nur dort (Cookie der Domain login.plaintext.ch).
- Keycloak: Theme und Texte liegen in `plaintext-dockercompose/tri/plaintext-login/themes/plaintext`.
