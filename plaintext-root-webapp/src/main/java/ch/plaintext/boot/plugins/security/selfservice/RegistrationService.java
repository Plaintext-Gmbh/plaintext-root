/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import org.springframework.beans.factory.annotation.Autowired;
import lombok.Setter;
import ch.plaintext.adresse.MandatAdressen;
import ch.plaintext.SystemMailSender;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.mailtemplate.IMailTemplateProvider;
import ch.plaintext.mailtemplate.IMailTemplateProvider.RenderedMail;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import ch.plaintext.settings.ISetupConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * Drives the e-mail-verified self-registration flow.
 *
 * <p>Two phases:
 * <ol>
 *   <li>{@link #startRegistration(String, String, String)} — create or refresh
 *       a {@link RegistrationToken} for the address and queue a verification
 *       e-mail. We do not create the {@code MyUserEntity} yet; doing so would
 *       expose username-existence to anyone who hits the form.</li>
 *   <li>{@link #completeRegistration(String, String)} — consume a token and
 *       persist a {@code MyUserEntity} with the chosen password and the
 *       per-mandant default role set.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RegistrationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RegistrationTokenRepository tokenRepository;
    private final MyUserRepository userRepository;
    private final ISetupConfigService setupConfigService;
    private final ObjectProvider<SystemMailSender> systemMailSenderProvider;
    private final PasswordEncoder passwordEncoder;
    private final SelfServiceProperties properties;
    private final IMailTemplateProvider mailTemplateProvider;
    private final MandateMenuConfigRepository mandateMenuConfigRepository;

    /** Karte 3280, absent in tests that build the service by hand. */
    @Setter(onMethod_ = @Autowired(required = false))
    private MandatAdressen adressen;

    /** Karte 2612: Mails in der Sprache der Seite; ohne i18n bleibt es Deutsch. */
    private ch.plaintext.I18nProvider i18n;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setI18n(ch.plaintext.I18nProvider i18n) {
        this.i18n = i18n;
    }

    /**
     * Initiate registration for {@code email} on {@code mandat}.
     *
     * <p>Returns silently if the mandant has self-registration disabled. If a
     * {@link MyUserEntity} with this username already exists, its owner gets a mail with
     * the way to sign in instead: same outcome and same work, so the caller cannot probe
     * for existing accounts (Karte 3083). The verification e-mail is sent via
     * the configured GLOBAL system mail account (Mailbox); delivery is out-of-band.
     */
    @Transactional
    public RegistrationOutcome startRegistration(String email, String mandat, String publicBaseUrl) {
        if (email == null || email.isBlank() || mandat == null || mandat.isBlank()) {
            return RegistrationOutcome.INVALID_INPUT;
        }
        if (!setupConfigService.isSelfRegistrationEnabled(mandat)) {
            return RegistrationOutcome.DISABLED;
        }
        String normalised = email.trim().toLowerCase();
        if (userRepository.findByUsername(normalised) != null) {
            log.info("Self-registration for an existing account: owner is notified (mandat={})", mandat);
            return versandErgebnis(sendHatKontoMail(mandat, normalised, publicBaseUrl));
        }

        // SECURITY (card 307, K2.3): the clear-text token only in the link, in the DB only the SHA-256 hash.
        String rawToken = generateToken();
        RegistrationToken token = new RegistrationToken();
        token.setTokenHash(SelfServiceTokenHash.sha256Hex(rawToken));
        token.setEmail(normalised);
        token.setMandat(mandat);
        Instant now = Instant.now();
        token.setIssuedAt(now);
        token.setExpiresAt(now.plus(properties.getRegistrationTokenTtl()));
        tokenRepository.save(token);

        String link = buildLink(mandat, publicBaseUrl, "/register/verify", rawToken);
        // Karte 2554: a failed send is reported, otherwise the customer waits for a mail that never comes.
        // Karte 3083: existing accounts go through the same mail path above, so it does not reveal accounts.
        return versandErgebnis(sendVerificationEmail(mandat, normalised, link));
    }

    private static RegistrationOutcome versandErgebnis(boolean gesendet) {
        return gesendet ? RegistrationOutcome.ACCEPTED : RegistrationOutcome.VERSAND_FEHLER;
    }

    /**
     * Karte 2560: {@code email} in den Mandanten {@code mandat} einladen (Verein). Der Link fuehrt auf dieselbe
     * Bestaetigung wie die Selbstregistrierung; das Konto entsteht im Mandanten des Einladenden.
     */
    @Transactional
    public EinladungOutcome einladen(String email, String mandat, String einladender, String publicBaseUrl) {
        String normalised = email == null ? "" : email.trim().toLowerCase();
        if (!normalised.matches("[^@\\s]++@[^@\\s.]++(?:\\.[^@\\s.]++)++") || mandat == null || mandat.isBlank()) {
            return EinladungOutcome.UNGUELTIG;
        }
        if (userRepository.findByUsername(normalised) != null) {
            return EinladungOutcome.HAT_KONTO;
        }
        Instant now = Instant.now();
        if (tokenRepository.countByMandatAndEinladungTrueAndConsumedAtIsNullAndExpiresAtAfter(mandat, now)
                >= properties.getMaxOffeneEinladungen()) {
            return EinladungOutcome.ZU_VIELE;
        }
        String rawToken = generateToken();
        RegistrationToken token = new RegistrationToken();
        token.setTokenHash(SelfServiceTokenHash.sha256Hex(rawToken));
        token.setEmail(normalised);
        token.setMandat(mandat);
        token.setEinladung(true);
        token.setIssuedAt(now);
        token.setExpiresAt(now.plus(properties.getEinladungTtl()));
        tokenRepository.save(token);
        String link = buildLink(mandat, publicBaseUrl, "/register/verify", rawToken);
        RenderedMail mail = mailTemplateProvider.render(mandat, "auth.einladung", "Einladung zu Plaintext",
                """
                Hallo,

                {von} lädt Sie ein, im gemeinsamen Konto mitzuarbeiten.
                Wählen Sie über den folgenden Link ein Passwort (gültig für {tage} Tage):

                {link}

                Falls Sie damit nichts anfangen können, ignorieren Sie diese Nachricht.
                """,
                Map.of("von", einladender == null ? "Jemand" : einladender,
                        "tage", String.valueOf(properties.getEinladungTtl().toDays()), "link", link));
        return sende(mandat, normalised, mail) ? EinladungOutcome.GESENDET : EinladungOutcome.VERSAND_FEHLER;
    }

    /** Karte 3425: with the password way off nobody chooses one; the account gets a random one, as with the e-mail code. */
    public boolean passwortWaehlbar() {
        return setupConfigService.isPasswordManagementEnabled(properties.getDefaultMandat());
    }

    /** Karte 3393: the switch counts when the link is redeemed as well (24 h after the mail); an invitation is the admin's decision. */
    private boolean offen(RegistrationToken t) {
        return t.isEinladung() || setupConfigService.isSelfRegistrationEnabled(t.getMandat());
    }

    /**
     * Card 2410: whether the link can still be used — without consuming it. Same condition as {@code consumeToken}
     * (exists, not consumed, {@code expiresAt > now}), so the GET shows the form only when the POST would accept it.
     */
    @Transactional(readOnly = true)
    public boolean tokenGueltig(String tokenValue) {
        if (tokenValue == null || tokenValue.isBlank()) {
            return false;
        }
        Instant now = Instant.now();
        return tokenRepository.findByTokenHash(SelfServiceTokenHash.sha256Hex(tokenValue))
                .filter(t -> !t.isConsumed() && t.getExpiresAt() != null && t.getExpiresAt().isAfter(now) && offen(t))
                .isPresent();
    }

    /**
     * Validate a token and create the {@link MyUserEntity}. The token is
     * marked consumed in the same transaction.
     */
    @Transactional
    public RegistrationResult completeRegistration(String tokenValue, String password) {
        boolean mitPasswort = passwortWaehlbar();
        if (tokenValue == null || tokenValue.isBlank()
                || mitPasswort && (password == null || password.length() < 8)) {
            return RegistrationResult.invalid();
        }
        String hash = SelfServiceTokenHash.sha256Hex(tokenValue);
        Optional<RegistrationToken> tokenOpt = tokenRepository.findByTokenHash(hash);
        if (tokenOpt.isEmpty()) {
            return RegistrationResult.invalid();
        }
        RegistrationToken token = tokenOpt.get();
        if (!offen(token)) {
            return RegistrationResult.invalid();
        }
        Instant now = Instant.now();
        // SECURITY (card 307, K2.3): redeem ATOMICALLY (conditional UPDATE) instead of check-then-set —
        // prevents TOCTOU/replay on parallel calls. n==1 => token consumed exclusively.
        if (tokenRepository.consumeToken(hash, now) != 1) {
            return RegistrationResult.invalid();
        }
        if (userRepository.findByUsername(token.getEmail()) != null) {
            // The token has already been consumed (atomically); no duplicate account arises.
            return RegistrationResult.invalid();
        }
        String mandat = kontoAnlegen(token.getEmail(), token.getMandat(), mitPasswort ? password : generateToken(), token.isEinladung());
        if (mandat == null) {
            return RegistrationResult.invalid(); // a second link of the same address was faster, as above
        }

        // Karte 2596: der eigene Mandant traegt die Adresse im Namen, darum nicht ins Log
        log.info("Self-registration completed for {} on mandat={}", Log.mail(token.getEmail()),
                token.isEinladung() || !mandantJeRegistrierung() ? mandat : "(eigener)");
        return RegistrationResult.success(token.getEmail());
    }

    /**
     * Karte 3156: account of an address proven by code or link. It gets a random password nobody knows; the owner may
     * set one in the profile after signing in by e-mail. Karte 3184: if a second sign-in of the same address was faster,
     * its account stays and this one uses it.
     */
    @Transactional
    public void kontoOhnePasswort(String email, String mandat) {
        if (kontoAnlegen(email, mandat, generateToken(), false) != null) {
            log.info("Account without password created for {}", Log.mail(email));
        }
    }

    /** Karte 3280: under the address of another tenant the new account belongs to that one. */
    private boolean mandantJeRegistrierung() {
        return properties.isMandantJeRegistrierung()
                && (adressen == null || properties.getDefaultMandat().equalsIgnoreCase(adressen.oeffentlichesMandat()));
    }

    /** @return tenant of the new account, or {@code null} if the account exists by now (Karte 3184) */
    private String kontoAnlegen(String email, String mandatVorgabe, String password, boolean einladung) {
        MyUserEntity user = userRepository.neuesKonto(email); // before the tenant, or the slower one fails there
        if (user == null) {
            return null;
        }
        user.setPassword(passwordEncoder.encode(password));
        // Convention: the BARE role name is stored; MyUserDetailsService prefixes it with
        // "ROLE_" at login. Previously "ROLE_USER" stood here by mistake -> the authority became
        // "ROLE_ROLE_USER" (ineffective). Correct is "user" (card 306, existing data migrated via Flyway).
        user.addRole("user");
        // Karte 2560: eine Einladung bleibt im Mandanten des Einladenden.
        String mandat = !einladung && mandantJeRegistrierung()
                ? neuerMandant(email) : mandatVorgabe.toLowerCase();
        user.addRole("PROPERTY_MANDAT_" + mandat);
        properties.getStandardRollen().stream()
                .filter(r -> r != null && !r.isBlank())
                .map(String::trim)
                .forEach(user::addRole);
        userRepository.save(user);
        return mandat;
    }

    /**
     * Karte 2566: the roles a new account gets when it arrives through another door than the
     * registration form (OIDC auto-create: Google, Microsoft, GitHub via Keycloak). With
     * {@code mandant-je-registrierung} it is a mandant of its own plus the standard roles, exactly as
     * {@link #completeRegistration}; otherwise empty, and the caller keeps its own defaults.
     */
    @Transactional
    public java.util.Set<String> rollenFuerNeuesKonto(String email) {
        if (!mandantJeRegistrierung()) {
            return java.util.Set.of();
        }
        java.util.Set<String> rollen = new java.util.LinkedHashSet<>();
        rollen.add("user");
        rollen.add("PROPERTY_MANDAT_" + neuerMandant(email));
        properties.getStandardRollen().stream()
                .filter(r -> r != null && !r.isBlank())
                .map(String::trim)
                .forEach(rollen::add);
        return rollen;
    }

    /**
     * Karte 2554: a mandant of its own for one self-registered customer; the {@link MandateMenuConfig}
     * row makes it a regular mandant, exactly as «Mandate › Neu» does. Karte 2596 (Entscheid Daniel):
     * the name carries the e-mail address ({@link #mandantAusEmail}), taken names get -2 … -9; only
     * without a usable address (or all taken) it stays random.
     */
    private String neuerMandant(String email) {
        String basis = mandantAusEmail(email);
        for (int versuch = 0; versuch < 13; versuch++) {
            String kandidat = basis == null || versuch > 8 ? "k" + zufall(10)
                    : versuch == 0 ? basis : basis + "-" + (versuch + 1);
            if (!mandateMenuConfigRepository.existsByMandateName(kandidat)) {
                MandateMenuConfig config = new MandateMenuConfig();
                config.setMandateName(kandidat);
                mandateMenuConfigRepository.save(config);
                return kandidat;
            }
        }
        throw new IllegalStateException("Kein freier Mandantenname gefunden");
    }

    /**
     * Karte 2596: «daniel@marthaler.io» → «daniel-marthaler-io». Erlaubt sind nur die Zeichen von
     * {@code DeepLinkFormat.MANDAT} ([a-z0-9][a-z0-9_-]{0,63}); 60 Zeichen lassen Platz für «-9».
     */
    static String mandantAusEmail(String email) {
        if (email == null) {
            return null;
        }
        String s = email.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        s = s.length() > 60 ? s.substring(0, 60) : s;
        s = org.apache.commons.lang3.StringUtils.strip(s, "-");
        // "myuserid" ist als Name einer Authority reserviert
        return s.isEmpty() || s.contains("myuserid") ? null : s;
    }

    private static String zufall(int laenge) {
        String zeichen = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder(laenge);
        for (int i = 0; i < laenge; i++) {
            sb.append(zeichen.charAt(RANDOM.nextInt(zeichen.length())));
        }
        return sb.toString();
    }

    private boolean sendVerificationEmail(String mandat, String to, String link) {
        SystemMailSender sender = systemMailSenderProvider.getIfAvailable();
        if (sender == null) {
            log.warn("Verification e-mail not sent (no SystemMailSender / Mailbox unavailable), mandat={}", mandat);
            return false;
        }
        Long accountId = setupConfigService.getSystemMailAccountId();
        if (accountId == null) {
            log.warn("Verification e-mail not sent: no GLOBAL system mail account configured (mandat={})", mandat);
            return false;
        }
        String sprache = SelfServiceController.sprache();
        String defaultBetreff = "Bitte bestätigen Sie Ihre E-Mail-Adresse";
        String defaultBody = """
                Hallo,

                jemand hat mit dieser E-Mail-Adresse ein Konto angefragt.
                Bestätigen Sie die Adresse über den folgenden Link
                (gültig für {stunden} Stunden):

                {link}

                Falls Sie das nicht waren, ignorieren Sie diese Nachricht.
                """;
        RenderedMail mail = mailTemplateProvider.render(mandat, "auth.registration", MailSprache.uebersetze(i18n, defaultBetreff, sprache),
                MailSprache.uebersetze(i18n, defaultBody, sprache),
                Map.of("stunden", String.valueOf(properties.getRegistrationTokenTtl().toHours()), "link", link));
        return sende(mandat, to, mail);
    }

    /**
     * Karte 3083: registration with an address that already has an account. Links to the sign-in pages only, no
     * one-time token: nobody asked to be signed in, and OIDC accounts sign in there as well.
     */
    private boolean sendHatKontoMail(String mandat, String to, String publicBaseUrl) {
        String sprache = SelfServiceController.sprache();
        String defaultBetreff = "Sie haben bereits ein Konto";
        String defaultBody = """
                Hallo,

                jemand wollte mit dieser E-Mail-Adresse ein Konto anlegen. Es gibt bereits eines.

                Anmelden: {anmelden}
                Passwort vergessen: {passwort}

                Falls Sie das nicht waren, ignorieren Sie diese Nachricht. Ihr Konto bleibt unverändert.
                """;
        RenderedMail mail = mailTemplateProvider.render(mandat, "auth.registration-konto", MailSprache.uebersetze(i18n, defaultBetreff, sprache),
                MailSprache.uebersetze(i18n, defaultBody, sprache),
                Map.of("anmelden", adresse(mandat, publicBaseUrl, "/login.html"), "passwort", adresse(mandat, publicBaseUrl, "/password-reset")));
        return sende(mandat, to, mail);
    }

    /** Ein Auth-Mail ueber das GLOBAL-System-Konto senden; {@code false} bei jedem Fehler (geloggt, ohne Adresse). */
    private boolean sende(String mandat, String to, RenderedMail mail) {
        SystemMailSender sender = systemMailSenderProvider.getIfAvailable();
        Long accountId = setupConfigService.getSystemMailAccountId();
        if (sender == null || accountId == null) {
            log.warn("Auth-Mail nicht gesendet: kein SystemMailSender oder kein System-Konto (mandat={})", mandat);
            return false;
        }
        try {
            if (!sender.sendSystemMail(accountId, to, mail.betreff(), mail.body(), false)) {
                log.warn("Verification e-mail could not be sent for mandat={}", mandat);
                return false;
            }
            return true;
        } catch (Exception e) {
            log.warn("Could not send verification e-mail for mandat={}: {}", mandat, e.getMessage());
            return false;
        }
    }

    private String buildLink(String mandat, String requestBaseUrl, String path, String token) {
        return adresse(mandat, requestBaseUrl, path) + "?token=" + token;
    }

    private String adresse(String mandat, String requestBaseUrl, String path) {
        String base = properties.getPublicBaseUrl().isBlank()
                ? requestBaseUrl
                : properties.getPublicBaseUrl();
        // Karte 3280: the main address of the tenant comes first, the instance has only one public-base-url
        base = adressen == null ? base : adressen.basis(mandat, base);
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + path;
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public enum EinladungOutcome {
        GESENDET, HAT_KONTO, ZU_VIELE, UNGUELTIG, VERSAND_FEHLER
    }

    public enum RegistrationOutcome {
        ACCEPTED, DISABLED, INVALID_INPUT, VERSAND_FEHLER
    }

    public record RegistrationResult(boolean ok, String username) {
        public static RegistrationResult success(String username) {
            return new RegistrationResult(true, username);
        }
        public static RegistrationResult invalid() {
            return new RegistrationResult(false, null);
        }
    }
}
