/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.verbindung;

import ch.plaintext.freigabe.FreigabeScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Karte 3197: Vorlage für eine {@link VerbindungsQuelle}. Sie braucht nur {@code plaintext-root-interfaces} und keinen
 * angemeldeten Benutzer (hier gibt es keinen SecurityContext).
 */
class BeispielQuelleTest {

    private record Notiz(String mandat, String besitzer, long id, String titel, Instant faellig) {
    }

    /** Persönliche Notizen mit Fälligkeit; Vorlage zum Abschreiben. */
    private static class NotizQuelle implements VerbindungsQuelle {

        private final List<Notiz> notizen = new ArrayList<>();

        @Override
        public String typ() {
            return "notiz";
        }

        @Override
        public List<VerbindungsAngebot> angebote(String mandat, String person) {
            return List.of(new VerbindungsAngebot("faellig", "Notizen", FreigabeScope.PERSOENLICH));
        }

        @Override
        public List<VerbundenesElement> elemente(String ref, VerbindungsKontext k) {
            return notizen.stream().filter(n -> "faellig".equals(ref))
                    .filter(n -> n.mandat().equals(k.mandat()) && n.besitzer().equals(k.person()))
                    .map(n -> new VerbundenesElement(String.valueOf(n.id()), n.titel(), n.faellig(), null, false, false,
                            null, "notizen.html?id=" + n.id(), String.valueOf(n.hashCode())))
                    .toList();
        }
    }

    private static final Instant TAG = Instant.parse("2026-12-24T10:00:00Z");

    private final NotizQuelle quelle = new NotizQuelle();

    private List<VerbundenesElement> lies(String mandat, String person) {
        return quelle.elemente("faellig", new VerbindungsKontext(mandat, person, mandat, person));
    }

    @Test
    void einAngebotStehtFuerSichOderGehoertZuEinemAnderen() {
        assertNull(quelle.angebote("a", "anna").getFirst().gehoertZu());
        assertEquals("1", new VerbindungsAngebot("1:spalte:2", "Spalte", FreigabeScope.MANDAT, "1").gehoertZu());
    }

    @Test
    void liestLiveUndOhneAnmeldung() {
        quelle.notizen.add(new Notiz("a", "anna", 1, "alt", TAG));
        String stand = lies("a", "anna").getFirst().stand();

        quelle.notizen.set(0, new Notiz("a", "anna", 1, "neu", TAG));
        VerbundenesElement e = lies("a", "anna").getFirst();
        assertEquals("neu", e.titel());
        assertEquals("1", e.ref());
        assertNotEquals(stand, e.stand(), "der Stand wechselt mit jeder Änderung");

        quelle.notizen.clear();
        assertTrue(lies("a", "anna").isEmpty(), "gelöscht in der Quelle heisst weg beim Abonnenten");
    }

    @Test
    void fremdesMandatUndFremdePersonLiefernNichts() {
        quelle.notizen.add(new Notiz("a", "anna", 1, "geheim", TAG));

        assertTrue(lies("b", "anna").isEmpty(), "dieselbe Person in einem anderen Mandat");
        assertTrue(lies("a", "beat").isEmpty(), "andere Person im selben Mandat");
        assertTrue(quelle.elemente("unbekannt", new VerbindungsKontext("a", "anna", "a", "anna")).isEmpty());
    }

    @Test
    void ohneEigeneUmsetzungIstAllesNurLesbar() {
        ElementAenderung neu = new ElementAenderung("neu", null, null, null);
        assertFalse(quelle.aenderbar());
        assertThrows(AenderungAbgelehnt.class,
                () -> quelle.aendere("faellig", "1", neu, "x", new VerbindungsKontext("a", "anna", "a", "anna")));

        assertTrue(quelle.orteFuerNeue("faellig", "a").isEmpty());
        assertThrows(AenderungAbgelehnt.class,
                () -> quelle.anlegen("faellig", "ort", neu, "uid", new VerbindungsKontext("a", "anna", "a", "anna")));

        Verbindungen alt = new Verbindungen() {
            @Override
            public List<Abo> abos(String zielTyp, String zielRef, String mandat, String leser) {
                return List.of();
            }

            @Override
            public List<VerbundenesElement> elemente(long aboId, String mandat, String leser) {
                return List.of();
            }
        };
        assertFalse(alt.aenderbar(1, "a", "anna"));
        assertThrows(AenderungAbgelehnt.class, () -> alt.aendere(1, "1", neu, "x", "a", "anna"));
        assertFalse(alt.anlegbar("kalender", "1", "a", "anna"));
        assertThrows(AenderungAbgelehnt.class, () -> alt.anlegen("kalender", "1", neu, "uid", "a", "anna"));
    }
}
