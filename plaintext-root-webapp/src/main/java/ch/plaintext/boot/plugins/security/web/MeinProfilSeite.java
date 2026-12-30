/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.apitoken.ApiToken;
import ch.plaintext.apitoken.ApiTokenService;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.security.AnmeldeWegeImpl;
import ch.plaintext.boot.plugins.security.PasskeyKonten;
import ch.plaintext.boot.plugins.security.PasskeyVerwaltung;
import ch.plaintext.boot.plugins.security.PlaintextSecurityProperties;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.totp.TotpAuthenticationService;
import ch.plaintext.boot.plugins.security.totp.TotpService;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.settings.ISetupConfigService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Karte 3403: the own profile, a page without JSF (docs/ui/THYMELEAF_PAGES.md). It has no menu entry and is open to every
 * signed-in user (allowlist of the {@code PageAccessGuardService}); everything here concerns the caller's own account.
 *
 * <p>Every action checks again what the page shows: a hidden section must refuse a request sent by hand as well.</p>
 */
@Controller
@RequestMapping("/myuser.html")
@RequiredArgsConstructor
public class MeinProfilSeite {

    private static final String ADRESSE = "/myuser.html";
    /** Session: the secret of a two-factor setup that is not confirmed yet. */
    static final String EINRICHTUNG = MeinProfilSeite.class.getName() + ".einrichtung";
    private static final String TITEL_2FA = "Zwei-Faktor-Authentifizierung";

    private final MyUserRepository konten;
    private final PlaintextSecurity security;
    private final ISetupConfigService setup;
    private final TotpService totp;
    private final TotpAuthenticationService zweiFaktor;
    private final PlaintextSecurityProperties eigenschaften;
    private final EmailAnmeldungController emailAnmeldung;
    private final AnmeldedatenWiderruf widerruf;
    private final ApiTokenService apiTokens;
    private final UserCredentialRepository passkeys;
    private final PasskeyKonten passkeyKonten;
    private final PasskeyVerwaltung passkeyVerwaltung;
    private final AnmeldeWegeImpl wege;
    private final PasswordEncoder passwordEncoder;
    private final UserPreferencesBackingBean einstellungen;

    /** {@code konto}: whose setup it is; after another sign-in in the same session it does not count. */
    record Einrichtung(String konto, String schluessel) implements Serializable {
    }

    public record Passkey(String id, String name, LocalDateTime erstellt, LocalDateTime zuletzt) {
    }

    /** Numbers of the row «API-Tokens». */
    public record Zugaenge(long gueltig, long abgelaufen, boolean bald) {
    }

    @GetMapping
    String seite(@RequestParam(required = false) String dialog, Model model, HttpServletRequest anfrage, HttpServletResponse antwort) {
        String name = name();
        MyUserEntity konto = konten.findByUsername(name);
        String voll = konto == null ? "" : Stream.of(konto.getVorname(), konto.getNachname())
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(" "));
        List<Passkey> liste = passkeyBereich(konto) ? passkeys(name) : null;
        boolean passwort = passwortErlaubt();
        boolean totpBereich = totpBereich(konto);
        List<ApiToken> tokens = konto == null ? List.of() : apiTokens.getAllTokens(security.getId(), security.getMandat());

        model.addAttribute("adresse", ADRESSE).addAttribute("kontext", anfrage.getContextPath()).addAttribute("name", voll.isEmpty() ? name : voll).addAttribute("benutzername", name)
                .addAttribute("kuerzel", kuerzel(voll.isEmpty() ? name : voll))
                .addAttribute("userId", merkmal("PROPERTY_MYUSERID_")).addAttribute("mandat", merkmal("PROPERTY_MANDAT_"))
                .addAttribute("startseite", merkmal("PROPERTY_STARTPAGE_"))
                .addAttribute("rollen", rechte("ROLE_")).addAttribute("eigenschaften", rechte("PROPERTY_"))
                .addAttribute("status", status())
                .addAttribute("passwort", passwort).addAttribute("ohneAktuelles", perEmailAngemeldet(anfrage))
                .addAttribute("passkeys", liste).addAttribute("passkeyGrund", liste == null ? null : passkeyVerwaltung.grund(anfrage))
                .addAttribute("totp", totpBereich).addAttribute("totpAktiv", totpBereich && konto.isTotpEnabled())
                .addAttribute("email", emailAnmeldung.offen()).addAttribute("tourAn", einstellungen.isTourAn())
                .addAttribute("zugaenge", new Zugaenge(tokens.stream().filter(t -> !t.isExpired()).count(),
                        tokens.stream().filter(ApiToken::isExpired).count(),
                        tokens.stream().anyMatch(t -> !t.isExpired() && apiTokens.willExpireSoon(t, Duration.ofDays(7)))));

        switch (dialog == null ? "" : dialog) {
            case "passwort" -> model.addAttribute("dialog", passwort ? dialog : null);
            case "passkeys" -> model.addAttribute("dialog", liste != null ? dialog : null);
            case "zweifaktor" -> {
                model.addAttribute("dialog", totpBereich ? dialog : null);
                String schluessel = totpBereich && !konto.isTotpEnabled() ? einrichtung(anfrage) : null;
                if (schluessel != null) {
                    antwort.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
                    model.addAttribute("schluessel", schluessel).addAttribute("qr", totp.generateQrCodeDataUri(schluessel, name));
                }
            }
            case "tokens" -> {
                List<ApiToken> aktive = aktiveTokens(konto);
                model.addAttribute("dialog", aktive.isEmpty() ? null : dialog).addAttribute("aktiveTokens", aktive);
            }
            default -> { /* no dialog */ }
        }
        return "profil/mein-profil";
    }

    // ---------- password ----------

    @PostMapping(params = "aktion=passwort")
    String passwortAendern(@RequestParam(required = false) String aktuell, @RequestParam(required = false) String neu,
                           @RequestParam(required = false) String nochmals, Model model, RedirectAttributes ziel,
                           HttpServletRequest anfrage, HttpServletResponse antwort) {
        verlange(passwortErlaubt());
        MyUserEntity konto = konten.findByUsername(name());
        String fehler = passwortFehler(konto, aktuell, neu, nochmals, perEmailAngemeldet(anfrage));
        if (fehler != null) {
            return mitFehler("passwort", fehler, model, anfrage, antwort);
        }
        konto.setPassword(passwordEncoder.encode(neu));
        // Card 306: a possibly forced change (root initial password) is hereby done.
        konto.setMustChangePassword(false);
        konten.save(konto);
        // Card 1495 (S-5): whoever knew the old password must not stay logged in elsewhere. The event in there also ends the
        // connections a module manages, so their tokens no longer show up in the question that follows (Karte 3059).
        widerruf.passwortGeaendert(konto.getId(), konto.getUsername());
        ziel.addFlashAttribute("meldung", Meldung.info(FacesMessages.TITEL_ERFOLG, "Passwort wurde erfolgreich geändert."));
        return zurueck(aktiveTokens(konto).isEmpty() ? null : "tokens");
    }

    private String passwortFehler(MyUserEntity konto, String aktuell, String neu, String nochmals, boolean perEmail) {
        if (!perEmail && leer(aktuell)) {
            return "Bitte geben Sie Ihr aktuelles Passwort ein.";
        }
        if (leer(neu)) {
            return "Bitte geben Sie ein neues Passwort ein.";
        }
        if (leer(nochmals)) {
            return "Bitte bestätigen Sie das neue Passwort.";
        }
        if (!neu.equals(nochmals)) {
            return "Die neuen Passwörter stimmen nicht überein.";
        }
        if (konto == null) {
            return "Benutzer nicht gefunden.";
        }
        return perEmail || passwordEncoder.matches(aktuell, konto.getPassword()) ? null : "Das aktuelle Passwort ist nicht korrekt.";
    }

    /** Karte 3059: revokes one active token of the account, in whichever tenant it lives. */
    @PostMapping(params = "aktion=token-widerrufen")
    String tokenWiderrufen(@RequestParam Long id, RedirectAttributes ziel) {
        MyUserEntity konto = konten.findByUsername(name());
        ApiToken token = aktiveTokens(konto).stream().filter(t -> id.equals(t.getId())).findFirst().orElseThrow(MeinProfilSeite::fehlt);
        apiTokens.invalidateToken(token.getId(), konto.getId(), token.getMandat());
        ziel.addFlashAttribute("meldung", Meldung.info("Token widerrufen"));
        return zurueck(aktiveTokens(konto).isEmpty() ? null : "tokens");
    }

    // ---------- passkeys (Karte 3388): creating runs in the browser, js/passkey.js against Spring's endpoints ----------

    @PostMapping(params = "aktion=passkey-loeschen")
    String passkeyLoeschen(@RequestParam String id, RedirectAttributes ziel, HttpServletRequest anfrage) {
        String name = name();
        verlange(passkeyBereich(konten.findByUsername(name)));
        String grund = passkeyVerwaltung.grund(anfrage);
        if (grund != null) {
            ziel.addFlashAttribute("meldung", Meldung.fehler(FacesMessages.TITEL_WARNUNG, grund));
            return zurueck("passkeys");
        }
        CredentialRecord eigener = eigenePasskeys(name).stream()
                .filter(r -> r.getCredentialId().toBase64UrlString().equals(id)).findFirst().orElseThrow(MeinProfilSeite::fehlt);
        passkeys.delete(eigener.getCredentialId());
        ziel.addFlashAttribute("meldung", Meldung.info(FacesMessages.TITEL_ERFOLG, "Passkey gelöscht."));
        return zurueck("passkeys");
    }

    // ---------- two-factor authentication ----------

    /** Only prepares: nothing is active before the first code is confirmed, so nobody locks themselves out. */
    @PostMapping(params = "aktion=zweifaktor-einrichten")
    String zweiFaktorEinrichten(HttpServletRequest anfrage) {
        verlange(einrichtbar());
        anfrage.getSession().setAttribute(EINRICHTUNG, new Einrichtung(name(), totp.generateSecret()));
        return zurueck("zweifaktor");
    }

    @PostMapping(params = "aktion=zweifaktor-abbrechen")
    String zweiFaktorAbbrechen(HttpServletRequest anfrage) {
        anfrage.getSession().removeAttribute(EINRICHTUNG);
        return zurueck(null);
    }

    /** The recovery codes are in this answer only, never in the session: hence no redirect. */
    @PostMapping(params = "aktion=zweifaktor-aktivieren")
    String zweiFaktorAktivieren(@RequestParam(required = false) String code, Model model, HttpServletRequest anfrage, HttpServletResponse antwort) {
        verlange(einrichtbar());
        String schluessel = einrichtung(anfrage);
        if (schluessel == null) {
            return mitFehler("zweifaktor", "Es läuft keine Einrichtung. Bitte erneut starten.", model, anfrage, antwort);
        }
        List<String> codes = zweiFaktor.confirmAndEnable(name(), schluessel, code);
        if (codes == null) {
            return mitFehler("zweifaktor", "Der Code ist nicht korrekt. Bitte erneut versuchen.", model, anfrage, antwort);
        }
        // Card 1495 (S-5): logins made with the password alone (remember-me, other sessions) end here,
        // otherwise they would keep the account open without the second factor.
        widerruf.widerrufe(name());
        anfrage.getSession().removeAttribute(EINRICHTUNG);
        antwort.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("codes", codes);
        return seite("zweifaktor", model, anfrage, antwort);
    }

    /** The password keeps an attacker with a foreign open session from silently switching off the second factor. */
    @PostMapping(params = "aktion=zweifaktor-deaktivieren")
    String zweiFaktorDeaktivieren(@RequestParam(required = false) String aktuell, Model model, RedirectAttributes ziel,
                                  HttpServletRequest anfrage, HttpServletResponse antwort) {
        MyUserEntity konto = konten.findByUsername(name());
        verlange(totpBereich(konto) && konto.isTotpEnabled());
        if (aktuell == null || !passwordEncoder.matches(aktuell, konto.getPassword())) {
            return mitFehler("zweifaktor", "Das Passwort ist nicht korrekt.", model, anfrage, antwort);
        }
        zweiFaktor.disable(konto.getUsername());
        ziel.addFlashAttribute("meldung", Meldung.info(TITEL_2FA, "Zwei-Faktor-Authentifizierung wurde deaktiviert."));
        return zurueck(null);
    }

    // ---------- sign-in link and tours ----------

    @PostMapping(params = "aktion=link")
    String linkSenden(RedirectAttributes ziel) {
        ziel.addFlashAttribute("meldung", emailAnmeldung.linkSenden(name())
                ? Meldung.info(FacesMessages.TITEL_ERFOLG, "Link zum Anmelden an Ihre E-Mail-Adresse gesendet.")
                : Meldung.fehler(FacesMessages.TITEL_WARNUNG,
                "Kein Versand: Der Anmeldeweg «E-Mail-Adresse» ist ausgeschaltet, oder es fehlt ein System-Mailkonto."));
        return zurueck(null);
    }

    @PostMapping(params = "aktion=touren")
    String touren(@RequestParam(defaultValue = "false") boolean an, RedirectAttributes ziel) {
        einstellungen.setTourAn(an);
        ziel.addFlashAttribute("meldung", Meldung.info("Gespeichert"));
        return zurueck(null);
    }

    // ---------- what is open for this account ----------

    private boolean passwortErlaubt() {
        return setup.isPasswordManagementEnabled(merkmal("PROPERTY_MANDAT_"));
    }

    /**
     * Karte 3156: signed in with the code or link of an e-mail. An account created that way has no password its owner
     * knows, and whoever forgot it comes the same way: the mailbox is proven, as with the password-reset link.
     * Only for that very account: not after another sign-in in the same session, never while impersonating.
     */
    private boolean perEmailAngemeldet(HttpServletRequest anfrage) {
        HttpSession sitzung = anfrage.getSession(false);
        return sitzung != null && name().equals(sitzung.getAttribute(EmailAnmeldungController.PER_EMAIL)) && !security.isImpersonating();
    }

    /** Only when the way is on and for accounts that may have passkeys (not «OpenID only», not impersonated). */
    private boolean passkeyBereich(MyUserEntity konto) {
        return wege.offen(Weg.PASSKEY) && konto != null && !konto.isPasswordless() && !security.isImpersonating();
    }

    private boolean totpBereich(MyUserEntity konto) {
        return eigenschaften.getTotp().isEnabled() && konto != null && !konto.isPasswordless();
    }

    /** Never over an active second factor: that would replace it without the password. */
    private boolean einrichtbar() {
        MyUserEntity konto = konten.findByUsername(name());
        return totpBereich(konto) && !konto.isTotpEnabled();
    }

    private static String einrichtung(HttpServletRequest anfrage) {
        HttpSession sitzung = anfrage.getSession(false);
        return sitzung != null && sitzung.getAttribute(EINRICHTUNG) instanceof Einrichtung e && e.konto().equals(name()) ? e.schluessel() : null;
    }

    /** All tenants for the owner; while acting as somebody else only the current tenant, as on {@code api-token.html}. */
    private List<ApiToken> aktiveTokens(MyUserEntity konto) {
        return konto == null ? List.of() : apiTokens.getAktiveTokensAllerMandate(konto.getId()).stream()
                .filter(t -> !security.isImpersonating() || security.getMandat().equals(t.getMandat())).toList();
    }

    private List<CredentialRecord> eigenePasskeys(String name) {
        Bytes kennung = passkeyKonten.kennung(name);
        return kennung == null ? List.of() : passkeys.findByUserId(kennung);
    }

    private List<Passkey> passkeys(String name) {
        return eigenePasskeys(name).stream()
                .map(r -> new Passkey(r.getCredentialId().toBase64UrlString(), r.getLabel(), lokal(r.getCreated()), lokal(r.getLastUsed())))
                .sorted(Comparator.comparing(Passkey::erstellt, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    private static LocalDateTime lokal(Instant zeit) {
        return zeit == null ? null : LocalDateTime.ofInstant(zeit, ZoneId.systemDefault());
    }

    // ---------- the signed-in user ----------

    private static Authentication anmeldung() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return auth;
    }

    private static String name() {
        return anmeldung().getName();
    }

    private static List<String> rechte(String vorsatz) {
        return anmeldung().getAuthorities().stream().map(GrantedAuthority::getAuthority).filter(a -> a.startsWith(vorsatz)).toList();
    }

    private static String merkmal(String vorsatz) {
        return rechte(vorsatz).stream().map(p -> p.substring(vorsatz.length())).findFirst().orElse("N/A");
    }

    private static Map<String, Boolean> status() {
        UserDetails u = anmeldung().getPrincipal() instanceof UserDetails d ? d : null;
        Map<String, Boolean> status = new LinkedHashMap<>();
        status.put("Authentifiziert", anmeldung().isAuthenticated());
        status.put("Account aktiv", u != null && u.isEnabled());
        status.put("Account nicht abgelaufen", u != null && u.isAccountNonExpired());
        status.put("Account nicht gesperrt", u != null && u.isAccountNonLocked());
        status.put("Passwort nicht abgelaufen", u != null && u.isCredentialsNonExpired());
        return status;
    }

    /** «Anna Muster» and «anna.muster@example.ch» are both AM. */
    static String kuerzel(String name) {
        return Stream.of(name.replaceAll("@.*", "").split("[^\\p{L}\\p{N}]+")).filter(t -> !t.isEmpty()).limit(2)
                .map(t -> t.substring(0, 1)).collect(Collectors.joining()).toUpperCase(Locale.ROOT);
    }

    // ---------- answers ----------

    /** The page again with the dialog open; passwords are never sent back. */
    private String mitFehler(String dialog, String fehler, Model model, HttpServletRequest anfrage, HttpServletResponse antwort) {
        model.addAttribute("fehler", fehler);
        return seite(dialog, model, anfrage, antwort);
    }

    private static String zurueck(String dialog) {
        return "redirect:" + ADRESSE + (dialog == null ? "" : "?dialog=" + dialog);
    }

    private static void verlange(boolean offen) {
        if (!offen) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private static ResponseStatusException fehlt() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static boolean leer(String s) {
        return s == null || s.isBlank();
    }
}
