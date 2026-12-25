/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web.error;

import ch.plaintext.boot.plugins.security.selfservice.SelfServiceController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.View;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Error page for browsers, without technical details (Karte 3236). A bean named {@code error} takes the place of the whitelabel
 * page of Spring Boot; clients that ask for JSON still get JSON from the {@code BasicErrorController}, and an application can
 * bring a page of its own ({@code error/404.html} etc.).
 */
@Component("error")
@RequiredArgsConstructor
@Slf4j
public class Fehlerseite implements View {

    private final SelfServiceController rahmen;

    @Override
    public String getContentType() {
        return "text/html;charset=UTF-8";
    }

    @Override
    public void render(Map<String, ?> model, HttpServletRequest request, HttpServletResponse response) throws IOException {
        String html;
        try {
            html = response.getStatus() >= 500
                    ? seite("{{Da ist etwas schiefgelaufen}}", "{{Das liegt an uns, nicht an Ihnen. Versuchen Sie es in ein paar Minuten nochmals.}}")
                    : seite("{{Das hat nicht geklappt}}", "{{Vielleicht war die Seite zu lange offen, oder Ihr Konto hat hier keinen Zugriff. Beginnen Sie auf der Startseite neu.}}");
        } catch (RuntimeException e) { // e.g. the database with the translations is the very thing that is down
            log.warn("Error page without frame and translation: {}", e.toString());
            html = new ClassPathResource("static/error.html").getContentAsString(StandardCharsets.UTF_8);
        }
        response.setContentType(getContentType());
        response.getWriter().write(html);
    }

    private String seite(String titel, String text) {
        return rahmen.page(titel, "<div class=\"card\"><h1>" + titel + "</h1><p>" + text + "</p><p><a href=\"/\">{{Zur Startseite}}</a></p></div>");
    }
}
