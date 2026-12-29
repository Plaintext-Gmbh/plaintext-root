/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.oidc;

import org.springframework.beans.factory.annotation.Autowired;
import lombok.Setter;
import ch.plaintext.boot.plugins.adresse.AdressenService;
import ch.plaintext.framework.PrivilegedRoleRules;
import ch.plaintext.security.Systemlauf;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class PlaintextOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    /** Error code of a sign-in whose provider does not vouch for the address. */
    public static final String EMAIL_NICHT_BESTAETIGT = "email_not_verified";

    private final MyUserRepository userRepository;
    private final OidcConfigService oidcConfigService;
    private final ch.plaintext.boot.plugins.security.PlaintextSecurityProperties securityProperties;
    private final OidcUserService delegate = new OidcUserService();

    /** Karte 3280, absent in tests that build the service by hand. */
    @Setter(onMethod_ = @Autowired(required = false))
    private AdressenService adressen;

    /**
     * Karte 3156: with the sign-in by e-mail code an account is linked or created only after such a code ({@link KontoBestaetigen}).
     * That code is the proof of the address, so {@code email_verified} of the provider is not needed then.
     */
    @org.springframework.beans.factory.annotation.Value("#{'${plaintext.login.art:}' == 'email-code'}")
    private boolean verknuepfenNurMitCode;

    /**
     * Karte 2566: damit eine Neuanlage per OIDC wie die Registrierung einen eigenen Mandanten bekommt. Erst beim Login
     * aufgeloest: RegistrationService braucht den PasswordEncoder der Security-Konfiguration, die ihrerseits diesen
     * Dienst braucht (sonst Kreis beim Start).
     */
    private org.springframework.beans.factory.ObjectProvider<ch.plaintext.boot.plugins.security.selfservice.RegistrationService> registrationService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRegistrationService(org.springframework.beans.factory.ObjectProvider<ch.plaintext.boot.plugins.security.selfservice.RegistrationService> registrationService) {
        this.registrationService = registrationService;
    }

    /**
     * SECURITY (card 314, item 12): requires {@code email_verified=true} before an existing
     * local account is bound to an IdP {@code sub} for the first time. Fail-closed: a missing
     * claim counts as "not verified". Can be switched off via
     * {@code plaintext.security.oidc-require-verified-email=false}, in case an IdP demonstrably does
     * not deliver the claim.
     */
    private void requireVerifiedEmail(OidcUser oidcUser, String username, String usernameAttr) {
        if (!securityProperties.isOidcRequireVerifiedEmail()) {
            return;
        }
        Object claim = oidcUser.getClaim("email_verified");
        boolean verified = (claim instanceof Boolean b && b)
                || (claim instanceof String s && Boolean.parseBoolean(s));
        if (verified) {
            return;
        }
        log.warn("OIDC-Verlinkung abgelehnt: email_verified={} fuer bestehenden Benutzer '{}' "
                        + "(Attribut '{}'). Ein bestehendes Konto wird nur mit verifizierter Adresse "
                        + "an einen IdP-Subject gebunden.",
                claim, Log.mail(username), usernameAttr);
        throw new OAuth2AuthenticationException(
                new OAuth2Error(EMAIL_NICHT_BESTAETIGT),
                "Die E-Mail-Adresse ist beim Identity-Provider nicht als verifiziert markiert. "
                        + "Das bestehende Konto wird deshalb nicht verknuepft.");
    }

    @Override
    @Transactional
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = delegate.loadUser(userRequest);

        OidcConfig config = oidcConfigService.getActiveConfig()
                .orElseThrow(() -> new OAuth2AuthenticationException(
                        new OAuth2Error("oidc_config_missing"), "Keine aktive OIDC-Konfiguration"));

        String oidcSubject = oidcUser.getSubject();
        String usernameAttr = config.getUsernameAttribute() != null ? config.getUsernameAttribute() : "email";
        String username = extractAttribute(oidcUser, usernameAttr);

        if (username == null || username.isBlank()) {
            log.error("OIDC login failed: attribute '{}' is empty for subject {}", usernameAttr, oidcSubject);
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("missing_attribute"),
                    "OIDC-Attribut '" + usernameAttr + "' fehlt");
        }

        log.info("OIDC login attempt: subject={}, username={}", oidcSubject, Log.mail(username));

        // 1. Try to find user by OIDC subject (already linked)
        MyUserEntity localUser = userRepository.findByOidcSubject(oidcSubject);

        // 2. Try to find by username/email (first login migration)
        if (localUser == null) {
            localUser = verknuepfeBestehenden(oidcUser, username, usernameAttr);
        }

        // 3. Auto-create if configured
        if (localUser == null) {
            localUser = neuAnlegen(oidcUser, username, usernameAttr, config);
        }

        if (localUser.isGesperrt()) { // Karte 3243: the exception also rolls back a link made above
            log.warn("OIDC-Anmeldung abgelehnt: Konto id={} ist gesperrt", localUser.getId());
            throw new OAuth2AuthenticationException(new OAuth2Error("access_denied"), "Anmeldung nicht möglich");
        }

        // Build authorities matching local login format
        List<GrantedAuthority> authorities = buildAuthorities(localUser);

        return new LokalerOidcUser(authorities, oidcUser, usernameAttr, localUser.getUsername());
    }

    /** Named after the local account: remember-me, extra tenants and TOTP look the account up by this name. */
    @SuppressWarnings("java:S2160") // equals of the parent compares getName(), which is the local name here
    private static final class LokalerOidcUser extends DefaultOidcUser {

        private final String benutzername;

        LokalerOidcUser(List<GrantedAuthority> authorities, OidcUser anbieter, String usernameAttr, String benutzername) {
            super(authorities, anbieter.getIdToken(), anbieter.getUserInfo(), usernameAttr);
            this.benutzername = benutzername;
        }

        @Override
        public String getName() {
            return benutzername;
        }
    }

    /** Step 2: links an existing local account (same username) to the IdP subject, or returns null. */
    private MyUserEntity verknuepfeBestehenden(OidcUser oidcUser, String username, String usernameAttr) {
        String oidcSubject = oidcUser.getSubject();
        MyUserEntity localUser = userRepository.findByUsername(username);
        // A second first login of the same provider account created it since the search by subject.
        if (localUser != null && !oidcSubject.equals(localUser.getOidcSubject())) {
            // SECURITY (card 314, item 12): account takeover protection when linking.
            // Here an EXISTING local account is bound to an IdP 'sub' solely on the basis of
            // the mail address delivered by the IdP. If the IdP permits
            // unverified addresses, somebody could register there with the address of an
            // existing user and afterwards take over that user's account.
            // On the first linking we therefore require email_verified=true.
            // Already linked accounts (findByOidcSubject) are not affected; an IdP without the claim is not
            // accepted silently, but rejected with a clear message.
            if (verknuepfenNurMitCode) {
                throw new KontoBestaetigen(username, oidcSubject);
            }
            requireVerifiedEmail(oidcUser, username, usernameAttr);
            // Link existing user with OIDC subject
            localUser.setOidcSubject(oidcSubject);
            userRepository.save(localUser);
            log.info("Linked existing user '{}' (id={}) with OIDC subject {}",
                    Log.mail(username), localUser.getId(), oidcSubject);
        }
        return localUser;
    }

    /** Links the account of a visitor who has just proven the mailbox in the browser the provider sign-in came from. */
    @Transactional
    public void verknuepfeBestaetigt(KontoBestaetigen offen) {
        MyUserEntity konto = userRepository.findByUsername(offen.getBenutzername());
        konto.setOidcSubject(offen.getOidcSubject());
        userRepository.save(konto);
        log.info("Linked existing user '{}' (id={}) with OIDC subject {} after e-mail code",
                Log.mail(offen.getBenutzername()), konto.getId(), offen.getOidcSubject());
    }

    /** Step 3: creates the account if the configuration allows it, otherwise rejects the login. */
    private MyUserEntity neuAnlegen(OidcUser oidcUser, String username, String usernameAttr, OidcConfig config) {
        String oidcSubject = oidcUser.getSubject();
        if (!config.isAutoCreateUsers()) {
            log.warn("OIDC login rejected: user '{}' not found and auto-create disabled", Log.mail(username));
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("user_not_found"),
                    "Benutzer '" + username + "' ist nicht registriert");
        }

        // Karte 3156: a new account needs the proven address too. Otherwise somebody occupies the address of a stranger, who
        // later signs in by e-mail code and shares the account with them.
        if (verknuepfenNurMitCode) {
            throw new KontoBestaetigen(username, oidcSubject); // the code creates the account, verknuepfeBestaetigt links it
        }
        requireVerifiedEmail(oidcUser, username, usernameAttr);
        MyUserEntity neu = userRepository.neuesKonto(username);
        if (neu == null) {
            // Karte 3184: a second first login was faster. The same provider account goes on with it, any other
            // one has to pass the check for linking an existing account.
            MyUserEntity schneller = userRepository.findByOidcSubject(oidcSubject);
            return schneller != null ? schneller : verknuepfeBestehenden(oidcUser, username, usernameAttr);
        }
        ch.plaintext.boot.plugins.security.selfservice.RegistrationService reg =
                registrationService == null ? null : registrationService.getIfAvailable();
        java.util.Set<String> eigene = reg == null ? java.util.Set.of() : reg.rollenFuerNeuesKonto(username);
        MyUserEntity localUser = eigene.isEmpty() ? createNewUser(neu, oidcSubject, config)
                : createNewUser(neu, oidcSubject, eigene);
        log.info("Auto-created new user '{}' (id={}) from OIDC login", Log.mail(username), localUser.getId());
        return localUser;
    }

    private String extractAttribute(OidcUser oidcUser, String attributeName) {
        Object value = oidcUser.getAttribute(attributeName);
        if (value != null) {
            return value.toString();
        }
        // Fallback: try claims. According to the OidcUser contract getIdToken() is @NonNull, hence no
        // (always true) null check any more (Sonar S2589).
        value = oidcUser.getIdToken().getClaim(attributeName);
        if (value != null) {
            return value.toString();
        }
        return null;
    }

    /** Karte 2566: Neuanlage mit den Rollen der Selbstregistrierung (eigener Mandant). */
    private MyUserEntity createNewUser(MyUserEntity user, String oidcSubject, java.util.Set<String> rollen) {
        user.setPassword("");
        user.setOidcSubject(oidcSubject);
        Set<String> roles = new HashSet<>();
        rollen.stream().filter(r -> !PrivilegedRoleRules.isNieVergebbar(r)).forEach(roles::add);
        user.setRoles(roles);
        return userRepository.save(user);
    }

    private MyUserEntity createNewUser(MyUserEntity user, String oidcSubject, OidcConfig config) {
        user.setPassword(""); // No local password for OIDC users
        user.setOidcSubject(oidcSubject);

        // Set default roles
        Set<String> roles = new HashSet<>();
        if (config.getDefaultRoles() != null && !config.getDefaultRoles().isBlank()) {
            Arrays.stream(config.getDefaultRoles().split(","))
                    .map(String::trim)
                    .filter(r -> !r.isEmpty())
                    .filter(r -> !PrivilegedRoleRules.isNieVergebbar(r)) // Karte 2352: auch nicht aus der Konfiguration
                    .forEach(roles::add);
        }

        // Set default mandate
        String mandat = config.getDefaultMandat() != null ? config.getDefaultMandat() : "default";
        String derAdresse = adressen == null ? null : adressen.mandatDesRequests(); // Karte 3280
        roles.add("PROPERTY_MANDAT_" + (derAdresse == null ? mandat : derAdresse).toUpperCase());

        user.setRoles(roles);
        return userRepository.save(user);
    }

    private List<GrantedAuthority> buildAuthorities(MyUserEntity user) {
        List<GrantedAuthority> authorities = new ArrayList<>();

        // Add user ID
        authorities.add(new SimpleGrantedAuthority("PROPERTY_MYUSERID_" + user.getId()));

        // Add roles (same logic as MyUserDetailsService)
        if (user.getRoles() != null) {
            for (String role : user.getRoles()) {
                if (Systemlauf.istSystemrolle(role)) {
                    continue; // Karte 1863: die Maschinenrolle vergibt kein Anmeldeweg
                }
                if (role.toLowerCase().contains("mandat")) {
                    authorities.add(new SimpleGrantedAuthority(role.toUpperCase()));
                } else {
                    authorities.add(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()));
                }
            }
        }

        // Add startpage
        if (user.getStartpage() != null && !user.getStartpage().isEmpty()) {
            authorities.add(new SimpleGrantedAuthority("PROPERTY_STARTPAGE_" + user.getStartpage()));
        }

        return authorities;
    }
}
