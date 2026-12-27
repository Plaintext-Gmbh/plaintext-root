/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.cron;

import ch.plaintext.PlaintextCron;
import ch.plaintext.PlaintextSecurity;
import ch.plaintext.bus.ExecutionScope;
import it.sauronsoftware.cron4j.Scheduler;
import it.sauronsoftware.cron4j.Task;
import jakarta.inject.Named;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.*;

@Slf4j
@Component
@Named("emadCronController")
public class CronController {

    private static final String GLOBAL = "global";

    @Autowired
    private CronConfigStore cronConfigStore;

    @Autowired
    private CronProperties cronProperties;

    @Autowired
    private ApplicationContext ctx;

    @Autowired
    private PlaintextSecurity plaintextSecurity;

    // required=false + empty default list: a deployment variant can run entirely without PlaintextCron
    // beans (e.g. root-webapp standalone) without context creation failing on an empty collection.
    @Autowired(required = false)
    private List<PlaintextCron> crons = new ArrayList<>();

    private Scheduler scheduler;

    @Getter
    private Map<String, List<CronConfigEntity>> cronsMap = new HashMap<>();

    // Karte 2784: ConcurrentHashMap, weil die Start-Anstoesse in einem eigenen Thread lesen.
    private Map<String, String> cronsId = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Rows in {@code cron_config} whose cron name no loaded {@link SuperCron} carries (card 1521): the
     * module was switched off, the job renamed or removed. They are never scheduled, because
     * scheduling starts from the beans, not from the rows; the view only shows them.
     * A start-up snapshot, recomputed in {@link #init()}.
     */
    private List<CronConfigEntity> verwaiste = List.of();

    /** Karte 2784: true, sobald die Start-Anstoesse durch sind (Tests warten darauf). */
    private volatile boolean startAnstoesseFertig;

    public boolean isStartAnstoesseFertig() {
        return startAnstoesseFertig;
    }

    public List<CronConfigEntity> getVerwaiste() {
        return verwaiste == null ? List.of() : verwaiste;
    }

    /** Karte 3369: Wartezeit vor den Start-Anstoesse, damit die ersten Requests nach dem Start nicht
     * gegen die Start-Crons konkurrieren (auf PROD 8-30 s fuer den ersten Aufruf, gemessen am
     * Rauchtest, waehrend der ReposiliteEinlesenCron ca. 21 s CPU/IO frass). Konfigurierbar, 0 schaltet ab. */
    private long startAnstossVerzoegerungMs = 60_000;

    @org.springframework.beans.factory.annotation.Value("${plaintext.cron.startanstoss-verzoegerung-ms:60000}")
    public void setStartAnstossVerzoegerungMs(long startAnstossVerzoegerungMs) {
        this.startAnstossVerzoegerungMs = startAnstossVerzoegerungMs;
    }

    @EventListener(ApplicationReadyEvent.class)
    void init() {
        cronsMap = createCronsMap();
        verwaiste = findeVerwaiste();
        // Karte 2784: Planen synchron, Start-Anstoesse in einem eigenen Thread. trigger() wartet je
        // Anstoss 500 ms; im ApplicationReadyEvent hielt das die Readiness (health UP) beim
        // app-Start um 48 s auf (94 Anstoesse, Lauf 2779 07.12.2026).
        List<CronConfigEntity> start = planeAlle();
        Thread.ofVirtual().name("cron-startanstoss").start(() -> {
            long bis = System.currentTimeMillis() + startAnstossVerzoegerungMs;
            boolean aktiv = !(ctx instanceof org.springframework.context.ConfigurableApplicationContext c) || c.isActive();
            while (System.currentTimeMillis() < bis && aktiv) {
                try {
                    Thread.sleep(Math.min(1000, bis - System.currentTimeMillis()));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            stosseAn(start);
        });
    }

    private List<CronConfigEntity> findeVerwaiste() {
        Set<String> geladen = new HashSet<>();
        for (PlaintextCron cron : crons) {
            if (cron instanceof SuperCron superCron) {
                geladen.add(superCron.getName());
            }
        }
        List<CronConfigEntity> ret = cronConfigStore.findAll().stream()
                .filter(cfg -> !geladen.contains(cfg.getCronName()))
                .toList();
        if (!ret.isEmpty()) {
            log.info("{} cron_config-Zeilen ohne geladene Cron-Klasse (Modul nicht geladen?), werden nicht "
                    + "geplant: {}", ret.size(), ret.stream().map(CronConfigEntity::getCronName).distinct().toList());
        }
        return ret;
    }

    private Map<String, List<CronConfigEntity>> createCronsMap() {

        Set<String> mandanten = new HashSet<>(plaintextSecurity.getAllMandate());
        mandanten.add(GLOBAL);

        // Defensive: also pick up any mandat that already has a cron_config row.
        // PlaintextSecurity.getAllMandate() has been observed to miss mandants on prod
        // (cause not yet identified) which then silently disables all of their crons.
        // Including stored cron_config mandants closes that gap until the discovery is fixed.
        cronConfigStore.findAll().forEach(cfg -> {
            String m = cfg.getMandat();
            if (m != null && !m.isBlank()) {
                mandanten.add(m);
            }
        });

        Map<String, List<CronConfigEntity>> result = new HashMap<>();
        for (String mandant : mandanten) {
            result.put(mandant, new ArrayList<>());
        }

        log.info("Found mandanten: {}", mandanten);
        log.info("Found {} PlaintextCron beans", crons.size());

        // Create an ordered list of mandanten for time offset calculation
        List<String> orderedMandanten = new ArrayList<>(mandanten);
        orderedMandanten.sort(String::compareTo);

        for (PlaintextCron cron : crons) {
            // At runtime, cron will be a SuperCron due to BeanPostProcessor
            if (!(cron instanceof SuperCron superCron)) {
                log.warn("Skipping bean {} - not a SuperCron instance", cron.getClass().getName());
                continue;
            }

            log.info("Processing cron: {} (scope: {})", superCron.getName(), cron.getScope());

            if (cron.getScope() == ExecutionScope.APPLICATION) {
                CronConfigEntity entity = bestehendeZeile(superCron, GLOBAL)
                        .orElseGet(() -> neueZeile(superCron, GLOBAL));
                result.get(GLOBAL).add(speichereUndVerbinde(entity, superCron, GLOBAL));
            } else {
                ergaenzeJeMandant(superCron, orderedMandanten, result);
            }
        }
        return result;
    }

    private void ergaenzeJeMandant(SuperCron superCron, List<String> orderedMandanten,
                                   Map<String, List<CronConfigEntity>> result) {
        int mandantIndex = 0;
        for (String mandat : orderedMandanten) {
            if (GLOBAL.equals(mandat)) {
                continue;
            }
            CronConfigEntity entity = bestehendeZeile(superCron, mandat).orElse(null);
            if (entity == null) {
                entity = neueZeile(superCron, mandat);
                // Apply time offset for non-global crons to prevent parallel execution. New rows only:
                // an adopted row carries its own expression, the offset has long been baked in there
                // (or was set by hand). Applying it again would shift the time further with every rename.
                entity.setCronExpression(applyTimeOffset(entity.getCronExpression(), mandantIndex));
            }
            //clone - get a new wrapped instance using bean name (prototype scope)
            String beanName = superCron.getBeanName();
            if (beanName == null) {
                log.error("Bean name is null for cron: {}", superCron.getName());
                continue;
            }

            SuperCron newSuperCron = (SuperCron) ctx.getBean(beanName, PlaintextCron.class);
            result.get(mandat).add(speichereUndVerbinde(entity, newSuperCron, mandat));
            mandantIndex++;
        }
    }

    /** The stored row, or the one adopted from an old proxy name. */
    private Optional<CronConfigEntity> bestehendeZeile(SuperCron superCron, String mandat) {
        return cronConfigStore.findByCronNameAndMandat(superCron.getName(), mandat)
                .or(() -> adoptLegacyProxyRow(superCron, mandat));
    }

    private CronConfigEntity neueZeile(SuperCron superCron, String mandat) {
        CronConfigEntity entity = createCronConfigEntity(superCron);
        entity.setCronName(superCron.getName());
        entity.setMandat(mandat);
        return entity;
    }

    private CronConfigEntity speichereUndVerbinde(CronConfigEntity entity, SuperCron cron, String mandat) {
        CronConfigEntity gespeichert = cronConfigStore.save(entity);
        gespeichert.setCron(cron);
        gespeichert.getCron().setState(gespeichert);
        gespeichert.getCron().setMandant(mandat);
        gespeichert.getCron().loadFromEntity(); // Load counter, lastRun, etc. from DB
        return gespeichert;
    }

    /**
     * Adopts the existing row of the same job stored under an old proxy name instead of creating a
     * new one with the code defaults.
     * <p>
     * The reason is card 574: on 03.08.2026 the stored name changed from the CGLIB proxy name
     * ({@code X$$SpringCGLIB$$0}) to the class name. Because the lookup here was exact only, a new
     * row with code defaults was created for every job and tenant — 99 rows across 14 jobs were
     * orphaned, and 22 deliberately disabled startup runs were switched on again. It surfaced as a
     * flood of mail, not as an error: startup was green, the settings simply no longer applied.
     * <p>
     * The row is <em>renamed</em>, not copied. That preserves not only
     * {@code enabled}/{@code startup}/{@code cronExpression} but also the id, the counter and the
     * last run — and no second dead record is left behind.
     *
     * @return the adopted row (already set to the new name), or empty
     */
    private Optional<CronConfigEntity> adoptLegacyProxyRow(SuperCron superCron, String mandat) {
        Optional<CronConfigEntity> legacy = cronConfigStore.findLegacyProxyRow(superCron.getName(), mandat);
        legacy.ifPresent(e -> {
            log.info("Cron {} / {}: uebernehme Bestandszeile '{}' (id {}) statt neuer Zeile mit Defaults "
                            + "— enabled={}, startup={}, expression={}",
                    superCron.getName(), mandat, e.getCronName(), e.getId(),
                    e.isEnabled(), e.isStartup(), e.getCronExpression());
            e.setCronName(superCron.getName());
        });
        return legacy;
    }

    private CronConfigEntity createCronConfigEntity(SuperCron superCron){
        CronConfigEntity ret = new CronConfigEntity();
        // The job decides if it has an opinion; otherwise the application-wide default applies.
        Boolean jobEnabled = superCron.isEnabledByDefault();
        Boolean jobStartup = superCron.isStartupByDefault();
        ret.setEnabled(jobEnabled != null ? jobEnabled : cronProperties.isDefaultEnabled());
        ret.setStartup(jobStartup != null ? jobStartup : cronProperties.isDefaultStartup());
        // Use the default cron expression from the cron job itself
        ret.setCronExpression(superCron.getDefaultCronExpression());
        return ret;
    }

    public void scheduleTheMap() {
        stosseAn(planeAlle());
    }

    /** Plant alle aktiven Crons und liefert die, die beim Start einmal angestossen werden. */
    private List<CronConfigEntity> planeAlle() {
        log.info("CronController.scheduleTheMap() starting...");

        // 3) Schedule the crons
        scheduler = new Scheduler();
        scheduler.start();

        List<CronConfigEntity> allCrons = new ArrayList<>();
        for (List<CronConfigEntity> list : cronsMap.values()) {
            allCrons.addAll(list);
        }
        List<CronConfigEntity> start = new ArrayList<>();
        for (CronConfigEntity real : allCrons) {
            if(!real.isEnabled()){
                continue;
            }
            schedule(real);
            if(real.isStartup()){
                start.add(real);
            }
        }

        log.info("scheduleTheMap.init() completed. Initialized {} cron jobs, {} start trigger(s)", allCrons.size(), start.size());
        return start;
    }

    /** Stoesst die Start-Crons nacheinander an; ein Fehler haelt die uebrigen nicht auf. */
    void stosseAn(List<CronConfigEntity> start) {
        for (CronConfigEntity real : start) {
            // Geschlossener Kontext (Testlauf vorbei, Herunterfahren): nicht weiter anstossen.
            if (ctx instanceof org.springframework.context.ConfigurableApplicationContext c && !c.isActive()) {
                log.info("Start-Anstoesse abgebrochen: Kontext geschlossen");
                return;
            }
            try {
                trigger(real.getCronName(), real.getMandat());
            } catch (RuntimeException e) {
                log.error("Start-Anstoss fehlgeschlagen: '{}' (mandant: {})", real.getCronName(), real.getMandat(), e);
            }
        }
        startAnstoesseFertig = true;
        log.info("Start-Anstoesse fertig: {}", start.size());
    }

    public void unschedule(CronConfigEntity entity){
        scheduler.deschedule(cronsId.get(entity.getCronName() + entity.getMandat()));
    }

    public void schedule(CronConfigEntity entity){
        String cronExpression = entity.getCronExpression();
        String cronName = entity.getCronName();
        String mandant = entity.getMandat();

        try {
            // Validate and potentially fix the cron expression
            cronExpression = validateAndFixCronExpression(cronExpression, cronName, mandant);

            String id = scheduler.schedule(cronExpression, entity.getCron());
            cronsId.put(cronName + mandant, id);

            log.info("Successfully scheduled cron '{}' for mandant '{}' with pattern: {}",
                    cronName, mandant, cronExpression);
        } catch (Exception e) {
            // Use fallback: disabled cron that never runs (31st of December at 23:59)
            String fallbackExpression = "59 23 31 12 2";
            log.error("FAILED to schedule cron '{}' for mandant '{}' with pattern '{}'. " +
                    "Using fallback pattern '{}' (effectively disabled). " +
                    "cron4j requires 5 fields: 'minute hour dayOfMonth month dayOfWeek'. " +
                    "Example: '0 6 * * *' (daily at 6:00). Error: {}",
                    cronName, mandant, cronExpression, fallbackExpression, e.getMessage());

            try {
                String id = scheduler.schedule(fallbackExpression, entity.getCron());
                cronsId.put(cronName + mandant, id);
                log.warn("Cron '{}' for mandant '{}' scheduled with fallback pattern '{}' (disabled)",
                        cronName, mandant, fallbackExpression);

                // Update the entity with the fallback expression
                entity.setCronExpression(fallbackExpression);
                entity.setEnabled(false);
                cronConfigStore.save(entity);
            } catch (Exception fallbackException) {
                log.error("Failed to schedule even with fallback pattern for '{}' (mandant: {}): {}",
                        cronName, mandant, fallbackException.getMessage());
                // Don't throw - just skip this cron
            }
        }
    }

    /**
     * Applies a time offset to a cron expression to stagger execution across tenants.
     * This prevents all tenants from running the same cron job simultaneously.
     *
     * @param expression The original cron expression
     * @param offsetMinutes Number of minutes to offset (typically mandant index * 2)
     * @return Modified cron expression with time offset
     */
    private String applyTimeOffset(String expression, int offsetMinutes) {
        if (expression == null || expression.trim().isEmpty() || offsetMinutes == 0) {
            return expression;
        }

        // Apply 2-minute offset per mandant to stagger execution
        int minuteOffset = offsetMinutes * 2;

        String[] fields = expression.trim().split("\\s+");
        if (fields.length != 5) {
            // Can't reliably modify non-standard patterns
            log.warn("Cannot apply time offset to non-standard cron pattern with {} fields: {}",
                    fields.length, expression);
            return expression;
        }

        // Parse the minute field (first field in cron4j format)
        String minuteField = fields[0];

        try {
            // Only modify simple numeric minute values, not patterns like */15
            if (minuteField.matches("\\d+")) {
                int originalMinute = Integer.parseInt(minuteField);
                int newMinute = (originalMinute + minuteOffset) % 60;
                fields[0] = String.valueOf(newMinute);

                String modifiedExpression = String.join(" ", fields);
                log.info("Applied {}-minute offset to cron pattern '{}' -> '{}'",
                        minuteOffset, expression, modifiedExpression);
                return modifiedExpression;
            }
        } catch (NumberFormatException e) {
            log.debug("Could not parse minute field '{}' for offset: {}", minuteField, e.getMessage());
        }

        return expression;
    }

    /**
     * Validates and potentially fixes common cron expression issues.
     * cron4j uses 5 fields: minute hour dayOfMonth month dayOfWeek
     * Spring/Quartz use 6 fields: second minute hour dayOfMonth month dayOfWeek
     */
    private String validateAndFixCronExpression(String expression, String cronName, String mandant) {
        if (expression == null || expression.trim().isEmpty()) {
            log.warn("Empty cron expression for '{}' (mandant: {}), using default '0 0 * * *'",
                    cronName, mandant);
            return "0 0 * * *";
        }

        String[] fields = expression.trim().split("\\s+");

        if (fields.length == 6) {
            // Looks like a Quartz/Spring pattern (with seconds field)
            // Remove the first field (seconds) to convert to cron4j format
            String converted = String.join(" ", Arrays.copyOfRange(fields, 1, 6));
            log.warn("Cron '{}' (mandant: {}) uses 6-field pattern (Spring/Quartz format): '{}'. " +
                    "Automatically converting to cron4j 5-field format by removing seconds: '{}'. " +
                    "Please update the configuration to use the correct format.",
                    cronName, mandant, expression, converted);
            return converted;
        }

        if (fields.length != 5) {
            log.error("Cron '{}' (mandant: {}) has {} fields but cron4j requires exactly 5 fields " +
                    "(minute hour dayOfMonth month dayOfWeek). Pattern: '{}'",
                    cronName, mandant, fields.length, expression);
        }

        return expression;
    }

    public CronConfigEntity save(CronConfigEntity entity) {
        SuperCron cronRef = entity.getCron();
        CronConfigEntity ret = cronConfigStore.save(entity);
        ret.setCron(cronRef);
        return ret;
    }

    public void trigger(String name, String mandat) {
        String taskId = cronsId.get(name + mandat);

        if (taskId == null) {
            log.error("Cannot trigger cron '{}' for mandant '{}': No task ID found in cronsId map. " +
                    "Available keys: {}", name, mandat, cronsId.keySet());
            throw new IllegalStateException("Cron task ID not found for: " + name + " (mandant: " + mandat + ")");
        }

        Task task = scheduler.getTask(taskId);
        if (task == null) {
            log.error("Cannot trigger cron '{}' for mandant '{}': Task not found in scheduler for ID '{}'. " +
                    "This might indicate the cron was not properly scheduled.", name, mandat, taskId);
            throw new IllegalStateException("Cron task not found in scheduler: " + name + " (mandant: " + mandat + ")");
        }

        log.info("=== MANUAL TRIGGER START ===");
        log.info("Triggering cron '{}' for mandant '{}' (taskId: {})", name, mandat, taskId);
        log.info("Task class: {}", task.getClass().getName());

        // Find the entity for this cron
        CronConfigEntity entity = findCronEntity(name, mandat);

        try {
            scheduler.launch(task);
            log.info("Cron '{}' for mandant '{}' launch completed", name, mandat);

            // Wait a bit for the async task to complete
            try {
                Thread.sleep(500);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }

            // Save the updated statistics to the database
            if (entity != null) {
                // Sync from SuperCron (in-memory) to Entity fields
                entity.syncFromCron();

                // Save to DB (this returns a detached entity without @Transient SuperCron!)
                cronConfigStore.save(entity);

                // The original entity still has the SuperCron reference, and it already has
                // the updated values from ende() which were synced above
                log.info("Saved cron statistics: counter={}, lastRun={}",
                        entity.getCounter(), entity.getLastRun());
            } else {
                log.error("Entity is NULL - cannot save statistics!");
            }
        } catch (Exception e) {
            log.error("ERROR during cron execution for '{}' (mandant: {})", name, mandat, e);
            throw e;
        }

        log.info("=== MANUAL TRIGGER END ===");
    }

    /**
     * Finds the CronConfigEntity for a given cron name and mandant
     */
    private CronConfigEntity findCronEntity(String name, String mandat) {
        List<CronConfigEntity> list = cronsMap.get(mandat);
        if (list != null) {
            for (CronConfigEntity entity : list) {
                if (entity.getCronName().equals(name)) {
                    return entity;
                }
            }
        }
        return null;
    }

}
