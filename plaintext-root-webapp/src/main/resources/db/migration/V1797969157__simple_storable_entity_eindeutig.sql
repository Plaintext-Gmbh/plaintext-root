-- Karte 3054: zwei gleichzeitige erste Anmeldungen legten die Einstellungen eines Benutzers doppelt an, danach HTTP 500
-- auf jeder Seite. Loescht nichts: gibt es Doppelte, bricht die Migration ab und die Anwendung startet nicht.
-- Doppelte finden (muss leer sein):
--   SELECT unique_id, count(*) FROM simple_storable_entity GROUP BY unique_id HAVING count(*) > 1;
-- Von Hand bereinigen: docs/FLYWAY_MIGRATIONS.md, «Unique index fails on duplicate rows».
-- Rueckweg: DROP INDEX ux_simple_storable_entity_unique_id; alter Code laeuft auch mit dem Index.
CREATE UNIQUE INDEX ux_simple_storable_entity_unique_id ON simple_storable_entity (unique_id);
