/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.mcpaudit.McpAufruf;
import ch.plaintext.mcpfreigabe.McpFreigabe;
import ch.plaintext.mcpfreigabe.McpWerkzeugVerzeichnis;
import ch.plaintext.modules.ModulApiUmsetzung;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncListFilter;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.security.access.expression.ExpressionUtils;
import org.springframework.security.access.expression.method.MethodSecurityExpressionHandler;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Karte 2583: what a client sees of the MCP tools, for root and every loaded module in one place.
 *
 * <ol>
 *   <li><b>Hints</b> (Claude connector directory: every tool needs a title and readOnlyHint/destructiveHint).
 *       Spring AI fills {@code @McpTool} defaults (title = name, readOnlyHint false, destructiveHint true), which
 *       is wrong for every reading tool. A tool that declares its own title keeps its annotations as written;
 *       otherwise they are derived from the {@code @PreAuthorize} scope, which {@code PlaintextMcpScopeVertragTest}
 *       guarantees for every tool: only {@code SCOPE_READ} = read-only, everything else destructive (the directory
 *       review asks for readOnlyHint or destructiveHint true on every tool, claude.com/docs/connectors/building/review-criteria).</li>
 *   <li><b>{@code tools/list} by the caller's rights</b>: a tool is listed only if its {@code @PreAuthorize}
 *       expression holds for the current token (roles, {@code @modulRolle}, scope). A customer of folien then
 *       sees the presentation tools, not 120 admin tools. Listing only; the call is still checked by the
 *       annotation itself (MCP SDK contract of {@link McpSyncListFilter}).</li>
 *   <li><b>Pages of the same jar</b> (Karte 2607/2606): a tool from a jar that has menu pages is listed and
 *       callable only if the caller may open one of them ({@link MenuItemImpl#isOn()}, the rule of the page guard:
 *       menu roles, {@code plaintext.menu.module-roles}, module enabled, tenant). Without it a customer of folien saw
 *       the invoices, contacts, mailbox and operator tools, whose modules guard only their pages or check in the
 *       method body. Jars without pages are unaffected.</li>
 *   <li><b>Capabilities</b> (Karte 2697): a group is the jar a tool comes from ({@link #gruppeVon}). The connection
 *       URL may choose groups, {@code /mcp?faehigkeiten=kalender,mail}; then only their tools are listed and callable,
 *       plus {@value #EINSTIEG}, which lists the groups. Without the parameter nothing changes. A view to save tokens,
 *       not a right: the rights are the rules above.</li>
 *   <li><b>Release per module and role</b> (Karte 2876): if an {@link McpFreigabe} is present (module management),
 *       a tool is listed and callable only if its group is released for the caller's role and tenant. A refused call
 *       is logged. Without it nothing changes (the shell works without the module management).</li>
 *   <li><b>Audit</b> (Karte 2987): every call, also a refused one, is published as {@link McpAufruf} (metadata only).</li>
 *   <li><b>Modules of the token</b> (Karte 3385): an API token can be issued for some tool groups only; the bearer
 *       filter turns them into {@link McpFreigabe#TOKEN_MODUL} authorities. With at least one, a tool is listed and
 *       callable only if its group is among them, {@value #EINSTIEG} excepted. Independent of the release above: a
 *       lifted lock there does not widen the token, and the list cannot be changed through the token.</li>
 * </ol>
 */
@Slf4j
@ModulApiUmsetzung(beschreibung = "Lists every MCP tool of the instance by group (jar without plaintext- and version), regardless of the caller's rights.",
        seiteneffekte = ModulApiUmsetzung.Seiteneffekte.KEINE,
        hinweise = {"Tools without @McpTool are in the group ohne-gruppe", "list_faehigkeiten is not listed, it is always visible"},
        beispiele = {"werkzeugeJeGruppe() -> {modul-kalender=[create_event, list_events]}"})
public class McpWerkzeugKatalog implements McpSyncListFilter<McpSchema.Tool>, McpWerkzeugVerzeichnis {

    /** One tool method with its target bean (for the expression context). */
    record Eintrag(Object bean, Method methode, String ausdruck, McpTool tool) { }

    /** Tool names that reach outside the instance (mail, messenger, remote sync). */
    private static final Pattern AUSSEN = Pattern.compile("(^|_)(send|sende|reply|push|sync|versand|serienversand)(_|$)");
    /**
     * Listing rule for a tool without {@code @PreAuthorize}: PlaintextMcpScopeVertragTest only lets those through as
     * justified exceptions that check in the method body, all of them SCOPE_ADMIN and role ADMIN/ROOT
     * (settings, api tokens, secrets). Hiding them from everybody else changes the listing only.
     */
    static final String OHNE_ANNOTATION = "hasAuthority('SCOPE_ADMIN') and hasAnyRole('ADMIN','ROOT')";
    private static final Pattern NUR_LESEN = Pattern.compile("SCOPE_READ");
    private static final Pattern ANDERER_SCOPE = Pattern.compile("SCOPE_(?!READ\\b)[A-Z]+");
    /** Karte 2697: the tool that lists the capabilities; always visible. */
    static final String EINSTIEG = "list_faehigkeiten";
    /** Karte 2697: query parameter of the connection URL. */
    static final String PARAMETER = "faehigkeiten";
    private static final Pattern VERSION = Pattern.compile("-\\d+(\\.\\d+)+(-[^/]*)?$");

    private final Supplier<List<Object>> werkzeugBeans;
    private final MethodSecurityExpressionHandler ausdruecke;
    private final Supplier<Collection<MenuItemImpl>> seiten;
    /** Karte 2876: the release of the module management, {@code null} supplied if it is not loaded. */
    private final Supplier<McpFreigabe> freigabe;
    /** Karte 2987: receives every call after it happened. */
    private final Consumer<McpAufruf> audit;
    /** Karte 2876: names of all registered tools, also those without {@code @McpTool} (group {@value #OHNE_GRUPPE}). */
    private final Set<String> alleNamen = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Group of tools that are not found as an {@code @McpTool} method (registered by hand). */
    static final String OHNE_GRUPPE = "ohne-gruppe";
    private volatile Map<String, Eintrag> eintraege;
    private volatile Map<String, List<MenuItemImpl>> seitenJeQuelle;

    public McpWerkzeugKatalog(Supplier<List<Object>> werkzeugBeans, MethodSecurityExpressionHandler ausdruecke,
                              Supplier<Collection<MenuItemImpl>> seiten) {
        this(werkzeugBeans, ausdruecke, seiten, () -> null, a -> { });
    }

    public McpWerkzeugKatalog(Supplier<List<Object>> werkzeugBeans, MethodSecurityExpressionHandler ausdruecke,
                              Supplier<Collection<MenuItemImpl>> seiten, Supplier<McpFreigabe> freigabe,
                              Consumer<McpAufruf> audit) {
        this.werkzeugBeans = werkzeugBeans;
        this.ausdruecke = ausdruecke;
        this.seiten = seiten;
        this.freigabe = freigabe;
        this.audit = audit;
    }

    Map<String, Eintrag> eintraege() {
        Map<String, Eintrag> e = eintraege;
        if (e == null) {
            e = new HashMap<>();
            for (Object bean : werkzeugBeans.get()) {
                eintraegeVon(bean, e);
            }
            eintraege = e;
        }
        return e;
    }

    private static void eintraegeVon(Object bean, Map<String, Eintrag> e) {
        Class<?> klasse = AopUtils.getTargetClass(bean);
        for (Method m : ReflectionUtils.getUniqueDeclaredMethods(klasse)) {
            McpTool t = AnnotatedElementUtils.findMergedAnnotation(m, McpTool.class);
            if (t == null) {
                continue;
            }
            PreAuthorize p = AnnotatedElementUtils.findMergedAnnotation(m, PreAuthorize.class);
            if (p == null) {
                p = AnnotatedElementUtils.findMergedAnnotation(klasse, PreAuthorize.class);
            }
            String name = t.name().isBlank() ? m.getName() : t.name();
            e.put(name, new Eintrag(bean, m, p == null ? null : p.value(), t));
        }
    }

    // ------------------------------------------------------------------ Hints

    /** Replaces the tools of the given specifications by tools with complete hints. */
    public List<SyncToolSpecification> mitHinweisen(List<SyncToolSpecification> specs) {
        specs.forEach(s -> alleNamen.add(s.tool().name()));
        return specs.stream().map(s -> new SyncToolSpecification(mitHinweisen(s.tool()),
                (exchange, anfrage) -> protokolliert(s.tool().name(),
                        () -> ohneDoppeltenText(s.callHandler().apply(exchange, anfrage))))).toList();
    }

    /** Karte 2987: checks and runs one call and publishes its outcome, also when it throws. */
    private McpSchema.CallToolResult protokolliert(String werkzeug, Supplier<McpSchema.CallToolResult> aufruf) {
        long start = System.nanoTime();
        McpAufruf.Ergebnis ergebnis = McpAufruf.Ergebnis.FEHLER;
        try {
            McpSchema.CallToolResult abweisung = abweisung(werkzeug);
            McpSchema.CallToolResult r = abweisung != null ? abweisung : aufruf.get();
            if (r == null || !Boolean.TRUE.equals(r.isError())) {
                ergebnis = McpAufruf.Ergebnis.OK;
            } else if (abweisung != null || !erlaubt(werkzeug)) {
                // @PreAuthorize refuses inside the call; Spring AI turns that into an ordinary error result.
                ergebnis = McpAufruf.Ergebnis.ABGEWIESEN;
            }
            return r;
        } finally {
            melde(werkzeug, ergebnis, (System.nanoTime() - start) / 1_000_000);
        }
    }

    /** The refusal of a call the caller may not make, {@code null} if it may run. */
    private McpSchema.CallToolResult abweisung(String werkzeug) {
        String grund = null;
        if (!seiteErlaubt(werkzeug) || !freigegebenProtokolliert(werkzeug)) {
            grund = " ist für dieses Konto nicht freigeschaltet.";
        } else if (!modulErlaubt(werkzeug)) {
            log.warn("SECURITY: MCP-Aufruf abgelehnt (Karte 3385, Modul nicht im Token): Werkzeug {}, Gruppe {}",
                    werkzeug, gruppeOderOhne(werkzeug));
            grund = " gehört zu keinem Modul, für das dieses Token ausgestellt wurde.";
        } else if (!gewaehlt(werkzeug)) {
            grund = " gehört zu keiner gewählten Fähigkeit (" + PARAMETER + " in der Verbindungs-URL); siehe " + EINSTIEG + ".";
        }
        return grund == null ? null : McpSchema.CallToolResult.builder().isError(true)
                .addTextContent("Werkzeug " + werkzeug + grund).build();
    }

    /** A failing listener must never turn a finished call into an error. */
    private void melde(String werkzeug, McpAufruf.Ergebnis ergebnis, long millis) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            Eintrag e = eintraege().get(werkzeug);
            audit.accept(new McpAufruf(auth == null ? null : auth.getName(), merkmal(auth, "PROPERTY_MYUSERID_"),
                    merkmal(auth, "PROPERTY_TOKEN_MANDAT_"), merkmal(auth, McpFreigabe.TOKEN_KENNUNG), werkzeug,
                    gruppeOderOhne(werkzeug), e != null && nurLesen(e.ausdruck()), ergebnis, millis));
        } catch (RuntimeException ex) {
            log.warn("MCP-Audit fehlgeschlagen (Karte 2987): Werkzeug {}, {}", werkzeug, ex.getClass().getSimpleName());
        }
    }

    private static String merkmal(Authentication auth, String praefix) {
        return auth == null ? null : auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(x -> x != null && x.startsWith(praefix)).map(x -> x.substring(praefix.length()))
                .findFirst().orElse(null);
    }

    /**
     * Karte 2612: spring-ai-mcp-annotations (2.0.2) schreibt bei einer Ausnahme «Meldung + Zeilenumbruch + Meldung der
     * Ursache»; ohne Ursache steht dieselbe Meldung zweimal da. Dann bleibt sie einmal stehen.
     */
    static McpSchema.CallToolResult ohneDoppeltenText(McpSchema.CallToolResult r) {
        if (r == null || !Boolean.TRUE.equals(r.isError()) || r.content() == null || r.content().size() != 1
                || !(r.content().get(0) instanceof McpSchema.TextContent t) || t.text() == null) {
            return r;
        }
        String text = t.text();
        String sep = System.lineSeparator();
        int haelfte = (text.length() - sep.length()) / 2;
        if (haelfte <= 0 || !text.startsWith(sep, haelfte) || !text.substring(0, haelfte).equals(text.substring(haelfte + sep.length()))) {
            return r;
        }
        return McpSchema.CallToolResult.builder().isError(true).addTextContent(text.substring(0, haelfte)).build();
    }

    McpSchema.Tool mitHinweisen(McpSchema.Tool tool) {
        Eintrag e = eintraege().get(tool.name());
        if (e == null || eigenerTitel(e.tool())) {
            return tool;
        }
        boolean lesen = nurLesen(e.ausdruck());
        String titel = titel(tool.name());
        McpSchema.ToolAnnotations a = McpSchema.ToolAnnotations.builder()
                .title(titel)
                .readOnlyHint(lesen)
                // The directory wants readOnlyHint OR destructiveHint true; creating also changes data.
                .destructiveHint(!lesen)
                .idempotentHint(lesen)
                .openWorldHint(AUSSEN.matcher(tool.name()).find())
                .build();
        return new McpSchema.Tool(tool.name(), titel, tool.description(), tool.inputSchema(), tool.outputSchema(), a,
                tool.meta(), tool.icons());
    }

    static boolean eigenerTitel(McpTool t) {
        return !t.title().isBlank() || !t.annotations().title().isBlank();
    }

    /** Read-only = the barrier names {@code SCOPE_READ} and no other scope. */
    static boolean nurLesen(String ausdruck) {
        return ausdruck != null && NUR_LESEN.matcher(ausdruck).find() && !ANDERER_SCOPE.matcher(ausdruck).find();
    }

    /** {@code list_praesentationen} → {@code List praesentationen}. */
    static String titel(String name) {
        String t = name.replace('_', ' ').strip();
        return t.isEmpty() ? name : t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    // ------------------------------------------------------------------ tools/list

    /**
     * Karte 2607: may the caller open a page of the tool's jar? True for unknown tools, jars without pages and
     * calls without a caller (stdio, tests).
     */
    boolean seiteErlaubt(String werkzeug) {
        Eintrag e = eintraege().get(werkzeug);
        // Karte 2697: the entry to the capabilities lists only what the caller may use anyway.
        if (e == null || EINSTIEG.equals(werkzeug) || !angemeldet()) {
            return true;
        }
        List<MenuItemImpl> s = seitenJeQuelle().get(MenuItemImpl.quelleVon(AopUtils.getTargetClass(e.bean())));
        return s == null || s.stream().anyMatch(MenuItemImpl::isOn);
    }

    private Map<String, List<MenuItemImpl>> seitenJeQuelle() {
        Map<String, List<MenuItemImpl>> m = seitenJeQuelle;
        if (m == null) {
            m = new HashMap<>();
            for (MenuItemImpl i : seiten.get()) {
                if (i.getQuelle() != null) {
                    m.computeIfAbsent(i.getQuelle(), k -> new java.util.ArrayList<>()).add(i);
                }
            }
            seitenJeQuelle = m;
        }
        return m;
    }

    private static boolean angemeldet() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && !(auth instanceof AnonymousAuthenticationToken);
    }

    // ------------------------------------------------------------------ release per module and role (Karte 2876)

    /** Is the tool's group released for the caller? True without a caller, for the entry and without a release. */
    boolean freigegeben(String werkzeug) {
        if (EINSTIEG.equals(werkzeug) || !angemeldet()) {
            return true;
        }
        McpFreigabe f = freigabe.get();
        return f == null || f.erlaubt(gruppeOderOhne(werkzeug));
    }

    /** Call path: like {@link #freigegeben}, a refusal is logged (who, tool, group). */
    private boolean freigegebenProtokolliert(String werkzeug) {
        if (freigegeben(werkzeug)) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        log.warn("SECURITY: MCP-Aufruf abgelehnt (Karte 2876, Modul nicht freigegeben): Werkzeug {}, Gruppe {}, Benutzer {}",
                werkzeug, gruppeOderOhne(werkzeug), auth == null ? "?" : auth.getName());
        return false;
    }

    // ------------------------------------------------------------------ modules of the token (Karte 3385)

    /** Is the tool's group among the groups the token was issued for? True without a list, for the entry and without a caller. */
    boolean modulErlaubt(String werkzeug) {
        if (EINSTIEG.equals(werkzeug) || !angemeldet()) {
            return true;
        }
        Set<String> module = new HashSet<>();
        for (GrantedAuthority a : SecurityContextHolder.getContext().getAuthentication().getAuthorities()) {
            String s = a.getAuthority();
            if (s != null && s.startsWith(McpFreigabe.TOKEN_MODUL)) {
                module.add(s.substring(McpFreigabe.TOKEN_MODUL.length()));
            }
        }
        return module.isEmpty() || module.contains(gruppeOderOhne(werkzeug));
    }

    private String gruppeOderOhne(String werkzeug) {
        String g = gruppe(werkzeug);
        return g == null ? OHNE_GRUPPE : g;
    }

    @Override
    public Map<String, List<String>> werkzeugeJeGruppe() {
        Set<String> namen = new HashSet<>(alleNamen);
        namen.addAll(eintraege().keySet());
        namen.remove(EINSTIEG);
        Map<String, List<String>> m = new TreeMap<>();
        for (String name : namen) {
            m.computeIfAbsent(gruppeOderOhne(name), k -> new ArrayList<>()).add(name);
        }
        m.values().forEach(Collections::sort);
        return m;
    }

    // ------------------------------------------------------------------ capabilities (Karte 2697)

    /**
     * Group of a jar location: file name without version and {@code plaintext-} prefix, e.g.
     * {@code …/plaintext-modul-kalender-1.4.0.jar!/} → {@code modul-kalender}; a build folder {@code …/x/target/classes/}
     * → {@code x}.
     */
    static String gruppeVon(String quelle) {
        if (quelle == null) {
            return null;
        }
        String q = quelle.replaceAll("[!/]+$", "");
        if (q.endsWith("BOOT-INF/classes")) {
            return "anwendung";
        }
        if (q.endsWith("/target/classes")) {
            q = q.substring(0, q.length() - "/target/classes".length());
        }
        q = q.substring(q.lastIndexOf('/') + 1).replaceFirst("\\.jar$", "");
        q = VERSION.matcher(q).replaceFirst("");
        return q.startsWith("plaintext-") ? q.substring("plaintext-".length()) : q;
    }

    String gruppe(String werkzeug) {
        Eintrag e = eintraege().get(werkzeug);
        return e == null ? null : gruppeVon(MenuItemImpl.quelleVon(AopUtils.getTargetClass(e.bean())));
    }

    /** Groups chosen in the connection URL; empty = all. */
    static Set<String> gewaehlteGruppen() {
        String p = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes r
                ? r.getRequest().getParameter(PARAMETER) : null;
        if (p == null || p.isBlank()) {
            return Set.of();
        }
        Set<String> s = new HashSet<>();
        for (String g : p.split(",")) {
            if (!g.isBlank()) {
                s.add(g.strip().toLowerCase(Locale.ROOT));
            }
        }
        return s;
    }

    /** {@code kalender} chooses {@code modul-kalender}: the whole name or its last part(s) after a dash. */
    static boolean passt(String gruppe, Set<String> gewaehlt) {
        return gruppe != null && gewaehlt.stream().anyMatch(g -> gruppe.equals(g) || gruppe.endsWith("-" + g));
    }

    /** Karte 2697: is the tool in a chosen group (or nothing chosen)? */
    boolean gewaehlt(String werkzeug) {
        Set<String> g = gewaehlteGruppen();
        return g.isEmpty() || EINSTIEG.equals(werkzeug) || passt(gruppe(werkzeug), g);
    }

    /** Karte 2697: group → tools the caller may use, regardless of the chosen groups. */
    public Map<String, List<String>> faehigkeiten() {
        Map<String, List<String>> m = new TreeMap<>();
        for (String name : eintraege().keySet()) {
            if (!EINSTIEG.equals(name) && erlaubt(name)) {
                m.computeIfAbsent(String.valueOf(gruppe(name)), k -> new ArrayList<>()).add(name);
            }
        }
        m.values().forEach(Collections::sort);
        return m;
    }

    @Override
    public boolean isVisible(McpTransportContext transportContext, McpSchema.Tool tool) {
        return gewaehlt(tool.name()) && erlaubt(tool.name());
    }

    /** Rights of the caller (rules 2, 3, 5 and 7), without the chosen groups. */
    boolean erlaubt(String name) {
        if (!seiteErlaubt(name) || !freigegeben(name) || !modulErlaubt(name)) {
            return false;
        }
        Eintrag e = eintraege().get(name);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String ausdruck = e == null ? null : e.ausdruck() == null ? OHNE_ANNOTATION : e.ausdruck();
        if (ausdruck == null || auth == null || auth instanceof AnonymousAuthenticationToken || ausdruck.contains("#")) {
            // Unknown tool, no caller (stdio, tests) or a rule over the call arguments (#id, which would silently be
            // null here): list it; the call is checked anyway.
            return true;
        }
        try {
            EvaluationContext ctx = ausdruecke.createEvaluationContext(auth,
                    new SimpleMethodInvocation(e.bean(), e.methode()));
            Expression x = ausdruecke.getExpressionParser().parseExpression(ausdruck);
            return ExpressionUtils.evaluateAsBoolean(x, ctx);
        } catch (RuntimeException ex) {
            // Not decidable without the call (e.g. a bean that needs a request): list it.
            log.debug("MCP tools/list: {} not decidable without arguments ({})", name, ex.getMessage());
            return true;
        }
    }
}
