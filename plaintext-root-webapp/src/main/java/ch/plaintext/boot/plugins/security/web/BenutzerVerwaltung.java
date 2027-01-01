/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.audit.DestructiveActionAuditService;
import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.model.MyRememberMe;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.service.KontosperreService;
import ch.plaintext.framework.PlaintextRole;
import ch.plaintext.framework.PlaintextRoleProvider;
import ch.plaintext.framework.PlaintextRoleRegistry;
import ch.plaintext.framework.PrivilegedRoleRules;
import ch.plaintext.framework.RollenVergabe;
import ch.plaintext.settings.ISetupConfigService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.ServletContext;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Karte 3446: the rules of the user administration, apart from its page ({@link BenutzerSeite}). Every action takes an id, loads the
 * account again and checks the rights against what is stored: ROOT administers every account, an ADMIN those of the own tenant except
 * accounts that reach beyond it. Nothing is kept between two requests.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BenutzerVerwaltung implements RollenVergabe {

    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    /** Column width of {@code destructive_action_audit.detail}. */
    private static final int AUDIT_DETAIL_MAX = 2000;
    private static final String MANDAT_ROLLE = "PROPERTY_MANDAT_";
    private static final String DURCH = "; durch: ";
    private static final String KONTO_FEHLT = "Dieses Konto gibt es nicht mehr oder es gehört nicht zu Ihrem Mandanten.";
    private static final String NAME_VERGEBEN = "Ein Benutzer mit dieser E-Mail-Adresse existiert bereits.";
    private static final String KEINE_BERECHTIGUNG = "Keine Berechtigung für diese Aktion.";
    private static final String ROOT_KONTO_NUR_ROOT = "Ein Konto mit ROOT- oder Betreiberrolle kann nur ROOT bearbeiten oder löschen.";
    private static final String MEHRMANDANTEN_KONTO_NUR_ROOT =
            "Ein Konto mit Zusatzmandanten ausserhalb Ihres Mandanten kann nur ROOT bearbeiten oder löschen.";

    private final MyUserRepository konten;
    private final UserMandateRepository zusatzMandate;
    private final MyRememberMeRepository gemerkte;
    private final PlaintextSecurity security;
    private final PasswordEncoder passwordEncoder;
    private final KontosperreService kontosperre;
    private final AnmeldedatenWiderruf widerruf;
    private final EmailAnmeldungController emailAnmeldung;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transaktionen;
    private final ServletContext servletContext;
    private final ObjectProvider<PlaintextRoleRegistry> rollenRegister;
    private final ObjectProvider<DestructiveActionAuditService> audit;
    private final ObjectProvider<ISetupConfigService> setup;

    /** Nothing was changed; the message is meant for the person. */
    public static class Abgelehnt extends RollenVergabe.Abgelehnt {
        public Abgelehnt(String meldung) {
            super(meldung);
        }
    }

    /**
     * ROOT is about to take privileged roles away (that once happened unnoticed): nothing is saved until exactly the roles in the
     * message are confirmed.
     */
    public static class EntzugBestaetigen extends RuntimeException {
        EntzugBestaetigen(String rollen) {
            super(rollen);
        }
    }

    /** What the form may set. {@code mandat} and {@code zusatz} count for ROOT only. */
    @Data
    public static class Eingabe {
        private String username;
        private String vorname;
        private String nachname;
        private boolean passwordless;
        private List<String> rollen = new ArrayList<>();
        private String mandat;
        private List<String> zusatz = new ArrayList<>();
        private String startpage;
    }

    public record Rolle(String name, String label) {
    }

    /** The account before the change, for the log. */
    private record Vorher(String login, boolean passwordless, Set<String> rollen) {
    }

    // ---------- who sees what ----------

    public boolean isRoot() {
        return security.ifGranted("ROLE_root");
    }

    public boolean darfVerwalten() {
        return isRoot() || security.ifGranted("ROLE_admin");
    }

    public List<MyUserEntity> sichtbare() {
        return konten.findAll().stream().filter(this::sichtbar).toList();
    }

    private boolean sichtbar(MyUserEntity konto) {
        String mandat = security.getMandat();
        return isRoot() || security.ifGranted("ROLE_admin") && mandat != null && mandat.equals(konto.getMandat());
    }

    /** The only way from an id to an account; somebody else's looks like one that does not exist. */
    public MyUserEntity konto(Long id) {
        return konten.findById(id).filter(this::sichtbar).orElseThrow(() -> new Abgelehnt(KONTO_FEHLT));
    }

    /** Also the one behind a switch to somebody else. */
    public boolean istEigenes(Long id) {
        return id != null && (id.equals(security.getId()) || id.equals(security.getOriginalUserId()));
    }

    /** Karte 3425: with the password way off nobody sets one here; what is stored stays, a new account goes without. */
    public boolean isPasswortWeg() {
        ISetupConfigService s = setup.getIfAvailable();
        return s == null || s.isPasswordManagementEnabled(security.getMandat());
    }

    /** Karte 3393: the switch «E-Mail-Adresse». */
    public boolean isEmailWeg() {
        return emailAnmeldung.offen();
    }

    public long passkeys(MyUserEntity konto) {
        return konto.getPasskeyKennung() == null ? 0 : konten.anzahlPasskeys(konto.getPasskeyKennung());
    }

    /** Logins with «Angemeldet bleiben». */
    public Set<String> gemerkteAnmeldungen() {
        return gemerkte.findAll().stream().map(MyRememberMe::getUsername).collect(Collectors.toSet());
    }

    // ---------- the form ----------

    /** @param konto stored account, {@code null} for a new one */
    public Eingabe eingabe(MyUserEntity konto) {
        Eingabe e = new Eingabe();
        if (konto == null) {
            e.setMandat(isRoot() ? "default" : security.getMandat());
            return e;
        }
        e.setUsername(konto.getUsername());
        e.setVorname(konto.getVorname());
        e.setNachname(konto.getNachname());
        e.setPasswordless(konto.isPasswordless());
        e.setRollen(rollen(konto).stream().filter(r -> !ausgeblendet(r)).sorted().toList());
        e.setMandat(konto.getMandat());
        e.setZusatz(List.copyOf(zusatz(konto.getUsername()).keySet()));
        e.setStartpage(konto.getStartpage());
        return e;
    }

    /**
     * Fingerprint of what the form changes, compared when saving: whoever has it open while somebody else saves must not undo that.
     * With all roles, also the hidden ones. Without the password, it is written only when a new one was typed.
     */
    public String stand(MyUserEntity konto) {
        if (konto == null) {
            return "";
        }
        String teile = Arrays.asList(konto.getId(), konto.getUsername(), konto.getVorname(), konto.getNachname(), konto.isPasswordless(),
                konto.getStartpage(), new TreeSet<>(rollen(konto)), zusatz(konto.getUsername()).keySet()).toString();
        return DigestUtils.md5DigestAsHex(teile.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Declared by the modules, granted somewhere the caller sees (Karte 3050), and those of the account in their stored spelling, so
     * that saving loses none. Tenant roles and {@code PROPERTY_*} are never offered and always stay.
     */
    public List<Rolle> waehlbareRollen(MyUserEntity konto) {
        PlaintextRoleRegistry register = rollenRegister.getIfAvailable();
        Set<String> namen = new HashSet<>();
        if (register != null && register.getDeclaredRoleNames() != null) {
            namen.addAll(register.getDeclaredRoleNames());
        }
        sichtbare().forEach(k -> rollen(k).stream().map(BenutzerVerwaltung::ohnePraefix).forEach(namen::add));
        if (konto != null) {
            rollen(konto).forEach(r -> {
                namen.remove(ohnePraefix(r));
                namen.add(r);
            });
        }
        return namen.stream().filter(n -> !ausgeblendet(n)).sorted(String.CASE_INSENSITIVE_ORDER).map(n -> {
            String text = register == null ? null : register.getDescription(ohnePraefix(n));
            return new Rolle(n, text == null || text.isEmpty() ? n : n + " — " + text);
        }).toList();
    }

    /** For ROOT, with those the account already has. */
    public Set<String> waehlbareMandate(MyUserEntity konto) {
        Set<String> alle = new TreeSet<>();
        if (security.getAllowedMandate() != null) {
            alle.addAll(security.getAllowedMandate());
        }
        if (konto != null) {
            alle.addAll(zusatz(konto.getUsername()).keySet());
            if (konto.getMandat() != null) {
                alle.add(konto.getMandat());
            }
        }
        return alle;
    }

    // ---------- save ----------

    /**
     * @param id         {@code null} for a new account
     * @param passwort   as typed; empty keeps the stored one
     * @param stand      {@link #stand} of the account the form was opened with
     * @param bestaetigt message of the {@link EntzugBestaetigen} the person agreed to
     */
    public void speichere(Long id, Eingabe e, String passwort, String stand, String bestaetigt) {
        verlange(darfVerwalten());
        List<Runnable> danach = new ArrayList<>();
        try {
            inTransaktion(() -> speichereGeprueft(id, e, passwort == null ? "" : passwort, stand, bestaetigt, danach));
        } catch (DataIntegrityViolationException vergeben) {
            MyUserEntity anderes = konten.findByUsername(e.getUsername()); // a registration was faster
            if (anderes == null || anderes.getId().equals(id)) {
                throw vergeben;
            }
            throw new Abgelehnt(NAME_VERGEBEN);
        }
        danach.forEach(Runnable::run); // the log must not claim a change that was rolled back
    }

    private void speichereGeprueft(Long id, Eingabe e, String passwort, String stand, String bestaetigt, List<Runnable> danach) {
        MyUserEntity konto = id == null ? new MyUserEntity() : konto(id);
        Vorher vorher = new Vorher(konto.getUsername(), konto.isPasswordless(), Set.copyOf(rollen(konto)));
        if (id != null) {
            if (!stand(konto).equals(stand)) {
                throw new Abgelehnt("Das Konto wurde inzwischen geändert. Bitte öffnen Sie es neu.");
            }
            verlangeAenderbar(konto);
        }
        String login = gepruefterLogin(id, e.getUsername());
        String startseite = gepruefteStartseite(konto, e.getStartpage());
        boolean neuesPasswort = isPasswortWeg() && !e.isPasswordless() && !passwort.isEmpty();
        if (id == null && isPasswortWeg() && !e.isPasswordless() && !neuesPasswort) {
            throw new Abgelehnt("Passwort darf bei einem neuen Benutzer nicht leer sein.");
        }
        List<String> zusatz = zusatzNachher(vorher.login(), id == null ? null : konto, e.getZusatz());
        verlangeWaehlbareRollen(id == null ? null : konto, e.getRollen());

        Set<String> rollen = rollen(konto).stream().filter(BenutzerVerwaltung::ausgeblendet).collect(Collectors.toCollection(HashSet::new));
        rollen.addAll(e.getRollen());
        konto.setRoles(rollen);
        setzeMandat(konto, id == null, e.getMandat());
        verlangeErlaubteRollen(login, vorher.rollen(), konto.getRoles(), bestaetigt);
        konto.setUsername(login);
        konto.setVorname(e.getVorname());
        konto.setNachname(e.getNachname());
        konto.setStartpage(startseite);
        konto.setPasswordless(e.isPasswordless());
        if (neuesPasswort) {
            konto.setPassword(passwordEncoder.encode(passwort));
        }

        if (istRootKonto(vorher.rollen()) && !istRootKonto(konto.getRoles())) { // Karte 3243
            if (!kontosperre.wennNichtLetztesRoot(id, () -> konten.save(konto))) {
                throw new Abgelehnt("Dem letzten offenen ROOT-Konto kann die Rolle ROOT nicht entzogen werden.");
            }
        } else {
            konten.save(konto);
        }
        speichereZusatz(vorher.login(), konto, zusatz);
        danach.add(() -> protokolliereRollen(konto, vorher.rollen()));
        if (id != null) {
            danach.add(() -> protokolliereAnmeldedaten(konto, vorher, neuesPasswort));
            if (neuesPasswort) { // Karte 1495: ends remembered sign-ins and open sessions
                danach.add(() -> widerruf.passwortGeaendert(id, vorher.login()));
            }
        }
    }

    private String gepruefterLogin(Long id, String eingabe) {
        if (eingabe == null || eingabe.isBlank()) {
            throw new Abgelehnt("Benutzername darf nicht leer sein.");
        }
        if (!EMAIL.matcher(eingabe).matches()) {
            throw new Abgelehnt("Benutzername muss eine gültige E-Mail-Adresse sein.");
        }
        MyUserEntity anderes = konten.findByUsername(eingabe);
        if (anderes != null && !anderes.getId().equals(id)) {
            throw new Abgelehnt(NAME_VERGEBEN);
        }
        // user_mandate is keyed by login: a new name must not bring the tenants of an earlier account
        if (!isRoot() && hatFremdesZusatzmandat(eingabe)) {
            throw verweigert(MEHRMANDANTEN_KONTO_NUR_ROOT, id);
        }
        return eingabe;
    }

    /** Karte 1331: a page that does not exist ends in a redirect loop. An old value that stays must not block the rest. */
    private String gepruefteStartseite(MyUserEntity konto, String eingabe) {
        String neu = eingabe == null ? "" : eingabe.trim();
        if (!neu.equals(Objects.requireNonNullElse(konto.getStartpage(), "").trim())) {
            String grund = StartpageResolver.rejectionReason(neu, servletContext);
            if (grund != null) {
                throw new Abgelehnt(grund);
            }
        }
        return neu;
    }

    /** The form offers nothing else, so anything else was sent by hand. */
    private void verlangeWaehlbareRollen(MyUserEntity konto, List<String> gewaehlt) {
        Set<String> erlaubt = waehlbareRollen(konto).stream().map(Rolle::name).collect(Collectors.toSet());
        for (String rolle : gewaehlt) {
            if (PrivilegedRoleRules.isNieVergebbar(rolle)) {
                throw new Abgelehnt("Die Rolle 'system' ist die Maschinenrolle und nie vergebbar.");
            }
            if (!erlaubt.contains(rolle)) {
                throw verweigert(KEINE_BERECHTIGUNG, konto == null ? null : konto.getId());
            }
        }
    }

    /** Only ROOT chooses the tenant. The stored role stays untouched when it is the same. */
    private void setzeMandat(MyUserEntity konto, boolean neu, String eingabe) {
        String mandat = isRoot() ? eingabe : neu ? security.getMandat() : konto.getMandat();
        mandat = mandat == null || mandat.isBlank() ? "default" : mandat.trim();
        if (!mandat.equalsIgnoreCase(konto.getMandat())) {
            konto.setMandat(mandat);
        }
    }

    /**
     * Karten 307, 1449, 1863: an ADMIN grants no privileged role anew (what the account already has may stay) and takes none away; ROOT
     * confirms that. The tenant is a field of its own and does not count as a role taken away.
     */
    private void verlangeErlaubteRollen(String login, Set<String> alt, Set<String> neu, String bestaetigt) {
        if (neu.stream().anyMatch(PrivilegedRoleRules::isNieVergebbar)) {
            throw new Abgelehnt("Die Rolle 'system' ist die Maschinenrolle und nie vergebbar.");
        }
        if (!isRoot()) {
            neu.stream().filter(r -> !alt.contains(r) && PrivilegedRoleRules.isPrivileged(r)
                    && !r.equalsIgnoreCase(MANDAT_ROLLE + security.getMandat())).findFirst().ifPresent(r -> {
                throw verweigert(PrivilegedRoleRules.rejectionMessage(r), login);
            });
        }
        String entzogen = alt.stream().filter(r -> !neu.contains(r) && PrivilegedRoleRules.isPrivileged(r)
                && !r.toUpperCase(Locale.ROOT).startsWith(MANDAT_ROLLE)).sorted().collect(Collectors.joining(", "));
        if (entzogen.isEmpty()) {
            return;
        }
        if (!isRoot()) {
            throw verweigert("Nur ROOT darf die Rolle(n) " + entzogen + " entziehen. Die Änderung wurde NICHT gespeichert.", login);
        }
        if (!entzogen.equals(bestaetigt)) {
            throw new EntzugBestaetigen(entzogen);
        }
    }

    /** Karten 1451, 3051, 1460: with the password of such an account an ADMIN would act beyond the own tenant. */
    private void verlangeAenderbar(MyUserEntity konto) {
        if (!isRoot() && istRootOderBetreiberKonto(konto)) {
            throw verweigert(ROOT_KONTO_NUR_ROOT, konto.getId());
        }
        if (!isRoot() && hatFremdesZusatzmandat(konto.getUsername())) {
            throw verweigert(MEHRMANDANTEN_KONTO_NUR_ROOT, konto.getId());
        }
    }

    // ---------- one role, for a page of a module ----------

    @Override
    public boolean setze(PlaintextRoleProvider modul, String rolle, String username, boolean geben) {
        PlaintextRoleRegistry register = rollenRegister.getIfAvailable();
        if (!isRoot() || security.isImpersonating() || register == null || !register.gehoertNur(modul, rolle)
                || PrivilegedRoleRules.isPrivileged(rolle) || PrivilegedRoleRules.isNieVergebbar(rolle)) {
            throw verweigert(KEINE_BERECHTIGUNG, username);
        }
        String name = PlaintextRole.of(rolle).normalizedName();
        List<Runnable> danach = new ArrayList<>();
        inTransaktion(() -> {
            MyUserEntity konto = username == null ? null : konten.findByUsername(username);
            if (konto == null) {
                throw new Abgelehnt(KONTO_FEHLT);
            }
            Set<String> vorher = Set.copyOf(rollen(konto));
            Set<String> neu = new HashSet<>(vorher);
            boolean hat = vorher.stream().anyMatch(r -> ohnePraefix(r).equals(name));
            if (hat == geben) {
                return;
            }
            if (geben) {
                neu.add(name);
            } else {
                neu.removeIf(r -> ohnePraefix(r).equals(name));
            }
            konto.setRoles(neu);
            konten.save(konto);
            danach.add(() -> protokolliereRollen(konto, vorher));
        });
        danach.forEach(Runnable::run);
        return !danach.isEmpty();
    }

    // ---------- additional tenants ----------

    /** Tenant in lower case and whether it is active. */
    private Map<String, Boolean> zusatz(String login) {
        Map<String, Boolean> alle = new TreeMap<>();
        if (login != null) {
            zusatzMandate.findByUsername(login).forEach(z -> alle.merge(z.getMandat().toLowerCase(Locale.ROOT), z.isActive(), Boolean::logicalOr));
        }
        return alle;
    }

    private List<String> zusatzNachher(String altLogin, MyUserEntity konto, List<String> gewaehlt) {
        if (!isRoot()) {
            return List.copyOf(zusatz(altLogin).keySet());
        }
        if (!waehlbareMandate(konto).containsAll(gewaehlt)) {
            throw new Abgelehnt("Ein gewählter Mandant steht nicht zur Auswahl.");
        }
        return gewaehlt;
    }

    /** They are keyed by login, so they move along with a new one; left behind, a later account of the old name would get them. */
    private void speichereZusatz(String altLogin, MyUserEntity konto, List<String> gewaehlt) {
        String login = konto.getUsername();
        Map<String, Boolean> bisher = zusatz(altLogin);
        Set<String> neu = gewaehlt.stream().map(m -> m.toLowerCase(Locale.ROOT)).filter(m -> !m.equals(konto.getMandat()))
                .collect(Collectors.toCollection(TreeSet::new));
        if (login.equals(altLogin) && neu.equals(bisher.keySet())) {
            return;
        }
        if (altLogin != null) {
            zusatzMandate.deleteByUsername(altLogin);
        }
        zusatzMandate.deleteByUsername(login);
        zusatzMandate.flush(); // Hibernate would insert before it deletes, against the unique index
        for (String mandat : neu) {
            UserMandate z = new UserMandate();
            z.setUsername(login);
            z.setMandat(mandat);
            z.setActive(bisher.getOrDefault(mandat, true));
            zusatzMandate.save(z);
        }
        log.info("Zusatz-Mandate für {} gespeichert: {}", Log.mail(login), neu);
    }

    private boolean hatFremdesZusatzmandat(String login) {
        return login != null && zusatzMandate.findByUsernameAndActiveTrue(login).stream().map(UserMandate::getMandat)
                .anyMatch(m -> m != null && !m.isBlank() && !m.trim().equalsIgnoreCase(security.getMandat()));
    }

    // ---------- delete, lock, sign-in ----------

    public void loesche(Long id) {
        verlange(darfVerwalten());
        List<Runnable> danach = new ArrayList<>();
        inTransaktion(() -> {
            MyUserEntity konto = konto(id);
            verlangeAenderbar(konto);
            String login = konto.getUsername();
            String was = "Benutzer '" + login + "' (Mandat " + konto.getMandat() + ") geloescht; Rollen " + new TreeSet<>(rollen(konto));
            if (!istRootKonto(rollen(konto))) {
                konten.delete(konto);
            } else if (!kontosperre.wennNichtLetztesRoot(id, () -> konten.delete(konto))) {
                throw verweigert("Das letzte offene ROOT-Konto kann nicht gelöscht werden.", id);
            }
            if (login != null) { // Karte 3050: a later account of the same name must not inherit them
                zusatzMandate.deleteByUsername(login);
            }
            danach.add(() -> widerruf.widerrufe(login));
            danach.add(() -> protokolliere("USER_DELETE", id, was));
        });
        danach.forEach(Runnable::run);
    }

    /** Two actions instead of a toggle: a click on an outdated list must not do the opposite. */
    public void sperre(Long id, boolean sperren) {
        verlange(darfVerwalten());
        MyUserEntity konto = konto(id);
        if (!isRoot() && istRootOderBetreiberKonto(konto)) {
            throw verweigert("Ein Konto mit ROOT- oder Betreiberrolle kann nur ROOT sperren oder entsperren.", id);
        }
        if (!isRoot() && hatFremdesZusatzmandat(konto.getUsername())) {
            throw verweigert("Ein Konto mit Zusatzmandanten ausserhalb Ihres Mandanten kann nur ROOT sperren oder entsperren.", id);
        }
        if (sperren && istEigenes(id)) {
            throw verweigert("Das eigene Konto kann nicht gesperrt werden.", id);
        }
        String login = konto.getUsername();
        switch (kontosperre.setze(id, sperren)) {
            case LETZTES_ROOT -> throw verweigert("Das letzte offene ROOT-Konto kann nicht gesperrt werden.", id);
            case UNBEKANNT -> throw new Abgelehnt(KONTO_FEHLT);
            case NUR_ROOT -> throw verweigert("Diese Person kann nur ROOT entsperren.", id);
            case UNVERAENDERT -> { /* somebody else was faster */ }
            case GEAENDERT -> protokolliere(sperren ? "USER_LOCK" : "USER_UNLOCK", id,
                    "Konto '" + login + "' " + (sperren ? "gesperrt" : "entsperrt"));
        }
    }

    public void vergissAnmeldung(Long id) {
        verlange(darfVerwalten());
        gemerkte.deleteAllByUsername(konto(id).getUsername());
    }

    /** Karte 3393: mail with code and link of /anmelden. */
    public void sendeLink(Long id) {
        verlange(darfVerwalten());
        MyUserEntity konto = konto(id);
        if (konto.isPasswordless() || !emailAnmeldung.linkSenden(konto.getUsername())) {
            throw new Abgelehnt("Kein Versand: Der Anmeldeweg «E-Mail-Adresse» ist ausgeschaltet, das Konto darf ihn nicht benutzen, oder es fehlt ein System-Mailkonto.");
        }
    }

    public void wechsleZu(Long id) {
        verlange(isRoot());
        if (security.isImpersonating()) { // Karte 3442: the way back must lead to the real account
            throw new Abgelehnt("Sie sind bereits im Wechsel. Kehren Sie zuerst zu sich zurück.");
        }
        MyUserEntity konto = konto(id);
        if (istEigenes(id)) {
            throw new Abgelehnt("Sie können sich nicht selbst impersonieren.");
        }
        security.startImpersonation(konto.getId());
        if (!security.isImpersonating()) { // refused or not recorded
            throw new Abgelehnt("Der Wechsel wurde nicht ausgeführt.");
        }
        log.info("Root user started impersonation of user {} ({})", id, Log.mail(konto.getUsername()));
    }

    // ---------- helpers ----------

    /** Whoever changes accounts waits for the one before and then sees the result. */
    private void inTransaktion(Runnable aktion) {
        try {
            new TransactionTemplate(transaktionen).executeWithoutResult(status -> {
                konten.sperreZeilen();
                entityManager.clear();
                aktion.run();
            });
        } catch (RuntimeException e) { // Karte 3442: tenant of the invented people, partly refused only at commit
            if (NestedExceptionUtils.getMostSpecificCause(e) instanceof AccessDeniedException abgelehnt) {
                throw new Abgelehnt(abgelehnt.getMessage());
            }
            throw e;
        }
    }

    private static void verlange(boolean erlaubt) {
        if (!erlaubt) {
            throw new Abgelehnt(KEINE_BERECHTIGUNG);
        }
    }

    private Abgelehnt verweigert(String grund, Object konto) {
        log.warn("SECURITY Benutzerverwaltung: '{}' abgelehnt beim Konto {}: {}", Log.mail(handelnder()),
                konto instanceof String login ? Log.mail(login) : konto, grund);
        return new Abgelehnt(grund);
    }

    private void protokolliereRollen(MyUserEntity konto, Set<String> vorher) {
        Set<String> alt = new TreeSet<>(vorher);
        Set<String> neu = new TreeSet<>(rollen(konto));
        if (!alt.equals(neu)) {
            protokolliere("USER_ROLES_CHANGED", konto.getId(), "Benutzer '" + konto.getUsername() + "': vorher " + alt + " → nachher " + neu
                    + "; entzogen: " + ohne(alt, neu) + "; vergeben: " + ohne(neu, alt));
        }
    }

    /** Karte 1451: taking over somebody else's account leaves a trace. */
    private void protokolliereAnmeldedaten(MyUserEntity konto, Vorher vorher, boolean passwort) {
        String alt = String.valueOf(vorher.login());
        List<String> geaendert = new ArrayList<>();
        if (passwort) {
            geaendert.add("Passwort");
        }
        if (!alt.equalsIgnoreCase(konto.getUsername())) {
            geaendert.add("Login '" + alt + "' -> '" + konto.getUsername() + "'");
        }
        if (vorher.passwordless() != konto.isPasswordless()) {
            geaendert.add("Ohne Passwort " + vorher.passwordless() + " -> " + konto.isPasswordless());
        }
        if (!geaendert.isEmpty() && !alt.equalsIgnoreCase(handelnder())) {
            protokolliere("USER_CREDENTIALS_CHANGE", konto.getId(), "Anmeldedaten von '" + alt + "' geaendert: " + String.join(", ", geaendert));
        }
    }

    /** The log gets no names, the audit table does. */
    private void protokolliere(String aktion, Long id, String was) {
        log.warn("AUDIT Benutzerverwaltung: {} id={} durch '{}'", aktion, id, Log.mail(handelnder()));
        String text = was + DURCH + handelnder();
        audit.ifAvailable(a -> a.logDestructiveAction("UI", aktion, "MyUserEntity", String.valueOf(id),
                text.length() <= AUDIT_DETAIL_MAX ? text : text.substring(0, AUDIT_DETAIL_MAX - 3) + "..."));
    }

    private String handelnder() {
        String user = security.getUser();
        return user == null || user.isBlank() ? "unbekannt" : user;
    }

    private static Set<String> ohne(Set<String> alle, Collection<String> weg) {
        Set<String> rest = new TreeSet<>(alle);
        rest.removeAll(weg);
        return rest;
    }

    private static Set<String> rollen(MyUserEntity konto) {
        return konto.getRoles() == null ? Set.of() : konto.getRoles().stream().filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static String ohnePraefix(String rolle) {
        String klein = rolle.toLowerCase(Locale.ROOT);
        return klein.startsWith("role_") ? klein.substring(5) : klein;
    }

    /** Never shown in the form, so never counted as deselected. */
    private static boolean ausgeblendet(String rolle) {
        String klein = rolle.toLowerCase(Locale.ROOT);
        return klein.startsWith("property_") || klein.contains("mandat");
    }

    /** They act beyond the tenant; "admin" and the hidden roles belong to ordinary accounts. */
    private static boolean istRootOderBetreiberKonto(MyUserEntity konto) {
        return rollen(konto).stream().filter(r -> !ausgeblendet(r) && !"admin".equals(ohnePraefix(r.trim())))
                .anyMatch(PrivilegedRoleRules::isPrivileged);
    }

    private static boolean istRootKonto(Set<String> rollen) {
        return rollen.stream().anyMatch(r -> "root".equalsIgnoreCase(r.trim()));
    }
}
