/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.boot.plugins.jsf;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void fachlicherHinweisBleibtSichtbar() {
        assertEquals("Datei ist zu gross.", FacesMessages.grund(new IllegalArgumentException("Datei ist zu gross.")));
        assertEquals("Ordner fehlt.", FacesMessages.grund(new IOException("Ordner fehlt.")));
        assertEquals("Schon vergeben.", FacesMessages.grund(new EigeneAusnahme("Schon vergeben.", null)));
        assertEquals("Ordner ist nicht leer.", FacesMessages.grund(new UncheckedIOException("Ordner ist nicht leer.", new IOException("/x"))));
        assertEquals("Foto 7 nicht gefunden", FacesMessages.grund(new NoSuchElementException("Foto 7 nicht gefunden")));
        // wrapped, but the sentence is ours
        assertEquals("Vorlage unlesbar.", FacesMessages.grund(new EigeneAusnahme("Vorlage unlesbar.", new IOException("EOF"))));
        // passed on from our own exception
        assertEquals("Import: Zeile 3 ist leer.", FacesMessages.grund(
                new IllegalStateException("Import: Zeile 3 ist leer.", new IllegalArgumentException("Zeile 3 ist leer."))));
    }

    @Test
    void unerwarteteAusnahmeZeigtNurDenNeutralenSatz() {
        Optional<String> leer = Optional.empty();
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(null));
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(new IllegalStateException()));
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(new NullPointerException("Cannot invoke \"x\"")));
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(assertThrows(RuntimeException.class, () -> Integer.valueOf("x"))));
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(assertThrows(NoSuchElementException.class, leer::get)));
        // same general type, but thrown by a library
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(
                assertThrows(IllegalArgumentException.class, () -> UUID.fromString("x"))));
    }

    @Test
    void eingepackterFremderTextBleibtImLog() {
        SQLException db = new SQLException("relation \"kunde\" does not exist");
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(new IllegalStateException("Speichern: " + db.getMessage(), db)));
        assertEquals(FacesMessages.UNERWARTET, FacesMessages.grund(new RuntimeException(db)));
    }

    @Test
    void meldungZumWeitergebenIstUebersetzt() {
        FacesMessages.setUebersetzer(t -> "[" + t + "]");
        try {
            FacesMessage m = FacesMessages.uebersetzteMeldung(FacesMessage.SEVERITY_ERROR, "Betrag nicht verstanden: x", null);
            assertEquals("[Betrag nicht verstanden: x]", m.getSummary());
        } finally {
            FacesMessages.setUebersetzer(UnaryOperator.identity());
        }
    }

    private static final class EigeneAusnahme extends RuntimeException {
        private EigeneAusnahme(String text, Throwable ursache) {
            super(text, ursache);
        }
    }
}
