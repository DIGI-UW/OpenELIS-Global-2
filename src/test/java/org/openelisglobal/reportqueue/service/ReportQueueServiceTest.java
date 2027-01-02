package org.openelisglobal.reportqueue.service;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.service.AnalysisServiceImpl;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.services.TableIdService;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.internationalization.UiMessages;
import org.openelisglobal.microbiology.dao.MicroCaseAmendmentDAO;
import org.openelisglobal.microbiology.dao.MicroCaseAnalysisDAO;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.form.MicroPatientReportForm;
import org.openelisglobal.microbiology.service.MicroPatientReportService;
import org.openelisglobal.microbiology.service.MicroReportProjectionResult;
import org.openelisglobal.microbiology.service.MicroReportProjectionService;
import org.openelisglobal.microbiology.service.MicroReportReleaseService;
import org.openelisglobal.microbiology.service.MicroReportVersionService;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.openelisglobal.microbiology.valueholder.MicroCaseAmendment;
import org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis;
import org.openelisglobal.microbiology.valueholder.MicroCaseRole;
import org.openelisglobal.reportqueue.dao.ReportQueueCriteria;
import org.openelisglobal.reportqueue.dao.ReportQueueQueryDAO;
import org.openelisglobal.reportqueue.dto.ReportQueuePageDTO;
import org.openelisglobal.reportqueue.dto.ReportQueuePreferenceDTO;
import org.openelisglobal.reportqueue.dto.ReportQueueRequest;
import org.openelisglobal.reportqueue.dto.ReportQueueRowDTO;
import org.openelisglobal.reportqueue.dto.ReportQueueRowDetailDTO;
import org.openelisglobal.reportqueue.service.ReportQueueService.PrintOutcome;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.sample.override.service.SampleOrderOverrideService;
import org.openelisglobal.sample.override.valueholder.OverrideReasonCode;
import org.openelisglobal.sample.override.valueholder.OverrideType;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.service.UserService;
import org.openelisglobal.testsupport.PdfText;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The Report Print Queue on one clinical order (FRS OGC-1031 r4, AC-2 to AC-6,
 * AC-16, AC-21, AC-23): which rows it lists, how printing creates versions and
 * reprints return the archived file, how released and corrected results move
 * the state, and what a restricted user sees.
 */
public class ReportQueueServiceTest extends BaseWebContextSensitiveTest {

    private static final long SAMPLE = 9301L;
    private static final String LAB_NO = "V1RPT0000009301";
    private static final String ADMIN = "9301";
    private static final String USER_WITHOUT_LAB_UNITS = "9302";

    @Autowired
    private ReportQueueService reportQueueService;

    @Autowired
    private AnalysisService analysisService;

    @Autowired
    private IStatusService statusService;

    @Autowired
    private ReportQueueQueryDAO queryDAO;

    @Autowired
    private UserRoleService userRoleService;

    @Autowired
    private MicroCaseDAO microCases;

    @Autowired
    private MicroCaseAnalysisDAO microCaseAnalyses;

    @Autowired
    private MicroCaseAmendmentDAO microCaseAmendments;

    @Autowired
    private MicroReportVersionService microVersions;

    @Autowired
    private MicroPatientReportService microPatientReports;

    @Autowired
    private MicroReportProjectionService microProjections;

    @Autowired
    private SampleOrderOverrideService overrideService;

    @Autowired
    private MicroReportReleaseService microReleases;

    @Autowired
    private UserService userService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private RoleService roleService;

    private String originalBillingLabel;

    @Before
    public void loadOrder() throws Exception {
        executeDataSetWithStateManagement("testdata/patient-report-v1.xml");
        originalBillingLabel = ConfigurationProperties.getInstance()
                .getPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL);
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL, "9309");
        jdbcTemplate.update("DELETE FROM clinlims.report_print_event WHERE report_version_id IN"
                + " (SELECT id FROM clinlims.report_version WHERE sample_id = ?)", SAMPLE);
        jdbcTemplate.update("DELETE FROM clinlims.report_version_item WHERE report_version_id IN"
                + " (SELECT id FROM clinlims.report_version WHERE sample_id = ?)", SAMPLE);
        jdbcTemplate.update("DELETE FROM clinlims.report_version WHERE sample_id = ?", SAMPLE);
        jdbcTemplate.update("DELETE FROM clinlims.report_queue_preference");
        ensureSystemRole(Constants.ROLE_GLOBAL_ADMIN);
        jdbcTemplate.update("INSERT INTO clinlims.system_user_role (system_user_id, role_id)"
                + " SELECT 9301, id FROM clinlims.system_role WHERE name = ?", Constants.ROLE_GLOBAL_ADMIN);
        ensureSiteInformation(ReportQueueServiceImpl.INSTALL_DATE_SITE_INFO, "2026-01-01 00:00:00");
        jdbcTemplate.update("UPDATE clinlims.site_information SET value = '2026-01-01 00:00:00' WHERE name = ?",
                ReportQueueServiceImpl.INSTALL_DATE_SITE_INFO);
    }

    @After
    public void restoreBillingLabel() {
        ConfigurationProperties.getInstance().setPropertyValue(Property.BILLING_REFERENCE_NUMBER_LABEL,
                originalBillingLabel);
    }

    @After
    public void revokeAdminRole() {
        jdbcTemplate.update("DELETE FROM clinlims.system_user_role WHERE system_user_id = 9301");
        RequestContextHolder.resetRequestAttributes();
    }

    /**
     * Tests here are not transactional (the base class turns transactions off), so
     * every print's history row and version is removed again: a leftover
     * document_track row dated today would make the order count as reported for the
     * report tests that share this fixture.
     */
    @After
    public void removePrintHistory() {
        jdbcTemplate.update("DELETE FROM clinlims.document_track WHERE row_id = 9301"
                + " AND table_id = (SELECT id FROM clinlims.reference_tables WHERE name = 'SAMPLE')");
        jdbcTemplate.update("DELETE FROM clinlims.report_print_event WHERE report_version_id IN"
                + " (SELECT id FROM clinlims.report_version WHERE sample_id = 9301)");
        jdbcTemplate.update("DELETE FROM clinlims.report_version_item WHERE report_version_id IN"
                + " (SELECT id FROM clinlims.report_version WHERE sample_id = 9301)");
        jdbcTemplate.update("DELETE FROM clinlims.report_version WHERE sample_id = 9301");
    }

    /**
     * The order's patient link and any no-patient decision a test gave it are put
     * back, so the next test and the report tests sharing the fixture see the order
     * as loaded.
     */
    @After
    public void restorePatientLink() {
        jdbcTemplate.update("DELETE FROM clinlims.sample_order_override WHERE sample_id = ?", SAMPLE);
        jdbcTemplate.update("UPDATE clinlims.sample_human SET patient_id = 9301 WHERE samp_id = ?", SAMPLE);
    }

    /**
     * Order entry links every order it saves, an order taken without a patient
     * included, with the patient left empty; the decision says why.
     */
    private void takeWithoutPatient(OverrideReasonCode code, String reason) {
        jdbcTemplate.update("UPDATE clinlims.sample_human SET patient_id = NULL WHERE samp_id = ?", SAMPLE);
        overrideService.record(SAMPLE, OverrideType.NO_PATIENT, code, reason, Long.valueOf(ADMIN));
    }

    /**
     * An order taken without a patient whose results go to a clinician is listed
     * and printed like any other, named by its no-patient decision (OGC-1239).
     */
    @Test
    public void anOrderTakenWithoutAPatientIsListedWithItsDecisionAndPrints() {
        takeWithoutPatient(OverrideReasonCode.MANUAL, "Unconscious, unidentified");

        ReportQueueRowDTO row = row(list("all"));
        assertNull(row.getPatientName());
        assertEquals("MANUAL", row.getNoPatientReasonCode());
        assertEquals("Unconscious, unidentified", row.getNoPatientReason());

        PrintOutcome print = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(1, print.getVersion());
        assertTrue(print.getPdf().length > 1000);
        assertEquals("PRINTED", row(list("all")).getPrintStatus());
    }

    /**
     * An EQA panel stays on the queue it was on when a placeholder patient stood in
     * for it, now named as an EQA panel.
     */
    @Test
    public void anEqaPanelIsListedAsOne() {
        takeWithoutPatient(OverrideReasonCode.EQA, "EQA");

        ReportQueueRowDTO row = row(list("all"));
        assertNull(row.getPatientName());
        assertEquals("EQA", row.getNoPatientReasonCode());
    }

    @Test
    public void anOrderWithAPatientCarriesNoDecision() {
        ReportQueueRowDTO row = row(list("all"));
        assertEquals("Kila, Mary", row.getPatientName());
        assertNull(row.getNoPatientReasonCode());
    }

    @Test
    public void aReleasedOrderListsAsPartialAndUnprintedBeforeAnyPrint() {
        ReportQueueCriteria unscoped = new ReportQueueCriteria();
        unscoped.setFinalizedStatusId(statusService.getStatusID(AnalysisStatus.Finalized));
        unscoped.setExcludedStatusIds(List.of(statusService.getStatusID(AnalysisStatus.Canceled),
                statusService.getStatusID(AnalysisStatus.SampleRejected)));
        unscoped.setOrganizationRequesterTypeId(TableIdService.getInstance().ORGANIZATION_REQUESTER_TYPE_ID);
        unscoped.setProviderRequesterTypeId(TableIdService.getInstance().PROVIDER_REQUESTER_TYPE_ID);
        assertTrue("the state query sees the order", queryDAO.findRow(SAMPLE, unscoped).isPresent());
        assertTrue("the admin user has global scope", userRoleService.userInRole(ADMIN, Constants.ROLE_GLOBAL_ADMIN));

        ReportQueueRowDTO row = row(list("all"));

        assertEquals("PARTIAL", row.getState());
        assertEquals("rejected sample's analysis is not counted", 2, row.getReleasedCount());
        assertEquals(3, row.getTotalCount());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertNull(row.getVersion());
        assertEquals("Kila, Mary", row.getPatientName());
        assertFalse("6.3 is above normal, not critical", row.isCritical());
        assertTrue(list("all").getToPrint() >= 1);
        assertFalse(analysisService.patientReportHasBeenDone(analysisService.get("9301")));
    }

    @Test
    public void printingCreatesVersionOneArchivedWithItsHashAndTheRowTurnsPrinted() throws Exception {
        PrintOutcome print = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        assertEquals(1, print.getVersion());
        assertFalse(print.isReprint());
        assertTrue(print.getPdf().length > 1000);
        Map<String, Object> version = jdbcTemplate.queryForMap(
                "SELECT version, amended, sha256_hash, length(pdf_content) AS size, released_count, total_count,"
                        + " legacy FROM clinlims.report_version WHERE sample_id = ?",
                SAMPLE);
        assertEquals(1, ((Number) version.get("version")).intValue());
        assertEquals(Boolean.FALSE, version.get("amended"));
        assertEquals(64, ((String) version.get("sha256_hash")).length());
        assertEquals(ReportQueueServiceImpl.sha256Hex(print.getPdf()), version.get("sha256_hash"));
        assertEquals(print.getPdf().length, ((Number) version.get("size")).intValue());
        assertEquals(2, ((Number) version.get("released_count")).intValue());
        assertEquals(3, ((Number) version.get("total_count")).intValue());
        assertEquals(Boolean.FALSE, version.get("legacy"));
        assertEquals(Integer.valueOf(2),
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM clinlims.report_version_item i"
                                + " JOIN clinlims.report_version v ON v.id = i.report_version_id WHERE v.sample_id = ?",
                        Integer.class, SAMPLE));
        assertEquals("6.3", jdbcTemplate.queryForObject(
                "SELECT printed_value FROM clinlims.report_version_item" + " WHERE analysis_id = 9301", String.class));

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("PRINTED", row.getPrintStatus());
        assertEquals(Integer.valueOf(1), row.getVersion());
        assertEquals("PARTIAL", row.getState());
        assertTrue("the home dashboard reads the same definition",
                analysisService.patientReportHasBeenDone(analysisService.get("9301")));
        assertEquals("printed rows leave the To print tile", 0, list("all").getToPrint());
    }

    @Test
    public void printingAgainIsAReprintOfTheArchivedBytesWithoutANewVersion() {
        PrintOutcome first = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        PrintOutcome again = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        assertTrue(again.isReprint());
        assertEquals(1, again.getVersion());
        assertArrayEquals("a reprint returns the archived file byte for byte", first.getPdf(), again.getPdf());
        assertEquals(Integer.valueOf(1), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.report_version WHERE sample_id = ?", Integer.class, SAMPLE));
        assertEquals(Integer.valueOf(1),
                jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.report_print_event e JOIN"
                        + " clinlims.report_version v ON v.id = e.report_version_id WHERE v.sample_id = ? AND e.reprint",
                        Integer.class, SAMPLE));
        ReportQueueRowDetailDTO detail = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow();
        assertEquals(1, detail.getVersions().size());
        assertEquals(1, detail.getVersions().get(0).getReprints().size());
        assertTrue(detail.getVersions().get(0).isArchived());
    }

    @Test
    public void releasingMoreResultsReturnsTheOrderAsFinalUnprintedAndPrintsANonAmendedVersionTwo() {
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        release("9302");

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("FINAL", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals(3, row.getReleasedCount());

        PrintOutcome second = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(2, second.getVersion());
        assertFalse(second.isReprint());
        Map<String, Object> version = jdbcTemplate.queryForMap(
                "SELECT amended, change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                SAMPLE);
        assertEquals("completing a partial report is not an amendment", Boolean.FALSE, version.get("amended"));
        assertTrue(String.valueOf(version.get("change_summary")),
                String.valueOf(version.get("change_summary")).contains("Added: Urea"));
        row = row(list("all"));
        assertEquals("FINAL", row.getState());
        assertEquals("PRINTED", row.getPrintStatus());
        assertEquals(Integer.valueOf(2), row.getVersion());
    }

    @Test
    public void changingAPrintedResultReturnsTheOrderAsAmendedAndItStaysAmended() {
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        jdbcTemplate.update("UPDATE clinlims.result SET value = '7.1', lastupdated = now() WHERE id = 9301");

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("AMENDED", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals(1, list("all").getAmendedToPrint());

        PrintOutcome amended = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(2, amended.getVersion());
        Map<String, Object> version = jdbcTemplate.queryForMap(
                "SELECT amended, change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                SAMPLE);
        assertEquals(Boolean.TRUE, version.get("amended"));
        String summary = String.valueOf(version.get("change_summary"));
        assertTrue(summary, summary.contains("Glucose") && summary.contains("6.3") && summary.contains("7.1"));

        row = row(list("all"));
        assertEquals("amended stays once reached", "AMENDED", row.getState());
        assertEquals("PRINTED", row.getPrintStatus());

        release("9302");
        row = row(list("all"));
        assertEquals("a later release keeps the state Amended", "AMENDED", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals(0, list("all").getAmendedToPrint() - 1);
    }

    /**
     * OGC-1529: a printed result corrected on Results waits for validation before
     * the order is due again. A print in that window reprints the version on file,
     * and the version printed after validation names the old and the new value
     * instead of removing the result and adding it back.
     */
    @Test
    public void aCorrectionAwaitingValidationKeepsTheOrderPrintedUntilItIsValidated() {
        PrintOutcome first = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        correctAwaitingValidation("9301", "7.1");

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("PRINTED", row.getPrintStatus());
        assertTrue(row.isAwaitingValidation());
        assertEquals("not Amended before validation", "PARTIAL", row.getState());
        assertEquals(0, list("all").getAmendedToPrint());
        assertEquals(0, list("all").getToPrint());
        assertTrue("the home dashboard reads the same definition",
                analysisService.patientReportHasBeenDone(analysisService.get("9305")));

        PrintOutcome waiting = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertTrue("a print before validation is a reprint", waiting.isReprint());
        assertEquals(1, waiting.getVersion());
        assertArrayEquals(first.getPdf(), waiting.getPdf());
        assertEquals(Integer.valueOf(1), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.report_version WHERE sample_id = ?", Integer.class, SAMPLE));

        release("9301");
        row = row(list("all"));
        assertEquals("AMENDED", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertFalse(row.isAwaitingValidation());
        assertEquals(1, list("all").getAmendedToPrint());

        PrintOutcome corrected = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(2, corrected.getVersion());
        assertFalse(corrected.isReprint());
        Map<String, Object> version = jdbcTemplate.queryForMap(
                "SELECT amended, change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                SAMPLE);
        assertEquals(Boolean.TRUE, version.get("amended"));
        String summary = String.valueOf(version.get("change_summary"));
        assertTrue(summary, summary.contains("Glucose") && summary.contains("6.3") && summary.contains("7.1"));
        assertFalse(summary, summary.contains("Removed") || summary.contains("Added"));
    }

    /**
     * A result released while a printed one awaits validation waits with it, so the
     * next version carries both changes and never drops the corrected result.
     */
    @Test
    public void aNewReleaseWaitsForACorrectionAwaitingValidation() {
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        correctAwaitingValidation("9301", "7.1");
        release("9302");

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("PRINTED", row.getPrintStatus());
        assertEquals("the corrected result is not released again yet", "PARTIAL", row.getState());
        assertTrue(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().isReprint());

        release("9301");
        assertEquals("UNPRINTED", row(list("all")).getPrintStatus());
        assertEquals(2, reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getVersion());
        String summary = jdbcTemplate.queryForObject(
                "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2", String.class,
                SAMPLE);
        assertTrue(summary, summary.contains("6.3") && summary.contains("7.1") && summary.contains("Added: Urea"));
        assertFalse(summary, summary.contains("Removed"));
    }

    /**
     * A printed result that is cancelled is still removed from the next version,
     * whatever else is pending: only a correction awaiting validation holds.
     */
    @Test
    public void aCancelledPrintedResultIsStillRemoved() {
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id = 9305",
                statusService.getStatusID(AnalysisStatus.Canceled));

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("AMENDED", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals(2, reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getVersion());
        String summary = jdbcTemplate.queryForObject(
                "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2", String.class,
                SAMPLE);
        assertTrue(summary, summary.contains("Removed"));
    }

    @Test
    public void aMicrobiologyFinalReleaseAfterAPrintIsPrintedAsANewVersion() throws Exception {
        release("9302");
        MicroCase culture = openCase();
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals("FINAL", row.getState());
        PrintOutcome second = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(2, second.getVersion());
        assertFalse(second.isReprint());
        assertEquals(Boolean.FALSE,
                jdbcTemplate.queryForObject(
                        "SELECT amended FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                        Boolean.class, SAMPLE));
        String text = PdfText.of(second.getPdf());
        assertTrue(text, text.contains("Escherichia coli"));
        PrintOutcome third = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertTrue(third.isReprint());
        assertEquals(2, third.getVersion());
    }

    @Test
    public void anAmendedMicrobiologyReportAmendsTheOrderAndReachesThePdf() throws Exception {
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        PrintOutcome first = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertFalse(PdfText.of(first.getPdf()).contains("Ceftriaxone"));
        assertFalse(PdfText.of(first.getPdf()).contains("Corrected report."));

        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Ceftriaxone"), ADMIN);

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("AMENDED", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals(1, list("all").getAmendedToPrint());
        PrintOutcome amended = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(2, amended.getVersion());
        assertEquals(Boolean.TRUE,
                jdbcTemplate.queryForObject(
                        "SELECT amended FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                        Boolean.class, SAMPLE));
        String text = PdfText.of(amended.getPdf());
        assertTrue(text, text.contains("Ceftriaxone"));
        assertTrue(text, text.contains("Corrected report."));
        row = row(list("all"));
        assertEquals("AMENDED", row.getState());
        assertEquals("PRINTED", row.getPrintStatus());
    }

    @Test
    public void anAmendedMicrobiologyReportIsTitledAsAnAmendedReport() throws Exception {
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Ceftriaxone"), ADMIN);

        String text = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf());
        assertTrue(text, text.contains(title("amended")));
        assertFalse(text, text.contains(title("final")));
    }

    @Test
    public void anAmendedCultureReportCarriesItsReleaseNumberAndNamesTheReleaseItReplaces() throws Exception {
        MicroCase culture = openCase();
        for (String analysisId : List.of("9302", "9303", "9305")) {
            link(culture, analysisId, MicroCaseRole.DIRECT);
        }
        jdbcTemplate.update("UPDATE clinlims.analysis SET released_date = ? WHERE id = 9301",
                Timestamp.valueOf("2026-12-17 17:48:00"));
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        releasedAt(culture, 1, "2026-12-17 17:48:00");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        issuedAt(1, "2026-12-17 17:52:00");

        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Ceftriaxone"), ADMIN);
        releasedAt(culture, 2, "2026-12-17 17:59:00");
        String second = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf()).replaceAll("\\s+",
                " ");
        issuedAt(2, "2026-12-17 18:01:00");
        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin"), "9302");
        releasedAt(culture, 3, "2026-12-17 18:09:00");
        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Gentamicin"), "9303");
        releasedAt(culture, 4, "2026-12-17 18:15:00");

        var fourthPrint = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        String fourth = PdfText.of(fourthPrint.getPdf()).replaceAll("\\s+", " ");

        assertTrue(second, second.contains(
                "Version 2. Corrected report. Replaces the report issued " + reportTime("2026-12-17 17:48:00") + "."));
        assertTrue(fourth, fourth.contains(
                "Version 4. Corrected report. Replaces the report issued " + reportTime("2026-12-17 18:09:00") + "."));
        assertTrue(fourth, fourth.contains("Tom Bench, " + reportTime("2026-12-17 18:15:00")));
        assertFalse(fourth, fourth.contains(reportTime("2026-12-17 17:48:00")));
        assertEquals(4, fourthPrint.getVersion());
        assertEquals(Integer.valueOf(4), storedVersion());
    }

    @Test
    public void aCultureOnlyOrderPrintedBeforeItsFirstReleaseDoesNotPrintAnEarlierVersionAfterIt() throws Exception {
        MicroCase culture = openCase();
        for (String analysisId : List.of("9302", "9303", "9305")) {
            link(culture, analysisId, MicroCaseRole.DIRECT);
        }
        jdbcTemplate.update("UPDATE clinlims.analysis SET released_date = ? WHERE id = 9301",
                Timestamp.valueOf("2026-12-17 17:48:00"));
        assertEquals(1, reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getVersion());
        issuedAt(1, "2026-12-17 17:52:00");
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        releasedAt(culture, 1, "2026-12-17 17:59:00");

        var printed = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        String text = PdfText.of(printed.getPdf()).replaceAll("\\s+", " ");
        assertTrue(text, text.contains("Version 2 · Issued"));
        assertEquals(2, printed.getVersion());
        assertEquals(Integer.valueOf(2), storedVersion());
    }

    @Test
    public void aBatchPrintOfACultureOnlyOrderNumbersItsPartialReportByTheCultureRelease() throws Exception {
        MicroCase culture = cultureOnlyAwaitingRelease();
        assertFalse(batchPrint(), batchPrint().contains("Version"));

        microVersions.recordPreliminary(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "PRELIMINARY_RELEASED");

        String partial = batchPrint();
        assertTrue(partial, partial.contains("Escherichia coli") && partial.contains("Version 1 · Issued"));
    }

    @Test
    public void aPartialReportOfACultureOrderWithAFinalizedCaseTestIsIssuedAsAVersion() throws Exception {
        MicroCase culture = cultureOnlyAwaitingRelease();
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id = 9301",
                statusService.getStatusID(AnalysisStatus.Finalized));
        microVersions.recordPreliminary(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "PRELIMINARY_RELEASED");

        String partial = batchPrint();
        assertTrue(partial, partial.contains(title("partial")) && partial.contains("Version 1 · Issued"));
        assertEquals(Integer.valueOf(1), storedVersion());
    }

    @Test
    public void theFinalAfterOnePartialReportIsVersionTwo() throws Exception {
        MicroCase culture = cultureOnlyAwaitingRelease();
        microVersions.recordPreliminary(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "PRELIMINARY_RELEASED");
        batchPrint();

        releaseCultureFinal(culture);

        String finalReport = batchPrint();
        assertTrue(finalReport, finalReport.contains("Version 2 · Issued"));
        assertEquals(Integer.valueOf(2), storedVersion());
    }

    @Test
    public void aSecondPartialReportIsVersionTwoAndTheFinalAfterItVersionThree() throws Exception {
        MicroCase culture = cultureOnlyAwaitingRelease();
        microVersions.recordPreliminary(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "PRELIMINARY_RELEASED");
        batchPrint();
        MicroReportProjectionResult second = new MicroReportProjectionResult("ISO-1: Escherichia coli, Ceftriaxone",
                true, List.of());
        second.structuredContent = microReport("Ampicillin", "Ceftriaxone").structuredContent;
        microVersions.recordPreliminary(culture.getId(), second, ADMIN);

        String secondPartial = batchPrint();
        assertTrue(secondPartial, secondPartial.contains("Version 2 · Issued"));

        releaseCultureFinal(culture);
        String finalReport = batchPrint();
        assertTrue(finalReport, finalReport.contains("Version 3 · Issued"));
        assertEquals(Integer.valueOf(3), storedVersion());
    }

    @Test
    public void aBatchPrintOfAMixedOrderWithAPartialCultureShowsNoVersion() throws Exception {
        signIn();
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9301, 9305)",
                statusService.getStatusID(AnalysisStatus.TechnicalAcceptance));
        MicroCase culture = openCase();
        microVersions.recordPreliminary(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "PRELIMINARY_RELEASED");

        String partial = batchPrint();
        assertTrue(partial, partial.contains("Escherichia coli") && partial.contains("Urea (Urine)"));
        assertFalse(partial, partial.contains("Version"));
    }

    private void releaseCultureFinal(MicroCase culture) {
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id = 9301",
                statusService.getStatusID(AnalysisStatus.Finalized));
    }

    private MicroCase cultureOnlyAwaitingRelease() {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9301, 9305)",
                statusService.getStatusID(AnalysisStatus.TechnicalAcceptance));
        MicroCase culture = openCase();
        for (String analysisId : List.of("9302", "9303", "9305")) {
            link(culture, analysisId, MicroCaseRole.DIRECT);
        }
        return culture;
    }

    private String batchPrint() throws Exception {
        return PdfText.of(reportQueueService.printPatientReports(List.of(String.valueOf(SAMPLE)), ADMIN))
                .replaceAll("\\s+", " ");
    }

    /**
     * The report title as the current locale's catalogue words it, which is how the
     * report prints it. Regional English can word it differently: en_US reads
     * "preliminary report" for a partial one.
     */
    private static String title(String kind) {
        return UiMessages.current().get("report.patient.title." + kind);
    }

    private Integer storedVersion() {
        return jdbcTemplate.queryForObject("SELECT max(version) FROM clinlims.report_version WHERE sample_id = ?",
                Integer.class, Long.valueOf(SAMPLE));
    }

    @Test
    public void aPreliminaryReleaseLeavesTheResultsValidatorAsWhoValidatedAndReleasedThem() throws Exception {
        MicroCase culture = openCase();
        history("9301", "9301", "2026-10-01 10:15:00.400");
        ensureSystemRole(Constants.ROLE_RESULTS);
        userService.saveUserLabUnitRoles(systemUserService.get("9303"),
                Map.of("9301", Set.of(roleService.getRoleByName(Constants.ROLE_RESULTS).getId())), ADMIN);
        try {
            microReleases.releasePreliminary(culture.getId(), "9303");

            String text = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf()).replaceAll("\\s+",
                    " ");

            assertTrue(text, text.contains("Sarah Chen, " + reportTime("2026-10-01 10:15:00")));
            assertFalse(text, text.contains("Tom Bench"));
        } finally {
            removeLabUnits("9303");
        }
    }

    private void removeLabUnits(String user) {
        Integer userId = Integer.valueOf(user);
        List<Long> maps = jdbcTemplate.queryForList(
                "SELECT lab_unit_role_map_id FROM clinlims.lab_unit_roles WHERE system_user_id = ?", Long.class,
                userId);
        jdbcTemplate.update("DELETE FROM clinlims.lab_unit_roles WHERE system_user_id = ?", userId);
        for (Long map : maps) {
            jdbcTemplate.update("DELETE FROM clinlims.lab_roles WHERE lab_unit_role_map_id = ?", map);
            jdbcTemplate.update("DELETE FROM clinlims.lab_unit_role_map WHERE lab_unit_role_map_id = ?", map);
        }
        jdbcTemplate.update("DELETE FROM clinlims.user_lab_unit_roles WHERE system_user_id = ?", userId);
    }

    @Test
    public void anOrderMixingACultureWithAnotherTestKeepsNumberingByPrintedCopies() throws Exception {
        signIn();
        release("9302");
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        releasedAt(culture, 1, "2026-12-17 17:48:00");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        issuedAt(1, "2026-12-17 17:52:00");

        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Ceftriaxone"), ADMIN);
        releasedAt(culture, 2, "2026-12-17 17:59:00");
        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Gentamicin"), ADMIN);
        releasedAt(culture, 3, "2026-12-17 18:09:00");

        String second = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf()).replaceAll("\\s+",
                " ");

        assertTrue(second, second.contains("Urea (Urine)"));
        assertTrue(second, second.contains(
                "Version 2. Corrected report. Replaces the report issued " + reportTime("2026-12-17 17:52:00") + "."));
        assertFalse(second, second.contains("Version 3."));
        assertFalse(second, second.contains(reportTime("2026-12-17 17:59:00")));
    }

    // Regular tests reach the PDF only through the signed-in user's lab units.
    private void signIn() {
        SecurityContextImpl context = new SecurityContextImpl(new UsernamePasswordAuthenticationToken(
                User.withUsername("v1-" + ADMIN).password("N/A").roles("ADMIN").build(), "N/A"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.getSession(true).setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                context);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private void releasedAt(MicroCase microCase, int version, String at) {
        jdbcTemplate.update(
                "UPDATE clinlims.micro_report_version SET released_at = ? WHERE case_id = ? AND version_number = ?",
                Timestamp.valueOf(at), microCase.getId(), version);
    }

    private void issuedAt(int version, String at) {
        jdbcTemplate.update("UPDATE clinlims.report_version SET issued_at = ? WHERE sample_id = ? AND version = ?",
                Timestamp.valueOf(at), SAMPLE, version);
    }

    private static String reportTime(String at) {
        return org.openelisglobal.reports.action.implementation.PatientCILNSPClinical_vreduit
                .reportTime(Timestamp.valueOf(at));
    }

    @Test
    public void anAmendedMicrobiologyReportPrintedOutsideTheQueueIsMarkedAmended() throws Exception {
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        assertFalse(printedOutsideTheQueue().contains("Corrected report."));

        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin", "Ceftriaxone"), ADMIN);

        String text = printedOutsideTheQueue();
        assertTrue(text, text.contains("Corrected report."));
        assertTrue(text, text.contains(title("amended")));
    }

    @Test
    public void anAmendedMicrobiologyReportWithNoListedChangeSaysTheReportWasAmended() {
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        microVersions.recordAmendedFinal(amendment(culture), microReport("Ampicillin"), ADMIN);
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        assertEquals("Microbiology report amended",
                jdbcTemplate.queryForObject(
                        "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                        String.class, SAMPLE));
    }

    private String printedOutsideTheQueue() throws Exception {
        var report = new org.openelisglobal.reports.action.implementation.PatientCILNSPClinical_vreduit();
        report.setSystemUserId(ADMIN);
        report.setRequestedReport(
                org.openelisglobal.reports.action.implementation.PatientCILNSPClinical_vreduit.REPORT_NAME);
        var form = new org.openelisglobal.reports.form.ReportForm();
        form.setAnalysisIds(analysisService.getAnalysesBySampleId(String.valueOf(SAMPLE)).stream()
                .map(org.openelisglobal.analysis.valueholder.Analysis::getId).toList());
        report.initializeReport(form);
        return PdfText.of(report.runReport());
    }

    @Test
    public void anAmendedMicrobiologyReportListsWhatChangedInTheSummary() {
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(),
                microReport(isolate("ISO-1", "Escherichia coli", "SUSCEPTIBLE", "Ampicillin", "Gentamicin"),
                        isolate("ISO-2", "Proteus mirabilis", "SUSCEPTIBLE", "Ampicillin")),
                ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        microVersions.recordAmendedFinal(amendment(culture),
                microReport(isolate("ISO-1", "Escherichia coli", "RESISTANT", "Ampicillin", "Ceftriaxone"),
                        isolate("ISO-3", "Klebsiella pneumoniae", "RESISTANT", "Ampicillin")),
                ADMIN);
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        assertEquals(
                "ISO-1 Escherichia coli, Ampicillin Susceptible → Resistant; Removed: ISO-1 Escherichia coli,"
                        + " Gentamicin, ISO-2 Proteus mirabilis; Added: ISO-1 Escherichia coli, Ceftriaxone,"
                        + " ISO-3 Klebsiella pneumoniae",
                jdbcTemplate.queryForObject(
                        "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                        String.class, SAMPLE));
    }

    @Test
    public void aReidentifiedIsolateIsListedAsTheOldOrganismRemovedAndTheNewOneAdded() {
        MicroCase culture = openCase();
        microVersions.recordInitialFinal(culture.getId(), microReport(
                isolateWithId("isolate", "ISO-1", "Klebsiella pneumoniae", "SUSCEPTIBLE", "Ampicillin", "Gentamicin")),
                ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        microVersions.recordAmendedFinal(amendment(culture),
                microReport(isolateWithId("isolate", "ISO-1", "Escherichia coli", "RESISTANT", "Ampicillin")), ADMIN);
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        String summary = jdbcTemplate.queryForObject(
                "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2", String.class,
                SAMPLE);
        assertEquals("Removed: ISO-1 Klebsiella pneumoniae; Added: ISO-1 Escherichia coli", summary);
    }

    @Test
    public void anOrderStaysPartialUntilItsMicrobiologyCaseIsFinallyReleased() throws Exception {
        release("9302");
        MicroCase culture = openCase();

        assertEquals("PARTIAL", row(list("all")).getState());
        String text = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf());
        assertTrue(text, text.contains(title("partial")));

        microVersions.recordPreliminary(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "PRELIMINARY_RELEASED");
        assertEquals("PARTIAL", row(list("all")).getState());
        text = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf());
        assertTrue(text, text.contains("Escherichia coli") && text.contains(title("partial")));

        microVersions.recordInitialFinal(culture.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        assertEquals("FINAL", row(list("all")).getState());
        text = PdfText.of(reportQueueService.print(SAMPLE, ADMIN).orElseThrow().getPdf());
        assertTrue(text, text.contains(title("final")));
    }

    @Test
    public void aCultureOrderIsListedAsFinalOnceItsCaseIsFinallyReleased() throws Exception {
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9301, 9305)",
                statusService.getStatusID(AnalysisStatus.Canceled));
        MicroCase culture = emptyCase();
        orderCulture(culture);
        assertNull(find(list("all")));

        releaseFinal(culture);

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("FINAL", row.getState());
        assertEquals("UNPRINTED", row.getPrintStatus());
        PrintOutcome first = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(1, first.getVersion());
        assertFalse(first.isReprint());
        assertEquals(Boolean.FALSE,
                jdbcTemplate.queryForObject(
                        "SELECT amended FROM clinlims.report_version WHERE sample_id = ? AND version = 1",
                        Boolean.class, SAMPLE));
        String text = PdfText.of(first.getPdf());
        assertTrue(text, text.contains("Escherichia coli") && text.contains(title("final")));
        PrintOutcome second = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertTrue(second.isReprint());
        assertEquals(1, second.getVersion());
    }

    @Test
    public void aCultureOrderFinallyReleasedAfterAPartialPrintIsPrintedAsANewFinalVersion() {
        MicroCase culture = openCase();
        orderCulture(culture);
        assertEquals("PARTIAL", row(list("all")).getState());
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        releaseFinal(culture);

        ReportQueueRowDTO row = row(list("all"));
        assertEquals("UNPRINTED", row.getPrintStatus());
        assertEquals("FINAL", row.getState());
        PrintOutcome second = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertEquals(2, second.getVersion());
        assertFalse(second.isReprint());
    }

    @After
    public void removeMicrobiology() {
        String cases = "(SELECT id FROM clinlims.micro_case WHERE sample_id = 9301)";
        jdbcTemplate.update("DELETE FROM clinlims.micro_report_version_source WHERE report_version_id IN"
                + " (SELECT id FROM clinlims.micro_report_version WHERE case_id IN " + cases + ")");
        jdbcTemplate.update("DELETE FROM clinlims.micro_report_version WHERE case_id IN " + cases);
        jdbcTemplate.update("DELETE FROM clinlims.micro_case_amendment WHERE case_id IN " + cases);
        jdbcTemplate.update("DELETE FROM clinlims.micro_case_analysis WHERE case_id IN " + cases);
        jdbcTemplate.update("DELETE FROM clinlims.micro_case WHERE sample_id = 9301");
    }

    @Test
    public void theTimeWindowHidesOnlyPrintedRows() {
        assertNotNull("an unprinted row released on 2026-10-01 shows under Last 24 hours", find(list("24h")));

        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertNull("a printed row that old leaves Last 24 hours", find(list("24h")));
        assertNotNull("and still shows under All time", find(list("all")));
    }

    @Test
    public void aLegacyPrintCountsAsPrintedUntilSomethingIsReleasedOrCorrected() {
        insertLegacyVersion("2026-10-02 09:00:00");
        ReportQueueRowDTO row = row(list("all"));
        assertEquals("PRINTED", row.getPrintStatus());
        assertEquals(Integer.valueOf(1), row.getVersion());
        assertEquals("PARTIAL", row.getState());
        ReportQueueRowDetailDTO detail = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow();
        assertTrue(detail.getVersions().get(0).isLegacy());
        assertFalse(detail.getVersions().get(0).isArchived());

        jdbcTemplate.update("UPDATE clinlims.analysis SET corrected = true WHERE id = 9301");
        assertEquals("a correction after a legacy print is an amendment", "AMENDED", row(list("all")).getState());

        jdbcTemplate.update("UPDATE clinlims.analysis SET corrected = false WHERE id = 9301");
        correctAwaitingValidation("9305", "81");
        row = row(list("all"));
        assertEquals("a correction awaiting validation is not an amendment yet", "PARTIAL", row.getState());
        assertEquals("PRINTED", row.getPrintStatus());
        release("9305");
        jdbcTemplate.update("UPDATE clinlims.analysis SET corrected = false WHERE id = 9305");
        jdbcTemplate.update(
                "UPDATE clinlims.report_version SET issued_at = '2026-09-30 09:00:00+00' WHERE sample_id = ?", SAMPLE);
        row = row(list("all"));
        assertEquals("released after the legacy print", "UNPRINTED", row.getPrintStatus());
        assertEquals("PARTIAL", row.getState());
    }

    @Test
    public void aLabNumberLookupShowsAnOrderWithNothingReleasedWithoutAPrintButton() {
        String technicalAcceptance = statusService.getStatusID(AnalysisStatus.TechnicalAcceptance);
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9301, 9305)",
                technicalAcceptance);

        ReportQueueRequest request = new ReportQueueRequest();
        request.setLabNo(LAB_NO);
        ReportQueuePageDTO page = reportQueueService.list(request, ADMIN);
        assertEquals(1, page.getRows().size());
        assertTrue(page.getRows().get(0).isNothingReleased());
        assertEquals(LAB_NO, page.getRows().get(0).getLabNumber());

        try {
            reportQueueService.print(SAMPLE, ADMIN);
            throw new AssertionError("an order with nothing released must not print");
        } catch (ReportQueueService.NothingReleasedException expected) {
            assertEquals(LAB_NO, expected.getMessage());
        }
    }

    /**
     * Every released result goes back for correction after version 1 was printed:
     * the order leaves the queue, but its lookup row says a correction awaits
     * validation, keeps the version that is on file, and a print reprints it
     * (OGC-1529) instead of claiming nothing was ever released.
     */
    @Test
    public void aPrintedOrderWhoseResultsGoBackKeepsItsVersionInTheLookupAndTheDetail() {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, first_name, last_name, lastupdated)"
                + " VALUES (99301, 'Ruth', 'Nambi', now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_requester (id, sample_id, requester_id, requester_type_id,"
                + " lastupdated) VALUES (99301, 9301, 99301, (SELECT id FROM clinlims.requester_type"
                + " WHERE requester_type = 'provider'), now())");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        String technicalAcceptance = statusService.getStatusID(AnalysisStatus.TechnicalAcceptance);
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9301, 9305)",
                technicalAcceptance);

        ReportQueueRequest request = new ReportQueueRequest();
        request.setLabNo(LAB_NO);
        ReportQueueRowDTO row = reportQueueService.list(request, ADMIN).getRows().get(0);
        assertFalse(row.isNothingReleased());
        assertTrue(row.isAwaitingValidation());
        assertEquals("PARTIAL", row.getState());
        assertEquals(0, row.getReleasedCount());
        assertEquals(3, row.getTotalCount());
        assertEquals(Integer.valueOf(1), row.getVersion());
        assertEquals("PRINTED", row.getPrintStatus());
        assertEquals("Nambi, Ruth", row.getRequester());
        PrintOutcome reprint = reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        assertTrue(reprint.isReprint());
        assertEquals(1, reprint.getVersion());

        ReportQueueRowDetailDTO detail = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow();
        assertEquals(1, detail.getVersions().size());
        assertEquals(1, detail.getVersions().get(0).getVersion());
        assertEquals("Nambi, Ruth", detail.getRequester());
    }

    /**
     * OGC-1544: a correction that does not change the value as reported (6.3 to 6.4
     * at no decimal places, both reported as 6) still amends the report, and the
     * change line names the values entered, not "6 → 6".
     */
    @Test
    public void aCorrectionWithinTheReportedPrecisionAmendsAndNamesTheEnteredValues() {
        jdbcTemplate.update("UPDATE clinlims.result SET reporting_decimal_places = 0 WHERE id = 9301");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        jdbcTemplate.update("UPDATE clinlims.result SET value = '6.4', lastupdated = now() WHERE id = 9301");

        assertEquals("AMENDED", row(list("all")).getState());
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        String summary = jdbcTemplate.queryForObject(
                "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2", String.class,
                SAMPLE);
        assertTrue(summary, summary.contains("6.3") && summary.contains("6.4"));
    }

    /**
     * OGC-1544: the queue shows a result as reported, rounded to its test's places,
     * while flags use the clinical value: 5.84 reports as 5.8 but remains above
     * 5.8.
     */
    @Test
    public void aFormattedResultKeepsItsClinicalFlag() {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '5.84', reporting_decimal_places = 1 WHERE id = 9301");

        ReportQueueRowDetailDTO.TestRowDTO test = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow().getTests()
                .stream().filter(t -> "9301".equals(String.valueOf(t.getAnalysisId()))).findFirst().orElseThrow();

        assertTrue(test.getResult(), test.getResult().startsWith("5.8"));
        assertFalse(test.getResult(), test.getResult().startsWith("5.84"));
        assertEquals("E", test.getFlag());
        assertTrue(test.getClinicalValue(), test.getClinicalValue().startsWith("5.84"));
    }

    @Test
    public void reportPreviewFlagsAStrictBoundAtTheNormalLimit() {
        correctAwaitingValidation("9301", ">5.8");
        release("9301");
        ReportQueueRowDetailDTO.TestRowDTO test = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow().getTests()
                .stream().filter(t -> "9301".equals(String.valueOf(t.getAnalysisId()))).findFirst().orElseThrow();
        assertEquals(">5.8", test.getResult());
        assertEquals("E", test.getFlag());
    }

    @Test
    public void reportPreviewRetainsAQualifiedBound() {
        jdbcTemplate.update("UPDATE clinlims.result SET value = '<5.84', reporting_decimal_places = 0 WHERE id = 9301");
        ReportQueueRowDetailDTO.TestRowDTO test = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow().getTests()
                .stream().filter(t -> "9301".equals(String.valueOf(t.getAnalysisId()))).findFirst().orElseThrow();
        assertTrue(test.getResult(), test.getResult().startsWith("<5.84"));
        assertEquals("", test.getFlag());
    }

    /**
     * A batch print (the Patient Status Report range) gives an order with nothing
     * released its preliminary page instead of dropping it, and archives nothing.
     */
    @Test
    public void aBatchPrintsThePreliminaryReportForAnOrderWithNothingReleased() {
        String technicalAcceptance = statusService.getStatusID(AnalysisStatus.TechnicalAcceptance);
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id IN (9301, 9305)",
                technicalAcceptance);

        byte[] pdf = reportQueueService.printPatientReports(List.of(String.valueOf(SAMPLE)), ADMIN);

        assertEquals("%PDF-", new String(pdf, 0, 5));
        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.report_version WHERE sample_id = ?", Integer.class, SAMPLE));
    }

    /**
     * Two clerks print the same changed order at the same moment: one issues the
     * new version and the other reprints it, nobody gets an error.
     */
    @Test
    public void twoPrintsAtOnceIssueOneVersionAndOneReprint() throws Exception {
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        jdbcTemplate.update("UPDATE clinlims.result SET value = '7.1', lastupdated = now() WHERE id = 9301");

        ExecutorService clerks = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<PrintOutcome>> prints = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            prints.add(clerks.submit(() -> {
                ready.countDown();
                go.await();
                return reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
            }));
        }
        ready.await();
        go.countDown();
        List<PrintOutcome> outcomes = new ArrayList<>();
        for (Future<PrintOutcome> print : prints) {
            outcomes.add(print.get(60, TimeUnit.SECONDS));
        }
        clerks.shutdown();

        assertEquals(2, outcomes.stream().filter(outcome -> outcome.getVersion() == 2).count());
        assertEquals(1, outcomes.stream().filter(PrintOutcome::isReprint).count());
        assertEquals(Integer.valueOf(2), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.report_version WHERE sample_id = ?", Integer.class, SAMPLE));
        assertEquals(Integer.valueOf(2),
                jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM clinlims.report_print_event e JOIN clinlims.report_version v"
                                + " ON v.id = e.report_version_id WHERE v.sample_id = ? AND v.version = 2",
                        Integer.class, SAMPLE));
    }

    @Test
    public void aUserWithoutLabUnitsSeesNoRowsAndNoCounts() {
        ReportQueuePageDTO page = list("all", USER_WITHOUT_LAB_UNITS);
        assertEquals(0, page.getRows().size());
        assertEquals(0, page.getTotal());
        assertEquals(0, page.getToPrint());
    }

    /**
     * BR-9: the scope that hides a row also closes its detail, its print and its
     * archived file, whose ids are sequential and easy to guess.
     */
    @Test
    public void aUserWithoutLabUnitsCannotOpenPrintOrDownloadAnOrder() {
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();
        long versionId = jdbcTemplate.queryForObject("SELECT id FROM clinlims.report_version WHERE sample_id = ?",
                Long.class, SAMPLE);
        assertTrue(reportQueueService.version(versionId, ADMIN).isPresent());
        assertTrue(reportQueueService.detail(SAMPLE, ADMIN).isPresent());

        assertTrue(reportQueueService.detail(SAMPLE, USER_WITHOUT_LAB_UNITS).isEmpty());
        assertTrue(reportQueueService.print(SAMPLE, USER_WITHOUT_LAB_UNITS).isEmpty());
        assertTrue(reportQueueService.version(versionId, USER_WITHOUT_LAB_UNITS).isEmpty());
        ReportQueueRequest lookup = new ReportQueueRequest();
        lookup.setLabNo(LAB_NO);
        assertEquals("a lab number lookup does not reach outside the user's units either", 0,
                reportQueueService.list(lookup, USER_WITHOUT_LAB_UNITS).getRows().size());
        assertEquals("the refused print issued nothing", Integer.valueOf(1), jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.report_version WHERE sample_id = ?", Integer.class, SAMPLE));
    }

    @Test
    public void anOrderIsInScopeOnlyThroughOneOfItsSections() {
        ReportQueueCriteria criteria = new ReportQueueCriteria();
        criteria.setSectionIds(null);
        assertTrue("no scope means the whole lab", queryDAO.isInScope(SAMPLE, criteria));
        criteria.setSectionIds(List.of("9301"));
        assertTrue("the order's own section", queryDAO.isInScope(SAMPLE, criteria));
        criteria.setSectionIds(List.of("9302"));
        assertFalse("another section", queryDAO.isInScope(SAMPLE, criteria));
        criteria.setSectionIds(List.of());
        assertFalse("no sections at all", queryDAO.isInScope(SAMPLE, criteria));
    }

    /**
     * The Critical tag comes from the same BB / EE rule as the report, now from one
     * query per page instead of a report snapshot per row (NFR-1).
     */
    @Test
    public void aReleasedResultBeyondItsCriticalBoundMarksTheRowCritical() {
        assertFalse("6.3 is only above normal", row(list("all")).isCritical());
        jdbcTemplate.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order,"
                + " allow_multiple_readings, is_active, lastupdated, is_primary, show_on_report)"
                + " VALUES ('cba2e26b-537a-417d-ab03-b375e4246daf', 9301, 'GLU', 'Glucose', 1, false, 'Y', now(),"
                + " true, true)");
        jdbcTemplate.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, component_id, lastupdated)"
                + " VALUES (99301, 9301, 'N', 'cba2e26b-537a-417d-ab03-b375e4246daf', now())");
        jdbcTemplate.update("UPDATE clinlims.result SET test_result_id = 99301 WHERE id = 9301");
        assertFalse("a result answering a component (UUID id) is read like any other", row(list("all")).isCritical());
        jdbcTemplate.update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id, min_age, max_age,"
                + " low_normal, high_normal, low_valid, high_valid, low_reporting_range, high_reporting_range,"
                + " low_critical, high_critical, always_validate, lastupdated) VALUES (99301, 9301, 4, 0, 'Infinity',"
                + " 3.5, 5.5, '-Infinity', 'Infinity', '-Infinity', 'Infinity', 2.0, 6.0, false, NOW())");

        for (Integer places : new Integer[] { null, 0, 1, 2 }) {
            jdbcTemplate.update(
                    "UPDATE clinlims.result SET value = '6.004', reporting_decimal_places = ? WHERE id = 9301", places);
            assertTrue("6.004 stays critical at " + places + " decimal places", row(list("all")).isCritical());
        }
    }

    @After
    public void removeCriticalLimit() {
        jdbcTemplate.update("DELETE FROM clinlims.result_limits WHERE id = 99301");
        jdbcTemplate.update("UPDATE clinlims.result SET test_result_id = NULL WHERE test_result_id = 99301");
        jdbcTemplate.update("DELETE FROM clinlims.test_result WHERE id = 99301");
        jdbcTemplate
                .update("DELETE FROM clinlims.test_result_component WHERE id = 'cba2e26b-537a-417d-ab03-b375e4246daf'");
    }

    /**
     * The order's provider requester is stored as the person's id, and the user who
     * released a result is only recorded in the analysis's audit history: the queue
     * reads both the way the patient report does.
     */
    @Test
    public void theRequesterIsThePersonOnTheOrderAndTheValidatorComesFromTheReleaseHistory() {
        jdbcTemplate.update("INSERT INTO clinlims.person (id, first_name, last_name, lastupdated)"
                + " VALUES (99301, 'Ruth', 'Nambi', now())");
        jdbcTemplate.update("INSERT INTO clinlims.sample_requester (id, sample_id, requester_id, requester_type_id,"
                + " lastupdated) VALUES (99301, 9301, 99301, (SELECT id FROM clinlims.requester_type"
                + " WHERE requester_type = 'provider'), now())");
        history("9301", "9303", "2026-10-01 10:00:00");
        history("9301", "9301", "2026-10-01 10:15:00.400");
        history("9301", "9303", "2026-10-01 13:00:00");

        ReportQueueRowDTO row = row(list("all"));
        ReportQueueRowDetailDTO detail = reportQueueService.detail(SAMPLE, ADMIN).orElseThrow();

        assertEquals("Nambi, Ruth", row.getRequester());
        assertEquals("Nambi, Ruth", detail.getRequester());
        assertEquals("Sarah Chen", detail.getTests().stream().filter(test -> test.getAnalysisId() == 9301L).findFirst()
                .orElseThrow().getValidatedBy());
    }

    @After
    public void removeRequesterAndHistory() {
        jdbcTemplate.update("DELETE FROM clinlims.history WHERE reference_id IN (9301, 9302) AND reference_table = ?",
                Integer.valueOf(AnalysisServiceImpl.getTableReferenceId()));
        jdbcTemplate.update("DELETE FROM clinlims.sample_requester WHERE id = 99301");
        jdbcTemplate.update("DELETE FROM clinlims.person WHERE id = 99301");
    }

    private void history(String analysisId, String userId, String at) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.history (id, sys_user_id, reference_id, reference_table, timestamp, activity)"
                        + " VALUES (nextval('clinlims.history_seq'), ?, ?, ?, ?, 'U')",
                Integer.valueOf(userId), Integer.valueOf(analysisId),
                Integer.valueOf(AnalysisServiceImpl.getTableReferenceId()), Timestamp.valueOf(at));
    }

    @Test
    public void preferencesPersistTheWindowAndPageSizePerUser() {
        ReportQueuePreferenceDTO saved = reportQueueService.savePreferences(ADMIN,
                new ReportQueuePreferenceDTO("30d", 50));
        assertEquals("30d", saved.getTimeWindow());
        assertEquals(Integer.valueOf(50), saved.getPageSize());
        assertEquals("30d", reportQueueService.preferences(ADMIN).getTimeWindow());

        ReportQueuePageDTO page = reportQueueService.list(new ReportQueueRequest(), ADMIN);
        assertEquals("30d", page.getTimeWindow());
        assertEquals(50, page.getPageSize());

        ReportQueuePreferenceDTO refused = reportQueueService.savePreferences(ADMIN,
                new ReportQueuePreferenceDTO("yesterday", 7));
        assertEquals("unknown values keep the saved ones", "30d", refused.getTimeWindow());
        assertEquals(Integer.valueOf(50), refused.getPageSize());
    }

    private ReportQueuePageDTO list(String window) {
        return list(window, ADMIN);
    }

    private ReportQueuePageDTO list(String window, String user) {
        ReportQueueRequest request = new ReportQueueRequest();
        request.setWindow(window);
        request.setPageSize(100);
        return reportQueueService.list(request, user);
    }

    private static ReportQueueRowDTO find(ReportQueuePageDTO page) {
        for (ReportQueueRowDTO row : page.getRows()) {
            if (LAB_NO.equals(row.getLabNumber())) {
                return row;
            }
        }
        return null;
    }

    private static ReportQueueRowDTO row(ReportQueuePageDTO page) {
        ReportQueueRowDTO row = find(page);
        assertNotNull("the order must be listed: " + page.getRows().size() + " rows", row);
        return row;
    }

    private void release(String analysisId) {
        jdbcTemplate.update(
                "UPDATE clinlims.analysis SET status_id = CAST(? AS numeric), released_date = now(),"
                        + " lastupdated = now() WHERE id = CAST(? AS numeric)",
                statusService.getStatusID(AnalysisStatus.Finalized), analysisId);
    }

    /**
     * What a correction saved on Results leaves behind: the new value, the analysis
     * back at technical acceptance, and the corrected flag.
     */
    private void correctAwaitingValidation(String analysisId, String value) {
        jdbcTemplate.update(
                "UPDATE clinlims.result SET value = ?, lastupdated = now() WHERE analysis_id = CAST(? AS" + " numeric)",
                value, analysisId);
        jdbcTemplate.update(
                "UPDATE clinlims.analysis SET status_id = CAST(? AS numeric), corrected = true, lastupdated = now()"
                        + " WHERE id = CAST(? AS numeric)",
                statusService.getStatusID(AnalysisStatus.TechnicalAcceptance), analysisId);
    }

    private MicroCase openCase() {
        MicroCase microCase = emptyCase();
        link(microCase, "9301", MicroCaseRole.DIRECT);
        return microCase;
    }

    private MicroCase emptyCase() {
        MicroCase microCase = new MicroCase();
        microCase.setSampleId(String.valueOf(SAMPLE));
        microCase.setSampleItemId("9301");
        microCase.setLabUnitId("9301");
        microCase.setCreatedBy(ADMIN);
        microCases.insert(microCase);
        return microCase;
    }

    private void link(MicroCase microCase, String analysisId, MicroCaseRole role) {
        MicroCaseAnalysis link = new MicroCaseAnalysis();
        link.setCaseId(microCase.getId());
        link.setAnalysisId(analysisId);
        link.setCaseRole(role);
        link.setPlacement("INITIAL");
        microCaseAnalyses.insert(link);
    }

    private void orderCulture(MicroCase microCase) {
        jdbcTemplate.update("DELETE FROM clinlims.result WHERE analysis_id = 9302");
        jdbcTemplate.update("UPDATE clinlims.analysis SET status_id = CAST(? AS numeric) WHERE id = 9302",
                statusService.getStatusID(AnalysisStatus.NotStarted));
        link(microCase, "9302", MicroCaseRole.CULTURE);
    }

    private void releaseFinal(MicroCase microCase) {
        microProjections.releaseFinal(microCase.getId(), ADMIN);
        microVersions.recordInitialFinal(microCase.getId(), microReport("Ampicillin"), ADMIN);
        setReleaseState(microCase, "FINAL_RELEASED");
    }

    @Test
    public void aDrugDroppedFromOneOfTwoIsolatesOfTheSameOrganismNamesThatIsolate() {
        MicroCase culture = openCase();
        microVersions
                .recordInitialFinal(culture.getId(),
                        microReport(isolate("ISO-1", "Escherichia coli", "SUSCEPTIBLE", "Ampicillin", "Nitrofurantoin"),
                                isolate("ISO-2", "Escherichia coli", "SUSCEPTIBLE", "Ampicillin", "Nitrofurantoin")),
                        ADMIN);
        setReleaseState(culture, "FINAL_RELEASED");
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        microVersions.recordAmendedFinal(amendment(culture),
                microReport(isolate("ISO-1", "Escherichia coli", "SUSCEPTIBLE", "Ampicillin", "Nitrofurantoin"),
                        isolate("ISO-2", "Escherichia coli", "SUSCEPTIBLE", "Ampicillin")),
                ADMIN);
        reportQueueService.print(SAMPLE, ADMIN).orElseThrow();

        assertEquals("Removed: ISO-2 Escherichia coli, Nitrofurantoin",
                jdbcTemplate.queryForObject(
                        "SELECT change_summary FROM clinlims.report_version WHERE sample_id = ? AND version = 2",
                        String.class, SAMPLE));
    }

    private MicroReportProjectionResult microReport(String... agents) {
        return microReport(isolate("ISO-1", "Escherichia coli", "RESISTANT", agents));
    }

    private MicroPatientReportForm.Isolate isolate(String label, String organism, String interpretation,
            String... agents) {
        return isolateWithId(label, label, organism, interpretation, agents);
    }

    private MicroPatientReportForm.Isolate isolateWithId(String id, String label, String organism,
            String interpretation, String... agents) {
        List<MicroPatientReportForm.Susceptibility> rows = new ArrayList<>();
        for (String agent : agents) {
            rows.add(new MicroPatientReportForm.Susceptibility(agent, agent, agent, "run", "1", "mg/L", interpretation,
                    "EUCAST", "2026", "EXACT"));
        }
        return new MicroPatientReportForm.Isolate(id, label, organism, rows, rows.size());
    }

    private MicroReportProjectionResult microReport(MicroPatientReportForm.Isolate... isolates) {
        MicroPatientReportForm report = new MicroPatientReportForm();
        report.labUnitId = "9301";
        report.labUnitName = "Chemistry";
        report.classification = "NOT_APPLICABLE";
        report.isolates.addAll(List.of(isolates));
        MicroReportProjectionResult projection = new MicroReportProjectionResult("ISO-1: Escherichia coli", true,
                List.of());
        projection.structuredContent = microPatientReports.encode(report);
        return projection;
    }

    private void setReleaseState(MicroCase microCase, String state) {
        jdbcTemplate.update("UPDATE clinlims.micro_case SET final_release_state = ? WHERE id = ?", state,
                microCase.getId());
    }

    private MicroCaseAmendment amendment(MicroCase microCase) {
        MicroCaseAmendment amendment = new MicroCaseAmendment();
        amendment.setCaseId(microCase.getId());
        amendment.setSequenceNumber(
                jdbcTemplate.queryForObject("SELECT count(*) + 1 FROM clinlims.micro_case_amendment WHERE case_id = ?",
                        Integer.class, microCase.getId()));
        amendment.setStatus("RELEASED");
        amendment.setReason("Ceftriaxone added");
        amendment.setOpenedAt(new Timestamp(System.currentTimeMillis()));
        amendment.setOpenedBy(ADMIN);
        microCaseAmendments.insert(amendment);
        return amendment;
    }

    private void insertLegacyVersion(String issuedAt) {
        jdbcTemplate.update(
                "INSERT INTO clinlims.report_version (sample_id, report_type, version, amended,"
                        + " amended_count, reissue, released_count, total_count, issued_at, legacy, archive_failed)"
                        + " VALUES (?, 'PATIENT', 1, false, 0, false, 0, 0, CAST(? AS timestamp), true, false)",
                SAMPLE, issuedAt);
    }

    static Optional<String> none(List<String> values) {
        return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }
}
