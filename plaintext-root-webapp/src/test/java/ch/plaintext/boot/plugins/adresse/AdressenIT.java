/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.admin.loeschung.MandantLoescher;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import ch.plaintext.boot.plugins.security.service.KontosperreService;
import ch.plaintext.boot.plugins.security.persistence.UserMandateRepository;
import ch.plaintext.boot.plugins.security.model.UserMandate;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.SystemMailSender;
import ch.plaintext.apitoken.IApiTokenService;
import ch.plaintext.boot.plugins.adresse.MandatAdresse.Status;
import ch.plaintext.boot.plugins.security.impersonation.PersonenwechselProperties;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.framework.EigeneAdresse;
import ch.plaintext.settings.entity.SetupConfig;
import ch.plaintext.settings.service.SetupConfigService;
import ch.plaintext.testsupport.EmbeddedPg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ch.plaintext.boot.plugins.security.web.MyUserBackingBean;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.assertj.core.api.SoftAssertions;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import java.util.ArrayList;
import java.util.TreeSet;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Card 3280 through the real filter chain: two studios on one instance and a customer both of them know. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.docker.compose.enabled=false", "plaintext.login.art=email-code", "plaintext.baseurl=http://haupt.example",
        "plaintext.adressen.endung=-studio.example", "plaintext.adressen.gesperrt=reserviert",
        "plaintext.selfservice.public-base-url=http://haupt.example", "plaintext.selfservice.default-mandat=default",
        "plaintext.rate-limit.login.max-requests=1000", "plaintext.rate-limit.nosec-public.max-requests=1000", "server.forward-headers-strategy=framework",
        "PLAINTEXT_COOKIE_SECURE=false",
        "plaintext.cron.default-enabled=false", "plaintext.cron.default-startup=false"}) // AdressenCron would count failures of its own
@ActiveProfiles("test")
class AdressenIT {

    private static final String A = "a-studio.example";
    private static final String B = "b-studio.example";
    private static final String HAUPT = "haupt.example";
    private static final String KUNDIN = "kundin@example.com";

    /** Found by the component scan; the condition keeps it out of every other test. */
    @RestController
    @ConditionalOnProperty("plaintext.adressen.endung")
    static class MandatProbe {
        @Autowired
        PlaintextSecurity security;

        @GetMapping("/nosec/probe-mandat")
        String mandat() {
            return security.getMandat() + " " + security.getAllowedMandate();
        }

        /** Karte 3442: what the page of a module does. */
        @GetMapping("/nosec/probe-wechsel")
        String wechsel(@RequestParam(required = false) Long id) {
            if (id == null) {
                security.stopImpersonation();
            } else {
                security.startImpersonation(id);
            }
            return security.getUser() + " " + security.getMandat() + " " + security.isImpersonating();
        }

        @Autowired
        MyUserRepository konten;
        @Autowired
        UserMandateRepository zusatzMandate;
        @Autowired
        KontosperreService sperre;
        @Autowired
        TransactionTemplate tx;

        /** The ways an account comes into being: administration, import, registration and OIDC (name first), move, additional tenant. */
        @GetMapping("/nosec/probe-konto")
        String konto(@RequestParam String weg, @RequestParam String name, @RequestParam String mandat) {
            MyUserEntity u = new MyUserEntity();
            u.setUsername(name);
            u.setMandat(mandat);
            try {
                switch (weg) {
                    case "verwaltung" -> konten.save(u);
                    case "import" -> konten.saveAll(List.of(u));
                    case "registrierung" -> tx.executeWithoutResult(t -> {
                        MyUserEntity neu = konten.neuesKonto(name);
                        neu.setMandat(mandat);
                        konten.save(neu);
                    });
                    case "umzug" -> {
                        MyUserEntity da = konten.findByUsername(name);
                        da.setMandat(mandat);
                        konten.save(da);
                    }
                    case "zusatz" -> {
                        UserMandate z = new UserMandate();
                        z.setUsername(name);
                        z.setMandat(mandat);
                        zusatzMandate.save(z);
                    }
                    default -> throw new IllegalArgumentException(weg);
                }
                return "angelegt";
            } catch (RuntimeException e) {
                return NestedExceptionUtils.getMostSpecificCause(e) instanceof AccessDeniedException ? "abgelehnt" : e.toString();
            }
        }

        @Autowired
        ObjectProvider<MyUserBackingBean> verwaltung;

        /** The user administration itself: first the dialog, then in a request of its own what the form can send, offered or not. */
        @GetMapping("/nosec/probe-verwaltung")
        String verwaltung(@RequestParam String was, @RequestParam String name, @RequestParam String mandat) {
            MyUserEntity da = konten.findByUsername(name);
            FacesContext faces = mock(FacesContext.class);
            ExternalContext anfrage = mock(ExternalContext.class);
            when(faces.getExternalContext()).thenReturn(anfrage);
            when(anfrage.getRequestParameterMap()).thenReturn(da == null ? Map.of() : Map.of(ZeilenSchluessel.PARAM, name));
            List<String> meldungen = new ArrayList<>();
            doAnswer(x -> meldungen.add(x.<FacesMessage>getArgument(1).getSummary() + " " + x.<FacesMessage>getArgument(1).getDetail()))
                    .when(faces).addMessage(any(), any());
            try (MockedStatic<FacesContext> jsf = mockStatic(FacesContext.class)) {
                jsf.when(FacesContext::getCurrentInstance).thenReturn(faces);
                MyUserBackingBean bean = verwaltung.getObject();
                switch (was) {
                    case "dialog" -> {
                        bean.setSelected(null);
                        bean.init();
                        if (da == null) {
                            bean.newUser();
                        } else {
                            bean.edit(da);
                        }
                    }
                    case "entsperren" -> {
                        bean.init();
                        bean.entsperrenBySchluessel();
                    }
                    default -> {
                        if (bean.getSelected() == null) {
                            return "kein Dialog";
                        }
                        bean.getSelected().setUsername(name);
                        bean.getSelected().setPassword(da == null ? "ein-passwort" : "");
                        switch (was) {
                            case "konto" -> bean.getSelected().setMandat(mandat);
                            case "rolle" -> bean.setSelectedRolesList(new ArrayList<>(List.of("user", "terminbuchung", "PROPERTY_MANDAT_" + mandat)));
                            case "zusatz" -> bean.setSelectedZusatzMandate(new ArrayList<>(List.of(mandat)));
                            default -> throw new IllegalArgumentException(was);
                        }
                        bean.save();
                    }
                }
            }
            return meldungen.toString();
        }

        @GetMapping("/nosec/probe-entsperren")
        String entsperren(@RequestParam long id) {
            return sperre.setze(id, false).name();
        }

        @GetMapping("/nosec/probe-erfunden")
        String erfunden(@RequestParam String mandat) {
            return String.valueOf(security.isErfundenesMandat(mandat));
        }

        @GetMapping("/nosec/probe-ziele")
        String ziele() {
            return security.getWechselziele().stream().map(z -> z.name() + z.roles()).toList().toString();
        }
    }

    @DynamicPropertySource
    static void datenbank(DynamicPropertyRegistry registry) {
        EmbeddedPg.registrieren(registry, "adressenit");
    }

    @LocalServerPort
    int port;
    @Autowired
    AdressenService service;
    @Autowired
    MandatAdresseRepository repository;
    @Autowired
    SetupConfigService setup;
    @Autowired
    MyUserRepository users;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    EigeneAdresse eigeneAdresse;
    @Autowired
    IApiTokenService tokens;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EntityManagerFactory emf;
    @Autowired
    MandantLoescher loescher;
    @Autowired
    PersonenwechselProperties wechselliste;
    @MockitoBean
    AdressPruefung pruefung;
    @MockitoBean
    SystemMailSender sender;

    private final BlockingQueue<String> post = new LinkedBlockingQueue<>();

    @BeforeEach
    void zweiStudios() {
        jdbc.update("DELETE FROM EMAIL_ANMELDUNG");
        jdbc.update("DELETE FROM mandat_adresse");
        jdbc.update("DELETE FROM user_mandate WHERE username LIKE '%@example.com'");
        users.deleteAll(users.findAll().stream().filter(u -> u.getUsername().endsWith("@example.com")).toList());
        for (String mandat : List.of("default", "studio-a", "studio-b")) {
            SetupConfig c = setup.getOrCreate(mandat);
            c.setSelfRegistrationEnabled(true);
            c.setEmailLoginEnabled(true); // Karte 3388: the one switch «E-Mail-Adresse»
            c.setSystemMailAccountId(1L);
            setup.save(c);
        }
        when(sender.sendSystemMail(anyLong(), anyString(), anyString(), anyString(), anyBoolean())).thenAnswer(a -> post.add(a.getArgument(3)));
        adresse(A, "studio-a", Status.AKTIV);
        adresse(B, "studio-b", Status.AKTIV);
    }

    @AfterEach
    void abmelden() {
        wechselliste.setMandat("");
        wechselliste.setKonten(Map.of());
        jdbc.update("DELETE FROM user_mandate WHERE username LIKE '%.invalid'");
        users.deleteAll(users.findAll().stream().filter(u -> u.getUsername().endsWith(".invalid")).toList());
        SecurityContextHolder.clearContext();
    }

    private void adresse(String adresse, String mandat, Status status) {
        MandatAdresse a = new MandatAdresse();
        a.setAdresse(adresse);
        a.setMandat(mandat);
        a.setStatus(status);
        a.setHaupt(status == Status.AKTIV);
        a.setPruefwert("wert-" + adresse);
        repository.save(a);
        ReflectionTestUtils.setField(service, "tabelle", null);
    }

    private void konto(String email, String mandat, String... rollen) {
        MyUserEntity u = new MyUserEntity();
        u.setUsername(email);
        u.setPassword(passwordEncoder.encode("ein-passwort"));
        u.addRole("user");
        List.of(rollen).forEach(u::addRole);
        u.addRole("PROPERTY_MANDAT_" + mandat);
        users.save(u);
    }

    /** One browser under one address; the host arrives as the proxy passes it on. */
    private final class Browser {
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        private String host;
        private String csrf;

        Browser(String host) {
            this.host = host;
        }

        HttpResponse<String> get(String pfad) {
            return senden(anfrage(pfad).GET());
        }

        HttpResponse<String> post(String pfad, Map<String, String> felder) {
            String koerper = felder.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                    .collect(Collectors.joining("&")) + "&_csrf=" + csrf;
            return senden(anfrage(pfad).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(koerper)));
        }

        private HttpRequest.Builder anfrage(String pfad) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pfad)).header("Accept-Language", "de");
            return host == null ? b : b.header("X-Forwarded-Host", host);
        }

        /** @return the mail with the code, {@code null} if none was sent */
        String anfordern(String email) throws InterruptedException {
            get("/anmelden");
            assertThat(post("/anmelden", Map.of("email", email)).statusCode()).isEqualTo(303);
            get("/anmelden/code");
            return post.poll(2, TimeUnit.SECONDS);
        }

        String mitCode(String email) throws InterruptedException {
            String mail = anfordern(email);
            assertThat(mail).as("Mail an " + email).isNotNull();
            Matcher m = Pattern.compile("([0-9]{3} [0-9]{3})</p>").matcher(mail);
            assertThat(m.find()).isTrue();
            post("/anmelden/code", Map.of("code", m.group(1)));
            return mail;
        }

        void mitPasswort(String email) {
            get("/anmelden/passwort");
            post("/login", Map.of("username", email, "password", "ein-passwort"));
        }

        boolean angemeldet() {
            return get("/myuser.html").statusCode() == 200;
        }

        String mandat() {
            return get("/nosec/probe-mandat").body();
        }

        private HttpResponse<String> senden(HttpRequest.Builder b) {
            try {
                HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                Matcher m = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(r.body());
                csrf = m.find() ? m.group(1) : csrf;
                return r;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Test
    void eineKundinInZweiStudios_jedesMalImMandatDerAdresse() throws Exception {
        Browser a = new Browser(A);
        assertThat(a.mandat()).as("schon vor der Anmeldung").isEqualTo("studio-a [studio-a]");
        assertThat(a.mitCode(KUNDIN)).contains("https://" + A + "/anmelden/link?token=").doesNotContain(HAUPT, B);
        assertThat(a.angemeldet()).isTrue();
        assertThat(a.mandat()).isEqualTo("studio-a [studio-a]");
        assertThat(users.findByUsername(KUNDIN).getMandat()).isEqualTo("studio-a");

        Browser b = new Browser(B);
        assertThat(b.mitCode(KUNDIN)).contains("https://" + B + "/anmelden/link?token=").doesNotContain(HAUPT, A);
        assertThat(b.angemeldet()).isTrue();
        assertThat(b.mandat()).isEqualTo("studio-b [studio-b]");

        assertThat(a.mandat()).as("die andere Sitzung bleibt, wo sie ist").isEqualTo("studio-a [studio-a]");
        assertThat(users.findByUsername(KUNDIN).getMandat()).as("nichts gespeichert").isEqualTo("studio-a");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_mandate WHERE username = ?", Integer.class, KUNDIN)).isZero();
    }

    @Test
    void neuesKontoUeberRegister_landetImMandatDerAdresse() throws Exception {
        Browser a = new Browser(A);
        assertThat(a.get("/register").statusCode()).isEqualTo(200);
        assertThat(a.post("/register", Map.of("email", "register-neu@example.com")).statusCode()).isEqualTo(200);
        String mail = post.poll(2, TimeUnit.SECONDS);
        assertThat(mail).as("Verifikationsmail").isNotNull();
        assertThat(mail).contains("https://" + A + "/register/verify?token=").doesNotContain(HAUPT, B);
        Matcher m = Pattern.compile("/register/verify\\?token=([A-Za-z0-9._~-]+)").matcher(mail);
        assertThat(m.find()).isTrue();
        String token = m.group(1);
        assertThat(a.get("/register/verify?token=" + token).statusCode()).isEqualTo(200);
        a.post("/register/verify", Map.of("token", token, "password", "ein-passwort"));
        assertThat(a.angemeldet()).as("nach der Registrierung direkt angemeldet").isTrue();
        MyUserEntity u = users.findByUsername("register-neu@example.com");
        assertThat(u.getMandat()).isEqualTo("studio-a");
        assertThat(u.getRoles()).contains("PROPERTY_MANDAT_studio-a");
        assertThat(a.mandat()).isEqualTo("studio-a [studio-a]");
    }

    @Test
    void personalVonA_kommtBeiBNichtHinein_auchNichtMitPasswort() throws Exception {
        konto("personal@example.com", "studio-a", "studio");
        Browser a = new Browser(A);
        a.mitPasswort("personal@example.com");
        assertThat(a.angemeldet()).isTrue();

        Browser b = new Browser(B);
        assertThat(b.anfordern("personal@example.com")).as("keine Mail").isNull();
        b.mitPasswort("personal@example.com");
        HttpResponse<String> r = b.get("/myuser.html");
        assertThat(r.statusCode()).isEqualTo(302);
        assertThat(r.headers().firstValue("Location").orElse("")).endsWith("/login.html?error=adresse");
        assertThat(b.get("/anmelden?fremd=1").body()).contains("Dieses Konto gehört nicht zu dieser Adresse");
        assertThat(b.angemeldet()).isFalse();
        assertThat(b.mandat()).isEqualTo("studio-b [studio-b]");
    }

    @Test
    void werZumPersonalWird_verliertDenZugangZumAnderenStudio() throws Exception {
        konto(KUNDIN, "studio-a");
        new Browser(B).mitCode(KUNDIN);
        MyUserEntity u = users.findByUsername(KUNDIN);
        u.addRole("studio");
        users.save(u);
        assertThat(new Browser(B).anfordern(KUNDIN)).isNull();
        assertThat(new Browser(A).anfordern(KUNDIN)).isNotNull();
    }

    /** Karte 3388: self-registration counts for the whole application, so it is off in every row here. */
    @Test
    void ohneSelbstregistrierung_nurDieEigenenKonten() throws Exception {
        konto(KUNDIN, "studio-a");
        registrierungAus();
        assertThat(new Browser(B).anfordern(KUNDIN)).isNull();
    }

    // ------------------------------------------------------------------ Karte 3442: acting as invented people

    private long person(String name, String mandat, boolean gesperrt, String... rollen) {
        konto(name, mandat, rollen);
        long id = users.findByUsername(name).getId();
        jdbc.update("UPDATE my_user_entity SET gesperrt = ? WHERE id = ?", gesperrt, id);
        return id;
    }

    /** The account that runs the business, listed for customers and staff, and signed in at the given address. */
    private Browser gelistet(String host, String email, String mandat, String... rollen) {
        konto(email, mandat, rollen);
        wechselliste.setMandat("erfunden");
        wechselliste.setKonten(Map.of(users.findByUsername(email).getId(), List.of("terminstudio", "terminbuchung")));
        Browser b = new Browser(host);
        b.mitPasswort(email);
        assertThat(b.angemeldet()).isTrue();
        return b;
    }

    private int wechsel(long ziel) {
        return jdbc.queryForObject("SELECT count(*) FROM impersonation_audit WHERE target_user_id = ?", Integer.class, ziel);
    }

    @Test
    void werAufDerListeSteht_wechseltNurInErfundenePersonen() {
        long kundin = person("mia@x.invalid", "erfunden", true, "terminbuchung");
        long studio = person("sam@x.invalid", "erfunden", true, "terminstudio");
        Map<String, Long> nie = Map.of(
                "ADMIN", person("admin@x.invalid", "erfunden", true, "admin"),
                "ROOT", person("root@x.invalid", "erfunden", true, "root", "terminbuchung"),
                "Betreiberrolle", person("betreiber@x.invalid", "erfunden", true, "terminbuchung", "herdr"),
                "nicht freigegebene Rolle", person("lager@x.invalid", "erfunden", true, "lager"),
                "offenes Konto", person("offen@x.invalid", "erfunden", false, "terminbuchung"),
                "echtes Mandat", person("echt@x.invalid", "default", true, "terminbuchung"),
                "zweites Mandat unter den Rollen", person("doppelt@x.invalid", "erfunden", true, "terminbuchung", "PROPERTY_MANDAT_default"),
                "zustellbare Adresse", person("kundin@example.com", "erfunden", true, "terminbuchung"));
        long zusatz = person("zusatz@x.invalid", "erfunden", true, "terminbuchung");
        jdbc.update("INSERT INTO user_mandate (username, mandat, active) VALUES ('zusatz@x.invalid', 'default', false)");

        Browser b = gelistet(HAUPT, "leitung@example.com", "default", "admin", "terminstudio");
        assertThat(b.get("/nosec/probe-ziele").body()).isEqualTo("[mia@x.invalid[terminbuchung], sam@x.invalid[terminstudio]]");
        nie.forEach((grund, id) -> {
            assertThat(b.get("/nosec/probe-wechsel?id=" + id).body()).as(grund).isEqualTo("leitung@example.com default false");
            assertThat(wechsel(id)).as(grund).isZero();
        });
        assertThat(b.get("/nosec/probe-wechsel?id=" + zusatz).body()).endsWith("false");

        assertThat(b.get("/nosec/probe-wechsel?id=" + kundin).body()).isEqualTo("mia@x.invalid erfunden true");
        assertThat(b.mandat()).as("auch bei der nächsten Anfrage").isEqualTo("erfunden [erfunden]");
        assertThat(b.get("/useradmin.html").statusCode()).as("die eigenen Rechte ruhen").isNotEqualTo(200);
        assertThat(b.get("/nosec/probe-ziele").body()).as("kein Wechsel aus einem Wechsel").isEqualTo("[]");
        assertThat(b.get("/nosec/probe-wechsel?id=" + studio).body()).isEqualTo("mia@x.invalid erfunden true");
        assertThat(b.get("/nosec/probe-wechsel").body()).isEqualTo("leitung@example.com default false");
        assertThat(b.get("/nosec/probe-wechsel?id=" + studio).body()).isEqualTo("sam@x.invalid erfunden true");
        assertThat(wechsel(kundin) + wechsel(studio)).isEqualTo(2);

        // locking the real account ends a running switch at once
        jdbc.update("UPDATE my_user_entity SET gesperrt = true WHERE username = 'leitung@example.com'");
        assertThat(b.angemeldet()).isFalse();
    }

    @Test
    void ohneEintragInDerListe_wechseltNiemand() {
        long kundin = person("mia@x.invalid", "erfunden", true, "terminbuchung");
        gelistet(HAUPT, "leitung@example.com", "default", "admin");
        konto("andere@example.com", "default", "admin", "terminstudio");
        Browser b = new Browser(HAUPT);
        b.mitPasswort("andere@example.com");
        assertThat(b.get("/nosec/probe-ziele").body()).isEqualTo("[]");
        assertThat(b.get("/nosec/probe-wechsel?id=" + kundin).body()).isEqualTo("andere@example.com default false");
        assertThat(new Browser(HAUPT).get("/nosec/probe-wechsel?id=" + kundin).body()).endsWith("false");
        assertThat(wechsel(kundin)).isZero();
    }

    /** At the address of a studio the invented customer would book with that studio. */
    @Test
    void anDerAdresseEinesStudios_keinWechsel_auchNichtFuerRoot() {
        long kundin = person("mia@x.invalid", "erfunden", true, "terminbuchung");
        Browser b = gelistet(A, "leitung@example.com", "studio-a", "admin");
        assertThat(b.get("/nosec/probe-ziele").body()).isEqualTo("[]");
        assertThat(b.get("/nosec/probe-wechsel?id=" + kundin).body()).isEqualTo("leitung@example.com studio-a false");

        Browser root = gelistet(A, "wurzel@example.com", "studio-a", "root");
        assertThat(root.get("/nosec/probe-wechsel?id=" + kundin).body()).isEqualTo("wurzel@example.com studio-a false");

        Browser haupt = gelistet(HAUPT, "zweite@example.com", "default", "admin");
        adresse("erfunden-studio.example", "erfunden", Status.AKTIV);
        assertThat(haupt.get("/nosec/probe-wechsel?id=" + kundin).body()).as("das erfundene Mandat hat eine Adresse").endsWith("false");
        assertThat(wechsel(kundin)).isZero();
    }

    @Test
    void rootMitAdminInDerListe_auchDieErfundeneAdminPerson_nieRoot() {
        long admin = person("admin@x.invalid", "erfunden", true, "admin");
        person("root@x.invalid", "erfunden", true, "root");
        Browser b = gelistet(HAUPT, "wurzel@example.com", "default", "root");
        assertThat(b.get("/nosec/probe-ziele").body()).isEqualTo("[]");
        wechselliste.setKonten(Map.of(users.findByUsername("wurzel@example.com").getId(), List.of("admin", "root")));
        assertThat(b.get("/nosec/probe-ziele").body()).isEqualTo("[admin@x.invalid[admin]]");
        assertThat(b.get("/nosec/probe-wechsel?id=" + admin).body()).isEqualTo("admin@x.invalid erfunden true");
        assertThat(b.mandat()).isEqualTo("erfunden [erfunden]");
    }

    @Test
    void erfundenePerson_meldetSichNieSelbstAn() throws Exception {
        person("mia@x.invalid", "erfunden", true, "terminbuchung");
        Browser b = new Browser(HAUPT);
        b.mitPasswort("mia@x.invalid");
        assertThat(b.angemeldet()).isFalse();
        assertThat(new Browser(HAUPT).anfordern("mia@x.invalid")).as("keine Mail").isNull();
    }

    private static final List<String> WEGE = List.of("verwaltung", "import", "registrierung", "umzug", "zusatz");

    /** Whether a tenant is invented depends on the tenant asked for, not on who asks: also without sign-in. */
    @Test
    void erfundenesMandat_gefragtNachDemMandatDerDaten_ohneEinstellungNie() {
        Browser ohneAnmeldung = new Browser(HAUPT);
        assertThat(ohneAnmeldung.get("/nosec/probe-erfunden?mandat=erfunden").body()).isEqualTo("false");
        assertThat(ohneAnmeldung.get("/nosec/probe-erfunden?mandat=").body()).as("leere Einstellung").isEqualTo("false");
        wechselliste.setMandat("erfunden");
        assertThat(ohneAnmeldung.get("/nosec/probe-erfunden?mandat=Erfunden").body()).isEqualTo("true");
        assertThat(ohneAnmeldung.get("/nosec/probe-erfunden?mandat=default").body()).isEqualTo("false");
        assertThat(ohneAnmeldung.get("/nosec/probe-erfunden?mandat=").body()).isEqualTo("false");
    }

    @Test
    void imErfundenenMandat_entstehtKeinKonto_aufKeinemWeg() {
        long admin = person("admin@x.invalid", "erfunden", true, "admin");
        long zweitesRoot = person("zweite@example.com", "default", false, "root");
        Browser leitung = gelistet(HAUPT, "wurzel@example.com", "default", "root");
        wechselliste.setKonten(Map.of(users.findByUsername("wurzel@example.com").getId(), List.of("admin")));
        konto("umzug@example.com", "default");

        keinKonto("ohne Anmeldung", new Browser(HAUPT));
        assertThat(leitung.get("/nosec/probe-wechsel?id=" + admin).body()).isEqualTo("admin@x.invalid erfunden true");
        keinKonto("als erfundene Person", leitung);
        assertThat(leitung.get("/nosec/probe-entsperren?id=" + admin).body()).isEqualTo("NUR_ROOT");
        leitung.get("/nosec/probe-wechsel");
        assertThat(leitung.get("/nosec/probe-wechsel?id=" + zweitesRoot).body()).isEqualTo("zweite@example.com default true");
        keinKonto("als anderes ROOT im Wechsel", leitung);
        assertThat(leitung.get("/nosec/probe-entsperren?id=" + admin).body()).isEqualTo("NUR_ROOT");
        assertThat(gesperrt("admin@x.invalid")).isTrue();

        assertThat(leitung.get("/nosec/probe-konto?weg=verwaltung&name=frei@example.com&mandat=default").body())
                .as("andere Mandate wie bisher").isEqualTo("angelegt");
        assertThat(gesperrt("frei@example.com")).isFalse();
    }

    /** The other direction: whoever acts as the invented administrator reaches no account outside the tenant and lets none out. */
    @Test
    void erfundeneAdminPerson_wirktNichtUeberDasMandatHinaus() {
        long admin = person("admin@x.invalid", "erfunden", true, "admin");
        person("mia@x.invalid", "erfunden", true, "terminbuchung");
        long fremd = person("fremd@example.com", "default", true, "terminbuchung");
        Browser b = gelistet(HAUPT, "wurzel@example.com", "default", "root");
        wechselliste.setKonten(Map.of(users.findByUsername("wurzel@example.com").getId(), List.of("admin")));
        List<String> versuche = List.of("konto&name=neu@example.com", "konto&name=neu@x.invalid", "konto&name=mia@x.invalid",
                "konto&name=fremd@example.com", "rolle&name=mia@x.invalid", "zusatz&name=mia@x.invalid", "zusatz&name=admin@x.invalid",
                "entsperren&name=mia@x.invalid", "entsperren&name=admin@x.invalid", "entsperren&name=fremd@example.com");

        assertThat(b.get("/nosec/probe-wechsel?id=" + admin).body()).isEqualTo("admin@x.invalid erfunden true");
        SoftAssertions.assertSoftly(je -> {
            for (String versuch : versuche) {
                String vorher = kontenstand();
                String antwort = verwaltung(b, versuch);
                je.assertThat(kontenstand()).as("Verwaltung " + versuch + ": " + antwort).isEqualTo(vorher);
            }
            // past the administration, as any other code could
            for (String weg : WEGE) {
                String name = "umzug".equals(weg) ? "mia@x.invalid" : "neu-" + weg + "@x.invalid";
                String vorher = kontenstand();
                je.assertThat(b.get("/nosec/probe-konto?weg=" + weg + "&name=" + name + "&mandat=default").body()).as(weg).isEqualTo("abgelehnt");
                je.assertThat(kontenstand()).as(weg).isEqualTo(vorher);
            }
            je.assertThat(b.get("/nosec/probe-entsperren?id=" + fremd).body()).as("fremdes Konto").isEqualTo("NUR_ROOT");
        });

        // the same requests by the real ROOT take effect, so the attempts above did arrive
        assertThat(b.get("/nosec/probe-wechsel").body()).isEqualTo("wurzel@example.com default false");
        for (String versuch : List.of("konto&name=neu@example.com", "zusatz&name=mia@x.invalid", "konto&name=mia@x.invalid",
                "entsperren&name=mia@x.invalid", "entsperren&name=fremd@example.com")) {
            String stand = kontenstand();
            String antwort = verwaltung(b, versuch);
            assertThat(kontenstand()).as(versuch + ": " + antwort).isNotEqualTo(stand);
        }
        assertThat(users.findByUsername("mia@x.invalid").getMandat()).isEqualTo("default");
        assertThat(gesperrt("mia@x.invalid")).isFalse();
    }

    private String verwaltung(Browser b, String versuch) {
        if (!versuch.startsWith("entsperren")) {
            b.get("/nosec/probe-verwaltung?mandat=default&was=dialog&name=" + versuch.split("name=")[1]);
        }
        return b.get("/nosec/probe-verwaltung?mandat=default&was=" + versuch).body();
    }

    private String kontenstand() {
        return users.findAll().stream().map(u -> u.getUsername() + new TreeSet<>(u.getRoles()).toString().toLowerCase(Locale.ROOT) + gesperrt(u.getUsername())).sorted().toList()
                + jdbc.queryForList("SELECT username, mandat, active FROM user_mandate ORDER BY 1, 2").toString();
    }

    private void keinKonto(String wer, Browser b) {
        for (String weg : WEGE) {
            for (String endung : List.of("example.com", "x.invalid")) {
                String name = "umzug".equals(weg) ? "umzug@example.com" : "neu-" + weg + "@" + endung;
                assertThat(b.get("/nosec/probe-konto?weg=" + weg + "&name=" + name + "&mandat=erfunden").body())
                        .as(wer + ", " + weg + ", " + endung).isEqualTo("abgelehnt");
            }
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM my_user_entity WHERE username LIKE 'neu-%'", Integer.class)).as(wer).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_mandate WHERE mandat = 'erfunden'", Integer.class)).as(wer).isZero();
        assertThat(users.findByUsername("umzug@example.com").getMandat()).as(wer).isEqualTo("default");
    }

    private boolean gesperrt(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT gesperrt FROM my_user_entity WHERE username = ?", Boolean.class, name));
    }

    @Test
    void echtesRoot_legtErfundenePersonenAn_sofortGesperrt() {
        Browser root = gelistet(HAUPT, "wurzel@example.com", "default", "root");
        for (String weg : List.of("verwaltung", "import", "registrierung")) {
            String name = weg + "@x.invalid";
            assertThat(root.get("/nosec/probe-konto?weg=" + weg + "&name=" + name + "&mandat=erfunden").body()).as(weg).isEqualTo("angelegt");
            assertThat(gesperrt(name)).as(weg).isTrue();
            assertThat(root.get("/nosec/probe-konto?weg=" + weg + "&name=" + weg + "@example.com&mandat=erfunden").body())
                    .as(weg + " mit zustellbarer Adresse").isEqualTo("abgelehnt");
        }
        long id = users.findByUsername("import@x.invalid").getId();
        assertThat(root.get("/nosec/probe-entsperren?id=" + id).body()).isEqualTo("GEAENDERT");
    }

    /** The real pages: self-registration into the invented tenant ends without an account. */
    @Test
    void selbstregistrierungInsErfundeneMandat_ohneKonto() throws Exception {
        wechselliste.setMandat("default");
        registrieren("neu-seite@example.com");
        assertThat(users.findByUsername("neu-seite@example.com")).isNull();
        wechselliste.setMandat("anderes");
        registrieren("neu-seite@example.com");
        assertThat(users.findByUsername("neu-seite@example.com")).as("in einem normalen Mandat wie bisher").isNotNull();
    }

    private void registrieren(String email) throws Exception {
        Browser b = new Browser(HAUPT);
        b.get("/register");
        b.post("/register", Map.of("email", email));
        Matcher m = Pattern.compile("/register/verify\\?token=([A-Za-z0-9._~-]+)").matcher(String.valueOf(post.poll(2, TimeUnit.SECONDS)));
        assertThat(m.find()).as("Verifikationsmail").isTrue();
        b.get("/register/verify?token=" + m.group(1));
        b.post("/register/verify", Map.of("token", m.group(1), "password", "ein-passwort"));
    }

    private void registrierungAus() {
        setup.speichereAppweit("default", c -> c.setSelfRegistrationEnabled(false));
    }

    @Test
    void unbekannteWartendeUndStillgelegteAdresse_zeigenNichts() {
        adresse("neu-studio.example", "studio-a", Status.WARTET);
        adresse("alt-studio.example", "studio-a", Status.STILLGELEGT);
        for (String host : List.of("gibtsnicht-studio.example", "neu-studio.example", "alt-studio.example", "boese.example")) {
            Browser x = new Browser(host);
            HttpResponse<String> r = x.get("/anmelden");
            assertThat(r.statusCode()).as(host).isEqualTo(404);
            assertThat(r.body()).contains("Diese Adresse gibt es nicht").doesNotContain("studio-a");
        }
        assertThat(new Browser("neu-studio.example").get(AdressPruefung.PFAD).body()).isEqualTo("wert-neu-studio.example");
        assertThat(new Browser("boese.example").get(AdressPruefung.PFAD).statusCode()).isEqualTo(404);
        assertThat(new Browser(HAUPT).get("/anmelden").statusCode()).isEqualTo(200);
        assertThat(new Browser(null).get("/anmelden").statusCode()).as("Prüfungen über localhost").isEqualTo(200);
    }

    @Test
    void sitzungUnterFremderAdresse_endet() throws Exception {
        Browser a = new Browser(A);
        a.mitCode(KUNDIN);
        assertThat(a.angemeldet()).isTrue();
        a.host = B;
        assertThat(a.angemeldet()).isFalse();
        a.host = A;
        assertThat(a.angemeldet()).isFalse();
    }

    @Test
    void hauptAdresse_personalWieBisher_kundschaftImMandatDerSeite() {
        konto("personal@example.com", "studio-a", "studio");
        konto(KUNDIN, "studio-a");
        konto("ohneadresse@example.com", "studio-c");
        for (Map.Entry<String, String> e : Map.of("personal@example.com", "studio-a", KUNDIN, "default", "ohneadresse@example.com", "studio-c").entrySet()) {
            Browser h = new Browser(HAUPT);
            h.mitPasswort(e.getKey());
            assertThat(h.angemeldet()).as(e.getKey()).isTrue();
            assertThat(h.mandat()).as(e.getKey()).startsWith(e.getValue() + " ");
        }
    }

    @Test
    void seite_zeigtDemAdminNurDieEigenenAdressen_undDerKundinNichts() {
        konto("chefin@example.com", "studio-a", "admin");
        konto(KUNDIN, "studio-a");
        Browser a = new Browser(A);
        a.mitPasswort("chefin@example.com");
        HttpResponse<String> r = a.get("/mandat-adressen.html");
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains(A, "-studio.example", "Hauptadresse", "Aktiv").doesNotContain(B);
        Browser k = new Browser(A);
        k.mitPasswort(KUNDIN);
        assertThat(k.angemeldet()).isTrue();
        assertThat(k.get("/mandat-adressen.html").body()).doesNotContain("Hauptadresse");
    }

    private void alsAdmin(String mandat) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("admin", "",
                "ROLE_USER", "ROLE_ADMIN", "PROPERTY_MANDAT_" + mandat));
    }

    @Test
    void verwaltung_nurFreieNamenMitDerEndungUndNurImEigenenMandat() {
        alsAdmin("STUDIO-A");
        for (String name : List.of("", "a.b", "-a", "a-", "a--b", "ü", "www", "Reserviert", "a", A, "boese.example", "x".repeat(41))) {
            assertThatThrownBy(() -> service.hinzufuegen(name)).as(name).isInstanceOf(IllegalArgumentException.class);
        }
        MandatAdresse neu = service.hinzufuegen(" Zweite ");
        assertThat(neu.getAdresse()).isEqualTo("zweite-studio.example");
        assertThat(neu.getMandat()).isEqualTo("studio-a");
        assertThat(service.adressen()).extracting(MandatAdresse::getAdresse).containsExactly(A, "zweite-studio.example");
        assertThatThrownBy(() -> service.entfernen(B)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.alsHauptadresse(B)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.alsHauptadresse("zweite-studio.example")).as("wartet noch").isInstanceOf(IllegalArgumentException.class);

        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("kundin", "", "ROLE_USER", "PROPERTY_MANDAT_STUDIO-A"));
        assertThatThrownBy(() -> service.adressen()).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void pruefung_schaltetEin_undLegtErstNachEinemTagStill() {
        alsAdmin("STUDIO-A");
        service.hinzufuegen("zweite");
        String zweite = "zweite-studio.example";
        assertThat(service.jetztPruefen(zweite)).isEqualTo(Status.WARTET);
        when(pruefung.fuehrtHierher(eq(zweite), anyString())).thenReturn(true);
        assertThat(service.jetztPruefen(zweite)).isEqualTo(Status.AKTIV);
        assertThat(eigeneAdresse.basis("x")).as("Hauptadresse bleibt die erste").isEqualTo("https://" + A);
        service.alsHauptadresse(zweite);
        assertThat(eigeneAdresse.basis("x")).isEqualTo("https://" + zweite);

        when(pruefung.fuehrtHierher(eq(zweite), anyString())).thenReturn(false);
        for (int i = 1; i < AdressenService.MAX_FEHLVERSUCHE; i++) {
            service.allePruefen();
        }
        assertThat(service.ort(zweite).mandat()).isEqualTo("studio-a");
        service.allePruefen();
        assertThat(service.ort(zweite)).isEqualTo(AdressenService.Ort.UNBEKANNT);
        service.entfernen(service.hinzufuegen("dritte").getAdresse());
        assertThat(service.adressen()).as("nie aktiv, ganz weg").extracting(MandatAdresse::getAdresse).containsExactly(A, zweite);
    }

    @Test
    void einmalAktiveAdresse_bleibtFuerIhrMandatReserviert_bisRootSieFreigibt() {
        when(pruefung.fuehrtHierher(anyString(), anyString())).thenReturn(true); // DNS still leads here
        alsAdmin("STUDIO-A");
        service.entfernen(A);
        service.allePruefen();
        assertThat(service.jetztPruefen(A)).isEqualTo(Status.ENTFERNT);
        assertThat(service.ort(A)).isEqualTo(AdressenService.Ort.UNBEKANNT);
        assertThatThrownBy(() -> service.freigeben(A)).isInstanceOf(AccessDeniedException.class);

        alsAdmin("STUDIO-B");
        assertThatThrownBy(() -> service.hinzufuegen(A)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.freigeben(A)).isInstanceOf(IllegalArgumentException.class);

        alsAdmin("STUDIO-A");
        service.hinzufuegen(A);
        service.entfernen(A);
        assertThat(service.adressen()).as("erneut entfernt, weiter reserviert").extracting(MandatAdresse::getStatus).containsExactly(Status.ENTFERNT);
        service.hinzufuegen(A);
        assertThat(service.jetztPruefen(A)).isEqualTo(Status.AKTIV);
        assertThat(service.ort(A).mandat()).isEqualTo("studio-a");

        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("root", "", "ROLE_ROOT", "PROPERTY_MANDAT_STUDIO-A"));
        assertThatThrownBy(() -> service.freigeben(A)).as("noch aktiv").isInstanceOf(IllegalArgumentException.class);
        service.entfernen(A);
        service.freigeben(A);
        alsAdmin("STUDIO-B");
        assertThat(service.hinzufuegen(A).getMandat()).isEqualTo("studio-b");
    }

    @Test
    void geloeschtesMandat_gibtSeineAdresseNichtFrei_nurRoot() {
        adresse("wartet-studio.example", "studio-a", Status.WARTET);
        adresse("still-studio.example", "studio-a", Status.STILLGELEGT);
        jdbc.update("UPDATE mandat_adresse SET erstellt_von = 'inhaberin@example.com'");
        when(pruefung.fuehrtHierher(anyString(), anyString())).thenReturn(true); // DNS still leads here

        loescher.loesche("STUDIO-A", List.of());

        assertThat(jdbc.queryForList("SELECT adresse || '|' || mandat || '|' || status || '|' || COALESCE(erstellt_von, '') FROM mandat_adresse "
                + "WHERE adresse <> ? ORDER BY adresse", String.class, B)).containsExactly(A + "||ENTFERNT|", "still-studio.example||ENTFERNT|");
        assertThat(jdbc.queryForObject("SELECT mandat FROM mandat_adresse WHERE adresse = ? AND haupt", String.class, B)).isEqualTo("studio-b");
        service.allePruefen();
        assertThat(service.ort(A)).isEqualTo(AdressenService.Ort.UNBEKANNT);

        for (String admin : List.of("STUDIO-B", "STUDIO-A")) { // also a new tenant with the same name
            alsAdmin(admin);
            assertThatThrownBy(() -> service.hinzufuegen(A)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.freigeben(A)).isInstanceOf(IllegalArgumentException.class);
            assertThat(service.adressen()).extracting(MandatAdresse::getAdresse).doesNotContain(A);
        }
        alsAdmin("");
        assertThatThrownBy(() -> service.hinzufuegen(A)).as("Konto ohne Mandat").isInstanceOf(AccessDeniedException.class);

        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("root", "", "ROLE_ROOT", "PROPERTY_MANDAT_STUDIO-B"));
        assertThat(service.adressen()).extracting(MandatAdresse::getAdresse).containsExactly(B, A, "still-studio.example");
        service.freigeben(A);
        alsAdmin("STUDIO-B");
        assertThat(service.hinzufuegen(A).getMandat()).isEqualTo("studio-b");
    }

    /** As in a page request: open-in-view keeps one EntityManager, and with it every object loaded before. */
    private void wieInEinemSeitenaufruf(Runnable aktion) {
        EntityManager em = emf.createEntityManager();
        TransactionSynchronizationManager.bindResource(emf, new EntityManagerHolder(em));
        try {
            aktion.run();
        } finally {
            TransactionSynchronizationManager.unbindResource(emf);
            em.close();
        }
    }

    @Test
    void entferntWaehrendDerPruefung_bleibtEntfernt() {
        alsAdmin("STUDIO-A");
        when(pruefung.fuehrtHierher(eq(A), anyString())).thenAnswer(x -> {
            jdbc.update("UPDATE mandat_adresse SET status = 'ENTFERNT', haupt = FALSE WHERE adresse = ?", A); // the second administrator
            return true;
        });
        wieInEinemSeitenaufruf(() -> assertThat(service.jetztPruefen(A)).isEqualTo(Status.ENTFERNT));
        assertThat(jdbc.queryForObject("SELECT status FROM mandat_adresse WHERE adresse = ?", String.class, A)).isEqualTo("ENTFERNT");
        assertThat(service.ort(A)).isEqualTo(AdressenService.Ort.UNBEKANNT);
    }

    @Test
    void jetztPruefen_giltImSeitenaufrufSofort() {
        alsAdmin("STUDIO-A");
        String zweite = service.hinzufuegen("zweite").getAdresse();
        assertThat(service.ort(zweite)).isEqualTo(AdressenService.Ort.UNBEKANNT); // fills the cache
        when(pruefung.fuehrtHierher(eq(zweite), anyString())).thenReturn(true);
        wieInEinemSeitenaufruf(() -> assertThat(service.jetztPruefen(zweite)).isEqualTo(Status.AKTIV));
        assertThat(service.ort(zweite).mandat()).isEqualTo("studio-a");
    }

    @Test
    void datenbankWeg_letzterStandGiltWeiter_nieEinAnderesMandat() {
        assertThat(service.ort(A).mandat()).isEqualTo("studio-a");
        AdressenService.Tabelle stand = (AdressenService.Tabelle) ReflectionTestUtils.getField(service, "tabelle");
        ReflectionTestUtils.setField(service, "tabelle", new AdressenService.Tabelle(stand.jeAdresse(), Instant.EPOCH));
        jdbc.execute("ALTER TABLE mandat_adresse RENAME TO mandat_adresse_weg");
        try {
            assertThat(service.ort(A).mandat()).isEqualTo("studio-a");
            ReflectionTestUtils.setField(service, "tabelle", null);
            assertThatThrownBy(() -> service.ort(A)).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("ALTER TABLE mandat_adresse_weg RENAME TO mandat_adresse");
        }
    }

    private int wechseln(Browser b, String mandat) {
        b.get("/myuser.html"); // for the CSRF token
        return b.post("/api/kopfzeile/mandat", Map.of("mandat", mandat)).statusCode();
    }

    private void nichtsGespeichert(String heimat) {
        assertThat(users.findByUsername(KUNDIN).getMandat()).isEqualTo(heimat);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_mandate WHERE username = ?", Integer.class, KUNDIN)).isZero();
    }

    @Test
    void mandatwechsel_speichertFuerKundschaftNichts_auchNichtNachEinemRollenwechsel() {
        konto(KUNDIN, "studio-a");
        Browser b = new Browser(B);
        b.mitPasswort(KUNDIN);
        assertThat(b.mandat()).isEqualTo("studio-b [studio-b]");
        assertThat(wechseln(b, "studio-b")).isEqualTo(204);
        nichtsGespeichert("studio-a");

        Browser h = new Browser(HAUPT);
        h.mitPasswort(KUNDIN);
        assertThat(h.mandat()).isEqualTo("default [default]");
        assertThat(wechseln(h, "studio-a")).isEqualTo(204);
        assertThat(wechseln(h, "default")).isEqualTo(204);
        nichtsGespeichert("studio-a");

        MyUserEntity u = users.findByUsername(KUNDIN);
        u.addRole("admin");
        users.save(u);
        Browser admin = new Browser(HAUPT);
        admin.mitPasswort(KUNDIN);
        wechseln(admin, "default");
        wechseln(admin, "studio-b");
        assertThat(admin.mandat()).isEqualTo("studio-a [studio-a]");
    }

    @Test
    void rootUnterDerAdresseEinesStudios_behaeltSeinHeimatmandat() {
        konto("chef@example.com", "default", "root");
        Browser b = new Browser(B);
        b.mitPasswort("chef@example.com");
        assertThat(b.mandat()).isEqualTo("studio-b [studio-b]");
        wechseln(b, "studio-b");
        assertThat(users.findByUsername("chef@example.com").getMandat()).isEqualTo("default");
    }

    @Test
    void apiToken_nurImEigenenMandat() {
        konto(KUNDIN, "studio-a");
        Long id = users.findByUsername(KUNDIN).getId();
        for (String mandat : List.of("studio-a", "studio-b")) {
            SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(KUNDIN, "",
                    "ROLE_USER", "PROPERTY_MYUSERID_" + id, "PROPERTY_MANDAT_" + mandat));
            assertThat(service.istZuBesuch()).as(mandat).isEqualTo("studio-b".equals(mandat));
        }
        assertThatThrownBy(() -> tokens.createToken(id, "studio-b", "t", KUNDIN, 30)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nur unter der Adresse");
    }

    @Test
    void hauptAdresseOhneSelbstregistrierung_kundschaftBleibtImEigenenMandat() {
        registrierungAus();
        konto(KUNDIN, "studio-a");
        Browser h = new Browser(HAUPT);
        h.mitPasswort(KUNDIN);
        assertThat(h.mandat()).isEqualTo("studio-a [studio-a]");
    }
}
