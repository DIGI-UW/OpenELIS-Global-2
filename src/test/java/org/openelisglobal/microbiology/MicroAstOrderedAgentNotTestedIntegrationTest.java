package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.microbiology.dao.MicroAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstPanelAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstPanelDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunAntibioticDAO;
import org.openelisglobal.microbiology.dao.MicroAstRunDAO;
import org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroOrganismDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroAstWorkspaceForm;
import org.openelisglobal.microbiology.service.MicroAstConflictException;
import org.openelisglobal.microbiology.service.MicroAstPanelAssignmentService;
import org.openelisglobal.microbiology.service.MicroAstReportChoiceService;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroAstWorkspaceService;
import org.openelisglobal.microbiology.service.MicroBreakpointAdminService;
import org.openelisglobal.microbiology.service.MicroCaseReadinessService;
import org.openelisglobal.microbiology.service.MicroDstService;
import org.openelisglobal.microbiology.service.MicroPatientReportService;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstAttemptType;
import org.openelisglobal.microbiology.valueholder.MicroAstPanelAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroAstOrderedAgentNotTestedIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String NOT_REPORTED = "Reference laboratory did not report cycloserine";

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
    private MicroAstPanelAntibioticDAO panelDrugs;
    @Autowired
    private MicroAntibioticDAO antibiotics;
    @Autowired
    private MicroBreakpointRuleDAO rules;
    @Autowired
    private MicroAstPanelAssignmentService assignments;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private MicroAstRunDAO runs;
    @Autowired
    private MicroAstRunAntibioticDAO orderedAgents;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private MicroOrganismDAO organisms;
    @Autowired
    private MicroAstReportChoiceService choices;
    @Autowired
    private MicroPatientReportService reports;
    @Autowired
    private MicroDstService dst;
    @Autowired
    private MicroCaseReadinessService readiness;
    @Autowired
    private MicroAstWorkspaceService workspace;
    @PersistenceContext
    private EntityManager em;

    private MicrobiologyTestFixtures.ReferenceData reference;
    private String actor, caseId, isolate, first, second, cycloserine;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        actor = fixtures.createScenarioActor();
        var source = fixtures.createSampleWithSampleItem("NT");
        source.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        var microCase = new MicroCase();
        microCase.setSampleId(source.getSample().getId());
        microCase.setSampleItemId(source.getId());
        microCase.setLabUnitId(fixtures.createLabUnit().getId());
        microCase.setCreatedBy(actor);
        cases.insert(microCase);
        caseId = microCase.getId();
        reference = fixtures.createReferenceData(fixtures.createMethodId());
        reference.panel().setPublishedAt(new Timestamp(System.currentTimeMillis()));
        reference.panel().setPublishedBy(actor);
        panels.update(reference.panel());
        first = reference.antibiotic().getId();
        second = agent("Levofloxacin", 2);
        cycloserine = agent("Cycloserine", 3);
        breakpointAdminService.activate(reference.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var row = new MicroIsolate();
        row.setCaseId(microCase.getId());
        row.setIsolateLabel("ISO-1");
        row.setCreatedBy(actor);
        row.setOrganismId(reference.organism().getId());
        row.setIdentificationStatus("CONFIRMED");
        row.setSignificance("CLINICALLY_SIGNIFICANT");
        isolates.insert(row);
        assignments.assignDefault(row, actor);
        isolate = row.getId();
        em.flush();
    }

    private String agent(String name, int order) {
        var drug = new MicroAntibiotic();
        drug.setDisplayName(name);
        drug.setWhonetCode("N" + UUID.randomUUID().toString().substring(0, 7));
        antibiotics.insert(drug);
        var ordered = new MicroAstPanelAntibiotic();
        ordered.setPanelId(reference.panel().getId());
        ordered.setAntibioticId(drug.getId());
        ordered.setDisplayOrder(order);
        panelDrugs.insert(ordered);
        var rule = new MicroBreakpointRule();
        rule.setStandardId(reference.standard().getId());
        rule.setOrganismId(reference.organism().getId());
        rule.setAntibioticId(drug.getId());
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(new BigDecimal("8"));
        rule.setResistantValue(new BigDecimal("32"));
        rules.insert(rule);
        return drug.getId();
    }

    private MicroAstRun startWithReadingsForTheFirstTwoAgents(String adjustmentReason, List<String> ordered) {
        var run = ast.startRun(isolate, null, reference.standard().getId(), adjustmentReason,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), ordered, actor);
        ast.recordReading(run.getId(), first, new BigDecimal("4"), actor);
        ast.recordReading(run.getId(), second, new BigDecimal("4"), actor);
        return run;
    }

    private static String conflict(Runnable call) {
        return assertThrows(MicroAstConflictException.class, call::run).getMessage();
    }

    @Test
    public void aRunMissingOneOrderedAgentCannotBeValidated() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);

        assertEquals("AST_ORDERED_RESULTS_INCOMPLETE", conflict(() -> ast.reviewRun(run.getId(), actor)));
        assertEquals("IN_PROGRESS", runs.get(run.getId()).orElseThrow().getStatus());
    }

    @Test
    public void validatingWithoutTheAgentMeansCancellingTheRunAndStartingAnAdjustedPanel() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        assertEquals("AST_PANEL_ALREADY_ACTIVE",
                conflict(() -> ast.startRun(isolate, null, reference.standard().getId(), NOT_REPORTED,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(first, second), actor)));

        ast.cancelRun(run.getId(), NOT_REPORTED, actor);
        var adjusted = startWithReadingsForTheFirstTwoAgents(NOT_REPORTED, List.of(first, second));
        var validated = ast.reviewRun(adjusted.getId(), actor);

        assertEquals("REVIEWED", validated.getStatus());
        assertEquals("ADJUSTED", validated.getPanelProvenance());
        assertEquals(NOT_REPORTED, validated.getPanelAdjustmentReason());
    }

    @Test
    public void agentsSharingADisplayOrderFollowTheirNamesOnThePanelAndTheNewRun() {
        List<String> expected = new ArrayList<>(List.of(first, second, cycloserine));
        expected.addAll(tiedPanelAgentsInNameOrder());

        var run = ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), null, actor);

        assertEquals(expected, ast.getPanelAntibiotics(reference.panel().getId()).stream()
                .map(MicroAstPanelAntibiotic::getAntibioticId).toList());
        assertEquals(expected, orderedAgentIds(run));
    }

    @Test
    public void requestingTiedAgentsInNameOrderIsNotAPanelAdjustment() {
        List<String> requested = new ArrayList<>(List.of(first, second, cycloserine));
        requested.addAll(tiedPanelAgentsInNameOrder());

        var run = ast.startRun(isolate, null, reference.standard().getId(), "Same agents",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), requested, actor);

        assertEquals("ORGANISM_DEFAULT", run.getPanelProvenance());
    }

    @Test
    public void runAgentsSharingADisplayOrderFollowTheirNames() {
        var run = ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), null, actor);
        List<String> expected = new ArrayList<>(List.of(first, second, cycloserine));
        for (String antibioticId : tiedPanelAgentsInNameOrder()) {
            var row = new MicroAstRunAntibiotic();
            row.setId(descendingId(expected.size()));
            row.setAstRunId(run.getId());
            row.setAntibioticId(antibioticId);
            row.setDisplayOrder(4);
            orderedAgents.insert(row);
            expected.add(antibioticId);
        }

        assertEquals(expected, orderedAgentIds(run));
    }

    private List<String> orderedAgentIds(MicroAstRun run) {
        return ast.getOrderedAntibioticsForRun(run.getId()).stream().map(MicroAstRunAntibiotic::getAntibioticId)
                .toList();
    }

    private List<String> tiedPanelAgentsInNameOrder() {
        List<String> antibioticIds = new ArrayList<>();
        for (String name : List.of("Tied agent A", "Tied agent B", "Tied agent C")) {
            var drug = new MicroAntibiotic();
            drug.setDisplayName(name);
            antibiotics.insert(drug);
            var row = new MicroAstPanelAntibiotic();
            row.setId(descendingId(antibioticIds.size()));
            row.setPanelId(reference.panel().getId());
            row.setAntibioticId(drug.getId());
            row.setDisplayOrder(4);
            panelDrugs.insert(row);
            antibioticIds.add(drug.getId());
        }
        return antibioticIds;
    }

    private static String descendingId(int position) {
        return (9 - position) + UUID.randomUUID().toString().substring(1);
    }

    @Test
    public void anAgentMarkedNotTestedLetsTheRunBeValidatedWithoutAdjustingThePanel() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);

        ast.markNotTested(run.getId(), cycloserine, "NOT_REPORTED_BY_REFERENCE_LAB", null, actor);
        var validated = ast.reviewRun(run.getId(), actor);

        assertEquals("REVIEWED", validated.getStatus());
        assertEquals("ORGANISM_DEFAULT", validated.getPanelProvenance());
        var ordered = orderedAgents.getByRunIdAndAntibioticId(run.getId(), cycloserine).orElseThrow();
        assertEquals("NOT_REPORTED_BY_REFERENCE_LAB", ordered.getNotTestedReason());
        assertEquals(actor, ordered.getNotTestedBy());
        assertNotNull(ordered.getNotTestedAt());
        var logged = activities.getByCaseId(caseId).stream()
                .filter(a -> "AST_AGENT_NOT_TESTED".equals(a.getActivityType())).findFirst().orElseThrow();
        assertEquals(actor, logged.getPerformedBy());
        assertEquals("Isolate ISO-1, Cycloserine marked as not tested: Not reported by the reference laboratory",
                logged.getNote());
    }

    @Test
    public void notTestedNeedsAReasonFromTheFixedListAndOtherNeedsANote() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);

        assertEquals("AST_NOT_TESTED_REASON_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> ast.markNotTested(run.getId(), cycloserine, null, null, actor)).getMessage());
        assertEquals("AST_NOT_TESTED_REASON_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> ast.markNotTested(run.getId(), cycloserine, "LOST", null, actor)).getMessage());
        assertEquals("AST_NOT_TESTED_NOTE_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> ast.markNotTested(run.getId(), cycloserine, "OTHER", " ", actor)).getMessage());

        ast.markNotTested(run.getId(), cycloserine, "OTHER", "Drug out of stock", actor);
        var ordered = orderedAgents.getByRunIdAndAntibioticId(run.getId(), cycloserine).orElseThrow();
        assertEquals("OTHER", ordered.getNotTestedReason());
        assertEquals("Drug out of stock", ordered.getNotTestedNote());
    }

    @Test
    public void anAgentWithAReadingIsNotTestedOnlyAfterTheReadingIsMarkedEnteredInError() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        MicroAstReading reading = ast.latestReadings(run.getId()).stream()
                .filter(r -> second.equals(r.getAntibioticId())).findFirst().orElseThrow();

        assertEquals("AST_AGENT_HAS_READING",
                conflict(() -> ast.markNotTested(run.getId(), second, "NOT_PERFORMED", null, actor)));
        assertEquals("AST_ANTIBIOTIC_NOT_ORDERED", conflict(() -> ast.markNotTested(run.getId(),
                reference.antibiotic().getId() + "x", "NOT_PERFORMED", null, actor)));

        ast.markEnteredInError(reading.getId(), "Typed against the wrong drug", actor);
        ast.markNotTested(run.getId(), second, "NOT_PERFORMED", null, actor);

        assertEquals("NOT_PERFORMED",
                orderedAgents.getByRunIdAndAntibioticId(run.getId(), second).orElseThrow().getNotTestedReason());
    }

    @Test
    public void aReadingEnteredBeforeValidationReplacesNotTested() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        ast.markNotTested(run.getId(), cycloserine, "INSUFFICIENT_GROWTH", null, actor);

        ast.recordReading(run.getId(), cycloserine, new BigDecimal("16"), actor);

        var ordered = orderedAgents.getByRunIdAndAntibioticId(run.getId(), cycloserine).orElseThrow();
        assertNull(ordered.getNotTestedReason());
        assertNull(ordered.getNotTestedBy());
        assertTrue(activities.getByCaseId(caseId).stream()
                .anyMatch(a -> "AST_AGENT_NOT_TESTED_CLEARED".equals(a.getActivityType())));
        ast.reviewRun(run.getId(), actor);
        assertTrue(
                choices.getSelectedReadings(isolate).stream().anyMatch(r -> cycloserine.equals(r.getAntibioticId())));
    }

    @Test
    public void afterValidationNotTestedChangesOnlyThroughARepeat() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        ast.markNotTested(run.getId(), cycloserine, "CONTAMINATED", null, actor);
        ast.reviewRun(run.getId(), actor);

        assertEquals("AST_RUN_ALREADY_REVIEWED",
                conflict(() -> ast.recordReading(run.getId(), cycloserine, new BigDecimal("16"), actor)));
        assertEquals("AST_RUN_ALREADY_REVIEWED",
                conflict(() -> ast.markNotTested(run.getId(), first, "CONTAMINATED", null, actor)));

        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture grew",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(cycloserine), actor);
        assertNull(orderedAgents.getByRunIdAndAntibioticId(repeat.getId(), cycloserine).orElseThrow()
                .getNotTestedReason());
        ast.recordReading(repeat.getId(), cycloserine, new BigDecimal("16"), actor);
        ast.reviewRun(repeat.getId(), actor);

        assertTrue(choices.getSelectedReadings(isolate).stream()
                .anyMatch(r -> cycloserine.equals(r.getAntibioticId()) && repeat.getId().equals(r.getAstRunId())));
    }

    @Test
    public void usingARepeatForTheReportDropsTheEarlierResultForAnAgentTheRepeatMarkedNotTested() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        ast.recordReading(run.getId(), cycloserine, new BigDecimal("4"), actor);
        ast.reviewRun(run.getId(), actor);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture contaminated",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(first, second, cycloserine), actor);
        ast.recordReading(repeat.getId(), first, new BigDecimal("4"), actor);
        ast.recordReading(repeat.getId(), second, new BigDecimal("4"), actor);
        ast.markNotTested(repeat.getId(), cycloserine, "CONTAMINATED", null, actor);
        ast.reviewRun(repeat.getId(), actor);

        ast.selectReportableRun(repeat.getId(), actor);
        em.flush();
        em.clear();

        var reported = reports.preview(caseId).isolates.stream().filter(i -> isolate.equals(i.id())).findFirst()
                .orElseThrow();
        assertEquals(
                ast.latestReadings(repeat.getId()).stream().map(MicroAstReading::getId)
                        .collect(java.util.stream.Collectors.toSet()),
                reported.susceptibilities().stream().map(s -> s.readingId())
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals("CONTAMINATED", choices.getNotTested(isolate).get(cycloserine).getNotTestedReason());
        assertTrue(activities.getByCaseId(caseId).stream()
                .anyMatch(a -> "AST_REPORTABLE_SELECTED".equals(a.getActivityType())
                        && "Reportable AST attempt selected; not tested: Cycloserine".equals(a.getNote())));
    }

    @Test
    public void useForReportOnANotTestedAgentDropsOnlyItsEarlierResultAndClearsBothReleaseWarnings() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        ast.recordReading(run.getId(), cycloserine, new BigDecimal("4"), actor);
        ast.reviewRun(run.getId(), actor);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture contaminated",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(first, second, cycloserine), actor);
        ast.recordReading(repeat.getId(), first, new BigDecimal("4"), actor);
        ast.recordReading(repeat.getId(), second, new BigDecimal("4"), actor);
        ast.markNotTested(repeat.getId(), cycloserine, "CONTAMINATED", null, actor);
        ast.reviewRun(repeat.getId(), actor);
        for (var reading : ast.latestReadings(repeat.getId()))
            useForReport(repeat.getId(), reading.getAntibioticId(), reading.getId());
        var warned = readiness.getReadiness(caseId);
        assertEquals(1, warned.astNewerAttemptReadingIds.size());
        assertEquals(List.of("ISO-1 Cycloserine"), warned.astNewerAttemptAgents);

        useForReport(repeat.getId(), cycloserine, null);
        em.flush();
        em.clear();

        var ready = readiness.getReadiness(caseId);
        assertEquals(List.of(), ready.astNewerAttemptReadingIds);
        assertEquals(0, ready.astResultsNotSelected);
        assertEquals(Set.of(first, second),
                reports.preview(caseId).isolates.stream().filter(i -> isolate.equals(i.id())).findFirst().orElseThrow()
                        .susceptibilities().stream().map(s -> s.antibioticId()).collect(Collectors.toSet()));
        assertTrue(activities.getByCaseId(caseId).stream()
                .anyMatch(a -> "AST_REPORTABLE_SELECTED".equals(a.getActivityType())
                        && "Reportable AST attempt selected; not tested: Cycloserine; reason: Repeat is reliable"
                                .equals(a.getNote())));
        assertEquals("AST_REPORT_NOTHING_TO_DROP", conflict(() -> useForReport(repeat.getId(), cycloserine, null)));
    }

    private void useForReport(String runId, String antibioticId, String readingId) {
        var select = new MicroAstWorkspaceForm.Action();
        select.isolateId = isolate;
        select.action = "select";
        select.runId = runId;
        select.antibioticId = antibioticId;
        select.readingId = readingId;
        select.reason = "Repeat is reliable";
        workspace.act(caseId, select, actor, true);
    }

    @Test
    public void aNotTestedAgentIsLeftOffThePatientReportAndNeverCountsAsTested() {
        var run = startWithReadingsForTheFirstTwoAgents(null, null);
        ast.markNotTested(run.getId(), cycloserine, "NOT_REPORTED_BY_REFERENCE_LAB", null, actor);
        ast.reviewRun(run.getId(), actor);
        em.flush();
        em.clear();

        var reported = reports.preview(caseId).isolates.stream().filter(i -> isolate.equals(i.id())).findFirst()
                .orElseThrow();

        assertEquals(java.util.Set.of(first, second), reported.susceptibilities().stream().map(s -> s.antibioticId())
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(2, reported.tested());
    }

    @Test
    public void aNotTestedRifampicinShowsOnTheDstListWithItsReasonAndLeavesTheClassificationIncomplete() {
        var organism = organisms.get(reference.organism().getId()).orElseThrow();
        organism.setSusceptibilityProtocol("TB");
        organisms.update(organism);
        reference.panel().setSusceptibilityProtocol("TB");
        panels.update(reference.panel());
        role(first, "RIFAMPICIN");
        role(second, "ISONIAZID");
        var run = ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), null, actor);
        ast.markNotTested(run.getId(), first, "CONTAMINATED", null, actor);
        ast.recordReading(run.getId(), second, new BigDecimal("4"), actor);
        ast.recordReading(run.getId(), cycloserine, new BigDecimal("4"), actor);
        ast.reviewRun(run.getId(), actor);
        em.flush();
        em.clear();

        var evaluated = dst.evaluate(caseId);
        var rifampicin = evaluated.drugs.stream().filter(d -> first.equals(d.antibioticId())).findFirst().orElseThrow();

        assertEquals("INCOMPLETE", evaluated.classification);
        assertEquals("INDETERMINATE", rifampicin.interpretation());
        assertEquals("CONTAMINATED", rifampicin.notTestedReason());
        assertNull(evaluated.drugs.stream().filter(d -> second.equals(d.antibioticId())).findFirst().orElseThrow()
                .notTestedReason());
    }

    @Test
    public void aSignificantIsolateWhoseOnlyRunHasEveryAgentNotTestedHasNoAstResult() {
        var run = ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), null, actor);
        for (String agent : List.of(first, second, cycloserine))
            ast.markNotTested(run.getId(), agent, "NOT_PERFORMED", null, actor);

        assertEquals("REVIEWED", ast.reviewRun(run.getId(), actor).getStatus());

        var ready = readiness.getReadiness(caseId);
        assertFalse(ready.finalReleaseReady);
        assertTrue(ready.blockers.contains("AST_RESULTS_MISSING"));
        assertFalse(ready.blockers.contains("AST_REVIEW_REQUIRED"));
        assertEquals(List.of(isolate), ready.astMissingIsolates.stream().map(i -> i.id()).toList());
    }

    @Test
    public void whoMarkedAnAgentNotTestedCannotValidateTheRunWhenSelfValidationIsBlocked() {
        var configuration = ConfigurationProperties.getInstance();
        var property = ConfigurationProperties.Property.BLOCK_SELF_VALIDATION;
        String before = configuration.getPropertyValue(property);
        var validator = fixtures.createScenarioActor();
        var run = ast.startRun(isolate, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), null, actor);
        ast.recordReading(run.getId(), first, new BigDecimal("4"), actor);
        ast.recordReading(run.getId(), second, new BigDecimal("4"), actor);
        ast.markNotTested(run.getId(), cycloserine, "NOT_PERFORMED", null, validator);
        try {
            configuration.setPropertyValue(property, "true");
            assertThrows(org.springframework.security.access.AccessDeniedException.class,
                    () -> ast.reviewRun(run.getId(), validator));
        } finally {
            configuration.setPropertyValue(property, before);
        }
    }

    private void role(String antibioticId, String role) {
        var drug = antibiotics.get(antibioticId).orElseThrow();
        drug.setResistanceRole(role);
        antibiotics.update(drug);
    }
}
