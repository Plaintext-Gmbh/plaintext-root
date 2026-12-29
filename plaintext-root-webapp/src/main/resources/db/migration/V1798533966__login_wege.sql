-- Karte 3388: Schalter je Anmeldeweg unter Root-Einstellungen. Passwort hat PASSWORD_MANAGEMENT_ENABLED,
-- OpenID Connect und E-Mail bekommen eigene Spalten. Bestehende Instanzen behalten ihr Verhalten:
-- OpenID an; E-Mail ohne Wert (NULL) heisst «wie der Magic-Link-Schalter des Mandats», bis ROOT den
-- Schalter einmal speichert (dann steht in jeder Zeile TRUE oder FALSE). Neue Zeilen schreibt der Code mit FALSE.
-- Kein UPDATE: eine expand-Migration aendert keine Daten (Karte 2632), die Deutung von NULL liegt im Code.
-- Rueckweg: ALTER TABLE setup_config DROP COLUMN email_login_enabled, DROP COLUMN oidc_login_enabled;
ALTER TABLE setup_config ADD COLUMN email_login_enabled BOOLEAN;
ALTER TABLE setup_config ADD COLUMN oidc_login_enabled BOOLEAN DEFAULT TRUE NOT NULL;
