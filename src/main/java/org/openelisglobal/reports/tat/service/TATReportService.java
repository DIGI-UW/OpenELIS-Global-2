package org.openelisglobal.reports.tat.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.openelisglobal.reports.tat.bean.TATCalculationMode;
import org.openelisglobal.reports.tat.bean.TATDetailResponse;
import org.openelisglobal.reports.tat.bean.TATResult;
import org.openelisglobal.reports.tat.bean.TATSegment;
import org.openelisglobal.reports.tat.bean.TATSummaryResponse;
import org.openelisglobal.reports.tat.bean.TATTrendResponse;
import org.openelisglobal.sample.valueholder.OrderPriority;

public interface TATReportService {

    /**
     * Parses an optional priority query string into an {@link OrderPriority} enum,
     * returning {@code null} when blank and throwing
     * {@link IllegalArgumentException} when unrecognized.
     */
    static OrderPriority parsePriority(String priority) {
        if (priority == null || priority.isBlank()) {
            return null;
        }
        return OrderPriority.valueOf(priority.trim().toUpperCase(Locale.ROOT));
    }

    TATSummaryResponse getSummary(LocalDate fromDate, LocalDate toDate, TATSegment segment, TATCalculationMode mode,
            String labUnitIds, String testIds, String panelIds, String priority, String sampleTypeId,
            String orderingSiteId, boolean includeCancelled, String breakdownBy);

    TATDetailResponse getDetail(LocalDate fromDate, LocalDate toDate, TATSegment segment, TATCalculationMode mode,
            String labUnitIds, String testIds, String panelIds, String priority, String sampleTypeId,
            String orderingSiteId, boolean includeCancelled, int page, int pageSize, String sortField, String sortOrder,
            String breakdownFilter, String breakdownDimension);

    TATTrendResponse getTrend(LocalDate fromDate, LocalDate toDate, TATSegment segment, TATCalculationMode mode,
            String labUnitIds, String testIds, String panelIds, String priority, String sampleTypeId,
            String orderingSiteId, boolean includeCancelled, String interval, String compareBy);

    List<TATResult> getAllResults(LocalDate fromDate, LocalDate toDate, TATSegment segment, TATCalculationMode mode,
            String labUnitIds, String testIds, String panelIds, String priority, String sampleTypeId,
            String orderingSiteId, boolean includeCancelled);
}
