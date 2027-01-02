package org.openelisglobal.dataexchange.aggregatereporting;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.dataexchange.aggregatereporting.valueholder.ReportExternalExport;
import org.openelisglobal.dataexchange.service.aggregatereporting.ReportExternalExportService;
import org.openelisglobal.dataexchange.service.aggregatereporting.ReportQueueTypeService;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

public class TestUsageUpdateTest {

    private Object previousContext;
    private Object previousFactory;
    private TestUsageUpdate testUsageUpdate;

    @Before
    public void setUp() {
        previousContext = ReflectionTestUtils.getField(SpringContext.class, "context");
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");

        ApplicationContext mockCtx = mock(ApplicationContext.class);
        AutowireCapableBeanFactory mockFactory = mock(AutowireCapableBeanFactory.class);
        when(mockCtx.getAutowireCapableBeanFactory()).thenReturn(mockFactory);
        when(mockFactory.getBean(ReportExternalExportService.class))
                .thenReturn(mock(ReportExternalExportService.class));
        when(mockFactory.getBean(ReportQueueTypeService.class)).thenReturn(mock(ReportQueueTypeService.class));

        new SpringContext().setApplicationContext(mockCtx);
        testUsageUpdate = new TestUsageUpdate();
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "context", previousContext);
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
    }

    private void invokeUpdateExport(ReportExternalExport export, Map<String, Integer> testCountMap) throws Exception {
        Method method = TestUsageUpdate.class.getDeclaredMethod("updateExport", ReportExternalExport.class, Map.class);
        method.setAccessible(true);
        method.invoke(testUsageUpdate, export, testCountMap);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> parseExportData(ReportExternalExport export) throws ParseException {
        return (Map<String, Long>) new JSONParser().parse(export.getData());
    }

    @Test
    public void updateExport_newExport_storesActualFirstBatchCount() throws Exception {
        ReportExternalExport export = new ReportExternalExport();

        invokeUpdateExport(export, Map.of("CD4", 5));

        Map<String, Long> stored = parseExportData(export);
        assertEquals(Long.valueOf(5L), stored.get("CD4"));
    }

    @Test
    public void updateExport_twoSuccessiveBatches_accumulatesRealCounts() throws Exception {
        ReportExternalExport export = new ReportExternalExport();

        invokeUpdateExport(export, Map.of("CD4", 5));
        invokeUpdateExport(export, Map.of("CD4", 5));

        Map<String, Long> stored = parseExportData(export);
        assertEquals(Long.valueOf(10L), stored.get("CD4"));
    }

    @Test
    public void updateExport_existingExportData_updatesExistingAndStoresActualNewCount() throws Exception {
        ReportExternalExport export = new ReportExternalExport();
        export.setData("{\"HIV\":3}");

        Map<String, Integer> batch = new HashMap<>();
        batch.put("HIV", 2);
        batch.put("CD4", 5);

        invokeUpdateExport(export, batch);

        Map<String, Long> stored = parseExportData(export);
        assertEquals(Long.valueOf(5L), stored.get("HIV"));
        assertEquals(Long.valueOf(5L), stored.get("CD4"));
    }

    @Test
    public void updateExport_singleResultBatch_storesOne() throws Exception {
        ReportExternalExport export = new ReportExternalExport();

        invokeUpdateExport(export, Map.of("CD4", 1));

        Map<String, Long> stored = parseExportData(export);
        assertEquals(Long.valueOf(1L), stored.get("CD4"));
    }

    @Test
    public void updateExport_newExportWithMultipleTests_storesActualCountForEach() throws Exception {
        ReportExternalExport export = new ReportExternalExport();

        Map<String, Integer> batch = new HashMap<>();
        batch.put("CD4", 5);
        batch.put("HIV", 3);

        invokeUpdateExport(export, batch);

        Map<String, Long> stored = parseExportData(export);
        assertEquals(Long.valueOf(5L), stored.get("CD4"));
        assertEquals(Long.valueOf(3L), stored.get("HIV"));
    }
}
