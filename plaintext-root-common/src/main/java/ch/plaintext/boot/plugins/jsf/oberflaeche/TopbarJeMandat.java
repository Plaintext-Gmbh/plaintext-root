/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.TopbarAnzeige;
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
 * Karte 3282: top bar per tenant ({@link SettingsKeys#OBERFLAECHE_TOPBAR}). Nobody may lock themselves out, so the bar
 * stays for whoever needs something that exists only there: ADMIN and ROOT (menu and this switch), a person signed in as
 * somebody else (the way back), several tenants (the selection) and the roles in {@link Oberflaeche#getTopbarRollen()}.
 */
@Slf4j
@Component("topbarAnzeige")
@RequiredArgsConstructor
public class TopbarJeMandat implements TopbarAnzeige {

    private static final String JE_ANFRAGE = TopbarJeMandat.class.getName();

    private final PlaintextSecurity security;
    private final ObjectProvider<ISettingsService> settings;
    private final Oberflaeche oberflaeche;

    /** Decided once per request: a page asks several times, and all its parts must agree. */
    @Override
    public boolean isSichtbar() {
        RequestAttributes anfrage = RequestContextHolder.getRequestAttributes();
        if (anfrage == null) {
            return entscheide();
        }
        Boolean bekannt = (Boolean) anfrage.getAttribute(JE_ANFRAGE, RequestAttributes.SCOPE_REQUEST);
        if (bekannt == null) {
            bekannt = entscheide();
            anfrage.setAttribute(JE_ANFRAGE, bekannt, RequestAttributes.SCOPE_REQUEST);
        }
        return bekannt;
    }

    private boolean entscheide() {
        try {
            return isEingeschaltet() || istVerwalter() || security.isImpersonating() || security.isCanSwitchMandat()
                    || oberflaeche.getTopbarRollen().stream().anyMatch(security::ifGranted);
        } catch (RuntimeException e) {
            log.warn("Obere Leiste: Einstellung nicht lesbar, sie bleibt sichtbar", e);
            return true;
        }
    }

    /** Value for the active tenant. Only {@code false} switches off, a typing error does not take the menu away. */
    public boolean isEingeschaltet() {
        ISettingsService dienst = settings.getIfAvailable();
        String wert = dienst == null ? null : dienst.getString(SettingsKeys.OBERFLAECHE_TOPBAR, security.getMandat());
        return wert == null || !"false".equalsIgnoreCase(wert.trim());
    }

    /** ADMIN for the own tenant; the value for all tenants belongs to ROOT, as in {@code SettingsMcpTools}. */
    public boolean isSetzbar() {
        return settings.getIfAvailable() != null && istVerwalter()
                && (security.ifGranted("ROLE_ROOT") || !SettingsKeys.MANDAT_GLOBAL.equalsIgnoreCase(security.getMandat()));
    }

    /** Saves the switch for the active tenant. */
    public void setze(boolean eingeschaltet) {
        if (!isSetzbar()) {
            throw new AccessDeniedException("Obere Leiste: nur ADMIN und ROOT");
        }
        String mandat = security.getMandat();
        settings.getObject().setSetting(SettingsKeys.OBERFLAECHE_TOPBAR, mandat, String.valueOf(eingeschaltet), "BOOLEAN",
                "Show the top bar (menu, search, account)");
        log.info("Obere Leiste: mandat={}, eingeschaltet={}", mandat, eingeschaltet);
    }

    private boolean istVerwalter() {
        return security.ifGranted("ROLE_ADMIN") || security.ifGranted("ROLE_ROOT");
    }
}
