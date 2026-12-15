package org.openelisglobal.compliance.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.compliance.controller.rest.dto.DashboardSummaryDTO;
import org.openelisglobal.compliance.controller.rest.dto.MonthDataPointDTO;
import org.openelisglobal.compliance.controller.rest.dto.PagedExceedanceDTO;
import org.openelisglobal.compliance.controller.rest.dto.ParameterSeriesDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteComparisonDTO;
import org.openelisglobal.compliance.controller.rest.dto.SiteParameterTrendDTO;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The Environmental Compliance Dashboard's order counts (OGC-1192). "Total
 * Orders" counted result rows, so an order counted once per result and an order
 * with no result yet did not count at all: a freshly entered environmental
 * order left the dashboard at zero. The compliance rate also counted results no
 * threshold applies to as failures. The fixture has six results on four June
 * orders over three sites; see compliance-dashboard.xml.
 */
public class ComplianceDashboardQueryServiceIntegrationTest extends BaseWebContextSensitiveTest {

    private static final LocalDate JUNE_START = LocalDate.of(2026, 6, 1);
    private static final LocalDate JUNE_END = LocalDate.of(2026, 6, 30);

    @Autowired
    private ComplianceDashboardQueryService dashboardService;

    @Autowired
    private IStatusService statusService;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/compliance-dashboard.xml");
        setStatus("9101, 9102, 9103, 9104, 9105, 9106, 9107, 9108, 9109, 9110", AnalysisStatus.Finalized);
        jdbcTemplate.update("INSERT INTO clinlims.observation_history_type (id, type_name, description, lastupdated)"
                + " SELECT 9101, 'envSamplingSiteId', 'Sampling site id', now() WHERE NOT EXISTS"
                + " (SELECT 1 FROM clinlims.observation_history_type WHERE type_name = 'envSamplingSiteId')");
        jdbcTemplate.update("DELETE FROM clinlims.observation_history WHERE id BETWEEN 9101 AND 9107"
                + " OR sample_id BETWEEN 9101 AND 9107");
        String[][] siteBySample = { { "9101", "9101" }, { "9102", "9101" }, { "9103", "9102" }, { "9105", "9101" },
                { "9106", "9103" } };
        for (String[] row : siteBySample) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.observation_history"
                            + " (id, sample_id, observation_history_type_id, value_type, value, lastupdated)"
                            + " SELECT ?, ?, id, 'L', ?, now() FROM clinlims.observation_history_type"
                            + " WHERE type_name = 'envSamplingSiteId'",
                    Integer.parseInt(row[0]), Integer.parseInt(row[0]), row[1]);
        }
    }

    
    @After
    public void removeAddedThresholds() {
        jdbcTemplate.update("DELETE FROM clinlims.sample_item_qc_profile WHERE id = 'cd-qc-9111'");
        jdbcTemplate.update("DELETE FROM clinlims.compliance_threshold WHERE id IN (9102, 9103, 9104, 9105)");
        jdbcTemplate.update("DELETE FROM clinlims.sample_compliance_standards WHERE id IN (9104, 9105)");
        jdbcTemplate.update("DELETE FROM clinlims.parameter_group WHERE id IN (9102, 9103)");
        jdbcTemplate.update("DELETE FROM clinlims.compliance_standard WHERE id IN (9102, 9103)");
    }

    @Test
    public void totalOrdersCountsEachOrderOnceIncludingOrdersWithoutResults() {
        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals(4, summary.getTotalOrders());
    }

    @Test
    public void sitesMonitoredCountsSitesWithAnOrderInThePeriod() {
        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals(3, summary.getSitesMonitored());
    }

    @Test
    public void complianceRateCountsOnlyResultsJudgedAgainstAThreshold() {
        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals(80.0, summary.getComplianceRate(), 0.0001);
        assertEquals(1, summary.getTotalExceedances());
    }

    @Test
    public void siteComparisonRateLeavesOutResultsWithNoThreshold() {
        Map<String, SiteComparisonDTO> bySite = dashboardService.getSiteComparison(null, JUNE_START, JUNE_END).stream()
                .collect(Collectors.toMap(SiteComparisonDTO::getSiteId, site -> site));

        assertEquals(100.0, bySite.get("9101").getComplianceRate(), 0.0001);
        assertEquals(0.0, bySite.get("9102").getComplianceRate(), 0.0001);
    }

    @Test
    public void aSiteWithNoJudgedResultHasNoComplianceRate() {
        Map<String, SiteComparisonDTO> bySite = dashboardService.getSiteComparison(null, JUNE_START, JUNE_END).stream()
                .collect(Collectors.toMap(SiteComparisonDTO::getSiteId, site -> site));

        assertNull(bySite.get("9103").getComplianceRate());
        assertNull(bySite.get("9103").getColorBand());
        assertEquals(1, bySite.get("9103").getTotalOrders());
    }

    @Test
    public void aFilterWithNoJudgedResultHasNoSummaryComplianceRate() {
        DashboardSummaryDTO summary = dashboardService.getSummary(List.of("9103"), null, JUNE_START, JUNE_END);

        assertNull(summary.getComplianceRate());
        assertNull(summary.getTrend().getComplianceRate());
        assertEquals(1, summary.getTotalOrders());
    }

    @Test
    public void theRateTrendIsEmptyWhenThePriorPeriodHasNoJudgedResult() {
        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals(80.0, summary.getComplianceRate(), 0.0001);
        assertNull(summary.getTrend().getComplianceRate());
    }

    @Test
    public void theTrendHasNoPointForASiteWithNoJudgedResult() {
        assertTrue(dashboardService.getTrend(null, null, JUNE_START, JUNE_END).getSeries().stream()
                .noneMatch(series -> "9103".equals(series.getSiteId())));
    }

    @Test
    public void trendRateLeavesOutResultsWithNoThreshold() {
        MonthDataPointDTO siteAJune10 = dashboardService.getTrend(null, null, JUNE_START, JUNE_END).getSeries().stream()
                .filter(series -> "9101".equals(series.getSiteId())).findFirst().orElseThrow().getDataPoints().get(0);

        assertEquals(5, siteAJune10.getTotalResults());
        assertEquals(100.0, siteAJune10.getComplianceRate(), 0.0001);
    }

    @Test
    public void aSiteFilterCountsOnlyThatSitesOrders() {
        DashboardSummaryDTO summary = dashboardService.getSummary(List.of("9101"), null, JUNE_START, JUNE_END);

        assertEquals(2, summary.getTotalOrders());
        assertEquals(1, summary.getSitesMonitored());
    }

    @Test
    public void aStandardFilterCountsOnlyOrdersUnderThatStandard() {
        DashboardSummaryDTO summary = dashboardService.getSummary(null, "9101", JUNE_START, JUNE_END);

        assertEquals(2, summary.getTotalOrders());
    }

    @Test
    public void anOrderCollectedOutsideThePeriodIsNotCounted() {
        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31));

        assertEquals(1, summary.getTotalOrders());
    }

    @Test
    public void siteComparisonCountsOrdersNotResults() {
        Map<String, Integer> ordersBySite = dashboardService.getSiteComparison(null, JUNE_START, JUNE_END).stream()
                .collect(Collectors.toMap(SiteComparisonDTO::getSiteId, SiteComparisonDTO::getTotalOrders));

        assertEquals(Integer.valueOf(2), ordersBySite.get("9101"));
        assertEquals(Integer.valueOf(1), ordersBySite.get("9102"));
    }

    @Test
    public void aTrendPointWithFewJudgedResultsIsLowDataHoweverManyOthersItHas() {
        for (int id = 9111; id <= 9112; id++) {
            jdbcTemplate.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, analysis_type)"
                    + " VALUES (?, 9103, 9102, 'MANUAL')", id);
            setStatus(String.valueOf(id), AnalysisStatus.Finalized);
            jdbcTemplate.update("INSERT INTO clinlims.result (id, analysis_id, value, is_reportable, lastupdated)"
                    + " VALUES (?, ?, '4', 'Y', now())", id, id);
        }

        MonthDataPointDTO siteBJune12 = dashboardService.getTrend(null, null, JUNE_START, JUNE_END).getSeries().stream()
                .filter(series -> "9102".equals(series.getSiteId())).findFirst().orElseThrow().getDataPoints().get(0);

        assertEquals(3, siteBJune12.getTotalResults());
        assertTrue("one judged result is too few to trust", siteBJune12.isLowData());
    }

    @Test
    public void aSiteWithOrdersButNoResultsYetIsInTheSiteComparison() {
        jdbcTemplate
                .update("INSERT INTO clinlims.vector_sampling_site (id, code, name, active, sys_user_id, lastupdated)"
                        + " VALUES (9104, 'CD-D', 'Dashboard Site D', true, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample (id, accession_number, domain, entered_date, received_date,"
                + " is_confirmation, lastupdated) VALUES (9107, 'CD-9107', 'E', now(), now(), false, now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, collection_date,"
                + " lastupdated) VALUES (9107, 9107, 1, 1, '2026-06-20 07:00:00', now())");
        jdbcTemplate.update("INSERT INTO clinlims.observation_history"
                + " (id, sample_id, observation_history_type_id, value_type, value, lastupdated)"
                + " SELECT 9107, 9107, id, 'L', '9104', now() FROM clinlims.observation_history_type"
                + " WHERE type_name = 'envSamplingSiteId'");

        Map<String, SiteComparisonDTO> bySite = dashboardService.getSiteComparison(null, JUNE_START, JUNE_END).stream()
                .collect(Collectors.toMap(SiteComparisonDTO::getSiteId, site -> site));

        assertEquals(4, dashboardService.getSummary(null, null, JUNE_START, JUNE_END).getSitesMonitored());
        SiteComparisonDTO siteD = bySite.get("9104");
        assertEquals("Dashboard Site D", siteD.getSiteName());
        assertEquals(1, siteD.getTotalOrders());
        assertEquals(0, siteD.getExceedances());
        assertNull(siteD.getComplianceRate());
    }

    @Test
    public void everyLimitOfATestIsAppliedAndNoMarginIsAdded() {
        addThreshold(9102, "MAXIMUM", null, "7.3");

        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals("7.0 and 7.2 meet both 6-9 and <= 7.3; 7.4, 7.6 and 10.0 do not", 40.0,
                summary.getComplianceRate(), 0.0001);
        assertEquals(3, summary.getTotalExceedances());
        Map<String, String> statusByValue = dashboardService
                .getExceedances(null, null, JUNE_START, JUNE_END, 0, 20, "date", "asc").getItems().stream()
                .collect(Collectors.toMap(PagedExceedanceDTO.ExceedanceItemDTO::getResult,
                        PagedExceedanceDTO.ExceedanceItemDTO::getStatus));
        assertEquals(Map.of("7.4", "FAIL", "7.6", "FAIL", "10.0", "FAIL"), statusByValue);
        assertEquals("every limit, without trailing zeros", "6 to 9; <= 7.3",
                dashboardService.getExceedances(null, null, JUNE_START, JUNE_END, 0, 20, "date", "asc").getItems()
                        .get(0).getThreshold());
    }

    @Test
    public void getSiteParametersShowsTheExactTargetValueAsTheThresholdForAnExactLimit() {
        // A standard/group/threshold scoped to the Colour test (9102) only, so it
        // cannot be out-ranked by the fixture's pH RANGE threshold (type rank:
        // RANGE beats EXACT) when picking the "primary" limit to display.
        jdbcTemplate.update("INSERT INTO clinlims.compliance_standard (id, fhir_uuid, name, version, description,"
                + " issuing_body, regulation_number, country_region, status, effective_date, sys_user_id,"
                + " last_updated) VALUES (9103, gen_random_uuid(), 'Colour Standard', '2026', 'Colour standard',"
                + " 'Government', 'CD 3/2026', 'Indonesia', 'ACTIVE', '2024-01-01', 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.parameter_group (id, fhir_uuid, standard_id, name, description,"
                + " sort_order, is_mandatory, sys_user_id, last_updated) VALUES (9103, gen_random_uuid(), 9103,"
                + " 'Colour group', 'Colour', 1, true, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.compliance_threshold (id, fhir_uuid, group_id, test_id,"
                + " parameter_code, display_name, threshold_type, target_value, is_mandatory, is_active, archived,"
                + " sort_order, sys_user_id, last_updated) VALUES (9105, gen_random_uuid(), 9103, 9102, 'Colour',"
                + " 'Colour', 'EXACT', 5, true, true, false, 1, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_compliance_standards (id, sample_id,"
                + " compliance_standard_id, priority, created_date, last_updated)"
                + " VALUES (9105, 9101, 9103, 1, now(), now())");

        SiteParameterTrendDTO trend = dashboardService.getSiteParameters("9101", null, JUNE_START, JUNE_END);

        ParameterSeriesDTO colour = trend.getParameters().stream().filter(p -> "Colour".equals(p.getParameterCode()))
                .findFirst().orElseThrow();
        assertEquals("EXACT", colour.getThresholdType());
        assertEquals("the EXACT limit's target value should be shown, not left blank", 0,
                new BigDecimal("5.000").compareTo(colour.getThreshold()));
    }

    @Test
    public void aConfiguredAdvisoryZoneMakesAMissMarginal() {
        addThreshold(9102, "MAXIMUM", null, "7.3");
        addThreshold(9103, "BORDERLINE", "7.3", "7.5");

        Map<String, String> statusByValue = dashboardService
                .getExceedances(null, null, JUNE_START, JUNE_END, 0, 20, "date", "asc").getItems().stream()
                .collect(Collectors.toMap(PagedExceedanceDTO.ExceedanceItemDTO::getResult,
                        PagedExceedanceDTO.ExceedanceItemDTO::getStatus));

        assertEquals(Map.of("7.4", "MARGINAL", "7.6", "FAIL", "10.0", "FAIL"), statusByValue);
    }

    @Test
    public void aResultOfATestNotMarkedReportableIsStillJudged() {
        jdbcTemplate.update("UPDATE clinlims.result SET is_reportable = 'N' WHERE id = 9106");

        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals("the Test Catalog saves new tests as not reportable; the report still grades them", 1,
                summary.getTotalExceedances());
        assertEquals(80.0, summary.getComplianceRate(), 0.0001);
    }

    @Test
    public void anAdvisoryZoneOnlyExcusesAMissUnderItsOwnStandard() {
        addThreshold(9103, "BORDERLINE", "7.3", "7.5");
        jdbcTemplate.update("INSERT INTO clinlims.compliance_standard (id, fhir_uuid, name, version, description,"
                + " issuing_body, regulation_number, country_region, status, effective_date, sys_user_id, last_updated)"
                + " VALUES (9102, gen_random_uuid(), 'Second Standard', '2026', 'Second', 'Government', 'CD 2/2026',"
                + " 'Indonesia', 'ACTIVE', '2024-01-01', 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.parameter_group (id, fhir_uuid, standard_id, name, description,"
                + " sort_order, is_mandatory, sys_user_id, last_updated) VALUES (9102, gen_random_uuid(), 9102,"
                + " 'Second group', 'Second', 1, true, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.compliance_threshold (id, fhir_uuid, group_id, test_id,"
                + " parameter_code, display_name, threshold_type, max_value, is_mandatory, is_active, archived,"
                + " sort_order, sys_user_id, last_updated) VALUES (9104, gen_random_uuid(), 9102, 9101, 'pH', 'pH',"
                + " 'MAXIMUM', 7.3, true, true, false, 1, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_compliance_standards (id, sample_id, compliance_standard_id,"
                + " priority, created_date, last_updated) VALUES (9104, 9101, 9102, 1, now(), now())");

        Map<String, String> statusByValue = dashboardService
                .getExceedances(null, null, JUNE_START, JUNE_END, 0, 20, "date", "asc").getItems().stream()
                .collect(Collectors.toMap(PagedExceedanceDTO.ExceedanceItemDTO::getResult,
                        PagedExceedanceDTO.ExceedanceItemDTO::getStatus));

        assertEquals("7.4 misses the second standard's <= 7.3; only the first standard has a zone",
                Map.of("7.4", "FAIL", "7.6", "FAIL", "10.0", "FAIL"), statusByValue);
    }

    @Test
    public void aResultWaitingForValidationOrCancelledIsNotJudged() {
        setStatus("9106", AnalysisStatus.TechnicalAcceptance);
        setStatus("9104", AnalysisStatus.Canceled);

        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals("10.0 was edited and waits for validation; 7.6 was cancelled", 100.0, summary.getComplianceRate(),
                0.0001);
        assertEquals(0, summary.getTotalExceedances());
        assertTrue(dashboardService.getExceedances(null, null, JUNE_START, JUNE_END, 0, 20, "date", "asc").getItems()
                .isEmpty());
    }

    @Test
    public void aQcSamplesResultIsNotJudgedAgainstTheSitesStandard() {
        jdbcTemplate.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, collection_date,"
                + " lastupdated) VALUES (9111, 9101, 2, 1, '2026-06-10 07:00:00', now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_item_qc_profile (id, sample_item_id, qc_type,"
                + " parent_sample_item_id, expected_value, sys_user_id, last_updated)"
                + " VALUES ('cd-qc-9111', 9111, 'CONTROL', 9101, 12.0, 1, now())");
        jdbcTemplate.update("INSERT INTO clinlims.analysis (id, sampitem_id, test_id, analysis_type)"
                + " VALUES (9111, 9111, 9101, 'MANUAL')");
        setStatus("9111", AnalysisStatus.Finalized);
        jdbcTemplate.update("INSERT INTO clinlims.result (id, analysis_id, value, is_reportable, lastupdated)"
                + " VALUES (9111, 9111, '12.0', 'Y', now())");

        DashboardSummaryDTO summary = dashboardService.getSummary(null, null, JUNE_START, JUNE_END);

        assertEquals("the spiked control of site A's order is the lab's check, not site A's water", 80.0,
                summary.getComplianceRate(), 0.0001);
        assertEquals(1, summary.getTotalExceedances());
        assertTrue(dashboardService.getExceedances(null, null, JUNE_START, JUNE_END, 0, 20, "date", "asc").getItems()
                .stream().noneMatch(item -> "12.0".equals(item.getResult())));
        assertEquals(100.0,
                dashboardService.getSiteComparison(null, JUNE_START, JUNE_END).stream()
                        .filter(site -> "9101".equals(site.getSiteId())).findFirst().orElseThrow().getComplianceRate(),
                0.0001);
    }

    private void setStatus(String analysisIds, AnalysisStatus status) {
        jdbcTemplate.update(
                "UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (" + analysisIds + ")",
                statusService.getStatusID(status));
    }

    private void addThreshold(int id, String type, String min, String max) {
        jdbcTemplate.update("INSERT INTO clinlims.compliance_threshold (id, fhir_uuid, group_id, test_id,"
                + " parameter_code, display_name, threshold_type, min_value, max_value, is_mandatory, is_active,"
                + " archived, sort_order, sys_user_id, last_updated) VALUES (?, gen_random_uuid(), 9101, 9101, 'pH',"
                + " 'pH', ?, CAST(? AS numeric), CAST(? AS numeric), true, true, false, ?, 1, now())", id, type, min,
                max, id);
    }
}
