-- contract: nach 3.185.0
-- Karte 3050: wie contract_user_session_id_als_sha256, hier fuer die Historie der Impersonation. NULL bleibt NULL.
UPDATE impersonation_audit SET session_id = encode(sha256(convert_to(session_id, 'UTF8')), 'hex') WHERE length(session_id) <> 64;
