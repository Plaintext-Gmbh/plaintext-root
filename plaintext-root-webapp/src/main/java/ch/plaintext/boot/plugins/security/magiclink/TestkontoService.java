/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.magiclink;

import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.menuesteuerung.model.MandateMenuConfig;
import ch.plaintext.menuesteuerung.persistence.MandateMenuConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.ott.InvalidOneTimeTokenException;
import org.springframework.security.authentication.ott.OneTimeTokenAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

/**
 * Karte 2622: legt das Testkonto in seinem eigenen Mandanten an und stellt dafuer Einmal-Links aus.
 *
 * <p>Grenzen: nur das konfigurierte Konto; es darf ausser {@code user} und seinem Mandanten keine Rolle
 * tragen, und der Mandant darf keine anderen Benutzer haben (sonst ist alles aus). Ein Link gilt einmal
 * und {@link TestkontoProperties#getTtl()} lang; Speicher und Einloesung sind die des Magic-Links
 * (Hash in der DB, atomares Einloesen). Ausgestellt wird er nur gegen den Schluessel aus dem Vault.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TestkontoService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ROLLE_USER = "user";
    private static final String MANDATSROLLE = "PROPERTY_MANDAT_";

    private final TestkontoProperties properties;
    private final MyUserRepository userRepository;
    private final UserMandateRepository userMandateRepository;
    private final MandateMenuConfigRepository mandateRepository;
    private final MagicLinkTokenRepository tokenRepository;
    private final HashedOneTimeTokenService oneTimeTokenService;
    private final PasswordEncoder passwordEncoder;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void einrichten() {
        if (!properties.isAktiv()) {
            return;
        }
        String mandat = mandat();
        if ("default".equals(mandat) || fremdeBenutzerImMandant(mandat)) {
            log.error("TESTKONTO AUS: Mandant '{}' ist kein eigener Test-Mandant (default oder andere Benutzer darin)", mandat);
            return;
        }
        if (!mandateRepository.existsByMandateName(mandat)) {
            MandateMenuConfig config = new MandateMenuConfig();
            config.setMandateName(mandat);
            mandateRepository.save(config);
            log.info("Testkonto: Mandant '{}' angelegt", mandat);
        }
        MyUserEntity user = userRepository.findByUsername(properties.getBenutzer());
        if (user == null) {
            user = new MyUserEntity();
            user.setUsername(properties.getBenutzer());
            // Zufaelliges Wegwerf-Passwort, nirgends ausgegeben: Anmeldung nur ueber den Einmal-Link.
            user.setPassword(passwordEncoder.encode(zufall()));
            user.setPasswordless(false);
            user.setMustChangePassword(false);
            user.setVorname("Test");
            user.setNachname("Konto");
            user.addRole(ROLLE_USER);
            user.setMandat(mandat);
            userRepository.save(user);
            log.info("Testkonto: Konto im Mandanten '{}' angelegt", mandat);
        } else if (!geeignet(user)) {
            log.error("TESTKONTO AUS: Das konfigurierte Konto hat andere Rollen oder einen anderen Mandanten; es wird nicht veraendert");
        }
    }

    /** Stellt einen Einmal-Link-Token aus, wenn der Schluessel passt; sonst leer. */
    @Transactional
    public Optional<String> ausstellen(String schluessel) {
        if (!properties.isAktiv() || !schluesselPasst(schluessel) || !kontoBereit()) {
            return Optional.empty();
        }
        String roh = zufall();
        Instant jetzt = Instant.now();
        MagicLinkToken token = new MagicLinkToken();
        token.setTokenHash(HashedOneTimeTokenService.hashToken(roh));
        token.setUsername(properties.getBenutzer());
        token.setMandat(mandat());
        token.setIssuedAt(jetzt);
        token.setExpiresAt(jetzt.plus(properties.getTtl()));
        tokenRepository.save(token);
        log.info("Testkonto: Einmal-Link ausgestellt (gueltig bis {})", token.getExpiresAt());
        return Optional.of(roh);
    }

    /**
     * Loest einen Einmal-Link ein; liefert den Benutzernamen, wenn er dem Testkonto gehoert und noch gilt.
     * Ohne eigene Transaktion: ein abgewiesener Token wuerde sie sonst rollback-only markieren (500 statt 403).
     */
    public Optional<String> einloesen(String roh) {
        if (!properties.isAktiv() || roh == null || roh.isBlank() || !kontoBereit()) {
            return Optional.empty();
        }
        // Nur Tokens des Testkontos, ein Magic-Link eines anderen Kontos wird hier nicht verbraucht.
        Optional<MagicLinkToken> token = tokenRepository.findByTokenHash(HashedOneTimeTokenService.hashToken(roh));
        if (token.isEmpty() || !properties.getBenutzer().equals(token.get().getUsername())) {
            return Optional.empty();
        }
        try {
            return Optional.of(oneTimeTokenService.consume(new OneTimeTokenAuthenticationToken(roh)).getUsername());
        } catch (InvalidOneTimeTokenException e) {
            return Optional.empty();
        }
    }

    boolean kontoBereit() {
        return !fremdeBenutzerImMandant(mandat()) && geeignet(userRepository.findByUsername(properties.getBenutzer()));
    }

    /** Nur {@code user} und die eigene Mandatsrolle, sonst nicht. */
    boolean geeignet(MyUserEntity user) {
        if (user == null || !mandat().equals(user.getMandat())) {
            return false;
        }
        // Zusatz-Mandate (user_mandate) wuerden dem Konto fremde Mandanten oeffnen.
        boolean nurEigenerMandant = userMandateRepository.findByUsernameAndActiveTrue(user.getUsername()).stream()
                .allMatch(m -> mandat().equalsIgnoreCase(m.getMandat()));
        if (!nurEigenerMandant) {
            return false;
        }
        String eigeneMandatsrolle = MANDATSROLLE + mandat().toUpperCase(Locale.ROOT);
        return user.getRoles().stream().allMatch(r -> ROLLE_USER.equalsIgnoreCase(r) || eigeneMandatsrolle.equalsIgnoreCase(r));
    }

    private boolean fremdeBenutzerImMandant(String mandat) {
        return userRepository.findAll().stream()
                .anyMatch(u -> mandat.equals(u.getMandat()) && !properties.getBenutzer().equals(u.getUsername()))
                || userMandateRepository.findByMandatAndActiveTrue(mandat).stream()
                .anyMatch(m -> !properties.getBenutzer().equals(m.getUsername()));
    }

    private boolean schluesselPasst(String schluessel) {
        if (schluessel == null || schluessel.isBlank()) {
            return false;
        }
        byte[] soll = properties.getSchluesselSha256().trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        byte[] ist = HashedOneTimeTokenService.hashToken(schluessel).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(soll, ist);
    }

    private String mandat() {
        return properties.getMandat().trim().toLowerCase(Locale.ROOT);
    }

    private static String zufall() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
