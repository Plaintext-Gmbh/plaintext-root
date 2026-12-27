-- Karte 3280: Adressen der Mandate. Ohne plaintext.adressen.endung bleibt die Tabelle leer.
CREATE TABLE mandat_adresse (
    id           BIGSERIAL PRIMARY KEY,
    adresse      VARCHAR(253) NOT NULL UNIQUE,
    mandat       VARCHAR(255) NOT NULL,
    status       VARCHAR(20)  NOT NULL,
    pruefwert    VARCHAR(64)  NOT NULL,
    haupt        BOOLEAN      NOT NULL DEFAULT FALSE,
    fehlversuche INTEGER      NOT NULL DEFAULT 0,
    geprueft_am  TIMESTAMP WITH TIME ZONE,
    erstellt_am  TIMESTAMP WITH TIME ZONE NOT NULL,
    erstellt_von VARCHAR(255)
);
CREATE INDEX idx_mandat_adresse_mandat ON mandat_adresse (mandat);
CREATE UNIQUE INDEX uq_mandat_adresse_haupt ON mandat_adresse (mandat) WHERE haupt;
