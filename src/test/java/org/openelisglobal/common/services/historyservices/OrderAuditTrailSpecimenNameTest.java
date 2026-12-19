package org.openelisglobal.common.services.historyservices;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.audittrail.action.workers.AuditTrailItem;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.sample.service.SampleService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * OGC-1738: the order audit trail names an order's sample and tests by the
 * specimen they were taken on, under the names the order screens use, even when
 * a sample type's stored description differs (TB types are stored in French) or
 * a test is offered on several sample types.
 */
public class OrderAuditTrailSpecimenNameTest extends BaseWebContextSensitiveTest {

    private static final String SAMPLE_ID = "93011";
    private static final String ANALYSIS_ID = "93011";

    @Autowired
    private SampleService sampleService;

    @Autowired
    private AnalysisService analysisService;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        ensureStatus(1, "SAMPLE", "SampleEntered");
        ensureStatus(4, "ANALYSIS", "Not Tested");
        executeDataSetWithStateManagement("testdata/order-audit-trail-specimen-names.xml");
        ConfigurationProperties.getInstance().setPropertyValue(Property.TEST_NAME_AUGMENTED, "true");
        deleteHistory("SAMPLE_ITEM", SAMPLE_ID);
        deleteHistory("ANALYSIS", ANALYSIS_ID);
    }

    @Test
    public void theSampleRowNamesItsSampleTypeAsTheScreensDo() {
        addHistory("SAMPLE_ITEM", SAMPLE_ID, "I", null);

        List<AuditTrailItem> rows = new SampleHistoryService(sampleService.get(SAMPLE_ID)).getAuditTrailItems();

        assertEquals(1, rows.size());
        assertEquals("CSF", rows.get(0).getIdentifier());
    }

    @Test
    public void aSampleTypeChangeShowsBothSampleTypesAsTheScreensDo() {
        addHistory("SAMPLE_ITEM", SAMPLE_ID, "U", "<typeOfSample>Crachat</typeOfSample>");

        List<AuditTrailItem> rows = new SampleHistoryService(sampleService.get(SAMPLE_ID)).getAuditTrailItems();

        String sampleTypeLabel = MessageUtil.getMessage("sample.entry.sample.type");
        AuditTrailItem change = rows.stream().filter(row -> sampleTypeLabel.equals(row.getAttribute())).findFirst()
                .orElseThrow();
        assertEquals("Sputum", change.getOldValue());
        assertEquals("CSF", change.getNewValue());
    }

    @Test
    public void theTestRowNamesTheSpecimenItWasOrderedOn() {
        addHistory("ANALYSIS", ANALYSIS_ID, "I", null);

        List<AuditTrailItem> rows = new AnalysisHistoryService(analysisService.get(ANALYSIS_ID)).getAuditTrailItems();

        assertEquals(1, rows.size());
        assertEquals("GeneXpert(CSF) - MANUAL", rows.get(0).getIdentifier());
    }

    /**
     * Adds the status the fixture rows point at only when it is missing: the
     * dataset leaves the shared status table alone, since emptying it breaks the
     * status ids other suites have cached.
     */
    private void ensureStatus(int id, String type, String name) {
        jdbcTemplate.update("INSERT INTO status_of_sample (id, description, code, status_type, name, lastupdated)"
                + " VALUES (?, ?, ?, ?, ?, now()) ON CONFLICT (id) DO NOTHING", id, name, id, type, name);
    }

    private void deleteHistory(String table, String referenceId) {
        jdbcTemplate.update("DELETE FROM history WHERE reference_id = CAST(? AS numeric) AND reference_table ="
                + " (SELECT id FROM reference_tables WHERE upper(name) = ?)", referenceId, table);
    }

    private void addHistory(String table, String referenceId, String activity, String changes) {
        jdbcTemplate.update(
                "INSERT INTO history (id, sys_user_id, reference_id, reference_table, timestamp, activity,"
                        + " changes) SELECT nextval('history_seq'), 1, CAST(? AS numeric), id, now(), ?,"
                        + " CASE WHEN CAST(? AS text) IS NULL THEN NULL ELSE convert_to(CAST(? AS text), 'UTF8') END"
                        + " FROM reference_tables WHERE upper(name) = ?",
                referenceId, activity, changes, changes, table);
    }
}
