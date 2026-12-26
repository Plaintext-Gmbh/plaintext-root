/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.log;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class LogTest {

    @Test
    void maskiertNormaleAdresse() {
        assertEquals("v***@example.com", Log.mail("vorname.nachname@example.com"));
    }

    @Test
    void behaeltErstesZeichenUndVolleDomain() {
        assertEquals("m***@plaintext.ch", Log.mail("mail@plaintext.ch"));
    }

    @Test
    void einzelnesZeichenVorDemAt() {
        assertEquals("x***@example.com", Log.mail("x@example.com"));
    }

    @Test
    void nullBleibtNull() {
        assertNull(Log.mail(null));
    }

    @Test
    void leererStringBleibtLeer() {
        assertEquals("", Log.mail(""));
        assertEquals("   ", Log.mail("   "));
    }

    @Test
    void ohneAtWirdVollstaendigMaskiert() {
        assertEquals("***", Log.mail("keine-email-adresse"));
    }

    @Test
    void atAlsErstesZeichenWirdVollstaendigMaskiert() {
        // no local part to keep a character of -> full mask rather than an empty/odd result
        assertEquals("***", Log.mail("@example.com"));
    }

    @Test
    void istIdempotentGenugFuerWiederholtesLoggenDerselbenVariable() {
        String maskiert = Log.mail("vorname.nachname@example.com");
        assertEquals(maskiert, Log.mail("vorname.nachname@example.com"));
    }

    /** Karte 3264: made-up keys in the shapes the applications use. */
    @ParameterizedTest
    @CsvSource({
            "/carddav/Ab3dEf6hIj9kLmNoPqRsTuVwXyZ0123456789_-abcd/principals/, /carddav/Ab3d***/principals/",
            "/nosec/feuerwehr/kalender/Ab3dEf6hIj9kLmNoPqRsTuVwXyZ01234.ics, /nosec/feuerwehr/kalender/Ab3d***.ics",
            "/nosec/files/upload/Ab3dEf6hIj9kLmNoPqRsTuVwXyZ01234/00112233445566778899aabbccddeeff, /nosec/files/upload/Ab3d***/0011***",
            "/nosec/khost/01234567-89ab-cdef-0123-456789abcdef, /nosec/khost/0123***",
            "/x/eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJwcm9iZSJ9.c2lnbmF0dXI, /x/eyJh***",
            "/x/0123456789abcdef0123;jsessionid=***/y, /x/0123***;jsessionid=***/y",
            "/index.html;jsessionid=0123456789ABCDEF0123456789ABCDEF, /index.html;jsessionid=0123***",
            "/x/AbcDefGhiJklMnoPqrStuVwx, /x/AbcD***",
            "/ticket/AB12CD34EF56, /ticket/AB12***",
            "/ticket/AB12CD34EF56.pdf, /ticket/AB12***.pdf"})
    void kuerztSchluesselImPfad(String pfad, String erwartet) {
        assertEquals(erwartet, Log.pfad(pfad));
    }

    /** A link at the end of a sentence: the mail program takes the character along, the key is still valid. */
    @ParameterizedTest
    @ValueSource(strings = {".", "...", ",", ")", " ", ":", "@", "!", ".ics."})
    void satzzeichenNachDemSchluessel(String danach) {
        assertEquals("/x/Ab3d***" + danach, Log.pfad("/x/Ab3dEf6hIj9kLmNoPqRsTuVwXyZ01234" + danach));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/login.html", "/nosec/carddav/mad/addressbooks/default/123.vcf", "/postkontoTransaktionsfluss.html",
            "/serienevents-einstellungen.html", "/nosec/a/app/ch/plaintext/plaintext-modul-rechnungen/3.1.0/plaintext-modul-rechnungen-3.1.0.jar",
            "/jakarta.faces.resource/components.js.html", "/api/version"})
    void lesbarePfadeBleiben(String pfad) {
        assertEquals(pfad, Log.pfad(pfad));
    }

    /** Everybody can send such paths, the time must not grow with the square of the length. */
    @ParameterizedTest
    @ValueSource(strings = {"=", "/", "a=", "A", "aB", "/ticket/", "/Ab3dEf6hIj9kLmNoPqRsTu.a", ".abcdef", ";a="})
    void langePfadeKostenKeineZeit(String stueck) {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> Log.pfad("/" + stueck.repeat(200_000 / stueck.length()) + "!"));
    }

    @Test
    void pfadOhneAbfrageUndNull() {
        assertEquals("/login/ott", Log.pfad("/login/ott?token=geheim"));
        assertNull(Log.pfad(null));
    }
}
