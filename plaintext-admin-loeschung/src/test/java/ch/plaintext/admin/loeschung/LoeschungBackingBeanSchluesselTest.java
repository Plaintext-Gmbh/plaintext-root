/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.admin.loeschung;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import jakarta.faces.context.ExternalContext;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Karte 3173: the key of the clicked row comes from the browser, so only an open row of the list may be hit. */
class LoeschungBackingBeanSchluesselTest {

    private final LoeschungDienst dienst = mock(LoeschungDienst.class);
    private final PlaintextSecurity security = mock(PlaintextSecurity.class);
    private final LoeschungBackingBean bean = new LoeschungBackingBean(dienst, new LoeschungProperties(), security);
    private final FacesContext faces = mock(FacesContext.class);

    @Test
    void fremderUndGeloeschterMandantBleibenUnberuehrt() {
        for (String schluessel : List.of("fremd", "weg")) {
            bean.setBestaetigung(schluessel);
            klick(schluessel, bean::anfragenBySchluessel, bean::kuendigenBySchluessel, bean::kuendigungZurueckBySchluessel,
                    bean::ausnehmenBySchluessel, bean::offboardingBySchluessel);
        }

        verify(dienst, never()).frageAn(any(), any());
        verify(dienst, never()).kuendigung(any(), any());
        verify(dienst, never()).ausnehmen(any(), anyBoolean());
        verify(dienst, never()).offboarding(any(), any());
        verify(faces, times(10)).validationFailed();
    }

    @Test
    void trifftDenMitgeschicktenMandanten() {
        klick("b", bean::kuendigenBySchluessel);

        verify(dienst).kuendigung(eq("b"), any(Instant.class));
    }

    @Test
    void ausnehmenSetztDasZielDesKnopfsAuchAusVeraltetemTab() {
        klick("geschuetzt|true", bean::ausnehmenBySchluessel);
        verify(dienst).ausnehmen("geschuetzt", true);
        verify(dienst, never()).ausnehmen(any(), eq(false));

        klick("geschuetzt|false", bean::ausnehmenBySchluessel);
        verify(dienst).ausnehmen("geschuetzt", false);
    }

    @Test
    void ausnehmenOhneZielOderFremdTutNichts() {
        for (String schluessel : List.of("b", "b|", "b|ja", "fremd|true", "weg|true")) {
            klick(schluessel, bean::ausnehmenBySchluessel);
        }
        verify(dienst, never()).ausnehmen(any(), anyBoolean());
        verify(faces, times(5)).validationFailed();
    }

    private void klick(String schluessel, Runnable... aktionen) {
        when(security.ifGranted("ROLE_ROOT")).thenReturn(true);
        List<LoeschungDienst.Uebersicht> liste = List.of(zeile("a", false, null), zeile("b", false, null),
                zeile("geschuetzt", true, null), zeile("weg", false, Instant.EPOCH));
        when(dienst.uebersicht(any())).thenReturn(liste);
        ExternalContext ext = mock(ExternalContext.class);
        when(faces.getExternalContext()).thenReturn(ext);
        when(ext.getRequestParameterMap()).thenReturn(Map.of(ZeilenSchluessel.PARAM, schluessel));
        try (MockedStatic<FacesContext> statisch = mockStatic(FacesContext.class)) {
            statisch.when(FacesContext::getCurrentInstance).thenReturn(faces);
            for (Runnable aktion : aktionen) {
                aktion.run();
            }
        }
    }

    private static LoeschungDienst.Uebersicht zeile(String kunde, boolean ausgenommen, Instant geloescht) {
        return new LoeschungDienst.Uebersicht(
                new LoeschungSpeicher.Zeile(kunde, Instant.EPOCH, null, null, null, null, ausgenommen, geloescht, ""),
                1, null, Optional.empty());
    }
}
