/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.PlaintextSecurity;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Bean der Root-Seite {@code loeschung.xhtml} (Karte 2571). Jede Aktion prüft ROOT selbst, nicht nur das Menü. */
@OhneAltesModul
@Component
@Scope("request")
public class LoeschungBackingBean {

    public record Zeile(String kunde, int personen, String erfasst, String anmeldung, String bezahltBis, String gekuendigt,
                        String zustand, String naechster, boolean ausgenommen, boolean offen, String protokoll) { }

    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.of("Europe/Zurich"));

    private final LoeschungDienst dienst;
    private final LoeschungProperties p;
    private final PlaintextSecurity security;
    private String meldung;
    /** Unumkehrbar: die Löschung braucht den eingetippten Mandantennamen. */
    private String bestaetigung;

    public LoeschungBackingBean(LoeschungDienst dienst, LoeschungProperties p, PlaintextSecurity security) {
        this.dienst = dienst;
        this.p = p;
        this.security = security;
    }

    public boolean isAktiv() {
        return p.isAktiv();
    }

    public List<Zeile> getZeilen() {
        root();
        return dienst.uebersicht(Instant.now()).stream().map(u -> {
            LoeschungSpeicher.Zeile z = u.zeile();
            String zustand = z.geloescht() != null ? "gelöscht " + d(z.geloescht())
                    : z.ausgenommen() ? "ausgenommen"
                    : z.angefragt() != null ? "angefragt " + d(z.angefragt()) + ", Offboarding ab " + d(z.angefragt().plus(p.getBedenkzeit()))
                    : "aktiv";
            String naechster = u.naechster().map(f -> f.ausloeser() + " " + d(f.am())).orElse("–");
            return new Zeile(z.kunde(), u.benutzer(), d(z.erfasst()), d(z.letzteAnmeldung()), d(u.bezahltBis()),
                    d(z.gekuendigt()), zustand, naechster, z.ausgenommen(), z.geloescht() == null, z.protokoll());
        }).toList();
    }

    public void lauf() {
        root();
        List<String> b = dienst.lauf(Instant.now());
        meldung = (p.isAktiv() ? "Lauf ausgeführt: " : "Probelauf (aktiv=false), nichts verschickt: ") + (b.isEmpty() ? "nichts fällig" : String.join("; ", b));
    }

    public void anfragen(String kunde) {
        tue(() -> dienst.frageAn(kunde, Instant.now()), "Anfrage an " + kunde + " verschickt.");
    }

    public void offboarding(String kunde) {
        if (kunde == null || !kunde.equals(bestaetigung == null ? null : bestaetigung.strip())) {
            meldung = "Nicht gelöscht: bitte den Mandanten " + kunde + " ins Feld eintippen.";
            return;
        }
        tue(() -> dienst.offboarding(kunde, Instant.now()), "Offboarding für " + kunde + ": Export verschickt, Mandant gelöscht.");
    }

    public void kuendigen(String kunde) {
        tue(() -> dienst.kuendigung(kunde, Instant.now()), "Kündigung für " + kunde + " erfasst.");
    }

    public void kuendigungZurueck(String kunde) {
        tue(() -> dienst.kuendigung(kunde, null), "Kündigung für " + kunde + " zurückgenommen.");
    }

    public void ausnehmen(String kunde, boolean ja) {
        tue(() -> dienst.ausnehmen(kunde, ja), kunde + (ja ? " ausgenommen." : " nicht mehr ausgenommen."));
    }

    // Karte 3173: the buttons send the tenant of the clicked row; it is looked up among the open rows of the list only.

    public void anfragenBySchluessel() {
        mitZeile(z -> anfragen(z.kunde()));
    }

    public void offboardingBySchluessel() {
        mitZeile(z -> offboarding(z.kunde()));
    }

    public void kuendigenBySchluessel() {
        mitZeile(z -> kuendigen(z.kunde()));
    }

    public void kuendigungZurueckBySchluessel() {
        mitZeile(z -> kuendigungZurueck(z.kunde()));
    }

    public void ausnehmenBySchluessel() {
        // The button sends its target ("tenant|true"): a stale tab must not take the protection away again.
        String schluessel = ZeilenSchluessel.text();
        boolean ja = schluessel != null && schluessel.endsWith("|true");
        mitZeile(z -> z.kunde() + "|" + ja, z -> ausnehmen(z.kunde(), ja));
    }

    private void mitZeile(Consumer<Zeile> aktion) {
        mitZeile(Zeile::kunde, aktion);
    }

    private void mitZeile(Function<Zeile, String> schluessel, Consumer<Zeile> aktion) {
        meldung = null;
        getZeilen().stream().filter(z -> z.offen() && ZeilenSchluessel.ist(schluessel.apply(z))).findFirst()
                .ifPresentOrElse(aktion, ZeilenSchluessel::fehltMeldung);
    }

    public String getBestaetigung() {
        return bestaetigung;
    }

    public void setBestaetigung(String bestaetigung) {
        this.bestaetigung = bestaetigung;
    }

    public String getMeldung() {
        return meldung;
    }

    private void tue(Runnable r, String ok) {
        root();
        try {
            r.run();
            meldung = ok;
        } catch (RuntimeException e) {
            meldung = "Fehler: " + FacesMessages.grund(e);
        }
    }

    private void root() {
        if (!security.ifGranted("ROLE_ROOT")) {
            throw new SecurityException("Nur root");
        }
    }

    private static String d(Instant i) {
        return i == null ? "–" : D.format(i);
    }
}
