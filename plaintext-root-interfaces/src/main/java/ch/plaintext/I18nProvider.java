/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext;

import ch.plaintext.modules.ModulApi;

import java.util.List;

/**
 * Interface for providing i18n translation support.
 * <p>
 * This interface allows optional integration of translation capabilities.
 * If no implementation is found in the Spring context, the system will use default German labels.
 * If an implementation is present, it will be consulted to translate labels into the target language.
 * </p>
 *
 * @author plaintext.ch
 * @since 1.65.0
 */
@ModulApi(art = ModulApi.Art.SCHNITTSTELLE, stabilitaet = ModulApi.Stabilitaet.STABIL)
public interface I18nProvider {

    /**
     * Translates a default label into the target language.
     *
     * @param defaultLabel the original label text (typically in German)
     * @param targetLanguage the ISO language code (e.g., "de", "en", "fr", "it")
     * @return the translated label, or the defaultLabel if no translation is available
     */
    String translate(String defaultLabel, String targetLanguage);

    /**
     * Translates a finished message in which values already stand, e.g. {@code Mandat 'x' erstellt.} with the entry
     * {@code Mandat '%1' erstellt.} (Karte 3189). An unknown message comes back unchanged and is not noted as a gap:
     * it may contain names.
     *
     * @param message the German message
     * @param targetLanguage the ISO language code
     * @return the translated message, or the message itself
     */
    default String translateMessage(String message, String targetLanguage) {
        return message;
    }

    /**
     * The language a person has chosen in their profile, for texts written while somebody else or nobody is signed in,
     * e.g. an in-app notification.
     *
     * @param username login name of the person
     * @return the ISO language code; {@code "de"} without a choice or for an unknown person
     */
    default String languageOf(String username) {
        return "de";
    }

    /**
     * Checks if i18n translation is enabled.
     *
     * @return true if translations are active, false to use default labels
     */
    boolean isI18nEnabled();

    /**
     * Returns the list of available language codes.
     *
     * @return list of ISO language codes (e.g., ["de", "en", "fr", "it"])
     */
    List<String> getAvailableLanguages();
}
