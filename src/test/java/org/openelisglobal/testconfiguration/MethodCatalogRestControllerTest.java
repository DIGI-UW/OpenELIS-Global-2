package org.openelisglobal.testconfiguration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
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

    /**
     * A rename changes only the shown name, so a new method is checked against it.
     */
    @Test
    public void aNewMethodCannotTakeANameAnotherMethodShows() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"Lamp assay\",\"code\":\"LAMP-1\"}").andExpect(status().isCreated());
        send(patch(CATALOG + "/" + idOf("LAMP-1")), "{\"nameEnglish\":\"Growth\",\"nameFrench\":\"Croissance\"}")
                .andExpect(status().isOk());

        send(post(CATALOG), "{\"nameEnglish\":\"growth\",\"code\":\"NEW-1\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.field").value("name"));
        send(post(CATALOG), "{\"nameEnglish\":\"New\",\"nameFrench\":\"Croissance\",\"code\":\"NEW-1\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.field").value("name"));
        send(post("/rest/MethodCreate"),
                "{\"methodEnglishName\":\"Growth\",\"methodFrenchName\":\"Pousse\",\"methodCode\":\"NEW-1\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("duplicate"));
        assertEquals("nothing was saved", Integer.valueOf(0), jdbcTemplate
                .queryForObject("SELECT count(*) FROM clinlims.method WHERE code = 'NEW-1'", Integer.class));
    }

    @Test
    public void deletingAMethodDeletesItsNames() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"Lamp assay\",\"code\":\"LAMP-1\"}").andExpect(status().isCreated());
        Integer namesId = jdbcTemplate.queryForObject(
                "SELECT name_localization_id FROM clinlims.method WHERE code = 'LAMP-1'", Integer.class);

        send(delete(CATALOG + "/" + idOf("LAMP-1")), "").andExpect(status().isNoContent());

        assertEquals(Integer.valueOf(0), jdbcTemplate
                .queryForObject("SELECT count(*) FROM clinlims.localization WHERE id = ?", Integer.class, namesId));
        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.localization_value WHERE localization_id = ?", Integer.class, namesId));
    }

    /**
     * The names have a row of their own; a rename is still the method's history.
     */
    @Test
    public void aRenameIsRecordedWithTheOldNames() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"Lamp assay\",\"nameFrench\":\"Lampe\",\"code\":\"LAMP-1\"}")
                .andExpect(status().isCreated());
        String id = idOf("LAMP-1");

        send(patch(CATALOG + "/" + id), "{\"nameEnglish\":\"Growth\"}").andExpect(status().isOk());
        send(patch(CATALOG + "/" + id), "{\"nameEnglish\":\"Growth\"}").andExpect(status().isOk());

        List<String> changes = changesOf("METHOD", "U", "h.reference_id = CAST(? AS numeric)", id);
        assertEquals("one row: the second save changed nothing", 1, changes.size());
        assertTrue(changes.get(0), changes.get(0).contains("<nameEnglish>Lamp assay</nameEnglish>"));
        assertFalse("the French name did not change", changes.get(0).contains("Lampe"));
    }

    /**
     * A removed link goes with its method; its history names the test it was on.
     */
    @Test
    public void deletingAMethodRecordsItsRemovedLinks() throws Exception {
        send(post(CATALOG), "{\"nameEnglish\":\"Lamp assay\",\"code\":\"LAMP-1\"}").andExpect(status().isCreated());
        String id = idOf("LAMP-1");
        jdbcTemplate.update("INSERT INTO clinlims.test_method (id, test_id, method_id, effective_date, is_active)"
                + " VALUES ('m3481-link', 10, CAST(? AS numeric), '2026-01-01', 'N')", id);

        send(delete(CATALOG + "/" + id), "").andExpect(status().isNoContent());

        List<String> changes = changesOf("TEST_METHOD", "D", "h.reference_key = ?", "m3481-link");
        assertEquals(1, changes.size());
        assertTrue(changes.get(0), changes.get(0).contains("<testId>10</testId>"));
        assertTrue(changes.get(0), changes.get(0).contains("<methodId>" + id + "</methodId>"));
        assertFalse("the link was already removed", changes.get(0).contains("<isActive>Y</isActive>"));
    }

    private List<String> changesOf(String table, String activity, String key, String value) {
        return jdbcTemplate.queryForList(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h"
                        + " JOIN clinlims.reference_tables r ON r.id = h.reference_table"
                        + " WHERE r.name = ? AND h.activity = ? AND " + key + " ORDER BY h.id",
                String.class, table, activity, value);
    }

    /** Deleting a name row deletes the test that uses it, so a shared one stays. */
    @Test
    public void deletingASeededMethodKeepsItsNameRow() throws Exception {
        jdbcTemplate.update("INSERT INTO clinlims.method (id, name, description, code, name_localization_id,"
                + " is_active, lastupdated) VALUES (400, 'Seeded', 'Seeded', 'SEEDED', 2, 'Y', now())");

        send(delete(CATALOG + "/400"), "").andExpect(status().isNoContent());

        assertEquals(Integer.valueOf(1),
                jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.localization WHERE id = 2", Integer.class));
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
