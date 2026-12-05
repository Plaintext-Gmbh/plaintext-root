/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.Period;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Karte 2571: Einstellungen des Lösch-Lebenszyklus (Entscheide Daniel 28.11.2026 11:19). */
@Data
@ConfigurationProperties(prefix = "plaintext.loeschung")
public class LoeschungProperties {

    /** Aus = der Lauf rechnet und zeigt nur, verschickt nichts und löscht nichts. */
    private boolean aktiv = false;

    /**
     * Nur Mandanten mit diesem Namen sind Kundenmandanten. Selbstregistrierung: früher {@code k} + 10 Zeichen
     * (Karte 2554), seit root 3.102 die E-Mail-Adresse mit @ und . als - (Karte 2596, {@code a@b.ch} → {@code a-b-ch},
     * also mindestens zwei -). Schutz vor dem Schlimmsten: Betreiber- und Systemmandanten passen nie darauf.
     */
    private String mandantMuster = "k[a-z0-9]{10}|[a-z0-9_]+(-[a-z0-9_]+){2,}";

    /** Zusätzlich nie anfassen, auch wenn sie auf das Muster passten. */
    private List<String> nieLoeschen = new ArrayList<>(List.of("default", "plaintext"));

    /** Nach dieser Zeit wird angefragt (Inaktivität, Gratis ohne Bezahlung, nach einer Kündigung). */
    private Period frist = Period.ofMonths(3);

    /** So lange hat der Kunde nach der Anfrage Zeit, das Gratis-Konto zu verlängern. */
    private Duration bedenkzeit = Duration.ofDays(3);

    private boolean inaktivitaet = true;
    private boolean gratisOhneBezahlung = true;
    private boolean kuendigung = true;

    /** Einstellung je Mandant mit dem Ende der bezahlten Laufzeit (Merkmal der Modul-Ablage, Karte 2557). */
    private String bezahltBisSchluessel = "praesentation.unbegrenzt.bis";

    /** Mandant und Mailkonto, über die die Mails gehen (Betreiber, Absender hallo@). */
    private String mailMandat = "default";
    private Long mailKonto;

    /** Öffentliche Adresse für den Knopf in der Mail; leer = {@code plaintext.baseurl}. */
    private String basisUrl = "";

    /** Grösser wird der Export nicht angehängt; dann wird nicht gelöscht und root sieht den Grund. */
    private long maxAnhangBytes = 20L * 1024 * 1024;

    // Karte 2587: Texte je Instanz (Mails und Verlängern-Seite). Die Vorgaben sind die von folien.
    /** Name des Angebots in den Mails. */
    private String produkt = "Plaintext Präsentationen";
    /** Adresse des Angebots (Mails, «wieder willkommen»). */
    private String produktUrl = "https://folien.plaintext.ch";
    /** Wie das Konto heisst («Gratis-Konto», «Konto»). */
    private String konto = "Gratis-Konto";
    /** Was der Export enthält, als Satzteil: «… schicken wir Ihnen <exportInhalt> per E-Mail». */
    private String exportInhalt = "alle Foliensätze als PowerPoint-Dateien";
    private String exportDatei = "praesentationen.zip";
    private String offboardingBetreff = "Ihre Präsentationen und die Löschung Ihres Kontos";
    /**
     * Karte 2587 (shorts, Wunsch Daniel): eine Anmeldung nach der Anfrage nimmt sie zurück, die Frist beginnt neu.
     * Vorgabe aus: bei folien entscheidet allein der Knopf in der Mail.
     */
    private boolean anmeldungNimmtAnfrageZurueck = false;

    /**
     * Karte 2588: Texte in weiteren Sprachen (en, fr, it); Deutsch sind die Felder oben. Ein Empfänger, dessen Sprache
     * hier fehlt, bekommt die Mail deutsch. Fehlt ein Feld, gilt das deutsche.
     */
    private Map<String, Texte> sprachen = new LinkedHashMap<>();

    /** Die sprachabhängigen Texte einer Instanz. */
    @Data
    public static class Texte {
        private String konto;
        private String exportInhalt;
        private String offboardingBetreff;
    }
}
