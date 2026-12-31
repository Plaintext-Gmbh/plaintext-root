/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import ch.plaintext.boot.plugins.adresse.AdressenService.Ort;
import ch.plaintext.boot.plugins.security.PlaintextSecurityImpl;
import ch.plaintext.boot.plugins.security.ajax.JsfAjaxResponses;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Card 3280: the address decides the tenant, on every request and for every way of signing in. Runs after session and
 * remember-me have signed the person in and before the authorization.
 *
 * <ul>
 *   <li>Unknown, waiting or suspended address: 404, never the pages of another tenant.</li>
 *   <li>Address of a tenant: the session works in this tenant. An account without access there is signed out.</li>
 *   <li>The instance's own address: as before. Only customers of a tenant with an address of its own see here the tenant
 *       whose public pages this address shows, otherwise they would book where they are not looking.</li>
 *   <li>A session used under the address of another tenant ends; browsers never do that, cookies belong to one host.</li>
 * </ul>
 *
 * <p>Deliberately no bean: Spring Boot would register it a second time as a servlet filter (card 1290).</p>
 */
@RequiredArgsConstructor
@Slf4j
public class AdressFilter extends OncePerRequestFilter {

    private static final String SITZUNG = "plaintext.adresse";
    private static final String TOKEN = "PROPERTY_TOKEN_MANDAT_";
    /** Neutral on purpose, and without any language setting: there is no tenant to ask. */
    private static final String NICHTS = """
            <!DOCTYPE html><html lang="de"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>404</title></head><body><p>Diese Adresse gibt es nicht.</p><p lang="en">This address does not exist.</p>
            <p lang="fr">Cette adresse n’existe pas.</p><p lang="it">Questo indirizzo non esiste.</p></body></html>
            """;

    private final AdressenService adressen;
    private final PlaintextSecurityImpl security;
    private final MyUserRepository konten;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (adressen.isAn()) {
            Ort ort = adressen.ort(request);
            if (!ort.bekannt()) {
                if (!AdressPruefung.PFAD.equals(request.getRequestURI())) {
                    response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                    response.setContentType("text/html;charset=UTF-8");
                    response.setHeader("Cache-Control", "no-store");
                    response.getWriter().write(NICHTS);
                    return;
                }
            } else {
                sitzungGehoertHierher(request, ort);
                if (!zugelassen(ort)) {
                    abweisen(request, response);
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }

    private static void sitzungGehoertHierher(HttpServletRequest request, Ort ort) {
        HttpSession session = request.getSession(false);
        String hier = ort.mandat() == null ? "" : ort.mandat();
        if (session == null) {
            return;
        }
        Object bisher = session.getAttribute(SITZUNG); // read once: the first requests of a session come in parallel
        if (bisher == null) {
            session.setAttribute(SITZUNG, hier);
        } else if (!hier.equals(bisher)) {
            session.invalidate();
            SecurityContextHolder.clearContext();
        }
    }

    private boolean zugelassen(Ort ort) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return true;
        }
        List<String> rechte = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        if (rechte.stream().anyMatch(r -> r.startsWith(TOKEN))) {
            return true; // an API token carries its own tenant and never becomes a session
        }
        String aktuell = security.getMandat();
        if (ort.mandat() == null) {
            String offen = adressen.oeffentlichesMandat();
            if (!offen.equalsIgnoreCase(aktuell) && adressen.hatAdresse(aktuell) && adressen.istKundschaft(rechte)
                    && adressen.nimmtKundschaftAuf(offen)) {
                security.arbeiteInMandat(offen);
            }
            return true;
        }
        if (ort.mandat().equalsIgnoreCase(aktuell)) {
            return true;
        }
        if (!adressen.darfZu(konten.findByUsername(auth.getName()), rechte, ort.mandat())) {
            return false;
        }
        security.arbeiteInMandat(ort.mandat());
        return true;
    }

    private static void abweisen(HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("Konto gehört nicht zum Mandat der Adresse {}, abgemeldet", request.getServerName());
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        Cookie merken = new Cookie("remember-me", ""); // otherwise it signs in again on the next request
        merken.setMaxAge(0);
        merken.setPath(request.getContextPath().isEmpty() ? "/" : request.getContextPath());
        merken.setHttpOnly(true);
        merken.setSecure(request.isSecure());
        response.addCookie(merken);
        String ziel = request.getContextPath() + "/login.html?error=adresse";
        if (JsfAjaxResponses.isJsfAjaxRequest(request)) {
            JsfAjaxResponses.sendPartialRedirect(response, ziel);
        } else {
            response.sendRedirect(ziel);
        }
    }
}
