/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.web;

import ch.plaintext.BenutzermenuBeitrag;
import ch.plaintext.boot.table.TableStateOwner;
import ch.plaintext.boot.table.TableStateStore;
import jakarta.servlet.http.HttpServletRequest;
import ch.plaintext.boot.menu.MenuAutoConfiguration;
import ch.plaintext.boot.menu.MenuItemImpl;
import ch.plaintext.boot.menu.MenuModelBuilder;
import ch.plaintext.boot.menu.MenuSeitenAlias;
import ch.plaintext.boot.menu.SecurityProvider;
import ch.plaintext.boot.plugins.config.UrlRewriteConfig;
import ch.plaintext.boot.web.resource.RessourcenStandInitialisierer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;

/**
 * Registers the reusable web infrastructure.
 *
 * <p><b>Why an AutoConfiguration.</b> The classes carry {@code @Component}/{@code @Controller} and
 * therefore only became beans if the consuming application component-scans {@code ch.plaintext}.
 * That holds for the root app; an application that picks individual modules silently did not get
 * them — it starts without any error message and the URL rewriting is simply missing. Exactly this
 * class of bug only surfaces in production.
 *
 * <p>All beans are {@link ConditionalOnMissingBean}; an application can therefore replace each one
 * of them with its own without anything here getting in the way.
 *
 * <p>The debug controllers are deliberately <b>not</b> registered here: they expose internal paths
 * and menu structures and therefore belong behind a deliberate decision by the consuming
 * application (component scan or its own {@code @Bean} declaration).
 *
 * @author plaintext.ch
 * @since 1.494.0
 */
@Configuration
@AutoConfigureBefore(MenuAutoConfiguration.class)
@ConditionalOnWebApplication
@Import(UrlRewriteConfig.class)
@Slf4j
public class WebAutoConfiguration {

    /**
     * Reads the roles of the logged-in user from the Spring Security context and answers the
     * menu's visibility questions with them.
     *
     * <p><b>The order is security-relevant here</b>, see {@link AutoConfigureBefore} on this
     * class. {@link MenuAutoConfiguration} offers a permissive default provider
     * ({@code hasRole} always returns {@code true}), so that an app without security gets a menu
     * at all. Both beans are {@link ConditionalOnMissingBean} — without the ordering the default
     * would win and every menu item would be visible to everyone. Because the page access guard
     * derives its rules from the very same visibility, all pages would then be reachable as well.
     * A fail-open without any error message.
     * {@code SecurityProviderReihenfolgeTest} pins this down.
     *
     * @return the role provider
     */
    @Bean
    @ConditionalOnMissingBean(SecurityProvider.class)
    public SpringSecurityProvider springSecurityProvider() {
        log.info("Registering SpringSecurityProvider");
        return new SpringSecurityProvider();
    }

    /**
     * Uebernimmt die Projektversion als Marke fuer die Ressourcenadressen — Karte 1311.
     *
     * <p>Den {@code ResourceHandler} baut JSF, nicht Spring; er kommt an keine Eigenschaft
     * heran. Dieser Bean ist die einzige Bruecke: er laeuft beim Hochfahren einmal und setzt
     * die Marke, die danach in jeder Ressourcenadresse steht. Ohne ihn bliebe die Startzeit
     * der JVM stehen — auch richtig, aber sie wechselt bei jedem Neustart und wuerfe den
     * Zwischenspeicher oefter weg als noetig.
     *
     * @param version {@code plaintext.version}, ersatzweise {@code plaintext.root.version}
     * @return der Initialisierer
     */
    @Bean
    @ConditionalOnMissingBean(RessourcenStandInitialisierer.class)
    public RessourcenStandInitialisierer ressourcenStandInitialisierer(
            @Value("${plaintext.version:${plaintext.root.version:}}") String version) {
        return new RessourcenStandInitialisierer(version);
    }

    /** Karte 3159: data for the frame of pages without JSF, {@code templates/huelle/seite.html}. */
    @Bean
    @ConditionalOnMissingBean
    public SeitenHuelle seitenHuelle(ObjectProvider<MenuModelBuilder> menue, ObjectProvider<MenuSeitenAlias> alias,
                                     BeanFactory beans) {
        return new SeitenHuelle(menue, alias, beans);
    }

    /** Karte 3451: entries of the modules in the user menu, {@code templates/huelle} and {@code includes/topbar.xhtml}. */
    @Bean
    @ConditionalOnMissingBean
    public Benutzermenue benutzermenue(ObjectProvider<BenutzermenuBeitrag> beitraege, ObjectProvider<MenuItemImpl> menue,
                                       ObjectProvider<MenuSeitenAlias> alias, HttpServletRequest anfrage,
                                       @Value("${plaintext.version:${plaintext.root.version:dev}}") String version) {
        return new Benutzermenue(beitraege, menue, alias, anfrage, version);
    }

    /** Karte 3446: adjustable tables for pages without JSF. */
    @Bean
    @ConditionalOnMissingBean
    public Tabellen tabellen(ObjectProvider<TableStateStore> ablage, ObjectProvider<TableStateOwner> person, HttpServletRequest anfrage) {
        return new Tabellen(ablage, person, anfrage);
    }

    /**
     * Karte 3159: {@code ${i18n.text('…')}} in Thymeleaf templates. A variable instead of
     * {@code @i18n}, because Thymeleaf refuses bean references in {@code th:replace}, where the titles are passed.
     */
    @Bean
    public SmartInitializingSingleton i18nInThymeleaf(ObjectProvider<ThymeleafViewResolver> resolver, BeanFactory beans) {
        return () -> {
            if (beans.containsBean("i18n")) {
                resolver.ifAvailable(r -> r.addStaticVariable("i18n", beans.getBean("i18n")));
            }
        };
    }
}
