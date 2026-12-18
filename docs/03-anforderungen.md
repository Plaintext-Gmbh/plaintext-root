# 3. Anforderungs-Log

Neueste oben. Geführt ab 15.12.2026; frühere Anforderungen stehen im [CHANGELOG](../CHANGELOG.md) und in den
[ADRs](adr/0000-template.md).

| Datum | Karte | Anforderung | Analyse / Umsetzung | Stand |
|-------|-------|-------------|---------------------|-------|
| 18.12.2026 | 2924 | Generisches Tour-Modul: Touren in beliebigen Modulen rein per Konfiguration (Schritte, Zielelemente, Texte), Aussehen wie Shorts, pro Person ausblendbar | Tour lag schon im Template (2714, 2792); neu `TourKonfiguration` liest `META-INF/plaintext-tour/*.properties` der Modul-Jars, Template gibt die Schritte als `meta` aus, `tour.js` löst den Ziel-Selektor auf; Anleitung [ui/TOUREN.md](ui/TOUREN.md) | umgesetzt |
| 14.12.2026 | 2893 | Sonar-Wochenarbeit KW51: 3 Security-Befunde, 2 Blocker, 10 Critical beheben | S2077: Criteria-API in `AenderungenMcpTools`, `format('%I')` in `MandantLoescher`; S1845, S1192, S3776: Konstanten und aufgeteilte Methoden, Verhalten unverändert | umgesetzt |
