package org.openelisglobal.organization.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

/**
 * OGC-1753: a facility carries an optional supervising facility (the health
 * centre an aid post reports through) beside its location, which stays a
 * geographic area. A facility cannot supervise itself and the links never form
 * a cycle; only a facility can supervise or be supervised.
 */
public class SupervisingFacilityRestControllerTest extends BaseWebContextSensitiveTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String LAE_ID = "9101";
    private static final String WARD_ID = "9102";

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/organization.xml");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.organization_type (id, short_name, description, name_display_key,"
                + " hierarchy_level, lastupdated) VALUES (911, 'dept', 'dept', 'dept', NULL, now()), (912, 'sampling"
                + " site', 'sampling site', 'sampling site', NULL, now()), (913, 'Province', 'Province', 'Province', 1,"
                + " now()), (914, 'District', 'District', 'District', 2, now())");
        jdbc.update("INSERT INTO clinlims.organization (id, name, code, short_name, org_id, is_active,"
                + " mls_sentinel_lab_flag, service_type, lastupdated, fhir_uuid) VALUES (9100, 'Morobe Province',"
                + " 'P-MOR', 'P-MOR', NULL, 'Y', 'N', NULL, now(), gen_random_uuid()), (9101, 'Lae', 'MOR-LAE',"
                + " 'MOR-LAE', 9100, 'Y', 'N', NULL, now(), gen_random_uuid()), (9102, 'Outpatient Department',"
                + " 'HSI-OPD', 'HSI-OPD', 4, 'Y', 'N', 'OUTPATIENT', now(), gen_random_uuid())");
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (9100, 913),"
                + " (9101, 914), (9102, 911)");
        jdbc.update("UPDATE clinlims.organization SET org_id = 9101 WHERE id IN (3, 4)");
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
        authenticateAs("admin");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private Map<String, Object> facility(String name, String code, String supervisorId) {
        Map<String, Object> body = new HashMap<>();
        body.put("kind", "facility");
        body.put("name", name);
        body.put("typeIds", List.of("2"));
        body.put("parentId", LAE_ID);
        body.put("identifiers", List.of(Map.of("label", "Code", "value", code, "reporting", true)));
        if (supervisorId != null) {
            body.put("supervisingFacilityId", supervisorId);
        }
        return body;
    }

    private String create(Map<String, Object> body) throws Exception {
        MvcResult created = mockMvc.perform(post("/rest/locations/organizations")
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn();
        return json(created).get("detail").get("row").get("id").asText();
    }

    private Map<String, Object> editOf(String id) throws Exception {
        JsonNode detail = json(mockMvc.perform(get("/rest/locations/organizations/" + id)).andReturn());
        Map<String, Object> edit = new HashMap<>();
        edit.put("name", detail.get("row").get("name").asText());
        edit.put("typeIds", List.of(detail.get("row").get("types").get(0).get("id").asText()));
        edit.put("parentId", detail.get("parentId").asText());
        edit.put("identifiers",
                List.of(Map.of("label", "Code", "value", detail.get("row").get("code").asText(), "reporting", true)));
        edit.put("lastupdated", detail.get("lastupdated").asLong());
        return edit;
    }

    private String storedSupervisor(String id) {
        return jdbc.queryForObject(
                "SELECT cast(supervising_org_id as text) FROM clinlims.organization WHERE id = ?::numeric",
                String.class, id);
    }

    @Test
    public void aFacilityIsSavedWithItsSupervisingFacility_besideItsArea_andTheDetailAndHistoryNameIt()
            throws Exception {
        String centre = create(facility("Butibam Health Centre", "LAE-BHC", null));
        MvcResult created = mockMvc
                .perform(post("/rest/locations/organizations").contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(facility("Butibam Aid Post", "LAE-BAP", centre))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.detail.supervisingFacility.id").value(centre))
                .andExpect(jsonPath("$.detail.supervisingFacility.name").value("Butibam Health Centre"))
                .andExpect(jsonPath("$.detail.supervisingFacility.code").value("LAE-BHC"))
                .andExpect(jsonPath("$.detail.parentId").value(LAE_ID))
                .andExpect(jsonPath("$.detail.row.location.name").value("Lae")).andReturn();
        String aidPost = json(created).get("detail").get("row").get("id").asText();
        assertEquals(centre, storedSupervisor(aidPost));
        assertEquals("the location stays the area", LAE_ID, jdbc.queryForObject(
                "SELECT cast(org_id as text) FROM clinlims.organization WHERE id = ?::numeric", String.class, aidPost));

        Map<String, Object> edit = editOf("4");
        edit.put("supervisingFacilityId", centre);
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(edit))).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.supervisingFacility.name").value("Butibam Health Centre"));
        MvcResult history = mockMvc.perform(get("/rest/locations/organizations/4/history")).andExpect(status().isOk())
                .andReturn();
        boolean recorded = false;
        for (JsonNode entry : json(history)) {
            if (!"EDITED".equals(entry.get("action").asText())) {
                continue;
            }
            for (JsonNode change : entry.get("changes")) {
                if ("supervisingFacility".equals(change.get("field").asText())) {
                    assertTrue(change.get("oldValue") == null || change.get("oldValue").isNull()
                            || change.get("oldValue").asText().isEmpty());
                    assertEquals("Butibam Health Centre", change.get("newValue").asText());
                    recorded = true;
                }
            }
        }
        assertTrue("the new supervising facility is in an EDITED history entry", recorded);
    }

    @Test
    public void aSaveThatLeavesTheFieldOut_keepsIt_andABlankClearsIt() throws Exception {
        String centre = create(facility("Butibam Health Centre", "LAE-BHC", null));
        jdbc.update("UPDATE clinlims.organization SET supervising_org_id = ?::numeric WHERE id = 4", centre);

        Map<String, Object> edit = editOf("4");
        edit.put("contactName", "Peter Sine");
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(edit))).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.supervisingFacility.id").value(centre));
        assertEquals("a caller that does not send the field keeps the link", centre, storedSupervisor("4"));

        Map<String, Object> clear = editOf("4");
        clear.put("supervisingFacilityId", "");
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(clear))).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.supervisingFacility").doesNotExist());
        assertNull(storedSupervisor("4"));
    }

    @Test
    public void theSupervisingFacilityMustBeAnotherFacility_neverAnAreaAWardOrItself() throws Exception {
        for (String wrong : List.of(LAE_ID, WARD_ID, "424242")) {
            Map<String, Object> edit = editOf("4");
            edit.put("supervisingFacilityId", wrong);
            mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                    .content(JSON.writeValueAsString(edit))).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.fieldErrors.supervisingFacility").isNotEmpty());
        }
        Map<String, Object> self = editOf("4");
        self.put("supervisingFacilityId", "4");
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(self))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fieldErrors.supervisingFacility").value("A facility cannot supervise itself"));
        assertNull(storedSupervisor("4"));
    }

    /**
     * The picker offers only active facilities and the save holds the same rule: an
     * inactive facility is never newly chosen, while a facility linked to one that
     * closed later keeps the link through its other edits.
     */
    @Test
    public void anInactiveFacilityIsNeverChosen_butAStoredLinkToOneIsKept() throws Exception {
        Map<String, Object> edit = editOf("4");
        edit.put("supervisingFacilityId", "5");
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(edit))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fieldErrors.supervisingFacility")
                        .value("Community Health Center is inactive, so it cannot supervise a facility"));
        assertNull(storedSupervisor("4"));
        mockMvc.perform(post("/rest/locations/organizations").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(facility("Butibam Aid Post", "LAE-BAP", "5"))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors.supervisingFacility")
                        .value("Community Health Center is inactive, so it cannot supervise a facility"));

        jdbc.update("UPDATE clinlims.organization SET supervising_org_id = 5 WHERE id = 4");
        Map<String, Object> kept = editOf("4");
        kept.put("contactName", "Peter Sine");
        kept.put("supervisingFacilityId", "5");
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(kept))).andExpect(status().isOk())
                .andExpect(jsonPath("$.detail.supervisingFacility.id").value("5"));
        assertEquals("5", storedSupervisor("4"));
    }

    @Test
    public void theLinksNeverFormACycle() throws Exception {
        String centre = create(facility("Butibam Health Centre", "LAE-BHC", "4"));
        String aidPost = create(facility("Butibam Aid Post", "LAE-BAP", centre));

        Map<String, Object> loop = editOf("4");
        loop.put("supervisingFacilityId", aidPost);
        mockMvc.perform(put("/rest/locations/organizations/4").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(loop))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fieldErrors.supervisingFacility")
                        .value("Butibam Aid Post is already supervised, directly or not, by Health Services Inc"));
        assertNull(storedSupervisor("4"));
    }

    @Test
    public void onlyAFacilityHasASupervisingFacility() throws Exception {
        Map<String, Object> site = new HashMap<>();
        site.put("kind", "site");
        site.put("name", "Bumbu light trap");
        site.put("parentId", LAE_ID);
        site.put("identifiers", List.of(Map.of("label", "Code", "value", "VT-LAE-03", "reporting", true)));
        site.put("supervisingFacilityId", "4");
        mockMvc.perform(post("/rest/locations/organizations").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(site))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fieldErrors.supervisingFacility")
                        .value("Only a facility has a supervising facility"));
    }

    @Test
    public void theDatabaseRefusesASelfLink_andAnUpgradeLeavesEveryRowUnlinked() {
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.organization WHERE supervising_org_id IS NOT NULL", Integer.class));
        try {
            jdbc.update("UPDATE clinlims.organization SET supervising_org_id = id WHERE id = 4");
            fail("a facility supervising itself is refused by the database");
        } catch (DataIntegrityViolationException expected) {
            assertTrue(expected.getMessage().contains("organization_supervising_not_self"));
        }
    }
}
