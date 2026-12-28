package org.openelisglobal.organization.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.organization.locations.OrganizationsConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

/**
 * OGC-1753: the organizations file names a facility's supervising facility in a
 * {@code supervisingFacility} column, by code or name. The supervising facility
 * may come later in the same file. A value that cannot be used (not found, not
 * a facility, the facility itself, a cycle) never stops the row: it loads
 * without the link, warns on its line and is counted.
 */
public class SupervisingFacilityImportTest extends BaseWebContextSensitiveTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String HEADER = "type,code,name,parentCode,parentName,parentType,active,supervisingFacility,"
            + "serviceType\n";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private OrganizationsConfigurationHandler organizationsHandler;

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
        jdbc.update("INSERT INTO clinlims.organization_identifier (id, organization_id, label, value, is_reporting,"
                + " lastupdated) VALUES (nextval('clinlims.organization_identifier_seq'), 4, 'Code', 'HSI002', true,"
                + " now()), (nextval('clinlims.organization_identifier_seq'), 3, 'Code', 'GHG001', true, now()),"
                + " (nextval('clinlims.organization_identifier_seq'), 9101, 'Code', 'MOR-LAE', true, now()),"
                + " (nextval('clinlims.organization_identifier_seq'), 9102, 'Code', 'HSI-OPD', true, now())");
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
        jdbc.update("DELETE FROM clinlims.reference_alias WHERE reference_type = 'ORGANIZATION'");
        authenticateAs("admin");
    }

    private MockMultipartFile csv(String content) {
        return new MockMultipartFile("files", "organizations-supervision.csv", "text/csv",
                content.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode preview(String content) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/rest/locations/import/preview").file(csv(content))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk()).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode apply(String content) throws Exception {
        MvcResult result = mockMvc.perform(multipart("/rest/locations/import/apply").file(csv(content))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk()).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private String idOf(String name) {
        return jdbc.queryForObject("SELECT cast(id as text) FROM clinlims.organization WHERE name = ?", String.class,
                name);
    }

    private String supervisorOf(String name) {
        return jdbc.queryForObject("SELECT cast(supervising_org_id as text) FROM clinlims.organization WHERE name = ?",
                String.class, name);
    }

    private static String warnings(JsonNode row) {
        StringBuilder text = new StringBuilder();
        if (row.has("warnings") && row.get("warnings").isArray()) {
            row.get("warnings").forEach(warning -> text.append(warning.asText()).append('\n'));
        }
        return text.toString();
    }

    @Test
    public void anAidPostNamesItsHealthCentreByCode_evenWhenTheCentreComesLaterInTheFile() throws Exception {
        String file = HEADER + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,LAE-BHC,\n"
                + "referingClinic,LAE-BHC,Butibam Health Centre,MOR-LAE,,,Y,,\n";
        JsonNode plan = preview(file);
        assertEquals(2, plan.get("counts").get("new").asInt());
        assertEquals("", warnings(plan.get("rows").get(0)));
        assertEquals(0, plan.get("counts").path("supervisingFacilitySkipped").asInt(0));

        apply(file);
        assertEquals(idOf("Butibam Health Centre"), supervisorOf("Butibam Aid Post"));
        assertEquals("the location stays the district", "9101",
                jdbc.queryForObject(
                        "SELECT cast(org_id as text) FROM clinlims.organization WHERE name = 'Butibam Aid Post'",
                        String.class));
        assertNull(supervisorOf("Butibam Health Centre"));
    }

    @Test
    public void aSupervisingFacilityIsAlsoFoundByName() throws Exception {
        apply(HEADER + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,Health Services Inc,\n");
        assertEquals("4", supervisorOf("Butibam Aid Post"));
    }

    /**
     * A name two new rows of the file share, or a new row shares with a stored
     * facility, names more than one facility: the row loads without the link
     * instead of taking one of them.
     */
    @Test
    public void aNameTwoFacilitiesShare_leavesTheRowWithoutTheLink_withAWarning() throws Exception {
        String file = HEADER + "referingClinic,LAE-BUK1,Bukaua Health Centre,MOR-LAE,,,Y,,\n"
                + "referingClinic,LAE-BUK2,Bukaua Health Centre,MOR-LAE,,,Y,,\n"
                + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,Bukaua Health Centre,\n"
                + "referingClinic,LAE-HSI,Health Services Inc,MOR-LAE,,,Y,,\n"
                + "referingClinic,LAE-WAP,Wagang Aid Post,MOR-LAE,,,Y,Health Services Inc,\n";
        JsonNode plan = preview(file);
        assertEquals(2, plan.get("counts").path("supervisingFacilitySkipped").asInt(0));
        assertTrue(warnings(plan.get("rows").get(2)),
                warnings(plan.get("rows").get(2)).contains("'Bukaua Health Centre' names more than one facility"));
        assertTrue(warnings(plan.get("rows").get(4)),
                warnings(plan.get("rows").get(4)).contains("'Health Services Inc' names more than one facility"));

        apply(file);
        assertNull(supervisorOf("Butibam Aid Post"));
        assertNull(supervisorOf("Wagang Aid Post"));
    }

    @Test
    public void aSupervisingFacilityNotFound_leavesTheRowLoaded_withAWarningAndACount() throws Exception {
        String file = HEADER + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,Nowhere Health Centre,\n"
                + "referingClinic,LAE-KAP,Kamkumung Aid Post,MOR-LAE,,,Y,HSI002,\n";
        JsonNode plan = preview(file);
        assertEquals(2, plan.get("counts").get("new").asInt());
        assertEquals(1, plan.get("counts").get("supervisingFacilitySkipped").asInt());
        assertTrue(warnings(plan.get("rows").get(0)),
                warnings(plan.get("rows").get(0)).contains("supervising facility 'Nowhere Health Centre' not found"));

        JsonNode applied = apply(file);
        assertEquals(2, applied.get("counts").get("new").asInt());
        assertEquals(1, applied.get("counts").get("supervisingFacilitySkipped").asInt());
        assertNull(supervisorOf("Butibam Aid Post"));
        assertEquals("4", supervisorOf("Kamkumung Aid Post"));
        String summaryLine = organizationsHandler.getLastSummary().toLine();
        assertTrue(summaryLine, summaryLine.endsWith(" supervisingFacilitySkipped=1"));
        assertEquals(2, organizationsHandler.getLastSummary().getCreated());

        String report = mockMvc
                .perform(get("/rest/locations/import/runs/" + applied.get("importRunId").asText() + "/report"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(report, report.contains("supervising facility 'Nowhere Health Centre' not found"));
    }

    /**
     * A value naming an area, a ward or a sampling site, stored or added by this
     * file, by code or by name, gets the record form's reason rather than "not
     * found".
     */
    @Test
    public void aSupervisingFacilityOnAWardOrNamingAnArea_isLeftOut_withAWarning() throws Exception {
        String file = HEADER + "dept,HSI-EYE,Eye Clinic,HSI002,,,Y,GHG001,Outpatient\n"
                + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,MOR-LAE,\n"
                + "referingClinic,LAE-KAP,Kamkumung Aid Post,MOR-LAE,,,Y,Outpatient Department,\n"
                + "referingClinic,LAE-WAP,Wagang Aid Post,MOR-LAE,,,Y,HSI-EYE,\n"
                + "referingClinic,LAE-BUP,Bumbu Aid Post,MOR-LAE,,,Y,Lae,\n";
        JsonNode plan = preview(file);
        assertEquals(5, plan.get("counts").get("supervisingFacilitySkipped").asInt());
        assertTrue(warnings(plan.get("rows").get(0)).contains("only a facility has a supervising facility"));
        String notAFacility = "' must be a facility, not a geographic area, ward / dept or sampling site,"
                + " so the facility loads without it";
        assertTrue(warnings(plan.get("rows").get(1)),
                warnings(plan.get("rows").get(1)).contains("supervising facility 'MOR-LAE" + notAFacility));
        assertTrue(warnings(plan.get("rows").get(2)), warnings(plan.get("rows").get(2))
                .contains("supervising facility 'Outpatient Department" + notAFacility));
        assertTrue(warnings(plan.get("rows").get(3)),
                warnings(plan.get("rows").get(3)).contains("supervising facility 'HSI-EYE" + notAFacility));
        assertTrue(warnings(plan.get("rows").get(4)),
                warnings(plan.get("rows").get(4)).contains("supervising facility 'Lae" + notAFacility));

        apply(file);
        assertNull(supervisorOf("Eye Clinic"));
        assertNull(supervisorOf("Butibam Aid Post"));
        assertNull(supervisorOf("Kamkumung Aid Post"));
        assertNull(supervisorOf("Wagang Aid Post"));
        assertNull(supervisorOf("Bumbu Aid Post"));
    }

    /**
     * As on the record form, an inactive facility is never newly linked: one stored
     * inactive, one this file adds inactive, or one this file deactivates, leaves
     * the row without the link, with a warning. A facility already linked to an
     * inactive one keeps the link.
     */
    @Test
    public void anInactiveSupervisingFacility_isLeftOut_withAWarning_butAStoredLinkToOneIsKept() throws Exception {
        jdbc.update("UPDATE clinlims.organization SET supervising_org_id = 5 WHERE id = 4");
        String file = HEADER + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,CHC003,\n"
                + "referingClinic,LAE-KHC,Kamkumung Health Centre,MOR-LAE,,,N,,\n"
                + "referingClinic,LAE-KAP,Kamkumung Aid Post,MOR-LAE,,,Y,LAE-KHC,\n"
                + "Healthcare,HSI002,Health Services Inc,MOR-LAE,,,Y,CHC003,\n"
                + "Healthcare,GHG001,Global Health Org,MOR-LAE,,,N,,\n"
                + "referingClinic,LAE-DAP,Dregerhafen Aid Post,MOR-LAE,,,Y,GHG001,\n";
        JsonNode plan = preview(file);
        assertEquals(3, plan.get("counts").get("supervisingFacilitySkipped").asInt());
        assertTrue(warnings(plan.get("rows").get(0)), warnings(plan.get("rows").get(0))
                .contains("supervising facility 'CHC003' is inactive, so the facility loads without it"));
        assertTrue(warnings(plan.get("rows").get(2)), warnings(plan.get("rows").get(2))
                .contains("supervising facility 'LAE-KHC' is inactive, so the facility loads without it"));
        assertEquals("", warnings(plan.get("rows").get(3)));
        assertEquals("unchanged", plan.get("rows").get(3).get("outcome").asText());
        assertTrue(warnings(plan.get("rows").get(5)), warnings(plan.get("rows").get(5))
                .contains("supervising facility 'GHG001' is inactive, so the facility loads without it"));

        JsonNode applied = apply(file);
        assertEquals(3, applied.get("counts").get("supervisingFacilitySkipped").asInt());
        assertNull(supervisorOf("Butibam Aid Post"));
        assertNull(supervisorOf("Kamkumung Aid Post"));
        assertNull(supervisorOf("Dregerhafen Aid Post"));
        assertEquals("5", supervisorOf("Health Services Inc"));
    }

    /**
     * The export names a supervising facility without a code by its name. When
     * another facility shares that name, the re-import of a facility linked to one
     * of them keeps its link without a warning; a new link to the shared name still
     * warns.
     */
    @Test
    public void aSharedNameThatTakesInTheStoredLink_keepsItWithoutAWarning() throws Exception {
        jdbc.update("INSERT INTO clinlims.organization (id, name, code, short_name, org_id, is_active,"
                + " mls_sentinel_lab_flag, lastupdated, fhir_uuid) VALUES (9104, 'Bumayong Health Centre', NULL,"
                + " 'BHC-A', 9101, 'Y', 'N', now(), gen_random_uuid()), (9105, 'Bumayong Health Centre', NULL,"
                + " 'BHC-B', 9101, 'Y', 'N', now(), gen_random_uuid())");
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (9104, 2),"
                + " (9105, 2)");
        jdbc.update("UPDATE clinlims.organization SET supervising_org_id = 9104 WHERE id = 4");
        String file = HEADER + "Healthcare,HSI002,Health Services Inc,MOR-LAE,,,Y,Bumayong Health Centre,\n"
                + "referingClinic,LAE-BAP,Butibam Aid Post,MOR-LAE,,,Y,Bumayong Health Centre,\n";
        JsonNode plan = preview(file);
        assertEquals("unchanged", plan.get("rows").get(0).get("outcome").asText());
        assertEquals("", warnings(plan.get("rows").get(0)));
        assertEquals(1, plan.get("counts").get("supervisingFacilitySkipped").asInt());
        assertTrue(warnings(plan.get("rows").get(1)),
                warnings(plan.get("rows").get(1)).contains("names more than one facility"));

        apply(file);
        assertEquals("9104", supervisorOf("Health Services Inc"));
        assertNull(supervisorOf("Butibam Aid Post"));
    }

    @Test
    public void aFacilityNamingItself_orClosingACycle_warns_andTheFirstLinkStands() throws Exception {
        String file = HEADER + "referingClinic,LAE-SELF,Self Aid Post,MOR-LAE,,,Y,LAE-SELF,\n"
                + "referingClinic,LAE-X,Aid Post X,MOR-LAE,,,Y,LAE-Y,\n"
                + "referingClinic,LAE-Y,Aid Post Y,MOR-LAE,,,Y,LAE-X,\n";
        JsonNode plan = preview(file);
        assertEquals(3, plan.get("counts").get("new").asInt());
        assertEquals(2, plan.get("counts").get("supervisingFacilitySkipped").asInt());
        assertTrue(warnings(plan.get("rows").get(0)).contains("a facility cannot supervise itself"));
        assertEquals("", warnings(plan.get("rows").get(1)));
        assertTrue(warnings(plan.get("rows").get(2)), warnings(plan.get("rows").get(2)).contains("cycle"));

        apply(file);
        assertNull(supervisorOf("Self Aid Post"));
        assertEquals(idOf("Aid Post Y"), supervisorOf("Aid Post X"));
        assertNull(supervisorOf("Aid Post Y"));
    }

    @Test
    public void aMatchedRowWhoseOnlyChangeIsItsSupervisingFacility_isUpdated_andABlankCellKeepsIt() throws Exception {
        String file = HEADER + "Healthcare,HSI002,Health Services Inc,MOR-LAE,,,Y,GHG001,\n";
        JsonNode plan = preview(file);
        assertEquals("updated", plan.get("rows").get(0).get("outcome").asText());
        boolean shown = false;
        for (JsonNode diff : plan.get("rows").get(0).get("diffs")) {
            if ("supervisingFacility".equals(diff.get("field").asText())) {
                assertEquals("Global Health Org", diff.get("newValue").asText());
                shown = true;
            }
        }
        assertTrue("the preview shows the new supervising facility", shown);

        apply(file);
        assertEquals("3", supervisorOf("Health Services Inc"));
        assertEquals("unchanged", preview(file).get("rows").get(0).get("outcome").asText());

        apply(HEADER + "Healthcare,HSI002,Health Services Inc,MOR-LAE,,,Y,,\n");
        assertEquals("a blank cell keeps the stored link", "3", supervisorOf("Health Services Inc"));
    }

    @Test
    public void theExportAndTemplateCarryTheColumn_andTheExportReimportsUnchanged() throws Exception {
        jdbc.update("UPDATE clinlims.organization SET supervising_org_id = 3 WHERE id = 4");
        String template = mockMvc.perform(get("/rest/locations/import/template").param("area", "organizations"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String templateHeader = template.substring(0, template.indexOf('\n'));
        assertTrue(templateHeader, templateHeader.contains(",supervisingFacility,"));
        int columns = templateHeader.split(",", -1).length;
        for (String line : template.substring(template.indexOf('\n') + 1).split("\n")) {
            assertEquals("every template row fills every column: " + line, columns, line.split(",", -1).length);
        }

        String export = mockMvc.perform(get("/rest/locations/export").param("view", "organizations"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String[] header = export.substring(0, export.indexOf('\n')).split(",", -1);
        int column = java.util.Arrays.asList(header).indexOf("supervisingFacility");
        assertTrue("the export names the column", column >= 0);
        int nameColumn = java.util.Arrays.asList(header).indexOf("name");
        String hsiLine = null;
        for (String line : export.split("\n")) {
            if ("Health Services Inc".equals(line.split(",", -1)[nameColumn])) {
                hsiLine = line;
            }
        }
        assertEquals("GHG001", hsiLine.split(",", -1)[column]);

        mockMvc.perform(multipart("/rest/locations/import/preview").file(csv(export)).param("areas", "organizations")
                .param("mode", "replace")).andExpect(status().isOk()).andExpect(jsonPath("$.counts.new").value(0))
                .andExpect(jsonPath("$.counts.updated").value(0))
                .andExpect(jsonPath("$.ignoredColumns.length()").value(0));
    }
}
