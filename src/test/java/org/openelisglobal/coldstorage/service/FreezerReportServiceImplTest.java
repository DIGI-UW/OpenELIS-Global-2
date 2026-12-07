package org.openelisglobal.coldstorage.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.alert.service.AlertService;
import org.openelisglobal.coldstorage.service.dto.FreezerWeeklyLogData;
import org.openelisglobal.coldstorage.valueholder.Freezer;
import org.openelisglobal.coldstorage.valueholder.FreezerReading;

@RunWith(MockitoJUnitRunner.class)
public class FreezerReportServiceImplTest {

    @Mock
    private FreezerReadingService freezerReadingService;

    @Mock
    private FreezerService freezerService;

    @Mock
    private AlertService alertService;

    @InjectMocks
    private FreezerReportServiceImpl reportService;

    @Test
    public void generateWeeklyLogData_alignsWeekPeriodLabelsWithCalendarWeeks() {
        Freezer freezer = new Freezer();
        freezer.setId(1L);

        // May 2026 starts on Friday (May 1) and has 6 Sunday-Saturday weeks (May 31 is
        // Week 6)
        List<FreezerReading> readings = List.of(reading(OffsetDateTime.of(2026, 5, 1, 10, 0, 0, 0, ZoneOffset.UTC)),
                reading(OffsetDateTime.of(2026, 5, 3, 10, 0, 0, 0, ZoneOffset.UTC)),
                reading(OffsetDateTime.of(2026, 5, 31, 10, 0, 0, 0, ZoneOffset.UTC)));

        when(freezerService.findById(1L)).thenReturn(Optional.of(freezer));
        when(freezerReadingService.getReadingsBetween(eq(1L), any(), any())).thenReturn(readings);
        when(alertService.getAlertsByEntity("Freezer", 1L)).thenReturn(Collections.emptyList());

        List<FreezerWeeklyLogData> weekly = reportService.generateWeeklyLogData(1L, LocalDate.of(2026, 5, 1),
                LocalDate.of(2026, 5, 31));

        assertEquals(3, weekly.size());
        assertEquals("Week 1: May 01-May 02, 2026", weekly.get(0).getWeekPeriod());
        assertEquals("Week 2: May 03-May 09, 2026", weekly.get(1).getWeekPeriod());
        assertEquals("Week 6: May 31-May 31, 2026", weekly.get(2).getWeekPeriod());
    }

    private static FreezerReading reading(OffsetDateTime recordedAt) {
        FreezerReading r = new FreezerReading();
        r.setRecordedAt(recordedAt);
        r.setTemperatureCelsius(new BigDecimal("-20.0"));
        r.setStatus(FreezerReading.Status.NORMAL);
        return r;
    }
}