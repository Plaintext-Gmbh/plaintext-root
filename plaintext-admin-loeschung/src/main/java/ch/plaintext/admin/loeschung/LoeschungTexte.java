/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import java.time.Period;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Karte 2588: Mailtexte des Lösch-Lebenszyklus je Sprache (de, en, fr, it). Reine Texte ohne Spring, damit sie
 * vollständig getestet sind.
 *
 * <p>Geschrieben wird in der Sprache des Empfängers (Benutzereinstellung), wenn die Instanz für sie Texte hat:
 * Deutsch immer (die Felder von {@link LoeschungProperties}), die übrigen nur mit
 * {@code plaintext.loeschung.sprachen.<sprache>.*}, sonst bliebe ein deutscher Kontoname in einer englischen Mail.
 * Jede Instanz kann Betreff und Text zusätzlich unter Admin | Mailtexte überschreiben, Schlüssel
 * {@code loeschung.anfrage.<sprache>} und {@code loeschung.offboarding.<sprache>}, mit den Platzhaltern unten.
 *
 * <p>Platzhalter: {@code {konto} {produkt} {host} {dauer} {grund} {weitere} {link} {anmelden} {bis} {exportInhalt}
 * {exportDatei} {produktUrl}}.
 */
public final class LoeschungTexte {

    static final Set<String> SPRACHEN = Set.of("de", "en", "fr", "it");

    /** Betreff und Text einer Mail mit Platzhaltern. */
    public record Vorlage(String betreff, String text) { }

    private LoeschungTexte() {
    }

    /** Die Sprache, in der geschrieben wird: die gewünschte, wenn die Instanz Texte dafür hat, sonst Deutsch. */
    static String sprache(String gewuenscht, LoeschungProperties p) {
        String s = gewuenscht == null ? "" : gewuenscht.strip().toLowerCase(java.util.Locale.ROOT);
        return SPRACHEN.contains(s) && p.getSprachen().containsKey(s) ? s : "de";
    }

    /** Konto, Exportinhalt und Offboarding-Betreff in der Sprache {@code s}; fehlende Felder aus den deutschen. */
    static LoeschungProperties.Texte texte(String s, LoeschungProperties p) {
        LoeschungProperties.Texte t = new LoeschungProperties.Texte();
        LoeschungProperties.Texte eigen = "de".equals(s) ? null : p.getSprachen().get(s);
        t.setKonto(eigen != null && eigen.getKonto() != null ? eigen.getKonto() : p.getKonto());
        t.setExportInhalt(eigen != null && eigen.getExportInhalt() != null ? eigen.getExportInhalt() : p.getExportInhalt());
        t.setOffboardingBetreff(eigen != null && eigen.getOffboardingBetreff() != null ? eigen.getOffboardingBetreff()
                : p.getOffboardingBetreff());
        return t;
    }

    /** Platzhalter, die Anfrage und Offboarding gemeinsam haben. */
    static Map<String, String> platzhalter(String s, LoeschungProperties p) {
        LoeschungProperties.Texte t = texte(s, p);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("konto", t.getKonto());
        m.put("produkt", p.getProdukt());
        m.put("host", LoeschungDienst.host(p));
        m.put("produktUrl", p.getProduktUrl());
        m.put("exportInhalt", t.getExportInhalt());
        m.put("exportDatei", p.getExportDatei());
        m.put("dauer", dauer(s, p.getFrist(), true));
        m.put("weitere", weitere(s, p.getFrist()));
        m.put("grund", grund(s, p.isGratisOhneBezahlung()));
        return m;
    }

    static String ersetze(String text, Map<String, String> platzhalter) {
        String r = text;
        for (Map.Entry<String, String> e : platzhalter.entrySet()) {
            r = r.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return r;
    }

    // ---------- Fristen in Worten ----------

    /** «seit drei Monaten» (de, Dativ), «3 months», «3 mois», «3 mesi». */
    static String dauer(String s, Period f, boolean dativ) {
        if ("de".equals(s)) {
            return Fristen.dauer(f, dativ);
        }
        int m = (int) f.toTotalMonths();
        if (f.getDays() == 0 && m >= 1) {
            return switch (s) {
                case "en" -> m == 1 ? "one month" : m + " months";
                case "fr" -> m == 1 ? "un mois" : m + " mois";
                default -> m == 1 ? "un mese" : m + " mesi";
            };
        }
        long t = m * 30L + f.getDays();
        return switch (s) {
            case "en" -> t + (t == 1 ? " day" : " days");
            case "fr" -> t + (t == 1 ? " jour" : " jours");
            default -> t + (t == 1 ? " giorno" : " giorni");
        };
    }

    /** «weitere drei Monate», «another month»/«another 3 months», «3 mois de plus», «altri 3 mesi». */
    static String weitere(String s, Period f) {
        return switch (s) {
            case "de" -> Fristen.weitere(f);
            case "en" -> f.toTotalMonths() == 1 && f.getDays() == 0 ? "another month" : "another " + dauer(s, f, false);
            case "fr" -> dauer(s, f, false) + " de plus";
            default -> (f.toTotalMonths() == 1 && f.getDays() == 0 ? "un altro mese" : "altri " + dauer(s, f, false));
        };
    }

    static String grund(String s, boolean gratisOhneBezahlung) {
        return switch (s) {
            case "de" -> gratisOhneBezahlung ? "ohne Bezahlung\noder Anmeldung" : "ohne Anmeldung";
            case "en" -> gratisOhneBezahlung ? "without payment\nor sign-in" : "without sign-in";
            case "fr" -> gratisOhneBezahlung ? "sans paiement\nni connexion" : "sans connexion";
            default -> gratisOhneBezahlung ? "senza pagamento\nné accesso" : "senza accesso";
        };
    }

    /** Der Satz «oder melden Sie sich an» (nur mit {@code anmeldung-nimmt-anfrage-zurueck}), sonst leer. */
    static String anmelden(String s, LoeschungProperties p) {
        if (!p.isAnmeldungNimmtAnfrageZurueck()) {
            return "";
        }
        String url = p.getProduktUrl() + "/login.html";
        return "\n" + switch (s) {
            case "de" -> "Oder melden Sie sich einfach an, dann bleibt es ebenfalls bestehen: ";
            case "en" -> "Or simply sign in, and it will be kept as well: ";
            case "fr" -> "Ou connectez-vous simplement, il sera également conservé : ";
            default -> "Oppure acceda semplicemente, e anche così verrà mantenuto: ";
        } + url + "\n";
    }

    // ---------- Vorlagen ----------

    static Vorlage anfrage(String s) {
        return switch (s) {
            case "en" -> new Vorlage("Your {konto} at {produkt}: extend?", """
                    Hello

                    Your {konto} at {produkt} ({host}) has been {grund} for {dauer}, or it was cancelled. Would you like to keep it?
                    Then extend it by {weitere} with one click:

                    {link}
                    {anmelden}
                    If you do nothing, on {bis} we will send you {exportInhalt} by e-mail and then delete
                    your account with all its content.

                    Kind regards
                    Plaintext GmbH, hallo@plaintext.ch
                    """);
            case "fr" -> new Vorlage("Votre {konto} sur {produkt} : prolonger ?", """
                    Bonjour

                    Votre {konto} sur {produkt} ({host}) est {grund} depuis {dauer}, ou il a été résilié. Souhaitez-vous le garder ?
                    Prolongez-le alors en un clic pour {weitere} :

                    {link}
                    {anmelden}
                    Sans réaction de votre part, nous vous enverrons le {bis} {exportInhalt} par e-mail, puis nous
                    supprimerons votre compte avec tout son contenu.

                    Meilleures salutations
                    Plaintext GmbH, hallo@plaintext.ch
                    """);
            case "it" -> new Vorlage("Il Suo {konto} su {produkt}: prolungare?", """
                    Buongiorno

                    Il Suo {konto} su {produkt} ({host}) è {grund} da {dauer}, oppure è stato disdetto. Desidera mantenerlo?
                    Allora lo prolunghi di {weitere} con un clic:

                    {link}
                    {anmelden}
                    Se non fa nulla, il {bis} Le invieremo {exportInhalt} per e-mail e poi cancelleremo
                    il Suo account con tutti i contenuti.

                    Cordiali saluti
                    Plaintext GmbH, hallo@plaintext.ch
                    """);
            default -> new Vorlage("Ihr {konto} bei {produkt}: verlängern?", """
                    Guten Tag

                    Ihr {konto} bei {produkt} ({host}) ist seit {dauer} {grund}, oder es wurde gekündigt. Möchten Sie es behalten?
                    Dann verlängern Sie es mit einem Klick um {weitere}:

                    {link}
                    {anmelden}
                    Tun Sie nichts, schicken wir Ihnen am {bis} {exportInhalt} per E-Mail und löschen
                    danach Ihr Konto mit allen Inhalten.

                    Freundliche Grüsse
                    Plaintext GmbH, hallo@plaintext.ch
                    """);
        };
    }

    /** Offboarding: der Betreff kommt aus den Einstellungen ({@code offboarding-betreff}), hier nur der Text. */
    static String offboarding(String s) {
        return switch (s) {
            case "en" -> """
                    Hello

                    As announced, we are deleting your {konto} at {produkt} ({host}).
                    Attached you will find {exportInhalt} ({exportDatei}).

                    Your account, its content and your area are now being deleted. We keep invoices for ten years as required by law.
                    You are welcome back at any time: {produktUrl}

                    Kind regards
                    Plaintext GmbH, hallo@plaintext.ch
                    """;
            case "fr" -> """
                    Bonjour

                    Comme annoncé, nous supprimons votre {konto} sur {produkt} ({host}).
                    Vous trouverez en annexe {exportInhalt} ({exportDatei}).

                    Le compte, les contenus et votre espace sont maintenant supprimés. Nous conservons les factures dix ans, comme l’exige la loi.
                    Vous pouvez revenir à tout moment : {produktUrl}

                    Meilleures salutations
                    Plaintext GmbH, hallo@plaintext.ch
                    """;
            case "it" -> """
                    Buongiorno

                    Come annunciato, cancelliamo il Suo {konto} su {produkt} ({host}).
                    In allegato trova {exportInhalt} ({exportDatei}).

                    L’account, i contenuti e il Suo spazio vengono ora cancellati. Conserviamo le fatture per dieci anni, come previsto dalla legge.
                    Può tornare in qualsiasi momento: {produktUrl}

                    Cordiali saluti
                    Plaintext GmbH, hallo@plaintext.ch
                    """;
            default -> """
                    Guten Tag

                    wie angekündigt löschen wir Ihr {konto} bei {produkt} ({host}).
                    Im Anhang finden Sie {exportInhalt} ({exportDatei}).

                    Konto, Inhalte und Ihr Bereich werden jetzt gelöscht. Rechnungen bewahren wir nach Gesetz zehn Jahre auf.
                    Sie sind jederzeit wieder willkommen: {produktUrl}

                    Freundliche Grüsse
                    Plaintext GmbH, hallo@plaintext.ch
                    """;
        };
    }

    /** Texte der Seite «Konto verlängern» (Link aus der Mail, ohne Anmeldung). */
    record Seite(String frage, String bleibt, String knopf, String danke, String verlaengertBleibt, String zurAnmeldung,
                 String ungueltig, String ungueltigText) { }

    static Seite seite(String s) {
        return switch (s) {
            case "en" -> new Seite("Extend your {konto}?", "Your account at {produkt} will be kept for {weitere}.",
                    "Yes, extend account", "Thank you, your account has been extended.", "It will be kept for {weitere}.",
                    "Sign in", "This link is no longer valid.",
                    "It has already been used, or the account has been deleted in the meantime. Questions: hallo@plaintext.ch");
            case "fr" -> new Seite("Prolonger votre {konto} ?", "Votre compte sur {produkt} est conservé pour {weitere}.",
                    "Oui, prolonger le compte", "Merci, votre compte est prolongé.", "Il est conservé pour {weitere}.",
                    "Se connecter", "Ce lien n’est plus valable.",
                    "Il a déjà été utilisé, ou le compte a été supprimé entre-temps. Questions : hallo@plaintext.ch");
            case "it" -> new Seite("Prolungare il Suo {konto}?", "Il Suo account su {produkt} viene mantenuto per {weitere}.",
                    "Sì, prolungare l’account", "Grazie, il Suo account è stato prolungato.", "Viene mantenuto per {weitere}.",
                    "Accedi", "Questo link non è più valido.",
                    "È già stato usato, oppure l’account è stato cancellato nel frattempo. Domande: hallo@plaintext.ch");
            default -> new Seite("{konto} verlängern?", "Ihr Konto bei {produkt} bleibt {weitere} bestehen.",
                    "Ja, Konto verlängern", "Danke, Ihr Konto ist verlängert.", "Es bleibt {weitere} bestehen.",
                    "Zur Anmeldung", "Dieser Link ist nicht mehr gültig.",
                    "Er wurde schon benutzt, oder das Konto ist inzwischen gelöscht. Fragen: hallo@plaintext.ch");
        };
    }
}
