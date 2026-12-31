/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.flyway;

import ch.plaintext.modules.ModuleDescriptor;
import jakarta.persistence.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Karte 3346: every table from root's migrations is registered in {@link ModuleDescriptor#entities()}, so export and clearing
 * include it, or it is listed here with a reason. The shared rule {@code PlaintextModulDatenTest} does not see Maven modules
 * without a descriptor, and most tables of root live in such modules.
 */
@DisplayName("Karte 3346: jede Tabelle von root ist angemeldet oder mit Grund ausgelassen")
class TabellenSichernUndLeerenTest {

    private static final Pattern TABELLE = Pattern.compile("(?i)\\b(CREATE|DROP)\\s+TABLE\\s+(?:IF\\s+(?:NOT\\s+)?EXISTS\\s+)?\"?(\\w+)");

    private static final Map<String, String> AUSGELASSEN = Map.ofEntries(
            entry("api_token", "access: hashes of tokens"),
            entry("benutzer_bild", "part of my_user_entity, deleted with the account (Karte 3445)"),
            entry("cron_state", "left over, no code uses it"),
            entry("dbauth_properties", "left over, no code uses it"),
            entry("dbauth_user", "left over, no code uses it"),
            entry("destructive_action_audit", "log"),
            entry("email_anmeldung", "access: hashes of sign-in codes"),
            entry("impersonation_audit", "log"),
            entry("loeschung_mandant", "log and deadlines of the deletion of a tenant"),
            entry("magic_link_token", "access"),
            entry("mandat_adresse", "an address that was active once stays with its tenant; clearing would release it to others"),
            entry("mandate_hidden_menus", "part of mandate_menu_config"),
            entry("mandate_menu_config", "clearing would show hidden menus again"),
            entry("my_user_entity", "access: accounts"),
            entry("oidc_config", "access: secret of the identity provider"),
            entry("password_reset_token", "access"),
            entry("persistent_logins", "access"),
            entry("registration_token", "access"),
            entry("simple_storable_entity", "shared store of all modules, not the data of one"),
            entry("user_credentials", "access: passkeys of accounts, deleted with the account (Karte 3388)"),
            entry("user_mandate", "access: who may switch to which tenant"),
            entry("user_session", "log of sessions"));

    @Test
    void jedeTabelleIstAngemeldetOderMitGrundAusgelassen() throws IOException {
        Set<String> tabellen = tabellenAusMigrationen();
        Set<String> angemeldet = angemeldeteTabellen();

        assertThat(angemeldet).as("Positivkontrolle").contains("setting", "cron_config");
        tabellen.removeAll(angemeldet);
        assertThat(tabellen).as("Neue Tabelle? In ModuleDescriptor.entities() anmelden oder hier mit Grund eintragen")
                .containsExactlyInAnyOrderElementsOf(AUSGELASSEN.keySet());
    }

    /** shortcut: a table that is dropped and created again counts as dropped; replay in order once a migration does that. */
    private static Set<String> tabellenAusMigrationen() throws IOException {
        Set<String> angelegt = new TreeSet<>();
        Set<String> entfernt = new TreeSet<>();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/*.sql")) {
            if (r.getURL().toString().contains("/plaintext-modul-")) {
                continue; // jars of modules from other repositories: the shared rule checks them there
            }
            Matcher m = TABELLE.matcher(r.getContentAsString(StandardCharsets.UTF_8).replaceAll("--.*", ""));
            while (m.find()) {
                (m.group(1).equalsIgnoreCase("CREATE") ? angelegt : entfernt).add(m.group(2).toLowerCase());
            }
        }
        angelegt.removeAll(entfernt);
        return angelegt;
    }

    private static Set<String> angemeldeteTabellen() {
        var suche = new ClassPathScanningCandidateComponentProvider(false);
        suche.addIncludeFilter(new AssignableTypeFilter(ModuleDescriptor.class));
        return suche.findCandidateComponents("ch.plaintext").stream()
                .map(b -> ClassUtils.resolveClassName(b.getBeanClassName(), null))
                .map(k -> (ModuleDescriptor) BeanUtils.instantiateClass(k))
                .flatMap(d -> d.entities().stream())
                .map(e -> e.getAnnotation(Table.class).name().toLowerCase())
                .collect(Collectors.toSet());
    }
}
