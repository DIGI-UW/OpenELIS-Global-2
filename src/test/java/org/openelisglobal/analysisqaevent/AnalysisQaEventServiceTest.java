package org.openelisglobal.analysisqaevent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.analysisqaevent.service.AnalysisQaEventService;
import org.openelisglobal.analysisqaevent.valueholder.AnalysisQaEvent;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.qaevent.valueholder.QaEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public class AnalysisQaEventServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private AnalysisQaEventService analysisQaEventService;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private DataSource dataSource;

    private List<AnalysisQaEvent> analysisQaEventList;
    private Map<String, Object> propertyValues;
    private List<String> orderProperties;
    private static int NUMBER_OF_PAGES = 1;

    @Before
    public void setUp() throws Exception {

        // TODO: I noticed there is a column named "lastupdated" in the DB
        // but its nit registered as a field in the Entity
        executeDataSetWithStateManagement("testdata/analysis-qa-event.xml");

        propertyValues = new HashMap<>();
        propertyValues.put("completedDate", Date.valueOf("2025-06-23"));

        orderProperties = new ArrayList<>();
        orderProperties.add("completedDate");
    }

    @Test
    public void getAllEvents_ShouldReturnAListOfAnalysisQaEvents() {
        analysisQaEventList = analysisQaEventService.getAll();
        assertNotNull(analysisQaEventList);
        assertEquals(3, analysisQaEventList.size());
        assertEquals("1", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllMatching_ShouldReturnMatchingAnalysisQaEvents_UsingPropertyName() {
        analysisQaEventList = analysisQaEventService.getAllMatching("completedDate", Date.valueOf("2025-06-23"));
        assertNotNull(analysisQaEventList);
        assertEquals(2, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllMatching_ShouldReturnMatchingAnalysisQaEvents_UsingMap() {
        analysisQaEventList = analysisQaEventService.getAllMatching(propertyValues);
        assertNotNull(analysisQaEventList);
        assertEquals(2, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllOrdered_ShouldReturnOrderedAnalysisQaEvents_UsingOrderProperty() {
        analysisQaEventList = analysisQaEventService.getAllOrdered("completedDate", false);
        assertNotNull(analysisQaEventList);
        assertEquals(3, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllOrdered_ShouldReturnOrderedAnalysisQaEvents_UsingList() {
        analysisQaEventList = analysisQaEventService.getAllOrdered(orderProperties, false);
        assertNotNull(analysisQaEventList);
        assertEquals(3, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllMatchingOrdered_ShouldReturnAllMatchingOrderedAnalysisQaEvents_UsingPropertyName() {
        analysisQaEventList = analysisQaEventService.getAllMatchingOrdered("completedDate", Date.valueOf("2025-06-23"),
                "completedDate", false);
        assertNotNull(analysisQaEventList);
        assertEquals(2, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllMatchingOrdered_ShouldReturnAllMatchingOrderedAnalysisQaEvents_UsingList() {
        analysisQaEventList = analysisQaEventService.getAllMatchingOrdered("completedDate", Date.valueOf("2025-06-23"),
                orderProperties, false);
        assertNotNull(analysisQaEventList);
        assertEquals(2, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllMatchingOrdered_ShouldReturnAllMatchingOrderedAnalysisQaEvents_UsingMap() {
        analysisQaEventList = analysisQaEventService.getAllMatchingOrdered(propertyValues, "completedDate", false);
        assertNotNull(analysisQaEventList);
        assertEquals(2, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getAllMatchingOrdered_ShouldReturnAllMatchingOrderedAnalysisQaEvents_UsingMapAndList() {
        analysisQaEventList = analysisQaEventService.getAllMatchingOrdered(propertyValues, orderProperties, false);
        assertNotNull(analysisQaEventList);
        assertEquals(2, analysisQaEventList.size());
        assertEquals("2", analysisQaEventList.get(0).getId());
    }

    @Test
    public void getPage_ShouldReturnAPageOfResults_UsingPageNumber() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getPage(1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getMatchingPage_ShouldReturnAPageOfResults_UsingPropertyNameAndValue() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getMatchingPage("completedDate", Date.valueOf("2025-06-23"), 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getMatchingPage_ShouldReturnAPageOfResults_UsingMap() {
        analysisQaEventList = analysisQaEventService.getMatchingPage(propertyValues, 1);
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getOrderedPage_ShouldReturnAPageOfResults_OrderProperty() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getOrderedPage("completedDate", false, 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getOrderedPage_ShouldReturnAPageOfResults_UsingList() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getOrderedPage(orderProperties, false, 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getOrderedPage_ShouldReturnAPageOfResults_UsingPropertyNameAndValue() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getMatchingOrderedPage("completedDate", Date.valueOf("2025-06-23"),
                "completedDate", true, 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getMatchingOrderedPage_ShouldReturnAPageOfResults_UsingList() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getMatchingOrderedPage("completedDate", Date.valueOf("2025-06-23"),
                orderProperties, false, 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getMatchingOrderedPage_ShouldReturnAPageOfResults_UsingMap() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getMatchingOrderedPage(propertyValues, "completedDate", false, 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void getMatchingOrderedPage_ShouldReturnAPageOfResults_UsingMapAndList() {
        NUMBER_OF_PAGES = Integer
                .parseInt(ConfigurationProperties.getInstance().getPropertyValue("page.defaultPageSize"));
        analysisQaEventList = analysisQaEventService.getMatchingOrderedPage(propertyValues, orderProperties, false, 1);
        assertTrue(NUMBER_OF_PAGES >= analysisQaEventList.size());
    }

    @Test
    public void updateAnalysisQaEvent_ShouldReturnUpdatedAnalysisQaEvent() {
        AnalysisQaEvent analysisQaEvent = analysisQaEventService.getAll().get(0);
        analysisQaEvent.setLastupdated(Timestamp.valueOf("2025-06-24 11:30:00"));
        AnalysisQaEvent updatedAnalysisQaEvent = analysisQaEventService.update(analysisQaEvent);
        assertNotNull(updatedAnalysisQaEvent);
        assertEquals(Timestamp.valueOf("2025-06-24 11:30:00"), updatedAnalysisQaEvent.getLastupdated());
    }

    @Test
    public void deleteAnalysisQaEvent_ShouldDeleteAnalysisQaEventPassedAsParameter() {
        AnalysisQaEvent analysisQaEvent = analysisQaEventService.getAll().get(0);
        analysisQaEventService.delete(analysisQaEvent);
        List<AnalysisQaEvent> deletedAnalysisQaEvent = analysisQaEventService.getAll();
        assertEquals(2, deletedAnalysisQaEvent.size());
    }

    @Test
    public void deleteAllAnalysisQaEvent_ShouldDeleteAllAnalysisQaEvent() {
        analysisQaEventService.deleteAll(analysisQaEventService.getAll());
        List<AnalysisQaEvent> delectedAnalysisQaEvent = analysisQaEventService.getAll();
        assertNotNull(delectedAnalysisQaEvent);
        assertEquals(0, delectedAnalysisQaEvent.size());
    }

    @Test
    public void insert_ShouldGenerateIdAndPersistAnalysisAndQaEventJoinColumns() {
        AnalysisQaEvent analysisQaEvent = new AnalysisQaEvent();
        analysisQaEvent.setAnalysis(entityManager.getReference(Analysis.class, "201"));
        analysisQaEvent.setQaEvent(entityManager.getReference(QaEvent.class, "101"));
        analysisQaEvent.setCompletedDate(Date.valueOf("2025-07-01"));
        analysisQaEvent.setSysUserId("1");

        String id = analysisQaEventService.insert(analysisQaEvent);

        assertNotNull(id);
        assertTrue(Integer.parseInt(id) > 3);
        AnalysisQaEvent reloaded = analysisQaEventService.get(id);
        assertEquals("2025-07-01", new Date(reloaded.getCompletedDate().getTime()).toString());
        Map<String, Object> row = new JdbcTemplate(dataSource).queryForMap(
                "SELECT analysis_id, qa_event_id FROM clinlims.analysis_qaevent WHERE id = ?", Integer.parseInt(id));
        assertEquals(201, ((Number) row.get("analysis_id")).intValue());
        assertEquals(101, ((Number) row.get("qa_event_id")).intValue());
    }
}
