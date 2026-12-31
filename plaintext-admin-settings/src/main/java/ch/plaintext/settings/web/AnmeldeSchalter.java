/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.settings.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.SystemMailAccount;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Fehlt;
import ch.plaintext.anmeldung.AnmeldeWege.PasskeyPruefung;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.settings.PasswortWegAusEvent;
import ch.plaintext.settings.RootUserToggleEvent;
import ch.plaintext.settings.SettingsKeys;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;

/**
 * Karten 3388, 3425, 3448: the ways of the login page and what belongs to them, for the page «Einstellungen» of ROOT. No state:
 * what ROOT just tried comes from the page. Every method that writes checks ROOT itself and refuses with
 * {@link IllegalStateException}, whose message is the sentence to show.
 */
@Component
public class AnmeldeSchalter {

    /** The ways of the login page and the two switches below them, as the page names them. */
    public enum Schalter {
        PASSWORT, EMAIL, OIDC, PASSKEY, REGISTRIERUNG, RESET;

        /** {@code null} for the two switches that belong to a way. */
        Weg weg() {
            return this == REGISTRIERUNG || this == RESET ? null : Weg.valueOf(name());
        }
    }

    private final PlaintextSecurity security;
    private final SetupConfigService setup;
    private final ISettingsService settings;
    private final ApplicationEventPublisher ereignisse;
    /** Both optional: refuses switches that would leave nobody a way in; the mailbox comes from the application. */
    private final AnmeldeWege wege;
    private final SystemMailSender sender;
    /** Karte 3156: on such an instance the e-mail way is always on, the switch only shows it. */
    private final boolean emailCode;

    public AnmeldeSchalter(PlaintextSecurity security, SetupConfigService setup, ISettingsService settings, ApplicationEventPublisher ereignisse,
                           ObjectProvider<AnmeldeWege> wege, ObjectProvider<SystemMailSender> sender,
                           @Value("#{'${plaintext.login.art:}' == 'email-code'}") boolean emailCode) {
        this.security = security;
        this.setup = setup;
        this.settings = settings;
        this.ereignisse = ereignisse;
        this.wege = wege.getIfAvailable();
        this.sender = sender.getIfAvailable();
        this.emailCode = emailCode;
    }

    // ── What the page shows ─────────────────────────────────────────────────────────────────────────

    /** The switch shows what works, not what is stored. */
    public boolean wirkt(Schalter s) {
        return s.weg() == null ? gespeichert(s) && fehlt(s) == null : wege != null && wege.wirkt(s.weg());
    }

    /** What is missing ({@link Fehlt}), when ROOT just tried to switch it on or it is stored as on; else {@code null}. */
    public String hinweis(Schalter s, String versucht) {
        Fehlt fehlt = s.name().equals(versucht) || gespeichert(s) || s == Schalter.EMAIL && emailCode ? fehlt(s) : null;
        return fehlt == null ? null : fehlt.name();
    }

    /** Stored as on, but something is missing: it opens by itself as soon as that is there. */
    public boolean wartet(Schalter s) {
        return gespeichert(s) && fehlt(s) != null;
    }

    /** {@code s} is the only usable way and must stay on. */
    public boolean letzterWeg(Schalter s) {
        return wege != null && wege.nutzbar().equals(EnumSet.of(s.weg()));
    }

    /** Accounts of all tenants the way does not count for although it is on: only for ROOT. */
    public List<AnmeldeWege.Konto> ausgenommen(Schalter s) {
        return wirkt(s) && istRoot() ? wege.ausgenommen(s.weg()) : List.of();
    }

    public boolean isEmailCode() {
        return emailCode;
    }

    public boolean isNotzugang() {
        return wege != null && wege.notzugang();
    }

    /** The address passkeys are bound to, {@code null} when there is none (then the way stays off). */
    public String getPasskeyAdresse() {
        return wege == null ? null : wege.passkeyAdresse();
    }

    /** The address comes from the configuration: shown, not editable. */
    public boolean isPasskeyAdresseFest() {
        return wege != null && wege.passkeyAdresseFest();
    }

    public String getPasskeyVorschlag() {
        return wege == null ? "" : wege.passkeyVorschlag();
    }

    public List<SystemMailAccount> getMailkonten() {
        return sender == null ? List.of() : sender.listGlobalAccounts();
    }

    /** The chosen account was deleted or deactivated in the mailbox. */
    public boolean isMailkontoWeg() {
        Long id = setup.getSystemMailAccountId();
        return id != null && sender != null && !gibtEs(id);
    }

    /** Karte 3426: {@code ?mailkonto=<id>}; an id that is not in the selection has no effect. */
    Long vorwahl(String id) {
        return getMailkonten().stream().map(SystemMailAccount::id).filter(k -> String.valueOf(k).equals(id)).findFirst().orElse(null);
    }

    private boolean gibtEs(Long id) {
        return getMailkonten().stream().anyMatch(k -> id.equals(k.id()));
    }

    private boolean gespeichert(Schalter s) {
        return switch (s) {
            case REGISTRIERUNG -> setup.appweit().isSelfRegistrationEnabled();
            case RESET -> setup.appweit().isPasswordResetLinkEnabled();
            default -> wege != null && wege.gespeichert(s.weg());
        };
    }

    /** Registration and password link send a mail, so they lack what the e-mail way lacks. */
    private Fehlt fehlt(Schalter s) {
        return wege == null ? null : wege.fehlt(s.weg() == null ? Weg.EMAIL : s.weg());
    }

    // ── What ROOT changes ───────────────────────────────────────────────────────────────────────────

    /** Counts at once. {@code false}: nothing is saved because something is missing, {@link #hinweis} says what. */
    public boolean schalte(Schalter s, boolean an) {
        nurRoot();
        if (an && fehlt(s) != null) {
            return false;
        }
        speichere(s, an, setup.getSystemMailAccountId(), false);
        return true;
    }

    /** Switches off what is stored as on and waits for what it lacks. */
    public void vergiss(Schalter s) {
        nurRoot();
        speichere(s, false, setup.getSystemMailAccountId(), false);
    }

    /** «Speichern und einschalten» beside a switch that lacks the mail account. */
    public void mitMailkonto(Schalter s, Long konto) {
        nurRoot();
        if (konto == null || !gibtEs(konto)) {
            throw new IllegalStateException("Bitte ein Mailkonto auswählen.");
        }
        speichere(s, true, konto, true);
    }

    /**
     * The address of the passkeys. When the page is open under another host or passkeys would stop working, nothing is saved
     * before ROOT has confirmed exactly this result.
     *
     * @param bestaetigt what the page asked about ({@code toString} of the check), else {@code null}
     * @return the check to confirm, {@code null} = saved and switched on
     */
    public PasskeyPruefung passkeyMitAdresse(String eingabe, String bestaetigt) {
        nurRoot();
        PasskeyPruefung p = wege.pruefePasskeyAdresse(eingabe);
        if ((p.andereSeite() || p.betroffen() > 0) && !p.toString().equals(bestaetigt)) {
            return p;
        }
        settings.setSetting(SettingsKeys.LOGIN_PASSKEY_ADRESSE, SettingsKeys.MANDAT_GLOBAL, p.origin(), "STRING",
                "Address the passkeys of this instance are bound to");
        speichere(Schalter.PASSKEY, true, setup.getSystemMailAccountId(), false);
        return null;
    }

    private void speichere(Schalter s, boolean an, Long mailkonto, boolean mitKonto) {
        wege.pruefeSchalter(s == Schalter.PASSWORT ? an : wege.gespeichert(Weg.PASSWORT),
                s == Schalter.EMAIL ? an : wege.gespeichert(Weg.EMAIL),
                s == Schalter.OIDC ? an : wege.gespeichert(Weg.OIDC), mailkonto);
        if (s == Schalter.PASSWORT && !an) {
            ereignisse.publishEvent(new PasswortWegAusEvent());
        }
        setup.speichereAppweit(security.getMandat(), config -> {
            if (mitKonto) {
                config.setSystemMailAccountId(mailkonto);
            }
            switch (s) {
                case PASSWORT -> config.setPasswordManagementEnabled(an);
                case EMAIL -> config.setEmailLoginEnabled(an);
                case OIDC -> config.setOidcLoginEnabled(an);
                case PASSKEY -> config.setPasskeyLoginEnabled(an);
                case REGISTRIERUNG -> config.setSelfRegistrationEnabled(an);
                case RESET -> config.setPasswordResetLinkEnabled(an);
            }
        });
    }

    /** «Weitere Einstellungen»: only the changed ones. */
    void weitere(Eingaben e) {
        nurRoot();
        SetupConfig jetzt = setup.appweit();
        boolean anbieter = e.textGeaendert("oidcAutoRedirect");
        Long anbieterId = e.nummer("oidcAutoRedirect");
        boolean totp = e.schalterGeaendert("totpEnabled");
        boolean konto = e.textGeaendert("systemMailAccountId");
        Long kontoId = konto ? e.nummer("systemMailAccountId") : jetzt.getSystemMailAccountId();
        if (konto && kontoId != null && !gibtEs(kontoId)) {
            throw new IllegalStateException("Diese Auswahl gibt es nicht.");
        }
        boolean rootUser = e.schalterGeaendert("rootUserEnabled") && jetzt.isRootUserEnabled() != e.an("rootUserEnabled");
        if (!anbieter && !totp && !konto && !rootUser) {
            return;
        }
        if (wege != null) {
            wege.pruefeSchalter(wege.gespeichert(Weg.PASSWORT), wege.gespeichert(Weg.EMAIL), wege.gespeichert(Weg.OIDC), kontoId);
        }
        if (rootUser) {
            // Karte 3243: before anything is changed, because deleting the last open ROOT account is refused.
            ereignisse.publishEvent(new RootUserToggleEvent(this, e.an("rootUserEnabled")));
        }
        setup.speichereAppweit(security.getMandat(), config -> {
            if (anbieter) {
                config.setOidcAutoRedirectEnabled(anbieterId != null);
                config.setOidcAutoRedirectConfigId(anbieterId);
            }
            if (totp) {
                config.setTotpEnabled(e.an("totpEnabled"));
            }
            if (konto) {
                config.setSystemMailAccountId(kontoId);
            }
            if (rootUser) {
                config.setRootUserEnabled(e.an("rootUserEnabled"));
            }
        });
    }

    private boolean istRoot() {
        return security.ifGranted("ROLE_ROOT");
    }

    private void nurRoot() {
        if (!istRoot()) {
            throw new AccessDeniedException("Nur ROOT darf das ändern");
        }
    }

    /** For the template: the names of the enum. */
    public Schalter schalter(String name) {
        return Schalter.valueOf(name);
    }
}
