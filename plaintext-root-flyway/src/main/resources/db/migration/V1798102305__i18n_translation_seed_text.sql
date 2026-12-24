-- Karte 3155: text of the seed file at the last import. Equal to translated_text = the entry follows the file,
-- otherwise it was maintained by hand. NULL = not compared yet; the next start fills it (I18nSeedImporter).
ALTER TABLE i18n_translation ADD COLUMN IF NOT EXISTS seed_text VARCHAR(500);
