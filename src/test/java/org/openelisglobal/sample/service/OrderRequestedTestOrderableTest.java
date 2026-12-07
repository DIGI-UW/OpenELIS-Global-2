package org.openelisglobal.sample.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.sql.Date;
import java.util.List;
import org.junit.Before;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.services.SampleAddService;
import org.openelisglobal.microbiology.fixture.MicrobiologyTestFixtures;
import org.openelisglobal.patient.action.bean.PatientManagementInfo;
import org.openelisglobal.patient.valueholder.Patient;
import org.openelisglobal.sample.action.util.SamplePatientUpdateData;
import org.openelisglobal.sample.form.SamplePatientEntryForm;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.sampletyperequest.dto.SampleTypeRequestDTO;
import org.openelisglobal.sampletyperequest.service.SampleTypeRequestService;
import org.openelisglobal.sampletyperequest.valueholder.SampleTypeRequest;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestNotOrderableException;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.test.valueholder.Test;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * OGC-1415 on Enter Order: a test the user asks for that can no longer be
 * ordered is refused on the save, while a panel's members that cannot be
 * ordered are left out as before, so re-saving an order with such a panel keeps
 * working.
 */
@Transactional
public class OrderRequestedTestOrderableTest extends BaseWebContextSensitiveTest {

    @Autowired
    private MicrobiologyTestFixtures fixtures;
    @Autowired
    private SamplePatientEntryService samplePatientEntryService;
    @Autowired
    private SampleTypeRequestService sampleTypeRequestService;
    @Autowired
    private AnalysisService analysisService;
    @Autowired
    private TestService testService;
    @Autowired
    private SampleService sampleService;

    private String userId;
    private Patient patient;
    private TypeOfSample sampleType;
    private SampleItem item;
    private Sample sample;
    private Test ordered;
    private Test inactive;
    private Analysis orderedAnalysis;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        fixtures.ensureRequiredWorkflowStatuses();
        userId = fixtures.defaultUserId();
        patient = fixtures.createPatient("ORQ");
        sampleType = fixtures.getOrCreateActiveSampleType();
        item = fixtures.createSampleWithSampleItem("ORQ");
        sample = item.getSample();
        ordered = orderableTest();
        inactive = orderableTest();
        switchOff(inactive);
        orderedAnalysis = fixtures.createAnalysis(item, ordered);

        save(requested(null, ids(ordered), ""));
        SampleTypeRequest request = sampleTypeRequestService.getPendingRequestsBySampleId(sample.getId()).getFirst();
        sampleTypeRequestService.fulfillRequest(request.getId(), item.getId());
    }

    @org.junit.Test
    public void aCollectedOrderWithAPanelWhoseMemberCannotBeOrderedStillSaves() {
        String panelId = panel(ordered, inactive);

        save(requested(item.getId(), ids(ordered), panelId));

        assertNull("the member that cannot be ordered is left out",
                analysisService.getAnalysisBySampleItemAndTest(item.getId(), inactive.getId()));
        assertEquals(orderedAnalysis.getId(),
                analysisService.getAnalysisBySampleItemAndTest(item.getId(), ordered.getId()).getId());
    }

    @org.junit.Test
    public void aTestAddedByItselfToACollectedSpecimenThatCannotBeOrderedIsRefused() {
        String message = refusal(requested(item.getId(), ids(ordered, inactive), ""));

        assertTrue(message, message.contains(testName(inactive)));
        assertTrue(message, message.contains("the test is inactive"));
    }

    @org.junit.Test
    public void aTestRequestedOnEnterOrderThatCannotBeOrderedIsRefusedThere() {
        sample = fixtures.createSampleWithSampleItem("ORQ2").getSample();

        String message = refusal(requested(null, ids(inactive), ""));

        assertTrue(message, message.contains(testName(inactive)));
        assertTrue(sampleTypeRequestService.getPendingRequestsBySampleId(sample.getId()).isEmpty());
    }

    @org.junit.Test
    public void aTestAlreadyRequestedKeepsItsPlaceWhenTheOrderIsSavedAgain() {
        sample = fixtures.createSampleWithSampleItem("ORQ3").getSample();
        Test later = orderableTest();
        save(requested(null, ids(later), ""));
        switchOff(later);

        save(requested(null, ids(later), ""));

        List<SampleTypeRequest> pending = sampleTypeRequestService.getPendingRequestsBySampleId(sample.getId());
        assertEquals(1, pending.size());
        assertEquals(later.getId(), pending.getFirst().getRequestedTests());
    }

    private void switchOff(Test test) {
        Test current = testService.get(test.getId());
        current.setIsActive("N");
        current.setSysUserId(userId);
        testService.update(current);
    }

    private String refusal(SampleTypeRequestDTO requested) {
        try {
            save(requested);
        } catch (TestNotOrderableException e) {
            return e.getMessage();
        }
        fail("the order was saved with a test that can no longer be ordered");
        return null;
    }

    private String testName(Test test) {
        return TestServiceImpl.getUserLocalizedTestName(testService.get(test.getId()));
    }

    private Test orderableTest() {
        Test test = fixtures.createCatalogTest();
        test.setTestSection(fixtures.createLabUnit());
        testService.update(test);
        return test;
    }

    private String panel(Test... members) {
        Long localizationId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.localization_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.localization (id, description) VALUES (?, 'ORQ panel')",
                localizationId);
        Long panelId = jdbcTemplate.queryForObject("SELECT nextval('clinlims.panel_seq')", Long.class);
        jdbcTemplate.update("INSERT INTO clinlims.panel (id, name, description, is_active, name_localization_id)"
                + " VALUES (?, ?, 'ORQ panel', 'Y', ?)", panelId, "ORQ panel " + panelId, localizationId);
        for (Test member : members) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.panel_item (id, panel_id, test_id)"
                            + " VALUES (nextval('clinlims.panel_item_seq'), ?, ?)",
                    panelId, Long.valueOf(member.getId()));
        }
        return String.valueOf(panelId);
    }

    private static String ids(Test... tests) {
        return String.join(",", java.util.Arrays.stream(tests).map(Test::getId).toList());
    }

    private SampleTypeRequestDTO requested(String sampleItemId, String testIds, String panelIds) {
        SampleTypeRequestDTO requested = new SampleTypeRequestDTO();
        requested.setTypeOfSampleId(sampleType.getId());
        requested.setSampleItemId(sampleItemId);
        requested.setRequestedTests(testIds);
        requested.setRequestedPanels(panelIds);
        return requested;
    }

    private void save(SampleTypeRequestDTO requested) {
        sample = sampleService.get(sample.getId());
        SamplePatientEntryForm form = new SamplePatientEntryForm();
        form.setRequestedSampleTypes(List.of(requested));
        SampleAddService sampleAddService = new SampleAddService("<samples></samples>", userId, sample, "");
        SamplePatientUpdateData updateData = new SamplePatientUpdateData(userId);
        updateData.setSample(sample);
        updateData.setSampleAddService(sampleAddService);
        updateData.setSampleItemsTests(sampleAddService.createSampleTestCollection());
        sample.setEnteredDate(new Date(System.currentTimeMillis()));

        PatientManagementInfo patientInfo = new PatientManagementInfo();
        patientInfo.setPatientPK(patient.getId());
        form.setPatientProperties(patientInfo);

        samplePatientEntryService.persistData(updateData, SpringContext.getBean(PatientManagementUpdate.class),
                patientInfo, form, new MockHttpServletRequest());
    }
}
