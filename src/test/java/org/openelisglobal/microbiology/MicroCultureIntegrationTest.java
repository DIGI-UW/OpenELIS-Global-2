package org.openelisglobal.microbiology;

import static org.junit.Assert.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.hibernate.Hibernate;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.inventory.service.*;
import org.openelisglobal.inventory.valueholder.*;
import org.openelisglobal.inventory.valueholder.InventoryEnums.*;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.microbiology.service.*;
import org.openelisglobal.microbiology.valueholder.*;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

/**
 * Real migrations, ORM, service authorization, and history; browser layout is
 * covered separately.
 */
@org.springframework.transaction.annotation.Transactional
public class MicroCultureIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private MicroCultureService service;
    @Autowired
    private MicroPatientReportService reports;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private MicroCaseTimelineService timeline;
    @Autowired
    private MicroCaseInoculationDAO cultures;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private MicroCaseSearchDAO benchSearch;
    @Autowired
    private MicroCaseSampleDAO caseSamples;
    @Autowired
    private MicroBenchService benchWorkspace;
    @Autowired
    private MicroBenchPrintService benchPrint;
    @Autowired
    private MicroCaseOrderDetailDAO orderDetails;
    @Autowired
    private MicroPatientOriginDAO patientOrigins;
    @Autowired
    private org.openelisglobal.workplan.dao.WorkplanPrintRecordDAO printRecords;
    @Autowired
    private MicroCaseAnalysisDAO caseAnalyses;
    @Autowired
    private MicroCaseMembershipService membership;
    @Autowired
    private MicroCaseResultService results;
    @Autowired
    private org.openelisglobal.typeofsample.service.TypeOfSampleTestService sampleTests;
    @Autowired
    private org.openelisglobal.sampleitem.service.SampleItemService sampleItems;
    @Autowired
    private org.openelisglobal.test.service.TestSectionService units;
    @Autowired
    private InventoryItemService items;
    @Autowired
    private InventoryLotService lots;
    @Autowired
    private DictionaryService dictionaries;
    @Autowired
    private org.openelisglobal.dictionarycategory.service.DictionaryCategoryService categories;
    @Autowired
    private SystemUserService users;
    @Autowired
    private RoleService roles;
    @Autowired
    private org.openelisglobal.vector.service.VectorSamplingSiteService sites;
    @Autowired
    private MicroWorklistContextDAO worklistContext;
    @Autowired
    private MicroCaseWorkspaceService workspace;
    @PersistenceContext
    private EntityManager em;
    private MicroCase microCase;
    private SampleItem specimen;
    private InventoryItem medium;
    private InventoryLot lot;
    private String actor, outsider;
    private Timestamp received;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/system-user.xml");
        executeDataSetWithStateManagement("testdata/role.xml");
        ensureVocabulary("Culture atmosphere", "Aerobic");
        ensureVocabulary("Culture reading", "Growth observed");
        ensureVocabulary("Culture quantity", "Scant");
        ensureVocabulary("Extend incubation reason", "Awaiting growth");
        ensureVocabulary("Extend incubation reason", "Other");
        var unit = fixtures.createLabUnit();
        actor = writer(unit.getId());
        outsider = writer(fixtures.createLabUnit().getId());
        specimen = fixtures.createSampleWithSampleItem("M4");
        specimen.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        received = Timestamp.from(Instant.now().minusSeconds(172800).truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        specimen.setReceivedDate(received);
        specimen.getSample().setReceivedTimestamp(received);
        em.merge(specimen.getSample());
        em.merge(specimen);
        microCase = new MicroCase();
        microCase.setSampleId(specimen.getSample().getId());
        microCase.setSampleItemId(specimen.getId());
        microCase.setSampleTypeId(specimen.getTypeOfSample().getId());
        microCase.setLabUnitId(unit.getId());
        microCase.setCreatedBy(actor);
        cases.insert(microCase);
        membership.addSample(microCase.getId(), specimen.getId(), actor);
        medium = new InventoryItem();
        medium.setCode("M4" + UUID.randomUUID());
        medium.setName("M4 medium");
        medium.setUnits("plates");
        medium.setFhirUuid(UUID.randomUUID());
        medium.setMicrobiologyMedium(true);
        medium.setTrackLots("Y");
        medium.setSysUserId(actor);
        items.insert(medium);
        lot = new InventoryLot();
        lot.setFhirUuid(UUID.randomUUID());
        lot.setInventoryItem(medium);
        lot.setLotNumber("M4" + UUID.randomUUID());
        lot.setInitialQuantity(100.0);
        lot.setCurrentQuantity(100.0);
        lot.setStatus(LotStatus.ACTIVE);
        lot.setQcStatus(QCStatus.PASSED);
        lot.setExpirationDate(Timestamp.from(Instant.now().plusSeconds(864000)));
        lot.setSysUserId(actor);
        lots.insert(lot);
        em.flush();
    }

    private String writer(String unit) {
        var u = new SystemUser();
        u.setLoginName("M4" + UUID.randomUUID().toString().substring(0, 12));
        u.setFirstName("Culture" + UUID.randomUUID().toString().substring(0, 8));
        u.setLastName("Writer");
        u.setIsActive("Y");
        u.setIsEmployee("Y");
        u.setSysUserId("1");
        String id = users.insert(u);
        var assignment = new org.openelisglobal.userrole.valueholder.UserLabUnitRoles();
        assignment.setId(Integer.valueOf(id));
        var map = new org.openelisglobal.userrole.valueholder.LabUnitRoleMap();
        map.setLabUnit(unit);
        map.setRoles(Set.of(roles.getRoleByName(Constants.ROLE_RESULTS).getId()));
        assignment.setLabUnitRoleMap(Set.of(map));
        em.persist(assignment);
        return id;
    }

    private void assertSingleClockAudit(String type) {
        var events = activities.getByCaseId(microCase.getId()).stream()
                .filter(event -> type.equals(event.getActivityType())).toList();
        assertEquals(1, events.size());
        assertEquals(actor, events.getFirst().getPerformedBy());
        assertTrue(events.getFirst().getStructuredData().contains("\"old\""));
        assertTrue(events.getFirst().getStructuredData().contains("\"new\""));
    }

    @Test
    public void provisionsVocabularyWhenTheCategoryIsAbsent() {
        String name = "M4 missing " + UUID.randomUUID().toString().substring(0, 8);
        ensureVocabulary(name, "New reading");
        assertNotNull(categories.getDictionaryCategoryByName(name));
        assertNotNull(dictionaries.getDictionaryEntryByNameAndCategoryName("New reading", name));
    }

    private void ensureVocabulary(String name, String entry) {
        var category = categories.getDictionaryCategoryByName(name);
        if (category == null) {
            category = new org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory();
            category.setCategoryName(name);
            category.setDescription(name);
            category.setLocalAbbreviation("M4" + UUID.randomUUID().toString().substring(0, 8));
            category.setSysUserId("1");
            categories.insert(category);
        }
        if (dictionaries.getDictionaryEntryByNameAndCategoryName(entry, name) == null) {
            var value = new org.openelisglobal.dictionary.valueholder.Dictionary();
            value.setDictionaryCategory(category);
            value.setDictEntry(entry);
            value.setIsActive("Y");
            value.setSortOrder(dictionaries.getDictionaryEntriesByCategoryId(category.getId()).size() + 1);
            value.setSysUserId("1");
            dictionaries.insert(value);
        }
    }

    private String code(String category, int index) {
        return dictionaries.getActiveSortedEntriesByCategoryName(category).get(index).getId();
    }

    private MicroCultureRequestForm request() {
        var r = new MicroCultureRequestForm();
        r.sourceSampleItemId = specimen.getId();
        r.containerIdentifier = "PLATE-" + UUID.randomUUID().toString().substring(0, 8);
        r.mediumItemId = medium.getId();
        r.lotId = lot.getId();
        r.atmosphereId = code("Culture atmosphere", 0);
        r.duration = new BigDecimal("48");
        r.durationUnit = "HOURS";
        r.temperature = new BigDecimal("35");
        r.checkIntervalHours = new BigDecimal("8");
        r.loopVolume = BigDecimal.ONE;
        r.inoculatedAt = Timestamp
                .from(Instant.now().minusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        return r;
    }

    @Test
    public void benchSheetPrintsSiteFormattedTimesAndNoInternalValues() throws Exception {
        String origin = patientOrigins.getByCodes(List.of("INPATIENT")).stream().findFirst().orElseGet(() -> {
            var inpatient = new MicroPatientOrigin();
            inpatient.setCode("INPATIENT");
            inpatient.setDisplayName("Admitted patient");
            inpatient.setWhonetCode("in");
            patientOrigins.insert(inpatient);
            return inpatient;
        }).getDisplayName();
        var detail = new MicroCaseOrderDetail();
        detail.setCaseId(microCase.getId());
        detail.setPatientOrigin("INPATIENT");
        orderDetails.insert(detail);
        var untracked = new InventoryItem();
        untracked.setCode("M4" + UUID.randomUUID());
        untracked.setName("M4 untracked medium");
        untracked.setUnits("plates");
        untracked.setFhirUuid(UUID.randomUUID());
        untracked.setMicrobiologyMedium(true);
        untracked.setTrackLots("N");
        untracked.setSysUserId(actor);
        items.insert(untracked);
        var plain = request();
        plain.checkIntervalHours = null;
        plain.mediumItemId = untracked.getId();
        plain.lotId = null;
        plain.notTracked = true;
        var unchecked = service.inoculate(microCase.getId(), plain, actor).get(0);
        var checked = service.inoculate(microCase.getId(), request(), actor).stream()
                .filter(row -> !row.id.equals(unchecked.id)).findFirst().orElseThrow();
        var request = new MicroBenchPrintForm();
        request.labUnitId = microCase.getLabUnitId();
        request.caseIds = List.of(microCase.getId());
        request.cultureIds = List.of(unchecked.id, checked.id);

        var sheet = benchPrint.print(request, actor);

        String text;
        try (var reader = new org.openpdf.text.pdf.PdfReader(benchPrint.open(sheet.id(), actor))) {
            text = new org.openpdf.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1);
        }
        assertFalse(text, text.contains("null"));
        assertFalse(text, text.replaceAll("\\s", "").contains(microCase.getId()));
        assertFalse(text, text.replaceAll("\\s", "").contains(sheet.id()));
        assertFalse(text, java.util.regex.Pattern.compile("\\d{2}:\\d{2}:\\d{2}\\.\\d").matcher(text).find());
        assertTrue(text, text.contains(
                org.openelisglobal.common.util.DateUtil.convertTimestampToStringDateAndTime(sheet.printedAt())));
        assertTrue(text, text.contains(
                org.openelisglobal.common.util.DateUtil.convertTimestampToStringDateAndTime(unchecked.inoculatedAt)));
        assertTrue(text, text.contains("8 hours"));
        assertFalse(text, text.contains("INPATIENT"));
        assertTrue(text, text.contains(origin));
        assertFalse(text, text.contains("M4 untracked medium /"));
    }

    @Test
    public void benchSheetPrintsTheChosenCultureWithItsAliquotSpecimenAndOnlyItsTests() throws Exception {
        var aliquotType = fixtures.createTypeOfSample();
        var aliquot = additionalSource(specimen, 2);
        aliquot.setTypeOfSample(aliquotType);
        sampleItems.update(aliquot);
        pendingCulture(specimen);
        pendingCulture(aliquot);
        String aliquotTest = caseAnalyses.getAnalyses(microCase.getId()).stream()
                .filter(a -> aliquot.getId().equals(a.getSampleItem().getId())).findFirst().orElseThrow().getTest()
                .getId();
        create();
        var request = new MicroBenchPrintForm();
        request.labUnitId = microCase.getLabUnitId();
        request.caseIds = List.of(microCase.getId());
        request.awaitingInoculation = true;

        var pending = printedRows(benchPrint.print(request, actor));
        assertEquals(1, pending.size());
        assertTrue(pending.get(0).get("cultureId").isNull());
        assertEquals(aliquot.getId(), pending.get(0).get("sampleItemId").asText());

        var next = request();
        next.sourceSampleItemId = aliquot.getId();
        var second = service.inoculate(microCase.getId(), next, actor).stream()
                .filter(row -> row.containerIdentifier.equals(next.containerIdentifier)).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> benchPrint.print(request, actor));
        request.awaitingInoculation = false;
        request.cultureIds = List.of(second.id);

        var printed = printedRows(benchPrint.print(request, actor));
        assertEquals(1, printed.size());
        assertEquals(second.id, printed.get(0).get("cultureId").asText());
        assertEquals(aliquot.getId(), printed.get(0).get("sampleItemId").asText());
        assertEquals(aliquotType.getDescription(), printed.get(0).get("specimenType").asText());
        assertEquals(1, printed.get(0).get("cultureTests").size());
        assertEquals(aliquotTest, printed.get(0).get("cultureTests").get(0).get("id").asText());
    }

    private com.fasterxml.jackson.databind.JsonNode printedRows(MicroBenchPrintForm.SavedSheet sheet) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(printRecords.get(sheet.id()).orElseThrow().getSnapshot()).get("rows");
    }

    @Test
    public void openingABenchSheetReplaysItsBytesAfterTheCaseChanges() {
        create();
        var request = new MicroBenchPrintForm();
        request.labUnitId = microCase.getLabUnitId();
        request.caseIds = List.of(microCase.getId());
        var sheet = benchPrint.print(request, actor);
        byte[] original = benchPrint.open(sheet.id(), actor);
        assertEquals("%PDF", new String(original, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));

        var sample = specimen.getSample();
        sample.setAccessionNumber("CHANGED" + UUID.randomUUID().toString().substring(0, 8));
        em.merge(sample);
        em.flush();

        assertArrayEquals(original, benchPrint.open(sheet.id(), actor));
        assertThrows(AccessDeniedException.class, () -> benchPrint.open(sheet.id(), outsider));
    }

    private MicroCultureForm create() {
        return service.inoculate(microCase.getId(), request(), actor).get(0);
    }

    private SampleItem additionalSource(SampleItem parent, int order) {
        var source = new SampleItem();
        source.setSample(specimen.getSample());
        source.setParentSampleItem(parent);
        source.setTypeOfSample(specimen.getTypeOfSample());
        source.setReceivedDate(received);
        source.setSortOrder(Integer.toString(order));
        source.setStatusId(specimen.getStatusId());
        source.setSysUserId(actor);
        sampleItems.insert(source);
        return source;
    }

    private void pendingCulture(SampleItem source) {
        pendingCulture(source, fixtures.createCatalogTest());
    }

    private String environmental() {
        var site = new org.openelisglobal.vector.valueholder.VectorSamplingSite();
        site.setCode("M4-" + UUID.randomUUID().toString().substring(0, 8));
        site.setName("M4 Riverside Intake");
        site.setActive(true);
        site.setSysUserId("1");
        sites.insert(site);
        specimen.getSample().setDomain("E");
        em.merge(specimen.getSample());
        var unit = units.get(microCase.getLabUnitId());
        unit.setDomain("ENVIRONMENTAL");
        units.update(unit);
        microCase.setSiteId(site.getId().toString());
        cases.update(microCase);
        em.flush();
        return site.getName() + " \u00b7 " + site.getCode();
    }

    private void pendingCulture(SampleItem source, org.openelisglobal.test.valueholder.Test test) {
        link(fixtures.createAnalysis(source, test));
    }

    private void link(org.openelisglobal.analysis.valueholder.Analysis analysis) {
        var link = new MicroCaseAnalysis();
        link.setCaseId(microCase.getId());
        link.setAnalysisId(analysis.getId());
        link.setCaseRole(MicroCaseRole.CULTURE);
        link.setSysUserId(actor);
        caseAnalyses.insert(link);
    }

    @Test
    public void awaitingInoculationKeepsTheRemainingSpecimenAndSelectsIt() {
        var second = additionalSource(null, 2);
        membership.addSample(microCase.getId(), second.getId(), actor);
        pendingCulture(specimen);
        pendingCulture(second);
        var query = new MicroBenchQueryForm();
        query.cultureFilter = "AWAITING_INOCULATION";
        query.labUnitIds = List.of(microCase.getLabUnitId());
        assertEquals(1, benchWorkspace.search(query, actor).total);
        create();
        var remaining = benchWorkspace.search(query, actor);
        assertEquals(1, remaining.total);
        assertEquals(second.getId(), remaining.rows.getFirst().sampleItemId);
        var next = request();
        next.sourceSampleItemId = second.getId();
        service.inoculate(microCase.getId(), next, actor);
        assertEquals(0, benchWorkspace.search(query, actor).total);
    }

    @Test
    public void anAwaitingSpecimenRowShowsOnlyTheTimesOfItsOwnCultures() {
        var second = additionalSource(null, 2);
        membership.addSample(microCase.getId(), second.getId(), actor);
        pendingCulture(specimen);
        pendingCulture(second);
        create();
        var query = new MicroBenchQueryForm();
        query.labUnitIds = List.of(microCase.getLabUnitId());
        assertNotNull(benchWorkspace.search(query, actor).rows.getFirst().dueAt);
        query.cultureFilter = "AWAITING_INOCULATION";

        var row = benchWorkspace.search(query, actor).rows.getFirst();

        assertEquals(second.getId(), row.sampleItemId);
        assertNull(row.dueAt);
    }

    @Test
    public void anAwaitingSpecimenDoesNotNeedAttentionForAnotherSpecimensCulture() {
        var program = new org.openelisglobal.program.valueholder.Program();
        program.setCode("BENCH_" + UUID.randomUUID().toString().substring(0, 8));
        program.setProgramName("Bench shown fixture");
        program.setManuallyChanged(true);
        program.setShowOnMicroCase(true);
        em.persist(program);
        microCase.setProgramId(program.getId());
        cases.update(microCase);
        var second = additionalSource(null, 2);
        membership.addSample(microCase.getId(), second.getId(), actor);
        pendingCulture(specimen);
        pendingCulture(second);
        var row = create();
        var query = new MicroBenchQueryForm();
        query.needsAttention = true;
        var units = Set.of(microCase.getLabUnitId());
        var now = new Timestamp(System.currentTimeMillis());
        var overdue = Timestamp.from(Instant.now().plusSeconds(30L * 24 * 3600));
        assertEquals(1, benchSearch.benchCount(query, units, List.of(), List.of(), overdue));
        query.cultureFilter = "AWAITING_INOCULATION";

        assertEquals(0, benchSearch.benchCount(query, units, List.of(), List.of(), overdue));
        var signal = new MicroCultureRequestForm();
        signal.signal = "Instrument negative after cycle";
        service.act(microCase.getId(), row.id, "negative-proposal", signal, actor);
        em.flush();
        assertEquals(0, benchSearch.benchCount(query, units, List.of(), List.of(), now));
    }

    @Test
    public void benchDefaultsToTheFirstSpecimenWhenALaterSpecimenWasOrderedFirst() {
        var second = additionalSource(null, 2);
        var tenth = additionalSource(null, 10);
        membership.addSample(microCase.getId(), second.getId(), actor);
        membership.addSample(microCase.getId(), tenth.getId(), actor);
        pendingCulture(tenth);
        pendingCulture(second);
        pendingCulture(specimen);
        var query = new MicroBenchQueryForm();
        query.labUnitIds = List.of(microCase.getLabUnitId());

        var rows = benchWorkspace.search(query, actor).rows;

        assertEquals(1, rows.size());
        assertEquals(specimen.getId(), rows.getFirst().sampleItemId);
        assertEquals(List.of(specimen.getId(), second.getId(), tenth.getId()),
                caseAnalyses.getAnalyses(microCase.getId()).stream().map(a -> a.getSampleItem().getId()).toList());
    }

    @Test
    public void benchNamesTheSpecimenToInoculateOnlyWhenTheCaseHasMoreThanOne() {
        pendingCulture(specimen);
        var query = new MicroBenchQueryForm();
        query.labUnitIds = List.of(microCase.getLabUnitId());
        query.cultureFilter = "AWAITING_INOCULATION";
        assertNull(benchWorkspace.search(query, actor).rows.getFirst().specimenLabel);

        var second = additionalSource(null, 2);
        second.setExternalId("M4-URINE-2");
        em.merge(second);
        membership.addSample(microCase.getId(), second.getId(), actor);
        specimen.setExternalId("M4-URINE-1");
        em.merge(specimen);
        em.flush();

        assertEquals("M4-URINE-1", benchWorkspace.search(query, actor).rows.getFirst().specimenLabel);
        query.cultureFilter = null;
        assertNull(benchWorkspace.search(query, actor).rows.getFirst().specimenLabel);
    }

    @Test
    public void benchSheetNamesTheSpecimenWhenTheCaseHasMoreThanOne() throws Exception {
        pendingCulture(specimen);
        var second = additionalSource(null, 2);
        second.setExternalId("M4-URINE-2");
        em.merge(second);
        membership.addSample(microCase.getId(), second.getId(), actor);
        specimen.setExternalId("M4-URINE-1");
        em.merge(specimen);
        em.flush();
        var request = new MicroBenchPrintForm();
        request.labUnitId = microCase.getLabUnitId();
        request.caseIds = List.of(microCase.getId());
        request.awaitingInoculation = true;

        var sheet = benchPrint.print(request, actor);

        assertEquals("M4-URINE-1", printedRows(sheet).get(0).get("specimenLabel").asText());
        String text;
        try (var reader = new org.openpdf.text.pdf.PdfReader(benchPrint.open(sheet.id(), actor))) {
            text = new org.openpdf.text.pdf.parser.PdfTextExtractor(reader).getTextFromPage(1);
        }
        assertTrue(text, text.contains("M4-URINE-1"));
    }

    @Test
    public void theBenchAndTheWorklistNameTheSiteOfAnEnvironmentalCase() throws Exception {
        pendingCulture(specimen);
        String site = environmental();
        var request = new MicroBenchPrintForm();
        request.labUnitId = microCase.getLabUnitId();
        request.caseIds = List.of(microCase.getId());
        request.awaitingInoculation = true;

        var sheet = benchPrint.print(request, actor);

        assertEquals(site, printedRows(sheet).get(0).get("patientName").asText());
        assertEquals(site, worklistContext.getSpecimenContexts(List.of(specimen.getId())).get(0).patientDisplay());
    }

    @Test
    public void eachSpecimenOfTheCaseListsTheCultureTestsOrderedOnIt() {
        var cultureTest = fixtures.createCatalogTest();
        pendingCulture(specimen, cultureTest);
        var second = additionalSource(null, 2);
        membership.addSample(microCase.getId(), second.getId(), actor);
        em.flush();

        var samples = new com.fasterxml.jackson.databind.ObjectMapper()
                .valueToTree(workspace.get(microCase.getId(), actor).samples);
        var ordered = new java.util.HashMap<String, String>();
        samples.forEach(s -> ordered.put(s.get("sampleItemId").asText(), String.valueOf(s.get("cultureOrderTestIds"))));

        assertEquals("[\"" + cultureTest.getId() + "\"]", ordered.get(specimen.getId()));
        assertEquals("[]", ordered.get(second.getId()));
    }

    @Test
    public void caseAnalysesOfOneSpecimenFollowTestOrderThenStartTime() {
        var lastTest = fixtures.createCatalogTest();
        lastTest.setSortOrder("10");
        var firstTest = fixtures.createCatalogTest();
        firstTest.setSortOrder("2");
        em.merge(lastTest);
        em.merge(firstTest);
        var last = fixtures.createAnalysis(specimen, lastTest);
        var later = fixtures.createAnalysis(specimen, firstTest);
        var earlier = fixtures.createAnalysis(specimen, firstTest);
        later.setStartedDate(received);
        earlier.setStartedDate(new Timestamp(received.getTime() - 60000));
        for (var analysis : List.of(last, later, earlier)) {
            em.merge(analysis);
            link(analysis);
        }
        em.flush();

        assertEquals(List.of(earlier.getId(), later.getId(), last.getId()),
                caseAnalyses.getAnalyses(microCase.getId()).stream().map(a -> a.getId()).toList());
    }

    @Test
    public void caseSpecimensFollowTheirSpecimenNumberWhateverOrderTheyJoinedIn() {
        var third = additionalSource(null, 3);
        var second = additionalSource(null, 2);
        membership.addSample(microCase.getId(), third.getId(), actor);
        membership.addSample(microCase.getId(), second.getId(), actor);
        var members = caseSamples.getByCaseId(microCase.getId());
        var thirdJoined = members.stream().filter(m -> m.getSampleItemId().equals(third.getId())).findFirst()
                .orElseThrow().getJoinedAt();
        var secondMember = members.stream().filter(m -> m.getSampleItemId().equals(second.getId())).findFirst()
                .orElseThrow();
        secondMember.setJoinedAt(new Timestamp(thirdJoined.getTime() + 1000));
        em.merge(secondMember);
        em.flush();

        assertEquals(List.of(specimen.getId(), second.getId(), third.getId()),
                benchSearch.getSamples(microCase.getId()).stream().map(SampleItem::getId).toList());
    }

    @Test
    public void completedReferralOnGrandchildSourceIsIncludedBeforeAttentionPagination() {
        var aliquot = additionalSource(specimen, 2);
        var descendant = additionalSource(aliquot, 3);
        var analysis = fixtures.createAnalysis(descendant, fixtures.createCatalogTest());
        var referralType = new org.openelisglobal.referral.valueholder.ReferralType();
        referralType.setName("Bench-" + UUID.randomUUID().toString().substring(0, 8));
        em.persist(referralType);
        var referral = new org.openelisglobal.referral.valueholder.Referral();
        referral.setReferralTypeId(referralType.getId());
        referral.setAnalysis(analysis);
        referral.setStatus(org.openelisglobal.referral.valueholder.ReferralStatus.COMPLETED);
        referral.setReconciled(false);
        referral.setRequestDate(new Timestamp(System.currentTimeMillis()));
        referral.setFhirUuid(UUID.randomUUID());
        referral.setSysUserId(actor);
        em.persist(referral);
        var program = new org.openelisglobal.program.valueholder.Program();
        program.setCode("BENCH_" + UUID.randomUUID().toString().substring(0, 8));
        program.setProgramName("Bench referral fixture");
        program.setManuallyChanged(true);
        program.setShowOnMicroCase(true);
        em.persist(program);
        var association = new org.openelisglobal.program.valueholder.ProgramSample();
        association.setProgram(program);
        association.setSample(specimen.getSample());
        em.persist(association);
        microCase.setProgramId(program.getId());
        cases.update(microCase);
        em.flush();
        var attention = benchSearch.referralAttentionCases();
        assertTrue(attention.contains(microCase.getId()));
        var query = new MicroBenchQueryForm();
        query.needsAttention = true;
        var now = new Timestamp(System.currentTimeMillis());
        var units = Set.of(microCase.getLabUnitId());
        assertEquals(1, benchSearch.benchCount(query, units, List.of(), attention, now));
        assertEquals(microCase.getId(), benchSearch.benchPage(query, units, List.of(), attention, now).getFirst()[0]);
        referral.setReconciled(true);
        em.flush();
        assertFalse(benchSearch.referralAttentionCases().contains(microCase.getId()));
        assertEquals(0, benchSearch.benchCount(query, units, List.of(), benchSearch.referralAttentionCases(), now));
    }

    @Test
    public void aCaseWhoseProgramIsHiddenFromMicrobiologyNeedsAttention() {
        var program = new org.openelisglobal.program.valueholder.Program();
        program.setCode("BENCH_" + UUID.randomUUID().toString().substring(0, 8));
        program.setProgramName("Bench hidden fixture");
        program.setManuallyChanged(true);
        program.setShowOnMicroCase(false);
        em.persist(program);
        microCase.setProgramId(program.getId());
        cases.update(microCase);
        em.flush();
        var query = new MicroBenchQueryForm();
        query.needsAttention = true;
        var units = Set.of(microCase.getLabUnitId());
        var now = new Timestamp(System.currentTimeMillis());
        assertEquals(1, benchSearch.benchCount(query, units, List.of(), List.of(), now));
        program.setShowOnMicroCase(true);
        em.flush();
        assertEquals(0, benchSearch.benchCount(query, units, List.of(), List.of(), now));
    }

    @Test
    public void uuidCultureNotesSurviveFlushAndStayOffReportsUnlessExternal() {
        String caseId = microCase.getId();
        String cultureId = create().id;
        timeline.addNote(caseId, "Internal bench discussion", false, "CULTURE", cultureId, actor);
        timeline.addNote(caseId, "Culture report annotation", true, "CULTURE", cultureId, actor);
        em.flush();
        em.clear();
        var notes = timeline.getTimeline(caseId).stream().filter(n -> "MANUAL_NOTE".equals(n.activityType)).toList();
        assertEquals(2, notes.size());
        assertTrue(notes.stream().allMatch(n -> "CULTURE".equals(n.targetType) && cultureId.equals(n.targetId)));
        var reportNotes = timeline.getReportNotes(caseId);
        assertEquals(1, reportNotes.size());
        assertEquals("Culture report annotation", reportNotes.get(0).note);
        assertEquals(cultureId, reportNotes.get(0).targetId);
    }

    @Test
    public void benchQueryPaginatesDueRowsBeforeLoadingTheirWorkspaces() {
        var earlyRequest = request();
        earlyRequest.inoculatedAt = Timestamp.from(Instant.now().minusSeconds(36 * 3600));
        earlyRequest.duration = new BigDecimal("4");
        var early = service.inoculate(microCase.getId(), earlyRequest, actor).get(0);
        var laterRequest = request();
        laterRequest.inoculatedAt = Timestamp.from(Instant.now().minusSeconds(24 * 3600));
        laterRequest.duration = new BigDecimal("4");
        service.inoculate(microCase.getId(), laterRequest, actor);
        var futureRequest = request();
        var future = service.inoculate(microCase.getId(), futureRequest, actor).stream()
                .filter(row -> row.containerIdentifier.equals(futureRequest.containerIdentifier)).findFirst()
                .orElseThrow();
        var q = new MicroBenchQueryForm();
        q.page = 1;
        q.pageSize = 1;
        q.cultureFilter = "FINAL_READ_DUE";
        var units = Set.of(microCase.getLabUnitId());
        var now = new Timestamp(System.currentTimeMillis());
        assertEquals(2, benchSearch.benchCount(q, units, List.of("patientOrigin"), List.of(), now));
        var first = benchSearch.benchPage(q, units, List.of("patientOrigin"), List.of(), now);
        assertEquals(1, first.size());
        assertEquals(early.id, first.get(0)[1]);
        q.page = 2;
        var second = benchSearch.benchPage(q, units, List.of("patientOrigin"), List.of(), now);
        assertEquals(1, second.size());
        assertNotEquals(first.get(0)[1], second.get(0)[1]);
        assertNotEquals(future.id, second.get(0)[1]);
        assertEquals(0, benchSearch.benchCount(q, Set.of("-999"), List.of(), List.of(), now));
        q.cultureFilter = "CHECK_DUE";
        assertEquals(2, benchSearch.benchCount(q, units, List.of(), List.of(), now));
        q.cultureFilter = "";
        q.page = 1;
        q.needsAttention = true;
        assertEquals(1,
                benchSearch.benchCount(q, units, List.of("patientOrigin", "antibioticExposure"), List.of(), now));
        assertEquals(microCase.getId(),
                benchSearch.benchPage(q, units, List.of("patientOrigin"), List.of(), now).get(0)[0]);
        q.cultureFilter = "AWAITING_INOCULATION";
        assertEquals(0, benchSearch.benchCount(q, units, List.of(), List.of(), now));
        assertEquals(List.of(), benchSearch.questionnaireCases(q, units));
    }

    @Test
    public void benchDueFilterAgreesWithCultureTimingAtTheDeadline() {
        var input = request();
        input.inoculatedAt = Timestamp.from(Instant.now().minusSeconds(1800));
        input.duration = new BigDecimal("0.1");
        input.checkIntervalHours = new BigDecimal("0.1");
        var row = service.inoculate(microCase.getId(), input, actor).get(0);
        assertTrue(row.finalReadDue);
        assertTrue(row.checkDue);
        var query = new MicroBenchQueryForm();
        query.page = 1;
        query.pageSize = 20;
        var now = new Timestamp(System.currentTimeMillis());
        for (String filter : List.of("FINAL_READ_DUE", "CHECK_DUE")) {
            query.cultureFilter = filter;
            assertEquals(1, benchSearch.benchCount(query, Set.of(microCase.getLabUnitId()), List.of(), List.of(), now));
            assertEquals(row.id, benchSearch
                    .benchPage(query, Set.of(microCase.getLabUnitId()), List.of(), List.of(), now).get(0)[1]);
        }
    }

    @Test
    public void benchLeavesOutFinalReleasedCasesButKeepsAnOpenAmendment() {
        var query = new MicroBenchQueryForm();
        var units = Set.of(microCase.getLabUnitId());
        var now = new Timestamp(System.currentTimeMillis());
        assertEquals(1, benchSearch.benchCount(query, units, List.of(), List.of(), now));
        microCase.setFinalReleaseState("FINAL_RELEASED");
        cases.update(microCase);
        em.flush();
        assertEquals(0, benchSearch.benchCount(query, units, List.of(), List.of(), now));
        assertEquals(List.of(), benchSearch.benchPage(query, units, List.of(), List.of(), now));
        microCase.setFinalReleaseState("AMENDMENT_IN_PROGRESS");
        cases.update(microCase);
        em.flush();
        assertEquals(1, benchSearch.benchCount(query, units, List.of(), List.of(), now));
        assertEquals(microCase.getId(), benchSearch.benchPage(query, units, List.of(), List.of(), now).get(0)[0]);
    }

    @Test
    public void benchSheetLeavesOutAFinalReleasedCase() {
        var row = create();
        var otherSpecimen = fixtures.createSampleWithSampleItem("M4");
        var released = new MicroCase();
        released.setSampleId(otherSpecimen.getSample().getId());
        released.setSampleItemId(otherSpecimen.getId());
        released.setSampleTypeId(microCase.getSampleTypeId());
        released.setLabUnitId(microCase.getLabUnitId());
        released.setCreatedBy(actor);
        released.setFinalReleaseState("FINAL_RELEASED");
        cases.insert(released);
        em.flush();
        var sheet = benchWorkspace.selectedCases(microCase.getLabUnitId(), List.of(microCase.getId(), released.getId()),
                actor);
        assertEquals(List.of(microCase.getId() + ":" + row.id), sheet.stream().map(r -> r.id).toList());
    }

    @Test
    public void benchLeavesOutARejectedCaseUnderEveryFilter() {
        var query = new MicroBenchQueryForm();
        var units = Set.of(microCase.getLabUnitId());
        var now = new Timestamp(System.currentTimeMillis());
        assertEquals(1, benchSearch.benchCount(query, units, List.of(), List.of(), now));
        microCase.setStage("REJECTED");
        cases.update(microCase);
        em.flush();
        for (String filter : Arrays.asList(null, "AWAITING_INOCULATION", "CHECK_DUE", "FINAL_READ_DUE")) {
            query.cultureFilter = filter;
            assertEquals(filter, 0, benchSearch.benchCount(query, units, List.of(), List.of(), now));
        }
        query.cultureFilter = null;
        query.needsAttention = true;
        assertEquals(0, benchSearch.benchCount(query, units, List.of(), List.of(), now));
    }

    @Test
    public void benchSheetLeavesOutARejectedCase() {
        var row = create();
        var otherSpecimen = fixtures.createSampleWithSampleItem("M4");
        var rejected = new MicroCase();
        rejected.setSampleId(otherSpecimen.getSample().getId());
        rejected.setSampleItemId(otherSpecimen.getId());
        rejected.setSampleTypeId(microCase.getSampleTypeId());
        rejected.setLabUnitId(microCase.getLabUnitId());
        rejected.setCreatedBy(actor);
        rejected.setStage("REJECTED");
        cases.insert(rejected);
        em.flush();
        var sheet = benchWorkspace.selectedCases(microCase.getLabUnitId(), List.of(microCase.getId(), rejected.getId()),
                actor);
        assertEquals(List.of(microCase.getId() + ":" + row.id), sheet.stream().map(r -> r.id).toList());
    }

    @Test
    public void benchListsACultureTestOnceWhenItIsOrderedTwice() {
        var test = fixtures.createCatalogTest();
        pendingCulture(specimen, test);
        pendingCulture(specimen, test);
        var query = new MicroBenchQueryForm();
        query.cultureFilter = "AWAITING_INOCULATION";
        query.labUnitIds = List.of(microCase.getLabUnitId());
        var rows = benchWorkspace.search(query, actor).rows;
        assertEquals(1, rows.size());
        assertEquals(List.of(test.getId()), rows.get(0).cultureTests.stream().map(t -> t.getId()).toList());
    }

    @Test
    public void benchOffersOnlyActiveUnitsThatOpenCases() {
        var inactive = fixtures.createLabUnit();
        for (var unit : List.of(units.get(microCase.getLabUnitId()), inactive)) {
            var opener = em.find(org.openelisglobal.test.valueholder.Test.class, fixtures.createCatalogTest().getId());
            opener.setTestSection(unit);
            opener.setOpensMicrobiologyCase(true);
        }
        inactive.setIsActive("N");
        em.merge(inactive);
        var assignment = em.find(org.openelisglobal.userrole.valueholder.UserLabUnitRoles.class,
                Integer.valueOf(actor));
        var grant = new org.openelisglobal.userrole.valueholder.LabUnitRoleMap();
        grant.setLabUnit(inactive.getId());
        grant.setRoles(Set.of(roles.getRoleByName(Constants.ROLE_RESULTS).getId()));
        var grants = new HashSet<>(assignment.getLabUnitRoleMap());
        grants.add(grant);
        assignment.setLabUnitRoleMap(grants);
        em.flush();
        var labUnits = benchWorkspace.search(new MicroBenchQueryForm(), actor).labUnits;
        assertEquals(List.of(microCase.getLabUnitId()), labUnits.stream().map(u -> u.getId()).toList());
    }

    private List<MicroCultureForm> reload() {
        em.flush();
        em.clear();
        return service.getRows(microCase.getId());
    }

    private void rejects(Runnable operation, String message) {
        try {
            operation.run();
            fail("Expected " + message);
        } catch (IllegalArgumentException e) {
            assertEquals(message, e.getMessage());
        }
    }

    @Autowired
    private MicroBenchCaseService benchProxy;

    // Join the test-owned rollback transaction for persistence assertions. The
    // browser
    // journey exercises the proxied per-case transaction boundaries.
    private MicroBenchCaseService bench() throws Exception {
        return org.springframework.test.util.AopTestUtils.getTargetObject(benchProxy);
    }

    private MicroBenchRequestForm.Selection selection(String... ids) {
        var selection = new MicroBenchRequestForm.Selection();
        selection.caseId = microCase.getId();
        selection.sampleItemId = specimen.getId();
        selection.cultureIds = List.of(ids);
        return selection;
    }

    @Test
    public void batchNoGrowthSkipsGrowthAndUndoRestoresOnlyItsChanges() throws Exception {
        var first = create();
        var next = request();
        service.inoculate(microCase.getId(), next, actor);
        var second = reload().get(1);
        var growth = new MicroCultureRequestForm();
        growth.outcome = "GROWTH";
        service.act(microCase.getId(), second.id, "outcome", growth, actor);
        var request = new MicroBenchRequestForm();
        request.action = "NO_GROWTH";
        var reply = bench().apply(request, selection(first.id, second.id), actor);
        assertEquals(List.of(first.id), reply.changed);
        assertEquals("GROWTH", reply.skipped.get(0).reason());
        assertEquals("NO_GROWTH", reload().get(0).outcome);
        bench().undo(microCase.getId(), reply.actionId, actor);
        var restored = reload();
        assertNull(restored.get(0).outcome);
        assertEquals("GROWTH", restored.get(1).outcome);
        var history = em.createQuery("from MicroCaseActivity a where a.caseId=:id and a.activityType like 'BENCH_%'",
                MicroCaseActivity.class).setParameter("id", microCase.getId()).getResultList();
        assertEquals(2, history.size());
        assertEquals(1, history.stream().filter(a -> "BENCH_NO_GROWTH".equals(a.getActivityType())).count());
    }

    @Test
    public void batchNoGrowthLeavesInstrumentProposalsForIndividualConfirmation() throws Exception {
        var row = create();
        var signal = new MicroCultureRequestForm();
        signal.signal = "Instrument negative after cycle";
        service.act(microCase.getId(), row.id, "negative-proposal", signal, actor);
        var request = new MicroBenchRequestForm();
        request.action = "NO_GROWTH";
        var reply = bench().apply(request, selection(row.id), actor);
        assertTrue(reply.changed.isEmpty());
        assertEquals("NEGATIVE_CONFIRM", reply.skipped.get(0).reason());
        var retained = reload().get(0);
        assertNull(retained.outcome);
        assertNull(retained.proposals.get(0).confirmedAt());
        var confirmation = new MicroCultureRequestForm();
        confirmation.outcome = "NO_GROWTH";
        confirmation.proposalId = retained.proposals.get(0).id();
        service.act(microCase.getId(), row.id, "outcome", confirmation, actor);
        var confirmed = reload().get(0);
        assertEquals("NO_GROWTH", confirmed.outcome);
        assertEquals(actor, confirmed.proposals.get(0).confirmedBy());
        assertNotNull(confirmed.proposals.get(0).confirmedAt());
    }

    @Test
    public void undoneInoculationNoLongerMatchesContainerEvents() throws Exception {
        pendingCulture(specimen);
        var analysis = caseAnalyses.getAnalyses(microCase.getId()).getFirst();
        var request = new MicroBenchRequestForm();
        request.action = "INOCULATE";
        request.sampleTypeId = specimen.getTypeOfSampleId();
        request.cultureTestId = analysis.getTest().getId();
        request.culture = request();
        var reply = bench().apply(request, selection(), actor);
        var created = cultures.get(reply.changed.getFirst()).orElseThrow();
        String container = created.getContainerIdentifier();
        assertEquals(1, cultures.getByContainerIdentifier(container).size());
        bench().undo(microCase.getId(), reply.actionId, actor);
        em.flush();
        em.clear();
        assertTrue(cultures.getByContainerIdentifier(container).isEmpty());
    }

    @Test
    public void batchExtensionKeepsOriginalClockAndUndoPreservesItsAudit() throws Exception {
        var row = create();
        var request = new MicroBenchRequestForm();
        request.action = "EXTEND";
        request.culture = new MicroCultureRequestForm();
        request.culture.reasonId = code("Extend incubation reason", 0);
        var reply = bench().apply(request, selection(row.id), actor);
        var extended = reload().get(0);
        assertEquals(row.incubationEnds.getTime() + 86400000, extended.incubationEnds.getTime());
        assertEquals(row.inoculatedAt, extended.inoculatedAt);
        bench().undo(microCase.getId(), reply.actionId, actor);
        var restored = reload().get(0);
        assertEquals(row.incubationEnds, restored.incubationEnds);
        assertEquals(1, restored.extensions.size());
        assertNotNull(cultures.getRows(microCase.getId()).get(0).getExtensions().get(0).getUndoneAt());
    }

    @Test
    public void undoAcceptsAnExtensionRecordedJustBeforeAMillisecondTicks() throws Exception {
        var row = create();
        var request = new MicroBenchRequestForm();
        request.action = "EXTEND";
        request.culture = new MicroCultureRequestForm();
        request.culture.reasonId = code("Extend incubation reason", 0);
        Object target = org.springframework.test.util.AopTestUtils.getTargetObject(service);
        Instant lateInMillisecond = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS).plusNanos(999_600);
        org.springframework.test.util.ReflectionTestUtils.setField(target, "clock",
                java.time.Clock.fixed(lateInMillisecond, java.time.ZoneOffset.UTC));
        try {
            var reply = bench().apply(request, selection(row.id), actor);
            em.flush();
            em.clear();
            bench().undo(microCase.getId(), reply.actionId, actor);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(target, "clock", java.time.Clock.systemUTC());
        }
        assertEquals(row.incubationEnds, reload().get(0).incubationEnds);
    }

    @Test
    public void batchExtensionIncludesGrowthButSkipsCompletedNegativeCultures() throws Exception {
        var row = create();
        service.inoculate(microCase.getId(), request(), actor);
        var negative = reload().get(1);
        var outcome = new MicroCultureRequestForm();
        outcome.outcome = "GROWTH";
        service.act(microCase.getId(), row.id, "outcome", outcome, actor);
        outcome.outcome = "NO_GROWTH";
        service.act(microCase.getId(), negative.id, "outcome", outcome, actor);
        var request = new MicroBenchRequestForm();
        request.action = "EXTEND";
        request.culture = new MicroCultureRequestForm();
        request.culture.reasonId = code("Extend incubation reason", 0);
        var reply = bench().apply(request, selection(row.id, negative.id), actor);
        assertEquals(List.of(row.id), reply.changed);
        assertEquals(1, reply.skipped.size());
        assertEquals("NO_GROWTH", reply.skipped.get(0).reason());
        var result = reload();
        assertEquals("GROWTH", result.get(0).outcome);
        assertEquals(row.incubationEnds.getTime() + 86400000, result.get(0).incubationEnds.getTime());
        assertEquals(row.inoculatedAt, result.get(0).inoculatedAt);
        assertEquals("NO_GROWTH", result.get(1).outcome);
        assertEquals(0, result.get(1).extensions.size());
    }

    @Test
    public void undoRefusesToEraseASubsequentReading() throws Exception {
        var row = create();
        var request = new MicroBenchRequestForm();
        request.action = "EXTEND";
        request.culture = new MicroCultureRequestForm();
        request.culture.reasonId = code("Extend incubation reason", 0);
        var reply = bench().apply(request, selection(row.id), actor);
        var reading = new MicroCultureRequestForm();
        reading.readingId = code("Culture reading", 0);
        service.act(microCase.getId(), row.id, "reading", reading, actor);
        try {
            bench().undo(microCase.getId(), reply.actionId, actor);
            fail("Later readings must survive undo");
        } catch (IllegalArgumentException expected) {
            assertEquals("MICROBIOLOGY_BENCH_UNDO_CHANGED", expected.getMessage());
        }
        assertEquals(1, reload().get(0).readings.size());
    }

    @Test
    public void persistsCultureTreeAndLotWithoutConsumingStock() {
        var parent = create();
        var child = request();
        child.parentId = parent.id;
        child.subculturePurpose = "ACTIVE_SCREENING";
        service.inoculate(microCase.getId(), child, actor);
        var loaded = reload();
        assertEquals(2, loaded.size());
        assertEquals(parent.id, loaded.get(1).parentId);
        assertEquals("ACTIVE_SCREENING", loaded.get(1).subculturePurpose);
        assertEquals(specimen.getId(), loaded.get(1).sourceSampleItemId);
        assertEquals(lot.getId(), loaded.get(1).lotId);
        assertEquals(new BigDecimal("35.00"), loaded.get(1).temperature);
        assertEquals(100.0, lots.get(lot.getId()).getCurrentQuantity(), 0.0);
    }

    @Test
    public void readingsAppendAndLockTheOriginalClock() {
        var row = create();
        var edit = new MicroCultureRequestForm();
        edit.inoculatedAt = received;
        service.act(microCase.getId(), row.id, "inoculated-time", edit, actor);
        assertSingleClockAudit("CULTURE_INOCULATED_TIME");
        var read = new MicroCultureRequestForm();
        read.readingId = code("Culture reading", 0);
        read.quantityId = code("Culture quantity", 0);
        read.note = "first";
        service.act(microCase.getId(), row.id, "reading", read, actor);
        read.note = "second";
        service.act(microCase.getId(), row.id, "reading", read, actor);
        rejects(() -> service.act(microCase.getId(), row.id, "inoculated-time", edit, actor),
                "MICROBIOLOGY_CULTURE_FIRST_READING_LOCK");
        var loaded = reload().get(0);
        assertEquals(received, loaded.inoculatedAt);
        assertEquals(2, loaded.readings.size());
        assertEquals("first", loaded.readings.get(0).note());
        assertEquals("second", loaded.readings.get(1).note());
        assertNotEquals(loaded.readings.get(0).id(), loaded.readings.get(1).id());
    }

    @Test
    public void thePatientReportPrintsEachCulturesLatestColonyCount() {
        ensureVocabulary("Culture quantity", "Heavy");
        var counted = create();
        service.inoculate(microCase.getId(), request(), actor);
        var uncounted = reload().get(1);
        for (var quantity : new String[] { "Scant", "Heavy", null }) {
            var read = new MicroCultureRequestForm();
            read.readingId = code("Culture reading", 0);
            read.quantityId = quantity == null ? null
                    : dictionaries.getDictionaryEntryByNameAndCategoryName(quantity, "Culture quantity").getId();
            read.note = String.valueOf(quantity);
            service.act(microCase.getId(), counted.id, "reading", read, actor);
        }
        var hour = 0;
        for (var note : List.of("Scant", "Heavy", "null"))
            em.createQuery("update MicroCultureReading set recordedAt = :at where note = :note")
                    .setParameter("at", Timestamp.from(received.toInstant().plusSeconds(3600L * ++hour)))
                    .setParameter("note", note).executeUpdate();
        var growth = new MicroCultureRequestForm();
        growth.outcome = "GROWTH";
        service.act(microCase.getId(), counted.id, "outcome", growth, actor);
        var none = new MicroCultureRequestForm();
        none.outcome = "NO_GROWTH";
        service.act(microCase.getId(), uncounted.id, "outcome", none, actor);
        em.flush();
        em.clear();

        var lines = MicroPatientReportRows.of(reports.preview(microCase.getId())).stream()
                .map(MicroPatientReportRow::getText).filter(Objects::nonNull).toList();

        assertTrue(lines.toString(), lines.stream().anyMatch(
                line -> line.startsWith(counted.containerIdentifier + ":") && line.endsWith("; Colony count: Heavy")));
        assertTrue(lines.toString(), lines.stream().anyMatch(
                line -> line.startsWith(uncounted.containerIdentifier + ":") && !line.contains("Colony count")));
    }

    @Test
    public void aColonyCountWhoseVocabularyEntryIsGoneDoesNotBreakThePatientReport() {
        ensureVocabulary("Culture quantity", "Heavy");
        var culture = create();
        var read = new MicroCultureRequestForm();
        read.readingId = code("Culture reading", 0);
        read.quantityId = dictionaries.getDictionaryEntryByNameAndCategoryName("Heavy", "Culture quantity").getId();
        read.note = "gone";
        service.act(microCase.getId(), culture.id, "reading", read, actor);
        em.createQuery("update MicroCultureReading set quantityId = '999999999' where note = 'gone'").executeUpdate();
        var growth = new MicroCultureRequestForm();
        growth.outcome = "GROWTH";
        service.act(microCase.getId(), culture.id, "outcome", growth, actor);
        em.flush();
        em.clear();

        var lines = MicroPatientReportRows.of(reports.preview(microCase.getId())).stream()
                .map(MicroPatientReportRow::getText).filter(Objects::nonNull)
                .filter(line -> line.startsWith(culture.containerIdentifier + ":")).toList();

        assertEquals(1, lines.size());
        assertFalse(lines.get(0), lines.get(0).contains("Colony count"));
    }

    @Test
    public void aCultureReadScantThenSetToNoGrowthPrintsNoColonyCount() {
        ensureVocabulary("Culture quantity", "Scant");
        var culture = create();
        var read = new MicroCultureRequestForm();
        read.readingId = code("Culture reading", 0);
        read.quantityId = dictionaries.getDictionaryEntryByNameAndCategoryName("Scant", "Culture quantity").getId();
        service.act(microCase.getId(), culture.id, "reading", read, actor);
        var none = new MicroCultureRequestForm();
        none.outcome = "NO_GROWTH";
        service.act(microCase.getId(), culture.id, "outcome", none, actor);
        em.flush();
        em.clear();

        var lines = MicroPatientReportRows.of(reports.preview(microCase.getId())).stream()
                .map(MicroPatientReportRow::getText).filter(Objects::nonNull)
                .filter(line -> line.startsWith(culture.containerIdentifier + ":")).toList();

        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).contains("No growth"));
        assertFalse(lines.get(0), lines.get(0).contains("Colony count"));
    }

    @Test
    public void extensionsAddTimeWithoutRestartingIncubulation() {
        var row = create();
        var r = new MicroCultureRequestForm();
        r.extendBy = new BigDecimal("12");
        r.unit = "HOURS";
        r.reasonId = code("Extend incubation reason", 0);
        service.act(microCase.getId(), row.id, "extension", r, actor);
        service.act(microCase.getId(), row.id, "extension", r, actor);
        var loaded = reload().get(0);
        assertEquals(2, loaded.extensions.size());
        assertEquals(row.inoculatedAt, loaded.inoculatedAt);
        assertEquals(72 * 3600000L, loaded.incubationEnds.getTime() - loaded.inoculatedAt.getTime());
    }

    @Test
    public void otherExtensionReasonRequiresANote() {
        var row = create();
        String other = dictionaries.getDictionaryEntryByNameAndCategoryName("Other", "Extend incubation reason")
                .getId();
        var r = new MicroCultureRequestForm();
        r.extendBy = new BigDecimal("12");
        r.unit = "HOURS";
        r.reasonId = other;
        rejects(() -> service.act(microCase.getId(), row.id, "extension", r, actor),
                "MICROBIOLOGY_CULTURE_NOTE_REQUIRED");
        r.note = "   ";
        rejects(() -> service.act(microCase.getId(), row.id, "extension", r, actor),
                "MICROBIOLOGY_CULTURE_NOTE_REQUIRED");
        assertTrue(reload().get(0).extensions.isEmpty());

        r.note = "Plate cracked, re-streaked";
        service.act(microCase.getId(), row.id, "extension", r, actor);
        var stored = reload().get(0).extensions;
        assertEquals(1, stored.size());
        assertEquals(other, stored.get(0).reasonId());
        assertEquals("Plate cracked, re-streaked", stored.get(0).note());
    }

    @Test
    public void optionsNameTheOtherExtensionReason() {
        assertEquals(dictionaries.getDictionaryEntryByNameAndCategoryName("Other", "Extend incubation reason").getId(),
                service.getOptions(microCase.getId()).extendReasonOtherId);
    }

    @Test
    public void rejectsPrecisionThatTheDatabaseCannotRetain() {
        var r = request();
        r.duration = new BigDecimal("0.001");
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_INVALID_DURATION");
        r.duration = new BigDecimal("1.2300");
        r.checkIntervalHours = new BigDecimal("0.001");
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_INVALID_DURATION");
        r.checkIntervalHours = BigDecimal.ONE;
        var row = service.inoculate(microCase.getId(), r, actor).get(0);
        var ext = new MicroCultureRequestForm();
        ext.extendBy = new BigDecimal("0.001");
        ext.unit = "HOURS";
        ext.reasonId = code("Extend incubation reason", 0);
        rejects(() -> service.act(microCase.getId(), row.id, "extension", ext, actor),
                "MICROBIOLOGY_CULTURE_INVALID_DURATION");
        var loaded = reload().get(0);
        assertEquals(new BigDecimal("1.23"), loaded.duration);
        assertTrue(loaded.extensions.isEmpty());
    }

    @Test
    public void emptyLotIsNeitherOfferedNorAccepted() {
        lot.setCurrentQuantity(0.0);
        lots.update(lot);
        em.flush();
        assertTrue(service.getOptions(microCase.getId()).media.stream().filter(m -> m.id().equals(medium.getId()))
                .findFirst().orElseThrow().lots().isEmpty());
        rejects(() -> service.inoculate(microCase.getId(), request(), actor), "MICROBIOLOGY_CULTURE_LOT");
        assertTrue(reload().isEmpty());
    }

    @Test
    public void trackedMediaRequiresUsableMatchingLot() {
        var r = request();
        r.notTracked = true;
        r.lotId = null;
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_TRACKED_MEDIA_REQUIRED");
        r.notTracked = false;
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_LOT");
        r.lotId = lot.getId();
        lot.setQcStatus(QCStatus.PENDING);
        lots.update(lot);
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_LOT");
        lot.setQcStatus(QCStatus.PASSED);
        lot.setExpirationDate(received);
        lots.update(lot);
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_LOT");
    }

    @Test
    public void labUnitCanRequireTrackedMediaForAnOtherwiseUntrackedMedium() {
        medium.setTrackLots("N");
        items.update(medium);
        var unit = em.find(org.openelisglobal.test.valueholder.TestSection.class, microCase.getLabUnitId());
        unit.setRequireTrackedMedia(true);
        em.flush();
        var r = request();
        r.notTracked = true;
        r.lotId = null;
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_TRACKED_MEDIA_REQUIRED");
    }

    @Test
    public void cultureOptionsCarryEachSourcesReceiptTime() {
        var source = service.getOptions(microCase.getId()).sources.stream()
                .filter(s -> s.sampleItemId().equals(specimen.getId())).findFirst().orElseThrow();

        assertEquals(received.getTime(), source.receivedAt().getTime());
    }

    @Test
    public void timeAndRequiredEnvironmentBoundaries() {
        var r = request();
        r.inoculatedAt = new Timestamp(received.getTime() - 1);
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_INOCULATED_TIME");
        r.inoculatedAt = Timestamp.from(Instant.now().plusSeconds(60));
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_INOCULATED_TIME");
        r.inoculatedAt = received;
        r.atmosphereId = null;
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_CODE");
        r.atmosphereId = code("Culture atmosphere", 0);
        var row = service.inoculate(microCase.getId(), r, actor).get(0);
        var positive = new MicroCultureRequestForm();
        positive.positiveAt = new Timestamp(received.getTime() - 1);
        rejects(() -> service.act(microCase.getId(), row.id, "positive-time", positive, actor),
                "MICROBIOLOGY_CULTURE_POSITIVE_TIME");
        positive.positiveAt = Timestamp.from(Instant.now().plusSeconds(60));
        rejects(() -> service.act(microCase.getId(), row.id, "positive-time", positive, actor),
                "MICROBIOLOGY_CULTURE_POSITIVE_TIME");
        positive.positiveAt = received;
        service.act(microCase.getId(), row.id, "positive-time", positive, actor);
        assertSingleClockAudit("CULTURE_POSITIVE_TIME");
        assertEquals(new BigDecimal("0.00"), reload().get(0).timeToPositivityHours);
    }

    @Test
    public void proposalNeedsConfirmationAndOutcomesStayOnTheirOwnRows() {
        var parent = create();
        var r = request();
        r.parentId = parent.id;
        r.subculturePurpose = "CLINICAL_DIAGNOSTIC";
        var child = service.inoculate(microCase.getId(), r, actor).get(1);
        var signal = new MicroCultureRequestForm();
        signal.signal = "Instrument negative after cycle";
        service.act(microCase.getId(), parent.id, "negative-proposal", signal, actor);
        var loaded = reload();
        assertNull(loaded.get(0).outcome);
        assertNull(loaded.get(0).proposals.get(0).confirmedAt());
        var outcome = new MicroCultureRequestForm();
        outcome.outcome = "NO_GROWTH";
        outcome.proposalId = loaded.get(0).proposals.get(0).id();
        service.act(microCase.getId(), parent.id, "outcome", outcome, actor);
        outcome = new MicroCultureRequestForm();
        outcome.outcome = "GROWTH";
        service.act(microCase.getId(), child.id, "outcome", outcome, actor);
        loaded = reload();
        assertEquals("NO_GROWTH", loaded.get(0).outcome);
        assertEquals("GROWTH", loaded.get(1).outcome);
        assertEquals(actor, loaded.get(0).proposals.get(0).confirmedBy());
        assertNotNull(loaded.get(0).proposals.get(0).confirmedAt());
    }

    @Test
    public void eagerCollectionsAreInitializedBeforeLeavingTheDao() {
        create();
        em.flush();
        em.clear();
        var row = cultures.getRows(microCase.getId()).get(0);
        assertTrue(Hibernate.isInitialized(row.getReadings()));
        assertTrue(Hibernate.isInitialized(row.getExtensions()));
        assertTrue(Hibernate.isInitialized(row.getProposals()));
    }

    @Test
    public void outsidersAndFinalReleasedCasesCannotCreateOrChangeCultures() {
        try {
            service.inoculate(microCase.getId(), request(), outsider);
            fail();
        } catch (AccessDeniedException expected) {
        }
        var row = create();
        var deniedReading = new MicroCultureRequestForm();
        deniedReading.readingId = code("Culture reading", 0);
        try {
            service.act(microCase.getId(), row.id, "reading", deniedReading, outsider);
            fail();
        } catch (AccessDeniedException expected) {
        }
        assertTrue(reload().get(0).readings.isEmpty());
        microCase = cases.get(microCase.getId()).orElseThrow();
        microCase.setStage("FINAL_RELEASED");
        cases.update(microCase);
        var r = new MicroCultureRequestForm();
        r.readingId = code("Culture reading", 0);
        try {
            service.act(microCase.getId(), row.id, "reading", r, actor);
            fail();
        } catch (MicroCaseLockedException expected) {
        }
        assertTrue(reload().get(0).readings.isEmpty());
    }

    @Test
    public void caseMemberAliquotCanCarryItsOwnCultureAndTest() {
        var aliquot = new SampleItem();
        aliquot.setSample(specimen.getSample());
        aliquot.setParentSampleItem(specimen);
        aliquot.setTypeOfSample(specimen.getTypeOfSample());
        aliquot.setReceivedDate(received);
        aliquot.setSortOrder("2");
        aliquot.setStatusId(specimen.getStatusId());
        aliquot.setSysUserId(actor);
        sampleItems.insert(aliquot);
        var r = request();
        r.sourceSampleItemId = aliquot.getId();
        var culture = service.inoculate(microCase.getId(), r, actor).get(0);
        var catalog = fixtures.createCatalogTest();
        catalog.setOrderable(true);
        em.merge(catalog);
        var allowed = new org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest();
        allowed.setTypeOfSampleId(specimen.getTypeOfSample().getId());
        allowed.setTestId(catalog.getId());
        allowed.setSysUserId(actor);
        sampleTests.insert(allowed);
        var select = new MicroCaseAddTestsForm();
        select.placement = "CULTURE";
        select.cultureId = culture.id;
        select.sampleItemId = aliquot.getId();
        select.testIds = List.of(catalog.getId());
        var added = results.addTests(microCase.getId(), select, actor);
        em.flush();
        em.clear();
        assertEquals(culture.id, added.get(0).cultureId);
        assertEquals("CULTURE", added.get(0).placement);
        assertEquals(aliquot.getId(), service.getRows(microCase.getId()).get(0).sourceSampleItemId);
        assertEquals(2, service.getOptions(microCase.getId()).sources.size());
    }

    @Test
    public void foreignSourcesAreRejected() {
        var other = fixtures.createSampleWithSampleItem("OTHER");
        var r = request();
        r.sourceSampleItemId = other.getId();
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_SOURCE");
        assertTrue(reload().isEmpty());
    }

    @Test
    public void terminalNegativeAndContaminatedRowsRejectPositiveTimeEdits() {
        for (String outcome : List.of("NO_GROWTH", "CONTAMINATED")) {
            var row = service.inoculate(microCase.getId(), request(), actor).stream().filter(r -> r.outcome == null)
                    .findFirst().orElseThrow();
            var conclusion = new MicroCultureRequestForm();
            conclusion.outcome = outcome;
            service.act(microCase.getId(), row.id, "outcome", conclusion, actor);
            var positive = new MicroCultureRequestForm();
            positive.positiveAt = received;
            rejects(() -> service.act(microCase.getId(), row.id, "positive-time", positive, actor),
                    "MICROBIOLOGY_CULTURE_CONCLUDED");
            var child = request();
            child.parentId = row.id;
            child.subculturePurpose = "CLINICAL_DIAGNOSTIC";
            rejects(() -> service.inoculate(microCase.getId(), child, actor), "MICROBIOLOGY_CULTURE_CONCLUDED");
            var selection = new MicroCaseAddTestsForm();
            selection.placement = "CULTURE";
            selection.cultureId = row.id;
            selection.sampleItemId = specimen.getId();
            rejects(() -> results.addTests(microCase.getId(), selection, actor), "MICROBIOLOGY_CULTURE_CONCLUDED");
            var saved = reload().stream().filter(r -> r.id.equals(row.id)).findFirst().orElseThrow();
            assertEquals(outcome, saved.outcome);
            assertNull(saved.positiveAt);
        }
    }

    @Test
    public void historicalSourceLessRowDoesNotOfferClockEditing() {
        var created = create();
        var row = cultures.getRows(microCase.getId()).get(0);
        row.setSourceSampleItemId(null);
        em.flush();
        em.clear();
        assertFalse(service.getRows(microCase.getId()).stream().filter(r -> r.id.equals(created.id)).findFirst()
                .orElseThrow().canEditInoculatedAt);
    }

    @Test
    public void lateGrowthReopensOnlyItsOwnRow() {
        var row = create();
        var r = new MicroCultureRequestForm();
        r.outcome = "NO_GROWTH";
        service.act(microCase.getId(), row.id, "outcome", r, actor);
        r.outcome = "GROWTH";
        service.act(microCase.getId(), row.id, "outcome", r, actor);
        assertEquals("GROWTH", reload().get(0).outcome);
        assertNotNull(service.getRows(microCase.getId()).get(0).positiveAt);
        var extension = new MicroCultureRequestForm();
        extension.extendBy = new BigDecimal("12");
        extension.unit = "HOURS";
        extension.reasonId = code("Extend incubation reason", 0);
        service.act(microCase.getId(), row.id, "extension", extension, actor);
        var reading = new MicroCultureRequestForm();
        reading.readingId = code("Culture reading", 0);
        service.act(microCase.getId(), row.id, "reading", reading, actor);
        var loaded = reload().get(0);
        assertEquals("GROWTH", loaded.outcome);
        assertEquals(1, loaded.extensions.size());
        assertEquals(1, loaded.readings.size());
    }

    @Test
    public void rejectsLoopAndTemperaturePrecisionWithoutRoundingStoredValues() {
        var r = request();
        r.loopVolume = new BigDecimal("0.001");
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_LOOP_VOLUME");
        r.loopVolume = new BigDecimal("100000000");
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_LOOP_VOLUME");
        r.loopVolume = new BigDecimal("1.2300");
        r.temperature = new BigDecimal("35.001");
        rejects(() -> service.inoculate(microCase.getId(), r, actor), "MICROBIOLOGY_CULTURE_TEMPERATURE");
        r.temperature = new BigDecimal("35.25");
        service.inoculate(microCase.getId(), r, actor);
        var loaded = reload().get(0);
        assertEquals(new BigDecimal("1.23"), loaded.loopVolume);
        assertEquals(new BigDecimal("35.25"), loaded.temperature);
    }

    @Test
    public void configuredGramOptionsExposeOnlyItsCatalogSampleTypes() {
        var catalog = fixtures.createCatalogTest();
        var unit = units.get(microCase.getLabUnitId());
        catalog.setTestSection(unit);
        catalog.setOrderable(true);
        em.merge(catalog);
        unit.setGramStainTestId(catalog.getId());
        unit.setSysUserId(actor);
        units.update(unit);
        var allowed = new org.openelisglobal.typeofsample.valueholder.TypeOfSampleTest();
        allowed.setTypeOfSampleId(specimen.getTypeOfSample().getId());
        allowed.setTestId(catalog.getId());
        allowed.setSysUserId(actor);
        sampleTests.insert(allowed);
        em.flush();
        em.clear();
        var options = service.getOptions(microCase.getId());
        assertEquals(catalog.getId(), options.gramStainTest.getId());
        assertEquals(List.of(specimen.getTypeOfSample().getId()), options.gramStainSampleTypeIds);
    }

    @Test
    public void aCultureDoneAtAReferenceLaboratoryPrintsThatLaboratoryAndNoIncubationTime() {
        var lab = laboratory("QMRL");
        var r = request();
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-2041";
        var row = service.inoculate(microCase.getId(), r, actor).get(0);
        var outcome = new MicroCultureRequestForm();
        outcome.outcome = "NO_GROWTH";
        service.act(microCase.getId(), row.id, "outcome", outcome, actor);
        em.flush();

        assertEquals(lab.getId(), reload().get(0).performingLabId);
        assertEquals("QM-2041", reload().get(0).referenceLabNumber);
        assertEquals(lab.getOrganizationName(), reload().get(0).performingLabName);
        var text = MicroPatientReportRows.of(reports.preview(microCase.getId())).stream()
                .map(MicroPatientReportRow::getText).filter(Objects::nonNull).toList();
        assertTrue(text.contains("Performed at " + lab.getOrganizationName() + ", lab number QM-2041"));
        assertTrue(text.stream().noneMatch(line -> line.contains("Incubation")));
    }

    @Test
    public void aCultureDoneHerePrintsItsIncubationTimeAndNoLaboratory() {
        var row = create();
        var outcome = new MicroCultureRequestForm();
        outcome.outcome = "NO_GROWTH";
        service.act(microCase.getId(), row.id, "outcome", outcome, actor);
        em.flush();

        var text = MicroPatientReportRows.of(reports.preview(microCase.getId())).stream()
                .map(MicroPatientReportRow::getText).filter(Objects::nonNull).toList();
        assertTrue(text.stream().anyMatch(line -> line.contains("Incubation")));
        assertTrue(text.stream().noneMatch(line -> line.startsWith("Performed at")));
    }

    @Test
    public void changingWhereACultureWasPerformedRecordsTheLaboratoryBeforeAndAfter() throws Exception {
        var first = laboratory("QMRL");
        var second = laboratory("Reference");
        var r = request();
        r.performingLabId = first.getId();
        r.referenceLabNumber = "QM-1";
        var row = service.inoculate(microCase.getId(), r, actor).get(0);
        var change = new MicroCultureRequestForm();
        change.performingLabId = second.getId();
        change.referenceLabNumber = "RF-2";
        service.act(microCase.getId(), row.id, "performing-lab", change, actor);
        em.flush();

        assertEquals(second.getId(), reload().get(0).performingLabId);
        assertEquals("RF-2", reload().get(0).referenceLabNumber);
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var recorded = new ArrayList<com.fasterxml.jackson.databind.JsonNode>();
        for (var activity : activities.getByCaseId(microCase.getId()))
            if ("PERFORMING_LAB_CHANGED".equals(activity.getActivityType()))
                recorded.add(json.readTree(activity.getStructuredData()));
        assertEquals(List.of(json.readTree("""
                {"cultureId":"%s","data":{"label":"%s",
                "before":{"performingLabId":"%s","performingLabName":"%s","referenceLabNumber":"QM-1"},
                "after":{"performingLabId":"%s","performingLabName":"%s","referenceLabNumber":"RF-2"}}}
                """.formatted(row.id, row.containerIdentifier, first.getId(), first.getOrganizationName(),
                second.getId(), second.getOrganizationName()))), recorded);
    }

    @Test
    public void aCultureDoneAtAReferenceLaboratoryRecordsThatLaboratoryOnTheTimeline() throws Exception {
        var lab = laboratory("QMRL");
        var r = request();
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-2041";
        service.inoculate(microCase.getId(), r, actor);
        em.flush();

        var inoculated = activities.getByCaseId(microCase.getId()).stream()
                .filter(a -> "CULTURE_INOCULATED".equals(a.getActivityType())).findFirst().orElseThrow();
        var data = new com.fasterxml.jackson.databind.ObjectMapper().readTree(inoculated.getStructuredData())
                .path("data");
        assertEquals(lab.getOrganizationName(), data.path("performingLabName").asText());
        assertEquals("QM-2041", data.path("referenceLabNumber").asText());
    }

    @Test
    public void savingTheSameLaboratoryAgainRecordsNoChange() {
        var lab = laboratory("QMRL");
        var r = request();
        r.performingLabId = lab.getId();
        r.referenceLabNumber = "QM-1";
        var row = service.inoculate(microCase.getId(), r, actor).get(0);
        var same = new MicroCultureRequestForm();
        same.performingLabId = lab.getId();
        same.referenceLabNumber = "QM-1";
        service.act(microCase.getId(), row.id, "performing-lab", same, actor);
        em.flush();

        assertTrue(activities.getByCaseId(microCase.getId()).stream()
                .noneMatch(a -> "PERFORMING_LAB_CHANGED".equals(a.getActivityType())));
    }

    @Test
    public void aCaseCannotStoreAPurposeMissingFromTheConfiguredList() {
        em.find(MicroCase.class, microCase.getId()).setCulturePurpose("NOT_CONFIGURED");
        assertThrows(jakarta.persistence.PersistenceException.class, em::flush);
    }

    @Test
    public void aReferenceLabNumberNeedsTheLaboratoryThatIssuedIt() {
        var r = request();
        r.referenceLabNumber = "QM-2041";

        assertThrows(IllegalArgumentException.class, () -> service.inoculate(microCase.getId(), r, actor));
    }

    private org.openelisglobal.organization.valueholder.Organization laboratory(String name) {
        return fixtures.createReferralLab(name);
    }
}
