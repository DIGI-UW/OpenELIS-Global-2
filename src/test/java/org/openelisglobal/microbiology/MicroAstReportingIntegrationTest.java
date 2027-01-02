package org.openelisglobal.microbiology;

import static org.junit.Assert.*;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;
import org.junit.*;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroAstRunForm;
import org.openelisglobal.microbiology.form.MicroAstWorkspaceForm;
import org.openelisglobal.microbiology.form.MicroBreakpointRuleAdminForm;
import org.openelisglobal.microbiology.form.MicroCaseReadinessForm;
import org.openelisglobal.microbiology.form.MicroDstForm;
import org.openelisglobal.microbiology.form.MicroReportReleaseRequestForm.AstNotPerformed;
import org.openelisglobal.microbiology.service.*;
import org.openelisglobal.microbiology.valueholder.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

@org.springframework.transaction.annotation.Transactional
public class MicroAstReportingIntegrationTest extends BaseWebContextSensitiveTest {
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
    private MicroAntibioticDAO antibiotics;
    @Autowired
    private MicroBreakpointImportService breakpointImport;
    @Autowired
    private MicroBreakpointStandardDAO standards;
    @Autowired
    private MicroOrganismDAO organisms;
    @Autowired
    private MicroCaseTimelineService timeline;
    @Autowired
    private MicroAstPanelAntibioticDAO panelDrugs;
    @Autowired
    private MicroBreakpointRuleDAO rules;
    @Autowired
    private MicroAstReadingDAO readings;
    @Autowired
    private MicroAstRunDAO runs;
    @Autowired
    private MicroAstRunAntibioticDAO runAntibiotics;
    @Autowired
    private MicroReportingRuleService reportingRules;
    @Autowired
    private org.openelisglobal.microbiology.dao.MicroReportingRuleDAO reportingRuleDAO;
    @Autowired
    private MicroAstResponseService astResponses;
    @Autowired
    private MicroInterpretationRuleService interpretationRules;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private org.openelisglobal.analyzer.service.AnalyzerService analyzers;
    @Autowired
    private MicroIsolateService isolateService;
    @Autowired
    private MicroAstPanelAssignmentService assignments;
    @Autowired
    private MicroAstReportChoiceService choices;
    @Autowired
    private MicroPatientReportService reports;
    @Autowired
    private MicroReportVersionService versions;
    @Autowired
    private MicroReportProjectionService projection;
    @Autowired
    private MicroOrderRoutingService routing;
    @Autowired
    private MicroCaseAnalysisDAO analysisLinks;
    @Autowired
    private MicroMolecularDstBindingDAO molecularBindings;
    @Autowired
    private MicroDstService dst;
    @Autowired
    private MicroCaseReadinessService readiness;
    @Autowired
    private MicroReportReleaseService releases;
    @Autowired
    private MicroCaseAmendmentService amendments;
    @Autowired
    private org.openelisglobal.organization.service.OrganizationService organizationService;
    @Autowired
    private org.openelisglobal.organization.service.OrganizationTypeService organizationTypes;
    @Autowired
    private org.openelisglobal.requester.service.SampleRequesterService sampleRequesters;
    @Autowired
    private MicroAstWorkspaceService workspace;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private org.openelisglobal.systemuser.service.SystemUserService users;
    @Autowired
    private org.openelisglobal.role.service.RoleService roles;
    @Autowired
    private org.openelisglobal.microbiology.service.MicrobiologyReferenceAdminService referenceAdmin;
    @PersistenceContext
    private EntityManager em;
    private MicroCase c;
    private MicrobiologyTestFixtures.ReferenceData reference;
    private String writer, validator, outsider, isolate, drugB;
    private String sampleTypeId;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        fixtures.ensureCultureAtmosphere();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        em.clear();
        var unit = fixtures.createLabUnit();
        writer = actor(unit.getId(), Constants.ROLE_RESULTS);
        validator = actor(unit.getId(), Constants.ROLE_VALIDATION);
        outsider = actor(fixtures.createLabUnit().getId(), Constants.ROLE_VALIDATION);
        var source = fixtures.createSampleWithSampleItem("M6");
        source.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        sampleTypeId = source.getTypeOfSample().getId();
        c = new MicroCase();
        c.setSampleId(source.getSample().getId());
        c.setSampleItemId(source.getId());
        c.setLabUnitId(unit.getId());
        c.setCreatedBy(writer);
        cases.insert(c);
        reference = fixtures.createReferenceData(fixtures.createMethodId());
        reference.panel().setPublishedAt(new Timestamp(System.currentTimeMillis()));
        reference.panel().setPublishedBy(writer);
        panels.update(reference.panel());
        var b = new MicroAntibiotic();
        b.setDisplayName("Second agent");
        b.setWhonetCode("B" + UUID.randomUUID().toString().substring(0, 7));
        antibiotics.insert(b);
        drugB = b.getId();
        var ordered = new MicroAstPanelAntibiotic();
        ordered.setPanelId(reference.panel().getId());
        ordered.setAntibioticId(drugB);
        ordered.setDisplayOrder(2);
        panelDrugs.insert(ordered);
        var rule = new MicroBreakpointRule();
        rule.setStandardId(reference.standard().getId());
        rule.setOrganismId(reference.organism().getId());
        rule.setAntibioticId(drugB);
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(new BigDecimal("8"));
        rule.setResistantValue(new BigDecimal("32"));
        rules.insert(rule);
        breakpointAdminService.activate(reference.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        isolate = isolate("ISO-1");
        em.flush();
    }

    @Test
    public void theReportSaysWhichIndicationEachInterpretationsBreakpointIsFor() {
        var rule = rules.getAll().stream().filter(r -> drugB.equals(r.getAntibioticId())).findFirst().orElseThrow();
        rule.setSiteOfInfection("Intravenous");
        rules.update(rule);
        var run = start(isolate);
        var entered = enter(run, "4");
        var overridden = rules.get(readings.get(entered.get(0).getId()).orElseThrow().getBreakpointRuleId())
                .orElseThrow();
        overridden.setSiteOfInfection("Intravenous");
        rules.update(overridden);
        ast.overrideReading(entered.get(0).getId(), MicroAstInterpretation.RESISTANT, "Local SOP", validator);
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();

        var report = reports.preview(c.getId());

        var byAgent = report.isolates.get(0).susceptibilities().stream().collect(java.util.stream.Collectors.toMap(
                org.openelisglobal.microbiology.form.MicroPatientReportForm.Susceptibility::antibioticId, s -> s));
        assertEquals("Intravenous", byAgent.get(drugB).breakpointSiteOfInfection());
        assertNull(byAgent.get(reference.antibiotic().getId()).breakpointSiteOfInfection());
        assertTrue(MicroPatientReportRows.of(report).stream()
                .anyMatch(row -> row.isGrid() && "Susceptible (Intravenous)".equals(row.getInterpretation())));
    }

    @Test
    public void issuedAstReportIncludesPendingAnchorOnceAndUsesCaseOwningUnitForAccess() {
        var source = em.find(org.openelisglobal.sampleitem.valueholder.SampleItem.class, c.getSampleItemId());
        var test = fixtures.createCatalogTest();
        for (int n = 0; n < 2; n++) {
            var analysis = fixtures.createAnalysis(source, test);
            var link = new MicroCaseAnalysis();
            link.setCaseId(c.getId());
            link.setAnalysisId(analysis.getId());
            link.setPlacement("INITIAL");
            link.setCaseRole(MicroCaseRole.CULTURE);
            link.setSelectedForReport(false);
            em.persist(link);
        }
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        versions.recordPreliminary(c.getId(), projection.releasePreliminary(c.getId(), writer), writer);
        em.flush();
        assertEquals(2, reports.issuedAnalysesForSample(c.getSampleId()).size());
        String reporter = actor(c.getLabUnitId(), Constants.ROLE_REPORTS);
        var harness = new PrintedReportHarness();
        var printed = harness.render(source.getSample(), reporter);
        assertEquals(1, printed.size());
        assertFalse(harness.complete());
        assertEquals(reports.preview(c.getId()).labUnitName, printed.get(0).getTestSection());
        assertTrue(printed.get(0).getMicrobiologyRows().stream()
                .anyMatch(r -> reference.antibiotic().getDisplayName().equals(r.getAgent())));
        assertTrue(new PrintedReportHarness().render(source.getSample(), outsider).isEmpty());
    }

    @Test
    public void aPreliminaryReportNamesTheValidatorWhoReleasedItAndWhen() {
        var released = releasePreliminary(validator);
        assertEquals(List.of(users.getUserById(validator).getNameForDisplay() + ", "
                + org.openelisglobal.reports.action.implementation.PatientCILNSPClinical_vreduit
                        .reportTime(released.getReleasedAt())),
                printedValidators());
    }

    @Test
    public void aPreliminaryReportReleasedByAResultsOnlyUserNamesNoOne() {
        releasePreliminary(writer);
        assertEquals(List.of(), printedValidators());
    }

    private MicroReportVersion releasePreliminary(String releaser) {
        var source = em.find(org.openelisglobal.sampleitem.valueholder.SampleItem.class, c.getSampleItemId());
        var link = new MicroCaseAnalysis();
        link.setCaseId(c.getId());
        link.setAnalysisId(fixtures.createAnalysis(source, fixtures.createCatalogTest()).getId());
        link.setPlacement("INITIAL");
        link.setCaseRole(MicroCaseRole.CULTURE);
        em.persist(link);
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        var released = versions.recordPreliminary(c.getId(), projection.releasePreliminary(c.getId(), releaser),
                releaser);
        em.flush();
        return released;
    }

    @SuppressWarnings("unchecked")
    private List<String> printedValidators() {
        var harness = new PrintedReportHarness();
        harness.render(
                em.find(org.openelisglobal.sampleitem.valueholder.SampleItem.class, c.getSampleItemId()).getSample(),
                actor(c.getLabUnitId(), Constants.ROLE_REPORTS));
        var orders = (Map<String, org.openelisglobal.reports.action.implementation.reportBeans.PatientReportOrder>) org.springframework.test.util.ReflectionTestUtils
                .getField(harness, "reportOrders");
        assertEquals(1, orders.size());
        return orders.values().iterator().next().getValidators();
    }

    private static class PrintedReportHarness
            extends org.openelisglobal.reports.action.implementation.PatientCILNSPClinical_vreduit {
        List<org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData> render(
                org.openelisglobal.sample.valueholder.Sample sample, String actor) {
            initializeReportItems();
            currentSample = sample;
            setSystemUserId(actor);
            sampleCompleteMap = new HashMap<>();
            sampleCompleteMap.put(convertToAlphaNumericDisplay(sample), true);
            analysisService = org.mockito.Mockito.mock(org.openelisglobal.analysis.service.AnalysisService.class);
            org.mockito.Mockito
                    .when(analysisService.getAnalysesBySampleIdAndStatusId(org.mockito.ArgumentMatchers.anyString(),
                            org.mockito.ArgumentMatchers.any()))
                    .thenReturn(List.of());
            createReportItems();
            return reportItems;
        }

        boolean complete() {
            return sampleCompleteMap.get(convertToAlphaNumericDisplay(currentSample));
        }

        @Override
        protected org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData buildClinicalPatientData(
                boolean parent) {
            sampleCompleteMap.put(convertToAlphaNumericDisplay(currentSample), false);
            return new org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData();
        }

        @Override
        protected void setCollectionTime(Set<org.openelisglobal.sampleitem.valueholder.SampleItem> samples,
                List<org.openelisglobal.reports.action.implementation.reportBeans.ClinicalPatientData> rows,
                boolean ignored) {
        }
    }

    @Autowired
    private MicrobiologyUatScenarioService scenarioService;

    @Test
    public void browserScenarioCreatesItsOwnCompleteClinicalContext() {
        var request = new org.openelisglobal.microbiology.form.MicrobiologyUatScenarioRequestForm();
        request.scenario = "AST_REPORTING";
        request.scenarioKey = "m6-integration-" + UUID.randomUUID();
        var adminRole = new org.openelisglobal.userrole.valueholder.UserRole();
        adminRole.setSystemUserId(writer);
        adminRole.setRoleId(roles.getRoleByName(Constants.ROLE_GLOBAL_ADMIN).getId());
        em.persist(adminRole);
        em.flush();
        var scenario = scenarioService.provision(request, writer);
        em.flush();
        em.clear();
        assertNotNull(scenario.isolateId);
        assertEquals(1, assignments.getAssignments(scenario.isolateId).size());
        assertEquals("GROWTH", reports.preview(scenario.caseId).cultures.get(0).outcome());
        assertTrue(em.find(org.openelisglobal.microbiology.valueholder.MicroAstPanel.class, scenario.astPanelId)
                .getPublishedAt() != null);
    }

    private String actor(String unit, String role) {
        var user = new org.openelisglobal.systemuser.valueholder.SystemUser();
        user.setLoginName("M6" + UUID.randomUUID().toString().substring(0, 12));
        user.setFirstName("M6" + UUID.randomUUID().toString().substring(0, 8));
        user.setLastName(role);
        user.setIsActive("Y");
        user.setIsEmployee("Y");
        user.setSysUserId("1");
        String id = users.insert(user);
        var assignment = new org.openelisglobal.userrole.valueholder.UserLabUnitRoles();
        assignment.setId(Integer.valueOf(id));
        var map = new org.openelisglobal.userrole.valueholder.LabUnitRoleMap();
        map.setLabUnit(unit);
        map.setRoles(Set.of(roles.getRoleByName(role).getId()));
        assignment.setLabUnitRoleMap(Set.of(map));
        em.persist(assignment);
        return id;
    }

    private String isolate(String label) {
        return isolate(c.getId(), label);
    }

    private String isolate(String caseId, String label) {
        var i = new MicroIsolate();
        i.setCaseId(caseId);
        i.setIsolateLabel(label);
        i.setCreatedBy(writer);
        i.setOrganismId(reference.organism().getId());
        i.setIdentificationStatus("CONFIRMED");
        isolates.insert(i);
        assignments.assignDefault(i, writer);
        return i.getId();
    }

    private MicroAstRun start(String id) {
        return ast.startRun(id, null, reference.standard().getId(), null, MicroAstTechnique.BROTH_MICRODILUTION,
                List.of(), writer);
    }

    private List<MicroAstReading> enter(MicroAstRun run, String value) {
        return List.of(ast.recordReading(run.getId(), reference.antibiotic().getId(), new BigDecimal(value), writer),
                ast.recordReading(run.getId(), drugB, new BigDecimal(value), writer));
    }

    private Map<String, String> selected(String id) {
        em.flush();
        em.clear();
        return choices.getSelectedReadings(id).stream()
                .collect(java.util.stream.Collectors.toMap(MicroAstReading::getAntibioticId, MicroAstReading::getId));
    }

    @Test
    public void choosingOneRepeatedDrugPreservesOtherDrugAndOtherIsolateAcrossReload() {
        var first = start(isolate);
        var original = enter(first, "4");
        ast.reviewRun(first.getId(), validator);
        var other = isolate("ISO-2");
        var otherRun = start(other);
        var otherReadings = enter(otherRun, "4");
        ast.reviewRun(otherRun.getId(), validator);
        var repeat = ast.startRepeatRun(first.getId(), MicroAstAttemptType.RETEST, "Confirm first agent",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        var repeated = enter(repeat, "64");
        ast.reviewRun(repeat.getId(), validator);
        assertEquals(original.get(0).getId(), selected(isolate).get(reference.antibiotic().getId()));
        choices.select(isolate, reference.antibiotic().getId(), repeated.get(0).getId(), "Confirmed resistance",
                validator);
        assertEquals(Map.of(reference.antibiotic().getId(), repeated.get(0).getId(), drugB, original.get(1).getId()),
                selected(isolate));
        assertEquals(Map.of(reference.antibiotic().getId(), otherReadings.get(0).getId(), drugB,
                otherReadings.get(1).getId()), selected(other));
        var report = reports.preview(c.getId());
        assertEquals(4, report.validatedResults);
        assertEquals(2, report.isolates.size());
        var row = report.isolates.stream().filter(i -> isolate.equals(i.id())).findFirst().orElseThrow();
        assertEquals(2, row.susceptibilities().size());
        assertEquals(Set.of(repeated.get(0).getId(), original.get(1).getId()),
                readings.getSelectedByRunIds(List.of(first.getId(), repeat.getId())).stream()
                        .map(MicroAstReading::getId).collect(java.util.stream.Collectors.toSet()));
        var byDrug = row.susceptibilities().stream()
                .collect(java.util.stream.Collectors.toMap(r -> r.antibioticId(), r -> r));
        assertEquals("RESISTANT", byDrug.get(reference.antibiotic().getId()).interpretation());
        assertEquals("SUSCEPTIBLE", byDrug.get(drugB).interpretation());
        assertEquals("2026", byDrug.get(drugB).version());
        assertEquals(new BigDecimal("4.0000"), readings.get(original.get(0).getId()).orElseThrow().getRawValue());
    }

    @Test
    public void validatingANonDefaultPanelSelectsEveryAgentAndKeepsExistingChoices() {
        var adjusted = ast.startRun(isolate, null, reference.standard().getId(), "Second-line drugs requested",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(drugB, reference.antibiotic().getId()),
                writer);
        assertEquals("ADJUSTED", adjusted.getPanelProvenance());
        var original = enter(adjusted, "4");
        ast.reviewRun(adjusted.getId(), validator);
        assertEquals(Map.of(reference.antibiotic().getId(), original.get(0).getId(), drugB, original.get(1).getId()),
                selected(isolate));
        var repeat = ast.startRepeatRun(adjusted.getId(), MicroAstAttemptType.RETEST, "Confirm",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        enter(repeat, "64");
        ast.reviewRun(repeat.getId(), validator);
        assertEquals(Map.of(reference.antibiotic().getId(), original.get(0).getId(), drugB, original.get(1).getId()),
                selected(isolate));
        assertEquals(2, reports.preview(c.getId()).isolates.get(0).susceptibilities().size());
    }

    @Test
    public void previewCountsEveryValidatedAgentNotOnlyTheSelectedOnes() {
        var run = start(isolate);
        var entered = enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        em.createQuery("delete from MicroAstReportChoice where isolateId = :isolate").setParameter("isolate", isolate)
                .executeUpdate();
        choices.select(isolate, reference.antibiotic().getId(), entered.get(0).getId(), "Only this agent", validator);
        em.flush();
        em.clear();
        var row = reports.preview(c.getId()).isolates.get(0);
        assertEquals(1, row.susceptibilities().size());
        assertEquals(2, row.tested());
    }

    @Test
    public void releaseWarningCountsTheValidatedAgentsThePreviewLeavesOut() {
        var run = start(isolate);
        var entered = enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        assertEquals(0, readiness.getReadiness(c.getId()).astResultsNotSelected);
        em.createQuery("delete from MicroAstReportChoice where isolateId = :isolate").setParameter("isolate", isolate)
                .executeUpdate();
        choices.select(isolate, reference.antibiotic().getId(), entered.get(0).getId(), "Only this agent", validator);
        em.flush();
        em.clear();
        var row = reports.preview(c.getId()).isolates.get(0);
        int notSelected = readiness.getReadiness(c.getId()).astResultsNotSelected;
        assertEquals(1, notSelected);
    }

    private MicroCaseReadinessForm significantReadiness(String isolateId) {
        var row = isolates.get(isolateId).orElseThrow();
        row.setSignificance("CLINICALLY_SIGNIFICANT");
        isolates.update(row);
        fixtures.prepareFinalCase(c, writer);
        em.flush();
        em.clear();
        return readiness.getReadiness(c.getId());
    }

    private static void assertHardAstBlock(MicroCaseReadinessForm state) {
        assertTrue(state.blockers.toString(), state.blockers.contains("AST_REVIEW_REQUIRED"));
        assertFalse(state.blockers.contains("AST_RESULTS_MISSING"));
        assertTrue(state.astMissingIsolates.isEmpty());
        assertFalse(state.releasableWithReason);
    }

    @Test
    public void aSignificantIsolateWithNoAstIsTheOnlyBlockerAndCanBeReleasedWithAReason() {
        var state = significantReadiness(isolate);
        assertEquals(List.of("AST_RESULTS_MISSING"), state.blockers);
        assertEquals(List.of(isolate), state.astMissingIsolates.stream().map(i -> i.id()).toList());
        assertEquals("ISO-1", state.astMissingIsolates.get(0).label());
        assertTrue(state.releasableWithReason);
        assertFalse(state.finalReleaseReady);
    }

    @Test
    public void anOpenRunOnASignificantIsolateStaysAHardBlock() {
        start(isolate);
        var state = significantReadiness(isolate);
        assertTrue(state.blockers.contains("AST_RUN_OPEN"));
        assertHardAstBlock(state);
    }

    @Test
    public void aFailedQcRunOnASignificantIsolateStaysAHardBlock() {
        var run = start(isolate);
        run.setStatus("QC_FAILED");
        runs.update(run);
        assertHardAstBlock(significantReadiness(isolate));
    }

    @Test
    public void anUnidentifiedSignificantIsolateStaysAHardBlock() {
        var row = isolates.get(isolate).orElseThrow();
        row.setIdentificationStatus("PENDING");
        isolates.update(row);
        var state = significantReadiness(isolate);
        assertTrue(state.blockers.contains("ISOLATE_IDENTIFICATION_REQUIRED"));
        assertHardAstBlock(state);
    }

    @Test
    public void validatedAgentsWithNoReportChoiceStayAHardBlock() {
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        em.createQuery("delete from MicroAstReportChoice where isolateId = :isolate").setParameter("isolate", isolate)
                .executeUpdate();
        assertHardAstBlock(significantReadiness(isolate));
    }

    @Test
    public void anIsolateTestedWithNoReportableResultIsReleasedWithoutSayingTheLaboratoryDidNotTest() {
        markEveryAgentNotTestedOnARepeat();
        significantReadiness(isolate);

        releases.releaseFinal(c.getId(), validator, List.of(), List.of(),
                reason(isolate, "NO_REPORTABLE_RESULT", null, null));

        assertEquals("FINAL_RELEASED", cases.get(c.getId()).orElseThrow().getFinalReleaseState());
        assertEquals(List.of("Susceptibility testing was performed but gave no reportable result."),
                reports.preview(c.getId()).notes.stream()
                        .filter(n -> "AST".equals(n.targetType()) && isolate.equals(n.targetId())).map(n -> n.text())
                        .toList());
    }

    @Test
    public void anIsolateNeverTestedCannotBeReleasedAsTestedWithNoReportableResult() {
        significantReadiness(isolate);

        assertEquals("MICROBIOLOGY_AST_NOT_PERFORMED_INVALID",
                assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator,
                        List.of(), List.of(), reason(isolate, "NO_REPORTABLE_RESULT", null, null))).getMessage());
        assertNotEquals("FINAL_RELEASED", cases.get(c.getId()).orElseThrow().getFinalReleaseState());
    }

    private void markEveryAgentNotTestedOnARepeat() {
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        var agents = List.of(reference.antibiotic().getId(), drugB);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture contaminated",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), agents, writer);
        for (String agent : agents)
            ast.markNotTested(repeat.getId(), agent, "CONTAMINATED", null, writer);
        ast.reviewRun(repeat.getId(), validator);
        for (String agent : agents)
            ast.selectNotTested(repeat.getId(), agent, "Repeat is reliable", validator);
    }

    @Test
    public void aSignificantIsolateWhoseRepeatMarksEveryAgentNotTestedIsReleasedWithAnAstNotPerformedReason() {
        markEveryAgentNotTestedOnARepeat();

        var state = significantReadiness(isolate);
        assertEquals(List.of("AST_RESULTS_MISSING"), state.blockers);
        assertEquals(List.of(isolate), state.astMissingIsolates.stream().map(i -> i.id()).toList());
        assertTrue(state.releasableWithReason);

        releases.releaseFinal(c.getId(), validator, List.of(), List.of(), reason(isolate, "NOT_INDICATED", null, null));
        assertEquals("FINAL_RELEASED", cases.get(c.getId()).orElseThrow().getFinalReleaseState());
        String statement = "Susceptibility testing not performed in this laboratory: not indicated for this organism.";
        var preview = reports.preview(c.getId());
        assertTrue(preview.notes.stream().anyMatch(
                n -> "AST".equals(n.targetType()) && isolate.equals(n.targetId()) && statement.equals(n.text())));
        assertEquals(0,
                preview.isolates.stream().filter(i -> isolate.equals(i.id())).findFirst().orElseThrow().tested());
    }

    private org.openelisglobal.organization.valueholder.Organization referenceLab() {
        var lab = new org.openelisglobal.organization.valueholder.Organization();
        lab.setOrganizationName("Reference laboratory " + UUID.randomUUID().toString().substring(0, 8));
        lab.setIsActive("Y");
        lab.setMlsSentinelLabFlag("N");
        lab.setSysUserId(writer);
        organizationService.insert(lab);
        var type = organizationTypes.getOrganizationTypeByName("referralLab");
        if (type == null) {
            type = new org.openelisglobal.organization.valueholder.OrganizationType();
            type.setName("referralLab");
            type.setDescription("Referral laboratory");
            type.setSysUserId(writer);
            organizationTypes.insert(type);
        }
        organizationService.linkOrganizationAndType(lab, type.getId());
        return lab;
    }

    private static List<AstNotPerformed> reason(String isolateId, String reason, String labId, String note) {
        return List.of(new AstNotPerformed(isolateId, reason, labId, note));
    }

    @Test
    public void finalReleaseWithoutAReasonStaysBlocked() {
        significantReadiness(isolate);
        assertThrows(MicroReleaseBlockedException.class,
                () -> releases.releaseFinal(c.getId(), validator, List.of(), List.of(), List.of()));
    }

    @Test
    public void aReferenceLaboratoryReasonReleasesTheCaseAndRecordsWhoWhenAndWhy() throws Exception {
        significantReadiness(isolate);
        var lab = referenceLab();
        var before = new Timestamp(System.currentTimeMillis());
        var released = releases.releaseFinal(c.getId(), validator, List.of(), List.of(),
                reason(isolate, "REFERENCE_LAB", lab.getId(), null));
        assertEquals("FINAL_RELEASED", released.getFinalReleaseState());
        var recorded = activities.getByCaseId(c.getId()).stream()
                .filter(a -> "AST_NOT_PERFORMED_RECORDED".equals(a.getActivityType())).toList();
        assertEquals(1, recorded.size());
        assertEquals(validator, recorded.get(0).getPerformedBy());
        assertFalse(recorded.get(0).getOccurredAt().before(before));
        var data = new com.fasterxml.jackson.databind.ObjectMapper().readTree(recorded.get(0).getStructuredData());
        assertEquals(isolate, data.get("isolateId").asText());
        assertEquals("REFERENCE_LAB", data.get("reason").asText());
        assertEquals(lab.getId(), data.get("organizationId").asText());
        assertEquals("Susceptibility testing not performed in this laboratory: performed at "
                + lab.getOrganizationName() + ".", recorded.get(0).getNote());
        assertTrue(readiness.getReadiness(c.getId()).astMissingIsolates.isEmpty());
    }

    @Test
    public void anIncompleteOrMisdirectedReasonIsRefused() {
        significantReadiness(isolate);
        assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator, List.of(),
                List.of(), reason(isolate, "OTHER", null, " ")));
        assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator, List.of(),
                List.of(), reason(isolate, "REFERENCE_LAB", null, null)));
        assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator, List.of(),
                List.of(), reason(isolate, "REFERENCE_LAB", "-1", null)));
        assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator, List.of(),
                List.of(), reason(isolate, "NOT_DONE", null, null)));
        assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator, List.of(),
                List.of(), reason(isolate("ISO-2"), "NOT_REQUESTED", null, null)));
        assertTrue(activities.getByCaseId(c.getId()).stream()
                .noneMatch(a -> "AST_NOT_PERFORMED_RECORDED".equals(a.getActivityType())));
    }

    @Test
    public void aReasonDoesNotReleaseACaseWithAnOpenRun() {
        start(isolate);
        significantReadiness(isolate);
        assertThrows(IllegalArgumentException.class, () -> releases.releaseFinal(c.getId(), validator, List.of(),
                List.of(), reason(isolate, "NOT_REQUESTED", null, null)));
        assertNotEquals("FINAL_RELEASED", cases.get(c.getId()).orElseThrow().getFinalReleaseState());
    }

    @Test
    public void theReportStatesWhyAnIsolateHasNoSusceptibilityUntilAnAmendmentAddsResults() {
        significantReadiness(isolate);
        var lab = referenceLab();
        releases.releaseFinal(c.getId(), validator, List.of(), List.of(),
                reason(isolate, "REFERENCE_LAB", lab.getId(), null));
        String statement = "Susceptibility testing not performed in this laboratory: performed at "
                + lab.getOrganizationName() + ".";
        var report = reports.preview(c.getId());
        assertTrue(report.notes.stream().anyMatch(n -> "AST".equals(n.targetType()) && isolate.equals(n.targetId())
                && statement.equals(n.text()) && n.fromRule()));
        var rows = MicroPatientReportRows.of(report);
        int at = rows.stream().map(r -> r.getText()).toList().indexOf(statement);
        var headings = rows.subList(0, at).stream().filter(r -> r.getHeading() != null).toList();
        assertEquals(3, headings.size());
        assertEquals(0, rows.stream().filter(r -> r.isGrid()).count());

        amendments.openAmendment(c.getId(), "Results returned by the reference laboratory", validator);
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        releases.releaseAmended(c.getId(), validator);
        em.flush();
        em.clear();
        var amended = reports.preview(c.getId());
        assertEquals(2, amended.isolates.get(0).susceptibilities().size());
        assertEquals(3, MicroPatientReportRows.of(amended).stream().filter(r -> r.isGrid()).count());
        assertTrue(amended.notes.stream().noneMatch(n -> "AST".equals(n.targetType())));
        var issued = versions.getVersions(c.getId());
        assertTrue(issued.get(0).getContent().contains(statement));
        assertFalse(issued.get(1).getContent().contains(statement));
    }

    @Test
    public void anAmendmentAsksForTheReasonAgainAndPrintsTheNewStatementWithoutATable() {
        significantReadiness(isolate);
        releases.releaseFinal(c.getId(), validator, List.of(), List.of(), reason(isolate, "NOT_REQUESTED", null, null));
        assertTrue(readiness.getReadiness(c.getId()).astMissingIsolates.isEmpty());
        amendments.openAmendment(c.getId(), "The isolate was referred", validator);
        em.flush();
        em.clear();
        var amending = readiness.getReadiness(c.getId());
        assertEquals(List.of("AST_RESULTS_MISSING"), amending.blockers);
        assertEquals(new AstNotPerformed(isolate, "NOT_REQUESTED", null, null),
                amending.astMissingIsolates.get(0).previous());
        assertThrows(MicroReleaseBlockedException.class,
                () -> releases.releaseAmended(c.getId(), validator, List.of(), List.of(), List.of()));
        releases.releaseAmended(c.getId(), validator, List.of(), List.of(), reason(isolate, "REFERRED", null, null));
        em.flush();
        em.clear();
        var rows = MicroPatientReportRows.of(reports.preview(c.getId()));
        assertEquals(
                List.of("Susceptibility testing not performed in this laboratory: isolate referred for"
                        + " susceptibility testing."),
                rows.stream().map(r -> r.getText())
                        .filter(text -> text != null && text.startsWith("Susceptibility testing not performed"))
                        .toList());
        assertEquals(0, rows.stream().filter(r -> r.isGrid()).count());
        assertTrue(readiness.getReadiness(c.getId()).astMissingIsolates.isEmpty());
    }

    @Test
    public void anAmendmentThatReidentifiesTheIsolateAsNonSignificantDropsTheOldStatement() {
        significantReadiness(isolate);
        var lab = referenceLab();
        releases.releaseFinal(c.getId(), validator, List.of(), List.of(),
                reason(isolate, "REFERENCE_LAB", lab.getId(), null));
        String statement = "Susceptibility testing not performed in this laboratory: performed at "
                + lab.getOrganizationName() + ".";
        amendments.openAmendment(c.getId(), "Reidentified as a skin contaminant", validator);
        isolateService.updateIdentification(isolate,
                fixtures.createOrganism("Staphylococcus " + UUID.randomUUID(), "Staphylococci", null).getId(), null,
                MicroIsolateSignificance.CONTAMINANT, MicroIsolateIdentificationStatus.CONFIRMED,
                fixtures.createMethodId(), null, "Skin contaminant", new Timestamp(System.currentTimeMillis() - 1000),
                validator);
        em.flush();
        em.clear();
        assertTrue(readiness.getReadiness(c.getId()).astMissingIsolates.isEmpty());

        releases.releaseAmended(c.getId(), validator, List.of(), List.of(), List.of());
        em.flush();
        em.clear();

        assertTrue(reports.preview(c.getId()).notes.stream().noneMatch(n -> "AST".equals(n.targetType())));
        var issued = versions.getVersions(c.getId());
        assertTrue(issued.get(0).getContent().contains(statement));
        assertFalse(issued.get(1).getContent().contains(statement));
    }

    @Test
    public void xpertOrderedAtEntryWithRifResistanceAgainstSusceptiblePhenotypeBlocksRelease() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);

        var rif = rifampicin(tb.caseId());
        assertEquals("DISCORDANT", rif.interpretation());
        assertEquals(Set.of("MOLECULAR:RESISTANT", "PHENOTYPIC:SUSCEPTIBLE"), sources(rif));
        assertTrue(readiness.getReadiness(tb.caseId()).blockers.contains("TB_DISCORDANCE_UNRESOLVED"));
    }

    @Test
    public void resolvingTheXpertDiscordanceClearsTheReleaseBlocker() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        var request = new MicroDstForm.ResolutionRequest();
        request.antibioticId = reference.antibiotic().getId();
        request.evidenceFingerprint = rifampicin(tb.caseId()).evidenceFingerprint();
        request.interpretation = "RESISTANT";
        request.reason = "Molecular result confirmed by the reference laboratory";

        dst.resolve(tb.caseId(), request, validator);

        var rif = rifampicin(tb.caseId());
        assertEquals("RESISTANT", rif.interpretation());
        assertEquals(request.reason, rif.resolutionReason());
        assertFalse(readiness.getReadiness(tb.caseId()).blockers.contains("TB_DISCORDANCE_UNRESOLVED"));
    }

    @Test
    public void tbIsolateSusceptibleToFirstLineDrugsWithNoFluoroquinoloneIsReportedThatWay() {
        var tb = tbCaseWithXpert("RIF_NOT_DETECTED");
        em.find(org.openelisglobal.analysis.valueholder.Analysis.class, tb.xpert().getAnalysisId()).getTest()
                .setInLabOnly(true);
        var isoniazid = antibiotics.get(drugB).orElseThrow();
        isoniazid.setResistanceRole("ISONIAZID");
        antibiotics.update(isoniazid);
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();

        var report = reports.preview(tb.caseId());

        assertEquals("FIRST_LINE_SUSCEPTIBLE", report.classification);
        assertTrue(MicroPatientReportRows.of(report).stream()
                .anyMatch(row -> "Susceptible to first-line drugs tested".equals(row.getText())));
    }

    @Test
    public void anIntermediateDrugKeepsAFirstLineAndFluoroquinoloneSusceptibleTbIsolateOffPanSusceptible() {
        var isoniazid = antibiotics.get(drugB).orElseThrow();
        isoniazid.setResistanceRole("ISONIAZID");
        antibiotics.update(isoniazid);
        String fluoroquinolone = tbDrug("FLUOROQUINOLONE"), extra = tbDrug("NONE");
        String untested = tbCaseRead(fluoroquinolone, extra, null);
        String intermediate = tbCaseRead(fluoroquinolone, extra, "16");
        em.flush();
        em.clear();

        var clean = reports.preview(untested);
        var flagged = reports.preview(intermediate);

        assertEquals("PAN_SUSCEPTIBLE", clean.classification);
        assertTrue(MicroPatientReportRows.of(clean).stream().anyMatch(row -> "Pan-susceptible".equals(row.getText())));
        assertEquals(Map.of(reference.antibiotic().getId(), "SUSCEPTIBLE", drugB, "SUSCEPTIBLE", fluoroquinolone,
                "SUSCEPTIBLE"), drugTable(clean));
        assertEquals("FIRST_LINE_SUSCEPTIBLE", flagged.classification);
        assertTrue(MicroPatientReportRows.of(flagged).stream()
                .anyMatch(row -> "Susceptible to first-line drugs tested".equals(row.getText())));
        assertEquals(Map.of(reference.antibiotic().getId(), "SUSCEPTIBLE", drugB, "SUSCEPTIBLE", fluoroquinolone,
                "SUSCEPTIBLE", extra, "INTERMEDIATE"), drugTable(flagged));
    }

    private String tbDrug(String role) {
        var drug = new MicroAntibiotic();
        drug.setDisplayName(role + " agent");
        drug.setWhonetCode("T" + UUID.randomUUID().toString().substring(0, 7));
        drug.setResistanceRole(role);
        antibiotics.insert(drug);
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

    private String tbCaseRead(String fluoroquinolone, String extra, String extraValue) {
        var tb = tbCaseWithXpert("RIF_NOT_DETECTED");
        em.find(org.openelisglobal.analysis.valueholder.Analysis.class, tb.xpert().getAnalysisId()).getTest()
                .setInLabOnly(true);
        var ordered = new ArrayList<>(List.of(reference.antibiotic().getId(), drugB, fluoroquinolone));
        if (extraValue != null)
            ordered.add(extra);
        var run = ast.startRun(tb.isolateId(), null, reference.standard().getId(), "Second-line drugs requested",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), ordered, writer);
        enter(run, "4");
        ast.recordReading(run.getId(), fluoroquinolone, new BigDecimal("4"), writer);
        if (extraValue != null)
            ast.recordReading(run.getId(), extra, new BigDecimal(extraValue), writer);
        ast.reviewRun(run.getId(), validator);
        return tb.caseId();
    }

    private static Map<String, String> drugTable(org.openelisglobal.microbiology.form.MicroPatientReportForm report) {
        return report.isolates.get(0).susceptibilities().stream()
                .collect(java.util.stream.Collectors.toMap(s -> s.antibioticId(), s -> s.interpretation()));
    }

    @Test
    public void unreviewedRunDoesNotChangeTheTbClassification() {
        var tb = tbCaseWithXpert("RIF_NOT_DETECTED");
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        String before = dst.evaluate(tb.caseId()).classification;

        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.RETEST, "Confirm rifampicin",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        enter(repeat, "64");

        assertEquals(before, dst.evaluate(tb.caseId()).classification);
        var rif = rifampicin(tb.caseId());
        assertEquals("SUSCEPTIBLE", rif.interpretation());
        assertFalse(rif.discordant());
    }

    @Test
    public void originalRunAndItsSelectedRepeatAreNotDiscordant() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.RETEST, "Confirm rifampicin",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        var repeated = enter(repeat, "64");
        ast.reviewRun(repeat.getId(), validator);
        choices.select(tb.isolateId(), reference.antibiotic().getId(), repeated.get(0).getId(), "Confirmed resistance",
                validator);

        var rif = rifampicin(tb.caseId());
        assertEquals("RESISTANT", rif.interpretation());
        assertFalse(rif.discordant());
        assertEquals(Set.of("MOLECULAR:RESISTANT", "PHENOTYPIC:RESISTANT"), sources(rif));
    }

    @Test
    public void untickedFinalizedMolecularResultIsStillTbEvidence() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        tb.xpert().setPlacement("INITIAL");
        analysisLinks.update(tb.xpert());
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);

        reports.selectAnalysis(tb.caseId(), tb.xpert().getAnalysisId(), false, validator);

        var rif = rifampicin(tb.caseId());
        assertTrue(rif.discordant());
        assertEquals(Set.of("MOLECULAR:RESISTANT", "PHENOTYPIC:SUSCEPTIBLE"), sources(rif));
    }

    @Test
    public void aMolecularResultKeptInTheLabStaysOutOfThePrintedClassification() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        keepInTheLab(tb);
        em.clear();

        assertEquals("RR", dst.evaluate(tb.caseId()).classification);
        var report = reports.preview(tb.caseId());
        assertEquals("INCOMPLETE", report.classification);
        assertTrue(MicroPatientReportRows.of(report).stream()
                .noneMatch(row -> "Rifampicin resistant".equals(row.getText())));
    }

    @Test
    public void anAgentLeftOffTheReportStaysOutOfThePrintedClassification() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        keepInTheLab(tb);
        var run = start(tb.isolateId());
        enter(run, "64");
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();
        assertEquals("RR", reports.preview(tb.caseId()).classification);

        ast.setReported(run.getId(), reference.antibiotic().getId(), false, validator);
        em.flush();
        em.clear();

        assertEquals("RR", dst.evaluate(tb.caseId()).classification);
        assertEquals("INCOMPLETE", reports.preview(tb.caseId()).classification);
    }

    @Test
    public void aDiscordanceResolvedAgainstTheVisibleResultPrintsTheResolution() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        keepInTheLab(tb);
        var run = start(tb.isolateId());
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        var request = new MicroDstForm.ResolutionRequest();
        request.antibioticId = reference.antibiotic().getId();
        request.evidenceFingerprint = rifampicin(tb.caseId()).evidenceFingerprint();
        request.interpretation = "RESISTANT";
        request.reason = "Molecular result confirmed by the reference laboratory";

        dst.resolve(tb.caseId(), request, validator);
        em.flush();
        em.clear();

        assertEquals("RR", reports.preview(tb.caseId()).classification);
    }

    @Test
    public void aMolecularComponentHiddenFromTheReportStaysOutOfThePrintedClassification() {
        var tb = tbCaseWithXpert("RIF_DETECTED");
        em.createQuery("from TestResultComponent where testId = :test",
                org.openelisglobal.testresultcomponent.valueholder.TestResultComponent.class)
                .setParameter("test",
                        em.find(org.openelisglobal.analysis.valueholder.Analysis.class, tb.xpert().getAnalysisId())
                                .getTest().getId())
                .getSingleResult().setShowOnReport(false);
        em.flush();
        em.clear();

        assertEquals("RR", dst.evaluate(tb.caseId()).classification);
        var report = reports.preview(tb.caseId());
        assertEquals("INCOMPLETE", report.classification);
        assertTrue(MicroPatientReportRows.of(report).stream()
                .noneMatch(row -> "Rifampicin resistant".equals(row.getText())));
    }

    private void keepInTheLab(TbCase tb) {
        em.find(org.openelisglobal.analysis.valueholder.Analysis.class, tb.xpert().getAnalysisId()).getTest()
                .setInLabOnly(true);
        em.flush();
    }

    private record TbCase(String caseId, String isolateId, MicroCaseAnalysis xpert) {
    }

    private TbCase tbCaseWithXpert(String xpertValue) {
        var organism = organisms.get(reference.organism().getId()).orElseThrow();
        organism.setSusceptibilityProtocol("TB");
        organisms.update(organism);
        reference.panel().setSusceptibilityProtocol("TB");
        panels.update(reference.panel());
        var drug = antibiotics.get(reference.antibiotic().getId()).orElseThrow();
        drug.setResistanceRole("RIFAMPICIN");
        antibiotics.update(drug);

        var xpert = em.find(org.openelisglobal.test.valueholder.Test.class, fixtures.createCatalogTest().getId());
        xpert.setTestSection(em.find(org.openelisglobal.test.valueholder.TestSection.class, c.getLabUnitId()));
        xpert.setOpensMicrobiologyCase(true);
        xpert.setMicrobiologyCaseRole("DIRECT");
        var specimen = fixtures.createSampleWithSampleItem("M6TB");
        specimen.setTypeOfSample(fixtures.createTypeOfSample());
        var analysis = fixtures.createAnalysis(specimen, xpert);
        analysis.setStatusId(fixtures.ensureAnalysisFinalizedStatus());
        var request = new org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest();
        request.setSample(specimen.getSample());
        request.setTypeOfSample(specimen.getTypeOfSample());
        request.setSampleItem(specimen);
        request.setRequestedTests(xpert.getId());
        request.setStatus(org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest.Status.COLLECTED);
        request.setCreatedDate(new Timestamp(System.currentTimeMillis()));
        em.persist(request);
        em.flush();
        routing.routeOrder(specimen.getSample(), writer);
        var link = analysisLinks.getActiveByAnalysisId(analysis.getId());
        assertEquals("INITIAL_TESTING", link.getPlacement());

        var component = new org.openelisglobal.testresultcomponent.valueholder.TestResultComponent();
        component.setTestId(xpert.getId());
        component.setCode("RIF");
        component.setLabel("Rifampicin resistance");
        component.setResultType("D");
        em.persist(component);
        var option = new org.openelisglobal.testresult.valueholder.TestResult();
        option.setTest(xpert);
        option.setTestResultType("D");
        option.setComponentId(component.getId());
        option.setSortOrder("1");
        em.persist(option);
        var result = new org.openelisglobal.result.valueholder.Result();
        result.setAnalysis(analysis);
        result.setTestResult(option);
        result.setValue(xpertValue);
        result.setResultType("D");
        result.setSysUserId(writer);
        em.persist(result);
        var binding = new MicroMolecularDstBinding();
        binding.setTestId(xpert.getId());
        binding.setComponentId(option.getComponentId());
        binding.setAntibioticId(reference.antibiotic().getId());
        binding.setResistantValue("RIF_DETECTED");
        binding.setSusceptibleValue("RIF_NOT_DETECTED");
        molecularBindings.insert(binding);
        em.flush();
        return new TbCase(link.getCaseId(), isolate(link.getCaseId(), "ISO-TB"), link);
    }

    private org.openelisglobal.microbiology.form.MicroDstForm.Drug rifampicin(String caseId) {
        em.flush();
        em.clear();
        return dst.evaluate(caseId).drugs.stream().filter(d -> d.antibioticId().equals(reference.antibiotic().getId()))
                .findFirst().orElseThrow();
    }

    private static Set<String> sources(org.openelisglobal.microbiology.form.MicroDstForm.Drug drug) {
        return drug.evidence().stream().map(e -> e.source() + ":" + e.interpretation())
                .collect(java.util.stream.Collectors.toSet());
    }

    @Test
    public void databaseAppendSequenceWinsOverTimestampOrder() {
        var run = start(isolate);
        var original = enter(run, "4");
        var later = ast.recordReading(run.getId(), reference.antibiotic().getId(), new BigDecimal("64"), writer);
        var sameTime = new Timestamp(1000000);
        original.get(0).setCreatedAt(sameTime);
        later.setCreatedAt(new Timestamp(999999));
        readings.update(original.get(0));
        readings.update(later);
        em.flush();
        em.clear();
        ast.reviewRun(run.getId(), validator);
        assertEquals(later.getId(), selected(isolate).get(reference.antibiotic().getId()));
        assertEquals(3, readings.getByRunId(run.getId()).size());
        assertTrue(readings.get(later.getId()).orElseThrow().getEntrySequence() > readings.get(original.get(0).getId())
                .orElseThrow().getEntrySequence());
    }

    @Test
    public void twoPartialVersionsRemainImmutableAfterNewSelectionAndCatalogRename() {
        var first = start(isolate);
        enter(first, "4");
        ast.reviewRun(first.getId(), validator);
        var v1 = versions.recordPreliminary(c.getId(), projection.releasePreliminary(c.getId(), writer), writer);
        String issued = v1.getStructuredContent();
        var repeat = ast.startRepeatRun(first.getId(), MicroAstAttemptType.REPEAT, "Confirm resistance",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        var repeated = enter(repeat, "64");
        ast.reviewRun(repeat.getId(), validator);
        choices.select(isolate, reference.antibiotic().getId(), repeated.get(0).getId(), "Confirmed", validator);
        versions.recordPreliminary(c.getId(), projection.releasePreliminary(c.getId(), writer), writer);
        var drug = antibiotics.get(reference.antibiotic().getId()).orElseThrow();
        drug.setDisplayName("Renamed after issue");
        antibiotics.update(drug);
        em.flush();
        em.clear();
        var history = reports.versions(c.getId());
        assertEquals(List.of(1, 2), history.stream().map(v -> v.number()).toList());
        assertEquals(issued, versions.getVersions(c.getId()).get(0).getStructuredContent());
        assertEquals("SUSCEPTIBLE", history.get(0).report().isolates.get(0).susceptibilities().stream()
                .filter(r -> r.antibioticId().equals(drug.getId())).findFirst().orElseThrow().interpretation());
        assertEquals("RESISTANT", history.get(1).report().isolates.get(0).susceptibilities().stream()
                .filter(r -> r.antibioticId().equals(drug.getId())).findFirst().orElseThrow().interpretation());
    }

    @Test
    public void readinessSaysThePartialReportIsUnchangedUntilTheReportChanges() {
        var first = start(isolate);
        enter(first, "4");
        ast.reviewRun(first.getId(), validator);
        assertFalse(readiness.getReadiness(c.getId()).partialReportUnchanged);

        releases.releasePreliminary(c.getId(), writer);
        assertTrue(readiness.getReadiness(c.getId()).partialReportUnchanged);

        var repeat = ast.startRepeatRun(first.getId(), MicroAstAttemptType.REPEAT, "Confirm resistance",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        var repeated = enter(repeat, "64");
        ast.reviewRun(repeat.getId(), validator);
        choices.select(isolate, reference.antibiotic().getId(), repeated.get(0).getId(), "Confirmed", validator);
        assertFalse(readiness.getReadiness(c.getId()).partialReportUnchanged);
    }

    @Test
    public void aSecondPartialReleaseWithNothingChangedIsRefusedAndAddsNoVersion() {
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        releases.releasePreliminary(c.getId(), writer);

        var refusal = assertThrows(MicroAstConflictException.class,
                () -> releases.releasePreliminary(c.getId(), writer));

        assertEquals("PARTIAL_REPORT_UNCHANGED", refusal.getMessage());
        assertEquals(List.of(1),
                versions.getVersions(c.getId()).stream().map(MicroReportVersion::getVersionNumber).toList());
    }

    @Test
    public void aManualOverrideIsMarkedOnTheIssuedReportWithoutItsStandardOrReason() {
        var run = start(isolate);
        var entered = enter(run, "4");
        ast.overrideReading(entered.get(1).getId(), MicroAstInterpretation.RESISTANT, "Private override reason",
                validator);
        ast.reviewRun(run.getId(), validator);
        versions.recordPreliminary(c.getId(), projection.releasePreliminary(c.getId(), writer), writer);
        em.flush();
        em.clear();
        assertFalse(versions.getVersions(c.getId()).get(0).getStructuredContent().contains("Private override reason"));
        var issued = reports.versions(c.getId()).get(0).report();
        var byDrug = issued.isolates.get(0).susceptibilities().stream()
                .collect(java.util.stream.Collectors.toMap(r -> r.antibioticId(), r -> r));
        assertTrue(byDrug.get(drugB).manualInterpretation());
        assertFalse(byDrug.get(reference.antibiotic().getId()).manualInterpretation());
        var printed = MicroPatientReportRows.of(issued);
        var overridden = printed.stream().filter(r -> "Second agent".equals(r.getAgent())).findFirst().orElseThrow();
        assertEquals("Resistant †", overridden.getInterpretation());
        assertEquals("", overridden.getStandard());
        var calculated = printed.stream().filter(r -> reference.antibiotic().getDisplayName().equals(r.getAgent()))
                .findFirst().orElseThrow();
        assertTrue(calculated.getStandard().startsWith(byDrug.get(drugB).standard()));
        assertTrue(printed.stream().anyMatch(r -> "† Interpreted by the laboratory".equals(r.getText())));
    }

    @Test
    public void enabledSelfValidationPolicyRejectsTheResultAuthorEvenWithBothRoles() {
        var assignment = em.find(org.openelisglobal.userrole.valueholder.UserLabUnitRoles.class,
                Integer.valueOf(writer));
        assignment.getLabUnitRoleMap().iterator().next()
                .setRoles(Set.of(roles.getRoleByName(Constants.ROLE_RESULTS).getId(),
                        roles.getRoleByName(Constants.ROLE_VALIDATION).getId()));
        em.flush();
        var run = start(isolate);
        enter(run, "4");
        var config = org.openelisglobal.common.util.ConfigurationProperties.getInstance();
        var property = org.openelisglobal.common.util.ConfigurationProperties.Property.BLOCK_SELF_VALIDATION;
        String original = config.getPropertyValue(property);
        try {
            config.setPropertyValue(property, "true");
            assertEquals("MICROBIOLOGY_SELF_VALIDATION_BLOCKED",
                    assertThrows(AccessDeniedException.class, () -> ast.reviewRun(run.getId(), writer)).getMessage());
        } finally {
            config.setPropertyValue(property, original);
        }
    }

    @Test
    public void ntmIdentificationDoesNotAssignTheConfiguredGeneralPanel() {
        var organism = organisms.get(reference.organism().getId()).orElseThrow();
        organism.setSusceptibilityProtocol("NTM");
        organisms.update(organism);
        String ntm = isolate("ISO-NTM");
        em.flush();
        em.clear();
        assertEquals(List.of(), assignments.getAssignments(ntm));
        assertEquals("AST_PANEL_ORGANISM_MISMATCH", assertThrows(IllegalArgumentException.class,
                () -> assignments.assign(ntm, reference.panel().getId(), writer)).getMessage());
    }

    @Test
    public void reidentifyingAsAnNtmOrganismRetiresTheGeneralDefaultPanel() {
        var ntm = fixtures.createOrganism("Mycobacterium " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        ntm.setSusceptibilityProtocol("NTM");
        organisms.update(ntm);
        reidentify(ntm.getId());
        assertEquals(List.of(), assignments.getAssignments(isolate));
    }

    @Test
    public void anNtmOrganismsSetupOrdersNoPanel() {
        ntmReferenceOrganism();
        assertNull(ast.getSetup(isolate).orderedPanelId);
    }

    @Test
    public void anNtmOrganismsWorkspaceOffersNoDefaultPanel() {
        ntmReferenceOrganism();
        assertNull(workspace.get(c.getId(), writer).isolates.stream().filter(i -> i.id().equals(isolate)).findFirst()
                .orElseThrow().defaultPanelId());
    }

    @Test
    public void anNtmOrganismsRunNeedsAPanelChosen() {
        ntmReferenceOrganism();
        assertEquals("AST_ORDERED_PANEL_REQUIRED",
                assertThrows(IllegalStateException.class, () -> start(isolate)).getMessage());
    }

    @Test
    public void anNtmIsolateWithNoPanelReleasesAsSusceptibilityNotIndicated() {
        ntmReferenceOrganism();
        assertNull(ast.getSetup(isolate).orderedPanelId);
        significantReadiness(isolate);
        releases.releaseFinal(c.getId(), validator, List.of(), List.of(), reason(isolate, "NOT_INDICATED", null, null));
        em.flush();
        em.clear();
        assertEquals(
                List.of("Susceptibility testing not performed in this laboratory: not indicated for this organism."),
                MicroPatientReportRows.of(reports.preview(c.getId())).stream().map(r -> r.getText())
                        .filter(text -> text != null && text.startsWith("Susceptibility testing not performed"))
                        .toList());
    }

    private void ntmReferenceOrganism() {
        reference.organism().setSusceptibilityProtocol("NTM");
        organisms.update(reference.organism());
        em.flush();
        em.clear();
    }

    @Test
    public void reportContainsOnlyExplicitlyExternalNotes() {
        timeline.addNote(c.getId(), "Internal bench observation", false, writer);
        timeline.addNote(c.getId(), "Communicate to clinician", true, writer);
        em.flush();
        em.clear();
        assertEquals(List.of("Communicate to clinician"),
                reports.preview(c.getId()).notes.stream().map(n -> n.text()).toList());
    }

    @Test
    public void wrongUnitCannotSelectReading() {
        var run = start(isolate);
        var values = enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        assertThrows(AccessDeniedException.class, () -> choices.select(isolate, reference.antibiotic().getId(),
                values.get(0).getId(), "Wrong unit", outsider));
    }

    @Test
    public void finalCaseRejectsRawResultMutation() {
        var run = start(isolate);
        c.setFinalReleaseState("FINAL_RELEASED");
        cases.update(c);
        em.flush();
        assertThrows(MicroCaseLockedException.class,
                () -> ast.recordReading(run.getId(), drugB, new BigDecimal("4"), writer));
    }

    @Test
    public void resolvingADrugWithoutDstEvidenceIsAConflict() {
        var request = new MicroDstForm.ResolutionRequest();
        request.antibioticId = drugB;
        request.evidenceFingerprint = "none";
        request.interpretation = "RESISTANT";
        request.reason = "Reference laboratory result";
        assertEquals("DST_EVIDENCE_CHANGED",
                assertThrows(MicroAstConflictException.class, () -> dst.resolve(c.getId(), request, validator))
                        .getMessage());
    }

    @Test
    public void anOpenAstRunBlocksReleaseUntilCancelledAndStaysInTheHistory() {
        var first = start(isolate);
        enter(first, "4");
        ast.reviewRun(first.getId(), validator);
        var mistake = ast.startRepeatRun(first.getId(), MicroAstAttemptType.RETEST, "Second attempt",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        em.flush();
        assertTrue(readiness.getReadiness(c.getId()).blockers.contains("AST_RUN_OPEN"));

        var cancel = new MicroAstWorkspaceForm.Action();
        cancel.isolateId = isolate;
        cancel.runId = mistake.getId();
        cancel.action = "cancel";
        cancel.reason = " ";
        assertThrows(IllegalArgumentException.class, () -> workspace.act(c.getId(), cancel, writer, false));
        cancel.reason = "Started on the wrong isolate";
        var form = workspace.act(c.getId(), cancel, writer, false);
        em.flush();
        assertFalse(readiness.getReadiness(c.getId()).blockers.contains("AST_RUN_OPEN"));
        assertEquals("CANCELLED", form.isolates.stream().flatMap(i -> i.runs().stream())
                .filter(r -> r.id.equals(mistake.getId())).findFirst().orElseThrow().status);
        assertTrue(
                activities.getByCaseId(c.getId()).stream().anyMatch(a -> "AST_RUN_CANCELLED".equals(a.getActivityType())
                        && "Started on the wrong isolate".equals(a.getNote())));

        var withReading = ast.startRepeatRun(first.getId(), MicroAstAttemptType.RETEST, "Third attempt",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        ast.recordReading(withReading.getId(), drugB, new BigDecimal("4"), writer);
        cancel.runId = withReading.getId();
        workspace.act(c.getId(), cancel, writer, false);
        assertEquals("CANCELLED", runs.get(withReading.getId()).orElseThrow().getStatus());
    }

    @Test
    public void aCaseWithNothingToReportCannotBeReleased() {
        var source = fixtures.createSampleWithSampleItem("M6");
        var empty = new MicroCase();
        empty.setSampleId(source.getSample().getId());
        empty.setSampleItemId(source.getId());
        empty.setLabUnitId(c.getLabUnitId());
        empty.setCreatedBy(writer);
        cases.insert(empty);
        em.flush();
        var blocked = readiness.getReadiness(empty.getId());
        assertFalse(blocked.finalReleaseReady);
        assertTrue(blocked.blockers.contains("REPORTABLE_WORK_REQUIRED"));
    }

    @Test
    public void untickedAgentLeavesThePatientReportButStaysSelectedForWhonet() {
        var run = start(isolate);
        var entered = enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        ast.setReported(run.getId(), drugB, false, validator);
        em.flush();
        em.clear();
        var row = reports.preview(c.getId()).isolates.get(0);
        assertEquals(2, row.tested());
        assertEquals(List.of(reference.antibiotic().getId()),
                row.susceptibilities().stream().map(r -> r.antibioticId()).toList());
        assertEquals(0, readiness.getReadiness(c.getId()).astResultsNotSelected);
        assertEquals(Set.of(entered.get(0).getId(), entered.get(1).getId()),
                readings.getSelectedByRunIds(List.of(run.getId())).stream().map(MicroAstReading::getId)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    public void reportOnlyIfResistantStartsUntickedAndTicksOnAResistantReading() {
        reportingRule(reference.organism().getId(), null, List.of(), "SUPPRESS_UNLESS_RESISTANT");
        var susceptible = start(isolate);
        assertFalse(agent(susceptible, drugB).isReported());
        enter(susceptible, "4");
        assertFalse(agent(susceptible, drugB).isReported());
        var resistant = start(isolate("ISO-2"));
        enter(resistant, "64");
        assertTrue(agent(resistant, drugB).isReported());
        assertTrue(agent(resistant, reference.antibiotic().getId()).isReported());
    }

    @Test
    public void aDrugNoRuleMatchesIsReportedOnAPanelSavedFromTheEditor() {
        var drug = new org.openelisglobal.microbiology.form.MicroAstPanelAntibioticAdminForm();
        drug.antibioticId = drugB;
        var form = new org.openelisglobal.microbiology.form.MicroAstPanelAdminForm();
        form.name = "Editor panel " + UUID.randomUUID();
        form.antibiotics = List.of(drug);
        var panel = referenceAdmin.createPanel(form, writer);
        var run = ast.startRun(isolate, panel.id, reference.standard().getId(), "Editor panel", List.of(), writer);
        assertTrue(agent(run, drugB).isReported());
        assertEquals("ALWAYS", agent(run, drugB).getReportBehavior());
    }

    @Test
    public void manualUntickSurvivesALaterReadingAndResetRestoresTheDefault() {
        var run = start(isolate);
        ast.setReported(run.getId(), drugB, false, writer);
        enter(run, "64");
        assertFalse(agent(run, drugB).isReported());
        assertTrue(agent(run, drugB).isReportManual());
        assertTrue(
                timeline.getTimeline(c.getId()).stream().anyMatch(a -> "REPORT_CHOICE_CHANGED".equals(a.activityType)));
        ast.resetReportDefaults(isolate, writer);
        assertTrue(agent(run, drugB).isReported());
        assertFalse(agent(run, drugB).isReportManual());
    }

    @Test
    public void repeatRunKeepsAManualTick() {
        var first = start(isolate);
        enter(first, "4");
        ast.setReported(first.getId(), drugB, false, writer);
        ast.reviewRun(first.getId(), validator);
        var repeat = ast.startRepeatRun(first.getId(), MicroAstAttemptType.RETEST, "Confirm second agent",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        assertFalse(agent(repeat, drugB).isReported());
        assertTrue(agent(repeat, drugB).isReportManual());
    }

    @Test
    public void reportTickNeedsRightsInTheCaseLabUnit() {
        var run = start(isolate);
        assertThrows(AccessDeniedException.class, () -> ast.setReported(run.getId(), drugB, false, outsider));
    }

    @Test
    public void finalCaseRejectsReportTickChange() {
        var run = start(isolate);
        c.setFinalReleaseState("FINAL_RELEASED");
        cases.update(c);
        em.flush();
        assertThrows(MicroCaseLockedException.class, () -> ast.setReported(run.getId(), drugB, false, writer));
    }

    @Test
    public void newerAttemptWarningCountsOnlyAgentsThePatientReportPrints() {
        var first = start(isolate);
        enter(first, "4");
        ast.setReported(first.getId(), drugB, false, writer);
        ast.reviewRun(first.getId(), validator);
        var repeat = ast.startRepeatRun(first.getId(), MicroAstAttemptType.REPEAT, "Confirm both agents",
                MicroAstTechnique.BROTH_MICRODILUTION, writer);
        var repeated = enter(repeat, "64");
        ast.reviewRun(repeat.getId(), validator);
        em.flush();
        em.clear();

        var form = readiness.getReadiness(c.getId());
        assertEquals(List.of(repeated.get(0).getId()), form.astNewerAttemptReadingIds);
        assertEquals(List.of("ISO-1 " + reference.antibiotic().getDisplayName()), form.astNewerAttemptAgents);
    }

    private MicroAstRunAntibiotic agent(MicroAstRun run, String antibioticId) {
        em.flush();
        em.clear();
        return runAntibiotics.getByRunIdAndAntibioticId(run.getId(), antibioticId).orElseThrow();
    }

    @Test
    public void aReportingRuleForAWardAppliesToOrdersFromThatWardAndNotFromAnother() {
        var tableIds = org.openelisglobal.common.services.TableIdService.getInstance();
        String startupDepartment = tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID;
        var department = organizationTypes.getOrganizationTypeByName("dept");
        if (department == null) {
            department = new org.openelisglobal.organization.valueholder.OrganizationType();
            department.setName("dept");
            department.setSysUserId(writer);
            organizationTypes.insert(department);
        }
        tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID = department.getId();
        try {
            var ward3 = ward("Ward 3 " + UUID.randomUUID(), department.getId());
            var ward5 = ward("Ward 5 " + UUID.randomUUID(), department.getId());
            var everywhere = reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
            var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
            form.locationIds = List.of(ward3.getId());
            var onWard3 = reportingRules.save(form, writer);
            em.flush();

            var fromWard5 = orderedFrom(ward5);
            var first = start(isolate);
            enter(first, "4");
            assertEquals(everywhere.getId(), agent(first, drugB).getReportRuleId());

            sampleRequesters.delete(fromWard5);
            orderedFrom(ward3);
            var second = start(isolate("ISO-2"));
            enter(second, "4");
            assertEquals(onWard3.getId(), agent(second, drugB).getReportRuleId());
            assertFalse(agent(second, drugB).isReported());
        } finally {
            tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID = startupDepartment;
        }
    }

    private <T> T withLocationTypes(java.util.function.BiFunction<String, String, T> body) {
        var tableIds = org.openelisglobal.common.services.TableIdService.getInstance();
        String startupSite = tableIds.REFERRING_ORG_TYPE_ID;
        String startupDepartment = tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID;
        tableIds.REFERRING_ORG_TYPE_ID = locationType("referring clinic");
        tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID = locationType("dept");
        try {
            return body.apply(tableIds.REFERRING_ORG_TYPE_ID, tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID);
        } finally {
            tableIds.REFERRING_ORG_TYPE_ID = startupSite;
            tableIds.REFERRING_ORG_DEPARTMENT_TYPE_ID = startupDepartment;
        }
    }

    private String locationType(String name) {
        var type = organizationTypes.getOrganizationTypeByName(name);
        if (type == null) {
            type = new org.openelisglobal.organization.valueholder.OrganizationType();
            type.setName(name);
            type.setSysUserId(writer);
            organizationTypes.insert(type);
        }
        return type.getId();
    }

    private MicroReportingRule ruleWithId(String id, List<String> sampleTypeIds, List<String> locationIds,
            String behavior) {
        var rule = new MicroReportingRule();
        rule.setId(id);
        rule.setAntibioticId(drugB);
        rule.setOrganismId(reference.organism().getId());
        rule.setReportBehavior(behavior);
        rule.setSampleTypeIds(new java.util.HashSet<>(sampleTypeIds));
        rule.setLocationIds(new java.util.HashSet<>(locationIds));
        rule.setActive(true);
        rule.setSysUserId(writer);
        reportingRuleDAO.insert(rule);
        em.flush();
        return rule;
    }

    @Test
    public void aSampleTypeRuleForAnyLocationBeatsAWardRuleForAnySampleType() {
        withLocationTypes((siteType, departmentType) -> {
            var ward3 = ward("Ward 3 " + UUID.randomUUID(), departmentType);
            ruleWithId("00000000-0000-0000-0000-00000000a001", List.of(), List.of(ward3.getId()), "DONT_REPORT");
            var forSample = ruleWithId("ffffffff-ffff-ffff-ffff-ffffffffa002", List.of(sampleTypeId), List.of(),
                    "ALWAYS");
            orderedFrom(ward3);
            var run = start(isolate);
            enter(run, "4");
            assertEquals(forSample.getId(), agent(run, drugB).getReportRuleId());
            return null;
        });
    }

    @Test
    public void aRuleForTheOrdersWardBeatsARuleForItsReferringSite() {
        withLocationTypes((siteType, departmentType) -> {
            var site = ward("Hospital A " + UUID.randomUUID(), siteType);
            var ward3 = ward("Ward 3 " + UUID.randomUUID(), departmentType);
            ruleWithId("00000000-0000-0000-0000-00000000b001", List.of(), List.of(site.getId()), "ALWAYS");
            var forWard = ruleWithId("ffffffff-ffff-ffff-ffff-ffffffffb002", List.of(), List.of(ward3.getId()),
                    "DONT_REPORT");
            orderedFrom(site);
            orderedFrom(ward3);
            var run = start(isolate);
            enter(run, "4");
            assertEquals(forWard.getId(), agent(run, drugB).getReportRuleId());
            return null;
        });
    }

    @Test
    public void aRuleThatWouldTieWithAnotherAtTheSameWardIsRefused() {
        withLocationTypes((siteType, departmentType) -> {
            var ward3 = ward("Ward 3 " + UUID.randomUUID(), departmentType);
            var first = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
            first.locationIds = List.of(ward3.getId());
            reportingRules.saveWithoutGroupConflict(first, writer);
            em.flush();
            var second = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
            second.locationIds = List.of(ward3.getId());
            assertEquals("REPORTING_RULE_TIE", assertThrows(IllegalArgumentException.class,
                    () -> reportingRules.saveWithoutGroupConflict(second, writer)).getMessage());
            return null;
        });
    }

    @Test
    public void previewForAWardAppliesTheRuleForItsSiteLikeAnOrderFromThatWard() {
        withLocationTypes((siteType, departmentType) -> {
            var site = ward("Hospital A " + UUID.randomUUID(), siteType);
            var ward3 = organizationService.get(ward("Ward 3 " + UUID.randomUUID(), departmentType).getId());
            ward3.setOrganization(site);
            organizationService.update(ward3);
            em.flush();
            var forSite = ruleWithId("00000000-0000-0000-0000-00000000c001", List.of(), List.of(site.getId()),
                    "DONT_REPORT");
            var request = new org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm();
            request.organismId = reference.organism().getId();
            request.locationId = ward3.getId();
            request.readings = List.of(previewReading(drugB, "SUSCEPTIBLE"));
            assertEquals(forSite.getId(), ast.previewReportingRules(request).rows.get(0).reportRuleId);
            return null;
        });
    }

    @Test
    public void aRuleKeepsAWardThatWasDeactivatedWhenItIsEdited() {
        withLocationTypes((siteType, departmentType) -> {
            var ward3 = ward("Ward 3 " + UUID.randomUUID(), departmentType);
            var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
            form.locationIds = List.of(ward3.getId());
            var saved = reportingRules.save(form, writer);
            em.flush();
            var closed = organizationService.get(ward3.getId());
            closed.setIsActive("N");
            organizationService.update(closed);
            em.flush();

            var edit = reportingRules.getRules().stream().filter(r -> saved.getId().equals(r.id)).findFirst()
                    .orElseThrow();
            edit.reportBehavior = "ALWAYS";
            reportingRules.save(edit, writer);
            em.flush();

            var after = reportingRules.getRules().stream().filter(r -> saved.getId().equals(r.id)).findFirst()
                    .orElseThrow();
            assertEquals(List.of(ward3.getId()), after.locationIds);
            assertEquals(List.of(ward3.getOrganizationName()), after.locationNames);
            return null;
        });
    }

    private org.openelisglobal.organization.valueholder.Organization ward(String name, String typeId) {
        var ward = new org.openelisglobal.organization.valueholder.Organization();
        ward.setOrganizationName(name);
        ward.setIsActive("Y");
        ward.setMlsSentinelLabFlag("N");
        ward.setSysUserId(writer);
        organizationService.insert(ward);
        organizationService.linkOrganizationAndType(ward, typeId);
        em.flush();
        em.clear();
        return ward;
    }

    private org.openelisglobal.requester.valueholder.SampleRequester orderedFrom(
            org.openelisglobal.organization.valueholder.Organization ward) {
        var requester = new org.openelisglobal.requester.valueholder.SampleRequester();
        requester.setSampleId(Long.parseLong(c.getSampleId()));
        requester.setRequesterId(ward.getId());
        requester.setRequesterTypeId(
                org.openelisglobal.common.services.TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        requester.setSysUserId(writer);
        sampleRequesters.insert(requester);
        em.flush();
        return requester;
    }

    @Test
    public void dontReportRuleLeavesTheDrugUntickedButKeepsItForWhonet() {
        var dontReport = reportingRule(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        var run = start(isolate);
        enter(run, "4");
        assertFalse(agent(run, drugB).isReported());
        assertEquals(dontReport.getId(), agent(run, drugB).getReportRuleId());
        assertEquals("DONT_REPORT", agent(run, drugB).getReportBehavior());
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();
        assertEquals(List.of(reference.antibiotic().getId()), reports.preview(c.getId()).isolates.get(0)
                .susceptibilities().stream().map(r -> r.antibioticId()).toList());
        assertTrue(readings.getSelectedByRunIds(List.of(run.getId())).stream()
                .anyMatch(r -> drugB.equals(r.getAntibioticId())));
    }

    @Test
    public void sampleTypeRuleBeatsAnySampleTypeRule() {
        groupOrganism("Enterobacterales");
        reportingRule(null, "Enterobacterales", List.of(), "DONT_REPORT");
        reportingRule(null, "Enterobacterales", List.of(sampleTypeId), "ALWAYS");
        assertTrue(agent(start(isolate), drugB).isReported());
    }

    @Test
    public void ruleForAnotherSampleTypeDoesNotApply() {
        groupOrganism("Enterobacterales");
        reportingRule(null, "Enterobacterales", List.of(), "DONT_REPORT");
        reportingRule(null, "Enterobacterales", List.of(fixtures.createTypeOfSample().getId()), "ALWAYS");
        assertFalse(agent(start(isolate), drugB).isReported());
    }

    @Test
    public void organismRuleBeatsGroupRule() {
        groupOrganism("Enterobacterales");
        reportingRule(null, "Enterobacterales", List.of(), "DONT_REPORT");
        reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
        assertTrue(agent(start(isolate), drugB).isReported());
    }

    @Test
    public void indicationRuleAppliesOnlyToRunsWithThatIndication() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        form.clinicalContext = "NON_MENINGITIS";
        reportingRules.save(form, writer);
        assertTrue(agent(start(isolate), drugB).isReported());
    }

    @Test
    public void editingARuleUpdatesUnreleasedRunsButNotHandChangedTicksAndKeepsHistory() {
        var saved = reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
        var run = start(isolate);
        var other = start(isolate("ISO-2"));
        ast.setReported(other.getId(), drugB, true, writer);
        var edit = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        edit.id = saved.getId();
        reportingRules.save(edit, validator);
        assertFalse(agent(run, drugB).isReported());
        assertTrue(agent(other, drugB).isReported());
        var history = reportingRules.getHistory(saved.getId());
        assertEquals(2, history.size());
        assertEquals(validator, history.get(0).changedBy);
        assertTrue(history.get(0).before.contains("ALWAYS"));
        assertTrue(history.get(0).after.contains("DONT_REPORT"));
        assertNull(history.get(1).before);
    }

    @Test
    public void reportingRuleTargetsAnOrganismOrAGroupNotBoth() {
        assertThrows(IllegalArgumentException.class,
                () -> reportingRule(reference.organism().getId(), "Enterobacterales", List.of(), "ALWAYS"));
        assertThrows(IllegalArgumentException.class,
                () -> reportingRule(reference.organism().getId(), null, List.of(), "SOMETIMES"));
    }

    @Test
    public void reportingRulesRecordWhichStandardTheyWereWrittenFor() {
        assertEquals("EUCAST", reportingRules.saveSettings("EUCAST", writer).writtenFor);
        em.flush();
        em.clear();
        assertEquals("EUCAST", reportingRules.getSettings().writtenFor);
        assertThrows(IllegalArgumentException.class, () -> reportingRules.saveSettings("WHONET", writer));
    }

    @Test
    public void listedRulesCarryDisplayNames() {
        reportingRule(reference.organism().getId(), null, List.of(sampleTypeId), "ALWAYS");
        var listed = reportingRules.getRules().get(0);
        assertEquals("Second agent", listed.antibioticName);
        assertEquals(reference.organism().getDisplayName(), listed.organismName);
        assertEquals(1, listed.sampleTypeNames.size());
    }

    @Test
    public void ruleHistoryNamesWhoChangedIt() {
        var saved = reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
        assertTrue(reportingRules.getHistory(saved.getId()).get(0).changedByName.contains(Constants.ROLE_RESULTS));
    }

    @Test
    public void resetAfterARuleChangeUsesTheNewRule() {
        var saved = reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
        var run = start(isolate);
        ast.setReported(run.getId(), drugB, true, writer);
        var edit = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        edit.id = saved.getId();
        reportingRules.save(edit, writer);
        assertTrue(agent(run, drugB).isReported());
        assertEquals("DONT_REPORT", agent(run, drugB).getReportBehavior());
        ast.resetReportDefaults(isolate, writer);
        assertFalse(agent(run, drugB).isReported());
    }

    @Test
    public void blankReportDefaultIsRejectedNotACrash() {
        assertThrows(IllegalArgumentException.class,
                () -> reportingRule(reference.organism().getId(), null, List.of(), ""));
        assertThrows(IllegalArgumentException.class,
                () -> reportingRule(reference.organism().getId(), null, List.of(), null));
    }

    @Test
    public void blankWrittenForClearsTheSetting() {
        reportingRules.saveSettings("EUCAST", writer);
        assertNull(reportingRules.saveSettings("", writer).writtenFor);
        em.flush();
        em.clear();
        assertNull(reportingRules.getSettings().writtenFor);
    }

    @Test
    public void savingAnUnchangedRuleAddsNoHistory() {
        var saved = reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
        var same = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        same.id = saved.getId();
        reportingRules.save(same, writer);
        assertEquals(1, reportingRules.getHistory(saved.getId()).size());
    }

    @Test
    public void leavingCascadeDropsItsCondition() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "CASCADE");
        form.cascadeCondition = "Report if ceftriaxone is resistant";
        form.addAutomatically = true;
        var saved = reportingRules.save(form, writer);
        form.id = saved.getId();
        form.reportBehavior = "ALWAYS";
        var report = reportingRules.save(form, writer);
        assertNull(report.getCascadeCondition());
        assertFalse(report.isAddAutomatically());
    }

    @Test
    public void equallySpecificReportingRulesResolveByWhatTheySayNotByTheirIds() {
        ruleWithId("00000000-0000-0000-0000-000000000000", "DONT_REPORT");
        var always = ruleWithId("ffffffff-ffff-ffff-ffff-ffffffffffff", "ALWAYS");
        var run = start(isolate);
        assertEquals(always.getId(), agent(run, drugB).getReportRuleId());
        assertTrue(agent(run, drugB).isReported());
    }

    @Test
    public void reportingRulesForTwoGroupsOfTheOrganismResolveByGroupName() {
        groupOrganism("Tie group A");
        groupOrganism("Tie group B");
        groupRuleWithId("00000000-0000-0000-0000-000000000000", "Tie group B", "ALWAYS");
        var groupA = groupRuleWithId("ffffffff-ffff-ffff-ffff-ffffffffffff", "Tie group A", "DONT_REPORT");
        var run = start(isolate);
        assertEquals(groupA.getId(), agent(run, drugB).getReportRuleId());
        assertFalse(agent(run, drugB).isReported());
    }

    @Test
    public void expertRulesForTwoGroupsOfTheOrganismResolveByGroupName() {
        groupOrganism("Tie group A");
        groupOrganism("Tie group B");
        expertRuleWithId("00000000-0000-0000-0000-000000000000", "Tie group B", "CLSI", 1);
        var groupA = expertRuleWithId("ffffffff-ffff-ffff-ffff-ffffffffffff", "Tie group A", "EUCAST", 2);
        var reading = readings.get(enter(start(isolate), "4").get(1).getId()).orElseThrow();
        assertEquals(groupA.getId(), reading.getOverrideRuleId());
        assertEquals(Integer.valueOf(2), reading.getOverrideRuleVersion());
    }

    @Test
    public void expertRulesForTheSameGroupResolveBySource() {
        groupOrganism("Tie group A");
        expertRuleWithId("00000000-0000-0000-0000-000000000000", "Tie group A", "EUCAST", 1);
        var clsi = expertRuleWithId("ffffffff-ffff-ffff-ffff-ffffffffffff", "Tie group A", "CLSI", 2);
        var reading = readings.get(enter(start(isolate), "4").get(1).getId()).orElseThrow();
        assertEquals(clsi.getId(), reading.getOverrideRuleId());
        assertEquals(Integer.valueOf(2), reading.getOverrideRuleVersion());
    }

    @Test
    public void aRuleEditThatChangesTicksRecordsOneActivityPerCase() {
        var saved = reportingRule(reference.organism().getId(), null, List.of(), "ALWAYS");
        start(isolate);
        start(isolate("ISO-2"));
        var edit = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        edit.id = saved.getId();
        reportingRules.save(edit, validator);
        em.flush();
        assertEquals(1, activities.getByCaseId(c.getId()).stream()
                .filter(a -> MicroCaseActivityType.REPORT_CHOICE_CHANGED.name().equals(a.getActivityType())).count());
    }

    @Test
    public void reidentifyingTheIsolateReappliesTheReportingRules() {
        var acinetobacter = fixtures.createOrganism("Acinetobacter " + UUID.randomUUID(), "ACB", null);
        reportingRule(acinetobacter.getId(), null, List.of(), "DONT_REPORT");
        var run = start(isolate);
        assertTrue(agent(run, drugB).isReported());
        isolateService.updateIdentification(isolate, acinetobacter.getId(), null,
                MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, MicroIsolateIdentificationStatus.CONFIRMED,
                fixtures.createMethodId(), null, "Corrected identification",
                new Timestamp(System.currentTimeMillis() - 1000), validator);
        assertFalse(agent(run, drugB).isReported());
        assertEquals("DONT_REPORT", agent(run, drugB).getReportBehavior());
    }

    private MicroReportingRule ruleWithId(String id, String reportBehavior) {
        var rule = new MicroReportingRule();
        rule.setId(id);
        rule.setAntibioticId(drugB);
        rule.setOrganismId(reference.organism().getId());
        rule.setReportBehavior(reportBehavior);
        em.persist(rule);
        em.flush();
        return rule;
    }

    private MicroReportingRule groupRuleWithId(String id, String group, String reportBehavior) {
        var rule = ruleWithId(id, reportBehavior);
        rule.setOrganismId(null);
        rule.setOrganismGroup(group);
        em.flush();
        return rule;
    }

    private MicroInterpretationRule expertRuleWithId(String id, String group, String source, int version) {
        var rule = new MicroInterpretationRule();
        rule.setId(id);
        rule.setAntibioticId(drugB);
        rule.setOrganismGroup(group);
        rule.setInterpretation("RESISTANT");
        rule.setSource(source);
        rule.setVersion(version);
        em.persist(rule);
        em.flush();
        return rule;
    }

    @Test
    public void ruleNoteWhenResistantPrintsUnderAResistantDrugOnly() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "Consider meropenem for this resistant isolate";
        form.noteWhen = "WHEN_R";
        reportingRules.save(form, writer);
        var resistant = start(isolate);
        var resistantReadings = enter(resistant, "64");
        ast.reviewRun(resistant.getId(), validator);
        var susceptible = start(isolate("ISO-2"));
        enter(susceptible, "4");
        ast.reviewRun(susceptible.getId(), validator);
        em.flush();
        em.clear();
        var notes = reports.preview(c.getId()).notes.stream().filter(n -> n.fromRule()).toList();
        assertEquals(1, notes.size());
        assertEquals("Consider meropenem for this resistant isolate", notes.get(0).text());
        assertEquals("DRUG", notes.get(0).targetType());
        assertEquals(resistantReadings.get(1).getId(), notes.get(0).targetId());
    }

    @Test
    public void ruleNoteIsNotPrintedForAnUntickedDrug() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        form.note = "Not printed";
        form.noteWhen = "ALWAYS";
        reportingRules.save(form, writer);
        var run = start(isolate);
        enter(run, "64");
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();
        assertTrue(reports.preview(c.getId()).notes.stream().noneMatch(n -> n.fromRule()));
    }

    @Test
    public void ruleNoteFollowsItsRuleAndShowsOnTheRunDrug() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "First wording";
        form.noteWhen = "ALWAYS";
        var saved = reportingRules.save(form, writer);
        var run = start(isolate);
        enter(run, "4");
        form.id = saved.getId();
        form.note = "Second wording";
        reportingRules.save(form, writer);
        em.flush();
        em.clear();
        var drug = astResponses.toRunFormWithReadings(runs.get(run.getId()).orElseThrow()).orderedAntibiotics.stream()
                .filter(a -> drugB.equals(a.antibioticId)).findFirst().orElseThrow();
        assertEquals("Second wording", drug.ruleNote);
    }

    @Test
    public void ruleForAGroupTheLaboratoryHasNotDefinedIsRejected() {
        String group = "No such group " + java.util.UUID.randomUUID();
        assertEquals("REPORTING_RULE_GROUP_INVALID",
                assertThrows(IllegalArgumentException.class,
                        () -> reportingRules.save(reportingRuleForm(null, group, List.of(), "DONT_REPORT"), writer))
                        .getMessage());
        assertEquals("INTERPRETATION_RULE_GROUP_INVALID",
                assertThrows(IllegalArgumentException.class, () -> alwaysResistant(null, group)).getMessage());

        groupOrganism(group);
        var rule = reportingRule(null, group, List.of(), "DONT_REPORT");
        reference.organism().getLabGroups().remove(group);
        organisms.update(reference.organism());
        em.flush();
        var deactivate = reportingRuleForm(null, group, List.of(), "DONT_REPORT");
        deactivate.id = rule.getId();
        deactivate.active = false;
        assertFalse(reportingRules.save(deactivate, writer).isActive());
    }

    @Test
    public void ruleNoteNeedsAKnownCondition() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "Sometimes";
        form.noteWhen = "SOMETIMES";
        assertEquals("REPORTING_RULE_NOTE_WHEN_INVALID",
                assertThrows(IllegalArgumentException.class, () -> reportingRules.save(form, writer)).getMessage());
        form.noteWhen = null;
        assertEquals("REPORTING_RULE_NOTE_WHEN_INVALID",
                assertThrows(IllegalArgumentException.class, () -> reportingRules.save(form, writer)).getMessage());
    }

    @Test
    public void releasedCaseShowsNoCurrentRuleNote() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "Current wording";
        form.noteWhen = "ALWAYS";
        reportingRules.save(form, writer);
        var run = start(isolate);
        enter(run, "4");
        c.setFinalReleaseState("FINAL_RELEASED");
        cases.update(c);
        em.flush();
        em.clear();
        var drug = astResponses.toRunFormWithReadings(runs.get(run.getId()).orElseThrow()).orderedAntibiotics.stream()
                .filter(a -> drugB.equals(a.antibioticId)).findFirst().orElseThrow();
        assertNull(drug.ruleNote);
    }

    @Test
    public void ruleNotePrintsWithoutAnAuthor() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "Interpret with the clinical picture";
        form.noteWhen = "ALWAYS";
        reportingRules.save(form, writer);
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();
        assertTrue(MicroPatientReportRows.of(reports.preview(c.getId())).stream()
                .anyMatch(row -> "Interpret with the clinical picture".equals(row.getText())));
    }

    @Test
    public void ruleNoteLongerThanAThousandCharactersIsRejected() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "x".repeat(1001);
        form.noteWhen = "ALWAYS";
        var rejected = assertThrows(IllegalArgumentException.class, () -> reportingRules.save(form, writer));
        assertEquals("REPORTING_RULE_NOTE_TOO_LONG", rejected.getMessage());
    }

    @Test
    public void ruleTurnedOffAfterReleaseShowsNoNoteOnAnAmendment() {
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "ALWAYS");
        form.note = "Old advice";
        form.noteWhen = "ALWAYS";
        var saved = reportingRules.save(form, writer);
        var run = start(isolate);
        enter(run, "4");
        ast.reviewRun(run.getId(), validator);
        c.setFinalReleaseState("FINAL_RELEASED");
        cases.update(c);
        em.flush();
        form.id = saved.getId();
        form.active = false;
        reportingRules.save(form, writer);
        c.setFinalReleaseState("AMENDMENT_IN_PROGRESS");
        cases.update(c);
        em.flush();
        em.clear();
        assertTrue(reports.preview(c.getId()).notes.stream().noneMatch(n -> n.fromRule()));
        var drug = astResponses.toRunFormWithReadings(runs.get(run.getId()).orElseThrow()).orderedAntibiotics.stream()
                .filter(a -> drugB.equals(a.antibioticId)).findFirst().orElseThrow();
        assertNull(drug.ruleNote);
    }

    @Test
    public void anAlwaysResistantRuleStartsAtVersionOneAndEachChangeAddsAVersionToItsHistory() {
        var rule = alwaysResistant(reference.organism().getId(), null);
        assertEquals(1, rule.getVersion());

        var form = interpretationRules.getRules().stream().filter(r -> rule.getId().equals(r.id)).findFirst()
                .orElseThrow();
        form.source = "EUCAST expected phenotypes 2026";
        interpretationRules.save(form, writer);
        interpretationRules.save(form, writer);
        em.flush();

        assertEquals(Integer.valueOf(2), interpretationRules.getRules().stream().filter(r -> rule.getId().equals(r.id))
                .findFirst().orElseThrow().version);
        var history = interpretationRules.getHistory(rule.getId());
        assertEquals(List.of(2, 1), history.stream().map(h -> h.revision).toList());
        assertNull(history.get(1).before);
        assertTrue(history.get(0).before.contains("EUCAST expected phenotypes\""));
        assertTrue(history.get(0).after.contains("EUCAST expected phenotypes 2026"));
    }

    @Test
    public void aReadingAnAlwaysResistantRuleForcesRecordsTheRuleVersion() {
        var rule = alwaysResistant(reference.organism().getId(), null);
        var form = interpretationRules.getRules().stream().filter(r -> rule.getId().equals(r.id)).findFirst()
                .orElseThrow();
        form.source = "EUCAST expected phenotypes 2026";
        interpretationRules.save(form, writer);
        em.flush();
        var run = start(isolate);

        var reading = readings.get(enter(run, "4").get(1).getId()).orElseThrow();

        assertEquals(Integer.valueOf(2), reading.getOverrideRuleVersion());
        assertTrue(reading.getOverrideReason(), reading.getOverrideReason().endsWith("(v2)"));
        var event = ast.getOverrideHistoryForRun(run.getId()).stream().filter(e -> reading.getId().equals(e.readingId))
                .findFirst().orElseThrow();
        assertEquals(Integer.valueOf(2), event.ruleVersion);
    }

    @Test
    public void alwaysResistantRuleOverridesAMeasuredSusceptibleReadingAndBlocksReviewUntilChecked() {
        var rule = alwaysResistant(reference.organism().getId(), null);
        var run = start(isolate);
        var entered = enter(run, "4");
        var reading = readings.get(entered.get(1).getId()).orElseThrow();
        assertEquals("SUSCEPTIBLE", reading.getInterpretation());
        assertEquals("RESISTANT", reading.getOverrideInterpretation());
        assertEquals(rule.getId(), reading.getOverrideRuleId());
        var blocked = assertThrows(MicroAstConflictException.class, () -> ast.reviewRun(run.getId(), validator));
        assertEquals("AST_INTRINSIC_RESISTANCE_UNVERIFIED", blocked.getMessage());
        ast.acknowledgeAnalyzerFlags(run.getId(), "Identification confirmed", validator);
        ast.reviewRun(run.getId(), validator);
        em.flush();
        em.clear();
        var printed = reports.preview(c.getId()).isolates.get(0).susceptibilities().stream()
                .filter(r -> drugB.equals(r.antibioticId())).findFirst().orElseThrow();
        assertEquals("RESISTANT", printed.interpretation());
    }

    @Test
    public void ruleOverrideIsRecordedAsAnExpertRuleInTheOverrideHistory() {
        var rule = alwaysResistant(reference.organism().getId(), null);
        var run = start(isolate);
        enter(run, "4");
        var history = ast.getOverrideHistoryForRun(run.getId());
        assertEquals(1, history.size());
        assertEquals(rule.getId(), history.get(0).ruleId);
    }

    @Test
    public void validatorCanRevertAnExpertRuleOverride() {
        alwaysResistant(reference.organism().getId(), null);
        var run = start(isolate);
        var entered = enter(run, "4");
        ast.revertOverride(entered.get(1).getId(), "Confirmed susceptible by the reference laboratory", validator);
        em.flush();
        em.clear();
        var reading = readings.get(entered.get(1).getId()).orElseThrow();
        assertNull(reading.getOverrideInterpretation());
        assertNull(reading.getOverrideRuleId());
        assertNull(reading.getOverrideRuleVersion());
    }

    @Test
    public void reapplyingRulesAfterTheOrganismChangedRevertsTheRuleOverrideNamingItsVersion() {
        var escherichia = fixtures.createOrganism("Escherichia " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        alwaysResistant(reference.organism().getId(), null);
        var run = start(isolate);
        var reading = enter(run, "4").get(1);
        var changed = isolates.get(isolate).orElseThrow();
        changed.setOrganismId(escherichia.getId());
        isolates.update(changed);
        em.flush();

        ast.reapplyRulesForIsolate(isolate, validator);
        em.flush();
        em.clear();

        assertNull(readings.get(reading.getId()).orElseThrow().getOverrideRuleVersion());
        var revert = ast.getOverrideHistoryForRun(run.getId()).stream()
                .filter(e -> reading.getId().equals(e.readingId) && "REVERT".equals(e.action)).findFirst()
                .orElseThrow();
        assertEquals(Integer.valueOf(1), revert.ruleVersion);
    }

    @Test
    public void groupRuleOverridesASusceptibleReadingButLeavesAResistantOneAlone() {
        groupOrganism("Enterobacterales");
        alwaysResistant(null, "Enterobacterales");
        var susceptible = enter(start(isolate), "4");
        assertEquals("RESISTANT", readings.get(susceptible.get(1).getId()).orElseThrow().getOverrideInterpretation());
        var resistantRun = start(isolate("ISO-2"));
        var resistant = enter(resistantRun, "64");
        assertNull(readings.get(resistant.get(1).getId()).orElseThrow().getOverrideInterpretation());
        ast.reviewRun(resistantRun.getId(), validator);
    }

    @Test
    public void anOrganismInTwoLabGroupsGetsTheRulesOfBoth() {
        groupOrganism("Klebsiella spp.");
        groupOrganism("Enterobacterales non-ESCPPM");
        var cascade = cascadeFor("Enterobacterales non-ESCPPM");
        alwaysResistantOn(reference.antibiotic().getId(), "Klebsiella spp.");

        var result = previewFor(reference.organism().getId());

        assertEquals(cascade.getId(), row(result, drugB).reportRuleId);
        assertEquals("CASCADE", row(result, drugB).reportBehavior);
        assertEquals("RESISTANT", row(result, reference.antibiotic().getId()).interpretation);
    }

    @Test
    public void anOrganismOnlyInTheSharedGroupDoesNotGetTheOtherGroupsAlwaysResistantRule() {
        groupOrganism("Klebsiella spp.");
        groupOrganism("Enterobacterales non-ESCPPM");
        var coli = new MicroOrganism();
        coli.setDisplayName("Escherichia coli " + UUID.randomUUID().toString().substring(0, 8));
        coli.setWhonetCode("E" + UUID.randomUUID().toString().substring(0, 7));
        coli.getLabGroups().add("Enterobacterales non-ESCPPM");
        organisms.insert(coli);
        var cascade = cascadeFor("Enterobacterales non-ESCPPM");
        alwaysResistantOn(reference.antibiotic().getId(), "Klebsiella spp.");

        var result = previewFor(coli.getId());

        assertEquals(cascade.getId(), row(result, drugB).reportRuleId);
        assertEquals("SUSCEPTIBLE", row(result, reference.antibiotic().getId()).interpretation);
        assertNull(row(result, reference.antibiotic().getId()).expertRule);
    }

    @Test
    public void theAstRulesPageRefusesAGroupRuleThatDisagreesForAnOrganismInBothGroups() throws Exception {
        String first = "Group A " + UUID.randomUUID();
        String second = "Group B " + UUID.randomUUID();
        groupOrganism(first);
        groupOrganism(second);
        reportingRule(null, first, List.of(), "DONT_REPORT");

        assertEquals(200, postReportingRule(second, "DONT_REPORT"));
        assertEquals(400, postReportingRule(second, "ALWAYS"));
    }

    private int postReportingRule(String organismGroup, String reportBehavior) throws Exception {
        var session = new org.openelisglobal.login.valueholder.UserSessionData();
        session.setSytemUserId(Integer.parseInt(writer));
        return mockMvc
                .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/rest/microbiology/admin/reporting-rules")
                        .requestAttr(org.openelisglobal.common.action.IActionConstants.USER_SESSION_DATA, session)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(new com.fasterxml.jackson.databind.ObjectMapper()
                                .writeValueAsString(reportingRuleForm(null, organismGroup, List.of(), reportBehavior))))
                .andReturn().getResponse().getStatus();
    }

    @Test
    public void aRuleForThePackagesOrganismGroupAloneNoLongerApplies() {
        groupOrganism("Enterobacterales");
        reportingRule(null, "Enterobacterales", List.of(), "DONT_REPORT");
        alwaysResistant(null, "Enterobacterales");
        reference.organism().getLabGroups().remove("Enterobacterales");
        reference.organism().setOrganismGroup("Enterobacterales");
        organisms.update(reference.organism());
        em.flush();

        assertTrue(agent(start(isolate), drugB).isReported());
        var result = previewFor(reference.organism().getId());
        assertNull(row(result, drugB).reportRuleId);
        assertEquals("SUSCEPTIBLE", row(result, drugB).interpretation);
    }

    @Test
    public void aBreakpointRuleForALabGroupInterpretsAReadingOnAnOrganismInThatGroup() {
        String drug = thirdPanelDrug();
        groupBreakpoint(drug, "Lab rods");
        groupOrganism("Lab rods");

        var reading = ast.recordReading(start(isolate).getId(), drug, new BigDecimal("4"), writer);

        assertEquals("SUSCEPTIBLE", reading.getInterpretation());
    }

    @Test
    public void aBreakpointRuleForTheOrganismsReferenceGroupAloneDoesNotApply() {
        String drug = thirdPanelDrug();
        groupBreakpoint(drug, reference.organism().getOrganismGroup());

        var reading = ast.recordReading(start(isolate).getId(), drug, new BigDecimal("4"), writer);

        assertEquals("NO_BREAKPOINT", reading.getInterpretation());
    }

    @Test
    public void aReadingWithNoBreakpointOnAReportedAgentStillBlocksReview() {
        String drug = thirdPanelDrug();
        var run = start(isolate);
        enter(run, "4");
        ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer);
        assertTrue(agent(run, drug).isReported());

        assertEquals("AST_NO_BREAKPOINT_UNRESOLVED",
                assertThrows(MicroAstConflictException.class, () -> ast.reviewRun(run.getId(), validator))
                        .getMessage());
    }

    @Test
    public void aReadingWithNoBreakpointOnAnUnreportedAgentNeedsNoOverrideToReview() {
        String drug = thirdPanelDrug();
        var run = start(isolate);
        enter(run, "4");
        assertEquals("NO_BREAKPOINT",
                ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer).getInterpretation());
        ast.setReported(run.getId(), drug, false, writer);

        ast.reviewRun(run.getId(), validator);

        em.flush();
        em.clear();
        assertEquals("REVIEWED", runs.get(run.getId()).orElseThrow().getStatus());
        assertEquals(List.of(reference.antibiotic().getId(), drugB), reports.preview(c.getId()).isolates.get(0)
                .susceptibilities().stream().map(r -> r.antibioticId()).toList());
    }

    @Test
    public void aReadingWithNoBreakpointCannotBeTickedForTheReportAfterReviewWithoutAnOverride() {
        String drug = thirdPanelDrug();
        var run = start(isolate);
        enter(run, "4");
        ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer);
        ast.setReported(run.getId(), drug, false, writer);
        ast.reviewRun(run.getId(), validator);

        assertEquals("AST_NO_BREAKPOINT_UNRESOLVED",
                assertThrows(MicroAstConflictException.class, () -> ast.setReported(run.getId(), drug, true, validator))
                        .getMessage());
    }

    @Test
    public void aReadingWithNoBreakpointCanBeTickedForTheReportOnceOverridden() {
        String drug = thirdPanelDrug();
        var run = start(isolate);
        enter(run, "4");
        var reading = ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer);
        ast.setReported(run.getId(), drug, false, writer);

        ast.overrideReading(reading.getId(), MicroAstInterpretation.SUSCEPTIBLE, "Local SOP", validator);

        assertTrue(ast.setReported(run.getId(), drug, true, validator).isReported());
    }

    @Test
    public void resetAfterReviewDoesNotTickAReadingWithNoBreakpointOntoThePatientReport() {
        String drug = thirdPanelDrug();
        var run = start(isolate);
        enter(run, "4");
        ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer);
        ast.setReported(run.getId(), drug, false, writer);
        ast.reviewRun(run.getId(), validator);

        ast.resetReportDefaults(isolate, writer);

        em.flush();
        em.clear();
        assertFalse(agent(run, drug).isReported());
        assertEquals(List.of(reference.antibiotic().getId(), drugB), reports.preview(c.getId()).isolates.get(0)
                .susceptibilities().stream().map(r -> r.antibioticId()).toList());
    }

    @Test
    public void resetBeforeReviewTicksAReadingWithNoBreakpointSoReviewStillAsksForAnOverride() {
        String drug = thirdPanelDrug();
        var run = start(isolate);
        enter(run, "4");
        ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer);
        ast.setReported(run.getId(), drug, false, writer);

        ast.resetReportDefaults(isolate, writer);

        assertTrue(agent(run, drug).isReported());
        assertEquals("AST_NO_BREAKPOINT_UNRESOLVED",
                assertThrows(MicroAstConflictException.class, () -> ast.reviewRun(run.getId(), validator))
                        .getMessage());
    }

    @Test
    public void aRuleChangeAfterReviewDoesNotTickAReadingWithNoBreakpointOntoThePatientReport() {
        String drug = thirdPanelDrug();
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "DONT_REPORT");
        form.antibioticId = drug;
        form.id = reportingRules.save(form, writer).getId();
        var run = start(isolate);
        enter(run, "4");
        ast.recordReading(run.getId(), drug, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);

        form.reportBehavior = "ALWAYS";
        reportingRules.save(form, writer);

        em.flush();
        em.clear();
        assertFalse(agent(run, drug).isReported());
        assertEquals(List.of(reference.antibiotic().getId(), drugB), reports.preview(c.getId()).isolates.get(0)
                .susceptibilities().stream().map(r -> r.antibioticId()).toList());
    }

    private void groupBreakpoint(String antibioticId, String group) {
        var rule = new MicroBreakpointRule();
        rule.setStandardId(reference.standard().getId());
        rule.setOrganismGroup(group);
        rule.setAntibioticId(antibioticId);
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(new BigDecimal("8"));
        rule.setResistantValue(new BigDecimal("32"));
        rules.insert(rule);
    }

    @Test
    public void interpretationRuleTargetsAnOrganismOrAGroup() {
        assertThrows(IllegalArgumentException.class, () -> alwaysResistant(null, null));
        assertThrows(IllegalArgumentException.class,
                () -> alwaysResistant(reference.organism().getId(), "Enterobacterales"));
    }

    @Test
    public void expertRuleOverrideIsOnTheCaseTimeline() {
        alwaysResistant(reference.organism().getId(), null);
        enter(start(isolate), "4");
        assertTrue(
                timeline.getTimeline(c.getId()).stream().anyMatch(a -> "AST_READING_OVERRIDDEN".equals(a.activityType)
                        && a.note != null && a.note.startsWith("Expert rule")));
    }

    @Test
    public void aValidatorOverrideReplacesTheExpertRuleOverride() {
        alwaysResistant(reference.organism().getId(), null);
        var run = start(isolate);
        var entered = enter(run, "4");
        ast.overrideReading(entered.get(1).getId(), MicroAstInterpretation.SUSCEPTIBLE,
                "Reference laboratory confirmed susceptible", validator);
        em.flush();
        em.clear();
        assertNull(readings.get(entered.get(1).getId()).orElseThrow().getOverrideRuleId());
        assertNull(readings.get(entered.get(1).getId()).orElseThrow().getOverrideRuleVersion());
        ast.reviewRun(run.getId(), validator);
    }

    @Test
    public void aContradictionAfterTheIdentificationWasConfirmedBlocksReviewAgain() {
        var run = start(isolate);
        enter(run, "4");
        ast.acknowledgeAnalyzerFlags(run.getId(), "Identification confirmed", validator);
        alwaysResistant(reference.organism().getId(), null);
        ast.recordReading(run.getId(), drugB, new BigDecimal("4"), writer);
        var blocked = assertThrows(MicroAstConflictException.class, () -> ast.reviewRun(run.getId(), validator));
        assertEquals("AST_INTRINSIC_RESISTANCE_UNVERIFIED", blocked.getMessage());
    }

    @Test
    public void reidentifyingRetiresTheRunAndTheRepeatGetsTheNewOrganismsRules() {
        var klebsiella = fixtures.createOrganism("Klebsiella " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        alwaysResistant(klebsiella.getId(), null);
        var first = start(isolate);
        var entered = enter(first, "4");
        reidentify(klebsiella.getId());
        assertEquals("RERUN_REQUIRED", runs.get(first.getId()).orElseThrow().getStatus());
        assertNull(readings.get(entered.get(1).getId()).orElseThrow().getOverrideInterpretation());
        var repeat = enter(start(isolate), "4");
        assertEquals("RESISTANT", readings.get(repeat.get(1).getId()).orElseThrow().getOverrideInterpretation());
    }

    @Test
    public void reidentifyingAwayFromTheRulesOrganismLeavesTheRetiredRunsOverride() {
        var escherichia = fixtures.createOrganism("Escherichia " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        var rule = alwaysResistant(reference.organism().getId(), null);
        var first = start(isolate);
        var entered = enter(first, "4");
        reidentify(escherichia.getId());
        assertEquals("RERUN_REQUIRED", runs.get(first.getId()).orElseThrow().getStatus());
        var retired = readings.get(entered.get(1).getId()).orElseThrow();
        assertEquals("RESISTANT", retired.getOverrideInterpretation());
        assertEquals(rule.getId(), retired.getOverrideRuleId());
        var repeat = readings.get(enter(start(isolate), "4").get(1).getId()).orElseThrow();
        assertNull(repeat.getOverrideInterpretation());
        assertNull(repeat.getOverrideRuleId());
    }

    @Test
    public void identifyingAnIsolateWithNoOrganismAppliesTheRulesToItsOpenRun() {
        var klebsiella = fixtures.createOrganism("Klebsiella " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        alwaysResistant(klebsiella.getId(), null);
        var run = start(isolate);
        var entered = enter(run, "4");
        // An amendment revert can restore a null organism while the run survives.
        em.createQuery("update MicroIsolate i set i.organismId = null where i.id = :id").setParameter("id", isolate)
                .executeUpdate();
        em.flush();
        em.clear();
        var status = runs.get(run.getId()).orElseThrow().getStatus();
        reidentify(klebsiella.getId());
        assertEquals(status, runs.get(run.getId()).orElseThrow().getStatus());
        assertEquals("RESISTANT", readings.get(entered.get(1).getId()).orElseThrow().getOverrideInterpretation());
    }

    private void reidentify(String organismId) {
        reidentify(isolate, organismId);
    }

    private void reidentify(String isolateId, String organismId) {
        isolateService.updateIdentification(isolateId, organismId, null,
                MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, MicroIsolateIdentificationStatus.CONFIRMED,
                fixtures.createMethodId(), null, "Corrected identification",
                new Timestamp(System.currentTimeMillis() - 1000), validator);
        em.flush();
        em.clear();
    }

    private MicroInterpretationRule alwaysResistant(String organismId, String organismGroup) {
        var form = new org.openelisglobal.microbiology.form.MicroInterpretationRuleForm();
        form.antibioticId = drugB;
        form.organismId = organismId;
        form.organismGroup = organismGroup;
        form.interpretation = "RESISTANT";
        form.source = "EUCAST expected phenotypes";
        var saved = interpretationRules.save(form, writer);
        em.flush();
        return saved;
    }

    @Test
    public void previewShowsHowEachDrugWouldBeInterpretedAndReported() {
        alwaysResistant(reference.organism().getId(), null);
        var form = reportingRuleForm(reference.organism().getId(), null, List.of(), "SUPPRESS_UNLESS_RESISTANT");
        form.note = "Consider meropenem";
        form.noteWhen = "WHEN_R";
        var rule = reportingRules.save(form, writer);
        var request = new org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm();
        request.organismId = reference.organism().getId();
        request.sampleTypeId = sampleTypeId;
        request.readings = List.of(previewReading(drugB, "SUSCEPTIBLE"),
                previewReading(reference.antibiotic().getId(), "SUSCEPTIBLE"));
        var result = ast.previewReportingRules(request);
        assertEquals(reference.panel().getName(), result.defaultPanelName);
        var expert = result.rows.stream().filter(r -> drugB.equals(r.antibioticId)).findFirst().orElseThrow();
        assertEquals("SUSCEPTIBLE", expert.measured);
        assertEquals("RESISTANT", expert.interpretation);
        assertEquals("Expert rule: " + reference.organism().getDisplayName() + ", Second agent always R (v1)",
                expert.expertRule);
        assertEquals(rule.getId(), expert.reportRuleId);
        assertTrue(expert.reported);
        assertEquals("Consider meropenem", expert.note);
        var plain = result.rows.stream().filter(r -> reference.antibiotic().getId().equals(r.antibioticId)).findFirst()
                .orElseThrow();
        assertEquals("SUSCEPTIBLE", plain.interpretation);
        assertNull(plain.expertRule);
        assertNull(plain.reportRuleId);
        assertTrue(plain.reported);
        assertNull(plain.note);
    }

    @Test
    public void previewIgnoresTheDefaultPanelForAnNtmOrganismAsRealRunsDo() {
        reference.organism().setSusceptibilityProtocol("NTM");
        organisms.update(reference.organism());
        em.flush();
        var result = ast.previewReportingRules(previewOf(thirdPanelDrug()));
        assertNull(result.defaultPanelName);
        assertEquals("ALWAYS", result.rows.get(0).reportBehavior);
        assertTrue(result.rows.get(0).reported);
    }

    private String thirdPanelDrug() {
        var drug = new MicroAntibiotic();
        drug.setDisplayName("Third agent");
        drug.setWhonetCode("C" + UUID.randomUUID().toString().substring(0, 7));
        antibiotics.insert(drug);
        var row = new MicroAstPanelAntibiotic();
        row.setPanelId(reference.panel().getId());
        row.setAntibioticId(drug.getId());
        row.setDisplayOrder(3);
        panelDrugs.insert(row);
        em.flush();
        return drug.getId();
    }

    private org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm previewOf(String antibioticId) {
        var request = new org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm();
        request.organismId = reference.organism().getId();
        request.sampleTypeId = sampleTypeId;
        request.readings = List.of(previewReading(antibioticId, "SUSCEPTIBLE"));
        return request;
    }

    private org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm.Reading previewReading(
            String antibioticId, String interpretation) {
        var reading = new org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm.Reading();
        reading.antibioticId = antibioticId;
        reading.interpretation = interpretation;
        return reading;
    }

    private org.openelisglobal.microbiology.form.MicroReportingRuleForm reportingRuleForm(String organismId,
            String organismGroup, List<String> sampleTypeIds, String reportBehavior) {
        var form = new org.openelisglobal.microbiology.form.MicroReportingRuleForm();
        form.antibioticId = drugB;
        form.organismId = organismId;
        form.organismGroup = organismGroup;
        form.sampleTypeIds = sampleTypeIds;
        form.reportBehavior = reportBehavior;
        return form;
    }

    private MicroReportingRule reportingRule(String organismId, String organismGroup, List<String> sampleTypeIds,
            String reportBehavior) {
        var saved = reportingRules.save(reportingRuleForm(organismId, organismGroup, sampleTypeIds, reportBehavior),
                writer);
        em.flush();
        return saved;
    }

    private void groupOrganism(String group) {
        reference.organism().getLabGroups().add(group);
        organisms.update(reference.organism());
        em.flush();
    }

    private MicroInterpretationRule alwaysResistantOn(String antibioticId, String organismGroup) {
        var form = new org.openelisglobal.microbiology.form.MicroInterpretationRuleForm();
        form.antibioticId = antibioticId;
        form.organismGroup = organismGroup;
        form.interpretation = "RESISTANT";
        form.source = "EUCAST expected phenotypes";
        var saved = interpretationRules.save(form, writer);
        em.flush();
        return saved;
    }

    private MicroReportingRule cascadeFor(String organismGroup) {
        var form = reportingRuleForm(null, organismGroup, List.of(), "CASCADE");
        form.cascadeCondition = "ANY_R CRO";
        var saved = reportingRules.save(form, writer);
        em.flush();
        return saved;
    }

    private org.openelisglobal.microbiology.form.MicroReportingRulePreviewResultForm previewFor(String organismId) {
        var request = new org.openelisglobal.microbiology.form.MicroReportingRulePreviewForm();
        request.organismId = organismId;
        request.sampleTypeId = sampleTypeId;
        request.readings = List.of(previewReading(drugB, "SUSCEPTIBLE"),
                previewReading(reference.antibiotic().getId(), "SUSCEPTIBLE"));
        return ast.previewReportingRules(request);
    }

    private org.openelisglobal.microbiology.form.MicroReportingRulePreviewResultForm.Row row(
            org.openelisglobal.microbiology.form.MicroReportingRulePreviewResultForm result, String antibioticId) {
        return result.rows.stream().filter(r -> antibioticId.equals(r.antibioticId)).findFirst().orElseThrow();
    }

    @Test
    public void aCaseWhoseOnlyAnalysisIsKeptInTheLabHasNothingToReport() {
        var source = fixtures.createSampleWithSampleItem("M6");
        var onlyInternal = new MicroCase();
        onlyInternal.setSampleId(source.getSample().getId());
        onlyInternal.setSampleItemId(source.getId());
        onlyInternal.setLabUnitId(c.getLabUnitId());
        onlyInternal.setCreatedBy(writer);
        cases.insert(onlyInternal);
        var analysis = fixtures.createAnalysis(source, fixtures.createCatalogTest());
        var link = new MicroCaseAnalysis();
        link.setCaseId(onlyInternal.getId());
        link.setAnalysisId(analysis.getId());
        link.setPlacement("INITIAL");
        link.setCaseRole(MicroCaseRole.DIRECT);
        em.persist(link);
        em.find(org.openelisglobal.analysis.valueholder.Analysis.class, analysis.getId()).setIsReportable("N");
        em.flush();
        em.clear();
        assertFalse(readiness.getReadiness(onlyInternal.getId()).blockers.contains("REPORTABLE_WORK_REQUIRED"));

        em.find(org.openelisglobal.test.valueholder.Test.class, analysis.getTest().getId()).setInLabOnly(true);
        em.flush();
        em.clear();
        assertTrue(readiness.getReadiness(onlyInternal.getId()).blockers.contains("REPORTABLE_WORK_REQUIRED"));
    }

    @Test
    public void reidentifyingOutOfThePanelsGroupRetiresItsAssignment() {
        var klebsiella = fixtures.createOrganism("Klebsiella " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        reidentify(klebsiella.getId());
        assertEquals(List.of(reference.panel().getId()),
                assignments.getAssignments(isolate).stream().map(MicroAstPanelAssignment::getPanelId).toList());

        var staphylococcus = fixtures.createOrganism("Staphylococcus " + UUID.randomUUID(), "Staphylococci", null);
        reidentify(staphylococcus.getId());
        assertEquals(List.of(), assignments.getAssignments(isolate));
    }

    @Test
    public void aDefaultAssignmentFollowsTheNewOrganismsDefaultEvenWithoutAPanelGroup() {
        var groupless = panel(null);
        var manual = panel(null);
        reference.organism().setDefaultAstPanelId(groupless.getId());
        organisms.update(reference.organism());
        String id = isolate("ISO-G");
        assignments.assign(id, manual.getId(), writer);
        var klebsiella = fixtures.createOrganism("Klebsiella " + UUID.randomUUID(), "Enterobacterales",
                reference.panel().getId());
        reidentify(id, klebsiella.getId());
        assertEquals(Set.of(reference.panel().getId(), manual.getId()), assignments.getAssignments(id).stream()
                .map(MicroAstPanelAssignment::getPanelId).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    public void reconfirmingTheSameOrganismLeavesItsPanelsAlone() {
        reference.organism().setDefaultAstPanelId(panel("Enterobacterales").getId());
        organisms.update(reference.organism());
        reidentify(reference.organism().getId());
        assertEquals(List.of(reference.panel().getId()),
                assignments.getAssignments(isolate).stream().map(MicroAstPanelAssignment::getPanelId).toList());
    }

    @Test
    public void theWorkspaceNamesTheOrganismsCurrentDefaultPanel() {
        var current = panel("Enterobacterales");
        reference.organism().setDefaultAstPanelId(current.getId());
        organisms.update(reference.organism());
        em.flush();
        em.clear();
        var shown = workspace.get(c.getId(), writer).isolates.stream().filter(i -> i.id().equals(isolate)).findFirst()
                .orElseThrow();
        assertEquals(current.getId(), shown.defaultPanelId());
        assertEquals(List.of(reference.panel().getId()),
                shown.assignments().stream().map(MicroAstWorkspaceForm.Assignment::panelId).toList());
    }

    private MicroAstPanel panel(String organismGroup) {
        var p = new MicroAstPanel();
        p.setName("Panel " + UUID.randomUUID());
        p.setOrganismGroup(organismGroup);
        p.setPublishedAt(new Timestamp(System.currentTimeMillis()));
        p.setPublishedBy(writer);
        panels.insert(p);
        return p;
    }

    @Test
    public void aCancelledRunsAgentsCannotBeTickedForTheReport() {
        var run = start(isolate);
        cancel(run);
        boolean before = agent(run, drugB).isReported();
        assertEquals("AST_RUN_NOT_EDITABLE", assertThrows(MicroAstConflictException.class,
                () -> ast.setReported(run.getId(), drugB, !before, validator)).getMessage());
        assertEquals(before, agent(run, drugB).isReported());
    }

    @Test
    public void aCancelledRunsReportTickChecksRightsBeforeTheRunsStatus() {
        var run = start(isolate);
        cancel(run);
        assertThrows(AccessDeniedException.class, () -> ast.setReported(run.getId(), drugB, false, outsider));
    }

    @Test
    public void aCancelledAnalyzerRunRefusesLateInstrumentResults() {
        var vitek = new org.openelisglobal.analyzer.valueholder.Analyzer();
        vitek.ensureFhirUuid();
        vitek.setName("VITEK " + UUID.randomUUID());
        vitek.setStatus(org.openelisglobal.analyzer.valueholder.Analyzer.AnalyzerStatus.SETUP);
        vitek.setSysUserId("1");
        String analyzerId = analyzers.insert(vitek);
        var run = ast.startRun(new MicroAstRunSetupCommand(isolate, null, reference.standard().getId(), null,
                MicroAstTechnique.VITEK_2, List.of(), null, true, analyzerId, "card-1"), writer);
        cancel(run);
        var late = new MicroAstAnalyzerResultBatch(run.getId(), "late-event", analyzerId, "card-1", null, null, null,
                null, List.of(), null, true, null, null, List.of(),
                List.of(new MicroAstAnalyzerReading(drugB, new BigDecimal("4"), "mg/L", null, null)));
        assertEquals("AST_RUN_NOT_AWAITING_ANALYZER_RESULTS",
                assertThrows(MicroAstConflictException.class, () -> ast.applyAnalyzerResults(late, writer))
                        .getMessage());
        em.flush();
        em.clear();
        assertEquals("CANCELLED", runs.get(run.getId()).orElseThrow().getStatus());
        assertEquals(List.of(), ast.getReadingsForRun(run.getId()));
    }

    @Test
    public void anAnalyzerReadingInTheDoseDependentRangeIsSavedAsSddOnBothSides() {
        var rule = rules.getByStandardId(reference.standard().getId()).stream()
                .filter(r -> drugB.equals(r.getAntibioticId())).findFirst().orElseThrow();
        rule.setSddLowerValue(new BigDecimal("16"));
        rule.setSddUpperValue(new BigDecimal("16"));
        rules.update(rule);
        var vitek = new org.openelisglobal.analyzer.valueholder.Analyzer();
        vitek.ensureFhirUuid();
        vitek.setName("VITEK " + UUID.randomUUID());
        vitek.setStatus(org.openelisglobal.analyzer.valueholder.Analyzer.AnalyzerStatus.SETUP);
        vitek.setSysUserId("1");
        String analyzerId = analyzers.insert(vitek);
        var run = ast.startRun(new MicroAstRunSetupCommand(isolate, null, reference.standard().getId(), null,
                MicroAstTechnique.VITEK_2, List.of(), null, true, analyzerId, "card-1"), writer);
        String sdd = MicroAstInterpretation.SUSCEPTIBLE_DOSE_DEPENDENT.name();

        ast.applyAnalyzerResults(new MicroAstAnalyzerResultBatch(run.getId(), "sdd-event", analyzerId, "card-1", null,
                null, null, null, List.of(), null, true, null, null, List.of(),
                List.of(new MicroAstAnalyzerReading(drugB, new BigDecimal("16"), "mg/L", sdd, null))), writer);
        em.flush();
        em.clear();

        var reading = ast.getReadingsForRun(run.getId()).stream().filter(r -> drugB.equals(r.getAntibioticId()))
                .findFirst().orElseThrow();
        assertEquals(sdd, reading.getInterpretation());
        assertEquals(sdd, reading.getInstrumentInterpretation());
    }

    @Test
    public void runsAndAssignmentsNameTheirPanelVersion() {
        start(isolate);
        em.flush();
        em.clear();
        var shown = workspace.get(c.getId(), writer).isolates.stream().filter(i -> i.id().equals(isolate)).findFirst()
                .orElseThrow();
        String expected = reference.panel().getName() + " v" + reference.panel().getVersionNumber();
        assertEquals(List.of(expected),
                shown.assignments().stream().map(MicroAstWorkspaceForm.Assignment::label).toList());
        assertEquals(expected, shown.runs().getFirst().panelLabel);
    }

    @Test
    public void aRunWithNoStoredPanelVersionIsNamedByItsPanelsVersion() {
        var run = start(isolate);
        em.flush();
        em.createQuery("update MicroAstRun r set r.panelVersion = null where r.id = :id")
                .setParameter("id", run.getId()).executeUpdate();
        em.clear();
        assertEquals(reference.panel().getName() + " v" + reference.panel().getVersionNumber(),
                astResponses.toRunForm(runs.get(run.getId()).orElseThrow()).panelLabel);
    }

    @Test
    public void aWhoCriticalConcentrationLoadedAsConfigurationReadsAtTheConcentrationTested() {
        var run = ast.startRun(isolate, null, criticalConcentrationOfFive("WHO"), null,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), writer);

        assertEquals("SUSCEPTIBLE",
                ast.recordReading(run.getId(), reference.antibiotic().getId(), new BigDecimal("5"), writer)
                        .getInterpretation());
        assertEquals("RESISTANT",
                ast.recordReading(run.getId(), reference.antibiotic().getId(), new BigDecimal("6"), writer)
                        .getInterpretation());
    }

    @Test
    public void theSameCutOffLoadedAsClsiIsStillReadAtTheNextDilution() {
        var run = ast.startRun(isolate, null, criticalConcentrationOfFive("CLSI"), null,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), writer);

        assertEquals("SUSCEPTIBLE",
                ast.recordReading(run.getId(), reference.antibiotic().getId(), new BigDecimal("6"), writer)
                        .getInterpretation());
    }

    @Test
    public void anMgitRunStartedFromTheWorkspaceReadsAtTheWhoCriticalConcentration() {
        var run = startFromWorkspace("MGIT", criticalConcentrationOfFive("WHO"));

        assertEquals("MGIT", run.technique);
        assertEquals("SUSCEPTIBLE",
                ast.recordReading(run.id, reference.antibiotic().getId(), new BigDecimal("5"), writer)
                        .getInterpretation());
        assertEquals("RESISTANT", ast.recordReading(run.id, reference.antibiotic().getId(), new BigDecimal("6"), writer)
                .getInterpretation());
    }

    @Test
    public void aProportionRunReadsAgainstTheCutOffSetForItsMethod() {
        var lj = new MicroBreakpointRuleAdminForm();
        lj.organismId = reference.organism().getId();
        lj.antibioticId = reference.antibiotic().getId();
        lj.method = "LJ";
        lj.breakpointType = "MIC";
        lj.susceptibleValue = new BigDecimal("1");
        lj.resistantValue = new BigDecimal("1");
        lj.resistantInclusive = false;
        lj.units = "mg/L";
        String ljRuleId = breakpointAdminService.saveRule(reference.standard().getId(), null, lj, writer).id;
        var run = startFromWorkspace("LJ", reference.standard().getId());

        var reading = ast.recordReading(run.id, reference.antibiotic().getId(), new BigDecimal("2"), writer);

        assertEquals(ljRuleId, reading.getBreakpointRuleId());
        assertEquals("RESISTANT", reading.getInterpretation());
    }

    private MicroAstRunForm startFromWorkspace(String technique, String standardId) {
        var start = new MicroAstWorkspaceForm.Action();
        start.isolateId = isolate;
        start.action = "start";
        start.technique = technique;
        start.breakpointStandardId = standardId;
        return workspace.act(c.getId(), start, writer, false).isolates.stream().flatMap(i -> i.runs().stream())
                .filter(r -> technique.equals(r.technique)).findFirst().orElseThrow();
    }

    @Test
    public void aCsvRowNamingATechniqueKeepsItAsTheRuleMethod() {
        String standardId = standardFromCsv("WHO", "ETEST,,MIC,1,,,4,mg/L,true,",
                "DISK_DIFFUSION,,ZONE,20,,,17,mm,true,30ug");

        assertEquals(Set.of("ETEST", "DISK_DIFFUSION"), rules.getByStandardId(standardId).stream()
                .map(MicroBreakpointRule::getMethod).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    public void anMgitRunReadsTheMgitCutOffLoadedBesideTheGeneralOne() {
        String standardId = standardFromCsv("WHO", "MIC,,MIC,5,,,5,mg/L,false,", "MGIT,,MIC,1,,,1,mg/L,false,");
        var run = startFromWorkspace("MGIT", standardId);

        assertEquals("RESISTANT", ast.recordReading(run.id, reference.antibiotic().getId(), new BigDecimal("2"), writer)
                .getInterpretation());
    }

    private String criticalConcentrationOfFive(String publisher) {
        return standardFromCsv(publisher, "MIC,,MIC,5,,,5,mg/L,false,");
    }

    private String standardFromCsv(String publisher, String... methodRows) {
        String version = "2024-" + UUID.randomUUID().toString().substring(0, 8);
        String prefix = publisher + "," + version + "," + reference.organism().getDisplayName() + ","
                + antibiotics.get(reference.antibiotic().getId()).orElseThrow().getWhonetCode() + ",";
        StringBuilder csv = new StringBuilder("publisher,version,organism_or_group,antibiotic_whonet_code,method,"
                + "specimen_type_id,breakpoint_type,susceptible_value,intermediate_lower_value,"
                + "intermediate_upper_value,resistant_value,units,resistant_inclusive,disk_content\n");
        for (String row : methodRows) {
            csv.append(prefix).append(row).append('\n');
        }
        breakpointImport.applyConfiguration(csv.toString(), writer);
        var standard = standards.findByAuthorityAndVersion(publisher, version).orElseThrow();
        standard.setIsActive("Y");
        standard.setLifecycleStatus("ACTIVE");
        standards.update(standard);
        return standard.getId();
    }

    private void cancel(MicroAstRun run) {
        var cancel = new MicroAstWorkspaceForm.Action();
        cancel.isolateId = isolate;
        cancel.runId = run.getId();
        cancel.action = "cancel";
        cancel.reason = "Started on the wrong isolate";
        workspace.act(c.getId(), cancel, writer, false);
        em.flush();
    }
}
