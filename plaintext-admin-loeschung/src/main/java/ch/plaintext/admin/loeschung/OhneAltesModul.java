/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Karte 2588: der Lösch-Lebenszyklus ist aus {@code ch.plaintext:plaintext-modul-loeschung} in die Hülle gezogen.
 * Solange eine Instanz das alte Modul noch lädt (Lader, {@code loader.path}: gleicher Klassenlader), tritt die Hülle
 * zurück: keine Beans, kein Menü, keine Doppelung von {@code /nosec/konto-verlaengern} oder {@code loeschungDienst}.
 * Beide arbeiten auf derselben Tabelle {@code loeschung_mandant} und denselben Einstellungen {@code plaintext.loeschung.*};
 * wer das Modul aus {@code auswahl.yaml} nimmt, hat nach dem Neustart den Stand unverändert in der Hülle.
 * Auf jeder Klasse mit {@code @Component}, {@code @Configuration} oder {@code @MenuAnnotation} (die Hülle scannt
 * {@code ch.plaintext} ganz, eine Auto-Konfiguration allein hielte die Beans nicht zurück).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ConditionalOnMissingClass(OhneAltesModul.ALTES_MODUL)
public @interface OhneAltesModul {

    /** Eine Klasse des alten Moduls; per Name, damit die Hülle nicht an das Modul hängt. */
    String ALTES_MODUL = "ch.plaintext.loeschung.LoeschungDienst";
}
