# 4. Änderungsprotokoll

Neueste oben, ein Eintrag je PR. Geführt ab 15.12.2026, vorher nur im [CHANGELOG](../CHANGELOG.md); die Version
vergibt das Release dort.

| Datum | Karte | Änderung |
|-------|-------|----------|
| 22.12.2026 | 3042 | Seite «Startseite» unter Root (`startseite-setup.xhtml`, `StartseiteSetupBean`, nur ROOT): Auswahl und Inhalt je Sprache mit Vorschau, gespeichert unter `startseite.*` in den globalen Settings, Vorrang vor Konfiguration und Dateien, Zurücksetzen. `/` und Login nehmen das Ziel von `HomeSeite`: eine gesperrte Startseite führt auch dort aufs Dashboard. Die Bereinigung entfernt Bilder, die kein Pfad der Instanz sind |
| 22.12.2026 | 3029 | Modul-Lader: Obergrenze für eine Indexdatei 8 statt 1 MB (`ModulQuelle.MAX_INDEX_BYTES`), Meldung nennt Datei, Grenze und Abhilfe; der Index der app war bei 98 % |
| 22.12.2026 | 3029 | Dashboard: Seite kommt mit Titel und Link je Kachel, die Inhalte lädt sie danach per Ajax (`DashboardBean.nachladen`); Bearbeiten, Speichern und Abbrechen verwenden geladene Kacheln wieder. `MandateMenuVisibilityService` liest die Menükonfiguration je Anfrage und Mandat einmal, vorher 356 Abfragen je Dashboard-Aufruf der app |
| 22.12.2026 | 3002 | `einladen.xhtml`: Karte mit Symbol, drei Schritten und breitem Feld statt Text und kleinem Feld; Farben und Abstände aus den Tokens der Hülle; `EinladenBackingBean` unverändert |
| 22.12.2026 | 3021 | `I18nService.isI18nEnabled()` liest den Schalter je Anfrage und Mandat einmal (Request-Attribut) statt je Beschriftung; vorher 94 von 105 DB-Abfragen je Seite |
| 22.12.2026 | 3005 | Korrektur zu 3.176.0: der Menüpunkt «Home» verlinkt sein Ziel direkt (`MenuLinkZiel`), ohne Umleitung über `home.html`; der Rauchtest vor dem Umschalten verlangt je Menülink 200 und stoppte die app. Eine für den Benutzer gesperrte Startseite führt aufs Dashboard |
| 22.12.2026 | 3005 | «Home» und Logo öffnen `home.html` (`HomeSeite`): Startseite des Benutzers, dann der Instanz, sonst Dashboard; Menüpunkt «Dashboard» (`DashboardMenu`), wenn «Home» woanders hinführt; `startseite: home.html` zeigt die bereinigte `startseite.html` der Instanz |
| 22.12.2026 | 2987 | `McpWerkzeugKatalog` veröffentlicht je MCP-Aufruf das Spring-Ereignis `ch.plaintext.mcpaudit.McpAufruf` (nur Metadaten, auch bei Abweisung und Ausnahme) |
| 22.12.2026 | 2994 | Selbstbedienungs-Seiten (`SelfServiceController`): Abstand zwischen Beschriftung und Feld (`label > input`), «E-Mail-Adresse» klebte am Feld; dunkle Registrierung nach dunkler Startseite ist Konfiguration (`plaintext.oberflaeche.modus-umschalter`, slides: plaintext-config) |
| 22.12.2026 | 3004 | Abstände zentral in der Hülle: `button-spacing.css` mit `body`-Präfix (wirkte wegen `theme.css` `body .ui-button{margin:0}` nie, 0 px zwischen Knöpfen), Rand `2px 4px` = 8 px; neue Klasse `pt-knopfleiste`; `.layout-content .card` mit `--pt-abstand-4` Innenabstand (Rahmen lag 1 px an den Panels); Regel im Style Guide `docs/ui/UI_GRUNDLAGE.md` |
| 22.12.2026 | 2992 | API-Token-Liste und `list_api_tokens` zeigen «unbekannt» statt «READ» für Tokens ohne gespeicherten Scope (#211) |
| 22.12.2026 | 2992 | `api_token.scope` (`V1797874161`); Erneuern behält Scope und Laufzeit und prüft den Rollen-Deckel; Spalte «Zugriff», `scope=` in `list_api_tokens` (#208) |
| 21.12.2026 | 2991 | `ApiTokenBackingBean`: Klartext eines neuen oder erneuerten Tokens nur in der Request-Map, nicht mehr in der Session (#207) |
| 21.12.2026 | 2906 | `McpBearerTokenFilter`: 401 bei fehlendem `Authorization`-Kopf, falschem Präfix (nicht genau `Bearer `) oder leerem Token schreibt jetzt eine WARN-Zeile (Methode, Pfad, Kopf da/fehlt, Präfix ok/falsch, Länge; nie der Wert). Vorher der einzige stille Zweig: Health Auto Export bekam 401 ohne Spur |
| 20.12.2026 | 2965 | `SicherheitsEreignis`: Logger `plaintext.sicherheit`, eine Zeile je Login-Fehler, Kontosperre, Rate-Limit-Abweisung und CSRF-Abweisung mit spoof-sicherer Client-IP (`RateLimitFilter` legt sie als Request-Attribut ab) |
| 21.12.2026 | 2983 | Löschungs-Mails und Verlängern-Seite en/fr/it gegengelesen (`LoeschungTexte`): fr «de un mois de plus» behoben, «sur» statt «chez», it «Suo»/«Le» wie 2720, nicht geschlechtsgebunden; wirkt nur, wo die Instanz `plaintext.loeschung.sprachen.<sprache>` setzt (shorts: plaintext-config) |
| 21.12.2026 | 2972 | Sonar KW52: S1192/S3776 in `RateLimitFilter`, S3077 in `TourKonfiguration` (`SingletonSupplier`); keine Verhaltensänderung |
| 21.12.2026 | 2720 | Übersetzungen der Selbstbedienungs-Mails (Bestätigung, Passwort) korrigiert: it durchgehend «Lei» wie de «Sie»/fr «vous» (vorher «tu», «Se non sei stato tu»), fr/en idiomatischer; wirkt bei neuen Instanzen; bestehende über Root → Übersetzungen bzw. `/api/i18n/import` (Seed füllt nur fehlende Schlüssel, UPDATE-Migration verbietet der Lint, Karte 2632). |
| 18.12.2026 | 2924 | Touren per Konfiguration: `TourKonfiguration` (root-common, auch per AutoConfiguration), `meta name="pt-tour-schritt"` im Template, `data-tour-ziel` in `tour.js`; Doku `docs/ui/TOUREN.md` |
| 15.12.2026 | 2893 | 15 Sonar-Befunde behoben (java:S2077, S1845, S3776, S1192); arc42-Pflichtdateien `docs/01`–`05` und `kontext.drawio.svg` angelegt |
