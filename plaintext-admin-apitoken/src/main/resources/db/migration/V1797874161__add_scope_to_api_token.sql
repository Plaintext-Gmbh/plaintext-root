-- Karte 2992: Erneuern stellte das Token ohne Scope aus (Claim fehlt -> Filter gibt nur READ, 403).
-- Die Zeile kannte den Scope nicht, darum konnte das Erneuern ihn nicht übernehmen.
--
-- NULLABLE mit Absicht: Bestandszeilen bleiben unberührt (Auftrag). NULL heisst "ohne Scope-Claim
-- ausgestellt"; ein Erneuern solcher Zeilen bleibt ohne Claim (fail-closed READ wie bisher).
ALTER TABLE api_token ADD COLUMN IF NOT EXISTS scope VARCHAR(20);
