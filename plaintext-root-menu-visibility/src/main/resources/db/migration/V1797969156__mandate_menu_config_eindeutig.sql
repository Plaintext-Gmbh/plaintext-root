-- Karte 3054: zwei gleichzeitige erste Aufrufe legten die Konfiguration eines Mandats doppelt an, danach HTTP 500 auf
-- jeder Seite des Mandats. Loescht nichts: gibt es Doppelte, bricht die Migration ab und die Anwendung startet nicht.
-- Doppelte finden (muss leer sein):
--   SELECT mandate_name, count(*) FROM mandate_menu_config GROUP BY mandate_name HAVING count(*) > 1;
-- Von Hand bereinigen: docs/FLYWAY_MIGRATIONS.md, «Unique index fails on duplicate rows».
-- Rueckweg: DROP INDEX ux_mandate_menu_config_mandate_name; alter Code laeuft auch mit dem Index.
CREATE UNIQUE INDEX ux_mandate_menu_config_mandate_name ON mandate_menu_config (mandate_name);
