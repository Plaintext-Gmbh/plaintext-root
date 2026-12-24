/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

import java.util.function.UnaryOperator;

/** Karte 3189: {@link FacesMessages} is static and lives below this module, so the translation hangs itself in there. */
@Component
class FacesMessagesUebersetzung implements SmartInitializingSingleton, DisposableBean {

    private final ObjectProvider<I18nEL> i18n;

    FacesMessagesUebersetzung(ObjectProvider<I18nEL> i18n) {
        this.i18n = i18n;
    }

    @Override
    public void afterSingletonsInstantiated() {
        FacesMessages.setUebersetzer(text -> i18n.getObject().meldung(text));
    }

    @Override
    public void destroy() {
        FacesMessages.setUebersetzer(UnaryOperator.identity());
    }
}
