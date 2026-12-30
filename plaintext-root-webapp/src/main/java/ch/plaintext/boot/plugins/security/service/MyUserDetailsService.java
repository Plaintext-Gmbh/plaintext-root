/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.service;


import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import java.util.Set;
import java.util.EnumSet;
import ch.plaintext.security.Systemlauf;
import ch.plaintext.boot.plugins.security.lockout.AccountLockoutService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class MyUserDetailsService implements org.springframework.security.core.userdetails.UserDetailsService {

    /**
     * Authority that marks a forced password change (card 306). Is set when
     * {@code MyUserEntity.mustChangePassword} is true, and is turned by the
     * {@code PlaintextAuthenticationSuccessHandler} into a redirect to the password page.
     */
    public static final String MUST_CHANGE_PASSWORD_AUTHORITY = "PROPERTY_MUSTCHANGEPASSWORD";

    /**
     * Karte 3425 (Daniel, 30.12.2026): what an account with the tick «Nur über OpenID anmelden» may use: its own passkey, neither
     * password nor e-mail. The settings page names these accounts at the switch, from the same rule.
     */
    private static final Set<Weg> NUR_OPENID = EnumSet.of(Weg.OIDC, Weg.PASSKEY);

    private final MyUserRepository userRepository;
    private final AccountLockoutService lockoutService;

    public MyUserDetailsService(MyUserRepository userRepository,
                                AccountLockoutService lockoutService) {
        this.userRepository = userRepository;
        this.lockoutService = lockoutService;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        return loadUser(username, Weg.PASSWORT);
    }

    /** Whether the account may use this way at all; asked before a mail leaves and again when it is redeemed. */
    public static boolean darf(MyUserEntity user, Weg weg) {
        return !user.isGesperrt() && (!user.isPasswordless() || NUR_OPENID.contains(weg));
    }

    public UserDetails loadUser(String username, Weg weg) throws UsernameNotFoundException {
        MyUserEntity user = userRepository.findByUsername(username);
        if (user == null) {
            throw new UsernameNotFoundException("MyUserEntity not found");
        }
        if (!darf(user, weg)) { // Karte 3243: answered like an unknown name, the sign-in page must not tell
            throw new UsernameNotFoundException(user.isGesperrt() ? "Account is locked" : "User is OIDC-only, not allowed: " + weg);
        }

        List<SimpleGrantedAuthority> auth = new ArrayList<>();
        for (String role : user.getRoles()) {
            if (Systemlauf.istSystemrolle(role)) {
                continue; // Karte 1863: die Maschinenrolle vergibt kein Anmeldeweg
            }
            if(role.toLowerCase().contains("mandat")){
                auth.add(new SimpleGrantedAuthority( role.toUpperCase()));
            } else {
                auth.add(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase()));
            }
        }
        auth.add(new SimpleGrantedAuthority("PROPERTY_MYUSERID_" + user.getId()));
        if (user.getStartpage() != null && !user.getStartpage().isEmpty()) {
            auth.add(new SimpleGrantedAuthority("PROPERTY_STARTPAGE_"+user.getStartpage()));
        }
        // Card 306: signals a forced password change to the AuthenticationSuccessHandler
        // (e.g. the root initial password) -> redirect to the self-service page.
        if (user.isMustChangePassword() && !user.isPasswordless()) {
            auth.add(new SimpleGrantedAuthority(MUST_CHANGE_PASSWORD_AUTHORITY));
        }

        boolean accountNonLocked = !lockoutService.isLocked(user.getUsername());

        return new org.springframework.security.core.userdetails.User(
                user.getUsername(),
                user.getPassword() == null ? "" : user.getPassword(), // an «OpenID only» account may have none
                true,             // enabled
                true,             // accountNonExpired
                true,             // credentialsNonExpired
                accountNonLocked,
                auth
        );
    }
}
