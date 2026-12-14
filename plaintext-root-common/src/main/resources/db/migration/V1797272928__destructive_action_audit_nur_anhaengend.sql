-- Karte 2888: Das generische Audit-Log destruktiver Aktionen (destructive_action_audit,
-- angelegt in V1784705858) ist anhaengend. Befund clau-0513 in Karte 2876 (14.12.2026): Admin
-- (und Root) konnten Eintraege ueber die generische Datenverwaltung loeschen — damit kann ein
-- Admin (oder ein kompromittiertes Admin-Token) Spuren eigener Aenderungen entfernen.
--
-- Diese Migration zieht die Sperre auf Datenbankebene nach (Verteidigung in der Tiefe,
-- UI- und Service-Sperre in plaintext-root-jpa): UPDATE und DELETE auf der Tabelle werden
-- mit einer eindeutigen Exception abgewiesen. Geschrieben wird weiterhin nur per INSERT
-- ueber DestructiveActionAuditService.logDestructiveAction. Reaktivierbar nur von Hand per
-- DROP TRIGGER trg_destructive_action_audit_anhaengend ON destructive_action_audit.
--
-- PostgreSQL-Syntax (alle Apps dieser Familie laufen auf Postgres). Die Funktion ist
-- bewusst generisch benannt pro Datenbank; CREATE OR REPLACE + DROP TRIGGER IF EXISTS
-- machen die Migration idempotent.

CREATE OR REPLACE FUNCTION destructive_action_audit_anhaengend() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'destructive_action_audit ist anhaengend: % ist nicht erlaubt (Karte 2888)', TG_OP;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_destructive_action_audit_anhaengend ON destructive_action_audit;

CREATE TRIGGER trg_destructive_action_audit_anhaengend
    BEFORE UPDATE OR DELETE ON destructive_action_audit
    FOR EACH ROW EXECUTE FUNCTION destructive_action_audit_anhaengend();
