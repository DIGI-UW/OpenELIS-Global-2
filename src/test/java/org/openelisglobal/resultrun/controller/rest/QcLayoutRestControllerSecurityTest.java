package org.openelisglobal.resultrun.controller.rest;

import static org.hamcrest.CoreMatchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.After;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.resultrun.form.QcLayoutForm;
import org.openelisglobal.resultrun.service.QcLayoutService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * OGC-1200 FR-I5: QC layouts are kept by administrators only, like the rest of
 * Workplan Configuration; a Results user, who picks a layout for a batch, never
 * reads or changes them here.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { QcLayoutRestControllerSecurityTest.TestConfig.class })
@TestPropertySource("classpath:common.properties")
public class QcLayoutRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    private static final String LAYOUTS = "/rest/qc-layouts";
    private static final String BODY = "{\"name\":\"Plate 8\",\"testSectionId\":\"3\",\"capacity\":8,"
            + "\"slots\":[{\"slot\":1,\"kind\":\"BLANK\"}],\"tests\":[{\"testId\":\"21\",\"isDefault\":true}]}";

    @Autowired
    private QcLayoutService qcLayoutService;

    @After
    public void resetMocks() {
        Mockito.reset(qcLayoutService);
    }

    private static UserSessionData sessionUser() {
        UserSessionData userSessionData = new UserSessionData();
        userSessionData.setSytemUserId(1);
        return userSessionData;
    }

    @Test
    public void theLayoutsAreNotReadSignedOut() throws Exception {
        mockMvc.perform(get(LAYOUTS)).andExpect(status().isUnauthorized());
    }

    @Test
    public void aResultsUserIsRefusedEveryLayoutEndpoint() throws Exception {
        mockMvc.perform(get(LAYOUTS).with(user("tech").roles("RESULTS")).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(
                get(LAYOUTS + "/tests").param("testSectionId", "3").with(user("tech").roles("RESULTS")).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(LAYOUTS).with(user("tech").roles("RESULTS")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        mockMvc.perform(put(LAYOUTS + "/4").with(user("tech").roles("RESULTS")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        mockMvc.perform(
                put(LAYOUTS + "/4/active").param("active", "false").with(user("tech").roles("RESULTS")).with(csrf()))
                .andExpect(status().isForbidden());
        verify(qcLayoutService, never()).save(any(), anyString());
        verify(qcLayoutService, never()).setActive(any(), anyBoolean(), anyString());
    }

    @Test
    public void anAdministratorListsTheLayouts() throws Exception {
        when(qcLayoutService.getAll()).thenReturn(List.of(
                new QcLayoutForm(4L, "Plate 8", "3", "Biochemistry", 8, true, List.of(), List.of(), 8)));

        mockMvc.perform(get(LAYOUTS).with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name", is("Plate 8")));
    }

    @Test
    public void anAdministratorSavesALayoutAndTheIdComesFromTheAddress() throws Exception {
        when(qcLayoutService.save(any(), eq("1"))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(put(LAYOUTS + "/4").with(user("admin").roles("ADMIN")).with(csrf())
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("{\"name\"", "{\"id\":99,\"name\""))).andExpect(status().isOk());

        ArgumentCaptor<QcLayoutForm> saved = ArgumentCaptor.forClass(QcLayoutForm.class);
        verify(qcLayoutService).save(saved.capture(), eq("1"));
        org.junit.Assert.assertEquals(Long.valueOf(4L), saved.getValue().id());
        org.junit.Assert.assertEquals("Plate 8", saved.getValue().name());
    }

    @Test
    public void aNewLayoutNeverTakesTheIdOfAnExistingOne() throws Exception {
        when(qcLayoutService.save(any(), eq("1"))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post(LAYOUTS).with(user("admin").roles("ADMIN")).with(csrf())
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("{\"name\"", "{\"id\":4,\"name\""))).andExpect(status().isOk());

        ArgumentCaptor<QcLayoutForm> saved = ArgumentCaptor.forClass(QcLayoutForm.class);
        verify(qcLayoutService).save(saved.capture(), eq("1"));
        org.junit.Assert.assertNull(saved.getValue().id());
    }

    @Test
    public void aRefusedLayoutAnswersWhatToChange() throws Exception {
        when(qcLayoutService.save(any(), eq("1")))
                .thenThrow(new IllegalArgumentException("Leave at least one position for a sample."));

        mockMvc.perform(post(LAYOUTS).with(user("admin").roles("ADMIN")).with(csrf())
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("Leave at least one position for a sample.")));
    }

    @Test
    public void anAdministratorDeactivatesALayout() throws Exception {
        when(qcLayoutService.setActive(4L, false, "1")).thenReturn(
                new QcLayoutForm(4L, "Plate 8", "3", "Biochemistry", 8, false, List.of(), List.of(), 8));

        mockMvc.perform(put(LAYOUTS + "/4/active").param("active", "false").with(user("admin").roles("ADMIN")).with(csrf())
                .sessionAttr(IActionConstants.USER_SESSION_DATA, sessionUser())).andExpect(status().isOk())
                .andExpect(jsonPath("$.active", is(false)));
    }

    @Configuration
    @EnableWebMvc
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    @org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        org.springframework.security.web.SecurityFilterChain securityFilterChain(
                org.springframework.security.config.annotation.web.builders.HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .httpBasic(org.springframework.security.config.Customizer.withDefaults());
            return http.build();
        }

        @Bean
        QcLayoutService qcLayoutService() {
            return mock(QcLayoutService.class);
        }

        @Bean
        QcLayoutRestController qcLayoutRestController(QcLayoutService qcLayoutService) {
            return new QcLayoutRestController(qcLayoutService);
        }
    }
}
