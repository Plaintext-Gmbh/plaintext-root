-- Karte 3388: Schalter je Anmeldeweg unter Root-Einstellungen. Passwort hat PASSWORD_MANAGEMENT_ENABLED,
-- OpenID Connect und E-Mail bekommen eigene Spalten. Bestehende Instanzen behalten ihr Verhalten:
-- OpenID an, E-Mail an, wo heute der Magic-Link an ist, sonst aus.
-- Rueckweg: ALTER TABLE setup_config DROP COLUMN email_login_enabled, DROP COLUMN oidc_login_enabled;
ALTER TABLE setup_config ADD COLUMN email_login_enabled BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE setup_config ADD COLUMN oidc_login_enabled BOOLEAN DEFAULT TRUE NOT NULL;
UPDATE setup_config SET email_login_enabled = TRUE
 WHERE EXISTS (SELECT 1 FROM setup_config m WHERE m.magic_link_enabled);
