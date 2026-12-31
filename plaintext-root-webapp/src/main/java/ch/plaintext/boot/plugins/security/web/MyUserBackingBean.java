/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.web;

import org.primefaces.PrimeFaces;
import ch.plaintext.settings.ISetupConfigService;
import lombok.Setter;
import ch.plaintext.boot.StartpageResolver;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.audit.DestructiveActionAuditService;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungController;
import ch.plaintext.boot.plugins.security.model.MyRememberMe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.table.TableSettings;
import ch.plaintext.boot.table.TableStateStore;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import ch.plaintext.boot.plugins.security.persistence.MyRememberMeRepository;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.plugins.security.service.AnmeldedatenWiderruf;
import ch.plaintext.boot.plugins.security.service.KontosperreService;
import ch.plaintext.framework.PlaintextRole;
import ch.plaintext.framework.PlaintextRoleRegistry;
import ch.plaintext.framework.PrivilegedRoleRules;
import jakarta.annotation.PostConstruct;
import jakarta.faces.model.SelectItem;
import jakarta.faces.application.FacesMessage;
import jakarta.servlet.ServletContext;
import jakarta.faces.context.FacesContext;
import jakarta.transaction.Transactional;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Scope;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Scope("session")
@Component
@Data
public class MyUserBackingBean implements Serializable {
    private static final long serialVersionUID = 1L;

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    );

    /** Column width of {@code destructive_action_audit.detail}; longer texts are truncated. */
    private static final int AUDIT_DETAIL_MAX = 2000;
    private static final String AUDIT_ENTITAET = "MyUserEntity";
    private static final String AUDIT_DURCH = "; durch: ";

    /** Name fragment that marks a tenant role; such roles are hidden from the role menu. */
    private static final String MANDATSROLLE_MARKER = "mandat";

    /** Column key of the tenant column; same text as the role marker, but a different meaning. */
    private static final String SPALTE_MANDAT = "mandat";

    /**
     * SECURITY (card 314, item 7): the central {@link PasswordEncoder} bean instead of a local
     * {@code new BCryptPasswordEncoder()}. The local call would have kept the Spring default cost
     * factor 10, while the bean in {@code PlaintextSecurityConfig} stands at 12 — the
     * cost factors would therefore have drifted apart depending on the code path.
     */
    private transient PasswordEncoder passwordEncoder;
    private boolean remlistcolapsed = false;
    private MyUserEntity selected;
    /**
     * Row selection of the table, kept apart from {@link #selected} (27.11.2026): every request that
     * decodes the table (filter, sort, page) writes the selection, and with nothing selected that
     * wiped the entity of an open "Neuer Benutzer" dialog; the next blur failed with "Target Unreachable".
     * {@code transient} (java:S1948, card 2799): like {@link #gefilterteUsers} only a view of the table;
     * after a session restore it is {@code null}, which is "nothing selected".
     */
    private transient MyUserEntity tabellenAuswahl;
    private String myUserPw;
    private MyRememberMe selectedRememberMe;

    private MyUserRepository repo;

    /**
     * Role registry (card: module role registration): supplies the roles declared by the modules
     * for the selection in the user dialog. Wired optionally, so that
     * contexts without a registry (e.g. lean tests) keep working.
     */
    private transient PlaintextRoleRegistry roleRegistry;

    private MyRememberMeRepository rememberMeRepo;

    private PlaintextSecurity plaintextSecurity;

    private transient UserMandateRepository userMandateRepo;

    private transient EmailAnmeldungController emailAnmeldung;

    /**
     * SECURITY (forensics 23.08.2026): audit writer for role changes and user deletions. Like
     * {@link #roleRegistry} wired optionally, so that lean contexts (tests without JPA) can still
     * build the bean — if it is missing, only the {@code log.warn} remains as a trace.
     */
    private transient DestructiveActionAuditService auditService;

    /** Card 1495 (S-5): ends remember-me logins and sessions after a password change; optional like the audit. */
    private transient AnmeldedatenWiderruf anmeldedatenWiderruf;

    private transient KontosperreService kontosperre;

    /**
     * SECURITY (forensics 23.08.2026): the confirmation prompt shown when privileged roles are
     * revoked by a root actor. {@code null} = no prompt pending.
     */
    private String rollenEntzugFrage;

    /**
     * SECURITY (forensics 23.08.2026): {@code true} as soon as the root actor has confirmed the revocation in the dialog.
     * Is reset after every completed operation (save, cancel, change of selection),
     * so that a confirmation never carries over to a second, unseen revocation.
     */
    private boolean rollenEntzugBestaetigt;

    /**
     * Constructor injection instead of field injection (Sonar S6813): the dependencies are thereby
     * fixed before {@code @PostConstruct} already, and the bean can be built without Spring.
     *
     * @param passwordEncoder central encoder bean (cost factor 12)
     * @param repo            user repository
     * @param roleRegistry    role registry; optional, may be {@code null}
     * @param rememberMeRepo  remember-me repository
     * @param plaintextSecurity security context (roles, tenant)
     * @param userMandateRepo repository of the additional tenants
     * @param emailAnmeldung sends the mail of /anmelden (Karte 3393)
     * @param auditService    audit log for role changes/deletions; optional, may be {@code null}
     * @param tableStateStore storage of the column selection (Karte 1077); optional, may be {@code null}
     * @param anmeldedatenWiderruf ends logins after a password change (Karte 1495); optional, may be {@code null}
     * @param kontosperre     locks and unlocks accounts (Karte 3243)
     */
    @Autowired
    public MyUserBackingBean(PasswordEncoder passwordEncoder,
                             MyUserRepository repo,
                             @Nullable PlaintextRoleRegistry roleRegistry,
                             MyRememberMeRepository rememberMeRepo,
                             PlaintextSecurity plaintextSecurity,
                             UserMandateRepository userMandateRepo,
                             EmailAnmeldungController emailAnmeldung,
                             @Nullable DestructiveActionAuditService auditService,
                             @Nullable TableStateStore tableStateStore,
                             @Nullable AnmeldedatenWiderruf anmeldedatenWiderruf,
                             KontosperreService kontosperre) {
        this.passwordEncoder = passwordEncoder;
        this.repo = repo;
        this.roleRegistry = roleRegistry;
        this.rememberMeRepo = rememberMeRepo;
        this.plaintextSecurity = plaintextSecurity;
        this.userMandateRepo = userMandateRepo;
        this.emailAnmeldung = emailAnmeldung;
        this.auditService = auditService;
        this.tableStateStore = tableStateStore;
        this.anmeldedatenWiderruf = anmeldedatenWiderruf;
        this.kontosperre = kontosperre;
    }

    /** Absent only in tests that build the bean by hand. */
    @Setter(onMethod_ = @Autowired(required = false))
    private transient ISetupConfigService setup;

    /** Karte 3425: with the password way off nobody sets one here; what is stored stays, a new account goes without. */
    public boolean isPasswortWeg() {
        return setup == null || setup.isPasswordManagementEnabled(plaintextSecurity.getMandat());
    }

    /** Additional tenants of the selected user (multi-tenant), editable in the dialog. */
    private List<String> selectedZusatzMandate = new ArrayList<>();

    private List<MyUserEntity> users = new ArrayList<>();
    private List<MyRememberMe> rememberMes = new ArrayList<>();

    /**
     * Filled by the table (filteredValue) - without this field PrimeFaces loses the filter while sorting.
     * {@code transient} (java:S1948, card 1320): {@link MyUserEntity} is not serializable, and the value
     * is only a view of {@link #users} for the current filter. After a session restore it is {@code null},
     * which PrimeFaces treats as "no filter" — the same state as a fresh bean. Not an injected service,
     * so the guard in {@code PlaintextSessionBeanSerialisierbarTest} does not apply.
     */
    private transient List<MyUserEntity> gefilterteUsers;

    // ------------------------------------------------------------------ Column selection

    /**
     * Page key of this table in the user's stored table states ({@code UserPreference}). It is
     * part of stored records and must never change. The same key was used by the previous
     * storage ({@code UserPreference.tabellenSpalten}); the store reads that as a fallback, so
     * a selection saved before Karte 1077 comes back unchanged.
     */
    static final String TABELLE = "useradmin";

    /**
     * All columns of the table, in display order: key, header text (must match the header, the
     * resize and reorder events only carry the header) and default width in pixels. The widths
     * add up to 950 px so the table fits a 1280 px laptop next to the menu: a wider table scrolls
     * the page sideways, and every scroll closes the open settings panel (PrimeFaces overlay).
     *
     * <p>Karte 1904: "Bearbeiten" is a mandatory column ({@code required}) - it is the only way
     * to open a user. The panel shows it with the "Pflicht" badge and cannot switch it off, so
     * the administration cannot be made unusable; its position may still be changed.
     */
    private static final List<TableColumn> SPALTEN = List.of(
            new TableColumn("id", "ID", 50),
            new TableColumn("username", "Benutzername", 200),
            new TableColumn(SPALTE_MANDAT, "Mandat", 100),
            new TableColumn("bearbeiten", "Bearbeiten", 80, true, true),
            new TableColumn("sperre", "Sperre", 60),
            new TableColumn("remember", "Rem.Me", 70),
            new TableColumn("impersonate", "Impersonate", 90),
            new TableColumn("vorname", "Vorname", 100),
            new TableColumn("nachname", "Nachname", 100),
            new TableColumn("startpage", "Startseite", 100));

    /**
     * Karte 1077/1904: the display state of the table, rendered by {@code pt:tableSettings}
     * (visibility, order, widths, paginator, profiles). Loading and saving run through
     * {@link #tableStateStore}; the state is keyed per user and tenant. 200 rows per page as
     * default, so a normal user list stays on one page as before.
     */
    private final TableSettings anzeige = new TableSettings(TABELLE, true, 200);

    /**
     * Wired optionally: contexts without user settings (lean tests) shall be able to keep
     * building the bean. If it is missing, the default applies permanently and nothing is saved.
     */
    private transient TableStateStore tableStateStore;

    /** @return {@code true} if the column is shown for this user */
    public boolean spalteSichtbar(String schluessel) {
        return anzeige.isVisible(schluessel);
    }

    /**
     * Fetches the stored state; without a stored entry the default (all columns) stays in
     * effect. A {@code null} store is allowed and leaves the bean usable without saving.
     */
    private void ladeSpaltenauswahl() {
        anzeige.init(tableStateStore, SPALTEN);
    }

    /**
     * The tenants that really occur in the table - for the multi-selection filter.
     *
     * <p>Deliberately taken from the loaded users and not from all known tenants: a
     * filter value that leads to zero rows is only confusing for the user. A user
     * without a tenant appears as an empty entry and thereby stays findable.
     */
    public List<SelectItem> getMandatFilterAuswahl() {
        return users.stream()
                .map(u -> u.getMandat() == null ? "" : u.getMandat())
                .distinct()
                .sorted()
                .map(m -> new SelectItem(m, m.isEmpty() ? "(ohne Mandant)" : m))
                .toList();
    }

    @PostConstruct
    public void init() {
        log.info("Loading users for user administration");
        ladeSpaltenauswahl();

        users.clear();

        // Root sees all users, admin only those of their own tenant
        if (isRoot()) {
            users.addAll(repo.findAll());
            log.info("Loaded {} users (all - root access)", users.size());
        } else if (isAdmin()) {
            String currentMandat = plaintextSecurity.getMandat();
            List<MyUserEntity> allUsers = repo.findAll();
            users.addAll(allUsers.stream()
                .filter(u -> currentMandat.equals(u.getMandat()))
                .collect(Collectors.toList()));
            log.info("Loaded {} users (filtered by mandate: {})", users.size(), currentMandat);
        } else {
            log.warn("User is neither admin nor root - should not access user administration");
        }

        rememberMes.clear();
        rememberMes.addAll(rememberMeRepo.findAll());
    }

    /**
     * Checks whether the current user has the root role.
     */
    /** Karte 3425: how many passkeys the account in the dialog has. */
    public long getAnzahlPasskeys() {
        return selected == null || selected.getPasskeyKennung() == null ? 0 : repo.anzahlPasskeys(selected.getPasskeyKennung());
    }

    public boolean isRoot() {
        return plaintextSecurity != null && plaintextSecurity.ifGranted("ROLE_root");
    }

    /**
     * Checks whether the current user has the admin role.
     */
    public boolean isAdmin() {
        return plaintextSecurity != null && plaintextSecurity.ifGranted("ROLE_admin");
    }

    /**
     * Checks whether the current user has access to the user administration.
     * Is called on preRenderView.
     */
    public void checkAccess() {
        if (!isRoot() && !isAdmin()) {
            log.warn("SECURITY: User attempted to access user administration without proper role");
            try {
                FacesContext.getCurrentInstance().getExternalContext().redirect("access-denied.xhtml");
            } catch (Exception e) {
                log.error("Error redirecting to access denied page", e);
            }
            return;
        }
        FacesContext faces = FacesContext.getCurrentInstance();
        String id = faces == null || faces.isPostback() ? null : faces.getExternalContext().getRequestParameterMap().get("id");
        if (id != null) { // Karte 3425: link from the settings; only an account of the list the caller sees anyway
            init();
            users.stream().filter(u -> id.equals(String.valueOf(u.getId()))).findFirst().ifPresent(u -> {
                edit(u);
                PrimeFaces.current().executeScript("PF('dlg').show()");
            });
        }
    }

    public void deleteRememberMe() {
        rememberMeRepo.delete(selectedRememberMe);
        init();
    }

    /**
     * Opens the dialog for a new user.
     *
     * <p>DATA QUALITY (forensics 23.08.2026): the empty entity is <b>no longer persisted immediately</b>.
     * Previously every click on "Neuer Benutzer" — an aborted one included — created an orphan row
     * with an empty {@code username} that the user administration never collected again.
     * The entity now stays transient until {@link #save()} actually writes it with a valid user name and
     * password; {@code save()} copes with {@code id == null}
     * (insert instead of update). The {@code init()} is dropped as well: there is nothing to reload.</p>
     */
    public void newUser() {
        selected = new MyUserEntity();
        // Card 1449 S-8: the tenant field is disabled (not submitted) for a non-ROOT, so a fixed
        // "default" put the ADMIN's new account into a foreign tenant. ROOT picks it in the dialog.
        selected.setMandat(isRoot() ? "default" : plaintextSecurity.getMandat());
        select();
    }

    public void select() {
        log.debug("SELECT called - selected: {}", selected != null ? selected.getId() + "/" + Log.mail(selected.getUsername()) : "null");
        resetRollenEntzug();
        if (selected != null) {
            myUserPw = selected.getPassword();
            loadZusatzMandate();
        }
    }

    /**
     * Opens the edit dialog for the given row (row button in the
     * user list): sets the selection and loads the dialog data like {@link #select()}.
     *
     * <p>Karte 3427: the dialog works on its own copy from the database. The form writes into it before
     * {@link #save()} can reject; on the entry of {@link #users} the empty password field and the rejected
     * role stayed in the session, and every further save of this user failed.
     *
     * @param user the user from the clicked table row
     */
    public void edit(MyUserEntity user) {
        // The list can be old: the tenant is checked again on the stored state.
        MyUserEntity gespeichert = repo.findById(user.getId())
                .filter(u -> isRoot() || plaintextSecurity.getMandat().equals(u.getMandat()))
                .orElse(null);
        if (gespeichert == null) {
            ZeilenSchluessel.fehltMeldung();
            return;
        }
        selected = gespeichert;
        select();
    }

    /**
     * Karte 3173: Zwei-Tab-sichere Variante von {@link #edit} — der Benutzername kommt als
     * render-zeitfester Request-Parameter (pt:zeilenAktion). Der Benutzer wird nur in der Liste
     * gesucht, die der Benutzer sehen darf ({@code users}); nicht gefunden: nichts tun und
     * Meldung zeigen (Sicherheitsbedingung Entscheid Daniel, 3173).
     */
    public void editBySchluessel() {
        MyUserEntity user = sichtbarerBenutzer();
        if (user != null) {
            edit(user);
        }
    }

    /** Karte 3173: Zwei-Tab-sichere Variante von {@link #deleteRememberMeForUser}, Aufloesung wie {@link #editBySchluessel}. */
    public void deleteRememberMeForUserBySchluessel() {
        MyUserEntity user = sichtbarerBenutzer();
        if (user != null) {
            deleteRememberMeForUser(user.getUsername());
        }
    }

    /** Benutzer zum Schluessel aus dem Request, aber nur aus der sichtbaren Liste. */
    private MyUserEntity sichtbarerBenutzer() {
        String schluessel = ZeilenSchluessel.text();
        if (schluessel == null) {
            ZeilenSchluessel.fehltMeldung();
            return null;
        }
        return users.stream().filter(u -> schluessel.equals(u.getUsername())).findFirst()
                .orElseGet(() -> {
                    ZeilenSchluessel.fehltMeldung();
                    return null;
                });
    }

    /**
     * Karte 3173: Zwei-Tab-sichere Variante von {@code impersonateUser} — der Benutzername kommt
     * als render-zeitfester Request-Parameter (pt:zeilenAktion). Die Aufloesung passiert nur
     * ueber die sichtbare Liste ({@code users}); nicht gefunden: nichts tun und Meldung zeigen.
     * Die Rechtepruefung (root) bleibt in der aufgerufenen Methode.
     */
    public void impersonateUserBySchluessel() {
        MyUserEntity user = sichtbarerBenutzer();
        if (user != null) {
            impersonateUser(user);
        }
    }

    /** Karte 3243: two actions instead of a toggle, a click on an outdated list must not do the opposite. */
    public void sperrenBySchluessel() {
        setzeSperre(true);
    }

    public void entsperrenBySchluessel() {
        setzeSperre(false);
    }

    private void setzeSperre(boolean sperren) {
        MyUserEntity zeile = sichtbarerBenutzer();
        if (zeile == null) {
            return;
        }
        // Rights are checked against the stored state, the list can be old.
        MyUserEntity konto = repo.findById(zeile.getId()).orElse(null);
        String grund = konto == null ? "Der Benutzer existiert nicht mehr." : sperreAbgelehnt(konto, sperren);
        if (grund == null) {
            grund = switch (kontosperre.setze(konto.getId(), sperren)) {
                case LETZTES_ROOT -> "Das letzte offene ROOT-Konto kann nicht gesperrt werden.";
                case UNBEKANNT -> "Der Benutzer existiert nicht mehr.";
                case NUR_ROOT -> "Diese Person kann nur ROOT entsperren.";
                case UNVERAENDERT -> null;
                case GEAENDERT -> {
                    protokolliereSperre(konto, sperren);
                    yield null;
                }
            };
        }
        if (grund == null) {
            FacesMessages.info(FacesMessages.TITEL_ERFOLG, sperren ? "Konto gesperrt." : "Konto entsperrt.");
        } else {
            log.warn("SECURITY (Karte 3243): '{}' wollte Konto id={} {} — abgelehnt: {}", Log.mail(handelnderBenutzer()),
                    zeile.getId(), sperren ? "sperren" : "entsperren", grund);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, grund);
        }
        init();
    }

    /** Same limits as for deleting; nobody locks themselves, not even while impersonating. */
    private String sperreAbgelehnt(MyUserEntity konto, boolean sperren) {
        if (!isRoot() && (!isAdmin() || konto.getMandat() == null || !konto.getMandat().equals(plaintextSecurity.getMandat()))) {
            return "Dieses Konto gehört nicht zu Ihrem Mandanten.";
        }
        if (!isRoot() && istRootOderBetreiberKonto(konto.getRoles())) {
            return "Ein Konto mit ROOT- oder Betreiberrolle kann nur ROOT sperren oder entsperren.";
        }
        if (!isRoot() && hatFremdesZusatzmandat(konto.getUsername())) {
            return "Ein Konto mit Zusatzmandanten ausserhalb Ihres Mandanten kann nur ROOT sperren oder entsperren.";
        }
        return sperren && istEigenesKonto(konto.getId()) ? "Das eigene Konto kann nicht gesperrt werden." : null;
    }

    public boolean istEigenesKonto(Long id) {
        return id != null && (id.equals(plaintextSecurity.getId()) || id.equals(plaintextSecurity.getOriginalUserId()));
    }

    private void protokolliereSperre(MyUserEntity konto, boolean sperren) {
        String was = sperren ? "gesperrt" : "entsperrt";
        log.warn("AUDIT Kontosperre: '{}' (id={}) {} durch '{}'.", Log.mail(konto.getUsername()), konto.getId(), was,
                Log.mail(handelnderBenutzer()));
        if (auditService != null) {
            auditService.logDestructiveAction("UI", sperren ? "USER_LOCK" : "USER_UNLOCK", AUDIT_ENTITAET,
                    String.valueOf(konto.getId()),
                    kuerze("Konto '" + konto.getUsername() + "' " + was + AUDIT_DURCH + handelnderBenutzer()));
        }
    }

    public void clearSelection() {
        log.debug("CLEAR SELECTION called");
        selected = null;
        resetRollenEntzug();
    }

    public void validateUsername() {
        if (selected == null || selected.getUsername() == null || selected.getUsername().trim().isEmpty()) {
            return;
        }

        // Check whether the user name already exists (only for new users or on a change)
        MyUserEntity existingUser = repo.findByUsername(selected.getUsername());
        if (existingUser != null && !existingUser.getId().equals(selected.getId())) {
            FacesMessages.feld("username", FacesMessage.SEVERITY_ERROR, FacesMessages.TITEL_FEHLER, "Ein Benutzer mit dieser E-Mail-Adresse existiert bereits.");
        }
    }

    /** Whether the start page differs from the persisted one (a new user counts as changed). */
    private boolean startseiteGeaendert() {
        String neu = selected.getStartpage() == null ? "" : selected.getStartpage().trim();
        if (selected.getId() == null) {
            return !neu.isEmpty();
        }
        String bisher = repo.findById(selected.getId())
                .map(MyUserEntity::getStartpage)
                .map(String::trim)
                .orElse("");
        return !neu.equals(bisher);
    }

    /** The servlet context behind the faces context, or {@code null} (then only the form is checked). */
    private static ServletContext servletContext(FacesContext context) {
        if (context == null || context.getExternalContext() == null) {
            return null;
        }
        return context.getExternalContext().getContext() instanceof ServletContext sc ? sc : null;
    }

    @Transactional
    public void save() {
        FacesContext context = FacesContext.getCurrentInstance();
        if (!eingabenGueltig(context)) {
            return;
        }

        // SECURITY (card 307, K1): snapshot of the PERSISTED roles (freshly fetched by ID from the DB, not the
        // `selected` that may already have been overwritten by the JSF model update) — the basis for the role allowlist,
        // so that existing data stays editable while a non-ROOT cannot grant a privileged role ANEW.
        Gespeichert alt = gespeichert();
        if (!kontoAenderbar(context, alt)) {
            return;
        }

        // Validate the password for new users or when the password has been changed
        boolean isNewUser = myUserPw == null || myUserPw.isEmpty();
        boolean passwortWeg = isPasswortWeg();
        if (!passwortWeg) {
            selected.setPassword(""); // passwortSetzen keeps the stored one
        }
        boolean passwordChanged = !selected.getPassword().isEmpty() && !selected.getPassword().equals(myUserPw);

        if (passwortWeg && !selected.isPasswordless() && isNewUser && selected.getPassword().isEmpty()) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Passwort darf bei einem neuen Benutzer nicht leer sein.");
            context.validationFailed();
            return;
        }

        if (selected.isPasswordless()) {
            selected.setPassword("");
        }

        // Synchronize roles from chips component (List) back to entity (Set)
        syncRolesFromListToSet();
        standardMandatSetzen();

        // SECURITY (card 307, K1): server-side role allowlist. A non-ROOT actor must not grant ANY
        // privileged roles ANEW through the user administration (which is legitimate for them). Which roles
        // those are is decided centrally by PrivilegedRoleRules: "root"/"admin" (administration rights that could
        // otherwise pass themselves on) and every "PROPERTY_*" role (tenant switch/cross-tenant).
        // Module roles are explicitly NOT privileged — granting them is the admin's job.
        // Roles already present on the persisted record stay permitted (existing data editable). The
        // server-side check is the actual fix; the free-text chips in the UI are only convenience.
        if (!rollenZulaessig(context, alt.rollen())) {
            return;
        }

        passwortSetzen();
        // Karte 3243: somebody has to be left who can administer everything
        try {
            if (istRootKonto(alt.rollen()) && !istRootKonto(selected.getRoles())) {
                if (!kontosperre.wennNichtLetztesRoot(selected.getId(), () -> repo.save(selected))) {
                    FacesMessages.error(FacesMessages.TITEL_FEHLER, "Dem letzten offenen ROOT-Konto kann die Rolle ROOT nicht entzogen werden.");
                    context.validationFailed();
                    resetRollenEntzug();
                    return;
                }
            } else {
                repo.save(selected);
            }
        } catch (RuntimeException e) { // Karte 3442: tenant of the invented people; wrapped when the change is refused at commit
            if (!(NestedExceptionUtils.getMostSpecificCause(e) instanceof AccessDeniedException abgelehnt)) {
                throw e;
            }
            selected.setPassword(""); // passwortSetzen has changed it, the form is saved again
            FacesMessages.error(FacesMessages.TITEL_FEHLER, abgelehnt.getMessage());
            context.validationFailed();
            return;
        }
        // Card 1495 (S-5): a password set by the admin ends the account's remember-me logins and sessions.
        if (passwordChanged && alt.username() != null && anmeldedatenWiderruf != null) {
            anmeldedatenWiderruf.passwortGeaendert(selected.getId(), alt.username());
        }
        // TRACEABILITY (forensics 23.08.2026): log only after the write has succeeded —
        // otherwise the log claims a change that may never have happened.
        protokolliereRollenaenderung(alt.rollen(), selected.getRoles());
        protokolliereAnmeldedatenAenderung(alt.username(), alt.passwordless(), passwordChanged);
        saveZusatzMandate();
        selected = null;
        resetRollenEntzug();
        init();
        FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Benutzer erfolgreich gespeichert.");
    }

    /** Formularwerte: Login als E-Mail, Startseite, Login nicht schon vergeben. */
    private boolean eingabenGueltig(FacesContext context) {
        if (selected.getUsername() == null || selected.getUsername().trim().isEmpty()) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Benutzername darf nicht leer sein.");
            context.validationFailed();
            return false;
        }

        if (!EMAIL_PATTERN.matcher(selected.getUsername()).matches()) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Benutzername muss eine gültige E-Mail-Adresse sein.");
            context.validationFailed();
            return false;
        }

        // Card 1331: a start page that does not exist here must not be saved - it sent the user
        // into a redirect loop after the login (Index.html instead of index.html).
        // Only a CHANGED value is checked: an unchanged legacy value (schuetu-prod has three users on
        // "dashboard.htm", which the resolver already ignores by its form) must not block editing
        // anything else of that user.
        String startseitenFehler = startseiteGeaendert()
                ? StartpageResolver.rejectionReason(selected.getStartpage(), servletContext(context))
                : null;
        if (startseitenFehler != null) {
            FacesMessages.error("Fehler", startseitenFehler);
            context.validationFailed();
            return false;
        }
        if (selected.getStartpage() != null) {
            selected.setStartpage(selected.getStartpage().trim());
        }

        // Check whether the user name already exists (only for new users or on a change)
        MyUserEntity existingUser = repo.findByUsername(selected.getUsername());
        if (existingUser != null && !existingUser.getId().equals(selected.getId())) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Ein Benutzer mit dieser E-Mail-Adresse existiert bereits.");
            context.validationFailed();
            return false;
        }

        return true;
    }

    /** Snapshot des gespeicherten Datensatzes (Karte 307, K1); leer fuer einen neuen Benutzer. */
    private record Gespeichert(Set<String> rollen, String username, Boolean passwordless) {
    }

    private Gespeichert gespeichert() {
        MyUserEntity persisted = selected.getId() == null ? null : repo.findById(selected.getId()).orElse(null);
        if (persisted == null) {
            return new Gespeichert(new HashSet<>(), null, null);
        }
        Set<String> rollen = persisted.getRoles() == null ? new HashSet<>() : new HashSet<>(persisted.getRoles());
        return new Gespeichert(rollen, persisted.getUsername(), persisted.isPasswordless());
    }

    /** Root- und Mehrmandanten-Konten aendert nur ROOT (Karten 1451, 1460). */
    private boolean kontoAenderbar(FacesContext context, Gespeichert alt) {
        // SECURITY (card 1451, S-1): a root account is administered by ROOT only. The role allowlist
        // below guards the roles, not the account: an ADMIN could set the password of a root account
        // of their tenant (or untick "Ohne Passwort" on an OIDC root) and then log in as ROOT.
        if (!isRoot() && istRootOderBetreiberKonto(alt.rollen())) {
            log.warn("SECURITY (Karte 1451, S-1): Nicht-ROOT-Akteur '{}' versuchte, das ROOT- oder Betreiber-Konto '{}' "
                    + "zu aendern — abgelehnt.", Log.mail(handelnderBenutzer()), Log.mail(alt.username()));
            FacesMessages.error(FacesMessages.TITEL_FEHLER, ROOT_KONTO_NUR_ROOT);
            context.validationFailed();
            return false;
        }
        // SECURITY (card 1460, N-1): same for an account with an additional tenant outside the actor's
        // tenant: with its password the ADMIN would switch into that tenant. The new login counts too,
        // because user_mandate is keyed by login (rename onto a login that still has rows).
        if (!isRoot() && (hatFremdesZusatzmandat(alt.username()) || hatFremdesZusatzmandat(selected.getUsername()))) {
            log.warn("SECURITY (Karte 1460, N-1): Nicht-ROOT-Akteur '{}' versuchte, das Mehrmandanten-Konto '{}' "
                    + "zu aendern — abgelehnt.", Log.mail(handelnderBenutzer()), Log.mail(selected.getUsername()));
            FacesMessages.error(FacesMessages.TITEL_FEHLER, MEHRMANDANTEN_KONTO_NUR_ROOT);
            context.validationFailed();
            return false;
        }

        return true;
    }

    /** Neu vergebene und entzogene Rollen (Karten 307, 1863, Forensik 23.08.2026). */
    private boolean rollenZulaessig(FacesContext context, Set<String> persistedRoles) {
        if (selected.getRoles().stream().anyMatch(PrivilegedRoleRules::isNieVergebbar)) {
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Die Rolle 'system' ist die Maschinenrolle und nie vergebbar.");
            context.validationFailed();
            return false;
        }
        if (!isRoot() && !pruefeRollenAllowlist(context, persistedRoles)) {
            return false;
        }

        // SECURITY (forensics 23.08.2026, K1): the REVOCATION side. pruefeRollenAllowlist() only sees what
        // was submitted — what is MISSING nobody saw so far. That is exactly how an administrator account
        // silently lost 'root' and 'admin' when a root actor saved from a phone with an empty role
        // selection. The difference `persisted \ submitted` is the only place where such a
        // loss becomes visible at all.
        Set<String> neueRollen = selected.getRoles() == null
                ? new HashSet<>() : new HashSet<>(selected.getRoles());
        Set<String> entzogenePrivilegierte = entzogenePrivilegierteRollen(persistedRoles, neueRollen);
        return entzogenePrivilegierte.isEmpty() || pruefeRollenEntzug(context, entzogenePrivilegierte);
    }

    /** Has to run before {@code rollenZulaessig}. */
    private void standardMandatSetzen() {
        if (selected.getMandat() == null || selected.getMandat().trim().isEmpty()) {
            selected.setMandat("default");
            log.debug("No mandate specified for user {}, setting to 'default'", Log.mail(selected.getUsername()));
        }
    }

    private void passwortSetzen() {
        if (!selected.getPassword().isEmpty() && !selected.getPassword().startsWith("$2a$10")) {
            selected.setPassword(passwordEncoder.encode(selected.getPassword()));
        } else {
            selected.setPassword(myUserPw);
        }
    }

    /**
     * Checks the roles selected on the form against {@link PrivilegedRoleRules}. Already
     * persisted roles are always permitted — only granting them ANEW is restricted.
     *
     * @param context        FacesContext for the error message
     * @param persistedRoles the roles of the persisted record (existing data)
     * @return {@code true} if saving is permitted
     */
    private boolean pruefeRollenAllowlist(FacesContext context, Set<String> persistedRoles) {
        for (String role : selected.getRoles()) {
            if (role == null || !PrivilegedRoleRules.isPrivileged(role) || persistedRoles.contains(role)
                    || istEigeneMandatRolle(role)) {
                continue;
            }
            log.warn("SECURITY (Karte 307, K1): Nicht-ROOT-Akteur versuchte, privilegierte Rolle '{}' "
                    + "an Benutzer '{}' zu vergeben — abgelehnt.", role, Log.mail(selected.getUsername()));
            FacesMessages.error(FacesMessages.TITEL_FEHLER, PrivilegedRoleRules.rejectionMessage(role));
            context.validationFailed();
            return false;
        }
        return true;
    }

    /** Card 1449 S-8: the actor's own tenant role is what a new account of their tenant needs. */
    private boolean istEigeneMandatRolle(String role) {
        String eigen = plaintextSecurity.getMandat();
        return eigen != null && !eigen.isBlank() && role.equalsIgnoreCase("PROPERTY_MANDAT_" + eigen);
    }

    /**
     * Which of the persisted roles would be REVOKED from the user by this save and are
     * privileged in the sense of {@link PrivilegedRoleRules}.
     *
     * <p>Tenant roles ({@code PROPERTY_MANDAT_*}) stay out of it: the tenant is a separate,
     * visible dialog field with its own semantics — a tenant change is no silent
     * loss of rights, and a confirmation prompt on every tenant change would devalue the warning.</p>
     *
     * @param persistiert roles of the persisted record
     * @param neu         roles after the form has been applied
     * @return the revoked privileged roles, sorted; never {@code null}
     */
    private static Set<String> entzogenePrivilegierteRollen(Set<String> persistiert, Set<String> neu) {
        Set<String> entzogen = new TreeSet<>();
        for (String role : persistiert) {
            if (role == null || neu.contains(role) || istMandatRolle(role)) {
                continue;
            }
            if (PrivilegedRoleRules.isPrivileged(role)) {
                entzogen.add(role);
            }
        }
        return entzogen;
    }

    /**
     * The revocation protection. A non-root actor must not revoke privileged roles at all;
     * a root actor may, but has to confirm it explicitly. The incident that
     * led to this card was exactly a root actor — a protection against non-root actors alone would
     * not have prevented it.
     *
     * @param context  FacesContext for the message
     * @param entzogen the revoked privileged roles (not empty)
     * @return {@code true} if saving is permitted
     */
    private boolean pruefeRollenEntzug(FacesContext context, Set<String> entzogen) {
        String rollen = String.join(", ", entzogen);
        String benutzer = selected.getUsername();
        if (!isRoot()) {
            log.warn("SECURITY (Rollen-Entzug): Nicht-ROOT-Akteur '{}' versuchte, dem Benutzer '{}' die "
                    + "privilegierte(n) Rolle(n) {} zu ENTZIEHEN — abgelehnt, nichts gespeichert.",
                    Log.mail(handelnderBenutzer()), Log.mail(benutzer), rollen);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Nur ROOT darf die Rolle(n) " + rollen + " entziehen. Die Änderung wurde NICHT "
                            + "gespeichert.");
            context.validationFailed();
            resetRollenEntzug();
            return false;
        }
        if (!rollenEntzugBestaetigt) {
            rollenEntzugFrage = "Dem Benutzer " + benutzer + " werden die Rollen " + rollen
                    + " entzogen — fortfahren?";
            log.warn("SECURITY (Rollen-Entzug): ROOT-Akteur '{}' entzieht dem Benutzer '{}' die "
                    + "privilegierte(n) Rolle(n) {} — Bestaetigung angefordert, noch NICHT gespeichert.",
                    Log.mail(handelnderBenutzer()), Log.mail(benutzer), rollen);
            context.validationFailed();
            return false;
        }
        return true;
    }

    /**
     * The root actor has affirmed the role revocation in the confirmation dialog: the same
     * {@link #save()} path, this time with the confirmation flag set.
     */
    public void bestaetigeRollenEntzugUndSpeichere() {
        rollenEntzugBestaetigt = true;
        rollenEntzugFrage = null;
        save();
    }

    /** The root actor has declined the role revocation: save nothing, close the prompt. */
    public void brichRollenEntzugAb() {
        log.warn("SECURITY (Rollen-Entzug): ROOT-Akteur '{}' hat den Rollen-Entzug abgebrochen — "
                + "nichts gespeichert.", Log.mail(handelnderBenutzer()));
        resetRollenEntzug();
        FacesMessages.info("Abgebrochen", "Der Rollen-Entzug wurde nicht gespeichert.");
    }

    /** Whether an unanswered prompt about a role revocation is currently pending (for the UI). */
    public boolean isRollenEntzugAusstehend() {
        return rollenEntzugFrage != null;
    }

    private void resetRollenEntzug() {
        rollenEntzugFrage = null;
        rollenEntzugBestaetigt = false;
    }

    /**
     * Logs a role change as {@code WARN} (before → after, acting user)
     * and additionally writes it into the {@code destructive_action_audit}. Without a change nothing
     * happens — otherwise every save of a start page field would drown the log.
     *
     * @param vorher  roles of the persisted record before the save
     * @param nachher roles after the save
     */
    private void protokolliereRollenaenderung(Set<String> vorher, Set<String> nachher) {
        Set<String> alt = vorher == null ? new TreeSet<>() : new TreeSet<>(vorher);
        Set<String> neu = nachher == null ? new TreeSet<>() : new TreeSet<>(nachher);
        if (alt.equals(neu)) {
            return;
        }
        Set<String> hinzugefuegt = new TreeSet<>(neu);
        hinzugefuegt.removeAll(alt);
        Set<String> entzogen = new TreeSet<>(alt);
        entzogen.removeAll(neu);

        log.warn("AUDIT Rollenaenderung: Benutzer '{}' (id={}) — vorher {} → nachher {} "
                        + "[vergeben: {}, entzogen: {}]; handelnder Benutzer: '{}'",
                Log.mail(selected.getUsername()), selected.getId(), alt, neu, hinzugefuegt, entzogen,
                Log.mail(handelnderBenutzer()));

        if (auditService != null) {
            auditService.logDestructiveAction("UI", "USER_ROLES_CHANGED", AUDIT_ENTITAET,
                    String.valueOf(selected.getId()),
                    kuerze("Benutzer '" + selected.getUsername() + "': vorher " + alt + " → nachher "
                            + neu + "; entzogen: " + entzogen + "; vergeben: " + hinzugefuegt
                            + AUDIT_DURCH + handelnderBenutzer()));
        }
    }

    /**
     * Deletes the selected user.
     *
     * <p>TRACEABILITY (forensics 23.08.2026): the deletion used to run entirely on {@code log.debug} —
     * in production (level INFO) it was therefore invisible and not present in the audit at all.
     * Now: {@code WARN} with user, ID, tenant, roles and acting user, plus an
     * entry in the {@code destructive_action_audit}.</p>
     */
    public void delete() {
        if (selected == null || selected.getId() == null) {
            log.warn("AUDIT Benutzerloeschung: durch '{}' angefordert, aber kein gespeicherter "
                    + "Benutzer ausgewaehlt — nichts geloescht.", Log.mail(handelnderBenutzer()));
            selected = null;
            resetRollenEntzug();
            init();
            return;
        }

        Long id = selected.getId();
        Optional<MyUserEntity> gespeichert = repo.findById(id);
        Set<String> gespeicherteRollen = gespeichert.map(MyUserEntity::getRoles).orElse(Set.of());
        if (!isRoot() && istRootOderBetreiberKonto(gespeicherteRollen)) {
            log.warn("SECURITY (Karte 1451, S-1): Nicht-ROOT-Akteur '{}' versuchte, das ROOT- oder Betreiber-Konto id={} "
                    + "zu loeschen — abgelehnt.", Log.mail(handelnderBenutzer()), id);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, ROOT_KONTO_NUR_ROOT);
            selected = null;
            resetRollenEntzug();
            init();
            return;
        }
        if (!isRoot() && hatFremdesZusatzmandat(gespeichert.map(MyUserEntity::getUsername).orElse(null))) {
            log.warn("SECURITY (Karte 1460, N-1): Nicht-ROOT-Akteur '{}' versuchte, das Mehrmandanten-Konto id={} "
                    + "zu loeschen — abgelehnt.", Log.mail(handelnderBenutzer()), id);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, MEHRMANDANTEN_KONTO_NUR_ROOT);
            selected = null;
            resetRollenEntzug();
            init();
            return;
        }
        String username = selected.getUsername();
        String mandat = selected.getMandat();
        Set<String> rollen = selected.getRoles() == null ? new TreeSet<>() : new TreeSet<>(selected.getRoles());
        try {
            if (!istRootKonto(gespeicherteRollen)) {
                repo.delete(selected);
            } else if (!kontosperre.wennNichtLetztesRoot(id, () -> repo.delete(selected))) {
                log.warn("SECURITY (Karte 3243): '{}' wollte das letzte offene ROOT-Konto id={} loeschen — abgelehnt.",
                        Log.mail(handelnderBenutzer()), id);
                FacesMessages.error(FacesMessages.TITEL_FEHLER, "Das letzte offene ROOT-Konto kann nicht gelöscht werden.");
                selected = null;
                resetRollenEntzug();
                init();
                return;
            }
            // Karte 3050: user_mandate is keyed by login, a later account of the same name would inherit the rows;
            // open sessions and remember-me tokens would outlive the account.
            String login = gespeichert.map(MyUserEntity::getUsername).orElse(username);
            userMandateRepo.deleteByUsername(login);
            if (anmeldedatenWiderruf != null) {
                anmeldedatenWiderruf.widerrufe(login);
            }
            log.warn("AUDIT Benutzerloeschung: '{}' (id={}, Mandat={}, Rollen {}) geloescht durch '{}'.",
                    Log.mail(username), id, mandat, rollen, Log.mail(handelnderBenutzer()));
            if (auditService != null) {
                auditService.logDestructiveAction("UI", "USER_DELETE", AUDIT_ENTITAET,
                        String.valueOf(id),
                        kuerze("Benutzer '" + username + "' (Mandat " + mandat + ") geloescht; Rollen "
                                + rollen + AUDIT_DURCH + handelnderBenutzer()));
            }
            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Benutzer erfolgreich gelöscht.");
        } catch (Exception e) {
            log.error("AUDIT Benutzerloeschung FEHLGESCHLAGEN: '{}' (id={}) durch '{}'",
                    Log.mail(username), id, Log.mail(handelnderBenutzer()), e);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Fehler beim Löschen des Benutzers: " + FacesMessages.grund(e));
        }

        selected = null;
        resetRollenEntzug();
        init();
    }

    /** Message when a non-ROOT tries to change or delete a root or operator account (cards 1451, 3051). */
    private static final String ROOT_KONTO_NUR_ROOT = "Ein Konto mit ROOT- oder Betreiberrolle kann nur ROOT bearbeiten oder löschen.";

    /** Message when a non-ROOT tries to change or delete an account with a foreign additional tenant (card 1460, N-1). */
    private static final String MEHRMANDANTEN_KONTO_NUR_ROOT =
            "Ein Konto mit Zusatzmandanten ausserhalb Ihres Mandanten kann nur ROOT bearbeiten oder löschen.";

    /** Whether the login has an active additional tenant other than the actor's tenant (card 1460, N-1). */
    private boolean hatFremdesZusatzmandat(String login) {
        if (login == null || login.isBlank()) {
            return false;
        }
        String eigener = plaintextSecurity == null ? null : plaintextSecurity.getMandat();
        return userMandateRepo.findByUsernameAndActiveTrue(login).stream()
                .map(UserMandate::getMandat)
                .anyMatch(m -> m != null && !m.isBlank() && !m.trim().equalsIgnoreCase(eigener));
    }

    /**
     * Whether the (persisted) roles contain root (card 1451, S-1) or an operator role (card 3051): both act beyond
     * the tenant. "admin" and the roles hidden in the dialog belong to ordinary accounts of the tenant.
     */
    private static boolean istRootOderBetreiberKonto(Set<String> rollen) {
        return rollen != null && rollen.stream()
                .filter(r -> !istImDialogAusgeblendet(r))
                .filter(r -> !r.trim().equalsIgnoreCase("admin") && !r.trim().equalsIgnoreCase("role_admin"))
                .anyMatch(PrivilegedRoleRules::isPrivileged);
    }

    private static boolean istRootKonto(Set<String> rollen) {
        return rollen != null && rollen.stream().anyMatch(r -> r != null && "root".equalsIgnoreCase(r.trim()));
    }

    /**
     * Audit entry when login, password or "Ohne Passwort" of ANOTHER existing account changed
     * (card 1451, from review AR-1): until now only role changes reached the audit, so taking over
     * an account left no lasting trace. A user changing their own data is not recorded here.
     */
    private void protokolliereAnmeldedatenAenderung(String bisherLogin, Boolean bisherOhnePasswort,
                                                    boolean passwortGeaendert) {
        if (bisherLogin == null || auditService == null) {
            return; // new account: nothing changed on an existing one
        }
        String akteur = handelnderBenutzer();
        if (bisherLogin.equalsIgnoreCase(akteur)) {
            return;
        }
        List<String> geaendert = new ArrayList<>();
        if (passwortGeaendert) {
            geaendert.add("Passwort");
        }
        if (!bisherLogin.equalsIgnoreCase(selected.getUsername())) {
            geaendert.add("Login '" + bisherLogin + "' -> '" + selected.getUsername() + "'");
        }
        if (bisherOhnePasswort != null && bisherOhnePasswort != selected.isPasswordless()) {
            geaendert.add("Ohne Passwort " + bisherOhnePasswort + " -> " + selected.isPasswordless());
        }
        if (geaendert.isEmpty()) {
            return;
        }
        auditService.logDestructiveAction("UI", "USER_CREDENTIALS_CHANGE", AUDIT_ENTITAET,
                String.valueOf(selected.getId()),
                kuerze("Anmeldedaten von '" + bisherLogin + "' geaendert: " + String.join(", ", geaendert)
                        + AUDIT_DURCH + akteur));
    }

    /** The logged-in (resp. impersonating) user who triggers the change. */
    private String handelnderBenutzer() {
        if (plaintextSecurity == null) {
            return "unbekannt";
        }
        String user = plaintextSecurity.getUser();
        return user == null || user.isBlank() ? "unbekannt" : user;
    }

    /** Truncates an audit free text to the column width of {@code detail} (VARCHAR(2000)). */
    private static String kuerze(String text) {
        if (text == null || text.length() <= AUDIT_DETAIL_MAX) {
            return text;
        }
        return text.substring(0, AUDIT_DETAIL_MAX - 3) + "...";
    }

    /** Whether the role encodes the home tenant ({@code PROPERTY_MANDAT_*}). */
    private static boolean istMandatRolle(String role) {
        return role != null && role.toUpperCase(Locale.ROOT).startsWith("PROPERTY_MANDAT_");
    }

    public void onToggle() {
        this.remlistcolapsed = !this.remlistcolapsed;
    }

    /** Karte 3393: the switch «E-Mail-Adresse»; the page hides the button without it. */
    public boolean isEmailAnmeldungOffen() {
        return emailAnmeldung.offen();
    }

    /**
     * Sends code and link of /anmelden to the e-mail address of the selected user (Karte 3393).
     */
    public void sendMagicLink() {
        String username = selected.getUsername();
        if (emailAnmeldung.linkSenden(username)) {
            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Link zum Anmelden an " + username + " gesendet.");
        } else {
            FacesMessages.warn("Warnung", "Kein Versand: Der Anmeldeweg «E-Mail-Adresse» ist ausgeschaltet, das Konto darf ihn nicht benutzen, oder es fehlt ein System-Mailkonto.");
        }
    }

    public boolean hasRememberMeEntries(String username) {
        return !rememberMeRepo.findAllByUsername(username).isEmpty();
    }

    @Transactional
    public void deleteRememberMeForUser(String username) {
        rememberMeRepo.deleteAllByUsername(username);
        init();
    }

    /**
     * All roles that can be offered in the user administration (lowercase, without the ROLE_ prefix):
     * the union of the roles DECLARED by the modules ({@link PlaintextRoleRegistry},
     * role registry pattern analogous to the menu system) and the roles already
     * GRANTED in the database (existing data — roles that no module declares any more stay
     * visible this way and are not lost).
     * Properties (PROPERTY_*) and tenant roles are filtered out.
     *
     * <p>Replaces the earlier runtime scan of the XHTML files for ifGranted patterns, which
     * only worked in a dev checkout (it read {@code src/main/resources} from the file system).</p>
     *
     * @return set of unique role names (lowercase, without the ROLE_ prefix)
     */
    public Set<String> getAvailableRoles() {
        Set<String> roles = new LinkedHashSet<>();

        // 1. roles declared by modules (registry)
        roles.addAll(extractRolesFromRegistry());

        // 2. extract roles from the database (existing data)
        roles.addAll(extractRolesFromDatabase());

        // 3. filter out properties and tenant roles
        return roles.stream()
                .filter(role -> !role.toLowerCase().startsWith("property_"))
                .filter(role -> !istMandatsRolle(role))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * The roles declared by the modules (normalized: lowercase, without the ROLE_ prefix).
     */
    private Set<String> extractRolesFromRegistry() {
        if (roleRegistry == null) {
            return new LinkedHashSet<>();
        }
        try {
            Set<String> declared = roleRegistry.getDeclaredRoleNames();
            return declared != null ? declared : new LinkedHashSet<>();
        } catch (Exception e) {
            log.error("Error reading declared roles from registry", e);
            return new LinkedHashSet<>();
        }
    }

    /**
     * The selection entries for the role SelectCheckboxMenu in the user dialog:
     * {@link #getAvailableRoles()} plus the roles currently set on the user (so that a
     * preselected role that is no longer declared anywhere stays visible in the menu).
     * Declared roles carry their description in the label.
     *
     * @return sorted selection entries
     */
    public List<RoleOption> getSelectableRoles() {
        Set<String> names = new TreeSet<>(getAvailableRoles());
        names.addAll(getSelectedRolesList().stream()
                .map(String::toLowerCase)
                .collect(Collectors.toSet()));

        List<RoleOption> ret = new ArrayList<>();
        for (String name : names) {
            String description = roleRegistry != null ? roleRegistry.getDescription(name) : "";
            String label = description == null || description.isEmpty() ? name : name + " — " + description;
            ret.add(new RoleOption(name, label));
        }
        return ret;
    }

    /**
     * One entry of the role selection in the user dialog: technical value plus display label
     * (name, for declared roles incl. the description from the {@link PlaintextRole}).
     */
    @lombok.Value
    public static class RoleOption implements Serializable {
        String name;
        String label;
    }

    /**
     * Extracts all roles in use from the database
     */
    private Set<String> extractRolesFromDatabase() {
        Set<String> roles = new LinkedHashSet<>();

        try {
            List<MyUserEntity> allUsers = repo.findAll();
            for (MyUserEntity user : allUsers) {
                // Karte 3050: an ADMIN sees the role names of the own tenant only
                boolean sichtbar = isRoot() || Objects.equals(plaintextSecurity.getMandat(), user.getMandat());
                if (sichtbar && user.getRoles() != null) {
                    // Filter out "mandat" roles (see MyUserDetailsService)
                    user.getRoles().stream().filter(role -> !istMandatsRolle(role))
                            .map(MyUserBackingBean::ohneRolePraefix).forEach(roles::add);
                }
            }
        } catch (Exception e) {
            log.error("Error extracting roles from database", e);
        }

        return roles;
    }

    /** Removes the ROLE_ prefix if present and converts to lowercase. */
    private static String ohneRolePraefix(String role) {
        return role.toUpperCase().startsWith("ROLE_") ? role.substring(5).toLowerCase() : role.toLowerCase();
    }

    /**
     * Getter for the roles as a list (for the p:chips component).
     * Converts the set into a list and filters out properties and tenant roles.
     */
    public List<String> getSelectedRolesList() {
        if (selected == null || selected.getRoles() == null) {
            return new ArrayList<>();
        }
        return selected.getRoles().stream()
                .filter(role -> !istImDialogAusgeblendet(role))
                .collect(Collectors.toList());
    }

    /**
     * Whether the role is deliberately hidden in the role menu of the dialog: properties
     * ({@code PROPERTY_*}) and tenant roles. They are neither displayed nor submitted there —
     * and must therefore not count as "deselected" when saving.
     *
     * @param role role name, may be {@code null}
     * @return {@code true} if the role is not visible in the dialog
     */
    private static boolean istImDialogAusgeblendet(String role) {
        if (role == null) {
            return true;
        }
        return role.toUpperCase(Locale.ROOT).startsWith("PROPERTY_")
                || istMandatsRolle(role);
    }

    /**
     * Tenant roles carry {@value #MANDATSROLLE_MARKER} in their name (see MyUserDetailsService).
     * One place for the three filters above, which used to spell the check three different ways
     * (with and without lowercasing).
     */
    private static boolean istMandatsRolle(String role) {
        return role.toLowerCase(Locale.ROOT).contains(MANDATSROLLE_MARKER);
    }

    /**
     * Setter for the roles as a list (role menu in the dialog). Updates the set in the entity.
     *
     * <p>SECURITY (forensics 23.08.2026, K2): this method used to REPLACE the whole role set with the
     * form list. Since {@link #getSelectedRolesList()} hides the {@code PROPERTY_*} and tenant roles,
     * those never came back — every save silently deleted them along the way. And an
     * incompletely submitted selection (with a fixed 450 px on a phone viewport: an
     * empty one) meant the total loss of all roles. Now the roles hidden in the dialog are
     * preserved and the form list is only merged in; the loss of the VISIBLE roles is
     * decided by {@link #pruefeRollenEntzug(FacesContext, Set)}.</p>
     *
     * @param rolesList the (visible) roles selected in the dialog, may be {@code null}
     */
    public void setSelectedRolesList(List<String> rolesList) {
        if (selected == null) {
            return;
        }
        // Preserve the tenant role
        String currentMandat = selected.getMandat();

        // Preserve the roles hidden in the dialog, take the visible ones from the form list.
        Set<String> neueRollen = selected.getRoles() == null
                ? new HashSet<>()
                : selected.getRoles().stream()
                        .filter(MyUserBackingBean::istImDialogAusgeblendet)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toCollection(HashSet::new));
        if (rolesList != null) {
            rolesList.stream()
                    .filter(role -> role != null && !role.trim().isEmpty())
                    .forEach(neueRollen::add);
        }
        selected.setRoles(neueRollen);

        // Add the tenant role back, if there is one
        if (currentMandat != null && !currentMandat.isEmpty()) {
            selected.setMandat(currentMandat);
        }
    }

    /**
     * Synchronizes the roles from the list (UI) back to the set (entity).
     * Is called before saving.
     */
    private void syncRolesFromListToSet() {
        if (selected == null) {
            return;
        }
        // The setSelectedRolesList method already performs the synchronization
        setSelectedRolesList(getSelectedRolesList());
    }

    /**
     * Mandates offered in the selection, sorted. The mandate of the selected user is always part of it.
     */
    public List<String> getAllMandate() {
        List<String> mandateList = new ArrayList<>();
        try {
            if (plaintextSecurity != null) {
                Set<String> allMandate = plaintextSecurity.getAllowedMandate();
                if (allMandate != null && !allMandate.isEmpty()) {
                    mandateList.addAll(allMandate);
                }
            }
        } catch (Exception e) {
            log.warn("Could not load mandates from security system: {}", e.getMessage());
        }

        String aktuell = selected == null ? null : selected.getMandat();
        if (aktuell != null && !aktuell.isBlank() && !mandateList.contains(aktuell)) {
            mandateList.add(aktuell);
        }

        // Sort alphabetically
        mandateList.sort(String::compareTo);
        return mandateList;
    }

    /**
     * Starts impersonation of the selected user.
     * Only available for root users.
     */
    public void impersonateUser(MyUserEntity user) {
        if (!isRoot()) {
            log.warn("SECURITY: Non-root user attempted to impersonate user {}", user != null ? user.getId() : "null");
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Keine Berechtigung für diese Aktion.");
            return;
        }

        if (user == null || user.getId() == null) {
            log.warn("Cannot impersonate - user is null or has no ID");
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Ungültiger Benutzer.");
            return;
        }

        if (plaintextSecurity.isImpersonating()) { // Karte 3442: the way back must lead to the real account
            FacesMessages.warn("Warnung", "Sie sind bereits im Wechsel. Kehren Sie zuerst zu sich zurück.");
            return;
        }

        // Check if user is trying to impersonate themselves
        Long currentUserId = plaintextSecurity.getId();
        if (user.getId().equals(currentUserId)) {
            log.warn("User {} attempted to impersonate themselves", currentUserId);
            FacesMessages.warn("Warnung", "Sie können sich nicht selbst impersonieren.");
            return;
        }

        try {
            plaintextSecurity.startImpersonation(user.getId());
            if (!plaintextSecurity.isImpersonating()) { // Karte 3442: refused or not recorded
                FacesMessages.error(FacesMessages.TITEL_FEHLER, "Der Wechsel wurde nicht ausgeführt.");
                return;
            }
            log.info("Root user started impersonation of user {} ({})", user.getId(), Log.mail(user.getUsername()));

            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Sie agieren jetzt als Benutzer: " + user.getUsername());

            // Reload page to reflect new security context
            FacesContext.getCurrentInstance().getExternalContext().redirect("index.xhtml");
        } catch (Exception e) {
            log.error("Error starting impersonation for user {}", user.getId(), e);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Impersonation konnte nicht gestartet werden: " + FacesMessages.grund(e));
        }
    }

    /**
     * Loads the additional tenants of the currently selected user into the dialog selection.
     */
    private void loadZusatzMandate() {
        selectedZusatzMandate = new ArrayList<>();
        if (selected != null && selected.getUsername() != null) {
            for (UserMandate um : userMandateRepo.findByUsername(selected.getUsername())) {
                selectedZusatzMandate.add(um.getMandat());
            }
        }
    }

    /**
     * Persists the additional tenants selected in the dialog (ROOT only). The home tenant
     * of the user is not stored as an additional one (duplicate).
     */
    @Transactional
    public void saveZusatzMandate() {
        if (!isRoot() || selected == null || selected.getUsername() == null) {
            return;
        }
        String username = selected.getUsername();
        userMandateRepo.deleteByUsername(username);
        // Flush the deletions to the DB IMMEDIATELY, BEFORE the re-inserts below. deleteByUsername is a
        // Spring Data derived delete (SELECT + em.remove) → the deletes are only pending and would
        // otherwise be executed at commit time. Hibernate flushes INSERTs BEFORE DELETEs in that case → a re-inserted
        // (username, mandat) whose old row still exists violates the unique index uq_user_mandate
        // (DataIntegrityViolationException, e.g. simon+guild42). The explicit flush enforces the right
        // order (first remove all old rows, then insert the deduplicated form list).
        userMandateRepo.flush();
        String home = selected.getMandat() != null ? selected.getMandat().toLowerCase() : null;
        Set<String> seen = new HashSet<>();
        if (selectedZusatzMandate != null) {
            for (String m : selectedZusatzMandate) {
                if (m == null || m.trim().isEmpty()) {
                    continue;
                }
                String ml = m.toLowerCase();
                if (ml.equals(home) || !seen.add(ml)) {
                    continue;
                }
                UserMandate um = new UserMandate();
                um.setUsername(username);
                um.setMandat(ml);
                um.setActive(true);
                userMandateRepo.save(um);
            }
        }
        log.info("Zusatz-Mandate für {} gespeichert: {}", Log.mail(username), seen);
    }

    /**
     * Stops the current impersonation and returns to original user.
     */
    public void stopImpersonation() {
        try {
            plaintextSecurity.stopImpersonation();
            log.info("Stopped impersonation");

            FacesMessages.info(FacesMessages.TITEL_ERFOLG, "Impersonation beendet - Sie sind wieder als Ihr ursprünglicher Benutzer angemeldet.");

            // Reload page to reflect restored security context
            FacesContext.getCurrentInstance().getExternalContext().redirect("index.xhtml");
        } catch (Exception e) {
            log.error("Error stopping impersonation", e);
            FacesMessages.error(FacesMessages.TITEL_FEHLER, "Impersonation konnte nicht beendet werden: " + FacesMessages.grund(e));
        }
    }

}