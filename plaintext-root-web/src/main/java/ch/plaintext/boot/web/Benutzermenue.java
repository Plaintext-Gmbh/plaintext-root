/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.BenutzermenuBeitrag;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuMarkierung;
import ch.plaintext.boot.menu.MenuSeitenAlias;
import ch.plaintext.boot.plugins.jsf.oberflaeche.Oberflaeche;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.util.UrlPathHelper;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Karte 3451: the entries modules add to the user menu ({@link BenutzermenuBeitrag}), for both page frames. */
@RequiredArgsConstructor
@Slf4j
public class Benutzermenue {

    private static final String GEMERKT = Benutzermenue.class.getName();

    private final ObjectProvider<BenutzermenuBeitrag> beitraege;
    private final ObjectProvider<MenuItemImpl> menue;
    private final ObjectProvider<MenuSeitenAlias> alias;
    private final HttpServletRequest anfrage;
    private final String version;

    /** {@code modul} is empty for a page without a menu entry, {@code version} is the one of the application if the page is not part of a module jar. */
    public record Punkt(String id, String text, String icon, String skript, String modul, String version, String seite) {
    }

    /** What the signed-in person sees on this page; decided once per request, because JSF asks several times. */
    @SuppressWarnings("unchecked")
    public List<Punkt> getPunkte() {
        List<Punkt> punkte = (List<Punkt>) anfrage.getAttribute(GEMERKT);
        if (punkte == null) {
            punkte = !angemeldet() ? List.of()
                    : beitraege.orderedStream().map(this::punkt).filter(Objects::nonNull).toList();
            anfrage.setAttribute(GEMERKT, punkte);
        }
        return punkte;
    }

    /** Not {@code getUserPrincipal()}: outside Spring MVC, on JSF pages, the injected request does not know the login. */
    private static boolean angemeldet() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.isAuthenticated() && !(a instanceof AnonymousAuthenticationToken);
    }

    private Punkt punkt(BenutzermenuBeitrag b) {
        try {
            if (!b.sichtbar()) {
                return null;
            }
            String seite = UrlPathHelper.defaultInstance.getPathWithinApplication(anfrage).substring(1).replaceFirst("\\.xhtml$", ".html");
            MenuItemImpl eintrag = eintrag(seite);
            return new Punkt(b.id(), b.text(), b.icon(), Oberflaeche.mitStand(b.skript()),
                    eintrag == null ? "" : modul(eintrag), version(eintrag), seite);
        } catch (RuntimeException e) {
            // One faulty module must not take down every page of the application.
            log.error("User menu: entry of {} left out", b.getClass().getName(), e);
            return null;
        }
    }

    /** Not every entry names its module; the derived keys begin with the closest one, at the latest the menu id of the topmost entry. */
    private static String modul(MenuItemImpl m) {
        return hatModul(m) ? m.getModuleId() : m.getModuleKeys().stream().findFirst().orElse("");
    }

    /** An entry without a version of its own ({@code dev}) lies in the application itself, e.g. the start page. */
    private String version(MenuItemImpl m) {
        return m == null || "dev".equals(m.getVersion()) ? version : m.getVersion();
    }

    private static boolean hatModul(MenuItemImpl m) {
        return m.getModuleId() != null && !m.getModuleId().isBlank();
    }

    /** The menu entry of the page, whether the person sees it or not, rather one that names its module; {@code null} without one. */
    private MenuItemImpl eintrag(String seite) {
        MenuSeitenAlias a = alias.getIfAvailable();
        String ziel = a == null ? MenuMarkierung.kanonisch(seite) : a.menuSeite(seite);
        return menue.stream().filter(m -> MenuMarkierung.kanonisch(m.getCommand()).equals(ziel))
                .min(Comparator.comparing(m -> !hatModul(m))).orElse(null);
    }
}
