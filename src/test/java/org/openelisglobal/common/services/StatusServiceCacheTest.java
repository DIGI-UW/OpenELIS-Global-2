package org.openelisglobal.common.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.StatusService.OrderStatus;
import org.openelisglobal.common.services.StatusService.RecordStatus;
import org.openelisglobal.config.CacheConfig;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.observationhistory.service.ObservationHistoryService;
import org.openelisglobal.observationhistorytype.service.ObservationHistoryTypeService;
import org.openelisglobal.observationhistorytype.valueholder.ObservationHistoryType;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.samplehuman.service.SampleHumanService;
import org.openelisglobal.statusofsample.service.StatusOfSampleService;
import org.openelisglobal.statusofsample.valueholder.StatusOfSample;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.SimpleTransactionStatus;

/**
 * StatusService's lookups are served from the Spring cache: the statuses load
 * once, lazily, in a read-only transaction; a cache hit opens no transaction;
 * and refreshCache() makes the next lookup load them again.
 *
 * <p>
 * Runs the real CacheConfig and transaction advice around StatusService, with
 * the database services mocked.
 */
public class StatusServiceCacheTest {

    @Configuration
    @Import(CacheConfig.class)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TestConfig {
        @Bean
        StatusService statusService() {
            return new StatusService();
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
            when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
            return transactionManager;
        }

        @Bean
        StatusOfSampleService statusOfSampleService() {
            return mock(StatusOfSampleService.class);
        }

        @Bean
        DictionaryService dictionaryService() {
            return mock(DictionaryService.class);
        }

        @Bean
        ObservationHistoryTypeService observationHistoryTypeService() {
            return mock(ObservationHistoryTypeService.class);
        }

        @Bean
        ObservationHistoryService observationHistoryService() {
            return mock(ObservationHistoryService.class);
        }

        @Bean
        SampleService sampleService() {
            return mock(SampleService.class);
        }

        @Bean
        AnalysisService analysisService() {
            return mock(AnalysisService.class);
        }

        @Bean
        SampleHumanService sampleHumanService() {
            return mock(SampleHumanService.class);
        }
    }

    private AnnotationConfigApplicationContext context;
    private IStatusService statusService;
    private StatusOfSampleService statusOfSampleService;
    private PlatformTransactionManager transactionManager;

    @Before
    public void setUp() {
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        statusService = context.getBean(IStatusService.class);
        statusOfSampleService = context.getBean(StatusOfSampleService.class);
        transactionManager = context.getBean(PlatformTransactionManager.class);

        when(statusOfSampleService.getAllStatusOfSamples())
                .thenReturn(List.of(status("101", "Test Entered", "ORDER"), status("206", "Finalized", "ANALYSIS")));
        when(context.getBean(DictionaryService.class).getDictionaryEntrysByCategoryNameLocalizedSort("REC_STATUS"))
                .thenReturn(List.of(recordStatus("1", "Not Start")));
        when(context.getBean(ObservationHistoryTypeService.class).getAll())
                .thenReturn(List.of(historyType("11", "SampleRecordStatus")));
    }

    @After
    public void tearDown() {
        context.close();
    }

    @Test
    public void lookups_loadTheStatusesOnceAcrossCalls() {
        assertEquals("101", statusService.getStatusID(OrderStatus.Entered));
        assertEquals(OrderStatus.Entered, statusService.getOrderStatusForID("101"));
        assertEquals(AnalysisStatus.Finalized, statusService.getAnalysisStatusForID("206"));
        assertTrue(statusService.matches("206", AnalysisStatus.Finalized));
        assertEquals("1", statusService.getDictionaryID(RecordStatus.NotRegistered));
        assertEquals("Finalized", statusService.getStatusNameFromId("206"));

        verify(statusOfSampleService, times(1)).getAllStatusOfSamples();
    }

    @Test
    public void firstLookup_loadsInOneReadOnlyTransaction() {
        statusService.getStatusID(OrderStatus.Entered);

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager, times(1)).getTransaction(definition.capture());
        assertTrue(definition.getValue().isReadOnly());
    }

    @Test
    public void cacheHit_opensNoTransaction() {
        statusService.getStatusID(OrderStatus.Entered);
        clearInvocations(transactionManager);

        statusService.getStatusID(OrderStatus.Entered);
        statusService.getAnalysisStatusForID("206");

        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    public void refreshCache_makesTheNextLookupLoadAgain() {
        assertEquals("101", statusService.getStatusID(OrderStatus.Entered));

        when(statusOfSampleService.getAllStatusOfSamples()).thenReturn(List.of(status("150", "Test Entered", "ORDER")));
        statusService.refreshCache();

        assertEquals("150", statusService.getStatusID(OrderStatus.Entered));
        assertEquals(OrderStatus.Entered, statusService.getOrderStatusForID("150"));
        verify(statusOfSampleService, times(2)).getAllStatusOfSamples();
    }

    private static StatusOfSample status(String id, String name, String type) {
        StatusOfSample status = new StatusOfSample();
        status.setId(id);
        status.setStatusOfSampleName(name);
        status.setStatusType(type);
        return status;
    }

    private static Dictionary recordStatus(String id, String abbreviation) {
        Dictionary dictionary = new Dictionary();
        dictionary.setId(id);
        dictionary.setLocalAbbreviation(abbreviation);
        return dictionary;
    }

    private static ObservationHistoryType historyType(String id, String name) {
        ObservationHistoryType type = new ObservationHistoryType();
        type.setId(id);
        type.setTypeName(name);
        return type;
    }
}
