-- contract: nach 3.182.0
-- Karte 3054: zwei gleichzeitige erste Anmeldungen legten die Einstellungen eines Benutzers doppelt an, danach HTTP 500
-- auf jeder Seite. Es bleibt die am haeufigsten gespeicherte Zeile (version), bei Gleichstand die juengste.
-- Rueckweg: DROP INDEX ux_simple_storable_entity_unique_id; alter Code laeuft auch mit dem Index.
-- Ohne DELETE ... USING, weil die Demo diese Datei auf H2 ausfuehrt.
DELETE FROM simple_storable_entity
WHERE EXISTS (SELECT 1 FROM simple_storable_entity b
              WHERE b.unique_id = simple_storable_entity.unique_id
                AND (coalesce(b.version, 0), b.id) > (coalesce(simple_storable_entity.version, 0), simple_storable_entity.id));

CREATE UNIQUE INDEX ux_simple_storable_entity_unique_id ON simple_storable_entity (unique_id);
