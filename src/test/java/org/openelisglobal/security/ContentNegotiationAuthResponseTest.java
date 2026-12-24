package org.openelisglobal.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.Test;
import org.openelisglobal.interceptor.ModuleAuthenticationInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.validation.Errors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Verifies Accept-header content negotiation in
 * {@link SecurityConfig#accessDeniedHandler()} and
 * {@link ModuleAuthenticationInterceptor#preHandle} (#3965).
 */
@WebAppConfiguration
@ContextConfiguration(classes = { ContentNegotiationAuthResponseTest.TestConfig.class })
public class ContentNegotiationAuthResponseTest extends SecuritySliceMockMvcTest {

    private static final String BROWSER_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

    @Test
    public void prefersHtml_matchesExplicitHtmlAndIgnoresWildcardsAndMalformedAccept() {
        MockHttpServletRequest browser = new MockHttpServletRequest();
        browser.addHeader("Accept", BROWSER_ACCEPT);
        assertTrue(SecurityConfig.prefersHtml(browser));

        MockHttpServletRequest htmlOnly = new MockHttpServletRequest();
        htmlOnly.addHeader("Accept", "text/html");
        assertTrue(SecurityConfig.prefersHtml(htmlOnly));

        MockHttpServletRequest json = new MockHttpServletRequest();
        json.addHeader("Accept", "application/json");
        assertFalse(SecurityConfig.prefersHtml(json));

        MockHttpServletRequest wildcard = new MockHttpServletRequest();
        wildcard.addHeader("Accept", "*/*");
        assertFalse(SecurityConfig.prefersHtml(wildcard));

        MockHttpServletRequest absent = new MockHttpServletRequest();
        assertFalse(SecurityConfig.prefersHtml(absent));

        MockHttpServletRequest malformed = new MockHttpServletRequest();
        malformed.addHeader("Accept", "not-a-valid-media-type");
        assertFalse(SecurityConfig.prefersHtml(malformed));

        MockHttpServletRequest uppercaseInvalidQ = new MockHttpServletRequest();
        uppercaseInvalidQ.addHeader("Accept", "text/html;Q=abc");
        assertFalse(SecurityConfig.prefersHtml(uppercaseInvalidQ));

        MockHttpServletRequest jsonPreferred = new MockHttpServletRequest();
        jsonPreferred.addHeader("Accept", "application/json;q=1,text/html;q=0.5");
        assertFalse(SecurityConfig.prefersHtml(jsonPreferred));

        MockHttpServletRequest htmlRejected = new MockHttpServletRequest();
        htmlRejected.addHeader("Accept", "text/html;q=0");
        assertFalse(SecurityConfig.prefersHtml(htmlRejected));

        MockHttpServletRequest htmlRejectedWithWildcard = new MockHttpServletRequest();
        htmlRejectedWithWildcard.addHeader("Accept", "text/html;q=0,*/*;q=0.8");
        assertFalse(SecurityConfig.prefersHtml(htmlRejectedWithWildcard));

        MockHttpServletRequest htmlWithWildcard = new MockHttpServletRequest();
        htmlWithWildcard.addHeader("Accept", "text/html,*/*");
        assertTrue(SecurityConfig.prefersHtml(htmlWithWildcard));

        MockHttpServletRequest htmlPreferred = new MockHttpServletRequest();
        htmlPreferred.addHeader("Accept", "text/html;q=0.9,application/json;q=0.5");
        assertTrue(SecurityConfig.prefersHtml(htmlPreferred));

        MockHttpServletRequest equalJsonAndHtml = new MockHttpServletRequest();
        equalJsonAndHtml.addHeader("Accept", "application/json,text/html");
        assertFalse(SecurityConfig.prefersHtml(equalJsonAndHtml));
    }

    @Test
    public void accessDeniedHandler_returnsJson403ForNonRestPathWhenNotHtml() throws Exception {
        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403)).andExpect(jsonPath("$.message").value("Access denied"));

        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS")).accept(MediaType.ALL))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS"))).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS")).header("Accept",
                "application/json;q=1,text/html;q=0.5")).andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS")).header("Accept", "text/html;q=0"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS")).header("Accept", "text/html;Q=abc"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    public void accessDeniedHandler_redirectsHtmlRequestsEvenOnRestPath() throws Exception {
        mockMvc.perform(get("/rest/admin").with(user("tech").roles("RESULTS")).header("Accept", BROWSER_ACCEPT))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/Home?access=denied"));

        mockMvc.perform(get("/non-rest/admin").with(user("tech").roles("RESULTS")).header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/Home?access=denied"));
    }

    @Test
    public void accessDeniedHandler_negotiatesCsrfErrorsByAcceptHeader() throws Exception {
        mockMvc.perform(post("/non-rest/save").with(user("tech").roles("RESULTS")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("CSRF token missing or invalid"));

        mockMvc.perform(post("/non-rest/save").with(user("tech").roles("RESULTS")).header("Accept", BROWSER_ACCEPT))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/Home?access=denied"));
    }

    @Test
    public void interceptor_negotiatesDeniedResponseByAcceptHeader() throws Exception {
        ModuleAuthenticationInterceptor interceptor = new ModuleAuthenticationInterceptor() {
            @Override
            protected boolean hasPermission(Errors errors, HttpServletRequest request, String path) {
                return false;
            }
        };

        MockHttpServletRequest apiOnNonRest = new MockHttpServletRequest("GET", "/SampleEdit");
        apiOnNonRest.addHeader("Accept", "application/json");
        MockHttpServletResponse apiResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(apiOnNonRest, apiResponse, new Object()));
        assertEquals(401, apiResponse.getStatus());
        assertEquals("application/json;charset=UTF-8", apiResponse.getContentType());
        assertNull(apiResponse.getRedirectedUrl());

        MockHttpServletRequest noAcceptOnNonRest = new MockHttpServletRequest("GET", "/SampleEdit");
        MockHttpServletResponse noAcceptResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(noAcceptOnNonRest, noAcceptResponse, new Object()));
        assertEquals(401, noAcceptResponse.getStatus());
        assertNull(noAcceptResponse.getRedirectedUrl());

        MockHttpServletRequest browserOnRest = new MockHttpServletRequest("GET", "/rest/SampleEdit");
        browserOnRest.addHeader("Accept", BROWSER_ACCEPT);
        MockHttpServletResponse browserRestResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(browserOnRest, browserRestResponse, new Object()));
        assertEquals("/Home?access=denied", browserRestResponse.getRedirectedUrl());

        MockHttpServletRequest browserOnPage = new MockHttpServletRequest("GET", "/SampleEdit");
        browserOnPage.addHeader("Accept", "text/html");
        MockHttpServletResponse browserPageResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(browserOnPage, browserPageResponse, new Object()));
        assertEquals("/Home?access=denied", browserPageResponse.getRedirectedUrl());

        MockHttpServletRequest jsonPreferredOnPage = new MockHttpServletRequest("GET", "/SampleEdit");
        jsonPreferredOnPage.addHeader("Accept", "application/json;q=1,text/html;q=0.5");
        MockHttpServletResponse jsonPreferredResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(jsonPreferredOnPage, jsonPreferredResponse, new Object()));
        assertEquals(401, jsonPreferredResponse.getStatus());
        assertNull(jsonPreferredResponse.getRedirectedUrl());

        MockHttpServletRequest htmlRejectedOnPage = new MockHttpServletRequest("GET", "/SampleEdit");
        htmlRejectedOnPage.addHeader("Accept", "text/html;q=0");
        MockHttpServletResponse htmlRejectedResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(htmlRejectedOnPage, htmlRejectedResponse, new Object()));
        assertEquals(401, htmlRejectedResponse.getStatus());
        assertNull(htmlRejectedResponse.getRedirectedUrl());
    }

    @RestController
    static class ProbeController {
        @GetMapping("/non-rest/admin")
        @PreAuthorize("hasRole('ADMIN')")
        public String nonRestAdmin() {
            return "ok";
        }

        @GetMapping("/rest/admin")
        @PreAuthorize("hasRole('ADMIN')")
        public String restAdmin() {
            return "ok";
        }

        @PostMapping("/non-rest/save")
        public String nonRestSave() {
            return "ok";
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .exceptionHandling(ex -> ex.accessDeniedHandler(SecurityConfig.accessDeniedHandler()));
            return http.build();
        }

        @Bean
        ProbeController probeController() {
            return new ProbeController();
        }
    }
}
