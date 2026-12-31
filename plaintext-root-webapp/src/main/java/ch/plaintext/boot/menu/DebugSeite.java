/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.framework.EigeneAdresse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.Objects;

/** Karte 3448: page «Debug», without JSF. The tools behind the links guard themselves ({@code /debug/**} ROOT only). */
@Controller
@RequiredArgsConstructor
public class DebugSeite {

    private final EigeneAdresse eigeneAdresse;

    @Value("${plaintext.baseurl:}")
    private String baseurl;

    @GetMapping("/debug.html")
    String seite(HttpServletRequest anfrage, Model model) {
        String stufe = anfrage.getServletContext().getInitParameter("jakarta.faces.PROJECT_STAGE");
        model.addAttribute("server", eigeneAdresse.basis(baseurl))
                .addAttribute("kontext", anfrage.getContextPath())
                .addAttribute("stufe", Objects.requireNonNullElse(stufe, "Production")) // the default of JSF
                .addAttribute("ansicht", anfrage.getServletPath());
        return "debug/debug";
    }
}
