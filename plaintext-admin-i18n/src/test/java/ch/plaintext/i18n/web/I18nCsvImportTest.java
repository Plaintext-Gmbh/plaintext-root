/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.i18n.service.I18nService;
import jakarta.faces.application.FacesMessage;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.primefaces.event.FileUploadEvent;
import org.primefaces.model.file.UploadedFile;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Upload of a translation file: which lines are saved, which count as skipped (Karte 3060). */
@ExtendWith(MockitoExtension.class)
class I18nCsvImportTest {

    @Mock
    private I18nService i18nService;
    @InjectMocks
    private I18nBackingBean bean;

    @Test
    void zaehltGespeicherteUndUebersprungeneZeilen() throws Exception {
        byte[] csv = """
                defaultLabel;languageCode;translatedText
                # comment

                Save;de;Speichern
                 "Say ""hi\""" ; en ; "a;b"
                only;two
                ;de;no label
                Broken;fr;Kaputt
                """.getBytes(StandardCharsets.UTF_8);
        UploadedFile datei = mock(UploadedFile.class);
        when(datei.getSize()).thenReturn((long) csv.length);
        when(datei.getInputStream()).thenReturn(new ByteArrayInputStream(csv));
        FileUploadEvent event = mock(FileUploadEvent.class);
        when(event.getFile()).thenReturn(datei);
        lenient().doThrow(new IllegalStateException("db")).when(i18nService).saveTranslation("Broken", "fr", "Kaputt");

        try (MockedStatic<FacesMessages> meldungen = mockStatic(FacesMessages.class)) {
            bean.handleCsvImport(event);
            meldungen.verify(() -> FacesMessages.meldung(FacesMessage.SEVERITY_INFO, "Import abgeschlossen",
                    "2 importiert, 3 übersprungen"));
        }

        verify(i18nService).saveTranslation("Save", "de", "Speichern");
        verify(i18nService).saveTranslation("Say \"hi\"", "en", "a;b");
        verify(i18nService).saveTranslation("Broken", "fr", "Kaputt");
        verify(i18nService).getAllTranslations();
        verifyNoMoreInteractions(i18nService);
    }
}
