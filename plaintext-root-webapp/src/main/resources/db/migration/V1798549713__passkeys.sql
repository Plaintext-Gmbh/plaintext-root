-- Karte 3388 (Teil 2): Passkeys. Drei Ergaenzungen, nur expand, alter Code laeuft mit allen weiter.
-- 1. Der Schalter des Wegs in setup_config, Vorgabe AUS: nach dem Update aendert sich nichts.
-- 2. Die zufaellige Passkey-Kennung des Kontos (user handle, Base64url) in my_user_entity. Sie wird beim ersten
--    Passkey vergeben und verlaesst den Server nur im Passkey-Dialog, nie der Benutzername.
-- 3. Die Passkeys selbst nach dem Schema von Spring Security (JdbcUserCredentialRepository, PostgreSQL-Fassung).
--    Der Fremdschluessel auf die Kennung loescht die Passkeys mit dem Konto, sonst erbte ein neues Konto mit
--    demselben Namen die alten.
-- Rueckweg: DROP TABLE user_credentials; ALTER TABLE my_user_entity DROP COLUMN passkey_kennung;
--           ALTER TABLE setup_config DROP COLUMN passkey_login_enabled;
ALTER TABLE setup_config ADD COLUMN passkey_login_enabled BOOLEAN DEFAULT FALSE NOT NULL;

ALTER TABLE my_user_entity ADD COLUMN passkey_kennung VARCHAR(100);
ALTER TABLE my_user_entity ADD CONSTRAINT ux_my_user_entity_passkey_kennung UNIQUE (passkey_kennung);

CREATE TABLE user_credentials (
    credential_id                VARCHAR(1000) NOT NULL,
    user_entity_user_id          VARCHAR(1000) NOT NULL REFERENCES my_user_entity (passkey_kennung) ON DELETE CASCADE,
    public_key                   BYTEA         NOT NULL,
    signature_count              BIGINT,
    uv_initialized               BOOLEAN,
    backup_eligible              BOOLEAN       NOT NULL,
    authenticator_transports     VARCHAR(1000),
    public_key_credential_type   VARCHAR(100),
    backup_state                 BOOLEAN       NOT NULL,
    attestation_object           BYTEA,
    attestation_client_data_json BYTEA,
    created                      TIMESTAMP,
    last_used                    TIMESTAMP,
    label                        VARCHAR(1000) NOT NULL,
    PRIMARY KEY (credential_id)
);
CREATE INDEX ix_user_credentials_user ON user_credentials (user_entity_user_id);
