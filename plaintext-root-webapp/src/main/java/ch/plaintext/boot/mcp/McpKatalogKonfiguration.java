/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.mcp;

import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.mcpfreigabe.McpFreigabe;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.customizer.McpSyncServerCustomizer;
import org.springframework.ai.mcp.server.common.autoconfigure.annotations.McpServerAnnotationScannerAutoConfiguration.ServerMcpAnnotatedBeans;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;

import java.util.List;

/**
 * Karte 2583: wires {@link McpWerkzeugKatalog} (hints, tools/list by rights) and the server metadata
 * ({@link McpServerInfoProperties}) into the Spring AI MCP server of the shell.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(McpSyncServer.class)
@EnableConfigurationProperties(McpServerInfoProperties.class)
public class McpKatalogKonfiguration {

    @Bean
    McpWerkzeugKatalog mcpWerkzeugKatalog(ObjectProvider<ServerMcpAnnotatedBeans> beans, ApplicationContext ctx,
                                          ObjectProvider<McpFreigabe> freigabe) {
        DefaultMethodSecurityExpressionHandler ausdruecke = new DefaultMethodSecurityExpressionHandler();
        // Bean references in expressions (@modulRolle.darf('x')) need the context.
        ausdruecke.setApplicationContext(ctx);
        return new McpWerkzeugKatalog(() -> {
            ServerMcpAnnotatedBeans b = beans.getIfAvailable();
            return b == null ? List.of() : b.getBeansByAnnotation(McpTool.class);
        }, ausdruecke, () -> ctx.getBeansOfType(MenuItemImpl.class).values(), freigabe::getIfAvailable,
                ctx::publishEvent);
    }

    /** Karte 2697: {@code list_faehigkeiten}, the entry to the tool groups. */
    @Bean
    McpFaehigkeitenTools mcpFaehigkeitenTools(ObjectProvider<McpWerkzeugKatalog> katalog) {
        return new McpFaehigkeitenTools(katalog);
    }

    /** Spring AI builds the tool list from the bean {@code toolSpecs}; the hints are completed on the way. */
    @Bean
    static BeanPostProcessor mcpWerkzeugHinweise(ObjectProvider<McpWerkzeugKatalog> katalog) {
        return new BeanPostProcessor() {
            @Override
            @SuppressWarnings("unchecked")
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof List<?> l && !l.isEmpty() && l.getFirst() instanceof SyncToolSpecification) {
                    return katalog.getObject().mitHinweisen((List<SyncToolSpecification>) l);
                }
                return bean;
            }
        };
    }

    /**
     * Primary, because Spring AI injects one {@code Optional<McpSyncServerCustomizer>} and brings its own
     * (immediate execution on the servlet thread). That one is repeated here: the list filter reads the caller
     * from the SecurityContext of exactly that thread.
     */
    @Bean
    @Primary
    McpSyncServerCustomizer plaintextMcpServerCustomizer(McpWerkzeugKatalog katalog, McpServerInfoProperties info,
                                                        Environment umgebung) {
        return builder -> {
            builder.immediateExecution(true);
            builder.addToolFilter(katalog);
            builder.serverInfo(info.implementation(
                    umgebung.getProperty("spring.ai.mcp.server.name", "plaintext"),
                    umgebung.getProperty("spring.ai.mcp.server.version", "1.0.0")));
        };
    }
}
