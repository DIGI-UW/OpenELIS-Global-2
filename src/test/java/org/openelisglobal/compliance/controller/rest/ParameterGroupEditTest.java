package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.compliance.service.ComplianceStandardService;
import org.openelisglobal.compliance.service.ComplianceThresholdService;
import org.openelisglobal.compliance.service.ParameterGroupService;
import org.openelisglobal.compliance.valueholder.ComplianceStandard;
import org.openelisglobal.compliance.valueholder.ParameterGroup;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * Editing a parameter group with request-body validation on, as the deployed
 * application has it. (The integration test context has no EL implementation,
 * so its MVC validator does nothing and cannot show this.)
 */
public class ParameterGroupEditTest {

    private ParameterGroupService parameterGroupService;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        ComplianceStandard standard = new ComplianceStandard();
        standard.setId("30001");
        ParameterGroup stored = new ParameterGroup();
        stored.setId("30001");
        stored.setFhirUuid(UUID.fromString("660e8400-e29b-41d4-a716-446655440001"));
        stored.setStandard(standard);
        stored.setName("Test Parameter Group");
        stored.setSortOrder(1);
        stored.setIsMandatory(true);

        parameterGroupService = mock(ParameterGroupService.class);
        when(parameterGroupService.get("30001")).thenReturn(stored);
        when(parameterGroupService.update(any(ParameterGroup.class))).thenAnswer(call -> call.getArgument(0));

        ComplianceStandardRestController controller = new ComplianceStandardRestController();
        ReflectionTestUtils.setField(controller, "parameterGroupService", parameterGroupService);
        ReflectionTestUtils.setField(controller, "complianceStandardService", mock(ComplianceStandardService.class));
        ReflectionTestUtils.setField(controller, "complianceThresholdService", mock(ComplianceThresholdService.class));

        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(controller).setValidator(validator).build();
    }

    private static MockHttpSession sessionForUser1() {
        UserSessionData sessionData = new UserSessionData();
        sessionData.setSytemUserId(1);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, sessionData);
        return session;
    }

    // The standard form sends back the row it listed, which has no standard.
    @Test
    public void editingTheListedRowSavesIt() throws Exception {
        mockMvc.perform(put("/rest/compliance/standards/30001/parameter-groups/30001").session(sessionForUser1())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"30001\",\"fhirUuid\":\"660e8400-e29b-41d4-a716-446655440001\","
                        + "\"name\":\"Renamed Group\",\"description\":\"Edited\",\"sortOrder\":1,\"isMandatory\":true}"))
                .andExpect(status().isOk());

        ArgumentCaptor<ParameterGroup> saved = ArgumentCaptor.forClass(ParameterGroup.class);
        verify(parameterGroupService).update(saved.capture());
        assertEquals("Renamed Group", saved.getValue().getName());
        assertEquals("30001", saved.getValue().getStandard().getId());
    }
}
