/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
/*
 * Copyright (C) plaintext.ch, 2026.
 */
package ch.plaintext.apitoken;

import ch.plaintext.mcpfreigabe.McpWerkzeugVerzeichnis;
import ch.plaintext.boot.plugins.jsf.FacesMessages;
import ch.plaintext.boot.plugins.jsf.ZeilenSchluessel;
import ch.plaintext.boot.plugins.security.PlaintextSecurityHolder;
import ch.plaintext.verbindung.Verbindungen;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.io.Serializable;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Map;

/**
 * Backing Bean for API Token management UI.
 * Supports multiple named tokens per user.
 * <p>
 * Tokens are only shown once at creation time (like GitHub PATs).
 * After creation, only metadata (name, expiry, last used) is displayed.
 *
 * @author Plaintext GmbH
 * @since 2026
 *
 * <h2>Why field injection stays here (java:S6813, card 1273)</h2>
 *
 * <p>This bean is <b>session-scoped and serializable</b> — the one case in which constructor
 * injection is the wrong answer. On a deserialization <b>no constructor runs</b>: a service
 * field set only through the
 * constructor stays {@code null} forever, and being {@code final} nothing can set it afterwards,
 * not even the context. A {@code NotSerializableException} would thereby turn into a permanent
 * {@code NullPointerException} (cards 915/1246). Field injection ({@code @Autowired}, not
 * {@code final}) lets the context refill the field after a deserialization — that is the house
 * rule, and {@code PlaintextSessionBeanSerialisierbarTest} enforces it as a build-breaking
 * guard.</p>
 *
 * <p>{@code java:S6813} demands the exact opposite at these fields, so both cannot hold at once.
 * The guard wins: it protects against a defect that is silent and permanent, the rule protects a
 * style. The suppression sits on the class because every injected service of such a bean falls
 * under the house rule — card 1273 carries the measurement and the decision.</p>
 */
@Component("apiTokenBean")
@Scope("session")
@Slf4j
@SuppressWarnings("java:S6813") // begruendet im Klassenkommentar oben (Karte 1273) — nicht umbauen
public class ApiTokenBackingBean implements Serializable {

    @Autowired
    private transient ApiTokenService apiTokenService;

    /** Caps the selectable scope by the user's roles (cards 1363/1365). */
    @Autowired
    private transient ApiTokenScopeDeckel scopeDeckel;

    @Autowired
    private transient ObjectProvider<Verbindungen> verbindungen;

    /** Karte 3385: the MCP tool groups of this instance; absent where no MCP server runs. */
    @Autowired
    private transient ObjectProvider<McpWerkzeugVerzeichnis> werkzeugVerzeichnis;

    @Getter
    private List<TokenDisplay> tokens = new ArrayList<>();

    @Getter
    @Setter
    private String newTokenName;

    @Getter
    @Setter
    private int newTokenValidityDays = JwtTokenService.DEFAULT_VALIDITY_DAYS;

    /**
     * Permission scope of the new token (card 312): {@code READ}, {@code WRITE} or
     * {@code ADMIN}. The default is deliberately {@code READ} — whoever needs more picks it
     * actively. Previously the issuing passed no scope at all, and the MCP filter read that as
     * ADMIN; that made every token created here a full-access token.
     */
    @Getter
    @Setter
    private String newTokenScope = "READ";

    /** Karte 3385: MCP tool groups the new token is limited to; empty = every module, as before. */
    @Getter
    @Setter
    private List<String> newTokenModule = new ArrayList<>();

    /** Karte 3385: tool groups of this instance as the module management names them; empty = no choice offered. */
    public List<String> getVerfuegbareModule() {
        McpWerkzeugVerzeichnis v = werkzeugVerzeichnis == null ? null : werkzeugVerzeichnis.getIfAvailable();
        return v == null || !apiTokenService.istModulbegrenzungMoeglich() ? List.of()
                : new ArrayList<>(v.werkzeugeJeGruppe().keySet());
    }

    /**
     * Selectable values for the scope, ascending by permission.
     *
     * <p><b>{@code WRITE} instead of {@code EINTRAGEN} (card 545, decision by Daniel 05.08.2026):</b>
     * the old name is still <em>accepted</em> by {@link McpBearerTokenFilter}, but no longer
     * <em>offered</em> here — existing tokens keep running unchanged, new legacy tokens are no
     * longer created. Both values grant the same authorities.</p>
     *
     * <p><b>{@code SESSION} has been dropped here (card 560, 05.08.2026).</b> The value was not an
     * MCP permission level, but the marker that a browser session may be built from the token via
     * {@code /token-login} — and that endpoint no longer exists. Continuing to offer the value
     * would have produced tokens that can no longer do anything: the
     * MCP bearer filter does not know {@code SESSION} and only grants {@code SCOPE_READ} for it.</p>
     *
     * <p>As with {@code EINTRAGEN}, the value is merely no longer <em>offered</em>. Existing
     * tokens with {@code scope=SESSION} remain valid and behave unchanged like
     * {@code READ} tokens; there is no migration and nobody is locked out.</p>
     *
     * <p><b>Capped by role since cards 1363/1365:</b> only the levels the user's roles allow
     * ({@link ApiTokenScopeDeckel}, default WRITE/ADMIN only for ADMIN/ROOT). Before, every
     * user chose freely, and the scope replaced the role in the apps. Empty = the app does not
     * allow this user any token ({@code lese-rollen}).</p>
     */
    public List<String> getVerfuegbareScopes() {
        return scopeDeckel.waehlbareScopes(eigeneRollen());
    }

    @Getter
    private int minValidityDays = JwtTokenService.MIN_VALIDITY_DAYS;

    @Getter
    private int maxValidityDays = JwtTokenService.MAX_VALIDITY_DAYS;

    /*
     * Karte 2991: the plaintext JWT lives in the JSF request map, never in a field of this
     * session bean. As a field it survived the Ajax response, and every reload (F5) rendered the
     * "Token erstellt" dialog again; it also sat in the serialized session. The request map dies
     * with the response that shows the dialog, so the token is visible exactly once.
     */
    private static final String NEUES_TOKEN = ApiTokenBackingBean.class.getName() + ".neuesToken";
    private static final String NEUES_TOKEN_NAME = ApiTokenBackingBean.class.getName() + ".neuesTokenName";

    @Value("${plaintext.baseurl:http://localhost:8080}")
    private String baseUrl;

    @Value("${plaintext.apitoken.endpoint:/api}")
    private String apiEndpointPath;

    private static final String NICHT_EINGELOGGT = "Nicht eingeloggt - bitte zuerst anmelden.";
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Card 3194: without plaintext-modul-freigabe there is no page to publish the expiry dates on. */
    public boolean isAblaufVeroeffentlichbar() {
        return verbindungen.getIfAvailable() != null;
    }

    /**
     * preRenderView listener (session-scoped instead of @ViewScoped): loads the tokens FRESH on
     * every page call (GET). The isPostback guard prevents a reload on every Ajax postback.
     */
    public void onLoad() {
        FacesContext ctx = FacesContext.getCurrentInstance();
        if (ctx != null && ctx.isPostback()) {
            return;
        }
        loadTokens();
    }

    private void loadTokens() {
        Long userId = PlaintextSecurityHolder.getId();
        if (userId == null) {
            log.warn("No authenticated user found, cannot load API tokens");
            return;
        }
        String mandat = PlaintextSecurityHolder.getMandat();

        List<ApiToken> apiTokens = apiTokenService.getAllTokens(userId, mandat);
        this.tokens = new ArrayList<>();

        for (ApiToken t : apiTokens) {
            TokenDisplay display = new TokenDisplay();
            display.setId(t.getId());
            display.setTokenName(t.getTokenName() != null ? t.getTokenName() : "Unbenannt");
            display.setCreatedAt(formatDate(t.getCreatedAt()));
            display.setLastUsedAt(t.getLastUsedAt() != null ? formatDate(t.getLastUsedAt()) : "Noch nie");
            display.setExpiresAt(formatDate(t.getExpiresAt()));
            display.setExpiresSoon(apiTokenService.willExpireSoon(t, Duration.ofDays(7)));
            display.setExpired(t.isExpired());
            display.setUserEmail(t.getUserEmail());
            display.setUseCount(t.getUseCount());
            // Karte 2992: null = row from before the scope column; its JWT may well carry WRITE/ADMIN
            display.setScope(t.getScope() != null ? t.getScope() : "unbekannt");
            display.setMcpModule(t.getMcpModule());

            if (t.getExpiresAt() != null) {
                long daysUntilExpiry = Duration.between(LocalDateTime.now(), t.getExpiresAt()).toDays();
                display.setDaysUntilExpiry(daysUntilExpiry);
            }

            this.tokens.add(display);
        }
    }

    private String formatDate(LocalDateTime date) {
        return date != null ? date.format(DATE_FORMAT) : "-";
    }

    /**
     * Create a new token with the given name.
     * The JWT is put into the request map and shown once in a dialog (Karte 2991).
     */
    public void createToken() {
        Long userId = PlaintextSecurityHolder.getId();
        if (userId == null) {
            addError(NICHT_EINGELOGGT);
            return;
        }
        String mandat = PlaintextSecurityHolder.getMandat();

        if (newTokenName == null || newTokenName.trim().isEmpty()) {
            addError("Bitte einen Namen für das Token eingeben.");
            return;
        }

        // Cards 1363/1365: the scope must not exceed what the user's roles allow. The select only
        // offers those levels; this check covers a manipulated postback.
        List<String> erlaubt = getVerfuegbareScopes();
        if (erlaubt.isEmpty()) {
            addError("Für Ihre Rollen sind in dieser Anwendung keine API-Tokens freigegeben.");
            return;
        }
        String verlangt = newTokenScope == null ? "" : newTokenScope.trim().toUpperCase(java.util.Locale.ROOT);
        if (!erlaubt.contains(verlangt)) {
            log.warn("API token scope {} refused for user {}: roles allow only {}", newTokenScope, userId, erlaubt);
            addError("Zugriff " + newTokenScope + " ist für Ihre Rollen nicht erlaubt (möglich: "
                    + String.join(", ", erlaubt) + ").");
            return;
        }

        // Karte 3385: only groups of this instance; the select offers those, this covers a manipulated postback.
        List<String> module = newTokenModule == null ? List.of() : newTokenModule;
        if (!getVerfuegbareModule().containsAll(module)) {
            addError("Unbekanntes Modul in der Auswahl.");
            return;
        }

        try {
            String jwt = apiTokenService.createToken(userId, mandat, newTokenName.trim(), PlaintextSecurityHolder.getUser(),
                    newTokenValidityDays, newTokenScope, module);
            zeigeEinmal(jwt, newTokenName.trim());
            addInfo("Token '" + newTokenName + "' wurde erstellt (" + newTokenValidityDays + " Tage gültig, Zugriff: " + newTokenScope + "). Bitte jetzt kopieren - es wird nicht erneut angezeigt!");
            log.info("API token '{}' created for user {} in mandat {}, validity {} days, scope {}", newTokenName, userId, mandat, newTokenValidityDays, newTokenScope);
            newTokenName = null;
            newTokenValidityDays = JwtTokenService.DEFAULT_VALIDITY_DAYS;
            newTokenModule = new ArrayList<>();
            loadTokens();
        } catch (IllegalStateException e) {
            addError(FacesMessages.grund(e));
        }
    }

    /**
     * Clear the one-time token display (after user has copied it).
     */
    public void dismissNewToken() {
        Map<String, Object> request = requestMap();
        request.remove(NEUES_TOKEN);
        request.remove(NEUES_TOKEN_NAME);
    }

    /** The JWT shown in the one-time dialog; {@code null} in every later request (Karte 2991). */
    public String getNewlyCreatedToken() {
        return (String) requestMap().get(NEUES_TOKEN);
    }

    public String getNewlyCreatedTokenName() {
        return (String) requestMap().get(NEUES_TOKEN_NAME);
    }

    private static void zeigeEinmal(String jwt, String name) {
        Map<String, Object> request = requestMap();
        request.put(NEUES_TOKEN, jwt);
        request.put(NEUES_TOKEN_NAME, name);
    }

    private static Map<String, Object> requestMap() {
        return FacesContext.getCurrentInstance().getExternalContext().getRequestMap();
    }

    /**
     * Regenerate a specific token.
     * The new JWT is shown once in the dialog.
     */
    public void regenerateToken(Long tokenId) {
        Long userId = PlaintextSecurityHolder.getId();
        if (userId == null) {
            addError(NICHT_EINGELOGGT);
            return;
        }
        String mandat = PlaintextSecurityHolder.getMandat();

        // Karte 2992: renewing keeps the old scope, so the role cap (cards 1363/1365) applies here
        // too: whoever lost ADMIN must not get an ADMIN token back by renewing an old one.
        String alterScope = apiTokenService.getAllTokens(userId, mandat).stream()
                .filter(t -> tokenId.equals(t.getId()))
                .map(ApiToken::getScope)
                .findFirst().orElse(null);
        if (alterScope != null && !getVerfuegbareScopes().contains(alterScope.toUpperCase(java.util.Locale.ROOT))) {
            addError("Zugriff " + alterScope + " ist für Ihre Rollen nicht mehr erlaubt - bitte ein neues Token erstellen.");
            return;
        }

        try {
            String jwt = apiTokenService.regenerateToken(tokenId, userId, mandat, PlaintextSecurityHolder.getUser());
            zeigeEinmal(jwt, "Erneuertes Token");
            addWarning("Token wurde erneuert. Bitte jetzt kopieren - es wird nicht erneut angezeigt! Der alte Token ist nicht mehr gültig.");
            loadTokens();
        } catch (Exception e) {
            addError("Fehler beim Erneuern: " + FacesMessages.grund(e));
        }
    }

    /**
     * Invalidate a specific token (soft-delete).
     */
    public void invalidateToken(Long tokenId) {
        Long userId = PlaintextSecurityHolder.getId();
        if (userId == null) {
            addError(NICHT_EINGELOGGT);
            return;
        }
        String mandat = PlaintextSecurityHolder.getMandat();

        apiTokenService.invalidateToken(tokenId, userId, mandat);
        addInfo("Token wurde invalidiert.");
        loadTokens();
    }

    // ---------- Karte 3173: Zwei-Tab-sichere Varianten ----------
    // Der Schluessel (Token-Id) kommt als render-zeitfester Request-Parameter (pt:zeilenAktion /
    // pt:deleteButton mit key=...). Der Eintrag wird nur in der sichtbaren Liste gesucht
    // ({@code tokens}); nicht gefunden: nichts tun und Meldung zeigen (Sicherheitsbedingung
    // Entscheid Daniel, 3173). Der Service prueft zwar Eigentum und Mandat, getroffen wuerde
    // trotzdem der falsche eigene Token.

    public void regenerateTokenBySchluessel() {
        sichtbarerToken().ifPresentOrElse(t -> regenerateToken(t.getId()), ZeilenSchluessel::fehltMeldung);
    }

    public void invalidateTokenBySchluessel() {
        sichtbarerToken().ifPresentOrElse(t -> invalidateToken(t.getId()), ZeilenSchluessel::fehltMeldung);
    }

    private Optional<TokenDisplay> sichtbarerToken() {
        Long id = ZeilenSchluessel.id();
        if (id == null) {
            return Optional.empty();
        }
        return tokens.stream().filter(t -> id.equals(t.getId())).findFirst();
    }

    /**
     * Get the API endpoint URL.
     */
    public String getApiEndpoint() {
        return baseUrl + apiEndpointPath;
    }

    /**
     * Get example curl command (using placeholder since token is not stored).
     */
    public String getCurlExample() {
        return "curl -H \"Authorization: Bearer <IHR_TOKEN>\" " + getApiEndpoint();
    }

    /**
     * Get example curl command with the newly created token.
     */
    public String getNewTokenCurlExample() {
        String jwt = getNewlyCreatedToken();
        if (jwt == null) return "";
        return "curl -H \"Authorization: Bearer " + jwt + "\" " + getApiEndpoint();
    }

    public boolean hasTokens() {
        return !tokens.isEmpty();
    }

    public boolean hasNewlyCreatedToken() {
        return getNewlyCreatedToken() != null;
    }

    /** Roles of the logged-in user as authority names ({@code ROLE_ADMIN}, ...). */
    private static List<String> eigeneRollen() {
        org.springframework.security.core.Authentication auth =
                org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return List.of();
        }
        return auth.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .toList();
    }

    private void addInfo(String message) {
        FacesMessages.info("Erfolg", message);
    }

    private void addWarning(String message) {
        FacesMessages.warn("Hinweis", message);
    }

    private void addError(String message) {
        FacesMessages.error("Fehler", message);
    }

    /**
     * Display model for tokens in the UI.
     * Does NOT contain the token value (only metadata).
     */
    @Getter
    @Setter
    public static class TokenDisplay implements Serializable {
        private Long id;
        private String tokenName;
        private String createdAt;
        private String lastUsedAt;
        private String expiresAt;
        private String userEmail;
        private boolean expiresSoon;
        private boolean expired;
        private long daysUntilExpiry;
        private long useCount;
        private String scope;
        /** Karte 3385: comma-separated groups, {@code null} = every module. */
        private String mcpModule;
    }
}
