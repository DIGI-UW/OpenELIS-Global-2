package org.openelisglobal.microbiology;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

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

        assertTrue(form.purposeOptions.contains("CONFIRMATORY_TESTING"));
        assertTrue(form.purposeOptions.contains("OUTREACH_CLINIC"));
        assertFalse(form.purposeOptions.contains("SCREENING"));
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
                Map.of("DIAGNOSTIC", purposes.surveillanceUse("DIAGNOSTIC"), "TREATMENT_FOLLOW_UP",
                        purposes.surveillanceUse("TREATMENT_FOLLOW_UP"), "SCREENING",
                        purposes.surveillanceUse("SCREENING"), "SURVEY_OR_STUDY",
                        purposes.surveillanceUse("SURVEY_OR_STUDY"), "EQA_PROFICIENCY",
                        purposes.surveillanceUse("EQA_PROFICIENCY"), "CONFIRMATORY_TESTING",
                        purposes.surveillanceUse("CONFIRMATORY_TESTING"), "OUTBREAK_INVESTIGATION",
                        purposes.surveillanceUse("OUTBREAK_INVESTIGATION")));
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
}
