package org.openelisglobal.qa.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.qa.dto.QaOverviewSummary;
import org.openelisglobal.qa.dto.QaOverviewSummary.ActivityItem;
import org.openelisglobal.qc.dto.InstrumentQCStatus;
import org.openelisglobal.qc.service.QCDashboardService;
import org.openelisglobal.referencetables.service.ReferenceTablesService;
import org.openelisglobal.referencetables.valueholder.ReferenceTables;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Integration tests for the QA Overview aggregation service (OGC-694).
 *
 * <p>
 * QC fixture rows (instruments, results, violations) come from
 * testdata/qc-dashboard.xml — the same dataset QCDashboardServiceTest verifies
 * — then violation timestamps are re-pinned relative to "now" so the 24h/week
 * windows are deterministic: viol-001 and viol-002 land seconds ago (inside
 * both windows), everything else lands before the week started. The
 * electronic_signature / history / sample_eqa tables are cleaned through
 * qa-overview-clean.xml (the managed truncate path — the base class runs
 * non-transactionally, so ad-hoc DELETEs would leak into later tests) and
 * seeded directly.
 */
public class QaOverviewServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private QaOverviewService qaOverviewService;

    @Autowired
    private QCDashboardService dashboardService;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ReferenceTablesService referenceTablesService;

    private JdbcTemplate jdbc;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        // Empty the activity tables first: clearing history truncates with CASCADE,
        // and an analyzer confirmation table now carries a foreign key to it, so the
        // cascade reaches the QC tables. Seeding QC afterwards keeps those rows.
        executeDataSetWithStateManagement("testdata/qa-overview-clean.xml");
        executeDataSetWithStateManagement("testdata/qc-dashboard.xml");
        jdbc = new JdbcTemplate(dataSource);
        seedTimeline();
    }

    private Timestamp secondsAgo(int seconds) {
        return Timestamp.from(Instant.now().minus(seconds, ChronoUnit.SECONDS));
    }

    private Instant weekStartInstant() {
        return LocalDate.now().with(DayOfWeek.MONDAY).atStartOfDay(ZoneId.systemDefault()).toInstant();
    }

    private Timestamp beforeWeekStart() {
        return Timestamp.from(weekStartInstant().minus(2, ChronoUnit.DAYS));
    }

    private void seedTimeline() {
        // All dataset violations out of every window, then pin two just-now
        jdbc.update("UPDATE qc_rule_violation SET violation_date_time = ?", beforeWeekStart());
        jdbc.update("UPDATE qc_rule_violation SET violation_date_time = ? WHERE id = 'viol-001'", secondsAgo(2));
        jdbc.update("UPDATE qc_rule_violation SET violation_date_time = ? WHERE id = 'viol-002'", secondsAgo(6));

        String esigInsert = "INSERT INTO electronic_signature (id, signer_id, signer_name_printed,"
                + " signature_meaning, signed_at, record_type, record_id, session_signing_sequence, auth_method)"
                + " VALUES (nextval('electronic_signature_seq'), 1, ?, ?, ?, 'RESULT', ?, 1, 'LOCAL')";
        jdbc.update(esigInsert, "Alice Tech", "AUTHORED", secondsAgo(4), 101L);
        jdbc.update(esigInsert, "Bob Supervisor", "VALIDATED_AND_RELEASED", secondsAgo(8), 102L);
        jdbc.update(esigInsert, "Old Signer", "AUTHORED", beforeWeekStart(), 103L);

        // Seed against a whitelisted audit reference table so the tile's scoped
        // count (matching the System Audit Trail) picks these rows up.
        ReferenceTables auditTable = referenceTablesService.getReferenceTableByName("DICTIONARY");
        int auditTableId = Integer.parseInt(auditTable.getId());
        String historyInsert = "INSERT INTO history (id, reference_id, reference_table, timestamp, activity,"
                + " sys_user_id) VALUES (?, 1, ?, ?, 'U', 1)";
        jdbc.update(historyInsert, 9900001L, auditTableId, secondsAgo(3));
        jdbc.update(historyInsert, 9900002L, auditTableId, secondsAgo(5));
        jdbc.update(historyInsert, 9900003L, auditTableId, beforeWeekStart());
    }

    /**
     * The in-window rows are seeded 2-8 seconds in the past; within the first
     * minute after the weekly Monday-00:00 boundary they would fall into last week.
     * Skip rather than flake in that one-minute weekly window.
     */
    private void assumeNotAtWeekBoundary() {
        Assume.assumeTrue("within 60s of the week boundary — in-week seeds would straddle it",
                Instant.now().isAfter(weekStartInstant().plusSeconds(60)));
    }

    @Test
    public void getSummary_countsThisWeeksViolationsAuditAndSignatures() {
        assumeNotAtWeekBoundary();
        QaOverviewSummary summary = qaOverviewService.getSummary();

        assertEquals(LocalDate.now().with(DayOfWeek.MONDAY).toString(), summary.week.weekStart);
        assertEquals(weekStartInstant().toString(), summary.week.weekStartInstant);

        assertEquals(2, summary.qc.violations24h);
        assertEquals(2, summary.qc.violationsThisWeek);
        assertEquals(Long.valueOf(1), summary.qc.weekRuleBreakdown.get("1_3s"));
        assertEquals(Long.valueOf(1), summary.qc.weekRuleBreakdown.get("2_2s"));

        assertEquals(2, summary.week.auditEntries);
        assertEquals(2, summary.week.signatureEvents);
    }

    @Test
    public void getSummary_instrumentRollupIsInternallyConsistent() {
        QaOverviewSummary summary = qaOverviewService.getSummary();

        List<InstrumentQCStatus> instruments = dashboardService.getAllInstrumentComplianceStatus();
        assertEquals(Set.of("100", "200", "300", "400", "500", "600"),
                instruments.stream().map(InstrumentQCStatus::getInstrumentId).collect(Collectors.toSet()));
        assertEquals(6, summary.qc.totalInstruments);
        assertEquals("NOT_CONFIGURED", instruments.stream().filter(item -> "300".equals(item.getInstrumentId()))
                .findFirst().orElseThrow().getComplianceColor());
        // Active instruments without QC remain in the inventory, but must not
        // count as compliant. Historical results can also fall outside the window.
        long notConfigured = instruments.stream().filter(item -> "NOT_CONFIGURED".equals(item.getComplianceColor()))
                .count();
        assertEquals(summary.qc.totalInstruments, summary.qc.compliantInstruments + summary.qc.warningInstruments
                + summary.qc.nonCompliantInstruments + notConfigured);
        assertTrue(summary.qc.nonCompliantInstruments >= 1);
    }

    @Test
    public void getSummary_emptyEqaYieldsZeroCounts() {
        QaOverviewSummary summary = qaOverviewService.getSummary();

        assertEquals(0, summary.eqa.open);
        assertEquals(0, summary.eqa.overdue);
        assertEquals(0, summary.eqa.dueSoon14d);
    }

    @Test
    public void getSummary_activityMergesSignaturesAndQcAlertsNewestFirst() {
        assumeNotAtWeekBoundary();
        QaOverviewSummary summary = qaOverviewService.getSummary();

        List<ActivityItem> activity = summary.activity;
        assertEquals(4, activity.size());
        for (int i = 1; i < activity.size(); i++) {
            // Instant.parse, not string compare: Instant.toString() emits
            // variable fractional precision.
            assertTrue("activity must be newest-first",
                    !Instant.parse(activity.get(i - 1).timestamp).isBefore(Instant.parse(activity.get(i).timestamp)));
        }

        List<ActivityItem> esig = activity.stream().filter(a -> ActivityItem.TYPE_ESIG.equals(a.type))
                .collect(Collectors.toList());
        assertEquals(2, esig.size());
        assertEquals("Alice Tech", esig.get(0).actor);
        assertEquals("AUTHORED", esig.get(0).meaning);
        assertEquals("RESULT", esig.get(0).recordType);
        assertEquals(Long.valueOf(101), esig.get(0).recordId);

        List<ActivityItem> qcAlerts = activity.stream().filter(a -> ActivityItem.TYPE_QC_VIOLATION.equals(a.type))
                .collect(Collectors.toList());
        assertEquals(2, qcAlerts.size());
        assertEquals("1_3s", qcAlerts.get(0).ruleCode);
        assertEquals("REJECTION", qcAlerts.get(0).severity);
        assertNotNull(qcAlerts.get(0).instrumentName);
    }

    @Test
    public void getSummary_activityNamesWhatEachSignatureWasGivenOn() {
        assumeNotAtWeekBoundary();
        jdbc.update("INSERT INTO electronic_signature (id, signer_id, signer_name_printed, signature_meaning,"
                + " signed_at, record_type, record_id, session_signing_sequence, auth_method) VALUES"
                + " (nextval('electronic_signature_seq'), 1, 'Quinn QC', 'REVIEWED', ?, 'QC_RESULT', 42, 1, 'LOCAL')",
                secondsAgo(1));

        ActivityItem signed = qaOverviewService.getSummary().activity.stream()
                .filter(item -> "Quinn QC".equals(item.actor)).findFirst().orElseThrow();

        assertEquals("QC result 42", signed.subject);
    }
}
