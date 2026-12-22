-- contract: nach 3.182.0
-- Karte 3054: zwei gleichzeitige erste Aufrufe legten die Konfiguration eines Mandats doppelt an, danach HTTP 500 auf
-- jeder Seite des Mandats. Es bleibt je Mandat die Zeile mit den meisten Eintraegen (bei Gleichstand die Whitelist,
-- dann die aelteste). Eintraege der anderen Zeilen mit demselben Modus kommen dazu, die mit anderem Modus fallen weg.
-- Rueckweg: DROP INDEX ux_mandate_menu_config_mandate_name; alter Code laeuft auch mit dem Index.
CREATE TEMP TABLE menu_rang ON COMMIT DROP AS
SELECT c.id,
       coalesce(c.is_whitelist_mode, FALSE) AS whitelist,
       first_value(c.id) OVER w AS bleibt,
       first_value(coalesce(c.is_whitelist_mode, FALSE)) OVER w AS bleibt_whitelist
FROM mandate_menu_config c
LEFT JOIN (SELECT config_id, count(*) AS anzahl FROM mandate_hidden_menus GROUP BY config_id) h ON h.config_id = c.id
WINDOW w AS (PARTITION BY c.mandate_name
             ORDER BY coalesce(h.anzahl, 0) DESC, coalesce(c.is_whitelist_mode, FALSE) DESC, c.id);

INSERT INTO mandate_hidden_menus (config_id, menu_title)
SELECT DISTINCT r.bleibt, m.menu_title
FROM menu_rang r
JOIN mandate_hidden_menus m ON m.config_id = r.id
WHERE r.id <> r.bleibt AND r.whitelist = r.bleibt_whitelist
  AND NOT EXISTS (SELECT 1 FROM mandate_hidden_menus v WHERE v.config_id = r.bleibt AND v.menu_title = m.menu_title);

DELETE FROM mandate_hidden_menus WHERE config_id IN (SELECT id FROM menu_rang WHERE id <> bleibt);
DELETE FROM mandate_menu_config WHERE id IN (SELECT id FROM menu_rang WHERE id <> bleibt);

CREATE UNIQUE INDEX ux_mandate_menu_config_mandate_name ON mandate_menu_config (mandate_name);
