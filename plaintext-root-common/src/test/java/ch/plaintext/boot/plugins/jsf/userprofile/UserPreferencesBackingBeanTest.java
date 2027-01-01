/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.jsf.userprofile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Tests for UserPreferencesBackingBean - session-scoped user preferences management.
 */
@ExtendWith(MockitoExtension.class)
class UserPreferencesBackingBeanTest {

    @Mock
    private UserPrefsSimpleStorage storage;

    @InjectMocks
    private UserPreferencesBackingBean bean;

    private UserPreference existingPrefs;

    @BeforeEach
    void setUp() {
        // Setup security context with a user
        User user = new User("test@example.com", "password",
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")));
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(user, "password", user.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);

        existingPrefs = new UserPreference();
        existingPrefs.setUniqueId("test@example.com");
        existingPrefs.setDarkMode("light");
        existingPrefs.setTopbarTheme("light");
        existingPrefs.setMenuTheme("light");
        existingPrefs.setMenuStatic(true);
    }

    @Test
    void init_shouldLoadExistingPreferences() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertEquals("light", bean.getDarkMode());
        assertEquals("green", bean.getComponentTheme());
        assertFalse(bean.getComponentThemes().isEmpty());
        assertEquals(3, bean.getComponentThemes().size());
    }

    @Test
    void init_shouldCreateNewPreferences_whenNoneExist() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(null);

        bean.init();

        verify(storage).save(any(UserPreference.class));
        assertNotNull(bean.getDarkMode());
    }

    @Test
    void init_shouldSyncTopbarThemeToMatchDarkMode() {
        existingPrefs.setDarkMode("dark");
        existingPrefs.setTopbarTheme("light"); // Mismatched
        existingPrefs.setMenuTheme("dark");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertEquals("dark", bean.getTopbarTheme());
        verify(storage).save(any(UserPreference.class));
    }

    @Test
    void init_shouldSyncMenuThemeToMatchDarkMode() {
        existingPrefs.setDarkMode("dark");
        existingPrefs.setTopbarTheme("dark");
        existingPrefs.setMenuTheme("light"); // Mismatched
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertEquals("dark", bean.getMenuTheme());
        verify(storage).save(any(UserPreference.class));
    }

    @Test
    void init_shouldMigrateMenuStaticToTrue() {
        existingPrefs.setMenuStatic(false); // Old default
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertTrue(bean.isMenuStatic());
        verify(storage).save(any(UserPreference.class));
    }

    @Test
    void init_shouldPopulateComponentThemes() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        List<UserPreferencesBackingBean.ComponentTheme> themes = bean.getComponentThemes();
        // Karte 1548: drei Varianten, in der Reihenfolge von ThemeColorProvider.VARIANTEN.
        assertEquals(3, themes.size());
        assertEquals(ThemeColorProvider.VARIANTEN,
                themes.stream().map(UserPreferencesBackingBean.ComponentTheme::getFile).toList());

        assertEquals("Grün", themes.get(0).getName());
        assertEquals("#2E7D32", themes.get(0).getColor());
        assertEquals("Blau", themes.get(1).getName());
        assertEquals("blue", themes.get(1).getFile());
        assertEquals("#2196F3", themes.get(1).getColor());
        assertEquals("Orange", themes.get(2).getName());
    }

    @Test
    void init_ersetztGestricheneFarbvarianteUndSpeichertSie() {
        // Karte 1548: wer Violett gespeichert hatte, bekommt Blau — und zwar in der Datenbank,
        // nicht nur in der Anzeige.
        existingPrefs.setComponentTheme("purple");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertEquals("blue", bean.getComponentTheme());
        assertEquals("blue", existingPrefs.getComponentTheme());
        verify(storage, atLeastOnce()).save(existingPrefs);
    }

    @Test
    void init_laesstVerbliebeneVarianteUndEigeneFarbeUnberuehrt() {
        existingPrefs.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
        existingPrefs.setComponentTheme("custom");
        existingPrefs.setCustomColor("#123456");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertEquals("custom", bean.getComponentTheme());
        verify(storage, never()).save(any());
    }

    // ==================== Farbwahl (Karte 3086) ====================

    @Test
    void neuerBenutzerWirdEinmalGefragtUndUeberspringenLaesstDieInstanzfarbe() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(null);
        bean.init();
        assertTrue(bean.isFarbwahlOffen());
        assertFalse(bean.isFarbeGewaehlt());

        bean.farbwahlUeberspringen();

        assertFalse(bean.isFarbwahlOffen());
        assertFalse(bean.isFarbeGewaehlt(), "übersprungen heisst Farbe der Instanz");
    }

    @Test
    void wahlGiltUndUeberspringenNimmtSieNichtZurueck() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();
        assertTrue(bean.isFarbwahlOffen(), "Vorgabe grün ohne Cookie: nie gewählt");

        bean.updateFromRestApi("green", null, null, null, null, null, null, null);
        bean.farbwahlUeberspringen();

        assertTrue(bean.isFarbeGewaehlt());
        assertFalse(bean.isFarbwahlOffen());
    }

    @Test
    void bestehenderBenutzerMitEigenerFarbeWirdNichtGefragt() {
        existingPrefs.setComponentTheme("orange");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);

        bean.init();

        assertTrue(bean.isFarbeGewaehlt());
        assertFalse(bean.isFarbwahlOffen());
        verify(storage).save(existingPrefs);
    }

    @Test
    void anonymWirdNichtGefragt() {
        SecurityContextHolder.clearContext();
        bean.init();
        assertFalse(bean.isFarbwahlOffen());
    }

    @Test
    void updateFromRestApi_bildetGestricheneVarianteAb() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        bean.updateFromRestApi("crimson", null, null, null, null, null, null, null);

        assertEquals("orange", bean.getComponentTheme());
    }

    @Test
    void verborgeneFarbenZaehlenNurVerbliebeneVarianten() {
        existingPrefs.setHiddenColors(new java.util.HashSet<>(java.util.Set.of("lime", "turquoise")));
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertFalse(bean.isHasHiddenColors(),
                "Nur gestrichene Farben verborgen — 'Show all colors' braechte nichts zurueck");

        existingPrefs.getHiddenColors().add("orange");
        assertTrue(bean.isHasHiddenColors());
    }

    @Test
    void save_shouldPersistPreferences() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        // Reset mock to clear init() calls
        reset(storage);

        bean.save();

        verify(storage).save(any(UserPreference.class));
    }

    @Test
    void merkeTabellenStand_neuerStandGewinntWennSpeichernScheitert() {
        // Karte 2333: MY_OBJECT ist VARCHAR(30000) - passt der Stand nicht mehr, fallen die alten
        // Staende der anderen Tabellen weg und der neue wird allein gespeichert.
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        existingPrefs.getTabellenStaende().put("m/alt", new ch.plaintext.boot.table.TableState());
        bean.init();
        reset(storage);
        when(storage.save(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("zu lang"))
                .thenReturn(true);

        ch.plaintext.boot.table.TableState neu = new ch.plaintext.boot.table.TableState();
        bean.merkeTabellenStand("m/neu", neu);

        verify(storage, times(2)).save(any());
        assertNull(bean.tabellenStand("m/alt"));
        assertEquals(neu, bean.tabellenStand("m/neu"));
    }

    @Test
    void merkeTabellenStand_gelungenLaesstAlteStaendeStehen() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        existingPrefs.getTabellenStaende().put("m/alt", new ch.plaintext.boot.table.TableState());
        bean.init();
        reset(storage);
        when(storage.save(any())).thenReturn(true);

        bean.merkeTabellenStand("m/neu", new ch.plaintext.boot.table.TableState());

        verify(storage, times(1)).save(any());
        assertNotNull(bean.tabellenStand("m/alt"));
        assertNotNull(bean.tabellenStand("m/neu"));
    }

    @Test
    void save_shouldHandleException() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();
        reset(storage);

        doThrow(new RuntimeException("DB error")).when(storage).save(any());

        // Should not throw
        assertDoesNotThrow(() -> bean.save());
    }

    @Test
    void updateFromRestApi_shouldUpdateProvidedFields() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        bean.updateFromRestApi("blue", "dark", "layout-horizontal",
                "dark", "dark", "filled", "false", null);

        assertEquals("blue", bean.getComponentTheme());
        assertEquals("dark", bean.getDarkMode());
        assertEquals("layout-horizontal", bean.getMenuMode());
        assertEquals("dark", bean.getTopbarTheme());
        assertEquals("dark", bean.getMenuTheme());
        assertEquals("filled", bean.getInputStyle());
        assertFalse(bean.isMenuStatic());
    }

    @Test
    void updateFromRestApi_shouldSkipNullFields() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        bean.updateFromRestApi(null, null, null, null, null, null, null, null);

        // Values should remain unchanged
        assertEquals("green", bean.getComponentTheme());
        assertEquals("light", bean.getDarkMode());
    }

    @Test
    void updateFromRestApi_shouldSkipEmptyFields() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        bean.updateFromRestApi("", "", "", "", "", "", "", null);

        // Values should remain unchanged
        assertEquals("green", bean.getComponentTheme());
        assertEquals("light", bean.getDarkMode());
    }

    @Test
    void getDelegatingGetters_shouldReturnCorrectValues() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("light", bean.getDarkMode());
        assertEquals("light", bean.getDarkMode2());
        assertFalse(bean.isLightLogo());
        assertEquals("green", bean.getComponentTheme());
        assertEquals("light", bean.getMenuTheme());
        assertEquals("light", bean.getTopbarTheme());
        assertEquals("layout-sidebar", bean.getMenuMode());
        assertEquals("outlined", bean.getInputStyle());
        assertTrue(bean.isMenuStatic());
    }

    @Test
    void getLayout_shouldCombineDarkMode() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("layout-light", bean.getLayout());
    }

    @Test
    void getLayout_shouldReturnDarkLayout() {
        existingPrefs.setDarkMode("dark");
        existingPrefs.setTopbarTheme("dark");
        existingPrefs.setMenuTheme("dark");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("layout-dark", bean.getLayout());
    }

    @Test
    void getTheme_shouldCombineComponentThemeAndDarkMode() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("green-light", bean.getTheme());
    }

    @Test
    void getInputStyleClass_shouldReturnFilledClass() {
        existingPrefs.setInputStyle("filled");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("ui-input-filled", bean.getInputStyleClass());
    }

    @Test
    void getInputStyleClass_shouldReturnEmptyForOutlined() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("", bean.getInputStyleClass());
    }

    @Test
    void getMenuStaticClass_shouldReturnLayoutStatic_whenSidebarAndStatic() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("layout-static", bean.getMenuStaticClass());
    }

    @Test
    void getMenuStaticClass_shouldReturnEmpty_whenNotSidebar() {
        existingPrefs.setMenuMode("layout-horizontal");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        assertEquals("", bean.getMenuStaticClass());
    }

    @Test
    void getMenuStaticClass_shouldReturnEmpty_whenNotStatic() {
        existingPrefs.setMenuStatic(false);
        // But init migrates it to true... So set after init
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();

        // After migration, menuStatic is true, so it returns layout-static
        // Let's set via updateFromRestApi
        bean.updateFromRestApi(null, null, null, null, null, null, "false", null);
        assertEquals("", bean.getMenuStaticClass());
    }

    @Test
    void setComponentTheme_shouldUpdateAndSave() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();
        reset(storage);

        bean.setComponentTheme("blue");

        assertEquals("blue", bean.getComponentTheme());
        verify(storage).save(any(UserPreference.class));
    }

    @Test
    void setMenuStatic_shouldUpdateAndSave() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();
        reset(storage);

        bean.setMenuStatic(false);

        assertFalse(bean.isMenuStatic());
        verify(storage).save(any(UserPreference.class));
    }

    @Test
    void toggleMenuStatic_shouldToggleAndSave() {
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        bean.init();
        reset(storage);

        assertTrue(bean.isMenuStatic());
        bean.toggleMenuStatic();
        assertFalse(bean.isMenuStatic());
        verify(storage).save(any(UserPreference.class));

        reset(storage);
        bean.toggleMenuStatic();
        assertTrue(bean.isMenuStatic());
    }

    @Test
    void componentTheme_innerClass_shouldWorkCorrectly() {
        UserPreferencesBackingBean.ComponentTheme theme =
                new UserPreferencesBackingBean.ComponentTheme("TestName", "testfile", "#FF0000");

        assertEquals("TestName", theme.getName());
        assertEquals("testfile", theme.getFile());
        assertEquals("#FF0000", theme.getColor());
    }

    // ==================== Karte 2042: plaintext.i18n.default-language ====================

    @Test
    void anonym_bekommtDieStandardsprache_ohneDatensatz() {
        SecurityContextHolder.clearContext();
        ReflectionTestUtils.setField(bean, "defaultLanguage", "en");

        bean.init();

        assertEquals("en", bean.getLanguage());
        verifyNoInteractions(storage);
    }

    @Test
    void anonym_ohneEinstellung_bleibtDeutsch() {
        SecurityContextHolder.clearContext();

        bean.init();

        assertEquals("de", bean.getLanguage());
    }

    @Test
    void neuerBenutzer_bekommtDieStandardsprache_bestehenderBehaeltSeine() {
        ReflectionTestUtils.setField(bean, "defaultLanguage", "en");
        when(storage.findByUniqueId("test@example.com")).thenReturn(null);
        bean.init();
        assertEquals("en", bean.getLanguage());

        existingPrefs.setLanguage("fr");
        UserPreferencesBackingBean zweite = new UserPreferencesBackingBean();
        ReflectionTestUtils.setField(zweite, "storage", storage);
        ReflectionTestUtils.setField(zweite, "defaultLanguage", "en");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        zweite.init();
        assertEquals("fr", zweite.getLanguage());
    }

    // ==================== Karte 2566: plaintext.oberflaeche.standard-modus ====================

    @Test
    void standardModusDunkel_giltFuerNeue_nichtFuerBestehende() {
        ReflectionTestUtils.setField(bean, "standardModus", "dark");
        when(storage.findByUniqueId("test@example.com")).thenReturn(null);
        bean.init();
        assertEquals("layout-dark", bean.getLayout());
        // Karte 2578: Topbar und Menü schon in der ersten Sitzung dunkel, nicht erst nach der nächsten Anmeldung
        assertEquals("dark", bean.getTopbarTheme());
        assertEquals("dark", bean.getMenuTheme());

        UserPreferencesBackingBean alt = new UserPreferencesBackingBean();
        ReflectionTestUtils.setField(alt, "storage", storage);
        ReflectionTestUtils.setField(alt, "standardModus", "dark");
        when(storage.findByUniqueId("test@example.com")).thenReturn(existingPrefs);
        alt.init();
        assertEquals("layout-light", alt.getLayout());
    }

    @Test
    void standardModusDunkel_giltFuerAnonyme() {
        SecurityContextHolder.clearContext();
        ReflectionTestUtils.setField(bean, "standardModus", "dark");
        bean.init();
        assertEquals("layout-dark", bean.getLayout());
    }

    @Test
    void ungueltigerStandardModus_wirdIgnoriert() {
        SecurityContextHolder.clearContext();
        ReflectionTestUtils.setField(bean, "standardModus", "auto");
        bean.init();
        assertEquals("layout-light", bean.getLayout());
    }
}
