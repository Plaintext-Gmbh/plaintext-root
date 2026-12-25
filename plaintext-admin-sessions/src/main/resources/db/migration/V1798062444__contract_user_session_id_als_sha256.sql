-- contract: nach 3.185.0
-- Karte 3050: Zeilen aus der Zeit vor HttpSessionRegistry.hash halten die Sitzungs-ID im Klartext. Erst ein Release nach dem neuen
-- Code, weil der alte Slot beim Umschalten noch Klartext schreibt. Fertige Pruefwerte haben 64 Zeichen, eine Sitzungs-ID 32.
-- Rueckweg: keiner noetig, die Sitzungen dieser Zeilen endeten mit dem Neustart.
UPDATE user_session SET session_id = encode(sha256(convert_to(session_id, 'UTF8')), 'hex') WHERE length(session_id) <> 64;
