/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.jsf;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

/** Karte 2666: eine Meldung ohne Detail darf im Growl (showDetail) nicht doppelt erscheinen. */
class FacesMessagesTest {

    private FacesMessage melde(Runnable aufruf) {
        FacesContext ctx = mock(FacesContext.class);
        try (MockedStatic<FacesContext> st = mockStatic(FacesContext.class)) {
            st.when(FacesContext::getCurrentInstance).thenReturn(ctx);
            aufruf.run();
        }
        ArgumentCaptor<FacesMessage> captor = ArgumentCaptor.forClass(FacesMessage.class);
        verify(ctx).addMessage(isNull(), captor.capture());
        return captor.getValue();
    }

    @Test
    void ohneDetailWirdDieSummaryNichtAlsDetailWiederholt() {
        FacesMessage m = melde(() -> FacesMessages.info("Gespeichert"));
        assertEquals("Gespeichert", m.getSummary());
        assertEquals("", m.getDetail());
        assertEquals("", melde(() -> FacesMessages.warn("w")).getDetail());
        assertEquals("", melde(() -> FacesMessages.error("e")).getDetail());
        assertEquals("", melde(() -> FacesMessages.meldung(FacesMessage.SEVERITY_INFO, "x", null)).getDetail());
    }

    @Test
    void echtesDetailBleibt() {
        FacesMessage m = melde(() -> FacesMessages.error("Fehler", "Datei zu gross"));
        assertEquals("Fehler", m.getSummary());
        assertEquals("Datei zu gross", m.getDetail());
    }
}
