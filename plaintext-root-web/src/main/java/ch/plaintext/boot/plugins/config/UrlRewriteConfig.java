/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.config;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.util.function.SingletonSupplier;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * URL Rewrite Filter to map .html to .xhtml for JSF pages
 * This allows users to access pages with .html extension while keeping Swagger working
 */
@Slf4j
@Configuration
public class UrlRewriteConfig {

    private static final String CONTROLLER = "requestMappingHandlerMapping";

    @Bean
    public FilterRegistrationBean<HtmlToXhtmlRewriteFilter> htmlRewriteFilter(
            @Qualifier(CONTROLLER) ObjectProvider<RequestMappingHandlerMapping> controller) {
        FilterRegistrationBean<HtmlToXhtmlRewriteFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new HtmlToXhtmlRewriteFilter(
                SingletonSupplier.of(() -> controllerSeiten(controller.getIfAvailable()))));
        registration.addUrlPatterns("*.html", "*.htm", "*.xhtml");
        // Card 612 (08.08.2026): + 30 instead of + 1.
        //
        // This filter has to run AFTER the pathParameterFilter, so that a URL such as
        // /login.html;jsessionid=... already arrives here cleaned up -- otherwise it does not
        // end in .html and the urlPattern does not match.
        //
        // The pathParameterFilter in turn had to move behind Spring's ForwardedHeaderFilter
        // (+10), because otherwise its sendRedirect() is built with the connector's scheme
        // (http) instead of the one of the original request (https). Both conditions together
        // give:
        //
        //   ForwardedHeaderFilter  +10   fix up scheme/host
        //   PathParameterFilter    +20   clean up the path, redirect with the correct scheme
        //   htmlRewriteFilter      +30   <- here, only ever sees cleaned-up paths
        //
        // Still after the Swagger filter and before Spring Security (-100).
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 30);
        registration.setName("htmlRewriteFilter");
        return registration;
    }

    /**
     * Karte 3159: takes {@code *.html} and {@code *.htm} away from the FacesServlet, whatever the application.yml of the
     * instance maps. JSF pages arrive there as {@code .xhtml} through the filter above; what is still {@code .html}
     * afterwards belongs to a controller, and an extension mapping would win against the DispatcherServlet.
     */
    @Bean
    static BeanPostProcessor facesServletOhneHtml() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                if (bean instanceof ServletRegistrationBean<?> r && "facesServletRegistrationBean".equals(name)) {
                    r.setUrlMappings(r.getUrlMappings().stream()
                            .filter(m -> !"*.html".equals(m) && !"*.htm".equals(m)).toList());
                }
                return bean;
            }
        };
    }

    /** Karte 3403: is {@code adresse} ({@code /x.html}) the page of a controller? {@code false} without a Spring context. */
    public static boolean istControllerSeite(ServletContext servletContext, String adresse) {
        WebApplicationContext spring = WebApplicationContextUtils.getWebApplicationContext(servletContext);
        return spring != null && spring.containsBean(CONTROLLER)
                && controllerSeiten(spring.getBean(CONTROLLER, RequestMappingHandlerMapping.class)).contains(adresse);
    }

    /** Karte 3062: fest zugeordnete .html-Adressen der Controller; sie sind keine JSF-Seiten. */
    static Set<String> controllerSeiten(RequestMappingHandlerMapping controller) {
        return controller == null ? Set.of() : controller.getHandlerMethods().keySet().stream()
                .flatMap(m -> m.getDirectPaths().stream())
                .filter(p -> p.endsWith(".html"))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Rewrites .html requests to .xhtml for JSF pages only, and leads the .xhtml address of a controller page to its .html address
     * Excludes Swagger and other technical URLs
     */
    @RequiredArgsConstructor
    public static class HtmlToXhtmlRewriteFilter implements Filter {

        /** Erst bei der ersten Anfrage gefragt: Filter entstehen vor den Controllern. */
        private final Supplier<Set<String>> controllerSeiten;

        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            HttpServletRequest httpRequest = (HttpServletRequest) request;
            // Strip path parameters (Card 612): the filter is selected via the servlet path
            // (*.html) — where the container has already removed ";jsessionid=..." — but decides
            // here based on getRequestURI(), where it is still present. Without this cut
            // "/kontakte.html;jsessionid=X" does not end in ".html", the rewrite to .xhtml does
            // not happen and the request runs into a resource that does not physically exist.
            // Normally the pathParameterFilter has already cleared this away beforehand; this
            // line keeps the module correct even without it.
            String path = stripPathParameters(httpRequest.getRequestURI());

            // Skip Swagger, OAuth2 and technical URLs
            if (path.contains("/swagger") ||
                path.contains("/swagger-ui") ||
                path.contains("/webjars") ||
                path.contains("/api-docs") ||
                path.contains("/v3/api-docs") ||
                path.contains("/actuator") ||
                path.contains("/oauth2/") ||
                path.contains("/login/oauth2/")) {
                chain.doFilter(request, response);
                return;
            }

            // Karte 3403: a page that moved from JSF to a controller keeps its old address (bookmarks, links in
            // applications). Only addresses of controllers match, so the target is never taken from the request.
            if (path.endsWith(".xhtml")) {
                String html = path.substring(httpRequest.getContextPath().length()).replaceAll("\\.xhtml$", ".html");
                if (istControllerSeite(httpRequest, html)) {
                    String query = httpRequest.getQueryString();
                    ((HttpServletResponse) response).sendRedirect(httpRequest.getContextPath() + html + (query == null ? "" : "?" + query));
                    return;
                }
            }

            // Rewrite .html/.htm to .xhtml for JSF pages
            if ((path.endsWith(".html") || path.endsWith(".htm"))
                    && !istControllerSeite(httpRequest, path.substring(httpRequest.getContextPath().length()))) {
                String xhtmlPath = path.replaceAll("\\.(html|htm)$", ".xhtml");
                log.info("HtmlRewriteFilter: Rewriting " + path + " to " + xhtmlPath);
                httpRequest.getRequestDispatcher(xhtmlPath).forward(request, response);
                return;
            }

            chain.doFilter(request, response);
        }

        /** A JSF page of the same name wins: a controller from a library must not hide a page of the application. */
        private boolean istControllerSeite(HttpServletRequest request, String adresse) throws IOException {
            return controllerSeiten.get().contains(adresse)
                    && request.getServletContext().getResource(adresse.replaceAll("\\.html$", ".xhtml")) == null;
        }

        /**
         * Removes everything from the first semicolon onwards in every path segment (Card 612).
         * Delegates to
         * {@link PathParameterConfig.PathParameterFilter#stripPathParameters(String)} so that
         * there is exactly one source for the rule.
         */
        static String stripPathParameters(String uri) {
            if (uri == null || uri.indexOf(';') < 0) {
                return uri;
            }
            return PathParameterConfig.PathParameterFilter.stripPathParameters(uri);
        }

        @Override
        public void init(FilterConfig filterConfig) throws ServletException {
            log.info("HtmlRewriteFilter initialized");
        }

        @Override
        public void destroy() {
            log.info("HtmlRewriteFilter destroyed");
        }
    }
}
