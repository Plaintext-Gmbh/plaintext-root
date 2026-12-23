/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.boot.plugins.jsf.userprofile.ThemeColorProvider;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreferencesBackingBean;
import ch.plaintext.boot.plugins.log.Log;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPreference;
import ch.plaintext.boot.plugins.jsf.userprofile.UserPrefsSimpleStorage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.function.Consumer;

@Slf4j
@RestController
@RequestMapping("/api/preferences")
@Tag(name = "User Preferences", description = "Manage user UI preferences such as theme, menu mode, and dark mode")
public class UserPreferencesRestController {

    private static final Set<String> VALID_DARK_MODES = Set.of("dark", "light");
    private static final Set<String> VALID_MENU_MODES = Set.of("layout-sidebar", "layout-overlay", "layout-slim", "layout-horizontal");
    private static final Set<String> VALID_INPUT_STYLES = Set.of("outlined", "filled");
    private static final int MAX_PARAM_LENGTH = 100;
    private static final String NICHT_ANGEMELDET = "NOT_AUTHENTICATED";
    private static final String INTERNER_FEHLER = "ERROR: Internal server error";

    @Autowired
    private UserPrefsSimpleStorage storage;

    @Autowired
    private UserPreferencesBackingBean userPreferencesBackingBean;

    @Operation(summary = "Save user preferences",
               description = "Persists UI preferences (theme, dark mode, menu layout, etc.) for the currently authenticated user. "
                           + "Only provided parameters are updated; omitted parameters retain their previous values. "
                           + "The dark-mode setting is also stored as a cookie for consistent login-page theming.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Preferences saved successfully"),
            @ApiResponse(responseCode = "401", description = "User is not authenticated"),
            @ApiResponse(responseCode = "500", description = "Internal server error while saving preferences")
    })
    @PostMapping("/save")
    public ResponseEntity<String> savePreferences(
            @Parameter(description = "PrimeFaces component theme name") @RequestParam(required = false) String componentTheme,
            @Parameter(description = "Dark mode setting (e.g. 'dark' or 'light')") @RequestParam(required = false) String darkMode,
            @Parameter(description = "Menu mode (e.g. 'static', 'overlay', 'slim')") @RequestParam(required = false) String menuMode,
            @Parameter(description = "Topbar theme identifier") @RequestParam(required = false) String topbarTheme,
            @Parameter(description = "Menu theme identifier") @RequestParam(required = false) String menuTheme,
            @Parameter(description = "Input style (e.g. 'outlined', 'filled')") @RequestParam(required = false) String inputStyle,
            @Parameter(description = "Whether the menu is pinned in static mode") @RequestParam(required = false) String menuStatic,
            @Parameter(description = "Custom hex color (e.g. '#FF5733'), used when componentTheme is 'custom'") @RequestParam(required = false) String customColor,
            HttpServletResponse response) {
        try {
            log.debug("🔵 REST /api/preferences/save called with: componentTheme={}, darkMode={}, menuMode={}, topbarTheme={}, menuTheme={}, inputStyle={}, menuStatic={}, customColor={}",
                    componentTheme, darkMode, menuMode, topbarTheme, menuTheme, inputStyle, menuStatic, customColor);

            // Get current user from security context
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()) {
                return ResponseEntity.status(401).body(NICHT_ANGEMELDET);
            }

            String username = auth.getName();

            // Validate input parameters
            validateParam("darkMode", darkMode, VALID_DARK_MODES);
            validateParam("menuMode", menuMode, VALID_MENU_MODES);
            validateParam("inputStyle", inputStyle, VALID_INPUT_STYLES);
            validateLength("componentTheme", componentTheme);
            validateLength("topbarTheme", topbarTheme);
            validateLength("menuTheme", menuTheme);
            // Karte 1548: eine gestrichene Farbvariante (alter Browser-Stand) landet gleich als
            // ihre naechstliegende in Datenbank und Cookie.
            String farbvariante = ThemeColorProvider.variante(componentTheme);
            validateHexColor(customColor);

            UserPreference prefs = ladeOderNeu(username);

            // Update only provided values
            wennGesetzt(farbvariante, wert -> {
                prefs.setComponentTheme(wert);
                prefs.setFarbwahl(UserPreference.FARBE_GEWAEHLT);
            });
            wennGesetzt(darkMode, prefs::setDarkMode);
            wennGesetzt(menuMode, prefs::setMenuMode);
            wennGesetzt(topbarTheme, prefs::setTopbarTheme);
            wennGesetzt(menuTheme, prefs::setMenuTheme);
            wennGesetzt(inputStyle, prefs::setInputStyle);
            wennGesetzt(menuStatic, wert -> prefs.setMenuStatic(Boolean.parseBoolean(wert)));
            if (customColor != null) {
                // Allow empty string to clear custom color
                prefs.setCustomColor(customColor.isEmpty() ? null : customColor);
            }

            // Save to database
            storage.save(prefs);

            log.debug("✅ Saved preferences to DB for user {}: componentTheme={}, darkMode={}, menuMode={}, topbarTheme={}, menuTheme={}, inputStyle={}",
                Log.mail(username), prefs.getComponentTheme(), prefs.getDarkMode(), prefs.getMenuMode(),
                prefs.getTopbarTheme(), prefs.getMenuTheme(), prefs.getInputStyle());

            // CRITICAL: Save theme to cookie for consistent login experience
            wennGesetzt(darkMode, wert -> saveThemeToCookie(response, "plaintext-theme", wert));
            // Also save component theme to cookie for persistence across login
            wennGesetzt(farbvariante, wert -> saveThemeToCookie(response, "plaintext-color", wert));
            // Save custom color to cookie for persistence across login (empty clears it)
            if (customColor != null) {
                saveThemeToCookie(response, "plaintext-custom-color", customColor);
            }

            // Also update the session-scoped UserPreferencesBackingBean
            // Otherwise, the session bean will have stale values on next page load
            aktualisiereSitzung(bean -> bean.updateFromRestApi(farbvariante, darkMode, menuMode,
                    topbarTheme, menuTheme, inputStyle, menuStatic, customColor));

            return ResponseEntity.ok("OK");
        } catch (IllegalArgumentException e) {
            log.warn("Invalid preferences input: {}", e.getMessage());
            return ResponseEntity.status(400).body(e.getMessage());
        } catch (Exception e) {
            log.error("Error saving preferences", e);
            return ResponseEntity.status(500).body(INTERNER_FEHLER);
        }
    }

    @Operation(summary = "Add a custom named color",
               description = "Adds a new custom color with a display name to the user's palette.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Color added successfully"),
            @ApiResponse(responseCode = "401", description = "User is not authenticated"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    @PostMapping("/add-color")
    public ResponseEntity<String> addColor(
            @Parameter(description = "Display name for the color") @RequestParam String name,
            @Parameter(description = "Hex color value (e.g. '#FF5733')") @RequestParam String hex) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()) {
                return ResponseEntity.status(401).body(NICHT_ANGEMELDET);
            }

            String username = auth.getName();

            // Validate inputs
            if (name == null || name.trim().isEmpty()) {
                return ResponseEntity.badRequest().body("Name is required");
            }
            if (name.length() > MAX_PARAM_LENGTH) {
                return ResponseEntity.badRequest().body("Name too long");
            }
            if (hex == null || !hex.matches("^#[0-9A-Fa-f]{6}$")) {
                return ResponseEntity.badRequest().body("Invalid hex color format. Expected: #RRGGBB");
            }

            UserPreference prefs = ladeOderNeu(username);

            prefs.getCustomColors().add(new UserPreference.NamedColor(name.trim(), hex));
            storage.save(prefs);

            aktualisiereSitzung(UserPreferencesBackingBean::save);

            log.debug("Added custom color '{}' ({}) for user {}", name, hex, Log.mail(username));
            return ResponseEntity.ok("OK");
        } catch (Exception e) {
            log.error("Error adding custom color", e);
            return ResponseEntity.status(500).body(INTERNER_FEHLER);
        }
    }

    @Operation(summary = "Delete a color from the palette",
               description = "Deletes a custom color by name or hides a predefined color.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Color deleted/hidden successfully"),
            @ApiResponse(responseCode = "401", description = "User is not authenticated"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    @PostMapping("/delete-color")
    public ResponseEntity<String> deleteColor(
            @Parameter(description = "Color key: custom color name or predefined theme file name") @RequestParam String colorKey) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()) {
                return ResponseEntity.status(401).body(NICHT_ANGEMELDET);
            }

            String username = auth.getName();

            if (colorKey == null || colorKey.trim().isEmpty()) {
                return ResponseEntity.badRequest().body("colorKey is required");
            }

            UserPreference prefs = storage.findByUniqueId(username);
            if (prefs == null) {
                return ResponseEntity.ok("OK"); // Nothing to delete
            }

            // Check if it's a custom color (try to remove by name)
            boolean removedCustom = prefs.getCustomColors().removeIf(c -> colorKey.equals(c.getName()));

            if (!removedCustom) {
                // It's a predefined color - hide it
                prefs.getHiddenColors().add(colorKey);
            }

            storage.save(prefs);

            aktualisiereSitzung(UserPreferencesBackingBean::save);

            log.debug("Deleted/hidden color '{}' for user {}", colorKey, Log.mail(username));
            return ResponseEntity.ok("OK");
        } catch (Exception e) {
            log.error("Error deleting color", e);
            return ResponseEntity.status(500).body(INTERNER_FEHLER);
        }
    }

    @Operation(summary = "Restore all hidden predefined colors",
               description = "Makes all hidden predefined colors visible again.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Colors restored successfully"),
            @ApiResponse(responseCode = "401", description = "User is not authenticated"),
            @ApiResponse(responseCode = "500", description = "Internal server error")
    })
    @PostMapping("/restore-colors")
    public ResponseEntity<String> restoreColors() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated()) {
                return ResponseEntity.status(401).body(NICHT_ANGEMELDET);
            }

            String username = auth.getName();

            UserPreference prefs = storage.findByUniqueId(username);
            if (prefs == null) {
                return ResponseEntity.ok("OK");
            }

            prefs.getHiddenColors().clear();
            storage.save(prefs);

            aktualisiereSitzung(UserPreferencesBackingBean::save);

            log.debug("Restored all hidden colors for user {}", Log.mail(username));
            return ResponseEntity.ok("OK");
        } catch (Exception e) {
            log.error("Error restoring colors", e);
            return ResponseEntity.status(500).body(INTERNER_FEHLER);
        }
    }

    /**
     * Karte 2792 (Entscheid Daniel): tour.js meldet das Ende einer Tour; danach sind Touren für diese Person aus
     * (Benutzer-Einstellungen, Schalter «Touren anzeigen»).
     */
    @Operation(summary = "Turn guided tours off or on for the current user",
               description = "Called by tour.js when a tour ends (aus=true). Stored in the user's preferences.")
    @PostMapping("/tour")
    public ResponseEntity<String> tour(@RequestParam(defaultValue = "true") boolean aus) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) {
            return ResponseEntity.status(401).body(NICHT_ANGEMELDET);
        }
        userPreferencesBackingBean.setTourAus(aus);
        return ResponseEntity.ok("OK");
    }

    private UserPreference ladeOderNeu(String username) {
        UserPreference prefs = storage.findByUniqueId(username);
        if (prefs == null) {
            prefs = new UserPreference();
            prefs.setUniqueId(username);
        }
        return prefs;
    }

    private static void wennGesetzt(String wert, Consumer<String> ziel) {
        if (wert != null && !wert.isEmpty()) {
            ziel.accept(wert);
        }
    }

    /** Best effort: the preferences are already in the database, a missing session must not fail the call. */
    private void aktualisiereSitzung(Consumer<UserPreferencesBackingBean> aenderung) {
        try {
            if (userPreferencesBackingBean != null) {
                aenderung.accept(userPreferencesBackingBean);
            }
        } catch (Exception e) {
            log.debug("Session bean update skipped (DB save succeeded): {}", e.getMessage());
        }
    }

    private static void validateHexColor(String customColor) {
        if (customColor != null && !customColor.isEmpty() && !customColor.matches("^#[0-9A-Fa-f]{6}$")) {
            throw new IllegalArgumentException("Invalid hex color format for 'customColor': '" + customColor + "'. Expected format: #RRGGBB");
        }
    }

    /** Karte 3086: «Überspringen» in der Farbauswahl beim ersten Anmelden (farbwahl.js); eine Wahl geht über /save. */
    @Operation(summary = "Skip the colour choice of the first login",
               description = "Keeps the colour of the instance and does not ask the current user again.")
    @PostMapping("/farbwahl-ueberspringen")
    public ResponseEntity<String> farbwahlUeberspringen() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) {
            return ResponseEntity.status(401).body("NOT_AUTHENTICATED");
        }
        userPreferencesBackingBean.farbwahlUeberspringen();
        return ResponseEntity.ok("OK");
    }

    private void validateParam(String name, String value, Set<String> allowed) {
        if (value != null && !value.isEmpty() && !allowed.contains(value)) {
            throw new IllegalArgumentException(
                    "Invalid value for '" + name + "': '" + value + "'. Allowed: " + allowed);
        }
    }

    private void validateLength(String name, String value) {
        if (value != null && value.length() > MAX_PARAM_LENGTH) {
            throw new IllegalArgumentException(
                    "Parameter '" + name + "' exceeds maximum length of " + MAX_PARAM_LENGTH);
        }
    }

    /**
     * Saves a preference value to a named cookie.
     */
    private void saveThemeToCookie(HttpServletResponse response, String cookieName, String value) {
        try {
            Cookie cookie = new Cookie(cookieName, value);
            cookie.setPath("/");
            cookie.setMaxAge(365 * 24 * 60 * 60); // 1 year
            // NOSONAR (S3330): the cookie carries exclusively the theme choice (e.g. "dark") and
            // MUST be readable by JavaScript, otherwise the page flickers in the wrong theme while
            // loading. It contains no secret and no session identifier; Secure and SameSite=Lax
            // are set (card 458).
            cookie.setHttpOnly(false); // NOSONAR — theme is read client-side via JavaScript
            cookie.setSecure(true);    // HTTPS only; harmless on http://localhost dev
            cookie.setAttribute("SameSite", "Lax");
            response.addCookie(cookie);
        } catch (Exception e) {
            log.error("Error saving cookie '{}': {}", cookieName, e.getMessage(), e);
        }
    }
}
