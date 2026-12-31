-- Karte 3445: das eigene Bild eines Kontos (JPEG, 256 x 256, vom Server neu gezeichnet), eine Zeile je Konto.
-- Nur expand: keine bestehende Tabelle ändert sich. Der Fremdschlüssel löscht das Bild mit dem Konto.
-- Rückweg: DROP TABLE benutzer_bild;
CREATE TABLE IF NOT EXISTS benutzer_bild (
    konto_id BIGINT NOT NULL REFERENCES my_user_entity (id) ON DELETE CASCADE,
    bild     BYTEA  NOT NULL,
    stand    BIGINT NOT NULL,
    PRIMARY KEY (konto_id)
);
