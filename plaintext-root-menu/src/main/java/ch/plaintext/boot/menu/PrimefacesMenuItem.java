/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.menu;

import ch.plaintext.I18nProvider;
import org.primefaces.model.menu.DefaultMenuItem;

import java.util.function.Supplier;

/**
 * PrimeFaces DefaultMenuItem wrapper for AbstractMenuItem
 */
public class PrimefacesMenuItem extends DefaultMenuItem {

    private static final long serialVersionUID = 1L;

    /**
     * The registry entry this wrapper was built from — a shared, application-scoped definition
     * object (build-time only, e.g. the visibility check with its {@code SecurityProvider}).
     * {@code transient} is impossible: the field is {@code final}, and a final transient field is
     * dead after a deserialization (house rule, card 1269). Serializing the definition object is
     * not an option either: its concrete subclass holds the build-time {@code SecurityProvider}.
     * Not a session-state risk: the owning {@code MenuBean} rebuilds the whole model lazily after
     * a session restore (Karte 3379), so a deserialized wrapper is never rendered. If session
     * persistence is switched on regardless, the write fails loudly with
     * {@code NotSerializableException} instead of silently damaging anything.
     */
    @SuppressWarnings("java:S1948") // begruendet am Feld — final + Build-Zeit-Objekt, Modell wird nach Restore neu gebaut
    private final AbstractMenuItem item;

    /**
     * {@code transient} (java:S1948, Karte 3379): both are re-set by the {@code MenuModelBuilder}
     * right after construction; after a session restore they are {@code null} and {@link #getValue()}
     * falls back to the untranslated title (the null checks are already there). Display only, the
     * model is rebuilt before use anyway.
     */
    private transient I18nProvider i18nProvider;
    private transient Supplier<String> languageSupplier;
    private boolean aktiv;

    public PrimefacesMenuItem(AbstractMenuItem item) {
        this.item = item;
        this.setValue(item.getTitle());
        this.setUrl(item.getCommand());
        this.setIcon(item.getIc());
    }

    /** The entry of the open page (Karte 3087). */
    public boolean isAktiv() {
        return aktiv;
    }

    void setAktiv(boolean aktiv) {
        this.aktiv = aktiv;
    }

    /** The registry entry, {@code null} for any other kind of item. */
    MenuItemImpl getMenuItem() {
        return item instanceof MenuItemImpl m ? m : null;
    }

    /** The registered link; {@link #getUrl()} may show another one ({@link MenuLinkZiel}). */
    String getCommandLink() {
        return item.getCommand();
    }

    public void setI18nProvider(I18nProvider i18nProvider) {
        this.i18nProvider = i18nProvider;
    }

    public void setLanguageSupplier(Supplier<String> languageSupplier) {
        this.languageSupplier = languageSupplier;
    }

    @Override
    public Object getValue() {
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
}
