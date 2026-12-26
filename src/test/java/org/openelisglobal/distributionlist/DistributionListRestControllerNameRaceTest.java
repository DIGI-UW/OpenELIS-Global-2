package org.openelisglobal.distributionlist;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.StaleSaveGuard;
import org.openelisglobal.distributionlist.controller.rest.DistributionListRestController;
import org.openelisglobal.distributionlist.service.DistributionListMemberService;
import org.openelisglobal.distributionlist.service.DistributionListService;
import org.openelisglobal.distributionlist.service.DistributionListSummary;
import org.openelisglobal.distributionlist.valueholder.DistributionList;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Two administrators who save the same new name at once both pass the name
 * check, and the unique index on the name refuses the later save. The DAO hands
 * that refusal back wrapped in a {@link LIMSRuntimeException}, and the later
 * administrator must still get the 409 nameTaken that the check gives, not a
 * 500.
 */
public class DistributionListRestControllerNameRaceTest {

    private static final String LISTS = "/rest/notification/distribution-lists";
    private static final String INDEX = "uq_distribution_list_name";

    private DistributionListService listService;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        listService = mock(DistributionListService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new DistributionListRestController(listService, mock(DistributionListMemberService.class)))
                .build();
    }

    private static MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request) {
        UserSessionData admin = new UserSessionData();
        admin.setSytemUserId(1);
        return request.requestAttr(IActionConstants.USER_SESSION_DATA, admin).contentType(MediaType.APPLICATION_JSON);
    }

    private static RuntimeException refusedByTheNameIndex(String operation) {
        SQLException duplicate = new SQLException(
                "ERROR: duplicate key value violates unique constraint \"" + INDEX + "\"", "23505");
        return new LIMSRuntimeException("Error in DistributionListDAOImpl " + operation,
                new ConstraintViolationException("could not execute statement", duplicate, INDEX));
    }

    @Test
    public void aNewListThatLosesTheRaceForItsName_isRefusedAsNameTaken() throws Exception {
        when(listService.getByNameIgnoreCase("Duty officers")).thenReturn(null);
        when(listService.insert(any())).thenThrow(refusedByTheNameIndex("insert"));

        mockMvc.perform(asAdmin(post(LISTS)).content("{\"name\":\"Duty officers\"}")).andExpect(status().isConflict()).andExpect(jsonPath("$.conflict").value("nameTaken"))
                .andExpect(jsonPath("$.field").value("name"))
                .andExpect(jsonPath("$.messageArgs.name").value("Duty officers"));
    }

    @Test
    public void anEditThatLosesTheRaceForAName_isRefusedAsNameTaken() throws Exception {
        Timestamp changed = Timestamp.valueOf("2026-12-25 10:00:00");
        DistributionList list = new DistributionList();
        list.setId("L1");
        list.setName("Clinicians");
        list.setActive(Boolean.TRUE);
        list.setLastupdated(changed);
        when(listService.getSummary("L1")).thenReturn(new DistributionListSummary(list, 0, List.of()));
        when(listService.getByNameIgnoreCase("Duty officers")).thenReturn(null);
        when(listService.update(any())).thenThrow(refusedByTheNameIndex("update"));

        mockMvc.perform(asAdmin(put(LISTS + "/L1"))
                .content("{\"version\":\"" + StaleSaveGuard.token(changed) + "\",\"name\":\"Duty officers\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.conflict").value("nameTaken"));
    }

    @Test
    public void aSaveThatFailsForAnotherReason_isNotPassedOffAsNameTaken() {
        when(listService.getByNameIgnoreCase("Duty officers")).thenReturn(null);
        when(listService.insert(any()))
                .thenThrow(new LIMSRuntimeException("Error in DistributionListDAOImpl insert",
                        new SQLException("ERROR: value too long for type character varying(100)", "22001")));

        Exception failure = assertThrows(Exception.class, () -> mockMvc.perform(asAdmin(post(LISTS)).content("{\"name\":\"Duty officers\"}")));
        boolean causedByTheSave = false;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            causedByTheSave |= cause instanceof LIMSRuntimeException;
        }
        assertTrue(causedByTheSave);
    }
}
