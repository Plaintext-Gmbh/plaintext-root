/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.I18nProvider;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Karte 2612: Standardtexte der Selbstbedienungs-Mails (Bestätigung, Passwort) in der Sprache der Seite, von der die
 * Anfrage kam ({@link SelfServiceController#sprache()}). Übersetzt wird Absatz für Absatz, Schlüssel = deutscher Absatz
 * mit zusammengefasstem Leerraum (Seed plaintext-root.csv). Fehlt eine Übersetzung, bleibt der deutsche Absatz.
 * Eine Vorlage des Mandanten in der Datenbank geht weiterhin vor.
 */
final class MailSprache {

    private MailSprache() {
    }

    static String uebersetze(I18nProvider i18n, String text, String sprache) {
        if (text == null || "de".equals(sprache) || i18n == null || !i18n.isI18nEnabled()) {
            return text;
        }
        return Arrays.stream(text.strip().split("\\n\\s*\\n"))
                .map(absatz -> {
                    String de = absatz.replaceAll("\\s+", " ").strip();
                    String t = i18n.translate(de, sprache);
                    return t == null || t.isBlank() || t.startsWith("X_") ? absatz.strip() : t;
                })
                .collect(Collectors.joining("\n\n", "", "\n"));
    }
}
