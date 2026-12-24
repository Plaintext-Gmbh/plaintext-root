/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.seeds;

import ch.plaintext.modules.ModulApi;

import java.util.List;

/**
 * Karte 3190: result of reading the translation files ({@code i18n/*.csv}) of all modules, published once per start on
 * the bus with {@code ExecutionScope.APPLICATION}. Also published without contradictions, so that a listener notices
 * when one was resolved; not published when a file could not be read, because the result would be incomplete.
 *
 * <p>Not {@code Art.EREIGNIS}: Flow would offer it as a process trigger, and a process could use nothing of it.
 *
 * @param contradictions German texts for which files disagree about the translation, in stable order
 */
@ModulApi(art = ModulApi.Art.DTO, seit = "3.196.0")
public record I18nSeedsRead(List<Contradiction> contradictions) {

    /**
     * One German text with different translations into one language.
     *
     * @param label    German text (the key)
     * @param language target language, e.g. {@code fr}
     * @param sources  every file with this text; the first one applies
     */
    public record Contradiction(String label, String language, List<Source> sources) {
    }

    /**
     * What one file says.
     *
     * @param module jar without version, e.g. {@code plaintext-z-board}; empty if the file does not come from a jar
     * @param file   file name, e.g. {@code board.csv}
     * @param text   translation
     */
    public record Source(String module, String file, String text) {
    }
}
