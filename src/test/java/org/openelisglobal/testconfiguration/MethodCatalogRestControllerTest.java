package org.openelisglobal.testconfiguration;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** #3481: the method catalog endpoints against a real database. */
public class MethodCatalogRestControllerTest extends BaseWebContextSensitiveTest {

    private static final String CATALOG = "/rest/method-catalog";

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

    private String idOf(String code) {
        return jdbcTemplate.queryForObject("SELECT id FROM clinlims.method WHERE code = ?", String.class, code);
    }

    @Test
    public void theListIsFilteredAndCountsLinkedTests() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.method SET source = 'MANUAL', is_active = 'N' WHERE id = 300");

        send(get(CATALOG), "").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].code").value("PCR")).andExpect(jsonPath("$[2].linkedTestCount").value(2));
        send(get(CATALOG).param("source", "MANUAL"), "").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("300"));
        send(get(CATALOG).param("activeOnly", "true"), "").andExpect(jsonPath("$.length()").value(2));
        send(get(CATALOG).param("q", "micro"), "").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].code").value("MIC"));
    }

    @Test
    public void aUserMethodIsCreatedChangedAndDeleted() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"Lamp assay\",\"code\":\"LAMP-1\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("USER")).andExpect(jsonPath("$.active").value(true));
        String url = CATALOG + "/" + idOf("LAMP-1");

        send(patch(url), "{\"nameEnglish\":\"Lamp two\",\"active\":false,\"code\":\"OTHER\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.nameEnglish").value("Lamp two"))
                .andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.code").value("LAMP-1"));

        send(delete(url), "").andExpect(status().isNoContent());
        send(delete(url), "").andExpect(status().isNotFound());
    }

    @Test
    public void aBadOrTakenNameOrCodeIsRefused() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"New\",\"code\":\"A_B\"}").andExpect(status().isBadRequest());
        send(post(CATALOG), "{\"nameEnglish\":\"New\"}").andExpect(status().isBadRequest());
        send(post(CATALOG), "{\"nameEnglish\":\"Longer than twenty chars\",\"code\":\"NEW\"}")
                .andExpect(status().isBadRequest());
        send(post(CATALOG), "{\"nameEnglish\":\"New\",\"code\":\"PCR\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.field").value("code"));
        send(post(CATALOG), "{\"nameEnglish\":\"pcr\",\"code\":\"NEW\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.field").value("name"));
        send(patch(CATALOG + "/100"), "{\"nameEnglish\":\"PCR\"}").andExpect(status().isConflict());
    }

    @Test
    public void aReadOnlyOrUsedMethodIsKept() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.method SET source = 'MANUAL' WHERE id = 300");

        send(patch(CATALOG + "/300"), "{\"active\":false}").andExpect(status().isForbidden());
        send(patch(CATALOG + "/300"), "{\"nameEnglish\":\"Other\"}").andExpect(status().isForbidden());
        send(delete(CATALOG + "/300"), "").andExpect(status().isForbidden());
        send(delete(CATALOG + "/200"), "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("METHOD_IN_USE")).andExpect(jsonPath("$.usageCount").value(2));
    }

    @Test
    public void aMethodWithARangeOrAnotherReferenceIsNotDeleted() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"Lamp assay\",\"code\":\"lamp-1\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("LAMP-1"));
        String id = idOf("LAMP-1");

        jdbcTemplate.update("INSERT INTO clinlims.test_method_range (id, test_id, method_id)"
                + " VALUES ('m3481', 10, CAST(? AS numeric))", id);
        send(delete(CATALOG + "/" + id), "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("METHOD_IN_USE")).andExpect(jsonPath("$.usageCount").value(1));
        jdbcTemplate.update("DELETE FROM clinlims.test_method_range WHERE id = 'm3481'");

        // method_result has no entity, so only its foreign key knows about this row.
        jdbcTemplate.update("INSERT INTO clinlims.method_result (id, method_id) VALUES (96481, CAST(? AS numeric))",
                id);
        try {
            send(delete(CATALOG + "/" + id), "").andExpect(status().isConflict())
                    .andExpect(jsonPath("$.reason").value("METHOD_IN_USE"));
        } finally {
            jdbcTemplate.update("DELETE FROM clinlims.method_result WHERE id = 96481");
        }
        send(delete(CATALOG + "/" + id), "").andExpect(status().isNoContent());
    }

    @Test
    public void theAddMethodFormNeedsAValidUnusedCode() throws Exception {
        String form = "{\"methodEnglishName\":\"%s\",\"methodFrenchName\":\"%s\"%s}";

        send(post("/rest/MethodCreate"), String.format(form, "Lamp", "Lampe", "")).andExpect(status().isBadRequest());
        send(post("/rest/MethodCreate"), String.format(form, "Lamp", "Lampe", ",\"methodCode\":\" \""))
                .andExpect(status().isBadRequest());
        send(post("/rest/MethodCreate"), String.format(form, "Lamp", "Lampe", ",\"methodCode\":\"PCR\""))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.field").value("code"));
        assertEquals("nothing was saved", Integer.valueOf(0),
                jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.method WHERE name = 'Lamp'", Integer.class));
    }
}
