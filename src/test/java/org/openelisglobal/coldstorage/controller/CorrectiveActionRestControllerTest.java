package org.openelisglobal.coldstorage.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.coldstorage.service.CorrectiveActionService;
import org.openelisglobal.coldstorage.service.FreezerService;
import org.openelisglobal.coldstorage.valueholder.CorrectiveAction;
import org.openelisglobal.coldstorage.valueholder.CorrectiveActionStatus;
import org.openelisglobal.coldstorage.valueholder.CorrectiveActionType;
import org.openelisglobal.coldstorage.valueholder.Freezer;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class CorrectiveActionRestControllerTest {

    private MockMvc mockMvc;

    @Mock
    private CorrectiveActionService correctiveActionService;

    @Mock
    private FreezerService freezerService;

    @InjectMocks
    private CorrectiveActionRestController controller;

    @Before
    public void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper)).build();
    }

    @Test
    public void testGetAllCorrectiveActions_WithMalformedStartDate_Returns400() throws Exception {
        mockMvc.perform(get("/rest/coldstorage/corrective-actions").param("startDate", "not-a-date").param("endDate",
                "2026-01-01T00:00:00Z")).andExpect(status().isBadRequest());

        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testGetAllCorrectiveActions_WithMalformedEndDate_Returns400() throws Exception {
        mockMvc.perform(get("/rest/coldstorage/corrective-actions").param("startDate", "2026-01-01T00:00:00Z")
                .param("endDate", "2026-01-02")).andExpect(status().isBadRequest());

        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testGetAllCorrectiveActions_WithValidDateRange_Returns200() throws Exception {
        OffsetDateTime start = OffsetDateTime.parse("2026-01-01T00:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2026-01-31T23:59:59Z");

        CorrectiveAction action = buildAction(10L, 1L, CorrectiveActionType.CALIBRATION, CorrectiveActionStatus.PENDING,
                "Calibrated sensor");
        Freezer freezer = new Freezer();
        freezer.setId(1L);
        freezer.setName("ULT Freezer 1");

        when(correctiveActionService.getCorrectiveActionsByDateRange(start, end)).thenReturn(List.of(action));
        when(freezerService.findById(1L)).thenReturn(Optional.of(freezer));

        mockMvc.perform(get("/rest/coldstorage/corrective-actions").param("startDate", "2026-01-01T00:00:00Z")
                .param("endDate", "2026-01-31T23:59:59Z")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].freezerId").value(1))
                .andExpect(jsonPath("$[0].freezerName").value("ULT Freezer 1"))
                .andExpect(jsonPath("$[0].actionType").value("CALIBRATION"))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].description").value("Calibrated sensor"));

        verify(correctiveActionService).getCorrectiveActionsByDateRange(start, end);
    }

    @Test
    public void testGetAllCorrectiveActions_WithInvalidStatus_Returns400() throws Exception {
        mockMvc.perform(get("/rest/coldstorage/corrective-actions").param("status", "UNKNOWN_STATUS"))
                .andExpect(status().isBadRequest());

        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testCreateCorrectiveAction_WithNullActionType_Returns400() throws Exception {
        String payload = "{\"freezerId\": 1, \"actionType\": null, \"description\": \"Sensor check\"}";

        mockMvc.perform(
                post("/rest/coldstorage/corrective-actions").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());

        verifyZeroInteractions(freezerService);
        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testCreateCorrectiveAction_WithBlankActionType_Returns400() throws Exception {
        String payload = "{\"freezerId\": 1, \"actionType\": \"   \", \"description\": \"Sensor check\"}";

        mockMvc.perform(
                post("/rest/coldstorage/corrective-actions").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());

        verifyZeroInteractions(freezerService);
        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testCreateCorrectiveAction_WithNullFreezerId_Returns400() throws Exception {
        String payload = "{\"freezerId\": null, \"actionType\": \"CALIBRATION\", \"description\": \"Sensor check\"}";

        mockMvc.perform(
                post("/rest/coldstorage/corrective-actions").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());

        verifyZeroInteractions(freezerService);
        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testCreateCorrectiveAction_WithInvalidActionType_Returns400() throws Exception {
        Freezer freezer = new Freezer();
        freezer.setId(1L);
        when(freezerService.findById(1L)).thenReturn(Optional.of(freezer));

        String payload = "{\"freezerId\": 1, \"actionType\": \"NOT_A_TYPE\", \"description\": \"Sensor check\"}";

        mockMvc.perform(
                post("/rest/coldstorage/corrective-actions").contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());

        verifyZeroInteractions(correctiveActionService);
    }

    @Test
    public void testCreateCorrectiveAction_WithValidRequest_Returns201() throws Exception {
        Freezer freezer = new Freezer();
        freezer.setId(1L);
        freezer.setName("ULT Freezer 1");
        when(freezerService.findById(1L)).thenReturn(Optional.of(freezer));

        CorrectiveAction created = buildAction(42L, 1L, CorrectiveActionType.CALIBRATION,
                CorrectiveActionStatus.PENDING, "Calibrated probe");
        when(correctiveActionService.createCorrectiveAction(eq(1L), eq(CorrectiveActionType.CALIBRATION),
                eq("Calibrated probe"), eq(7))).thenReturn(created);

        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(7);

        String payload = "{\"freezerId\": 1, \"actionType\": \"CALIBRATION\", \"description\": \"Calibrated probe\"}";

        mockMvc.perform(post("/rest/coldstorage/corrective-actions").contentType(MediaType.APPLICATION_JSON)
                .content(payload).requestAttr(IActionConstants.USER_SESSION_DATA, usd)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(42)).andExpect(jsonPath("$.freezerId").value(1))
                .andExpect(jsonPath("$.freezerName").value("ULT Freezer 1"))
                .andExpect(jsonPath("$.actionType").value("CALIBRATION"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.description").value("Calibrated probe"));

        verify(correctiveActionService).createCorrectiveAction(eq(1L), eq(CorrectiveActionType.CALIBRATION),
                eq("Calibrated probe"), eq(7));
    }

    private CorrectiveAction buildAction(Long id, Long freezerId, CorrectiveActionType actionType,
            CorrectiveActionStatus status, String description) {
        CorrectiveAction action = new CorrectiveAction();
        action.setId(id);
        action.setFreezerId(freezerId);
        action.setActionType(actionType);
        action.setStatus(status);
        action.setDescription(description);
        action.setCreatedAt(OffsetDateTime.parse("2026-01-15T10:00:00Z"));
        return action;
    }
}
