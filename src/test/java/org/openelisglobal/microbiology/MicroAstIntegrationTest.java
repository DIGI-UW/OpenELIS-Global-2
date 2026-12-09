package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;
import java.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures.AlternativeBreakpointData;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures.ReferenceData;
import org.openelisglobal.microbiology.form.MicroWorklistPageForm;
import org.openelisglobal.microbiology.form.MicroWorklistQueryForm;
import org.openelisglobal.microbiology.service.MicroAstResponseService;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroBreakpointAdminService;
import org.openelisglobal.microbiology.service.MicroCaseService;
import org.openelisglobal.microbiology.service.MicroIsolateService;
import org.openelisglobal.microbiology.service.MicroWorklistService;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstAttemptType;
import org.openelisglobal.microbiology.valueholder.MicroAstInterpretation;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.sample.valueholder.Sample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroAstIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private MicroCaseService caseService;

    @Autowired
    private MicroIsolateService isolateService;

    @Autowired
    private MicroAstService astService;

    @Autowired
    private MicroAstResponseService astResponses;

    @Autowired
    private MicroBreakpointAdminService breakpointAdminService;

    @Autowired
    private MicroWorklistService worklistService;

    @Autowired
    private MicroAntibioticDAO antibiotics;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private org.openelisglobal.microbiology.dao.MicroCaseDAO cases;

    @Autowired
    private org.openelisglobal.sampleitem.service.SampleItemService sampleItems;

    private String sampleItemId;
    private String methodId;
    private ReferenceData referenceData;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        methodId = fixtures.createMethodId();
        sampleItemId = fixtures.createSampleWithSampleItem("OGC782M5").getId();
        referenceData = fixtures.createReferenceData(methodId);
        breakpointAdminService.activate(referenceData.standard().getId(), new Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
    }

    @Test
    public void astRunInterpretsAgainstItsSnapshottedBreakpointStandard() {
        AlternativeBreakpointData alternative = fixtures.createAlternativeBreakpoint(referenceData);
        breakpointAdminService.activate(alternative.standard().getId(), new Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        microCase = fixtures.prepareAstCase(microCase, fixtures.defaultUserId());
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);

        MicroAstRun defaultRun = astService.startRun(isolate.getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), fixtures.defaultUserId());
        MicroAstReading defaultReading = astService.recordReading(defaultRun.getId(),
                referenceData.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), fixtures.defaultUserId());

        MicroIsolate alternativeIsolate = isolateService.createIsolate(microCase.getId(), "ISO-2", "Gram negative rods",
                "Separate standard comparison", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(alternativeIsolate);
        MicroAstRun altRun = astService.startRun(alternativeIsolate.getId(), referenceData.panel().getId(),
                alternative.standard().getId(), fixtures.defaultUserId());
        MicroAstReading altReading = astService.recordReading(altRun.getId(), referenceData.antibiotic().getId(),
                MicroAstMethod.MIC, new BigDecimal("4"), fixtures.defaultUserId());

        assertEquals(alternative.standard().getId(), altRun.getBreakpointStandardId());
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE.name(), defaultReading.getInterpretation());
        assertEquals(MicroAstInterpretation.INTERMEDIATE.name(), altReading.getInterpretation());
    }

    @Test
    public void astRunStoresReadingsInterpretationOverrideAndReview() {
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        microCase = fixtures.prepareAstCase(microCase, fixtures.defaultUserId());
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);

        MicroAstRun run = astService.startRun(isolate.getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), fixtures.defaultUserId());
        MicroAstReading reading = astService.recordReading(run.getId(), referenceData.antibiotic().getId(),
                MicroAstMethod.MIC, new BigDecimal("4"), fixtures.defaultUserId());
        MicroAstReading overridden = astService.overrideReading(reading.getId(), MicroAstInterpretation.RESISTANT,
                "mixed growth confirmed on repeat", fixtures.defaultUserId());
        MicroAstRun reviewed = astService.reviewRun(run.getId(), fixtures.defaultUserId());

        assertNotNull(reading.getBreakpointRuleId());
        assertEquals(MicroAstInterpretation.SUSCEPTIBLE.name(), reading.getInterpretation());
        assertEquals(MicroAstInterpretation.RESISTANT.name(), overridden.getOverrideInterpretation());
        assertEquals(MicroAstRunStatus.REVIEWED.name(), reviewed.getStatus());
    }

    @Test
    public void repeatAttemptPersistsProvenanceAndExplicitReportableSelection() {
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        microCase = fixtures.prepareAstCase(microCase, fixtures.defaultUserId());
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);
        MicroAstRun original = astService.startRun(isolate.getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), fixtures.defaultUserId());
        astService.recordReading(original.getId(), referenceData.antibiotic().getId(), MicroAstMethod.MIC,
                new BigDecimal("4"), fixtures.defaultUserId());
        original = astService.reviewRun(original.getId(), fixtures.defaultUserId());

        MicroAstRun repeat = astService.startRepeatRun(original.getId(), MicroAstAttemptType.REPEAT,
                "Discordant result on repeat culture", MicroAstMethod.MIC, fixtures.defaultUserId());
        astService.recordReading(repeat.getId(), referenceData.antibiotic().getId(), MicroAstMethod.MIC,
                new BigDecimal("40"), fixtures.defaultUserId());
        repeat = astService.reviewRun(repeat.getId(), fixtures.defaultUserId());

        assertEquals(original.getId(), repeat.getSourceRunId());
        assertEquals(MicroAstAttemptType.REPEAT.name(), repeat.getAttemptType());
        assertEquals("Discordant result on repeat culture", repeat.getAttemptReason());
        assertEquals(MicroAstMethod.MIC.name(), repeat.getMethod());
        assertEquals(true, original.isReportable());
        assertEquals(false, repeat.isReportable());

        MicroAstRun selected = astService.selectReportableRun(repeat.getId(), fixtures.defaultUserId());
        assertEquals(true, selected.isReportable());
        assertEquals(true, astService.selectReportableRun(original.getId(), fixtures.defaultUserId()).isReportable());
        assertEquals(true, astService.selectReportableRun(repeat.getId(), fixtures.defaultUserId()).isReportable());
        assertEquals(2, astService.getRunsForIsolate(isolate.getId()).size());
    }

    @Test
    public void reviewedWorklistFiltersCountsAndPagesAtTheDatabaseBoundary() {
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        microCase = fixtures.prepareAstCase(microCase, fixtures.defaultUserId());
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);
        MicroAstRun run = astService.startRun(isolate.getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), fixtures.defaultUserId());
        astService.recordReading(run.getId(), referenceData.antibiotic().getId(), MicroAstMethod.MIC,
                new BigDecimal("4"), fixtures.defaultUserId());
        astService.reviewRun(run.getId(), fixtures.defaultUserId());

        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.grain = "ast";
        query.status = "reviewed";
        query.q = run.getId();
        query.pageSize = 1;

        MicroWorklistPageForm firstPage = worklistService.getWorklistPage(query);
        assertEquals(1, firstPage.total);
        assertEquals(run.getId(), firstPage.rows.get(0).astRunId);

        query.page = 2;
        MicroWorklistPageForm secondPage = worklistService.getWorklistPage(query);
        assertEquals(1, secondPage.total);
        assertEquals(0, secondPage.rows.size());
    }

    @Test
    public void theHighUrgencyFilterOfTheReviewedAstWorklistIncludesAStatOrdersCase() {
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        microCase = fixtures.prepareAstCase(microCase, fixtures.defaultUserId());
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);
        MicroAstRun run = astService.startRun(isolate.getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), fixtures.defaultUserId());
        astService.recordReading(run.getId(), referenceData.antibiotic().getId(), MicroAstMethod.MIC,
                new BigDecimal("4"), fixtures.defaultUserId());
        astService.reviewRun(run.getId(), fixtures.defaultUserId());
        entityManager.find(Sample.class, microCase.getSampleId()).setPriority(OrderPriority.STAT);
        entityManager.flush();
        entityManager.clear();
        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.grain = "ast";
        query.status = "reviewed";
        query.urgency = "HIGH";
        query.q = run.getId();

        MicroWorklistPageForm page = worklistService.getWorklistPage(query);

        assertEquals(1, page.total);
        assertEquals("STAT", page.rows.get(0).priority);
    }

    @Test
    public void aStatCaseRanksAboveARoutineCaseWaitingForAstReview() {
        String actor = fixtures.defaultUserId();
        MicroCase review = fixtures.prepareAstCase(caseService.createOrGetCase(sampleItemId, methodId, actor), actor);
        astService.startRun(identified(review, "ISO-1").getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), actor);
        var statItem = fixtures.createSampleWithSampleItem("OGC1528S");
        MicroCase stat = caseService.createOrGetCase(statItem.getId(), methodId, actor);
        entityManager.find(Sample.class, statItem.getSample().getId()).setPriority(OrderPriority.STAT);
        entityManager.flush();
        entityManager.clear();
        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.pageSize = 100;

        List<String> order = worklistService.getWorklistPage(query).rows.stream().map(row -> row.caseId)
                .filter(id -> id.equals(review.getId()) || id.equals(stat.getId())).toList();

        assertEquals(List.of(stat.getId(), review.getId()), order);
    }

    @Test
    public void allAstStatusesKeepReviewedRunsAndAddFinalReleasedCasesInThePeriod() {
        String actor = fixtures.defaultUserId();
        MicroCase open = fixtures.prepareAstCase(caseService.createOrGetCase(sampleItemId, methodId, actor), actor);
        collectedOn(sampleItemId);
        MicroAstRun inProgress = astService.startRun(identified(open, "ISO-1").getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), actor);
        MicroAstRun reviewed = reviewedRun(identified(open, "ISO-2"));

        String releasedSampleItemId = fixtures.createSampleWithSampleItem("OGC1526").getId();
        collectedOn(releasedSampleItemId);
        MicroCase released = caseService.createOrGetCase(releasedSampleItemId, methodId, actor);
        released.setLabUnitId(open.getLabUnitId());
        released = fixtures.prepareAstCase(released, actor);
        MicroAstRun releasedRun = reviewedRun(identified(released, "ISO-1"));
        released.setFinalReleaseState("FINAL_RELEASED");
        released.setClosedAt(new java.sql.Timestamp(System.currentTimeMillis()));
        cases.update(released);

        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.grain = "ast";
        query.status = "all";
        query.from = "2026-03-09";
        query.to = "2026-03-11";
        query.permittedLabUnitIds = java.util.Set.of(open.getLabUnitId());
        MicroWorklistPageForm page = worklistService.getWorklistPage(query);
        assertEquals(3, page.total);
        assertEquals(java.util.Set.of(inProgress.getId(), reviewed.getId(), releasedRun.getId()),
                page.rows.stream().map(row -> row.astRunId).collect(java.util.stream.Collectors.toSet()));

        query.status = "";
        page = worklistService.getWorklistPage(query);
        assertEquals(1, page.total);
        assertEquals(inProgress.getId(), page.rows.get(0).astRunId);
    }

    @Test
    public void activeAstStatusesIgnoreThePeriodWhileReviewedAndAllKeepIt() {
        String actor = fixtures.defaultUserId();
        MicroCase open = fixtures.prepareAstCase(caseService.createOrGetCase(sampleItemId, methodId, actor), actor);
        collectedOn(sampleItemId);
        MicroAstRun inProgress = astService.startRun(identified(open, "ISO-1").getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), actor);
        reviewedRun(identified(open, "ISO-2"));

        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.grain = "ast";
        query.from = "2026-03-11";
        query.to = "2026-03-31";
        query.permittedLabUnitIds = java.util.Set.of(open.getLabUnitId());
        for (String status : List.of("", "in-progress")) {
            query.status = status;
            MicroWorklistPageForm page = worklistService.getWorklistPage(query);
            assertEquals(status, List.of(inProgress.getId()), page.rows.stream().map(row -> row.astRunId).toList());
            assertEquals(status, 1, page.summary.astInQueue);
            assertEquals(status, 1, page.summary.astInProgress);
        }
        for (String status : List.of("reviewed", "all")) {
            query.status = status;
            MicroWorklistPageForm page = worklistService.getWorklistPage(query);
            assertEquals(status, 0, page.total);
            assertTrue(status, page.rows.isEmpty());
        }
    }

    @Test
    public void allAstStatusesKeepFinalReleasedCasesWhenOnlyOneBoundIsSet() {
        String actor = fixtures.defaultUserId();
        MicroCase open = fixtures.prepareAstCase(caseService.createOrGetCase(sampleItemId, methodId, actor), actor);
        MicroCase released = periodAstCase("OGC1526A", open.getLabUnitId(), actor);
        MicroAstRun releasedRun = reviewedRun(identified(released, "ISO-1"));
        released.setFinalReleaseState("FINAL_RELEASED");
        released.setClosedAt(new java.sql.Timestamp(System.currentTimeMillis()));
        cases.update(released);

        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.grain = "ast";
        query.from = "2026-03-09";
        query.permittedLabUnitIds = java.util.Set.of(open.getLabUnitId());
        for (String status : List.of("reviewed", "all")) {
            query.status = status;
            assertEquals(status, List.of(releasedRun.getId()),
                    worklistService.getWorklistPage(query).rows.stream().map(row -> row.astRunId).toList());
        }
    }

    @Test
    public void allAstStatusesKeepReviewedRunsOfRejectedCases() {
        String actor = fixtures.defaultUserId();
        MicroCase open = fixtures.prepareAstCase(caseService.createOrGetCase(sampleItemId, methodId, actor), actor);
        MicroCase rejected = periodAstCase("OGC1526B", open.getLabUnitId(), actor);
        MicroAstRun rejectedRun = reviewedRun(identified(rejected, "ISO-1"));
        rejected.setStage("REJECTED");
        rejected.setClosedAt(new java.sql.Timestamp(System.currentTimeMillis()));
        cases.update(rejected);

        MicroWorklistQueryForm query = new MicroWorklistQueryForm();
        query.grain = "ast";
        query.from = "2026-03-09";
        query.to = "2026-03-11";
        query.permittedLabUnitIds = java.util.Set.of(open.getLabUnitId());
        for (String status : List.of("reviewed", "all")) {
            query.status = status;
            assertEquals(status, List.of(rejectedRun.getId()),
                    worklistService.getWorklistPage(query).rows.stream().map(row -> row.astRunId).toList());
        }
    }

    private MicroCase periodAstCase(String accession, String labUnitId, String actor) {
        String id = fixtures.createSampleWithSampleItem(accession).getId();
        collectedOn(id);
        MicroCase microCase = caseService.createOrGetCase(id, methodId, actor);
        microCase.setLabUnitId(labUnitId);
        return fixtures.prepareAstCase(microCase, actor);
    }

    private void collectedOn(String id) {
        var item = sampleItems.get(id);
        item.setCollectionDate(java.sql.Timestamp.valueOf("2026-03-10 08:00:00"));
        sampleItems.update(item);
    }

    private MicroIsolate identified(MicroCase microCase, String label) {
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), label, "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);
        return isolate;
    }

    private MicroAstRun reviewedRun(MicroIsolate isolate) {
        MicroAstRun run = astService.startRun(isolate.getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), fixtures.defaultUserId());
        astService.recordReading(run.getId(), referenceData.antibiotic().getId(), MicroAstMethod.MIC,
                new BigDecimal("4"), fixtures.defaultUserId());
        return astService.reviewRun(run.getId(), fixtures.defaultUserId());
    }

    @Test
    public void runFormNamesTheAuthorityOfItsBreakpointStandard() {
        AlternativeBreakpointData eucast = fixtures.createAlternativeBreakpoint(referenceData);
        breakpointAdminService.activate(eucast.standard().getId(), new Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        MicroAstRun run = astService.startRun(identifiedIsolate().getId(), referenceData.panel().getId(),
                eucast.standard().getId(), fixtures.defaultUserId());

        assertEquals("EUCAST", astResponses.toRunForm(run).breakpointAuthority);
    }

    @Test
    public void aMicReadingWithNoBreakpointRuleIsStoredInMgPerL() {
        MicroAntibiotic unruled = new MicroAntibiotic();
        unruled.setDisplayName("Agent with no rule");
        unruled.setWhonetCode("N" + UUID.randomUUID().toString().substring(0, 7));
        antibiotics.insert(unruled);
        MicroAstRun run = astService.startRun(identifiedIsolate().getId(), referenceData.panel().getId(),
                referenceData.standard().getId(), "Agent with no rule", MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), List.of(referenceData.antibiotic().getId(), unruled.getId()), fixtures.defaultUserId());

        MicroAstReading reading = astService.recordReading(run.getId(), unruled.getId(), MicroAstMethod.MIC,
                new BigDecimal("4"), fixtures.defaultUserId());

        assertNull(reading.getBreakpointRuleId());
        assertEquals("mg/L", reading.getUnits());
    }

    private MicroIsolate identifiedIsolate() {
        MicroCase microCase = caseService.createOrGetCase(sampleItemId, methodId, fixtures.defaultUserId());
        microCase = fixtures.prepareAstCase(microCase, fixtures.defaultUserId());
        MicroIsolate isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                fixtures.defaultUserId());
        identify(isolate);
        return isolate;
    }

    private void identify(MicroIsolate isolate) {
        isolateService.updateIdentification(isolate.getId(), referenceData.organism().getId(),
                referenceData.organism().getDisplayName(), MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                MicroIsolateIdentificationStatus.CONFIRMED, "MALDI_TOF", new BigDecimal("99.5"),
                fixtures.defaultUserId());
    }
}
