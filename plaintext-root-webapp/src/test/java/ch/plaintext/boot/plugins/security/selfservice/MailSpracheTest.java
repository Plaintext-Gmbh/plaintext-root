/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.I18nProvider;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Karte 2612: Selbstbedienungs-Mails Absatz für Absatz übersetzt, Fehlendes bleibt Deutsch. */
class MailSpracheTest {

    private static final String BODY = """
            Hallo,

            jemand hat mit dieser E-Mail-Adresse ein Konto angefragt.
            Bestätigen Sie die Adresse über den folgenden Link
            (gültig für {stunden} Stunden):

            {link}
            """;

    private final I18nProvider i18n = mock(I18nProvider.class);

    @Test
    void absatzweiseUebersetztUndPlatzhalterBleiben() {
        Map<String, String> en = Map.of("Hallo,", "Hello,",
                "jemand hat mit dieser E-Mail-Adresse ein Konto angefragt. Bestätigen Sie die Adresse über den folgenden Link "
                        + "(gültig für {stunden} Stunden):", "Confirm (valid for {stunden} hours):");
        when(i18n.isI18nEnabled()).thenReturn(true);
        when(i18n.translate(anyString(), org.mockito.ArgumentMatchers.eq("en")))
                .thenAnswer(a -> en.getOrDefault(a.<String>getArgument(0), "X_" + a.getArgument(0)));
        assertThat(MailSprache.uebersetze(i18n, BODY, "en"))
                .isEqualTo("Hello,\n\nConfirm (valid for {stunden} hours):\n\n{link}\n");
    }

    @Test
    void deutschUnveraendert() {
        when(i18n.isI18nEnabled()).thenReturn(true);
        assertThat(MailSprache.uebersetze(i18n, BODY, "de")).isSameAs(BODY);
        assertThat(MailSprache.uebersetze(null, BODY, "fr")).isSameAs(BODY);
    }
}
