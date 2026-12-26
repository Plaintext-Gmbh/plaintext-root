/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.oberflaeche;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Karte 2566 (Presenter, Karte 2565): what an instance adds to or removes from every page, including
 * the public ones that do not use the template (login, registration, confirmation, password reset).
 * A module such as plaintext-modul-datenschutz or plaintext-modul-stil only ships its page or its
 * stylesheet; the instance configuration wires it in here, so root needs no knowledge of the module.
 *
 * <pre>
 * plaintext.oberflaeche:
 *   links: [{text: Datenschutz, url: /datenschutz.html}]
 *   stylesheets: [/stil/presenter.css]
 *   topbar-benachrichtigungen: false
 *   topbar-api-token: false
 *   topbar-rollen: [KASSE]
 *   benutzermenue: [{text: KI-Verbindung, url: /ki-verbindung.html}]
 *   standard-modus: dark
 *   modus-umschalter: true
 *   login-farbe: plaintext
 *   farbwahl: false
 * </pre>
 *
 * Pages test {@code oberflaeche == null} first: an application without this bean keeps today's look.
 */
@Component("oberflaeche")
@ConfigurationProperties(prefix = "plaintext.oberflaeche")
@Getter
@Setter
public class Oberflaeche {

    /** Links in the footer of every page (privacy policy, imprint). Relative or absolute. */
    private List<Link> links = new ArrayList<>();

    /** Extra stylesheets, loaded after root's own CSS so that they win the cascade. */
    private List<String> stylesheets = new ArrayList<>();

    /** Bell with notifications in the top bar. */
    private boolean topbarBenachrichtigungen = true;

    /** «API Token» in the user menu of the top bar (a module may offer its own page instead). */
    private boolean topbarApiToken = true;

    /** Karte 3282: roles besides ADMIN and ROOT that keep the top bar, hence the menu, where a tenant hides it. */
    private List<String> topbarRollen = new ArrayList<>();

    /**
     * Karte 2583: extra entries in the user menu of the top bar, below «Mein Profil». A module page that belongs to
     * the user's settings (e.g. KI-Verbindung) can live here instead of the main menu. The text goes through i18n.
     */
    private List<Link> benutzermenue = new ArrayList<>();

    /** {@code dark} or {@code light} for anonymous visitors and new users; empty = as before. */
    private String standardModus = "";

    /**
     * Karte 2590 (Entscheid Daniel 2582: hell nur auf shorts): light/dark switch on the public self-service pages
     * (registration, confirmation, password reset), remembered in the cookie {@code plaintext-theme}. Off by default:
     * every other instance (folien, slides, ...) keeps exactly the look it had.
     */
    private boolean modusUmschalter = false;

    /**
     * Karte 3086: colour of this instance on the Keycloak login page ({@code green}, {@code blue}, {@code orange},
     * {@code plaintext}), used while the browser has no colour cookie yet. Empty = Keycloak's own default.
     */
    private String loginFarbe = "";

    /**
     * Karte 3086: ask every user once for their colour after the first login. Browser tests with fresh users switch it
     * off: the box lies above the page and catches clicks.
     */
    private boolean farbwahl = true;

    /**
     * Karte 2971: marker of this start, appended to every instance stylesheet. Those links bypass JSF's resource
     * handler (no {@code rev=}, Karte 1311/2792), so the browser kept a module's old CSS for the seven days of
     * {@code max-age}: slides showed the dark-only presenter.css from before Karte 2900 although the user chose light.
     * Every rollout restarts, so the marker changes with every module release.
     */
    static final String STAND = Long.toString(System.currentTimeMillis() / 1000L, 36);

    /** The configured stylesheets with {@link #mitStand(String) the start marker}, for the {@code <link>} tags. */
    public List<String> getStylesheetAdressen() {
        return stylesheets.stream().filter(u -> u != null && !u.isBlank()).map(Oberflaeche::mitStand).toList();
    }

    /** {@code url} with {@code rev=<start>}; untouched if it already carries {@code rev=} or {@code v=}. */
    public static String mitStand(String url) {
        if (url.contains("rev=") || url.contains("?v=") || url.contains("&v=")) {
            return url;
        }
        return url + (url.indexOf('?') >= 0 ? '&' : '?') + "rev=" + STAND;
    }

    /** {@code true} when a valid default mode is configured. */
    public boolean hatStandardModus() {
        return "dark".equals(standardModus) || "light".equals(standardModus);
    }

    @Getter
    @Setter
    public static class Link {
        private String text;
        private String url;
    }
}
