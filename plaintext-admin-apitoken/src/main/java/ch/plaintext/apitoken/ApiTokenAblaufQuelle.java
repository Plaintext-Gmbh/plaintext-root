/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.apitoken;

import ch.plaintext.I18nProvider;
import ch.plaintext.boot.deeplink.DeepLinkService;
import ch.plaintext.freigabe.FreigabeScope;
import ch.plaintext.settings.ISettingsService;
import ch.plaintext.verbindung.VerbindungsAngebot;
import ch.plaintext.verbindung.VerbindungsKontext;
import ch.plaintext.verbindung.VerbindungsQuelle;
import ch.plaintext.verbindung.VerbundenesElement;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Publishes the expiry dates of a person's own API tokens, e.g. for their calendar (card 3194, contract
 * {@code docs/CONNECTIONS.md}). Personal only: whoever reads must be the owner, in the tenant of the token.
 *
 * <p>Each token gives two all-day elements, one ahead of time and one on the day it expires. The offer names how far
 * ahead, because a calendar knows only one reminder for all its events. Runs without a signed-in user.</p>
 */
@Component
public class ApiTokenAblaufQuelle implements VerbindungsQuelle {

    static final String TYP = "api-token";
    private static final String REF = "ablauf-";
    private static final List<Integer> VORLAUF_TAGE = List.of(30, 14, 7);
    private static final ZoneId ZONE = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter DATUM = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter ZEIT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Never selects token_hash or jti. Service tokens renew themselves, nobody needs a reminder for them. */
    private static final String SQL = """
            SELECT t.id, t.token_name, t.scope, t.expires_at, t.created_at, t.last_used_at, u.vorname, u.nachname
              FROM api_token t JOIN my_user_entity u ON u.id = t.user_id
             WHERE u.username = ? AND t.mandat = ? AND t.expires_at IS NOT NULL
               AND t.invalidated = FALSE AND COALESCE(t.deleted, FALSE) = FALSE
               AND COALESCE(t.description, '') NOT LIKE 'Service-Token%'
             ORDER BY t.id""";

    private final JdbcTemplate jdbc;
    private final DeepLinkService links;
    private final ObjectProvider<I18nProvider> i18n;
    private final ObjectProvider<ISettingsService> einstellungen;
    private final String appName;

    public ApiTokenAblaufQuelle(JdbcTemplate jdbc, DeepLinkService links, ObjectProvider<I18nProvider> i18n,
                                ObjectProvider<ISettingsService> einstellungen,
                                @Value("${spring.application.name:plaintext}") String appName) {
        this.jdbc = jdbc;
        this.links = links;
        this.i18n = i18n;
        this.einstellungen = einstellungen;
        this.appName = appName;
    }

    private record Token(long id, String name, String zugriff, ZonedDateTime ablauf, ZonedDateTime erstellt,
                         ZonedDateTime verwendet, String person) {
    }

    @Override
    public String typ() {
        return TYP;
    }

    @Override
    public String bezeichnung() {
        return "API Tokens";
    }

    @Override
    public List<VerbindungsAngebot> angebote(String mandat, String person) {
        String sprache = sprache(person);
        return VORLAUF_TAGE.stream().map(tage -> new VerbindungsAngebot(REF + tage,
                text("Ablauf meiner API-Tokens, Erinnerung %1 Tage vorher", sprache, String.valueOf(tage)),
                FreigabeScope.PERSOENLICH)).toList();
    }

    @Override
    public List<VerbundenesElement> elemente(String ref, VerbindungsKontext k) {
        Integer tage = VORLAUF_TAGE.stream().filter(t -> (REF + t).equals(ref)).findFirst().orElse(null);
        if (tage == null || !k.person().equals(k.leserPerson()) || !k.mandat().equals(k.leserMandat())) {
            return List.of();
        }
        String sprache = sprache(k.person());
        String app = app(k.mandat());
        LocalDate heute = LocalDate.now(ZONE);
        List<VerbundenesElement> elemente = new ArrayList<>();
        for (Token t : jdbc.query(SQL, (rs, zeile) -> token(rs, k.person()), k.person(), k.mandat())) {
            LocalDate ablauf = t.ablauf().toLocalDate();
            if (ablauf.isBefore(heute)) {
                continue;
            }
            String name = t.name() == null ? text("Unbenannt", sprache) : t.name();
            String beschreibung = beschreibung(t, name, app, k.mandat(), sprache);
            String link = links.buildRelativeLink(TYP, k.mandat(), String.valueOf(t.id()));
            LocalDate vorher = ablauf.minusDays(tage);
            if (t.erstellt() == null || vorher.isAfter(t.erstellt().toLocalDate())) {
                elemente.add(element(t.id() + "-" + tage, vorher, text("API-Token %1 läuft am %2 ab (%3)", sprache, name,
                        DATUM.format(ablauf), app), beschreibung, link));
            }
            elemente.add(element(String.valueOf(t.id()), ablauf, text("API-Token %1 läuft ab (%2)", sprache, name, app),
                    beschreibung, link));
        }
        return elemente;
    }

    private static VerbundenesElement element(String ref, LocalDate tag, String titel, String beschreibung, String link) {
        return new VerbundenesElement(ref, titel, tag.atStartOfDay(ZONE).toInstant(),
                tag.plusDays(1).atStartOfDay(ZONE).toInstant(), true, false, beschreibung, link,
                Integer.toHexString((titel + tag + beschreibung).hashCode()));
    }

    private String beschreibung(Token t, String name, String app, String mandat, String sprache) {
        return String.join("\n",
                "Token: " + name,
                "App: " + app,
                text("Mandat", sprache) + ": " + mandat,
                text("Person", sprache) + ": " + t.person(),
                text("Gültig bis", sprache) + ": " + ZEIT.format(t.ablauf()),
                text("Zugriff", sprache) + ": " + (t.zugriff() == null ? text("unbekannt", sprache) : t.zugriff()),
                text("Erstellt", sprache) + ": " + (t.erstellt() == null ? text("unbekannt", sprache) : DATUM.format(t.erstellt())),
                // the day is enough: with the time every use would change the entry
                text("Zuletzt verwendet", sprache) + ": " + (t.verwendet() == null ? text("Noch nie", sprache) : DATUM.format(t.verwendet())),
                "",
                text("Token erneuern oder, wenn er nicht mehr gebraucht wird, invalidieren.", sprache));
    }

    private static Token token(ResultSet rs, String person) throws SQLException {
        String name = Stream.of(rs.getString("vorname"), rs.getString("nachname"))
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(" "));
        return new Token(rs.getLong("id"), rs.getString("token_name"), rs.getString("scope"), zeit(rs.getTimestamp("expires_at")),
                zeit(rs.getTimestamp("created_at")), zeit(rs.getTimestamp("last_used_at")), name.isEmpty() ? person : name);
    }

    /** The columns hold the local time of the server, see {@link ApiTokenService}. */
    private static ZonedDateTime zeit(Timestamp t) {
        return t == null ? null : t.toInstant().atZone(ZONE);
    }

    private String app(String mandat) {
        ISettingsService s = einstellungen.getIfAvailable();
        String name = s == null ? null : s.getString("branding.app.name", mandat);
        return name == null || name.isBlank() ? appName : name;
    }

    private String sprache(String person) {
        I18nProvider p = i18n.getIfAvailable();
        return p == null ? "de" : p.languageOf(person);
    }

    private String text(String muster, String sprache, String... werte) {
        I18nProvider p = i18n.getIfAvailable();
        String s = p == null ? muster : p.translate(muster, sprache);
        for (int i = werte.length; i > 0; i--) { // the token name is free text and may contain %2 itself, so it goes in last
            s = s.replace("%" + i, werte[i - 1]);
        }
        return s;
    }
}
