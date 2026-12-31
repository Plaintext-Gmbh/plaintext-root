/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.cron;

import ch.plaintext.PlaintextSecurity;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.table.PagingVorgabe;
import ch.plaintext.boot.table.TableColumn;
import ch.plaintext.boot.utils.TimeUtil;
import ch.plaintext.boot.web.Meldung;
import ch.plaintext.boot.web.Tabelle;
import ch.plaintext.boot.web.Tabelle.Filter;
import ch.plaintext.boot.web.Tabelle.Spalte;
import ch.plaintext.boot.web.Tabellen;
import it.sauronsoftware.cron4j.SchedulingPattern;
import jakarta.servlet.http.HttpSession;
import org.ocpsoft.prettytime.PrettyTime;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The scheduled jobs, a page without JSF (Karte 3448, docs/ui/THYMELEAF_PAGES.md). ROOT sees every tenant, everybody else the own one.
 * Menu entry: {@link CronMenu}.
 */
@Controller
@RequestMapping("/cron.html")
public class CronSeite {

    private static final String ADRESSE = "/cron.html";
    private static final DateTimeFormatter ZEIT = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm").withZone(ZoneId.of("Europe/Zurich"));
    /** Session attribute: rows of jobs that are not loaded stay hidden unless asked for (card 1521). */
    static final String VERWAISTE_ZEIGEN = CronSeite.class.getName() + ".verwaisteZeigen";

    private final CronController cronController;
    private final PlaintextSecurity plaintextSecurity;
    private final Tabellen tabellen;
    private final Tabelle<Zeile> tabelle;

    /** One job of one tenant as the table shows it. */
    public record Zeile(String name, String titel, boolean global, String mandat, String bereich, String ausdruck, boolean aktiv, boolean autostart,
                        boolean laeuft, int prozent, Date letzter, int zaehler, int dauer, Date naechster) {

        public String letzterText() {
            return zeit(letzter);
        }

        public String naechsterText() {
            return zeit(naechster);
        }

        public String wann() {
            return naechster == null ? "-" : new PrettyTime(new Date()).setLocale(Locale.GERMAN).format(naechster);
        }

        private static String zeit(Date wann) {
            return wann == null ? "" : ZEIT.format(wann.toInstant());
        }
    }

    public CronSeite(CronController cronController, PlaintextSecurity plaintextSecurity, Tabellen tabellen) {
        this.cronController = cronController;
        this.plaintextSecurity = plaintextSecurity;
        this.tabellen = tabellen;
        this.tabelle = new Tabelle<>("cron", PagingVorgabe.aus(),
                Spalte.wert(new TableColumn("name", "Name", 132), Zeile::titel).mitFilter(Filter.TEXT).eigeneZelle(),
                Spalte.wert(new TableColumn("mandat", "Mandant", 75), Zeile::mandat).mitFilter(Filter.TEXT).nur(this::istRoot),
                Spalte.wert(new TableColumn("bereich", "Bereich", 80), Zeile::bereich),
                Spalte.wert(new TableColumn("ausfuehrung", "Ausführung", 114), Zeile::ausdruck).eigeneZelle(),
                Spalte.wert(new TableColumn("letzter", "Letzter Lauf", 84), Zeile::letzter).eigeneZelle(),
                Spalte.wert(new TableColumn("zaehler", "Zähler", 72), Zeile::zaehler).eigeneZelle().nichtAmTelefon(),
                Spalte.wert(new TableColumn("dauer", "Letzte Dauer (s)", 65), Zeile::dauer).eigeneZelle().nichtAmTelefon(),
                Spalte.wert(new TableColumn("naechster", "Nächster Lauf", 84), Zeile::naechster).eigeneZelle(),
                Spalte.wert(new TableColumn("autostart", "Autostart", 88), Zeile::autostart).eigeneZelle(),
                Spalte.wert(new TableColumn("aktiv", "Aktiv", 52), Zeile::aktiv).eigeneZelle());
    }

    /** Before every display and every action, besides the page access guard. */
    @ModelAttribute
    void nurAdmin() {
        if (!plaintextSecurity.ifGranted("ROLE_ADMIN") && !istRoot()) {
            throw new AccessDeniedException("ADMIN or ROOT only");
        }
    }

    // ---------- show ----------

    /** @param ausdruck expression typed into the open dialog, not saved: the page answers with its next runs */
    @GetMapping
    String zeige(@RequestParam(required = false) String bearbeiten, @RequestParam(required = false) String mandat, @RequestParam(required = false) String ausdruck,
                 HttpSession sitzung, Model model) {
        if (bearbeiten != null) {
            CronConfigEntity cron = cron(bearbeiten, mandat);
            dialog(cron, ausdruck == null ? Objects.requireNonNullElse(cron.getCronExpression(), "") : ausdruck, model);
        }
        return seite(sitzung, model);
    }

    private String seite(HttpSession sitzung, Model model) {
        List<Zeile> zeilen = crons().stream().map(CronSeite::zeile).toList();
        List<CronConfigEntity> verwaiste = verwaiste();
        model.addAttribute("tabelle", tabellen.sicht(tabelle, zeilen)).addAttribute("laeuftEiner", zeilen.stream().anyMatch(Zeile::laeuft))
                .addAttribute("root", istRoot()).addAttribute("verwaiste", verwaiste)
                .addAttribute("verwaisteZeigen", Boolean.TRUE.equals(sitzung.getAttribute(VERWAISTE_ZEIGEN)));
        return "cron/cron";
    }

    private static void dialog(CronConfigEntity cron, String ausdruck, Model model) {
        String fehler = pruefe(ausdruck);
        List<String> naechste = fehler == null ? laeufe(ausdruck, 5).stream().map(TimeUtil::getDateTimeAsStringWochentag).toList() : List.of();
        model.addAttribute("cron", cron).addAttribute("ausdruck", ausdruck).addAttribute("fehler", fehler).addAttribute("naechste", naechste);
    }

    private static String pruefe(String ausdruck) {
        if (ausdruck.isBlank()) {
            return "Wert ist nicht gesetzt";
        }
        return SchedulingPattern.validate(ausdruck) ? null : "Wert ist nicht gültig";
    }

    private static Zeile zeile(CronConfigEntity c) {
        SuperCron lauf = c.getCron();
        String bereich = switch (c.getScope()) {
            case null -> "-";
            case APPLICATION -> "Application";
            case MANDAT -> "Mandat";
            case PERSOENLICH -> "Persönlich";
        };
        return new Zeile(c.getCronName(), c.getDisplayName(), c.isGlobal(), c.getMandat(), bereich, c.getCronExpression(), c.isEnabled(), c.isStartup(),
                lauf != null && lauf.isRunning(), c.getPercente(), lauf == null ? null : lauf.getLastRun(), lauf == null ? 0 : lauf.getCounter(),
                lauf == null ? 0 : lauf.getLastSeconds(), naechster(c));
    }

    private static Date naechster(CronConfigEntity c) {
        if (!c.isEnabled() || c.getCronExpression() == null || !SchedulingPattern.validate(c.getCronExpression())) {
            return null; // the table shows a next run only for active jobs
        }
        return laeufe(c.getCronExpression(), 1).stream().findFirst().orElse(null);
    }

    /**
     * The next runs within ten years. Not with {@code Predictor}: it tries every single minute without an end, so a rare expression takes
     * seconds and one that never matches (31 February) keeps the thread busy for ever.
     */
    static List<Date> laeufe(String ausdruck, int anzahl) {
        SchedulingPattern muster = new SchedulingPattern(ausdruck);
        SchedulingPattern tage = new SchedulingPattern(Arrays.stream(ausdruck.split("\\|"))
                .map(teil -> "* * " + teil.trim().split("\\s+", 3)[2]).collect(Collectors.joining("|")));
        ZoneId zone = ZoneId.systemDefault(); // as the scheduler
        ZonedDateTime ende = ZonedDateTime.now(zone).plusYears(10);
        ZonedDateTime zeit = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.MINUTES).plusMinutes(1);
        List<Date> laeufe = new ArrayList<>();
        while (laeufe.size() < anzahl && zeit.isBefore(ende)) {
            long millis = zeit.toInstant().toEpochMilli();
            if (!tage.match(millis)) {
                zeit = zeit.toLocalDate().plusDays(1).atStartOfDay(zone);
                continue;
            }
            if (muster.match(millis)) {
                laeufe.add(new Date(millis));
            }
            zeit = zeit.plusMinutes(1);
        }
        return laeufe;
    }

    // ---------- change ----------

    @PostMapping(params = "aktion=tabelle")
    String einrichten(@RequestParam MultiValueMap<String, String> werte, RedirectAttributes ziel) {
        tabellen.aendere(tabelle, werte, ziel);
        return "redirect:" + ADRESSE;
    }

    @PostMapping(params = "aktion=verwaiste")
    String verwaisteAusblenden(@RequestParam(defaultValue = "false") boolean ausblenden, HttpSession sitzung) {
        sitzung.setAttribute(VERWAISTE_ZEIGEN, !ausblenden);
        return "redirect:" + ADRESSE;
    }

    @PostMapping(params = "aktion=speichern")
    String speichern(@RequestParam String name, @RequestParam String mandat, @RequestParam String ausdruck, HttpSession sitzung,
                     RedirectAttributes ziel, Model model) {
        CronConfigEntity cron = cron(name, mandat);
        if (pruefe(ausdruck) != null) { // saved, it would switch the job off (CronController.schedule)
            dialog(cron, ausdruck, model);
            return seite(sitzung, model);
        }
        cron.setCronExpression(ausdruck);
        cronController.save(cron);
        if (cron.isEnabled()) {
            cronController.unschedule(cron);
            cronController.schedule(cron);
        }
        return zurueck(Meldung.info(FacesMessages.TITEL_ERFOLG, "Cron wurde gespeichert und neu geplant"), ziel);
    }

    /** @param an the state the switch shows after the click: a stale tab cannot switch the other way */
    @PostMapping(params = "aktion=aktiv")
    String aktiv(@RequestParam String name, @RequestParam String mandat, @RequestParam(defaultValue = "false") boolean an) {
        CronConfigEntity cron = cron(name, mandat);
        if (cron.isEnabled() != an) {
            cron.setEnabled(an);
            cron = cronController.save(cron);
            if (an) {
                cronController.schedule(cron);
            } else {
                cronController.unschedule(cron);
            }
        }
        return "redirect:" + ADRESSE;
    }

    @PostMapping(params = "aktion=autostart")
    String autostart(@RequestParam String name, @RequestParam String mandat, @RequestParam(defaultValue = "false") boolean an) {
        CronConfigEntity cron = cron(name, mandat);
        if (cron.isStartup() != an) {
            cron.setStartup(an);
            cronController.save(cron);
        }
        return "redirect:" + ADRESSE;
    }

    @PostMapping(params = "aktion=starten")
    String starten(@RequestParam String name, @RequestParam String mandat, RedirectAttributes ziel) {
        CronConfigEntity cron = cron(name, mandat);
        if (cron.getCron() != null && cron.getCron().isRunning()) {
            return zurueck(Meldung.fehler(FacesMessages.TITEL_WARNUNG, "Der Cron Job läuft bereits."), ziel);
        }
        try {
            cronController.trigger(name, mandat);
        } catch (RuntimeException e) {
            return zurueck(Meldung.fehler(FacesMessages.TITEL_FEHLER, "Cron Job konnte nicht gestartet werden: " + FacesMessages.grund(e)), ziel);
        }
        return zurueck(Meldung.info("Cron Job wird ausgeführt", "Der Cron Job '" + cron.getDisplayName() + "' wurde manuell gestartet"), ziel);
    }

    private static String zurueck(Meldung meldung, RedirectAttributes ziel) {
        ziel.addFlashAttribute("meldung", meldung);
        return "redirect:" + ADRESSE;
    }

    // ---------- what the person may see ----------

    private boolean istRoot() {
        return plaintextSecurity.ifGranted("root");
    }

    private List<CronConfigEntity> crons() {
        if (istRoot()) {
            return cronController.getCronsMap().values().stream().filter(Objects::nonNull).flatMap(Collection::stream).toList();
        }
        return cronController.getCronsMap().getOrDefault(plaintextSecurity.getMandat(), List.of());
    }

    /** Rows without a loaded cron class, read only: there is deliberately no action on them, {@link #cron} never finds them. */
    private List<CronConfigEntity> verwaiste() {
        String mandat = plaintextSecurity.getMandat();
        return cronController.getVerwaiste().stream().filter(c -> istRoot() || mandat != null && mandat.equals(c.getMandat())).toList();
    }

    /** The only way from a name to a job, out of those the person sees: one of another tenant answers 404. */
    private CronConfigEntity cron(String name, String mandat) {
        return crons().stream().filter(c -> c.getCronName().equals(name) && c.getMandat().equals(mandat)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
