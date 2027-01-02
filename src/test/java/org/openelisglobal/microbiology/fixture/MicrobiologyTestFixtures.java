package org.openelisglobal.microbiology.fixture;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.SampleStatus;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.localization.valueholder.Localization;
import org.openelisglobal.method.service.MethodService;
import org.openelisglobal.method.valueholder.Method;
import org.openelisglobal.microbiology.service.MicrobiologyConfigurationService;
import org.openelisglobal.microbiology.valueholder.MicroAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroAstPanel;
import org.openelisglobal.microbiology.valueholder.MicroAstPanelAntibiotic;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointRule;
import org.openelisglobal.microbiology.valueholder.MicroBreakpointStandard;
import org.openelisglobal.microbiology.valueholder.MicroOrganism;
import org.openelisglobal.patient.service.PatientService;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testmethod.service.TestMethodService;
import org.openelisglobal.testmethod.valueholder.TestMethod;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service-backed microbiology integration fixtures. Test code never owns
 * primary keys and never writes around application persistence behavior.
 */
@Component
public class MicrobiologyTestFixtures {

    private final MethodService methodService;
    private final SampleService sampleService;
    private final SampleItemService sampleItemService;
    private final AnalysisService analysisService;
    private final TestService testService;
    private final TestSectionService testSectionService;
    private final TypeOfSampleService typeOfSampleService;
    private final LocalizationService localizationService;
    private final TestMethodService testMethodService;
    private final IStatusService statusService;
    private final StatusOfSampleService statusOfSampleService;
    private final SystemUserService systemUserService;
    private final MicrobiologyConfigurationService configurationService;
    private final PersonService personService;
    private final PatientService patientService;

    public MicrobiologyTestFixtures(MethodService methodService, SampleService sampleService,
            SampleItemService sampleItemService, AnalysisService analysisService, TestService testService,
            TypeOfSampleService typeOfSampleService, LocalizationService localizationService,
            TestMethodService testMethodService, IStatusService statusService,
            StatusOfSampleService statusOfSampleService, SystemUserService systemUserService,
            MicrobiologyConfigurationService configurationService, PersonService personService,
            PatientService patientService, TestSectionService testSectionService) {
        this.methodService = methodService;
        this.sampleService = sampleService;
        this.sampleItemService = sampleItemService;
        this.analysisService = analysisService;
        this.testService = testService;
        this.testSectionService = testSectionService;
        this.typeOfSampleService = typeOfSampleService;
        this.localizationService = localizationService;
        this.testMethodService = testMethodService;
        this.statusService = statusService;
        this.statusOfSampleService = statusOfSampleService;
        this.systemUserService = systemUserService;
        this.configurationService = configurationService;
        this.personService = personService;
        this.patientService = patientService;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.dictionarycategory.service.DictionaryCategoryService cultureCategories;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.dictionary.service.DictionaryService cultureDictionary;

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.dictionary.service.DictionaryConfigurationHandler dictionaryConfiguration;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.microbiology.service.MicroPatientOriginConfigurationHandler patientOriginConfiguration;

    public void ensureReportingTracks() {
        try (var input = getClass().getResourceAsStream("/configuration/microbiology-patient-origins/default.csv")) {
            patientOriginConfiguration.processConfiguration(input, "default.csv");
        } catch (Exception e) {
            throw new IllegalStateException("Could not load patient origin configuration", e);
        }
        if (cultureDictionary.getDictionaryEntryByNameAndCategoryName("Bacterial", "Reporting track") != null)
            return;
        try (var input = getClass().getResourceAsStream("/configuration/microbiology-reporting-tracks/default.csv")) {
            dictionaryConfiguration.processConfiguration(input, "microbiology-reporting-tracks.csv");
        } catch (Exception e) {
            throw new IllegalStateException("Could not load reporting track configuration", e);
        }
    }

    @Transactional
    public void ensureCultureAtmosphere() {
        ensureReportingTracks();
        String name = "Culture atmosphere";
        var category = cultureCategories.getDictionaryCategoryByName(name);
        if (category == null) {
            category = new org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory();
            category.setCategoryName(name);
            category.setDescription(name);
            category.setLocalAbbreviation("M6" + UUID.randomUUID().toString().substring(0, 8));
            category.setSysUserId(defaultUserId());
            cultureCategories.insert(category);
        }
        if (cultureDictionary.getActiveSortedEntriesByCategoryName(name).isEmpty()) {
            var entry = new org.openelisglobal.dictionary.valueholder.Dictionary();
            entry.setDictionaryCategory(category);
            entry.setDictEntry("Synthetic aerobic atmosphere");
            entry.setIsActive("Y");
            entry.setSortOrder(1);
            entry.setSysUserId(defaultUserId());
            cultureDictionary.insert(entry);
        }
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationService fixtureOrganizations;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.organization.service.OrganizationTypeService fixtureOrganizationTypes;

    public org.openelisglobal.organization.valueholder.Organization createReferralLab(String name) {
        var lab = new org.openelisglobal.organization.valueholder.Organization();
        lab.setOrganizationName(name + " " + UUID.randomUUID().toString().substring(0, 8));
        lab.setIsActive("Y");
        lab.setMlsSentinelLabFlag("N");
        lab.setSysUserId(defaultUserId());
        fixtureOrganizations.insert(lab);
        fixtureOrganizations.linkOrganizationAndType(lab, referralLabType().getId());
        return lab;
    }

    private org.openelisglobal.organization.valueholder.OrganizationType referralLabType() {
        var type = fixtureOrganizationTypes.getOrganizationTypeByName("referralLab");
        if (type == null) {
            type = new org.openelisglobal.organization.valueholder.OrganizationType();
            type.setName("referralLab");
            type.setDescription("Referral laboratory");
            type.setSysUserId(defaultUserId());
            fixtureOrganizationTypes.insert(type);
        }
        return type;
    }

    public String defaultUserId() {
        return systemUserService.getAllSystemUsers().stream().filter(user -> "Y".equalsIgnoreCase(user.getIsActive()))
                .sorted(Comparator.comparing(SystemUser::getId)).findFirst()
                .orElseThrow(
                        () -> new IllegalStateException("No active system user is available for microbiology tests"))
                .getId();
    }

    /**
     * Owns the permissions needed by scenarios that create their lab unit
     * dynamically.
     */
    @Transactional
    public String createScenarioActor() {
        var user = new SystemUser();
        user.setLoginName("Micro" + uniqueSuffix());
        user.setFirstName("Scenario " + uniqueSuffix());
        user.setLastName("Operator");
        user.setIsActive("Y");
        user.setIsEmployee("Y");
        user.setSysUserId(defaultUserId());
        String id = systemUserService.insert(user);
        var roleIds = new HashSet<String>();
        for (String name : List.of(org.openelisglobal.common.constants.Constants.ROLE_RESULTS,
                org.openelisglobal.common.constants.Constants.ROLE_VALIDATION,
                org.openelisglobal.common.constants.Constants.ROLE_REPORTS)) {
            var role = fixtureRoles.getRoleByName(name);
            if ("-1".equals(role.getId())) {
                role = new org.openelisglobal.role.valueholder.Role();
                role.setName(name);
                role.setDescription("Microbiology scenario " + name);
                role.setSysUserId(id);
                fixtureRoles.insert(role);
            }
            roleIds.add(role.getId());
        }
        var assignment = new org.openelisglobal.userrole.valueholder.UserLabUnitRoles();
        assignment.setId(Integer.valueOf(id));
        var mapping = new org.openelisglobal.userrole.valueholder.LabUnitRoleMap();
        mapping.setLabUnit(org.openelisglobal.systemuser.controller.UnifiedSystemUserController.ALL_LAB_UNITS);
        mapping.setRoles(roleIds);
        assignment.setLabUnitRoleMap(Set.of(mapping));
        fixtureEntityManager.persist(assignment);
        fixtureEntityManager.flush();
        return id;
    }

    @Transactional
    public TestSection createLabUnit() {
        String name = "Micro unit " + uniqueSuffix().substring(0, 8);
        String actor = defaultUserId();
        Localization localization = new Localization();
        localization.setDescription("Microbiology integration test lab unit");
        localization.setLocalizedValue("en", name);
        localization.setSysUserId(actor);
        localizationService.insert(localization);
        TestSection unit = new TestSection();
        unit.setTestSectionName(name);
        unit.setDescription(name);
        unit.setLocalization(localization);
        unit.setIsActive(IActionConstants.YES);
        unit.setSysUserId(actor);
        unit.setId(testSectionService.insert(unit));
        return unit;
    }

    public String createMethodId() {
        String suffix = uniqueSuffix();
        Method method = new Method();
        method.setMethodName("Micro " + suffix);
        method.setDescription("Service-created microbiology integration test method");
        method.setCode("MCR" + suffix.toUpperCase());
        method.setIsActive(IActionConstants.YES);
        method.setSysUserId(defaultUserId());
        return methodService.insert(method);
    }

    @Transactional
    public TypeOfSample createTypeOfSample() {
        String suffix = uniqueSuffix();
        String description = "Micro specimen " + suffix;
        String userId = defaultUserId();

        Localization localization = new Localization();
        localization.setDescription("Microbiology integration test specimen type");
        localization.setEnglish(description);
        localization.setSysUserId(userId);
        localizationService.insert(localization);

        TypeOfSample typeOfSample = new TypeOfSample();
        typeOfSample.setDescription(description);
        typeOfSample.setDomain("H");
        typeOfSample.setLocalAbbreviation("M" + suffix.substring(0, 9));
        typeOfSample.setActive(true);
        typeOfSample.setLocalization(localization);
        typeOfSample.setSysUserId(userId);
        typeOfSample.setId(typeOfSampleService.insert(typeOfSample));
        return typeOfSample;
    }

    public SampleItem createSampleWithSampleItem(String accessionPrefix) {
        String accessionNumber = uniqueValue(accessionPrefix, 20);
        Date today = new Date(System.currentTimeMillis());
        Sample sample = new Sample();
        sample.setAccessionNumber(accessionNumber);
        sample.setEnteredDate(today);
        sample.setReceivedTimestamp(Timestamp.from(Instant.now()));
        sample.setStatusId(ensureSampleEnteredStatus());
        sample.setSysUserId(defaultUserId());
        sampleService.insert(sample);

        SampleItem sampleItem = new SampleItem();
        sampleItem.setSample(sample);
        sampleItem.setSortOrder("1");
        sampleItem.setStatusId(ensureSampleEnteredStatus());
        sampleItem.setSysUserId(defaultUserId());
        sampleItemService.insert(sampleItem);
        return sampleItem;
    }

    public Patient createPatient(String externalIdPrefix) {
        String userId = defaultUserId();
        String suffix = uniqueSuffix();
        Person person = new Person();
        person.setFirstName("Microbiology");
        person.setLastName("Order " + suffix);
        person.setSysUserId(userId);
        personService.insert(person);

        Patient patient = new Patient();
        patient.setPerson(person);
        patient.setExternalId(uniqueValue(externalIdPrefix, 30));
        patient.setNationalId("NID" + suffix);
        patient.setSysUserId(userId);
        patientService.insert(patient);
        return patient;
    }

    public TypeOfSample getOrCreateActiveSampleType() {
        List<TypeOfSample> sampleTypes = typeOfSampleService.getAllTypeOfSamples();
        TypeOfSample existing = sampleTypes == null ? null
                : sampleTypes.stream().filter(TypeOfSample::getIsActive)
                        .sorted(Comparator.comparing(TypeOfSample::getId)).findFirst().orElse(null);
        if (existing != null) {
            return existing;
        }

        String userId = defaultUserId();
        Localization localization = new Localization();
        localization.setDescription("Microbiology integration specimen");
        localization.setEnglish("Microbiology integration specimen");
        localization.setSysUserId(userId);
        String localizationId = localizationService.insert(localization);
        if (localization.getId() == null) {
            localization.setId(localizationId);
        }

        TypeOfSample sampleType = new TypeOfSample();
        sampleType.setDescription("Microbiology integration specimen");
        sampleType.setDomain("H");
        sampleType.setLocalAbbreviation("MICROIT");
        sampleType.setActive(true);
        sampleType.setSortOrder(999);
        sampleType.setWhonetCode("");
        sampleType.setLocalization(localization);
        sampleType.setSysUserId(userId);
        String generatedId = typeOfSampleService.insert(sampleType);
        if (sampleType.getId() == null) {
            sampleType.setId(generatedId);
        }
        return sampleType;
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager fixtureEntityManager;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.role.service.RoleService fixtureRoles;

    @Transactional
    public org.openelisglobal.microbiology.valueholder.MicroCase prepareAstCase(
            org.openelisglobal.microbiology.valueholder.MicroCase value, String actor) {
        var c = fixtureEntityManager.find(org.openelisglobal.microbiology.valueholder.MicroCase.class, value.getId());
        if (c.getLabUnitId() == null)
            c.setLabUnitId(createLabUnit().getId());
        var source = sampleItemService.get(c.getSampleItemId());
        if (source.getTypeOfSample() == null) {
            source.setTypeOfSample(createTypeOfSample());
            sampleItemService.update(source);
        }
        c.setSampleId(source.getSample().getId());
        c.setSampleTypeId(source.getTypeOfSample().getId());
        var assignment = fixtureEntityManager.find(org.openelisglobal.userrole.valueholder.UserLabUnitRoles.class,
                Integer.valueOf(actor));
        boolean fresh = assignment == null;
        if (fresh) {
            assignment = new org.openelisglobal.userrole.valueholder.UserLabUnitRoles();
            assignment.setId(Integer.valueOf(actor));
        }
        var mappings = new HashSet<>(assignment.getLabUnitRoleMap() == null
                ? Set.<org.openelisglobal.userrole.valueholder.LabUnitRoleMap>of()
                : assignment.getLabUnitRoleMap());
        var unit = new org.openelisglobal.userrole.valueholder.LabUnitRoleMap();
        unit.setLabUnit(c.getLabUnitId());
        unit.setRoles(java.util.stream.Stream
                .of(org.openelisglobal.common.constants.Constants.ROLE_RESULTS,
                        org.openelisglobal.common.constants.Constants.ROLE_VALIDATION,
                        org.openelisglobal.common.constants.Constants.ROLE_REPORTS)
                .map(name -> fixtureRoles.getRoleByName(name).getId()).collect(java.util.stream.Collectors.toSet()));
        mappings.removeIf(m -> c.getLabUnitId().equals(m.getLabUnit()));
        mappings.add(unit);
        assignment.setLabUnitRoleMap(mappings);
        if (fresh)
            fixtureEntityManager.persist(assignment);
        fixtureEntityManager.flush();
        return c;
    }

    @Transactional
    public void prepareFinalCase(org.openelisglobal.microbiology.valueholder.MicroCase value, String actor) {
        var c = prepareAstCase(value, actor);
        var detail = fixtureEntityManager
                .createQuery("from MicroCaseOrderDetail d where d.caseId=:id",
                        org.openelisglobal.microbiology.valueholder.MicroCaseOrderDetail.class)
                .setParameter("id", c.getId()).getResultStream().findFirst().orElse(null);
        if (detail == null) {
            detail = new org.openelisglobal.microbiology.valueholder.MicroCaseOrderDetail();
            detail.setCaseId(c.getId());
            detail.setCreatedBy(actor);
            fixtureEntityManager.persist(detail);
        }
        detail.setPatientOrigin("OUTPATIENT");
        var program = new org.openelisglobal.program.valueholder.Program();
        program.setCode("M6_" + uniqueSuffix());
        program.setProgramName("M6 release fixture");
        ensureReportingTracks();
        program.setReportingTrackId(
                cultureDictionary.getDictionaryEntryByNameAndCategoryName("Bacterial", "Reporting track").getId());
        program.setShowOnMicroCase(true);
        program.setManuallyChanged(true);
        fixtureEntityManager.persist(program);
        c.setProgramId(program.getId());
        value.setProgramId(program.getId());
        var association = new org.openelisglobal.program.valueholder.ProgramSample();
        association.setProgram(program);
        association.setSample(sampleItemService.get(c.getSampleItemId()).getSample());
        fixtureEntityManager.persist(association);
        var event = new org.openelisglobal.microbiology.valueholder.MicroCaseActivity();
        event.setCaseId(c.getId());
        event.setActivityType("CULTURE_INOCULATED");
        event.setPerformedBy(actor);
        event.setOccurredAt(new Timestamp(System.currentTimeMillis()));
        fixtureEntityManager.persist(event);
        var row = new org.openelisglobal.microbiology.valueholder.MicroCaseInoculation();
        row.setCaseId(c.getId());
        row.setActivityId(event.getId());
        row.setSourceSampleItemId(c.getSampleItemId());
        row.setContainerIdentifier("M6-FINAL-" + uniqueSuffix());
        row.setMedia("Release fixture medium");
        row.setNotTracked(true);
        row.setAtmosphere("Aerobic");
        row.setTemperature(new BigDecimal("37"));
        row.setDuration(new BigDecimal("48"));
        row.setDurationUnit("HOURS");
        row.setOccurredAt(new Timestamp(System.currentTimeMillis() - 172800000));
        row.setPerformedBy(actor);
        row.setOutcome("GROWTH");
        row.setOutcomeBy(actor);
        row.setOutcomeAt(new Timestamp(System.currentTimeMillis()));
        fixtureEntityManager.persist(row);
        for (var link : fixtureEntityManager
                .createQuery("from MicroCaseAnalysis a where a.caseId=:id",
                        org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis.class)
                .setParameter("id", c.getId()).getResultList())
            link.setSelectedForReport(false);
        fixtureEntityManager.flush();
    }

    public ReferenceData createReferenceData(String methodId) {
        String suffix = uniqueSuffix();

        MicroAntibiotic antibiotic = new MicroAntibiotic();
        antibiotic.setDisplayName("Ampicillin " + suffix);
        antibiotic.setWhonetCode("AMP" + suffix);
        antibiotic.setAntibioticClass("Penicillins");
        configurationService.createAntibiotic(antibiotic);

        MicroAstPanel panel = new MicroAstPanel();
        panel.setName("Enterobacterales panel " + suffix);
        panel.setOrganismGroup("Enterobacterales");
        panel.setPublishedAt(new Timestamp(System.currentTimeMillis()));
        panel.setPublishedBy(defaultUserId());
        configurationService.createAstPanel(panel);

        MicroOrganism organism = new MicroOrganism();
        organism.setDisplayName("Escherichia coli " + suffix);
        organism.setWhonetCode("ECO" + suffix);
        organism.setOrganismGroup("Enterobacterales");
        organism.setDefaultAstPanelId(panel.getId());
        configurationService.createOrganism(organism);

        MicroAstPanelAntibiotic panelAntibiotic = new MicroAstPanelAntibiotic();
        panelAntibiotic.setPanelId(panel.getId());
        panelAntibiotic.setAntibioticId(antibiotic.getId());
        panelAntibiotic.setDisplayOrder(1);
        configurationService.addAntibioticToPanel(panelAntibiotic);

        MicroBreakpointStandard standard = configurationService.getOrCreateBreakpointStandard("CLSI", "2026",
                new Date(System.currentTimeMillis()));

        MicroBreakpointRule rule = breakpointRule(standard.getId(), organism.getId(), antibiotic.getId(),
                new BigDecimal("8.0000"), new BigDecimal("32.0000"));
        configurationService.createBreakpointRule(rule);

        return new ReferenceData(organism, antibiotic, panel, panelAntibiotic, standard, rule);
    }

    public MicroAntibiotic addAntibiotic(ReferenceData referenceData, String displayName) {
        MicroAntibiotic antibiotic = new MicroAntibiotic();
        antibiotic.setDisplayName(displayName + " " + uniqueSuffix());
        antibiotic.setWhonetCode("CIP" + uniqueSuffix());
        antibiotic.setAntibioticClass("Fluoroquinolones");
        configurationService.createAntibiotic(antibiotic);
        MicroAstPanelAntibiotic panelAntibiotic = new MicroAstPanelAntibiotic();
        panelAntibiotic.setPanelId(referenceData.panel().getId());
        panelAntibiotic.setAntibioticId(antibiotic.getId());
        panelAntibiotic.setDisplayOrder(2);
        configurationService.addAntibioticToPanel(panelAntibiotic);
        configurationService
                .createBreakpointRule(breakpointRule(referenceData.standard().getId(), referenceData.organism().getId(),
                        antibiotic.getId(), new BigDecimal("8.0000"), new BigDecimal("32.0000")));
        return antibiotic;
    }

    public AlternativeBreakpointData createAlternativeBreakpoint(ReferenceData referenceData) {
        String suffix = uniqueSuffix();
        MicroBreakpointStandard standard = configurationService.getOrCreateBreakpointStandard("EUCAST",
                "2026-" + suffix, new Date(System.currentTimeMillis()));
        MicroBreakpointRule rule = breakpointRule(standard.getId(), referenceData.organism().getId(),
                referenceData.antibiotic().getId(), new BigDecimal("2.0000"), new BigDecimal("8.0000"));
        configurationService.createBreakpointRule(rule);
        return new AlternativeBreakpointData(standard, rule);
    }

    public MicroOrganism createOrganism(String displayName, String organismGroup, String defaultAstPanelId) {
        MicroOrganism organism = new MicroOrganism();
        organism.setDisplayName(displayName);
        organism.setWhonetCode("ORG" + uniqueSuffix());
        organism.setOrganismGroup(organismGroup);
        organism.setDefaultAstPanelId(defaultAstPanelId);
        return configurationService.createOrganism(organism);
    }

    public org.openelisglobal.test.valueholder.Test createCatalogTest() {
        return createCatalogTest((Method) null);
    }

    public Test createCatalogCultureTest(String methodId) {
        Method method = methodService.findById(methodId);
        if (method == null) {
            throw new IllegalArgumentException("Method not found: " + methodId);
        }
        Test test = createCatalogTest(method);

        TestMethod link = new TestMethod();
        link.setTestId(test.getId());
        link.setMethodId(methodId);
        link.setIsDefaultMethod(true);
        link.setEffectiveDate(new Date(System.currentTimeMillis()));
        link.setIsActive(IActionConstants.YES);
        link.setSysUserId(defaultUserId());
        testMethodService.linkMethod(link);
        return test;
    }

    public Analysis createAnalysis(SampleItem sampleItem, Test test) {
        Analysis analysis = new Analysis();
        analysis.setSampleItem(sampleItem);
        analysis.setTest(test);
        analysis.setMethod(test.getMethod());
        analysis.setAnalysisType("MANUAL");
        analysis.setIsReportable(IActionConstants.YES);
        analysis.setRevision("0");
        analysis.setStartedDate(Timestamp.from(Instant.now()));
        analysis.setStatusId(ensureAnalysisNotStartedStatus());
        analysis.setFhirUuid(UUID.randomUUID());
        analysis.setSysUserId(defaultUserId());
        analysisService.insert(analysis);
        return analysis;
    }

    private Test createCatalogTest(Method method) {
        String suffix = uniqueSuffix();
        Test test = new Test();
        test.setName("MicroCatalogIT " + suffix);
        test.setDescription("MicroCatalogIT " + suffix);
        test.setIsActive(IActionConstants.YES);
        test.setGuid(UUID.randomUUID().toString());
        test.setDomain("CLINICAL");
        test.setAntimicrobialResistance(true);
        test.setOrderable(true);
        if (method != null) {
            test.setMethod(method);
        }
        test.setSysUserId(defaultUserId());
        testService.insert(test);
        return test;
    }

    private MicroBreakpointRule breakpointRule(String standardId, String organismId, String antibioticId,
            BigDecimal susceptibleValue, BigDecimal resistantValue) {
        MicroBreakpointRule rule = new MicroBreakpointRule();
        rule.setStandardId(standardId);
        rule.setOrganismId(organismId);
        rule.setOrganismGroup("Enterobacterales");
        rule.setAntibioticId(antibioticId);
        rule.setMethod("MIC");
        rule.setBreakpointType("MIC");
        rule.setSusceptibleValue(susceptibleValue);
        rule.setResistantValue(resistantValue);
        return rule;
    }

    private String uniqueValue(String prefix, int maxLength) {
        String value = prefix + uniqueSuffix();
        return value.substring(0, Math.min(value.length(), maxLength));
    }

    private String uniqueSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    public String ensureSampleEnteredStatus() {
        String statusId = statusService.getStatusID(SampleStatus.Entered);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample existing = statusOfSampleService.getAllStatusOfSamples().stream()
                .filter(status -> "SAMPLE".equals(status.getStatusType()))
                .filter(status -> "SampleEntered".equals(status.getStatusOfSampleName())).findFirst().orElse(null);
        if (existing != null) {
            statusService.refreshCache();
            return existing.getId();
        }

        StatusOfSample entered = new StatusOfSample();
        entered.setStatusOfSampleName("SampleEntered");
        entered.setDescription("The sample has been entered into the system");
        entered.setCode(nextAvailableStatusCode("SAMPLE"));
        entered.setStatusType("SAMPLE");
        entered.setNameKey("status.sample.entered");
        entered.setIsActive(IActionConstants.YES);
        entered.setSysUserId(defaultUserId());
        String generatedId = statusOfSampleService.insert(entered);
        statusService.refreshCache();

        statusId = statusService.getStatusID(SampleStatus.Entered);
        if (!"-1".equals(statusId)) {
            return statusId;
        }
        if (generatedId != null && !generatedId.isBlank()) {
            return generatedId;
        }
        throw new IllegalStateException("Unable to provision SampleStatus.Entered for microbiology tests");
    }

    /**
     * The status a cancelled order's sample takes (OGC-1266). Fixtures that
     * truncate and re-seed the status table leave the status cache pointing at ids
     * that no longer exist, so the cache is refreshed against the row.
     */
    public String ensureSampleCanceledStatus() {
        String statusId = statusService.getStatusID(SampleStatus.Canceled);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample existing = statusOfSampleService.getAllStatusOfSamples().stream()
                .filter(status -> "SAMPLE".equals(status.getStatusType()))
                .filter(status -> "SampleCanceled".equals(status.getStatusOfSampleName())).findFirst().orElse(null);
        if (existing == null) {
            StatusOfSample canceled = new StatusOfSample();
            canceled.setStatusOfSampleName("SampleCanceled");
            canceled.setDescription("The sample has been canceled by the user");
            canceled.setCode(nextAvailableStatusCode("SAMPLE"));
            canceled.setStatusType("SAMPLE");
            canceled.setNameKey("status.sample.canceled");
            canceled.setIsActive(IActionConstants.YES);
            canceled.setSysUserId(defaultUserId());
            statusOfSampleService.insert(canceled);
        }
        statusService.refreshCache();
        statusId = statusService.getStatusID(SampleStatus.Canceled);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision SampleStatus.Canceled");
        }
        return statusId;
    }

    public void ensureRequiredWorkflowStatuses() {
        ensureSampleEnteredStatus();
        ensureOrderEnteredStatus();
        ensureAnalysisNotStartedStatus();
        ensureAnalysisFinalizedStatus();
        ensureAnalysisCanceledStatus();
    }

    public String ensureOrderEnteredStatus() {
        String statusId = statusService
                .getStatusID(org.openelisglobal.common.services.StatusService.OrderStatus.Entered);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample existing = statusOfSampleService.getAllStatusOfSamples().stream()
                .filter(status -> "ORDER".equals(status.getStatusType()))
                .filter(status -> "Test Entered".equals(status.getStatusOfSampleName())).findFirst().orElse(null);
        if (existing == null) {
            StatusOfSample entered = new StatusOfSample();
            entered.setStatusOfSampleName("Test Entered");
            entered.setDescription("No tests have been run for this order");
            entered.setCode(nextAvailableStatusCode("ORDER"));
            entered.setStatusType("ORDER");
            entered.setNameKey("status.sample.notStarted");
            entered.setIsActive(IActionConstants.YES);
            entered.setSysUserId(defaultUserId());
            statusOfSampleService.insert(entered);
        }
        statusService.refreshCache();

        statusId = statusService.getStatusID(org.openelisglobal.common.services.StatusService.OrderStatus.Entered);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision OrderStatus.Entered for microbiology tests");
        }
        return statusId;
    }

    public String ensureAnalysisNotStartedStatus() {
        String statusId = statusService.getStatusID(AnalysisStatus.NotStarted);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample notStarted = new StatusOfSample();
        notStarted.setStatusOfSampleName("Not Tested");
        notStarted.setDescription("This test has not yet been done");
        notStarted.setCode(nextAvailableStatusCode("ANALYSIS"));
        notStarted.setStatusType("ANALYSIS");
        notStarted.setNameKey("status.test.notStarted");
        notStarted.setIsActive(IActionConstants.YES);
        statusOfSampleService.insert(notStarted);
        statusService.refreshCache();

        statusId = statusService.getStatusID(AnalysisStatus.NotStarted);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision AnalysisStatus.NotStarted for microbiology tests");
        }
        return statusId;
    }

    public String ensureAnalysisFinalizedStatus() {
        String statusId = statusService.getStatusID(AnalysisStatus.Finalized);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample finalized = new StatusOfSample();
        finalized.setStatusOfSampleName("Finalized");
        finalized.setDescription("The results of the analysis are final");
        finalized.setCode(nextAvailableStatusCode("ANALYSIS"));
        finalized.setStatusType("ANALYSIS");
        finalized.setNameKey("status.test.valid");
        finalized.setIsActive(IActionConstants.YES);
        statusOfSampleService.insert(finalized);
        statusService.refreshCache();

        statusId = statusService.getStatusID(AnalysisStatus.Finalized);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision AnalysisStatus.Finalized for microbiology tests");
        }
        return statusId;
    }

    public String ensureAnalysisCanceledStatus() {
        String statusId = statusService.getStatusID(AnalysisStatus.Canceled);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample canceled = new StatusOfSample();
        canceled.setStatusOfSampleName("Test Canceled");
        canceled.setDescription("Test was requested but then canceled");
        canceled.setCode(nextAvailableStatusCode("ANALYSIS"));
        canceled.setStatusType("ANALYSIS");
        canceled.setNameKey("status.test.canceled");
        canceled.setIsActive(IActionConstants.YES);
        statusOfSampleService.insert(canceled);
        statusService.refreshCache();

        statusId = statusService.getStatusID(AnalysisStatus.Canceled);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision AnalysisStatus.Canceled for microbiology tests");
        }
        return statusId;
    }

    public String ensureExternalOrderEnteredStatus() {
        String statusId = statusService
                .getStatusID(org.openelisglobal.common.services.StatusService.ExternalOrderStatus.Entered);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample existing = statusOfSampleService.getAllStatusOfSamples().stream()
                .filter(status -> "EXTERNAL_ORDER".equals(status.getStatusType()))
                .filter(status -> "Entered".equals(status.getStatusOfSampleName())).findFirst().orElse(null);
        if (existing == null) {
            StatusOfSample entered = new StatusOfSample();
            entered.setStatusOfSampleName("Entered");
            entered.setDescription("External order entered");
            entered.setCode(nextAvailableStatusCode("EXTERNAL_ORDER"));
            entered.setStatusType("EXTERNAL_ORDER");
            entered.setIsActive(IActionConstants.YES);
            entered.setSysUserId(defaultUserId());
            statusOfSampleService.insert(entered);
        }
        statusService.refreshCache();

        statusId = statusService
                .getStatusID(org.openelisglobal.common.services.StatusService.ExternalOrderStatus.Entered);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision ExternalOrderStatus.Entered");
        }
        return statusId;
    }

    public String ensureExternalOrderRealizedStatus() {
        String statusId = statusService
                .getStatusID(org.openelisglobal.common.services.StatusService.ExternalOrderStatus.Realized);
        if (!"-1".equals(statusId) && statusOfSampleService.getMatch("id", statusId).isPresent()) {
            return statusId;
        }

        StatusOfSample existing = statusOfSampleService.getAllStatusOfSamples().stream()
                .filter(status -> "EXTERNAL_ORDER".equals(status.getStatusType()))
                .filter(status -> "Realized".equals(status.getStatusOfSampleName())).findFirst().orElse(null);
        if (existing == null) {
            StatusOfSample realized = new StatusOfSample();
            realized.setStatusOfSampleName("Realized");
            realized.setDescription("External order realized");
            realized.setCode(nextAvailableStatusCode("EXTERNAL_ORDER"));
            realized.setStatusType("EXTERNAL_ORDER");
            realized.setIsActive(IActionConstants.YES);
            realized.setSysUserId(defaultUserId());
            statusOfSampleService.insert(realized);
        }
        statusService.refreshCache();

        statusId = statusService
                .getStatusID(org.openelisglobal.common.services.StatusService.ExternalOrderStatus.Realized);
        if ("-1".equals(statusId)) {
            throw new IllegalStateException("Unable to provision ExternalOrderStatus.Realized");
        }
        return statusId;
    }

    private String nextAvailableStatusCode(String statusType) {
        Set<String> usedCodes = new HashSet<>();
        for (StatusOfSample status : statusOfSampleService.getAllStatusOfSamples()) {
            if (statusType.equalsIgnoreCase(status.getStatusType()) && status.getCode() != null) {
                usedCodes.add(status.getCode());
            }
        }
        for (int code = 900; code <= 999; code++) {
            String candidate = Integer.toString(code);
            if (!usedCodes.contains(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No test-only " + statusType + " status code is available");
    }

    private <T> T first(List<T> values, String message) {
        if (values == null || values.isEmpty()) {
            throw new IllegalStateException(message);
        }
        return values.get(0);
    }

    public record ReferenceData(MicroOrganism organism, MicroAntibiotic antibiotic, MicroAstPanel panel,
            MicroAstPanelAntibiotic panelAntibiotic, MicroBreakpointStandard standard, MicroBreakpointRule rule) {
    }

    public record AlternativeBreakpointData(MicroBreakpointStandard standard, MicroBreakpointRule rule) {
    }
}
