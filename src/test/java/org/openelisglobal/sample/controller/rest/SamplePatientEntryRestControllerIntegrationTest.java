package org.openelisglobal.sample.controller.rest;

import static org.hamcrest.CoreMatchers.hasItem;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.AlphanumAccessionValidator;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.services.DisplayListService.ListType;
import org.openelisglobal.common.services.SampleOrderService;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.organization.service.OrganizationTypeService;
import org.openelisglobal.organization.valueholder.OrganizationType;
import org.openelisglobal.sample.service.SampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

public class SamplePatientEntryRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final String ENDPOINT = "/rest/SamplePatientEntry";

    private static final IdValuePair IMMUNOLOGY = new IdValuePair("1", "Immunology");
    private static final IdValuePair BROKEN_CONTAINER = new IdValuePair("7", "Broken container");
    private static final IdValuePair TEST_ORG = new IdValuePair("1", "Test Org");
    private static final IdValuePair WRONG_TEST = new IdValuePair("3", "Wrong test ordered");

    @Autowired
    private javax.sql.DataSource dataSource;

    @Autowired
    private org.openelisglobal.common.services.IStatusService statusService;

    @Autowired
    private org.openelisglobal.test.service.TestService testService;

    @Autowired
    private org.openelisglobal.sampleitem.service.SampleItemService sampleItemService;

    @Autowired
    private org.openelisglobal.sampleitem.service.SampleManagementService sampleManagementService;

    private static final AtomicInteger PATIENT_SEQUENCE = new AtomicInteger();

    private JdbcTemplate jdbc;
    private MockHttpSession session;
    private String today;
    private AlphanumAccessionValidator accessionNumbers;
    private AccessionNumberValidatorFactory accessionFactory;
    private DisplayListService displayLists;
    private DisplayListService previousDisplayListService;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();

        accessionNumbers = new AlphanumAccessionValidator();

        accessionFactory = webApplicationContext.getBean(AccessionNumberValidatorFactory.class);

        when(accessionFactory.getValidator(any(AccessionFormat.class))).thenReturn(accessionNumbers);

        when(accessionFactory.getGenerator(any(AccessionFormat.class))).thenReturn(accessionNumbers);

        displayLists = webApplicationContext.getBean(DisplayListService.class);
        previousDisplayListService = DisplayListService.getInstance();
        ReflectionTestUtils.setField(DisplayListService.class, "instance", displayLists);

        when(displayLists.getList(ListType.TEST_SECTION_ACTIVE)).thenReturn(List.of(IMMUNOLOGY));

        when(displayLists.getList(ListType.REJECTION_REASONS)).thenReturn(List.of(BROKEN_CONTAINER));

        when(displayLists.getList(ListType.REFERRAL_ORGANIZATIONS)).thenReturn(List.of(TEST_ORG));

        when(displayLists.getList(ListType.REFERRAL_REASONS)).thenReturn(List.of(WRONG_TEST));

        executeDataSetWithStateManagement("testdata/samplepatiententry-rest.xml");

        jdbc = new JdbcTemplate(dataSource);

        ensureOrderStatuses();
        cleanRowsInCurrentConnection(new String[] { "sample" });

        today = DateUtil.getCurrentDateAsText();
        session = authenticatedSession();
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(DisplayListService.class, "instance", previousDisplayListService);
        reset(accessionFactory, displayLists);
    }

    @Test
    public void get_returnsAnEmptyOrderStampedWithTodaysDates() throws Exception {
        MvcResult result = mockMvc.perform(get(ENDPOINT).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.currentDate").value(today))
                .andExpect(jsonPath("$.sampleOrderItems.receivedDateForDisplay").value(today))
                .andExpect(jsonPath("$.sampleOrderItems.requestDate").value(today)).andReturn();

        JsonNode body = JSON.readTree(result.getResponse().getContentAsString());

        assertTrue("GET response must contain sampleOrderItems", body.has("sampleOrderItems"));

        assertTrue("GET response must contain patientProperties", body.has("patientProperties"));

        assertEquals("A new order must not already have a laboratory accession number", 0,
                body.path("sampleOrderItems").path("labNo").asText("").length());

        assertEquals("A new order must not already contain a patient name", 0,
                body.path("patientProperties").path("lastName").asText("").length());
    }

    @Test
    public void get_returnsTheConfiguredPickLists() throws Exception {
        MvcResult result = mockMvc.perform(get(ENDPOINT).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.testSectionList.length()").value(1))
                .andExpect(jsonPath("$.testSectionList[0].id").value(IMMUNOLOGY.getId()))
                .andExpect(jsonPath("$.testSectionList[0].value").value(IMMUNOLOGY.getValue()))
                .andExpect(jsonPath("$.rejectReasonList.length()").value(1))
                .andExpect(jsonPath("$.rejectReasonList[0].value").value(BROKEN_CONTAINER.getValue()))
                .andExpect(jsonPath("$.referralOrganizations.length()").value(1))
                .andExpect(jsonPath("$.referralOrganizations[0].value").value(TEST_ORG.getValue()))
                .andExpect(jsonPath("$.referralReasons.length()").value(1))
                .andExpect(jsonPath("$.referralReasons[0].value").value(WRONG_TEST.getValue())).andReturn();

        JsonNode body = JSON.readTree(result.getResponse().getContentAsString());

        assertEquals("The configured test section must be returned exactly once", IMMUNOLOGY.getId(),
                body.path("testSectionList").get(0).path("id").asText());

        assertEquals("The configured referral organization must be returned exactly once", TEST_ORG.getValue(),
                body.path("referralOrganizations").get(0).path("value").asText());
    }

    @Test
    public void get_returnsOnlyTheSampleTypesTheReceptionUserMayOrder() throws Exception {
        MvcResult result = mockMvc.perform(get(ENDPOINT).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sampleTypes.length()").value(1))
                .andExpect(jsonPath("$.sampleTypes[0].id").value("1"))
                .andExpect(jsonPath("$.sampleTypes[0].value").value("Serum")).andReturn();

        JsonNode sampleTypes = JSON.readTree(result.getResponse().getContentAsString()).path("sampleTypes");

        assertEquals("Reception user must receive exactly one orderable sample type", 1, sampleTypes.size());

        assertEquals("The only configured sample type must be Serum", "Serum",
                sampleTypes.get(0).path("value").asText());
    }

    @Test
    public void get_disablesSaveOnTheSessionUntilTheFormIsSubmitted() throws Exception {
        mockMvc.perform(get(ENDPOINT).session(session)).andExpect(status().isOk());

        assertEquals("GET must park the form in save-disabled state on the session", IActionConstants.TRUE,
                session.getAttribute(IActionConstants.SAVE_DISABLED));
    }

    @Test
    public void get_withExternalOrderNumber_echoesItOntoTheOrder() throws Exception {
        String externalOrderNumber = "eOrder-1234";

        MvcResult result = mockMvc
                .perform(get(ENDPOINT).session(session).param(IActionConstants.ID, externalOrderNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sampleOrderItems.externalOrderNumber").value(externalOrderNumber)).andReturn();

        assertEquals("The requested external order number must survive request processing", externalOrderNumber,
                JSON.readTree(result.getResponse().getContentAsString()).path("sampleOrderItems")
                        .path("externalOrderNumber").asText());
    }

    @Test
    public void get_withoutExternalOrderNumber_leavesItUnset() throws Exception {
        MvcResult result = mockMvc.perform(get(ENDPOINT).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andReturn();

        JsonNode order = JSON.readTree(result.getResponse().getContentAsString()).path("sampleOrderItems");

        assertEquals("A new order must not be assigned an external order number", "",
                order.path("externalOrderNumber").asText(""));
    }

    @Test
    public void get_reappliesTheFlashScopedProviderAndReferringSite() throws Exception {
        MvcResult result = mockMvc
                .perform(get(ENDPOINT).session(session).flashAttr("sampleOrderItems.providerPersonId", "9005")
                        .flashAttr("sampleOrderItems.providerEmail", "doc@example.com")
                        .flashAttr("sampleOrderItems.providerfax", "555-0100")
                        .flashAttr("sampleOrderItems.providerFirstName", "John")
                        .flashAttr("sampleOrderItems.providerLastName", "Doe")
                        .flashAttr("sampleOrderItems.providerWorkPhone", "555-0101")
                        .flashAttr("sampleOrderItems.referringSiteId", "1")
                        .flashAttr("sampleOrderItems.referringSiteName", "Test Org")
                        .flashAttr("sampleOrderItems.referringSiteCode", "TO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sampleOrderItems.providerPersonId").value("9005"))
                .andExpect(jsonPath("$.sampleOrderItems.providerEmail").value("doc@example.com"))
                .andExpect(jsonPath("$.sampleOrderItems.providerFax").value("555-0100"))
                .andExpect(jsonPath("$.sampleOrderItems.providerFirstName").value("John"))
                .andExpect(jsonPath("$.sampleOrderItems.providerLastName").value("Doe"))
                .andExpect(jsonPath("$.sampleOrderItems.providerWorkPhone").value("555-0101"))
                .andExpect(jsonPath("$.sampleOrderItems.referringSiteId").value("1"))
                .andExpect(jsonPath("$.sampleOrderItems.referringSiteName").value("Test Org"))
                .andExpect(jsonPath("$.sampleOrderItems.referringSiteCode").value("TO")).andReturn();

        JsonNode items = JSON.readTree(result.getResponse().getContentAsString()).path("sampleOrderItems");

        assertEquals("9005", items.path("providerPersonId").asText());
        assertEquals("John", items.path("providerFirstName").asText());
        assertEquals("Doe", items.path("providerLastName").asText());
        assertEquals("Test Org", items.path("referringSiteName").asText());
    }

    @Test
    public void post_clinicalOrder_persistsSampleItemAndAnalysis() throws Exception {
        String labNo = nextAccessionNumber();

        MvcResult result = save(clinicalOrder(labNo), 200).andExpect(jsonPath("$.sampleOrderItems.labNo").value(labNo))
                .andReturn();

        String sampleId = sampleIdFor(labNo);

        assertEquals("Exactly one sample must be created for the submitted order", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.sample WHERE accession_number = ?", Integer.class,
                        labNo));

        assertEquals("Exactly one collected sample item must belong to the saved sample", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.sample_item WHERE samp_id = ?::numeric",
                        Integer.class, sampleId));

        assertEquals("The sample item must use the requested Serum sample type", "1",
                jdbc.queryForObject("SELECT typeosamp_id::text FROM clinlims.sample_item WHERE samp_id = ?::numeric",
                        String.class, sampleId));

        assertEquals("The requested test must produce exactly one analysis", "1",
                jdbc.queryForObject("SELECT a.test_id::text " + "FROM clinlims.analysis a "
                        + "JOIN clinlims.sample_item si ON a.sampitem_id = si.id " + "WHERE si.samp_id = ?::numeric",
                        String.class, sampleId));

        assertEquals("The response must return the persisted accession number", labNo, JSON
                .readTree(result.getResponse().getContentAsString()).path("sampleOrderItems").path("labNo").asText());
    }

    @Test
    public void post_clinicalOrder_linksTheNewPatientToTheSample() throws Exception {
        long patientsBefore = registeredPatientCount();
        String labNo = nextAccessionNumber();

        ObjectNode order = clinicalOrder(labNo);
        String nationalId = order.get("patientProperties").get("nationalId").asText();

        save(order, 200);

        assertEquals("A clinical order for an unknown patient must register exactly one patient", patientsBefore + 1,
                registeredPatientCount());

        assertEquals("The persisted patient must retain the submitted national ID", nationalId,
                jdbc.queryForObject("SELECT p.national_id " + "FROM clinlims.patient p "
                        + "JOIN clinlims.sample_human sh ON sh.patient_id = p.id " + "WHERE sh.samp_id = ?::numeric",
                        String.class, sampleIdFor(labNo)));

        assertEquals("The sample must be linked to exactly one patient", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.sample_human " + "WHERE samp_id = ?::numeric",
                        Integer.class, sampleIdFor(labNo)));
    }

    @Test
    public void post_clinicalOrder_forAnExistingPatient_reusesThatPatientRow() throws Exception {
        long patientsBefore = registeredPatientCount();
        String labNo = nextAccessionNumber();

        ObjectNode order = clinicalOrder(labNo);
        ObjectNode patient = (ObjectNode) order.get("patientProperties");

        patient.put("patientPK", "9001");
        patient.put("nationalId", "NID0001");

        MvcResult result = save(order, 200).andReturn();

        assertEquals("The save must reuse the supplied patient key", "9001",
                JSON.readTree(result.getResponse().getContentAsString()).at("/patientProperties/patientPK").asText());

        assertEquals("An existing patient must not result in a duplicate patient row", patientsBefore,
                registeredPatientCount());

        assertEquals("The sample must be linked to the pre-existing patient", "9001",
                jdbc.queryForObject(
                        "SELECT patient_id::text " + "FROM clinlims.sample_human " + "WHERE samp_id = ?::numeric",
                        String.class, sampleIdFor(labNo)));

        assertEquals("The existing patient must retain its national ID", "NID0001", jdbc.queryForObject(
                "SELECT p.national_id " + "FROM clinlims.patient p " + "WHERE p.id = 9001", String.class));
    }

    /**
     * OGC-1506 FR-B8: a phone or email typed for the referring site at order entry
     * is for that order only. The organization keeps its own record, and the order
     * keeps the typed address on its link to the site.
     */
    @Test
    public void post_aSiteAddressTypedForTheOrder_isKeptOnTheOrder_andLeavesTheOrganizationAlone() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        ObjectNode items = (ObjectNode) order.get("sampleOrderItems");
        items.put("referringSitePhone", "+256700000011");
        items.put("referringSiteEmail", "order.only@example.org");

        save(order, 200);

        Map<String, Object> site = jdbc.queryForMap("SELECT phone, fax, email FROM clinlims.organization WHERE id = 1");
        assertNull("the organization's phone", site.get("phone"));
        assertNull("the organization's email", site.get("email"));
        Map<String, Object> link = siteLink(labNo);
        assertEquals("+256700000011", link.get("contact_phone"));
        assertNull(link.get("contact_fax"));
        assertEquals("order.only@example.org", link.get("contact_email"));
    }

    @Test
    public void post_theSitesOwnAddress_keepsNothingForTheOrder() throws Exception {
        jdbc.update("UPDATE clinlims.organization SET email = 'site@example.org' WHERE id = 1");
        try {
            String labNo = nextAccessionNumber();
            ObjectNode order = clinicalOrder(labNo);
            ((ObjectNode) order.get("sampleOrderItems")).put("referringSiteEmail", "site@example.org");

            save(order, 200);

            assertNull(siteLink(labNo).get("contact_email"));
            assertEquals("site@example.org",
                    jdbc.queryForObject("SELECT email FROM clinlims.organization WHERE id = 1", String.class));
        } finally {
            jdbc.update("UPDATE clinlims.organization SET email = NULL WHERE id = 1");
        }
    }

    /**
     * A later save of the order, such as the next step of order entry, changes the
     * address kept for it, and a blank one goes back to the site's own. The address
     * it had before is kept in the link's history.
     */
    @Test
    public void post_aLaterSaveOfTheOrder_changesOrClearsItsSiteAddress() throws Exception {
        ensureReferenceTables("SAMPLE_REQUESTER");
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        ObjectNode items = (ObjectNode) order.get("sampleOrderItems");
        items.put("referringSiteEmail", "first@example.org");
        save(order, 200);
        String sampleId = sampleIdFor(labNo);

        ObjectNode resave = clinicalOrder(labNo);
        resave.put("orderEntryOnly", true);
        resave.put("sampleXML", emptySampleManifest());
        resave.set("patientProperties", order.get("patientProperties"));
        ObjectNode resaveItems = (ObjectNode) resave.get("sampleOrderItems");
        resaveItems.put("sampleId", sampleId);
        resaveItems.put("referringSiteEmail", "second@example.org");
        save(resave, 200);
        assertEquals("second@example.org", siteLink(labNo).get("contact_email"));
        assertTrue(siteLinkHistory(labNo).contains("<contactEmail>first@example.org</contactEmail>"));

        resaveItems.put("referringSiteEmail", "");
        save(resave, 200);
        assertNull(siteLink(labNo).get("contact_email"));
        assertTrue(siteLinkHistory(labNo).contains("<contactEmail>second@example.org</contactEmail>"));
        assertNull(jdbc.queryForObject("SELECT email FROM clinlims.organization WHERE id = 1", String.class));
    }

    /**
     * A later save that lists the order's only microbiology test on its sample, as
     * Prepare Samples does, keeps that test. The manifest's tests carry only their
     * id, so the save must not take the kept test for a removed one and ask for a
     * reason to cancel it (OGC-1200 review).
     */
    @Test
    public void post_aLaterSaveListingTheOrdersMicrobiologyTestOnItsSample_asksForNoCancelReason() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        save(order, 200);
        String sampleId = sampleIdFor(labNo);
        String sampleItemId = jdbc.queryForObject(
                "SELECT id::text FROM clinlims.sample_item WHERE samp_id = ?::numeric", String.class, sampleId);
        org.openelisglobal.test.valueholder.Test orderedTest = testService.get("1");
        boolean opened = orderedTest.isOpensMicrobiologyCase();
        orderedTest.setOpensMicrobiologyCase(true);
        orderedTest.setSysUserId("1");
        testService.update(orderedTest);
        try {
            save(laterSaveOfTheTube(order, labNo, sampleId, sampleItemId, "1"), 200);

            assertEquals("the microbiology test stays ordered on its sample", Integer.valueOf(1),
                    jdbc.queryForObject(
                            "SELECT count(*) FROM clinlims.analysis WHERE sampitem_id = ?::numeric AND test_id = 1"
                                    + " AND status_id <> ?::numeric",
                            Integer.class, sampleItemId, statusService.getStatusID(
                                    org.openelisglobal.common.services.StatusService.AnalysisStatus.Canceled)));
        } finally {
            org.openelisglobal.test.valueholder.Test restored = testService.get("1");
            restored.setOpensMicrobiologyCase(opened);
            restored.setSysUserId("1");
            testService.update(restored);
        }
    }

    /**
     * Prepare Samples lists the tube, not the aliquots taken from it. A later save
     * that keeps the tube's test leaves the aliquot's microbiology test alone, so
     * it asks for no reason to cancel it (OGC-1200 review).
     */
    @Test
    public void post_aLaterSaveThatLeavesAnAliquotsMicrobiologyTestAlone_asksForNoCancelReason() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        save(order, 200);
        String sampleId = sampleIdFor(labNo);
        String tubeId = jdbc.queryForObject("SELECT id::text FROM clinlims.sample_item WHERE samp_id = ?::numeric",
                String.class, sampleId);
        String aliquotAnalysisId = aliquotWithAMicrobiologyTest(tubeId);

        save(laterSaveOfTheTube(order, labNo, sampleId, tubeId, "1"), 200);

        assertFalse("the aliquot's microbiology test is not cancelled",
                statusService.matches(analysisStatus(aliquotAnalysisId),
                        org.openelisglobal.common.services.StatusService.AnalysisStatus.Canceled));
    }

    /**
     * A later save that takes off the order's only microbiology test still asks for
     * a reason, and with one it cancels that test (OGC-1200 review).
     */
    @Test
    public void post_aLaterSaveTakingOffTheOrdersOnlyMicrobiologyTest_asksForACancelReason() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        save(order, 200);
        String sampleId = sampleIdFor(labNo);
        String tubeId = jdbc.queryForObject("SELECT id::text FROM clinlims.sample_item WHERE samp_id = ?::numeric",
                String.class, sampleId);
        String microAnalysisId = jdbc.queryForObject(
                "SELECT id::text FROM clinlims.analysis WHERE sampitem_id = ?::numeric AND test_id = 1", String.class,
                tubeId);
        org.openelisglobal.test.valueholder.Test orderedTest = testService.get("1");
        boolean opened = orderedTest.isOpensMicrobiologyCase();
        orderedTest.setOpensMicrobiologyCase(true);
        orderedTest.setSysUserId("1");
        testService.update(orderedTest);
        try {
            ObjectNode resave = laterSaveOfTheTube(order, labNo, sampleId, tubeId, catalogTest(false).getId());

            save(resave, 400).andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("cancelReason")));

            resave.put("cancelReason", "Ordered in error");
            save(resave, 200);
            assertTrue("with a reason the microbiology test is cancelled",
                    statusService.matches(analysisStatus(microAnalysisId),
                            org.openelisglobal.common.services.StatusService.AnalysisStatus.Canceled));
        } finally {
            org.openelisglobal.test.valueholder.Test restored = testService.get("1");
            restored.setOpensMicrobiologyCase(opened);
            restored.setSysUserId("1");
            testService.update(restored);
        }
    }

    /**
     * A later save of the order that lists its tube with the given tests, as
     * Prepare Samples sends it.
     */
    private ObjectNode laterSaveOfTheTube(ObjectNode order, String labNo, String sampleId, String tubeId,
            String tests) {
        ObjectNode resave = clinicalOrder(labNo);
        resave.put("sampleXML", sampleManifest(tests).replace("sampleItemId=''", "sampleItemId='" + tubeId + "'"));
        resave.set("patientProperties", order.get("patientProperties"));
        ((ObjectNode) resave.get("sampleOrderItems")).put("sampleId", sampleId);
        return resave;
    }

    /**
     * Takes an aliquot from the tube and orders a test on it, which the catalogue
     * then marks as opening a microbiology case; returns that analysis's id. The
     * flag is set after the order, so adding the test does not open a case.
     */
    private String aliquotWithAMicrobiologyTest(String tubeId) {
        org.openelisglobal.sampleitem.valueholder.SampleItem tube = sampleItemService.get(tubeId);
        tube.setQuantity(2.0);
        tube.setSysUserId("1");
        sampleItemService.update(tube);
        org.openelisglobal.sampleitem.valueholder.SampleItem aliquot = sampleManagementService.createQcAliquot(tubeId,
                new java.math.BigDecimal("0.5"), "1");
        org.openelisglobal.test.valueholder.Test test = catalogTest(false);
        sampleManagementService.addTestsToSamples(
                new org.openelisglobal.sampleitem.form.AddTestsForm(List.of(aliquot.getId()), List.of(test.getId())),
                "1");
        test.setOpensMicrobiologyCase(true);
        test.setSysUserId("1");
        testService.update(test);
        return jdbc.queryForObject(
                "SELECT id::text FROM clinlims.analysis WHERE sampitem_id = ?::numeric AND test_id = ?::numeric",
                String.class, aliquot.getId(), test.getId());
    }

    private org.openelisglobal.test.valueholder.Test catalogTest(boolean opensMicrobiologyCase) {
        String suffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setName("OrderSaveIT " + suffix);
        test.setDescription("OrderSaveIT " + suffix);
        test.setIsActive("Y");
        test.setGuid(java.util.UUID.randomUUID().toString());
        test.setDomain("CLINICAL");
        test.setOrderable(true);
        test.setOpensMicrobiologyCase(opensMicrobiologyCase);
        test.setTestSection(testService.get("1").getTestSection());
        test.setSysUserId("1");
        testService.insert(test);
        return test;
    }

    private String analysisStatus(String analysisId) {
        return jdbc.queryForObject("SELECT status_id::text FROM clinlims.analysis WHERE id = ?::numeric", String.class,
                analysisId);
    }

    /**
     * A site added at order entry takes its first address from the form. A later
     * save of the same order that still names the site rather than giving its id
     * keeps an address edited for the order on the order, as a save by id does, and
     * leaves the new site's own alone.
     */
    @Test
    public void post_aNewSiteSavedAgainByName_keepsTheAddressEditedForTheOrder() throws Exception {
        String siteName = "QA B8 site saved again " + System.nanoTime();
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        ObjectNode items = (ObjectNode) order.get("sampleOrderItems");
        items.put("referringSiteId", "");
        items.put("referringSiteName", siteName);
        items.put("referringSiteEmail", "first@example.org");
        save(order, 200);
        String siteId = jdbc.queryForObject("SELECT id::text FROM clinlims.organization WHERE name = ?", String.class,
                siteName);

        ObjectNode resave = clinicalOrder(labNo);
        resave.put("orderEntryOnly", true);
        resave.put("sampleXML", emptySampleManifest());
        resave.set("patientProperties", order.get("patientProperties"));
        ObjectNode resaveItems = (ObjectNode) resave.get("sampleOrderItems");
        resaveItems.put("sampleId", sampleIdFor(labNo));
        resaveItems.put("referringSiteId", "");
        resaveItems.put("referringSiteName", siteName);
        resaveItems.put("referringSiteEmail", "edited@example.org");
        save(resave, 200);

        assertEquals("first@example.org", jdbc
                .queryForObject("SELECT email FROM clinlims.organization WHERE id = ?::numeric", String.class, siteId));
        assertEquals(List.of("edited@example.org"),
                jdbc.queryForList("SELECT contact_email FROM clinlims.sample_requester WHERE sample_id = ?::numeric"
                        + " AND requester_id = ?::numeric", String.class, sampleIdFor(labNo), siteId));
    }

    /**
     * An order opened again shows the address kept for it; one with none shows the
     * site's own. Both ways an order is read: the order steps' search and the order
     * form.
     */
    @Test
    public void anOrderReadAgain_showsTheSiteAddressKeptForIt_otherwiseTheSites() throws Exception {
        jdbc.update("UPDATE clinlims.organization SET email = 'site@example.org', phone = '+256700000099'"
                + " WHERE id = 1");
        TableIdService tableIds = TableIdService.getInstance();
        String startupReferringClinicType = tableIds.REFERRING_ORG_TYPE_ID;
        String referringClinicType = referringClinicType();
        tableIds.REFERRING_ORG_TYPE_ID = referringClinicType;
        jdbc.update("INSERT INTO clinlims.organization_organization_type (org_id, org_type_id)"
                + " VALUES (1, ?::numeric) ON CONFLICT DO NOTHING", referringClinicType);
        try {
            String kept = nextAccessionNumber();
            ObjectNode order = clinicalOrder(kept);
            ((ObjectNode) order.get("sampleOrderItems")).put("referringSiteEmail", "order.only@example.org");
            save(order, 200);
            String plain = nextAccessionNumber();
            save(clinicalOrder(plain), 200);

            mockMvc.perform(get("/rest/order/search").param("labNumber", kept).session(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sampleOrderItems.referringSiteEmail").value("order.only@example.org"))
                    .andExpect(jsonPath("$.sampleOrderItems.referringSitePhone").value("+256700000099"));
            mockMvc.perform(get("/rest/order/search").param("labNumber", plain).session(session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sampleOrderItems.referringSiteEmail").value("site@example.org"));

            SampleService samples = webApplicationContext.getBean(SampleService.class);
            assertEquals("order.only@example.org", new SampleOrderService(samples.get(sampleIdFor(kept)))
                    .getSampleOrderItem().getReferringSiteEmail());
            assertEquals("site@example.org", new SampleOrderService(samples.get(sampleIdFor(plain)))
                    .getSampleOrderItem().getReferringSiteEmail());
        } finally {
            jdbc.update(
                    "DELETE FROM clinlims.organization_organization_type WHERE org_id = 1 AND org_type_id = ?::numeric",
                    referringClinicType);
            tableIds.REFERRING_ORG_TYPE_ID = startupReferringClinicType;
            jdbc.update("UPDATE clinlims.organization SET email = NULL, phone = NULL WHERE id = 1");
        }
    }

    /**
     * Organization fixtures of other classes truncate organization_type, so the
     * "referring clinic" type read at startup can be gone; the order's site is read
     * back only through that type.
     */
    private String referringClinicType() {
        OrganizationTypeService types = webApplicationContext.getBean(OrganizationTypeService.class);
        OrganizationType type = types.getOrganizationTypeByName("referring clinic");
        if (type == null) {
            type = new OrganizationType();
            type.setName("referring clinic");
            type.setSysUserId("1");
            types.insert(type);
        }
        return type.getId();
    }

    @Test
    public void post_aSitePhoneOrFaxLongerThanTheSiteKeeps_isRejectedOnTheField_notAsAServerError() throws Exception {
        String siteName = "Long phone site " + System.nanoTime();
        ObjectNode order = clinicalOrder(nextAccessionNumber());
        ObjectNode items = (ObjectNode) order.get("sampleOrderItems");
        items.put("referringSiteId", "");
        items.put("referringSiteName", siteName);
        items.put("referringSitePhone", "+256 (0) 700 000 000 x12");
        save(order, 400)
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("sampleOrderItems.referringSitePhone")));

        items.put("referringSitePhone", "+256700000011");
        items.put("referringSiteFax", "+256 (0) 700 000 000 x13");
        save(order, 400)
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("sampleOrderItems.referringSiteFax")));

        assertEquals(Integer.valueOf(0), jdbc
                .queryForObject("SELECT count(*) FROM clinlims.organization WHERE name = ?", Integer.class, siteName));
    }

    @Test
    public void post_orderEntryOnly_savesTheOrderWithNoSampleItems() throws Exception {
        String labNo = nextAccessionNumber();

        ObjectNode order = clinicalOrder(labNo);
        order.put("orderEntryOnly", true);
        order.put("sampleXML", emptySampleManifest());

        save(order, 200);

        String sampleId = sampleIdFor(labNo);

        assertEquals("Order-entry-only must create exactly one order", Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.sample " + "WHERE accession_number = ?", Integer.class, labNo));

        assertEquals("Order-entry-only must not create a sample item", Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.sample_item " + "WHERE samp_id = ?::numeric", Integer.class, sampleId));

        assertEquals("Order-entry-only must not create an analysis", Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) " + "FROM clinlims.analysis a "
                        + "JOIN clinlims.sample_item si ON a.sampitem_id = si.id " + "WHERE si.samp_id = ?::numeric",
                        Integer.class, sampleId));
    }

    /**
     * OGC-1506 FR-F1: Enter Order saves the patient's agreement to messages for
     * each test of the order, ticked or not, before any sample is collected, and
     * records who ticked each box.
     */
    @Test
    public void post_orderEntryOnly_recordsThePatientsMessageChoicesForEachTest() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();
        ObjectNode order = orderEntryOnly(labNo);
        ArrayNode choices = order.putArray("patientMessageChoices");
        choices.addObject().put("testId", "1").put("sms", true).put("email", false);

        save(order, 200);

        String sampleId = sampleIdFor(labNo);
        assertEquals(List.of("1 sms=true email=false"), patientMessageRows(sampleId));
        assertEquals(List.of("1 SMS ticked by " + TEST_SYS_USER_ID), patientMessageEvents(sampleId));
    }

    @Test
    public void post_withoutPatientMessageChoices_recordsNone() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();

        save(orderEntryOnly(labNo), 200);

        assertEquals(List.of(), patientMessageRows(sampleIdFor(labNo)));
        assertFalse(markedAsMadeWithTheBlock(sampleIdFor(labNo)));
    }

    /**
     * OGC-1506 FR-F1: an order Enter Order saves before it has a test is marked as
     * made with the patient messages block, so a test added later follows the
     * patient's boxes, not its earlier settings.
     */
    @Test
    public void post_orderEntryOnly_withNoTestYet_marksTheOrderAsMadeWithTheBlock() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        order.put("orderEntryOnly", true);
        order.put("sampleXML", emptySampleManifest());
        order.putArray("patientMessageChoices");

        save(order, 200);

        String sampleId = sampleIdFor(labNo);
        assertEquals(List.of(), patientMessageRows(sampleId));
        assertTrue(markedAsMadeWithTheBlock(sampleId));
    }

    /**
     * OGC-1506 FR-F1: Modify Order lists the tests of an order entered but not yet
     * collected, so their boxes can be changed there too.
     */
    @Test
    public void modifyOrder_listsTheTestsOfAnOrderNotYetCollectedAndSavesTheirBoxes() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();
        save(orderEntryOnly(labNo), 200);
        String sampleId = sampleIdFor(labNo);

        MvcResult read = mockMvc
                .perform(get("/rest/SampleEdit").param("accessionNumber", labNo).param("type", "readwrite")
                        .session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.existingTests").isEmpty())
                .andExpect(jsonPath("$.testsAwaitingCollection[0].id").value("1"))
                .andExpect(jsonPath("$.testsAwaitingCollection[0].value").isNotEmpty()).andReturn();
        ObjectNode edit = (ObjectNode) JSON.readTree(read.getResponse().getContentAsString());
        edit.putArray("patientMessageChoices").addObject().put("testId", "1").put("sms", false).put("email", true);

        MockHttpServletResponse saved = mockMvc.perform(post("/rest/SampleEdit").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(edit))).andReturn()
                .getResponse();

        assertEquals(saved.getContentAsString(), 200, saved.getStatus());
        assertEquals(List.of("1 sms=false email=true"), patientMessageRows(sampleId));
    }

    @Test
    public void post_aLaterSaveOfTheOrder_recordsOnlyTheBoxesThatChanged() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();
        ObjectNode order = orderEntryOnly(labNo);
        order.putArray("patientMessageChoices").addObject().put("testId", "1").put("sms", false).put("email", false);
        save(order, 200);
        String sampleId = sampleIdFor(labNo);

        ObjectNode resave = orderEntryOnly(labNo);
        resave.set("patientProperties", order.get("patientProperties"));
        ((ObjectNode) resave.get("sampleOrderItems")).put("sampleId", sampleId);
        resave.putArray("patientMessageChoices").addObject().put("testId", "1").put("sms", false).put("email", true);
        save(resave, 200);

        assertEquals(List.of("1 sms=false email=true"), patientMessageRows(sampleId));
        assertEquals(List.of("1 EMAIL ticked by " + TEST_SYS_USER_ID), patientMessageEvents(sampleId));
    }

    /**
     * OGC-1506 FR-F1: Modify Order reads the order's patient boxes with its tests,
     * and its save stores what the user changed. The edit form used to carry the
     * boxes and drop them.
     */
    @Test
    public void modifyOrder_readsThePatientBoxesAndSavesWhatChanged() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        order.putArray("patientMessageChoices").addObject().put("testId", "1").put("sms", true).put("email", false);
        save(order, 200);
        String sampleId = sampleIdFor(labNo);

        MvcResult read = mockMvc
                .perform(get("/rest/SampleEdit").param("accessionNumber", labNo).param("type", "readwrite")
                        .session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.patientMessageChoices[0].testId").value("1"))
                .andExpect(jsonPath("$.patientMessageChoices[0].sms").value(true))
                .andExpect(jsonPath("$.patientMessageChoices[0].testName").isNotEmpty())
                .andExpect(jsonPath("$.patientHasContact").value(false))
                .andExpect(jsonPath("$.patientHasPhone").value(false)).andReturn();
        ObjectNode edit = (ObjectNode) JSON.readTree(read.getResponse().getContentAsString());
        ObjectNode box = (ObjectNode) edit.get("patientMessageChoices").get(0);
        box.put("sms", false);
        box.put("email", true);

        MockHttpServletResponse saved = mockMvc.perform(post("/rest/SampleEdit").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(edit))).andReturn()
                .getResponse();

        assertEquals(saved.getContentAsString(), 200, saved.getStatus());
        assertEquals(List.of("1 sms=false email=true"), patientMessageRows(sampleId));
        assertEquals(List.of("1 SMS ticked by " + TEST_SYS_USER_ID, "1 SMS unticked by " + TEST_SYS_USER_ID,
                "1 EMAIL ticked by " + TEST_SYS_USER_ID), patientMessageEvents(sampleId));
    }

    @Test
    public void modifyOrder_saysWhetherThePatientHasAPhoneOrEmail() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        ((ObjectNode) order.get("patientProperties")).put("primaryPhone", "+256 700 000 001");
        save(order, 200);

        mockMvc.perform(get("/rest/SampleEdit").param("accessionNumber", labNo).param("type", "readwrite")
                .session(session).accept(MediaType.APPLICATION_JSON)).andExpect(status().isOk())
                .andExpect(jsonPath("$.patientHasContact").value(true))
                .andExpect(jsonPath("$.patientHasPhone").value(true));
    }

    @Test
    public void modifyOrder_anEmailIsAContactButNotAPhone() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        ((ObjectNode) order.get("patientProperties")).put("email", "opm.patient@example.org");
        save(order, 200);

        mockMvc.perform(get("/rest/SampleEdit").param("accessionNumber", labNo).param("type", "readwrite")
                .session(session).accept(MediaType.APPLICATION_JSON)).andExpect(status().isOk())
                .andExpect(jsonPath("$.patientHasContact").value(true))
                .andExpect(jsonPath("$.patientHasPhone").value(false));
    }

    /**
     * OGC-1506 FR-F3: "Include the result" is read back and saved with the boxes in
     * Modify Order.
     */
    @Test
    public void modifyOrder_readsAndSavesIncludeTheResult() throws Exception {
        clearPatientMessages();
        String labNo = nextAccessionNumber();
        ObjectNode order = clinicalOrder(labNo);
        order.putArray("patientMessageChoices").addObject().put("testId", "1").put("sms", true).put("email", false)
                .put("includeResult", true);
        save(order, 200);
        String sampleId = sampleIdFor(labNo);

        MvcResult read = mockMvc
                .perform(get("/rest/SampleEdit").param("accessionNumber", labNo).param("type", "readwrite")
                        .session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.patientMessageChoices[0].includeResult").value(true))
                .andReturn();
        ObjectNode edit = (ObjectNode) JSON.readTree(read.getResponse().getContentAsString());
        ((ObjectNode) edit.get("patientMessageChoices").get(0)).put("includeResult", false);

        MockHttpServletResponse saved = mockMvc.perform(post("/rest/SampleEdit").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(edit))).andReturn()
                .getResponse();

        assertEquals(saved.getContentAsString(), 200, saved.getStatus());
        assertEquals(List.of("1 SMS ticked by " + TEST_SYS_USER_ID, "1 RESULT ticked by " + TEST_SYS_USER_ID,
                "1 RESULT unticked by " + TEST_SYS_USER_ID), patientMessageEvents(sampleId));
    }

    @Test
    public void post_emptyBody_isRejectedAsBadRequest_notAsAServerError() throws Exception {
        MvcResult result = save("{}", 400)
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleOrderItems')].defaultMessage")
                        .value(hasItem("Sample order is required")))
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'patientProperties')].defaultMessage")
                        .value(hasItem("Patient properties are required")))
                .andReturn();

        JsonNode body = JSON.readTree(result.getResponse().getContentAsString());

        assertEquals("Validation must produce HTTP 400 rather than a server error", 400,
                result.getResponse().getStatus());

        assertTrue("The response must contain field validation errors", body.has("fieldErrors"));
    }

    @Test
    public void post_blankLabNumber_isRejectedAgainstTheLabNoField() throws Exception {
        ObjectNode order = clinicalOrder("");

        save(order, 400).andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("sampleOrderItems.labNo")));

        assertEquals("A rejected blank accession number must not create a sample", Integer.valueOf(0), sampleCount());
    }

    @Test
    public void post_malformedLabNumber_isRejectedAgainstTheLabNoField() throws Exception {
        ObjectNode order = clinicalOrder("BAD#001");

        save(order, 400).andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("sampleOrderItems.labNo")));

        assertEquals("A malformed accession number must not create a sample", Integer.valueOf(0), sampleCount());
    }

    @Test
    public void post_reusedLabNumber_isRejectedInsteadOfCreatingASecondOrder() throws Exception {
        String labNo = nextAccessionNumber();

        save(clinicalOrder(labNo), 200);

        save(clinicalOrder(labNo), 400)
                .andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("sampleOrderItems.labNo")));

        assertEquals("Reusing an accession number must leave exactly one sample", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.sample " + "WHERE accession_number = ?",
                        Integer.class, labNo));

        assertEquals("The rejected duplicate order must not create another sample item", Integer.valueOf(1),
                jdbc.queryForObject(
                        "SELECT count(*) " + "FROM clinlims.sample_item si "
                                + "JOIN clinlims.sample s ON s.id = si.samp_id " + "WHERE s.accession_number = ?",
                        Integer.class, labNo));
    }

    @Test
    public void post_clinicalOrderWithoutGender_isRejectedAgainstThePatientForm() throws Exception {
        ObjectNode order = clinicalOrder(nextAccessionNumber());

        ((ObjectNode) order.get("patientProperties")).put("gender", "");

        save(order, 400).andExpect(jsonPath("$.fieldErrors[*].field").value(hasItem("patientProperties.gender")));

        assertEquals("A clinical order rejected for missing gender must not create a sample", Integer.valueOf(0),
                sampleCount());
    }

    @Test
    public void post_receivedDateInTheFuture_isRejected() throws Exception {
        ObjectNode order = clinicalOrder(nextAccessionNumber());

        ((ObjectNode) order.get("sampleOrderItems")).put("receivedDateForDisplay", tomorrow());

        save(order, 400).andExpect(
                jsonPath("$.fieldErrors[*].field").value(hasItem("sampleOrderItems.receivedDateForDisplay")));

        assertEquals("An order with a future received date must not create a sample", Integer.valueOf(0),
                sampleCount());
    }

    @Test
    public void post_clinicalOrderWithNoSampleItems_isRejected() throws Exception {
        ObjectNode order = clinicalOrder(nextAccessionNumber());
        order.put("sampleXML", emptySampleManifest());

        save(order, 400).andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleOrderItems')].defaultMessage")
                .value(hasItem("The appropriate sample for each test must selected.")));

        assertEquals("An order with no sample items must not create a sample", Integer.valueOf(0), sampleCount());
    }

    @Test
    public void post_unparseableSampleManifest_isReportedAsAGlobalError() throws Exception {
        ObjectNode order = clinicalOrder(nextAccessionNumber());
        order.put("sampleXML", "this is not xml");

        save(order, 400).andExpect(jsonPath("$.globalErrors").value(hasItem("batchentry.error.sampleXML.invalid")));

        assertEquals("An invalid sample manifest must not create a sample", Integer.valueOf(0), sampleCount());
    }

    @Test
    public void post_environmentalOrderWithNoRequester_reportsTheRequesterError_notPatientErrors() throws Exception {

        ObjectNode order = environmentalOrder(nextAccessionNumber());

        ((ObjectNode) order.get("sampleOrderItems")).remove("referringSiteId");

        MvcResult result = save(order, 400)
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleOrderItems')].defaultMessage")
                        .value(hasItem("At least one of Requesting Organization or Requestor contact is required.")))
                .andReturn();

        String body = result.getResponse().getContentAsString();

        assertTrue("The requester validation error must be returned",
                body.contains("At least one of Requesting Organization or Requestor contact is required."));

        assertFalse("An environmental order must not produce patient validation errors",
                body.contains("patientProperties"));

        assertEquals("A rejected environmental order must not create a sample", Integer.valueOf(0), sampleCount());
    }

    /**
     * OGC-777: the trap's lure, deployment window and storage temperature are kept
     * with the vector order and come back when the order is opened again. A
     * deployment end may be a date alone, and one before the start is kept as
     * typed; only the form warns.
     */
    @Test
    public void post_vectorOrderWithTrapDetails_keepsThemAndReturnsThemWithTheOrder() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = vectorOrder(labNo);
        ((ObjectNode) order.get("sampleOrderItems").get("environmentalFields")).put("vecLure", "  BG-Lure + CO2 ")
                .put("vecDeploymentStart", "2026-01-15T06:00").put("vecDeploymentEnd", "2026-01-13")
                .put("vecStorageTemperatureC", "-20.5");

        save(order, 200);

        String sampleId = sampleIdFor(labNo);
        assertEquals("BG-Lure + CO2", trapDetail(sampleId, "vecLure"));
        assertEquals("2026-01-15T06:00", trapDetail(sampleId, "vecDeploymentStart"));
        assertEquals("2026-01-13", trapDetail(sampleId, "vecDeploymentEnd"));
        assertEquals("-20.5", trapDetail(sampleId, "vecStorageTemperatureC"));
        mockMvc.perform(
                get("/rest/order/search").param("labNumber", labNo).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sampleOrderItems.environmentalFields.vecLure").value("BG-Lure + CO2"))
                .andExpect(
                        jsonPath("$.sampleOrderItems.environmentalFields.vecDeploymentStart").value("2026-01-15T06:00"))
                .andExpect(jsonPath("$.sampleOrderItems.environmentalFields.vecDeploymentEnd").value("2026-01-13"))
                .andExpect(jsonPath("$.sampleOrderItems.environmentalFields.vecStorageTemperatureC").value("-20.5"));
    }

    /**
     * OGC-777: the trap is one optional section of the vector order, so a later
     * save that blanks its trap type, traps or nights clears them, as it clears the
     * lure, and the effort they gave no longer counts. A save that leaves them out
     * keeps them.
     */
    @Test
    public void post_aLaterSaveOfAVectorOrder_clearsTheTrapFieldsItBlanks() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = vectorOrder(labNo);
        ((ObjectNode) order.get("sampleOrderItems").get("environmentalFields")).put("vecTrapTypeId", "9")
                .put("vecTrapCount", "4").put("vecTrapNights", "2").put("vecLure", "CO2");
        save(order, 200);
        String sampleId = sampleIdFor(labNo);

        ObjectNode resave = vectorOrder(labNo);
        resave.put("orderEntryOnly", true);
        resave.put("sampleXML", emptySampleManifest());
        resave.set("patientProperties", order.get("patientProperties"));
        ObjectNode resaveItems = (ObjectNode) resave.get("sampleOrderItems");
        resaveItems.put("sampleId", sampleId);
        save(resave, 200);
        assertEquals("9", trapDetail(sampleId, "vecTrapTypeId"));
        assertEquals("4", trapDetail(sampleId, "vecTrapCount"));
        assertEquals("2", trapDetail(sampleId, "vecTrapNights"));
        assertEquals("CO2", trapDetail(sampleId, "vecLure"));

        ((ObjectNode) resaveItems.get("environmentalFields")).put("vecTrapTypeId", "").put("vecTrapCount", "")
                .put("vecTrapNights", "").put("vecLure", "");
        save(resave, 200);
        assertEquals(0, trapDetailCount(sampleId, "vecLure"));
        assertEquals(0, trapDetailCount(sampleId, "vecTrapTypeId"));
        assertEquals(0, trapDetailCount(sampleId, "vecTrapCount"));
        assertEquals(0, trapDetailCount(sampleId, "vecTrapNights"));
    }

    /**
     * OGC-777: a lure longer than 200 characters, a deployment time that is not a
     * date and time, and a temperature that is not a number are refused before
     * anything is stored, each with its own message.
     */
    @Test
    public void post_vectorOrderWithTrapDetailsItCannotKeep_isRefusedNamingEach() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode order = vectorOrder(labNo);
        ((ObjectNode) order.get("sampleOrderItems").get("environmentalFields")).put("vecLure", "x".repeat(201))
                .put("vecDeploymentStart", "15/01/2026 06:00").put("vecStorageTemperatureC", "cold");

        save(order, 400)
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleOrderItems')].defaultMessage")
                        .value(hasItem("A lure can be at most 200 characters.")))
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleOrderItems')].defaultMessage")
                        .value(hasItem("The deployment time 15/01/2026 06:00 is not a date, or a date and time.")))
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleOrderItems')].defaultMessage")
                        .value(hasItem("The storage temperature cold is not a number.")));

        assertEquals("a refused order must not be stored", Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.sample WHERE accession_number = ?", Integer.class, labNo));
    }

    @Test
    public void post_withoutRememberSiteAndRequester_stillSaves() throws Exception {
        String labNo = nextAccessionNumber();

        ObjectNode order = clinicalOrder(labNo);

        ((ObjectNode) order.get("sampleOrderItems")).put("providerPersonId", "9005");

        MvcResult result = save(order, 200).andReturn();

        assertEquals("Omitting the optional remember flag must not prevent persistence", Integer.valueOf(1),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.sample " + "WHERE accession_number = ?",
                        Integer.class, labNo));

        assertEquals("The successful response must return the persisted accession number", labNo, JSON
                .readTree(result.getResponse().getContentAsString()).path("sampleOrderItems").path("labNo").asText());
    }

    @Test
    public void post_orderCarryingUnknownProperties_stillSaves() throws Exception {
        String labNo = nextAccessionNumber();

        ObjectNode order = clinicalOrder(labNo);
        order.put("someFrontendOnlyFlag", "whatever");

        MvcResult result = save(order, 200).andReturn();

        JsonNode response = JSON.readTree(result.getResponse().getContentAsString());

        assertFalse("Unknown frontend-only data must not be exposed by the API response",
                response.fieldNames().hasNext() && response.has("someFrontendOnlyFlag"));

        assertEquals("The order must still be persisted", Integer.valueOf(1), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.sample " + "WHERE accession_number = ?", Integer.class, labNo));

        assertEquals("The persisted order must retain the submitted accession number", labNo, jdbc.queryForObject(
                "SELECT accession_number FROM clinlims.sample " + "WHERE accession_number = ?", String.class, labNo));
    }

    /**
     * OGC-1239 B8: an order saved without a patient carries the recorded decision
     * and its reason, written with the order rather than after it.
     */
    @Test
    public void post_noPatientOrder_recordsTheDecisionWithTheOrder() throws Exception {
        String labNo = nextAccessionNumber();

        save(noPatientOrder(labNo), 200);

        assertEquals("the order must carry one no-patient decision, with its reason", "NO_PATIENT|MANUAL|Water sample",
                jdbc.queryForObject(
                        "SELECT override_type || '|' || reason_code || '|' || reason "
                                + "FROM clinlims.sample_order_override WHERE sample_id = ?::numeric",
                        String.class, sampleIdFor(labNo)));
    }

    /**
     * OGC-1239 B8: the decision used to be written after the order committed, and a
     * failure was only logged, leaving an order with no patient and no reason. A
     * decision that cannot be recorded now fails the save, visibly.
     */
    @Test
    public void post_noPatientOrder_whoseDecisionCannotBeRecorded_isNotSaved() throws Exception {
        String labNo = nextAccessionNumber();
        jdbc.execute("CREATE OR REPLACE FUNCTION clinlims.ogc1239_refuse_override() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION 'override refused by test'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER ogc1239_refuse_override BEFORE INSERT ON clinlims.sample_order_override "
                + "FOR EACH ROW EXECUTE FUNCTION clinlims.ogc1239_refuse_override()");
        try {
            MvcResult result = save(noPatientOrder(labNo), 500).andReturn();

            assertTrue("the failure must say why, not answer with a bare error",
                    result.getResponse().getContentAsString().contains("override refused by test"));
            assertEquals("the order must not be saved without its decision", Integer.valueOf(0), jdbc.queryForObject(
                    "SELECT count(*) FROM clinlims.sample WHERE accession_number = ?", Integer.class, labNo));
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS ogc1239_refuse_override ON clinlims.sample_order_override");
            jdbc.execute("DROP FUNCTION IF EXISTS clinlims.ogc1239_refuse_override()");
        }
    }

    /**
     * The order form says a patient on the order wins over a no-patient tick. The
     * save used to drop a new patient typed in with the tick and mark the order
     * patient-less; it now saves and links that patient and records no decision.
     */
    @Test
    public void post_orderNamingANewPatient_withTheNoPatientTick_savesThePatient() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode form = clinicalOrder(labNo);
        String nationalId = form.get("patientProperties").get("nationalId").asText();
        ObjectNode items = (ObjectNode) form.get("sampleOrderItems");
        items.put("noPatientOverride", true);
        items.put("noPatientReasonCode", "MANUAL");
        items.put("noPatientReason", "Ticked by mistake");

        save(form, 200);

        String sampleId = sampleIdFor(labNo);
        assertEquals("the patient typed in must be saved and linked to the order", nationalId,
                jdbc.queryForObject(
                        "SELECT p.national_id FROM clinlims.sample_human sh "
                                + "JOIN clinlims.patient p ON p.id = sh.patient_id WHERE sh.samp_id = ?::numeric",
                        String.class, sampleId));
        assertEquals("an order with a patient must not be marked patient-less", Integer.valueOf(0),
                jdbc.queryForObject("SELECT count(*) FROM clinlims.sample_order_override WHERE sample_id = ?::numeric",
                        Integer.class, sampleId));
    }

    /**
     * A test listed twice for one sample orders it once: the second listing is the
     * same test on the same specimen, not a second request for it (OGC-1745).
     */
    @Test
    public void post_aTestListedTwiceOnOneSample_isOrderedOnce() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode form = clinicalOrder(labNo);
        form.put("sampleXML", sampleManifest("1,1"));

        save(form, 200);

        assertEquals("the test listed twice must be ordered once on the sample", Integer.valueOf(1),
                jdbc.queryForObject(
                        "SELECT count(*) FROM clinlims.analysis a "
                                + "JOIN clinlims.sample_item si ON si.id = a.sampitem_id "
                                + "WHERE si.samp_id = ?::numeric AND a.test_id = 1",
                        Integer.class, sampleIdFor(labNo)));
    }

    /**
     * A sample whose unit is a name instead of a unit id is refused with a 400 that
     * names the unit. Prepare Samples' "Create new sample" sent "mL", which failed
     * the save with a bare HTTP 500 (OGC-1745).
     */
    @Test
    public void post_aSampleUnitThatIsNotAUnitId_isRefusedNamingIt() throws Exception {
        String labNo = nextAccessionNumber();
        ObjectNode form = clinicalOrder(labNo);
        form.put("sampleXML", sampleManifest("1", "mL"));

        save(form, 400).andExpect(jsonPath("$.fieldErrors[?(@.field == 'sampleXML')].defaultMessage")
                .value(hasItem("The unit mL is not a unit known to this laboratory. Choose the unit from the list")));

        assertEquals("a refused order must not be stored", Integer.valueOf(0), jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.sample WHERE accession_number = ?", Integer.class, labNo));
    }

    private ResultActions save(ObjectNode body, int expectedStatus) throws Exception {
        return save(JSON.writeValueAsString(body), expectedStatus);
    }

    private ResultActions save(String body, int expectedStatus) throws Exception {
        ResultActions actions = mockMvc.perform(post(ENDPOINT).session(session).contentType(MediaType.APPLICATION_JSON)
                .content(body).accept(MediaType.APPLICATION_JSON));

        MockHttpServletResponse response = actions.andReturn().getResponse();

        assertEquals("POST " + ENDPOINT + " answered " + response.getStatus() + "; body was: "
                + response.getContentAsString(), expectedStatus, response.getStatus());

        return actions;
    }

    private ObjectNode clinicalOrder(String labNo) {
        ObjectNode form = JSON.createObjectNode();

        form.put("currentDate", today);
        form.put("warning", false);
        form.put("orderEntryOnly", false);
        form.put("sampleXML", sampleManifest());

        ObjectNode items = form.putObject("sampleOrderItems");

        items.put("labNo", labNo);
        items.put("receivedDateForDisplay", today);
        items.put("receivedTime", "10:00");
        items.put("requestDate", today);
        items.put("referringSiteId", "1");

        ObjectNode patient = form.putObject("patientProperties");

        patient.put("currentDate", today);
        patient.put("patientUpdateStatus", "ADD");
        patient.put("lastName", "Tester");
        patient.put("firstName", "Ann");
        patient.put("gender", "F");
        patient.put("nationalId", "NID" + PATIENT_SEQUENCE.incrementAndGet());
        patient.put("birthDateForDisplay", DateUtil.formatDateAsText(new java.sql.Date(631152000000L)));

        return form;
    }

    /**
     * The same order tagged as an environmental collection, with the patient block
     * left blank the way the environmental form posts it. The block itself must
     * still be present — the save path reads {@code patientProperties} before it
     * ever looks at the workflow type — but every patient field it would normally
     * require (gender, names) is empty, which is exactly the validation noise the
     * environmental branch has to ignore.
     */
    private ObjectNode environmentalOrder(String labNo) {
        ObjectNode form = clinicalOrder(labNo);

        ObjectNode patient = (ObjectNode) form.get("patientProperties");

        patient.remove("lastName");
        patient.remove("firstName");
        patient.remove("nationalId");
        patient.put("gender", "");

        ObjectNode items = (ObjectNode) form.get("sampleOrderItems");

        items.putObject("environmentalFields").put("workflowType", "environmental");

        return form;
    }

    /** The environmental order, tagged as a vector collection. */
    private ObjectNode vectorOrder(String labNo) {
        ObjectNode form = environmentalOrder(labNo);
        ((ObjectNode) form.get("sampleOrderItems").get("environmentalFields")).put("workflowType", "vector");
        return form;
    }

    /** The value the order keeps for one of its trap details. */
    private String trapDetail(String sampleId, String typeName) {
        return jdbc.queryForObject("SELECT oh.value FROM clinlims.observation_history oh"
                + " JOIN clinlims.observation_history_type t ON t.id = oh.observation_history_type_id"
                + " WHERE oh.sample_id = ?::numeric AND t.type_name = ?", String.class, sampleId, typeName);
    }

    /** How many values the order keeps for one of its trap details. */
    private int trapDetailCount(String sampleId, String typeName) {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.observation_history oh"
                + " JOIN clinlims.observation_history_type t ON t.id = oh.observation_history_type_id"
                + " WHERE oh.sample_id = ?::numeric AND t.type_name = ?", Integer.class, sampleId, typeName);
    }

    /** The clinical order with its patient left out and the decision declared. */
    private ObjectNode noPatientOrder(String labNo) {
        ObjectNode form = clinicalOrder(labNo);

        ObjectNode patient = (ObjectNode) form.get("patientProperties");

        patient.removeAll();
        patient.put("currentDate", today);
        patient.put("patientUpdateStatus", "NO_ACTION");
        patient.put("gender", "");

        ObjectNode items = (ObjectNode) form.get("sampleOrderItems");

        items.put("noPatientOverride", true);
        items.put("noPatientReasonCode", "MANUAL");
        items.put("noPatientReason", "Water sample");

        return form;
    }

    private String sampleManifest() {
        return sampleManifest("1");
    }

    private String sampleManifest(String tests) {
        return sampleManifest(tests, "");
    }

    private String sampleManifest(String tests, String unit) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><samples requiredBy=''>"
                + "<sample sampleID='1' typeId='1' sampleItemId='' date='" + today + "' time='09:00'"
                + " collector='' collectionConditions='' quantity='' uom='" + unit + "' receivedDate=''"
                + " receivedTime=''" + " tests='" + tests
                + "' testSectionMap='' testSampleTypeMap='' panels='' rejected='false'"
                + " rejectReasonId='' initialConditionIds='' />" + "</samples>";
    }

    private String emptySampleManifest() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><samples requiredBy=''></samples>";
    }

    private String nextAccessionNumber() {
        return accessionNumbers.getNextAvailableAccessionNumber(null, true);
    }

    private String tomorrow() {
        return DateUtil.convertTimestampToStringDate(
                new java.sql.Timestamp(System.currentTimeMillis() + 24L * 60 * 60 * 1000));
    }

    /** The order's link to its referring site, organization 1. */
    private Map<String, Object> siteLink(String accessionNumber) {
        return jdbc.queryForMap("SELECT contact_phone, contact_fax, contact_email FROM clinlims.sample_requester"
                + " WHERE sample_id = ?::numeric AND requester_id = 1", sampleIdFor(accessionNumber));
    }

    private String siteLinkHistory(String accessionNumber) {
        return String.join("\n",
                jdbc.queryForList("SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h"
                        + " JOIN clinlims.reference_tables r ON r.id = h.reference_table"
                        + " JOIN clinlims.sample_requester sr ON sr.id = h.reference_id"
                        + " WHERE upper(r.name) = 'SAMPLE_REQUESTER' AND h.activity = 'U' AND sr.sample_id = ?::numeric"
                        + " AND sr.requester_id = 1", String.class, sampleIdFor(accessionNumber)));
    }

    /** Enter Order's save: the order and its requested test 1, no sample yet. */
    private ObjectNode orderEntryOnly(String labNo) {
        ObjectNode order = clinicalOrder(labNo);
        order.put("orderEntryOnly", true);
        order.put("sampleXML", emptySampleManifest());
        order.putArray("requestedSampleTypes").addObject().put("typeOfSampleId", "1").put("requestedTests", "1");
        return order;
    }

    private void clearPatientMessages() {
        jdbc.update("DELETE FROM clinlims.order_patient_message_event");
        jdbc.update("DELETE FROM clinlims.order_patient_message");
        jdbc.update("DELETE FROM clinlims.order_patient_message_asked");
    }

    private boolean markedAsMadeWithTheBlock(String sampleId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM clinlims.order_patient_message_asked WHERE sample_id = ?::numeric", Integer.class,
                sampleId) == 1;
    }

    private List<String> patientMessageRows(String sampleId) {
        return jdbc.queryForList(
                "SELECT test_id::text || ' sms=' || sms || ' email=' || email"
                        + " FROM clinlims.order_patient_message WHERE sample_id = ?::numeric ORDER BY test_id",
                String.class, sampleId);
    }

    private List<String> patientMessageEvents(String sampleId) {
        return jdbc.queryForList(
                "SELECT test_id::text || ' ' || channel || ' ' || CASE WHEN ticked THEN 'ticked'"
                        + " ELSE 'unticked' END || ' by ' || COALESCE(sys_user_id::text, '-')"
                        + " FROM clinlims.order_patient_message_event WHERE sample_id = ?::numeric ORDER BY id",
                String.class, sampleId);
    }

    private String sampleIdFor(String accessionNumber) {
        return jdbc.queryForObject("SELECT id::text FROM clinlims.sample " + "WHERE accession_number = ?", String.class,
                accessionNumber);
    }

    private Integer sampleCount() {
        return jdbc.queryForObject("SELECT count(*) FROM clinlims.sample", Integer.class);
    }

    private void ensureOrderStatuses() {
        String[][] statuses = { { "Test Entered", "ORDER" }, { "SampleEntered", "SAMPLE" },
                { "Sample Rejected", "SAMPLE" }, { "Not Tested", "ANALYSIS" }, { "Sample Rejected", "ANALYSIS" },
                { "Test Canceled", "ANALYSIS" } };

        int counter = 1;
        for (String[] status : statuses) {
            jdbc.update(
                    "INSERT INTO clinlims.status_of_sample " + "(id, name, status_type, is_active, display_key, "
                            + "description, code, lastupdated) "
                            + "SELECT nextval('clinlims.status_of_sample_seq'), ?, ?, 'Y', ?, ?, ?, " + "now() "
                            + "WHERE NOT EXISTS " + "(SELECT 1 FROM clinlims.status_of_sample "
                            + "WHERE name = ? AND status_type = ?)",
                    status[0], status[1], "status." + status[0].replace(' ', '.'), status[0], counter++, status[0],
                    status[1]);
        }

        statusService.refreshCache();
    }

    private long registeredPatientCount() {
        return jdbc.queryForObject("SELECT count(*) " + "FROM clinlims.patient p "
                + "JOIN clinlims.person pe ON p.person_id = pe.id " + "WHERE pe.last_name <> 'UNKNOWN_'", Long.class);
    }

    private MockHttpSession authenticatedSession() {
        UserDetails userDetails = User.withUsername("admin").password("N/A").authorities("ROLE_ADMIN", "ROLE_RESULTS")
                .build();

        SecurityContext securityContext = new SecurityContextImpl();

        securityContext.setAuthentication(
                new UsernamePasswordAuthenticationToken(userDetails, "N/A", userDetails.getAuthorities()));

        UserSessionData userSessionData = new UserSessionData();

        userSessionData.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));

        MockHttpSession httpSession = new MockHttpSession();

        httpSession.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, securityContext);

        httpSession.setAttribute(IActionConstants.USER_SESSION_DATA, userSessionData);

        return httpSession;
    }
}