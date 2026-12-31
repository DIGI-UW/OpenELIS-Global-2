package org.openelisglobal.microbiology.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.analyzer.service.AnalyzerService;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.inventory.service.InventoryItemService;
import org.openelisglobal.inventory.service.InventoryLotService;
import org.openelisglobal.inventory.service.InventoryManagementService;
import org.openelisglobal.inventory.valueholder.InventoryEnums.LotStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.microbiology.form.MicroAntibioticAdminForm;
import org.openelisglobal.microbiology.form.MicroAstPanelAdminForm;
import org.openelisglobal.microbiology.form.MicroBreakpointImportPreviewForm;
import org.openelisglobal.microbiology.form.MicroBreakpointStandardAdminForm;
import org.openelisglobal.microbiology.form.MicroOrganismAdminForm;
import org.openelisglobal.microbiology.form.MicroReferenceAdminPageForm;
import org.openelisglobal.microbiology.form.MicroReferenceAdminQueryForm;
import org.openelisglobal.microbiology.form.MicrobiologyUatScenarioForm;
import org.openelisglobal.microbiology.form.MicrobiologyUatScenarioRequestForm;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstMethod;
import org.openelisglobal.microbiology.valueholder.MicroAstPanel;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.openelisglobal.microbiology.valueholder.MicroAstRun;
import org.openelisglobal.microbiology.valueholder.MicroAstRunStatus;
import org.openelisglobal.microbiology.valueholder.MicroAstTechnique;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseRole;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.openelisglobal.microbiology.valueholder.MicroIsolateIdentificationStatus;
import org.openelisglobal.microbiology.valueholder.MicroIsolateSignificance;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.qaevent.service.NceCategoryService;
import org.openelisglobal.qaevent.service.NceTypeService;
import org.openelisglobal.qaevent.valueholder.NceCategory;
import org.openelisglobal.qaevent.valueholder.NceType;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.samplehuman.valueholder.SampleHuman;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testanalyte.service.TestAnalyteService;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testmethod.service.TestMethodService;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.openelisglobal.testreagentlink.service.TestReagentLinkService;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.service.TypeOfSampleTestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl.ResultType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provisions deterministic review scenarios through normal application
 * services. The HTTP entry point is disabled unless the UAT scenario property
 * is explicitly enabled.
 */
@Service
public class MicrobiologyUatScenarioService {

    @org.springframework.beans.factory.annotation.Autowired
    private MicroReceivedIsolateService receivedIsolates;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationService organizations;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationTypeService organizationTypes;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.referral.service.ReferralReasonService referralReasons;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroIncomingResultService incomingResults;
    private static final String AUTOMATION_SCENARIO = "AUTOMATION_BENCH";
    private static final String AST_REPORTING_SCENARIO = "AST_REPORTING";
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.questionnaire.service.QuestionnaireStorageService questionnaireStorage;
    private static final String UX_CONTEXT_SCENARIO = "UX_CONTEXT";
    private static final String NO_GROWTH_REPORTING_SCENARIO = "NO_GROWTH_REPORTING";
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCultureService cultures;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroPatientReportService patientReports;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseOrderDetailService orderDetails;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.program.service.ProgramService programs;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.dictionary.service.DictionaryService dictionaryService;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.program.service.ProgramSampleService programSamples;
    private static final String ISOLATE_WORKSPACE_SCENARIO = "ISOLATE_WORKSPACE";
    private static final String RECEIVED_ISOLATE_SCENARIO = "RECEIVED_ISOLATE";
    private static final String INITIAL_TESTING_SCENARIO = "INITIAL_TESTING";
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.testresultcomponent.service.TestResultComponentService components;
    private static final String WORKLIST_SCENARIO = "WORKLIST";
    private static final String REFERENCE_ADMIN_SCENARIO = "M3";
    private static final String CULTURE_WORKSPACE_SCENARIO = "CULTURE_WORKSPACE";
    private static final String WHONET_EXPORT_SCENARIO = "M4";
    private static final String REVIEWED_AST_SCENARIO = "AST_REVIEWED";
    private static final String WHONET_FILTER_SCENARIO = "WHONET_FILTERS";
    private static final String ANALYZER_REVIEW_SCENARIO = "AST_ANALYZER_REVIEW";
    private static final String UAT_METHOD_NAME = "UAT micro culture";
    private static final String UAT_METHOD_DESCRIPTION = "UAT microbiology culture method";
    private static final String UAT_TEST_DESCRIPTION = "UAT microbiology culture";
    private static final String UAT_TEST_SECTION_NAME = "UAT Microbiology";
    private static final String UAT_ANALYTE_NAME = "UAT microbiology culture result";
    private static final String UAT_SAMPLE_TYPE_DESCRIPTION = "UAT micro specimen";
    private static final String UAT_SAMPLE_TYPE_WHONET_CODE = "BLD";
    private static final String UAT_WHONET_SAMPLE_TYPE_PREFIX = "UAT WHONET specimen ";
    private static final String UAT_PATIENT_EXTERNAL_ID_PREFIX = "UATMICRO-";
    private static final String UAT_PATIENT_LAST_NAME = "Microbiology";
    private static final String UAT_PATIENT_BIRTH_DATE = "1990-03-13 00:00:00";
    private static final String UAT_MEDIA_NAME = "UAT microbiology blood agar";
    private static final String UAT_AST_CARD_NAME = "UAT microbiology AST card";
    private static final String UAT_NCE_CATEGORY_NAME = "Pre-analytical";
    private static final String UAT_NCE_TYPE_NAME = "Specimen lost";

    private final MethodService methodService;
    private final SampleService sampleService;
    private final SampleItemService sampleItemService;
    private final PatientService patientService;
    private final PersonService personService;
    private final SampleHumanService sampleHumanService;
    private final TypeOfSampleService typeOfSampleService;
    private final TypeOfSampleTestService typeOfSampleTestService;
    private final LocalizationService localizationService;
    private final TestService testService;
    private final TestSectionService testSectionService;
    private final AnalyteService analyteService;
    private final TestAnalyteService testAnalyteService;
    private final AnalysisService analysisService;
    private final TestResultService testResultService;
    private final TestMethodService testMethodService;
    private final IStatusService statusService;
    private final StatusOfSampleService statusOfSampleService;
    private final MicrobiologyConfigurationService configurationService;
    private final MicroCaseService caseService;
    private final MicroCaseMembershipService membership;
    private final MicroCaseAnalysisService caseAnalysisService;
    private final InventoryItemService inventoryItemService;
    private final InventoryLotService inventoryLotService;
    private final InventoryManagementService inventoryManagementService;
    private final TestReagentLinkService testReagentLinkService;
    private final MicrobiologyReferenceAdminService referenceAdminService;
    private final MicroBreakpointAdminService breakpointAdminService;
    private final MicroBreakpointImportService breakpointImportService;
    private final NceCategoryService nceCategoryService;
    private final NceTypeService nceTypeService;
    private final MicroIsolateService isolateService;
    private final MicroAstService astService;
    private final AnalyzerService analyzerService;

    @PersistenceContext
    private EntityManager entityManager;

    public MicrobiologyUatScenarioService(MethodService methodService, SampleService sampleService,
            SampleItemService sampleItemService, PatientService patientService, PersonService personService,
            SampleHumanService sampleHumanService, TypeOfSampleService typeOfSampleService,
            TypeOfSampleTestService typeOfSampleTestService, TestService testService,
            TestSectionService testSectionService, LocalizationService localizationService,
            AnalyteService analyteService, TestAnalyteService testAnalyteService, AnalysisService analysisService,
            TestResultService testResultService, TestMethodService testMethodService, IStatusService statusService,
            StatusOfSampleService statusOfSampleService, MicrobiologyConfigurationService configurationService,
            MicroCaseService caseService, MicroCaseAnalysisService caseAnalysisService,
            InventoryItemService inventoryItemService, InventoryLotService inventoryLotService,
            InventoryManagementService inventoryManagementService, TestReagentLinkService testReagentLinkService,
            MicrobiologyReferenceAdminService referenceAdminService, MicroBreakpointAdminService breakpointAdminService,
            MicroBreakpointImportService breakpointImportService, NceCategoryService nceCategoryService,
            NceTypeService nceTypeService, MicroIsolateService isolateService, MicroAstService astService,
            AnalyzerService analyzerService, MicroCaseMembershipService membership) {
        this.methodService = methodService;
        this.sampleService = sampleService;
        this.sampleItemService = sampleItemService;
        this.patientService = patientService;
        this.personService = personService;
        this.sampleHumanService = sampleHumanService;
        this.typeOfSampleService = typeOfSampleService;
        this.typeOfSampleTestService = typeOfSampleTestService;
        this.localizationService = localizationService;
        this.testService = testService;
        this.testSectionService = testSectionService;
        this.analyteService = analyteService;
        this.testAnalyteService = testAnalyteService;
        this.analysisService = analysisService;
        this.testResultService = testResultService;
        this.testMethodService = testMethodService;
        this.statusService = statusService;
        this.statusOfSampleService = statusOfSampleService;
        this.configurationService = configurationService;
        this.caseService = caseService;
        this.membership = membership;
        this.caseAnalysisService = caseAnalysisService;
        this.inventoryItemService = inventoryItemService;
        this.inventoryLotService = inventoryLotService;
        this.inventoryManagementService = inventoryManagementService;
        this.testReagentLinkService = testReagentLinkService;
        this.referenceAdminService = referenceAdminService;
        this.breakpointAdminService = breakpointAdminService;
        this.breakpointImportService = breakpointImportService;
        this.nceCategoryService = nceCategoryService;
        this.nceTypeService = nceTypeService;
        this.isolateService = isolateService;
        this.astService = astService;
        this.analyzerService = analyzerService;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.vector.service.VectorSamplingSiteService environmentalSites;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.observationhistory.service.ObservationHistoryService environmentalObservations;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.requester.service.SampleRequesterService sampleRequesters;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroOrderRoutingService environmentalRouting;

    @Transactional
    public MicrobiologyUatScenarioForm provision(MicrobiologyUatScenarioRequestForm request, String performedBy) {
        String scenario = normalizeScenario(request == null ? null : request.scenario);
        boolean environmental = "M8".equals(scenario);
        boolean cultureWorkspace = environmental || UX_CONTEXT_SCENARIO.equals(scenario)
                || AUTOMATION_SCENARIO.equals(scenario) || CULTURE_WORKSPACE_SCENARIO.equals(scenario)
                || NO_GROWTH_REPORTING_SCENARIO.equals(scenario);
        boolean isolateWorkspace = ISOLATE_WORKSPACE_SCENARIO.equals(scenario)
                || RECEIVED_ISOLATE_SCENARIO.equals(scenario) || AST_REPORTING_SCENARIO.equals(scenario);
        Analyzer analyzer = ANALYZER_REVIEW_SCENARIO.equals(scenario)
                ? requireConfiguredAnalyzer(request == null ? null : request.analyzerInstrumentId)
                : null;
        String scenarioKey = normalizeScenarioKey(request == null ? null : request.scenarioKey);
        String suffix = deterministicSuffix(scenarioKey);
        String accessionNumber = "UATMICRO" + suffix;

        Sample sample = sampleService.getSampleByAccessionNumber(accessionNumber);
        SampleItem sampleItem;
        if (sample == null) {
            sample = createSample(accessionNumber, performedBy);
            sampleItem = createSampleItem(sample, performedBy);
        } else {
            List<SampleItem> items = sampleItemService.getSampleItemsBySampleId(sample.getId());
            if (items.isEmpty()) {
                sampleItem = createSampleItem(sample, performedBy);
            } else {
                sampleItem = items.get(0);
            }
        }
        Patient patient = environmental ? null : getOrCreateUatPatient(suffix, performedBy);
        if (patient != null)
            ensurePatientLink(sample, patient, performedBy);
        if (environmental) {
            sample.setDomain("E");
            sampleService.update(sample);
            var site = environmentalSites.getByCode("M8-" + suffix);
            if (site == null) {
                site = new org.openelisglobal.vector.valueholder.VectorSamplingSite();
                site.setCode("M8-" + suffix);
                site.setName("M8 water sampling site " + suffix);
                site.setActive(true);
                site.setGpsLatitude("-6.2");
                site.setGpsLongitude("106.8");
                site.setDescription("Synthetic water sampling location");
                site.setSysUserId(performedBy);
                environmentalSites.insert(site);
            }
            sampleItem.setCollectionLocationId(site.getId().toString());
            sampleItem.setLocationDetails("Outlet tap " + suffix);
            sampleItem = sampleItemService.update(sampleItem);
            var types = org.openelisglobal.observationhistory.service.ObservationHistoryServiceImpl.ObservationType.class;
            for (var entry : java.util.Map.of("ENV_SAMPLING_SITE_ID", site.getId().toString()).entrySet()) {
                var type = java.lang.Enum.valueOf(types, entry.getKey());
                if (environmentalObservations.getObservationForSample(type, sample.getId()) != null)
                    continue;
                var observation = new org.openelisglobal.observationhistory.valueholder.ObservationHistory();
                observation.setSampleId(sample.getId());
                observation.setObservationHistoryTypeId(environmentalObservations.getObservationTypeIdForType(type));
                observation.setValueType("L");
                observation.setValue(entry.getValue());
                observation.setSysUserId(performedBy);
                environmentalObservations.insert(observation);
            }
            long requestorType = TableIdService.getInstance().REQUESTOR_CONTACT_REQUESTER_TYPE_ID;
            if (sampleService.getPersonRequester(sample, requestorType) == null) {
                var requester = new Person();
                requester.setFirstName("Water");
                requester.setLastName("requester");
                requester.setWorkPhone("+1-202-555-0100");
                requester.setSysUserId(performedBy);
                var link = new org.openelisglobal.requester.valueholder.SampleRequester();
                link.setSampleId(Long.parseLong(sample.getId()));
                link.setRequesterId(personService.insert(requester));
                link.setRequesterTypeId(requestorType);
                link.setSysUserId(performedBy);
                sampleRequesters.insert(link);
            }
        }
        AstReferenceData astReferenceData = AST_REPORTING_SCENARIO.equals(scenario)
                ? createReportingReferenceData(suffix, performedBy)
                : createAstReferenceData(performedBy);
        ReferenceAdminData referenceAdminData = isReferenceScenario(scenario)
                ? createReferenceAdminData(astReferenceData, performedBy)
                : null;
        boolean requiresUnmappedOrganism = WHONET_EXPORT_SCENARIO.equals(scenario)
                || WHONET_FILTER_SCENARIO.equals(scenario);
        MicroOrganism unmappedOrganism = requiresUnmappedOrganism
                ? getOrCreateUnmappedReferenceOrganism(suffix, performedBy)
                : null;

        if (WHONET_EXPORT_SCENARIO.equals(scenario)) {
            ensureSampleType(sampleItem, getOrCreateWhonetPendingSampleType(suffix, performedBy), performedBy);
        } else if ((cultureWorkspace || isolateWorkspace)) {
            ensureSampleType(sampleItem, getOrCreateUatSampleType("UAT culture specimen " + suffix,
                    "T" + suffix.substring(0, 9), performedBy), performedBy);
        } else {
            ensureSampleType(sampleItem, performedBy);
        }
        ensureCollectionDate(sampleItem, performedBy);
        Method method = getOrCreateUatMethod(performedBy);
        Test test = INITIAL_TESTING_SCENARIO.equals(scenario)
                ? getOrCreateUatTest("UAT Microbiology initial assay", true, method, performedBy)
                : getOrCreateUatTest(method, performedBy);
        Test followUp = null;
        if (INITIAL_TESTING_SCENARIO.equals(scenario)) {
            configureTestingComponents(test, true, performedBy);
            followUp = getOrCreateUatTest("UAT Microbiology follow-up assay", true, method, performedBy);
            configureTestingComponents(followUp, false, performedBy);
            getOrCreateReportableTestAnalyte(followUp, performedBy);
            ensureOrderableSampleTypeMapping(sampleItem.getTypeOfSample(), followUp, performedBy);
        }
        InventoryItem cultureMedium = null;
        if ((cultureWorkspace || isolateWorkspace)) {
            test = getOrCreateUatTest("UAT culture " + suffix, true, method, performedBy);
            var unit = testSectionService.getTestSectionByName("M4 " + suffix);
            if (unit == null)
                unit = new TestSection();
            unit.setTestSectionName("M4 " + suffix);
            unit.setDescription("Synthetic culture workspace");
            if (unit.getLocalization() == null)
                unit.setLocalization(createUatTestLocalization("M4 lab unit " + suffix, "M4 " + suffix, performedBy));
            unit.setIsExternal(IActionConstants.NO);
            unit.setIsActive("Y");
            unit.setDomain(environmental ? "ENVIRONMENTAL" : "CLINICAL");
            if (unit.getId() == null)
                unit.setSortOrderInt(testSectionService.getAllTestSections().stream()
                        .mapToInt(TestSection::getSortOrderInt).max().orElse(0) + 1);
            unit.setSysUserId(performedBy);
            if (unit.getId() == null)
                testSectionService.insert(unit);
            test.setDomain(environmental ? "ENVIRONMENTAL" : "CLINICAL");
            test.setTestSection(unit);
            test.setMicrobiologyCaseRole("CULTURE");
            test.setOpensMicrobiologyCase(true);
            testService.update(test);
            followUp = getOrCreateUatTest("UAT Gram stain " + suffix, true, method, performedBy);
            followUp.setDomain(environmental ? "ENVIRONMENTAL" : "CLINICAL");
            followUp.setTestSection(unit);
            followUp.setOpensMicrobiologyCase(true);
            followUp.setMicrobiologyCaseRole("DIRECT");
            testService.update(followUp);
            ensureRemarkTestResult(followUp, performedBy);
            getOrCreateReportableTestAnalyte(followUp, performedBy);
            ensureOrderableSampleTypeMapping(sampleItem.getTypeOfSample(), followUp, performedBy);
            unit.setGramStainTestId(followUp.getId());
            unit.setRequireTrackedMedia(true);
            testSectionService.update(unit);
            cultureMedium = getOrCreateInventoryItem("UAT culture medium " + suffix, "Reagent", "plate", performedBy);
            cultureMedium.setMicrobiologyMedium(true);
            cultureMedium.setTrackLots("Y");
            inventoryItemService.update(cultureMedium);
            ensureLot(cultureMedium, "M4-LOT-" + suffix, 30, 20.0, performedBy);
            getOrCreateReagentLink(test, cultureMedium, "PRIMARY", "plate", performedBy);
            var mediaLink = testReagentLinkService.getByTestIdAndReagentId(test.getId(), cultureMedium.getId());
            mediaLink.setCultureDuration(new BigDecimal("48"));
            mediaLink.setCultureDurationUnit("HOURS");
            mediaLink.setCultureCheckIntervalHours(new BigDecimal("8"));
            mediaLink.setSysUserId(performedBy);
            testReagentLinkService.update(mediaLink);
            sampleItem = sampleItemService.get(sampleItem.getId());
            sampleItem.setReceivedDate(Timestamp.from(java.time.Instant.now().minusSeconds(3600)));
            sampleItem.setSysUserId(performedBy);
            sampleItem = sampleItemService.update(sampleItem);
            // Publish catalog visibility only after the new unit is committed.
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                org.openelisglobal.common.services.DisplayListService.getInstance().refreshList(
                                        org.openelisglobal.common.services.DisplayListService.ListType.TEST_SECTION_ACTIVE);
                                typeOfSampleService.clearCache();
                            }
                        });
        }
        TypeOfSample isolateSampleType = null;
        org.openelisglobal.organization.valueholder.Organization referenceLab = null;
        org.openelisglobal.referral.valueholder.ReferralReason referralReason = null;
        if (isolateWorkspace) {
            isolateSampleType = getOrCreateUatSampleType("UAT isolate " + suffix, "I" + suffix.substring(0, 9),
                    performedBy);
            isolateSampleType.setMicrobiologyIsolate(true);
            isolateSampleType.setSysUserId(performedBy);
            typeOfSampleService.update(isolateSampleType);
            ensureOrderableSampleTypeMapping(isolateSampleType, followUp, performedBy);
            if (RECEIVED_ISOLATE_SCENARIO.equals(scenario))
                ensureSampleType(sampleItem, isolateSampleType, performedBy);
            referenceLab = organizations.getAll().stream()
                    .filter(o -> ("UAT reference " + suffix).equals(o.getOrganizationName())).findFirst().orElse(null);
            if (referenceLab == null) {
                referenceLab = new org.openelisglobal.organization.valueholder.Organization();
                referenceLab.setOrganizationName("UAT reference " + suffix);
                referenceLab.setIsActive("Y");
                referenceLab.setMlsSentinelLabFlag("N");
                referenceLab.setSysUserId(performedBy);
                organizations.insert(referenceLab);
            }
            var referralType = organizationTypes.getOrganizationTypeByName("referralLab");
            if (referralType == null) {
                referralType = new org.openelisglobal.organization.valueholder.OrganizationType();
                referralType.setName("referralLab");
                referralType.setDescription("Referral laboratory");
                referralType.setSysUserId(performedBy);
                organizationTypes.insert(referralType);
            }
            if (!organizations.getTypeIdsForOrganizationId(referenceLab.getId()).contains(referralType.getId()))
                organizations.linkOrganizationAndType(referenceLab, referralType.getId());
            referralReason = referralReasons.getAllReferralReasons().stream()
                    .filter(r -> ("UAT confirmation " + suffix).equals(r.getName())).findFirst().orElse(null);
            if (referralReason == null) {
                referralReason = new org.openelisglobal.referral.valueholder.ReferralReason();
                referralReason.setName("UAT confirmation " + suffix);
                referralReason.setSysUserId(performedBy);
                referralReasons.insert(referralReason);
            }
        }
        ensureInventoryTraceability(test, performedBy);
        ensureSpecimenLostVocabulary(performedBy);
        ensureOrderableSampleTypeMapping(sampleItem.getTypeOfSample(), test, performedBy);
        if (!INITIAL_TESTING_SCENARIO.equals(scenario))
            ensureRemarkTestResult(test, performedBy);
        TestAnalyte reportableTestAnalyte = getOrCreateReportableTestAnalyte(test, performedBy);
        Analysis analysis = getOrCreateAnalysis(test, sampleItem, performedBy);
        MicroCase microCase;
        if (environmental) {
            sampleItem.getTypeOfSample().setDomain("ENVIRONMENTAL");
            typeOfSampleService.update(sampleItem.getTypeOfSample());
            environmentalRouting.routeAnalysis(analysis, performedBy);
            String environmentalUnitId = test.getTestSection().getId();
            microCase = caseService.getSiblingCases(sampleItem.getId()).stream()
                    .filter(c -> environmentalUnitId.equals(c.getLabUnitId())).findFirst().orElseThrow();
            String code = "M8_" + suffix;
            var program = programs.getAll().stream().filter(p -> code.equals(p.getCode())).findFirst().orElse(null);
            if (program == null) {
                program = new org.openelisglobal.program.valueholder.Program();
                program.setCode(code);
                program.setProgramName("M8 environmental monitoring " + suffix);
                program.setDomain("ENVIRONMENTAL");
                program.setManuallyChanged(true);
                program.setShowOnMicroCase(true);
                program.setReportingTrackId(dictionaryService
                        .getDictionaryEntryByNameAndCategoryName("Bacterial", "Reporting track").getId());
                program.setSysUserId(performedBy);
                programs.insert(program);
            }
            microCase.setProgramId(program.getId());
            microCase.setSysUserId(performedBy);
            entityManager.merge(microCase);
        } else {
            microCase = caseService.createOrGetCase(sampleItem.getId(), method.getId(), performedBy);
        }
        String sampleItemId = sampleItem.getId();
        boolean alreadyAttached = membership.getCaseSamples(microCase.getId()).stream()
                .anyMatch(member -> sampleItemId.equals(member.getSampleItemId()) && member.getSplitOutAt() == null);
        // Reusing a released fixture must not re-enter guarded membership writes.
        if (!alreadyAttached) {
            microCase.setSampleId(sample.getId());
            microCase.setSampleTypeId(sampleItem.getTypeOfSample().getId());
            microCase.setLabUnitId(test.getTestSection().getId());
            entityManager.merge(microCase);
            membership.addSample(microCase.getId(), sampleItemId, performedBy);
        }
        var caseAnalysis = environmental || INITIAL_TESTING_SCENARIO.equals(scenario)
                ? caseAnalysisService.linkAnalysis(microCase, analysis, reportableTestAnalyte.getId())
                : caseAnalysisService.linkAnalysis(microCase, analysis, reportableTestAnalyte.getId(),
                        MicroCaseRole.CULTURE, false);
        if (environmental && !"FINAL_RELEASED".equals(microCase.getFinalReleaseState())
                && MicroPatientReportService.selected(caseAnalysis))
            patientReports.selectAnalysis(microCase.getId(), analysis.getId(), false, performedBy);
        if (WHONET_EXPORT_SCENARIO.equals(scenario) || WHONET_FILTER_SCENARIO.equals(scenario)) {
            var track = dictionaryService.getDictionaryEntryByNameAndCategoryName("Bacterial", "Reporting track");
            String programCode = "WHONET_" + microCase.getId().substring(0, Math.min(8, microCase.getId().length()));
            var program = programs.getAll().stream().filter(p -> programCode.equals(p.getCode())).findFirst()
                    .orElse(null);
            if (program == null) {
                program = new org.openelisglobal.program.valueholder.Program();
                program.setCode(programCode);
                program.setProgramName(programCode);
                program.setManuallyChanged(true);
                program.setShowOnMicroCase(true);
                program.setReportingTrackId(track.getId());
                program.setSysUserId(performedBy);
                programs.insert(program);
            }
            microCase.setProgramId(program.getId());
            entityManager.merge(microCase);
        }
        if (RECEIVED_ISOLATE_SCENARIO.equals(scenario))
            receivedIsolates.receive(microCase.getId(), sampleItem, performedBy);
        AstScenarioData astScenarioData = null;
        if (REVIEWED_AST_SCENARIO.equals(scenario) || WHONET_FILTER_SCENARIO.equals(scenario)) {
            astScenarioData = ensureReviewedAstScenario(microCase, astReferenceData, performedBy);
        } else if (ANALYZER_REVIEW_SCENARIO.equals(scenario)) {
            astScenarioData = ensureAnalyzerReviewScenario(microCase, astReferenceData, analyzer, suffix, performedBy);
        }

        if (AST_REPORTING_SCENARIO.equals(scenario)) {
            provisionReportingContext(microCase, sample, sampleItem, analysis, cultureMedium, suffix, performedBy, true,
                    "DIAGNOSTIC");
            astScenarioData = new AstScenarioData(
                    ensureConfirmedAstIsolate(microCase, astReferenceData, performedBy).getId(), null, null, null);
        }

        if (REVIEWED_AST_SCENARIO.equals(scenario) || WHONET_EXPORT_SCENARIO.equals(scenario)
                || WHONET_FILTER_SCENARIO.equals(scenario) || NO_GROWTH_REPORTING_SCENARIO.equals(scenario)
                || UX_CONTEXT_SCENARIO.equals(scenario)) {
            provisionReportingContext(microCase, sample, sampleItem, analysis, cultureMedium, suffix, performedBy,
                    !NO_GROWTH_REPORTING_SCENARIO.equals(scenario) && !UX_CONTEXT_SCENARIO.equals(scenario),
                    WHONET_EXPORT_SCENARIO.equals(scenario) ? null : "DIAGNOSTIC");
        }

        if (UX_CONTEXT_SCENARIO.equals(scenario))
            provisionMissingClinicalContext(microCase, suffix, performedBy);

        MicrobiologyUatScenarioForm form = new MicrobiologyUatScenarioForm();
        form.isolateSampleTypeId = isolateSampleType == null ? null : isolateSampleType.getId();
        form.referralOrganizationId = referenceLab == null ? null : referenceLab.getId();
        form.referralReasonId = referralReason == null ? null : referralReason.getId();
        form.scenario = scenario;
        form.scenarioKey = scenarioKey;
        form.accessionNumber = accessionNumber;
        form.sampleId = sample.getId();
        form.sampleItemId = sampleItem.getId();
        form.collectionDate = sampleItem.getCollectionDate().toInstant().toString();
        form.collectionLocalDate = sampleItem.getCollectionDate().toLocalDateTime().toLocalDate().toString();
        form.patientId = patient == null ? null : patient.getId();
        form.patientExternalId = patient == null ? null : patient.getExternalId();
        form.caseId = microCase.getId();
        form.isolateId = astScenarioData == null ? null : astScenarioData.isolateId();
        form.astRunId = astScenarioData == null ? null : astScenarioData.runId();
        form.analyzerInstrumentId = astScenarioData == null ? null : astScenarioData.analyzerInstrumentId();
        form.analyzerCardId = astScenarioData == null ? null : astScenarioData.analyzerCardId();
        form.analysisId = analysis.getId();
        form.reportableTestAnalyteId = reportableTestAnalyte.getId();
        form.methodId = method.getId();
        form.sampleTypeId = sampleItem.getTypeOfSample().getId();
        form.cultureTestId = test.getId();
        form.followUpTestId = followUp == null ? null : followUp.getId();
        form.mediumItemId = cultureMedium == null ? null : cultureMedium.getId();
        form.organismId = referenceAdminData == null ? astReferenceData.organism().getId()
                : referenceAdminData.organismId();
        form.antibioticId = referenceAdminData == null ? astReferenceData.antibiotic().getId()
                : referenceAdminData.antibioticId();
        form.astPanelId = referenceAdminData == null ? astReferenceData.panel().getId()
                : referenceAdminData.astPanelId();
        form.activeBreakpointStandardId = referenceAdminData == null ? astReferenceData.standard().getId()
                : referenceAdminData.activeStandardId();
        form.loadedBreakpointStandardId = referenceAdminData == null ? null : referenceAdminData.loadedStandardId();
        form.unmappedOrganismId = unmappedOrganism == null ? null : unmappedOrganism.getId();
        if (AUTOMATION_SCENARIO.equals(scenario)) {
            var incomingTest = getOrCreateUatTest("UAT Microbiology follow-up assay " + suffix, true, method,
                    performedBy);
            incomingTest.setTestSection(test.getTestSection());
            testService.update(incomingTest);
            configureTestingComponents(incomingTest, false, performedBy);
            getOrCreateReportableTestAnalyte(incomingTest, performedBy);
            ensureOrderableSampleTypeMapping(sampleItem.getTypeOfSample(), incomingTest, performedBy);
            form.followUpTestId = incomingTest.getId();
            var result = new org.openelisglobal.microbiology.form.MicroCaseResultRequestForm();
            result.components = new java.util.ArrayList<>();
            for (var component : components.getActiveComponentsByTestId(incomingTest.getId())) {
                var value = new org.openelisglobal.microbiology.form.MicroCaseResultRequestForm.ResultComponent();
                value.componentId = component.getId();
                value.value = "12";
                result.components.add(value);
            }
            incomingResults.receive(microCase.getId(), sampleItem.getId(), incomingTest.getId(), "ANALYZER",
                    "automation-" + suffix, "12", result, false, performedBy);
        }
        return form;
    }

    private AstScenarioData ensureReviewedAstScenario(MicroCase microCase, AstReferenceData referenceData,
            String performedBy) {
        MicroIsolate isolate = ensureConfirmedAstIsolate(microCase, referenceData, performedBy);

        List<MicroAstRun> runs = astService.getRunsForIsolate(isolate.getId());
        MicroAstRun run = runs.stream()
                .filter(candidate -> MicroAstRunStatus.REVIEWED.name().equals(candidate.getStatus())).findFirst()
                .orElse(null);
        if (run == null) {
            run = runs.stream().filter(candidate -> MicroAstRunStatus.IN_PROGRESS.name().equals(candidate.getStatus()))
                    .findFirst().orElse(null);
        }
        if (run == null) {
            run = astService.startRun(isolate.getId(), referenceData.panel().getId(), referenceData.standard().getId(),
                    "Deterministic reviewed AST fixture uses one panel drug", MicroAstTechnique.BROTH_MICRODILUTION,
                    List.of(), List.of(referenceData.antibiotic().getId()), performedBy);
        }
        if (!MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())) {
            boolean hasReading = astService.getReadingsForRun(run.getId()).stream()
                    .map(MicroAstReading::getAntibioticId).anyMatch(referenceData.antibiotic().getId()::equals);
            if (!hasReading) {
                astService.recordReading(run.getId(), referenceData.antibiotic().getId(), MicroAstMethod.MIC,
                        new BigDecimal("4"), performedBy);
            }
            run = astService.reviewRun(run.getId(), performedBy);
        }
        if (!"FINAL_RELEASED".equals(microCase.getFinalReleaseState()))
            astService.selectReportableRun(run.getId(), performedBy);
        return new AstScenarioData(isolate.getId(), run.getId(), null, null);
    }

    private AstScenarioData ensureAnalyzerReviewScenario(MicroCase microCase, AstReferenceData referenceData,
            Analyzer analyzer, String suffix, String performedBy) {
        MicroIsolate isolate = ensureConfirmedAstIsolate(microCase, referenceData, performedBy);
        String cardId = "UAT-AST-CARD-" + suffix;
        MicroAstRun run = astService.getRunsForIsolate(isolate.getId()).stream()
                .filter(candidate -> analyzer.getId().equals(candidate.getAnalyzerInstrumentId())
                        && cardId.equals(candidate.getAnalyzerCardId()))
                .findFirst().orElse(null);
        if (run == null) {
            MicroAstRunSetupCommand command = new MicroAstRunSetupCommand(isolate.getId(),
                    referenceData.panel().getId(), referenceData.standard().getId(),
                    "Deterministic analyzer fixture uses one panel drug", MicroAstTechnique.VITEK_2, List.of(),
                    List.of(referenceData.antibiotic().getId()), true, analyzer.getId(), cardId);
            run = astService.startRun(command, performedBy);
        }
        return new AstScenarioData(isolate.getId(), run.getId(), analyzer.getId(), cardId);
    }

    private MicroIsolate ensureConfirmedAstIsolate(MicroCase microCase, AstReferenceData referenceData,
            String performedBy) {
        MicroIsolate isolate = isolateService.getIsolatesForCase(microCase.getId()).stream()
                .filter(candidate -> "ISO-1".equals(candidate.getIsolateLabel())).findFirst().orElse(null);
        if (isolate == null) {
            isolate = isolateService.createIsolate(microCase.getId(), "ISO-1", "Gram negative rods",
                    "Synthetic lactose-fermenting colonies", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                    performedBy);
        }
        if (!referenceData.organism().getId().equals(isolate.getOrganismId())
                || !MicroIsolateIdentificationStatus.CONFIRMED.name().equals(isolate.getIdentificationStatus())) {
            isolate = isolateService.updateIdentification(isolate.getId(), referenceData.organism().getId(),
                    "Escherichia coli", MicroIsolateSignificance.CLINICALLY_SIGNIFICANT,
                    MicroIsolateIdentificationStatus.CONFIRMED, "MALDI_TOF", new BigDecimal("99.5"), performedBy);
        }
        return isolate;
    }

    private Analyzer requireConfiguredAnalyzer(String analyzerId) {
        if (analyzerId == null || analyzerId.isBlank()) {
            throw new IllegalArgumentException("AST_ANALYZER_REVIEW requires a configured analyzerInstrumentId");
        }
        Analyzer analyzer = analyzerService.getWithMapping(analyzerId).orElse(null);
        if (analyzer == null || analyzer.getPinnedProfile() == null || analyzer.getBridgeConnectionId() == null
                || analyzer.getBridgeConnectionId().isBlank()) {
            throw new IllegalArgumentException(
                    "AST_ANALYZER_REVIEW requires an analyzer with a profile and Bridge connection");
        }
        return analyzer;
    }

    private void provisionMissingClinicalContext(MicroCase microCase, String suffix, String actor) {
        String code = "M9_" + suffix;
        var program = programs.getAll().stream().filter(p -> code.equals(p.getCode())).findFirst().orElse(null);
        if (program != null) {
            microCase.setProgramId(program.getId());
            entityManager.merge(microCase);
            return;
        }
        var questionnaire = new org.hl7.fhir.r4.model.Questionnaire();
        questionnaire.setId(UUID.nameUUIDFromBytes(code.getBytes(StandardCharsets.UTF_8)).toString());
        questionnaire.setStatus(org.hl7.fhir.r4.model.Enumerations.PublicationStatus.ACTIVE);
        questionnaire.setTitle("M9 clinical context " + suffix);
        questionnaire.addItem().setLinkId("antibiotic-exposure").setText("Recent antibiotic exposure")
                .setType(org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemType.BOOLEAN).setRequired(true);
        questionnaire.addItem().setLinkId("antibiotic-name").setText("Antibiotic name")
                .setType(org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemType.STRING).setRequired(true)
                .addEnableWhen().setQuestion("antibiotic-exposure")
                .setOperator(org.hl7.fhir.r4.model.Questionnaire.QuestionnaireItemOperator.EQUAL)
                .setAnswer(new org.hl7.fhir.r4.model.BooleanType(true));
        questionnaireStorage.saveQuestionnaire(questionnaire);
        program = new org.openelisglobal.program.valueholder.Program();
        program.setCode(code);
        program.setProgramName("M9 clinical context " + suffix);
        program.setDomain("CLINICAL");
        program.setManuallyChanged(true);
        program.setShowOnMicroCase(true);
        program.setQuestionnaireUUID(UUID.fromString(questionnaire.getIdElement().getIdPart()));
        program.setReportingTrackId(
                dictionaryService.getDictionaryEntryByNameAndCategoryName("Bacterial", "Reporting track").getId());
        program.setSysUserId(actor);
        programs.insert(program);
        microCase.setProgramId(program.getId());
        entityManager.merge(microCase);
        var detail = new org.openelisglobal.microbiology.form.MicroCaseOrderDetailRequestForm();
        detail.culturePurpose = "DIAGNOSTIC";
        detail.patientOrigin = "";
        detail.antibioticExposure = false;
        orderDetails.saveOrderDetail(microCase.getId(), detail, actor);
    }

    private boolean isReferenceScenario(String scenario) {
        return REFERENCE_ADMIN_SCENARIO.equals(scenario) || WHONET_EXPORT_SCENARIO.equals(scenario);
    }

    private void ensureInventoryTraceability(Test test, String performedBy) {
        InventoryItem media = getOrCreateInventoryItem(UAT_MEDIA_NAME, "Reagent", "plate", performedBy);
        media.setMicrobiologyMedium(true);
        media.setTrackLots("Y");
        inventoryItemService.update(media);
        InventoryItem astCard = getOrCreateInventoryItem(UAT_AST_CARD_NAME, "Cartridge", "card", performedBy);
        getOrCreateReagentLink(test, media, "PRIMARY", "plate", performedBy);
        getOrCreateReagentLink(test, astCard, "SECONDARY", "card", performedBy);

        ensureLot(media, "UAT-MICRO-MEDIA-EXPIRED", -1, 10.0, performedBy);
        ensureLot(media, "UAT-MICRO-MEDIA-FEFO", 30, 20.0, performedBy);
        ensureLot(media, "UAT-MICRO-MEDIA-LATER", 90, 20.0, performedBy);
        ensureLot(astCard, "UAT-MICRO-CARD-FEFO", 45, 10.0, performedBy);
        ensureLot(astCard, "UAT-MICRO-CARD-LATER", 120, 10.0, performedBy);
    }

    private void ensureSpecimenLostVocabulary(String performedBy) {
        NceCategory category = nceCategoryService.getAllNceCategories().stream()
                .filter(candidate -> normalizedName(candidate.getName()).equals(normalizedName(UAT_NCE_CATEGORY_NAME)))
                .findFirst().orElse(null);
        if (category == null) {
            category = new NceCategory();
            category.setName(UAT_NCE_CATEGORY_NAME);
            category.setDisplayKey("nce.category.preanalytical");
            category.setActive(true);
            category.setSysUserId(performedBy);
            nceCategoryService.insert(category);
        } else if (!Boolean.TRUE.equals(category.getActive())) {
            category.setActive(true);
            category.setSysUserId(performedBy);
            nceCategoryService.update(category);
        }

        NceType type = nceTypeService.getAllNceTypes().stream()
                .filter(candidate -> normalizedName(candidate.getName()).equals(normalizedName(UAT_NCE_TYPE_NAME)))
                .findFirst().orElse(null);
        if (type == null) {
            type = new NceType();
            type.setName(UAT_NCE_TYPE_NAME);
            type.setDisplayKey("microbiology.uat.nce.specimenLost");
            type.setCategoryId(category.getId());
            type.setActive(true);
            type.setSysUserId(performedBy);
            nceTypeService.insert(type);
        } else if (!Boolean.TRUE.equals(type.getActive())) {
            type.setActive(true);
            type.setSysUserId(performedBy);
            nceTypeService.update(type);
        }
    }

    private String normalizedName(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private InventoryItem getOrCreateInventoryItem(String name, String tag, String units, String performedBy) {
        return TestReagents.getOrCreateItem(inventoryItemService, name, item -> {
            item.setDescription("Property-gated microbiology UAT traceability fixture");
            item.setTags(new java.util.LinkedHashSet<>(java.util.List.of(tag)));
            item.setCategory("Microbiology UAT");
            item.setUnits(units);
            item.setQuantityPerUnit(1);
            item.setLowStockThreshold(1);
            item.setExpirationAlertDays(30);
            item.setIsActive(IActionConstants.YES);
            item.setSysUserId(performedBy);
        });
    }

    private void getOrCreateReagentLink(Test test, InventoryItem item, String role, String unit, String performedBy) {
        TestReagents.upsertLink(testReagentLinkService, test.getId(), item.getId(), link -> {
            link.setUsageType(role);
            link.setQuantityPerTest(BigDecimal.ONE);
            link.setQuantityUnit(unit);
            link.setSysUserId(performedBy);
        });
    }

    private void ensureLot(InventoryItem item, String lotNumber, int expiresInDays, double quantity,
            String performedBy) {
        InventoryLot lot = inventoryLotService.getByLotNumber(lotNumber);
        Timestamp expiration = Timestamp.from(Instant.now().plusSeconds(expiresInDays * 86_400L));
        if (lot == null) {
            lot = new InventoryLot();
            lot.setInventoryItem(item);
            lot.setLotNumber(lotNumber);
            lot.setExpirationDate(expiration);
            lot.setInitialQuantity(quantity);
            lot.setCurrentQuantity(quantity);
            lot.setQcStatus(QCStatus.PASSED);
            lot.setStatus(LotStatus.ACTIVE);
            inventoryManagementService.receiveInventory(lot, performedBy);
            return;
        }
        lot.setExpirationDate(expiration);
        lot.setStatus(LotStatus.ACTIVE);
        lot.setQcStatus(QCStatus.PASSED);
        if (lot.getCurrentQuantity() == null || lot.getCurrentQuantity() < quantity) {
            lot.setCurrentQuantity(quantity);
        }
        lot.setSysUserId(performedBy);
        inventoryLotService.update(lot);
    }

    private Sample createSample(String accessionNumber, String performedBy) {
        Date today = new Date(System.currentTimeMillis());
        Sample sample = new Sample();
        sample.setAccessionNumber(accessionNumber);
        sample.setEnteredDate(today);
        sample.setReceivedTimestamp(Timestamp.from(Instant.now()));
        sample.setStatusId(ensureSampleEnteredStatus(performedBy));
        sample.setSysUserId(performedBy);
        sampleService.insert(sample);
        return sample;
    }

    private SampleItem createSampleItem(Sample sample, String performedBy) {
        SampleItem sampleItem = new SampleItem();
        sampleItem.setSample(sample);
        sampleItem.setTypeOfSample(getOrCreateUatSampleType(performedBy));
        sampleItem.setCollectionDate(Timestamp.from(Instant.now()));
        sampleItem.setSortOrder("1");
        sampleItem.setStatusId(ensureSampleEnteredStatus(performedBy));
        sampleItem.setSysUserId(performedBy);
        sampleItemService.insert(sampleItem);
        return sampleItem;
    }

    private void ensureCollectionDate(SampleItem sampleItem, String performedBy) {
        if (sampleItem.getCollectionDate() != null) {
            return;
        }
        sampleItem.setCollectionDate(Timestamp.from(Instant.now()));
        sampleItem.setSysUserId(performedBy);
        sampleItemService.update(sampleItem);
    }

    private void ensureSampleType(SampleItem sampleItem, String performedBy) {
        if (sampleItem.getTypeOfSample() != null) {
            return;
        }
        sampleItem.setTypeOfSample(getOrCreateUatSampleType(performedBy));
        sampleItem.setSysUserId(performedBy);
        sampleItemService.update(sampleItem);
    }

    private void ensureSampleType(SampleItem sampleItem, TypeOfSample requiredSampleType, String performedBy) {
        if (sampleItem.getTypeOfSample() != null
                && sampleItem.getTypeOfSample().getId().equals(requiredSampleType.getId())) {
            return;
        }
        sampleItem.setTypeOfSample(requiredSampleType);
        sampleItem.setSysUserId(performedBy);
        sampleItemService.update(sampleItem);
    }

    String ensureSampleEnteredStatus(String performedBy) {
        statusService.refreshCache();
        String statusId = statusService.getStatusID(SampleStatus.Entered);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        List<StatusOfSample> statuses = statusOfSampleService.getAllStatusOfSamples();
        StatusOfSample existing = statuses == null ? null
                : statuses.stream().filter(status -> "SAMPLE".equals(status.getStatusType()))
                        .filter(status -> "SampleEntered".equals(status.getStatusOfSampleName())).findFirst()
                        .orElse(null);
        if (existing != null) {
            statusService.refreshCache();
            statusId = statusService.getStatusID(SampleStatus.Entered);
            return "-1".equals(statusId) ? existing.getId() : statusId;
        }

        StatusOfSample entered = new StatusOfSample();
        entered.setStatusOfSampleName("SampleEntered");
        entered.setDescription("The sample has been entered into the system");
        entered.setCode(nextAvailableSampleStatusCode(statuses));
        entered.setStatusType("SAMPLE");
        entered.setNameKey("status.sample.entered");
        entered.setIsActive(IActionConstants.YES);
        entered.setSysUserId(performedBy);
        String generatedId = statusOfSampleService.insert(entered);
        statusService.refreshCache();
        statusId = statusService.getStatusID(SampleStatus.Entered);
        if (!"-1".equals(statusId)) {
            return statusId;
        }
        if (generatedId != null && !generatedId.isBlank()) {
            return generatedId;
        }
        throw new IllegalStateException("Unable to provision SampleStatus.Entered for microbiology UAT scenarios");
    }

    private String nextAvailableSampleStatusCode(List<StatusOfSample> statuses) {
        Set<String> usedCodes = new HashSet<>();
        if (statuses != null) {
            for (StatusOfSample status : statuses) {
                if ("SAMPLE".equalsIgnoreCase(status.getStatusType()) && status.getCode() != null) {
                    usedCodes.add(status.getCode());
                }
            }
        }
        for (int code = 900; code <= 999; code++) {
            String candidate = Integer.toString(code);
            if (!usedCodes.contains(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No UAT sample status code is available");
    }

    private Patient getOrCreateUatPatient(String suffix, String performedBy) {
        String externalId = UAT_PATIENT_EXTERNAL_ID_PREFIX + suffix;
        Patient patient = patientService.getByExternalId(externalId);
        if (patient != null) {
            boolean changed = false;
            if (patient.getBirthDate() == null) {
                patient.setBirthDate(Timestamp.valueOf(UAT_PATIENT_BIRTH_DATE));
                changed = true;
            }
            if (patient.getGender() == null || patient.getGender().trim().isEmpty()) {
                patient.setGender("F");
                changed = true;
            }
            if (patient.getNationalId() == null || patient.getNationalId().trim().isEmpty()) {
                patient.setNationalId(externalId);
                changed = true;
            }
            if (changed) {
                patient.setSysUserId(performedBy);
                patientService.update(patient);
            }
            return patient;
        }

        Person person = new Person();
        person.setFirstName("UAT");
        person.setLastName(UAT_PATIENT_LAST_NAME);
        person.setSysUserId(performedBy);
        personService.insert(person);

        patient = new Patient();
        patient.setPerson(person);
        patient.setExternalId(externalId);
        patient.setNationalId(externalId);
        patient.setGender("F");
        patient.setBirthDate(Timestamp.valueOf(UAT_PATIENT_BIRTH_DATE));
        patient.setSysUserId(performedBy);
        patientService.insert(patient);
        return patient;
    }

    private void ensurePatientLink(Sample sample, Patient patient, String performedBy) {
        SampleHuman lookup = new SampleHuman();
        lookup.setSampleId(sample.getId());
        SampleHuman sampleHuman = sampleHumanService.getDataBySample(lookup);
        if (sampleHuman == null) {
            sampleHuman = new SampleHuman();
            sampleHuman.setSampleId(sample.getId());
            sampleHuman.setPatientId(patient.getId());
            sampleHuman.setSysUserId(performedBy);
            sampleHumanService.insert(sampleHuman);
            return;
        }
        if (!patient.getId().equals(sampleHuman.getPatientId())) {
            sampleHuman.setPatientId(patient.getId());
            sampleHuman.setSysUserId(performedBy);
            sampleHumanService.update(sampleHuman);
        }
    }

    private AstReferenceData createReportingReferenceData(String suffix, String actor) {
        var first = configurationService.getOrCreateAntibiotic("M6 agent A " + suffix, "A" + suffix.substring(0, 7),
                "Synthetic fixture");
        var second = configurationService.getOrCreateAntibiotic("M6 agent B " + suffix, "B" + suffix.substring(0, 7),
                "Synthetic fixture");
        var panel = configurationService.getOrCreateAstPanel("M6 panel " + suffix, "M6 " + suffix);
        configurationService.getOrCreatePanelAntibiotic(panel.getId(), first.getId(), 1);
        configurationService.getOrCreatePanelAntibiotic(panel.getId(), second.getId(), 2);
        panel.setPublishedAt(MicroCaseServiceImpl.now());
        panel.setPublishedBy(actor);
        entityManager.merge(panel);
        var organism = configurationService.getOrCreateOrganism("M6 organism " + suffix, "O" + suffix.substring(0, 7),
                panel.getId());
        organism.setOrganismGroup(panel.getOrganismGroup());
        entityManager.merge(organism);
        var standard = configurationService.getOrCreateBreakpointStandard("CLSI", "M6-" + suffix,
                new Date(System.currentTimeMillis()));
        for (var antibiotic : List.of(first, second)) {
            var rule = micBreakpointRule(standard.getId(), antibiotic.getId());
            rule.setOrganismId(organism.getId());
            configurationService.getOrCreateBreakpointRule(rule);
        }
        breakpointAdminService.activate(standard.getId(), new Date(System.currentTimeMillis()), actor);
        return new AstReferenceData(organism, first, panel, standard);
    }

    private void provisionReportingContext(MicroCase c, Sample sample, SampleItem source, Analysis analysis,
            InventoryItem medium, String suffix, String actor, boolean includeCulture, String culturePurpose) {
        if ("FINAL_RELEASED".equals(c.getFinalReleaseState()))
            return;
        String programName = "M6 " + suffix;
        var association = programSamples.getProgrammeSampleBySample(Integer.valueOf(sample.getId()), programName);
        if (association == null) {
            var program = new org.openelisglobal.program.valueholder.Program();
            program.setCode("M6_" + suffix);
            program.setProgramName(programName);
            program.setManuallyChanged(true);
            program.setShowOnMicroCase(true);
            program.setSysUserId(actor);
            programs.insert(program);
            association = new org.openelisglobal.program.valueholder.ProgramSample();
            association.setProgram(program);
            association.setSample(sample);
            association.setSysUserId(actor);
            programSamples.insert(association);
        }
        var selectedProgram = association.getProgram();
        var reportingTrack = dictionaryService.getDictionaryEntryByNameAndCategoryName("Bacterial", "Reporting track");
        selectedProgram.setReportingTrackId(reportingTrack.getId());
        selectedProgram.setSysUserId(actor);
        programs.update(selectedProgram);
        c.setProgramId(selectedProgram.getId());
        c.setSysUserId(actor);
        entityManager.merge(c);
        if (orderDetails.getOrderDetail(c.getId()) == null) {
            var origin = referenceAdminService.getPatientOrigins(new MicroReferenceAdminQueryForm()).rows.stream()
                    .filter(candidate -> candidate.active).findFirst()
                    .orElseThrow(() -> new IllegalStateException("An active patient origin is required"));
            var detail = new org.openelisglobal.microbiology.form.MicroCaseOrderDetailRequestForm();
            detail.patientOrigin = origin.code;
            detail.culturePurpose = culturePurpose;
            detail.clinicalHistory = "Synthetic susceptibility workflow";
            orderDetails.saveOrderDetail(c.getId(), detail, actor);
        }
        if (includeCulture && cultures.getRows(c.getId()).isEmpty()) {
            if (medium == null) {
                medium = getOrCreateInventoryItem(UAT_MEDIA_NAME, "Reagent", "plate", actor);
            }
            final Long mediumId = medium.getId();
            var options = cultures.getOptions(c.getId());
            var media = options.media.stream().filter(m -> m.id().equals(mediumId)).findFirst().orElseThrow();
            var inoculation = new org.openelisglobal.microbiology.form.MicroCultureRequestForm();
            inoculation.sourceSampleItemId = source.getId();
            inoculation.containerIdentifier = "M6-CULTURE-" + suffix;
            inoculation.mediumItemId = medium.getId();
            inoculation.lotId = media.lots().getFirst().id();
            inoculation.atmosphereId = options.atmospheres.getFirst().getId();
            inoculation.temperature = new BigDecimal("37");
            inoculation.duration = new BigDecimal("48");
            inoculation.durationUnit = "HOURS";
            inoculation.inoculatedAt = MicroCaseServiceImpl.now();
            var row = cultures.inoculate(c.getId(), inoculation, actor).getFirst();
            var outcome = new org.openelisglobal.microbiology.form.MicroCultureRequestForm();
            outcome.outcome = "GROWTH";
            cultures.act(c.getId(), row.id, "outcome", outcome, actor);
        }
    }

    private AstReferenceData createAstReferenceData(String performedBy) {
        MicroAntibiotic ciprofloxacin = configurationService.getOrCreateAntibiotic("Ciprofloxacin (UAT)", "CIPUAT",
                "Fluoroquinolone");
        MicroAntibiotic gentamicin = configurationService.getOrCreateAntibiotic("Gentamicin (UAT)", "GENUAT",
                "Aminoglycoside");
        MicroAstPanel panel = configurationService.getOrCreateAstPanel("Gram negative AST panel (UAT)",
                "GRAM_NEGATIVE");
        configurationService.getOrCreatePanelAntibiotic(panel.getId(), ciprofloxacin.getId(), 1);
        configurationService.getOrCreatePanelAntibiotic(panel.getId(), gentamicin.getId(), 2);
        if (panel.getPublishedAt() == null) {
            panel.setPublishedAt(MicroCaseServiceImpl.now());
            panel.setPublishedBy(performedBy);
            entityManager.merge(panel);
        }
        MicroOrganism organism = configurationService.getOrCreateOrganism("Escherichia coli (UAT)", "ECOUAT",
                panel.getId());
        organism.setOrganismGroup(panel.getOrganismGroup());
        entityManager.merge(organism);
        var correctedOrganism = configurationService.getOrCreateOrganism("Klebsiella pneumoniae (UAT)", "KPNUAT",
                panel.getId());
        correctedOrganism.setOrganismGroup(panel.getOrganismGroup());
        entityManager.merge(correctedOrganism);

        MicroBreakpointStandard standard = configurationService.getOrCreateBreakpointStandard("CLSI", "2026",
                new Date(System.currentTimeMillis()));
        configurationService.getOrCreateBreakpointRule(micBreakpointRule(standard.getId(), ciprofloxacin.getId()));
        configurationService.getOrCreateBreakpointRule(micBreakpointRule(standard.getId(), gentamicin.getId()));
        breakpointAdminService.activate(standard.getId(), new Date(System.currentTimeMillis()), performedBy);
        return new AstReferenceData(organism, ciprofloxacin, panel, standard);
    }

    private ReferenceAdminData createReferenceAdminData(AstReferenceData astReferenceData, String performedBy) {
        MicroAstPanel referencePanel = configurationService.getOrCreateAstPanel("Reference AST panel (UAT)",
                "UAT_SYNTHETIC");
        for (var ordered : astService.getPanelAntibiotics(astReferenceData.panel().getId())) {
            configurationService.getOrCreatePanelAntibiotic(referencePanel.getId(), ordered.getAntibioticId(),
                    ordered.getDisplayOrder());
        }
        if (referencePanel.getPublishedAt() == null) {
            referencePanel.setPublishedAt(MicroCaseServiceImpl.now());
            referencePanel.setPublishedBy(performedBy);
            entityManager.merge(referencePanel);
        }
        MicroAstPanelAdminForm currentPanel = currentPanel(referencePanel);
        MicroOrganismAdminForm organism = getOrCreateReferenceOrganism(currentPanel.id, performedBy);
        entityManager.find(MicroOrganism.class, organism.id).getLabGroups().add("UAT_SYNTHETIC");
        MicroAntibioticAdminForm antibiotic = getOrCreateReferenceAntibiotic(performedBy);

        String csv = "publisher,version,organism_or_group,antibiotic_whonet_code,method,specimen_type_id,"
                + "breakpoint_type,susceptible_value,intermediate_lower_value,intermediate_upper_value,"
                + "resistant_value,units\n"
                + "CLSI,SYNTH-UAT-LOADED,group:UAT_SYNTHETIC,REFUAT,MIC,,MIC,1,2,2,4,mg/L\n";
        MicroBreakpointImportPreviewForm preview = breakpointImportService.preview(csv);
        breakpointImportService.apply(preview.previewToken, performedBy);

        MicroReferenceAdminQueryForm standardQuery = new MicroReferenceAdminQueryForm();
        standardQuery.q = "SYNTH-UAT-LOADED";
        MicroBreakpointStandardAdminForm loaded = breakpointAdminService.getStandards(standardQuery).rows.stream()
                .filter(candidate -> "SYNTH-UAT-LOADED".equals(candidate.version)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Synthetic loaded breakpoint standard was not created"));
        return new ReferenceAdminData(organism.id, antibiotic.id, currentPanel.id, astReferenceData.standard().getId(),
                loaded.id);
    }

    private MicroAstPanelAdminForm currentPanel(MicroAstPanel fallback) {
        MicroReferenceAdminQueryForm query = new MicroReferenceAdminQueryForm();
        query.q = fallback.getName();
        query.pageSize = 100;
        return referenceAdminService.getAstPanels(query).rows.stream()
                .filter(panel -> panel.current && fallback.getName().equals(panel.name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Current UAT AST panel was not found"));
    }

    private MicroOrganismAdminForm getOrCreateReferenceOrganism(String panelId, String performedBy) {
        MicroReferenceAdminQueryForm query = new MicroReferenceAdminQueryForm();
        query.q = "Reference organism (UAT)";
        MicroReferenceAdminPageForm<MicroOrganismAdminForm> page = referenceAdminService.getOrganisms(query);
        MicroOrganismAdminForm organism = page.rows.stream()
                .filter(candidate -> "REFUAT".equalsIgnoreCase(candidate.whonetCode)).findFirst()
                .orElseGet(MicroOrganismAdminForm::new);
        organism.displayName = "Reference organism (UAT)";
        organism.shortName = "UAT reference";
        organism.whonetCode = "refuat";
        organism.organismGroup = "UAT_SYNTHETIC";
        organism.gramStain = "GRAM_NEGATIVE";
        organism.initialSignificance = "POSSIBLE";
        organism.defaultAstPanelId = panelId;
        organism.notes = "Synthetic UAT reference only; not clinical guidance";
        organism.active = true;
        return referenceAdminService.saveOrganism(organism.id, organism, performedBy);
    }

    private MicroOrganism getOrCreateUnmappedReferenceOrganism(String suffix, String performedBy) {
        String displayName = "WHONET mapping pending (UAT " + suffix + ")";
        MicroReferenceAdminQueryForm query = new MicroReferenceAdminQueryForm();
        query.q = displayName;
        MicroOrganismAdminForm existing = referenceAdminService.getOrganisms(query).rows.stream()
                .filter(candidate -> displayName.equals(candidate.displayName)).findFirst().orElse(null);
        if (existing != null) {
            MicroOrganism organism = new MicroOrganism();
            organism.setId(existing.id);
            organism.setDisplayName(existing.displayName);
            organism.setWhonetCode(existing.whonetCode);
            return organism;
        }

        MicroOrganism organism = new MicroOrganism();
        organism.setDisplayName(displayName);
        organism.setShortName("UAT mapping pending");
        organism.setOrganismGroup("UAT_SYNTHETIC");
        organism.setGramStain("GRAM_NEGATIVE");
        organism.setInitialSignificance("POSSIBLE");
        organism.setNotes("Synthetic UAT reference intentionally missing a WHONET code");
        organism.setLastUpdatedBy(performedBy);
        return configurationService.createOrganism(organism);
    }

    private MicroAntibioticAdminForm getOrCreateReferenceAntibiotic(String performedBy) {
        MicroReferenceAdminQueryForm query = new MicroReferenceAdminQueryForm();
        query.q = "REFUAT";
        MicroReferenceAdminPageForm<MicroAntibioticAdminForm> page = referenceAdminService.getAntibiotics(query);
        MicroAntibioticAdminForm antibiotic = page.rows.stream()
                .filter(candidate -> "REFUAT".equalsIgnoreCase(candidate.whonetCode)).findFirst()
                .orElseGet(MicroAntibioticAdminForm::new);
        antibiotic.displayName = "Reference antibiotic (UAT)";
        antibiotic.whonetCode = "REFUAT";
        antibiotic.antibioticClass = "Synthetic UAT";
        antibiotic.route = "BOTH";
        antibiotic.notes = "Synthetic UAT reference only; not clinical guidance";
        antibiotic.active = true;
        return referenceAdminService.saveAntibiotic(antibiotic.id, antibiotic, performedBy);
    }

    private MicroBreakpointRule micBreakpointRule(String standardId, String antibioticId) {
        MicroBreakpointRule rule = new MicroBreakpointRule();
        rule.setStandardId(standardId);
        rule.setAntibioticId(antibioticId);
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(new BigDecimal("8"));
        rule.setIntermediateLowerValue(new BigDecimal("16"));
        rule.setIntermediateUpperValue(new BigDecimal("16"));
        rule.setResistantValue(new BigDecimal("32"));
        return rule;
    }

    private Method getOrCreateUatMethod(String performedBy) {
        return getOrCreateUatMethod(UAT_METHOD_NAME, UAT_METHOD_DESCRIPTION, "UATMICRO", "method.UAT_micro_culture",
                performedBy);
    }

    private Method getOrCreateUatMethod(String methodName, String description, String code, String nameKey,
            String performedBy) {
        Method method = methodService.getMethods(methodName).stream()
                .filter(candidate -> methodName.equals(candidate.getMethodName())).findFirst().orElse(null);
        if (method == null) {
            method = new Method();
            method.setMethodName(methodName);
            method.setDescription(description);
            method.setReportingDescription(description);
            method.setCode(code);
            method.setNameKey(nameKey);
            method.setIsActive(IActionConstants.YES);
            method.setSysUserId(performedBy);
            method.setLocalization(createUatMethodLocalization(methodName, description, performedBy));
            methodService.insert(method);
            return method;
        }
        boolean changed = false;
        if (method.getLocalization() == null) {
            method.setLocalization(createUatMethodLocalization(methodName, description, performedBy));
            changed = true;
        }
        if (!IActionConstants.YES.equals(method.getIsActive())) {
            method.setIsActive(IActionConstants.YES);
            changed = true;
        }
        if (changed) {
            method.setSysUserId(performedBy);
            methodService.update(method);
        }
        return method;
    }

    private Localization createUatMethodLocalization(String methodName, String description, String performedBy) {
        Localization localization = new Localization();
        localization.setDescription(description);
        localization.setSysUserId(performedBy);
        List<Locale> activeLocales = localizationService.getAllActiveLocales();
        if (activeLocales.isEmpty()) {
            localization.setEnglish(methodName);
        } else {
            for (Locale locale : activeLocales) {
                localization.setLocalizedValue(locale.getLanguage(), methodName);
            }
        }
        localizationService.insert(localization);
        return localization;
    }

    private Test getOrCreateUatTest(Method method, String performedBy) {
        return getOrCreateUatTest(UAT_TEST_DESCRIPTION, true, method, performedBy);
    }

    private Test getOrCreateUatTest(String description, boolean antimicrobialResistance, Method method,
            String performedBy) {
        Test test = testService.getTestByDescription(description);
        if (test == null) {
            test = new Test();
            test.setName(description);
            test.setDescription(description);
            test.setGuid(UUID.nameUUIDFromBytes(description.getBytes(StandardCharsets.UTF_8)).toString());
            test.setDomain("CLINICAL");
            test.setOrderable(true);
            test.setAntimicrobialResistance(antimicrobialResistance);
        }
        if (test.getLocalizedTestName() == null) {
            test.setLocalizedTestName(createUatTestLocalization(description + " test name", description, performedBy));
        }
        if (test.getLocalizedReportingName() == null) {
            test.setLocalizedReportingName(
                    createUatTestLocalization(description + " reporting test name", description, performedBy));
        }
        test.setMethod(method);
        test.setTestSection(getOrCreateUatReportTestSection(performedBy));
        test.setIsActive(IActionConstants.YES);
        test.setIsReportable(IActionConstants.YES);
        test.setSysUserId(performedBy);
        if (test.getId() == null) {
            testService.insert(test);
        } else {
            testService.update(test);
        }
        ensureTestMethodLink(test, method, performedBy);
        return test;
    }

    private void ensureTestMethodLink(Test test, Method method, String performedBy) {
        ensureTestMethodLink(test, method, true, performedBy);
    }

    private void ensureTestMethodLink(Test test, Method method, boolean defaultMethod, String performedBy) {
        if (testMethodService.testMethodLinkExists(test.getId(), method.getId())) {
            return;
        }
        TestMethod link = new TestMethod();
        link.setTestId(test.getId());
        link.setMethodId(method.getId());
        link.setIsDefaultMethod(defaultMethod);
        link.setEffectiveDate(new Date(System.currentTimeMillis()));
        link.setIsActive(IActionConstants.YES);
        link.setSysUserId(performedBy);
        testMethodService.linkMethod(link);
    }

    private Localization createUatTestLocalization(String description, String displayName, String performedBy) {
        Localization localization = new Localization();
        localization.setDescription(description);
        localization.setSysUserId(performedBy);
        List<Locale> activeLocales = localizationService.getAllActiveLocales();
        if (activeLocales.isEmpty()) {
            localization.setEnglish(displayName);
        } else {
            for (Locale locale : activeLocales) {
                localization.setLocalizedValue(locale.getLanguage(), displayName);
            }
        }
        localizationService.insert(localization);
        return localization;
    }

    TestSection getOrCreateUatReportTestSection(String performedBy) {
        List<TestSection> activeSections = testSectionService.getAllActiveTestSections();
        if (activeSections != null && !activeSections.isEmpty()) {
            return activeSections.get(0);
        }

        TestSection section = testSectionService.getTestSectionByName(UAT_TEST_SECTION_NAME);
        if (section == null) {
            section = new TestSection();
            section.setTestSectionName(UAT_TEST_SECTION_NAME);
            section.setDescription("Service-created microbiology UAT test section");
            section.setLocalization(
                    createUatTestLocalization("UAT microbiology test section", UAT_TEST_SECTION_NAME, performedBy));
            section.setIsExternal(IActionConstants.NO);
            section.setDomain("CLINICAL");
            List<TestSection> allSections = testSectionService.getAllTestSections();
            int nextSortOrder = allSections == null ? 1
                    : allSections.stream().mapToInt(TestSection::getSortOrderInt).max().orElse(0) + 1;
            section.setSortOrderInt(nextSortOrder);
        }
        section.setIsActive(IActionConstants.YES);
        section.setSysUserId(performedBy);
        if (section.getId() == null) {
            String generatedId = testSectionService.insert(section);
            section.setId(generatedId);
        } else {
            testSectionService.update(section);
        }
        return section;
    }

    private TestAnalyte getOrCreateReportableTestAnalyte(Test test, String performedBy) {
        Analyte lookup = new Analyte();
        lookup.setAnalyteName(UAT_ANALYTE_NAME);
        Analyte analyte = analyteService.getAnalyteByName(lookup, true);
        if (analyte == null) {
            analyte = lookup;
            analyte.setIsActive(IActionConstants.YES);
            analyte.setLocalAbbreviation("UATMC");
            analyte.setSysUserId(performedBy);
            analyteService.insert(analyte);
        }
        Analyte reportableAnalyte = analyte;

        TestAnalyte testAnalyte = testAnalyteService.getAllTestAnalytesPerTest(test).stream()
                .filter(candidate -> candidate.getAnalyte() != null
                        && reportableAnalyte.getId().equals(candidate.getAnalyte().getId()))
                .findFirst().orElse(null);
        if (testAnalyte == null) {
            testAnalyte = new TestAnalyte();
            testAnalyte.setTest(test);
            testAnalyte.setAnalyte(reportableAnalyte);
            testAnalyte.setSortOrder("0");
        }
        testAnalyte.setIsReportable(IActionConstants.YES);
        testAnalyte.setSysUserId(performedBy);
        if (testAnalyte.getId() == null) {
            testAnalyteService.insert(testAnalyte);
        } else {
            testAnalyteService.update(testAnalyte);
        }
        return testAnalyte;
    }

    private void configureTestingComponents(Test test, boolean multiple, String actor) {
        if (!components.getActiveComponentsByTestId(test.getId()).isEmpty())
            return;
        var primary = new org.openelisglobal.testresultcomponent.valueholder.TestResultComponent();
        primary.setCode("PRIMARY");
        primary.setLabel("Initial value");
        primary.setIsPrimary(true);
        primary.setResultType("N");
        primary.setReportingDecimalPlaces(0);
        primary.setDisplayOrder(0);
        var desired = new java.util.ArrayList<org.openelisglobal.testresultcomponent.valueholder.TestResultComponent>();
        desired.add(primary);
        if (multiple) {
            var secondary = new org.openelisglobal.testresultcomponent.valueholder.TestResultComponent();
            secondary.setCode("SECONDARY");
            secondary.setLabel("Second value");
            secondary.setIsPrimary(false);
            secondary.setResultType("N");
            secondary.setReportingDecimalPlaces(0);
            secondary.setDisplayOrder(1);
            desired.add(secondary);
        }
        components.saveSampleResults(test.getId(), desired, null, null, actor);
    }

    private void ensureRemarkTestResult(Test test, String performedBy) {
        boolean configured = testResultService.getAllActiveTestResultsPerTest(test).stream()
                .anyMatch(testResult -> ResultType.REMARK.matches(testResult.getTestResultType()));
        if (configured) {
            return;
        }
        TestResult testResult = new TestResult();
        testResult.setTest(test);
        testResult.setTestResultType(ResultType.REMARK.getCharacterValue());
        testResult.setIsActive(true);
        testResult.setSortOrder("0");
        testResult.setSysUserId(performedBy);
        testResultService.insert(testResult);
    }

    private void ensureOrderableSampleTypeMapping(TypeOfSample sampleType, Test test, String performedBy) {
        boolean mapped = typeOfSampleTestService.getTypeOfSampleTestsForTest(test.getId()).stream()
                .anyMatch(candidate -> sampleType.getId().equals(candidate.getTypeOfSampleId()));
        if (!mapped) {
            TypeOfSampleTest mapping = new TypeOfSampleTest();
            mapping.setTypeOfSampleId(sampleType.getId());
            mapping.setTestId(test.getId());
            mapping.setSysUserId(performedBy);
            typeOfSampleTestService.insert(mapping);
        }
        typeOfSampleService.clearCache();
    }

    private Analysis getOrCreateAnalysis(Test test, SampleItem sampleItem, String performedBy) {
        Analysis analysis = analysisService.getAnalysisBySampleItemAndTest(sampleItem.getId(), test.getId());
        if (analysis != null) {
            return analysis;
        }
        analysis = analysisService.buildAnalysis(test, sampleItem);
        analysis.setSampleTypeName(UAT_SAMPLE_TYPE_DESCRIPTION);
        analysis.setSysUserId(performedBy);
        analysisService.insert(analysis);
        return analysis;
    }

    private TypeOfSample getOrCreateUatSampleType(String performedBy) {
        return getOrCreateUatSampleType(UAT_SAMPLE_TYPE_DESCRIPTION, "UATMS", performedBy);
    }

    private TypeOfSample getOrCreateUatSampleType(String description, String abbreviation, String performedBy) {
        TypeOfSample sampleType = typeOfSampleService.getAllTypeOfSamples().stream()
                .filter(candidate -> description.equals(candidate.getDescription())).findFirst().orElse(null);
        if (sampleType == null) {
            Localization localization = new Localization();
            localization.setDescription(description + " sample type");
            localization.setEnglish(description);
            localization.setSysUserId(performedBy);
            localizationService.insert(localization);

            sampleType = new TypeOfSample();
            sampleType.setDescription(description);
            sampleType.setDomain("H");
            sampleType.setLocalAbbreviation(abbreviation);
            sampleType.setActive(true);
            sampleType.setSortOrder(999);
            sampleType.setWhonetCode(UAT_SAMPLE_TYPE_WHONET_CODE);
            sampleType.setLocalization(localization);
            sampleType.setSysUserId(performedBy);
            typeOfSampleService.insert(sampleType);
            return sampleType;
        }
        boolean changed = false;
        if (!sampleType.getIsActive()) {
            sampleType.setActive(true);
            changed = true;
        }
        if (!UAT_SAMPLE_TYPE_WHONET_CODE.equals(sampleType.getWhonetCode())) {
            sampleType.setWhonetCode(UAT_SAMPLE_TYPE_WHONET_CODE);
            changed = true;
        }
        if (changed) {
            sampleType.setSysUserId(performedBy);
            typeOfSampleService.update(sampleType);
        }
        return sampleType;
    }

    private TypeOfSample getOrCreateWhonetPendingSampleType(String suffix, String performedBy) {
        String description = UAT_WHONET_SAMPLE_TYPE_PREFIX + suffix;
        TypeOfSample sampleType = typeOfSampleService.getAllTypeOfSamples().stream()
                .filter(candidate -> description.equals(candidate.getDescription())).findFirst().orElse(null);
        if (sampleType == null) {
            Localization localization = new Localization();
            localization.setDescription("UAT WHONET specimen pending mapping");
            localization.setEnglish(description);
            localization.setSysUserId(performedBy);
            localizationService.insert(localization);

            sampleType = new TypeOfSample();
            sampleType.setDescription(description);
            sampleType.setDomain("H");
            sampleType.setLocalAbbreviation("W" + suffix.substring(0, 9));
            sampleType.setActive(true);
            sampleType.setSortOrder(998);
            sampleType.setWhonetCode("");
            sampleType.setLocalization(localization);
            sampleType.setSysUserId(performedBy);
            typeOfSampleService.insert(sampleType);
            return sampleType;
        }
        boolean changed = false;
        if (!sampleType.getIsActive()) {
            sampleType.setActive(true);
            changed = true;
        }
        if (sampleType.getWhonetCode() != null && !sampleType.getWhonetCode().isBlank()) {
            sampleType.setWhonetCode("");
            changed = true;
        }
        if (changed) {
            sampleType.setSysUserId(performedBy);
            typeOfSampleService.update(sampleType);
        }
        return sampleType;
    }

    private String normalizeScenario(String scenario) {
        String normalized = scenario == null ? "MVP" : scenario.trim().toUpperCase(Locale.ROOT);
        if (!"M8".equals(normalized) && !AUTOMATION_SCENARIO.equals(normalized)
                && !UX_CONTEXT_SCENARIO.equals(normalized) && !NO_GROWTH_REPORTING_SCENARIO.equals(normalized)
                && !AST_REPORTING_SCENARIO.equals(normalized) && !ISOLATE_WORKSPACE_SCENARIO.equals(normalized)
                && !RECEIVED_ISOLATE_SCENARIO.equals(normalized) && !CULTURE_WORKSPACE_SCENARIO.equals(normalized)
                && !"CASE".equals(normalized) && !"MVP".equals(normalized) && !WORKLIST_SCENARIO.equals(normalized)
                && !INITIAL_TESTING_SCENARIO.equals(normalized) && !REFERENCE_ADMIN_SCENARIO.equals(normalized)
                && !WHONET_EXPORT_SCENARIO.equals(normalized) && !REVIEWED_AST_SCENARIO.equals(normalized)
                && !WHONET_FILTER_SCENARIO.equals(normalized) && !ANALYZER_REVIEW_SCENARIO.equals(normalized)) {
            throw new IllegalArgumentException(
                    "scenario must be CASE, MVP, WORKLIST, M3, M4, AST_REVIEWED, WHONET_FILTERS, or AST_ANALYZER_REVIEW");
        }
        return normalized;
    }

    private String normalizeScenarioKey(String scenarioKey) {
        if (scenarioKey == null || scenarioKey.trim().isEmpty()) {
            return UUID.randomUUID().toString();
        }
        return scenarioKey.trim();
    }

    private String deterministicSuffix(String scenarioKey) {
        UUID uuid = UUID.nameUUIDFromBytes(scenarioKey.getBytes(StandardCharsets.UTF_8));
        return uuid.toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    private record AstReferenceData(MicroOrganism organism, MicroAntibiotic antibiotic, MicroAstPanel panel,
            MicroBreakpointStandard standard) {
    }

    private record ReferenceAdminData(String organismId, String antibioticId, String astPanelId,
            String activeStandardId, String loadedStandardId) {
    }

    private record AstScenarioData(String isolateId, String runId, String analyzerInstrumentId, String analyzerCardId) {
    }
}
