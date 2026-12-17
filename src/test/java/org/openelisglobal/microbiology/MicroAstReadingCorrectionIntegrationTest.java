package org.openelisglobal.microbiology;

import static org.junit.Assert.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.microbiology.dao.MicroAstPanelDAO;
import org.openelisglobal.microbiology.dao.MicroAstReadingDAO;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroAstWorkspaceForm;
import org.openelisglobal.microbiology.service.MicroAstConflictException;
import org.openelisglobal.microbiology.service.MicroAstPanelAssignmentService;
import org.openelisglobal.microbiology.service.MicroAstReportChoiceService;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroAstWorkspaceService;
import org.openelisglobal.microbiology.service.MicroBreakpointAdminService;
import org.openelisglobal.microbiology.service.MicroWhonetReadinessService;
import org.openelisglobal.microbiology.valueholder.MicroAstInterpretation;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroAstReadingCorrectionIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private MicroBreakpointAdminService breakpointAdminService;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private MicroIsolateDAO isolates;
    @Autowired
    private MicroAstPanelDAO panels;
    @Autowired
    private MicroAstPanelAssignmentService assignments;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private MicroAstReadingDAO readings;
    @Autowired
    private MicroAstReportChoiceService choices;
    @Autowired
    private MicroAstWorkspaceService workspace;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private MicroWhonetReadinessService whonetReadiness;
    @PersistenceContext
    private EntityManager em;

    private MicrobiologyTestFixtures.ReferenceData reference;
    private MicroCase microCase;
    private String actor, isolate, drug;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        actor = fixtures.createScenarioActor();
        var source = fixtures.createSampleWithSampleItem("M7");
        source.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        microCase = new MicroCase();
        microCase.setSampleId(source.getSample().getId());
        microCase.setSampleItemId(source.getId());
        microCase.setLabUnitId(fixtures.createLabUnit().getId());
        microCase.setCreatedBy(actor);
        cases.insert(microCase);
        reference = fixtures.createReferenceData(fixtures.createMethodId());
        reference.panel().setPublishedAt(new Timestamp(System.currentTimeMillis()));
        reference.panel().setPublishedBy(actor);
        panels.update(reference.panel());
        breakpointAdminService.activate(reference.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var row = new MicroIsolate();
        row.setCaseId(microCase.getId());
        row.setIsolateLabel("ISO-1");
        row.setCreatedBy(actor);
        row.setOrganismId(reference.organism().getId());
        row.setIdentificationStatus("CONFIRMED");
        isolates.insert(row);
        assignments.assignDefault(row, actor);
        isolate = row.getId();
        drug = reference.antibiotic().getId();
        em.flush();
    }

    private MicroAstRun start() {
        return ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), actor);
    }

    private static List<String> ids(List<MicroAstReading> list) {
        return list.stream().map(MicroAstReading::getId).toList();
    }

    @Test
    public void aReadingEnteredInErrorReachesNoLiveReaderButKeepsItsPlaceInTheSequence() {
        var run = start();
        var replaced = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        var mistyped = readings.get(ast.recordReading(run.getId(), drug, new BigDecimal("44"), actor).getId())
                .orElseThrow();
        mistyped.setEnteredInErrorAt(new Timestamp(System.currentTimeMillis()));
        mistyped.setEnteredInErrorBy(actor);
        mistyped.setEnteredInErrorReason("Typed 44 instead of 4");
        readings.update(mistyped);
        em.flush();
        em.clear();

        assertEquals(List.of(), ids(ast.getReadingsForRun(run.getId())));
        assertEquals(List.of(), ids(ast.latestReadings(run.getId())));
        assertEquals(List.of(), ids(choices.latest(run.getId())));
        assertEquals(List.of(replaced.getId(), mistyped.getId()), ids(readings.getAllByRunId(run.getId())));

        var next = ast.recordReading(run.getId(), drug, new BigDecimal("8"), actor);
        assertTrue(next.getEntrySequence() > mistyped.getEntrySequence());
        ast.reviewRun(run.getId(), actor);
        em.flush();
        em.clear();
        assertEquals(List.of(next.getId()), ids(choices.getSelectedReadings(isolate)));
    }

    private void mark(MicroAstReading reading, String reason) {
        mark(isolate, reading, reason);
    }

    private void mark(String isolateId, MicroAstReading reading, String reason) {
        var action = new MicroAstWorkspaceForm.Action();
        action.isolateId = isolateId;
        action.runId = reading.getAstRunId();
        action.readingId = reading.getId();
        action.action = "entered-in-error";
        action.reason = reason;
        workspace.act(microCase.getId(), action, actor, false);
    }

    private String conflict(Runnable call) {
        return assertThrows(MicroAstConflictException.class, call::run).getMessage();
    }

    @Test
    public void markingTheOnlyReadingBlocksReviewUntilItIsEnteredAgainAndRecordsTheCorrection() throws Exception {
        var run = start();
        var mistyped = ast.recordReading(run.getId(), drug, new BigDecimal("44"), actor);
        mark(mistyped, "Typed 44 instead of 4");
        em.flush();
        em.clear();
        var stored = readings.get(mistyped.getId()).orElseThrow();
        assertNotNull(stored.getEnteredInErrorAt());
        assertEquals(actor, stored.getEnteredInErrorBy());
        assertEquals("Typed 44 instead of 4", stored.getEnteredInErrorReason());
        assertEquals("AST_ORDERED_RESULTS_INCOMPLETE", conflict(() -> ast.reviewRun(run.getId(), actor)));

        var activity = activities.getByCaseId(microCase.getId()).stream()
                .filter(a -> "AST_READING_ENTERED_IN_ERROR".equals(a.getActivityType())).findFirst().orElseThrow();
        assertEquals("Isolate ISO-1, " + reference.antibiotic().getDisplayName() + " 44 " + stored.getUnits()
                + " marked as entered in error: Typed 44 instead of 4", activity.getNote());
        var data = new com.fasterxml.jackson.databind.ObjectMapper().readTree(activity.getStructuredData());
        assertEquals(mistyped.getId(), data.get("readingId").asText());
        assertEquals(run.getId(), data.get("astRunId").asText());
        assertEquals(drug, data.get("antibioticId").asText());

        var corrected = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        ast.reviewRun(run.getId(), actor);
        em.flush();
        em.clear();
        assertEquals(List.of(corrected.getId()), ids(choices.getSelectedReadings(isolate)));
    }

    @Test
    public void theCorrectionNoteNamesTheIsolateWhenTwoIsolatesTestTheSameAgent() throws Exception {
        var second = new MicroIsolate();
        second.setCaseId(microCase.getId());
        second.setIsolateLabel("ISO-2");
        second.setCreatedBy(actor);
        second.setOrganismId(reference.organism().getId());
        second.setIdentificationStatus("CONFIRMED");
        isolates.insert(second);
        assignments.assignDefault(second, actor);
        em.flush();
        var firstRun = start();
        ast.recordReading(firstRun.getId(), drug, new BigDecimal("4"), actor);
        var secondRun = ast.startRun(second.getId(), null, reference.standard().getId(), null,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), actor);
        var mistyped = ast.recordReading(secondRun.getId(), drug, new BigDecimal("44"), actor);

        mark(second.getId(), mistyped, "Typed 44 instead of 4");

        var activity = activities.getByCaseId(microCase.getId()).stream()
                .filter(a -> "AST_READING_ENTERED_IN_ERROR".equals(a.getActivityType())).findFirst().orElseThrow();
        assertEquals("Isolate ISO-2, " + reference.antibiotic().getDisplayName() + " 44 " + mistyped.getUnits()
                + " marked as entered in error: Typed 44 instead of 4", activity.getNote());
        var data = new com.fasterxml.jackson.databind.ObjectMapper().readTree(activity.getStructuredData());
        assertEquals(second.getId(), data.get("isolateId").asText());
    }

    @Test
    public void markingTheCurrentReadingNeverBringsTheReplacedOneBack() {
        var run = start();
        ast.recordReading(run.getId(), drug, new BigDecimal("64"), actor);
        var current = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);

        mark(current, "Wrong agent row");
        em.flush();
        em.clear();
        assertEquals(List.of(), ids(ast.latestReadings(run.getId())));
        assertEquals(List.of(), ids(choices.latest(run.getId())));
        assertTrue(whonetReadiness.getReadiness(microCase.getId()).blockers.contains("AST_RESULT_REQUIRED"));
        assertEquals("AST_ORDERED_RESULTS_INCOMPLETE", conflict(() -> ast.reviewRun(run.getId(), actor)));
        assertEquals(List.of(), ids(choices.getSelectedReadings(isolate)));
    }

    @Test
    public void aReadingVoidedByANewerMarkCannotBeOverriddenOrReverted() {
        var run = start();
        var voided = ast.recordReading(run.getId(), drug, new BigDecimal("64"), actor);
        ast.overrideReading(voided.getId(), MicroAstInterpretation.SUSCEPTIBLE, "Expert review", actor);
        mark(ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor), "Wrong agent row");
        em.flush();
        em.clear();
        assertEquals("AST_READING_ENTERED_IN_ERROR", conflict(() -> ast.overrideReading(voided.getId(),
                MicroAstInterpretation.RESISTANT, "Override a voided reading", actor)));
        assertEquals("AST_READING_ENTERED_IN_ERROR",
                conflict(() -> ast.revertOverride(voided.getId(), "Revert a voided reading", actor)));
    }

    @Test
    public void markingAReplacedReadingLeavesTheCurrentOne() {
        var run = start();
        var replaced = ast.recordReading(run.getId(), drug, new BigDecimal("64"), actor);
        var current = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        mark(replaced, "Typed 64 instead of 4");
        em.flush();
        em.clear();
        assertNotNull(readings.get(replaced.getId()).orElseThrow().getEnteredInErrorAt());
        assertEquals(List.of(current.getId()), ids(ast.latestReadings(run.getId())));
    }

    @Test
    public void aValueTypedAfterMarkingBecomesCurrentAndTheReplacedOneStaysOut() {
        var run = start();
        var replaced = ast.recordReading(run.getId(), drug, new BigDecimal("64"), actor);
        mark(ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor), "Wrong agent row");
        var retyped = ast.recordReading(run.getId(), drug, new BigDecimal("8"), actor);
        em.flush();
        em.clear();
        assertEquals(List.of(retyped.getId()), ids(ast.latestReadings(run.getId())));
        assertFalse(ids(ast.getReadingsForRun(run.getId())).contains(replaced.getId()));
        ast.reviewRun(run.getId(), actor);
        em.flush();
        em.clear();
        assertEquals(List.of(retyped.getId()), ids(choices.getSelectedReadings(isolate)));
    }

    @Test
    public void markingAMiddleReadingLeavesTheNewerOneCurrent() {
        var run = start();
        ast.recordReading(run.getId(), drug, new BigDecimal("64"), actor);
        var middle = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        var newest = ast.recordReading(run.getId(), drug, new BigDecimal("2"), actor);
        mark(middle, "Typed 4 instead of 2");
        em.flush();
        em.clear();
        assertEquals(List.of(newest.getId()), ids(ast.latestReadings(run.getId())));
    }

    @Test
    public void aReadingOnAReviewedRunCannotBeMarked() {
        var run = start();
        var reading = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        ast.reviewRun(run.getId(), actor);
        assertEquals("AST_RUN_ALREADY_REVIEWED", conflict(() -> mark(reading, "Too late")));
    }

    @Test
    public void markingNeedsAReasonAManualReadingAndOnlyHappensOnce() {
        var run = start();
        var reading = ast.recordReading(run.getId(), drug, new BigDecimal("44"), actor);
        assertEquals("AST_ATTEMPT_REASON_REQUIRED",
                assertThrows(IllegalArgumentException.class, () -> mark(reading, " ")).getMessage());
        var unitless = readings.get(reading.getId()).orElseThrow();
        unitless.setUnits(null);
        readings.update(unitless);
        mark(reading, "Typed 44 instead of 4");
        assertTrue(activities.getByCaseId(microCase.getId()).stream()
                .anyMatch(a -> ("Isolate ISO-1, " + reference.antibiotic().getDisplayName()
                        + " 44 marked as entered in error: Typed 44 instead of 4").equals(a.getNote())));
        assertEquals("AST_READING_ENTERED_IN_ERROR", conflict(() -> mark(reading, "Again")));
        assertEquals("AST_READING_ENTERED_IN_ERROR", conflict(() -> ast.overrideReading(reading.getId(),
                MicroAstInterpretation.RESISTANT, "Override a void reading", actor)));

        var analyzer = readings.get(ast.recordReading(run.getId(), drug, new BigDecimal("8"), actor).getId())
                .orElseThrow();
        analyzer.setSource("ANALYZER_AUTO");
        readings.update(analyzer);
        em.flush();
        assertEquals("AST_READING_FROM_ANALYZER", conflict(() -> mark(analyzer, "Instrument value")));
    }

    @Test
    public void anUnreviewedAttemptWithReadingsCanBeDiscardedAndItsReadingsReachNoLiveReader() {
        var run = start();
        var reading = ast.recordReading(run.getId(), drug, new BigDecimal("44"), actor);
        var cancel = new MicroAstWorkspaceForm.Action();
        cancel.isolateId = isolate;
        cancel.runId = run.getId();
        cancel.action = "cancel";
        cancel.reason = "Wrong card read";
        workspace.act(microCase.getId(), cancel, actor, false);
        em.flush();
        em.clear();

        assertTrue(activities.getByCaseId(microCase.getId()).stream().anyMatch(
                a -> "AST_RUN_CANCELLED".equals(a.getActivityType()) && "Wrong card read".equals(a.getNote())));
        assertEquals("AST_RUN_NOT_REVIEWABLE", conflict(() -> ast.reviewRun(run.getId(), actor)));
        assertTrue(whonetReadiness.getReadiness(microCase.getId()).blockers.contains("AST_RESULT_REQUIRED"));
        var shown = workspace.get(microCase.getId(), actor).isolates.stream().flatMap(i -> i.runs().stream())
                .filter(r -> r.id.equals(run.getId())).findFirst().orElseThrow();
        assertEquals("CANCELLED", shown.status);
        assertEquals(List.of(reading.getId()), shown.readings.stream().map(r -> r.id).toList());
    }

    @Test
    public void theRunHistoryKeepsEveryReadingAndMarksTheOneEnteredInErrorWithReasonAndUser() {
        var run = start();
        var replaced = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        var mistyped = ast.recordReading(run.getId(), drug, new BigDecimal("44"), actor);
        mark(mistyped, "Typed 44 instead of 4");
        em.flush();
        em.clear();
        var shown = workspace.get(microCase.getId(), actor).isolates.stream().flatMap(i -> i.runs().stream())
                .filter(r -> r.id.equals(run.getId())).findFirst().orElseThrow();
        assertEquals(List.of(), shown.readings);
        assertEquals(List.of(replaced.getId(), mistyped.getId()), shown.history.stream().map(r -> r.id).toList());
        assertNull(shown.history.get(0).enteredInErrorAt);
        var history = shown.history.get(1);
        assertEquals("Typed 44 instead of 4", history.enteredInErrorReason);
        assertEquals(actor, history.enteredInErrorBy);
        assertNotNull(history.enteredInErrorByDisplay);
        assertNotNull(history.enteredInErrorAt);
    }

    @Test
    public void theRunHistoryTellsTheCurrentReadingFromReplacedVoidedAndMarkedOnes() {
        var run = start();
        ast.recordReading(run.getId(), drug, new BigDecimal("64"), actor);
        var current = ast.recordReading(run.getId(), drug, new BigDecimal("4"), actor);
        assertEquals(List.of("REPLACED", "CURRENT"), historyStatuses(run));

        mark(current, "Wrong agent row");
        assertEquals(List.of("VOIDED", "ENTERED_IN_ERROR"), historyStatuses(run));
    }

    private List<String> historyStatuses(MicroAstRun run) {
        em.flush();
        em.clear();
        return workspace.get(microCase.getId(), actor).isolates.stream().flatMap(i -> i.runs().stream())
                .filter(r -> r.id.equals(run.getId())).findFirst().orElseThrow().history.stream()
                .map(r -> r.historyStatus).toList();
    }
}
