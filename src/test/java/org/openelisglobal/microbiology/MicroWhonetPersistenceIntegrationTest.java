package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.eqa.service.SampleEQAService;
import org.openelisglobal.eqa.valueholder.SampleEQA;
import org.openelisglobal.microbiology.dao.MicroBreakpointRuleDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.dao.MicroWhonetExportRunDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroWhonetExportQueryForm;
import org.openelisglobal.microbiology.form.MicroWhonetPreviewForm;
import org.openelisglobal.microbiology.form.MicrobiologyUatScenarioForm;
import org.openelisglobal.microbiology.form.MicrobiologyUatScenarioRequestForm;
import org.openelisglobal.microbiology.service.MicroAstService;
import org.openelisglobal.microbiology.service.MicroIsolateService;
import org.openelisglobal.microbiology.service.MicroReportReleaseService;
import org.openelisglobal.microbiology.service.MicroWhonetDatasetService;
import org.openelisglobal.microbiology.service.MicrobiologyUatScenarioService;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.openelisglobal.microbiology.valueholder.MicroWhonetExportRun;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.reports.service.MicroWhonetExportResult;
import org.openelisglobal.reports.service.WHONetReportServiceImpl;
import org.openelisglobal.requester.service.SampleRequesterService;
import org.openelisglobal.requester.valueholder.SampleRequester;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroWhonetPersistenceIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;

    @Autowired
    private MicrobiologyUatScenarioService uatScenarioService;

    @Autowired
    private MicroIsolateService isolateService;

    @Autowired
    private MicroAstService astService;

    @Autowired
    private MicroReportReleaseService reportReleaseService;

    @Autowired
    private MicroWhonetDatasetService datasetService;

    @Autowired
    private MicroBreakpointRuleDAO breakpointRules;

    @Autowired
    private SampleEQAService sampleEQAService;

    @Autowired
    private MicroCaseDAO caseDAO;

    @Autowired
    private MicroWhonetExportRunDAO exportRunDAO;

    @Autowired
    private MicroIsolateDAO isolateDAO;

    @Autowired
    private SampleService sampleService;

    @Autowired
    private SampleHumanService sampleHumanService;

    @Autowired
    private SampleItemService sampleItemService;

    @Autowired
    private TypeOfSampleService typeOfSampleService;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private org.openelisglobal.microbiology.dao.MicroAntibioticDAO antibioticDAO;

    @Autowired
    private org.openelisglobal.microbiology.dao.MicroAstPanelAntibioticDAO panelAntibioticDAO;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private SampleRequesterService sampleRequesterService;

    private String scenarioActor;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        scenarioActor = fixtures.createScenarioActor();
        fixtures.ensureRequiredWorkflowStatuses();
        fixtures.ensureCultureAtmosphere();
    }

    @Test
    public void serviceCreatedFinalCaseIsSelectedAndExportAuditRoundTrips() throws Exception {
        String performedBy = scenarioActor;
        Timestamp collectionDate = Timestamp.valueOf("2026-07-12 09:00:00");
        MicrobiologyUatScenarioForm scenario = releasedCase(collectionDate);
        MicroCase released = caseDAO.get(scenario.caseId).orElseThrow();

        assertTrue(released.getClosedAt().after(new Timestamp(collectionDate.getTime() + 1_000)));
        assertEquals(List.of(released), caseDAO.getFinalizedByCollectionDateRange(collectionDate,
                new Timestamp(collectionDate.getTime() + 1_000)));
        assertFalse(caseDAO
                .getFinalizedByCollectionDateRange(new Timestamp(collectionDate.getTime() - 1_000), collectionDate)
                .contains(released));

        MicroWhonetExportQueryForm exportQuery = exportQuery(scenario, collectionDate);
        WHONetReportServiceImpl reportService = new WHONetReportServiceImpl(datasetService, exportRunDAO);
        MicroWhonetPreviewForm preview = reportService.previewMicrobiologyExport(exportQuery);
        assertTrue(preview.rows.stream().anyMatch(row -> scenario.accessionNumber.equals(row.accessionNumber)));

        MicroWhonetExportResult result = reportService.generateMicrobiologyExport(exportQuery, performedBy);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(result.getContent()));
        MicroWhonetExportRun persisted = exportRunDAO.getAll().stream()
                .filter(candidate -> digest.equals(candidate.getContentSha256())).findFirst().orElseThrow();

        assertEquals(performedBy, persisted.getGeneratedBy());
        assertEquals(result.getFileName(), persisted.getFileName());
        assertEquals(preview.totalCases, persisted.getCaseCount());
        assertEquals(preview.exportableIsolates, persisted.getIsolateCount());
        assertEquals(preview.exportedRows, persisted.getRowCount());
        assertEquals(preview.excludedRows, persisted.getExcludedRowCount());
        assertEquals(List.of(scenario.sampleTypeId), persisted.getPopulationSelection().getSpecimen());
        assertEquals(List.of(scenario.organismId), persisted.getPopulationSelection().getOrganism());
        assertTrue(persisted.getPopulationSelection().getOrigin().isEmpty());
        assertEquals(List.of(MicroIsolateSignificance.CLINICALLY_SIGNIFICANT.name()),
                persisted.getPopulationSelection().getSignificance());
        assertTrue(new String(result.getContent(), java.nio.charset.StandardCharsets.UTF_8)
                .contains(scenario.accessionNumber));
    }

    @Test
    public void aSusceptibleDoseDependentReadingIsExportedAsSdd() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-15 09:00:00");
        AtomicReference<String> sddAntibiotic = new AtomicReference<>();
        MicrobiologyUatScenarioForm scenario = releasedCase(collectionDate, null, provisioned -> {
            sddAntibiotic.set(astService.getPanelAntibiotics(provisioned.astPanelId).get(0).getAntibioticId());
            breakpointRules.getByStandardId(provisioned.activeBreakpointStandardId).stream()
                    .filter(rule -> sddAntibiotic.get().equals(rule.getAntibioticId())).forEach(rule -> {
                        rule.setSusceptibleValue(new BigDecimal("2"));
                        rule.setSddLowerValue(new BigDecimal("4"));
                        rule.setSddUpperValue(new BigDecimal("4"));
                        breakpointRules.update(rule);
                    });
        });

        WHONetReportServiceImpl reportService = new WHONetReportServiceImpl(datasetService, exportRunDAO);
        MicroWhonetPreviewForm preview = reportService.previewMicrobiologyExport(exportQuery(scenario, collectionDate));
        assertTrue(preview.rows.stream().anyMatch(
                row -> scenario.accessionNumber.equals(row.accessionNumber) && "SDD".equals(row.interpretation)));
        assertTrue(preview.warnings.stream().noneMatch(warning -> "AST_INTERPRETATION_REQUIRED".equals(warning.code)));

        LocalDate day = collectionDate.toLocalDateTime().toLocalDate();
        assertEquals(List.of("SDD"),
                datasetService.selectFirstIsolates(day, day).stream().flatMap(isolate -> isolate.results().stream())
                        .filter(result -> sddAntibiotic.get().equals(result.antibioticId()))
                        .map(result -> result.interpretation()).toList());
    }

    @Test
    public void aNotTestedAgentIsExportedWithAnEmptyResultAndNeverCountsAsTested() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-14 09:00:00");
        var cycloserine = new org.openelisglobal.microbiology.valueholder.MicroAntibiotic();
        cycloserine.setDisplayName("Cycloserine");
        cycloserine.setWhonetCode("CYC" + UUID.randomUUID().toString().substring(0, 6));
        MicrobiologyUatScenarioForm scenario = releasedCase(collectionDate, cycloserine, provisioned -> {
        });
        MicroWhonetExportQueryForm exportQuery = exportQuery(scenario, collectionDate);
        WHONetReportServiceImpl reportService = new WHONetReportServiceImpl(datasetService, exportRunDAO);

        var row = reportService.previewMicrobiologyExport(exportQuery).rows.stream()
                .filter(candidate -> cycloserine.getWhonetCode().equals(candidate.antibioticCode)).findFirst()
                .orElseThrow();
        assertEquals("", row.interpretation);
        String line = new String(reportService.generateMicrobiologyExport(exportQuery, scenarioActor).getContent(),
                java.nio.charset.StandardCharsets.UTF_8).lines()
                .filter(candidate -> candidate.contains("\"" + cycloserine.getWhonetCode() + "\"")).findFirst()
                .orElseThrow();
        assertEquals("\"\"", line.split(",")[11]);

        LocalDate day = collectionDate.toLocalDateTime().toLocalDate();
        var first = datasetService.selectFirstIsolates(day, day).stream()
                .filter(candidate -> exportedIsolateId(scenario).equals(candidate.isolateId())).findFirst()
                .orElseThrow();
        assertFalse(first.results().isEmpty());
        assertTrue(first.results().stream().noneMatch(result -> cycloserine.getId().equals(result.antibioticId())));
    }

    @Test
    public void anEqaPanelCaseIsLeftOutOfTheWhonetPreview() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-13 09:00:00");
        MicrobiologyUatScenarioForm scenario = releasedCase(collectionDate);
        MicroWhonetExportQueryForm exportQuery = exportQuery(scenario, collectionDate);
        WHONetReportServiceImpl reportService = new WHONetReportServiceImpl(datasetService, exportRunDAO);
        assertTrue(reportService.previewMicrobiologyExport(exportQuery).rows.stream()
                .anyMatch(row -> scenario.accessionNumber.equals(row.accessionNumber)));

        SampleEQA eqa = new SampleEQA();
        eqa.setSampleId(Long.valueOf(caseDAO.get(scenario.caseId).orElseThrow().getSampleId()));
        eqa.setIsEqaSample(true);
        eqa.setSysUserId(scenarioActor);
        sampleEQAService.insert(eqa);

        MicroWhonetPreviewForm preview = reportService.previewMicrobiologyExport(exportQuery);
        assertTrue(preview.rows.stream().noneMatch(row -> scenario.accessionNumber.equals(row.accessionNumber)));
        assertEquals(0, preview.totalCases);
    }

    @Test
    public void eachExportedRowNamesItsOrdersReferringSiteAndWard() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-16 09:00:00");
        MicrobiologyUatScenarioForm referred = releasedCase(collectionDate);
        String sampleId = caseDAO.get(referred.caseId).orElseThrow().getSampleId();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        orderedBy(sampleId, "Gerehu General Hospital " + suffix,
                org.openelisglobal.common.services.TableIdService.getInstance().REFERRING_ORG_TYPE_ID);
        orderedBy(sampleId, "Children's Ward " + suffix,
                org.openelisglobal.common.services.TableIdService.getInstance().REFERRING_ORG_DEPARTMENT_TYPE_ID);

        assertEquals(List.of("Gerehu General Hospital " + suffix, "Children's Ward " + suffix),
                institutionAndWard(referred, collectionDate));
    }

    @Test
    public void anOrderWithNoReferringSiteIsExportedAsThisLaboratoryWithNoWard() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-17 09:00:00");
        MicrobiologyUatScenarioForm walkIn = releasedCase(collectionDate);
        var properties = org.openelisglobal.common.util.ConfigurationProperties.getInstance();
        var siteName = org.openelisglobal.common.util.ConfigurationProperties.Property.SiteName;
        String configured = properties.getPropertyValue(siteName);
        properties.setPropertyValue(siteName, "Central Public Health Laboratory");
        try {
            assertEquals(List.of("Central Public Health Laboratory", ""), institutionAndWard(walkIn, collectionDate));
        } finally {
            properties.setPropertyValue(siteName, configured);
        }
    }

    private void orderedBy(String sampleId, String name, String organizationTypeId) {
        assertFalse(organizationTypeId.isBlank());
        var organization = new Organization();
        organization.setOrganizationName(name);
        organization.setIsActive("Y");
        organization.setMlsSentinelLabFlag("N");
        organization.setSysUserId(scenarioActor);
        organizationService.insert(organization);
        var type = new org.openelisglobal.organization.valueholder.OrganizationType();
        type.setId(organizationTypeId);
        type.setName("referring " + organizationTypeId);
        type.setLastupdatedFields();
        entityManager.unwrap(org.hibernate.Session.class).replicate(type, org.hibernate.ReplicationMode.IGNORE);
        organizationService.linkOrganizationAndType(organization, organizationTypeId);
        var requester = new SampleRequester();
        requester.setSampleId(Long.parseLong(sampleId));
        requester.setRequesterId(organization.getId());
        requester.setRequesterTypeId(
                org.openelisglobal.common.services.TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        requester.setSysUserId(scenarioActor);
        sampleRequesterService.insert(requester);
    }

    private List<String> institutionAndWard(MicrobiologyUatScenarioForm scenario, Timestamp collectionDate) {
        var csv = new String(
                new WHONetReportServiceImpl(datasetService, exportRunDAO)
                        .generateMicrobiologyExport(exportQuery(scenario, collectionDate), scenarioActor).getContent(),
                java.nio.charset.StandardCharsets.UTF_8).lines().toList();
        List<String> header = List.of(csv.get(0).split(","));
        assertTrue(csv.get(0), header.containsAll(List.of("\"INSTITUTION\"", "\"WARD\"")));
        String[] row = csv.stream().filter(line -> line.contains("\"" + scenario.accessionNumber + "\"")).findFirst()
                .orElseThrow().split(",");
        return List.of(row[header.indexOf("\"INSTITUTION\"")].replace("\"", ""),
                row[header.indexOf("\"WARD\"")].replace("\"", ""));
    }

    private MicrobiologyUatScenarioForm releasedCase(Timestamp collectionDate) {
        return releasedCase(collectionDate, null, scenario -> {
        });
    }

    private MicrobiologyUatScenarioForm releasedCase(Timestamp collectionDate,
            org.openelisglobal.microbiology.valueholder.MicroAntibiotic notTested,
            Consumer<MicrobiologyUatScenarioForm> beforeReadings) {
        String performedBy = scenarioActor;
        MicrobiologyUatScenarioRequestForm request = new MicrobiologyUatScenarioRequestForm();
        request.scenario = "M4";
        request.scenarioKey = "integration-m4-" + UUID.randomUUID();
        MicrobiologyUatScenarioForm scenario = uatScenarioService.provision(request, performedBy);

        SampleItem sampleItem = sampleItemService.get(scenario.sampleItemId);
        sampleItem.setCollectionDate(collectionDate);
        sampleItem.setSysUserId(performedBy);
        sampleItemService.update(sampleItem);

        TypeOfSample sampleType = typeOfSampleService.get(scenario.sampleTypeId);
        sampleType.setWhonetCode("BLD");
        sampleType.setSysUserId(performedBy);
        typeOfSampleService.update(sampleType);

        beforeReadings.accept(scenario);
        MicroIsolate isolate = isolateService.createIsolate(scenario.caseId, "WHONET-INTEGRATION", "Gram negative rods",
                "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, performedBy);
        isolateService.updateIdentification(isolate.getId(), scenario.organismId, "Reference organism (integration)",
                MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, MicroIsolateIdentificationStatus.CONFIRMED,
                "MALDI_TOF", new BigDecimal("99.5"), performedBy);
        fixtures.prepareAstCase(caseDAO.get(scenario.caseId).orElseThrow(), performedBy);
        if (notTested != null) {
            antibioticDAO.insert(notTested);
            var ordered = new org.openelisglobal.microbiology.valueholder.MicroAstPanelAntibiotic();
            ordered.setPanelId(scenario.astPanelId);
            ordered.setAntibioticId(notTested.getId());
            ordered.setDisplayOrder(99);
            panelAntibioticDAO.insert(ordered);
        }
        MicroAstRun run = astService.startRun(isolate.getId(), scenario.astPanelId, scenario.activeBreakpointStandardId,
                performedBy);
        astService.getPanelAntibiotics(scenario.astPanelId).forEach(ordered -> {
            if (notTested != null && notTested.getId().equals(ordered.getAntibioticId()))
                astService.markNotTested(run.getId(), ordered.getAntibioticId(), "NOT_PERFORMED", null, performedBy);
            else
                astService.recordReading(run.getId(), ordered.getAntibioticId(), MicroAstMethod.MIC,
                        new BigDecimal("4"), performedBy);
        });
        astService.reviewRun(run.getId(), performedBy);
        fixtures.prepareFinalCase(caseDAO.get(scenario.caseId).orElseThrow(), performedBy);
        reportReleaseService.releaseFinal(scenario.caseId, performedBy);

        entityManager.flush();
        entityManager.clear();
        return scenario;
    }

    private MicroWhonetExportQueryForm exportQuery(MicrobiologyUatScenarioForm scenario, Timestamp collectionDate) {
        LocalDate exportDate = collectionDate.toLocalDateTime().toLocalDate();
        MicroWhonetExportQueryForm exportQuery = new MicroWhonetExportQueryForm();
        exportQuery.from = exportDate.toString();
        exportQuery.to = exportDate.toString();
        exportQuery.specimen = List.of(scenario.sampleTypeId);
        exportQuery.organism = List.of(scenario.organismId);
        exportQuery.significance = List.of(MicroIsolateSignificance.CLINICALLY_SIGNIFICANT.name());
        exportQuery.includeUnspecified = true;
        exportQuery.dedup = "FIRST_ISOLATE_7_DAY";
        exportQuery.page = 1;
        exportQuery.pageSize = 20;
        return exportQuery;
    }

    @Test
    public void firstIsolateTieOnOneSpecimenKeepsTheLowerIsolateNumber() {
        String performedBy = scenarioActor;
        MicrobiologyUatScenarioRequestForm request = new MicrobiologyUatScenarioRequestForm();
        request.scenario = "M4";
        request.scenarioKey = "integration-m4-tie-" + UUID.randomUUID();
        MicrobiologyUatScenarioForm scenario = uatScenarioService.provision(request, performedBy);

        Timestamp collectionDate = Timestamp.valueOf("2026-07-14 09:00:00");
        SampleItem sampleItem = sampleItemService.get(scenario.sampleItemId);
        sampleItem.setCollectionDate(collectionDate);
        sampleItem.setSysUserId(performedBy);
        sampleItemService.update(sampleItem);
        TypeOfSample sampleType = typeOfSampleService.get(scenario.sampleTypeId);
        sampleType.setWhonetCode("BLD");
        sampleType.setSysUserId(performedBy);
        typeOfSampleService.update(sampleType);

        List<MicroIsolate> byId = new java.util.ArrayList<>();
        for (String label : List.of("first", "second")) {
            byId.add(isolateService.createIsolate(scenario.caseId, label, "Gram negative rods",
                    "Lactose fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT, performedBy));
        }
        byId.sort(java.util.Comparator.comparing(MicroIsolate::getId));
        MicroIsolate isolateTwo = byId.get(0);
        MicroIsolate isolateOne = byId.get(1);
        isolateTwo.setIsolateLabel("ISO-2");
        isolateDAO.update(isolateTwo);
        isolateOne.setIsolateLabel("ISO-1");
        isolateDAO.update(isolateOne);
        entityManager.flush();

        fixtures.prepareAstCase(caseDAO.get(scenario.caseId).orElseThrow(), performedBy);
        for (MicroIsolate isolate : byId) {
            isolateService.updateIdentification(isolate.getId(), scenario.organismId,
                    "Reference organism (integration)", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                    MicroIsolateIdentificationStatus.CONFIRMED, "MALDI_TOF", new BigDecimal("99.5"), performedBy);
            MicroAstRun run = astService.startRun(isolate.getId(), scenario.astPanelId,
                    scenario.activeBreakpointStandardId, performedBy);
            astService.getPanelAntibiotics(scenario.astPanelId).forEach(ordered -> astService.recordReading(run.getId(),
                    ordered.getAntibioticId(), MicroAstMethod.MIC, new BigDecimal("4"), performedBy));
            astService.reviewRun(run.getId(), performedBy);
        }
        fixtures.prepareFinalCase(caseDAO.get(scenario.caseId).orElseThrow(), performedBy);
        reportReleaseService.releaseFinal(scenario.caseId, performedBy);
        entityManager.flush();

        MicroWhonetExportQueryForm exportQuery = new MicroWhonetExportQueryForm();
        exportQuery.from = "2026-07-14";
        exportQuery.to = "2026-07-14";
        exportQuery.specimen = List.of(scenario.sampleTypeId);
        exportQuery.organism = List.of(scenario.organismId);
        exportQuery.significance = List.of(MicroIsolateSignificance.CLINICALLY_SIGNIFICANT.name());
        exportQuery.includeUnspecified = true;
        exportQuery.page = 1;
        exportQuery.pageSize = 20;
        MicroWhonetPreviewForm preview = new WHONetReportServiceImpl(datasetService, exportRunDAO)
                .previewMicrobiologyExport(exportQuery);

        assertEquals("FIRST_ISOLATE_7_DAY", preview.dedup);
        assertEquals(java.util.Set.of(isolateOne.getId()),
                preview.rows.stream().map(row -> row.isolateId).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    public void firstIsolateTieAcrossOrdersKeepsTheLowerAccessionNumber() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-15 09:00:00");
        List<MicrobiologyUatScenarioForm> byCaseUuid = onePatientAtOneMoment(collectionDate);
        String base = "WT" + String.format("%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
        setAccessionNumber(byCaseUuid.get(0).sampleId, base + "2");
        setAccessionNumber(byCaseUuid.get(1).sampleId, base + "1");

        assertEquals(Set.of(exportedIsolateId(byCaseUuid.get(1))), firstIsolateIds(byCaseUuid, collectionDate));
    }

    @Test
    public void firstIsolateTieOnOneOrderKeepsTheLowerSpecimenNumber() {
        Timestamp collectionDate = Timestamp.valueOf("2026-07-16 09:00:00");
        List<MicrobiologyUatScenarioForm> byCaseUuid = onePatientAtOneMoment(collectionDate);
        String orderId = byCaseUuid.get(1).sampleId;
        moveSpecimen(byCaseUuid.get(0), orderId, "10");
        moveSpecimen(byCaseUuid.get(1), orderId, "2");

        assertEquals(Set.of(exportedIsolateId(byCaseUuid.get(1))), firstIsolateIds(byCaseUuid, collectionDate));
    }

    private List<MicrobiologyUatScenarioForm> onePatientAtOneMoment(Timestamp collectionDate) {
        MicrobiologyUatScenarioForm first = releasedCase(collectionDate);
        MicrobiologyUatScenarioForm second = releasedCase(collectionDate);
        assertEquals(first.organismId, second.organismId);
        SampleHuman probe = new SampleHuman();
        probe.setSampleId(second.sampleId);
        SampleHuman link = sampleHumanService.getDataBySample(probe);
        link.setPatientId(first.patientId);
        link.setSysUserId(scenarioActor);
        sampleHumanService.update(link);
        List<MicrobiologyUatScenarioForm> byCaseUuid = new ArrayList<>(List.of(first, second));
        byCaseUuid.sort(Comparator.comparing(scenario -> scenario.caseId));
        return byCaseUuid;
    }

    private void setAccessionNumber(String sampleId, String accessionNumber) {
        Sample sample = sampleService.get(sampleId);
        sample.setAccessionNumber(accessionNumber);
        sample.setSysUserId(scenarioActor);
        sampleService.update(sample);
    }

    private void moveSpecimen(MicrobiologyUatScenarioForm scenario, String sampleId, String sortOrder) {
        SampleItem specimen = sampleItemService.get(scenario.sampleItemId);
        specimen.setSample(sampleService.get(sampleId));
        specimen.setSortOrder(sortOrder);
        specimen.setSysUserId(scenarioActor);
        sampleItemService.update(specimen);
        MicroCase microCase = caseDAO.get(scenario.caseId).orElseThrow();
        microCase.setSampleId(sampleId);
        caseDAO.update(microCase);
    }

    private String exportedIsolateId(MicrobiologyUatScenarioForm scenario) {
        return isolateService.getIsolatesForCase(scenario.caseId).stream()
                .filter(isolate -> "WHONET-INTEGRATION".equals(isolate.getIsolateLabel())).findFirst().orElseThrow()
                .getId();
    }

    private Set<String> firstIsolateIds(List<MicrobiologyUatScenarioForm> scenarios, Timestamp collectionDate) {
        entityManager.flush();
        entityManager.clear();
        MicroWhonetExportQueryForm exportQuery = exportQuery(scenarios.get(0), collectionDate);
        exportQuery.specimen = scenarios.stream().map(scenario -> scenario.sampleTypeId).distinct().toList();
        return new WHONetReportServiceImpl(datasetService, exportRunDAO).previewMicrobiologyExport(exportQuery).rows
                .stream().map(row -> row.isolateId).collect(Collectors.toSet());
    }

    @Test
    public void independentWhonetScenariosCreateDistinctSchemaValidSampleTypes() {
        String performedBy = scenarioActor;
        MicrobiologyUatScenarioRequestForm request = new MicrobiologyUatScenarioRequestForm();
        request.scenario = "M4";
        request.scenarioKey = "integration-m4-first-" + UUID.randomUUID();
        MicrobiologyUatScenarioForm first = uatScenarioService.provision(request, performedBy);

        request.scenarioKey = "integration-m4-second-" + UUID.randomUUID();
        MicrobiologyUatScenarioForm second = uatScenarioService.provision(request, performedBy);

        TypeOfSample firstSampleType = typeOfSampleService.get(first.sampleTypeId);
        TypeOfSample secondSampleType = typeOfSampleService.get(second.sampleTypeId);
        assertFalse(firstSampleType.getId().equals(secondSampleType.getId()));
        assertFalse(firstSampleType.getLocalAbbreviation().equals(secondSampleType.getLocalAbbreviation()));
        assertTrue(firstSampleType.getLocalAbbreviation().length() <= 10);
        assertTrue(secondSampleType.getLocalAbbreviation().length() <= 10);
    }
}
