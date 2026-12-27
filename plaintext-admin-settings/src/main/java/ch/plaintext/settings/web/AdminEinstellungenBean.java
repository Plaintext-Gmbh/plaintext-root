/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.oberflaeche.FarbeJeMandat;
import ch.plaintext.boot.plugins.jsf.oberflaeche.TopbarJeMandat;
import ch.plaintext.boot.plugins.jsf.userprofile.ThemeColorProvider;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import jakarta.faces.context.FacesContext;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.io.Serializable;

/**
 * Karte 3340: page «Einstellungen» of the tenant (admin-einstellungen.xhtml) for ADMIN and ROOT. Reading, writing and the
 * right to do so lie in {@link TopbarJeMandat} and {@link FarbeJeMandat}; the sections of ROOT in {@link SetupBackingBean}.
 */
@Component("adminEinstellungenBean")
@Scope("session")
@Getter
@Setter
@SuppressWarnings("java:S6813") // field injection: session-scoped and serializable (Karte 1273)
public class AdminEinstellungenBean implements Serializable {

    /** Choice «Eigene»: the colour is {@link #hex}. */
    static final String EIGENE = "eigene";
    private static final String SEITE = "admin-einstellungen.html";

    @Autowired
    private transient TopbarJeMandat topbarJeMandat;
    @Autowired
    private transient FarbeJeMandat farbeJeMandat;
    @Autowired
    private transient ThemeColorProvider farben;
    @Autowired
    private transient UserPreferencesBackingBean benutzer;
    @Autowired
    private transient SetupBackingBean setupBackingBean;
    @Autowired
    private transient PlaintextSecurity security;

    private boolean topbar = true;
    /** Empty = the colour of the instance. */
    private String farbe = "";
    private String hex = "#2E7D32";
    private boolean eigeneErlaubt = true;

    /** preRenderView listener: reads fresh on every call of the page, not on a postback. */
    public void onLoad() {
        if (!topbarJeMandat.isSetzbar()) {
            SetupBackingBean.umleitenAuf("index.html");
        } else if (!FacesContext.getCurrentInstance().isPostback()) {
            laden();
        }
    }

    void laden() {
        topbar = topbarJeMandat.isEingeschaltet();
        FarbeJeMandat.Stand stand = farbeJeMandat.stand();
        eigeneErlaubt = stand.eigeneErlaubt();
        farbe = stand.farbe() == null ? "" : stand.farbe();
        if (farbe.startsWith("#")) {
            hex = farbe;
            farbe = EIGENE;
        }
        if (setupBackingBean.isRoot()) {
            setupBackingBean.loadData();
        }
    }

    public String getMandat() {
        return security.getMandat();
    }

    /** CSS variables of the chosen colour; only a valid one, the value goes into a {@code <style>}. */
    public String getVorschau() {
        boolean eigene = EIGENE.equals(farbe);
        if (eigene ? !FarbeJeMandat.istGueltig(hex) : !FarbeJeMandat.istGueltig(farbe)) {
            return "";
        }
        return farben.css(eigene ? "custom" : farbe, benutzer.getDarkMode(), eigene ? hex : null);
    }

    public void speichern() {
        try {
            farbeJeMandat.setze(EIGENE.equals(farbe) ? hex : farbe, eigeneErlaubt);
            topbarJeMandat.setze(topbar);
        } catch (AccessDeniedException | IllegalArgumentException e) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, FacesMessages.grund(e));
            return;
        }
        FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Gespeichert, gilt für alle ab der nächsten Seite.");
        // A new page: colour and top bar lie outside of the form.
        FacesContext.getCurrentInstance().getExternalContext().getFlash().setKeepMessages(true);
        SetupBackingBean.umleitenAuf(SEITE);
    }
}
