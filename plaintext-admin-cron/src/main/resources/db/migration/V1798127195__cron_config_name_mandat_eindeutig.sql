-- Karte 3186: zwei Slots, die gleichzeitig mit einem neuen Cron starten, legten seine Zeile doppelt an. Danach scheiterte
-- die Suche nach (cron_name, mandat) und damit jeder Start. Loescht nichts: gibt es Doppelte, bricht die Migration ab und
-- die Anwendung startet nicht. Doppelte finden (muss 0 sein):
--   SELECT count(*) - count(DISTINCT (cron_name, mandat)) FROM cron_config;
-- Von Hand bereinigen: docs/FLYWAY_MIGRATIONS.md, «Unique index fails on duplicate rows».
-- Rueckweg: DROP INDEX ux_cron_config_name_mandat; alter Code laeuft auch mit dem Index.
CREATE UNIQUE INDEX ux_cron_config_name_mandat ON cron_config (cron_name, mandat);
