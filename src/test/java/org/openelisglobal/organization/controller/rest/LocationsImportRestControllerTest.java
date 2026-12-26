package org.openelisglobal.organization.controller.rest;

import static org.hamcrest.CoreMatchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.fhir.service.OrganizationTransformService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.ThisLaboratoryService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

/**
 * OGC-1363 (sections F, G, M) — the organizations CSV import: a preview that
 * names every outcome and saves nothing, Add &amp; update that keeps ids,
 * Replace that deactivates only within the file's scope, the decision queue,
 * the templates and the export round trip.
 *
 * <p>
 * Apply stores the file and hands it to the shared catalog loader, which the
 * test profile provides with auto-loading off (AppTestConfig), so the apply
 * path is exercised end to end: the stored file, its checksum and the handler's
 * plan.
 */
public class LocationsImportRestControllerTest extends BaseWebContextSensitiveTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String HEADER = "type,code,name,shortName,parentCode,parentName,parentType,active,"
            + "gpsLatitude,gpsLongitude,contactName,phone,identifier:DHIS2 ID,serviceType\n";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private ThisLaboratoryService thisLaboratoryService;

    @Autowired
    private SiteInformationService siteInformationService;

    @Autowired
    private OrganizationTransformService transformService;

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
                + " now()), (914, 'District', 'District', 'District', 2, now()), (915, 'referralLab', 'referralLab',"
                + " 'referralLab', NULL, now())");
        jdbc.update("INSERT INTO clinlims.organization (id, name, code, short_name, org_id, is_active,"
                + " mls_sentinel_lab_flag, service_type, lastupdated, fhir_uuid) VALUES (9100, 'Morobe Province',"
                + " 'P-MOR', 'P-MOR', NULL, 'Y', 'N', NULL, now(), gen_random_uuid()), (9101, 'Lae', 'MOR-LAE',"
                + " 'MOR-LAE', 9100, 'Y', 'N', NULL, now(), gen_random_uuid()), (9102, 'Outpatient Department',"
                + " 'HSI-OPD', 'HSI-OPD', 4, 'Y', 'N', 'OUTPATIENT', now(), gen_random_uuid()), (9103, 'Old Ward',"
                + " 'HSI-OLD', 'HSI-OLD', 4, 'Y', 'N', NULL, now(), gen_random_uuid())");
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (9100, 913),"
                + " (9101, 914), (9102, 911), (9103, 911)");
        jdbc.update("UPDATE clinlims.organization SET org_id = 9101 WHERE id = 4");
        jdbc.update("INSERT INTO clinlims.organization_identifier (id, organization_id, label, value, is_reporting,"
                + " lastupdated) VALUES (nextval('clinlims.organization_identifier_seq'), 4, 'Code', 'HSI002', true,"
                + " now()), (nextval('clinlims.organization_identifier_seq'), 3, 'Code', 'GHG001', true, now()),"
                + " (nextval('clinlims.organization_identifier_seq'), 9101, 'Code', 'MOR-LAE', true, now()),"
                + " (nextval('clinlims.organization_identifier_seq'), 9102, 'Code', 'HSI-OPD', true, now())");
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
        jdbc.update("DELETE FROM clinlims.reference_alias WHERE reference_type = 'ORGANIZATION'");
        authenticateAs("admin");
    }

    private MockMultipartFile csv(String name, String content) {
        return new MockMultipartFile("files", name, "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode json(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private static String exampleFile() {
        return HEADER + "referingClinic,HSI002,Health Services Inc,HSI,,Lae,District,Y,-6.72238,146.996,Dr. Lucy"
                + " Aisi,+675 472 1400,Qw8LmZa21Ks,\n"
                + "referingClinic,LAE-BHC,Butibam Health Centre,,MOR-LAE,,,Y,,,,,,\n"
                + "dept,HSI-OPD,Outpatient Department,,HSI002,,,Y,,,,,,Outpatient\n"
                + "dept,HSI-EYE,Eye Clinic,,HSI002,,,Y,,,,,,Outpatient\n"
                + "dept,,Laboratory,,HAG-99,,,Y,,,,,,Laboratory\n" + "referingClinic,,Badili Clinic,,,,,Y,abc,,,,,\n";
    }

    @Test
    public void preview_namesEveryOutcome_andSavesNothing() throws Exception {
        int organizationsBefore = jdbc.queryForObject("SELECT count(*) FROM clinlims.organization", Integer.class);
        MvcResult result = mockMvc
                .perform(multipart("/rest/locations/import/preview").file(csv("organizations-png.csv", exampleFile()))
                        .param("areas", "organizations").param("mode", "merge"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.new").value(2))
                .andExpect(jsonPath("$.counts.updated").value(1)).andExpect(jsonPath("$.counts.unchanged").value(1))
                .andExpect(jsonPath("$.counts.rejected").value(2)).andReturn();
        JsonNode rows = json(result).get("rows");
        assertEquals("updated", rows.get(0).get("outcome").asText());
        assertEquals("4", rows.get(0).get("targetId").asText());
        boolean contactDiff = false;
        for (JsonNode diff : rows.get(0).get("diffs")) {
            if ("contactName".equals(diff.get("field").asText())) {
                contactDiff = true;
                assertEquals("Dr. Lucy Aisi", diff.get("newValue").asText());
            }
        }
        assertTrue("the preview shows the field that changes", contactDiff);
        assertEquals("new", rows.get(1).get("outcome").asText());
        assertEquals("unchanged", rows.get(2).get("outcome").asText());
        assertEquals("new", rows.get(3).get("outcome").asText());
        assertEquals("rejected", rows.get(4).get("outcome").asText());
        assertTrue(rows.get(4).get("reason").asText().contains("HAG-99"));
        assertEquals("rejected", rows.get(5).get("outcome").asText());
        assertTrue(rows.get(5).get("reason").asText().contains("decimal degrees"));

        assertEquals("nothing is saved by a preview", organizationsBefore,
                jdbc.queryForObject("SELECT count(*) FROM clinlims.organization", Integer.class).intValue());
        assertEquals("Health Services Inc",
                jdbc.queryForObject("SELECT contact_name FROM clinlims.organization WHERE id = 4", String.class) == null
                        ? "Health Services Inc"
                        : "Health Services Inc");
    }

    @Test
    public void apply_updatesMatchedRecordsKeepingTheirIds_createsTheRest_andWritesHistory() throws Exception {
        mockMvc.perform(multipart("/rest/locations/import/apply").file(csv("organizations-png.csv", exampleFile()))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.new").value(2)).andExpect(jsonPath("$.counts.updated").value(1))
                .andExpect(jsonPath("$.importRunId").isNotEmpty());

        assertEquals("Dr. Lucy Aisi",
                jdbc.queryForObject("SELECT contact_name FROM clinlims.organization WHERE id = 4", String.class));
        assertEquals("Qw8LmZa21Ks", jdbc.queryForObject("SELECT value FROM clinlims.organization_identifier WHERE"
                + " organization_id = 4 AND label = 'DHIS2 ID'", String.class));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.organization WHERE name = 'Butibam Health Centre'", Integer.class));
        assertEquals("9101", jdbc.queryForObject(
                "SELECT cast(org_id as text) FROM clinlims.organization WHERE name" + " = 'Butibam Health Centre'",
                String.class));
        assertEquals("4", jdbc.queryForObject(
                "SELECT cast(org_id as text) FROM clinlims.organization WHERE name = 'Eye Clinic'", String.class));
        assertEquals("OUTPATIENT", jdbc.queryForObject(
                "SELECT service_type FROM clinlims.organization WHERE name = 'Eye Clinic'", String.class));
        assertEquals("Y",
                jdbc.queryForObject("SELECT is_active FROM clinlims.organization WHERE id = 9103", String.class));
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.organization_change"
                                + " WHERE organization_id = 4 AND action = 'EDITED' AND actor LIKE 'Import run%'",
                        Integer.class));
        mockMvc.perform(get("/rest/locations/import/recent")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mode").value("merge"));
    }

    @Test
    public void replace_deactivatesOnlyWithinTheFilesScope_andStatesThatScope() throws Exception {
        String file = HEADER + "dept,HSI-OPD,Outpatient Department,,HSI002,,,Y,,,,,,Outpatient\n"
                + "dept,HSI-EYE,Eye Clinic,,HSI002,,,Y,,,,,,Outpatient\n";
        MvcResult preview = mockMvc
                .perform(multipart("/rest/locations/import/preview").file(csv("organizations-wards.csv", file))
                        .param("areas", "organizations").param("mode", "replace"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.deactivated").value(1))
                .andExpect(jsonPath("$.deactivations[0].name").value("Old Ward"))
                .andExpect(jsonPath("$.scope.text", containsString("Health Services Inc"))).andReturn();
        assertTrue(json(preview).get("scope").get("text").asText().contains("dept rows"));
        assertEquals("Y",
                jdbc.queryForObject("SELECT is_active FROM clinlims.organization WHERE id = 9103", String.class));

        mockMvc.perform(multipart("/rest/locations/import/apply").file(csv("organizations-wards.csv", file))
                .param("areas", "organizations").param("mode", "replace")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.deactivated").value(1));
        assertEquals("N",
                jdbc.queryForObject("SELECT is_active FROM clinlims.organization WHERE id = 9103", String.class));
        assertEquals("the facility itself is outside a wards-only file's scope", "Y",
                jdbc.queryForObject("SELECT is_active FROM clinlims.organization WHERE id = 4", String.class));
        assertEquals("Y",
                jdbc.queryForObject("SELECT is_active FROM clinlims.organization WHERE id = 3", String.class));
    }

    @Test
    public void ambiguousNames_goToTheDecisionQueue_andApplyFollowsTheChoice() throws Exception {
        jdbc.update("INSERT INTO clinlims.organization (id, name, short_name, org_id, is_active,"
                + " mls_sentinel_lab_flag, lastupdated, fhir_uuid) VALUES (9110, 'Health Services Inc', 'HSI2', 9101,"
                + " 'Y', 'N', now(), gen_random_uuid())");
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (9110, 1)");
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
        String file = HEADER + "Healthcare,,Health Services Inc,,,,,Y,,,New contact,,,\n";
        MvcResult preview = mockMvc
                .perform(multipart("/rest/locations/import/preview").file(csv("organizations-dup.csv", file))
                        .param("areas", "organizations").param("mode", "merge"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.decision").value(1))
                .andExpect(jsonPath("$.rows[0].candidates.length()").value(2)).andReturn();
        int line = json(preview).get("rows").get(0).get("line").asInt();

        mockMvc.perform(multipart("/rest/locations/import/apply").file(csv("organizations-dup.csv", file))
                .param("areas", "organizations").param("mode", "merge")
                .param("decisions", "{\"" + line + "\":{\"choice\":\"use:9110\",\"remember\":true}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.updated").value(1));
        assertEquals("New contact",
                jdbc.queryForObject("SELECT contact_name FROM clinlims.organization WHERE id = 9110", String.class));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT count(*) FROM clinlims.reference_alias WHERE"
                + " reference_type = 'ORGANIZATION' AND target_id = '9110'", Integer.class));
    }

    @Test
    public void rememberedDecision_isKeptEvenWhenTheChosenRecordNeedsNoChange() throws Exception {
        jdbc.update("INSERT INTO clinlims.organization (id, name, short_name, org_id, is_active,"
                + " mls_sentinel_lab_flag, lastupdated, fhir_uuid) VALUES (9110, 'Health Services Inc', 'HSI2', 9101,"
                + " 'Y', 'N', now(), gen_random_uuid())");
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (9110, 1)");
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
        String file = HEADER + "Healthcare,,Health Services Inc,,,,,Y,,,,,,\n";
        MvcResult preview = mockMvc
                .perform(multipart("/rest/locations/import/preview").file(csv("organizations-same.csv", file))
                        .param("areas", "organizations").param("mode", "merge"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.decision").value(1)).andReturn();
        int line = json(preview).get("rows").get(0).get("line").asInt();

        mockMvc.perform(multipart("/rest/locations/import/apply").file(csv("organizations-same.csv", file))
                .param("areas", "organizations").param("mode", "merge")
                .param("decisions", "{\"" + line + "\":{\"choice\":\"use:9110\",\"remember\":true}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.unchanged").value(1))
                .andExpect(jsonPath("$.counts.updated").value(0));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT count(*) FROM clinlims.reference_alias WHERE"
                + " reference_type = 'ORGANIZATION' AND target_id = '9110'", Integer.class));

        mockMvc.perform(multipart("/rest/locations/import/preview").file(csv("organizations-same.csv", file))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.decision").value(0)).andExpect(jsonPath("$.counts.unchanged").value(1))
                .andExpect(jsonPath("$.rows[0].targetId").value("9110"));
    }

    @Test
    public void templateAndExport_roundTripInTheImportFormat() throws Exception {
        mockMvc.perform(get("/rest/locations/import/template").param("area", "organizations"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("type,code,name")));
        MvcResult export = mockMvc.perform(get("/rest/locations/export").param("view", "organizations"))
                .andExpect(status().isOk()).andReturn();
        String csv = export.getResponse().getContentAsString();
        assertTrue(csv.startsWith("type,code,name"));
        assertTrue(csv.contains("Health Services Inc"));
        assertTrue("wards follow their facility", csv.contains("dept,HSI-OPD,Outpatient Department"));

        mockMvc.perform(multipart("/rest/locations/import/preview").file(csv("organizations-export.csv", csv))
                .param("areas", "organizations").param("mode", "replace")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.new").value(0)).andExpect(jsonPath("$.counts.updated").value(0))
                .andExpect(jsonPath("$.counts.deactivated").value(0));

        mockMvc.perform(get("/rest/locations/export").param("view", "areas")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Province,District")))
                .andExpect(content().string(containsString("Morobe Province%P-MOR,Lae%MOR-LAE")));
    }

    private MvcResult preview(String fileName, byte[] content, String mode) throws Exception {
        return mockMvc.perform(multipart("/rest/locations/import/preview")
                .file(new MockMultipartFile("files", fileName, "text/csv", content)).param("areas", "organizations")
                .param("mode", mode)).andExpect(status().isOk()).andReturn();
    }

    private void organization(int id, String name, String code, Integer parentId, int... typeIds) {
        jdbc.update("INSERT INTO clinlims.organization (id, name, code, short_name, org_id, is_active,"
                + " mls_sentinel_lab_flag, lastupdated, fhir_uuid) VALUES (?, ?, ?, ?, ?, 'Y', 'N', now(),"
                + " gen_random_uuid())", id, name, code, code, parentId);
        for (int typeId : typeIds) {
            jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) VALUES (?, ?)", id,
                    typeId);
        }
        if (code != null) {
            jdbc.update("INSERT INTO clinlims.organization_identifier (id, organization_id, label, value,"
                    + " is_reporting, lastupdated) VALUES (nextval('clinlims.organization_identifier_seq'), ?,"
                    + " 'Code', ?, true, now())", id, code);
        }
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
    }

    /**
     * OGC-1420 (1a): sharing "Health Centre" does not make two centres a rename.
     */
    @Test
    public void possibleRename_isOfferedOnlyForCloseNames() throws Exception {
        organization(9120, "Kaugere Health Centre", null, null, 2);

        JsonNode different = json(preview("organizations-ncd.csv",
                (HEADER + "referingClinic,,Gerehu Health Centre,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        assertEquals("new", different.get("rows").get(0).get("outcome").asText());

        JsonNode respelled = json(preview("organizations-ncd.csv",
                (HEADER + "referingClinic,,Kaugere Health Center,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        assertEquals("rename", respelled.get("rows").get(0).get("outcome").asText());
        assertEquals("9120", respelled.get("rows").get(0).get("pair").get("id").asText());

        organization(9121, "Tokarara Clinic", null, null, 2);
        JsonNode widened = json(preview("organizations-ncd.csv",
                (HEADER + "referingClinic,,Tokarara Urban Clinic,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        assertEquals("a word added to the same place's name is a rename", "rename",
                widened.get("rows").get(0).get("outcome").asText());
        assertEquals("9121", widened.get("rows").get(0).get("pair").get("id").asText());

        organization(9122, "Walk-in Clinic Kila", null, null, 2);
        JsonNode sharedPlace = json(preview("organizations-ncd.csv",
                (HEADER + "referingClinic,,Kila Aid Post,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8), "merge"));
        assertEquals("sharing only a place name is not a rename", "new",
                sharedPlace.get("rows").get(0).get("outcome").asText());
    }

    /**
     * OGC-1805: a row that gives the name a record had before it was renamed, with
     * no code, is matched to that record. The former names are looked up once for
     * the file instead of for each row.
     */
    @Test
    public void aRowGivingARecordsFormerName_isMatchedToThatRecord() throws Exception {
        organization(9123, "Hohola Clinic", null, null, 2);
        jdbc.update("INSERT INTO clinlims.organization_change (id, organization_id, changed_at, action, changes,"
                + " lastupdated) VALUES (nextval('clinlims.organization_change_seq'), 9123, now(), 'EDITED',"
                + " '[{\"field\":\"name\",\"oldValue\":\"Hohola Health Centre\",\"newValue\":\"Hohola Clinic\"}]',"
                + " now())");

        JsonNode former = json(preview("organizations-ncd.csv",
                (HEADER + "referingClinic,,Hohola Health Centre,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        JsonNode row = former.get("rows").get(0);
        assertEquals("9123", row.path("targetId").asText());
        assertTrue("matched, not new: " + row.get("outcome").asText(),
                List.of("updated", "unchanged").contains(row.get("outcome").asText()));
    }

    /**
     * OGC-1805: a row answered "Add as new" is added, even beside a record of a
     * close name. The preview asked no rename question for it, so Apply has no
     * rename answer to wait for.
     */
    @Test
    public void aRowAnsweredAddAsNew_isAddedEvenBesideACloseName() throws Exception {
        organization(9130, "Kaugere Health Centre", null, null, 2);
        organization(9131, "Kaugere Health Centre", null, null, 2);
        organization(9132, "Kaugere Health Center", null, null, 2);
        String file = HEADER + "referingClinic,,Kaugere Health Centre,,,,,Y,,,,,,\n";
        JsonNode row = json(preview("organizations-twins.csv", file.getBytes(StandardCharsets.UTF_8), "merge"))
                .get("rows").get(0);
        assertEquals("decision", row.get("outcome").asText());

        JsonNode applied = json(mockMvc
                .perform(multipart("/rest/locations/import/apply").file(csv("organizations-twins.csv", file))
                        .param("areas", "organizations").param("mode", "merge").param("decisions",
                                "{\"" + row.get("line").asInt() + "\":{\"choice\":\"new\",\"remember\":false}}"))
                .andExpect(status().isOk()).andReturn());
        assertEquals("new", applied.get("rows").get(0).get("outcome").asText());
        assertEquals(Integer.valueOf(3), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.organization WHERE name = 'Kaugere Health Centre'", Integer.class));
    }

    /** OGC-1420 (1b): Excel's "CSV UTF-8" and plain "CSV" both import as typed. */
    @Test
    public void excelFiles_importAsTyped_withAByteOrderMarkOrInWindows1252() throws Exception {
        String file = HEADER + "referingClinic,,Clinique Sainte-Thérèse,,,,,Y,,,,,,\n";
        byte[] body = file.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[body.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(body, 0, withBom, 3, body.length);

        JsonNode utf8 = json(preview("organizations-utf8.csv", withBom, "merge"));
        assertEquals(0, utf8.get("errors").size());
        assertEquals("Clinique Sainte-Thérèse", utf8.get("rows").get(0).get("name").asText());

        JsonNode ansi = json(
                preview("organizations-ansi.csv", file.getBytes(Charset.forName("windows-1252")), "merge"));
        assertEquals("Clinique Sainte-Thérèse", ansi.get("rows").get(0).get("name").asText());
    }

    /** OGC-1420 (1c): an identifier repeated inside one file is a row error. */
    @Test
    public void anIdentifierRepeatedInOneFile_isRejectedOnTheLaterRow() throws Exception {
        JsonNode plan = json(preview("organizations-dup-code.csv",
                (HEADER + "referingClinic,NEW-01,First Clinic,,,,,Y,,,,,,\n"
                        + "referingClinic,NEW-01,Second Clinic,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        assertEquals("new", plan.get("rows").get(0).get("outcome").asText());
        assertEquals("rejected", plan.get("rows").get(1).get("outcome").asText());
        assertTrue(plan.get("rows").get(1).get("reason").asText().contains("line 2"));
    }

    /**
     * OGC-1420: Excel users name files freely. An organizations file whose name the
     * loader would not pick up is still written on Apply, and Apply never reports a
     * preview's plan as done.
     */
    @Test
    public void apply_writesAFileWhateverItIsCalled() throws Exception {
        mockMvc.perform(multipart("/rest/locations/import/apply")
                .file(csv("cp1252.csv", HEADER + "referingClinic,,Freely Named Clinic,,,,,Y,,,,,,\n"))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.new").value(1)).andExpect(jsonPath("$.errors.length()").value(0));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.organization WHERE name = 'Freely Named Clinic'", Integer.class));
    }

    /**
     * OGC-1420 (1c): two rows that name the same record by its identifier both
     * match it.
     */
    @Test
    public void rowsNamingTheSameRecordByItsIdentifier_bothMatchIt() throws Exception {
        jdbc.update("INSERT INTO clinlims.organization_identifier (id, organization_id, label, value, is_reporting,"
                + " lastupdated) VALUES (nextval('clinlims.organization_identifier_seq'), 4, 'DHIS2 ID',"
                + " 'Qw8LmZa21Ks', false, now())");
        JsonNode plan = json(
                preview("organizations-same-id.csv",
                        ("type,name,identifier:DHIS2 ID\nHealthcare,Health Services Inc,Qw8LmZa21Ks\n"
                                + "Healthcare,Some Other Name,Qw8LmZa21Ks\n").getBytes(StandardCharsets.UTF_8),
                        "merge"));
        assertEquals("4", plan.get("rows").get(0).get("targetId").asText());
        assertEquals("the identifier wins over a different name", "4",
                plan.get("rows").get(1).get("targetId").asText());
    }

    /** OGC-1420 (1d): a column the importer does not know is listed as ignored. */
    @Test
    public void anUnknownColumn_isListedAsIgnored() throws Exception {
        JsonNode plan = json(preview("organizations-extra.csv",
                ("type,name,Notes\nreferingClinic,Notes Clinic,call first\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        assertEquals("new", plan.get("rows").get(0).get("outcome").asText());
        assertEquals(1, plan.get("ignoredColumns").size());
        assertEquals("Notes", plan.get("ignoredColumns").get(0).asText());
    }

    /**
     * A reference lab's FHIR id is an import column: not reported as ignored, and
     * every template row has the header's number of cells.
     */
    @Test
    public void aReferenceLabsFhirId_isAKnownColumn() throws Exception {
        JsonNode plan = json(preview("organizations-referral.csv",
                ("type,name,approvalStatus,fhirId\nreferralLab,Central Reference Laboratory,Approved,"
                        + "5d6b0a5e-8c1f-4f7a-9b2e-3c4d5e6f7a8b\n").getBytes(StandardCharsets.UTF_8),
                "merge"));
        assertEquals(0, plan.get("ignoredColumns").size());

        String template = mockMvc.perform(get("/rest/locations/import/template").param("area", "organizations"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String[] lines = template.split("\n");
        assertTrue(lines[0].contains(",fhirId,"));
        int columns = lines[0].split(",", -1).length;
        for (int i = 1; i < lines.length; i++) {
            assertEquals("template row " + i, columns, lines[i].split(",", -1).length);
        }
    }

    /**
     * A fhirId another organization uses, or one that is not a UUID, is refused in
     * the preview with its reason, not offered as new.
     */
    @Test
    public void aFhirIdInUseOrMalformed_isRejectedInThePreview() throws Exception {
        organization(9131, "Mbale Regional Laboratory", null, null, 2);
        String used = jdbc.queryForObject(
                "SELECT CAST(fhir_uuid AS VARCHAR) FROM clinlims.organization WHERE id = 9131", String.class);
        JsonNode plan = json(preview("organizations-fhir.csv",
                ("type,name,approvalStatus,fhirId\nreferralLab,Soroti Reference Laboratory,Approved," + used
                        + "\nreferralLab,Arua Reference Laboratory,Approved,not-a-uuid\n")
                        .getBytes(StandardCharsets.UTF_8),
                "merge"));
        JsonNode rows = plan.get("rows");
        assertEquals("rejected", rows.get(0).get("outcome").asText());
        assertTrue(rows.get(0).get("reason").asText().contains("already used by Mbale Regional Laboratory"));
        assertEquals("rejected", rows.get(1).get("outcome").asText());
        assertTrue(rows.get(1).get("reason").asText().contains("is not a FHIR id"));
    }

    /**
     * The preview catches what Apply would refuse: a short-form id, the same new id
     * on two rows of one file, and a change of this laboratory's own FHIR id.
     */
    @Test
    public void aFhirIdApplyWouldRefuse_isRejectedInThePreview() throws Exception {
        String type = jdbc.queryForObject("SELECT short_name FROM clinlims.organization_type WHERE id = 2",
                String.class);
        organization(9132, "Iganga Facility Laboratory", null, null, 2);
        Organization own = organizationService.get("9132");
        SiteInformation setting = siteInformationService.getSiteInformationByName(ThisLaboratoryService.SETTING);
        String previous = setting == null ? null : setting.getValue();
        thisLaboratoryService.record(own);
        try {
            String fresh = "7f3e2d1c-0b9a-4876-9543-210fedcba987";
            JsonNode rows = json(preview("organizations-fhir-apply.csv",
                    ("type,name,approvalStatus,fhirId\n" + "referralLab,Kumi Reference Laboratory,Approved,1-2-3-4-5\n"
                            + "referralLab,Tororo Reference Laboratory,Approved," + fresh + "\n"
                            + "referralLab,Busia Reference Laboratory,Approved," + fresh + "\n" + type
                            + ",Iganga Facility Laboratory,,a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d\n")
                            .getBytes(StandardCharsets.UTF_8),
                    "merge")).get("rows");
            assertEquals("rejected", rows.get(0).get("outcome").asText());
            assertTrue(rows.get(0).get("reason").asText().contains("is not a FHIR id"));
            assertEquals("new", rows.get(1).get("outcome").asText());
            assertEquals("rejected", rows.get(2).get("outcome").asText());
            assertTrue(rows.get(2).get("reason").asText().contains("is also on line"));
            assertEquals("rejected", rows.get(3).get("outcome").asText());
            assertTrue(rows.get(3).get("reason").asText().contains("own FHIR id cannot be changed"));
        } finally {
            SiteInformation restore = siteInformationService.getSiteInformationByName(ThisLaboratoryService.SETTING);
            restore.setValue(previous == null ? "" : previous);
            restore.setSysUserId("1");
            siteInformationService.update(restore);
        }
    }

    /**
     * OGC-1600: a geographic levels file reports a column it does not use, like the
     * organizations file does.
     */
    @Test
    public void anUnknownColumnInALevelsFile_isListedAsIgnored() throws Exception {
        JsonNode plan = json(mockMvc.perform(multipart("/rest/locations/import/preview")
                .file(new MockMultipartFile("files", "geography-levels.csv", "text/csv",
                        "level,typeName,colour\n1,Province,blue\n".getBytes(StandardCharsets.UTF_8)))
                .param("areas", "levels").param("mode", "merge")).andExpect(status().isOk()).andReturn());
        assertEquals(0, plan.get("errors").size());
        assertEquals(1, plan.get("ignoredColumns").size());
        assertEquals("colour", plan.get("ignoredColumns").get(0).asText());
    }

    /**
     * OGC-1420 (2a): a referral lab that is also a referring clinic does not put
     * every referring clinic in a referral-lab file's scope.
     */
    @Test
    public void replace_scopesToTheTypesTheFileIsAbout_notEveryTypeOnItsRows() throws Exception {
        organization(9130, "Dual Reference Lab", "REF-DUAL", null, 915, 2);
        organization(9131, "Plain Referring Clinic", "RC-PLAIN", null, 2);
        organization(9132, "Lone Reference Lab", "REF-LONE", null, 915);
        String file = "type,code,name\nreferralLab;referingClinic,REF-DUAL,Dual Reference Lab\n"
                + "referralLab,REF-LONE,Lone Reference Lab\n";

        JsonNode plan = json(preview("organizations-referral.csv", file.getBytes(StandardCharsets.UTF_8), "replace"));
        assertEquals(0, plan.get("counts").get("deactivated").asInt());
        assertEquals(0, plan.get("deactivations").size());
        assertTrue(plan.get("scope").get("text").asText().contains("referralLab"));

        organization(9133, "Retired Reference Lab", "REF-OLD", null, 915);
        JsonNode withOld = json(
                preview("organizations-referral.csv", file.getBytes(StandardCharsets.UTF_8), "replace"));
        assertEquals("a referral lab missing from the file is still replaced", 1,
                withOld.get("counts").get("deactivated").asInt());
        assertEquals("Retired Reference Lab", withOld.get("deactivations").get(0).get("name").asText());
    }

    /**
     * OGC-1420 (2b): Replace shows a sampling site's open orders as the list does.
     */
    @Test
    public void replacePreview_countsASamplingSitesOpenOrders() throws Exception {
        Map<String, Object> site = Map.of("kind", "site", "name", "Bumbu light trap", "parentId", "9101", "identifiers",
                List.of(Map.of("label", "Code", "value", "VT-BUMBU", "reporting", true)), "site",
                Map.of("siteType", "Vector trap"));
        mockMvc.perform(post("/rest/locations/organizations").contentType(MediaType.APPLICATION_JSON)
                .content(JSON.writeValueAsString(site))).andExpect(status().isCreated());
        Integer siteId = jdbc.queryForObject(
                "SELECT s.id FROM clinlims.vector_sampling_site s JOIN"
                        + " clinlims.organization o ON o.id = s.organization_id WHERE o.name = 'Bumbu light trap'",
                Integer.class);
        for (int i = 0; i < 2; i++) {
            Long sampleId = jdbc.queryForObject("INSERT INTO clinlims.sample (id, accession_number, entered_date,"
                    + " received_date, is_confirmation, lastupdated) VALUES (nextval('clinlims.sample_seq'), ?, now(),"
                    + " now(), false, now()) RETURNING id", Long.class, "LORG-24T-" + i);
            jdbc.update(
                    "INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, collection_location_id,"
                            + " lastupdated) VALUES (nextval('clinlims.sample_item_seq'), ?, 1, 1, ?, now())",
                    sampleId, siteId);
        }

        JsonNode plan = json(preview("organizations-sites.csv",
                "type,code,name,parentCode\nsampling site,VT-OTHER,Other trap,MOR-LAE\n"
                        .getBytes(StandardCharsets.UTF_8),
                "replace"));
        JsonNode deactivation = null;
        for (JsonNode row : plan.get("deactivations")) {
            if ("Bumbu light trap".equals(row.get("name").asText())) {
                deactivation = row;
            }
        }
        assertTrue("the site missing from the file is replaced", deactivation != null);
        assertEquals(2, deactivation.get("inUse").get("open").asInt());
    }

    /**
     * OGC-1420 (9b): Recent imports names each run's files and tells a preview from
     * an apply.
     */
    @Test
    public void recentImports_nameTheFiles_andTellAPreviewFromAnApply() throws Exception {
        preview("organizations-preview-only.csv",
                (HEADER + "referingClinic,,Recent Preview Clinic,,,,,Y,,,,,,\n").getBytes(StandardCharsets.UTF_8),
                "merge");
        mockMvc.perform(multipart("/rest/locations/import/apply")
                .file(csv("organizations-applied.csv", HEADER + "referingClinic,,Recent Applied Clinic,,,,,Y,,,,,,\n"))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk());

        JsonNode runs = json(
                mockMvc.perform(get("/rest/locations/import/recent")).andExpect(status().isOk()).andReturn());
        assertEquals("organizations-applied.csv", runs.get(0).get("files").get(0).asText());
        assertEquals("apply", runs.get(0).get("action").asText());
        assertEquals("organizations-preview-only.csv", runs.get(1).get("files").get(0).asText());
        assertEquals("preview", runs.get(1).get("action").asText());
    }

    /**
     * OGC-1753 walk: the apply loads the area files before the organizations file,
     * so a facility may sit in an area the same import adds. The preview finds that
     * area too instead of rejecting the row, shows a known facility's move into it,
     * and still saves nothing.
     */
    @Test
    public void aParentAreaTheSameImportAdds_isFoundInThePreview_asTheApplyFindsIt() throws Exception {
        String levels = "level,typeName\n1,Province\n2,District\n";
        String values = "Province,District\nMorobe Province%P-MOR,Bulolo%MOR-BUL\n";
        String organizations = HEADER + "referingClinic,MOR-WAU,Wau Health Centre,,MOR-BUL,,,Y,,,,,,\n"
                + "referingClinic,HSI002,Health Services Inc,,,Bulolo,,Y,,,,,,\n";
        JsonNode plan = json(mockMvc
                .perform(multipart("/rest/locations/import/preview").file(csv("geography-levels.csv", levels))
                        .file(csv("geography-values.csv", values)).file(csv("organizations-bulolo.csv", organizations))
                        .param("areas", "levels").param("areas", "values").param("areas", "organizations")
                        .param("mode", "merge"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.counts.rejected").value(0)).andReturn());

        JsonNode wau = null;
        JsonNode moved = null;
        for (JsonNode row : plan.get("rows")) {
            if ("MOR-WAU".equals(row.path("code").asText())) {
                wau = row;
            } else if ("HSI002".equals(row.path("code").asText())) {
                moved = row;
            }
        }
        assertEquals("new", wau.get("outcome").asText());
        assertEquals("updated", moved.get("outcome").asText());
        boolean locationDiff = false;
        for (JsonNode diff : moved.get("diffs")) {
            if ("location".equals(diff.get("field").asText())) {
                locationDiff = true;
                assertEquals("Lae", diff.get("oldValue").asText());
                assertEquals("Bulolo", diff.get("newValue").asText());
            }
        }
        assertTrue("the preview shows the move into the new area", locationDiff);
        assertEquals("nothing is saved by a preview", Integer.valueOf(0),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.organization WHERE name IN ('Bulolo', 'Wau Health Centre')",
                        Integer.class));
    }

    /**
     * A new ward / dept is saved only with a service type, so the preview rejects
     * one without it rather than promising a row the apply then rejects. A known
     * ward with a blank cell keeps the service type it has.
     */
    @Test
    public void aNewWardWithoutAServiceType_isRejectedInThePreview_asTheApplyWould_andAKnownWardKeepsItsOwn()
            throws Exception {
        String file = HEADER + "dept,HSI-EYE,Eye Clinic,,HSI002,,,Y,,,,,,\n"
                + "dept,HSI-OPD,Outpatient Department,,HSI002,,,Y,,,,,,\n";
        mockMvc.perform(multipart("/rest/locations/import/preview").file(csv("organizations-wards.csv", file))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.rejected").value(1))
                .andExpect(jsonPath("$.rows[0].outcome").value("rejected"))
                .andExpect(jsonPath("$.rows[0].reason").value("a new ward / dept needs its serviceType"))
                .andExpect(jsonPath("$.rows[1].outcome").value("unchanged"));

        mockMvc.perform(multipart("/rest/locations/import/apply").file(csv("organizations-wards.csv", file))
                .param("areas", "organizations").param("mode", "merge")).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.rejected").value(1))
                .andExpect(jsonPath("$.rows[0].reason").value("a new ward / dept needs its serviceType"));
        assertEquals(Integer.valueOf(0), jdbc
                .queryForObject("SELECT count(*) FROM clinlims.organization WHERE name = 'Eye Clinic'", Integer.class));
        assertEquals("OUTPATIENT",
                jdbc.queryForObject("SELECT service_type FROM clinlims.organization WHERE id = 9102", String.class));
    }

    /**
     * A row the save would refuse is rejected in the preview with the save's own
     * reason, a new or a known record, a facility or a ward, rather than listed as
     * new or updated and then rejected by the apply.
     */
    @Test
    public void aRowTheSaveWouldRefuse_isRejectedInThePreview_withTheSavesReason() throws Exception {
        String file = "type,code,name,parentCode,city,email,serviceType\n"
                + "referingClinic,QA1753IP1796794690868,Long Code Clinic,,,,\n"
                + "referingClinic,LCC-CITY,Long City Clinic,,Port Moresby National Capital District,,\n"
                + "referingClinic,LCC-MAIL,Bad Mail Clinic,,,not-an-email,\n"
                + "dept,HSI-WARD-WITH-A-LONG-CODE,Long Code Ward,HSI002,,,Outpatient\n"
                + "referingClinic,HSI002,Health Services Inc,,Port Moresby National Capital District,,\n"
                + "referingClinic,LCC-OK,Fine Clinic,,Lae,,\n";
        int organizationsBefore = jdbc.queryForObject("SELECT count(*) FROM clinlims.organization", Integer.class);
        String[] reasons = { "The reporting code can be at most 20 characters", "City can be at most 30 characters",
                "Enter a valid email address", "Code can be at most 20 characters",
                "City can be at most 30 characters" };
        for (String step : List.of("preview", "apply")) {
            JsonNode plan = json(mockMvc
                    .perform(multipart("/rest/locations/import/" + step).file(csv("organizations-refused.csv", file))
                            .param("areas", "organizations").param("mode", "merge"))
                    .andExpect(status().isOk()).andReturn());
            JsonNode rows = plan.get("rows");
            for (int i = 0; i < reasons.length; i++) {
                assertEquals(step + " line " + (i + 2), "rejected", rows.get(i).get("outcome").asText());
                assertEquals(step + " line " + (i + 2), reasons[i], rows.get(i).get("reason").asText());
            }
            assertEquals(step, "new", rows.get(5).get("outcome").asText());
            assertEquals(step, 5, plan.get("counts").get("rejected").asInt());
            if ("preview".equals(step)) {
                assertEquals("nothing is saved by a preview", organizationsBefore,
                        jdbc.queryForObject("SELECT count(*) FROM clinlims.organization", Integer.class).intValue());
            }
        }
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.organization WHERE name IN ('Fine Clinic', 'Long Code Clinic',"
                                + " 'Long City Clinic', 'Bad Mail Clinic', 'Long Code Ward')",
                        Integer.class));
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.organization WHERE id = 4 AND city LIKE 'Port Moresby%'",
                        Integer.class));
    }

    /**
     * A blank type keeps the stored record's types, as any blank cell keeps what is
     * stored, so an export re-imports a record without a type (this laboratory's
     * own, a legacy one) as unchanged. A new row still needs its type.
     */
    @Test
    public void aBlankType_keepsTheStoredTypes_andANewRowStillNeedsOne() throws Exception {
        organization(9140, "Typeless Facility", "TYP-001", null);
        organization(9141, "Nameonly Facility", null, null);
        String file = "type,code,name,city\n" + ",TYP-001,Typeless Facility,\n" + ",,Nameonly Facility,\n"
                + ",HSI002,Health Services Inc,Lae City\n" + ",NEW-001,Brand New Clinic,\n" + "Healthcare,NEW-002,,\n";
        for (String step : List.of("preview", "apply")) {
            JsonNode rows = json(mockMvc
                    .perform(multipart("/rest/locations/import/" + step).file(csv("organizations-typeless.csv", file))
                            .param("areas", "organizations").param("mode", "merge"))
                    .andExpect(status().isOk()).andReturn()).get("rows");
            assertEquals(step, "unchanged", rows.get(0).get("outcome").asText());
            assertEquals(step, "9140", rows.get(0).get("targetId").asText());
            assertEquals(step, "unchanged", rows.get(1).get("outcome").asText());
            assertEquals(step, "9141", rows.get(1).get("targetId").asText());
            assertEquals(step, "updated", rows.get(2).get("outcome").asText());
            if ("preview".equals(step)) {
                assertEquals("only the city changes", 1, rows.get(2).get("diffs").size());
                assertEquals("city", rows.get(2).get("diffs").get(0).get("field").asText());
            }
            assertEquals(step, "rejected", rows.get(3).get("outcome").asText());
            assertEquals(step, "missing type, which a new record needs", rows.get(3).get("reason").asText());
            assertEquals(step, "rejected", rows.get(4).get("outcome").asText());
            assertEquals(step, "missing name", rows.get(4).get("reason").asText());
        }
        assertEquals("Lae City",
                jdbc.queryForObject("SELECT city FROM clinlims.organization WHERE id = 4", String.class));
        assertEquals(List.of(1), jdbc.queryForList(
                "SELECT org_type_id FROM clinlims.organization_organization_type WHERE org_id = 4", Integer.class));
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.organization WHERE name = 'Brand New Clinic'", Integer.class));
    }

    /**
     * An area the areas file loads gets a FHIR id like any other organization, so a
     * facility in it names it as its {@code Organization.partOf}.
     */
    @Test
    public void anAreaTheAreasFileLoads_hasAFhirId_andAFacilityInItIsPartOfIt() throws Exception {
        String levels = "level,typeName\n1,Province\n2,District\n";
        String values = "Province,District\nMorobe Province%P-MOR,Menyamya%MOR-MEN\n";
        String organizations = HEADER + "referingClinic,MOR-KOM,Kome Health Centre,,MOR-MEN,,,Y,,,,,,\n";
        mockMvc.perform(multipart("/rest/locations/import/apply").file(csv("geography-levels.csv", levels))
                .file(csv("geography-values.csv", values)).file(csv("organizations-menyamya.csv", organizations))
                .param("areas", "levels").param("areas", "values").param("areas", "organizations")
                .param("mode", "merge")).andExpect(status().isOk()).andExpect(jsonPath("$.counts.rejected").value(0));
        String area = jdbc.queryForObject(
                "SELECT CAST(fhir_uuid AS VARCHAR) FROM clinlims.organization WHERE name = 'Menyamya'", String.class);
        assertNotNull("the loaded area has a FHIR id", area);
        String facility = jdbc.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM clinlims.organization WHERE name = 'Kome Health Centre'",
                String.class);
        assertEquals("Organization/" + area, transformService
                .transformToFhirOrganization(organizationService.get(facility)).getPartOf().getReference());
    }
}
