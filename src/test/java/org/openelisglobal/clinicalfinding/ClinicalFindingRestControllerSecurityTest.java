package org.openelisglobal.clinicalfinding;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingMatch;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingPage;
import org.openelisglobal.clinicalfinding.controller.rest.ClinicalFindingRestController;
import org.openelisglobal.clinicalfinding.service.ClinicalFindingService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1686: the clinical findings search answers only a signed in user. The
 * filter chain here lets every request through, so the controller's own rule is
 * what is tested.
 */
@WebAppConfiguration
@ContextConfiguration(classes = ClinicalFindingRestControllerSecurityTest.TestConfig.class)
@TestPropertySource("classpath:common.properties")
public class ClinicalFindingRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Autowired
    private ClinicalFindingService service;

    @Test
    public void searchingNeedsASignedInUser() throws Exception {
        clearInvocations(service);

        mockMvc.perform(get("/rest/clinical-findings/search").param("text", "cough"))
                .andExpect(status().isUnauthorized());

        verify(service, never()).search(anyString(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean());
    }

    @Test
    public void anySignedInUserSearchesWithTheirParameters() throws Exception {
        clearInvocations(service);

        mockMvc.perform(get("/rest/clinical-findings/search").param("text", "cough").param("page", "2")
                .param("pageSize", "50").param("includeInactive", "true").param("seenOnly", "true")
                .with(user("reception").roles("RECEPTION"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.matches[0].name").value("Cough"))
                .andExpect(jsonPath("$.matches[0].matchedOn").value("NAME"));

        verify(service).search(eq("cough"), any(), eq(2), eq(50), eq(true), eq(true));
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {

        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).httpBasic(Customizer.withDefaults())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        @Bean
        ClinicalFindingService clinicalFindingService() {
            ClinicalFindingService service = mock(ClinicalFindingService.class);
            when(service.search(anyString(), any(), anyInt(), anyInt(), anyBoolean(), anyBoolean()))
                    .thenReturn(new ClinicalFindingPage(List.of(new ClinicalFindingMatch("7", "Cough", "49727002",
                            "http://snomed.info/sct", "NAME", "Cough", 0, true)), 1));
            return service;
        }

        @Bean
        ClinicalFindingRestController clinicalFindingRestController(ClinicalFindingService service) {
            return new ClinicalFindingRestController(service);
        }
    }
}
