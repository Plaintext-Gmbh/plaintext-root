/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security;

import ch.plaintext.boot.plugins.log.Log;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.regex.Pattern;

/**
 * Card 2965: one machine-readable log line per security event, so Wazuh, fail2ban and Graylog
 * can alert on it without parsing a dozen differently worded messages.
 *
 * <pre>SICHERHEIT ereignis=login_fehlgeschlagen ip=203.0.113.7 pfad=/login grund=BadCredentialsException benutzer=d***@example.ch</pre>
 *
 * <p>Logger {@code plaintext.sicherheit}, level WARN. The IP is the spoof-safe one the
 * {@code RateLimitFilter} resolved first in the chain (request attribute {@link #IP_ATTRIBUT});
 * without it the peer address. Every value is reduced to a safe character set (no log injection,
 * no spaces that break the key=value format). Keys in the path are shortened
 * ({@link Log#pfad}). Never log tokens, passwords or session ids here.
 */
public final class SicherheitsEreignis {

    /** Request attribute holding the client IP as resolved by {@code ClientIpResolver}. */
    public static final String IP_ATTRIBUT = SicherheitsEreignis.class.getName() + ".ip";

    private static final Logger LOG = LoggerFactory.getLogger("plaintext.sicherheit");
    private static final Pattern UNSICHER = Pattern.compile("[^A-Za-z0-9._:/@*+-]");
    private static final int MAX_LAENGE = 200;

    private SicherheitsEreignis() {
    }

    /** As {@link #melde(HttpServletRequest, String, String...)} with the request of the current thread. */
    public static void melde(String ereignis, String... detail) {
        HttpServletRequest request = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? a.getRequest() : null;
        melde(request, ereignis, detail);
    }

    /**
     * @param detail alternating key and value, e.g. {@code "grund", "BadCredentialsException"}
     */
    public static void melde(HttpServletRequest request, String ereignis, String... detail) {
        if (LOG.isWarnEnabled()) {
            LOG.warn(zeile(request, ereignis, detail));
        }
    }

    static String zeile(HttpServletRequest request, String ereignis, String... detail) {
        StringBuilder sb = new StringBuilder("SICHERHEIT ereignis=").append(sauber(ereignis))
                .append(" ip=").append(sauber(ip(request)))
                .append(" pfad=").append(sauber(request == null ? null : Log.pfad(request.getRequestURI())));
        for (int i = 0; i + 1 < detail.length; i += 2) {
            sb.append(' ').append(sauber(detail[i])).append('=').append(sauber(detail[i + 1]));
        }
        return sb.toString();
    }

    private static String ip(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        return request.getAttribute(IP_ATTRIBUT) instanceof String ip ? ip : request.getRemoteAddr();
    }

    static String sauber(String wert) {
        if (wert == null || wert.isEmpty()) {
            return "-";
        }
        String s = UNSICHER.matcher(wert).replaceAll("_");
        return s.length() > MAX_LAENGE ? s.substring(0, MAX_LAENGE) : s;
    }
}
