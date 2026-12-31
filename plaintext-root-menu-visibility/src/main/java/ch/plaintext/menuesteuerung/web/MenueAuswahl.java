/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.menuesteuerung.web;

import ch.plaintext.menuesteuerung.model.MandateMenuConfig;

import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * The menu list of one tenant as the pages show and change it; stored only by {@link MandateMenuDetailSeite}.
 *
 * @param mandat     name of the tenant, always in lower case
 * @param vorhanden  has a stored configuration
 * @param whitelist  only the entries are visible, otherwise only the entries are hidden
 * @param eintraege  {@code modul:<key>} or menu title, see {@link MandateMenuConfig}
 */
public record MenueAuswahl(String mandat, boolean vorhanden, boolean whitelist, Set<String> eintraege) {

    static MenueAuswahl von(String mandat, MandateMenuConfig config) {
        if (config == null) {
            return new MenueAuswahl(mandat, false, false, Set.of());
        }
        Set<String> eintraege = new TreeSet<>();
        for (String e : Objects.requireNonNullElse(config.getHiddenMenus(), Set.<String>of())) {
            if (e != null && !e.isBlank()) {
                String modul = MandateMenuConfig.moduleKeyOf(e);
                eintraege.add(modul.isEmpty() ? e : MandateMenuConfig.moduleEntryOf(modul));
            }
        }
        return new MenueAuswahl(mandat, true, Boolean.TRUE.equals(config.getWhitelistMode()), eintraege);
    }

    MenueAuswahl mit(boolean neueWhitelist, Set<String> neue) {
        return new MenueAuswahl(mandat, vorhanden, neueWhitelist, neue);
    }

    /** Entries that match no menu item and no module of today, typically after a rename. They have no effect, but only a person may drop them. */
    Set<String> ohneEntsprechung(Collection<String> waehlbar) {
        Set<String> tote = new TreeSet<>(eintraege);
        tote.removeAll(Set.copyOf(waehlbar));
        return tote;
    }

    /** Ticks what is not ticked and the other way round; entries without a match stay as they are. */
    Set<String> umgekehrt(Collection<String> waehlbar) {
        Set<String> neue = ohneEntsprechung(waehlbar);
        waehlbar.stream().filter(w -> !eintraege.contains(w)).forEach(neue::add);
        return neue;
    }

    /** Travels with the form: a list that somebody changed in the meantime must not be overwritten. */
    String stand() {
        return Integer.toHexString(Objects.hash(whitelist, eintraege));
    }

    public int anzahl() {
        return eintraege.size();
    }

    public String text() {
        return String.join(", ", eintraege);
    }

    @Override
    public Set<String> eintraege() {
        return Collections.unmodifiableSet(eintraege);
    }
}
