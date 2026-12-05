/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Karte 2571: Einstellungen {@code plaintext.loeschung.*}. Karte 2588: auch Auto-Konfiguration, damit eine Anwendung,
 * die {@code ch.plaintext} nicht selbst scannt, den Lebenszyklus ebenfalls hat (in der Hülle findet ihn der Scan, die
 * Beans entstehen nur einmal).
 */
@OhneAltesModul
@Configuration
@ComponentScan(basePackageClasses = LoeschungKonfiguration.class)
@EnableConfigurationProperties(LoeschungProperties.class)
public class LoeschungKonfiguration {
}
