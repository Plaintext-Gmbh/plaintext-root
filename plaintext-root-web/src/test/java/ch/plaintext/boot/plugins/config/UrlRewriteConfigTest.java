/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot.plugins.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.net.URI;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Tests for UrlRewriteConfig - HTML to XHTML rewrite filter.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UrlRewriteConfigTest {

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain chain;

    @Mock
    private RequestDispatcher dispatcher;

    @Mock
    private FilterConfig filterConfig;

    private UrlRewriteConfig.HtmlToXhtmlRewriteFilter filter;

    @BeforeEach
    void setUp() {
        filter = new UrlRewriteConfig.HtmlToXhtmlRewriteFilter(() -> Set.of("/vertraege-neu.html"));
        when(request.getContextPath()).thenReturn("");
        when(request.getServletContext()).thenReturn(new MockServletContext());
    }

    @Test
    void htmlRewriteFilter_shouldCreateFilterRegistration() {
        UrlRewriteConfig config = new UrlRewriteConfig();
        FilterRegistrationBean<UrlRewriteConfig.HtmlToXhtmlRewriteFilter> registration = config.htmlRewriteFilter(
                new StaticListableBeanFactory().getBeanProvider(RequestMappingHandlerMapping.class));

        assertNotNull(registration);
        assertNotNull(registration.getFilter());
    }

    @Test
    void doFilter_shouldRewriteHtmlToXhtml() throws Exception {
        when(request.getRequestURI()).thenReturn("/kontakte.html");
        when(request.getRequestDispatcher("/kontakte.xhtml")).thenReturn(dispatcher);

        filter.doFilter(request, response, chain);

        verify(request).getRequestDispatcher("/kontakte.xhtml");
        verify(dispatcher).forward(request, response);
        verify(chain, never()).doFilter(request, response);
    }

    @Test
    void doFilter_laesstControllerSeitenDurch() throws Exception {
        when(request.getContextPath()).thenReturn("/app");
        when(request.getRequestURI()).thenReturn("/app/vertraege-neu.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(request, never()).getRequestDispatcher(anyString());
    }

    @Test
    void jsfSeiteGewinntGegenGleichnamigenController() throws Exception {
        ServletContext anwendung = mock(ServletContext.class);
        when(anwendung.getResource("/vertraege-neu.xhtml")).thenReturn(URI.create("file:/vertraege-neu.xhtml").toURL());
        when(request.getServletContext()).thenReturn(anwendung);
        when(request.getContextPath()).thenReturn("/app");
        when(request.getRequestURI()).thenReturn("/app/vertraege-neu.html");
        when(request.getRequestDispatcher("/app/vertraege-neu.xhtml")).thenReturn(dispatcher);

        filter.doFilter(request, response, chain);

        verify(dispatcher).forward(request, response);
        verify(chain, never()).doFilter(request, response);
    }

    /** Karte 3403: a page that moved from JSF to a controller. */
    @Test
    void alteXhtmlAdresseEinerControllerSeiteLeitetWeiter() throws Exception {
        when(request.getContextPath()).thenReturn("/app");
        when(request.getRequestURI()).thenReturn("/app/vertraege-neu.xhtml");
        when(request.getQueryString()).thenReturn("wahl=7");

        filter.doFilter(request, response, chain);

        verify(response).sendRedirect("/app/vertraege-neu.html?wahl=7");
        verify(chain, never()).doFilter(request, response);
    }

    @Test
    void xhtmlAdresseEinerJsfSeiteBleibt() throws Exception {
        when(request.getRequestURI()).thenReturn("/kontakte.xhtml");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(response, never()).sendRedirect(anyString());
    }

    @Test
    void facesServletBekommtKeineHtmlAdressenMehr() {
        var faces = new ServletRegistrationBean<>(mock(Servlet.class), "*.jsf", "*.xhtml", "*.html", "*.htm", "/faces/*");
        var anderes = new ServletRegistrationBean<>(mock(Servlet.class), "*.html");

        UrlRewriteConfig.facesServletOhneHtml().postProcessAfterInitialization(faces, "facesServletRegistrationBean");
        UrlRewriteConfig.facesServletOhneHtml().postProcessAfterInitialization(anderes, "anderesServlet");

        assertEquals(Set.of("*.jsf", "*.xhtml", "/faces/*"), Set.copyOf(faces.getUrlMappings()));
        assertEquals(Set.of("*.html"), Set.copyOf(anderes.getUrlMappings()));
    }

    @Test
    void controllerSeiten_nurFesteHtmlAdressen() {
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(new StaticApplicationContext());
        mapping.afterPropertiesSet();
        for (String pfad : new String[] {"/a.html", "/api/b", "/{x}.html"}) {
            mapping.registerMapping(RequestMappingInfo.paths(pfad).options(mapping.getBuilderConfiguration()).build(),
                    this, getClass().getDeclaredMethods()[0]);
        }

        assertEquals(Set.of("/a.html"), UrlRewriteConfig.controllerSeiten(mapping));
        assertEquals(Set.of(), UrlRewriteConfig.controllerSeiten(null));
    }

    @Test
    void doFilter_shouldPassThroughSwaggerUrls() throws Exception {
        when(request.getRequestURI()).thenReturn("/swagger-ui/index.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(request, never()).getRequestDispatcher(anyString());
    }

    @Test
    void doFilter_shouldPassThroughSwaggerUrl() throws Exception {
        when(request.getRequestURI()).thenReturn("/swagger/api.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void doFilter_shouldPassThroughWebjarsUrls() throws Exception {
        when(request.getRequestURI()).thenReturn("/webjars/bootstrap/style.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void doFilter_shouldPassThroughApiDocsUrls() throws Exception {
        when(request.getRequestURI()).thenReturn("/api-docs/index.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void doFilter_shouldPassThroughV3ApiDocsUrls() throws Exception {
        when(request.getRequestURI()).thenReturn("/v3/api-docs/something.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void doFilter_shouldPassThroughActuatorUrls() throws Exception {
        when(request.getRequestURI()).thenReturn("/actuator/health.html");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void doFilter_shouldRewriteHtmlEvenWithPathParameters() throws Exception {
        // Card 612: the filter is selected via the servlet path (*.html) but decided based on
        // getRequestURI() — with ";jsessionid=..." the path did not end in ".html", the rewrite
        // did not happen and the request ran into a resource that does not exist.
        when(request.getRequestURI()).thenReturn("/kontakte.html;jsessionid=C252CABB81F6399C");
        when(request.getRequestDispatcher("/kontakte.xhtml")).thenReturn(dispatcher);

        filter.doFilter(request, response, chain);

        verify(request).getRequestDispatcher("/kontakte.xhtml");
        verify(dispatcher).forward(request, response);
        verify(chain, never()).doFilter(request, response);
    }

    @Test
    void doFilter_shouldStillSkipTechnicalUrlsWithPathParameters() throws Exception {
        when(request.getRequestURI()).thenReturn("/swagger-ui/index.html;jsessionid=ABC");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        verify(request, never()).getRequestDispatcher(anyString());
    }

    @Test
    void doFilter_shouldPassThroughNonHtmlUrls() throws Exception {
        when(request.getRequestURI()).thenReturn("/api/data.json");

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
    }

    @Test
    void init_shouldNotThrow() {
        assertDoesNotThrow(() -> filter.init(filterConfig));
    }

    @Test
    void destroy_shouldNotThrow() {
        assertDoesNotThrow(() -> filter.destroy());
    }
}
