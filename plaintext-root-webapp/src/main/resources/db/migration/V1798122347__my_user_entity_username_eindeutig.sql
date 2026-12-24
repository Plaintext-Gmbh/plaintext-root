-- Karte 3184: zwei gleichzeitige erste Anmeldungen legten ein Konto doppelt an, danach scheiterte jede Anmeldung damit.
-- Exakt, weil die Anwendung Benutzernamen exakt sucht. Loescht nichts: gibt es Doppelte, bricht die Migration ab und
-- die Anwendung startet nicht. Doppelte finden (muss 0 sein):
--   SELECT count(username) - count(DISTINCT username) FROM my_user_entity;
-- Von Hand bereinigen: docs/FLYWAY_MIGRATIONS.md, «Unique index fails on duplicate rows».
-- Rueckweg: DROP INDEX ux_my_user_entity_username; alter Code laeuft auch mit dem Index.
CREATE UNIQUE INDEX ux_my_user_entity_username ON my_user_entity (username);
