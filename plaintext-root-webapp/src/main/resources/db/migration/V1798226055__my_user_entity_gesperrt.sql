-- Karte 3243: gesperrtes Konto. Vorgabe FALSE, bestehende Konten bleiben offen; alter Code laeuft mit der Spalte weiter.
-- Rueckweg: ALTER TABLE my_user_entity DROP COLUMN gesperrt;
ALTER TABLE my_user_entity ADD COLUMN gesperrt BOOLEAN DEFAULT FALSE NOT NULL;
