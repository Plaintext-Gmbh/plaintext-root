/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.cron;

import ch.plaintext.PlaintextCron;
import ch.plaintext.PlaintextSecurity;
import it.sauronsoftware.cron4j.Scheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CronControllerTest {

    @Mock
    private CronConfigStore cronConfigStore;

    @Spy
    private CronProperties cronProperties = new CronProperties();

    @Mock
    private ApplicationContext ctx;

    @Mock
    private PlaintextSecurity plaintextSecurity;

    @InjectMocks
    private CronController cronController;

    private SuperCron createTestSuperCron(String name, boolean global) {
        SuperCron sc = new SuperCron() {
            @Override
            public void run(String mandant) {
                // no-op
            }

            @Override
            public boolean isGlobal() {
                return global;
            }

            @Override
            public String getName() {
                return name;
            }

            @Override
            public String getDefaultCronExpression() {
                return "0 0 * * *";
            }
        };
        sc.setBeanName(name + "Bean");
        sc.setApplicationContext(ctx);
        return sc;
    }

    @BeforeEach
    void setUp() throws Exception {
        // Set the crons list field via reflection (normally @Autowired)
        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<PlaintextCron>());
    }

    /**
     * The mapping "cron name + tenant &rarr; scheduler id" that {@code schedule()} fills.
     *
     * <p><b>Why through reflection and not through "does not throw".</b> Ten tests in this class
     * called {@code schedule()} or {@code scheduleTheMap()} and checked nothing afterwards
     * (Sonar {@code java:S2699}, card 968). They were green even when nothing at all was
     * scheduled: {@code schedule()} catches <b>every</b> exception itself and falls back to
     * the substitute pattern {@code "59 23 31 12 2"}. "Does not throw" is therefore the one
     * assertion the code <i>cannot</i> violate — the test could never fail.
     *
     * <p>This map is the proof that something really was scheduled. The test
     * {@code trigger_throwsWhenTaskNotFoundInScheduler} has always accessed it in exactly this way.
     */
    @SuppressWarnings("unchecked")
    private Map<String, String> cronsId() throws Exception {
        Field f = CronController.class.getDeclaredField("cronsId");
        f.setAccessible(true);
        return (Map<String, String>) f.get(cronController);
    }

    // --- validateAndFixCronExpression (private, tested via schedule indirectly) ---

    @Test
    void validateAndFixCronExpression_nullExpression() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "validateAndFixCronExpression", String.class, String.class, String.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, null, "test", "mandatA");
        assertThat(result).isEqualTo("0 0 * * *");
    }

    @Test
    void validateAndFixCronExpression_emptyExpression() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "validateAndFixCronExpression", String.class, String.class, String.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, "", "test", "mandatA");
        assertThat(result).isEqualTo("0 0 * * *");
    }

    @Test
    void validateAndFixCronExpression_sixFieldConvertedToFive() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "validateAndFixCronExpression", String.class, String.class, String.class);
        method.setAccessible(true);

        // 6-field (Spring/Quartz) pattern: seconds minutes hours dayOfMonth month dayOfWeek
        String result = (String) method.invoke(cronController, "0 30 6 * * *", "test", "mandatA");
        assertThat(result).isEqualTo("30 6 * * *");
    }

    @Test
    void validateAndFixCronExpression_fiveFieldPassedThrough() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "validateAndFixCronExpression", String.class, String.class, String.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, "30 6 * * *", "test", "mandatA");
        assertThat(result).isEqualTo("30 6 * * *");
    }

    @Test
    void validateAndFixCronExpression_invalidFieldCountPassedThrough() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "validateAndFixCronExpression", String.class, String.class, String.class);
        method.setAccessible(true);

        // 3 fields - invalid, but returned as-is (will fail at scheduling)
        String result = (String) method.invoke(cronController, "30 6 *", "test", "mandatA");
        assertThat(result).isEqualTo("30 6 *");
    }

    @Test
    void validateAndFixCronExpression_whitespaceOnlyExpression() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "validateAndFixCronExpression", String.class, String.class, String.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, "   ", "test", "mandatA");
        assertThat(result).isEqualTo("0 0 * * *");
    }

    // --- applyTimeOffset (private) ---

    @Test
    void applyTimeOffset_nullExpression() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, null, 1);
        assertThat(result).isNull();
    }

    @Test
    void applyTimeOffset_emptyExpression() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, "", 1);
        assertThat(result).isEmpty();
    }

    @Test
    void applyTimeOffset_zeroOffset() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, "0 6 * * *", 0);
        assertThat(result).isEqualTo("0 6 * * *");
    }

    @Test
    void applyTimeOffset_appliesOffset() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        // Offset 1 -> 2 minutes added to minute field
        String result = (String) method.invoke(cronController, "0 6 * * *", 1);
        assertThat(result).isEqualTo("2 6 * * *");
    }

    @Test
    void applyTimeOffset_wrapsMinutesAt60() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        // Offset 30 -> 60 minutes, 55 + 60 = 115 % 60 = 55
        String result = (String) method.invoke(cronController, "55 6 * * *", 30);
        assertThat(result).isEqualTo("55 6 * * *");  // (55 + 60) % 60 = 55
    }

    @Test
    void applyTimeOffset_skipsNonNumericMinuteField() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        // */15 is not a simple numeric, so expression returned as-is
        String result = (String) method.invoke(cronController, "*/15 6 * * *", 1);
        assertThat(result).isEqualTo("*/15 6 * * *");
    }

    @Test
    void applyTimeOffset_nonStandardFieldCount() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        // 6 fields - can't modify, returned as-is
        String result = (String) method.invoke(cronController, "0 0 6 * * *", 1);
        assertThat(result).isEqualTo("0 0 6 * * *");
    }

    @Test
    void applyTimeOffset_whitespaceOnlyReturnsOriginal() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "applyTimeOffset", String.class, int.class);
        method.setAccessible(true);

        String result = (String) method.invoke(cronController, "   ", 1);
        assertThat(result).isEqualTo("   ");
    }

    // --- save ---

    @Test
    void savePreservesTransientCronReference() {
        CronConfigEntity entity = new CronConfigEntity();
        SuperCron sc = createTestSuperCron("TestCron", false);
        entity.setCron(sc);

        CronConfigEntity savedEntity = new CronConfigEntity();
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(savedEntity);

        CronConfigEntity result = cronController.save(entity);

        assertThat(result.getCron()).isSameAs(sc);
        verify(cronConfigStore).save(entity);
    }

    @Test
    void saveWithNullCronReference() {
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCron(null);

        CronConfigEntity savedEntity = new CronConfigEntity();
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(savedEntity);

        CronConfigEntity result = cronController.save(entity);

        assertThat(result.getCron()).isNull();
        verify(cronConfigStore).save(entity);
    }

    // --- findCronEntity (private) ---

    @Test
    void findCronEntity_findsMatchingEntity() throws Exception {
        // Set up cronsMap with an entity
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");

        Map<String, List<CronConfigEntity>> map = new HashMap<>();
        map.put("mandatA", new ArrayList<>(List.of(entity)));
        cronController.getCronsMap().putAll(map);

        Method method = CronController.class.getDeclaredMethod(
                "findCronEntity", String.class, String.class);
        method.setAccessible(true);

        CronConfigEntity result = (CronConfigEntity) method.invoke(cronController, "TestCron", "mandatA");
        assertThat(result).isSameAs(entity);
    }

    @Test
    void findCronEntity_returnsNullWhenNotFound() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "findCronEntity", String.class, String.class);
        method.setAccessible(true);

        CronConfigEntity result = (CronConfigEntity) method.invoke(cronController, "NotExist", "mandatX");
        assertThat(result).isNull();
    }

    @Test
    void findCronEntity_returnsNullWhenMandatNotInMap() throws Exception {
        Method method = CronController.class.getDeclaredMethod(
                "findCronEntity", String.class, String.class);
        method.setAccessible(true);

        CronConfigEntity result = (CronConfigEntity) method.invoke(cronController, "TestCron", "unknownMandat");
        assertThat(result).isNull();
    }

    @Test
    void findCronEntity_returnsNullWhenNameDoesNotMatch() throws Exception {
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronName("OtherCron");
        entity.setMandat("mandatA");

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(entity)));

        Method method = CronController.class.getDeclaredMethod(
                "findCronEntity", String.class, String.class);
        method.setAccessible(true);

        CronConfigEntity result = (CronConfigEntity) method.invoke(cronController, "TestCron", "mandatA");
        assertThat(result).isNull();
    }

    // --- createCronConfigEntity (private) ---

    @Test
    void createCronConfigEntity_setsDefaults() throws Exception {
        SuperCron sc = createTestSuperCron("TestCron", false);

        Method method = CronController.class.getDeclaredMethod(
                "createCronConfigEntity", SuperCron.class);
        method.setAccessible(true);

        CronConfigEntity result = (CronConfigEntity) method.invoke(cronController, sc);

        assertThat(result.isEnabled()).isTrue();
        assertThat(result.isStartup()).isTrue();
        assertThat(result.getCronExpression()).isEqualTo("0 0 * * *");
    }

    @Test
    void createCronConfigEntity_usesCustomDefaultCronExpression() throws Exception {
        SuperCron sc = new SuperCron() {
            @Override
            public void run(String mandant) {
                // leer: geprüft werden nur die Angaben zum Cron
            }

            @Override
            public String getName() { return "Custom"; }

            @Override
            public String getDefaultCronExpression() { return "30 6 * * 1"; }
        };
        sc.setBeanName("customBean");
        sc.setApplicationContext(ctx);

        Method method = CronController.class.getDeclaredMethod(
                "createCronConfigEntity", SuperCron.class);
        method.setAccessible(true);

        CronConfigEntity result = (CronConfigEntity) method.invoke(cronController, sc);

        assertThat(result.getCronExpression()).isEqualTo("30 6 * * 1");
    }

    // --- cronsMap getter ---

    @Test
    void getCronsMapReturnsEmptyMapByDefault() {
        assertThat(cronController.getCronsMap()).isNotNull();
        assertThat(cronController.getCronsMap()).isEmpty();
    }

    // --- schedule ---

    @Test
    void schedule_successfullySchedulesCron() throws Exception {
        // Initialize the scheduler via scheduleTheMap
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        SuperCron sc = createTestSuperCron("TestCron", false);
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("0 6 * * *");
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);

        cronController.schedule(entity);

        // Card 968 (java:S2699): this used to be just an unschedule() "to verify it works". The
        // two together check nothing - schedule() catches every exception itself and falls back to
        // the substitute pattern, and unschedule() does not throw anyway. The proof is the id AND
        // that the fallback path was not taken.
        assertThat(cronsId()).containsKey("TestCronmandatA");
        verify(cronConfigStore, never()).save(entity);
    }

    @Test
    void schedule_fallsBackOnInvalidExpression() throws Exception {
        // Initialize the scheduler
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        SuperCron sc = createTestSuperCron("TestCron", false);
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("invalid expression");
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);
        entity.setEnabled(true);

        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(entity);

        cronController.schedule(entity);

        // Should have used fallback expression and disabled the entity
        assertThat(entity.getCronExpression()).isEqualTo("59 23 31 12 2");
        assertThat(entity.isEnabled()).isFalse();
        verify(cronConfigStore).save(entity);
    }

    @Test
    void schedule_handlesNullExpressionWithDefault() throws Exception {
        // Initialize the scheduler
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        SuperCron sc = createTestSuperCron("TestCron", false);
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression(null);
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);

        cronController.schedule(entity);

        // The null expression is replaced by "0 0 * * *" and scheduled normally. Both are proven:
        // the id exists, AND the fallback path was NOT taken. Without the second assertion the
        // test would be green even for a rejected expression - schedule() then records an id as
        // well, but with the pattern "59 23 31 12 2".
        assertThat(cronsId()).containsKey("TestCronmandatA");
        assertThat(entity.getCronExpression()).isNull();
        verify(cronConfigStore, never()).save(entity);
    }

    @Test
    void schedule_handlesEmptyExpressionWithDefault() throws Exception {
        // Initialize the scheduler
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        SuperCron sc = createTestSuperCron("TestCron", false);
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("");
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);

        cronController.schedule(entity);

        assertThat(cronsId()).containsKey("TestCronmandatA");
        assertThat(entity.getCronExpression()).isEmpty();
        verify(cronConfigStore, never()).save(entity);
    }

    // --- scheduleTheMap ---

    @Test
    void scheduleTheMap_schedulesEnabledCronsAndTriggersStartup() throws Exception {
        SuperCron sc = createTestSuperCron("TestCron", false);

        CronConfigEntity enabledWithStartup = new CronConfigEntity();
        enabledWithStartup.setCronExpression("0 6 * * *");
        enabledWithStartup.setCronName("TestCron");
        enabledWithStartup.setMandat("mandatA");
        enabledWithStartup.setEnabled(true);
        enabledWithStartup.setStartup(true);
        enabledWithStartup.setCron(sc);

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(enabledWithStartup)));

        // scheduleTheMap will schedule and trigger startup crons
        // trigger() needs the entity to be findable in cronsMap
        cronController.scheduleTheMap();

        // Scheduled AND triggered. The triggering can be read off the statistics: after the run
        // trigger() writes back through cronConfigStore.save(). That is exactly what distinguishes
        // this case from scheduleTheMap_enabledWithoutStartupDoesNotTrigger.
        assertThat(cronsId()).containsKey("TestCronmandatA");
        verify(cronConfigStore).save(enabledWithStartup);
    }

    @Test
    void scheduleTheMap_skipsDisabledCrons() throws Exception {
        SuperCron sc = createTestSuperCron("DisabledCron", false);

        CronConfigEntity disabledEntity = new CronConfigEntity();
        disabledEntity.setCronExpression("0 6 * * *");
        disabledEntity.setCronName("DisabledCron");
        disabledEntity.setMandat("mandatA");
        disabledEntity.setEnabled(false);
        disabledEntity.setStartup(false);
        disabledEntity.setCron(sc);

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(disabledEntity)));
        cronController.scheduleTheMap();

        assertThat(cronsId()).doesNotContainKey("DisabledCronmandatA");
        verify(cronConfigStore, never()).save(any(CronConfigEntity.class));
    }

    @Test
    void scheduleTheMap_enabledWithoutStartupDoesNotTrigger() throws Exception {
        SuperCron sc = createTestSuperCron("NoStartupCron", false);

        CronConfigEntity enabledNoStartup = new CronConfigEntity();
        enabledNoStartup.setCronExpression("0 6 * * *");
        enabledNoStartup.setCronName("NoStartupCron");
        enabledNoStartup.setMandat("mandatA");
        enabledNoStartup.setEnabled(true);
        enabledNoStartup.setStartup(false);
        enabledNoStartup.setCron(sc);

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(enabledNoStartup)));
        cronController.scheduleTheMap();

        assertThat(cronsId()).containsKey("NoStartupCronmandatA");
        // No startup run: trigger() would have written the statistics back.
        verify(cronConfigStore, never()).save(any(CronConfigEntity.class));
    }

    @Test
    void scheduleTheMap_multipleMandantenWithMultipleCrons() throws Exception {
        SuperCron sc1 = createTestSuperCron("Cron1", false);
        SuperCron sc2 = createTestSuperCron("Cron2", false);

        CronConfigEntity entity1 = new CronConfigEntity();
        entity1.setCronExpression("0 6 * * *");
        entity1.setCronName("Cron1");
        entity1.setMandat("mandatA");
        entity1.setEnabled(true);
        entity1.setStartup(false);
        entity1.setCron(sc1);

        CronConfigEntity entity2 = new CronConfigEntity();
        entity2.setCronExpression("30 8 * * *");
        entity2.setCronName("Cron2");
        entity2.setMandat("mandatB");
        entity2.setEnabled(true);
        entity2.setStartup(false);
        entity2.setCron(sc2);

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(entity1)));
        cronController.getCronsMap().put("mandatB", new ArrayList<>(List.of(entity2)));
        cronController.scheduleTheMap();

        // Two tenants, two separate entries. The key is cron name + tenant - if the ids were the
        // same, unschedule() of one would tear down the other along with it.
        assertThat(cronsId()).containsKeys("Cron1mandatA", "Cron2mandatB");
        assertThat(cronsId().get("Cron1mandatA")).isNotEqualTo(cronsId().get("Cron2mandatB"));
    }

    // --- unschedule ---

    @Test
    void unschedule_removesScheduledCron() throws Exception {
        // Initialize scheduler and schedule a cron
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        SuperCron sc = createTestSuperCron("TestCron", false);
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("0 6 * * *");
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);

        cronController.schedule(entity);
        assertThat(cronsId()).containsKey("TestCronmandatA");

        cronController.unschedule(entity);

        // unschedule() does NOT remove the entry from cronsId - the id stays behind and then
        // points to nothing. The proof is therefore the behaviour: a trigger finds the id, but no
        // task belonging to it any more.
        assertThatThrownBy(() -> cronController.trigger("TestCron", "mandatA"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cron task not found in scheduler");
    }

    // --- trigger ---

    @Test
    void trigger_throwsWhenTaskIdNotFound() throws Exception {
        // Initialize scheduler
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        assertThatThrownBy(() -> cronController.trigger("NonExistent", "mandatA"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cron task ID not found");
    }

    @Test
    void trigger_executesSuccessfullyForScheduledCron() throws Exception {
        SuperCron sc = createTestSuperCron("TestCron", false);

        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("0 6 * * *");
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);
        entity.setEnabled(true);
        entity.setStartup(false);

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(entity)));
        cronController.scheduleTheMap();

        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(entity);

        // Trigger the cron - should succeed
        cronController.trigger("TestCron", "mandatA");

        verify(cronConfigStore).save(any(CronConfigEntity.class));
    }

    @Test
    void trigger_handlesEntityNotFoundInMap() throws Exception {
        SuperCron sc = createTestSuperCron("TestCron", false);

        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("0 6 * * *");
        entity.setCronName("TestCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);
        entity.setEnabled(true);
        entity.setStartup(false);

        // Put entity in map to schedule it, then remove it from the map
        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(entity)));
        cronController.scheduleTheMap();

        // Clear the map so findCronEntity returns null
        cronController.getCronsMap().clear();

        cronController.trigger("TestCron", "mandatA");

        // Card 968 (java:S2699): the case is called "entity not in the map" - and that is exactly
        // the assertion: the task runs, but there is no entity into which the statistics could be
        // written back. Without this assertion the test could not be told apart from its
        // counter-check trigger_exceptionDuringExecutionIsPropagated (where saving DOES
        // happen).
        verify(cronConfigStore, never()).save(any(CronConfigEntity.class));
    }

    // --- createCronsMap (via init) ---

    @Test
    void init_createsMapForGlobalCrons() throws Exception {
        SuperCron globalCron = createTestSuperCron("GlobalCron", true);

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) globalCron)));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));
        CronConfigEntity savedEntity = new CronConfigEntity();
        savedEntity.setCronName("GlobalCron");
        savedEntity.setMandat("global");
        savedEntity.setCronExpression("0 0 * * *");
        savedEntity.setEnabled(false);

        when(cronConfigStore.findByCronNameAndMandat("GlobalCron", "global"))
                .thenReturn(Optional.empty());
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(savedEntity);

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map).containsKey("global");
        assertThat(map.get("global")).hasSize(1);
    }

    @Test
    void init_createsMapForGlobalCrons_existingConfig() throws Exception {
        SuperCron globalCron = createTestSuperCron("GlobalCron", true);

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) globalCron)));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));

        CronConfigEntity existingEntity = new CronConfigEntity();
        existingEntity.setCronName("GlobalCron");
        existingEntity.setMandat("global");
        existingEntity.setCronExpression("30 6 * * *");
        existingEntity.setEnabled(false);

        when(cronConfigStore.findByCronNameAndMandat("GlobalCron", "global"))
                .thenReturn(Optional.of(existingEntity));
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(existingEntity);

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("global")).hasSize(1);
        assertThat(map.get("global").get(0).getCronExpression()).isEqualTo("30 6 * * *");
    }

    @Test
    void init_createsMapForNonGlobalCrons() throws Exception {
        SuperCron nonGlobalCron = createTestSuperCron("LocalCron", false);

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) nonGlobalCron)));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));

        when(cronConfigStore.findByCronNameAndMandat("LocalCron", "mandatA"))
                .thenReturn(Optional.empty());

        CronConfigEntity savedEntity = new CronConfigEntity();
        savedEntity.setCronName("LocalCron");
        savedEntity.setMandat("mandatA");
        savedEntity.setCronExpression("0 0 * * *");
        savedEntity.setEnabled(false);

        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(savedEntity);

        // The non-global path clones via ctx.getBean
        SuperCron clonedCron = createTestSuperCron("LocalCron", false);
        when(ctx.getBean(eq("LocalCronBean"), eq(PlaintextCron.class))).thenReturn(clonedCron);

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map).containsKey("mandatA");
        assertThat(map.get("mandatA")).hasSize(1);
    }

    @Test
    void init_nonGlobalCronExistingConfig() throws Exception {
        SuperCron nonGlobalCron = createTestSuperCron("LocalCron", false);

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) nonGlobalCron)));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));

        CronConfigEntity existingEntity = new CronConfigEntity();
        existingEntity.setCronName("LocalCron");
        existingEntity.setMandat("mandatA");
        existingEntity.setCronExpression("15 8 * * *");
        existingEntity.setEnabled(false);

        when(cronConfigStore.findByCronNameAndMandat("LocalCron", "mandatA"))
                .thenReturn(Optional.of(existingEntity));
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(existingEntity);

        SuperCron clonedCron = createTestSuperCron("LocalCron", false);
        when(ctx.getBean(eq("LocalCronBean"), eq(PlaintextCron.class))).thenReturn(clonedCron);

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("mandatA")).hasSize(1);
    }

    @Test
    void init_skipsNonSuperCronBeans() throws Exception {
        PlaintextCron plainCron = mandant -> {};

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of(plainCron)));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("mandatA")).isEmpty();
        assertThat(map.get("global")).isEmpty();
    }

    @Test
    void init_nonGlobalCronNullBeanNameSkips() throws Exception {
        SuperCron cronWithNullBeanName = new SuperCron() {
            @Override
            public void run(String mandant) {
                // leer: geprüft werden nur die Angaben zum Cron
            }

            @Override
            public boolean isGlobal() { return false; }

            @Override
            public String getName() { return "NullBeanCron"; }

            @Override
            public String getDefaultCronExpression() { return "0 0 * * *"; }
        };
        // Do NOT call setBeanName - leave it null

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) cronWithNullBeanName)));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));
        when(cronConfigStore.findByCronNameAndMandat("NullBeanCron", "mandatA"))
                .thenReturn(Optional.empty());
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));

        cronController.init();

        // Should skip the cron due to null bean name (logs error, continues)
        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("mandatA")).isEmpty();
    }

    @Test
    void init_multipleMandantenForNonGlobalCron() throws Exception {
        SuperCron nonGlobalCron = createTestSuperCron("MultiCron", false);

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) nonGlobalCron)));

        when(plaintextSecurity.getAllMandate()).thenReturn(new LinkedHashSet<>(List.of("mandatA", "mandatB")));

        when(cronConfigStore.findByCronNameAndMandat(anyString(), anyString()))
                .thenReturn(Optional.empty());
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));

        SuperCron cloned1 = createTestSuperCron("MultiCron", false);
        SuperCron cloned2 = createTestSuperCron("MultiCron", false);
        when(ctx.getBean(eq("MultiCronBean"), eq(PlaintextCron.class)))
                .thenReturn(cloned1, cloned2);

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("mandatA")).hasSize(1);
        assertThat(map.get("mandatB")).hasSize(1);
    }

    @Test
    void init_zeitversatzNurFuerNeueZeilenAberJederMandantZaehlt() throws Exception {
        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) createTestSuperCron("Versatz", false))));

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("a", "b", "c", "d"));
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(ctx.getBean("VersatzBean", PlaintextCron.class))
                .thenAnswer(i -> createTestSuperCron("Versatz", false));

        // a und d sind neu, b hat eine Zeile, c eine Altzeile unter dem Proxy-Namen
        when(cronConfigStore.findByCronNameAndMandat(eq("Versatz"), anyString())).thenReturn(Optional.empty());
        when(cronConfigStore.findByCronNameAndMandat("Versatz", "b")).thenReturn(Optional.of(zeile("Versatz", "b")));
        when(cronConfigStore.findLegacyProxyRow(eq("Versatz"), anyString())).thenReturn(Optional.empty());
        when(cronConfigStore.findLegacyProxyRow("Versatz", "c"))
                .thenReturn(Optional.of(zeile("Versatz$$SpringCGLIB$$0", "c")));

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("global")).isEmpty();
        assertThat(map.get("a").get(0).getCronExpression()).isEqualTo("0 0 * * *");
        assertThat(map.get("b").get(0).getCronExpression()).isEqualTo("10 6 * * *");
        assertThat(map.get("c").get(0).getCronExpression()).isEqualTo("10 6 * * *");
        assertThat(map.get("c").get(0).getCronName()).isEqualTo("Versatz");
        assertThat(map.get("d").get(0).getCronExpression()).isEqualTo("6 0 * * *");
        assertThat(map.get("d").get(0).getMandat()).isEqualTo("d");
    }

    private static CronConfigEntity zeile(String name, String mandat) {
        CronConfigEntity e = new CronConfigEntity();
        e.setCronName(name);
        e.setMandat(mandat);
        e.setCronExpression("10 6 * * *");
        return e;
    }

    @Test
    void init_nonGlobalCronSkipsGlobalMandant() throws Exception {
        SuperCron nonGlobalCron = createTestSuperCron("LocalOnly", false);

        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>(List.of((PlaintextCron) nonGlobalCron)));

        // "global" is added internally; non-global crons skip "global" mandant
        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of("mandatA"));

        when(cronConfigStore.findByCronNameAndMandat("LocalOnly", "mandatA"))
                .thenReturn(Optional.empty());
        when(cronConfigStore.save(any(CronConfigEntity.class))).thenAnswer(i -> i.getArgument(0));

        SuperCron cloned = createTestSuperCron("LocalOnly", false);
        when(ctx.getBean(eq("LocalOnlyBean"), eq(PlaintextCron.class))).thenReturn(cloned);

        cronController.init();

        // "global" mandant should be empty - non-global crons are not added to global
        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map.get("global")).isEmpty();
        assertThat(map.get("mandatA")).hasSize(1);
    }

    @Test
    void init_emptyMandantenSetStillAddsGlobal() throws Exception {
        Field cronsField = CronController.class.getDeclaredField("crons");
        cronsField.setAccessible(true);
        cronsField.set(cronController, new ArrayList<>());

        when(plaintextSecurity.getAllMandate()).thenReturn(Set.of());

        cronController.init();

        Map<String, List<CronConfigEntity>> map = cronController.getCronsMap();
        assertThat(map).containsKey("global");
    }

    // --- schedule with six-field expression (auto-conversion) ---

    @Test
    void schedule_sixFieldExpressionAutoConverted() throws Exception {
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        SuperCron sc = createTestSuperCron("SixFieldCron", false);
        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("0 30 6 * * *"); // 6-field Quartz format
        entity.setCronName("SixFieldCron");
        entity.setMandat("mandatA");
        entity.setCron(sc);

        cronController.schedule(entity);

        // cron4j knows only five fields and would reject "0 30 6 * * *". That the fallback path was
        // NOT taken is therefore the proof of the conversion to "30 6 * * *": otherwise the entity
        // would hold "59 23 31 12 2" and would be disabled.
        assertThat(cronsId()).containsKey("SixFieldCronmandatA");
        assertThat(entity.getCronExpression()).isEqualTo("0 30 6 * * *");
        verify(cronConfigStore, never()).save(entity);
    }

    @Test
    void trigger_throwsWhenTaskNotFoundInScheduler() throws Exception {
        // Initialize scheduler
        cronController.getCronsMap().put("mandatA", new ArrayList<>());
        cronController.scheduleTheMap();

        // Inject a fake taskId directly into cronsId map via reflection
        Field cronsIdField = CronController.class.getDeclaredField("cronsId");
        cronsIdField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, String> cronsIdMap = (Map<String, String>) cronsIdField.get(cronController);
        cronsIdMap.put("FakeCronmandatA", "nonexistent-task-id");

        // Now trigger should find the taskId but scheduler.getTask returns null
        assertThatThrownBy(() -> cronController.trigger("FakeCron", "mandatA"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cron task not found in scheduler");
    }

    // --- trigger with exception ---

    @Test
    void trigger_exceptionDuringExecutionIsPropagated() throws Exception {
        SuperCron failingCron = new SuperCron() {
            @Override
            public void run(String mandant) {
                throw new RuntimeException("Execution failed!");
            }

            @Override
            public String getName() { return "FailCron"; }

            @Override
            public String getDefaultCronExpression() { return "0 0 * * *"; }
        };
        failingCron.setBeanName("FailCronBean");
        failingCron.setApplicationContext(ctx);

        CronConfigEntity entity = new CronConfigEntity();
        entity.setCronExpression("0 6 * * *");
        entity.setCronName("FailCron");
        entity.setMandat("mandatA");
        entity.setCron(failingCron);
        entity.setEnabled(true);
        entity.setStartup(false);

        cronController.getCronsMap().put("mandatA", new ArrayList<>(List.of(entity)));
        cronController.scheduleTheMap();

        when(cronConfigStore.save(any(CronConfigEntity.class))).thenReturn(entity);

        // The trigger method catches exceptions from the scheduled task via scheduler.launch()
        // which is async. The trigger method itself should complete.
        cronController.trigger("FailCron", "mandatA");

        // scheduler.launch() catches the task's exception itself; trigger() runs through and
        // writes the statistics back anyway. Without this assertion the test was green even if
        // trigger() had never got as far as saving.
        verify(cronConfigStore).save(entity);
    }

    // --- adoptLegacyProxyRow (private) — card 574 ---

    @Test
    void adoptLegacyProxyRow_uebernimmtBestandszeileUndBenenntSieUm() throws Exception {
        SuperCron sc = createTestSuperCron("KontaktEmailAvisTrigger", false);
        CronConfigEntity alt = new CronConfigEntity();
        alt.setId(29L);
        alt.setCronName("KontaktEmailAvisTrigger$$SpringCGLIB$$0");
        alt.setMandat("trimstein");
        alt.setStartup(false);
        alt.setEnabled(false);
        alt.setCronExpression("10 6 * * *");
        when(cronConfigStore.findLegacyProxyRow("KontaktEmailAvisTrigger", "trimstein"))
                .thenReturn(Optional.of(alt));

        Method m = CronController.class.getDeclaredMethod(
                "adoptLegacyProxyRow", SuperCron.class, String.class);
        m.setAccessible(true);
        @SuppressWarnings("unchecked")
        Optional<CronConfigEntity> ergebnis =
                (Optional<CronConfigEntity>) m.invoke(cronController, sc, "trimstein");

        assertThat(ergebnis).isPresent();
        CronConfigEntity uebernommen = ergebnis.orElseThrow();
        // Renamed instead of copied: same row, same id — no second dead record is created.
        assertThat(uebernommen).isSameAs(alt);
        assertThat(uebernommen.getId()).isEqualTo(29L);
        assertThat(uebernommen.getCronName()).isEqualTo("KontaktEmailAvisTrigger");
        // And exactly what was lost on 03.08.:
        assertThat(uebernommen.isStartup()).isFalse();
        assertThat(uebernommen.isEnabled()).isFalse();
        assertThat(uebernommen.getCronExpression()).isEqualTo("10 6 * * *");
    }

    @Test
    void adoptLegacyProxyRow_leerWennKeineBestandszeile() throws Exception {
        SuperCron sc = createTestSuperCron("NeuerCron", false);
        when(cronConfigStore.findLegacyProxyRow(anyString(), anyString())).thenReturn(Optional.empty());

        Method m = CronController.class.getDeclaredMethod(
                "adoptLegacyProxyRow", SuperCron.class, String.class);
        m.setAccessible(true);
        @SuppressWarnings("unchecked")
        Optional<CronConfigEntity> ergebnis =
                (Optional<CronConfigEntity>) m.invoke(cronController, sc, "trimstein");

        assertThat(ergebnis).isEmpty();
    }
}
