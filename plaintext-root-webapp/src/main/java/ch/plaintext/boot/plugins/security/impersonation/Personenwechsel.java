/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.impersonation;

import ch.plaintext.Wechselziel;
import ch.plaintext.boot.plugins.adresse.AdressenService;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.framework.PrivilegedRoleRules;
import ch.plaintext.security.Systemlauf;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Karte 3442: which invented people an account named in {@link PersonenwechselProperties} may act as. Everything is read
 * again on every call, nothing comes from the page.
 */
@Component
@RequiredArgsConstructor
public class Personenwechsel {

    private static final String ADMIN = "admin";

    private final PersonenwechselProperties liste;
    private final MyUserRepository konten;
    private final UserMandateRepository zusatzMandate;
    private final AdressenService adressen;

    /** @param root is the account ROOT? Only then a person with the role {@code admin} is possible, and only if listed */
    public boolean darf(Long konto, boolean root, MyUserEntity ziel) {
        List<String> erlaubt = konto == null ? null : liste.getKonten().get(konto);
        if (erlaubt == null || konto.equals(ziel.getId()) || !istErfunden(ziel) || !istHierMoeglich()) {
            return false;
        }
        Set<String> frei = rollen(erlaubt);
        Set<String> hat = rollenVon(ziel);
        return !hat.isEmpty() && hat.stream().allMatch(r -> frei.contains(r) && (!PrivilegedRoleRules.isPrivileged(r) || root && ADMIN.equals(r)));
    }

    /** Is the account named in the list at all? */
    public boolean steht(Long konto) {
        return konto != null && liste.getKonten().containsKey(konto);
    }

    public List<Wechselziel> ziele(Long konto, boolean root) {
        if (!steht(konto) || !istHierMoeglich()) {
            return List.of();
        }
        return konten.findByGesperrtTrue().stream().filter(z -> darf(konto, root, z))
                .map(z -> new Wechselziel(z.getId(), z.getAnzeigename().isEmpty() ? z.getUsername() : z.getAnzeigename(),
                        rollenVon(z).stream().sorted().toList()))
                .sorted(Comparator.comparing(Wechselziel::name)).toList();
    }

    public boolean istErfundenesMandat(String mandat) {
        return liste.istErfunden(mandat);
    }

    /** Belongs to the tenant of the invented people, whoever asks. */
    public boolean gehoertZumErfundenenMandat(MyUserEntity ziel) {
        return liste.istErfunden(ziel.getMandat());
    }

    /**
     * Only at the instance's own address, and only while the tenant has none: elsewhere {@code AdressFilter} takes a customer
     * into the tenant of the address, so an invented customer would book with a real business.
     */
    public boolean istHierMoeglich() {
        return adressen.mandatDesRequests() == null && !adressen.hatAdresse(liste.getMandat());
    }

    /** Locked, so no way of signing in is open, and with an address that no mail reaches (RFC 2606). */
    private boolean istErfunden(MyUserEntity ziel) {
        return gehoertZumErfundenenMandat(ziel) && ziel.isGesperrt() && ziel.getUsername() != null
                && ziel.getUsername().toLowerCase(Locale.ROOT).endsWith(".invalid")
                && zusatzMandate.findByUsername(ziel.getUsername()).isEmpty();
    }

    /** Without {@code user}, which everybody has, and the home tenant, which is stored among the roles; a second tenant stays in and is refused. */
    private Set<String> rollenVon(MyUserEntity ziel) {
        Set<String> r = rollen(ziel.getRoles());
        r.remove("user");
        r.remove((Systemlauf.MANDAT_PREFIX + liste.getMandat()).toLowerCase(Locale.ROOT));
        return r;
    }

    private static Set<String> rollen(Collection<String> rollen) {
        return (rollen == null ? List.<String>of() : rollen).stream().map(r -> r.strip().toLowerCase(Locale.ROOT)).map(r -> r.startsWith("role_") ? r.substring(5) : r)
                .filter(r -> !r.isEmpty()).collect(Collectors.toSet());
    }
}
