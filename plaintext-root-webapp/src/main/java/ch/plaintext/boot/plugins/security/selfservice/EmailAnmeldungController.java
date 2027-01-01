/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.anmeldung.AnmeldeRahmen.Anbieter;
import ch.plaintext.anmeldung.AnmeldeRahmen.Vorhaben;
import ch.plaintext.anmeldung.AnmeldeWege;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.boot.plugins.security.AnmeldeWegeImpl;
import ch.plaintext.boot.plugins.jsf.oberflaeche.Oberflaeche;
import ch.plaintext.boot.plugins.security.SessionLoginFinalizer;
import ch.plaintext.boot.plugins.security.ajax.JsfAjaxAwareAccessDeniedHandler;
import ch.plaintext.boot.plugins.security.oidc.KontoBestaetigen;
import ch.plaintext.boot.plugins.security.oidc.PlaintextOidcUserService;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Geprueft;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Gestartet;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Pruefung;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Start;
import ch.plaintext.oidc.entity.OidcConfig;
import ch.plaintext.oidc.service.OidcConfigService;
import ch.plaintext.oidc.web.LoginLink;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.core.userdetails.UserDetails;
import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.WebAttributes;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.WebUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Karte 3156: the pages of the sign-in by e-mail code. One field, one button; the visitor does not need to know whether
 * an account exists. Inline HTML like {@link SelfServiceController}, whose translation and language choice it uses.
 *
 * <p>Every answer to an address is the same whether an account exists or not. The account appears, and the difference
 * becomes visible, only to whoever proved the mailbox.</p>
 *
 * <p>Karte 3388: on every instance, as the way «Per E-Mail-Adresse anmelden» of the login page, in the look of its card
 * and with the way back to it. An instance with {@code plaintext.login.art=email-code} keeps its own pages as before.
 * While the way is off, {@code AnmeldeWegeFilter} refuses the pages.</p>
 */
@Controller
@RequestMapping(EmailAnmeldungController.PFAD)
@Slf4j
public class EmailAnmeldungController {

    static final String PFAD = "/anmelden";
    /** Start over because the session of the open page is gone (Karte 3236). */
    static final String ABGELAUFEN = PFAD + "?" + JsfAjaxAwareAccessDeniedHandler.ABGELAUFEN + "=1";

    /** Session: secret of the running sign-in, never sent to the browser. */
    static final String VORGANG = "plaintext.email-anmeldung.vorgang";
    /** Session: name of the account whose mailbox was proven, so its profile sets a password without asking for the old one. */
    public static final String PER_EMAIL = "plaintext.email-anmeldung.angemeldet";
    /** Request: where {@link EmailAnmeldungWeiche} sends the browser after the sign-in. */
    static final String ZIEL = "plaintext.email-anmeldung.ziel";

    /** Cookie with the proven address, readable for the pages under {@code /anmelden} only. No proof of anything: it just fills the field. */
    static final String ADRESSE = "plaintext-anmeldung-email";

    private static final int MAX_EMAIL = 255;
    private static final Map<String, String> ZEICHEN = Map.of(
            "google", "<svg viewBox=\"0 0 48 48\" aria-hidden=\"true\"><path fill=\"#EA4335\" d=\"M24 9.5c3.5 0 6.7 1.2 9.2 3.6l6.9-6.9C35.9 2.4 30.5 0 24 0 14.6 0 6.5 5.4 2.6 13.2l8 6.2C12.4 13.7 17.7 9.5 24 9.5z\"/><path fill=\"#4285F4\" d=\"M47 24.6c0-1.6-.2-3.1-.4-4.6H24v9h12.9c-.6 3-2.2 5.5-4.8 7.2l7.7 6C44.4 38 47 31.8 47 24.6z\"/><path fill=\"#FBBC05\" d=\"M10.5 28.6a14.5 14.5 0 0 1 0-9.2l-8-6.2a24 24 0 0 0 0 21.6l8-6.2z\"/><path fill=\"#34A853\" d=\"M24 48c6.5 0 11.9-2.1 15.9-5.8l-7.7-6c-2.2 1.5-4.9 2.3-8.2 2.3-6.3 0-11.6-4.2-13.5-9.9l-8 6.2C6.5 42.6 14.6 48 24 48z\"/></svg>",
            "microsoft", "<svg viewBox=\"0 0 21 21\" aria-hidden=\"true\"><path fill=\"#f25022\" d=\"M1 1h9v9H1z\"/><path fill=\"#7fba00\" d=\"M11 1h9v9h-9z\"/><path fill=\"#00a4ef\" d=\"M1 11h9v9H1z\"/><path fill=\"#ffb900\" d=\"M11 11h9v9h-9z\"/></svg>");

    private final EmailAnmeldungService service;
    private final SelfServiceController selbstbedienung;
    private final MyUserDetailsService userDetailsService;
    private final SessionLoginFinalizer sessionLoginFinalizer;
    private final ObjectProvider<AnmeldeRahmen> rahmen;
    private final Oberflaeche oberflaeche;
    private final String anwendung;
    private final EmailAnmeldungProperties props;
    private final ObjectProvider<OidcConfigService> oidc;
    private final PlaintextOidcUserService oidcBenutzer;
    private final AnmeldeWegeImpl wege;
    private final AccountStatusUserDetailsChecker statusPruefer = new AccountStatusUserDetailsChecker();

    public EmailAnmeldungController(EmailAnmeldungService service, SelfServiceController selbstbedienung,
                                    MyUserDetailsService userDetailsService, SessionLoginFinalizer sessionLoginFinalizer,
                                    ObjectProvider<AnmeldeRahmen> rahmen, Oberflaeche oberflaeche,
                                    @Value("${plaintext.email-anmeldung.name:${spring.application.name:Plaintext}}") String anwendung,
                                    EmailAnmeldungProperties props, ObjectProvider<OidcConfigService> oidc,
                                    PlaintextOidcUserService oidcBenutzer, AnmeldeWegeImpl wege) {
        this.service = service;
        this.selbstbedienung = selbstbedienung;
        this.userDetailsService = userDetailsService;
        this.sessionLoginFinalizer = sessionLoginFinalizer;
        this.rahmen = rahmen;
        this.oberflaeche = oberflaeche;
        this.anwendung = anwendung;
        this.props = props;
        this.oidc = oidc;
        this.oidcBenutzer = oidcBenutzer;
        this.wege = wege;
    }

    /** As a page of the login card ({@code login.html}), not as the replacement of the login page. */
    private boolean karte() {
        return !wege.emailCode();
    }

    /** «Andere Anmeldung» back to the login page, or on the own pages the password where it is on. */
    private String anderer() {
        if (karte()) {
            return "<a class=\"link\" href=\"/login.html\"><span aria-hidden=\"true\">&larr; </span>{{Andere Anmeldung}}</a>";
        }
        return wege.offen(Weg.PASSWORT) && !props.isAdminLink() ? "<a class=\"link\" href=\"/anmelden/passwort\">{{Mit Passwort anmelden}}</a>" : "";
    }

    private String passwortSeite() {
        return karte() ? "/login.html?weg=passwort" : "/anmelden/passwort";
    }

    // ---------- Step 1: the address ----------

    @GetMapping
    public ResponseEntity<String> adresse(HttpServletRequest request) {
        KontoBestaetigen konto = request.getParameter("anbieter") == null ? null : zuBestaetigen(request);
        String hinweis = "";
        if (request.getParameter("anbieter") != null) {
            hinweis = "<p class=\"meldung achtung\" role=\"alert\">" + anbieterFehler(konto, request) + "</p>";
        } else if (request.getParameter(JsfAjaxAwareAccessDeniedHandler.ABGELAUFEN) != null) {
            hinweis = "<p class=\"meldung achtung\" role=\"alert\">{{Die Seite war zu lange offen. Bitte melden Sie sich nochmals an.}}</p>";
        } else if (request.getParameter("fremd") != null) {
            hinweis = "<p class=\"meldung achtung\" role=\"alert\">{{Dieses Konto gehört nicht zu dieser Adresse. Bitte verwenden Sie eine andere E-Mail.}}</p>";
        } else if (request.getParameter("abgemeldet") != null) {
            hinweis = meldung("{{Sie sind abgemeldet.}}");
        }
        String wert = konto != null ? konto.getBenutzername() : service.vorgang(vorgang(request)).map(EmailAnmeldung::getEmail).orElseGet(() -> gemerkt(request));
        return seite(request, HttpStatus.OK, adressFormular(request, hinweis, wert, null));
    }

    /** «Andere E-Mail verwenden»: forgets the address of this browser. */
    @PostMapping("/andere")
    public ResponseEntity<String> andere(HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, adressCookie("", Duration.ZERO));
        if (request.getSession(false) != null) {
            request.getSession(false).removeAttribute(VORGANG);
        }
        return weiter(PFAD, request);
    }

    @PostMapping
    public ResponseEntity<String> senden(@RequestParam(name = "email", defaultValue = "") String eingabe, HttpServletRequest request) {
        String email = eingabe.strip().toLowerCase(Locale.ROOT);
        if (!istAdresse(email)) {
            return seite(request, HttpStatus.UNPROCESSABLE_ENTITY, adressFormular(request, "", eingabe.strip(),
                    "{{Diese Adresse ist nicht vollständig. Beispiel: name@beispiel.ch}}"));
        }
        return starten(email, vorhaben(), false, request);
    }

    private ResponseEntity<String> starten(String email, Vorhaben v, boolean nochmals, HttpServletRequest request) {
        String sprache = SelfServiceController.sprache();
        Gestartet g = service.starten(email, vorgang(request), anbieter(), v, selbstbedienung.basisUrl(),
                t -> selbstbedienung.uebersetzt(t, sprache));
        if (g.start() == Start.GESENDET) {
            request.getSession(true).setAttribute(VORGANG, g.vorgang());
            return weiter("/anmelden/code" + (nochmals ? "?neu=1" : ""), request);
        }
        if (g.start() == Start.ZU_VIELE) {
            return seite(request, HttpStatus.TOO_MANY_REQUESTS, """
                    <h1>{{Bitte warten Sie 15 Minuten}}</h1>
                    <p class="text">{{Es wurden mehrere Codes hintereinander angefordert. Danach geht es wieder. Der zuletzt gesendete Code gilt weiter, solange er nicht abgelaufen ist.}}</p>
                    <div class="knoepfe">%s%s</div>
                    """.formatted(vorgang(request) == null ? "" : "<a class=\"haupt\" href=\"/anmelden/code\">{{Code eingeben}}</a>", anrufen()));
        }
        if (g.start() == Start.TAGESGRENZE) {
            return seite(request, HttpStatus.TOO_MANY_REQUESTS, """
                    <h1>{{Heute senden wir keine weiteren Codes}}</h1>
                    <p class="text">{{An diese Adresse gingen in den letzten 24 Stunden schon viele Codes. Versuchen Sie es morgen nochmals oder melden Sie sich mit Ihrem Passwort an.}}</p>
                    <div class="knoepfe">%s%s</div>
                    """.formatted(wege.offen(Weg.PASSWORT) ? "<a class=\"haupt\" href=\"" + passwortSeite() + "\">{{Mit Passwort anmelden}}</a>" : "", anrufen()));
        }
        return seite(request, HttpStatus.SERVICE_UNAVAILABLE, """
                <h1>{{Wir können gerade keine E-Mail senden}}</h1>
                <p class="text">{{Das liegt an uns, nicht an Ihrer Adresse. Versuchen Sie es in ein paar Minuten nochmals.}}</p>
                <div class="knoepfe"><a class="haupt" href="/anmelden">{{Nochmals versuchen}}</a>%s</div>
                """.formatted(anrufen()));
    }

    private String adressFormular(HttpServletRequest request, String hinweis, String wert, String fehler) {
        String anderer = anderer();
        return """
                %s%s<h1>%s</h1>
                <p class="text">{{Wir schicken Ihnen einen Code. Ein Passwort brauchen Sie nicht.}}</p>
                <form method="post" action="/anmelden" novalidate>%s
                <div><label for="email">{{E-Mail-Adresse}}</label>
                <input id="email" name="email" type="email" inputmode="email" autocomplete="email" autocapitalize="none" spellcheck="false" maxlength="255" value="%s" autofocus%s>%s</div>
                <button class="haupt">%s</button></form>
                %s%s%s
                """.formatted(hinweis, schritt("{{Schritt 1 von 3}}", vorhaben()), karte() ? "{{Per E-Mail anmelden}}" : "{{Ihre E-Mail}}",
                csrf(request), text(wert), ungueltig(fehler), fehler(fehler), karte() ? "{{Code senden}}" : "{{Weiter}}",
                gemerkt(request).isEmpty() ? "" : "<form class=\"andere\" method=\"post\" action=\"/anmelden/andere\">" + csrf(request)
                        + "<button class=\"link\">{{Andere E-Mail verwenden}}</button></form>",
                anbieterKnoepfe(), anderer.isEmpty() ? "" : "<div class=\"neben\">" + anderer + "</div>");
    }

    /** «Weiter mit Google»: straight to the provider through Keycloak ({@code kc_idp_hint}), the choice stays in the session. */
    private String anbieterKnoepfe() {
        List<String> namen = props.getAnbieter().stream().filter(a -> LoginLink.idp(a) != null).toList();
        OidcConfigService dienst = oidc.getIfAvailable();
        String registrierung = namen.isEmpty() || dienst == null ? null
                : dienst.getActiveConfig().map(OidcConfig::getRegistrationId).orElse(null);
        if (registrierung == null) {
            return "";
        }
        String knoepfe = namen.stream().map(a -> "<a class=\"haupt zweit konto\" href=\"/oauth2/authorization/" + text(registrierung) + "?idp=" + a
                + "&amp;lang=" + SelfServiceController.sprache() + "\">" + ZEICHEN.getOrDefault(a, "") + "<span>{{Weiter mit}} "
                + StringUtils.capitalize(a) + "</span></a>").collect(Collectors.joining());
        return "<div class=\"oder\"><span>{{oder}}</span></div><div class=\"knoepfe\">" + knoepfe + "</div>";
    }

    private static String anbieterFehler(KontoBestaetigen konto, HttpServletRequest request) {
        if (konto != null) {
            return "{{Bestätigen Sie Ihre E-Mail einmal mit einem Code, danach melden Sie sich direkt über den Anbieter an.}}";
        }
        if (nichtBestaetigt(request)) {
            return "{{Der Anbieter hat Ihre Adresse nicht bestätigt. Geben Sie hier Ihre E-Mail ein, dann schicken wir Ihnen einen Code.}}";
        }
        return "{{Die Anmeldung beim Anbieter hat nicht geklappt. Versuchen Sie es nochmals oder geben Sie hier Ihre E-Mail ein.}}";
    }

    /** Whether the sign-in with the provider failed because it does not vouch for the address (PlaintextOidcUserService). */
    private static boolean nichtBestaetigt(HttpServletRequest request) {
        return request.getSession(false) != null
                && request.getSession(false).getAttribute(WebAttributes.AUTHENTICATION_EXCEPTION) instanceof OAuth2AuthenticationException e
                && PlaintextOidcUserService.EMAIL_NICHT_BESTAETIGT.equals(e.getError().getErrorCode());
    }

    /** The provider account waiting for the proof of the mailbox in this browser, otherwise null. */
    private static KontoBestaetigen zuBestaetigen(HttpServletRequest request) {
        return request.getSession(false) != null
                && request.getSession(false).getAttribute(WebAttributes.AUTHENTICATION_EXCEPTION) instanceof KontoBestaetigen k
                && k.gilt() ? k : null;
    }

    private static boolean istAdresse(String email) {
        return email.length() <= MAX_EMAIL && email.matches("[^@\\s]++@[^@\\s.]++(?:\\.[^@\\s.]++)++");
    }

    /** The remembered address, otherwise "". The cookie comes from outside: whatever is no address counts as none. */
    private static String gemerkt(HttpServletRequest request) {
        Cookie c = WebUtils.getCookie(request, ADRESSE);
        if (c == null) {
            return "";
        }
        try {
            String email = new String(Base64.getUrlDecoder().decode(c.getValue()), StandardCharsets.UTF_8);
            return istAdresse(email) ? email : "";
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static String adressCookie(String email, Duration dauer) {
        return ResponseCookie.from(ADRESSE, Base64.getUrlEncoder().withoutPadding().encodeToString(email.getBytes(StandardCharsets.UTF_8)))
                .path(PFAD).maxAge(dauer).httpOnly(true).secure(true).sameSite("Lax").build().toString();
    }

    // ---------- Step 2: the code ----------

    @GetMapping("/code")
    public ResponseEntity<String> code(HttpServletRequest request) {
        EmailAnmeldung a = service.vorgang(vorgang(request)).orElse(null);
        if (a == null) {
            return weiter(ABGELAUFEN, request);
        }
        if (service.stand(a) != Pruefung.OK) {
            return zustand(service.stand(a), a, request);
        }
        String hinweis = request.getParameter("neu") == null ? ""
                : meldung("{{Neue E-Mail unterwegs. Es gilt nur der neuste Code.}}");
        return seite(request, HttpStatus.OK, codeFormular(request, hinweis, a, null));
    }

    @PostMapping("/code")
    public ResponseEntity<String> codePruefen(@RequestParam(name = "code", defaultValue = "") String code,
                                              HttpServletRequest request, HttpServletResponse response) {
        EmailAnmeldung a = service.vorgang(vorgang(request)).orElse(null);
        if (a == null) {
            return weiter(ABGELAUFEN, request);
        }
        Geprueft g = service.mitCode(vorgang(request), code);
        if (g.pruefung() == Pruefung.OK) {
            return anmelden(g, request, response);
        }
        if (g.pruefung() == Pruefung.FALSCH) {
            return seite(request, HttpStatus.UNPROCESSABLE_ENTITY, codeFormular(request, "", a,
                    "{{Dieser Code stimmt nicht. Verbleibende Versuche:}} " + g.versuche()));
        }
        return zustand(g.pruefung(), a, request);
    }

    @PostMapping("/nochmals")
    public ResponseEntity<String> nochmals(@RequestParam(name = "token", required = false) String token, HttpServletRequest request) {
        // The address comes from the stored sign-in, never from the form: otherwise it could be shown to a stranger
        return (token == null ? service.vorgang(vorgang(request)) : service.link(token))
                .map(a -> starten(a.getEmail(), vorhaben() != null ? vorhaben() : gespeichert(a), true, request))
                .orElseGet(() -> weiter(ABGELAUFEN, request));
    }

    private String codeFormular(HttpServletRequest request, String hinweis, EmailAnmeldung a, String fehler) {
        Anbieter anbieter = anbieter();
        String telefon = telefon(anbieter);
        return """
                %s%s<h1>{{Schauen Sie in Ihr Postfach}}</h1>
                <p class="text">{{Die E-Mail geht an}} <span class="adresse">%s</span>. {{Geben Sie den Code daraus hier ein oder tippen Sie in der E-Mail auf «Anmelden».}}</p>
                <form method="post" action="/anmelden/code" novalidate>%s
                <div><label for="code">{{Code aus der E-Mail}}</label>
                <input id="code" name="code" inputmode="numeric" autocomplete="one-time-code" maxlength="20" autofocus%s>%s</div>
                <button class="haupt">%s</button></form>
                <div class="neben"><a class="link" href="/anmelden">{{Adresse ändern}}</a>
                <form method="post" action="/anmelden/nochmals">%s<button class="link" id="nochmals" data-warten="{{Nochmals senden in Sekunden:}}">{{Nochmals senden}}</button></form>
                <details><summary>{{Keine E-Mail da?}}</summary><ul>
                <li>{{Schauen Sie im Spam-Ordner nach. Der Betreff ist:}} «{{Ihre Anmeldung bei}} %s».</li>
                <li>{{Stimmt die Adresse oben? Sonst tippen Sie auf «Adresse ändern».}}</li>%s</ul></details>%s</div>
                """.formatted(hinweis, schritt("{{Schritt 2 von 3}}", vorhaben()), text(a.getEmail()), csrf(request), ungueltig(fehler), fehler(fehler),
                karte() ? "{{Anmelden}}" : "{{Weiter}}", csrf(request), text(anbieter.name()),
                telefon.isEmpty() ? "" : "<li>{{Klappt es nicht, rufen Sie uns an:}} " + telefon + "</li>", karte() ? anderer() : "");
    }

    // ---------- The button of the mail ----------

    /**
     * Shows only; mail programs and scanners open links on their own and must not use them up. In the browser that asked for
     * the mail, anmeldung.js submits the form (Karte 3276). Everywhere else the button remains: a scanner may run JavaScript,
     * and a forwarded link must not sign anybody in to a foreign account without a click.
     */
    @GetMapping("/link")
    public ResponseEntity<String> link(@RequestParam(name = "token", defaultValue = "") String token, HttpServletRequest request) {
        EmailAnmeldung a = service.link(token).orElse(null);
        if (a == null || service.stand(a) != Pruefung.OK) {
            return zustand(a == null ? Pruefung.ABGELAUFEN : service.stand(a), a, token, request);
        }
        Vorhaben v = gespeichert(a);
        boolean gleicherBrowser = service.vorgang(vorgang(request)).filter(e -> Objects.equals(e.getId(), a.getId())).isPresent();
        return seite(request, HttpStatus.OK, v, """
                %s<h1>{{Willkommen}}</h1>
                <p class="text">{{Sie melden sich an als}} <span class="adresse">%s</span>.</p>
                <form method="post" action="/anmelden/link"%s>%s<input type="hidden" name="token" value="%s">
                <button class="haupt">%s</button></form>
                """.formatted(schritt("{{Schritt 2 von 3}}", v), text(a.getEmail()), gleicherBrowser ? " data-sofort" : "",
                csrf(request), text(token), v == null ? "{{Anmelden}}" : "{{Weiter}}"));
    }

    @PostMapping("/link")
    public ResponseEntity<String> linkEinloesen(@RequestParam(name = "token", defaultValue = "") String token,
                                                HttpServletRequest request, HttpServletResponse response) {
        Geprueft g = service.mitLink(token);
        return g.pruefung() == Pruefung.OK ? anmelden(g, request, response)
                : zustand(g.pruefung(), service.link(token).orElse(null), token, request);
    }

    // ---------- Karte 3393: the buttons «Link senden» of useradmin and myuser ----------

    /** The switch «E-Mail-Adresse», for showing the buttons; {@link #linkSenden} checks it again. */
    public boolean offen() {
        return wege.offen(Weg.EMAIL);
    }

    /**
     * Sends the mail of this page (code and link) to {@code email}, in the language of the current request. The service
     * sends only to an open account that may sign in here and keeps its limits per address; the code needs the browser
     * that asked, so the recipient uses the link.
     */
    public boolean linkSenden(String email) {
        if (!offen() || !service.darfAnmelden(email)) {
            return false;
        }
        // shortcut: the limits per address (ZU_VIELE, TAGESGRENZE) show the same warning as a closed way, upgrade when admins ask
        return service.starten(email, null, anbieter(), null, selbstbedienung.basisUrl(),
                t -> selbstbedienung.uebersetzt(t, SelfServiceController.sprache())).start() == Start.GESENDET;
    }

    // ---------- Second way: password ----------

    @GetMapping("/passwort")
    public ResponseEntity<String> passwort(HttpServletRequest request) {
        if (!wege.offen(Weg.PASSWORT)) {
            return weiter(PFAD, request);
        }
        if (karte()) {
            return weiter(passwortSeite(), request);
        }
        String fehler = request.getParameter("fehler") == null ? null : "{{E-Mail oder Passwort stimmt nicht.}}";
        return seite(request, HttpStatus.OK, """
                <h1>{{Mit Passwort anmelden}}</h1>
                <form method="post" action="/login">%s
                <div><label for="username">{{E-Mail oder Benutzername}}</label>
                <input id="username" name="username" autocomplete="username" autocapitalize="none" spellcheck="false" required autofocus></div>
                <div><label for="password">{{Passwort}}</label>
                <input id="password" name="password" type="password" autocomplete="current-password" required%s>%s</div>
                <button class="haupt">{{Anmelden}}</button></form>
                <div class="neben"><a class="link" href="/anmelden">{{Passwort vergessen? Mit Code per E-Mail anmelden}}</a></div>
                """.formatted(csrf(request), ungueltig(fehler), fehler(fehler)));
    }

    // ---------- Helpers ----------

    private ResponseEntity<String> anmelden(Geprueft g, HttpServletRequest request, HttpServletResponse response) {
        try {
            UserDetails user = userDetailsService.loadUser(g.username(), Weg.EMAIL);
            KontoBestaetigen konto = zuBestaetigen(request);
            request.getSession(true).removeAttribute(WebAttributes.AUTHENTICATION_EXCEPTION);
            if (konto != null && user.getUsername().equals(konto.getBenutzername())) {
                statusPruefer.check(user); // a locked account is not linked either
                oidcBenutzer.verknuepfeBestaetigt(konto);
            }
            request.setAttribute(ZIEL, g.ziel());
            request.getSession(true).removeAttribute(VORGANG);
            request.getSession().setAttribute(PER_EMAIL, user.getUsername());
            request.setAttribute(AnmeldeWege.SESSION_WEG, Weg.EMAIL);
            // before the sign-in: the success handler commits the response
            response.addHeader(HttpHeaders.SET_COOKIE, adressCookie(g.username(), props.getAdresseMerken()));
            sessionLoginFinalizer.finalizeLogin(user, user.getAuthorities(), "E-Mail-Anmeldung", request, response);
            return null; // the success handler has written the redirect
        } catch (AccountStatusException e) {
            log.info("E-Mail-Anmeldung: Konto gesperrt oder deaktiviert: {}", e.getMessage());
        } catch (Exception e) {
            log.warn("E-Mail-Anmeldung: Anmeldung nicht möglich: {}", e.getMessage());
        }
        request.getSession().removeAttribute(PER_EMAIL);
        return seite(request, HttpStatus.FORBIDDEN, """
                <h1>{{Die Anmeldung ist gerade nicht möglich}}</h1>
                <p class="text">{{Bitte versuchen Sie es in ein paar Minuten nochmals.}}</p>
                <div class="knoepfe"><a class="haupt" href="/anmelden">{{Nochmals versuchen}}</a>%s</div>
                """.formatted(anrufen()));
    }

    private ResponseEntity<String> zustand(Pruefung p, EmailAnmeldung a, HttpServletRequest request) {
        return zustand(p, a, null, request);
    }

    /** Used up, expired or locked: always with the way to a new code. */
    private ResponseEntity<String> zustand(Pruefung p, EmailAnmeldung a, String token, HttpServletRequest request) {
        if (p == Pruefung.NICHT_MOEGLICH) { // code or link were right, so the address is proven; trying again never helps
            return seite(request, HttpStatus.FORBIDDEN, """
                    <h1>{{Anmeldung per E-Mail nicht möglich}}</h1>
                    <p class="text">{{Dieses Konto kann sich nicht per E-Mail anmelden. Bitte wählen Sie eine andere Anmeldung oder wenden Sie sich an Ihre Administration.}}</p>
                    <div class="knoepfe"><a class="haupt" href="/login.html">{{Zur Anmeldung}}</a>%s</div>
                    """.formatted(anrufen()));
        }
        String titel = switch (p) {
            case GESPERRT -> "{{Neuer Code nötig}}";
            case BENUTZT -> "{{Dieser Code wurde schon benutzt}}";
            default -> "{{Der Code ist abgelaufen}}";
        };
        String text = switch (p) {
            case GESPERRT -> "{{Der Code war zu oft falsch. Zu Ihrer Sicherheit gilt er nicht mehr.}}";
            case BENUTZT -> "{{Code und Link gelten nur einmal. Sind Sie schon angemeldet, können Sie dieses Fenster schliessen. Sonst schicken wir Ihnen einen neuen Code.}}";
            default -> "{{Code und Link gelten nur kurz. Wir schicken Ihnen gern einen neuen.}}";
        };
        String neu = "<a class=\"haupt\" href=\"/anmelden\">{{Neuen Code anfordern}}</a>";
        if (a != null) {
            String mitgabe = token == null ? "" : "<input type=\"hidden\" name=\"token\" value=\"" + text(token) + "\">";
            neu = "<form method=\"post\" action=\"/anmelden/nochmals\">" + csrf(request) + mitgabe
                    + "<button class=\"haupt\">{{Neuen Code senden}}</button></form>";
        }
        return seite(request, HttpStatus.GONE, a == null ? vorhaben() : gespeichert(a), """
                <h1>%s</h1><p class="text">%s</p>%s
                <div class="neben"><a class="link" href="/anmelden">{{Andere Adresse verwenden}}</a></div>
                """.formatted(titel, text, neu));
    }

    private static String vorgang(HttpServletRequest request) {
        return request.getSession(false) == null ? null : (String) request.getSession(false).getAttribute(VORGANG);
    }

    private Anbieter anbieter() {
        AnmeldeRahmen r = rahmen.getIfAvailable();
        Anbieter a = r == null ? null : r.anbieter();
        return a == null || a.name() == null || a.name().isBlank() ? new Anbieter(anwendung, null, null) : a;
    }

    private Vorhaben vorhaben() {
        AnmeldeRahmen r = rahmen.getIfAvailable();
        return r == null ? null : r.vorhaben().orElse(null);
    }

    private static Vorhaben gespeichert(EmailAnmeldung a) {
        if (a.getTitel() == null) {
            return null;
        }
        List<String> zeilen = a.getZeilen() == null ? List.of() : Arrays.asList(a.getZeilen().split("\n"));
        return new Vorhaben(a.getTitel(), zeilen, a.getZiel());
    }

    private static String schritt(String text, Vorhaben v) {
        return v == null ? "" : "<p class=\"schritt\">" + text + "</p>";
    }

    private static String meldung(String text) {
        return "<p class=\"meldung\" role=\"status\">" + text + "</p>";
    }

    private static String ungueltig(String fehler) {
        return fehler == null ? "" : " aria-invalid=\"true\" aria-describedby=\"fehler\"";
    }

    private static String fehler(String fehler) {
        return fehler == null ? "" : "<p class=\"fehler\" id=\"fehler\" role=\"alert\">" + fehler + "</p>";
    }

    private static String telefon(Anbieter a) {
        return a.telefon() == null || a.telefon().isBlank() ? ""
                : "<a href=\"tel:" + a.telefon().replaceAll("[^+0-9]", "") + "\">" + text(a.telefon()) + "</a>";
    }

    private String anrufen() {
        Anbieter a = anbieter();
        return telefon(a).isEmpty() ? "" : telefon(a).replaceFirst("<a ", "<a class=\"haupt zweit\" ").replace("</a>", " {{anrufen}}</a>");
    }

    private static String csrf(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return token == null ? "" : "<input type=\"hidden\" name=\"" + text(token.getParameterName()) + "\" value=\"" + text(token.getToken()) + "\">";
    }

    private static String text(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s, "UTF-8");
    }

    private static ResponseEntity<String> weiter(String pfad, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(request.getContextPath() + pfad)).build();
    }

    private ResponseEntity<String> seite(HttpServletRequest request, HttpStatus status, String inhalt) {
        return seite(request, status, vorhaben(), inhalt);
    }

    private ResponseEntity<String> seite(HttpServletRequest request, HttpStatus status, Vorhaben v, String inhalt) {
        String sprache = SelfServiceController.sprache();
        String modus = modus(request);
        String aside = v == null ? "" : "<aside class=\"auswahl\" aria-label=\"{{Ihre Auswahl}}\"><b>" + text(v.titel()) + "</b>"
                + String.join("", v.zeilen().stream().map(z -> "<p>" + text(z) + "</p>").toList()) + "</aside>";
        StringBuilder stile = new StringBuilder();
        oberflaeche.getStylesheetAdressen().forEach(u -> stile.append(stil(u)));
        StringBuilder links = new StringBuilder();
        oberflaeche.getLinks().stream().filter(l -> l.getUrl() != null && !l.getUrl().isBlank())
                .forEach(l -> links.append("<a href=\"").append(text(l.getUrl())).append("\">{{").append(text(l.getText())).append("}}</a> "));
        if (!karte() && props.isAdminLink()) { // Karte 3453; the card itself does not ask the browser for the language
            links.append("<a class=\"admin\" href=\"").append(EmailAnmeldungWeiche.ADMIN).append("&amp;lang=").append(sprache).append("\">{{Admin}}</a>");
        }
        String name = text(anbieter().name());
        String html = """
                <!DOCTYPE html>
                <html lang="%s" class="%s%s" data-theme="%s">
                <head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
                <meta name="robots" content="noindex, nofollow"><meta name="referrer" content="no-referrer">
                <title>{{Anmelden}} - %s</title>%s%s%s</head>
                <body class="pt-anmeldung"><div class="seite">
                <header><a class="anbieter" href="/"><span aria-hidden="true">&lsaquo; </span>%s</a>
                <button type="button" class="modus" id="pt-modus" title="{{Hell oder dunkel}}" aria-label="{{Hell oder dunkel}}">&#9680;</button></header>
                <main class="raster%s">%s<section>%s</section></main>
                %s</div>
                <script src="%s"></script><script src="%s"></script></body></html>
                """.formatted(sprache, "dark".equals(modus) ? "pt-dunkel" : "pt-hell", karte() ? " karte" : "", modus, name,
                stil("/jakarta.faces.resource/css/anmeldung.css.xhtml?ln=plaintext-root"), stile,
                // the login card carries the colour chosen in the application on, the own pages keep the colour of the instance
                karte() ? "<script src=\"" + text(Oberflaeche.mitStand("/jakarta.faces.resource/js/login-farbe.js.xhtml?ln=plaintext-root")) + "\"></script>" : "",
                name, v == null ? "" : " mit", aside, inhalt,
                links.isEmpty() ? "" : "<footer>" + links + "</footer>",
                text(Oberflaeche.mitStand("/jakarta.faces.resource/js/oeffentlich-modus.js.xhtml?ln=plaintext-root")),
                text(Oberflaeche.mitStand("/jakarta.faces.resource/js/anmeldung.js.xhtml?ln=plaintext-root")));
        return ResponseEntity.status(status).contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_LANGUAGE, sprache)
                .body(selbstbedienung.uebersetzt(html, sprache));
    }

    private static String stil(String adresse) {
        return "<link rel=\"stylesheet\" href=\"" + text(Oberflaeche.mitStand(adresse)) + "\">";
    }

    private String modus(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie c : request.getCookies()) {
                if ("plaintext-theme".equals(c.getName()) && ("dark".equals(c.getValue()) || "light".equals(c.getValue()))) {
                    return c.getValue();
                }
            }
        }
        return "dark".equals(oberflaeche.getStandardModus()) ? "dark" : "light";
    }
}
