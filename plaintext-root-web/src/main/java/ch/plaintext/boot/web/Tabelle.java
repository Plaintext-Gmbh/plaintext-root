/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Karte 3446: description of an adjustable table for pages without JSF, the counterpart of {@code pt:tableSettings}
 * (docs/ui/ADJUSTABLE_TABLE.md). It is the closed list of what may be shown, sorted, filtered and adjusted; {@link Tabellen}
 * takes nothing from a request that is not described here.
 *
 * @param schluessel key of the saved state, never change it: the JSF table of the same page used the same one
 * @param blaettern  pages and rows per page until the person changes them
 */
public record Tabelle<T>(String schluessel, PagingVorgabe blaettern, List<Spalte<T>> spalten) {

    public enum Filter { KEINER, TEXT, AUSWAHL }

    public Tabelle {
        spalten = List.copyOf(spalten);
        if (!schluessel.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("Schlüssel einer Tabelle: nur Buchstaben, Ziffern, - und _: " + schluessel);
        }
        if (spalten.stream().map(Spalte::schluessel).collect(Collectors.toSet()).size() != spalten.size()) {
            throw new IllegalArgumentException("Zwei Spalten mit demselben Schlüssel in " + schluessel);
        }
    }

    @SafeVarargs
    public Tabelle(String schluessel, PagingVorgabe blaettern, Spalte<T>... spalten) {
        this(schluessel, blaettern, List.of(spalten));
    }

    /**
     * One column.
     *
     * @param stamm    key, German title, width and the switches of the panel
     * @param wert     what is shown, sorted and filtered; {@code null} for a column of buttons
     * @param eigen    the page renders the cell itself
     * @param mobilAus not on the cards of a phone
     * @param darf     who may see it; otherwise it is neither rendered nor filterable nor offered in the panel
     */
    public record Spalte<T>(TableColumn stamm, Function<? super T, ? extends Comparable<?>> wert, Filter filter, boolean eigen,
                            boolean mobilAus, BooleanSupplier darf) {

        /** Shows the value, sortable. */
        public static <T> Spalte<T> wert(TableColumn stamm, Function<? super T, ? extends Comparable<?>> wert) {
            return new Spalte<>(stamm, wert, Filter.KEINER, false, false, () -> true);
        }

        /** Buttons or the like, rendered by the page. */
        public static <T> Spalte<T> knopf(TableColumn stamm) {
            return new Spalte<>(stamm, null, Filter.KEINER, true, false, () -> true);
        }

        /** @param art {@code TEXT} finds what contains the text, {@code AUSWAHL} offers the values that occur */
        public Spalte<T> mitFilter(Filter art) {
            if (wert == null) {
                throw new IllegalStateException("Ohne Wert kein Filter: " + schluessel());
            }
            return new Spalte<>(stamm, wert, art, eigen, mobilAus, darf);
        }

        public Spalte<T> eigeneZelle() {
            return new Spalte<>(stamm, wert, filter, true, mobilAus, darf);
        }

        public Spalte<T> nichtAmTelefon() {
            return new Spalte<>(stamm, wert, filter, eigen, true, darf);
        }

        public Spalte<T> nur(BooleanSupplier wer) {
            return new Spalte<>(stamm, wert, filter, eigen, mobilAus, wer);
        }

        public String schluessel() {
            return stamm.getKey();
        }
    }
}
