/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Vorgabe fuer die Grenze der Formularfelder pro Anfrage — 5000 statt Tomcat-Default 1000
 * (Karte 3377).
 *
 * <p><b>Warum programmatisch und nicht in {@code application.yml}:</b> dasselbe wie bei
 * {@link SessionTrackingConfig} (Card 612): jede Anwendung bringt ihre eigene
 * {@code application.yml} mit, die die Datei aus {@code plaintext-root-webapp} beschatten
 * laesst. Eine Zeile dort wuerde in vier von fuenf Anwendungen unsichtbar nicht greifen.
 * Dieser Customizer haengt am Modul und gilt ueberall, wo das Modul verwendet wird.
 *
 * <p><b>Worum es geht:</b> Tomcat 11 lehnt Anfragen mit mehr als 1000 Parametern mit HTTP 400
 * ab (Karte 3375, gemessen an der Zeiterfassungs-Planung: 365 Felder je Kategorie, ab drei
 * Kategorien ging nichts mehr). Die app hat die Grenze in ihrer Konfiguration angehoben; mit
 * dieser Vorgabe gilt sie in allen Instanzen.
 *
 * <p><b>Abgrenzung:</b> Spring Boot 4 traegt eine ausdruecklich gesetzte Eigenschaft
 * ({@code server.tomcat.max-parameter-count} der Anwendung) ueber einen eigenen Connector-
 * Customizer ein, der vor diesem laeuft. Deshalb greift die Vorgabe nur, wenn der effektive
 * Wert noch dem Tomcat-Default (1000) entspricht — eine Anwendung mit eigenem Wert behaelt
 * ihn.
 *
 * @author info@plaintext.ch
 * @since 2026
 */
@Slf4j
@Configuration
public class FeldgrenzeConfig {

    /** Vorgabe aus Karte 3377; die app-Konfiguration (Karte 3375) nennt denselben Wert. */
    public static final int MAX_PARAMETER_VORGABE = 5000;

    /** Tomcat-11-Default; gemessen antwortet Tomcat ab 1001 Feldern mit HTTP 400 (Karte 3375). */
    static final int TOMCAT_DEFAULT = 1000;

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> feldgrenzeVorgabe() {
        return factory -> factory.addConnectorCustomizers(connector -> {
            int aktuell = connector.getMaxParameterCount();
            if (aktuell <= 0 || aktuell == TOMCAT_DEFAULT) {
                connector.setMaxParameterCount(MAX_PARAMETER_VORGABE);
                log.info("Formularfeldgrenze auf {} gesetzt (Vorgabe Karte 3377, Tomcat-Default waere {})",
                        MAX_PARAMETER_VORGABE, TOMCAT_DEFAULT);
            }
        });
    }
}
