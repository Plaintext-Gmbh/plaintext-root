/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.arch;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Card 3197: a module shows its elements in a calendar through {@code VerbindungsQuelle}, not through an
 * {@code ExternalCalendarProvider} of its own. The old way stays valid for whoever uses it today, but nobody new joins.
 * See {@code docs/CONNECTIONS.md} in root.
 *
 * <p>What it does not see: a direct link between two modules through a new contract of their own.</p>
 */
@AnalyzeClasses(packages = "ch.plaintext", importOptions = ImportOption.DoNotIncludeTests.class)
class PlaintextVerbindungenTest {

    /** By name: the type lives in {@code plaintext-z-kalenderhost-api}, which root does not know. */
    private static final String ALTER_WEG = "ch.plaintext.kalender.ExternalCalendarProvider";

    /**
     * May only get shorter. Time tracking and appointment booking keep the old way, {@code KalenderVerbindungen} brings
     * connections into the calendar.
     */
    static final Set<String> BESTAND = Set.of(
            "ch.plaintext.zeiterfassung.kalender.ZeiterfassungKalenderProvider",
            "ch.plaintext.terminbuchung.StudioKalender",
            "ch.plaintext.kalenderhost.KalenderVerbindungen");

    @ArchTest
    static final ArchRule neueKalenderquellenGehenUeberVerbindungen = noClasses()
            .that(DescribedPredicate.describe("nicht zum Bestand gehören", (JavaClass k) -> !BESTAND.contains(k.getName())))
            .should().implement(DescribedPredicate.describe(ALTER_WEG, (JavaClass t) -> ALTER_WEG.equals(t.getName())))
            .allowEmptyShould(true)
            .because("neue Quellen für den Kalender VerbindungsQuelle umsetzen, siehe docs/CONNECTIONS.md in plaintext-root (Karte 3197)");
}
