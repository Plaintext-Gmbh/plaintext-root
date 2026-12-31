/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.MandantDaten;
import ch.plaintext.adresse.MandatAdressen;
import ch.plaintext.boot.plugins.adresse.MandatAdresse.Status;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.selfservice.SelfServiceProperties;
import ch.plaintext.settings.ISetupConfigService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Card 3280: which tenant belongs to which address, and who may change that.
 *
 * <p>The requested host is only ever looked up in the table, never turned into a link. A forged host therefore shows
 * nothing but what a visit to that address shows anyway.</p>
 *
 * <p>Off without {@code plaintext.adressen.endung}; then every address is {@link Ort#EIGEN} and nothing changes.</p>
 */
@Service
@Slf4j
public class AdressenService implements MandatAdressen, MandantDaten {

    /** An address that failed this many hourly checks in a row is taken out of service; a short outage must not do that. */
    static final int MAX_FEHLVERSUCHE = 24;
    static final int MAX_JE_MANDAT = 5;
    /** Two slots run during a rollout, so a change made in the other one is seen after this time at the latest. */
    private static final Duration FRISCH = Duration.ofSeconds(15);
    private static final String ORT = AdressenService.class.getName() + ".ort";
    private static final Set<String> GESPERRT = Set.of("admin", "api", "app", "demo", "dev", "ftp", "imap", "int", "intern", "login",
            "mail", "modules", "ns", "plaintext", "prod", "reports", "root", "smtp", "status", "support", "test", "vpn", "www");

    /** @param mandat tenant the address belongs to, {@code null} for {@link #EIGEN} and {@link #UNBEKANNT} */
    public record Ort(String mandat, boolean bekannt) {
        /** The instance's own address or a name from the internal network: as without this feature. */
        static final Ort EIGEN = new Ort(null, true);
        static final Ort UNBEKANNT = new Ort(null, false);
    }

    record Tabelle(Map<String, MandatAdresse> jeAdresse, Instant geladen) {
    }

    private final MandatAdresseRepository repository;
    private final ISetupConfigService setup;
    private final SelfServiceProperties selfService;
    private final AdressPruefung pruefung;
    private final TransactionTemplate transaktion;
    private final EntityManager entityManager;
    private final String endung;
    private final Set<String> gesperrt = new HashSet<>(GESPERRT);
    private final String eigenerHost;
    private volatile Tabelle tabelle;

    public AdressenService(MandatAdresseRepository repository, ISetupConfigService setup, SelfServiceProperties selfService,
                           AdressPruefung pruefung, TransactionTemplate transaktion, EntityManager entityManager,
                           @Value("${plaintext.adressen.endung:}") String endung,
                           @Value("${plaintext.adressen.gesperrt:}") List<String> gesperrt,
                           @Value("${plaintext.baseurl:}") String baseurl) {
        this.repository = repository;
        this.setup = setup;
        this.selfService = selfService;
        this.pruefung = pruefung;
        this.transaktion = transaktion;
        this.entityManager = entityManager;
        this.endung = endung.strip().toLowerCase(Locale.ROOT);
        gesperrt.forEach(g -> this.gesperrt.add(g.strip().toLowerCase(Locale.ROOT)));
        this.eigenerHost = baseurl.isBlank() ? null : URI.create(baseurl.strip()).getHost();
        if (isAn() && eigenerHost == null) { // otherwise the instance's own address would answer 404
            throw new IllegalStateException("plaintext.adressen.endung braucht plaintext.baseurl");
        }
    }

    public boolean isAn() {
        return !endung.isEmpty();
    }

    public String getEndung() {
        return endung;
    }

    // ------------------------------------------------------------------ Which tenant

    /** Karte 3425: is the page open under this host? Only for a warning, no address is ever taken from the request. */
    public boolean offenUnter(HttpServletRequest request, String host) {
        return host.equalsIgnoreCase(request.getServerName());
    }

    /** The answer stays the same for the whole request, even when an address changes meanwhile. */
    public Ort ort(HttpServletRequest request) {
        if (!isAn()) {
            return Ort.EIGEN;
        }
        if (request.getAttribute(ORT) instanceof Ort schon) {
            return schon;
        }
        Ort ort = ort(request.getServerName());
        request.setAttribute(ORT, ort);
        return ort;
    }

    Ort ort(String host) {
        String h = host == null ? "" : host.toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
        MandatAdresse a = tabelle().get(h);
        if (a != null) {
            return a.getStatus() == Status.AKTIV ? new Ort(a.getMandat(), true) : Ort.UNBEKANNT;
        }
        // Health checks and the probe before a switch call the slot by container name, localhost or IP address
        boolean intern = !h.contains(".") || h.matches("[0-9.]+") || h.contains(":");
        return intern || h.equalsIgnoreCase(eigenerHost) ? Ort.EIGEN : Ort.UNBEKANNT;
    }

    /** Tenant the current request is bound to by its address, {@code null} if none or outside a request. */
    public String mandatDesRequests() {
        return isAn() && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? ort(a.getRequest()).mandat() : null;
    }

    @Override
    public String oeffentlichesMandat() {
        String mandat = mandatDesRequests();
        return mandat == null ? selfService.getDefaultMandat() : mandat;
    }

    @Override
    public String basis(String mandat, String vorgabe) {
        if (!isAn() || mandat == null) {
            return vorgabe;
        }
        // Without an active main address (just removed or suspended) another own one still leads to the right tenant
        return tabelle().values().stream()
                .filter(a -> a.getStatus() == Status.AKTIV && a.getMandat().equalsIgnoreCase(mandat))
                .max(Comparator.comparing(MandatAdresse::isHaupt).thenComparing(MandatAdresse::getAdresse)).map(a -> "https://" + a.getAdresse()).orElse(vorgabe);
    }

    @Override
    public boolean istZuBesuch() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Long id = isAn() && auth != null ? PlaintextSecurityHolder.getId() : null;
        return id != null && id > 0 && istKundschaft(rechte(auth))
                && !PlaintextSecurityHolder.getMandat().equalsIgnoreCase(PlaintextSecurityHolder.getMandatForUser(id));
    }

    /** Under the address of a tenant, and for customers anywhere, the address alone decides; there is nothing to switch. */
    public boolean mandatIstFest() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return isAn() && (mandatDesRequests() != null || auth != null && istKundschaft(rechte(auth)));
    }

    private static List<String> rechte(Authentication auth) {
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
    }

    /** Customers of other tenants are welcome where anybody may register; since Karte 3388 one switch for every tenant. */
    boolean nimmtKundschaftAuf(String mandat) {
        return setup.isSelfRegistrationEnabled(mandat);
    }

    public boolean hatAdresse(String mandat) {
        return isAn() && tabelle().values().stream().anyMatch(a -> a.getStatus() != Status.ENTFERNT && a.getMandat().equalsIgnoreCase(mandat));
    }

    /** A database that does not answer keeps the last state; without any state the request fails instead of guessing a tenant. */
    private Map<String, MandatAdresse> tabelle() {
        Tabelle t = tabelle;
        if (t == null || t.geladen().plus(FRISCH).isBefore(Instant.now())) {
            try {
                t = new Tabelle(repository.findAll().stream().collect(Collectors.toMap(MandatAdresse::getAdresse, Function.identity())), Instant.now());
            } catch (RuntimeException e) {
                if (t == null) {
                    throw e;
                }
                log.warn("Adressen nicht lesbar, der letzte Stand gilt weiter: {}", e.getMessage());
            }
            tabelle = t;
        }
        return t.jeAdresse();
    }

    // ------------------------------------------------------------------ Who gets in

    /**
     * May this account work in the tenant of an address? Its own tenant and ROOT always. Roles belong to the account, not to
     * the tenant, so another tenant is open to plain customers only: whoever has any further role would have it there too.
     *
     * @param rechte of the session; it may hold more than the stored roles (groups of the identity provider, temporary roles)
     */
    public boolean darfZu(MyUserEntity konto, Collection<String> rechte, String mandat) {
        return konto != null && (mandat.equalsIgnoreCase(konto.getMandat()) || rechte.stream().map(AdressenService::rolle).anyMatch("root"::equals)
                || istKundschaft(konto.getRoles()) && istKundschaft(rechte) && nimmtKundschaftAuf(mandat));
    }

    /** Only the roles every new account gets. Takes role names as well as authorities. */
    public boolean istKundschaft(Collection<String> rollen) {
        Set<String> erlaubt = selfService.getStandardRollen().stream().map(AdressenService::rolle).collect(Collectors.toSet());
        erlaubt.add("user");
        return rollen.stream().map(AdressenService::rolle)
                .allMatch(r -> erlaubt.contains(r) || r.startsWith("property_") || r.startsWith("factor_"));
    }

    private static String rolle(String r) {
        String klein = r.strip().toLowerCase(Locale.ROOT);
        return klein.startsWith("role_") ? klein.substring(5) : klein;
    }

    // ------------------------------------------------------------------ Administration, always in the active tenant

    /** ROOT also sees the names left over from deleted tenants, nobody else could release them. */
    public List<MandatAdresse> adressen() {
        List<MandatAdresse> eigene = repository.findByMandatOrderByAdresse(verwaltetesMandat());
        return isDarfFreigeben() ? Stream.concat(eigene.stream(), repository.findByMandatOrderByAdresse(MandatAdresse.OHNE_MANDAT).stream()).toList() : eigene;
    }

    /** @param eingabe the first part ({@code studio-a}) or the whole address */
    public MandatAdresse hinzufuegen(String eingabe) {
        String mandat = verwaltetesMandat();
        String adresse = pruefeName(eingabe);
        if (repository.findByMandatOrderByAdresse(mandat).stream().filter(a -> a.getStatus() != Status.ENTFERNT).count() >= MAX_JE_MANDAT) {
            throw new IllegalArgumentException("Mehr Adressen sind nicht möglich. Entfernen Sie zuerst eine.");
        }
        MandatAdresse schon = repository.findByAdresse(adresse).orElse(null);
        if (schon != null && (schon.getStatus() != Status.ENTFERNT || !schon.getMandat().equalsIgnoreCase(mandat))) {
            throw new IllegalArgumentException("Diese Adresse ist schon vergeben.");
        }
        if (schon != null) {
            return wiederEintragen(schon);
        }
        MandatAdresse a = new MandatAdresse();
        a.setAdresse(adresse);
        a.setMandat(mandat);
        a.setPruefwert(UUID.randomUUID().toString());
        a.setErstelltVon(PlaintextSecurityHolder.getUser());
        try {
            a = repository.saveAndFlush(a);
        } catch (DataIntegrityViolationException e) { // two at the same time
            throw new IllegalArgumentException("Diese Adresse ist schon vergeben.", e);
        }
        geaendert("beansprucht", a);
        return a;
    }

    private String pruefeName(String eingabe) {
        String name = eingabe == null ? "" : eingabe.strip().toLowerCase(Locale.ROOT);
        if (name.endsWith(endung)) {
            name = name.substring(0, name.length() - endung.length());
        }
        // No dot: exactly the addresses the certificate covers. No double hyphen: names like xn--… look like other ones.
        if (!name.matches("[a-z0-9](?:[a-z0-9-]{0,38}[a-z0-9])?") || name.contains("--")) {
            throw new IllegalArgumentException("Erlaubt sind Kleinbuchstaben, Ziffern und einzelne Bindestriche, höchstens 40 Zeichen.");
        }
        if (gesperrt.contains(name)) {
            throw new IllegalArgumentException("Dieser Name ist gesperrt. Bitte wählen Sie einen anderen.");
        }
        return name + endung;
    }

    /** The name stays reserved if it was ever active: DNS still leads here, so another tenant would get the visitors at once. */
    public void entfernen(String adresse) {
        MandatAdresse a = eigene(adresse);
        transaktion.executeWithoutResult(t -> gesperrt(a).ifPresent(b -> {
            if (b.getStatus() == Status.WARTET) {
                repository.delete(b);
            } else {
                b.setStatus(Status.ENTFERNT);
                b.setHaupt(false);
            }
        }));
        geaendert("entfernt", a);
    }

    /** Gives the name of a removed address back to everybody. */
    public void freigeben(String adresse) {
        String name = adresse == null ? "" : adresse.strip();
        MandatAdresse a = adressen().stream().filter(x -> x.getAdresse().equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Diese Adresse gibt es hier nicht."));
        if (!isDarfFreigeben()) {
            throw new AccessDeniedException("Eine reservierte Adresse gibt nur ROOT frei");
        }
        transaktion.executeWithoutResult(t -> repository.delete(gesperrt(a).filter(b -> b.getStatus() == Status.ENTFERNT)
                .orElseThrow(() -> new IllegalArgumentException("Entfernen Sie die Adresse zuerst."))));
        geaendert("freigegeben", a);
    }

    @Override
    public String modul() {
        return "adressen";
    }

    /**
     * The tenant is being deleted. A name that was ever active stays reserved, without tenant and person: DNS still leads here, so the
     * next one to enter it would get the visitors. Runs before the deletion takes every row with the name of the tenant.
     */
    @Override
    public int loesche(String mandat) {
        String m = mandat.toLowerCase(Locale.ROOT);
        Integer n = transaktion.execute(t -> repository.loescheWartende(m) + repository.sperreOhneMandat(m));
        tabelle = null;
        return n;
    }

    public boolean isDarfFreigeben() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(r -> "ROLE_ROOT".equals(r.getAuthority()));
    }

    private MandatAdresse wiederEintragen(MandatAdresse a) {
        MandatAdresse neu = transaktion.execute(t -> gesperrt(a).map(b -> {
            b.setStatus(Status.STILLGELEGT); // not WARTET, or removing it once more would lose the reservation
            b.setFehlversuche(0);
            return b;
        }).orElseThrow(() -> new IllegalArgumentException("Diese Adresse gibt es hier nicht.")));
        geaendert("wieder eingetragen", neu);
        return neu;
    }

    public void alsHauptadresse(String adresse) {
        MandatAdresse a = eigene(adresse);
        if (a.getStatus() != Status.AKTIV) {
            throw new IllegalArgumentException("Nur eine aktive Adresse kann Hauptadresse sein.");
        }
        hauptadresseSetzen(a);
        geaendert("als Hauptadresse gewählt", a);
    }

    private void hauptadresseSetzen(MandatAdresse a) {
        transaktion.executeWithoutResult(t -> {
            repository.ohneHauptadresse(a.getMandat());
            gesperrt(a).filter(neu -> neu.getStatus() == Status.AKTIV).ifPresent(neu -> neu.setHaupt(true));
        });
    }

    public Status jetztPruefen(String adresse) {
        return pruefen(eigene(adresse));
    }

    /** Locked and read again: during a page request (open-in-view) the query alone returns the object loaded before, with its old status. */
    private Optional<MandatAdresse> gesperrt(MandatAdresse a) {
        Optional<MandatAdresse> b = repository.findWithLockById(a.getId());
        b.ifPresent(entityManager::refresh);
        return b;
    }

    private MandatAdresse eigene(String adresse) {
        return repository.findByAdresseAndMandat(adresse == null ? "" : adresse.strip().toLowerCase(Locale.ROOT), verwaltetesMandat())
                .orElseThrow(() -> new IllegalArgumentException("Diese Adresse gibt es hier nicht."));
    }

    /** One rule for the page and the MCP tools. */
    private String verwaltetesMandat() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!isAn() || auth == null || auth.getAuthorities().stream().noneMatch(r -> "ROLE_ADMIN".equals(r.getAuthority()) || "ROLE_ROOT".equals(r.getAuthority()))) {
            throw new AccessDeniedException("Adressen verwaltet nur ein Administrator");
        }
        String mandat = PlaintextSecurityHolder.getMandat().toLowerCase(Locale.ROOT);
        if (mandat.isBlank()) { // would match the names left over from deleted tenants
            throw new AccessDeniedException("Adressen verwaltet nur ein Administrator");
        }
        return mandat;
    }

    private void geaendert(String was, MandatAdresse a) {
        tabelle = null;
        log.info("Adresse {} {} (Mandat {}, {})", a.getAdresse(), was, a.getMandat(), Log.mail(PlaintextSecurityHolder.getUser()));
    }

    // ------------------------------------------------------------------ Check

    /** Hourly: activates waiting addresses, takes those out of service that no longer lead here, and brings them back. */
    void allePruefen() {
        if (isAn()) {
            repository.findAll().stream().filter(a -> a.getStatus() != Status.ENTFERNT).forEach(this::pruefen);
        }
    }

    private Status pruefen(MandatAdresse a) {
        Status vorher = a.getStatus(); // during a page request the object below is the same one
        boolean ok = pruefung.fuehrtHierher(a.getAdresse(), a.getPruefwert()); // outside the transaction, it may take seconds
        MandatAdresse neu = transaktion.execute(t -> gesperrt(a).map(b -> ergebnis(b, ok)).orElse(null));
        if (neu == null) { // removed meanwhile
            return Status.WARTET;
        }
        if (neu.getStatus() != vorher) {
            tabelle = null;
            log.info("Adresse {} ist jetzt {} (Mandat {})", neu.getAdresse(), neu.getStatus(), neu.getMandat());
        }
        return neu.getStatus();
    }

    private MandatAdresse ergebnis(MandatAdresse a, boolean ok) {
        if (a.getStatus() == Status.ENTFERNT) { // meanwhile, or asked for by hand
            return a;
        }
        a.setGeprueftAm(Instant.now());
        a.setFehlversuche(ok ? 0 : a.getFehlversuche() + 1);
        if (ok) {
            a.setStatus(Status.AKTIV);
            if (repository.findByMandatOrderByAdresse(a.getMandat()).stream().noneMatch(MandatAdresse::isHaupt)) {
                a.setHaupt(true);
            }
        } else if (a.getStatus() == Status.AKTIV && a.getFehlversuche() >= MAX_FEHLVERSUCHE) {
            a.setStatus(Status.STILLGELEGT);
        }
        return a;
    }

    /** What {@link AdressController} answers, also while the address still waits. */
    String pruefwert(String host) {
        MandatAdresse a = isAn() && host != null ? tabelle().get(host.toLowerCase(Locale.ROOT)) : null;
        return a == null ? null : a.getPruefwert();
    }
}
