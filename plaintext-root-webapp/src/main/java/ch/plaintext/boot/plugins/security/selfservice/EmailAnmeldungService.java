/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.security.selfservice;

import ch.plaintext.boot.plugins.security.service.MyUserDetailsService;
import ch.plaintext.anmeldung.AnmeldeWege.Weg;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.Setter;
import ch.plaintext.boot.plugins.adresse.AdressenService;
import ch.plaintext.SystemMailSender;
import ch.plaintext.anmeldung.AnmeldeRahmen.Anbieter;
import ch.plaintext.anmeldung.AnmeldeRahmen.Vorhaben;
import ch.plaintext.arch.AllowRawScheduled;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.security.model.MyUserEntity;
import ch.plaintext.boot.plugins.security.persistence.MyUserRepository;
import ch.plaintext.mailtemplate.IMailTemplateProvider;
import ch.plaintext.mailtemplate.IMailTemplateProvider.RenderedMail;
import ch.plaintext.settings.ISetupConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Karte 3156: sign in with a six-digit code or the link of the same mail. The visitor does not need to know whether an
 * account exists: a known address signs in, a new one gets its account when code or link is redeemed.
 *
 * <p>Two switches of the whole application (Root → Einstellungen, Karte 3388) decide who gets a mail: the way
 * «E-Mail-Adresse» for every open account, whatever its tenant, «self-registration» for new addresses. The page shows the
 * same for all of them, and the mail leaves in the background, so neither text nor duration tells whether an account exists.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
@AllowRawScheduled // System guard: hourly cleanup of expired sign-ins, like HashedOneTimeTokenService
public class EmailAnmeldungService {

    static final String VORLAGE = "auth.anmelde-code";
    /** Stands for the name of the provider until it is known whether subject (plain text) or body (HTML) shows it. */
    private static final String ANBIETER = "{anbieter}";
    private static final Duration TAG = Duration.ofDays(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailAnmeldungRepository repository;
    private final EmailAnmeldungProperties properties;
    private final MyUserRepository userRepository;
    private final RegistrationService registrationService;
    private final SelfServiceProperties selfServiceProperties;
    private final ISetupConfigService setupConfigService;
    private final IMailTemplateProvider mailTemplateProvider;
    private final ObjectProvider<SystemMailSender> systemMailSenderProvider;

    /** Karte 3280, absent in tests that build the service by hand. */
    @Setter(onMethod_ = @Autowired(required = false))
    private AdressenService adressen;

    public enum Start { GESENDET, ZU_VIELE, TAGESGRENZE, VERSAND_GESTOERT }

    public enum Pruefung { OK, FALSCH, GESPERRT, ABGELAUFEN, BENUTZT, NICHT_MOEGLICH }

    /** @param vorgang secret for the session of the asking browser, {@code null} unless {@link Start#GESENDET} */
    public record Gestartet(Start start, String vorgang) {
    }

    /** @param username set for {@link Pruefung#OK}; @param versuche tries left for {@link Pruefung#FALSCH} */
    public record Geprueft(Pruefung pruefung, String username, String ziel, int versuche) {
        static Geprueft nur(Pruefung p) {
            return new Geprueft(p, null, null, 0);
        }
    }

    /**
     * @param alterVorgang secret of the previous mail of this browser, may be {@code null}
     * @param basis        own address of the instance, never from the request
     * @param uebersetzer  replaces {@code {{German text}}} by the language of the page
     */
    @Transactional
    public Gestartet starten(String email, String alterVorgang, Anbieter anbieter, Vorhaben vorhaben, String basis,
                             UnaryOperator<String> uebersetzer) {
        SystemMailSender sender = systemMailSenderProvider.getIfAvailable();
        Long mailkonto = setupConfigService.getSystemMailAccountId();
        // True for every address, therefore it may be said
        if (sender == null || mailkonto == null || basis.isBlank()) {
            log.warn("E-Mail-Anmeldung: kein Versand möglich (Mailmodul: {}, Systemkonto: {}, eigene Adresse: {})",
                    sender != null, mailkonto != null, !basis.isBlank());
            return new Gestartet(Start.VERSAND_GESTOERT, null);
        }
        Instant now = Instant.now();
        if (repository.countByEmailAndIssuedAtAfter(email, now.minus(properties.getFenster())) >= properties.getMaxMails()) {
            return new Gestartet(Start.ZU_VIELE, null);
        }
        if (repository.countByEmailAndIssuedAtAfter(email, now.minus(TAG)) >= properties.getMaxMailsProTag()) {
            return new Gestartet(Start.TAGESGRENZE, null);
        }
        if (alterVorgang != null) {
            repository.beenden(hash(alterVorgang), now);
        }
        String vorgang = geheimnis();
        String link = geheimnis();
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        EmailAnmeldung a = new EmailAnmeldung();
        a.setVorgangHash(hash(vorgang));
        a.setCodeHash(hash(vorgang + ":" + code)); // salted: six digits alone would be found in the table in no time
        a.setLinkHash(hash(link));
        a.setEmail(email);
        if (vorhaben != null) {
            a.setTitel(vorhaben.titel());
            a.setZeilen(String.join("\n", vorhaben.zeilen()));
            a.setZiel(vorhaben.ziel());
        }
        a.setIssuedAt(now);
        a.setExpiresAt(now.plus(properties.getGueltig()));
        repository.save(a);

        RenderedMail mail = mail(anbieter, vorhaben, code, basis + "/anmelden/link?token=" + link, uebersetzer);
        if (darfAnmelden(email)) {
            Thread.startVirtualThread(() -> senden(sender, mailkonto, email, mail));
        } else {
            log.info("E-Mail-Anmeldung: keine Mail an {} (Konto gesperrt oder nur OpenID, Weg E-Mail-Adresse bzw. Selbstregistrierung aus)", Log.mail(email));
        }
        return new Gestartet(Start.GESENDET, vorgang);
    }

    @Transactional(readOnly = true)
    public Optional<EmailAnmeldung> vorgang(String vorgang) {
        return sucheVorgang(vorgang);
    }

    private Optional<EmailAnmeldung> sucheVorgang(String vorgang) {
        return vorgang == null ? Optional.empty() : repository.findByVorgangHash(hash(vorgang));
    }

    @Transactional(readOnly = true)
    public Optional<EmailAnmeldung> link(String token) {
        return sucheLink(token);
    }

    private Optional<EmailAnmeldung> sucheLink(String token) {
        return token == null ? Optional.empty() : repository.findByLinkHash(hash(token));
    }

    /** State of a sign-in without changing it. */
    public Pruefung stand(EmailAnmeldung a) {
        if (a.getConsumedAt() != null) {
            return Pruefung.BENUTZT;
        }
        if (!a.getExpiresAt().isAfter(Instant.now())) {
            return Pruefung.ABGELAUFEN;
        }
        return Pruefung.OK;
    }

    @Transactional
    public Geprueft mitCode(String vorgang, String code) {
        EmailAnmeldung a = sucheVorgang(vorgang).orElse(null);
        if (a == null) {
            return Geprueft.nur(Pruefung.ABGELAUFEN);
        }
        if (stand(a) != Pruefung.OK) {
            return Geprueft.nur(stand(a));
        }
        if (repository.zaehleVersuch(a.getId(), properties.getMaxVersuche(), Instant.now()) != 1) {
            return Geprueft.nur(Pruefung.GESPERRT);
        }
        byte[] erwartet = a.getCodeHash().getBytes(StandardCharsets.UTF_8);
        byte[] ist = hash(vorgang + ":" + (code == null ? "" : code.replaceAll("\\D", ""))).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(erwartet, ist)) {
            int uebrig = properties.getMaxVersuche() - a.getVersuche() - 1;
            return uebrig <= 0 ? Geprueft.nur(Pruefung.GESPERRT) : new Geprueft(Pruefung.FALSCH, null, null, uebrig);
        }
        return darfAnmelden(a.getEmail()) ? einloesen(a) : Geprueft.nur(Pruefung.NICHT_MOEGLICH);
    }

    /** Only from the button of the page the link opens: mail programs and scanners fetch links on their own. */
    @Transactional
    public Geprueft mitLink(String token) {
        EmailAnmeldung a = sucheLink(token).orElse(null);
        if (a == null) {
            return Geprueft.nur(Pruefung.ABGELAUFEN);
        }
        if (stand(a) != Pruefung.OK) {
            return Geprueft.nur(stand(a));
        }
        return darfAnmelden(a.getEmail()) ? einloesen(a) : Geprueft.nur(Pruefung.NICHT_MOEGLICH);
    }

    private Geprueft einloesen(EmailAnmeldung a) {
        if (repository.einloesen(a.getId(), Instant.now()) != 1) {
            return Geprueft.nur(Pruefung.BENUTZT);
        }
        if (userRepository.findByUsername(a.getEmail()) == null) {
            registrationService.kontoOhnePasswort(a.getEmail(), mandat());
        }
        return new Geprueft(Pruefung.OK, a.getEmail(), a.getZiel(), 0);
    }

    /** The one rule for sending and redeeming; what the kind of account allows comes from {@link MyUserDetailsService#darf}. */
    public boolean darfAnmelden(String email) {
        MyUserEntity user = userRepository.findByUsername(email);
        String derAdresse = adressen == null ? null : adressen.mandatDesRequests();
        return user == null ? setupConfigService.isSelfRegistrationEnabled(mandat())
                : MyUserDetailsService.darf(user, Weg.EMAIL) && user.getMandat() != null && setupConfigService.isMagicLinkEnabled(user.getMandat())
                && (derAdresse == null || adressen.darfZu(user, user.getRoles(), derAdresse));
    }

    /** Tenant of the page: new accounts belong to it, and the mail carries its name. */
    private String mandat() {
        return adressen == null ? selfServiceProperties.getDefaultMandat() : adressen.oeffentlichesMandat();
    }

    private RenderedMail mail(Anbieter anbieter, Vorhaben vorhaben, String code, String link, UnaryOperator<String> uebersetzer) {
        String auswahl = vorhaben == null ? "" : "<p style=\"margin:0 0 16px\"><b>" + text(vorhaben.titel()) + "</b><br>"
                + String.join("<br>", vorhaben.zeilen().stream().map(EmailAnmeldungService::text).toList()) + "</p>";
        String absender = String.join(", ", Stream.of(anbieter.name(), anbieter.adresse(), anbieter.telefon())
                .filter(s -> s != null && !s.isBlank()).map(EmailAnmeldungService::text).toList());
        // Entscheid Daniel (Karte 3156): the code is not in the subject, a locked phone shows subjects
        RenderedMail roh = mailTemplateProvider.render(mandat(), VORLAGE,
                uebersetzer.apply("{{Ihre Anmeldung bei}}") + " " + ANBIETER, uebersetzer.apply(MAIL),
                Map.of("anbieter", ANBIETER, "code", code.substring(0, 3) + " " + code.substring(3), "link", text(link),
                        "minuten", String.valueOf(properties.getGueltig().toMinutes()), "auswahl", auswahl,
                        "absender", absender, "farbe", farbe()));
        // The name is plain text in the subject and HTML in the body
        return new RenderedMail(roh.betreff().replace(ANBIETER, anbieter.name().replaceAll("[\\r\\n]+", " ")),
                roh.body().replace(ANBIETER, text(anbieter.name())));
    }

    private String farbe() {
        return properties.getMailFarbe().matches("#[0-9a-fA-F]{6}") ? properties.getMailFarbe() : "#2E7D32";
    }

    private static void senden(SystemMailSender sender, Long mailkonto, String email, RenderedMail mail) {
        try {
            if (sender.sendSystemMail(mailkonto, email, mail.betreff(), mail.body(), true)) {
                log.info("E-Mail-Anmeldung: Mail gesendet an {}", Log.mail(email));
            } else {
                log.warn("E-Mail-Anmeldung: Mail an {} konnte nicht gesendet werden", Log.mail(email));
            }
        } catch (RuntimeException e) {
            log.warn("E-Mail-Anmeldung: Versand an {} fehlgeschlagen: {}", Log.mail(email), e.getMessage());
        }
    }

    /** Addresses are personal data, also those of visitors who never came back. The limit per day needs them for a day. */
    @Scheduled(cron = "0 5 * * * *")
    @Transactional
    public void aufraeumen() {
        repository.loescheAbgelaufene(Instant.now().minus(TAG));
    }

    static String hash(String klartext) {
        return SelfServiceTokenHash.sha256Hex(klartext);
    }

    private static String geheimnis() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String text(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s, "UTF-8");
    }

    /** HTML with inline styles only, mail programs drop everything else. No fixed colours for text and background: dark mode. */
    private static final String MAIL = """
            <div style="max-width:560px;margin:0 auto;padding:24px 16px;font:17px/1.5 'Segoe UI',system-ui,-apple-system,Arial,sans-serif">
            <p style="margin:0 0 24px;font-weight:600">{anbieter}</p>
            <p style="margin:0 0 16px">{{Guten Tag}}</p>
            <p style="margin:0 0 4px">{{Ihr Code zum Anmelden:}}</p>
            <p style="margin:0 0 20px;font-size:36px;font-weight:700;letter-spacing:3px">{code}</p>
            {auswahl}
            <p style="margin:0 0 12px">{{Oder ohne Abtippen:}}</p>
            <p style="margin:0 0 16px"><a href="{link}" style="display:inline-block;padding:14px 32px;border-radius:8px;background:{farbe};color:#ffffff;font-weight:600;text-decoration:none">{{Anmelden}}</a></p>
            <p style="margin:0 0 24px;font-size:15px">{{Code und Knopf gelten nur einmal. Gültigkeit in Minuten:}} {minuten}</p>
            <hr style="border:0;border-top:1px solid #9a9bab;margin:0 0 16px">
            <p style="margin:0 0 12px;font-size:15px">{{Sie haben das nicht angefordert? Dann löschen Sie diese E-Mail, es passiert nichts. Geben Sie den Code niemandem weiter.}}</p>
            <p style="margin:0;font-size:15px">{absender}</p>
            </div>
            """;
}
