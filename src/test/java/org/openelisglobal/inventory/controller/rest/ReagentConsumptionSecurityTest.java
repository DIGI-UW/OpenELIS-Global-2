package org.openelisglobal.inventory.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.inventory.service.InventoryLotService;
import org.openelisglobal.inventory.service.ReagentConsumptionService;
import org.openelisglobal.inventory.service.ReagentConsumptionService.AnalysisUsageState;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReconcileResult;
import org.openelisglobal.inventory.service.ReagentSearchService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@WebAppConfiguration
@ContextConfiguration(classes = { ReagentConsumptionSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class ReagentConsumptionSecurityTest extends SecuritySliceMockMvcTest {

    @Test
    public void reagentSearch_requiresAuthentication() throws Exception {
        mockMvc.perform(get("/rest/inventory/reagents/search?q=glu")).andExpect(status().isUnauthorized());
    }

    @Test
    public void reagentSearch_rejectsUnrelatedRoles() throws Exception {
        mockMvc.perform(get("/rest/inventory/reagents/search?q=glu").with(user("reception").roles("RECEPTION")))
                .andExpect(status().isForbidden());
    }

    @Test
    public void reagentSearch_allowsResultsAndAdmin() throws Exception {
        mockMvc.perform(get("/rest/inventory/reagents/search?q=glu").with(user("results").roles("RESULTS")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/rest/inventory/reagents/search?q=glu").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    public void consumptionEvents_rejectsUnauthenticatedAndUnrelatedRoles() throws Exception {
        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"analysisId\":28,\"entries\":[]}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").with(csrf())
                .with(user("reports").roles("REPORTS")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":28,\"entries\":[]}")).andExpect(status().isForbidden());

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/void").with(csrf())
                .with(user("reception").roles("RECEPTION")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":28}")).andExpect(status().isForbidden());
    }

    @Test
    public void consumptionEvents_allowsResultsAndAdmin() throws Exception {
        mockMvc.perform(
                get("/rest/inventory/reagent-consumption-events/analysis/28").with(user("results").roles("RESULTS")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").with(csrf())
                .with(user("results").roles("RESULTS")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"analysisId\":28,\"entries\":[]}")).andExpect(status().isOk());

        mockMvc.perform(
                post("/rest/inventory/reagent-consumption-events/void").with(csrf()).with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"analysisId\":28}"))
                .andExpect(status().isOk());
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults());
            return http.build();
        }

        @Bean
        ReagentSearchService reagentSearchService() {
            ReagentSearchService mock = mock(ReagentSearchService.class);
            when(mock.search(any())).thenReturn(List.of());
            return mock;
        }

        @Bean
        ReagentConsumptionService reagentConsumptionService() {
            ReagentConsumptionService mock = mock(ReagentConsumptionService.class);
            when(mock.getAnalysisUsageState(any())).thenReturn(new AnalysisUsageState(List.of(), List.of()));
            when(mock.reconcileAnalysisUsage(any(), any()))
                    .thenReturn(new ReconcileResult(List.of(), List.of(), List.of()));
            when(mock.voidForAnalysis(any(), any(), any(), any())).thenReturn(List.of());
            return mock;
        }

        @Bean
        InventoryLotService inventoryLotService() {
            return mock(InventoryLotService.class);
        }

        @Bean
        ReagentSearchRestController reagentSearchRestController() {
            return new ReagentSearchRestController();
        }

        @Bean
        ReagentConsumptionEventRestController reagentConsumptionEventRestController() {
            return new ReagentConsumptionEventRestController();
        }
    }
}
