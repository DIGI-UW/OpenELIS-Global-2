package org.openelisglobal.microbiology;

import static org.junit.Assert.*;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.hibernate.Hibernate;
import org.junit.*;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.microbiology.service.*;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.referral.action.beanitems.ReferralItem;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

/** Exercises persisted relationships and authorization against PostgreSQL. */
@org.springframework.transaction.annotation.Transactional
public class MicroIsolateWorkspaceIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private MicroBreakpointAdminService breakpointAdminService;
    @Autowired
    private MicroIsolateWorkspaceService workspace;
    @Autowired
    private MicrobiologyCaseAccessService access;
    @Autowired
    private MicroReceivedIsolateService receivedService;
    @Autowired
    private MicroCultureService cultureService;
    @Autowired
    private org.openelisglobal.dictionary.service.DictionaryService dictionaries;
    @Autowired
    private org.openelisglobal.dictionarycategory.service.DictionaryCategoryService dictionaryCategories;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private MicroIsolateDAO isolates;
    @Autowired
    private MicroCaseInoculationDAO cultures;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private MicroIsolateIdentificationEventDAO history;
    @Autowired
    private MicroCaseMembershipService membership;
    @Autowired
    private MicroCaseWorkspaceService caseWorkspace;
    @Autowired
    private MicroCaseAmendmentService amendments;
    @Autowired
    private MicroReportVersionService reports;
    @Autowired
    private MicroCaseReadinessService readiness;
    @Autowired
    private MicroAstService ast;
    @Autowired
    private MicroShippedIsolateFhirService shippedResults;
    @Autowired
    private MicrobiologyReferenceAdminService referenceAdmin;
    @Autowired
    private MicroAstPanelAssignmentService panelAssignments;
    @Autowired
    private MicroAstPanelAssignmentDAO assignmentRows;
    @Autowired
    private MicroAstReportChoiceService reportChoices;
    @Autowired
    private MicroPatientReportService patientReports;
    @Autowired
    private MicroAstWorkspaceService astWorkspace;
    @Autowired
    private MicroAstRunDAO runs;
    @Autowired
    private MicroOrganismDAO organisms;
    @Autowired
    private MicroOrderRoutingService routing;
    @Autowired
    private org.openelisglobal.test.service.TestSectionService units;
    @Autowired
    private org.openelisglobal.sampleitem.service.SampleItemService sampleItems;
    @Autowired
    private org.openelisglobal.typeofsample.service.TypeOfSampleService sampleTypes;
    @Autowired
    private org.openelisglobal.typeofsample.service.TypeOfSampleTestService sampleTests;
    @Autowired
    private org.openelisglobal.test.service.TestService tests;
    @Autowired
    private org.openelisglobal.organization.service.OrganizationService organizations;
    @Autowired
    private org.openelisglobal.analyzer.service.AnalyzerService analyzers;
    @Autowired
    private org.openelisglobal.microbiology.dao.MicroReferringAstResultDAO referringResults;
    @Autowired
    private org.openelisglobal.microbiology.service.MicroReferringResultService referring;
    @Autowired
    private org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService discrepancies;
    @Autowired
    private MicroCaseTimelineService timeline;
    @Autowired
    private org.openelisglobal.requester.service.SampleRequesterService sampleRequesters;
    @Autowired
    private org.openelisglobal.organization.service.OrganizationTypeService organizationTypes;
    @Autowired
    private org.openelisglobal.referral.service.ReferralReasonService reasons;
    @Autowired
    private org.openelisglobal.referral.dao.ReferralDAO referrals;
    @Autowired
    private MicroCaseResultService results;
    @Autowired
    private MicroCaseAnalysisDAO caseAnalyses;
    @Autowired
    private org.openelisglobal.dataexchange.fhir.service.FhirTransformService fhir;
    @Autowired
    private org.openelisglobal.systemuser.service.SystemUserService users;
    @Autowired
    private org.openelisglobal.role.service.RoleService roles;
    @Autowired
    private org.openelisglobal.microbiology.service.MicroCaseNonconformanceService nonconformances;
    @Autowired
    private org.openelisglobal.qaevent.service.NceCategoryService nceCategories;
    @PersistenceContext
    private EntityManager em;
    private MicroCase c;
    private SampleItem source;
    private TypeOfSample isolateType;
    private String writer, validator, outsider, organismA, organismB, method;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        em.clear();
        assertNotEquals(roles.getRoleByName(Constants.ROLE_RESULTS).getId(),
                roles.getRoleByName(Constants.ROLE_VALIDATION).getId());
        var unit = fixtures.createLabUnit();
        writer = actor(unit.getId(), Constants.ROLE_RESULTS);
        validator = actor(unit.getId(), Constants.ROLE_VALIDATION);
        outsider = actor(fixtures.createLabUnit().getId(), Constants.ROLE_VALIDATION);
        source = fixtures.createSampleWithSampleItem("M5");
        source.setTypeOfSample(fixtures.createTypeOfSample());
        sampleItems.update(source);
        isolateType = fixtures.createTypeOfSample();
        isolateType.setMicrobiologyIsolate(true);
        sampleTypes.update(isolateType);
        c = new MicroCase();
        c.setSampleId(source.getSample().getId());
        c.setSampleItemId(source.getId());
        c.setSampleTypeId(source.getTypeOfSampleId());
        c.setLabUnitId(unit.getId());
        c.setCreatedBy(writer);
        cases.insert(c);
        membership.addSample(c.getId(), source.getId(), writer);
        method = fixtures.createMethodId();
        organismA = fixtures.createOrganism("M5 alpha " + UUID.randomUUID(), "M5", null).getId();
        organismB = fixtures.createOrganism("M5 beta " + UUID.randomUUID(), "M5", null).getId();
        em.flush();
    }

    private String actor(String unit, String role) {
        var u = new SystemUser();
        u.setLoginName("M5" + UUID.randomUUID().toString().substring(0, 12));
        u.setFirstName("Isolate" + UUID.randomUUID().toString().substring(0, 8));
        u.setLastName("Operator");
        u.setIsActive("Y");
        u.setIsEmployee("Y");
        u.setSysUserId("1");
        String id = users.insert(u);
        var a = new org.openelisglobal.userrole.valueholder.UserLabUnitRoles();
        a.setId(Integer.valueOf(id));
        var map = new org.openelisglobal.userrole.valueholder.LabUnitRoleMap();
        map.setLabUnit(unit);
        map.setRoles(Set.of(roles.getRoleByName(role).getId()));
        a.setLabUnitRoleMap(Set.of(map));
        em.persist(a);
        return id;
    }

    private MicroCaseInoculation culture(String outcome) {
        return culture(c, source, outcome);
    }

    private MicroCaseInoculation culture(MicroCase target, SampleItem specimen, String outcome) {
        var a = new MicroCaseActivity();
        a.setCaseId(target.getId());
        a.setActivityType("CULTURE_INOCULATED");
        a.setPerformedBy(writer);
        activities.insert(a);
        var row = new MicroCaseInoculation();
        row.setCaseId(target.getId());
        row.setActivityId(a.getId());
        row.setSourceSampleItemId(specimen.getId());
        row.setContainerIdentifier("M5-" + UUID.randomUUID());
        row.setMedia("Stored culture");
        row.setOutcome(outcome);
        row.setPerformedBy(writer);
        cultures.insert(row);
        return row;
    }

    private String pick() {
        return pick(c, source);
    }

    private String pick(MicroCase target, SampleItem specimen) {
        return pick(culture(target, specimen, "GROWTH"));
    }

    private String pick(MicroCaseInoculation culture) {
        var r = new MicroIsolateWorkspaceRequestForm();
        r.cultureId = culture.getId();
        r.gramStain = "Gram negative";
        r.colonyMorphology = "Smooth colonies";
        r.significance = "COLONIZER";
        return workspace.pick(culture.getCaseId(), r, writer).isolates.getLast().id();
    }

    @Test
    public void pickerExcludesUnsetAndFalseOrderability() {
        var allowed = fixtures.createCatalogTest();
        var unset = fixtures.createCatalogTest();
        var disabled = fixtures.createCatalogTest();
        for (var test : List.of(allowed, unset, disabled)) {
            test.setTestSection(units.get(c.getLabUnitId()));
            test.setOrderable(test == allowed ? Boolean.TRUE : test == disabled ? Boolean.FALSE : null);
            tests.update(test);
        }
        em.flush();
        em.clear();
        var ids = workspace.options(c.getId()).tests.stream().map(t -> t.id()).toList();
        assertTrue(ids.contains(allowed.getId()));
        assertFalse(ids.contains(unset.getId()));
        assertFalse(ids.contains(disabled.getId()));
    }

    @Test
    public void theWorkspaceNamesTheOrdersReferringLabAsTheReceivedIsolatesSender() {
        var referringClinic = organizationTypes.getOrganizationTypeByName("referring clinic");
        if (referringClinic == null) {
            referringClinic = new org.openelisglobal.organization.valueholder.OrganizationType();
            referringClinic.setName("referring clinic");
            referringClinic.setSysUserId(writer);
            organizationTypes.insert(referringClinic);
        }
        var tableIds = org.openelisglobal.common.services.TableIdService.getInstance();
        String startupReferringClinic = tableIds.REFERRING_ORG_TYPE_ID;
        tableIds.REFERRING_ORG_TYPE_ID = referringClinic.getId();
        try {
            var lab = new org.openelisglobal.organization.valueholder.Organization();
            lab.setOrganizationName("Referring lab " + UUID.randomUUID());
            lab.setMlsSentinelLabFlag("N");
            lab.setIsActive("Y");
            organizations.insert(lab);
            organizations.linkOrganizationAndType(lab, referringClinic.getId());
            var requester = new org.openelisglobal.requester.valueholder.SampleRequester();
            requester.setSampleId(Long.parseLong(source.getSample().getId()));
            requester.setRequesterId(lab.getId());
            requester.setRequesterTypeId(tableIds.ORGANIZATION_REQUESTER_TYPE_ID);
            requester.setSysUserId(writer);
            sampleRequesters.insert(requester);

            assertEquals(lab.getId(), reload().referringOrganizationId);
            assertEquals(lab.getOrganizationName(), caseWorkspace.get(c.getId(), writer).referringSite);
        } finally {
            tableIds.REFERRING_ORG_TYPE_ID = startupReferringClinic;
        }
    }

    private MicroIsolateWorkspaceForm reload() {
        em.flush();
        em.clear();
        return workspace.get(c.getId(), writer);
    }

    @Test
    public void anIdentificationAndAstDoneAtAReferenceLaboratoryPrintThatLaboratoryOnTheReport() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var r = identification(id, ref.organism().getId());
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-2041";
        workspace.act(c.getId(), id, "identify", r, writer);
        var run = ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                MicroAstTechnique.LEGACY_UNSPECIFIED_MIC, List.of(), null, false, null, null, null, lab.getId(),
                "QM-2041-D"), writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);
        reload();

        var text = MicroPatientReportRows.of(patientReports.preview(c.getId())).stream()
                .map(org.openelisglobal.microbiology.form.MicroPatientReportRow::getText).toList();
        String performedAt = "Performed at " + lab.getOrganizationName() + ", lab number ";
        assertEquals(1, text.stream().filter((performedAt + "QM-2041")::equals).count());
        assertEquals(1, text.stream().filter((performedAt + "QM-2041-D")::equals).count());
        assertTrue(activities.getByCaseId(c.getId()).stream()
                .anyMatch(a -> "AST_RUN_CREATED".equals(a.getActivityType())
                        && a.getStructuredData().contains(lab.getId()) && a.getStructuredData().contains("QM-2041-D")
                        && a.getStructuredData().contains(named(lab))));
    }

    @Test
    public void anAgentRepeatedAtAReferenceLaboratoryIsTheOnlyOneCreditedToThatLaboratory() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        var ciprofloxacin = fixtures.addAntibiotic(ref, "Ciprofloxacin");
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var run = ast.startRun(
                new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, false, null, null, null, null, null),
                writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.recordReading(run.getId(), ciprofloxacin.getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Sent out for confirmation",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(ciprofloxacin.getId()), lab.getId(),
                "QM-2041-R", writer);
        var reading = ast.recordReading(repeat.getId(), ciprofloxacin.getId(), MicroAstMethod.MIC, new BigDecimal("8"),
                writer);
        ast.reviewRun(repeat.getId(), validator);
        reportChoices.select(id, ciprofloxacin.getId(), reading.getId(), "Reference result", validator);
        reload();

        var text = MicroPatientReportRows.of(patientReports.preview(c.getId())).stream()
                .map(org.openelisglobal.microbiology.form.MicroPatientReportRow::getText).filter(Objects::nonNull)
                .toList();
        String performedAt = "Performed at " + lab.getOrganizationName() + ", lab number QM-2041-R";
        assertEquals(List.of(ciprofloxacin.getDisplayName() + ": " + performedAt),
                text.stream().filter(line -> line.contains(performedAt)).toList());
    }

    @Test
    public void aRepeatAstDoneAtAReferenceLaboratoryPrintsThatLaboratoryOnTheReport() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = reviewedRunHere(id, ref, null);
        reportChoices.clear(id);

        String repeatId = repeat(id, run.getId(), lab.getId(), "QM-2041-R");
        ast.recordReading(repeatId, ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("8"), writer);
        ast.reviewRun(repeatId, validator);
        reload();

        var repeat = runs.get(repeatId).orElseThrow();
        assertEquals(lab.getId(), repeat.getPerformingLabId());
        assertEquals("QM-2041-R", repeat.getReferenceLabNumber());
        assertEquals(1, MicroPatientReportRows.of(patientReports.preview(c.getId())).stream()
                .map(org.openelisglobal.microbiology.form.MicroPatientReportRow::getText)
                .filter(("Performed at " + lab.getOrganizationName() + ", lab number QM-2041-R")::equals).count());
        assertTrue(activities.getByCaseId(c.getId()).stream()
                .anyMatch(a -> "AST_RUN_CREATED".equals(a.getActivityType()) && a.getStructuredData().contains(repeatId)
                        && a.getStructuredData().contains("\"performingLabId\":\"" + lab.getId() + "\"")
                        && a.getStructuredData().contains("\"referenceLabNumber\":\"QM-2041-R\"")
                        && a.getStructuredData().contains(named(lab))));
    }

    @Test
    public void aRepeatDoneHereAfterAReferredRunRecordsNoLaboratory() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = reviewedRunHere(id, ref, lab.getId());

        var repeat = runs.get(repeat(id, run.getId(), null, null)).orElseThrow();

        assertNull(repeat.getPerformingLabId());
        assertNull(repeat.getReferenceLabNumber());
    }

    @Test
    public void aRunInvalidatedAndRepeatedAtAReferenceLaboratoryRecordsThatLaboratory() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var run = ast.startRun(
                new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, false, null, null, null, null, null),
                writer);
        em.createQuery("update MicroAstRun set status = 'RESULTS_IN' where id = :id").setParameter("id", run.getId())
                .executeUpdate();
        em.clear();
        var request = new MicroAstWorkspaceForm.Action();
        request.isolateId = id;
        request.action = "invalidate";
        request.runId = run.getId();
        request.reason = "Purity plate mixed";
        request.performingLabId = lab.getId();
        request.referenceLabNumber = "QM-2041-I";

        astWorkspace.act(c.getId(), request, writer, false);

        var replacement = ast.getRunsForIsolate(id).stream().filter(r -> run.getId().equals(r.getSourceRunId()))
                .findFirst().orElseThrow();
        assertEquals(lab.getId(), replacement.getPerformingLabId());
        assertEquals("QM-2041-I", replacement.getReferenceLabNumber());
        assertTrue(activities.getByCaseId(c.getId()).stream()
                .anyMatch(a -> "AST_RUN_INVALIDATED".equals(a.getActivityType())
                        && a.getStructuredData().contains(replacement.getId())
                        && a.getStructuredData().contains("\"performingLabId\":\"" + lab.getId() + "\"")
                        && a.getStructuredData().contains("\"referenceLabNumber\":\"QM-2041-I\"")
                        && a.getStructuredData().contains(named(lab))));
    }

    @Test
    public void anAnalyzerRunReplacedAtAReferenceLaboratoryDoesNotWaitForThisLaboratorysAnalyzer() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var run = ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, true, analyzer(), "CARD-1", null, null, null),
                writer);
        em.createQuery("update MicroAstRun set status = 'RESULTS_IN' where id = :id").setParameter("id", run.getId())
                .executeUpdate();
        em.clear();
        var request = new MicroAstWorkspaceForm.Action();
        request.isolateId = id;
        request.action = "invalidate";
        request.runId = run.getId();
        request.reason = "Purity plate mixed";
        request.performingLabId = lab.getId();

        astWorkspace.act(c.getId(), request, writer, false);

        var replacement = ast.getRunsForIsolate(id).stream().filter(r -> run.getId().equals(r.getSourceRunId()))
                .findFirst().orElseThrow();
        assertEquals("IN_PROGRESS", replacement.getStatus());
        assertNull(replacement.getAnalyzerInstrumentId());
        assertNull(replacement.getAnalyzerCardId());
    }

    @Test
    public void aRunAtAReferenceLaboratoryCannotWaitForThisLaboratorysAnalyzer() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        String instrument = analyzer();

        var refused = assertThrows(IllegalArgumentException.class,
                () -> ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, true, instrument, "CARD-1", null,
                        lab.getId(), "QM-1"), writer));

        assertEquals("AST_REFERRED_RUN_ANALYZER", refused.getMessage());
        assertTrue(ast.getRunsForIsolate(id).isEmpty());
    }

    @Test
    public void aRunAtAReferenceLaboratoryCannotNameThisLaboratorysAnalyzer() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        String instrument = analyzer();

        var refused = assertThrows(IllegalArgumentException.class,
                () -> ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, false, instrument, "CARD-1", null,
                        lab.getId(), "QM-1"), writer));

        assertEquals("AST_REFERRED_RUN_ANALYZER", refused.getMessage());
        assertTrue(ast.getRunsForIsolate(id).isEmpty());
    }

    @Test
    public void anAstEntryWithoutATechniqueAsksForOne() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = reviewedRunHere(id, ref, null);

        for (String action : List.of("start", "repeat", "retest")) {
            var request = new MicroAstWorkspaceForm.Action();
            request.isolateId = id;
            request.action = action;
            request.runId = run.getId();
            request.panelId = ref.panel().getId();
            request.reason = "Subculture grew";
            var refused = assertThrows(IllegalArgumentException.class,
                    () -> astWorkspace.act(c.getId(), request, writer, false));
            assertEquals("AST_TECHNIQUE_REQUIRED", refused.getMessage());
        }
    }

    @Test
    public void anAstEntryWithAnUnknownTechniqueAsksForOne() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var request = new MicroAstWorkspaceForm.Action();
        request.isolateId = id;
        request.action = "start";
        request.panelId = ref.panel().getId();
        request.technique = "BOGUS";

        var refused = assertThrows(IllegalArgumentException.class,
                () -> astWorkspace.act(c.getId(), request, writer, false));
        assertEquals("AST_TECHNIQUE_REQUIRED", refused.getMessage());
    }

    @Test
    public void aRepeatAttemptWithoutAnAttemptTypeIsABadRequest() throws Exception {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = reviewedRunHere(id, ref, null);
        var session = new org.openelisglobal.login.valueholder.UserSessionData();
        session.setSytemUserId(Integer.parseInt(writer));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/rest/microbiology/ast/runs/{runId}/attempts", run.getId())
                .requestAttr(org.openelisglobal.common.action.IActionConstants.USER_SESSION_DATA, session)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Subculture grew\",\"technique\":\"BROTH_MICRODILUTION\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message")
                        .value("attemptType is required"));
    }

    @Test
    public void anAstRunCannotNameAnAnalyzerThatDoesNotExist() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        String missing = String.valueOf(Integer.parseInt(analyzer()) + 1000);

        var refused = assertThrows(IllegalArgumentException.class,
                () -> ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                        MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, true, missing, "CARD-1", null, null,
                        null), writer));

        assertEquals("AST_ANALYZER_NOT_FOUND", refused.getMessage());
        assertTrue(ast.getRunsForIsolate(id).isEmpty());
    }

    @Test
    public void anAstRunCannotNameAnAnalyzerWhoseIdIsNotANumber() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());

        for (String analyzerId : List.of("abc", "99999999999999999999")) {
            var refused = assertThrows(IllegalArgumentException.class,
                    () -> ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(),
                            null, MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, true, analyzerId, "CARD-1",
                            null, null, null), writer));
            assertEquals("AST_ANALYZER_NOT_FOUND", refused.getMessage());
        }
        assertTrue(ast.getRunsForIsolate(id).isEmpty());
    }

    @Test
    public void aRetestFromANonconformanceDoneAtAReferenceLaboratoryRecordsThatLaboratory() {
        String id = pick();
        var lab = laboratory("QMRL");
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = reviewedRunHere(id, ref, null);
        var request = retestRequest(run.getId(), MicroAstTechnique.BROTH_MICRODILUTION.name());
        request.performingLabId = lab.getId();
        request.referenceLabNumber = "QM-2041-T";

        var retest = runs.get(nonconformances.report(c.getId(), request, writer).createdAstRunId()).orElseThrow();

        assertEquals(lab.getId(), retest.getPerformingLabId());
        assertEquals("QM-2041-T", retest.getReferenceLabNumber());
        assertTrue(activities.getByCaseId(c.getId()).stream()
                .anyMatch(a -> "AST_RUN_CREATED".equals(a.getActivityType())
                        && a.getStructuredData().contains(retest.getId())
                        && a.getStructuredData().contains(named(lab))));
    }

    @Test
    public void aRetestFromANonconformanceWithAnUnknownOrMissingTechniqueAsksForOne() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = reviewedRunHere(id, ref, null);

        for (String technique : java.util.Arrays.asList("BOGUS", null)) {
            var refused = assertThrows(IllegalArgumentException.class,
                    () -> nonconformances.report(c.getId(), retestRequest(run.getId(), technique), writer));
            assertEquals("AST_TECHNIQUE_REQUIRED", refused.getMessage());
        }
        assertEquals(1, ast.getRunsForIsolate(id).size());
    }

    @Test
    public void aRetestFromANonconformanceOnALegacyRunKeepsItsUnspecifiedTechnique() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var run = ast.startRun(
                new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                        MicroAstTechnique.LEGACY_UNSPECIFIED_MIC, List.of(), null, false, null, null, null, null, null),
                writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);

        var retest = runs.get(nonconformances.report(c.getId(), retestRequest(run.getId(), run.getTechnique()), writer)
                .createdAstRunId()).orElseThrow();

        assertEquals(MicroAstTechnique.LEGACY_UNSPECIFIED_MIC.name(), retest.getTechnique());
    }

    private org.openelisglobal.microbiology.form.MicroCaseNonconformanceRequestForm retestRequest(String runId,
            String technique) {
        var category = new org.openelisglobal.qaevent.valueholder.NceCategory();
        category.setName("Inoculum preparation");
        category.setActive(true);
        var request = new org.openelisglobal.microbiology.form.MicroCaseNonconformanceRequestForm();
        request.categoryId = String.valueOf(nceCategories.insert(category));
        request.reportingUnitId = Integer.valueOf(c.getLabUnitId());
        request.severity = "MAJOR";
        request.description = "Inoculum density out of range";
        request.disposition = "RETEST";
        request.eventType = "NONCONFORMANCE";
        request.sourceAstRunId = runId;
        request.astTechnique = technique;
        return request;
    }

    private MicroAstRun reviewedRunHere(String isolateId, MicrobiologyTestFixtures.ReferenceData ref, String labId) {
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        var run = ast.startRun(new MicroAstRunSetupCommand(isolateId, ref.panel().getId(), ref.standard().getId(), null,
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), null, false, null, null, null, labId,
                labId == null ? null : "QM-1"), writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);
        return run;
    }

    private String repeat(String isolateId, String runId, String labId, String labNumber) {
        var request = new MicroAstWorkspaceForm.Action();
        request.isolateId = isolateId;
        request.action = "repeat";
        request.runId = runId;
        request.reason = "Subculture grew";
        request.technique = MicroAstTechnique.BROTH_MICRODILUTION.name();
        request.performingLabId = labId;
        request.referenceLabNumber = labNumber;
        astWorkspace.act(c.getId(), request, writer, false);
        return ast.getRunsForIsolate(isolateId).stream().filter(r -> runId.equals(r.getSourceRunId())).findFirst()
                .orElseThrow().getId();
    }

    @Test
    public void reidentifyingAtThisLaboratoryRecordsTheLaboratoryBeforeAndAfter() throws Exception {
        String id = pick();
        var lab = laboratory("QMRL");
        var r = identification(id, organismA);
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-2041";
        workspace.act(c.getId(), id, "identify", r, writer);
        workspace.act(c.getId(), id, "reidentify", identification(id, organismA), validator);
        reload();

        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var recorded = new ArrayList<com.fasterxml.jackson.databind.JsonNode>();
        for (var activity : activities.getByCaseId(c.getId()))
            if ("PERFORMING_LAB_CHANGED".equals(activity.getActivityType()))
                recorded.add(json.readTree(activity.getStructuredData()));
        String lab1 = "{\"performingLabId\":\"" + lab.getId() + "\"," + named(lab)
                + ",\"referenceLabNumber\":\"QM-2041\"}";
        String here = "{\"performingLabId\":null,\"performingLabName\":null,\"referenceLabNumber\":null}";
        String change = "{\"isolateId\":\"" + id + "\",\"label\":\"" + isolates.get(id).orElseThrow().getIsolateLabel()
                + "\",\"before\":%s,\"after\":%s}";
        assertEquals(Set.of(json.readTree(change.formatted(here, lab1)), json.readTree(change.formatted(lab1, here))),
                new HashSet<>(recorded));
        assertTrue(MicroPatientReportRows.of(patientReports.preview(c.getId())).stream()
                .map(org.openelisglobal.microbiology.form.MicroPatientReportRow::getText)
                .noneMatch(text -> text != null && text.startsWith("Performed at")));
    }

    @Test
    public void identificationAndAstDefaultToTheLaboratoryThatPerformedTheCultureAndIdentification() {
        var lab = laboratory("QMRL");
        var culture = culture("GROWTH");
        culture.setPerformingLabId(lab.getId());
        culture.setReferenceLabNumber("QM-1");
        em.flush();
        String id = pick(culture);
        assertEquals(new MicroPerformingLab(lab.getId(), "QM-1"), reload().isolates.getLast().performingLab());

        var r = identification(id, organismA);
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-2";
        workspace.act(c.getId(), id, "identify", r, writer);
        reload();

        assertEquals(new MicroPerformingLab(lab.getId(), "QM-2"), reload().isolates.getLast().performingLab());
        assertEquals(lab.getOrganizationName(), reload().isolates.getLast().performingLabName());
        assertEquals(new MicroPerformingLab(lab.getId(), "QM-2"),
                astWorkspace.get(c.getId(), writer).isolates.getFirst().performingLab());
    }

    @Test
    public void anIdentificationRefusesAnUnknownLaboratory() {
        String id = pick();
        var r = identification(id, organismA);
        r.performingLabId = "999999999";
        assertEquals("MICROBIOLOGY_PERFORMING_LAB",
                assertThrows(IllegalArgumentException.class, () -> workspace.act(c.getId(), id, "identify", r, writer))
                        .getMessage());
    }

    @Test
    public void anIdentificationRefusesAnOrganizationThatIsNotAReferenceLaboratory() {
        String id = pick();
        var ward = new org.openelisglobal.organization.valueholder.Organization();
        ward.setOrganizationName("Ward " + UUID.randomUUID());
        ward.setIsActive("Y");
        ward.setMlsSentinelLabFlag("N");
        organizations.insert(ward);
        var r = identification(id, organismA);
        r.performingLabId = ward.getId();
        assertEquals("MICROBIOLOGY_PERFORMING_LAB",
                assertThrows(IllegalArgumentException.class, () -> workspace.act(c.getId(), id, "identify", r, writer))
                        .getMessage());
    }

    private String analyzer() {
        var analyzer = new org.openelisglobal.analyzer.valueholder.Analyzer();
        analyzer.setName("AST analyzer " + java.util.UUID.randomUUID().toString().substring(0, 8));
        analyzer.setActive(true);
        analyzer.setSysUserId(fixtures.defaultUserId());
        return analyzers.insert(analyzer);
    }

    private org.openelisglobal.organization.valueholder.Organization laboratory(String name) {
        return fixtures.createReferralLab(name);
    }

    private static String named(org.openelisglobal.organization.valueholder.Organization lab) {
        return "\"performingLabName\":\"" + lab.getOrganizationName() + "\"";
    }

    private MicroIsolateWorkspaceRequestForm identification(String id, String organism) {
        var r = new MicroIsolateWorkspaceRequestForm();
        r.version = workspace.get(c.getId(), writer).isolates.stream().filter(i -> i.id().equals(id)).findFirst()
                .orElseThrow().version();
        r.organismId = organism;
        r.identificationStatus = "FINAL";
        r.identificationMethod = method;
        r.significance = "UNKNOWN";
        r.identifiedAt = Timestamp
                .from(Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        r.confidence = new BigDecimal("97.50");
        r.reason = "Confirmatory identification";
        return r;
    }

    @Test
    public void picksNumberedIsolatesWithOriginAndNeverReusesCancelledLabels() {
        String first = pick();
        var stored = isolates.get(first).orElseThrow();
        stored.setCancelledAt(Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)));
        isolates.update(stored);
        String second = pick();
        var form = reload();
        assertEquals(1, form.isolates.size());
        var i = form.isolates.getFirst();
        assertEquals(second, i.id());
        assertEquals("ISO-2", i.label());
        assertEquals("PENDING", i.status());
        assertEquals(source.getId(), i.sourceSampleItemId());
        assertEquals("COLONIZER", i.significance());
        assertEquals(writer, i.createdBy());
        assertEquals("Smooth colonies", i.colonyMorphology());
        assertNull(i.sampleItemId());
        assertNotNull(i.cultureId());
    }

    @Test
    public void missingHistoricalIdentificationStatusIsPending() {
        String id = pick();
        var event = new MicroIsolateIdentificationEvent();
        event.setIsolateId(id);
        event.setEventType("AMENDMENT_REVERTED");
        event.setReason("Identification reverted");
        event.setChangedBy(validator);
        event.setChangedAt(Timestamp.from(Instant.now()));
        event.setEventSequence(1);
        event.setSysUserId(validator);
        history.insert(event);
        var isolate = reload().isolates.getFirst();
        assertEquals("PENDING", isolate.status());
        assertEquals("PENDING", isolate.history().getFirst().status());
    }

    @Test
    public void requiresFormalGrowthOutcome() {
        for (String outcome : Arrays.asList(null, "NO_GROWTH", "CONTAMINATED")) {
            var r = new MicroIsolateWorkspaceRequestForm();
            r.cultureId = culture(outcome).getId();
            assertThrows(IllegalArgumentException.class, () -> workspace.pick(c.getId(), r, writer));
        }
        assertTrue(reload().isolates.isEmpty());
    }

    @Test
    public void aShippedIsolateCarriesItsIdentificationAndAstAsObservationsOnItsSpecimen() {
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        var item = sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId());
        String specimen = "Specimen/" + item.getFhirUuidAsString();

        var observations = shippedResults.observations(item);

        assertEquals(2, observations.size());
        var organism = observations.get(0);
        assertEquals("11475-1", organism.getCode().getCodingFirstRep().getCode());
        assertEquals(ref.organism().getWhonetCode(), organism.getValueCodeableConcept().getCodingFirstRep().getCode());
        assertEquals(org.hl7.fhir.r4.model.Observation.ObservationStatus.FINAL, organism.getStatus());
        assertEquals(specimen, organism.getSpecimen().getReference());
        var reading = observations.get(1);
        assertEquals(ref.antibiotic().getWhonetCode(), reading.getCode().getCodingFirstRep().getCode());
        assertEquals(0, new BigDecimal("4").compareTo(reading.getValueQuantity().getValue()));
        assertEquals("S", reading.getInterpretationFirstRep().getCodingFirstRep().getCode());
        assertEquals("MIC", reading.getMethod().getText());
        assertEquals(ref.standard().getAuthority() + " " + ref.standard().getVersion(),
                reading.getExtensionByUrl(shippedResults.standardExtension()).getValue().primitiveValue());
        assertEquals(org.hl7.fhir.r4.model.Observation.ObservationStatus.PRELIMINARY, reading.getStatus());
        assertEquals(specimen, reading.getSpecimen().getReference());
        assertFalse(organism.hasSubject());
    }

    @Test
    public void aShippedIsolateNamesTheReferenceLaboratoriesThatIdentifiedAndTestedIt() {
        var ref = fixtures.createReferenceData(method);
        var identifiedAt = laboratory("QMRL");
        var testedAt = laboratory("QMAST");
        String id = shippedIsolate(ref, identifiedAt.getId(), testedAt.getId());

        var observations = shippedResults
                .observations(sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId()));

        assertEquals(identifiedAt.getOrganizationName(), observations.get(0).getPerformer().get(0).getDisplay());
        assertEquals(2, observations.get(0).getPerformer().size());
        assertEquals(testedAt.getOrganizationName(), observations.get(1).getPerformer().get(0).getDisplay());
        assertEquals(2, observations.get(1).getPerformer().size());
    }

    @Test
    public void aShippedIsolateNamesThePatientAndWhenEachResultWasObtained() {
        var patient = fixtures.createPatient("M5PAT");
        var human = new org.openelisglobal.samplehuman.valueholder.SampleHuman();
        human.setSampleId(source.getSample().getId());
        human.setPatientId(patient.getId());
        human.setSysUserId(writer);
        em.persist(human);
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        var isolate = isolates.get(id).orElseThrow();
        var reading = reportChoices.reportedOrLatest(id).values().iterator().next();

        var observations = shippedResults.observations(sampleItems.get(isolate.getSampleItemId()));

        for (var observation : observations)
            assertEquals("Patient/" + patient.getFhirUuidAsString(), observation.getSubject().getReference());
        assertEquals(isolate.getIdentifiedAt().getTime(),
                observations.get(0).getEffectiveDateTimeType().getValue().getTime());
        assertEquals(reading.getCreatedAt().getTime(),
                observations.get(1).getEffectiveDateTimeType().getValue().getTime());
    }

    @Test
    public void aShippedIsolateSendsTheReadingTheReportUsesNotANewerRepeatStillInProgress() {
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        var run = ast.getRunsForIsolate(id).getFirst();
        ast.reviewRun(run.getId(), validator);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture grew",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(ref.antibiotic().getId()), null, null,
                writer);
        ast.recordReading(repeat.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("64"), writer);
        em.flush();
        em.clear();

        var reading = shippedResults.observations(sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId()))
                .get(1);

        assertEquals(0, new BigDecimal("4").compareTo(reading.getValueQuantity().getValue()));
        assertEquals(org.hl7.fhir.r4.model.Observation.ObservationStatus.FINAL, reading.getStatus());
    }

    @Test
    public void aShippedIsolateSendsNoAstWhileItsRunsAwaitARepeatAfterReidentification() {
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        workspace.act(c.getId(), id, "reidentify", identification(id, organismA), validator);
        em.flush();
        em.clear();

        var observations = shippedResults
                .observations(sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId()));

        assertEquals(List.of("11475-1"),
                observations.stream().map(o -> o.getCode().getCodingFirstRep().getCode()).toList());
    }

    @Test
    public void aShippedIsolateDoesNotSendAnAgentTheNewestReviewedAttemptDidNotTest() {
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        var run = ast.getRunsForIsolate(id).getFirst();
        ast.reviewRun(run.getId(), validator);
        reportChoices.clear(id);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture grew",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(ref.antibiotic().getId()), null, null,
                writer);
        ast.markNotTested(repeat.getId(), ref.antibiotic().getId(), "CONTAMINATED", null, writer);
        ast.reviewRun(repeat.getId(), validator);
        em.flush();
        em.clear();

        var observations = shippedResults
                .observations(sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId()));

        assertEquals(List.of("11475-1"),
                observations.stream().map(o -> o.getCode().getCodingFirstRep().getCode()).toList());
    }

    @Test
    public void aCorrectedReadingIsSentUnderTheSameObservationIdSoItReplacesTheFirst() {
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        var item = sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId());
        String first = shippedResults.observations(item).get(1).getIdElement().getIdPart();
        ast.recordReading(ast.getRunsForIsolate(id).getFirst().getId(), ref.antibiotic().getId(), MicroAstMethod.MIC,
                new BigDecimal("64"), writer);
        em.flush();
        em.clear();

        var corrected = shippedResults.observations(item).get(1);

        assertEquals(0, new BigDecimal("64").compareTo(corrected.getValueQuantity().getValue()));
        assertEquals(first, corrected.getIdElement().getIdPart());
    }

    @Test
    public void aShippedIsolateLeavesOutAnAgentWhoseReportChoiceNoLongerHolds() {
        var ref = fixtures.createReferenceData(method);
        String id = shippedIsolate(ref);
        var run = ast.getRunsForIsolate(id).getFirst();
        ast.reviewRun(run.getId(), validator);
        assertEquals(1, selectedReadingIds(id).size());
        em.createQuery("update MicroAstRun set status = 'INVALIDATED' where id = :id").setParameter("id", run.getId())
                .executeUpdate();
        em.flush();
        em.clear();

        var observations = shippedResults
                .observations(sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId()));

        assertEquals(List.of("11475-1"),
                observations.stream().map(o -> o.getCode().getCodingFirstRep().getCode()).toList());
    }

    private String shippedIsolate(MicrobiologyTestFixtures.ReferenceData ref) {
        return shippedIsolate(ref, null, null);
    }

    private String shippedIsolate(MicrobiologyTestFixtures.ReferenceData ref, String identificationLabId,
            String astLabId) {
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        String id = pick();
        var r = new MicroIsolateWorkspaceRequestForm();
        r.sampleTypeId = isolateType.getId();
        r.purpose = "LABEL";
        workspace.act(c.getId(), id, "sample-item", r, writer);
        var identification = identification(id, ref.organism().getId());
        identification.performingLabId = identificationLabId;
        workspace.act(c.getId(), id, "identify", identification, writer);
        var run = ast.startRun(new MicroAstRunSetupCommand(id, ref.panel().getId(), ref.standard().getId(), null,
                MicroAstTechnique.LEGACY_UNSPECIFIED_MIC, List.of(), null, false, null, null, null, astLabId, null),
                writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        em.flush();
        em.clear();
        return id;
    }

    @Test
    public void aShippedSampleThatIsNotAnIsolateCarriesNoResults() {
        assertTrue(shippedResults.observations(sampleItems.get(source.getId())).isEmpty());
    }

    @Test
    public void createsExactlyOneChildSampleUnderTheOriginalAccession() {
        String id = pick();
        var r = new MicroIsolateWorkspaceRequestForm();
        r.sampleTypeId = isolateType.getId();
        r.purpose = "LABEL";
        workspace.act(c.getId(), id, "sample-item", r, writer);
        String child = reload().isolates.getFirst().sampleItemId();
        r.purpose = "TESTING";
        workspace.act(c.getId(), id, "sample-item", r, writer);
        assertEquals(child, reload().isolates.getFirst().sampleItemId());
        var item = sampleItems.get(child);
        assertEquals(source.getId(), item.getParentSampleItem().getId());
        assertEquals(source.getSample().getId(), item.getSample().getId());
        assertEquals(source.getSample().getAccessionNumber(), item.getSample().getAccessionNumber());
        assertEquals(isolateType.getId(), item.getTypeOfSampleId());
        assertEquals(2, sampleItems.getSampleItemsBySampleId(source.getSample().getId()).size());
        assertTrue(cultures.getSources(c.getId()).stream().anyMatch(s -> child.equals(s.getId())));
    }

    @Test
    public void isolateTubesFromTwoCasesOnOneOrderGetDifferentBarcodes() {
        var secondSpecimen = new SampleItem();
        secondSpecimen.setSample(source.getSample());
        secondSpecimen.setTypeOfSample(source.getTypeOfSample());
        secondSpecimen.setSortOrder("2");
        secondSpecimen.setStatusId(source.getStatusId());
        secondSpecimen.setSysUserId(writer);
        secondSpecimen.setId(sampleItems.insert(secondSpecimen));
        var other = new MicroCase();
        other.setSampleId(source.getSample().getId());
        other.setSampleItemId(secondSpecimen.getId());
        other.setSampleTypeId(secondSpecimen.getTypeOfSampleId());
        other.setLabUnitId(c.getLabUnitId());
        other.setCreatedBy(writer);
        cases.insert(other);
        membership.addSample(other.getId(), secondSpecimen.getId(), writer);
        em.flush();
        String first = pick(c, source);
        String second = pick(other, secondSpecimen);
        var r = new MicroIsolateWorkspaceRequestForm();
        r.sampleTypeId = isolateType.getId();
        r.purpose = "LABEL";

        workspace.act(c.getId(), first, "sample-item", r, writer);
        workspace.act(other.getId(), second, "sample-item", r, writer);

        String accession = source.getSample().getAccessionNumber();
        assertEquals(List.of("ISO-1", "ISO-1"), List.of(isolates.get(first).orElseThrow().getIsolateLabel(),
                isolates.get(second).orElseThrow().getIsolateLabel()));
        assertEquals(List.of(accession + "-3", accession + "-4"),
                List.of(sampleItems.get(isolates.get(first).orElseThrow().getSampleItemId()).getExternalId(),
                        sampleItems.get(isolates.get(second).orElseThrow().getSampleItemId()).getExternalId()));
    }

    @Test
    public void appendsIdentificationsWithOriginalUserAndTime() {
        String id = pick();
        var initial = identification(id, organismA);
        initial.identificationStatus = "PRELIMINARY";
        workspace.act(c.getId(), id, "identify", initial, writer);
        reload();
        var change = identification(id, organismB);
        workspace.act(c.getId(), id, "reidentify", change, validator);
        var i = reload().isolates.getFirst();
        assertEquals(organismB, i.organismId());
        assertEquals("FINAL", i.status());
        assertEquals(2, i.history().size());
        var first = i.history().getFirst();
        assertEquals(organismA, first.organismId());
        assertEquals(writer, first.by());
        assertEquals(initial.identifiedAt, first.identifiedAt());
        assertEquals(validator, i.history().getLast().by());
        assertEquals("Confirmatory identification", i.history().getLast().reason());
    }

    @Test
    public void reidentifyingKeepsAStoredMethodMissingFromTheMethodList() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        em.flush();
        isolates.get(id).orElseThrow().setIdentificationMethod("MALDI_TOF");
        em.flush();
        var unknown = identification(id, organismB);
        unknown.identificationMethod = "999999999";
        assertEquals("MICROBIOLOGY_ISOLATE_METHOD", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), id, "reidentify", unknown, validator)).getMessage());
        var kept = identification(id, organismB);
        kept.identificationMethod = "MALDI_TOF";
        workspace.act(c.getId(), id, "reidentify", kept, validator);
        var i = reload().isolates.getFirst();
        assertEquals(organismB, i.organismId());
        assertEquals("MALDI_TOF", i.method());
    }

    @Test
    public void rejectsStaleIdentificationWithoutAppendingHistory() {
        String id = pick();
        var stale = identification(id, organismB);
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        reload();
        assertThrows(ResponseStatusException.class, () -> workspace.act(c.getId(), id, "reidentify", stale, validator));
        assertEquals(1, reload().isolates.getFirst().history().size());
    }

    @Test
    public void requiresCurrentUnitValidatorAndReasonForReidentification() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        reload();
        var r = identification(id, organismB);
        assertFalse(
                "Results-only user unexpectedly has Validation: "
                        + access.permittedLabUnitIds(writer, Constants.ROLE_VALIDATION) + " stored roles="
                        + em.find(org.openelisglobal.userrole.valueholder.UserLabUnitRoles.class,
                                Integer.valueOf(writer)).getLabUnitRoleMap().stream().map(m -> m.getRoles().toString())
                                .toList()
                        + " validator role=" + roles.getRoleByName(Constants.ROLE_VALIDATION).getId(),
                access.hasLabUnitRole(writer, c.getLabUnitId(), Constants.ROLE_VALIDATION));
        assertThrows(AccessDeniedException.class, () -> workspace.act(c.getId(), id, "reidentify", r, writer));
        assertThrows(AccessDeniedException.class, () -> workspace.act(c.getId(), id, "reidentify", r, outsider));
        r.reason = " ";
        assertThrows(IllegalArgumentException.class, () -> workspace.act(c.getId(), id, "reidentify", r, validator));
        assertEquals(organismA, reload().isolates.getFirst().organismId());
    }

    @Test
    public void blocksChildSamplesOwnedByAnotherCase() {
        var child = new SampleItem();
        child.setSample(source.getSample());
        child.setParentSampleItem(source);
        child.setTypeOfSample(source.getTypeOfSample());
        child.setSortOrder("2");
        child.setStatusId(source.getStatusId());
        child.setSysUserId(writer);
        sampleItems.insert(child);
        var other = new MicroCase();
        other.setSampleItemId(child.getId());
        other.setSampleId(source.getSample().getId());
        other.setSampleTypeId(source.getTypeOfSampleId());
        other.setLabUnitId(c.getLabUnitId());
        cases.insert(other);
        membership.addSample(other.getId(), child.getId(), writer);
        var row = culture("GROWTH");
        row.setSourceSampleItemId(child.getId());
        cultures.update(row);
        em.flush();
        em.clear();
        var r = new MicroIsolateWorkspaceRequestForm();
        r.cultureId = row.getId();
        assertEquals("MICROBIOLOGY_ISOLATE_SOURCE",
                assertThrows(IllegalArgumentException.class, () -> workspace.pick(c.getId(), r, writer)).getMessage());
        r.sampleItemId = child.getId();
        assertEquals("MICROBIOLOGY_ISOLATE_SOURCE",
                assertThrows(IllegalArgumentException.class, () -> workspace.refer(c.getId(), r, writer)).getMessage());
        assertTrue(reload().isolates.isEmpty());
    }

    @Test
    public void isolatePickedFromAPlatedReceivedIsolateNeedsAndKeepsTheSenderIdentification() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        String picked = pick();
        var i = reload().isolates.getFirst();
        assertEquals("ISO-1", i.label());
        assertTrue(i.received());
        assertEquals("MICROBIOLOGY_ISOLATE_SENDER_REQUIRED",
                assertThrows(IllegalArgumentException.class,
                        () -> workspace.act(c.getId(), picked, "identify", identification(picked, organismB), writer))
                        .getMessage());
        var facility = new org.openelisglobal.organization.valueholder.Organization();
        facility.setOrganizationName("M5 sender " + UUID.randomUUID());
        facility.setIsActive("Y");
        facility.setMlsSentinelLabFlag("N");
        facility.setSysUserId(writer);
        organizations.insert(facility);
        var origin = new MicroIsolateWorkspaceRequestForm();
        origin.originalSpecimenTypeId = c.getSampleTypeId();
        origin.sendingOrganizationId = facility.getId();
        origin.reportedOrganismId = organismA;
        workspace.act(c.getId(), i.id(), "received-origin", origin, writer);
        reload();
        workspace.act(c.getId(), i.id(), "identify", identification(i.id(), organismB), writer);
        i = reload().isolates.getFirst();
        assertEquals(organismA, i.reportedOrganismId());
        assertEquals(organismB, i.organismId());
        assertTrue(i.mismatch());
        assertTrue(i.reportedOrganismName().startsWith("M5 alpha"));
        assertEquals("SPECIES", i.organismDiscrepancy());
        assertTrue(readiness.getReadiness(c.getId()).blockers.contains("REPORTED_IDENTIFICATION_MISMATCH"));
        var ack = identification(i.id(), organismB);
        ack.reason = "Sender result reviewed";
        final String id = i.id();
        assertThrows(AccessDeniedException.class, () -> workspace.act(c.getId(), id, "acknowledge", ack, writer));
        workspace.act(c.getId(), id, "acknowledge", ack, validator);
        assertEquals(validator, reload().isolates.getFirst().mismatchAcknowledgedBy());
        var acknowledger = users.getUserById(validator);
        assertEquals(acknowledger.getFirstName() + " " + acknowledger.getLastName(),
                reload().isolates.getFirst().mismatchAcknowledgedByDisplay());
        assertFalse(readiness.getReadiness(c.getId()).blockers.contains("REPORTED_IDENTIFICATION_MISMATCH"));
        workspace.act(c.getId(), id, "reidentify", identification(id, organismB), validator);
        assertNull(reload().isolates.getFirst().mismatchAcknowledgedAt());
    }

    @Test
    public void aSenderWhoAbbreviatesTheGenusReportedTheSameOrganism() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        String picked = pick();
        String strain = UUID.randomUUID().toString();
        var origin = senderDetails();
        origin.reportedOrganismId = null;
        origin.reportedOrganismText = "E.coli " + strain;
        workspace.act(c.getId(), picked, "received-origin", origin, writer);
        reload();
        workspace.act(c.getId(), picked, "identify", identification(picked, organismB), writer);
        assertTrue(reload().isolates.getFirst().mismatch());

        String ecoli = fixtures.createOrganism("Escherichia coli " + strain, "Enterobacterales", null).getId();
        workspace.act(c.getId(), picked, "reidentify", identification(picked, ecoli), validator);

        assertFalse(reload().isolates.getFirst().mismatch());
    }

    @Test
    public void aSenderWhoReportedAnotherSerovarIsAMismatchUntilAValidatorAcknowledgesIt() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        String picked = pick();
        String strain = UUID.randomUUID().toString();
        var origin = senderDetails();
        origin.reportedOrganismId = null;
        origin.reportedOrganismText = "Salmonella enterica serovar Paratyphi A " + strain;
        workspace.act(c.getId(), picked, "received-origin", origin, writer);
        reload();
        String typhi = fixtures.createOrganism("Salmonella enterica serovar Typhi " + strain, "Enterobacterales", null)
                .getId();

        workspace.act(c.getId(), picked, "identify", identification(picked, typhi), writer);

        assertTrue(reload().isolates.getFirst().mismatch());
        assertTrue(readiness.getReadiness(c.getId()).blockers.contains("REPORTED_IDENTIFICATION_MISMATCH"));
        var ack = identification(picked, typhi);
        ack.reason = "Sender result reviewed";
        workspace.act(c.getId(), picked, "acknowledge", ack, validator);
        assertFalse(readiness.getReadiness(c.getId()).blockers.contains("REPORTED_IDENTIFICATION_MISMATCH"));
    }

    @Test
    public void anIsolatePickedFromASubcultureOfAReceivedIsolateIsIdentifiedWithoutSenderDetails() {
        var received = existingReceivedCulture();
        var subculture = culture("GROWTH");
        subculture.setSourceInoculationId(received.getId());
        cultures.update(subculture);
        String picked = pick(subculture);

        workspace.act(c.getId(), picked, "identify", identification(picked, organismB), writer);

        var isolate = reload().isolates.stream().filter(i -> i.id().equals(picked)).findFirst().orElseThrow();
        assertFalse(isolate.received());
        assertEquals(organismB, isolate.organismId());
    }

    @Test
    public void onAMixedPlateOfAReceivedTubeOnlyTheIsolateCarryingTheSenderDetailsNeedsThem() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        var plate = culture("GROWTH");
        String carrier = pick(plate);
        String contaminant = pick(plate);
        assertEquals("MICROBIOLOGY_ISOLATE_SENDER_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), contaminant, "identify", identification(contaminant, organismB), writer))
                .getMessage());
        assertTrue(reload().isolates.stream().allMatch(i -> i.received()));

        workspace.act(c.getId(), carrier, "received-origin", senderDetails(), writer);
        reload();
        workspace.act(c.getId(), contaminant, "identify", identification(contaminant, organismB), writer);

        var form = reload();
        var other = form.isolates.stream().filter(i -> i.id().equals(contaminant)).findFirst().orElseThrow();
        assertTrue(form.isolates.stream().filter(i -> i.id().equals(carrier)).findFirst().orElseThrow().received());
        assertFalse(other.received());
        assertNull(other.sendingOrganizationId());
        assertEquals(organismB, other.organismId());
        assertFalse(other.mismatch());
    }

    @Test
    public void senderDetailsCannotBeRecordedOnASecondIsolateOfTheSameReceivedTube() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        var plate = culture("GROWTH");
        String carrier = pick(plate);
        String contaminant = pick(plate);
        workspace.act(c.getId(), carrier, "received-origin", senderDetails(), writer);
        reload();

        assertEquals("MICROBIOLOGY_ISOLATE_RECEIVED_ORIGIN_LOCKED",
                assertThrows(IllegalArgumentException.class,
                        () -> workspace.act(c.getId(), contaminant, "received-origin", senderDetails(), writer))
                        .getMessage());
        workspace.act(c.getId(), carrier, "received-origin", senderDetails(), writer);
    }

    @Test
    public void anOldStyleReceivedIsolateCarryingTheSenderDetailsCoversAnotherPlateOfItsTube() {
        existingReceivedCulture();
        String carrier = workspace.get(c.getId(), writer).isolates.getFirst().id();
        workspace.act(c.getId(), carrier, "received-origin", senderDetails(), writer);
        String picked = pick(culture("GROWTH"));

        workspace.act(c.getId(), picked, "identify", identification(picked, organismB), writer);

        var isolate = reload().isolates.stream().filter(i -> i.id().equals(picked)).findFirst().orElseThrow();
        assertFalse(isolate.received());
        assertEquals(organismB, isolate.organismId());
    }

    @Test
    public void theReferringLabsAstIsEnteredOnTheIsolateCarryingTheSenderDetails() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        var plate = culture("GROWTH");
        String carrier = pick(plate);
        String contaminant = pick(plate);
        var ampicillin = fixtures.createReferenceData(method).antibiotic();
        var gentamicin = fixtures.createReferenceData(method).antibiotic();
        var ast = new MicroIsolateWorkspaceRequestForm();
        ast.referringAst = java.util.List.of(
                new MicroIsolateWorkspaceRequestForm.ReferringAst(ampicillin.getId(), "DISK", new BigDecimal("14"),
                        "RESISTANT", "CLSI 2024"),
                new MicroIsolateWorkspaceRequestForm.ReferringAst(gentamicin.getId(), null, null, "SUSCEPTIBLE", null));
        assertEquals("MICROBIOLOGY_ISOLATE_SENDER_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), carrier, "referring-ast", ast, writer)).getMessage());
        var sender = senderDetails();
        sender.reportedIdentificationMethod = "API 20E";
        sender.reportedPerformer = "J. Kila, provincial laboratory";
        workspace.act(c.getId(), carrier, "received-origin", sender, writer);
        reload();
        assertEquals("MICROBIOLOGY_ISOLATE_SENDER_REQUIRED", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), contaminant, "referring-ast", ast, writer)).getMessage());
        var unreadable = new MicroIsolateWorkspaceRequestForm();
        unreadable.referringAst = java.util.List.of(new MicroIsolateWorkspaceRequestForm.ReferringAst(
                ampicillin.getId(), "DISK", new BigDecimal("14"), "NO_BREAKPOINT", null));
        assertEquals("MICROBIOLOGY_ISOLATE_REFERRING_AST", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), carrier, "referring-ast", unreadable, writer)).getMessage());
        var uninterpreted = new MicroIsolateWorkspaceRequestForm();
        uninterpreted.referringAst = java.util.List.of(new MicroIsolateWorkspaceRequestForm.ReferringAst(
                ampicillin.getId(), "DISK", new BigDecimal("14"), null, null));
        assertEquals("MICROBIOLOGY_ISOLATE_REFERRING_AST", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), carrier, "referring-ast", uninterpreted, writer)).getMessage());

        workspace.act(c.getId(), carrier, "referring-ast", ast, writer);
        reload();
        var corrected = new MicroIsolateWorkspaceRequestForm();
        corrected.referringAst = java.util.List.of(new MicroIsolateWorkspaceRequestForm.ReferringAst(ampicillin.getId(),
                "DISK", new BigDecimal("16"), "INTERMEDIATE", "CLSI 2024"));
        workspace.act(c.getId(), carrier, "referring-ast", corrected, writer);
        var empty = new MicroIsolateWorkspaceRequestForm();
        assertEquals("MICROBIOLOGY_ISOLATE_REFERRING_AST", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), carrier, "referring-ast", empty, writer)).getMessage());
        empty.referringAst = java.util.List.of();
        assertEquals("MICROBIOLOGY_ISOLATE_REFERRING_AST", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), carrier, "referring-ast", empty, writer)).getMessage());

        var referring = reload().referringResults.get(carrier);
        assertEquals("API 20E", referring.identificationMethod());
        assertEquals("J. Kila, provincial laboratory", referring.performer());
        assertEquals(java.util.List
                .of(new org.openelisglobal.microbiology.form.MicroReferringResultForm.Agent(ampicillin.getId(),
                        ampicillin.getDisplayName(), "DISK", new BigDecimal("16.0000"), "INTERMEDIATE", "CLSI 2024")),
                referring.agents());
        assertNull(reload().referringResults.get(contaminant));
    }

    @Test
    public void theReferringLabsAstIsSavedThroughTheIsolateEndpoint() throws Exception {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        String carrier = pick(culture("GROWTH"));
        workspace.act(c.getId(), carrier, "received-origin", senderDetails(), writer);
        var ampicillin = fixtures.createReferenceData(method).antibiotic();
        var session = new org.openelisglobal.login.valueholder.UserSessionData();
        session.setSytemUserId(Integer.parseInt(writer));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/rest/microbiology/cases/{caseId}/isolates/{isolateId}/referring-ast", c.getId(), carrier)
                .requestAttr(org.openelisglobal.common.action.IActionConstants.USER_SESSION_DATA, session)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"referringAst\":[{\"antibioticId\":\"" + ampicillin.getId()
                        + "\",\"method\":\"DISK\",\"rawValue\":14,\"interpretation\":\"RESISTANT\"}]}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());

        assertEquals("RESISTANT", reload().referringResults.get(carrier).agents().getFirst().interpretation());
    }

    private MicroIsolateWorkspaceRequestForm senderDetails() {
        var facility = new org.openelisglobal.organization.valueholder.Organization();
        facility.setOrganizationName("M5 sender " + UUID.randomUUID());
        facility.setIsActive("Y");
        facility.setMlsSentinelLabFlag("N");
        facility.setSysUserId(writer);
        organizations.insert(facility);
        var origin = new MicroIsolateWorkspaceRequestForm();
        origin.originalSpecimenTypeId = c.getSampleTypeId();
        origin.sendingOrganizationId = facility.getId();
        origin.reportedOrganismId = organismA;
        return origin;
    }

    @Test
    public void receivedIsolateHasNoCultureOutcomeAndNoIsolateUntilItIsPlated() {
        String stage = cases.get(c.getId()).orElseThrow().getStage();
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        receivedService.receive(c.getId(), source, writer);
        assertTrue(reload().isolates.isEmpty());
        assertTrue(cultures.getRows(c.getId()).isEmpty());
        assertEquals(stage, cases.get(c.getId()).orElseThrow().getStage());
        assertEquals(1, activities.getByCaseId(c.getId()).stream()
                .filter(a -> "RECEIVED_ISOLATE".equals(a.getActivityType())).count());
        assertTrue(cultureService.getOptions(c.getId()).sources.stream()
                .anyMatch(s -> s.sampleItemId().equals(source.getId()) && s.receivedIsolate()));
    }

    private void release() {
        reports.recordInitialFinal(c.getId(), new MicroReportProjectionResult("Final identification", false, List.of()),
                validator);
        var current = cases.get(c.getId()).orElseThrow();
        current.setStage("FINAL_RELEASED");
        current.setFinalReleaseState("FINAL_RELEASED");
        cases.update(current);
        em.flush();
    }

    @Test
    public void requiresAmendmentAfterFinalReleaseAndRestoresEveryIdentificationField() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        reload();
        Timestamp initial = isolates.get(id).orElseThrow().getIdentifiedAt();
        release();
        var r = identification(id, organismB);
        assertThrows(MicroCaseLockedException.class, () -> workspace.act(c.getId(), id, "reidentify", r, validator));
        var amendment = amendments.openAmendment(c.getId(), "Correct identification", validator);
        workspace.act(c.getId(), id, "reidentify", identification(id, organismB), validator);
        reload();
        workspace.act(c.getId(), id, "reidentify", identification(id, organismA), validator);
        reload();
        var changes = history.getByAmendmentId(amendment.getId());
        var same = Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        for (var event : changes) {
            event.setChangedAt(same);
            history.update(event);
        }
        em.flush();
        em.clear();
        amendments.cancelAmendment(c.getId(), "Cancelled correction", validator);
        var i = reload().isolates.getFirst();
        assertEquals(organismA, i.organismId());
        assertEquals(initial, i.identifiedAt());
        assertEquals(5, i.history().size());
        assertEquals("FINAL_RELEASED", cases.get(c.getId()).orElseThrow().getStage());
        assertEquals(organismB, i.history().get(1).organismId());
    }

    @Test
    public void cancellingAnAmendmentRestoresTheLaboratoryThatPerformedTheIdentification() {
        String id = pick();
        var lab = laboratory("QMRL");
        var r = identification(id, organismA);
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-2041";
        workspace.act(c.getId(), id, "identify", r, writer);
        reload();
        release();
        amendments.openAmendment(c.getId(), "Identified here", validator);
        workspace.act(c.getId(), id, "reidentify", identification(id, organismA), validator);
        reload();
        assertNull(isolates.get(id).orElseThrow().getIdentificationLabId());

        amendments.cancelAmendment(c.getId(), "Cancelled correction", validator);
        em.flush();
        em.clear();

        var restored = isolates.get(id).orElseThrow();
        assertEquals(lab.getId(), restored.getIdentificationLabId());
        assertEquals("QM-2041", restored.getIdentificationLabNumber());
    }

    @Test
    public void eagerlyFetchesOriginAndHistoryForDetachedWorkspace() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        em.flush();
        em.clear();
        var i = isolates.getWorkspace(c.getId()).getFirst();
        em.detach(i);
        assertTrue(Hibernate.isInitialized(i.getSourceCulture()));
        assertTrue(Hibernate.isInitialized(i.getIdentificationHistory()));
        assertEquals(1, i.getIdentificationHistory().size());
        assertNotNull(i.getSourceCulture().getContainerIdentifier());
    }

    @Test
    public void openAndReturnedReferralsTagTheCaseAndFilterTheSearch() {
        refer(List.of(pick()));
        assertReferralTags("REFERRED");
        var referral = referrals
                .getWorkspaceReferrals(
                        reload().isolates.stream().map(MicroIsolateWorkspaceForm.Isolate::sampleItemId).toList())
                .getFirst();
        referral.setStatus(org.openelisglobal.referral.valueholder.ReferralStatus.COMPLETED);
        referrals.update(referral);
        assertReferralTags("REFERRAL_RETURNED");
        referral.setReconciled(true);
        referrals.update(referral);
        assertReferralTags();
    }

    private void assertReferralTags(String... tags) {
        em.flush();
        assertEquals(List.of(tags), caseWorkspace.get(c.getId(), writer).statusTags);
        for (String tag : List.of("REFERRED", "REFERRAL_RETURNED")) {
            var q = new MicroCaseSearchForm();
            q.accessionNumber = source.getSample().getAccessionNumber();
            q.caseStatus = tag;
            assertEquals(tag, List.of(tags).contains(tag),
                    caseWorkspace.search(q, writer).rows.stream().anyMatch(r -> r.id.equals(c.getId())));
        }
    }

    @Test
    public void sameTestOnTwoIsolatesProducesTwoCorrectlyLinkedReferrals() {
        String first = pick(), second = pick();
        refer(List.of(first, second));
        var form = reload();
        assertTrue(form.referred);
        assertEquals(2, form.referrals.size());
        Set<String> childIds = new HashSet<>(
                form.isolates.stream().map(MicroIsolateWorkspaceForm.Isolate::sampleItemId).toList());
        var linked = referrals.getWorkspaceReferrals(new ArrayList<>(childIds));
        assertEquals(2, linked.size());
        assertEquals(childIds,
                new HashSet<>(linked.stream().map(f -> f.getAnalysis().getSampleItem().getId()).toList()));
        assertEquals(2, linked.stream().map(f -> f.getAnalysis().getId()).distinct().count());
        for (var ref : linked) {
            assertEquals(ref.getSentDate(),
                    form.referrals.stream().filter(r -> r.id().equals(ref.getId())).findFirst().orElseThrow().sentAt());
        }
        Timestamp handoff = Timestamp.from(Instant.parse("2026-10-14T23:59:42.123Z"));
        linked.get(0).getSubcontract().setHandoffDatetime(handoff);
        em.merge(linked.get(0).getSubcontract());
        em.flush();
        em.clear();
        assertEquals(handoff, reload().referrals.stream().filter(r -> r.id().equals(linked.get(0).getId())).findFirst()
                .orElseThrow().sentAt());
        for (var ref : linked) {
            ref.setStatus(org.openelisglobal.referral.valueholder.ReferralStatus.COMPLETED);
            referrals.update(ref);
        }
        assertFalse(reload().referred);
    }

    private void refer(List<String> isolateIds) {
        var test = fixtures.createCatalogTest();
        test.setTestSection(org.openelisglobal.spring.util.SpringContext
                .getBean(org.openelisglobal.test.service.TestSectionService.class).get(c.getLabUnitId()));
        tests.update(test);
        var mapping = new org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest();
        mapping.setTypeOfSampleId(isolateType.getId());
        mapping.setTestId(test.getId());
        mapping.setSysUserId(writer);
        sampleTests.insert(mapping);
        var facility = new org.openelisglobal.organization.valueholder.Organization();
        facility.setOrganizationName("M5 reference " + UUID.randomUUID());
        facility.setIsActive("Y");
        facility.setMlsSentinelLabFlag("N");
        facility.setSysUserId(writer);
        organizations.insert(facility);
        markReferralLab(facility);
        var reason = new org.openelisglobal.referral.valueholder.ReferralReason();
        reason.setName("M5 " + UUID.randomUUID().toString().substring(0, 12));
        reason.setSysUserId(writer);
        reasons.insert(reason);
        for (String id : isolateIds) {
            var r = new MicroIsolateWorkspaceRequestForm();
            r.sampleTypeId = isolateType.getId();
            r.testId = test.getId();
            r.referral = new ReferralItem();
            r.referral.setReferredInstituteId(facility.getId());
            r.referral.setReferralReasonId(reason.getId());
            r.referral.setReferredSendDate(org.openelisglobal.common.util.DateUtil.getCurrentDateAsText());
            r.referral.setSubcontractNotes("Transport at room temperature");
            workspace.act(c.getId(), id, "referral", r, writer);
            reload();
        }
    }

    @Test
    public void reidentificationToAnotherOrganismRetiresItsRunsAndReportChoices() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = ast.startRun(id, ref.panel().getId(), ref.standard().getId(), writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);
        reload();
        String readingId = ast.getReadingsForRun(run.getId()).getFirst().getId();
        assertEquals(List.of(readingId), selectedReadingIds(id));

        workspace.act(c.getId(), id, "reidentify", identification(id, organismB), validator);
        reload();

        var stored = ast.getRunsForIsolate(id).getFirst();
        assertEquals("RERUN_REQUIRED", stored.getStatus());
        assertFalse(stored.isReportable());
        assertEquals(List.of(), selectedReadingIds(id));
        assertEquals(readingId, ast.getReadingsForRun(run.getId()).getFirst().getId());
        assertEquals(1, activities.getByCaseId(c.getId()).stream().filter(
                a -> "AST_RUN_INVALIDATED".equals(a.getActivityType()) && a.getStructuredData().contains(run.getId()))
                .count());
    }

    @Test
    public void confirmingTheSameOrganismKeepsItsRunsAndReportChoices() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = ast.startRun(id, ref.panel().getId(), ref.standard().getId(), writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        ast.reviewRun(run.getId(), validator);
        reload();
        String readingId = ast.getReadingsForRun(run.getId()).getFirst().getId();

        workspace.act(c.getId(), id, "reidentify", identification(id, ref.organism().getId()), validator);
        reload();

        var stored = ast.getRunsForIsolate(id).getFirst();
        assertEquals("REVIEWED", stored.getStatus());
        assertTrue(stored.isReportable());
        assertEquals(List.of(readingId), selectedReadingIds(id));
        assertEquals(0, activities.getByCaseId(c.getId()).stream()
                .filter(a -> "AST_RUN_INVALIDATED".equals(a.getActivityType())).count());
    }

    @Test
    public void addingSamplingAndReferringAnIsolateNameItByLabel() {
        String id = pick();
        refer(List.of(id));
        String tube = sampleItems.get(isolates.get(id).orElseThrow().getSampleItemId()).getExternalId();

        assertEquals("Gram stain for ISO-1: Gram negative", activity("ISOLATE_CREATED").getNote());
        assertEquals("Isolate ISO-1 sample " + tube + " created for referral",
                activity("ISOLATE_SAMPLE_CREATED").getNote());
        assertTrue(activity("ISOLATE_REFERRED").getNote().startsWith("Isolate ISO-1 referred to M5 reference "));
        for (String type : List.of("ISOLATE_CREATED", "ISOLATE_SAMPLE_CREATED", "ISOLATE_REFERRED")) {
            assertFalse(type, activity(type).getNote().contains(id));
            assertTrue(type, activity(type).getStructuredData().contains("\"isolateId\":\"" + id + "\""));
        }
    }

    @Test
    public void recordingAReceivedIsolatesOriginNamesItAndTheSender() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        pick();
        var i = reload().isolates.getFirst();
        var facility = new org.openelisglobal.organization.valueholder.Organization();
        facility.setOrganizationName("M5 sender " + UUID.randomUUID());
        facility.setIsActive("Y");
        facility.setMlsSentinelLabFlag("N");
        facility.setSysUserId(writer);
        organizations.insert(facility);
        var origin = new MicroIsolateWorkspaceRequestForm();
        origin.originalSpecimenTypeId = c.getSampleTypeId();
        origin.sendingOrganizationId = facility.getId();
        origin.reportedOrganismId = organismA;

        workspace.act(c.getId(), i.id(), "received-origin", origin, writer);

        var recorded = activity("RECEIVED_ISOLATE_ORIGIN");
        assertEquals("Isolate ISO-1 received from " + facility.getOrganizationName(), recorded.getNote());
        assertTrue(recorded.getStructuredData().contains("\"isolateId\":\"" + i.id() + "\""));
    }

    @Test
    public void referringASpecimenNamesItByExternalIdOrAccession() {
        var request = minimalReferralRequest();
        allowOnSource(request.testId);
        String lab = organizations.get(request.referral.getReferredInstituteId()).getOrganizationName();
        var aliquot = new SampleItem();
        aliquot.setSample(source.getSample());
        aliquot.setParentSampleItem(source);
        aliquot.setTypeOfSample(source.getTypeOfSample());
        aliquot.setSortOrder("2");
        aliquot.setExternalId("M5-TUBE-" + UUID.randomUUID().toString().substring(0, 8));
        aliquot.setStatusId(source.getStatusId());
        aliquot.setSysUserId(writer);
        sampleItems.insert(aliquot);

        request.sampleItemId = aliquot.getId();
        workspace.refer(c.getId(), request, writer);
        request.sampleItemId = source.getId();
        workspace.refer(c.getId(), request, writer);

        var notes = activities.getByCaseId(c.getId()).stream()
                .filter(a -> "ISOLATE_REFERRED".equals(a.getActivityType())).toList();
        assertEquals(
                Set.of("Specimen " + aliquot.getExternalId() + " referred to " + lab,
                        "Specimen " + source.getSample().getAccessionNumber() + " referred to " + lab),
                notes.stream().map(MicroCaseActivity::getNote).collect(Collectors.toSet()));
        for (String id : List.of(aliquot.getId(), source.getId())) {
            var referral = referrals.getWorkspaceReferrals(List.of(id)).getFirst();
            assertEquals(1,
                    notes.stream()
                            .filter(a -> a.getStructuredData().contains("\"sampleItemId\":\"" + id + "\"")
                                    && a.getStructuredData().contains("\"referralId\":\"" + referral.getId() + "\""))
                            .count());
        }
    }

    private MicroCaseActivity activity(String type) {
        return activities.getByCaseId(c.getId()).stream().filter(a -> type.equals(a.getActivityType())).findFirst()
                .orElseThrow();
    }

    @Test
    public void identificationActivityNamesTheOrganisms() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        reload();
        workspace.act(c.getId(), id, "reidentify", identification(id, organismB), validator);
        reload();
        String label = isolates.get(id).orElseThrow().getIsolateLabel();

        assertTrue(activities.getByCaseId(c.getId()).stream().map(MicroCaseActivity::getNote)
                .anyMatch(("Isolate " + label + " identification changed from "
                        + organisms.get(organismA).orElseThrow().getDisplayName() + " to "
                        + organisms.get(organismB).orElseThrow().getDisplayName()
                        + ": Confirmatory identification")::equals));
    }

    @Test
    public void reconfirmingTheSameOrganismRecordsAConfirmationByName() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        reload();
        var identified = isolates.get(id).orElseThrow();
        identified.setPreliminaryOrganismText("Escherichia coli");
        isolates.update(identified);
        em.flush();

        workspace.act(c.getId(), id, "reidentify", identification(id, organismA), validator);
        reload();

        String expected = "Isolate " + identified.getIsolateLabel() + " identification confirmed as "
                + organisms.get(organismA).orElseThrow().getDisplayName() + ": Confirmatory identification";
        assertTrue(
                activities.getByCaseId(c.getId()).stream().map(MicroCaseActivity::getNote).anyMatch(expected::equals));
    }

    private List<String> selectedReadingIds(String isolateId) {
        return reportChoices.getChoices(isolateId).stream().map(MicroAstReportChoice::getReadingId).toList();
    }

    @Test
    public void isolateWithoutARunStartsOnThePanelVersionPublishedAfterItsAssignment() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        String v1 = ref.panel().getId();
        String v2 = referenceAdmin.publishPanelVersion(v1, referenceAdmin.getAstPanel(v1), writer).id;

        var run = ast.startRun(id, v2, ref.standard().getId(), writer);

        assertEquals(v2, run.getPanelId());
        assertEquals(List.of(v2),
                panelAssignments.getAssignments(id).stream().map(MicroAstPanelAssignment::getPanelId).toList());
    }

    @Test
    public void isolateWithARunKeepsItsPanelVersionWhenANewVersionIsPublished() {
        String id = pick();
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        String v1 = ref.panel().getId();
        var run = ast.startRun(id, v1, ref.standard().getId(), writer);

        String v2 = referenceAdmin.publishPanelVersion(v1, referenceAdmin.getAstPanel(v1), writer).id;

        assertNotEquals(v1, v2);
        assertEquals(List.of(v1),
                panelAssignments.getAssignments(id).stream().map(MicroAstPanelAssignment::getPanelId).toList());
        assertEquals(v1, ast.getRunsForIsolate(id).getFirst().getPanelId());
        assertEquals(run.getId(), ast.getRunsForIsolate(id).getFirst().getId());
    }

    @Test
    public void isolateWhoseOnlyRunIsRetiredFollowsTheRepublishAndStartsOnTheNewVersion() {
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        String v1 = ref.panel().getId();
        Map<String, String> isolateByStatus = new LinkedHashMap<>();
        for (String status : List.of("CANCELLED", "RERUN_REQUIRED")) {
            String id = pick();
            workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
            var run = em.find(MicroAstRun.class, ast.startRun(id, v1, ref.standard().getId(), writer).getId());
            run.setStatus(status);
            em.flush();
            isolateByStatus.put(status, id);
        }

        String v2 = referenceAdmin.publishPanelVersion(v1, referenceAdmin.getAstPanel(v1), writer).id;

        for (String id : isolateByStatus.values()) {
            assertEquals(List.of(v2),
                    panelAssignments.getAssignments(id).stream().map(MicroAstPanelAssignment::getPanelId).toList());
            assertEquals(v2, ast.startRun(id, v2, ref.standard().getId(), writer).getPanelId());
        }
    }

    private String identified(String organismId) {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismId), writer);
        return id;
    }

    private String republish(String panelId, Consumer<MicroAstPanelAdminForm> change) {
        var form = referenceAdmin.getAstPanel(panelId);
        change.accept(form);
        return referenceAdmin.publishPanelVersion(panelId, form, writer).id;
    }

    private Set<String> openPanels(String isolateId) {
        em.flush();
        em.clear();
        return panelAssignments.getAssignments(isolateId).stream().map(MicroAstPanelAssignment::getPanelId)
                .collect(Collectors.toSet());
    }

    private String defaultPanel(String organismId) {
        em.flush();
        em.clear();
        return organisms.get(organismId).orElseThrow().getDefaultAstPanelId();
    }

    private record ClaimedTwice(String organism, String genusPanel, String speciesPanel) {
    }

    private ClaimedTwice claimedByGenusAndSpecies() {
        var ref = fixtures.createReferenceData(method);
        String genus = "Claimed" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String organism = fixtures.createOrganism(genus + " coli", "Enterobacterales", null).getId();
        var byGenus = referenceAdmin.getAstPanel(ref.panel().getId());
        byGenus.id = null;
        byGenus.name = "Genus panel " + genus;
        byGenus.defaultFor = List.of(genus);
        String genusPanel = referenceAdmin.createPanel(byGenus, writer).id;
        String bySpecies = republish(ref.panel().getId(), form -> form.defaultFor = List.of(genus + " coli"));
        return new ClaimedTwice(organism, genusPanel, bySpecies);
    }

    @Test
    public void aRepublishThatTakesTheOrganismOutOfDefaultForRetiresItsUnstartedDefaultAssignment() {
        var ref = fixtures.createReferenceData(method);
        String claimed = republish(ref.panel().getId(),
                form -> form.defaultFor = List.of(ref.organism().getDisplayName()));
        String id = identified(ref.organism().getId());
        assertEquals(Set.of(claimed), openPanels(id));

        republish(claimed, form -> form.defaultFor = List.of());

        assertEquals(Set.of(), openPanels(id));
        var rows = assignmentRows.getByIsolateId(id);
        assertEquals(1, rows.size());
        assertNotNull(rows.getFirst().getRetiredAt());
    }

    @Test
    public void aRepublishThatTakesTheOrganismOutOfDefaultForAssignsThePanelThatStillClaimsIt() {
        var claims = claimedByGenusAndSpecies();
        String id = identified(claims.organism());
        assertEquals(Set.of(claims.speciesPanel()), openPanels(id));

        republish(claims.speciesPanel(), form -> form.defaultFor = List.of());

        assertEquals(Set.of(claims.genusPanel()), openPanels(id));
    }

    @Test
    public void aSwitchedOffRepublishRetiresUnstartedDefaultAndHandPickedAssignments() {
        var ref = fixtures.createReferenceData(method);
        var other = fixtures.createReferenceData(method);
        String panel = ref.panel().getId();
        String defaulted = identified(ref.organism().getId());
        String handPicked = identified(other.organism().getId());
        panelAssignments.assign(handPicked, panel, writer);

        republish(panel, form -> form.active = false);

        assertEquals(Set.of(), openPanels(defaulted));
        assertEquals(Set.of(other.panel().getId()), openPanels(handPicked));
    }

    @Test
    public void anActiveRepublishMovesUnstartedDefaultAndHandPickedAssignmentsToTheNewVersion() {
        var ref = fixtures.createReferenceData(method);
        var other = fixtures.createReferenceData(method);
        String panel = ref.panel().getId();
        String defaulted = identified(ref.organism().getId());
        String handPicked = identified(other.organism().getId());
        panelAssignments.assign(handPicked, panel, writer);

        String published = republish(panel, form -> {
        });

        assertEquals(Set.of(published), openPanels(defaulted));
        assertEquals(Set.of(published, other.panel().getId()), openPanels(handPicked));
    }

    @Test
    public void aSwitchedOffRepublishLeavesAnIsolateWithALiveRunOnItsVersion() {
        var ref = fixtures.createReferenceData(method);
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        String panel = ref.panel().getId();
        String id = identified(ref.organism().getId());
        ast.startRun(id, panel, ref.standard().getId(), writer);

        republish(panel, form -> form.active = false);

        assertEquals(Set.of(panel), openPanels(id));
    }

    @Test
    public void aSwitchedOffPanelIsNoOrganismsDefaultAndNoLongerTheOrderedPanel() {
        var ref = fixtures.createReferenceData(method);
        String claimedOrganism = fixtures
                .createOrganism("Switched off claim " + UUID.randomUUID(), "Enterobacterales", null).getId();
        String claiming = republish(ref.panel().getId(),
                form -> form.defaultFor = List.of(organisms.get(claimedOrganism).orElseThrow().getDisplayName()));
        assertEquals(claiming, defaultPanel(ref.organism().getId()));
        assertEquals(claiming, defaultPanel(claimedOrganism));
        String id = identified(ref.organism().getId());

        String switchedOff = republish(claiming, form -> form.active = false);

        assertEquals(List.of(), organisms.getByDefaultAstPanelId(switchedOff));
        assertNull(defaultPanel(ref.organism().getId()));
        assertNull(defaultPanel(claimedOrganism));
        var setup = ast.getSetup(id);
        assertNull(setup.orderedPanelId);
        assertEquals("UNASSIGNED", setup.panelProvenance);
    }

    @Test
    public void aSwitchedOffPanelHandsItsOrganismToThePanelThatStillClaimsIt() {
        var claims = claimedByGenusAndSpecies();
        String id = identified(claims.organism());
        assertEquals(Set.of(claims.speciesPanel()), openPanels(id));

        republish(claims.speciesPanel(), form -> form.active = false);

        assertEquals(claims.genusPanel(), defaultPanel(claims.organism()));
        assertEquals(Set.of(claims.genusPanel()), openPanels(id));
    }

    @Test
    public void switchingAPanelBackOnGivesBackTheDefaultItStillClaims() {
        var ref = fixtures.createReferenceData(method);
        String organism = fixtures.createOrganism("Switched back claim " + UUID.randomUUID(), "Enterobacterales", null)
                .getId();
        String claiming = republish(ref.panel().getId(),
                form -> form.defaultFor = List.of(organisms.get(organism).orElseThrow().getDisplayName()));
        String switchedOff = republish(claiming, form -> form.active = false);

        String switchedOn = republish(switchedOff, form -> form.active = true);

        assertEquals(switchedOn, defaultPanel(organism));
    }

    @Test
    public void routingMultipleAnalysesAndRetriesRecordsTheReceiptOnceAndNoIsolate() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        for (int n = 0; n < 2; n++) {
            var test = fixtures.createCatalogCultureTest(method);
            test.setTestSection(units.get(c.getLabUnitId()));
            test.setOpensMicrobiologyCase(true);
            test.setMicrobiologyCaseRole("CULTURE");
            tests.update(test);
            var a = fixtures.createAnalysis(source, test);
            routing.routeAnalysis(a, writer);
            routing.routeAnalysis(a, writer);
        }
        assertTrue(reload().isolates.isEmpty());
        assertTrue(cultures.getRows(c.getId()).isEmpty());
        assertEquals(1, activities.getByCaseId(c.getId()).stream()
                .filter(a -> "RECEIVED_ISOLATE".equals(a.getActivityType())).count());
    }

    @Test
    public void cancelsTimestampTiesInCausalOrderRatherThanRandomIdentifierOrder() {
        String id = pick();
        workspace.act(c.getId(), id, "identify", identification(id, organismA), writer);
        reload();
        var original = isolates.get(id).orElseThrow();
        Timestamp baseline = original.getIdentifiedAt();
        Timestamp acknowledged = Timestamp
                .from(Instant.now().minusSeconds(10).truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        original.setMismatchAcknowledgedAt(acknowledged);
        original.setMismatchAcknowledgedBy(validator);
        isolates.update(original);
        release();
        var amendment = amendments.openAmendment(c.getId(), "Correct organism", validator);
        String organismC = fixtures.createOrganism("M5 organism C " + UUID.randomUUID(), "M5", null).getId();
        Timestamp tie = Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        var first = restorationEvent(id, amendment.getId(), "ffffffff-ffff-ffff-ffff-ffffffffffff", 2, organismA,
                organismB, tie);
        first.setPreviousIdentifiedAt(baseline);
        first.setPreviousMismatchAcknowledgedBy(validator);
        first.setPreviousMismatchAcknowledgedAt(acknowledged);
        history.insert(first);
        var second = restorationEvent(id, amendment.getId(), "00000000-0000-0000-0000-000000000000", 3, organismB,
                organismC, tie);
        second.setPreviousIdentifiedAt(tie);
        history.insert(second);
        var current = isolates.get(id).orElseThrow();
        current.setOrganismId(organismC);
        current.setIdentifiedAt(tie);
        current.setMismatchAcknowledgedBy(null);
        current.setMismatchAcknowledgedAt(null);
        isolates.update(current);
        reload();
        amendments.cancelAmendment(c.getId(), "Cancel both corrections", validator);
        var restored = reload().isolates.getFirst();
        assertEquals(organismA, restored.organismId());
        assertEquals(baseline, restored.identifiedAt());
        assertEquals(validator, restored.mismatchAcknowledgedBy());
        assertEquals(acknowledged, restored.mismatchAcknowledgedAt());
        assertEquals(organismB, history.get(first.getId()).orElseThrow().getNewOrganismId());
        assertEquals(organismC, history.get(second.getId()).orElseThrow().getNewOrganismId());
    }

    @Test
    public void cancellingReceivedIdentificationAmendmentRestoresAcknowledgmentAndAllFields() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        receivedService.receive(c.getId(), source, writer);
        String id = pick();
        var facility = new org.openelisglobal.organization.valueholder.Organization();
        facility.setOrganizationName("M5 amendment sender " + UUID.randomUUID());
        facility.setIsActive("Y");
        facility.setMlsSentinelLabFlag("N");
        facility.setSysUserId(writer);
        organizations.insert(facility);
        var origin = new MicroIsolateWorkspaceRequestForm();
        origin.originalSpecimenTypeId = c.getSampleTypeId();
        origin.sendingOrganizationId = facility.getId();
        origin.reportedOrganismId = organismA;
        workspace.act(c.getId(), id, "received-origin", origin, writer);
        reload();
        var initial = identification(id, organismB);
        initial.identificationStatus = "PRELIMINARY";
        initial.significance = "COLONIZER";
        workspace.act(c.getId(), id, "identify", initial, writer);
        reload();
        var ack = identification(id, organismB);
        ack.reason = "Reviewed sender mismatch";
        workspace.act(c.getId(), id, "acknowledge", ack, validator);
        var baseline = reload().isolates.getFirst();
        assertNotNull(baseline.mismatchAcknowledgedAt());
        release();
        amendments.openAmendment(c.getId(), "Confirm organism", validator);
        var change = identification(id, organismA);
        change.identificationMethod = fixtures.createMethodId();
        change.confidence = new BigDecimal("99");
        change.significance = "CONTAMINANT";
        workspace.act(c.getId(), id, "reidentify", change, validator);
        reload();
        amendments.cancelAmendment(c.getId(), "Withdraw confirmation", validator);
        var restored = reload().isolates.getFirst();
        assertEquals(baseline.organismId(), restored.organismId());
        assertEquals(baseline.status(), restored.status());
        assertEquals(baseline.method(), restored.method());
        assertEquals(baseline.confidence(), restored.confidence());
        assertEquals(baseline.significance(), restored.significance());
        assertEquals(baseline.identifiedAt(), restored.identifiedAt());
        assertEquals(baseline.mismatchAcknowledgedBy(), restored.mismatchAcknowledgedBy());
        assertEquals(baseline.mismatchAcknowledgedAt(), restored.mismatchAcknowledgedAt());
        assertFalse(readiness.getReadiness(c.getId()).blockers.contains("REPORTED_IDENTIFICATION_MISMATCH"));
    }

    @Test
    public void receivedGrowthCannotBePickedIntoAnotherIsolate() {
        var row = existingReceivedCulture();
        int activityCount = activities.getAllMatching("caseId", c.getId()).size();
        var request = new MicroIsolateWorkspaceRequestForm();
        request.cultureId = row.getId();
        request.gramStain = "Gram negative rods";
        request.significance = "SIGNIFICANT";

        assertEquals("MICROBIOLOGY_ISOLATE_RECEIVED_SOURCE",
                assertThrows(IllegalArgumentException.class, () -> workspace.pick(c.getId(), request, writer))
                        .getMessage());

        var form = reload();
        assertEquals(1, form.isolates.size());
        assertEquals("ISO-1", form.isolates.getFirst().label());
        assertTrue(form.isolates.getFirst().received());
        assertEquals(1, isolates.getAllMatching("caseId", c.getId()).size());
        assertEquals(activityCount, activities.getAllMatching("caseId", c.getId()).size());
    }

    @Test
    public void receivedCultureRejectsActionsWithoutChangingItsOriginOrHistory() {
        var row = existingReceivedCulture();
        Timestamp receivedAt = row.getOccurredAt();
        int activityCount = activities.getAllMatching("caseId", c.getId()).size();
        var request = new MicroCultureRequestForm();
        request.positiveAt = receivedAt;
        request.inoculatedAt = receivedAt;
        request.outcome = "GROWTH";
        request.signal = "Would incorrectly propose a negative received culture";
        request.readingId = createCultureChoice("Culture reading");
        request.extendBy = BigDecimal.ONE;
        request.unit = "HOURS";
        request.reasonId = createCultureChoice("Extend incubation reason");
        var choices = cultureService.getCatalog();
        assertTrue(choices.readings.stream().anyMatch(choice -> request.readingId.equals(choice.getId())));
        assertTrue(choices.extensionReasons.stream().anyMatch(choice -> request.reasonId.equals(choice.getId())));

        for (String action : List.of("positive-time", "inoculated-time", "reading", "extension", "negative-proposal",
                "outcome")) {
            assertEquals("MICROBIOLOGY_CULTURE_RECEIVED_ISOLATE_LOCKED", assertThrows(IllegalArgumentException.class,
                    () -> cultureService.act(c.getId(), row.getId(), action, request, writer)).getMessage());
        }

        assertTrue(reload().isolates.getFirst().received());
        var stored = cultures.getRows(c.getId()).getFirst();
        assertEquals("RECEIVED_ISOLATE", stored.getPositiveSource());
        assertEquals("GROWTH", stored.getOutcome());
        assertEquals(receivedAt, stored.getOccurredAt());
        assertEquals(receivedAt, stored.getOutcomeAt());
        assertNull(stored.getPositiveAt());
        assertTrue(stored.getReadings().isEmpty());
        assertTrue(stored.getExtensions().isEmpty());
        assertTrue(stored.getProposals().isEmpty());
        assertEquals(activityCount, activities.getAllMatching("caseId", c.getId()).size());
    }

    /**
     * Own valid coded choices instead of depending on migration seeds removed by
     * earlier dictionary fixtures.
     */
    private String createCultureChoice(String categoryName) {
        var category = dictionaryCategories.getDictionaryCategoryByName(categoryName);
        if (category == null) {
            category = new org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory();
            category.setCategoryName(categoryName);
            category.setDescription(categoryName);
            category.setLocalAbbreviation("M5" + UUID.randomUUID().toString().substring(0, 8));
            category.setSysUserId(writer);
            dictionaryCategories.insert(category);
        }
        var choice = new org.openelisglobal.dictionary.valueholder.Dictionary();
        choice.setDictionaryCategory(category);
        choice.setDictEntry("M5 culture choice " + UUID.randomUUID());
        choice.setIsActive("Y");
        choice.setSortOrder(1);
        choice.setSysUserId(writer);
        return dictionaries.insert(choice);
    }

    @Test
    public void theReferringLabsIdentificationAndAstAreReadBackApartFromTheLaboratorysOwn() {
        existingReceivedCulture();
        var lab = new org.openelisglobal.organization.valueholder.Organization();
        lab.setOrganizationName("Referring lab " + UUID.randomUUID());
        lab.setMlsSentinelLabFlag("N");
        lab.setIsActive("Y");
        organizations.insert(lab);
        var reference = fixtures.createReferenceData(method);
        var isolate = isolates.getAllMatching("caseId", c.getId()).getFirst();
        isolate.setReceivedFromOrganizationId(lab.getId());
        isolate.setOriginalSpecimenTypeId(source.getTypeOfSampleId());
        isolate.setReportedOrganismId(organismA);
        isolate.setReportedIdentificationMethod("API 20E");
        isolate.setReportedPerformer("J. Kila, provincial laboratory");
        isolates.update(isolate);
        var zone = new org.openelisglobal.microbiology.valueholder.MicroReferringAstResult();
        zone.setIsolateId(isolate.getId());
        zone.setAntibioticId(reference.antibiotic().getId());
        zone.setMethod("DISK");
        zone.setRawValue(new BigDecimal("14"));
        zone.setInterpretation("RESISTANT");
        zone.setStandard("CLSI 2024");
        zone.setEnteredBy(writer);
        zone.setEnteredAt(Timestamp.from(Instant.now()));
        zone.setSysUserId(writer);
        referringResults.insert(zone);
        em.flush();
        em.clear();

        var read = referring.get(isolate.getId());

        assertEquals(lab.getId(), read.sendingOrganizationId());
        assertEquals(lab.getOrganizationName(), read.sendingOrganizationName());
        assertEquals(organismA, read.reportedOrganismId());
        assertEquals("API 20E", read.identificationMethod());
        assertEquals("J. Kila, provincial laboratory", read.performer());
        assertEquals(java.util.List.of(new org.openelisglobal.microbiology.form.MicroReferringResultForm.Agent(
                reference.antibiotic().getId(), reference.antibiotic().getDisplayName(), "DISK",
                new BigDecimal("14.0000"), "RESISTANT", "CLSI 2024")), read.agents());
        assertNull(isolates.get(isolate.getId()).orElseThrow().getOrganismId());
    }

    @Test
    public void aReferredIsolateShowsEachAgentBesideTheReferringLabsResultAndGradesTheDisagreement() {
        var ref = fixtures.createReferenceData(method);
        String id = referredWithMajorDiscrepancy(ref);
        assertNull(reload().isolates.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow().referralAgents()
                .getFirst().grade());
        ast.reviewRun(ast.getRunsForIsolate(id).getFirst().getId(), validator);

        var isolate = reload().isolates.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();

        assertEquals(
                List.of(new org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService.Comparison(
                        ref.antibiotic().getDisplayName(), "DISK", "RESISTANT", "MIC", "SUSCEPTIBLE", "MAJOR")),
                isolate.referralAgents());
    }

    @Test
    public void theComparisonGradesTheReadingTheReportUsesNotANewerRepeatStillInProgress() {
        var ref = fixtures.createReferenceData(method);
        String id = referredWithMajorDiscrepancy(ref);
        var run = ast.getRunsForIsolate(id).getFirst();
        ast.reviewRun(run.getId(), validator);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture grew",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(ref.antibiotic().getId()), null, null,
                writer);
        ast.recordReading(repeat.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("64"), writer);

        var agent = reload().isolates.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow().referralAgents()
                .getFirst();

        assertEquals("SUSCEPTIBLE", agent.cphl());
        assertEquals("MAJOR", agent.grade());
    }

    @Test
    public void anAgentTheNewestReviewedAttemptDidNotTestIsNotGraded() {
        var ref = fixtures.createReferenceData(method);
        String id = referredWithMajorDiscrepancy(ref);
        var run = ast.getRunsForIsolate(id).getFirst();
        ast.reviewRun(run.getId(), validator);
        reportChoices.clear(id);
        var repeat = ast.startRepeatRun(run.getId(), MicroAstAttemptType.REPEAT, "Subculture grew",
                MicroAstTechnique.BROTH_MICRODILUTION, List.of(), List.of(ref.antibiotic().getId()), null, null,
                writer);
        ast.markNotTested(repeat.getId(), ref.antibiotic().getId(), "CONTAMINATED", null, writer);
        ast.reviewRun(repeat.getId(), validator);

        var agent = reload().isolates.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow().referralAgents()
                .getFirst();

        assertNull(agent.cphl());
        assertNull(agent.grade());
    }

    @Test
    public void aRunAwaitingRepeatAfterReidentificationIsNotGraded() {
        var ref = fixtures.createReferenceData(method);
        String id = referredWithMajorDiscrepancy(ref);
        workspace.act(c.getId(), id, "reidentify", identification(id, organismA), validator);

        var agent = reload().isolates.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow().referralAgents()
                .getFirst();

        assertNull(agent.cphl());
        assertNull(agent.grade());
    }

    @Test
    public void aReferralDiscrepancyIsListedInTheCaseHistory() {
        var ref = fixtures.createReferenceData(method);
        String id = referredWithMajorDiscrepancy(ref);
        ast.reviewRun(ast.getRunsForIsolate(id).getFirst().getId(), validator);

        var flags = timeline.getTimeline(c.getId()).stream().filter(a -> "REFERRAL_DISCREPANCY".equals(a.activityType))
                .toList();

        assertEquals(1, flags.size());
        assertEquals(id, flags.getFirst().targetId);
        assertTrue(flags.getFirst().structuredData.contains("\"grade\":\"MAJOR\""));
    }

    @Test
    public void referralDiscrepanciesAreCountedPerReferringLabOverAPeriod() {
        var lab = new org.openelisglobal.organization.valueholder.Organization();
        lab.setOrganizationName("Referring lab " + UUID.randomUUID());
        lab.setMlsSentinelLabFlag("N");
        lab.setIsActive("Y");
        organizations.insert(lab);
        String id = referredWithMajorDiscrepancy(fixtures.createReferenceData(method));
        ast.reviewRun(ast.getRunsForIsolate(id).getFirst().getId(), validator);
        var isolate = isolates.get(id).orElseThrow();
        isolate.setReceivedFromOrganizationId(lab.getId());
        isolates.update(isolate);
        var received = java.time.LocalDate.now().minusDays(10);
        em.createQuery("update Sample s set s.receivedTimestamp = :received where s.id = :id")
                .setParameter("received", Timestamp.valueOf(received.atTime(9, 0)))
                .setParameter("id", source.getSample().getId()).executeUpdate();
        em.flush();
        em.clear();

        assertEquals(
                List.of(new org.openelisglobal.microbiology.service.MicroReferralDiscrepancyService.Count(lab.getId(),
                        lab.getOrganizationName(), "MAJOR", 1)),
                discrepancies.counts(received, received).stream().filter(n -> lab.getId().equals(n.referringLabId()))
                        .toList());
        assertTrue(discrepancies.counts(received.plusDays(1), java.time.LocalDate.now()).stream()
                .noneMatch(n -> lab.getId().equals(n.referringLabId())));
    }

    private String referredWithMajorDiscrepancy(MicrobiologyTestFixtures.ReferenceData ref) {
        String id = pick();
        breakpointAdminService.activate(ref.standard().getId(), new java.sql.Date(System.currentTimeMillis()),
                fixtures.defaultUserId());
        workspace.act(c.getId(), id, "identify", identification(id, ref.organism().getId()), writer);
        var run = ast.startRun(id, ref.panel().getId(), ref.standard().getId(), writer);
        ast.recordReading(run.getId(), ref.antibiotic().getId(), MicroAstMethod.MIC, new BigDecimal("4"), writer);
        var zone = new org.openelisglobal.microbiology.valueholder.MicroReferringAstResult();
        zone.setIsolateId(id);
        zone.setAntibioticId(ref.antibiotic().getId());
        zone.setMethod("DISK");
        zone.setRawValue(new BigDecimal("14"));
        zone.setInterpretation("RESISTANT");
        zone.setEnteredBy(writer);
        zone.setEnteredAt(Timestamp.from(Instant.now()));
        zone.setSysUserId(writer);
        referringResults.insert(zone);
        em.flush();
        em.clear();
        return id;
    }

    private MicroCaseInoculation existingReceivedCulture() {
        source = sampleItems.get(source.getId());
        source.setTypeOfSample(isolateType);
        sampleItems.update(source);
        var at = Timestamp.from(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        var activity = new MicroCaseActivity();
        activity.setCaseId(c.getId());
        activity.setActivityType("RECEIVED_ISOLATE");
        activity.setPerformedBy(writer);
        activity.setOccurredAt(at);
        activities.insert(activity);
        var row = new MicroCaseInoculation();
        row.setCaseId(c.getId());
        row.setSourceSampleItemId(source.getId());
        row.setActivityId(activity.getId());
        row.setContainerIdentifier("M5-" + UUID.randomUUID());
        row.setMedia("Received isolate");
        row.setNotTracked(true);
        row.setOccurredAt(at);
        row.setPerformedBy(writer);
        row.setOutcome("GROWTH");
        row.setOutcomeAt(at);
        row.setOutcomeBy(writer);
        row.setPositiveSource("RECEIVED_ISOLATE");
        row.setSysUserId(writer);
        cultures.insert(row);
        var isolate = new MicroIsolate();
        isolate.setCaseId(c.getId());
        isolate.setIsolateLabel("ISO-1");
        isolate.setSourceCultureId(row.getId());
        isolate.setSourceCulture(row);
        isolate.setSourceSampleItemId(source.getId());
        isolate.setSampleItemId(source.getId());
        isolate.setCreatedBy(writer);
        isolate.setCreatedAt(at);
        isolate.setSysUserId(writer);
        isolates.insert(isolate);
        reload();
        return cultures.getRows(c.getId()).getFirst();
    }

    @Test
    public void minimalReferralsPersistWithoutOptionalReasonDateOrTransportNotes() {
        var request = minimalReferralRequest();
        for (boolean blankFields : List.of(false, true)) {
            request.referral.setReferralReasonId(blankFields ? " " : null);
            request.referral.setReferredSendDate(blankFields ? " " : null);
            request.referral.setSubcontractNotes(blankFields ? "" : null);
            workspace.act(c.getId(), pick(), "referral", request, writer);
            reload();
        }

        var form = reload();
        assertTrue(form.referred);
        var children = form.isolates.stream().map(MicroIsolateWorkspaceForm.Isolate::sampleItemId).toList();
        var linked = referrals.getWorkspaceReferrals(children);
        assertEquals(2, linked.size());
        assertEquals(new HashSet<>(children),
                new HashSet<>(linked.stream().map(r -> r.getAnalysis().getSampleItem().getId()).toList()));
        for (var referral : linked) {
            assertEquals(request.referral.getReferredInstituteId(), referral.getOrganization().getId());
            assertEquals("DRAFT", referral.getStatus().name());
            assertNull(referral.getReferralReasonId());
            assertNull(referral.getSentDate());
            assertTrue(referral.getSubcontract().getSubcontractNotes() == null
                    || referral.getSubcontract().getSubcontractNotes().isBlank());
        }
    }

    @Test
    public void suppliedReferralReasonDateAndTransportNotesStillRequireValidValues() {
        String id = pick();
        var request = minimalReferralRequest();
        request.referral.setReferralReasonId("999999999");
        assertEquals("MICROBIOLOGY_ISOLATE_REFERRAL_REASON", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), id, "referral", request, writer)).getMessage());

        var reason = new org.openelisglobal.referral.valueholder.ReferralReason();
        reason.setName("M5 " + UUID.randomUUID().toString().substring(0, 12));
        reason.setSysUserId(writer);
        reasons.insert(reason);
        request.referral.setReferralReasonId(reason.getId());
        request.referral.setSubcontractNotes("Transport at room temperature");
        String today = org.openelisglobal.common.util.DateUtil.getCurrentDateAsText();
        String future = org.openelisglobal.common.util.DateUtil
                .formatDateAsText(Date.from(Instant.now().plusSeconds(172800)));
        for (String date : List.of("not a date", "99/99/2000", today + " trailing text", future)) {
            request.referral.setReferredSendDate(date);
            assertEquals("MICROBIOLOGY_ISOLATE_REFERRAL_DATE", assertThrows(IllegalArgumentException.class,
                    () -> workspace.act(c.getId(), id, "referral", request, writer)).getMessage());
        }
        request.referral.setReferredSendDate(today);
        request.referral.setSubcontractNotes("x".repeat(2001));
        assertEquals("MICROBIOLOGY_ISOLATE_TEXT", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), id, "referral", request, writer)).getMessage());
        assertTrue(reload().referrals.isEmpty());
        assertTrue(
                referrals.getWorkspaceReferrals(cultures.getSources(c.getId()).stream().map(SampleItem::getId).toList())
                        .isEmpty());
    }

    @Test
    public void legacyNullStatusReferralRemainsOpenAndBlocksAnotherDraft() {
        var request = minimalReferralRequest();
        String isolateId = pick();
        workspace.act(c.getId(), isolateId, "referral", request, writer);
        var created = reload().referrals.getFirst();
        var referral = em.find(org.openelisglobal.referral.valueholder.Referral.class, created.id());
        referral.setStatus(null);
        assertTrue(reload().referred);
        assertEquals("MICROBIOLOGY_ISOLATE_REFERRAL_EXISTS", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), isolateId, "referral", request, writer)).getMessage());
        assertEquals(1, reload().referrals.size());
        assertEquals(created.id(), reload().referrals.getFirst().id());
    }

    @Test
    public void referralReasonOptionsUseTheSessionLocale() {
        var reason = new org.openelisglobal.referral.valueholder.ReferralReason();
        reason.setName("M5 untranslated " + UUID.randomUUID().toString().substring(0, 8));
        reason.setNameKey("label.button.save");
        reason.setSysUserId(writer);
        reasons.insert(reason);
        var previous = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(Locale.FRENCH);
            var option = workspace.options(c.getId()).reasons.stream().filter(r -> r.getId().equals(reason.getId()))
                    .findFirst().orElseThrow();
            assertEquals(reason.getLocalizedName(), option.getValue());
            assertNotEquals(reason.getName(), option.getValue());
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(previous);
        }
    }

    @Test
    public void referralDestinationsExcludeOrdinaryFacilitiesAndInactiveLabs() {
        var request = minimalReferralRequest();
        var facility = organizations.get(request.referral.getReferredInstituteId());
        var options = workspace.options(c.getId());
        assertTrue(options.referralOrganizations.stream().anyMatch(o -> o.getId().equals(facility.getId())));
        organizations.deleteAllLinksForOrganization(facility.getId());
        options = workspace.options(c.getId());
        assertTrue(options.organizations.stream().anyMatch(o -> o.getId().equals(facility.getId())));
        assertFalse(options.referralOrganizations.stream().anyMatch(o -> o.getId().equals(facility.getId())));
        String isolateId = pick();
        assertEquals("MICROBIOLOGY_ISOLATE_ORGANIZATION", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), isolateId, "referral", request, writer)).getMessage());
        markReferralLab(facility);
        facility.setIsActive("N");
        organizations.update(facility);
        assertFalse(workspace.options(c.getId()).referralOrganizations.stream()
                .anyMatch(o -> o.getId().equals(facility.getId())));
        assertEquals("MICROBIOLOGY_ISOLATE_ORGANIZATION", assertThrows(IllegalArgumentException.class,
                () -> workspace.act(c.getId(), isolateId, "referral", request, writer)).getMessage());
        assertTrue(reload().referrals.isEmpty());
    }

    private void markReferralLab(org.openelisglobal.organization.valueholder.Organization facility) {
        var type = organizationTypes.getOrganizationTypeByName("referralLab");
        if (type == null) {
            type = new org.openelisglobal.organization.valueholder.OrganizationType();
            type.setName("referralLab");
            type.setDescription("Referral laboratory");
            type.setSysUserId(writer);
            organizationTypes.insert(type);
        }
        organizations.linkOrganizationAndType(facility, type.getId());
    }

    @Test
    public void referralHandoffOverridesButDoesNotEraseTheLegacySentDate() {
        var request = minimalReferralRequest();
        workspace.act(c.getId(), pick(), "referral", request, writer);
        var id = reload().referrals.get(0).id();
        var legacy = Timestamp.from(Instant.parse("2026-01-01T10:00:00Z"));
        var handoff = Timestamp.from(Instant.parse("2026-01-02T10:00:00Z"));
        var referral = em.find(org.openelisglobal.referral.valueholder.Referral.class, id);
        referral.setSentDate(legacy);
        referral.getSubcontract().setHandoffDatetime(null);
        assertEquals(legacy, reload().referrals.get(0).sentAt());
        referral = em.find(org.openelisglobal.referral.valueholder.Referral.class, id);
        referral.getSubcontract().setHandoffDatetime(handoff);
        assertEquals(handoff, reload().referrals.get(0).sentAt());
        referral = em.find(org.openelisglobal.referral.valueholder.Referral.class, id);
        referral.setSubcontract(null);
        assertEquals(legacy, reload().referrals.get(0).sentAt());

    }

    @Test
    public void aSpecimenReferralNeverTakesTheCultureAnalysisOfTheSameTest() {
        var request = minimalReferralRequest();
        allowOnSource(request.testId);
        var cultureTest = new MicroCaseAddTestsForm();
        cultureTest.sampleItemId = source.getId();
        cultureTest.placement = "CULTURE";
        cultureTest.cultureId = culture("GROWTH").getId();
        cultureTest.testIds = List.of(request.testId);
        String cultureAnalysis = results.addTests(c.getId(), cultureTest, writer).getFirst().analysisId;

        request.sampleItemId = source.getId();
        workspace.refer(c.getId(), request, writer);

        var referred = referrals.getWorkspaceReferrals(List.of(source.getId())).getFirst().getAnalysis();
        assertNotEquals(cultureAnalysis, referred.getId());
        assertNull(caseAnalyses.getByCaseAndAnalysis(c.getId(), referred.getId()).getCultureId());
    }

    @Test
    public void anOfferedDescendantAliquotCanBeReferred() {
        var request = minimalReferralRequest();
        allowOnSource(request.testId);
        var aliquot = new SampleItem();
        aliquot.setSample(source.getSample());
        aliquot.setParentSampleItem(source);
        aliquot.setTypeOfSample(source.getTypeOfSample());
        aliquot.setSortOrder("2");
        aliquot.setStatusId(source.getStatusId());
        aliquot.setSysUserId(writer);
        sampleItems.insert(aliquot);
        assertTrue(workspace.options(c.getId()).sources.stream().anyMatch(s -> aliquot.getId().equals(s.id())));

        request.sampleItemId = aliquot.getId();
        workspace.refer(c.getId(), request, writer);

        assertEquals(aliquot.getId(), referrals.getWorkspaceReferrals(List.of(aliquot.getId())).getFirst().getAnalysis()
                .getSampleItem().getId());
    }

    @Test
    public void publishingATestOnAnIsolatePublishesTheIsolateSpecimen() throws Exception {
        var request = minimalReferralRequest();
        String isolateId = pick();
        workspace.act(c.getId(), isolateId, "test", request, writer);
        var specimen = sampleItems.get(reload().isolates.getFirst().sampleItemId());
        String analysisId = caseAnalyses.getAnalyses(c.getId()).stream()
                .filter(a -> a.getSampleItem().getId().equals(specimen.getId())).findFirst().orElseThrow().getId();

        var published = new ArrayList<org.hl7.fhir.r4.model.Resource>();
        var target = (org.openelisglobal.dataexchange.fhir.service.FhirTransformServiceImpl) org.springframework.test.util.AopTestUtils
                .getUltimateTargetObject(fhir);
        var store = org.springframework.test.util.ReflectionTestUtils.getField(target, "fhirPersistanceService");
        org.springframework.test.util.ReflectionTestUtils.setField(target, "fhirPersistanceService",
                new org.openelisglobal.dataexchange.fhir.service.FhirPersistanceServiceImpl() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public org.hl7.fhir.r4.model.Bundle createUpdateFhirResourcesInFhirStore(
                            FhirOperations operations) {
                        published.addAll(
                                ((Map<String, org.hl7.fhir.r4.model.Resource>) org.springframework.test.util.ReflectionTestUtils
                                        .getField(operations, "updateResources")).values());
                        return new org.hl7.fhir.r4.model.Bundle();
                    }
                });
        try {
            target.transformAnalysisByIds(List.of(analysisId));
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(target, "fhirPersistanceService", store);
        }

        assertTrue(published.stream().anyMatch(r -> r instanceof org.hl7.fhir.r4.model.Specimen
                && specimen.getFhirUuidAsString().equals(r.getIdElement().getIdPart())));
    }

    private void allowOnSource(String testId) {
        var mapping = new org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest();
        mapping.setTypeOfSampleId(source.getTypeOfSampleId());
        mapping.setTestId(testId);
        mapping.setSysUserId(writer);
        sampleTests.insert(mapping);
    }

    private MicroIsolateWorkspaceRequestForm minimalReferralRequest() {
        var test = fixtures.createCatalogTest();
        test.setTestSection(units.get(c.getLabUnitId()));
        tests.update(test);
        var mapping = new org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest();
        mapping.setTypeOfSampleId(isolateType.getId());
        mapping.setTestId(test.getId());
        mapping.setSysUserId(writer);
        sampleTests.insert(mapping);
        var facility = new org.openelisglobal.organization.valueholder.Organization();
        facility.setOrganizationName("M5 optional referral " + UUID.randomUUID());
        facility.setIsActive("Y");
        facility.setMlsSentinelLabFlag("N");
        facility.setSysUserId(writer);
        organizations.insert(facility);
        markReferralLab(facility);
        var request = new MicroIsolateWorkspaceRequestForm();
        request.sampleTypeId = isolateType.getId();
        request.testId = test.getId();
        request.referral = new ReferralItem();
        request.referral.setReferredInstituteId(facility.getId());
        return request;
    }

    private MicroIsolateIdentificationEvent restorationEvent(String isolateId, String amendmentId, String id,
            long sequence, String before, String after, Timestamp at) {
        var e = new MicroIsolateIdentificationEvent();
        e.setId(id);
        e.setIsolateId(isolateId);
        e.setAmendmentId(amendmentId);
        e.setEventSequence(sequence);
        e.setEventType("REIDENTIFIED");
        e.setPreviousOrganismId(before);
        e.setNewOrganismId(after);
        e.setPreviousSignificance("UNKNOWN");
        e.setNewSignificance("UNKNOWN");
        e.setPreviousIdentificationStatus("CONFIRMED");
        e.setNewIdentificationStatus("CONFIRMED");
        e.setIdentifiedAt(at);
        e.setChangedAt(at);
        e.setChangedBy(validator);
        e.setReason("Correction fixture");
        return e;
    }

    @Test
    public void onlyCultureWorkRequiresAnIsolateBeforeFinalRelease() {
        var link = new MicroCaseAnalysis();
        link.setCaseId(c.getId());
        link.setAnalysisId(fixtures.createAnalysis(source, fixtures.createCatalogTest()).getId());
        link.setPlacement("INITIAL");
        link.setCaseRole(MicroCaseRole.DIRECT);
        em.persist(link);
        em.flush();
        assertFalse(readiness.getReadiness(c.getId()).blockers.contains("ISOLATE_REQUIRED"));
        link.setCaseRole(MicroCaseRole.CULTURE);
        em.flush();
        assertTrue(readiness.getReadiness(c.getId()).blockers.contains("ISOLATE_REQUIRED"));
        link.setCaseRole(MicroCaseRole.DIRECT);
        culture("GROWTH");
        em.flush();
        assertTrue(readiness.getReadiness(c.getId()).blockers.contains("ISOLATE_REQUIRED"));
    }
}
