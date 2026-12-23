/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import org.primefaces.model.menu.MenuElement;
import org.primefaces.model.menu.MenuModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Finds the menu entry of the open page and marks it and the submenus above it (Karte 3087). Display only: it
 * looks at the entries the user sees anyway and decides nothing about access.
 */
public final class MenuMarkierung {

    private MenuMarkierung() {
    }

    /**
     * Marks at most one entry: the one registered for the page, then one that is only shown with this link
     * («Home», see {@link MenuLinkZiel}), then the nearest by name.
     *
     * @param seite     view id or menu page of the open page
     * @param parameter request parameters, they decide between entries that differ only in the query
     */
    public static void markiere(MenuModel model, String seite, Map<String, String> parameter) {
        List<PrimefacesMenuItem> eintraege = new ArrayList<>();
        sammle(model.getElements(), eintraege);
        String offen = kanonisch(seite);
        PrimefacesMenuItem treffer = genau(eintraege, PrimefacesMenuItem::getCommandLink, offen, parameter);
        if (treffer == null) {
            treffer = genau(eintraege, PrimefacesMenuItem::getUrl, offen, parameter);
        }
        if (treffer == null) {
            treffer = naechster(eintraege, offen);
        }
        if (treffer != null) {
            treffer.setAktiv(true);
            markierePfad(model.getElements());
        }
    }

    private static void sammle(List<MenuElement> elemente, List<PrimefacesMenuItem> eintraege) {
        for (MenuElement element : elemente) {
            if (element instanceof PrimefacesSubmenu submenu) {
                sammle(submenu.getElements(), eintraege);
            } else if (element instanceof PrimefacesMenuItem eintrag && !kanonisch(eintrag.getUrl()).isEmpty()) {
                eintraege.add(eintrag);
            }
        }
    }

    /** Same page; among several the one with the most query parameters that all fit the request. */
    private static PrimefacesMenuItem genau(List<PrimefacesMenuItem> eintraege, Function<PrimefacesMenuItem, String> link,
                                            String offen, Map<String, String> parameter) {
        PrimefacesMenuItem bester = null;
        int bestePunkte = -2;
        for (PrimefacesMenuItem eintrag : eintraege) {
            String ziel = link.apply(eintrag);
            if (kanonisch(ziel).equals(offen)) {
                int punkte = passendeParameter(ziel, parameter);
                if (punkte > bestePunkte) {
                    bester = eintrag;
                    bestePunkte = punkte;
                }
            }
        }
        return bester;
    }

    /** Number of query parameters of the link, -1 if one of them differs from the request. */
    private static int passendeParameter(String link, Map<String, String> parameter) {
        int frage = link.indexOf('?');
        if (frage < 0) {
            return 0;
        }
        String[] paare = link.substring(frage + 1).replaceFirst("#.*", "").split("&");
        boolean alle = Arrays.stream(paare).map(paar -> paar.split("=", 2))
                .allMatch(p -> (p.length > 1 ? p[1] : "").equals(parameter.get(p[0])));
        return alle ? paare.length : -1;
    }

    /**
     * For a page without an entry: {@code mandatemenudetail} belongs to {@code mandatemenu},
     * {@code mannschaft-details} to {@code mannschaft-liste}. The longest match wins, then the menu order.
     */
    private static PrimefacesMenuItem naechster(List<PrimefacesMenuItem> eintraege, String offen) {
        PrimefacesMenuItem bester = null;
        int besteLaenge = 0;
        for (PrimefacesMenuItem eintrag : eintraege) {
            int laenge = gemeinsam(kanonisch(eintrag.getCommandLink()), offen);
            if (laenge > besteLaenge) {
                bester = eintrag;
                besteLaenge = laenge;
            }
        }
        return bester;
    }

    /** Length of the whole link if the page name starts with it, otherwise of the common part up to a separator. */
    private static int gemeinsam(String link, String offen) {
        if (offen.startsWith(link)) {
            return link.length();
        }
        int ende = 0;
        for (int i = 0; i < Math.min(link.length(), offen.length()) && link.charAt(i) == offen.charAt(i); i++) {
            if ("-_/".indexOf(link.charAt(i)) >= 0) {
                ende = i;
            }
        }
        return ende;
    }

    private static boolean markierePfad(List<MenuElement> elemente) {
        boolean enthaelt = false;
        for (MenuElement element : elemente) {
            if (element instanceof PrimefacesSubmenu submenu) {
                submenu.setAktiv(markierePfad(submenu.getElements()));
                enthaelt |= submenu.isAktiv();
            } else if (element instanceof PrimefacesMenuItem eintrag) {
                enthaelt |= eintrag.isAktiv();
            }
        }
        return enthaelt;
    }

    /**
     * Canonical form of a path or menu link: lower-cased, without a leading slash, without the
     * query string and without the extensions {@code .xhtml}, {@code .jsf}, {@code .html},
     * {@code .htm}. {@code /kontakte.xhtml}, {@code kontakte.html}, {@code kontakte.htm} and
     * {@code kontakte} are the same page. The page access guard compares with it, too.
     */
    public static String kanonisch(String pfad) {
        if (pfad == null) {
            return "";
        }
        String wert = pfad.trim().toLowerCase(Locale.ROOT);
        int frage = wert.indexOf('?');
        if (frage >= 0) {
            wert = wert.substring(0, frage);
        }
        int raute = wert.indexOf('#');
        if (raute >= 0) {
            wert = wert.substring(0, raute);
        }
        while (wert.startsWith("/")) {
            wert = wert.substring(1);
        }
        for (String endung : new String[]{".xhtml", ".jsf", ".html", ".htm"}) {
            if (wert.endsWith(endung)) {
                return wert.substring(0, wert.length() - endung.length());
            }
        }
        return wert;
    }
}
