package org.openelisglobal.testmethod.controller;

import static org.junit.Assert.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** #3481: the per-method range endpoints against a real database. */
public class TestMethodRangeRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String RANGES = "/rest/test/10/method-ranges";

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/test_method.xml");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));
        return mockMvc.perform(request.sessionAttr(IActionConstants.USER_SESSION_DATA, user)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    public void aRangeIsSavedListedCopiedAndCleared() throws Exception {
        send(put(RANGES + "/100"), "{\"low\":5,\"high\":40,\"units\":\"mg/dL\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.methodCode").value("MIC")).andExpect(jsonPath("$.high").value(40));
        send(get(RANGES), "").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].units").value("mg/dL"));

        send(post(RANGES + "/apply-all"), "{\"sourceMethodId\":\"100\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].methodId").value("200"))
                .andExpect(jsonPath("$[0].after.low").value(5));

        send(delete(RANGES + "/100"), "").andExpect(status().isNoContent());
        send(get(RANGES), "").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].methodId").value("200"));
    }

    @Test
    public void aRefusedRequestSaysWhyAndSavesNothing() throws Exception {
        send(put(RANGES + "/100"), "{\"low\":40,\"high\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("low must not be above high"));
        send(put(RANGES + "/300"), "{\"low\":5,\"high\":40}").andExpect(status().isBadRequest());
        send(post(RANGES + "/apply-all"), "{}").andExpect(status().isBadRequest());
        send(get("/rest/test/999/method-ranges"), "").andExpect(status().isNotFound());
        send(get(RANGES), "").andExpect(jsonPath("$.length()").value(0));
    }

    /** Another administrator's first range for the same method commits first. */
    @Test
    public void theLaterOfTwoFirstSavesAtOnceIsRefused() throws Exception {
        saveWhileAnotherCommits("INSERT INTO clinlims.test_method_range (id, test_id, method_id, low_value, high_value)"
                + " VALUES ('m3481', 10, 100, 1, 2)");
    }

    /** Another administrator's change to the same range commits first. */
    @Test
    public void theLaterOfTwoChangesAtOnceIsRefused() throws Exception {
        send(put(RANGES + "/100"), "{\"low\":1,\"high\":3}").andExpect(status().isOk());

        saveWhileAnotherCommits("UPDATE clinlims.test_method_range SET high_value = 2,"
                + " last_updated = last_updated + INTERVAL '1 second' WHERE test_id = 10 AND method_id = 100");
    }

    private void saveWhileAnotherCommits(String othersChange) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (Connection other = jdbcTemplate.getDataSource().getConnection()) {
            other.setAutoCommit(false);
            Future<ResultActions> save;
            try (Statement statement = other.createStatement()) {
                statement.execute(othersChange);
                save = executor.submit(() -> send(put(RANGES + "/100"), "{\"low\":5,\"high\":40}"));
                // The save now waits for the other transaction's row.
                assertThrows(TimeoutException.class, () -> save.get(3, TimeUnit.SECONDS));
                other.commit();
            } finally {
                other.rollback();
                other.setAutoCommit(true);
            }
            save.get(30, TimeUnit.SECONDS).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.reason").value("RANGE_CHANGED"));
        } finally {
            executor.shutdown();
        }
        send(get(RANGES), "").andExpect(jsonPath("$[0].high").value(2));
    }
}
