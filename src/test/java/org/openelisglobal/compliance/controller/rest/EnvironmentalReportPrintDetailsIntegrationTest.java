package org.openelisglobal.compliance.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.testsupport.PdfText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * OGC-1757: the environmental report prints what the order recorded: the
 * submitting organisation and its department, the requester, the date received,
 * the sample type and tests requested, and the collection conditions that were
 * filled in, under the site's logo and name. The results layout is the site
 * setting, a Table unless the site chose List. The order is sample 9101 of
 * compliance-dashboard.xml (pH four times and Colour on one sample).
 */
public class EnvironmentalReportPrintDetailsIntegrationTest extends BaseWebContextSensitiveTest {

    private static final Pattern STROKED_BOX = Pattern.compile("\\bre\\s+S\\b");

    @Autowired
    private IStatusService statusService;

    private long requestorContactType;
    private String departmentType;
    private String layout;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/compliance-dashboard.xml");
        executeDataSetWithStateManagement("testdata/reporting-r1-logo.xml");
        jdbcTemplate.update("UPDATE clinlims.analysis SET revision = 0 WHERE id IN (9101, 9102, 9103, 9104, 9109)");
        jdbcTemplate.update(
                "UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9101, 9102, 9103, 9104, 9109)",
                statusService.getStatusID(AnalysisStatus.Finalized));
        jdbcTemplate.update("UPDATE clinlims.sample SET received_date = '2026-06-10 11:05:00' WHERE id = 9101");
        jdbcTemplate.update("DELETE FROM clinlims.compliance_report_generation WHERE sample_id = 9101");
        jdbcTemplate.update("DELETE FROM clinlims.compliance_report_archive WHERE sample_id = 9101");
        removeOrderDetails();
        jdbcTemplate.update(
                "INSERT INTO clinlims.localization (id, description, lastupdated)" + " VALUES (9757, 'W1757', now())");
        jdbcTemplate.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value,"
                + " last_updated) VALUES (9757, 9757, 'en', 'W1757 Drinking Water', now())");
        jdbcTemplate.update("INSERT INTO clinlims.type_of_sample (id, description, domain, name_localization_id,"
                + " lastupdated) VALUES (9757, 'W1757 Drinking Water', 'E', 9757, now())");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET typeosamp_id = 9757 WHERE id = 9101");

        jdbcTemplate
                .update("INSERT INTO clinlims.dictionary_category (id, description, local_abbrev, name, lastupdated)"
                        + " VALUES (9762, 'Env Weather', 'W1757Wthr', 'Env Weather', now())");
        jdbcTemplate.update(
                "INSERT INTO clinlims.localization (id, description, lastupdated)" + " VALUES (9762, 'W1757', now())");
        jdbcTemplate.update("INSERT INTO clinlims.localization_value (id, localization_id, locale, value,"
                + " last_updated) VALUES (9762, 9762, 'en', 'W1757 Clear and sunny', now())");
        jdbcTemplate.update("INSERT INTO clinlims.dictionary (id, is_active, dict_entry, local_abbrev,"
                + " dictionary_category_id, name_localization_id, lastupdated)"
                + " VALUES (9762, 'Y', 'Sunny', 'W1757SUN', 9762, 9762, now())");

        observation(9757, "envWorkflowType", "environmental");
        observation(9758, "envWaterTemp", "18.5");
        observation(9759, "envWeather", "Sunny");
        observation(9760, "envFieldNotes", "W1757 tap ran two minutes");
        observation(9761, "envAmbientTemp", "");

        jdbcTemplate
                .update("INSERT INTO clinlims.organization (id, name, is_active, mls_sentinel_lab_flag, lastupdated)"
                        + " VALUES (9757, 'W1757 Water Authority', 'Y', 'N', now()), (9758, 'W1757 Water Unit', 'Y', 'N', now())");
        jdbcTemplate.update("INSERT INTO clinlims.organization_type (id, short_name, description, lastupdated)"
                + " VALUES (9758, 'dept', 'W1757 department', now())");
        jdbcTemplate.update(
                "INSERT INTO clinlims.organization_organization_type (org_id, org_type_id)"
                        + " VALUES (9757, CAST(? AS numeric)), (9758, 9758)",
                TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
        jdbcTemplate
                .update("INSERT INTO clinlims.requester_type (id, requester_type) VALUES (9759, 'requestor_contact')");
        jdbcTemplate.update("INSERT INTO clinlims.person (id, first_name, last_name, lastupdated)"
                + " VALUES (9757, 'Kevin', 'Isom', now()), (9758, 'Pat', 'Provider', now())");
        requester(9757, 9757, TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        requester(9758, 9758, TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        requester(9759, 9757, 9759);

        requestorContactType = TableIdService.getInstance().REQUESTOR_CONTACT_REQUESTER_TYPE_ID;
        departmentType = TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID;
        TableIdService.getInstance().REQUESTOR_CONTACT_REQUESTER_TYPE_ID = 9759;
        TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID = "9758";
        layout = ConfigurationProperties.getInstance().getPropertyValue(Property.ENV_REPORT_RESULTS_LAYOUT);
        statusService.refreshCache();
    }

    @After
    public void restore() {
        TableIdService.getInstance().REQUESTOR_CONTACT_REQUESTER_TYPE_ID = requestorContactType;
        TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID = departmentType;
        ConfigurationProperties.getInstance().setPropertyValue(Property.ENV_REPORT_RESULTS_LAYOUT, layout);
        removeOrderDetails();
    }

    @Test
    public void theReportPrintsWhatTheOrderRecorded() throws Exception {
        byte[] pdf = exportPdf();
        List<String> lines = lines(pdf);

        assertLine(lines, "Department/Submitter W1757 Water Authority, W1757 Water Unit");
        assertLine(lines, "Requester Kevin Isom");
        assertLine(lines, "Date/Time Received "
                + EnvironmentalReportPdf.shownDateTime("2026-06-10 11:05", DateUtil.getDateTimeFormat()));
        assertLine(lines, "Sample Type and Tests Requested W1757 Drinking Water: pH, Colour");
        assertLine(lines, "Water Temp 18.5 °C");
        assertLine(lines, "Weather W1757 Clear and sunny");
        assertLine(lines, "Field Notes W1757 tap ran two minutes");
        String text = String.join("\n", lines);
        assertFalse("an empty condition is not printed: " + text, text.contains("Ambient Temp"));
        assertFalse(text, text.contains("Preservation"));
        assertTrue("the site's logo is drawn", PdfText.content(pdf, 1).contains(" Do"));
    }

    @Test
    public void theDateReceivedIsWhenTheSampleReachedTheLab() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.sample_item SET received_date = '2026-06-10 11:20:00' WHERE id = 9101");

        assertLine(lines(exportPdf()), "Date/Time Received "
                + EnvironmentalReportPdf.shownDateTime("2026-06-10 11:20", DateUtil.getDateTimeFormat()));
    }

    @Test
    public void withoutARequestorContactTheOrdersProviderIsTheRequester() throws Exception {
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE id = 9759");
        requester(9760, 9758, TableIdService.getInstance().PROVIDER_REQUESTER_TYPE_ID);

        assertLine(lines(exportPdf()), "Requester Pat Provider");
    }

    @Test
    public void theResultsPrintAsATableUnlessTheSiteChoseAList() throws Exception {
        ConfigurationProperties.getInstance().setPropertyValue(Property.ENV_REPORT_RESULTS_LAYOUT, "Table");
        assertTrue("the Table has its grid", STROKED_BOX.matcher(PdfText.content(exportPdf(), 1)).find());

        ConfigurationProperties.getInstance().setPropertyValue(Property.ENV_REPORT_RESULTS_LAYOUT, "List");
        assertFalse("the List has none", STROKED_BOX.matcher(PdfText.content(exportPdf(), 1)).find());
    }

    @Test
    public void theReportListKeepsItsShape() throws Exception {
        String body = mockMvc.perform(get("/rest/complianceReport").param("labNumber", "CD-9101")).andReturn()
                .getResponse().getContentAsString();

        List<String> labNumbers = JsonPath.read(body, "$.orders[*].labNumber");
        assertEquals(List.of("CD-9101"), labNumbers);
        Map<String, Object> order = JsonPath.read(body, "$.orders[0]");
        assertEquals("the list does not look up what only the printed report shows", null, order.get("requester"));
        assertEquals(null, order.get("submitter"));
    }

    @Test
    public void theReportPageShowsTheConditionsInTheReadersLanguage() throws Exception {
        String body = mockMvc.perform(get("/rest/complianceReport").param("labNumber", "CD-9101")).andReturn()
                .getResponse().getContentAsString();

        assertEquals("W1757 Clear and sunny", JsonPath.read(body, "$.orders[0].weather"));
    }

    private byte[] exportPdf() throws Exception {
        var response = mockMvc.perform(post("/rest/complianceReport/exportPdf").contentType(MediaType.APPLICATION_JSON)
                .content("{\"sampleId\":9101}")).andReturn().getResponse();
        assertEquals(200, response.getStatus());
        return response.getContentAsByteArray();
    }

    private void observation(int id, String type, String value) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.observation_history_type (id, type_name, description, lastupdated)"
                        + " SELECT ?, ?, ?, now() WHERE NOT EXISTS"
                        + " (SELECT 1 FROM clinlims.observation_history_type WHERE type_name = ?)",
                id, type, type, type);
        jdbcTemplate.update("INSERT INTO clinlims.observation_history (id, sample_id, observation_history_type_id,"
                + " value_type, value, lastupdated) SELECT ?, 9101, id, 'L', ?, now()"
                + " FROM clinlims.observation_history_type WHERE type_name = ?", id, value, type);
    }

    private void requester(int id, int requesterId, long type) {
        jdbcTemplate.update("INSERT INTO clinlims.sample_requester (id, sample_id, requester_id, requester_type_id,"
                + " lastupdated) VALUES (?, 9101, ?, ?, now())", id, requesterId, type);
    }

    private void removeOrderDetails() {
        jdbcTemplate.update("DELETE FROM clinlims.observation_history WHERE id BETWEEN 9757 AND 9761");
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE id BETWEEN 9757 AND 9760");
        jdbcTemplate.update("DELETE FROM clinlims.requester_type WHERE id = 9759");
        jdbcTemplate.update("DELETE FROM clinlims.organization_organization_type WHERE org_id IN (9757, 9758)");
        jdbcTemplate.update("DELETE FROM clinlims.organization_type WHERE id = 9758");
        jdbcTemplate.update("DELETE FROM clinlims.organization WHERE id IN (9757, 9758)");
        jdbcTemplate.update("DELETE FROM clinlims.person WHERE id IN (9757, 9758)");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET typeosamp_id = NULL WHERE typeosamp_id = 9757");
        jdbcTemplate.update("UPDATE clinlims.sample_item SET received_date = NULL WHERE id = 9101");
        jdbcTemplate.update("DELETE FROM clinlims.type_of_sample WHERE id = 9757");
        jdbcTemplate.update("DELETE FROM clinlims.dictionary WHERE id = 9762");
        jdbcTemplate.update("DELETE FROM clinlims.dictionary_category WHERE id = 9762");
        jdbcTemplate.update("DELETE FROM clinlims.localization_value WHERE localization_id IN (9757, 9762)");
        jdbcTemplate.update("DELETE FROM clinlims.localization WHERE id IN (9757, 9762)");
    }

    private static List<String> lines(byte[] pdf) throws Exception {
        return Arrays.stream(PdfText.of(pdf).split("\n")).map(String::trim).filter(line -> !line.isEmpty()).toList();
    }

    private static void assertLine(List<String> lines, String line) {
        assertTrue("'" + line + "' in " + lines, lines.contains(line));
    }
}
