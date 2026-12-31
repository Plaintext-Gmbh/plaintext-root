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
import ch.plaintext.boot.plugins.security.lockout.AccountLockoutService;
import ch.plaintext.boot.plugins.security.model.BenutzerBild;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.BenutzerBildRepository;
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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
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
    private static final String MELDUNG = "meldung";
    /** Names of the dialogs, in {@code ?dialog=} and in the template. */
    private static final String PASSWORT = "passwort";
    private static final String PASSKEYS = "passkeys";
    private static final String ZWEIFAKTOR = "zweifaktor";
    private static final String TOKENS = "tokens";
    private static final String BILD = "bild";
    /** Shown in the dialog and checked in the browser too (data-pt-max), before a long upload. */
    static final int BILD_MAX_MB = 9;

    private final MyUserRepository konten;
    private final PlaintextSecurity security;
    private final ISetupConfigService setup;
    private final TotpService totp;
    private final TotpAuthenticationService zweiFaktor;
    private final AccountLockoutService sperre;
    private final AnmeldedatenWiderruf widerruf;
    private final ApiTokenService apiTokens;
    private final UserCredentialRepository passkeys;
    private final PasskeyKonten passkeyKonten;
    private final PasskeyVerwaltung passkeyVerwaltung;
    private final AnmeldeWegeImpl wege;
    private final PasswordEncoder passwordEncoder;
    private final UserPreferencesBackingBean einstellungen;
    private final BenutzerBildRepository bilder;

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
                .addAttribute(PASSWORT, passwort).addAttribute("ohneAktuelles", perEmailAngemeldet(anfrage))
                .addAttribute("passkeyFehlt", passkeyFehlt()).addAttribute(PASSKEYS, liste).addAttribute("passkeyGrund", liste == null ? null : passkeyVerwaltung.grund(anfrage))
                .addAttribute("totp", totpBereich).addAttribute("totpAktiv", totpBereich && konto.isTotpEnabled())
                .addAttribute("bildAendern", bildAendern(konto)).addAttribute("bildMaxMb", BILD_MAX_MB)
                .addAttribute("codeStattPasswort", ohneNutzbaresPasswort(konto)).addAttribute("tourAn", einstellungen.isTourAn())
                .addAttribute("zugaenge", new Zugaenge(tokens.stream().filter(t -> !t.isExpired()).count(),
                        tokens.stream().filter(ApiToken::isExpired).count(),
                        tokens.stream().anyMatch(t -> !t.isExpired() && apiTokens.willExpireSoon(t, Duration.ofDays(7)))));

        boolean offen = switch (dialog == null ? "" : dialog) {
            case PASSWORT -> passwort;
            case PASSKEYS -> liste != null;
            case ZWEIFAKTOR -> zweiFaktorDialog(konto, model, anfrage, antwort);
            case TOKENS -> tokensDialog(konto, model);
            case BILD -> bildAendern(konto);
            default -> false;
        };
        model.addAttribute("dialog", offen ? dialog : null);
        return "profil/mein-profil";
    }

    /** @return whether the dialog may open */
    private boolean zweiFaktorDialog(MyUserEntity konto, Model model, HttpServletRequest anfrage, HttpServletResponse antwort) {
        boolean offen = totpBereich(konto);
        String schluessel = offen && !konto.isTotpEnabled() ? einrichtung(anfrage) : null;
        if (schluessel != null) {
            antwort.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            model.addAttribute("schluessel", schluessel).addAttribute("qr", totp.generateQrCodeDataUri(schluessel, name()));
        }
        return offen;
    }

    /** @return whether the dialog may open */
    private boolean tokensDialog(MyUserEntity konto, Model model) {
        List<ApiToken> aktive = aktiveTokens(konto);
        model.addAttribute("aktiveTokens", aktive);
        return !aktive.isEmpty();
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
            return mitFehler(PASSWORT, fehler, model, anfrage, antwort);
        }
        konto.setPassword(passwordEncoder.encode(neu));
        // Card 306: a possibly forced change (root initial password) is hereby done.
        konto.setMustChangePassword(false);
        konten.save(konto);
        // Card 1495 (S-5): whoever knew the old password must not stay logged in elsewhere. The event in there also ends the
        // connections a module manages, so their tokens no longer show up in the question that follows (Karte 3059).
        widerruf.passwortGeaendert(konto.getId(), konto.getUsername());
        ziel.addFlashAttribute(MELDUNG, Meldung.info(FacesMessages.TITEL_ERFOLG, "Passwort wurde erfolgreich geändert."));
        return zurueck(aktiveTokens(konto).isEmpty() ? null : TOKENS);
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
        ziel.addFlashAttribute(MELDUNG, Meldung.info("Token widerrufen"));
        return zurueck(aktiveTokens(konto).isEmpty() ? null : TOKENS);
    }

    // ---------- passkeys (Karte 3388): creating runs in the browser, js/passkey.js against Spring's endpoints ----------

    @PostMapping(params = "aktion=passkey-loeschen")
    String passkeyLoeschen(@RequestParam String id, RedirectAttributes ziel, HttpServletRequest anfrage) {
        String name = name();
        verlange(passkeyBereich(konten.findByUsername(name)));
        String grund = passkeyVerwaltung.grund(anfrage);
        if (grund != null) {
            ziel.addFlashAttribute(MELDUNG, Meldung.fehler(FacesMessages.TITEL_WARNUNG, grund));
            return zurueck(PASSKEYS);
        }
        CredentialRecord eigener = eigenePasskeys(name).stream()
                .filter(r -> r.getCredentialId().toBase64UrlString().equals(id)).findFirst().orElseThrow(MeinProfilSeite::fehlt);
        passkeys.delete(eigener.getCredentialId());
        ziel.addFlashAttribute(MELDUNG, Meldung.info(FacesMessages.TITEL_ERFOLG, "Passkey gelöscht."));
        return zurueck(PASSKEYS);
    }

    // ---------- two-factor authentication ----------

    /** Only prepares: nothing is active before the first code is confirmed, so nobody locks themselves out. */
    @PostMapping(params = "aktion=zweifaktor-einrichten")
    String zweiFaktorEinrichten(HttpServletRequest anfrage) {
        verlange(einrichtbar());
        anfrage.getSession().setAttribute(EINRICHTUNG, new Einrichtung(name(), totp.generateSecret()));
        return zurueck(ZWEIFAKTOR);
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
            return mitFehler(ZWEIFAKTOR, "Es läuft keine Einrichtung. Bitte erneut starten.", model, anfrage, antwort);
        }
        List<String> codes = zweiFaktor.confirmAndEnable(name(), schluessel, code);
        if (codes == null) {
            return mitFehler(ZWEIFAKTOR, "Der Code ist nicht korrekt. Bitte erneut versuchen.", model, anfrage, antwort);
        }
        // Card 1495 (S-5): logins made with the password alone (remember-me, other sessions) end here,
        // otherwise they would keep the account open without the second factor.
        widerruf.widerrufe(name());
        anfrage.getSession().removeAttribute(EINRICHTUNG);
        antwort.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("codes", codes);
        return seite(ZWEIFAKTOR, model, anfrage, antwort);
    }

    /**
     * The password keeps an attacker with a foreign open session from silently switching off the second factor. Where there is
     * none to ask for (Karte 3425), the code of the app does.
     */
    @PostMapping(params = "aktion=zweifaktor-deaktivieren")
    String zweiFaktorDeaktivieren(@RequestParam(required = false) String aktuell, @RequestParam(required = false) String code,
                                  Model model, RedirectAttributes ziel, HttpServletRequest anfrage, HttpServletResponse antwort) {
        MyUserEntity konto = konten.findByUsername(name());
        verlange(totpBereich(konto) && konto.isTotpEnabled());
        String fehler;
        if (ohneNutzbaresPasswort(konto)) {
            fehler = codeFehler(konto.getUsername(), code);
        } else {
            fehler = aktuell != null && passwordEncoder.matches(aktuell, konto.getPassword()) ? null : "Das Passwort ist nicht korrekt.";
        }
        if (fehler != null) {
            return mitFehler(ZWEIFAKTOR, fehler, model, anfrage, antwort);
        }
        zweiFaktor.disable(konto.getUsername());
        ziel.addFlashAttribute(MELDUNG, Meldung.info(TITEL_2FA, "Zwei-Faktor-Authentifizierung wurde deaktiviert."));
        return zurueck(null);
    }

    // ---------- picture (Karte 3445) ----------

    @PostMapping(params = "aktion=bild")
    String bildSpeichern(@RequestParam(required = false) MultipartFile datei, Model model, RedirectAttributes ziel,
                         HttpServletRequest anfrage, HttpServletResponse antwort) throws IOException {
        MyUserEntity konto = konten.findByUsername(name());
        verlange(bildAendern(konto));
        if (datei == null || datei.isEmpty()) {
            return mitFehler(BILD, "Bitte wählen Sie ein Bild.", model, anfrage, antwort);
        }
        if (datei.getSize() > BILD_MAX_MB * 1024L * 1024L) {
            return mitFehler(BILD, "Diese Datei ist zu gross.", model, anfrage, antwort);
        }
        try {
            bilder.save(new BenutzerBild(konto.getId(), BildZuschnitt.zeichne(datei.getBytes()), System.currentTimeMillis()));
        } catch (BildZuschnitt.UngueltigesBild e) {
            return mitFehler(BILD, e.getMessage(), model, anfrage, antwort);
        }
        ziel.addFlashAttribute(MELDUNG, Meldung.info("Gespeichert"));
        return zurueck(null);
    }

    @PostMapping(params = "aktion=bild-entfernen")
    String bildEntfernen(RedirectAttributes ziel) {
        MyUserEntity konto = konten.findByUsername(name());
        verlange(bildAendern(konto));
        bilder.deleteById(konto.getId());
        ziel.addFlashAttribute(MELDUNG, Meldung.info("Bild entfernt"));
        return zurueck(null);
    }

    // ---------- tours ----------

    @PostMapping(params = "aktion=touren")
    String touren(@RequestParam(defaultValue = "false") boolean an, RedirectAttributes ziel) {
        einstellungen.setTourAn(an);
        ziel.addFlashAttribute(MELDUNG, Meldung.info("Gespeichert"));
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

    /** The own picture only: whoever acts as somebody else sees that person's picture but leaves it alone. */
    private boolean bildAendern(MyUserEntity konto) {
        return konto != null && !security.isImpersonating();
    }

    /** Only when the way is on and never while impersonating; since Karte 3425 for «OpenID only» accounts too. */
    private boolean passkeyBereich(MyUserEntity konto) {
        return wege.offen(Weg.PASSKEY) && konto != null && !security.isImpersonating();
    }

    /** Karte 3425: ROOT reads why the section is missing although the switch is on; everybody else just does not see it. */
    private boolean passkeyFehlt() {
        return !rechte("ROLE_ROOT").isEmpty() && wege.gespeichert(Weg.PASSKEY) && wege.fehlt(Weg.PASSKEY) != null;
    }

    /** Setting up needs the feature on; whoever has the second factor on can always switch it off. */
    private boolean totpBereich(MyUserEntity konto) {
        return konto != null && (konto.isTotpEnabled() || zweiFaktor.isFeatureEnabled() && !konto.isPasswordless());
    }

    /** Karte 3425: no password can be asked for here: the way is off or the account is «OpenID only». */
    private boolean ohneNutzbaresPasswort(MyUserEntity konto) {
        return !passwortErlaubt() || konto != null && konto.isPasswordless();
    }

    /** The code of the app or a recovery code, counted together with the tries at the sign-in. */
    private String codeFehler(String name, String code) {
        String zaehler = "totp:" + name;
        if (sperre.isLocked(zaehler)) {
            return "Zu viele falsche Codes. Bitte versuchen Sie es später nochmals.";
        }
        if (!zweiFaktor.verifySecondFactor(name, code)) {
            sperre.recordFailure(zaehler);
            return "Der Code ist nicht korrekt. Bitte erneut versuchen.";
        }
        sperre.recordSuccess(zaehler);
        return null;
    }

    /** Never over an active second factor: that would replace it without the password. */
    private boolean einrichtbar() {
        MyUserEntity konto = konten.findByUsername(name());
        return totpBereich(konto) && !konto.isTotpEnabled();
    }

    private static String einrichtung(HttpServletRequest anfrage) {
        HttpSession sitzung = anfrage.getSession(false);
        return sitzung != null && sitzung.getAttribute(EINRICHTUNG) instanceof Einrichtung(String konto, String schluessel)
                && konto.equals(name()) ? schluessel : null;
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
