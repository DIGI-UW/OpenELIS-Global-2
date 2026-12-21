package org.openelisglobal.testconfiguration.action;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.testconfiguration.action.TestAddControllerUtills.SampleTypeListAndTestOrder;
import org.openelisglobal.testconfiguration.action.TestAddControllerUtills.TestAddParams;
import org.openelisglobal.testconfiguration.controller.TestAddController;
import org.openelisglobal.testconfiguration.controller.TestAddController.TestSet;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultService;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl.ResultType;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

public class TestAddSampleTypeActiveTest {

    private static final String ALPHA_TYPE_ID = "5";

    private Object originalFactory;
    private Map<ResultType, String> originalResultTypeIds;
    private TypeOfSampleService typeOfSampleService;
    private TestSectionService testSectionService;
    private TestAddControllerUtills utills;
    private TestAddController controller;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalResultTypeIds = new EnumMap<>(ResultType.class);
        int idx = 1;
        for (ResultType rt : ResultType.values()) {
            originalResultTypeIds.put(rt, (String) ReflectionTestUtils.getField(rt, "id"));
            ReflectionTestUtils.setField(rt, "id", String.valueOf(idx++));
        }
        ReflectionTestUtils.setField(ResultType.ALPHA, "id", ALPHA_TYPE_ID);

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        TypeOfTestResultService typeOfTestResultService = mock(TypeOfTestResultService.class);
        when(factory.getBean(TypeOfTestResultService.class)).thenReturn(typeOfTestResultService);
        when(typeOfTestResultService.getResultTypeById(ALPHA_TYPE_ID)).thenReturn(ResultType.ALPHA);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        typeOfSampleService = mock(TypeOfSampleService.class);
        testSectionService = mock(TestSectionService.class);
        TestSection section = new TestSection();
        section.setId("10");
        when(testSectionService.get("10")).thenReturn(section);

        controller = new TestAddController();
        ReflectionTestUtils.setField(controller, "typeOfSampleService", typeOfSampleService);
        ReflectionTestUtils.setField(controller, "testSectionService", testSectionService);

        utills = new TestAddControllerUtills();
        ReflectionTestUtils.setField(utills, "typeOfSampleService", typeOfSampleService);
        ReflectionTestUtils.setField(utills, "testSectionService", testSectionService);
        ReflectionTestUtils.setField(utills, "testAddController", controller);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        for (Map.Entry<ResultType, String> entry : originalResultTypeIds.entrySet()) {
            ReflectionTestUtils.setField(entry.getKey(), "id", entry.getValue());
        }
    }

    @Test
    public void utills_creatingInactiveTestPreservesActiveSampleType() {
        TypeOfSample activeSampleType = sampleType("1", true);
        when(typeOfSampleService.getTypeOfSampleById("1")).thenReturn(activeSampleType);

        List<TestSet> sets = utills.createTestSets(params("1", "N"));

        assertEquals(1, sets.size());
        assertTrue("Creating an inactive test must not deactivate an active sample type",
                sets.get(0).typeOfSample.isActive());
    }

    @Test
    public void utills_creatingActiveTestActivatesInactiveSampleType() {
        TypeOfSample inactiveSampleType = sampleType("2", false);
        when(typeOfSampleService.getTypeOfSampleById("2")).thenReturn(inactiveSampleType);

        List<TestSet> sets = utills.createTestSets(params("2", "Y"));

        assertEquals(1, sets.size());
        assertTrue(sets.get(0).typeOfSample.isActive());
    }

    @Test
    public void utills_creatingInactiveTestKeepsInactiveSampleTypeInactive() {
        TypeOfSample inactiveSampleType = sampleType("3", false);
        when(typeOfSampleService.getTypeOfSampleById("3")).thenReturn(inactiveSampleType);

        List<TestSet> sets = utills.createTestSets(params("3", "N"));

        assertEquals(1, sets.size());
        assertFalse(sets.get(0).typeOfSample.isActive());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void controller_creatingInactiveTestPreservesActiveSampleType() {
        TypeOfSample activeSampleType = sampleType("1", true);
        when(typeOfSampleService.getTypeOfSampleById("1")).thenReturn(activeSampleType);

        List<TestSet> sets = ReflectionTestUtils.invokeMethod(controller, "createTestSets", controllerParams("1", "N"));

        assertEquals(1, sets.size());
        assertTrue("Creating an inactive test must not deactivate an active sample type",
                sets.get(0).typeOfSample.isActive());
    }

    private TypeOfSample sampleType(String id, boolean active) {
        TypeOfSample sampleType = new TypeOfSample();
        sampleType.setId(id);
        sampleType.setDescription("Serum");
        sampleType.setActive(active);
        return sampleType;
    }

    private TestAddParams params(String sampleTypeId, String active) {
        TestAddParams p = utills.new TestAddParams();
        p.testNameEnglish = "Draft Test";
        p.testSectionId = "10";
        p.resultTypeId = ALPHA_TYPE_ID;
        p.active = active;
        p.orderable = "Y";
        p.notifyResults = "N";
        p.inLabOnly = "N";
        p.antimicrobialResistance = "N";
        SampleTypeListAndTestOrder order = utills.new SampleTypeListAndTestOrder();
        order.sampleTypeId = sampleTypeId;
        order.orderedTests = new ArrayList<>(List.of("0"));
        p.sampleList = new ArrayList<>(List.of(order));
        p.panelList = new ArrayList<>();
        return p;
    }

    private TestAddController.TestAddParams controllerParams(String sampleTypeId, String active) {
        TestAddController.TestAddParams p = controller.new TestAddParams();
        ReflectionTestUtils.setField(p, "testNameEnglish", "Draft Test");
        ReflectionTestUtils.setField(p, "testSectionId", "10");
        ReflectionTestUtils.setField(p, "resultTypeId", ALPHA_TYPE_ID);
        ReflectionTestUtils.setField(p, "active", active);
        ReflectionTestUtils.setField(p, "orderable", "Y");
        ReflectionTestUtils.setField(p, "notifyResults", "N");
        ReflectionTestUtils.setField(p, "inLabOnly", "N");
        ReflectionTestUtils.setField(p, "antimicrobialResistance", "N");
        TestAddController.SampleTypeListAndTestOrder order = controller.new SampleTypeListAndTestOrder();
        ReflectionTestUtils.setField(order, "sampleTypeId", sampleTypeId);
        ReflectionTestUtils.setField(order, "orderedTests", new ArrayList<>(List.of("0")));
        ReflectionTestUtils.setField(p, "sampleList", new ArrayList<>(List.of(order)));
        ReflectionTestUtils.setField(p, "panelList", new ArrayList<>());
        return p;
    }
}
