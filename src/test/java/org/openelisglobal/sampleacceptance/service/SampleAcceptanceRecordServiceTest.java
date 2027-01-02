package org.openelisglobal.sampleacceptance.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.NceSpecimenService;
import org.openelisglobal.qaevent.valueholder.NcEvent;
import org.openelisglobal.qaevent.valueholder.NceSpecimen;
import org.openelisglobal.sample.service.SampleItemRejectionService;
import org.openelisglobal.sampleacceptance.valueholder.SampleAcceptanceRecord;
import org.openelisglobal.sampleacceptance.valueholder.SampleAcceptanceRecord.Answer;
import org.openelisglobal.sampleitem.form.AddTestsForm;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.service.SampleManagementService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.Rollback;

/**
 * Integration tests for the per-specimen Sample Acceptance Record service (S-09
 * / OGC-580): domain resolution (sample_item -> parent sample), append-only
 * recording, status computation, evaluation, and NCE pre-fill. The constants
 * are sample_item ids; their parent samples carry the H/E/V/null domains.
 */
@Rollback
public class SampleAcceptanceRecordServiceTest extends BaseWebContextSensitiveTest {

    // sample_item ids; parent samples 1001/1002/1003/1004 carry domains H/E/V/null.
    private static final String CLINICAL_ITEM = "2001";
    private static final String ENVIRONMENTAL_ITEM = "2002";
    private static final String VECTOR_ITEM = "2003";
    private static final String NO_DOMAIN_ITEM = "2004";

    // A pooled vector order (1005): pool 5001 with three member specimens.
    private static final Integer VECTOR_POOL_ID = 5001;
    private static final List<String> POOL_MEMBERS = List.of("2010", "2011", "2012");

    @Autowired
    private SampleAcceptanceRecordService service;

    @Autowired
    private ResampleService resampleService;

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private NCEventService ncEventService;

    @Autowired
    private NceSpecimenService nceSpecimenService;

    @Autowired
    private DisplayListService displayListService;

    @Autowired
    private SampleManagementService sampleManagementService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private TestService testService;

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private SampleItemRejectionService sampleItemRejectionService;

    @Autowired
    private DataSource dataSource;

    @Before
    public void setup() throws Exception {
        executeDataSetWithStateManagement("testdata/sample-acceptance-record.xml");
        ensureAnalysisStatuses();
    }

    @After
    public void removeRejectionNces() {
        ResampleServiceTest.removeNces(jdbcTemplate, "SAR-%");
        reset(displayListService);
    }

    @After
    public void resetEnforcement() {
        // Enforcement lives in the ConfigurationProperties singleton; restore the
        // seeded
        // default so a MANDATORY override here can't leak into other tests sharing the
        // cached Spring context.
        ConfigurationProperties cp = ConfigurationProperties.getInstance();
        cp.setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_CLINICAL, "OPTIONAL");
        cp.setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_ENVIRONMENTAL, "OPTIONAL");
        cp.setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_VECTOR, "OPTIONAL");
    }

    // ---- domain resolution (sample.domain H/E/V -> full word)
    // -----------------------

    @Test
    public void resolveDomain_mapsSampleDomainCodesToFullWords() {
        assertEquals("CLINICAL", service.resolveDomain(CLINICAL_ITEM));
        assertEquals("ENVIRONMENTAL", service.resolveDomain(ENVIRONMENTAL_ITEM));
        assertEquals("VECTOR", service.resolveDomain(VECTOR_ITEM));
        assertNull(service.resolveDomain(NO_DOMAIN_ITEM));
    }

    // ---- recording + status computation
    // ---------------------------------------------

    @Test
    public void recordAssessment_allPassOrNa_isAccepted() {
        SampleAcceptanceRecord record = service.recordAssessment(CLINICAL_ITEM,
                answers(answer("containerIntact", "PASS", null), answer("labelLegible", "NA", null),
                        answer("volumeAdequate", "PASS", null)),
                1);

        assertEquals(SampleAcceptanceRecord.STATUS_ACCEPTED, record.getOverallStatus());
        assertEquals("CLINICAL", record.getDomain());
        assertEquals(Integer.valueOf(2001), record.getSampleItemId());
        assertNotNull(record.getId());
        assertNotNull(record.getAssessedAt());
    }

    @Test
    public void recordAssessment_anyFail_isReview() {
        SampleAcceptanceRecord record = service
                .recordAssessment(
                        CLINICAL_ITEM, answers(answer("containerIntact", "PASS", null),
                                answer("labelLegible", "PASS", null), answer("volumeAdequate", "FAIL", "tube cracked")),
                        1);

        assertEquals(SampleAcceptanceRecord.STATUS_REVIEW, record.getOverallStatus());
    }

    @Test
    public void recordAssessment_unansweredItem_isPending() {
        SampleAcceptanceRecord record = service.recordAssessment(CLINICAL_ITEM,
                answers(answer("containerIntact", "PASS", null)), 1);

        assertEquals(SampleAcceptanceRecord.STATUS_PENDING, record.getOverallStatus());
    }

    // ---- append-only history
    // --------------------------------------------------------

    @Test
    public void recordAssessment_isAppendOnly_latestWins() {
        service.recordAssessment(CLINICAL_ITEM, answers(answer("containerIntact", "FAIL", "first pass")), 1);
        SampleAcceptanceRecord second = service.recordAssessment(CLINICAL_ITEM,
                answers(answer("containerIntact", "PASS", null), answer("labelLegible", "PASS", null),
                        answer("volumeAdequate", "PASS", null)),
                1);

        List<SampleAcceptanceRecord> history = service.getHistory(CLINICAL_ITEM);
        assertEquals(2, history.size());
        // newest first
        assertEquals(second.getId(), history.get(0).getId());
        // latest reflects the corrected assessment, the original row is retained
        SampleAcceptanceRecord latest = service.getLatest(CLINICAL_ITEM);
        assertEquals(second.getId(), latest.getId());
        assertEquals(SampleAcceptanceRecord.STATUS_ACCEPTED, latest.getOverallStatus());
    }

    // ---- evaluation
    // -----------------------------------------------------------------

    @Test
    public void evaluate_returnsResolvedDomainEnforcementAndStatus() {
        service.recordAssessment(ENVIRONMENTAL_ITEM, answers(answer("containerIntact", "PASS", null),
                answer("labelLegible", "PASS", null), answer("volumeAdequate", "PASS", null)), 1);

        SampleAcceptanceEvaluation eval = service.evaluate(ENVIRONMENTAL_ITEM);
        assertEquals("ENVIRONMENTAL", eval.getDomain());
        assertEquals("OPTIONAL", eval.getEnforcement());
        assertEquals(SampleAcceptanceRecord.STATUS_ACCEPTED, eval.getOverallStatus());
        assertEquals(3, eval.getItems().size()); // domain empty -> lab-wide fallback
        // OPTIONAL enforcement never blocks
        assertFalse(eval.isBlocked());
    }

    @Test
    public void evaluate_withNoRecord_isPendingButNotBlockedUnderOptional() {
        SampleAcceptanceEvaluation eval = service.evaluate(VECTOR_ITEM);
        assertEquals("VECTOR", eval.getDomain());
        assertEquals(SampleAcceptanceRecord.STATUS_PENDING, eval.getOverallStatus());
        assertNull(eval.getLatest());
        assertFalse(eval.isBlocked());
    }

    /**
     * Order 1001 has two live specimens (sample_item 2001 + 2005); evaluateOrder
     * returns one evaluation per specimen, each resolving the parent order's
     * domain. Backs the QA-step intake-acceptance table.
     */
    @Test
    public void evaluateOrder_returnsAnEvaluationPerLiveSpecimenOfTheOrder() {
        List<SampleAcceptanceEvaluation> evals = service.evaluateOrder("1001");

        assertEquals("both clinical specimens of order 1001 are returned", 2, evals.size());
        Set<String> ids = evals.stream().map(SampleAcceptanceEvaluation::getSampleItemId).collect(Collectors.toSet());
        assertEquals(Set.of("2001", "2005"), ids);
        assertTrue("each evaluation resolves the parent order's domain",
                evals.stream().allMatch(e -> "CLINICAL".equals(e.getDomain())));
    }

    /**
     * OGC-1200: an aliquot taken from an accepted tube in the laboratory was never
     * received, so the order's acceptance neither lists it nor waits on it. Under
     * MANDATORY the order passes once its received specimens are accepted, though
     * the aliquot on its own has no record.
     */
    @Test
    public void anAliquotTakenFromATubeIsNotOneMoreSpecimenToAccept() {
        ConfigurationProperties.getInstance()
                .setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_CLINICAL, "MANDATORY");
        for (String tube : List.of(CLINICAL_ITEM, "2005")) {
            service.recordAssessment(tube, answers(answer("containerIntact", "PASS", null),
                    answer("labelLegible", "PASS", null), answer("volumeAdequate", "PASS", null)), 1);
        }
        SampleItem aliquot = sampleManagementService.createQcAliquot(CLINICAL_ITEM, null, "1");

        Set<String> listed = service.evaluateOrder("1001").stream().map(SampleAcceptanceEvaluation::getSampleItemId)
                .collect(Collectors.toSet());

        assertTrue("fixture sanity: the aliquot alone has no record", service.evaluate(aliquot.getId()).isBlocked());
        assertEquals(Set.of(CLINICAL_ITEM, "2005"), listed);
        service.enforceAcceptanceGateForOrder("1001");
    }

    /**
     * OGC-1200: rejecting a tube rejects the aliquots taken from it and their open
     * tests. The order's acceptance leaves an aliquot to its tube's, so the aliquot
     * of a rejected tube must not stay live for Results; a validated result stays
     * on record.
     */
    @Test
    public void rejectingATubeRejectsItsAliquotsAndTheirOpenTests() {
        AliquotTests aliquot = aliquotOfTheClinicalTubeWithAnOpenAndAValidatedTest();

        resampleService.reject(CLINICAL_ITEM, "container cracked", 1);

        assertTrue("the aliquot is rejected with its tube", sampleItemService.get(aliquot.id).isRejected());
        assertStatus("the aliquot's open test is rejected", AnalysisStatus.SampleRejected, aliquot.openTestId);
        assertStatus("the aliquot's validated test stays on record", AnalysisStatus.Finalized, aliquot.validatedTestId);
        assertFalse("the order's other tube is untouched", sampleItemService.get("2005").isRejected());
    }

    /**
     * OGC-1200: a microbiology case's "Reject affected tests" rejects the tube
     * through {@link SampleItemRejectionService}; its aliquots go with it, by that
     * service's rule: open tests become sample-rejected, finalized ones stay.
     */
    @Test
    public void aCaseRejectOfATubeRejectsItsAliquotsAndTheirOpenTests() {
        AliquotTests aliquot = aliquotOfTheClinicalTubeWithAnOpenAndAValidatedTest();

        sampleItemRejectionService.reject(CLINICAL_ITEM, "container cracked", "1");

        assertTrue("the aliquot is rejected with its tube", sampleItemService.get(aliquot.id).isRejected());
        assertStatus("the aliquot's open test is rejected", AnalysisStatus.SampleRejected, aliquot.openTestId);
        assertStatus("the aliquot's validated test stays on record", AnalysisStatus.Finalized, aliquot.validatedTestId);
        assertFalse("the order's other tube is untouched", sampleItemService.get("2005").isRejected());
    }

    // ---- FR-08 enforcement (blocked computation + the server-side gate)
    // -----------

    /** The computation half: MANDATORY + an unsatisfied checklist => blocked. */
    @Test
    public void evaluate_mandatoryDomainWithUnsatisfiedChecklist_isBlocked() {
        ConfigurationProperties.getInstance()
                .setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_CLINICAL, "MANDATORY");

        SampleAcceptanceEvaluation eval = service.evaluate(CLINICAL_ITEM); // no record => PENDING
        assertEquals("MANDATORY", eval.getEnforcement());
        assertEquals(SampleAcceptanceRecord.STATUS_PENDING, eval.getOverallStatus());
        assertTrue("MANDATORY + unsatisfied resolved checklist must block", eval.isBlocked());
    }

    /**
     * FR-08: the gate must REFUSE a blocked sample server-side. RED until
     * {@code enforceAcceptanceGate} is implemented — reproduces "blocked is
     * computed but never enforced".
     */
    @Test
    public void enforceAcceptanceGate_blockedMandatorySample_isRefused() {
        ConfigurationProperties.getInstance()
                .setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_CLINICAL, "MANDATORY");
        // sanity: the sample is genuinely blocked (so a RED here means the gate failed
        // to enforce, not that the setup was wrong)
        assertTrue("fixture sanity: sample is blocked", service.evaluate(CLINICAL_ITEM).isBlocked());

        SampleAcceptanceBlockedException ex = assertThrows(SampleAcceptanceBlockedException.class,
                () -> service.enforceAcceptanceGate(CLINICAL_ITEM));
        assertTrue("rejection names the sample and the mandatory gate",
                ex.getMessage() != null && ex.getMessage().toLowerCase().contains("mandatory"));
    }

    /** The gate must NOT over-block: under OPTIONAL it lets the sample through. */
    @Test
    public void enforceAcceptanceGate_optionalDomain_passes() {
        // VECTOR defaults to OPTIONAL; no record => PENDING but not blocked.
        assertFalse("fixture sanity: not blocked under OPTIONAL", service.evaluate(VECTOR_ITEM).isBlocked());
        service.enforceAcceptanceGate(VECTOR_ITEM); // must not throw
    }

    // ---- NCE pre-fill
    // ---------------------------------------------------------------

    @Test
    public void buildNcePrefillReason_listsFailedItemsWithNotes() {
        service.recordAssessment(CLINICAL_ITEM, answers(answer("containerIntact", "PASS", null),
                answer("volumeAdequate", "Sample volume adequate", "FAIL", "tube cracked")), 1);

        String reason = service.buildNcePrefillReason(CLINICAL_ITEM);
        assertNotNull(reason);
        assertTrue(reason.contains("Sample volume adequate (tube cracked)"));
    }

    @Test
    public void buildNcePrefillReason_noFailures_isNull() {
        service.recordAssessment(CLINICAL_ITEM, answers(answer("containerIntact", "PASS", null),
                answer("labelLegible", "PASS", null), answer("volumeAdequate", "PASS", null)), 1);
        assertNull(service.buildNcePrefillReason(CLINICAL_ITEM));
    }

    // ---- vector pool acceptance (the pool is the unit; the decision cascades to
    // every member sample_item) ------------------------------------------------

    @Test
    public void recordAssessmentForPool_cascadesAcceptedToEveryMember() {
        List<SampleAcceptanceRecord> records = service.recordAssessmentForPool(VECTOR_POOL_ID,
                answers(answer("containerIntact", "PASS", null), answer("labelLegible", "PASS", null),
                        answer("volumeAdequate", "PASS", null)),
                1);

        assertEquals("one acceptance record per live pool member", 3, records.size());
        for (String memberId : POOL_MEMBERS) {
            SampleAcceptanceRecord latest = service.getLatest(memberId);
            assertNotNull("member " + memberId + " has an acceptance record", latest);
            assertEquals(SampleAcceptanceRecord.STATUS_ACCEPTED, latest.getOverallStatus());
            assertEquals("VECTOR", latest.getDomain());
        }
    }

    /**
     * Under MANDATORY vector enforcement every member blocks until accepted; the
     * single pool decision must satisfy the gate for the whole order at once.
     */
    @Test
    public void recordAssessmentForPool_underMandatory_unblocksTheWholePoolOrder() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.SAMPLE_ACCEPTANCE_CHECKLIST_ENFORCEMENT_VECTOR,
                "MANDATORY");
        for (String memberId : POOL_MEMBERS) {
            assertTrue("member " + memberId + " blocked before accept", service.evaluate(memberId).isBlocked());
        }

        service.recordAssessmentForPool(VECTOR_POOL_ID, answers(answer("containerIntact", "PASS", null),
                answer("labelLegible", "PASS", null), answer("volumeAdequate", "PASS", null)), 1);

        service.enforceAcceptanceGateForOrder("1005"); // must not throw
        for (String memberId : POOL_MEMBERS) {
            assertFalse("member " + memberId + " unblocked after pool accept", service.evaluate(memberId).isBlocked());
        }
    }

    /**
     * Rejecting a pool flags every member rejected (all-or-nothing, no replacement
     * order) so they drop out of the order's open acceptance rows.
     */
    @Test
    public void rejectPool_marksEveryMemberRejected_andClearsTheOrdersOpenRows() {
        String sampleItemTable = "(SELECT id FROM clinlims.reference_tables WHERE upper(name) = 'SAMPLE_ITEM')";
        for (String memberId : POOL_MEMBERS) {
            jdbcTemplate.update(
                    "DELETE FROM clinlims.history WHERE reference_id = ? AND reference_table = " + sampleItemTable,
                    Integer.valueOf(memberId));
        }

        resampleService.rejectPool(VECTOR_POOL_ID, "container arrived leaking", 1);

        for (String memberId : POOL_MEMBERS) {
            SampleItem member = sampleItemService.get(memberId);
            assertTrue("member " + memberId + " is rejected", member.isRejected());
            String changes = String.join("\n",
                    jdbcTemplate.queryForList(
                            "SELECT convert_from(changes, 'UTF8') FROM clinlims.history WHERE reference_id = ?"
                                    + " AND activity = 'U' AND reference_table = " + sampleItemTable,
                            String.class, Integer.valueOf(memberId)));
            assertTrue("member " + memberId + "'s rejection is in the audit trail",
                    changes.contains("<rejected>false</rejected>"));
        }
        assertTrue("no open acceptance rows remain for the rejected pool order",
                service.evaluateOrder("1005").isEmpty());
    }

    @Test
    public void rejectPool_recordsAPendingNceForEachMemberUnderItsLabNumber() {
        resampleService.rejectPool(VECTOR_POOL_ID, "container arrived leaking", 1);

        for (String memberId : POOL_MEMBERS) {
            List<NceSpecimen> specimens = nceSpecimenService.getSpecimenBySampleItemId(Integer.valueOf(memberId));
            assertEquals("member " + memberId + " is named by an NCE", 1, specimens.size());
            NcEvent nce = ncEventService.get(specimens.get(0).getNceId());
            assertEquals("SAR-VEC-POOL-001", nce.getLabOrderNumber());
            assertEquals("Pending", nce.getStatus());
        }
    }

    @Test
    public void rejectingAPoolMemberForAReasonNamesTheReasonOnEveryMembersNce() {
        when(displayListService.getList(DisplayListService.ListType.REJECTION_REASONS))
                .thenReturn(List.of(new IdValuePair("9501", "Specimen leaked")));

        resampleService.reject(POOL_MEMBERS.get(0), "9501", null, 1);

        for (String memberId : POOL_MEMBERS) {
            List<NceSpecimen> specimens = nceSpecimenService.getSpecimenBySampleItemId(Integer.valueOf(memberId));
            assertEquals("Specimen leaked", ncEventService.get(specimens.get(0).getNceId()).getDescription());
        }
    }

    @Test
    public void rejectPool_nullId_isClientError() {
        assertThrows(IllegalArgumentException.class, () -> resampleService.rejectPool(null, "x", 1));
    }

    @Test
    public void rejectPool_unknownOrEmptyPool_isClientError() {
        assertThrows(IllegalArgumentException.class, () -> resampleService.rejectPool(9_999_999, "x", 1));
    }

    /**
     * Rejecting any single member of a pool rejects the WHOLE pool — a fanned-out
     * member can't be rejected in isolation (its tests live on the pool), so the
     * single-item reject path detects pool membership and delegates to rejectPool.
     */
    @Test
    public void reject_onAPooledMember_delegatesAndRejectsTheWholePool() {
        resampleService.reject(POOL_MEMBERS.get(0), "one member flagged", 1);

        for (String memberId : POOL_MEMBERS) {
            assertTrue("member " + memberId + " rejected via pool delegation",
                    sampleItemService.get(memberId).isRejected());
        }
    }

    // ---- helpers
    // --------------------------------------------------------------------

    /**
     * Puts back the analysis statuses these tests set, which another class's
     * fixture can leave deleted, and reads the statuses afresh.
     */
    private void ensureAnalysisStatuses() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        for (String name : List.of("Not Tested", "Test Canceled", "Finalized", "Sample Rejected")) {
            jdbc.update(
                    "INSERT INTO clinlims.status_of_sample"
                            + " (id, name, status_type, is_active, display_key, description, code, lastupdated)"
                            + " SELECT nextval('clinlims.status_of_sample_seq'), ?, 'ANALYSIS', 'Y', ?, ?,"
                            + " (SELECT COALESCE(MAX(code), 0) + 1 FROM clinlims.status_of_sample), now()"
                            + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample"
                            + " WHERE name = ? AND status_type = 'ANALYSIS')",
                    name, "status." + name.replace(' ', '.'), name, name);
        }
        statusService.refreshCache();
    }

    /** An aliquot of the clinical tube and the analysis ids of its two tests. */
    private record AliquotTests(String id, String openTestId, String validatedTestId) {
    }

    /**
     * Gives the clinical tube a type and volume, takes an aliquot of it and orders
     * two tests on the aliquot, the second of them validated.
     */
    private AliquotTests aliquotOfTheClinicalTubeWithAnOpenAndAValidatedTest() {
        SampleItem tube = sampleItemService.get(CLINICAL_ITEM);
        tube.setQuantity(2.0);
        tube.setTypeOfSample(fixtures.createTypeOfSample());
        tube.setSysUserId("1");
        sampleItemService.update(tube);
        SampleItem aliquot = sampleManagementService.createQcAliquot(CLINICAL_ITEM, new BigDecimal("0.5"), "1");
        String open = orderableTest().getId();
        String validated = orderableTest().getId();
        sampleManagementService.addTestsToSamples(new AddTestsForm(List.of(aliquot.getId()), List.of(open, validated)),
                "1");
        String openTestId = null;
        String validatedTestId = null;
        for (Analysis analysis : analysisService.getAnalysesBySampleItem(aliquot)) {
            if (validated.equals(analysis.getTest().getId())) {
                analysis.setStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
                analysis.setSysUserId("1");
                analysisService.update(analysis);
                validatedTestId = analysis.getId();
            } else {
                openTestId = analysis.getId();
            }
        }
        assertNotNull("fixture sanity: the open test was ordered", openTestId);
        assertNotNull("fixture sanity: the validated test was ordered", validatedTestId);
        return new AliquotTests(aliquot.getId(), openTestId, validatedTestId);
    }

    private void assertStatus(String message, AnalysisStatus expected, String analysisId) {
        assertTrue(message, statusService.matches(analysisService.get(analysisId).getStatusId(), expected));
    }

    private org.openelisglobal.test.valueholder.Test orderableTest() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setName("AcceptanceIT " + suffix);
        test.setDescription("AcceptanceIT " + suffix);
        test.setIsActive("Y");
        test.setGuid(UUID.randomUUID().toString());
        test.setDomain("CLINICAL");
        test.setOrderable(true);
        test.setSysUserId("1");
        testService.insert(test);
        return test;
    }

    private List<Answer> answers(Answer... a) {
        List<Answer> list = new ArrayList<>();
        for (Answer answer : a) {
            list.add(answer);
        }
        return list;
    }

    private Answer answer(String itemKey, String answer, String note) {
        return new Answer(itemKey, itemKey, answer, note);
    }

    private Answer answer(String itemKey, String label, String answer, String note) {
        return new Answer(itemKey, label, answer, note);
    }
}
