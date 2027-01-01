/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.anmeldung.AnmeldeRahmen;
import ch.plaintext.anmeldung.AnmeldeRahmen.Vorhaben;
import ch.plaintext.boot.plugins.security.ajax.JsfAjaxAwareAccessDeniedHandler;
import ch.plaintext.boot.plugins.security.LoginRuecksprung;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.time.Duration;

/**
 * Karte 3156: leads to and away from the sign-in by e-mail code. {@code /login.html} stays the one address everything in
 * the framework points to (entry point, logout, failed login); here it turns into the new pages. {@code ?modus=} and
 * {@code ?idp=} (Karte 2608) keep the old page.
 *
 * <p>Karte 3453: with {@code plaintext.email-anmeldung.admin-link} the link «Admin» opens the usual login card, and a cookie
 * keeps this browser there after an error, a logout or an expired session. Any page under {@code /anmelden} ends that. The
 * cookie proves nothing and opens nothing: both sides use the same endpoints with the same checks.</p>
 */
@Configuration
@ConditionalOnProperty(name = EmailAnmeldungProperties.SCHALTER, havingValue = EmailAnmeldungProperties.AN)
public class EmailAnmeldungWeiche {

    static final String ADMIN = "/login.html?admin=1";
    /** Until the browser closes: this browser uses the login card, not the own pages. */
    static final String COOKIE = "plaintext-anmeldung-admin";

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> emailAnmeldungWeicheFilter(EmailAnmeldungProperties props) {
        FilterRegistrationBean<OncePerRequestFilter> r = new FilterRegistrationBean<>(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                String ziel = "GET".equals(request.getMethod()) && !(props.isAdminLink() && admin(request, response)) ? ziel(request) : null;
                if (ziel == null) {
                    chain.doFilter(request, response);
                } else {
                    response.sendRedirect(request.getContextPath() + ziel);
                }
            }
        });
        r.addUrlPatterns("/login.html", "/login.xhtml", EmailAnmeldungController.PFAD, EmailAnmeldungController.PFAD + "/*");
        r.setName("emailAnmeldungWeiche");
        return r;
    }

    /** Whether this browser stays on the login card; keeps the cookie in step. */
    static boolean admin(HttpServletRequest request, HttpServletResponse response) {
        boolean gemerkt = WebUtils.getCookie(request, COOKIE) != null;
        if (eigeneSeite(request)) {
            if (gemerkt) {
                response.addHeader(HttpHeaders.SET_COOKIE, cookie(request, "", Duration.ZERO));
            }
            return false;
        }
        if (request.getParameter("admin") != null) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookie(request, "1", Duration.ofSeconds(-1)));
            return true;
        }
        return gemerkt;
    }

    private static boolean eigeneSeite(HttpServletRequest request) {
        return request.getServletPath().startsWith(EmailAnmeldungController.PFAD);
    }

    private static String cookie(HttpServletRequest request, String wert, Duration dauer) {
        return ResponseCookie.from(COOKIE, wert).path(request.getContextPath() + "/").maxAge(dauer)
                .httpOnly(true).secure(true).sameSite("Lax").build().toString();
    }

    static String ziel(HttpServletRequest request) {
        if (eigeneSeite(request)) {
            return null;
        }
        String fehler = request.getParameter("error");
        if (request.getParameter("modus") != null || request.getParameter("idp") != null) {
            return null;
        }
        if ("oidc".equals(fehler)) {
            return "/anmelden?anbieter=fehler";
        }
        if ("adresse".equals(fehler)) {
            return "/anmelden?fremd=1";
        }
        if ("weg".equals(fehler)) { // Karte 3388: a way that is off, the e-mail way is always on here
            return "/anmelden";
        }
        String sprache = request.getParameter("lang");
        String lang = sprache != null && sprache.matches("de|en|fr|it") ? "lang=" + sprache : "";
        if (fehler != null) {
            return "/anmelden/passwort?fehler=1";
        }
        if (request.getParameter(JsfAjaxAwareAccessDeniedHandler.ABGELAUFEN) != null) {
            return EmailAnmeldungController.ABGELAUFEN;
        }
        if (request.getParameter("logout") != null) {
            return "/anmelden?abgemeldet=1";
        }
        return "/anmelden" + (lang.isEmpty() ? "" : "?" + lang);
    }

    /** Back to what the visitor had chosen: from the redeemed mail, otherwise (password) from the session. */
    @Bean
    public LoginRuecksprung emailAnmeldungRuecksprung(ObjectProvider<AnmeldeRahmen> rahmen) {
        return request -> {
            if (request.getAttribute(EmailAnmeldungController.ZIEL) instanceof String ziel) {
                return ziel;
            }
            AnmeldeRahmen r = rahmen.getIfAvailable();
            return r == null ? null : r.vorhaben().map(Vorhaben::ziel).orElse(null);
        };
    }
}
