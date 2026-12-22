# 3. Anforderungs-Log

Neueste oben. Geführt ab 15.12.2026; frühere Anforderungen stehen im [CHANGELOG](../CHANGELOG.md) und in den
[ADRs](adr/0000-template.md).

| Datum | Karte | Anforderung | Analyse / Umsetzung | Stand |
|-------|-------|-------------|---------------------|-------|
| 22.12.2026 | 3021 | Aus Karte 3020: jede Seite fragt `setting` rund 94-mal ab, einmal je Anfrage reicht | Quelle ist der i18n-Schalter in `I18nEL` und Menü, nicht das Branding (das liest beim Start). Ergebnis als Request-Attribut, kein Zwischenspeicher über Anfragen hinweg, damit der Schalter im Setup sofort gilt | umgesetzt |
| 22.12.2026 | 2994 | Daniel (slides-Test 21.12.): «Dark Mode bis Konto anlegen; E-Mail-Adresse klebt am Feld» | Wahl der Startseite liegt schon im Cookie `plaintext-theme`, die Registrierung beachtet es nur mit `modus-umschalter` (2590) → in slides einschalten (plaintext-config); Abstand per `label > input` für alle Selbstbedienungs-Seiten | umgesetzt |
| 22.12.2026 | 3004 | Daniel (slides-Test 21.12.): Rahmen KI-Verbindungen klebt an den Panels; «PowerPoint»/«Löschen» ohne Abstand; alle Knöpfe der App prüfen, Regel in den Style Guide, möglichst zentral in der Hülle | Gemessen mit Live-CSS slides: Rahmen 1 px, Knöpfe 0 px. Ursache: `theme.css` schlägt `button-spacing.css` (Spezifität), `.card` ohne Innenabstand. Zentral behoben (22 px / 8 px), Regel [ui/UI_GRUNDLAGE.md](ui/UI_GRUNDLAGE.md) | umgesetzt |
| 20.12.2026 | 2965 | Angriffe in den Apps erkennen und stoppen, Alarm per Push an Daniel | Sperre (5/15 min) und Rate-Limit pro IP gab es schon, aber keine auswertbare Spur. Neu eine Logzeile je Sicherheitsereignis ([security/SICHERHEITSEREIGNISSE.md](security/SICHERHEITSEREIGNISSE.md)) als Grundlage für Wazuh/Push; Keycloak-Bremse, IP-Sperre, WAF entscheidet Daniel | Teil 1 umgesetzt |
| 18.12.2026 | 2924 | Generisches Tour-Modul: Touren in beliebigen Modulen rein per Konfiguration (Schritte, Zielelemente, Texte), Aussehen wie Shorts, pro Person ausblendbar | Tour lag schon im Template (2714, 2792); neu `TourKonfiguration` liest `META-INF/plaintext-tour/*.properties` der Modul-Jars, Template gibt die Schritte als `meta` aus, `tour.js` löst den Ziel-Selektor auf; Anleitung [ui/TOUREN.md](ui/TOUREN.md) | umgesetzt |
| 14.12.2026 | 2893 | Sonar-Wochenarbeit KW51: 3 Security-Befunde, 2 Blocker, 10 Critical beheben | S2077: Criteria-API in `AenderungenMcpTools`, `format('%I')` in `MandantLoescher`; S1845, S1192, S3776: Konstanten und aufgeteilte Methoden, Verhalten unverändert | umgesetzt |
