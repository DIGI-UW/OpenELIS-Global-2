package org.openelisglobal.reports.tat.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.reports.qi.QiReportSupport;
import org.openelisglobal.reports.tat.bean.TATCalculationMode;
import org.openelisglobal.reports.tat.bean.TATDetailResponse;
import org.openelisglobal.reports.tat.bean.TATResult;
import org.openelisglobal.reports.tat.bean.TATSegment;
import org.openelisglobal.reports.tat.bean.TATSummaryResponse;
import org.openelisglobal.reports.tat.bean.TATSummaryResponse.BreakdownRow;
import org.openelisglobal.reports.tat.bean.TATSummaryResponse.HistogramBin;
import org.openelisglobal.reports.tat.bean.TATTrendResponse;
import org.openelisglobal.reports.tat.bean.TATTrendResponse.TrendDataPoint;
import org.openelisglobal.reports.tat.bean.TATTrendResponse.TrendSeries;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.openelisglobal.test.valueholder.TestSection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TATReportServiceImpl implements TATReportService {

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private TATCalculationService tatCalculationService;

    @Autowired
    private AnalysisService analysisService;

    // Fixed non-uniform histogram bins per requirements doc
    private static final double[][] HISTOGRAM_BINS = { { 0, 1 }, { 1, 2 }, { 2, 3 }, { 3, 4 }, { 4, 6 }, { 6, 8 },
            { 8, 12 }, { 12, 24 }, { 24, 48 }, { 48, Double.MAX_VALUE } };

    private static final String[] HISTOGRAM_LABELS = { "0-1h", "1-2h", "2-3h", "3-4h", "4-6h", "6-8h", "8-12h",
            "12-24h", "24-48h", "48h+" };

    // The site and its department are both organization requesters.
    private static final String REFERRING_SITE = " FROM SampleRequester sr, Organization site"
            + " WHERE sr.sampleId = s.id AND site.id = sr.requesterId"
            + " AND sr.requesterTypeId = (SELECT rt.id FROM RequesterType rt WHERE rt.requesterType = 'organization')"
            + " AND site.id NOT IN (SELECT dept.id FROM Organization dept JOIN dept.organizationTypes deptType"
            + " WHERE deptType.name = 'dept')";

    @Override
    public TATSummaryResponse getSummary(LocalDate fromDate, LocalDate toDate, TATSegment segment,
            TATCalculationMode mode, String labUnitIds, String testIds, String panelIds, String priority,
            String sampleTypeId, String orderingSiteId, boolean includeCancelled, String breakdownBy) {

        List<TATResult> results = queryResults(fromDate, toDate, segment, mode, labUnitIds, testIds, panelIds, priority,
                sampleTypeId, orderingSiteId, includeCancelled);

        List<BigDecimal> tatValues = results.stream().map(TATResult::getSelectedSegmentTat).filter(v -> v != null)
                .sorted().collect(Collectors.toList());

        TATSummaryResponse response = new TATSummaryResponse();
        response.setCalculationMode(mode.name());
        response.setExcludedDaysCount(
                mode == TATCalculationMode.WORKING_TIME ? tatCalculationService.countExcludedDays(fromDate, toDate)
                        : 0);
        response.setTotalCount(tatValues.size());

        if (!tatValues.isEmpty()) {
            response.setMean(calculateMean(tatValues));
            response.setMedian(calculatePercentile(tatValues, 50));
            response.setPercentile90(calculatePercentile(tatValues, 90));
            response.setMin(tatValues.get(0));
            response.setMax(tatValues.get(tatValues.size() - 1));
            response.setStdDeviation(calculateStdDev(tatValues, response.getMean()));
        }

        response.setHistogram(buildHistogram(tatValues));
        response.setBreakdown(buildBreakdown(results, breakdownBy));

        return response;
    }

    @Override
    public TATDetailResponse getDetail(LocalDate fromDate, LocalDate toDate, TATSegment segment,
            TATCalculationMode mode, String labUnitIds, String testIds, String panelIds, String priority,
            String sampleTypeId, String orderingSiteId, boolean includeCancelled, int page, int pageSize,
            String sortField, String sortOrder, String breakdownFilter, String breakdownDimension) {

        List<TATResult> allResults = queryResults(fromDate, toDate, segment, mode, labUnitIds, testIds, panelIds,
                priority, sampleTypeId, orderingSiteId, includeCancelled);

        // Apply breakdown filter scoped to the specified dimension
        if (breakdownFilter != null && !breakdownFilter.isEmpty()) {
            String dimension = breakdownDimension != null ? breakdownDimension : "LAB_UNIT";
            allResults = allResults.stream().filter(r -> breakdownFilter.equals(dimensionValue(r, dimension)))
                    .collect(Collectors.toList());
        }

        // Sort
        Comparator<TATResult> comparator = getComparator(sortField, sortOrder);
        allResults.sort(comparator);

        TATDetailResponse response = new TATDetailResponse();
        response.setTotalCount(allResults.size());
        response.setPage(page);
        response.setPageSize(pageSize);
        response.setCalculationMode(mode.name());
        response.setResults(QiReportSupport.page(allResults, page, pageSize));
        return response;
    }

    @Override
    public TATTrendResponse getTrend(LocalDate fromDate, LocalDate toDate, TATSegment segment, TATCalculationMode mode,
            String labUnitIds, String testIds, String panelIds, String priority, String sampleTypeId,
            String orderingSiteId, boolean includeCancelled, String interval, String compareBy) {

        List<TATResult> results = queryResults(fromDate, toDate, segment, mode, labUnitIds, testIds, panelIds, priority,
                sampleTypeId, orderingSiteId, includeCancelled);

        TATTrendResponse response = new TATTrendResponse();
        response.setCalculationMode(mode.name());

        if (compareBy == null || compareBy.isEmpty()) {
            response.setSeries(List.of(buildTrendSeries("All", results, interval)));
        } else {
            Map<String, List<TATResult>> grouped = groupByDimension(results, compareBy);
            List<TrendSeries> seriesList = new ArrayList<>();
            for (Map.Entry<String, List<TATResult>> entry : grouped.entrySet()) {
                seriesList.add(buildTrendSeries(entry.getKey(), entry.getValue(), interval));
            }
            response.setSeries(seriesList);
        }

        return response;
    }

    @Override
    public List<TATResult> getAllResults(LocalDate fromDate, LocalDate toDate, TATSegment segment,
            TATCalculationMode mode, String labUnitIds, String testIds, String panelIds, String priority,
            String sampleTypeId, String orderingSiteId, boolean includeCancelled) {
        return queryResults(fromDate, toDate, segment, mode, labUnitIds, testIds, panelIds, priority, sampleTypeId,
                orderingSiteId, includeCancelled);
    }

    // ========== Core Query ==========

    @SuppressWarnings("unchecked")
    private List<TATResult> queryResults(LocalDate fromDate, LocalDate toDate, TATSegment segment,
            TATCalculationMode mode, String labUnitIds, String testIds, String panelIds, String priority,
            String sampleTypeId, String orderingSiteId, boolean includeCancelled) {

        OrderPriority priorityFilter = TATReportService.parsePriority(priority);

        StringBuilder hql = new StringBuilder();
        hql.append("SELECT a, s, si, COALESCE((SELECT min(site.organizationName)" + REFERRING_SITE + "),");
        hql.append(" (SELECT min(o.organizationName) FROM SampleOrganization ordering");
        hql.append(" JOIN ordering.organization o WHERE ordering.sample = s)) FROM Analysis a ");
        hql.append("JOIN a.sampleItem si ");
        hql.append("JOIN si.sample s ");
        hql.append("WHERE s.receivedTimestamp >= :fromDate AND s.receivedTimestamp < :toDate ");

        if (!includeCancelled) {
            hql.append(
                    "AND a.statusId NOT IN (SELECT st.id FROM StatusOfSample st WHERE st.statusType = 'ANALYSIS' AND st.statusOfSampleName = 'Test Canceled') ");
            hql.append("AND (si.rejected IS NULL OR si.rejected = false) ");
        }

        if (priorityFilter != null) {
            hql.append("AND s.priority = :priority ");
        }
        if (labUnitIds != null && !labUnitIds.isEmpty()) {
            hql.append("AND a.testSection.id IN (:labUnitIds) ");
        }
        if (testIds != null && !testIds.isEmpty()) {
            hql.append("AND a.test.id IN (:testIds) ");
        }
        if (panelIds != null && !panelIds.isEmpty()) {
            hql.append("AND a.panel.id IN (:panelIds) ");
        }
        if (sampleTypeId != null && !sampleTypeId.isBlank()) {
            hql.append("AND si.typeOfSample.id = :sampleTypeId ");
        }
        if (orderingSiteId != null && !orderingSiteId.isBlank()) {
            hql.append("AND (EXISTS (SELECT 1" + REFERRING_SITE + " AND site.id = :orderingSiteId) ");
            hql.append("OR (NOT EXISTS (SELECT 1" + REFERRING_SITE + ") ");
            hql.append("AND EXISTS (SELECT 1 FROM SampleOrganization so ");
            hql.append("WHERE so.sample.id = s.id AND so.organization.id = :orderingSiteId))) ");
        }

        Query query = entityManager.unwrap(Session.class).createQuery(hql.toString());
        query.setParameter("fromDate", QiReportSupport.startOf(fromDate));
        query.setParameter("toDate", QiReportSupport.endOf(toDate));

        if (priorityFilter != null) {
            query.setParameter("priority", priorityFilter);
        }
        if (labUnitIds != null && !labUnitIds.isEmpty()) {
            query.setParameterList("labUnitIds", parseIds(labUnitIds));
        }
        if (testIds != null && !testIds.isEmpty()) {
            query.setParameterList("testIds", parseIds(testIds));
        }
        if (panelIds != null && !panelIds.isEmpty()) {
            query.setParameterList("panelIds", parseIds(panelIds));
        }
        if (sampleTypeId != null && !sampleTypeId.isBlank()) {
            query.setParameter("sampleTypeId", sampleTypeId);
        }
        if (orderingSiteId != null && !orderingSiteId.isBlank()) {
            query.setParameter("orderingSiteId", orderingSiteId);
        }

        List<Object[]> rows = query.list();
        List<TATResult> results = new ArrayList<>();

        for (Object[] row : rows) {
            Analysis analysis = (Analysis) row[0];
            org.openelisglobal.sample.valueholder.Sample sample = (org.openelisglobal.sample.valueholder.Sample) row[1];

            TATResult result = new TATResult();
            result.setLabNumber(sample.getAccessionNumber());
            result.setTestName(analysis.getTest() != null ? analysis.getTest().getLocalizedName() : "");
            result.setLabUnit(labUnit(analysis));
            result.setPriority(sample.getPriority() != null ? sample.getPriority().name() : "Routine");
            result.setSampleType(analysis.getSampleItem() != null && analysis.getSampleItem().getTypeOfSample() != null
                    ? analysis.getSampleItem().getTypeOfSample().getLocalizedName()
                    : "");

            result.setOrderingSite((String) row[3]);

            // Timestamps
            result.setOrderCreated(
                    sample.getEnteredDate() != null ? new Timestamp(sample.getEnteredDate().getTime()) : null);
            result.setCollected(sample.getCollectionDate());
            result.setReceived(sample.getReceivedTimestamp());
            result.setTestingStarted(analysis.getStartedDate());
            result.setResultEntered(analysis.getCompletedDate());
            result.setValidated(analysis.getReleasedDate());

            // Calculate TAT for the selected segment
            Timestamp[] segmentTimestamps = getSegmentTimestamps(segment, result);
            result.setSelectedSegmentTat(
                    tatCalculationService.calculateTatHours(segmentTimestamps[0], segmentTimestamps[1], mode));

            // Always calculate overall TAT
            result.setOverallTat(
                    tatCalculationService.calculateTatHours(result.getOrderCreated(), result.getValidated(), mode));

            results.add(result);
        }
        // Left in the session, every row would be flushed again by each later query in
        // the caller's transaction.
        for (Object[] row : rows) {
            entityManager.detach(row[0]);
            entityManager.detach(row[1]);
            entityManager.detach(row[2]);
        }

        return results;
    }

    /**
     * An empty-string labUnit defeats the "Unknown" fallback in the LAB_UNIT
     * breakdown, so an analysis with no section of its own falls back to the test's
     * home section (the same fallback the rejection heatmap applies in SQL).
     */
    private String labUnit(Analysis analysis) {
        TestSection section = analysisService.getTestSection(analysis);
        return section == null ? "" : section.getLocalizedName();
    }

    private Timestamp[] getSegmentTimestamps(TATSegment segment, TATResult r) {
        return switch (segment) {
        case ORDER_TO_COLLECTION -> new Timestamp[] { r.getOrderCreated(), r.getCollected() };
        case COLLECTION_TO_RECEIPT -> new Timestamp[] { r.getCollected(), r.getReceived() };
        case RECEIPT_TO_TESTING -> new Timestamp[] { r.getReceived(), r.getTestingStarted() };
        case RECEIPT_TO_RESULT -> new Timestamp[] { r.getReceived(), r.getResultEntered() };
        case RECEIPT_TO_VALIDATION -> new Timestamp[] { r.getReceived(), r.getValidated() };
        case RESULT_TO_VALIDATION -> new Timestamp[] { r.getResultEntered(), r.getValidated() };
        case OVERALL -> new Timestamp[] { r.getOrderCreated(), r.getValidated() };
        };
    }

    // ========== Statistics ==========

    private BigDecimal calculateMean(List<BigDecimal> values) {
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculatePercentile(List<BigDecimal> sortedValues, int percentile) {
        if (sortedValues.isEmpty())
            return BigDecimal.ZERO;
        int index = (int) Math.ceil(percentile / 100.0 * sortedValues.size()) - 1;
        return sortedValues.get(Math.max(0, Math.min(index, sortedValues.size() - 1)));
    }

    private BigDecimal calculateStdDev(List<BigDecimal> values, BigDecimal mean) {
        if (values.size() < 2)
            return BigDecimal.ZERO;
        BigDecimal sumSquares = values.stream().map(v -> v.subtract(mean).pow(2)).reduce(BigDecimal.ZERO,
                BigDecimal::add);
        double variance = sumSquares.doubleValue() / (values.size() - 1);
        return BigDecimal.valueOf(Math.sqrt(variance)).setScale(2, RoundingMode.HALF_UP);
    }

    private List<HistogramBin> buildHistogram(List<BigDecimal> values) {
        List<HistogramBin> bins = new ArrayList<>();
        for (int i = 0; i < HISTOGRAM_BINS.length; i++) {
            double lo = HISTOGRAM_BINS[i][0];
            double hi = HISTOGRAM_BINS[i][1];
            int count = (int) values.stream()
                    .filter(v -> v.doubleValue() >= lo && (hi == Double.MAX_VALUE || v.doubleValue() < hi)).count();
            bins.add(new HistogramBin(HISTOGRAM_LABELS[i], BigDecimal.valueOf(lo),
                    hi == Double.MAX_VALUE ? null : BigDecimal.valueOf(hi), count));
        }
        return bins;
    }

    private List<BreakdownRow> buildBreakdown(List<TATResult> results, String dimension) {
        Map<String, List<TATResult>> grouped = groupByDimension(results, dimension != null ? dimension : "LAB_UNIT");
        List<BreakdownRow> rows = new ArrayList<>();
        for (Map.Entry<String, List<TATResult>> entry : grouped.entrySet()) {
            List<BigDecimal> vals = entry.getValue().stream().map(TATResult::getSelectedSegmentTat)
                    .filter(v -> v != null).sorted().collect(Collectors.toList());
            if (vals.isEmpty())
                continue;

            BreakdownRow row = new BreakdownRow();
            row.setDimensionValue(entry.getKey());
            row.setCount(vals.size());
            row.setMean(calculateMean(vals));
            row.setMedian(calculatePercentile(vals, 50));
            row.setPercentile90(calculatePercentile(vals, 90));
            row.setMax(vals.get(vals.size() - 1));
            rows.add(row);
        }
        return rows;
    }

    private Map<String, List<TATResult>> groupByDimension(List<TATResult> results, String dimension) {
        return results.stream().collect(Collectors.groupingBy(r -> dimensionValue(r, dimension)));
    }

    private static String dimensionValue(TATResult r, String dimension) {
        // the mapping layer emits "" (not null) for missing values, so treat
        // blank and null alike — otherwise a phantom blank-named bucket forms
        // and breakdown drill-downs for "Unknown" return no rows
        return switch (dimension.toUpperCase()) {
        case "LAB_UNIT" -> orUnknown(r.getLabUnit(), "Unknown");
        case "TEST" -> orUnknown(r.getTestName(), "Unknown");
        case "PRIORITY" -> orUnknown(r.getPriority(), "Routine");
        case "SAMPLE_TYPE" -> orUnknown(r.getSampleType(), "Unknown");
        case "ORDERING_SITE" -> orUnknown(r.getOrderingSite(), "Unknown");
        default -> orUnknown(r.getLabUnit(), "Unknown");
        };
    }

    private static String orUnknown(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    // ========== Trend ==========

    private TrendSeries buildTrendSeries(String label, List<TATResult> results, String interval) {
        Map<String, List<BigDecimal>> periodValues = new HashMap<>();

        for (TATResult r : results) {
            if (r.getSelectedSegmentTat() == null || r.getReceived() == null)
                continue;
            String period = QiReportSupport.periodKey(r.getReceived().toLocalDateTime().toLocalDate(), interval);
            periodValues.computeIfAbsent(period, k -> new ArrayList<>()).add(r.getSelectedSegmentTat());
        }

        List<TrendDataPoint> dataPoints = periodValues.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    List<BigDecimal> vals = entry.getValue().stream().sorted().collect(Collectors.toList());
                    TrendDataPoint dp = new TrendDataPoint();
                    dp.setPeriod(entry.getKey());
                    dp.setMean(calculateMean(vals));
                    dp.setMedian(calculatePercentile(vals, 50));
                    dp.setPercentile90(calculatePercentile(vals, 90));
                    dp.setCount(vals.size());
                    return dp;
                }).collect(Collectors.toList());

        return new TrendSeries(label, dataPoints);
    }

    private Comparator<TATResult> getComparator(String field, String order) {
        boolean asc = "asc".equalsIgnoreCase(order);
        return switch (field != null ? field : "selectedTat") {
        case "labNumber" -> comparingNullsLast(TATResult::getLabNumber, asc);
        case "testName" -> comparingNullsLast(TATResult::getTestName, asc);
        case "labUnit" -> comparingNullsLast(TATResult::getLabUnit, asc);
        case "priority" -> comparingNullsLast(TATResult::getPriority, asc);
        case "orderCreated" -> comparingNullsLast(TATResult::getOrderCreated, asc);
        case "collected" -> comparingNullsLast(TATResult::getCollected, asc);
        case "received" -> comparingNullsLast(TATResult::getReceived, asc);
        case "testingStarted" -> comparingNullsLast(TATResult::getTestingStarted, asc);
        case "resultEntered" -> comparingNullsLast(TATResult::getResultEntered, asc);
        case "validated" -> comparingNullsLast(TATResult::getValidated, asc);
        case "overallTat" -> comparingNullsLast(TATResult::getOverallTat, asc);
        default -> comparingNullsLast(TATResult::getSelectedSegmentTat, asc);
        };
    }

    private static <T extends Comparable<? super T>> Comparator<TATResult> comparingNullsLast(
            Function<TATResult, T> extractor, boolean ascending) {
        Comparator<T> valueOrder = ascending ? Comparator.naturalOrder() : Comparator.reverseOrder();
        return Comparator.comparing(extractor, Comparator.nullsLast(valueOrder));
    }

    private List<String> parseIds(String commaSeparated) {
        return Arrays.stream(commaSeparated.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }
}
