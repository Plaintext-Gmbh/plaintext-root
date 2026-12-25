/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.magiclink;

import ch.plaintext.boot.menu.ModuleRoleProperties;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.framework.PrivilegedRoleRules;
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
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Karte 2622: legt das Testkonto in seinem eigenen Mandanten an und stellt dafuer Einmal-Links aus.
 *
 * <p>Grenzen: nur das konfigurierte Konto; es darf ausser {@code user}, seinem Mandanten und den erlaubten
 * Modulrollen (Karte 2651, {@link #erlaubteModulrollen()}) keine Rolle tragen, und der Mandant darf keine anderen Benutzer haben (sonst ist alles aus). Ein Link gilt einmal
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
    /** Karte 2651: nie fuer das Testkonto, auch wenn sie als Modulrolle eingetragen sind. */
    private static final Set<String> GESPERRT = Set.of("admin", "root", "terminal");

    private final TestkontoProperties properties;
    private final MyUserRepository userRepository;
    private final UserMandateRepository userMandateRepository;
    private final MandateMenuConfigRepository mandateRepository;
    private final MagicLinkTokenRepository tokenRepository;
    private final HashedOneTimeTokenService oneTimeTokenService;
    private final PasswordEncoder passwordEncoder;
    private final ModuleRoleProperties moduleRoles;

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
            erlaubteModulrollen().forEach(user::addRole);
            userRepository.save(user);
            log.info("Testkonto: Konto im Mandanten '{}' angelegt", mandat);
        } else if (modulrollenAbgleichen(user)) {
            userRepository.save(user);
        } else if (!geeignet(user)) {
            log.error("TESTKONTO AUS: Das konfigurierte Konto hat andere Rollen oder einen anderen Mandanten; es wird nicht veraendert");
        }
    }

    /**
     * Karte 2651: die konfigurierten Modulrollen, soweit erlaubt (kleingeschrieben). Erlaubt ist nur ein Wert aus
     * {@code plaintext.menu.module-roles}, der weder gesperrt noch privilegiert noch Rolle eines strengen Moduls ist.
     */
    Set<String> erlaubteModulrollen() {
        Set<String> modul = klein(moduleRoles.getModuleRoles().values());
        Set<String> streng = moduleRoles.getStrengeModuleRoles().stream()
                .map(k -> moduleRoles.getModuleRoles().getOrDefault(k, k)).map(TestkontoService::klein1).collect(Collectors.toSet());
        Set<String> erlaubt = new TreeSet<>();
        for (String r : klein(properties.getModulrollen())) {
            if (modul.contains(r) && !GESPERRT.contains(r) && !streng.contains(r) && !PrivilegedRoleRules.isPrivileged(r)) {
                erlaubt.add(r);
            } else {
                log.error("TESTKONTO: Rolle '{}' abgelehnt (keine erlaubte Modulrolle)", r);
            }
        }
        return erlaubt;
    }

    /**
     * Gleicht die Modulrollen eines sonst passenden Kontos an die Konfiguration an; true, wenn etwas geaendert wurde.
     * Ein Konto mit anderen Rollen (admin, fremde Mandatsrolle, strenge Rolle) bleibt unberuehrt.
     */
    private boolean modulrollenAbgleichen(MyUserEntity user) {
        Set<String> erlaubt = erlaubteModulrollen();
        Set<String> modul = klein(moduleRoles.getModuleRoles().values());
        String eigene = MANDATSROLLE + mandat().toUpperCase(Locale.ROOT);
        List<String> weg = user.getRoles().stream()
                .filter(r -> !ROLLE_USER.equalsIgnoreCase(r) && !eigene.equalsIgnoreCase(r) && !erlaubt.contains(klein1(r)))
                .toList();
        if (!mandat().equals(user.getMandat()) || !weg.stream().allMatch(r -> modul.contains(klein1(r)) && !PrivilegedRoleRules.isPrivileged(r))) {
            return false;
        }
        Set<String> vorher = Set.copyOf(user.getRoles());
        weg.forEach(user::removeRole);
        erlaubt.stream().filter(r -> user.getRoles().stream().noneMatch(r::equalsIgnoreCase)).forEach(user::addRole);
        if (vorher.equals(Set.copyOf(user.getRoles()))) {
            return false;
        }
        log.info("Testkonto: Modulrollen gesetzt: {}", erlaubt);
        return true;
    }

    private static Set<String> klein(Collection<String> werte) {
        return werte.stream().filter(v -> v != null && !v.isBlank()).map(TestkontoService::klein1).collect(Collectors.toSet());
    }

    private static String klein1(String v) {
        return v.trim().toLowerCase(Locale.ROOT);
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
            // consume() liefert null fuer ein unbekanntes oder abgelaufenes Token
            return Optional.ofNullable(oneTimeTokenService.consume(new OneTimeTokenAuthenticationToken(roh)))
                    .map(org.springframework.security.authentication.ott.OneTimeToken::getUsername);
        } catch (InvalidOneTimeTokenException e) {
            return Optional.empty();
        }
    }

    boolean kontoBereit() {
        return !fremdeBenutzerImMandant(mandat()) && geeignet(userRepository.findByUsername(properties.getBenutzer()));
    }

    /** Nur {@code user}, die eigene Mandatsrolle und erlaubte Modulrollen (Karte 2651), sonst nicht. */
    boolean geeignet(MyUserEntity user) {
        if (user == null || user.isGesperrt() || !mandat().equals(user.getMandat())) {
            return false;
        }
        // Zusatz-Mandate (user_mandate) wuerden dem Konto fremde Mandanten oeffnen.
        boolean nurEigenerMandant = userMandateRepository.findByUsernameAndActiveTrue(user.getUsername()).stream()
                .allMatch(m -> mandat().equalsIgnoreCase(m.getMandat()));
        if (!nurEigenerMandant) {
            return false;
        }
        String eigeneMandatsrolle = MANDATSROLLE + mandat().toUpperCase(Locale.ROOT);
        Set<String> erlaubt = erlaubteModulrollen();
        return user.getRoles().stream().allMatch(r -> ROLLE_USER.equalsIgnoreCase(r) || eigeneMandatsrolle.equalsIgnoreCase(r)
                || erlaubt.contains(klein1(r)));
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
