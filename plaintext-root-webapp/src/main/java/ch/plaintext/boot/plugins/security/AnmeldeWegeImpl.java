/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.modules.ModulApiUmsetzung;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.settings.service.SetupConfigService;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Karte 3388: the one place that says which way in is on. The login page shows, {@link AnmeldeWegeFilter} refuses, the
 * settings pages ask before they save.
 *
 * <p>Password and OpenID Connect are off as soon as one row of {@code setup_config} says so, e-mail is on as soon as one
 * row says so: a row created later for a new tenant carries the defaults (password and OpenID on, e-mail off) and must
 * change nothing.</p>
 */
@Component
@Slf4j
@ModulApiUmsetzung(beschreibung = "Says which way into the instance is on and usable: password, e-mail address, OpenID Connect, passkey.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {"Reads setup_config, the active providers and the system mail account on every call, nothing is cached",
                "pruefeSchalter and pruefeAnbieter read the way of the current session from AnmeldeWege.SESSION_WEG"},
        beispiele = {})
public class AnmeldeWegeImpl implements AnmeldeWege {

    private final SetupConfigService setup;
    private final ObjectProvider<OidcConfigService> oidc;
    private final ObjectProvider<SystemMailSender> mail;
    private final MyUserRepository konten;
    private final PasskeyAdresse passkeyAdresse;

    /** Card 2042: {@code false} switches the password off for the whole instance, below the setting. */
    @Value("${plaintext.login.form:true}")
    private boolean formular = true;

    /** Karte 3156: an instance with {@code email-code} has the e-mail way always on; its pages replace the login page. */
    @Value("#{'${plaintext.login.art:}' == 'email-code'}")
    private boolean emailCode;

    /** Only who runs the server can set it; see {@link #notzugang()}. */
    @Value("${plaintext.login.notzugang:false}")
    private boolean notzugang;

    public AnmeldeWegeImpl(SetupConfigService setup, ObjectProvider<OidcConfigService> oidc,
                           ObjectProvider<SystemMailSender> mail, MyUserRepository konten, PasskeyAdresse passkeyAdresse) {
        this.setup = setup;
        this.oidc = oidc;
        this.mail = mail;
        this.konten = konten;
        this.passkeyAdresse = passkeyAdresse;
    }

    @PostConstruct
    void warnen() {
        if (notzugang) {
            log.warn("plaintext.login.notzugang ist an: ROOT-Konten melden sich mit Passwort an, auch wenn der Weg "
                    + "ausgeschaltet ist. Nach der Reparatur wieder ausschalten.");
        }
    }

    /** The switch, not whether the way works: the page and the filter go by this. */
    public boolean offen(Weg weg) {
        return switch (weg) {
            case PASSWORT -> formular && gespeichert(weg);
            case EMAIL -> emailCode || gespeichert(weg);
            case OIDC -> gespeichert(weg);
            case PASSKEY -> passkeyAdresse.konfiguriert() && gespeichert(weg); // Teil 2: without an address no rpId
        };
    }

    @Override
    public boolean gespeichert(Weg weg) {
        return switch (weg) {
            case PASSWORT -> !setup.isPasswordManagementDisabledAnywhere();
            case EMAIL -> setup.isEmailLoginEnabledAnywhere();
            case OIDC -> !setup.isOidcLoginDisabledAnywhere();
            case PASSKEY -> setup.isPasskeyLoginEnabledAnywhere();
        };
    }

    @Override
    public Fehlt fehlt(Weg weg) {
        return switch (weg) {
            case PASSWORT -> formular ? null : Fehlt.FORMULAR;
            case EMAIL -> mail.getIfAvailable() == null ? Fehlt.MAILMODUL
                    : setup.getSystemMailAccountId() == null ? Fehlt.MAILKONTO : null;
            case OIDC -> aktiveAnbieter() == 0 ? Fehlt.ANBIETER : null;
            case PASSKEY -> passkeyAdresse.konfiguriert() ? null : Fehlt.ADRESSE;
        };
    }

    @Override
    public boolean wirkt(Weg weg) {
        return offen(weg) && fehlt(weg) == null;
    }

    @Override
    public List<Konto> ausgenommen(Weg weg) {
        return konten.findByPasswordlessTrueAndGesperrtFalseOrderByUsername().stream().filter(k -> !MyUserDetailsService.darf(k, weg))
                .map(k -> new Konto(k.getId(), k.getUsername(), k.getMandat())).toList();
    }

    public boolean emailCode() {
        return emailCode;
    }

    @Override
    public String passkeyAdresse() {
        return passkeyAdresse.rpId();
    }

    @Override
    public boolean passkeyAdresseFest() {
        return passkeyAdresse.fest();
    }

    @Override
    public String passkeyVorschlag() {
        return passkeyAdresse.vorschlag();
    }

    @Override
    public PasskeyPruefung pruefePasskeyAdresse(String eingabe) {
        String origin = EigeneAdresse.oeffentlich(eingabe);
        if (origin == null) {
            throw new IllegalStateException("Bitte eine öffentliche Adresse mit https angeben, ohne Pfad, zum Beispiel https://app.example.com.");
        }
        HttpServletRequest anfrage = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
        String host = URI.create(origin).getHost();
        return new PasskeyPruefung(origin, anfrage != null && !passkeyAdresse.offenUnter(anfrage, host),
                host.equals(passkeyAdresse.rpId()) ? 0 : konten.anzahlPasskeys());
    }

    @Override
    public boolean notzugang() {
        return notzugang;
    }

    /** ROOT accounts by password while the way is off, only with {@link #notzugang()}; TOTP and locks apply as always. */
    public boolean notzugangFuer(String username) {
        if (!notzugang || username == null) {
            return false;
        }
        MyUserEntity konto = konten.findByUsername(username);
        boolean root = konto != null && konto.getRoles() != null
                && konto.getRoles().stream().anyMatch(r -> "ROOT".equalsIgnoreCase(r));
        if (root) {
            log.warn("Notzugang: Passwort-Anmeldung eines ROOT-Kontos bei ausgeschaltetem Weg");
        }
        return root;
    }

    @Override
    public Set<Weg> nutzbar() {
        return nutzbar(offen(Weg.PASSWORT), offen(Weg.EMAIL), offen(Weg.OIDC), setup.getSystemMailAccountId(), aktiveAnbieter());
    }

    private Set<Weg> nutzbar(boolean passwort, boolean email, boolean oidcAn, Long mailkonto, int anbieter) {
        Set<Weg> wege = EnumSet.noneOf(Weg.class);
        if (passwort && formular) {
            wege.add(Weg.PASSWORT);
        }
        if ((email || emailCode) && mailkonto != null && mail.getIfAvailable() != null) {
            wege.add(Weg.EMAIL);
        }
        if (oidcAn && anbieter > 0) {
            wege.add(Weg.OIDC);
        }
        return wege;
    }

    private int aktiveAnbieter() {
        OidcConfigService dienst = oidc.getIfAvailable();
        return dienst == null ? 0 : dienst.getActiveConfigs().size();
    }

    @Override
    public void pruefeSchalter(boolean passwort, boolean email, boolean oidcAn, Long mailkonto) {
        // An instance with none to begin with (the demo) can still save its settings.
        if (nutzbar(passwort, email, oidcAn, mailkonto, aktiveAnbieter()).isEmpty() && !nutzbar().isEmpty()) {
            throw new IllegalStateException("Mindestens ein Anmeldeweg muss nutzbar bleiben.");
        }
        Weg eigener = aktuellerWeg();
        for (Weg weg : Weg.values()) {
            boolean danach = switch (weg) {
                case PASSWORT -> passwort;
                case EMAIL -> email;
                case OIDC -> oidcAn;
                case PASSKEY -> true; // not a usable way, may always go off
            };
            if (gespeichert(weg) && !danach && (eigener == null || eigener == weg)) {
                throw new IllegalStateException(
                        "Einen Weg können Sie nur ausschalten, wenn Sie selbst gerade über einen anderen Weg angemeldet sind.");
            }
        }
    }

    @Override
    public void pruefeAnbieter(int aktiveAnbieterDanach) {
        if (aktiveAnbieterDanach > 0 || !nutzbar().contains(Weg.OIDC)) {
            return;
        }
        Set<Weg> uebrige = EnumSet.copyOf(nutzbar());
        uebrige.remove(Weg.OIDC);
        if (uebrige.isEmpty() || aktuellerWeg() != Weg.PASSWORT && aktuellerWeg() != Weg.EMAIL) {
            throw new IllegalStateException("Der letzte aktive Anbieter bleibt: OpenID Connect ist der Anmeldeweg, "
                    + "über den Sie angemeldet sind, oder der einzige nutzbare.");
        }
    }

    /** How this session signed in ({@link PlaintextAuthenticationSuccessHandler} stores it), or null. */
    static Weg aktuellerWeg() {
        HttpSession session = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? a.getRequest().getSession(false) : null;
        Object weg = session == null ? null : session.getAttribute(SESSION_WEG);
        try {
            return weg == null ? null : Weg.valueOf(weg.toString().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
