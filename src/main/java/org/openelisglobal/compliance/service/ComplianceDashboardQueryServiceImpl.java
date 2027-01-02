package org.openelisglobal.compliance.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.compliance.controller.rest.dto.DashboardSummaryDTO;
import org.openelisglobal.compliance.controller.rest.dto.DashboardTrendDTO;
import org.openelisglobal.compliance.controller.rest.dto.MonthDataPointDTO;
import org.openelisglobal.compliance.controller.rest.dto.PagedExceedanceDTO;
import org.openelisglobal.compliance.controller.rest.dto.ParameterDataPointDTO;
import org.openelisglobal.compliance.controller.rest.dto.ParameterSeriesDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteComparisonDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteParameterTrendDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteSeriesDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ComplianceDashboardQueryServiceImpl implements ComplianceDashboardQueryService {

    private static final String ENV_SITE_TYPE = "envSamplingSiteId";
    private static final int LOW_DATA_THRESHOLD = 3;
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    /**
     * A numeric result is stored in the notation the technologist wrote it in.
     * Postgres casts e-notation natively but not "1.5 x 10^5" or
     * "1.5\u00d710\u2075", so those written forms are rewritten before the cast,
     * mirroring StringUtil.normalizeScientificNotation. Anything that is not a
     * power of ten is left alone, so a stray superscript is never read as another
     * digit.
     */
    private static final String SUPERSCRIPT_CHARS = "\u2070\u00b9\u00b2\u00b3\u2074\u2075\u2076\u2077\u2078\u2079\u207a\u207b";

    private static final String WRITTEN_POWER_OF_TEN = "^\\s*(?:[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)\\s*[xX\u00d7*]\\s*)?"
            + "[+-]?10\\s*(?:\\^\\s*[+-]?[0-9]+|[\u207a\u207b]?[\u2070\u00b9\u00b2\u00b3\u2074\u2075\u2076\u2077\u2078\u2079]+)\\s*$";

    private static final String NUMERIC_VALUE = "(CASE WHEN r.value ~ '" + WRITTEN_POWER_OF_TEN + "' THEN "
            + "translate(regexp_replace(regexp_replace(regexp_replace(btrim(r.value), "
            + "'\\s*[xX\u00d7*]\\s*10\\s*\\^?\\s*', 'e'), " + "'^\\+?10([" + SUPERSCRIPT_CHARS + "])', '1e\\1'), "
            + "'^-10([" + SUPERSCRIPT_CHARS + "])', '-1e\\1'), " + "'" + SUPERSCRIPT_CHARS
            + "', '0123456789+-') ELSE r.value END)";

    private static final String NUMERIC_CAST = "CAST(" + NUMERIC_VALUE + " AS numeric)";

    private static final String IS_NUMERIC = NUMERIC_VALUE + " ~ '^-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?$'";

    private static final String THRESHOLD_MATCH = "  FROM clinlims.compliance_threshold ct "
            + "  JOIN clinlims.parameter_group pg ON pg.id = ct.group_id "
            + "  JOIN clinlims.sample_compliance_standards scs2 ON scs2.sample_id = s.id "
            + "       AND scs2.compliance_standard_id = pg.standard_id "
            + "  WHERE (ct.test_id = a.test_id OR (ct.test_id IS NULL AND LOWER(ct.parameter_code) = LOWER(t.name))) "
            + "    AND ct.is_active = TRUE AND ct.archived = FALSE ";

    private static final String MEETS_LIMIT = "CASE WHEN " + IS_NUMERIC + " THEN COALESCE(CASE ct.threshold_type "
            + "  WHEN 'RANGE' THEN " + NUMERIC_CAST + " BETWEEN ct.min_value AND ct.max_value "
            + "  WHEN 'MINIMUM' THEN " + NUMERIC_CAST + " >= ct.min_value " + "  WHEN 'MAXIMUM' THEN " + NUMERIC_CAST
            + " <= ct.max_value " + "  WHEN 'EXACT' THEN " + NUMERIC_CAST
            + " = ct.target_value END, FALSE) ELSE FALSE END";

    private static final String IN_ZONE = "CASE WHEN " + IS_NUMERIC + " THEN COALESCE(" + NUMERIC_CAST
            + " BETWEEN ct.min_value AND ct.max_value, FALSE) ELSE FALSE END";

    private static final String LIMIT_TYPES = "('RANGE','MINIMUM','MAXIMUM','EXACT')";

    // LATERAL subqueries per (result, sample) pair, judging a value by the rule
    // ComplianceEvaluationServiceImpl applies (OGC-1615):
    //
    // limits_ct: for each of the order's standards that sets a limit
    // (RANGE/MINIMUM/MAXIMUM/EXACT) for the test, whether the value meets every
    // limit of that standard, and whether that standard's BORDERLINE advisory
    // zone covers it. The value passes when it meets every standard's limits; a
    // miss is MARGINAL only when the zone of the standard it missed covers it.
    // There is no implicit margin.
    //
    // display_ct: every limit, for the exceedance list.
    //
    // primary_ct: the one limit a trend chart draws next to a value (RANGE, then
    // MAXIMUM, MINIMUM, EXACT); it is for display only.
    private static final String THRESHOLD_JOIN = "LEFT JOIN LATERAL (SELECT COUNT(*) AS ct_count, "
            + "  BOOL_AND(std_pass) AS ct_pass, BOOL_AND(std_pass OR std_zone) AS ct_rescued FROM ("
            + "  SELECT BOOL_AND(CASE WHEN ct.threshold_type IN " + LIMIT_TYPES + " THEN " + MEETS_LIMIT
            + " ELSE TRUE END) AS std_pass, BOOL_OR(CASE WHEN ct.threshold_type = 'BORDERLINE' THEN " + IN_ZONE
            + " ELSE FALSE END) AS std_zone " + THRESHOLD_MATCH + "    AND ct.threshold_type IN "
            + "('RANGE','MINIMUM','MAXIMUM','EXACT','BORDERLINE') GROUP BY pg.standard_id "
            + "  HAVING COUNT(*) FILTER (WHERE ct.threshold_type IN " + LIMIT_TYPES + ") > 0"
            + ") per_standard) limits_ct ON TRUE " + "LEFT JOIN LATERAL (SELECT STRING_AGG(CASE ct.threshold_type "
            + "      WHEN 'RANGE' THEN CAST(TRIM_SCALE(ct.min_value) AS text) || ' to ' || "
            + "      CAST(TRIM_SCALE(ct.max_value) AS text) "
            + "      WHEN 'MINIMUM' THEN '>= ' || CAST(TRIM_SCALE(ct.min_value) AS text) "
            + "      WHEN 'MAXIMUM' THEN '<= ' || CAST(TRIM_SCALE(ct.max_value) AS text) "
            + "      WHEN 'EXACT' THEN '= ' || CAST(TRIM_SCALE(ct.target_value) AS text) END "
            + "      || COALESCE(' ' || ct.units, ''), '; ' ORDER BY ct.sort_order, ct.id) AS ct_display "
            + THRESHOLD_MATCH + "    AND ct.threshold_type IN " + LIMIT_TYPES + ") display_ct ON TRUE "
            + "LEFT JOIN LATERAL (SELECT ct.threshold_type AS ct_type, ct.min_value AS ct_min, "
            + "  ct.max_value AS ct_max, ct.target_value AS ct_target " + THRESHOLD_MATCH
            + "    AND ct.threshold_type IN " + LIMIT_TYPES + " ORDER BY CASE ct.threshold_type "
            + "      WHEN 'RANGE' THEN 1 WHEN 'MAXIMUM' THEN 2 WHEN 'MINIMUM' THEN 3 WHEN 'EXACT' THEN 4 END LIMIT 1"
            + ") primary_ct ON TRUE ";

    // Meets every limit of every standard
    private static final String PRIMARY_PASSES = "COALESCE(limits_ct.ct_pass, FALSE)";

    // Has at least one limit to be judged against
    private static final String HAS_PRIMARY = "limits_ct.ct_count > 0";

    // Every standard it misses has an advisory zone that covers it
    private static final String IN_BORDERLINE = "COALESCE(limits_ct.ct_rescued, FALSE)";

    private static final String IS_PASSING = IS_NUMERIC + " AND " + HAS_PRIMARY + " AND " + PRIMARY_PASSES;

    // Judged against a threshold: the compliance rate's denominator. A result no
    // threshold applies to is neither compliant nor non-compliant, as in
    // ComplianceEvaluationServiceImpl, so it does not lower the rate (OGC-1192).
    private static final String IS_EVALUATED = IS_NUMERIC + " AND " + HAS_PRIMARY;

    private static final String EVALUATED_CNT = "SUM(CASE WHEN " + IS_EVALUATED + " THEN 1 ELSE 0 END)";

    // FAIL: outside primary AND outside borderline advisory zone (or no borderline
    // defined)
    private static final String IS_FAILING = IS_NUMERIC + " AND " + HAS_PRIMARY + " AND NOT " + PRIMARY_PASSES
            + " AND NOT (" + IN_BORDERLINE + ")";

    // MARGINAL: outside primary but within the BORDERLINE advisory zone
    private static final String IS_MARGINAL = IS_NUMERIC + " AND " + HAS_PRIMARY + " AND NOT " + PRIMARY_PASSES
            + " AND (" + IN_BORDERLINE + ")";

    private static final String COMPLIANCE_EXPR = "CASE " + "WHEN " + IS_FAILING + " THEN 'FAIL' " + "WHEN "
            + IS_MARGINAL + " THEN 'MARGINAL' " + "WHEN " + IS_PASSING + " THEN 'PASS' " + "ELSE NULL END";

    @PersistenceContext
    private EntityManager em;

    @Autowired
    private IStatusService statusService;

    private static final String SITE_JOIN = "JOIN clinlims.observation_history oh_site "
            + "  ON oh_site.sample_id = s.id " + "  AND oh_site.observation_history_type_id = "
            + "    (SELECT id FROM clinlims.observation_history_type WHERE type_name = '" + ENV_SITE_TYPE + "') "
            + "JOIN clinlims.vector_sampling_site vss ON CAST(vss.id AS text) = oh_site.value ";

    // Core FROM + JOIN block shared by all result queries.
    // result → analysis → test → sample_item → sample → site (via obs_history)
    // THRESHOLD_JOIN resolves compliance_threshold for each (result, sample) pair.
    /**
     * Every result the Compliance Report judges is counted here too. A test made in
     * the Test Catalog is saved as not reportable, so filtering on the reportable
     * flag left those results out of the dashboard while the report and certificate
     * graded them (OGC-1615). Only validated (Finalized) results are counted, as on
     * the report: a result edited after release, or a cancelled test, is not. A QC
     * sample's result (duplicate, blank or control) checks the laboratory's run,
     * not the site's water, so it is left out as the report leaves it out.
     */
    private String coreFrom() {
        return "FROM clinlims.result r " + "JOIN clinlims.analysis a ON r.analysis_id = a.id AND a.status_id = "
                + Integer.parseInt(statusService.getStatusID(AnalysisStatus.Finalized)) + " "
                + "JOIN clinlims.test t ON a.test_id = t.id " + "JOIN clinlims.sample_item si ON a.sampitem_id = si.id "
                + "AND NOT EXISTS (SELECT 1 FROM clinlims.sample_item_qc_profile qcp WHERE qcp.sample_item_id = si.id) "
                + "JOIN clinlims.sample s ON si.samp_id = s.id " + SITE_JOIN + THRESHOLD_JOIN;
    }

    /**
     * Orders are counted from the samples themselves, not from their result rows,
     * so an order counts once however many results it has, and an order with no
     * result yet still counts (OGC-1192).
     */
    private String ordersFrom() {
        return "FROM clinlims.sample s JOIN clinlims.sample_item si ON si.samp_id = s.id " + SITE_JOIN;
    }

    private static final String ORDERS_WHERE = "WHERE CAST(si.collection_date AS date) BETWEEN :start AND :end "
            + "AND s.domain = 'E' ";

    private void applyFilters(StringBuilder sql, List<String> siteIds, String standardId) {
        if (siteIds != null && !siteIds.isEmpty()) {
            sql.append("AND CAST(vss.id AS text) IN (:siteIds) ");
        }
        if (standardId != null && !standardId.isBlank()) {
            sql.append("AND EXISTS (" + "SELECT 1 FROM clinlims.sample_compliance_standards scs "
                    + "WHERE scs.sample_id = s.id AND CAST(scs.compliance_standard_id AS text) = :standardId) ");
        }
    }

    private void setParams(Query q, List<String> siteIds, String standardId, LocalDate start, LocalDate end) {
        q.setParameter("start", start);
        q.setParameter("end", end);
        if (siteIds != null && !siteIds.isEmpty())
            q.setParameter("siteIds", siteIds);
        if (standardId != null && !standardId.isBlank())
            q.setParameter("standardId", standardId);
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardSummaryDTO getSummary(List<String> siteIds, String standardId, LocalDate start, LocalDate end) {
        DashboardSummaryDTO dto = getSummaryRaw(siteIds, standardId, start, end);

        long days = ChronoUnit.DAYS.between(start, end) + 1;
        LocalDate priorEnd = start.minusDays(1);
        LocalDate priorStart = priorEnd.minusDays(days - 1);
        DashboardSummaryDTO prior = getSummaryRaw(siteIds, standardId, priorStart, priorEnd);

        DashboardSummaryDTO.TrendDTO trend = new DashboardSummaryDTO.TrendDTO();
        trend.setTotalOrders(dto.getTotalOrders() - prior.getTotalOrders());
        trend.setTotalExceedances(dto.getTotalExceedances() - prior.getTotalExceedances());
        trend.setSitesMonitored(dto.getSitesMonitored() - prior.getSitesMonitored());
        if (dto.getComplianceRate() != null && prior.getComplianceRate() != null) {
            trend.setComplianceRate(BigDecimal.valueOf(dto.getComplianceRate() - prior.getComplianceRate())
                    .setScale(1, RoundingMode.HALF_UP).doubleValue());
        }
        dto.setTrend(trend);
        return dto;
    }

    private DashboardSummaryDTO getSummaryRaw(List<String> siteIds, String standardId, LocalDate start, LocalDate end) {
        StringBuilder sql = new StringBuilder("SELECT " + EVALUATED_CNT + " AS evaluated_cnt, " + "SUM(CASE WHEN "
                + IS_PASSING + " THEN 1 ELSE 0 END) AS passing_cnt, " + "SUM(CASE WHEN (" + IS_FAILING + ") OR ("
                + IS_MARGINAL + ") THEN 1 ELSE 0 END) AS exceedance_cnt ");
        sql.append(coreFrom());
        sql.append("WHERE CAST(si.collection_date AS date) BETWEEN :start AND :end AND s.domain = 'E' ");
        applyFilters(sql, siteIds, standardId);

        Query q = em.createNativeQuery(sql.toString());
        setParams(q, siteIds, standardId, start, end);

        Object[] row = (Object[]) q.getSingleResult();
        long evaluated = row[0] == null ? 0L : ((Number) row[0]).longValue();
        long passing = row[1] == null ? 0L : ((Number) row[1]).longValue();

        StringBuilder ordersSql = new StringBuilder(
                "SELECT COUNT(DISTINCT s.id) AS order_cnt, COUNT(DISTINCT vss.id) AS site_cnt ");
        ordersSql.append(ordersFrom()).append(ORDERS_WHERE);
        applyFilters(ordersSql, siteIds, standardId);
        Query oq = em.createNativeQuery(ordersSql.toString());
        setParams(oq, siteIds, standardId, start, end);
        Object[] orders = (Object[]) oq.getSingleResult();

        DashboardSummaryDTO dto = new DashboardSummaryDTO();
        dto.setTotalOrders(orders[0] == null ? 0 : ((Number) orders[0]).intValue());
        dto.setTotalExceedances(row[2] == null ? 0 : ((Number) row[2]).intValue());
        dto.setSitesMonitored(orders[1] == null ? 0 : ((Number) orders[1]).intValue());
        dto.setComplianceRate(evaluated == 0 ? null
                : BigDecimal.valueOf(passing * 100.0 / evaluated).setScale(1, RoundingMode.HALF_UP).doubleValue());
        return dto;
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardTrendDTO getTrend(List<String> siteIds, String standardId, LocalDate start, LocalDate end) {
        StringBuilder sql = new StringBuilder(
                "SELECT TO_CHAR(CAST(si.collection_date AS date), 'YYYY-MM-DD') AS coll_date, "
                        + "CAST(vss.id AS text) AS site_id, vss.name AS site_name, vss.code AS site_code, "
                        + "COUNT(r.id) AS total_cnt, " + "SUM(CASE WHEN " + IS_PASSING
                        + " THEN 1 ELSE 0 END) AS passing_cnt, " + EVALUATED_CNT + " AS evaluated_cnt ");
        sql.append(coreFrom());
        sql.append("WHERE CAST(si.collection_date AS date) BETWEEN :start AND :end AND s.domain = 'E' ");
        applyFilters(sql, siteIds, standardId);
        sql.append("GROUP BY CAST(si.collection_date AS date), vss.id, vss.name, vss.code "
                + "ORDER BY CAST(si.collection_date AS date), vss.id");

        Query q = em.createNativeQuery(sql.toString());
        setParams(q, siteIds, standardId, start, end);

        Map<String, SiteSeriesDTO> siteMap = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = (List<Object[]>) q.getResultList();
        for (Object[] r : rows) {
            String date = (String) r[0];
            String sid = (String) r[1];
            String sname = (String) r[2];
            String scode = (String) r[3];
            long total = ((Number) r[4]).longValue();
            long passing = ((Number) r[5]).longValue();
            long evaluated = ((Number) r[6]).longValue();
            if (evaluated == 0) {
                continue;
            }
            siteMap.computeIfAbsent(sid, id -> {
                SiteSeriesDTO s = new SiteSeriesDTO();
                s.setSiteId(id);
                s.setSiteName(sname);
                s.setSiteCode(scode);
                s.setDataPoints(new ArrayList<>());
                return s;
            });
            MonthDataPointDTO pt = new MonthDataPointDTO();
            pt.setMonth(date);
            pt.setTotalResults((int) total);
            pt.setLowData(evaluated < LOW_DATA_THRESHOLD);
            pt.setComplianceRate(
                    BigDecimal.valueOf(passing * 100.0 / evaluated).setScale(1, RoundingMode.HALF_UP).doubleValue());
            siteMap.get(sid).getDataPoints().add(pt);
        }

        DashboardTrendDTO dto = new DashboardTrendDTO();
        dto.setSeries(new ArrayList<>(siteMap.values()));
        return dto;
    }

    @Override
    @Transactional(readOnly = true)
    public SiteParameterTrendDTO getSiteParameters(String siteId, String standardId, LocalDate start, LocalDate end) {
        Query snq = em
                .createNativeQuery("SELECT name FROM clinlims.vector_sampling_site WHERE CAST(id AS text) = :sid");
        snq.setParameter("sid", siteId);
        String siteName;
        try {
            siteName = (String) snq.getSingleResult();
        } catch (Exception e) {
            siteName = siteId;
        }

        StringBuilder sql = new StringBuilder(
                "SELECT TO_CHAR(CAST(si.collection_date AS date), 'YYYY-MM-DD') AS coll_date, "
                        + "t.name AS param_name, " + "AVG(CASE WHEN " + IS_NUMERIC + " THEN " + NUMERIC_CAST
                        + " END) AS avg_val, " + "MAX(CASE WHEN " + IS_NUMERIC + " THEN " + NUMERIC_CAST
                        + " END) AS max_val, " + "SUM(CASE WHEN " + IS_FAILING + " THEN 1 ELSE 0 END) AS exceedances, "
                        + "MIN(primary_ct.ct_max) AS threshold_max, " + "MIN(primary_ct.ct_min) AS threshold_min, "
                        + "MIN(primary_ct.ct_type) AS threshold_type, "
                        + "MIN(primary_ct.ct_target) AS threshold_target ");
        sql.append(coreFrom());
        sql.append("WHERE oh_site.value = :siteId "
                + "AND CAST(si.collection_date AS date) BETWEEN :start AND :end AND s.domain = 'E' ");
        if (standardId != null && !standardId.isBlank()) {
            sql.append("AND EXISTS (SELECT 1 FROM clinlims.sample_compliance_standards scs "
                    + "WHERE scs.sample_id = s.id AND CAST(scs.compliance_standard_id AS text) = :standardId) ");
        }
        sql.append("GROUP BY CAST(si.collection_date AS date), t.name "
                + "ORDER BY t.name, CAST(si.collection_date AS date)");

        Query q = em.createNativeQuery(sql.toString());
        q.setParameter("siteId", siteId);
        q.setParameter("start", start);
        q.setParameter("end", end);
        if (standardId != null && !standardId.isBlank())
            q.setParameter("standardId", standardId);

        Map<String, ParameterSeriesDTO> paramMap = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = (List<Object[]>) q.getResultList();
        for (Object[] r : rows) {
            String pname = (String) r[1];
            paramMap.computeIfAbsent(pname, n -> {
                ParameterSeriesDTO p = new ParameterSeriesDTO();
                p.setParameterCode(n);
                p.setDisplayName(n);
                String ttype = r[7] != null ? (String) r[7] : "MAXIMUM";
                // Show the relevant bound as the threshold reference line
                Number bound = "MINIMUM".equals(ttype) ? (Number) r[6]
                        : "EXACT".equals(ttype) ? (Number) r[8] : (Number) r[5];
                if (bound != null)
                    p.setThreshold(BigDecimal.valueOf(bound.doubleValue()).setScale(3, RoundingMode.HALF_UP));
                p.setThresholdType(ttype);
                p.setDataPoints(new ArrayList<>());
                return p;
            });
            ParameterDataPointDTO pt = new ParameterDataPointDTO();
            pt.setMonth((String) r[0]);
            if (r[2] != null)
                pt.setAvgValue(BigDecimal.valueOf(((Number) r[2]).doubleValue()).setScale(3, RoundingMode.HALF_UP)
                        .doubleValue());
            if (r[3] != null)
                pt.setMaxValue(BigDecimal.valueOf(((Number) r[3]).doubleValue()).setScale(3, RoundingMode.HALF_UP)
                        .doubleValue());
            pt.setExceedanceCount(r[4] == null ? 0 : ((Number) r[4]).intValue());
            paramMap.get(pname).getDataPoints().add(pt);
        }

        SiteParameterTrendDTO dto = new SiteParameterTrendDTO();
        dto.setSiteId(siteId);
        dto.setSiteName(siteName);
        dto.setParameters(new ArrayList<>(paramMap.values()));
        return dto;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SiteComparisonDTO> getSiteComparison(String standardId, LocalDate start, LocalDate end) {
        StringBuilder inner = new StringBuilder("SELECT CAST(vss.id AS text) AS site_id, vss.name AS site_name, "
                + EVALUATED_CNT + " AS evaluated_cnt, " + "SUM(CASE WHEN " + IS_PASSING
                + " THEN 1 ELSE 0 END) AS passing_cnt, " + "SUM(CASE WHEN (" + IS_FAILING + ") OR (" + IS_MARGINAL
                + ") THEN 1 ELSE 0 END) AS failing_cnt ");
        inner.append(coreFrom());
        inner.append("WHERE CAST(si.collection_date AS date) BETWEEN :start AND :end AND s.domain = 'E' ");
        applyFilters(inner, null, standardId);
        inner.append("GROUP BY vss.id, vss.name");

        StringBuilder sql = new StringBuilder(
                "SELECT site_id, site_name, evaluated_cnt, passing_cnt, failing_cnt FROM (").append(inner)
                .append(") subq ORDER BY passing_cnt * 100.0 / NULLIF(evaluated_cnt, 0) ASC");

        Query q = em.createNativeQuery(sql.toString());
        q.setParameter("start", start);
        q.setParameter("end", end);
        if (standardId != null && !standardId.isBlank())
            q.setParameter("standardId", standardId);

        StringBuilder ordersSql = new StringBuilder(
                "SELECT CAST(vss.id AS text) AS site_id, vss.name AS site_name, COUNT(DISTINCT s.id) AS order_cnt ");
        ordersSql.append(ordersFrom()).append(ORDERS_WHERE);
        applyFilters(ordersSql, null, standardId);
        ordersSql.append("GROUP BY vss.id, vss.name ORDER BY vss.name");
        Query oq = em.createNativeQuery(ordersSql.toString());
        setParams(oq, null, standardId, start, end);
        Map<String, Integer> ordersBySite = new LinkedHashMap<>();
        Map<String, String> siteNames = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> orderRows = (List<Object[]>) oq.getResultList();
        for (Object[] r : orderRows) {
            ordersBySite.put((String) r[0], ((Number) r[2]).intValue());
            siteNames.put((String) r[0], (String) r[1]);
        }

        List<SiteComparisonDTO> result = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = (List<Object[]>) q.getResultList();
        for (Object[] r : rows) {
            long evaluated = ((Number) r[2]).longValue();
            long passing = ((Number) r[3]).longValue();
            Double rate = evaluated == 0 ? null
                    : BigDecimal.valueOf(passing * 100.0 / evaluated).setScale(1, RoundingMode.HALF_UP).doubleValue();
            SiteComparisonDTO dto = new SiteComparisonDTO();
            dto.setSiteId((String) r[0]);
            dto.setSiteName((String) r[1]);
            dto.setTotalOrders(ordersBySite.getOrDefault((String) r[0], 0));
            dto.setExceedances(r[4] == null ? 0 : ((Number) r[4]).intValue());
            dto.setComplianceRate(rate);
            dto.setColorBand(rate == null ? null
                    : rate >= 90.0 ? SiteComparisonDTO.ColorBand.GREEN
                            : rate >= 70.0 ? SiteComparisonDTO.ColorBand.YELLOW : SiteComparisonDTO.ColorBand.RED);
            result.add(dto);
            siteNames.remove(dto.getSiteId());
        }
        for (Map.Entry<String, String> site : siteNames.entrySet()) {
            SiteComparisonDTO dto = new SiteComparisonDTO();
            dto.setSiteId(site.getKey());
            dto.setSiteName(site.getValue());
            dto.setTotalOrders(ordersBySite.get(site.getKey()));
            dto.setExceedances(0);
            result.add(dto);
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedExceedanceDTO getExceedances(List<String> siteIds, String standardId, LocalDate start, LocalDate end,
            int page, int size, String sortBy, String sortDir) {
        String orderCol = "parameter".equals(sortBy) ? "param_name"
                : "site".equals(sortBy) ? "site_name"
                        : "status".equals(sortBy) ? "compliance_status" : "collection_date";
        String dir = "asc".equalsIgnoreCase(sortDir) ? "ASC" : "DESC";

        // Every limit the value is judged against, e.g. ">= 0.2; <= 5"
        String thresholdExpr = "display_ct.ct_display";

        StringBuilder sql = new StringBuilder("SELECT si.collection_date, s.accession_number, "
                + "CAST(vss.id AS text) AS site_id, vss.name AS site_name, "
                + "t.name AS param_name, r.value AS result_val, " + COMPLIANCE_EXPR + " AS compliance_status, "
                + thresholdExpr + " AS threshold_display ");
        sql.append(coreFrom());
        sql.append("WHERE CAST(si.collection_date AS date) BETWEEN :start AND :end AND s.domain = 'E' ");
        applyFilters(sql, siteIds, standardId);
        sql.append("AND (" + IS_FAILING + " OR " + IS_MARGINAL + ") ");
        sql.append("ORDER BY ").append(orderCol).append(" ").append(dir).append(" LIMIT :lim OFFSET :off");

        Query q = em.createNativeQuery(sql.toString());
        setParams(q, siteIds, standardId, start, end);
        long offset = (long) Math.max(page, 0) * Math.max(size, 1);
        q.setParameter("lim", size);
        q.setParameter("off", offset);

        StringBuilder cntSql = new StringBuilder("SELECT COUNT(*) FROM (SELECT r.id ");
        cntSql.append(coreFrom());
        cntSql.append("WHERE CAST(si.collection_date AS date) BETWEEN :start AND :end AND s.domain = 'E' ");
        applyFilters(cntSql, siteIds, standardId);
        cntSql.append("AND (" + IS_FAILING + " OR " + IS_MARGINAL + ")) subq");
        Query cq = em.createNativeQuery(cntSql.toString());
        setParams(cq, siteIds, standardId, start, end);
        int total = ((Number) cq.getSingleResult()).intValue();

        List<PagedExceedanceDTO.ExceedanceItemDTO> items = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = (List<Object[]>) q.getResultList();
        for (Object[] r : rows) {
            PagedExceedanceDTO.ExceedanceItemDTO item = new PagedExceedanceDTO.ExceedanceItemDTO();
            item.setDate(r[0] == null ? "" : r[0].toString());
            item.setLabNumber(r[1] == null ? "" : (String) r[1]);
            item.setSiteId((String) r[2]);
            item.setSiteName((String) r[3]);
            item.setParameter((String) r[4]);
            item.setResult(r[5] == null ? "" : (String) r[5]);
            item.setStatus(r[6] == null ? "MARGINAL" : (String) r[6]);
            item.setThreshold(r[7] == null ? "" : (String) r[7]);
            items.add(item);
        }

        PagedExceedanceDTO dto = new PagedExceedanceDTO();
        dto.setTotalCount(total);
        dto.setPage(page);
        dto.setPageSize(size);
        dto.setItems(items);
        return dto;
    }
}
