/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.BenutzermenuBeitrag;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuMarkierung;
import ch.plaintext.boot.menu.MenuSeitenAlias;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Karte 3451: who sees the entry of a module, and which module and version belong to the page. */
class BenutzermenueTest {

    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private int gefragt;

    private record Beitrag(String id, BooleanSupplier an) implements BenutzermenuBeitrag {
        @Override public String text() { return "Notiz"; }
        @Override public String icon() { return "pi pi-comment"; }
        @Override public String skript() { return "/js/notiz.js?v=1"; }
        @Override public boolean sichtbar() { return an.getAsBoolean(); }
    }

    private static void anmelden(Authentication a) {
        SecurityContextHolder.getContext().setAuthentication(a);
    }

    @AfterEach
    void abmelden() {
        SecurityContextHolder.clearContext();
    }

    private void beitrag(String id, BooleanSupplier an) {
        beans.addBean(id, new Beitrag(id, an));
    }

    private void eintrag(String link, String modul, String version) {
        MenuItemImpl m = new MenuItemImpl();
        m.setCommand(link);
        m.setModuleId(modul);
        m.setVersion(version);
        beans.addBean("menue-" + link + modul, m);
    }

    private Benutzermenue auf(String uri) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", uri);
        r.setContextPath("/app");
        anmelden(new TestingAuthenticationToken("person", "", "ROLE_USER"));
        return mit(r);
    }

    private Benutzermenue mit(MockHttpServletRequest r) {
        return new Benutzermenue(beans.getBeanProvider(BenutzermenuBeitrag.class), beans.getBeanProvider(MenuItemImpl.class),
                beans.getBeanProvider(MenuSeitenAlias.class), r, "9.9.9");
    }

    @Test
    void ohneBeitragLeer() {
        assertEquals(List.of(), auf("/app/kontakte.html").getPunkte());
    }

    @Test
    void modulUndVersionDerSeiteOhneParameter() {
        beitrag("notiz", () -> true);
        eintrag("kontakte.html?neu=1", "", "0.0.1");
        eintrag("kontakte.html", "kontakte", "1.2.3");
        var erwartet = List.of(new Benutzermenue.Punkt("notiz", "Notiz", "pi pi-comment", "/js/notiz.js?v=1", "kontakte", "1.2.3", "kontakte.html"));
        assertEquals(erwartet, auf("/app/kontakte.html").getPunkte());
        assertEquals(erwartet, auf("/app/kontakte.xhtml;jsessionid=x").getPunkte(), "JSF");
    }

    @Test
    void detailseiteGehoertZurSeiteIhresAlias() {
        beitrag("notiz", () -> true);
        eintrag("kontakte.html", "kontakte", "1.2.3");
        beans.addBean("alias", (MenuSeitenAlias) s -> MenuMarkierung.kanonisch(s).replace("kontaktdetail", "kontakte"));
        var punkt = auf("/app/kontaktdetail.html").getPunkte().getFirst();
        assertEquals("kontakte 1.2.3 kontaktdetail.html", punkt.modul() + " " + punkt.version() + " " + punkt.seite());
    }

    @Test
    void eintragOhneModulNimmtDenAbgeleitetenSchluessel() {
        beitrag("notiz", () -> true);
        eintrag("belege.html", "", "2.0.0");
        beans.getBean("menue-belege.html", MenuItemImpl.class).setModuleKeys(List.of("buchhaltung", "verein"));
        var punkt = auf("/app/belege.html").getPunkte().getFirst();
        assertEquals("buchhaltung 2.0.0", punkt.modul() + " " + punkt.version());
    }

    @Test
    void ohneEintragDieVersionDerAnwendung() {
        beitrag("notiz", () -> true);
        var punkt = auf("/app/home.html").getPunkte().getFirst();
        assertEquals("", punkt.modul());
        assertEquals("9.9.9", punkt.version());
    }

    @Test
    void eintragDerAnwendungSelbstHatIhreVersion() {
        beitrag("notiz", () -> true);
        eintrag("index.html", "", null);
        assertEquals("9.9.9", auf("/app/index.html").getPunkte().getFirst().version());
    }

    @Test
    void ohneAnmeldungWirdNiemandGefragt() {
        beitrag("notiz", () -> ++gefragt > 0);
        assertTrue(mit(new MockHttpServletRequest("GET", "/login.html")).getPunkte().isEmpty());
        anmelden(new AnonymousAuthenticationToken("k", "gast", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertTrue(mit(new MockHttpServletRequest("GET", "/login.html")).getPunkte().isEmpty());
        assertEquals(0, gefragt);
    }

    @Test
    void jeAnfrageEinmalGefragt() {
        beitrag("notiz", () -> ++gefragt > 0);
        Benutzermenue menue = auf("/app/kontakte.html");
        menue.getPunkte();
        menue.getPunkte();
        assertEquals(1, gefragt);
    }

    @Test
    void unsichtbareUndFehlerhafteFehlenDieAnderenBleiben() {
        beitrag("nie", () -> false);
        beitrag("kaputt", () -> { throw new IllegalStateException("Probe"); });
        beitrag("notiz", () -> true);
        assertEquals(List.of("notiz"), auf("/app/kontakte.html").getPunkte().stream().map(Benutzermenue.Punkt::id).toList());
    }
}
