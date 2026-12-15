/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.MandantDaten;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.mailtemplate.IMailTemplateProvider;
import ch.plaintext.mailversand.MailAttachment;
import ch.plaintext.mailversand.MailSender;
import ch.plaintext.settings.ISettingsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Karte 2571 (Presenter, Karte 2565 Punkt 6, Entscheid Daniel 28.11.2026 11:19): nach drei Monaten fragt eine Mail,
 * ob das Gratis-Konto bleiben soll (Knopf «verlängern»). Ohne Antwort kommt drei Tage später das Offboarding: eine
 * Mail mit allen Foliensätzen als PowerPoint, danach werden Konto, Daten und Mandant gelöscht.
 *
 * <p>Schutz vor Datenverlust: gelöscht wird nur, wenn die Offboarding-Mail mit dem Export versandt ist; ein Fehler
 * im Export, beim Versand oder ein zu grosser Anhang lässt alles stehen und steht im Protokoll.
 */
@Slf4j
@OhneAltesModul
@Service
public class LoeschungDienst {

    private static final ZoneId ZUERICH = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZUERICH);
    private static final SecureRandom ZUFALL = new SecureRandom();

    /** Eine Zeile der Root-Seite. */
    public record Uebersicht(LoeschungSpeicher.Zeile zeile, int benutzer, Instant bezahltBis,
                             Optional<Fristen.Faellig> naechster) { }

    private final LoeschungSpeicher speicher;
    private final MandantLoescher loescher;
    private final LoeschungProperties p;
    private final JdbcTemplate jdbc;
    private final PlaintextSecurity security;
    private final ObjectProvider<ISettingsService> einstellungen;
    private final ObjectProvider<MailSender> mail;
    private final ObjectProvider<MandantDaten> module;
    private final Environment umgebung;
    private final ObjectProvider<IMailTemplateProvider> vorlagen;
    private final ObjectProvider<UserPrefsSimpleStorage> benutzerEinstellungen;

    public LoeschungDienst(LoeschungSpeicher speicher, MandantLoescher loescher, LoeschungProperties p, JdbcTemplate jdbc,
                           PlaintextSecurity security, ObjectProvider<ISettingsService> einstellungen,
                           ObjectProvider<MailSender> mail, ObjectProvider<MandantDaten> module, Environment umgebung,
                           ObjectProvider<IMailTemplateProvider> vorlagen,
                           ObjectProvider<UserPrefsSimpleStorage> benutzerEinstellungen) {
        this.speicher = speicher;
        this.loescher = loescher;
        this.p = p;
        this.jdbc = jdbc;
        this.security = security;
        this.einstellungen = einstellungen;
        this.mail = mail;
        this.module = module;
        this.umgebung = umgebung;
        this.vorlagen = vorlagen;
        this.benutzerEinstellungen = benutzerEinstellungen;
    }

    /** Nur selbst registrierte Kundenmandanten; Betreiber- und Systemmandanten nie. */
    public boolean istKunde(String m) {
        return m != null && m.matches(p.getMandantMuster()) && p.getNieLoeschen().stream().noneMatch(m::equalsIgnoreCase);
    }

    /** Alle Kundenmandanten mit Stand und nächster Frist (für die Root-Seite und den Lauf). */
    public List<Uebersicht> uebersicht(Instant jetzt) {
        for (String m : jdbc.queryForList("SELECT mandate_name FROM mandate_menu_config", String.class)) {
            if (istKunde(m)) {
                speicher.sichere(m, jetzt);
            }
        }
        List<Uebersicht> ret = new ArrayList<>();
        for (LoeschungSpeicher.Zeile z : speicher.alle()) {
            if (!istKunde(z.kunde())) {
                continue;
            }
            Instant bezahlt = bezahltBis(z.kunde());
            Optional<Fristen.Faellig> f = z.geloescht() != null || z.ausgenommen() ? Optional.empty()
                    : Fristen.naechster(stand(z, bezahlt), p, jetzt);
            ret.add(new Uebersicht(z, z.geloescht() == null ? benutzer(z.kunde()).size() : 0, bezahlt, f));
        }
        return ret;
    }

    /** Der tägliche Lauf. Mit {@code aktiv=false} wird nur gerechnet. */
    public List<String> lauf(Instant jetzt) {
        List<String> bericht = new ArrayList<>();
        for (Uebersicht u : uebersicht(jetzt)) {
            LoeschungSpeicher.Zeile z = u.zeile();
            if (z.geloescht() != null || z.ausgenommen()) {
                continue;
            }
            try {
                schritt(u, jetzt, bericht);
            } catch (RuntimeException e) {
                // Ein Mandant mit Fehler haelt die anderen nicht auf; der Grund steht in seinem Protokoll.
                bericht.add(z.kunde() + ": FEHLER " + e.getMessage());
                speicher.protokoll(z.kunde(), DATUM.format(jetzt) + " Fehler: " + e.getMessage());
            }
        }
        log.info("Loeschung: Lauf {} (aktiv={}): {}", jetzt, p.isAktiv(), bericht);
        return bericht;
    }

    private void schritt(Uebersicht u, Instant jetzt, List<String> bericht) {
        LoeschungSpeicher.Zeile z = u.zeile();
        boolean faellig = u.naechster().filter(f -> !f.am().isAfter(jetzt)).isPresent();
        // Eine Anfrage (auch die von root ausgeloeste) faellt nur weg, wenn inzwischen bezahlt ist; sonst entscheidet
        // der Knopf in der Mail. Eine Anmeldung setzt nur die Frist VOR der Anfrage zurueck.
        boolean bezahlt = u.bezahltBis() != null && u.bezahltBis().isAfter(jetzt);
        String k = z.kunde();
        if (z.angefragt() == null) {
            if (faellig) {
                if (p.isAktiv()) {
                    frageAn(k, jetzt);
                }
                bericht.add(k + ": Anfrage (" + u.naechster().get().ausloeser() + ")");
            }
            return;
        }
        if (p.isAnmeldungNimmtAnfrageZurueck() && z.letzteAnmeldung() != null
                && z.letzteAnmeldung().isAfter(z.angefragt())) {
            anfrageZurueck(k, jetzt, " Anfrage zurückgenommen (angemeldet)");
            bericht.add(k + ": Anfrage zurueckgenommen (angemeldet)");
        } else if (bezahlt) {
            anfrageZurueck(k, jetzt, " Anfrage zurückgenommen");
            bericht.add(k + ": Anfrage zurueckgenommen (bezahlt)");
        } else if (!z.angefragt().plus(p.getBedenkzeit()).isAfter(jetzt)) {
            if (p.isAktiv()) {
                offboarding(k, jetzt);
            }
            bericht.add(k + ": Offboarding");
        }
    }

    private void anfrageZurueck(String kunde, Instant jetzt, String text) {
        if (p.isAktiv()) {
            speicher.anfrageZurueck(kunde);
            speicher.protokoll(kunde, DATUM.format(jetzt) + text);
        }
    }

    // ---------- Schritte (auch einzeln von der Root-Seite) ----------

    /** Schickt die Anfrage mit dem Knopf «Gratis-Konto verlängern» an alle Personen des Mandanten. */
    public void frageAn(String kunde, Instant jetzt) {
        pruefeKunde(kunde);
        String token = zufall();
        speicher.angefragt(kunde, jetzt, hash(token));
        String link = basis() + LoeschungController.PFAD + "?t=" + token;
        String bis = DATUM.format(jetzt.plus(p.getBedenkzeit()));
        sende(kunde, s -> anfrage(p, s, "de".equals(s) ? link : link + "&l=" + s, bis), List.of());
        speicher.protokoll(kunde, DATUM.format(jetzt) + " Anfrage verschickt");
    }

    /** Export per Mail, danach Löschung. Ohne versandten Export wird nicht gelöscht. */
    public Map<String, Integer> offboarding(String kunde, Instant jetzt) {
        pruefeKunde(kunde);
        List<String> personen = benutzer(kunde);
        List<String> bleiben = loescher.auchAnderswo(kunde, personen);
        byte[] zip = export(kunde);
        if (zip.length > p.getMaxAnhangBytes()) {
            speicher.protokoll(kunde, DATUM.format(jetzt) + " NICHT gelöscht: Export " + zip.length / 1024 / 1024
                    + " MB ist zu gross für eine Mail (Root: von Hand übergeben)");
            throw new IllegalStateException("Export zu gross: " + zip.length + " Bytes");
        }
        sende(kunde, s -> offboardingMail(p, s), List.of(new MailAttachment(p.getExportDatei(), "application/zip", zip)));
        speicher.protokoll(kunde, DATUM.format(jetzt) + " Offboarding-Mail mit Export verschickt (" + zip.length / 1024 + " KB)");
        List<String> weg = personen.stream().filter(b -> !bleiben.contains(b)).toList();
        Map<String, Integer> protokoll = loescher.loesche(kunde, weg);
        speicher.geloescht(kunde, jetzt);
        speicher.protokoll(kunde, DATUM.format(jetzt) + " gelöscht: " + protokoll.values().stream().mapToInt(Integer::intValue).sum()
                + " Einträge, " + weg.size() + " Konto/Konten" + (bleiben.isEmpty() ? "" : ", " + bleiben.size()
                + " Konto/Konten bleiben (auch in anderem Mandanten)"));
        return protokoll;
    }

    /** Karte 2587: Anfrage-Mail (deutsch); mit den Vorgaben wortgleich wie bisher bei folien. */
    static String anfrageText(LoeschungProperties p, String link, String bis) {
        LoeschungTexte.Vorlage v = LoeschungTexte.anfrage("de");
        return LoeschungTexte.ersetze(v.text(), anfragePlatzhalter(p, "de", link, bis));
    }

    private static Map<String, String> anfragePlatzhalter(LoeschungProperties p, String s, String link, String bis) {
        Map<String, String> m = LoeschungTexte.platzhalter(s, p);
        m.put("link", link);
        m.put("bis", bis);
        m.put("anmelden", LoeschungTexte.anmelden(s, p));
        return m;
    }

    /** Karte 2588: Anfrage in Sprache {@code s}; Admin | Mailtexte überschreibt sie unter {@code loeschung.anfrage.<s>}. */
    private IMailTemplateProvider.RenderedMail anfrage(LoeschungProperties p, String s, String link, String bis) {
        LoeschungTexte.Vorlage v = LoeschungTexte.anfrage(s);
        return render("loeschung.anfrage." + s, v.betreff(), v.text(), anfragePlatzhalter(p, s, link, bis));
    }

    /** Karte 2588: Offboarding in Sprache {@code s}, überschreibbar unter {@code loeschung.offboarding.<s>}. */
    private IMailTemplateProvider.RenderedMail offboardingMail(LoeschungProperties p, String s) {
        return render("loeschung.offboarding." + s, LoeschungTexte.texte(s, p).getOffboardingBetreff(),
                LoeschungTexte.offboarding(s), LoeschungTexte.platzhalter(s, p));
    }

    private IMailTemplateProvider.RenderedMail render(String schluessel, String betreff, String text, Map<String, String> m) {
        IMailTemplateProvider v = vorlagen.getIfAvailable();
        if (v != null) {
            return v.render(p.getMailMandat(), schluessel, betreff, text, m);
        }
        return new IMailTemplateProvider.RenderedMail(LoeschungTexte.ersetze(betreff, m), LoeschungTexte.ersetze(text, m));
    }

    /** Sprache des Empfängers aus seinen Benutzereinstellungen; ohne Eintrag die Vorgabe der Instanz. */
    String spracheVon(String adresse) {
        UserPrefsSimpleStorage st = benutzerEinstellungen.getIfAvailable();
        UserPreference u = null;
        try {
            u = st == null ? null : st.findByUniqueId(adresse);
        } catch (RuntimeException e) {
            log.warn("Loeschung: Sprache von {} nicht lesbar: {}", Log.mail(adresse), e.getMessage());
        }
        String s = u != null && u.getLanguage() != null ? u.getLanguage() : umgebung.getProperty("plaintext.i18n.default-language", "de");
        return LoeschungTexte.sprache(s, p);
    }

    static String host(LoeschungProperties p) {
        return p.getProduktUrl().replaceFirst("^https?://", "").replaceFirst("/.*$", "");
    }

    public LoeschungProperties einstellungen() {
        return p;
    }

    /** Der Knopf aus der Mail. */
    public boolean verlaengere(String token, Instant jetzt) {
        if (token == null || token.isBlank()) {
            return false;
        }
        Optional<String> kunde = speicher.verlaengere(hash(token), jetzt);
        kunde.ifPresent(k -> speicher.protokoll(k, DATUM.format(jetzt) + " vom Kunden verlängert"));
        return kunde.isPresent();
    }

    public void kuendigung(String kunde, Instant am) {
        pruefeKunde(kunde);
        speicher.kuendigung(kunde, am);
        speicher.protokoll(kunde, DATUM.format(Instant.now()) + (am == null ? " Kündigung zurückgenommen" : " Kündigung erfasst"));
    }

    public void ausnehmen(String kunde, boolean ja) {
        pruefeKunde(kunde);
        speicher.ausnehmen(kunde, ja);
    }

    // ---------- Hilfen ----------

    byte[] export(String kunde) {
        Map<String, byte[]> dateien = new LinkedHashMap<>();
        for (MandantDaten m : module.orderedStream().toList()) {
            m.exportiere(kunde).forEach((name, inhalt) -> dateien.put(m.modul() + "/" + name, inhalt));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : dateien.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
            if (dateien.isEmpty()) {
                z.putNextEntry(new ZipEntry("LIESMICH.txt"));
                z.write("Ihr Konto enthielt keine Foliensätze.\n".getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /** Je Empfänger in seiner Sprache ({@link #spracheVon}). */
    private void sende(String kunde, Function<String, IMailTemplateProvider.RenderedMail> mailIn, List<MailAttachment> anhang) {
        MailSender m = mail.getIfAvailable();
        if (m == null || p.getMailKonto() == null) {
            throw new IllegalStateException("Kein Mailversand eingerichtet (plaintext.loeschung.mail-konto)");
        }
        List<String> an = benutzer(kunde);
        if (an.isEmpty()) {
            throw new IllegalStateException("Mandant " + kunde + " hat keine Person mit Adresse");
        }
        for (String adresse : an) {
            IMailTemplateProvider.RenderedMail r = mailIn.apply(spracheVon(adresse));
            m.sendWithAttachments(p.getMailKonto(), p.getMailMandat(), null, adresse, r.betreff(), r.body(), anhang);
        }
    }

    List<String> benutzer(String kunde) {
        return security.getUsersForMandat(kunde).stream().filter(b -> b != null && b.contains("@")).toList();
    }

    private Instant bezahltBis(String kunde) {
        ISettingsService s = einstellungen.getIfAvailable();
        LocalDateTime bis = s == null ? null : s.getDate(p.getBezahltBisSchluessel(), kunde);
        return bis == null ? null : bis.atZone(ZUERICH).toInstant();
    }

    static Fristen.Stand stand(LoeschungSpeicher.Zeile z, Instant bezahltBis) {
        return new Fristen.Stand(z.erfasst(), z.letzteAnmeldung(), z.gekuendigt(), z.verlaengert(), bezahltBis);
    }

    private void pruefeKunde(String kunde) {
        if (!istKunde(kunde)) {
            throw new IllegalArgumentException("Kein Kundenmandant: " + kunde);
        }
        speicher.zeile(kunde).filter(z -> z.geloescht() == null)
                .orElseThrow(() -> new IllegalStateException("Mandant unbekannt oder schon geloescht: " + kunde));
    }

    private String basis() {
        String b = p.getBasisUrl() == null || p.getBasisUrl().isBlank() ? umgebung.getProperty("plaintext.baseurl", "") : p.getBasisUrl();
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String zufall() {
        byte[] b = new byte[24];
        ZUFALL.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
