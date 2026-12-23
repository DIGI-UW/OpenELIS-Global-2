package org.openelisglobal.organization.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.DisplayListService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

/**
 * OGC-1805: the work a locations import does for each row of the file does not
 * grow with the number of organizations already stored. Before, every row
 * loaded every organization of every type, so a country file of about 4,000
 * rows could not be previewed inside the proxy timeout.
 */
public class LocationsImportScaleTest extends BaseWebContextSensitiveTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String HEADER = "type,code,name,parentCode,parentName,parentType,active\n";

    private static final int STORED_CLINICS = 400;

    private static final double MOST_RECORDS_PER_ROW = 50;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private DisplayListService displayListService;

    private JdbcTemplate jdbc;

    private DisplayListService previousDisplayList;

    /**
     * The import rebuilds the pick lists through
     * {@code DisplayListService.getInstance()}. Each test context's mock sets that
     * instance when it is built, so in a full run it can be another context's mock;
     * it is pinned to this context's mock here.
     */
    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        previousDisplayList = DisplayListService.getInstance();
        setDisplayListInstance(displayListService);
        executeDataSetWithStateManagement("testdata/organization.xml");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.organization (id, name, code, short_name, is_active, mls_sentinel_lab_flag,"
                + " lastupdated, fhir_uuid) SELECT 30000 + n, 'Stored Clinic ' || n, 'STORED-' || n, 'STORED-' || n,"
                + " 'Y', 'N', now(), gen_random_uuid() FROM generate_series(1, ?) AS n", STORED_CLINICS);
        jdbc.update("INSERT INTO clinlims.organization_type (id, short_name, description, name_display_key,"
                + " lastupdated) SELECT 915, 'referring clinic', 'referring clinic', 'referring clinic', now() WHERE"
                + " NOT EXISTS (SELECT 1 FROM clinlims.organization_type WHERE short_name = 'referring clinic')");
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id) SELECT 30000 + n,"
                + " (SELECT id FROM clinlims.organization_type WHERE short_name = 'referring clinic') FROM"
                + " generate_series(1, ?) AS n", STORED_CLINICS);
        resyncSequence("clinlims.organization_seq", "clinlims.organization");
        jdbc.update("DELETE FROM clinlims.reference_alias WHERE reference_type = 'ORGANIZATION'");
        authenticateAs("admin");
    }

    @After
    public void restoreDisplayList() throws Exception {
        setDisplayListInstance(previousDisplayList);
    }

    private static void setDisplayListInstance(DisplayListService value) throws Exception {
        Field field = DisplayListService.class.getDeclaredField("instance");
        field.setAccessible(true);
        field.set(null, value);
    }

    private static String file(String codePrefix, String town, int rows) {
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 1; i <= rows; i++) {
            csv.append("referring clinic,").append(codePrefix).append('-').append(i).append(',').append(town)
                    .append(" Clinic ").append(i).append(",,,,Y\n");
        }
        return csv.toString();
    }

    private JsonNode post(String path, String content) throws Exception {
        MockMultipartFile upload = new MockMultipartFile("files", "organizations-scale.csv", "text/csv",
                content.getBytes(StandardCharsets.UTF_8));
        MvcResult result = mockMvc
                .perform(multipart(path).file(upload).param("areas", "organizations").param("mode", "merge"))
                .andExpect(status().isOk()).andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private long recordsLoadedBy(String path, String content, int expectedNew) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean wasEnabled = statistics.isStatisticsEnabled();
        statistics.clear();
        statistics.setStatisticsEnabled(true);
        try {
            JsonNode plan = post(path, content);
            assertEquals(expectedNew, plan.get("counts").get("new").asInt());
            return statistics.getEntityLoadCount();
        } finally {
            statistics.setStatisticsEnabled(wasEnabled);
        }
    }

    private static double perExtraRow(long small, long large, int extraRows) {
        return (large - small) / (double) extraRows;
    }

    @Test
    public void aPreviewLoadsAboutTheSameRecordsForEachRow_howeverManyOrganizationsAreStored() throws Exception {
        long twoRows = recordsLoadedBy("/rest/locations/import/preview", file("PRA", "Alotau", 2), 2);
        long twentyTwoRows = recordsLoadedBy("/rest/locations/import/preview", file("PRB", "Bulolo", 22), 22);

        double perRow = perExtraRow(twoRows, twentyTwoRows, 20);
        assertTrue("each extra row of the preview loaded " + perRow + " records with " + STORED_CLINICS
                + " clinics stored", perRow < MOST_RECORDS_PER_ROW);
    }

    @Test
    public void anApplyLoadsAboutTheSameRecordsForEachRow() throws Exception {
        long twoRows = recordsLoadedBy("/rest/locations/import/apply", file("APA", "Kimbe", 2), 2);
        long twentyTwoRows = recordsLoadedBy("/rest/locations/import/apply", file("APB", "Wewak", 22), 22);

        double perRow = perExtraRow(twoRows, twentyTwoRows, 20);
        assertTrue(
                "each extra row of the apply loaded " + perRow + " records with " + STORED_CLINICS + " clinics stored",
                perRow < MOST_RECORDS_PER_ROW);
        assertEquals(Integer.valueOf(24),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.organization WHERE code LIKE 'APA-%' OR code LIKE 'APB-%'",
                        Integer.class));
    }

    /**
     * The referring clinic and reference lab pick lists each read every stored
     * organization of their type; an import rebuilds them once for the file, not
     * once for each row it saves.
     */
    @Test
    public void anApplyRebuildsThePickListsOnceForTheFile() throws Exception {
        clearInvocations(displayListService);

        post("/rest/locations/import/apply", file("APC", "Lorengau", 12));

        assertEquals(Integer.valueOf(12), jdbc
                .queryForObject("SELECT count(*) FROM clinlims.organization WHERE code LIKE 'APC-%'", Integer.class));
        verify(displayListService, times(1)).refreshList(DisplayListService.ListType.SAMPLE_PATIENT_REFERRING_CLINIC);
        verify(displayListService, times(1)).refreshList(DisplayListService.ListType.REFERRAL_ORGANIZATIONS);
    }
}
