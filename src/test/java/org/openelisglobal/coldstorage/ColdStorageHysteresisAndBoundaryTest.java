package org.openelisglobal.coldstorage;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.coldstorage.dao.FreezerThresholdProfileDAO;
import org.openelisglobal.coldstorage.event.FreezerTemperatureThresholdViolatedEvent;
import org.openelisglobal.coldstorage.service.FreezerReadingService;
import org.openelisglobal.coldstorage.service.impl.ReadingIngestionServiceImpl;
import org.openelisglobal.coldstorage.service.impl.ThresholdEvaluationServiceImpl;
import org.openelisglobal.coldstorage.valueholder.Freezer;
import org.openelisglobal.coldstorage.valueholder.FreezerReading;
import org.openelisglobal.coldstorage.valueholder.ThresholdProfile;
import org.springframework.context.ApplicationEventPublisher;

public class ColdStorageHysteresisAndBoundaryTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 6, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    private FreezerThresholdProfileDAO profileDAO;
    private FreezerReadingService readingService;
    private ThresholdEvaluationServiceImpl thresholdService;
    private Freezer freezer;
    private ThresholdProfile profile;

    @Before
    public void setUp() {
        profileDAO = mock(FreezerThresholdProfileDAO.class);
        readingService = mock(FreezerReadingService.class);
        thresholdService = new ThresholdEvaluationServiceImpl(profileDAO, readingService);

        freezer = new Freezer();
        freezer.setId(10L);
        freezer.setName("ULT-1");

        profile = new ThresholdProfile();
        profile.setWarningMin(new BigDecimal("-82.0"));
        profile.setWarningMax(new BigDecimal("-78.0"));
        profile.setCriticalMin(new BigDecimal("-85.0"));
        profile.setCriticalMax(new BigDecimal("-75.0"));
        profile.setMinExcursionMinutes(5);
    }

    @Test
    public void evaluateTemperatureStatus_sustainedWarningEscalatingToCritical_returnsWarningInsteadOfNormal() {
        when(readingService.getReadingsBetween(eq(10L), any(), eq(NOW))).thenReturn(
                Arrays.asList(reading(NOW.minusMinutes(6), "-77.0"), reading(NOW.minusMinutes(4), "-76.5"),
                        reading(NOW.minusMinutes(2), "-76.0")));

        FreezerReading.Status status = thresholdService.evaluateTemperatureStatus(new BigDecimal("-74.0"), profile,
                freezer, NOW);

        assertEquals(FreezerReading.Status.WARNING, status);
    }

    @Test
    public void evaluateTemperatureStatus_sustainedCritical_returnsCritical() {
        when(readingService.getReadingsBetween(eq(10L), any(), eq(NOW))).thenReturn(
                Arrays.asList(reading(NOW.minusMinutes(6), "-74.5"), reading(NOW.minusMinutes(4), "-74.0"),
                        reading(NOW.minusMinutes(2), "-73.5")));

        FreezerReading.Status status = thresholdService.evaluateTemperatureStatus(new BigDecimal("-73.0"), profile,
                freezer, NOW);

        assertEquals(FreezerReading.Status.CRITICAL, status);
    }

    @Test
    public void evaluateTemperatureStatus_interruptedCriticalWithinSustainedBreach_returnsWarning() {
        when(readingService.getReadingsBetween(eq(10L), any(), eq(NOW))).thenReturn(
                Arrays.asList(reading(NOW.minusMinutes(6), "-74.0"), reading(NOW.minusMinutes(4), "-76.0"),
                        reading(NOW.minusMinutes(2), "-74.0")));

        FreezerReading.Status status = thresholdService.evaluateTemperatureStatus(new BigDecimal("-74.0"), profile,
                freezer, NOW);

        assertEquals(FreezerReading.Status.WARNING, status);
    }

    @Test
    public void evaluateTemperatureStatus_firstCriticalWithNoHistory_staysNormal() {
        when(readingService.getReadingsBetween(eq(10L), any(), eq(NOW))).thenReturn(Collections.emptyList());
        when(readingService.getLatestReading(10L)).thenReturn(Optional.empty());

        FreezerReading.Status status = thresholdService.evaluateTemperatureStatus(new BigDecimal("-74.0"), profile,
                freezer, NOW);

        assertEquals(FreezerReading.Status.NORMAL, status);
    }

    @Test
    public void ingest_temperatureExactlyAtWarningMax_publishesWarningHighEvent() {
        profile.setMinExcursionMinutes(0);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ThresholdEvaluationServiceImpl spyThreshold = new ThresholdEvaluationServiceImpl(profileDAO, readingService) {
            @Override
            public ThresholdProfile resolveActiveProfile(Freezer f, OffsetDateTime ts) {
                return profile;
            }
        };
        FreezerReading saved = new FreezerReading();
        saved.setId(99L);
        when(readingService.getRecentReadings(10L, 1)).thenReturn(Collections.emptyList());
        when(readingService.saveReading(eq(freezer), eq(NOW), any(), any(), any(), any(), anyBoolean(), any()))
                .thenReturn(saved);

        ReadingIngestionServiceImpl ingestion = new ReadingIngestionServiceImpl(spyThreshold, readingService,
                publisher);
        ingestion.ingest(freezer, NOW, new BigDecimal("-78.0"), null, null, true, null);

        ArgumentCaptor<FreezerTemperatureThresholdViolatedEvent> eventCaptor = ArgumentCaptor
                .forClass(FreezerTemperatureThresholdViolatedEvent.class);
        verify(publisher).publishEvent(eventCaptor.capture());
        assertEquals("WARNING_HIGH", eventCaptor.getValue().getThresholdType());
    }

    @Test
    public void ingest_temperatureExactlyAtWarningMin_publishesWarningLowEvent() {
        profile.setMinExcursionMinutes(0);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ThresholdEvaluationServiceImpl spyThreshold = new ThresholdEvaluationServiceImpl(profileDAO, readingService) {
            @Override
            public ThresholdProfile resolveActiveProfile(Freezer f, OffsetDateTime ts) {
                return profile;
            }
        };
        FreezerReading saved = new FreezerReading();
        saved.setId(100L);
        when(readingService.getRecentReadings(10L, 1)).thenReturn(Collections.emptyList());
        when(readingService.saveReading(eq(freezer), eq(NOW), any(), any(), any(), any(), anyBoolean(), any()))
                .thenReturn(saved);

        ReadingIngestionServiceImpl ingestion = new ReadingIngestionServiceImpl(spyThreshold, readingService,
                publisher);
        ingestion.ingest(freezer, NOW, new BigDecimal("-82.0"), null, null, true, null);

        ArgumentCaptor<FreezerTemperatureThresholdViolatedEvent> eventCaptor = ArgumentCaptor
                .forClass(FreezerTemperatureThresholdViolatedEvent.class);
        verify(publisher).publishEvent(eventCaptor.capture());
        assertEquals("WARNING_LOW", eventCaptor.getValue().getThresholdType());
    }

    private FreezerReading reading(OffsetDateTime recordedAt, String temperature) {
        FreezerReading r = new FreezerReading();
        r.setRecordedAt(recordedAt);
        r.setTemperatureCelsius(new BigDecimal(temperature));
        r.setTransmissionOk(true);
        return r;
    }
}
