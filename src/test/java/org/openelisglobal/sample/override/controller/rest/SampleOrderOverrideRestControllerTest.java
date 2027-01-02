package org.openelisglobal.sample.override.controller.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideReasonCode;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.sample.override.valueholder.SampleOrderOverride;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class SampleOrderOverrideRestControllerTest {

    @Mock
    private SampleOrderOverrideService sampleOrderOverrideService;

    @Mock
    private SampleService sampleService;

    @InjectMocks
    private SampleOrderOverrideRestController controller;

    private MockMvc mockMvc;
    private MockHttpSession session;
    private Object previousFactory;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        AutowireCapableBeanFactory beanFactory = mock(AutowireCapableBeanFactory.class);
        when(beanFactory.getBean(any(Class.class)))
                .thenThrow(new IllegalStateException("no spring context in unit test"));
        ReflectionTestUtils.setField(SpringContext.class, "factory", beanFactory);

        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        session = new MockHttpSession();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(42);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    @Test
    public void recordOverride_whenActorMissing_returns401AndDoesNotPersist() throws Exception {
        String payload = "{\"overrideType\":\"NO_PATIENT\",\"reason\":\"Emergency order\"}";

        mockMvc.perform(post("/rest/order-override/LAB-001").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("Authentication required"));

        verifyZeroInteractions(sampleService, sampleOrderOverrideService);
    }

    @Test
    public void recordOverride_whenValidWithActor_returns200WithRecordedAuditActor() throws Exception {
        Sample sample = new Sample();
        sample.setId("100");
        when(sampleService.getSampleByAccessionNumber("LAB-001")).thenReturn(sample);

        SampleOrderOverride saved = new SampleOrderOverride();
        saved.setId(7L);
        saved.setOverrideType(OverrideType.NO_PATIENT);
        saved.setReasonCode(OverrideReasonCode.MANUAL);
        saved.setReason("Emergency order");
        saved.setOverrideUserId(42L);
        saved.setRecordedDate(Timestamp.from(Instant.parse("2026-12-20T05:00:00Z")));

        when(sampleOrderOverrideService.record(eq(100L), eq(OverrideType.NO_PATIENT), eq(OverrideReasonCode.MANUAL),
                eq("Emergency order"), eq(42L))).thenReturn(saved);

        String payload = "{\"overrideType\":\"NO_PATIENT\",\"reason\":\"Emergency order\"}";

        mockMvc.perform(post("/rest/order-override/LAB-001").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(payload)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.id").value(7)).andExpect(jsonPath("$.overrideType").value("NO_PATIENT"))
                .andExpect(jsonPath("$.reasonCode").value("MANUAL"))
                .andExpect(jsonPath("$.reason").value("Emergency order"))
                .andExpect(jsonPath("$.overrideUserId").value(42));

        verify(sampleOrderOverrideService).record(100L, OverrideType.NO_PATIENT, OverrideReasonCode.MANUAL,
                "Emergency order", 42L);
    }

    @Test
    public void recordOverride_whenManualReasonBlank_returns400() throws Exception {
        Sample sample = new Sample();
        sample.setId("100");
        when(sampleService.getSampleByAccessionNumber("LAB-001")).thenReturn(sample);

        String payload = "{\"overrideType\":\"NO_PATIENT\",\"reason\":\"   \"}";

        mockMvc.perform(post("/rest/order-override/LAB-001").session(session).contentType(MediaType.APPLICATION_JSON)
                .content(payload)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("A reason is required for a manual override"));

        verifyZeroInteractions(sampleOrderOverrideService);
    }

    @Test
    public void getOverrides_whenSampleExists_returns200WithEntries() throws Exception {
        Sample sample = new Sample();
        sample.setId("100");
        when(sampleService.getSampleByAccessionNumber("LAB-001")).thenReturn(sample);

        SampleOrderOverride entry = new SampleOrderOverride();
        entry.setId(7L);
        entry.setOverrideType(OverrideType.CONTINUE_WITH_TESTING);
        entry.setReasonCode(OverrideReasonCode.MANUAL);
        entry.setReason("Urgent clinician request");
        entry.setOverrideUserId(42L);
        when(sampleOrderOverrideService.findBySampleId(100L)).thenReturn(List.of(entry));

        mockMvc.perform(get("/rest/order-override/LAB-001").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].overrideType").value("CONTINUE_WITH_TESTING"))
                .andExpect(jsonPath("$[0].overrideUserId").value(42));
    }
}
