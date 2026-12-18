/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext;

import java.util.function.UnaryOperator;

/**
 * Karte 2933: a module names the rate-limit bucket of a request on its {@code /nosec} path that carries a
 * <b>valid</b> token of its own (e.g. the audience link of a running presentation).
 *
 * <p>Why: every {@code /nosec} call of one client IP shares one bucket ({@code nosec-public}, 60/min). In a room
 * all phones and the projector sit behind one address, so 30 people reacting exhaust it. With a valid token the
 * request counts against a separate, larger bucket per token instead of per IP. Security: only a token the module
 * itself issued and still knows yields a key; an invented or expired token returns {@code null} and the request
 * stays in the IP bucket, so guessing is throttled as before.</p>
 *
 * <p>Called by {@code RateLimitFilter} for every {@code /nosec} request before Spring Security: must be cheap (an
 * in-memory lookup), never touch the database, never throw.</p>
 */
public interface NosecTokenSchluessel {

    /**
     * @param pfad      request path without context path parameters, decoded (e.g. {@code /nosec/praesentation/aktuell})
     * @param parameter reads a request parameter by name ({@code null} if absent)
     * @return a stable bucket key for a valid token (not the token itself, e.g. a prefix plus an id), or
     *         {@code null} if this module does not recognise the request
     */
    String schluessel(String pfad, UnaryOperator<String> parameter);
}
