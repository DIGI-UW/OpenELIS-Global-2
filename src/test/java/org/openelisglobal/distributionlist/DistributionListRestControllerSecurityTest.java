package org.openelisglobal.distributionlist;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.distributionlist.controller.rest.DistributionListRestController;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.service.DistributionListSummary;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.beans.factory.annotation.Autowired;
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

/**
 * OGC-1506 FR-B7: distribution list upkeep is for administrators until the
 * {@code distribution_list:manage} privilege ships. The filter chain here lets
 * every request through, so the controller's own rule is what is tested.
 */
@WebAppConfiguration
@ContextConfiguration(classes = DistributionListRestControllerSecurityTest.TestConfig.class)
@TestPropertySource("classpath:common.properties")
public class DistributionListRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String LISTS = "/rest/notification/distribution-lists";
    private static final String LIST_BODY = "{\"name\":\"Duty officers\"}";
    private static final String MEMBER_BODY = "{\"name\":\"Dr A\",\"email\":\"a@example.org\"}";

    @Autowired
    private DistributionListService listService;

    @Autowired
    private DistributionListMemberService memberService;

    @Test
    public void aUserWhoIsNotAnAdministrator_cannotReadOrChangeLists() throws Exception {
        clearInvocations(listService, memberService);

        mockMvc.perform(get(LISTS).with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());
        mockMvc.perform(get(LISTS + "/L1").with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());
        mockMvc.perform(post(LISTS).contentType(MediaType.APPLICATION_JSON).content(LIST_BODY)
                .with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());
        mockMvc.perform(put(LISTS + "/L1").contentType(MediaType.APPLICATION_JSON).content(LIST_BODY)
                .with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());
        mockMvc.perform(post(LISTS + "/L1/members").contentType(MediaType.APPLICATION_JSON).content(MEMBER_BODY)
                .with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());
        mockMvc.perform(put(LISTS + "/L1/members/M1").contentType(MediaType.APPLICATION_JSON).content(MEMBER_BODY)
                .with(user("clerk").roles("RECEPTION"))).andExpect(status().isForbidden());

        verify(listService, never()).getSummaries();
        verify(listService, never()).getSummary(anyString());
        verify(listService, never()).insert(any());
        verify(listService, never()).update(any());
        verify(memberService, never()).insert(any());
        verify(memberService, never()).update(any());
    }

    @Test
    public void anAdministrator_readsTheLists() throws Exception {
        clearInvocations(listService);

        mockMvc.perform(get(LISTS).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());

        verify(listService).getSummaries();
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
        DistributionListService distributionListService() {
            DistributionListService service = mock(DistributionListService.class);
            DistributionList list = new DistributionList();
            list.setName("Duty officers");
            when(service.getSummaries()).thenReturn(List.of(new DistributionListSummary(list, 0, List.of())));
            return service;
        }

        @Bean
        DistributionListMemberService distributionListMemberService() {
            return mock(DistributionListMemberService.class);
        }

        @Bean
        DistributionListRestController distributionListRestController(DistributionListService listService,
                DistributionListMemberService memberService) {
            return new DistributionListRestController(listService, memberService);
        }
    }
}
