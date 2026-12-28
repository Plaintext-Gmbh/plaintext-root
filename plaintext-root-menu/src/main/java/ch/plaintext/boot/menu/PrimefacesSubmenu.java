/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.I18nProvider;
import org.primefaces.model.menu.DefaultSubMenu;

import java.util.function.Supplier;

/**
 * PrimeFaces DefaultSubMenu wrapper for AbstractMenuItem
 */
public class PrimefacesSubmenu extends DefaultSubMenu {

    private static final long serialVersionUID = 1L;

    /**
     * The registry entry this wrapper was built from — shared, build-time definition object.
     * Same decision as in {@code PrimefacesMenuItem} (Karte 3379): {@code final} forbids
     * {@code transient} (dead after a deserialization, card 1269), serializing it would drag the
     * build-time {@code SecurityProvider} into the session, and the owning {@code MenuBean}
     * rebuilds the model after a session restore before anything renders.
     */
    @SuppressWarnings("java:S1948") // begruendet am Feld — final + Build-Zeit-Objekt, Modell wird nach Restore neu gebaut
    private final AbstractMenuItem item;

    /** {@code transient} (java:S1948, Karte 3379): re-set by the builder after construction; null after a restore is handled (see PrimefacesMenuItem). */
    private transient I18nProvider i18nProvider;
    private transient Supplier<String> languageSupplier;
    private boolean aktiv;

    public PrimefacesSubmenu(AbstractMenuItem item) {
        this.item = item;
        this.setLabel(item.getTitle());
        this.setIcon(item.getIc());
    }

    /** The entry of the open page lies below (Karte 3087). */
    public boolean isAktiv() {
        return aktiv;
    }

    void setAktiv(boolean aktiv) {
        this.aktiv = aktiv;
    }

    public void setI18nProvider(I18nProvider i18nProvider) {
        this.i18nProvider = i18nProvider;
    }

    public void setLanguageSupplier(Supplier<String> languageSupplier) {
        this.languageSupplier = languageSupplier;
    }

    @Override
    public String getLabel() {
        String title = item.getTitle();
        if (i18nProvider != null && i18nProvider.isI18nEnabled() && languageSupplier != null) {
            String lang = languageSupplier.get();
            if (lang != null && !"de".equals(lang)) {
                return i18nProvider.translate(title, lang);
            }
        }
        return title;
    }

    @Override
    public boolean isRendered() {
        return item.isOn();
    }

    /**
     * Get the menu item implementation
     */
    public MenuItemImpl getMenuItem() {
        if (item instanceof MenuItemImpl) {
            return (MenuItemImpl) item;
        }
        return null;
    }
}
