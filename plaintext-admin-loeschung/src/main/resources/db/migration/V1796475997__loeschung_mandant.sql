-- Karte 2588: Lösch-Lebenszyklus in der Hülle (vorher plaintext-modul-loeschung, dort V1795866263, Karte 2571).
-- Gleiche Tabelle wie im Modul: wo das Modul lief (folien, shorts), besteht sie schon und bleibt mit ihrem Stand;
-- sonst entsteht sie hier. Bewusst OHNE Spalte "mandat": die Löschung räumt jede Tabelle mit dieser Spalte weg,
-- diese Zeile soll als Nachweis bleiben (keine Personendaten).
CREATE TABLE IF NOT EXISTS loeschung_mandant (
    kunde             TEXT PRIMARY KEY,
    erfasst           TIMESTAMP WITH TIME ZONE NOT NULL,
    letzte_anmeldung  TIMESTAMP WITH TIME ZONE,
    gekuendigt        TIMESTAMP WITH TIME ZONE,
    verlaengert       TIMESTAMP WITH TIME ZONE,
    angefragt         TIMESTAMP WITH TIME ZONE,
    token_hash        TEXT,
    ausgenommen       BOOLEAN NOT NULL DEFAULT FALSE,
    geloescht         TIMESTAMP WITH TIME ZONE,
    protokoll         TEXT NOT NULL DEFAULT ''
);
