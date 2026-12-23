/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.i18n.web;

import ch.plaintext.i18n.service.I18nService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Karte 3060: was der CSV-Import je Zeile tut, zählt und meldet. */
class I18nExportControllerImportTest {

    private final I18nService i18nService = mock(I18nService.class);
    private final I18nExportController controller = new I18nExportController(i18nService);

    @BeforeEach
    void alsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", "n/a", AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
    }

    @AfterEach
    void abmelden() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void zaehltUndMeldetJeZeile() {
        when(i18nService.saveTranslation("Kaputt", "en", "Broken")).thenThrow(new IllegalStateException("DB weg"));
        when(i18nService.saveTranslation("Stumm", "en", "Silent")).thenThrow(new IllegalStateException());
        String csv = String.join("\n",
                "defaultLabel;languageCode;translatedText",
                "",
                "# Kommentar",
                "Name;en;Name; mit Semikolon",
                "zu;kurz",
                ";en;ohne Label",
                "ohne Sprache; ;Text",
                "Kaputt;en;Broken",
                "Stumm;en;Silent",
                "defaultLabel;en;nur Zeile 1 ist die Kopfzeile",
                "Leer;fr;");

        ResponseEntity<I18nExportController.ImportResult> antwort = controller.importCsv(
                new MockMultipartFile("file", "i18n.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)));

        assertEquals(HttpStatus.OK, antwort.getStatusCode());
        assertEquals(new I18nExportController.ImportResult(3, 5, List.of(
                "Line 5: expected 3 columns, got 2",
                "Line 6: defaultLabel and languageCode must not be empty",
                "Line 7: defaultLabel and languageCode must not be empty",
                "Line 8: DB weg",
                "Line 9: null")), antwort.getBody());
        verify(i18nService).saveTranslation("Name", "en", "Name; mit Semikolon");
        verify(i18nService).saveTranslation("Kaputt", "en", "Broken");
        verify(i18nService).saveTranslation("Stumm", "en", "Silent");
        verify(i18nService).saveTranslation("defaultLabel", "en", "nur Zeile 1 ist die Kopfzeile");
        verify(i18nService).saveTranslation("Leer", "fr", "");
        verifyNoMoreInteractions(i18nService);
    }

    @Test
    void leereDateiWirdAbgelehnt() {
        ResponseEntity<I18nExportController.ImportResult> antwort =
                controller.importCsv(new MockMultipartFile("file", new byte[0]));

        assertEquals(HttpStatus.BAD_REQUEST, antwort.getStatusCode());
        assertEquals(new I18nExportController.ImportResult(0, 0, List.of("File is empty")), antwort.getBody());
    }

    @Test
    void leseabbruchMeldetDenStandBisDahin() {
        when(i18nService.saveTranslation(any(), any(), any())).thenReturn(null);
        MockMultipartFile datei = new MockMultipartFile("file", "x".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public InputStream getInputStream() {
                return new InputStream() {
                    private final byte[] inhalt = "a;en;b\nzu;kurz\n".getBytes(StandardCharsets.UTF_8);
                    private int pos;

                    @Override
                    public int read() throws IOException {
                        if (pos == inhalt.length) {
                            throw new IOException("Leitung weg");
                        }
                        return inhalt[pos++];
                    }

                    @Override
                    public int read(byte[] ziel, int ab, int laenge) throws IOException {
                        ziel[ab] = (byte) read();
                        return 1;
                    }
                };
            }
        };

        ResponseEntity<I18nExportController.ImportResult> antwort = controller.importCsv(datei);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, antwort.getStatusCode());
        assertEquals(new I18nExportController.ImportResult(1, 1, List.of("Error reading file: Leitung weg")), antwort.getBody());
    }
}
