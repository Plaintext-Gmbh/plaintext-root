-- Karte 3385: ein API-Token kann auf die MCP-Werkzeuge ausgewaehlter Module begrenzt werden.
-- Die Liste steht nur in der Zeile des Tokens: Erneuern uebernimmt sie, ueber das Token selbst ist sie nicht aenderbar.
--
-- NULLABLE mit Absicht: Bestandszeilen bleiben unberuehrt. NULL oder leer heisst «alle Module» wie bisher.
ALTER TABLE api_token ADD COLUMN IF NOT EXISTS mcp_module VARCHAR(2000);
