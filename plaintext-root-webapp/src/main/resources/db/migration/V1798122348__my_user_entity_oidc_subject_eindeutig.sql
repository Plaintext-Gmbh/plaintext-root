-- Karte 3184: ein Anbieter-Konto (OIDC) gehoert zu hoechstens einem Benutzer, die Anmeldung sucht zuerst danach.
-- Konten ohne OIDC (NULL) sind nicht betroffen. Loescht nichts, Verhalten bei Doppelten wie beim Benutzernamen:
--   SELECT count(oidc_subject) - count(DISTINCT oidc_subject) FROM my_user_entity;
-- Rueckweg: DROP INDEX ux_my_user_entity_oidc_subject; alter Code laeuft auch mit dem Index.
CREATE UNIQUE INDEX ux_my_user_entity_oidc_subject ON my_user_entity (oidc_subject);
