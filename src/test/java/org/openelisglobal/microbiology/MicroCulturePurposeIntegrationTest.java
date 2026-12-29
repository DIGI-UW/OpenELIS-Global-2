package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.microbiology.dao.MicroCaseActivityDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.microbiology.form.MicroCaseContextRequestForm;
import org.openelisglobal.microbiology.form.MicroCaseShellForm;
import org.openelisglobal.microbiology.form.MicroCulturePurposeOptionForm;
import org.openelisglobal.microbiology.service.MicroCaseContextService;
import org.openelisglobal.microbiology.service.MicroCulturePurposeConfigurationHandler;
import org.openelisglobal.microbiology.service.MicroCulturePurposeService;
import org.openelisglobal.microbiology.service.MicroOrderRoutingService;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class MicroCulturePurposeIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String OUTREACH_ADDED_AND_SCREENING_RETIRED = "code,displayName,environmental,surveillanceUse,"
            + "sortOrder,isActive\nOUTREACH_CLINIC,Outreach clinic,false,INCLUDE,70,Y\n"
            + "SCREENING,Screening,false,SCREENING,20,N\n";

    @PersistenceContext
    private EntityManager em;
    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private SampleService orders;
    @Autowired
    private MicroOrderRoutingService routing;
    @Autowired
    private MicroCaseDAO cases;
    @Autowired
    private MicroCaseActivityDAO activities;
    @Autowired
    private MicroCaseContextService context;
    @Autowired
    private MicroCulturePurposeConfigurationHandler purposeConfiguration;
    @Autowired
    private MicroCulturePurposeService purposes;

    private void configure(String csv) throws Exception {
        purposeConfiguration.processConfiguration(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                "purposes.csv");
        em.flush();
    }

    @Test
    public void caseInfoOffersThePurposesTheLabConfigured() throws Exception {
        configure(OUTREACH_ADDED_AND_SCREENING_RETIRED);
        MicroCase c = clinicalCase();

        var form = new MicroCaseShellForm();
        context.compile(c, form);

        var codes = form.purposes.stream().map(MicroCulturePurposeOptionForm::code).toList();
        assertTrue(codes.contains("CONFIRMATORY_TESTING"));
        assertTrue(codes.contains("OUTREACH_CLINIC"));
        assertFalse(codes.contains("SCREENING"));
        assertTrue(
                form.purposes.contains(new MicroCulturePurposeOptionForm("OUTREACH_CLINIC", "Outreach clinic", null)));
        assertTrue(form.purposes.contains(new MicroCulturePurposeOptionForm("CONFIRMATORY_TESTING",
                "Confirmatory testing", "microbiology.case.purpose.CONFIRMATORY_TESTING")));
    }

    @Test
    public void aPurposeTheLabAddedIsSavedAndARetiredOneIsRefused() throws Exception {
        configure(OUTREACH_ADDED_AND_SCREENING_RETIRED);
        MicroCase c = clinicalCase();
        String actor = fixtures.createScenarioActor();

        context.update(c.getId(), request("OUTREACH_CLINIC"), actor);
        em.flush();

        assertEquals("OUTREACH_CLINIC", cases.get(c.getId()).orElseThrow().getCulturePurpose());
        assertTrue(activities.getByCaseId(c.getId()).stream()
                .anyMatch(a -> "CULTURE_PURPOSE_CHANGED".equals(a.getActivityType())
                        && a.getStructuredData().contains("OUTREACH_CLINIC")));
        var refused = assertThrows(IllegalArgumentException.class,
                () -> context.update(c.getId(), request("SCREENING"), actor));
        assertEquals("MICROBIOLOGY_CASE_PURPOSE_INVALID", refused.getMessage());
    }

    @Test
    public void theSeededPurposesKeepTodaysSurveillanceUseAndConfirmatoryTestingIsTagged() {
        assertEquals(
                Map.of("DIAGNOSTIC", "INCLUDE", "TREATMENT_FOLLOW_UP", "INCLUDE", "SCREENING", "SCREENING",
                        "SURVEY_OR_STUDY", "SURVEY", "EQA_PROFICIENCY", "EXCLUDE", "CONFIRMATORY_TESTING",
                        "INCLUDE_TAGGED", "OUTBREAK_INVESTIGATION", "INCLUDE"),
                purposes.surveillanceUses().entrySet().stream()
                        .filter(use -> java.util.List
                                .of("DIAGNOSTIC", "TREATMENT_FOLLOW_UP", "SCREENING", "SURVEY_OR_STUDY",
                                        "EQA_PROFICIENCY", "CONFIRMATORY_TESTING", "OUTBREAK_INVESTIGATION")
                                .contains(use.getKey()))
                        .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    private static MicroCaseContextRequestForm request(String purpose) {
        var request = new MicroCaseContextRequestForm();
        request.culturePurpose = purpose;
        return request;
    }

    private MicroCase clinicalCase() {
        String actor = fixtures.createScenarioActor();
        var order = new Sample();
        order.setAccessionNumber("CP-" + UUID.randomUUID().toString().substring(0, 12));
        order.setEnteredDate(Date.valueOf("2026-01-02"));
        order.setStatusId(fixtures.ensureSampleEnteredStatus());
        order.setSysUserId(actor);
        orders.insert(order);
        var test = em.find(org.openelisglobal.test.valueholder.Test.class, fixtures.createCatalogTest().getId());
        test.setTestSection(fixtures.createLabUnit());
        test.setOpensMicrobiologyCase(true);
        test.setMicrobiologyCaseRole("DIRECT");
        var request = new SampleTypeRequest();
        request.setSample(order);
        request.setTypeOfSample(fixtures.getOrCreateActiveSampleType());
        request.setRequestedTests(test.getId());
        request.setCreatedDate(Timestamp.valueOf("2026-01-02 10:00:00"));
        em.persist(request);
        em.flush();
        routing.routeOrder(order, actor);
        em.flush();
        return cases.getByOrder(order.getId()).getFirst();
    }

    private static final String ADMIN_PURPOSES = "/rest/microbiology/admin/reference/culture-purposes";

    private UserSessionData administrator() {
        var session = new UserSessionData();
        session.setSytemUserId(Integer.parseInt(fixtures.createScenarioActor()));
        return session;
    }

    private String purpose(String code, String name) {
        return "{\"code\":\"" + code + "\",\"displayName\":\"" + name
                + "\",\"environmental\":false,\"surveillanceUse\":\"INCLUDE\",\"sortOrder\":60,\"active\":true}";
    }

    private MicroCulturePurposeOptionForm choice(String code) {
        return purposes.choices(false, code).stream().filter(c -> c.code().equals(code)).findFirst().orElseThrow();
    }

    @Test
    public void anAdministratorAddsRenamesAndDeactivatesACulturePurpose() throws Exception {
        var session = administrator();
        String created = mockMvc
                .perform(post(ADMIN_PURPOSES).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                        .contentType(MediaType.APPLICATION_JSON).content(purpose("OUTREACH_CLINIC", "Outreach clinic")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        assertTrue(purposes.options(false).contains("OUTREACH_CLINIC"));

        mockMvc.perform(put(ADMIN_PURPOSES + "/" + id).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                .contentType(MediaType.APPLICATION_JSON).content(purpose("OUTREACH_CLINIC", "Outreach visit")))
                .andExpect(status().isOk());
        assertEquals("Outreach visit", choice("OUTREACH_CLINIC").displayName());

        mockMvc.perform(patch(ADMIN_PURPOSES + "/" + id + "/active").param("active", "false")
                .requestAttr(IActionConstants.USER_SESSION_DATA, session)).andExpect(status().isOk());
        assertFalse(purposes.options(false).contains("OUTREACH_CLINIC"));
        mockMvc.perform(
                get(ADMIN_PURPOSES).param("q", "OUTREACH").requestAttr(IActionConstants.USER_SESSION_DATA, session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].code").value("OUTREACH_CLINIC"))
                .andExpect(jsonPath("$.rows[0].active").value(false));
    }

    @Test
    public void renamingASeededPurposeShowsTheNewNameRatherThanItsTranslatedLabel() throws Exception {
        var session = administrator();
        String rows = mockMvc.perform(
                get(ADMIN_PURPOSES).param("q", "DIAGNOSTIC").requestAttr(IActionConstants.USER_SESSION_DATA, session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(rows, "$.rows[0].id");

        mockMvc.perform(put(ADMIN_PURPOSES + "/" + id).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                .contentType(MediaType.APPLICATION_JSON).content(purpose("DIAGNOSTIC", "Clinical diagnosis")))
                .andExpect(status().isOk());

        assertEquals(new MicroCulturePurposeOptionForm("DIAGNOSTIC", "Clinical diagnosis", null), choice("DIAGNOSTIC"));
    }

    @Test
    public void aNewPurposeNeedsAnUnusedWellFormedCode() throws Exception {
        var session = administrator();
        mockMvc.perform(post(ADMIN_PURPOSES).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                .contentType(MediaType.APPLICATION_JSON).content(purpose("DIAGNOSTIC", "Another diagnostic")))
                .andExpect(status().isConflict());
        mockMvc.perform(post(ADMIN_PURPOSES).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                .contentType(MediaType.APPLICATION_JSON).content(purpose("bad code", "Bad")))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void thePurposeNewCasesDefaultToCannotBeMadeUnavailable() throws Exception {
        var session = administrator();
        for (String code : new String[] { "DIAGNOSTIC", "ROUTINE_MONITORING" }) {
            String rows = mockMvc.perform(
                    get(ADMIN_PURPOSES).param("q", code).requestAttr(IActionConstants.USER_SESSION_DATA, session))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            String id = com.jayway.jsonpath.JsonPath.read(rows, "$.rows[0].id");

            mockMvc.perform(patch(ADMIN_PURPOSES + "/" + id + "/active").param("active", "false")
                    .requestAttr(IActionConstants.USER_SESSION_DATA, session)).andExpect(status().isBadRequest());
            mockMvc.perform(put(ADMIN_PURPOSES + "/" + id).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(purpose(code, "Default").replace("\"active\":true", "\"active\":false")))
                    .andExpect(status().isBadRequest());
        }
        assertTrue(purposes.options(false).contains("DIAGNOSTIC"));
        assertTrue(purposes.options(true).contains("ROUTINE_MONITORING"));
    }

    @Test
    public void thePurposeListSortsByNameEitherWay() throws Exception {
        var session = administrator();
        for (String sort : new String[] { "name", "name-desc" }) {
            String rows = mockMvc.perform(
                    get(ADMIN_PURPOSES).param("sort", sort).requestAttr(IActionConstants.USER_SESSION_DATA, session))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            java.util.List<String> names = com.jayway.jsonpath.JsonPath.read(rows, "$.rows[*].displayName");
            var expected = new java.util.ArrayList<>(names);
            expected.sort(String.CASE_INSENSITIVE_ORDER);
            if (sort.equals("name-desc"))
                java.util.Collections.reverse(expected);
            assertEquals(expected, names);
        }
    }

    @Test
    public void aPurposeSaysHowManyCasesUseIt() throws Exception {
        var session = administrator();
        String created = mockMvc
                .perform(post(ADMIN_PURPOSES).requestAttr(IActionConstants.USER_SESSION_DATA, session)
                        .contentType(MediaType.APPLICATION_JSON).content(purpose("OUTREACH_CLINIC", "Outreach clinic")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        context.update(clinicalCase().getId(), request("OUTREACH_CLINIC"), fixtures.createScenarioActor());
        em.flush();

        mockMvc.perform(get(ADMIN_PURPOSES + "/" + id).requestAttr(IActionConstants.USER_SESSION_DATA, session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.referenceCount").value(1));
    }
}
