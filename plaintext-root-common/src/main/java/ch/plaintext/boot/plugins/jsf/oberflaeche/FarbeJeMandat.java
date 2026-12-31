/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.userprofile.ThemeColorProvider;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.SettingsKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Karte 3340: colour of the active tenant and whether its users may choose their own. Who may set it is the same question
 * as for the top bar, so {@link TopbarJeMandat#isSetzbar()} answers it.
 */
@Slf4j
@Component("farbeJeMandat")
@RequiredArgsConstructor
public class FarbeJeMandat {

    /** @param farbe variant or {@code #rrggbb}, {@code null} = the colour of the instance */
    public record Stand(String farbe, boolean eigeneErlaubt) {
    }

    private static final String JE_ANFRAGE = FarbeJeMandat.class.getName();

    private final PlaintextSecurity security;
    private final ObjectProvider<ISettingsService> settings;
    private final TopbarJeMandat topbar;

    /** Read once per request: a page asks for its colour many times. */
    public Stand stand() {
        RequestAttributes anfrage = RequestContextHolder.getRequestAttributes();
        Stand bekannt = anfrage == null ? null : (Stand) anfrage.getAttribute(JE_ANFRAGE, RequestAttributes.SCOPE_REQUEST);
        if (bekannt == null) {
            bekannt = lies();
            if (anfrage != null) {
                anfrage.setAttribute(JE_ANFRAGE, bekannt, RequestAttributes.SCOPE_REQUEST);
            }
        }
        return bekannt;
    }

    private Stand lies() {
        try {
            ISettingsService dienst = settings.getIfAvailable();
            if (dienst != null) {
                String mandat = security.getMandat();
                String eigene = dienst.getString(SettingsKeys.OBERFLAECHE_EIGENE_FARBE, mandat);
                return new Stand(gueltig(dienst.getString(SettingsKeys.OBERFLAECHE_FARBE, mandat)),
                        eigene == null || !"false".equalsIgnoreCase(eigene.trim()));
            }
        } catch (RuntimeException e) {
            log.warn("Farbe des Mandats nicht lesbar, es gilt die der Instanz", e);
        }
        return new Stand(null, true);
    }

    /** The value ends up in a {@code <style>} and settings can be written elsewhere too, so nothing else gets through. */
    private static String gueltig(String wert) {
        String w = wert == null ? "" : wert.trim();
        return istGueltig(w) ? w : null;
    }

    public static boolean istGueltig(String farbe) {
        return farbe != null && (ThemeColorProvider.VARIANTEN.contains(farbe) || farbe.matches("#[0-9A-Fa-f]{6}"));
    }

    /** @param farbe empty = the colour of the instance */
    public void setzeFarbe(String farbe) {
        nurVerwalter();
        String wert = farbe == null ? "" : farbe.trim();
        if (!wert.isEmpty() && gueltig(wert) == null) {
            throw new IllegalArgumentException("Diese Farbe gibt es nicht");
        }
        String mandat = security.getMandat();
        ISettingsService dienst = settings.getObject();
        if (!wert.isEmpty()) {
            dienst.setSetting(SettingsKeys.OBERFLAECHE_FARBE, mandat, wert, "STRING", "Colour of the tenant");
        } else if (dienst.exists(SettingsKeys.OBERFLAECHE_FARBE, mandat)) {
            dienst.deleteSetting(SettingsKeys.OBERFLAECHE_FARBE, mandat);
        }
        vergiss();
        log.info("Farbe: mandat={}, farbe={}", mandat, wert);
    }

    public void setzeEigeneErlaubt(boolean erlaubt) {
        nurVerwalter();
        String mandat = security.getMandat();
        settings.getObject().setSetting(SettingsKeys.OBERFLAECHE_EIGENE_FARBE, mandat, String.valueOf(erlaubt), "BOOLEAN",
                "Users may choose their own colour");
        vergiss();
        log.info("Farbe: mandat={}, eigene erlaubt={}", mandat, erlaubt);
    }

    private void nurVerwalter() {
        if (!topbar.isSetzbar()) {
            throw new AccessDeniedException("Farbe des Mandats: nur ADMIN und ROOT");
        }
    }

    private static void vergiss() {
        RequestAttributes anfrage = RequestContextHolder.getRequestAttributes();
        if (anfrage != null) {
            anfrage.removeAttribute(JE_ANFRAGE, RequestAttributes.SCOPE_REQUEST);
        }
    }
}
