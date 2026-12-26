/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.log;

import ch.plaintext.arch.StabileApi;

import java.util.regex.Pattern;

/**
 * Helper to mask third-party e-mail addresses and access keys in paths before they reach a log line (S-08, security/
 * architecture analysis 05.09.2026, card 1104).
 *
 * <p>Log lines that carry a real person's e-mail address in plain text turn every log sink
 * (application logs, Graylog, log shipping) into a place that holds PII outside the database —
 * with its own retention, access and export rules, none of which the mandate/consent model
 * governing the actual person record was designed for. {@link #mail(String)} keeps the address
 * recognisable for support/troubleshooting (first character, full domain) without keeping it
 * intact.</p>
 *
 * <pre>{@code
 * log.info("Self-registration completed for {} on mandat={}", Log.mail(token.getEmail()), mandat);
 * // "vorname.nachname@example.com" -> "v***@example.com"
 * }</pre>
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@StabileApi("Logging-Fassade fuer Module")
public final class Log {

    private static final String MASK = "***";
    /**
     * The shape of keys in links: 20 or more characters with a digit or three capitals, after a slash or as the value of a
     * path parameter. Shorter only the ticket codes after {@code /ticket/}. One file extension stays ({@code .ics}), further
     * long parts belong to the key (JWT). No {@code =} in the classes, or a path of only {@code =} costs quadratic time. The same rule is in the nginx access log format.
     */
    private static final Pattern SCHLUESSEL_IM_PFAD = Pattern.compile("(?:(?<=/ticket/)|(?<=[/=])(?=[\\w%~+-]{20})"
            + "(?=[a-zA-Z_%~+-]*[0-9]|(?:[a-z_%~+-]*[A-Z]){3}))([\\w%~+-]{4})[\\w%~+-]{4,}+(?:\\.[\\w-]{6,}+)*+"
            + "(?=(?:\\.[A-Za-z0-9]{1,5})?\\.*(?:[^\\w.%~+-]|$))");

    private Log() {
    }

    /**
     * Masks an e-mail address for logging: keeps the first character of the local part and the
     * full domain, replaces the rest of the local part with {@code "***"}.
     *
     * <p>{@code null} and blank input pass through unchanged (nothing to leak); a value without
     * an {@code "@"} is not an e-mail address in the first place and is masked in full, so that a
     * caller passing the wrong variable by mistake does not silently defeat the point of this
     * method.</p>
     *
     * @param adresse the address to mask, may be {@code null}
     * @return the masked address, {@code null} if {@code adresse} was {@code null}
     */
    public static String mail(String adresse) {
        if (adresse == null) {
            return null;
        }
        if (adresse.isBlank()) {
            return adresse;
        }
        int at = adresse.lastIndexOf('@');
        if (at <= 0) {
            // No '@' (or it's the very first character, so there is no local part to keep a
            // character of either): not a usable e-mail address, mask it wholesale.
            return MASK;
        }
        String local = adresse.substring(0, at);
        String domain = adresse.substring(at); // includes '@'
        return local.charAt(0) + MASK + domain;
    }

    /**
     * Shortens a request path for logging: drops the query and replaces every segment that looks like an access key
     * by its first four characters and {@code "***"}. Page names and version numbers stay readable.
     *
     * @param pfad path or relative URL, may be {@code null}
     * @return the shortened path, {@code null} if {@code pfad} was {@code null}
     */
    public static String pfad(String pfad) {
        if (pfad == null) {
            return null;
        }
        int frage = pfad.indexOf('?');
        return SCHLUESSEL_IM_PFAD.matcher(frage < 0 ? pfad : pfad.substring(0, frage)).replaceAll("$1" + MASK);
    }
}
