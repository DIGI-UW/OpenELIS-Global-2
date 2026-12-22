package org.openelisglobal.clinicalfinding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingMatch;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingPage;
import org.openelisglobal.clinicalfinding.bean.ClinicalFindingSelection;
import org.openelisglobal.clinicalfinding.service.ClinicalFindingService;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.fhir.service.ServiceRequestTransformService;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.bean.SampleOrderItem;
import org.openelisglobal.sample.controller.rest.OrderSearchRestController;
import org.openelisglobal.sample.form.SamplePatientEntryForm;
import org.openelisglobal.sample.service.PatientManagementUpdate;
import org.openelisglobal.sample.service.SamplePatientEntryService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1686: the coded clinical findings an order carries, picked from a list a
 * lab loads with the dictionaries and answer-terminology catalog CSVs. The list
 * here is a sample, not shipped content.
 */
@Transactional
public class ClinicalFindingServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String SNOMED = "http://snomed.info/sct";
    private static final String DICTIONARY_HEADER = "category,dictEntry,localAbbreviation,isActive,sortOrder,loincCode,"
            + "localization:en,localization:fr\n";
    private static final String CODES_HEADER = "category,dictEntry,source,code,relationship,displayName\n";
    /** "Blister" in Tamil, its vowel sign O written as one character and as two. */
    private static final String BLISTER_COMPOSED = "\u0b95\u0bca\u0baa\u0bcd\u0baa\u0bc1\u0bb3\u0bae\u0bcd";
    private static final String BLISTER_DECOMPOSED = "\u0b95\u0bc6\u0bbe\u0baa\u0bcd\u0baa\u0bc1\u0bb3\u0bae\u0bcd";

    @Autowired
    @Qualifier("dictionaryConfigurationHandler")
    private DomainConfigurationHandler dictionaryHandler;
    @Autowired
    @Qualifier("answerTerminologyConfigurationHandler")
    private DomainConfigurationHandler answerTerminologyHandler;
    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private ClinicalFindingService clinicalFindingService;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private SamplePatientEntryService samplePatientEntryService;
    @Autowired
    private OrderSearchRestController orderSearchRestController;
    @Autowired
    private ServiceRequestTransformService serviceRequestTransformService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private TestService testService;

    private String userId;
    private Patient patient;

    /**
     * The orders these tests save take the entered and not-started statuses. Test
     * classes run before this one may leave the status table without them, or the
     * status cache pointing at ids that no longer exist, so both are made sure of
     * here rather than assumed.
     */
    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        fixtures.ensureSampleEnteredStatus();
        fixtures.ensureOrderEnteredStatus();
        fixtures.ensureAnalysisNotStartedStatus();
        userId = fixtures.defaultUserId();
        patient = fixtures.createPatient("CF");
        load(dictionaryHandler, "clinical-findings.csv",
                DICTIONARY_HEADER + "clinicalFindings,Fever,,Y,1,,Fever,Fièvre\n"
                        + "clinicalFindings,Fever with chills,,Y,2,,Fever with chills,Fièvre avec frissons\n"
                        + "clinicalFindings,Cough,,Y,3,,Cough,Toux\n"
                        + "clinicalFindings,Productive cough,,Y,4,,Productive cough,Toux productive\n"
                        + "clinicalFindings,Neck stiffness,,N,5,,Neck stiffness,Raideur de la nuque\n");
        load(answerTerminologyHandler, "clinical-findings-codes.csv",
                CODES_HEADER + "clinicalFindings,Fever,SNOMED,386661006,,Pyrexia\n"
                        + "clinicalFindings,Fever with chills,SNOMED,274640006,,\n"
                        + "clinicalFindings,Cough,SNOMED,49727002,,\n"
                        + "clinicalFindings,Productive cough,SNOMED,28743005,,\n"
                        + "clinicalFindings,Neck stiffness,SNOMED,161882006,,\n");
    }

    @Test
    public void aNameFindsTheEntryWithItsCodeAndAnExactNameRanksFirst() {
        List<ClinicalFindingMatch> matches = search("cough").matches();

        assertEquals(List.of("Cough", "Productive cough"), names(matches));
        ClinicalFindingMatch cough = matches.get(0);
        assertEquals("49727002", cough.code());
        assertEquals(SNOMED, cough.system());
        assertEquals("NAME", cough.matchedOn());
        assertEquals(id("Cough"), cough.dictionaryId());
    }

    @Test
    public void aCodeFindsTheEntry() {
        List<ClinicalFindingMatch> matches = search("49727002").matches();

        assertEquals(List.of("Cough"), names(matches));
        assertEquals("CODE", matches.get(0).matchedOn());
        assertEquals("49727002", matches.get(0).matchedText());
    }

    @Test
    public void aSynonymFindsTheEntryAndSaysWhatItMatched() {
        List<ClinicalFindingMatch> matches = search("pyrex").matches();

        assertEquals(List.of("Fever"), names(matches));
        assertEquals("SYNONYM", matches.get(0).matchedOn());
        assertEquals("Pyrexia", matches.get(0).matchedText());
    }

    @Test
    public void inFrenchTheFrenchNamesShowAndAccentsCaseAndPunctuationAreIgnored() {
        List<ClinicalFindingMatch> matches = clinicalFindingService
                .search("FIEVRE, avec", Locale.FRENCH, 0, 20, false, false).matches();

        assertEquals(List.of("Fièvre avec frissons"), names(matches));
        assertEquals("NAME", matches.get(0).matchedOn());
    }

    @Test
    public void anEntryCodedInSeveralSystemsShowsAndRecordsItsSnomedCodeUnlessAnotherWasPicked() throws Exception {
        load(answerTerminologyHandler, "clinical-findings-codes.csv",
                CODES_HEADER + "clinicalFindings,Fever,ICD10,R50.9,,\n");

        assertEquals("386661006", search("fever").matches().get(0).code());
        ClinicalFindingMatch byCode = search("r50 9").matches().get(0);
        assertEquals("R50.9", byCode.code());
        assertEquals("ICD10", byCode.system());

        Sample order = newOrder();
        save(order, List.of(picked("Fever")));
        assertEquals("386661006", clinicalFindingService.getForSample(order.getId()).get(0).getCode());
        Sample other = newOrder();
        save(other, List.of(new ClinicalFindingSelection(id("Fever"), "R50.9", "ICD10", "Fever")));
        ClinicalFindingSelection recorded = clinicalFindingService.getForSample(other.getId()).get(0);
        assertEquals("R50.9", recorded.getCode());
        assertEquals("ICD10", recorded.getSystem());
    }

    @Test
    public void eachWordMatchesOnItsOwnInAnyOrder() {
        List<ClinicalFindingMatch> matches = search("chil. FEV").matches();

        assertEquals(List.of("Fever with chills"), names(matches));
        assertEquals("NAME", matches.get(0).matchedOn());
    }

    @Test
    public void aNameInAnotherLanguageFindsTheEntryAsASynonym() {
        List<ClinicalFindingMatch> matches = search("toux productive").matches();

        assertEquals(List.of("Productive cough"), names(matches));
        assertEquals("SYNONYM", matches.get(0).matchedOn());
        assertEquals("Toux productive", matches.get(0).matchedText());
    }

    @Test
    public void anInactiveEntryIsLeftOutUnlessAskedFor() {
        assertTrue(search("neck").matches().isEmpty());

        List<ClinicalFindingMatch> withInactive = clinicalFindingService
                .search("neck", Locale.ENGLISH, 0, 20, true, false).matches();
        assertEquals(List.of("Neck stiffness"), names(withInactive));
        assertFalse(withInactive.get(0).active());
    }

    @Test
    public void deactivatingAFindingThroughTheCsvTakesItOutOfTheSearch() throws Exception {
        load(dictionaryHandler, "clinical-findings.csv",
                DICTIONARY_HEADER + "clinicalFindings,Cough,,N,3,,Cough,Toux\n");

        assertEquals(List.of("Productive cough"), names(search("cough").matches()));
    }

    @Test
    public void theFindingsThisLabRecordsMostRankFirstWithinTheirBandAndShowTheirCount() {
        assertEquals(List.of("Fever", "Fever with chills"), names(search("fe").matches()));

        Sample first = newOrder();
        save(first, List.of(picked("Fever with chills")));
        Sample second = newOrder();
        save(second, List.of(picked("Fever with chills")));

        List<ClinicalFindingMatch> matches = search("fe").matches();
        assertEquals(List.of("Fever with chills", "Fever"), names(matches));
        assertEquals(2, matches.get(0).seenCount());
        assertEquals(0, matches.get(1).seenCount());
        assertEquals("an exact name still comes first", List.of("Fever", "Fever with chills"),
                names(search("fever").matches()));
    }

    @Test
    public void aFindingRecordedOverTwelveMonthsAgoDoesNotCountAsSeen() {
        Sample order = newOrder();
        save(order, List.of(picked("Fever with chills")));
        jdbcTemplate.update(
                "UPDATE clinlims.sample_clinical_finding SET created = ? WHERE sample_id = CAST(? AS numeric)",
                Timestamp.from(Instant.now().minus(400, ChronoUnit.DAYS)), order.getId());

        assertEquals(0, search("fever with").matches().get(0).seenCount());
        assertTrue(clinicalFindingService.search("fe", Locale.ENGLISH, 0, 20, false, true).matches().isEmpty());
    }

    @Test
    public void seenOnlyKeepsTheFindingsRecordedInTheLastTwelveMonths() {
        save(newOrder(), List.of(picked("Cough")));

        ClinicalFindingPage seen = clinicalFindingService.search("cough", Locale.ENGLISH, 0, 20, false, true);

        assertEquals(List.of("Cough"), names(seen.matches()));
        assertEquals(1, seen.total());
    }

    @Test
    public void aPageHoldsItsShareOfTheMatchesAndTheTotalCountsThemAll() {
        ClinicalFindingPage second = clinicalFindingService.search("o", Locale.ENGLISH, 1, 2, false, false);

        assertEquals(3, second.total());
        assertEquals(1, second.matches().size());
        assertEquals(names(search("o").matches()).subList(2, 3), names(second.matches()));
    }

    @Test
    public void namesWrittenWithVowelSignsOrMarksAreFoundByTheirOwnName() throws Exception {
        load(dictionaryHandler, "clinical-findings-marks.csv",
                "category,dictEntry,localAbbreviation,isActive,sortOrder,loincCode,localization:en,localization:ta,"
                        + "localization:ru\n" + "clinicalFindings,Fever (ta),,Y,6,,Fever (ta),காய்ச்சல்,\n"
                        + "clinicalFindings,Strong cough,,Y,7,,Strong cough,,Сильный кашель\n"
                        + "clinicalFindings,Blister (ta),,Y,8,,Blister (ta)," + BLISTER_DECOMPOSED + ",\n");

        ClinicalFindingPage tamil = clinicalFindingService.search("காய்ச்சல்", Locale.forLanguageTag("ta"), 0, 20,
                false, false);
        ClinicalFindingPage russian = clinicalFindingService.search("СИЛЬНЫЙ", Locale.forLanguageTag("ru"), 0, 20,
                false, false);
        ClinicalFindingPage decomposed = clinicalFindingService.search(BLISTER_COMPOSED, Locale.forLanguageTag("ta"), 0,
                20, false, false);

        assertEquals(List.of("காய்ச்சல்"), names(tamil.matches()));
        assertEquals("NAME", tamil.matches().get(0).matchedOn());
        assertEquals(List.of("Сильный кашель"), names(russian.matches()));
        assertEquals(List.of(BLISTER_DECOMPOSED), names(decomposed.matches()));
    }

    @Test
    public void textsThatDifferOnlyInVowelSignsAreTwoFindings() {
        Sample order = newOrder();

        save(order, List.of(new ClinicalFindingSelection(null, null, null, "கால் வலி"),
                new ClinicalFindingSelection(null, null, null, "கல் வலி")));

        assertEquals(List.of("கால் வலி", "கல் வலி"), displays(clinicalFindingService.getForSample(order.getId())));
    }

    @Test
    public void blankTextFindsNothing() {
        assertEquals(0, search("  ,. ").total());
    }

    @Test
    public void findingsPickedOnAnOrderAreRecordedWithTheirCodeSystemAndTextInTheirOrder() {
        Sample order = newOrder();

        save(order, List.of(picked("Fever"), picked("Cough")));

        List<ClinicalFindingSelection> stored = clinicalFindingService.getForSample(order.getId());
        assertEquals(List.of("Fever", "Cough"), displays(stored));
        assertEquals(id("Fever"), stored.get(0).getDictionaryId());
        assertEquals("386661006", stored.get(0).getCode());
        assertEquals(SNOMED, stored.get(0).getSystem());
    }

    @Test
    public void aSaveThatSendsNoFindingsLeavesThemAndAnEmptyListRemovesThem() {
        Sample order = newOrder();
        save(order, List.of(picked("Fever")));

        save(order, null);
        assertEquals(List.of("Fever"), displays(clinicalFindingService.getForSample(order.getId())));

        save(order, List.of());
        assertTrue(clinicalFindingService.getForSample(order.getId()).isEmpty());
    }

    @Test
    public void savingAgainKeepsTheTextAFindingWasRecordedWithAndFollowsTheNewOrder() throws Exception {
        Sample order = newOrder();
        save(order, List.of(picked("Fever"), picked("Cough")));
        load(dictionaryHandler, "clinical-findings.csv",
                DICTIONARY_HEADER + "clinicalFindings,Fever,,Y,1,,Fever (any cause),Fièvre\n");

        save(order, List.of(picked("Cough"), picked("Fever"), picked("Headache-free text")));

        List<ClinicalFindingSelection> stored = clinicalFindingService.getForSample(order.getId());
        assertEquals(List.of("Cough", "Fever", "Headache-free text"), displays(stored));
        assertNull(stored.get(2).getDictionaryId());
    }

    @Test
    public void aFindingAnIncomingOrderSentThatTheListDoesNotHoldIsRecordedAsSent() {
        Sample order = newOrder();

        save(order, List.of(new ClinicalFindingSelection(null, "29857009", SNOMED, "Chest pain")));

        ClinicalFindingSelection stored = clinicalFindingService.getForSample(order.getId()).get(0);
        assertNull(stored.getDictionaryId());
        assertEquals("29857009", stored.getCode());
        assertEquals(SNOMED, stored.getSystem());
        assertEquals("Chest pain", stored.getDisplay());
    }

    @Test
    public void anIdThatIsNotAClinicalFindingIsKeptAsTheTextItCameWith() {
        String otherEntry = jdbcTemplate.queryForObject("SELECT CAST(min(d.id) AS varchar) FROM clinlims.dictionary d"
                + " JOIN clinlims.dictionary_category c ON c.id = d.dictionary_category_id"
                + " WHERE c.name <> 'clinicalFindings'", String.class);
        Sample order = newOrder();

        save(order, List.of(new ClinicalFindingSelection(otherEntry, null, null, "Malaise")));

        ClinicalFindingSelection stored = clinicalFindingService.getForSample(order.getId()).get(0);
        assertNull(stored.getDictionaryId());
        assertEquals("Malaise", stored.getDisplay());
    }

    @Test
    public void theSameFindingPickedTwiceIsRecordedOnce() {
        Sample order = newOrder();

        save(order, List.of(picked("Cough"), picked("Cough")));

        assertEquals(List.of("Cough"), displays(clinicalFindingService.getForSample(order.getId())));
    }

    @Test
    public void anOrdersFindingsBecomeFhirReasonsWithTheirCodeAndText() {
        Sample order = newOrder();
        save(order, List.of(picked("Cough"), new ClinicalFindingSelection(null, null, null, "Malaise")));

        List<CodeableConcept> reasons = clinicalFindingService.reasonsForSample(order.getId());

        assertEquals(2, reasons.size());
        assertEquals("Cough", reasons.get(0).getText());
        Coding coding = reasons.get(0).getCodingFirstRep();
        assertEquals(SNOMED, coding.getSystem());
        assertEquals("49727002", coding.getCode());
        assertEquals("Cough", coding.getDisplay());
        assertEquals("Malaise", reasons.get(1).getText());
        assertFalse(reasons.get(1).hasCoding());
    }

    @Test
    public void anIncomingOrdersReasonsBecomeTheListsFindingsOrStayAsSent() {
        CodeableConcept onTheList = new CodeableConcept().addCoding(new Coding(SNOMED, "49727002", "Coughing"));
        CodeableConcept notOnTheList = new CodeableConcept().addCoding(new Coding(SNOMED, "29857009", "Chest pain"));
        CodeableConcept textOnly = new CodeableConcept().setText("Tired all the time");

        List<ClinicalFindingSelection> findings = clinicalFindingService
                .fromReasons(List.of(onTheList, notOnTheList, textOnly), Locale.FRENCH);

        assertEquals(List.of("Toux", "Chest pain", "Tired all the time"), displays(findings));
        assertEquals(id("Cough"), findings.get(0).getDictionaryId());
        assertEquals("49727002", findings.get(0).getCode());
        assertNull(findings.get(1).getDictionaryId());
        assertEquals("29857009", findings.get(1).getCode());
        assertNull(findings.get(2).getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void anOpenedOrderCarriesItsFindingsSoAnEditSendsThemBack() {
        Sample order = newOrderWithATest();
        clinicalFindingService.replaceForSample(order.getId(),
                List.of(picked("Cough"), new ClinicalFindingSelection(null, null, null, "Malaise")), Locale.ENGLISH,
                userId);

        List<ClinicalFindingSelection> findings = (List<ClinicalFindingSelection>) sampleOrderItems(
                order.getAccessionNumber()).get("clinicalFindings");

        assertEquals(List.of("Cough", "Malaise"), displays(findings));
        assertEquals(id("Cough"), findings.get(0).getDictionaryId());
    }

    @Test
    public void anOrderWithoutFindingsOpensWithNone() {
        Sample order = newOrderWithATest();

        assertEquals(List.of(), sampleOrderItems(order.getAccessionNumber()).get("clinicalFindings"));
    }

    @Test
    public void theOrdersServiceRequestsCarryItsFindingsAsReasons() {
        Sample order = newOrderWithATest();
        clinicalFindingService.replaceForSample(order.getId(), List.of(picked("Cough")), Locale.ENGLISH, userId);
        Analysis analysis = analysisService.getAnalysesBySampleId(order.getId()).get(0);

        ServiceRequest request = serviceRequestTransformService.transformToServiceRequest(analysis);

        assertEquals(1, request.getReasonCode().size());
        assertEquals("Cough", request.getReasonCodeFirstRep().getText());
        assertEquals(SNOMED, request.getReasonCodeFirstRep().getCodingFirstRep().getSystem());
        assertEquals("49727002", request.getReasonCodeFirstRep().getCodingFirstRep().getCode());
    }

    @Test
    public void aFindingCodedInASystemWithoutAUriGoesToTheEmrAsTextAlone() throws Exception {
        load(answerTerminologyHandler, "clinical-findings-codes.csv",
                CODES_HEADER + "clinicalFindings,Fever,ICD10,R50.9,,\n");
        Sample order = newOrderWithATest();
        clinicalFindingService.replaceForSample(order.getId(),
                List.of(new ClinicalFindingSelection(id("Fever"), "R50.9", "ICD10", "Fever"), picked("Cough")),
                Locale.ENGLISH, userId);
        Analysis analysis = analysisService.getAnalysesBySampleId(order.getId()).get(0);

        List<CodeableConcept> reasons = serviceRequestTransformService.transformToServiceRequest(analysis)
                .getReasonCode();

        assertEquals("R50.9", clinicalFindingService.getForSample(order.getId()).get(0).getCode());
        assertEquals(List.of("Fever", "Cough"), reasons.stream().map(CodeableConcept::getText).toList());
        assertFalse(reasons.get(0).hasCoding());
        assertEquals(SNOMED, reasons.get(1).getCodingFirstRep().getSystem());
    }

    private ClinicalFindingPage search(String text) {
        return clinicalFindingService.search(text, Locale.ENGLISH, 0, 20, false, false);
    }

    private ClinicalFindingSelection picked(String name) {
        String dictionaryId = name.startsWith("Headache") ? null : id(name);
        return new ClinicalFindingSelection(dictionaryId, null, null, name);
    }

    private String id(String name) {
        return dictionaryService.getDictionaryEntryByNameAndCategoryName(name, ClinicalFindingService.CATEGORY).getId();
    }

    private static List<String> names(List<ClinicalFindingMatch> matches) {
        return matches.stream().map(ClinicalFindingMatch::name).collect(Collectors.toList());
    }

    private static List<String> displays(List<ClinicalFindingSelection> findings) {
        return findings.stream().map(ClinicalFindingSelection::getDisplay).collect(Collectors.toList());
    }

    private static void load(DomainConfigurationHandler handler, String fileName, String csv) throws Exception {
        handler.processConfiguration(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), fileName);
    }

    private Sample newOrder() {
        Sample sample = new Sample();
        sample.setAccessionNumber("CF" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        sample.setEnteredDate(new Date(System.currentTimeMillis()));
        sample.setReceivedTimestamp(Timestamp.from(Instant.now()));
        sample.setStatusId(fixtures.ensureSampleEnteredStatus());
        sample.setSysUserId(userId);

        SampleAddService sampleAddService = new SampleAddService("<samples></samples>", userId, sample, "");
        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setSample(sample);
        updateData.setSampleAddService(sampleAddService);
        updateData.setSampleItemsTests(sampleAddService.createSampleTestCollection());
        persist(updateData);
        return sample;
    }

    private Sample newOrderWithATest() {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        test.setName("ClinicalFindingsIT " + suffix);
        test.setDescription("ClinicalFindingsIT " + suffix);
        test.setIsActive("Y");
        test.setGuid(UUID.randomUUID().toString());
        test.setDomain("CLINICAL");
        test.setOrderable(true);
        test.setSysUserId(userId);
        testService.insert(test);
        TypeOfSample sampleType = fixtures.createTypeOfSample();

        Sample sample = new Sample();
        sample.setAccessionNumber("CF" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        sample.setEnteredDate(new Date(System.currentTimeMillis()));
        sample.setReceivedTimestamp(Timestamp.from(Instant.now()));
        sample.setStatusId(fixtures.ensureSampleEnteredStatus());
        sample.setSysUserId(userId);
        String sampleXml = "<samples><sample sampleID='1' typeId='" + sampleType.getId()
                + "' sampleItemId='' clientKey='' tests='" + test.getId()
                + "' panels='' testSectionMap='' testSampleTypeMap='' rejected='false'/></samples>";
        SampleAddService sampleAddService = new SampleAddService(sampleXml, userId, sample, "");
        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setSample(sample);
        updateData.setSampleAddService(sampleAddService);
        updateData.setSampleItemsTests(sampleAddService.createSampleTestCollection());
        persist(updateData);
        return sample;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sampleOrderItems(String labNumber) {
        ResponseEntity<Map<String, Object>> response = orderSearchRestController.searchOrder(labNumber,
                new MockHttpServletRequest());
        assertEquals(HttpStatus.OK, response.getStatusCode());
        return (Map<String, Object>) response.getBody().get("sampleOrderItems");
    }

    /** One save of the order as the order entry page sends it. */
    private void save(Sample order, List<ClinicalFindingSelection> findings) {
        SampleOrderItem item = new SampleOrderItem();
        item.setSampleId(order.getId());
        item.setLabNo(order.getAccessionNumber());
        item.setClinicalFindings(findings == null ? null : new ArrayList<>(findings));

        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setAccessionNumber(order.getAccessionNumber());
        updateData.initSampleData("<samples></samples>", DateUtil.getCurrentDateAsText() + " 00:00", false, item);
        persist(updateData);
    }

    private void persist(SamplePatientUpdateData updateData) {
        SamplePatientEntryForm form = new SamplePatientEntryForm();
        form.setRequestedSampleTypes(List.of());
        PatientManagementInfo patientInfo = new PatientManagementInfo();
        patientInfo.setPatientPK(patient.getId());
        form.setPatientProperties(patientInfo);
        PatientManagementUpdate patientUpdate = SpringContext.getBean(PatientManagementUpdate.class);
        samplePatientEntryService.persistData(updateData, patientUpdate, patientInfo, form,
                new MockHttpServletRequest());
    }
}
