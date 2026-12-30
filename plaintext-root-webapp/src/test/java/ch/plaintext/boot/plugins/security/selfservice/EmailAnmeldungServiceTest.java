/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.ParameterizedTest;
import static org.mockito.Mockito.after;
import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeRahmen.Anbieter;
import ch.plaintext.anmeldung.AnmeldeRahmen.Vorhaben;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Geprueft;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Gestartet;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Pruefung;
import ch.plaintext.boot.plugins.security.selfservice.EmailAnmeldungService.Start;
import ch.plaintext.mailtemplate.IMailTemplateProvider;
import ch.plaintext.mailtemplate.IMailTemplateProvider.RenderedMail;
import ch.plaintext.settings.ISetupConfigService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Rules of the sign-in by e-mail code without a database; the way through the pages is in {@code EmailAnmeldungIT}. */
class EmailAnmeldungServiceTest {

    private static final String EMAIL = "neu@beispiel.ch";
    private static final String BASIS = "https://beispiel.ch";
    private static final String VORGANG = "vorgang";
    private static final String CODE = "123456";

    private final EmailAnmeldungRepository repository = mock();
    private final EmailAnmeldungProperties properties = new EmailAnmeldungProperties();
    private final MyUserRepository users = mock();
    private final RegistrationService registration = mock();
    private final SelfServiceProperties selfService = new SelfServiceProperties();
    private final ISetupConfigService setup = mock();
    private final IMailTemplateProvider vorlagen = mock();
    private final ObjectProvider<SystemMailSender> senderProvider = mock();
    private final SystemMailSender sender = mock();
    private final EmailAnmeldungService service = new EmailAnmeldungService(repository, properties, users, registration,
            selfService, setup, vorlagen, senderProvider);

    @BeforeEach
    void allesErlaubt() {
        when(senderProvider.getIfAvailable()).thenReturn(sender);
        when(setup.getSystemMailAccountId()).thenReturn(7L);
        when(setup.isSelfRegistrationEnabled(any())).thenReturn(true);
        when(sender.sendSystemMail(any(), any(), any(), any(), anyBoolean())).thenReturn(true);
        when(repository.zaehleVersuch(any(), anyInt(), any())).thenReturn(1);
        when(repository.einloesen(any(), any())).thenReturn(1);
        when(vorlagen.render(any(), any(), anyString(), anyString(), any())).thenAnswer(a -> {
            String body = a.getArgument(3);
            Map<String, String> werte = a.getArgument(4);
            for (Map.Entry<String, String> e : werte.entrySet()) {
                body = body.replace("{" + e.getKey() + "}", e.getValue());
            }
            return new RenderedMail(a.getArgument(2), body);
        });
    }

    private Gestartet starten(String alterVorgang, Anbieter anbieter, Vorhaben vorhaben) {
        return service.starten(EMAIL, alterVorgang, anbieter, vorhaben, BASIS, UnaryOperator.identity());
    }

    private Gestartet starten() {
        return starten(null, new Anbieter("Salon", null, null), null);
    }

    private EmailAnmeldung offen() {
        EmailAnmeldung a = new EmailAnmeldung();
        a.setId(1L);
        a.setEmail(EMAIL);
        a.setZiel("/termin");
        a.setCodeHash(EmailAnmeldungService.hash(VORGANG + ":" + CODE));
        a.setExpiresAt(Instant.now().plus(Duration.ofMinutes(5)));
        when(repository.findByVorgangHash(EmailAnmeldungService.hash(VORGANG))).thenReturn(Optional.of(a));
        when(repository.findByLinkHash(EmailAnmeldungService.hash("link"))).thenReturn(Optional.of(a));
        return a;
    }

    @Test
    void ohneMailkontoKeineAnmeldung() {
        when(setup.getSystemMailAccountId()).thenReturn(null);
        assertEquals(new Gestartet(Start.VERSAND_GESTOERT, null), starten());
        verify(repository, never()).save(any());
    }

    @Test
    void grenzenJeAdresse() {
        when(repository.countByEmailAndIssuedAtAfter(eq(EMAIL), any())).thenReturn(5L);
        assertEquals(Start.ZU_VIELE, starten().start());
        when(repository.countByEmailAndIssuedAtAfter(eq(EMAIL), any())).thenReturn(0L, 20L);
        assertEquals(Start.TAGESGRENZE, starten().start());
        verify(repository, never()).save(any());
    }

    @Test
    void mailTraegtCodeUndLinkGespeichertSindNurPruefwerte() {
        Gestartet g = starten("alt", new Anbieter("Haar & Bart\r\nBcc: x", "Gasse 1", null),
                new Vorhaben("<Schnitt>", List.of("Fr 10:00", "50.-"), "/termin"));

        assertEquals(Start.GESENDET, g.start());
        verify(repository).beenden(eq(EmailAnmeldungService.hash("alt")), any());
        ArgumentCaptor<EmailAnmeldung> gespeichert = ArgumentCaptor.captor();
        verify(repository).save(gespeichert.capture());
        EmailAnmeldung a = gespeichert.getValue();
        assertEquals(EmailAnmeldungService.hash(g.vorgang()), a.getVorgangHash());
        assertEquals("Fr 10:00\n50.-", a.getZeilen());
        assertEquals("/termin", a.getZiel());

        ArgumentCaptor<String> betreff = ArgumentCaptor.captor();
        ArgumentCaptor<String> body = ArgumentCaptor.captor();
        verify(sender, timeout(5000)).sendSystemMail(eq(7L), eq(EMAIL), betreff.capture(), body.capture(), eq(true));
        assertEquals("{{Ihre Anmeldung bei}} Haar & Bart Bcc: x", betreff.getValue());
        assertTrue(body.getValue().contains("Haar &amp; Bart"));
        assertTrue(body.getValue().contains("&lt;Schnitt&gt;"));
        assertFalse(body.getValue().contains("{anbieter}"));
        String code = zwischen(body.getValue(), "letter-spacing:3px\">", "</p>").replace(" ", "");
        assertEquals(EmailAnmeldungService.hash(g.vorgang() + ":" + code), a.getCodeHash());
        String token = zwischen(body.getValue(), "/anmelden/link?token=", "\"");
        assertEquals(EmailAnmeldungService.hash(token), a.getLinkHash());
    }

    @Test
    void ohneSelbstregistrierungGleicheAntwortAberKeineMail() {
        when(setup.isSelfRegistrationEnabled(any())).thenReturn(false);
        assertEquals(Start.GESENDET, starten().start());
        verify(sender, never()).sendSystemMail(anyLong(), any(), any(), any(), anyBoolean());
    }

    @Test
    void richtigerCodeLegtNeuesKontoAn() {
        offen();
        assertEquals(new Geprueft(Pruefung.OK, EMAIL, "/termin", 0), service.mitCode(VORGANG, "123 456"));
        verify(registration).kontoOhnePasswort(EMAIL, selfService.getDefaultMandat());
    }

    @Test
    void falscherCodeZaehltVersucheHerunter() {
        EmailAnmeldung a = offen();
        assertEquals(new Geprueft(Pruefung.FALSCH, null, null, 4), service.mitCode(VORGANG, "000000"));
        a.setVersuche(4);
        assertEquals(Pruefung.GESPERRT, service.mitCode(VORGANG, null).pruefung());
        when(repository.zaehleVersuch(any(), anyInt(), any())).thenReturn(0);
        assertEquals(Pruefung.GESPERRT, service.mitCode(VORGANG, CODE).pruefung());
        verify(repository, never()).einloesen(any(), any());
    }

    @Test
    void richtigerCodeOeffnetKeinKontoOhneAnmeldeLink() {
        offen();
        MyUserEntity user = new MyUserEntity();
        user.setMandat("salon");
        when(users.findByUsername(EMAIL)).thenReturn(user);
        assertEquals(Pruefung.NICHT_MOEGLICH, service.mitCode(VORGANG, CODE).pruefung());
        assertEquals(Pruefung.FALSCH, service.mitCode(VORGANG, "000000").pruefung(), "only the right code tells");
        when(setup.isMagicLinkEnabled("salon")).thenReturn(true);
        assertEquals(Pruefung.OK, service.mitCode(VORGANG, CODE).pruefung());
        verify(registration, never()).kontoOhnePasswort(any(), any());
    }

    /** Karte 3425: sending and redeeming follow one rule, whichever way it answers; a locked account never gets in. */
    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void versandUndEinloesenNachDerselbenRegel(boolean nurOpenId, boolean gesperrt) {
        MyUserEntity user = new MyUserEntity();
        user.setMandat("salon");
        user.setPasswordless(nurOpenId);
        user.setGesperrt(gesperrt);
        when(users.findByUsername(EMAIL)).thenReturn(user);
        when(setup.isMagicLinkEnabled("salon")).thenReturn(true);
        boolean darf = MyUserDetailsService.darf(user, Weg.EMAIL);
        assertFalse(gesperrt && darf);

        assertEquals(Start.GESENDET, starten().start(), "the page never tells");
        verify(sender, darf ? timeout(5000) : after(300).never()).sendSystemMail(any(), any(), any(), any(), anyBoolean());
        offen();
        Pruefung erwartet = darf ? Pruefung.OK : Pruefung.NICHT_MOEGLICH;
        assertEquals(erwartet, service.mitCode(VORGANG, CODE).pruefung());
        assertEquals(erwartet, service.mitLink("link").pruefung());
    }

    @Test
    void unbekanntAbgelaufenOderBenutzt() {
        assertEquals(Pruefung.ABGELAUFEN, service.mitCode(null, CODE).pruefung());
        assertEquals(Pruefung.ABGELAUFEN, service.mitLink("fremd").pruefung());
        assertTrue(service.vorgang(null).isEmpty());
        assertTrue(service.link(null).isEmpty());
        EmailAnmeldung a = offen();
        a.setExpiresAt(Instant.now().minusSeconds(1));
        assertEquals(Pruefung.ABGELAUFEN, service.mitCode(VORGANG, CODE).pruefung());
        a.setConsumedAt(Instant.now());
        assertEquals(Pruefung.BENUTZT, service.mitLink("link").pruefung());
    }

    @Test
    void linkGiltNurEinmal() {
        offen();
        when(repository.einloesen(any(), any())).thenReturn(1, 0);
        assertEquals(Pruefung.OK, service.mitLink("link").pruefung());
        Geprueft zweites = service.mitLink("link");
        assertNotEquals(Pruefung.OK, zweites.pruefung());
        assertNull(zweites.username());
    }

    @Test
    void aufraeumenLoeschtErstNachEinemTag() {
        service.aufraeumen();
        ArgumentCaptor<Instant> grenze = ArgumentCaptor.captor();
        verify(repository).loescheAbgelaufene(grenze.capture());
        assertTrue(Duration.between(grenze.getValue(), Instant.now()).toHours() >= 24);
    }

    private static String zwischen(String text, String vor, String nach) {
        int start = text.lastIndexOf(vor);
        assertTrue(start >= 0, vor + " fehlt");
        start += vor.length();
        return text.substring(start, text.indexOf(nach, start));
    }
}
