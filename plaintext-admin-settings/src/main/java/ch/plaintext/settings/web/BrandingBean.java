/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.settings.service.BrandingService;
import lombok.Getter;
import lombok.experimental.Delegate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Branding of the active tenant. Application-scoped as a cache, the values are kept per tenant (Karte 3118). */
@Component("brandingBean")
@Scope("application")
@ConditionalOnWebApplication
@Slf4j
public class BrandingBean {

    private final BrandingService brandingService;
    private final PlaintextSecurity security;
    private final Map<String, Werte> jeMandat = new ConcurrentHashMap<>();

    public BrandingBean(BrandingService brandingService, PlaintextSecurity security) {
        this.brandingService = brandingService;
        this.security = security;
    }

    private static final String LIGHT = "light";
    private static final String DARK = "dark";

    @Getter
    static class Werte {
        private String footerText;
        private boolean showVersion = true;
        private boolean showRootVersion = true;
        private boolean showBuildTimestamp = true;
        private boolean hasLightLogo;
        private boolean hasDarkLogo;
        private int lightLogoWidth = 180;
        private int lightLogoHeight = 40;
        private int darkLogoWidth = 180;
        private int darkLogoHeight = 40;
        private String i18nIcon = "pi pi-globe";
        private String appName;
    }

    /** Drops the values of the active tenant; the next access reads them again. */
    public void refresh() {
        jeMandat.remove(String.valueOf(security.getMandat()));
    }

    @Delegate
    private Werte werte() {
        try {
            String mandat = security.getMandat();
            if (mandat == null || "NO_AUTH".equals(mandat) || "NO_USER".equals(mandat) || "ERROR".equals(mandat)) {
                return new Werte();
            }
            return jeMandat.computeIfAbsent(mandat, this::lade);
        } catch (Exception e) {
            log.debug("Could not load branding settings: {}", e.getMessage());
            return new Werte();
        }
    }

    private Werte lade(String mandat) {
        Werte w = new Werte();
        w.footerText = brandingService.getFooterText(mandat);
        w.showVersion = brandingService.isShowVersion(mandat);
        w.showRootVersion = brandingService.isShowRootVersion(mandat);
        w.showBuildTimestamp = brandingService.isShowBuildTimestamp(mandat);
        w.hasLightLogo = brandingService.hasLogo(mandat, LIGHT);
        w.hasDarkLogo = brandingService.hasLogo(mandat, DARK);
        w.lightLogoWidth = brandingService.getLogoWidth(mandat, LIGHT);
        w.lightLogoHeight = brandingService.getLogoHeight(mandat, LIGHT);
        w.darkLogoWidth = brandingService.getLogoWidth(mandat, DARK);
        w.darkLogoHeight = brandingService.getLogoHeight(mandat, DARK);
        w.i18nIcon = brandingService.getI18nIcon(mandat);
        w.appName = brandingService.getAppName(mandat);
        return w;
    }

    public boolean hasAnyLogo() {
        Werte w = werte();
        return w.hasLightLogo || w.hasDarkLogo;
    }

    public String getEffectiveFooterText() {
        String text = werte().footerText;
        return (text != null && !text.isBlank()) ? text : "Copyright \u00A9 Plaintext.ch";
    }

    public String getEffectiveAppName() {
        String name = werte().appName;
        return (name != null && !name.isBlank()) ? name : "Plaintext App";
    }
}
