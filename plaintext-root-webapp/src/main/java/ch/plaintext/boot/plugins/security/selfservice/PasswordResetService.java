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
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.mailtemplate.IMailTemplateProvider;
import ch.plaintext.mailtemplate.IMailTemplateProvider.RenderedMail;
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
 * Token-based password reset flow.
 *
 * <p>Two phases mirror {@link RegistrationService}:
 * <ol>
 *   <li>{@link #startReset(String, String, String)} — issue a one-time token
 *       for an existing user and queue a reset e-mail. The response is the
 *       same regardless of whether the username exists, so the form does not
 *       leak account presence.</li>
 *   <li>{@link #completeReset(String, String)} — consume the token and
 *       replace the bcrypt password hash on the {@code MyUserEntity}.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PasswordResetTokenRepository tokenRepository;
    private final MyUserRepository userRepository;
    private final ISetupConfigService setupConfigService;
    private final ObjectProvider<SystemMailSender> systemMailSenderProvider;
    private final PasswordEncoder passwordEncoder;
    private final SelfServiceProperties properties;
    private final IMailTemplateProvider mailTemplateProvider;

    /** Karte 2612: Mails in der Sprache der Seite; ohne i18n bleibt es Deutsch. */
    private ch.plaintext.I18nProvider i18n;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setI18n(ch.plaintext.I18nProvider i18n) {
        this.i18n = i18n;
    }

    /** Card 1495: remember-me tokens and sessions end in one place for every credential change. */
    private final AnmeldedatenWiderruf anmeldedatenWiderruf;

    /** Karte 3280, absent in tests that build the service by hand. */
    @Setter(onMethod_ = @Autowired(required = false))
    private MandatAdressen adressen;

    @Transactional
    public ResetOutcome startReset(String username, String mandat, String publicBaseUrl) {
        if (username == null || username.isBlank() || mandat == null || mandat.isBlank()) {
            return ResetOutcome.INVALID_INPUT;
        }
        if (!setupConfigService.isPasswordResetLinkEnabled(mandat)) {
            return ResetOutcome.DISABLED;
        }
        String normalised = username.trim().toLowerCase();
        MyUserEntity user = userRepository.findByUsername(normalised);
        if (user == null || user.isGesperrt()) {
            log.info("Password-reset request for unknown or locked username on mandat={}", mandat);
            return ResetOutcome.ACCEPTED;
        }

        // SECURITY (card 307, K2.3): the clear-text token only in the link, in the DB only the SHA-256 hash.
        String rawToken = generateToken();
        PasswordResetToken token = new PasswordResetToken();
        token.setTokenHash(SelfServiceTokenHash.sha256Hex(rawToken));
        token.setUsername(normalised);
        token.setMandat(mandat);
        Instant now = Instant.now();
        token.setIssuedAt(now);
        token.setExpiresAt(now.plus(properties.getPasswordResetTokenTtl()));
        tokenRepository.save(token);

        String link = buildLink(mandat, publicBaseUrl, "/password-reset/confirm", rawToken);
        // Karte 3083: in the background, otherwise the time the mail server takes tells that the account exists.
        // The language comes from the request, so it is read here.
        String sprache = SelfServiceController.sprache();
        Thread.startVirtualThread(() -> sendResetEmail(mandat, normalised, link, sprache));
        return ResetOutcome.ACCEPTED;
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
                .filter(t -> setupConfigService.isPasswordResetLinkEnabled(t.getMandat())) // Karte 3425: off ends sent links
                .filter(t -> !t.isConsumed() && t.getExpiresAt() != null && t.getExpiresAt().isAfter(now))
                .map(t -> userRepository.findByUsername(t.getUsername()))
                .filter(u -> !u.isGesperrt())
                .isPresent();
    }

    @Transactional
    public ResetResult completeReset(String tokenValue, String newPassword) {
        if (tokenValue == null || tokenValue.isBlank()
                || newPassword == null || newPassword.length() < 8) {
            return ResetResult.invalid();
        }
        String hash = SelfServiceTokenHash.sha256Hex(tokenValue);
        Optional<PasswordResetToken> tokenOpt = tokenRepository.findByTokenHash(hash);
        if (tokenOpt.isEmpty()) {
            return ResetResult.invalid();
        }
        PasswordResetToken token = tokenOpt.get();
        if (!setupConfigService.isPasswordResetLinkEnabled(token.getMandat())) {
            return ResetResult.invalid();
        }
        Instant now = Instant.now();
        // SECURITY (card 307, K2.3): redeem ATOMICALLY (conditional UPDATE) instead of check-then-set — prevents
        // TOCTOU/replay on parallel calls. n==1 => we have consumed the token exclusively.
        if (tokenRepository.consumeToken(hash, now) != 1) {
            return ResetResult.invalid();
        }
        MyUserEntity user = userRepository.findByUsername(token.getUsername());
        if (user == null || user.isGesperrt()) {
            return ResetResult.invalid();
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        // SECURITY (card 307 K2.3, card 314 item 9): a stolen remember-me cookie or an open session
        // must not outlive the reset — since card 1495 the same place as every other credential change.
        anmeldedatenWiderruf.passwortGeaendert(user.getId(), token.getUsername());

        log.info("Password reset completed for {} on mandat={}", Log.mail(token.getUsername()), token.getMandat());
        return ResetResult.success(token.getUsername());
    }

    private void sendResetEmail(String mandat, String to, String link, String sprache) {
        SystemMailSender sender = systemMailSenderProvider.getIfAvailable();
        if (sender == null) {
            log.warn("Password-reset e-mail not sent (no SystemMailSender / Mailbox unavailable), mandat={}", mandat);
            return;
        }
        Long accountId = setupConfigService.getSystemMailAccountId();
        if (accountId == null) {
            log.warn("Password-reset e-mail not sent: no GLOBAL system mail account configured (mandat={})", mandat);
            return;
        }
        String defaultBetreff = "Passwort zurücksetzen";
        String defaultBody = """
                Hallo,

                jemand hat angefragt, das Passwort für dieses Konto zurückzusetzen.
                Verwenden Sie den folgenden Link (gültig für {stunden} Stunden):

                {link}

                Falls Sie das nicht waren, ignorieren Sie diese Nachricht — Ihr
                aktuelles Passwort bleibt unverändert.
                """;
        RenderedMail mail = mailTemplateProvider.render(mandat, "auth.password-reset", MailSprache.uebersetze(i18n, defaultBetreff, sprache),
                MailSprache.uebersetze(i18n, defaultBody, sprache),
                Map.of("stunden", String.valueOf(properties.getPasswordResetTokenTtl().toHours()), "link", link));
        try {
            if (!sender.sendSystemMail(accountId, to, mail.betreff(), mail.body(), false)) {
                log.warn("Password-reset e-mail could not be sent for mandat={}", mandat);
            }
        } catch (Exception e) {
            log.warn("Could not send password-reset e-mail for mandat={}: {}", mandat, e.getMessage());
        }
    }

    private String buildLink(String mandat, String requestBaseUrl, String path, String token) {
        String base = properties.getPublicBaseUrl().isBlank()
                ? requestBaseUrl
                : properties.getPublicBaseUrl();
        // Karte 3280: the main address of the tenant comes first, the instance has only one public-base-url
        base = adressen == null ? base : adressen.basis(mandat, base);
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + path + "?token=" + token;
    }

    private static String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public enum ResetOutcome {
        ACCEPTED, DISABLED, INVALID_INPUT
    }

    public record ResetResult(boolean ok, String username) {
        public static ResetResult success(String username) {
            return new ResetResult(true, username);
        }
        public static ResetResult invalid() {
            return new ResetResult(false, null);
        }
    }
}
