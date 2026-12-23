package org.openelisglobal.orderentry.controller.rest;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.ServletException;
import java.util.List;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.containertype.controller.rest.ContainerProposalRestController;
import org.openelisglobal.containertype.service.ContainerProposalService;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.orderentry.service.HandlingRequirementService;
import org.openelisglobal.orderentry.service.PossibleMatchService;
import org.openelisglobal.orderentry.service.TestedElsewhereService;
import org.openelisglobal.sample.controller.rest.ClinicalCollectionDictionaryRestController;
import org.openelisglobal.sample.override.controller.rest.SampleOrderOverrideRestController;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * The order entry helpers (possible matches, tested elsewhere, order overrides,
 * handling requirements, collection dictionaries, container proposals) are used
 * only by the order entry pages, which need the Reception role.
 */
@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = OrderEntryHelperSecurityTest.TestConfig.class)
public class OrderEntryHelperSecurityTest extends SecuritySliceMockMvcTest {
    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private record Endpoint(HttpMethod method, String path, String body) {
        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    private final Endpoint endpoint;

    public OrderEntryHelperSecurityTest(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Parameterized.Parameters(name = "{0}")
    public static List<Endpoint> endpoints() {
        return List.of(new Endpoint(HttpMethod.GET, "/rest/possible-matches/patient?lastName=Doe", null),
                new Endpoint(HttpMethod.GET, "/rest/possible-matches/facility?name=Lab", null),
                new Endpoint(HttpMethod.GET, "/rest/possible-matches/provider?lastName=Doe", null),
                new Endpoint(HttpMethod.POST, "/rest/possible-matches/patient/override",
                        "{\"entered\":{},\"matches\":[]}"),
                new Endpoint(HttpMethod.GET, "/rest/order-tests/tested-elsewhere?labNumber=ACC1", null),
                new Endpoint(HttpMethod.PUT, "/rest/order-tests/tested-elsewhere",
                        "{\"labNumber\":\"ACC1\",\"testId\":\"1\"}"),
                new Endpoint(HttpMethod.DELETE, "/rest/order-tests/tested-elsewhere?labNumber=ACC1&testId=1", null),
                new Endpoint(HttpMethod.GET, "/rest/order-override/ACC1", null),
                new Endpoint(HttpMethod.POST, "/rest/order-override/ACC1", "{\"overrideType\":\"NONE\"}"),
                new Endpoint(HttpMethod.GET, "/rest/sample-handling/requirements?testIds=1", null),
                new Endpoint(HttpMethod.GET, "/rest/clinical/dictionary/collection-methods", null),
                new Endpoint(HttpMethod.GET, "/rest/clinical/dictionary/specimen-origins", null),
                new Endpoint(HttpMethod.POST, "/rest/container-proposal", "{}"));
    }

    private MockHttpServletRequestBuilder call() {
        MockHttpServletRequestBuilder builder = request(endpoint.method(), endpoint.path());
        return endpoint.body() == null ? builder
                : builder.contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
    }

    private static MockHttpSession session() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return session;
    }

    @Test
    public void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(call()).andExpect(status().isUnauthorized());
    }

    @Test
    public void resultsReturns403() throws Exception {
        mockMvc.perform(call().with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void receptionPassesSecurity() throws Exception {
        assertPassesSecurity(call().session(session()).with(user("reception").roles("RECEPTION")));
    }

    @Test
    public void adminPassesSecurity() throws Exception {
        assertPassesSecurity(call().session(session()).with(user("admin").roles("ADMIN")));
    }

    /**
     * The handler may fail on what the slice does not mock; getting that far still
     * means the request passed the role check.
     */
    private void assertPassesSecurity(MockHttpServletRequestBuilder request) throws Exception {
        try {
            int status = mockMvc.perform(request).andReturn().getResponse().getStatus();
            assertNotEquals(401, status);
            assertNotEquals(403, status);
        } catch (ServletException e) {
            assertFalse(e.getCause() instanceof AccessDeniedException);
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        @Bean
        PossibleMatchService possibleMatchService() {
            return mock(PossibleMatchService.class);
        }

        @Bean
        TestedElsewhereService testedElsewhereService() {
            return mock(TestedElsewhereService.class);
        }

        @Bean
        SampleOrderOverrideService sampleOrderOverrideService() {
            return mock(SampleOrderOverrideService.class);
        }

        @Bean
        SampleService sampleService() {
            return mock(SampleService.class);
        }

        @Bean
        HandlingRequirementService handlingRequirementService() {
            return mock(HandlingRequirementService.class);
        }

        @Bean
        DictionaryService dictionaryService() {
            return mock(DictionaryService.class);
        }

        @Bean
        ContainerProposalService containerProposalService() {
            return mock(ContainerProposalService.class);
        }

        @Bean
        PossibleMatchRestController possibleMatchRestController() {
            return new PossibleMatchRestController();
        }

        @Bean
        TestedElsewhereRestController testedElsewhereRestController() {
            return new TestedElsewhereRestController();
        }

        @Bean
        SampleOrderOverrideRestController sampleOrderOverrideRestController() {
            return new SampleOrderOverrideRestController();
        }

        @Bean
        HandlingRequirementRestController handlingRequirementRestController() {
            return new HandlingRequirementRestController();
        }

        @Bean
        ClinicalCollectionDictionaryRestController clinicalCollectionDictionaryRestController() {
            return new ClinicalCollectionDictionaryRestController();
        }

        @Bean
        ContainerProposalRestController containerProposalRestController() {
            return new ContainerProposalRestController();
        }
    }
}
