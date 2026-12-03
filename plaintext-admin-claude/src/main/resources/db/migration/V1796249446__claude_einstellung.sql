-- Karte 2633: Einstellungen der Claude-API, die Root ohne Neustart aendert (zuerst: gewaehltes Standardmodell).
-- Ohne Mandat wie claude_nutzung: der Zugang gilt pro Installation.
CREATE TABLE IF NOT EXISTS claude_einstellung (
    schluessel VARCHAR(100) PRIMARY KEY,
    wert       VARCHAR(200) NOT NULL
);
