/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.adresse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Card 3280: calls the address from outside. Only when DNS, tunnel, proxy and certificate are in place does the value of this
 * installation come back.
 *
 * <p>ponytail: only for names ending in {@code plaintext.adressen.endung}, which are ours. Domains of customers need
 * {@code AusgehendesZiel} here first, otherwise the check reaches into the internal network.</p>
 */
@Component
@Slf4j
class AdressPruefung {

    static final String PFAD = "/nosec/mandat-adresse";

    private final String url;

    /** @param url for instances without direct access to the internet, there the proxy passes the call on */
    AdressPruefung(@Value("${plaintext.adressen.pruef-url:https://{adresse}" + PFAD + "}") String url) {
        this.url = url;
    }

    boolean fuehrtHierher(String adresse, String pruefwert) {
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()) {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url.replace("{adresse}", adresse)))
                    .timeout(Duration.ofSeconds(10)).header("User-Agent", "plaintext-adresspruefung").GET().build(), HttpResponse.BodyHandlers.ofString());
            boolean ok = r.statusCode() == 200 && pruefwert.equals(r.body().strip());
            if (!ok) {
                log.info("Adresse {} führt nicht hierher (HTTP {})", adresse, r.statusCode());
            }
            return ok;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | IllegalArgumentException e) {
            log.info("Adresse {} nicht erreichbar ({})", adresse, e.getClass().getSimpleName());
            return false;
        }
    }
}
