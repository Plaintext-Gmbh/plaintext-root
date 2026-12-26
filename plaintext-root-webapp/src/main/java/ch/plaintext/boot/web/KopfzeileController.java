/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.I18nProvider;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.oberflaeche.TopbarJeMandat;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Karte 3159: actions of the header on pages without JSF ({@code templates/huelle/kopfzeile.html}), the counterpart of
 * the listeners in {@code includes/topbar.xhtml}. Every logged-in user may call them: each one only touches the
 * caller's own settings and session, and the called services check tenant and recipient themselves. Exception:
 * {@code /topbar} changes the tenant and checks the role.
 */
@Controller
@RequestMapping("/api/kopfzeile")
@RequiredArgsConstructor
public class KopfzeileController {

    private static final String GLOCKE = "huelle/kopfzeile :: glocke";

    private final PlaintextSecurity security;
    private final UserPreferencesBackingBean einstellungen;
    private final ObjectProvider<I18nProvider> i18n;
    private final SeitenHuelle huelle;
    private final TopbarJeMandat topbar;

    @PostMapping("/sprache")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void sprache(@RequestParam String sprache, HttpServletResponse antwort) {
        I18nProvider anbieter = i18n.getIfAvailable();
        if (anbieter == null || !anbieter.getAvailableLanguages().contains(sprache)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        einstellungen.setLanguage(sprache);
        antwort.setHeader("HX-Refresh", "true");
    }

    /** pt-seite.js loads the page again without its parameters: an id in the address belongs to the former tenant. */
    @PostMapping("/mandat")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void mandat(@RequestParam String mandat) {
        security.switchActiveMandat(mandat);
    }

    @PostMapping("/impersonation-beenden")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void impersonationBeenden(HttpServletResponse antwort) {
        security.stopImpersonation();
        antwort.setHeader("HX-Refresh", "true");
    }

    /** Karte 3282: switch in the settings panel; ADMIN and ROOT only, for the active tenant. */
    @PostMapping("/topbar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void topbar(@RequestParam boolean eingeschaltet) {
        if (!topbar.isSetzbar()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        topbar.setze(eingeschaltet);
    }

    @GetMapping("/glocke")
    String glocke() {
        return GLOCKE;
    }

    /** Marks one notification as read, without {@code id} all of them. */
    @PostMapping("/glocke")
    String gelesen(@RequestParam(required = false) Long id) {
        Object glocke = huelle.glocke();
        if (glocke == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        var kontext = new StandardEvaluationContext(glocke);
        kontext.setVariable("id", id);
        new SpelExpressionParser().parseExpression(id == null ? "markiereAlleGelesen()" : "markiereGelesen(#id)").getValue(kontext);
        return GLOCKE;
    }
}
