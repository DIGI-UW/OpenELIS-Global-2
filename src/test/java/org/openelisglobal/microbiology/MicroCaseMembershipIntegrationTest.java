package org.openelisglobal.microbiology;

import static org.junit.Assert.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Timestamp;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroCaseDetailForm;
import org.openelisglobal.microbiology.service.MicroCaseMembershipService;
import org.openelisglobal.microbiology.service.MicroCaseService;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional ownership behavior on the shared application test context.
 * Registered-schema upgrade and rollback are independently exercised by
 * MicrobiologyV2CaseStructureLiquibaseRollbackTest without Hibernate DDL.
 */
@Transactional
public class MicroCaseMembershipIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private MicroCaseRequestDAO requests;
    @Autowired
    private MicroCaseSampleDAO members;
    @Autowired
    private MicroCaseSplitDAO splits;
    @Autowired
    private MicroCaseAnalysisDAO links;
    @Autowired
    private MicroCaseMembershipService membership;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private LocalizationService localizationService;
    @Autowired
    private MicroCaseService caseService;
    @Autowired
    private SampleItemService sampleItemService;
    @PersistenceContext
    private EntityManager em;
    private SampleItem sample;
    private SampleTypeRequest request;
    private MicroCase microCase;
    private org.openelisglobal.test.valueholder.Test test;
    private String actor;
    private String labUnitId;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        actor = fixtures.defaultUserId();
        labUnitId = fixtures.createLabUnit().getId();
        sample = fixtures.createSampleWithSampleItem("V2-MEMBERS");
        TypeOfSample type = fixtures.getOrCreateActiveSampleType();
        sample.setTypeOfSample(type);
        sampleItemService.update(sample);
        test = fixtures.createCatalogCultureTest(fixtures.createMethodId());
        request = new SampleTypeRequest();
        request.setSample(sample.getSample());
        request.setTypeOfSample(type);
        request.setRequestedTests(test.getId());
        request.setCreatedDate(new Timestamp(System.currentTimeMillis()));
        em.persist(request);
        em.flush();
        microCase = pendingCase();
    }

    private MicroCase pendingCase() {
        MicroCase c = new MicroCase();
        c.setSampleId(sample.getSample().getId());
        c.setSampleTypeId(sample.getTypeOfSample().getId());
        c.setLabUnitId(labUnitId);
        c.setCreatedBy(actor);
        cases.insert(c);
        return c;
    }

    @Test
    public void requestedOwnershipRoundTripsWithoutPhysicalMembershipOrAnalysis() {
        long samplesBefore = em.createQuery("select count(s) from SampleItem s", Long.class).getSingleResult();
        MicroCaseRequest owned = membership.ownRequest(microCase.getId(), request.getId(), test.getId(),
                MicroCaseRole.DIRECT, false, actor);
        em.clear();
        MicroCaseRequest stored = requests.get(owned.getId()).orElseThrow();
        assertNull(stored.getSampleItemId());
        assertNull(stored.getAnalysisId());
        assertNull(cases.get(microCase.getId()).orElseThrow().getSampleItemId());
        assertEquals(Long.valueOf(samplesBefore),
                em.createQuery("select count(s) from SampleItem s", Long.class).getSingleResult());
        assertTrue(membership.getCaseSamples(microCase.getId()).isEmpty());
        assertEquals(1, membership.getCaseRequests(microCase.getId()).size());
    }

    @Test
    public void membershipActivityNotesNameTheTestAndSpecimenAndKeepIdsInStructuredData() throws Exception {
        Localization name = new Localization();
        name.setDescription("Urine culture");
        name.setEnglish("Urine culture");
        name.setSysUserId(actor);
        localizationService.insert(name);
        test.setLocalizedTestName(name);
        em.flush();
        MicroCaseRequest owned = membership.ownRequest(microCase.getId(), request.getId(), test.getId(),
                MicroCaseRole.DIRECT, false, actor);
        Analysis analysis = fixtures.createAnalysis(sample, test);
        membership.fulfillRequest(owned.getId(), sample.getId(), analysis.getId(), actor);
        em.flush();

        String testName = "Urine culture";
        String specimen = sample.getSample().getAccessionNumber() + "-1";
        java.util.Map<String, MicroCaseActivity> byType = activities.getByCaseId(microCase.getId()).stream()
                .collect(java.util.stream.Collectors.toMap(MicroCaseActivity::getActivityType, a -> a));

        ObjectMapper json = new ObjectMapper();
        MicroCaseActivity requested = byType.get("REQUEST_OWNED");
        assertEquals(testName + " on " + sample.getTypeOfSample().getDescription(), requested.getNote());
        JsonNode requestedData = json.readTree(requested.getStructuredData());
        assertEquals(owned.getId(), requestedData.path("requestId").asText());
        assertEquals(test.getId(), requestedData.path("testId").asText());
        assertEquals(testName, requestedData.path("testName").asText());
        assertEquals(sample.getTypeOfSample().getDescription(), requestedData.path("specimen").asText());
        MicroCaseActivity joined = byType.get("SAMPLE_JOINED");
        assertEquals(specimen, joined.getNote());
        assertEquals(sample.getId(), json.readTree(joined.getStructuredData()).path("sampleItemId").asText());
        MicroCaseActivity fulfilled = byType.get("REQUEST_FULFILLED");
        assertEquals(testName + " on " + specimen, fulfilled.getNote());
        JsonNode fulfilledData = json.readTree(fulfilled.getStructuredData());
        assertEquals(owned.getId(), fulfilledData.path("requestId").asText());
        assertEquals(sample.getId(), fulfilledData.path("sampleItemId").asText());
        assertEquals(analysis.getId(), fulfilledData.path("analysisId").asText());
        assertEquals(testName, fulfilledData.path("testName").asText());
        assertEquals(specimen, fulfilledData.path("specimen").asText());
    }

    @Test
    public void collectionRetriesKeepOneMemberAndOneAnalysisOwner() {
        MicroCaseRequest owned = membership.ownRequest(microCase.getId(), request.getId(), test.getId(),
                MicroCaseRole.DIRECT, false, actor);
        Analysis analysis = fixtures.createAnalysis(sample, test);
        membership.fulfillRequest(owned.getId(), sample.getId(), analysis.getId(), actor);
        membership.fulfillRequest(owned.getId(), sample.getId(), analysis.getId(), actor);
        em.clear();
        assertEquals(1, members.getByCaseId(microCase.getId()).size());
        assertEquals(1, links.getByCaseId(microCase.getId()).size());
        assertEquals(MicroCaseRole.DIRECT, links.getByCaseId(microCase.getId()).getFirst().getCaseRole());
        assertNull(sampleItemService.get(sample.getId()).getCollectionDate());
    }

    @Test
    public void cancelledOwnershipRemainsHistoryAndReorderingUsesNewAnalysis() {
        MicroCaseRequest first = membership.ownRequest(microCase.getId(), request.getId(), test.getId(),
                MicroCaseRole.DIRECT, false, actor);
        Analysis oldAnalysis = fixtures.createAnalysis(sample, test);
        membership.fulfillRequest(first.getId(), sample.getId(), oldAnalysis.getId(), actor);
        membership.cancelRequest(first.getId(), "Order changed", actor);
        MicroCaseRequest second = membership.ownRequest(microCase.getId(), request.getId(), test.getId(),
                MicroCaseRole.DIRECT, false, actor);
        assertNotEquals(first.getId(), second.getId());
        Analysis newAnalysis = fixtures.createAnalysis(sample, test);
        membership.fulfillRequest(second.getId(), sample.getId(), newAnalysis.getId(), actor);
        em.clear();
        assertEquals(2, requests.getByCaseId(microCase.getId()).size());
        assertEquals(1, links.getByCaseId(microCase.getId()).size());
        assertNull(links.getActiveByAnalysisId(oldAnalysis.getId()));
        assertEquals(newAnalysis.getId(), links.getByCaseId(microCase.getId()).getFirst().getAnalysisId());
        assertEquals("Order changed", requests.get(first.getId()).orElseThrow().getCancellationReason());
        assertNotNull(em.find(Analysis.class, oldAnalysis.getId()));
    }

    @Test
    public void relatedCasesRemainSeparateInSameLabUnitAndThroughSplitLineage() {
        MicroCase other = pendingCase();
        membership.addSample(microCase.getId(), sample.getId(), actor);
        MicroCaseSample moved = membership.addSample(other.getId(), sample.getId(), actor);
        assertEquals(List.of(other.getId()), membership.getRelatedCaseIds(microCase.getId()));
        moved.setSplitOutAt(new Timestamp(System.currentTimeMillis()));
        moved.setSplitOutBy(actor);
        moved.setSplitReason("Separate work");
        members.update(moved);
        assertTrue(membership.getRelatedCaseIds(microCase.getId()).isEmpty());
        MicroCaseSplit split = new MicroCaseSplit();
        split.setSourceCaseId(microCase.getId());
        split.setResultCaseId(other.getId());
        split.setSampleItemId(sample.getId());
        split.setOccurredAt(new Timestamp(System.currentTimeMillis()));
        split.setPerformedBy(actor);
        split.setReason("Separate work");
        splits.insert(split);
        em.clear();
        assertEquals(List.of(other.getId()), membership.getRelatedCaseIds(microCase.getId()));
        assertEquals(List.of(microCase.getId()), membership.getRelatedCaseIds(other.getId()));
        assertEquals(cases.get(microCase.getId()).orElseThrow().getLabUnitId(),
                cases.get(other.getId()).orElseThrow().getLabUnitId());
    }

    @Test
    public void sharedOrderAloneDoesNotMakeCasesRelated() {
        MicroCase other = pendingCase();
        assertTrue(membership.getRelatedCaseIds(microCase.getId()).isEmpty());
        assertNotEquals(other.getId(), microCase.getId());
    }

    @Test
    public void retainedCaseDetailStillCompilesFromStoredSpecimenAnchor() {
        MicroCase old = caseService.createOrGetCase(sample.getId(), test.getMethod().getId(), actor);
        old.setSampleId(null);
        old.setSampleTypeId(null);
        old.setLabUnitId(null);
        old.setProgramId(null);
        old.setStatus(null);
        cases.update(old);
        em.clear();
        MicroCaseDetailForm detail = caseService.getCaseDetail(old.getId());
        assertEquals(old.getId(), detail.id);
        assertEquals(sample.getId(), detail.sampleItemId);
        assertEquals(sample.getSample().getAccessionNumber(), detail.accessionNumber);
        assertFalse(detail.activities.isEmpty());
        assertNull(cases.get(old.getId()).orElseThrow().getLabUnitId());
    }
}
