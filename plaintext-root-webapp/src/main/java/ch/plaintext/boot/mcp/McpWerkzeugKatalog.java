/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.util.SimpleMethodInvocation;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * </ol>
 */
@Slf4j
public class McpWerkzeugKatalog implements McpSyncListFilter<McpSchema.Tool> {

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

    private final Supplier<List<Object>> werkzeugBeans;
    private final MethodSecurityExpressionHandler ausdruecke;
    private volatile Map<String, Eintrag> eintraege;

    public McpWerkzeugKatalog(Supplier<List<Object>> werkzeugBeans, MethodSecurityExpressionHandler ausdruecke) {
        this.werkzeugBeans = werkzeugBeans;
        this.ausdruecke = ausdruecke;
    }

    Map<String, Eintrag> eintraege() {
        Map<String, Eintrag> e = eintraege;
        if (e == null) {
            e = new HashMap<>();
            for (Object bean : werkzeugBeans.get()) {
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
            eintraege = e;
        }
        return e;
    }

    // ------------------------------------------------------------------ Hints

    /** Replaces the tools of the given specifications by tools with complete hints. */
    public List<SyncToolSpecification> mitHinweisen(List<SyncToolSpecification> specs) {
        return specs.stream().map(s -> new SyncToolSpecification(mitHinweisen(s.tool()), s.callHandler())).toList();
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

    @Override
    public boolean isVisible(McpTransportContext transportContext, McpSchema.Tool tool) {
        Eintrag e = eintraege().get(tool.name());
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
            log.debug("MCP tools/list: {} not decidable without arguments ({})", tool.name(), ex.getMessage());
            return true;
        }
    }
}
