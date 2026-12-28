package org.openelisglobal.result.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analyzerresults.action.beanitems.AnalyzerResultItem;
import org.openelisglobal.result.action.util.ResultEntryAlert;
import org.openelisglobal.result.service.ResultEntryAcknowledgementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@Transactional
public class AnalyzerResultsControllerTest extends BaseWebContextSensitiveTest {

    private AnnotationConfigWebApplicationContext securityContext;

    @Autowired
    private javax.sql.DataSource dataSource;

    @Autowired
    private org.openelisglobal.analyzerresults.service.AnalyzerHeldResultService heldResultService;

    @Autowired
    private org.openelisglobal.analyzerresults.service.AnalyzerResultsService analyzerResultsService;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        AnalyzerResultsController analyzerResultsController(ApplicationContext context) {
            return context.getParent().getBean(AnalyzerResultsController.class);
        }

        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated());
            return http.build();
        }
    }

    @Before
    public void setUp() throws Exception {
        super.setUp();
        // Add the real security interceptors without bootstrapping another
        // database-backed application.
        securityContext = new AnnotationConfigWebApplicationContext();
        securityContext.setParent(webApplicationContext);
        securityContext.setServletContext(webApplicationContext.getServletContext());
        securityContext.register(TestConfig.class);
        securityContext.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(securityContext).apply(springSecurity()).build();
        executeDataSetWithStateManagement("testdata/analyzer-results.xml");
    }

    @After
    public void closeSecurityContext() {
        if (securityContext != null) {
            securityContext.close();
        }
    }

    @Test
    public void showRestAnalyzerResults_ShouldReturnResultList_WhenQueriedByAnalyzerId() throws Exception {
        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList").isArray())
                .andExpect(jsonPath("$.resultList[0].accessionNumber").value("ACC123456"))
                .andExpect(jsonPath("$.resultList[0].rawSubIdentity").value(""))
                .andExpect(jsonPath("$.resultList[1].importIssueReason").value("UNKNOWN_RESULT_VALUE"))
                .andExpect(jsonPath("$.resultList[1].sourceProfileId").value("genexpert-astm"))
                .andExpect(jsonPath("$.resultList[1].sourceProfileRevision").value(3))
                .andExpect(jsonPath("$.resultList[1].rawTestCode").value("QUAL_RESULT"))
                .andExpect(jsonPath("$.resultList[1].rawSubIdentity").value("N2"))
                .andExpect(jsonPath("$.resultList[1].rawResultValue").value("POSITIVE"))
                .andExpect(jsonPath("$.resultList[1].instrumentNote").value("Reagent lot near expiry"));
    }

    @Test
    public void aReviewRowCarriesWhatTheInstrumentReportedAboutTheResult() throws Exception {
        new JdbcTemplate(dataSource).update(
                "UPDATE clinlims.analyzer_results SET instrument_flags = ?, assay_name = ?,"
                        + " assay_version = ?, instrument_operator = ? WHERE id = 1001",
                "H", "Xpert HIV-1 Viral Load", "4", "Operator 12");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].instrumentFlags").value("H"))
                .andExpect(jsonPath("$.resultList[0].assayName").value("Xpert HIV-1 Viral Load"))
                .andExpect(jsonPath("$.resultList[0].assayVersion").value("4"))
                .andExpect(jsonPath("$.resultList[0].instrumentOperator").value("Operator 12"));
    }

    @Test
    public void aReviewRowSaysWhetherItIsAnInstrumentReading() throws Exception {
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET instrument_reading = true"
                + " WHERE id = (SELECT id FROM clinlims.analyzer_results WHERE raw_sub_identity = 'N2')");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].instrumentReading").value(false))
                .andExpect(jsonPath("$.resultList[1].rawSubIdentity").value("N2"))
                .andExpect(jsonPath("$.resultList[1].instrumentReading").value(true));
    }

    @Test
    public void aReviewRowOnAComponentCarriesTheComponentsLabel() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, is_primary, is_active,"
                + " lastupdated) VALUES ('comp-log-review', 4001, 'LOG', 'Log viral load', false, 'Y', NOW())");
        try {
            jdbc.update("UPDATE clinlims.analyzer_results SET component_id = 'comp-log-review' WHERE id = 1001");

            mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.resultList[0].componentLabel").value("Log viral load"));
        } finally {
            jdbc.update("UPDATE clinlims.analyzer_results SET component_id = NULL WHERE id = 1001");
            jdbc.update("DELETE FROM clinlims.test_result_component WHERE id = 'comp-log-review'");
        }
    }

    /**
     * A viral load is reported in whole copies and its log to two decimals: a
     * number on a component keeps that component's digits, not the test's main
     * result's.
     */
    @Test
    public void aNumberOnAComponentKeepsTheComponentsDigits() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, reporting_decimal_places, is_active,"
                + " lastupdated) VALUES (4901, 4001, 'N', 0, true, NOW())");
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, is_primary, is_active,"
                + " reporting_decimal_places, lastupdated) VALUES ('comp-log-digits', 4001, 'LOG', 'Log viral load', false,"
                + " 'Y', 2, NOW())");
        jdbc.update("UPDATE clinlims.analyzer_results SET component_id = 'comp-log-digits', result = '3.001'"
                + " WHERE id = 1001");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].result").value("3.001"))
                .andExpect(jsonPath("$.resultList[0].reportingDecimalPlaces").value("2"));
    }

    @Test
    public void numericReviewPreservesTheMeasurementWhenReportingUsesNoDecimals() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, reporting_decimal_places, is_active,"
                + " lastupdated) VALUES (4901, 4001, 'N', 0, true, NOW())");
        jdbc.update("UPDATE clinlims.analyzer_results SET result = '1.17', raw_result_value = '1.17' WHERE id = 1001");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].result").value("1.17"))
                .andExpect(jsonPath("$.resultList[0].rawResultValue").value("1.17"))
                .andExpect(jsonPath("$.resultList[0].reportingDecimalPlaces").value("0"));
    }

    /**
     * OGC-1200 slice 4: a value whose run holds its test is shown held, read-only,
     * with the run to open, so ticking it cannot drop it silently.
     */
    @Test
    public void aValueHeldByAFailedControlInItsRunIsShownHeldWithItsRun() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, row_count, opened_at, last_activity_at)"
                + " VALUES (?, 'ANALYZER', 'HELD', 1, NOW(), NOW())", run);
        jdbc.update("UPDATE clinlims.analyzer_results SET run_id = ? WHERE id = 1001", run);
        String testId = jdbc.queryForObject("SELECT test_id::text FROM clinlims.analyzer_results WHERE id = 1001",
                String.class);
        jdbc.update("INSERT INTO clinlims.qc_result (id, test_id, source, result_value, run_date_time, result_status,"
                + " sys_user_id, run_id, run_verdict, verdict_source) VALUES (?, ?::numeric, 'ASTM', 1, NOW(),"
                + " 'PENDING', 1, ?, 'FAIL', 'COMPUTED')", java.util.UUID.randomUUID().toString(), testId, run);

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].importIssueReason").value("run_qc_failed"))
                .andExpect(jsonPath("$.resultList[0].readOnly").value(true))
                .andExpect(jsonPath("$.resultList[0].heldRunId").value(run));
    }

    /**
     * OGC-1200 slice 8: a value held because its test requires a control on every
     * run and its open run has none is shown held for the missing control, not for
     * a failed one.
     */
    @Test
    public void aValueHeldForAMissingRequiredControlIsShownHeldForThatReason() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, row_count, opened_at, last_activity_at)"
                + " VALUES (?, 'ANALYZER', 'HELD', 1, NOW(), NOW())", run);
        jdbc.update("UPDATE clinlims.analyzer_results SET run_id = ? WHERE id = 1001", run);
        String testId = jdbc.queryForObject("SELECT test_id::text FROM clinlims.analyzer_results WHERE id = 1001",
                String.class);
        jdbc.update("INSERT INTO clinlims.test_qc_policy (test_id, control_required, control_when_missing,"
                + " last_updated) VALUES (?::numeric, true, 'HOLD', NOW())", testId);

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].importIssueReason").value("run_qc_missing"))
                .andExpect(jsonPath("$.resultList[0].readOnly").value(true))
                .andExpect(jsonPath("$.resultList[0].heldRunId").value(run));
    }

    @Test
    public void awaitingSpecimenKeepsItsMappedValueAvailableForReview() throws Exception {
        new JdbcTemplate(dataSource).update(
                "UPDATE clinlims.analyzer_results SET import_issue_reason = ?" + " WHERE id = 1001",
                "awaiting_specimen");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].importIssueReason").value("awaiting_specimen"))
                .andExpect(jsonPath("$.resultList[0].readOnly").value(false))
                .andExpect(jsonPath("$.resultList[0].result").value("5.6"));
    }

    @Test
    public void anOrderedTestIsPlacedOnItsAnalysisAndPreTicked() throws Exception {
        long analysis = orderFor("ACC123456", 4001, true);

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].placement.state").value("RESOLVED"))
                .andExpect(jsonPath("$.resultList[0].placement.match").value("ACCESSION"))
                .andExpect(jsonPath("$.resultList[0].placement.proposedAnalysisId").value(String.valueOf(analysis)))
                .andExpect(jsonPath("$.resultList[0].placement.tubes.length()").value(1))
                .andExpect(jsonPath("$.resultList[0].isAccepted").value(true));
    }

    @Test
    public void aSampleWarningOnOneComponentLeavesTheWholeTestForExplicitReview() throws Exception {
        orderWithPatientFor("ACC123456");
        partsOf4001();
        List<String> ids = stageFirstMessage();
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET instrument_sample_flags = ?"
                + " WHERE component_id = ? AND accession_number = 'ACC123456'", "Internal control failed", CT);
        MockHttpSession session = new MockHttpSession();

        // Save the form exactly as loaded, as happens when reviewing another sample.
        mockMvc.perform(saveDecision(session, load(session))).andExpect(status().isOk());
        org.junit.Assert.assertEquals(3, stagedCount(ids.toArray(String[]::new)));
        org.junit.Assert.assertEquals(0, storedResultCount("ACC123456"));

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isAccepted", ids.toArray(String[]::new))))
                .andExpect(status().isOk());
        org.junit.Assert.assertEquals(List.of("0.75", "31.0", "5.6"), storedValues());
    }

    @Test
    public void aWarningOnAReadOnlyCopyKeepsTheMatchedReadingUnticked() throws Exception {
        orderFor("ACC123456", 4001, true);
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        new JdbcTemplate(dataSource).update(
                "UPDATE clinlims.analyzer_results SET instrument_sample_flags = ? WHERE id = 1009",
                "Internal control failed");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[?(@.id == 1009)].readOnly").value(true))
                .andExpect(jsonPath("$.resultList[?(@.id == 1001)].isAccepted").value(false));
    }

    @Test
    public void twoDifferentValuesForOneTestAreLeftForTheReviewerToChoose() throws Exception {
        orderFor("ACC123456", 4001, true);
        stageCopyOf1001(1009, "6.1", "2025-07-01 08:15:00");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.id == 1009)].differentReading").value(true))
                .andExpect(jsonPath("$.resultList[?(@.id == 1001)].differentReading").value(false))
                .andExpect(jsonPath("$.resultList[?(@.id == 1001)].isAccepted").value(false));
    }

    @Test
    public void theSameValueSentAgainKeepsTheMatchedReadingPreselected() throws Exception {
        orderFor("ACC123456", 4001, true);
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.id == 1009)].differentReading").value(false))
                .andExpect(jsonPath("$.resultList[?(@.id == 1001)].isAccepted").value(true));
    }

    @Test
    public void aResultFlagAloneDoesNotPreventPreselection() throws Exception {
        orderFor("ACC123456", 4001, true);
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET instrument_flags = 'H',"
                + " instrument_sample_flags = '   ' WHERE id = 1001");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].isAccepted").value(true));
    }

    @Test
    public void aGroupingWithOneUnorderedResultIsNotPreTickedForAnyOfItsResults() throws Exception {
        orderFor("ACC123456", 4001, true);
        new JdbcTemplate(dataSource).update("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number,"
                + " test_name, result, units, iscontrol, last_updated, read_only, complete_date, test_result_type,"
                + " test_id) VALUES (1101, 2001, 'ACC123456', 'Urea', '4.1', 'mmol/L', false, NOW(), false, NOW(),"
                + " 'N', 4002)");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.id == 1001)].placement.state").value("RESOLVED"))
                .andExpect(jsonPath("$.resultList[?(@.id == 1101)].placement.state").value("UNORDERED_ONE_FITS"))
                .andExpect(jsonPath("$.resultList[?(@.id == 1001)].isAccepted").value(false))
                .andExpect(jsonPath("$.resultList[?(@.id == 1101)].isAccepted").value(false));
    }

    @Test
    public void aResultThatNeedsADecisionIsNotPreTicked() throws Exception {
        orderFor("ACC123456", 4001, false);

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].placement.state").value("RETEST_CHOICE"))
                .andExpect(jsonPath("$.resultList[0].isAccepted").value(false));
    }

    @Test
    public void aSpecimenNoOrderCarriesIsANewSampleAndNotPreTicked() throws Exception {
        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.accessionNumber == 'ACC345678')].placement.state")
                        .value("NEW_SAMPLE"))
                .andExpect(jsonPath("$.resultList[?(@.accessionNumber == 'ACC345678')].isAccepted").value(false));
    }

    @Test
    public void theInstrumentsOwnSpecimenIdAndItsDeliveryAreOnTheRow() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.analyzer_delivery_receipt (id, connection_id, message_id, analyzer_id,"
                + " profile_id, profile_revision, results_staged, results_held, controls_processed, accepted_by,"
                + " accepted_at, bundle_json) VALUES ('receipt-1001', 'bridge-2001', 'msg-1001', 2001,"
                + " 'genexpert-astm', 3, 1, 0, 0, '1', NOW(), '{}')");
        jdbc.update("UPDATE clinlims.analyzer_results SET instrument_specimen_id = 'ACC123456-2',"
                + " source_connection_id = 'bridge-2001', source_message_id = 'msg-1001' WHERE id = 1001");

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[0].instrumentSpecimenId").value("ACC123456-2"))
                .andExpect(jsonPath("$.resultList[0].deliveryReceiptId").value("receipt-1001"));
    }

    @Test
    public void aMismatchedInstrumentPatientIsShownAndKeepsTheGroupingUnticked() throws Exception {
        stageMismatchedPatient();

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultList[0].placement.state").value("RESOLVED"))
                .andExpect(jsonPath("$.resultList[0].placement.patient.status").value("MISMATCH"))
                .andExpect(jsonPath("$.resultList[0].placement.patient.instrumentId").value("SOMEONE-ELSE"))
                .andExpect(jsonPath("$.resultList[0].placement.patient.orderName").isNotEmpty())
                .andExpect(jsonPath("$.resultList[0].isAccepted").value(false));
    }

    /**
     * OGC-1662 — a selected row the save keeps in review is named in the answer, so
     * the page does not report it saved.
     */
    @Test
    public void aSelectedMismatchSavedWithoutANote_isNamedAsLeftInReview() throws Exception {
        stageMismatchedPatient();
        MockHttpSession session = new MockHttpSession();
        String loaded = mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        mockMvc.perform(post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(acceptRowWithNote(loaded, "1001", null)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.leftInReview.length()").value(1))
                .andExpect(jsonPath("$.leftInReview[0].id").value("1001"))
                .andExpect(jsonPath("$.leftInReview[0].accessionNumber").value("ACC123456"))
                .andExpect(jsonPath("$.leftInReview[0].reason").value("awaiting_placement"));
    }

    /**
     * A read-only copy of the test (a re-export) is ticked with it on the page but
     * never saves; the save still stored the test and must not call it unsaved.
     */
    @Test
    public void aReadOnlyCopyOfASavedTest_isNotNamedAsLeftInReview() throws Exception {
        orderWithPatientFor("ACC123456");
        new JdbcTemplate(dataSource).update("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number,"
                + " test_name, result, iscontrol, read_only, test_id, last_updated) VALUES (1009, 2001, 'ACC123456',"
                + " 'Glucose', '5.6', false, true, 4001, NOW())");
        MockHttpSession session = new MockHttpSession();
        String loaded = mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        String body = mockMvc
                .perform(post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(acceptRowWithNote(acceptRowWithNote(loaded, "1001", null), "1009", null)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        org.junit.Assert.assertEquals("", body);
        org.junit.Assert.assertEquals(Integer.valueOf(0), new JdbcTemplate(dataSource)
                .queryForObject("SELECT count(*)::int FROM clinlims.analyzer_results WHERE id = 1001", Integer.class));
    }

    /**
     * OGC-1667: the instrument sent the same reading again (same value, later
     * message) before the test was saved. Saving the test takes the copy out of
     * review with it.
     */
    @Test
    public void savingATest_takesTheSameReadingSentAgainOutOfReview() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", "1001", "1009")))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(0, stagedCount("1001", "1009"));
        org.junit.Assert.assertEquals(1, storedResultCount("ACC123456"));
    }

    @Test
    public void ignoringATest_takesTheSameReadingSentAgainOutOfReview() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isDeleted", "1001", "1009")))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(0, stagedCount("1001", "1009"));
        org.junit.Assert.assertEquals(0, storedResultCount("ACC123456"));
    }

    @Test
    public void retestingATest_takesTheSameReadingSentAgainOutOfReview() throws Exception {
        orderWithPatientFor("ACC123456");
        new JdbcTemplate(dataSource).update("INSERT INTO clinlims.status_of_sample (id, name, code, status_type,"
                + " description, is_active, lastupdated) VALUES (9003, 'Technical Rejected', 3, 'ANALYSIS',"
                + " 'Rejected', 'Y', NOW())");
        org.openelisglobal.common.services.StatusService.getInstance().refreshCache();
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isRejected", "1001", "1009")))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(0, stagedCount("1001", "1009"));
    }

    /**
     * A re-export stamped with the time it was received (no completion time in the
     * message, as on GeneXpert components) is still the same reading.
     */
    @Test
    public void aReExportStampedWithItsReceiptTime_leavesReviewWithItsTest() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "5.6", "2025-07-01 09:40:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", "1001", "1009")))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(0, stagedCount("1001", "1009"));
        org.junit.Assert.assertEquals(1, storedResultCount("ACC123456"));
    }

    /**
     * A copy with another value is a different reading, not the same one sent
     * again, even with the same completion time: once its test is saved it is
     * reviewed as a reading of its own.
     */
    @Test
    public void aLaterReadingOfASavedTest_staysInReviewAsAReadingOfItsOwn() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "6.1", "2025-07-01 08:15:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", "1001", "1009")))
                .andExpect(status().isOk()).andExpect(content().string(""));

        org.junit.Assert.assertEquals(0, stagedCount("1001"));
        org.junit.Assert.assertEquals(Boolean.FALSE, new JdbcTemplate(dataSource)
                .queryForObject("SELECT read_only FROM clinlims.analyzer_results WHERE id = 1009", Boolean.class));
        org.junit.Assert.assertEquals(Integer.valueOf(0), new JdbcTemplate(dataSource).queryForObject(
                "SELECT count(*)::int FROM clinlims.analyzer_results WHERE id = 1009 AND duplicate_id IS NOT NULL",
                Integer.class));
        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001")
                .session(new MockHttpSession())).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.id == '1009')].readOnly").value(false));
    }

    /**
     * Of two different readings staged after the saved one, the first is released
     * and the second stays a copy of it, settled when the first is decided.
     */
    @Test
    public void aSecondLaterReadingWaitsOnTheFirst() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "6.1", "2025-07-01 08:15:00");
        stageCopyOf1001(1011, "6.1", "2025-07-01 08:15:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", "1001", "1009", "1011")))
                .andExpect(status().isOk());
        org.junit.Assert.assertEquals(2, stagedCount("1009", "1011"));
        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001")
                .session(new MockHttpSession())).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.id == '1009')].readOnly").value(false))
                .andExpect(jsonPath("$.resultList[?(@.id == '1011')].readOnly").value(true));

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isDeleted", "1009", "1011"))).andExpect(status().isOk());
        org.junit.Assert.assertEquals(0, stagedCount("1009", "1011"));
    }

    /**
     * Readings 5.6, 6.1 and 5.6 again, in that order: saving the first releases the
     * second, and the third, another reading than the second, waits on it instead
     * of leaving with the first.
     */
    @Test
    public void aReadingAfterADifferentOne_waitsOnItEvenWhenItRepeatsTheSavedOne() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "6.1", "2025-07-01 08:15:00");
        stageCopyOf1001(1011, "5.6", "2025-07-01 08:15:00");
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", "1001", "1009", "1011")))
                .andExpect(status().isOk());
        org.junit.Assert.assertEquals(2, stagedCount("1009", "1011"));
        org.junit.Assert.assertEquals(List.of(false, true), readOnly(List.of("1009", "1011")));

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isDeleted", "1009"))).andExpect(status().isOk());
        org.junit.Assert.assertEquals(0, stagedCount("1009"));
        org.junit.Assert.assertEquals(List.of(false), readOnly(List.of("1011")));
    }

    /**
     * A later message staged while an earlier reading of its test is in review
     * waits whole, the parts the earlier reading lacks included: saving the earlier
     * reading stores none of them, and the later message is then reviewed whole.
     */
    @Test
    public void aPartTheEarlierReadingLacks_waitsWithItsMessage() throws Exception {
        orderWithPatientFor("ACC123456");
        partsOf4001();
        List<String> first = stageFirstMessage();
        List<String> later = receive(newRun(), "6.1", CT, "29.5", END, "3.0");
        org.junit.Assert.assertEquals(List.of(true, true, true), readOnly(later));
        org.junit.Assert.assertEquals(List.of(false, false, false), readOnly(first));
        List<String> ticked = new ArrayList<>(first);
        ticked.addAll(later);
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", ticked.toArray(String[]::new))))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(List.of("0.75", "31.0", "5.6"), storedValues());
        org.junit.Assert.assertEquals(List.of(false, false, false), readOnly(later));
    }

    /**
     * Saving the later reading over the test replaces the earlier reading whole: a
     * part the earlier reading stored that the later one does not carry is removed,
     * so the test never holds two runs at once.
     */
    @Test
    public void aLaterReadingSavedOverTheTest_replacesTheEarlierReadingWhole() throws Exception {
        orderWithPatientFor("ACC123456");
        partsOf4001();
        List<String> first = stageFirstMessage();
        List<String> later = receive(newRun(), "6.1", CT, "29.5", END, "3.0");
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", first.toArray(String[]::new))))
                .andExpect(status().isOk());

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isAccepted", later.toArray(String[]::new))))
                .andExpect(status().isOk()).andExpect(content().string(""));

        org.junit.Assert.assertEquals(List.of("29.5", "3.0", "6.1"), storedValues());
        org.junit.Assert.assertEquals(0, stagedCount(later.toArray(String[]::new)));
    }

    /**
     * Saving a reading over a stored one is a correction: the audit trail keeps
     * each value it replaced, the states the analysis left and the order's change,
     * which Validation's history shows. They were changed in place, so the audit
     * compared each record with itself and wrote nothing.
     */
    @Test
    public void aLaterReadingSavedOverTheTest_isRecordedInTheAuditTrail() throws Exception {
        orderWithPatientFor("ACC123456");
        partsOf4001();
        List<String> first = stageFirstMessage();
        List<String> later = receive(newRun(), "6.1", CT, "29.5", LOG, "0.75");
        long analysis = analysisOf("ACC123456");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String awaitingResult = jdbc.queryForObject(
                "SELECT CAST(status_id AS varchar) FROM clinlims.analysis WHERE id = ?", String.class, analysis);
        jdbc.update("UPDATE clinlims.sample SET entered_date = DATE '2025-06-30' WHERE accession_number = 'ACC123456'");
        String order = jdbc.queryForObject(
                "SELECT CAST(id AS varchar) FROM clinlims.sample WHERE accession_number = 'ACC123456'", String.class);
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", first.toArray(String[]::new))))
                .andExpect(status().isOk());

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isAccepted", later.toArray(String[]::new))))
                .andExpect(status().isOk());

        String mainResult = jdbc.queryForObject(
                "SELECT CAST(id AS varchar) FROM clinlims.result WHERE analysis_id = ? AND value = '6.1'", String.class,
                analysis);
        String ctResult = jdbc.queryForObject(
                "SELECT CAST(id AS varchar) FROM clinlims.result WHERE analysis_id = ? AND value = '29.5'",
                String.class, analysis);
        org.junit.Assert.assertTrue(String.join("|", updatesAudited("RESULT", mainResult)),
                updatesAudited("RESULT", mainResult).stream()
                        .anyMatch(change -> change.contains("<value>5.6</value>")));
        org.junit.Assert.assertTrue(String.join("|", updatesAudited("RESULT", ctResult)),
                updatesAudited("RESULT", ctResult).stream().anyMatch(change -> change.contains("<value>31.0</value>")));
        List<String> analysisUpdates = updatesAudited("ANALYSIS", String.valueOf(analysis));
        org.junit.Assert.assertTrue(String.join("|", analysisUpdates), analysisUpdates.stream()
                .anyMatch(change -> change.contains("<statusId>" + awaitingResult + "</statusId>")));
        org.junit.Assert.assertTrue(String.join("|", analysisUpdates),
                analysisUpdates.stream().anyMatch(change -> change.contains("<revision>0</revision>")));
        List<String> orderUpdates = updatesAudited("SAMPLE", order);
        org.junit.Assert.assertTrue(String.join("|", orderUpdates),
                orderUpdates.stream().anyMatch(change -> change.contains("<enteredDate>")));
    }

    /**
     * Replacing a reading never removes a value entered by hand, nor a part another
     * record refers to (here a critical value callback).
     */
    @Test
    public void aLaterReadingKeepsValuesEnteredByHandAndPartsOtherRecordsReferTo() throws Exception {
        orderWithPatientFor("ACC123456");
        partsOf4001();
        List<String> first = stageFirstMessage();
        List<String> later = receive(newRun(), "6.1");
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", first.toArray(String[]::new))))
                .andExpect(status().isOk());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long analysis = analysisOf("ACC123456");
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                + " VALUES (nextval('result_seq'), ?, 96715, 'N', '2.5', NOW())", analysis);
        long logResult = jdbc.queryForObject("SELECT id FROM clinlims.result WHERE analysis_id = ? AND value = '0.75'",
                Long.class, analysis);
        jdbc.update("INSERT INTO clinlims.critical_callback (id, result_id, analysis_id, result_value, logged_by,"
                + " logged_at, recipient_name, status, lastupdated) VALUES ('cb-1667', ?, ?, '0.75', 1, NOW(),"
                + " 'Ward nurse', 'CONFIRMED', NOW())", logResult, analysis);

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isAccepted", later.toArray(String[]::new))))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(List.of("0.75", "2.5", "6.1"), storedValues());
    }

    /**
     * A part of the later reading still in review keeps the earlier value of that
     * part until it is decided.
     */
    @Test
    public void aPartTheLaterReadingStillHasInReview_keepsTheEarlierValue() throws Exception {
        orderWithPatientFor("ACC123456");
        partsOf4001();
        List<String> first = stageFirstMessage();
        List<String> later = receive(newRun(), "6.1", CT, "29.5", LOG, "0.80");
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET import_issue_reason ="
                + " 'UNKNOWN_RESULT_VALUE' WHERE id = CAST(? AS numeric)", later.get(2));
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", first.toArray(String[]::new))))
                .andExpect(status().isOk());

        MockHttpSession next = new MockHttpSession();
        mockMvc.perform(saveDecision(next, decide(load(next), "isAccepted", later.get(0), later.get(1))))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(List.of("0.75", "29.5", "6.1"), storedValues());
        org.junit.Assert.assertEquals(1, stagedCount(later.get(2)));
    }

    /**
     * A later reading saved over a test that already holds a result replaces that
     * result. The main reading is stored on the test's primary component, which the
     * staged main row does not name, so the save added a second result.
     */
    @Test
    public void aReadingSavedOverAStoredResult_replacesItOnThePrimaryComponent() throws Exception {
        orderWithPatientFor("ACC123456");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order,"
                + " result_type, is_active, is_primary, last_updated, lastupdated) VALUES ('primary-1667', 4001,"
                + " 'GLU', 'Glucose', 1, 'N', 'Y', true, NOW(), NOW())");
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, component_id, is_active,"
                + " sort_order, lastupdated) VALUES (96712, 4001, 'N', 'primary-1667', true, 1, NOW())");
        long analysis = jdbc.queryForObject("SELECT a.id FROM clinlims.analysis a JOIN clinlims.sample_item si ON"
                + " a.sampitem_id = si.id JOIN clinlims.sample s ON si.samp_id = s.id WHERE s.accession_number ="
                + " 'ACC123456'", Long.class);
        jdbc.update("INSERT INTO clinlims.result (id, analysis_id, test_result_id, result_type, value, lastupdated)"
                + " VALUES (nextval('result_seq'), ?, 96712, 'N', '4.9', NOW())", analysis);
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(saveDecision(session, decide(load(session), "isAccepted", "1001"))).andExpect(status().isOk());

        org.junit.Assert.assertEquals(List.of("5.6"),
                jdbc.queryForList("SELECT value FROM clinlims.result WHERE analysis_id = ?", String.class, analysis));
    }

    /**
     * Removing a held test from review is a decision on it too: the same reading
     * sent again leaves with it, and a different reading is reviewed on its own.
     */
    @Test
    public void removingAHeldTestFromReview_settlesTheCopiesWaitingOnIt() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "5.6", "2025-07-01 09:40:00");
        stageCopyOf1001(1011, "6.1", "2025-07-01 09:50:00");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE clinlims.analyzer_results SET import_issue_reason = 'awaiting_placement' WHERE id = 1001");

        heldResultService.dismiss("1001", "1");

        org.junit.Assert.assertEquals(0, stagedCount("1001", "1009"));
        org.junit.Assert.assertEquals(Boolean.FALSE,
                jdbc.queryForObject("SELECT read_only FROM clinlims.analyzer_results WHERE id = 1011", Boolean.class));
    }

    /**
     * A copy left behind by a save made before OGC-1667 has no reading staged
     * before it; it is offered and saved as a reading of its own.
     */
    @Test
    public void aCopyWhoseTestLeftReviewWithoutIt_canBeSaved() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        new JdbcTemplate(dataSource).update("DELETE FROM clinlims.analyzer_results WHERE id = 1001");
        MockHttpSession session = new MockHttpSession();
        String loaded = load(session);
        org.junit.Assert.assertTrue(loaded, loaded.contains("\"id\":\"1009\""));

        mockMvc.perform(saveDecision(session, decide(loaded, "isAccepted", "1009"))).andExpect(status().isOk())
                .andExpect(content().string(""));

        org.junit.Assert.assertEquals(0, stagedCount("1009"));
        org.junit.Assert.assertEquals(1, storedResultCount("ACC123456"));
    }

    /**
     * The answer of such a copy loads as the test's option, as any reviewable row's
     * does, so saving it stores the answer instead of holding its name as an
     * unknown value.
     */
    @Test
    public void aCopyWhoseTestLeftReviewWithoutIt_savesItsAnswer() throws Exception {
        orderWithPatientFor("ACC123456");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated) VALUES"
                + " (96701, 'Positive 1667', 'Y', NOW())");
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, is_active, sort_order,"
                + " lastupdated) VALUES (96711, 4001, 'D', '96701', true, 1, NOW())");
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        jdbc.update("UPDATE clinlims.analyzer_results SET result = '96701', test_result_type = 'D' WHERE id = 1009");
        jdbc.update("DELETE FROM clinlims.analyzer_results WHERE id = 1001");
        MockHttpSession session = new MockHttpSession();
        String loaded = load(session);

        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001")
                .session(new MockHttpSession())).andExpect(status().isOk())
                .andExpect(jsonPath("$.resultList[?(@.id == '1009')].result").value("96701"));
        mockMvc.perform(saveDecision(session, decide(loaded, "isAccepted", "1009"))).andExpect(status().isOk())
                .andExpect(content().string(""));

        org.junit.Assert.assertEquals(0, stagedCount("1009"));
        org.junit.Assert.assertEquals("96701", jdbc.queryForObject("SELECT r.value FROM clinlims.result r JOIN"
                + " clinlims.analysis a ON r.analysis_id = a.id JOIN clinlims.sample_item si ON a.sampitem_id = si.id"
                + " JOIN clinlims.sample s ON si.samp_id = s.id WHERE s.accession_number = 'ACC123456'", String.class));
    }

    /**
     * Only the copies of the decided test leave with it: a held row of the same
     * test keeps its own review, and the copy of a test nobody decided stays.
     */
    @Test
    public void aDecisionLeavesHeldRowsAndUndecidedTestsInReview() throws Exception {
        orderWithPatientFor("ACC123456");
        stageCopyOf1001(1009, "5.6", "2025-07-01 08:15:00");
        new JdbcTemplate(dataSource).update("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number,"
                + " test_name, result, iscontrol, read_only, test_id, raw_sub_identity, complete_date,"
                + " import_issue_reason, last_updated) VALUES (1010, 2001, 'ACC123456', 'Glucose', 'HIGH', false,"
                + " true, 4001, '', '2025-07-01 08:15:00', 'UNKNOWN_RESULT_VALUE', NOW())");
        MockHttpSession session = new MockHttpSession();
        String loaded = load(session);

        mockMvc.perform(saveDecision(session, decide(loaded, "isAccepted"))).andExpect(status().isOk());
        org.junit.Assert.assertEquals(2, stagedCount("1001", "1009"));

        mockMvc.perform(saveDecision(session, decide(loaded, "isAccepted", "1001", "1009"))).andExpect(status().isOk());
        org.junit.Assert.assertEquals(0, stagedCount("1001", "1009"));
        org.junit.Assert.assertEquals(1, stagedCount("1010"));
    }

    @Test
    public void aSelectedMismatchSavedWithANote_isSavedAndNothingIsLeftInReview() throws Exception {
        stageMismatchedPatient();
        MockHttpSession session = new MockHttpSession();
        String loaded = mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        String body = mockMvc
                .perform(post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(acceptRowWithNote(loaded, "1001", "Relabelled tube, checked with the ward")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        org.junit.Assert.assertEquals("", body);
        org.junit.Assert.assertEquals(Integer.valueOf(0), new JdbcTemplate(dataSource)
                .queryForObject("SELECT count(*)::int FROM clinlims.analyzer_results WHERE id = 1001", Integer.class));
    }

    private static final String CT = "ct-1667";
    private static final String LOG = "log-1667";
    private static final String END = "end-1667";

    /** Test 4001 as a multi-part test: its main result and three parts. */
    private void partsOf4001() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.test_result_component (id, test_id, code, label, display_order,"
                + " result_type, is_active, is_primary, last_updated, lastupdated) VALUES ('primary-1667', 4001,"
                + " 'GLU', 'Glucose', 1, 'N', 'Y', true, NOW(), NOW()), (?, 4001, 'CT', 'Ct', 2, 'N', 'Y', false,"
                + " NOW(), NOW()), (?, 4001, 'LOG', 'Log', 3, 'N', 'Y', false, NOW(), NOW()), (?, 4001, 'END',"
                + " 'End point', 4, 'N', 'Y', false, NOW(), NOW())", CT, LOG, END);
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, component_id, is_active,"
                + " sort_order, lastupdated) VALUES (96712, 4001, 'N', 'primary-1667', true, 1, NOW()), (96713,"
                + " 4001, 'N', ?, true, 2, NOW()), (96714, 4001, 'N', ?, true, 3, NOW()), (96715, 4001, 'N', ?,"
                + " true, 4, NOW())", CT, LOG, END);
    }

    private long newRun() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long run = jdbc.queryForObject("SELECT nextval('clinlims.result_run_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.result_run (id, source, state, row_count, opened_at, last_activity_at)"
                + " VALUES (?, 'ANALYZER', 'OPEN', 3, NOW(), NOW())", run);
        return run;
    }

    /**
     * The first message of test 4001 on the tube, in place of row 1001: the main
     * result 5.6 with Ct 31.0 and Log 0.75.
     */
    private List<String> stageFirstMessage() {
        new JdbcTemplate(dataSource).update("DELETE FROM clinlims.analyzer_results WHERE id = 1001");
        return receive(newRun(), "5.6", CT, "31.0", LOG, "0.75");
    }

    /**
     * A later message of test 4001 on the tube, staged as the importer stages it.
     */
    private List<String> receive(long run, String main, String... parts) {
        List<org.openelisglobal.analyzerresults.valueholder.AnalyzerResults> message = new ArrayList<>();
        message.add(reading(run, null, main, "mmol/L"));
        for (int i = 0; i < parts.length; i += 2) {
            message.add(reading(run, parts[i], parts[i + 1], null));
        }
        analyzerResultsService.insertAnalyzerResults(message, "1");
        entityManager.flush();
        entityManager.clear();
        return message.stream().map(org.openelisglobal.analyzerresults.valueholder.AnalyzerResults::getId).toList();
    }

    private static org.openelisglobal.analyzerresults.valueholder.AnalyzerResults reading(long run, String componentId,
            String value, String units) {
        org.openelisglobal.analyzerresults.valueholder.AnalyzerResults row = new org.openelisglobal.analyzerresults.valueholder.AnalyzerResults();
        row.setAnalyzerId("2001");
        row.setAccessionNumber("ACC123456");
        row.setTestName("Glucose");
        row.setTestId("4001");
        row.setComponentId(componentId);
        row.setResult(value);
        row.setUnits(units);
        row.setIsControl(false);
        row.setRawSubIdentity("");
        row.setCompleteDate(java.sql.Timestamp.valueOf("2025-07-01 09:15:00"));
        row.setResultType("N");
        row.setRunId(run);
        return row;
    }

    private List<Boolean> readOnly(List<String> ids) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        return ids.stream()
                .map(id -> jdbc.queryForObject(
                        "SELECT read_only FROM clinlims.analyzer_results WHERE id = CAST(? AS numeric)", Boolean.class,
                        id))
                .toList();
    }

    private long analysisOf(String accession) {
        return new JdbcTemplate(dataSource).queryForObject("SELECT a.id FROM clinlims.analysis a JOIN"
                + " clinlims.sample_item si ON a.sampitem_id = si.id JOIN clinlims.sample s ON si.samp_id = s.id"
                + " WHERE s.accession_number = ?", Long.class, accession);
    }

    private List<String> storedValues() {
        return new JdbcTemplate(dataSource).queryForList(
                "SELECT value FROM clinlims.result WHERE analysis_id = ? ORDER BY value", String.class,
                analysisOf("ACC123456"));
    }

    /** What each audited update of the record changed, as the history keeps it. */
    private List<String> updatesAudited(String table, String id) {
        return new JdbcTemplate(dataSource).queryForList(
                "SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h"
                        + " JOIN clinlims.reference_tables rt ON h.reference_table = rt.id WHERE upper(rt.name) = ? AND"
                        + " h.reference_id = CAST(? AS numeric) AND h.activity = 'U' ORDER BY h.id",
                String.class, table, id);
    }

    private void stageCopyOf1001(long copyId, String result, String completeDate) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE clinlims.analyzer_results SET raw_sub_identity = '' WHERE id = 1001");
        jdbc.update("INSERT INTO clinlims.analyzer_results (id, analyzer_id, accession_number, test_name, result,"
                + " units, iscontrol, read_only, duplicate_id, test_id, raw_sub_identity, complete_date,"
                + " test_result_type, last_updated) VALUES (?, 2001, 'ACC123456', 'Glucose', ?, 'mmol/L', false,"
                + " true, '1001', 4001, '', CAST(? AS timestamp), 'N', NOW())", copyId, result, completeDate);
        jdbc.update("UPDATE clinlims.analyzer_results SET duplicate_id = ? WHERE id = 1001", copyId);
    }

    private String load(MockHttpSession session) throws Exception {
        return mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private org.springframework.test.web.servlet.RequestBuilder saveDecision(MockHttpSession session, String body) {
        return post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String decide(String loaded, String decision, String... rowIds) throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.node.ObjectNode form = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(loaded);
        List<String> decided = List.of(rowIds);
        for (com.fasterxml.jackson.databind.JsonNode row : form.withArray("resultList")) {
            com.fasterxml.jackson.databind.node.ObjectNode item = (com.fasterxml.jackson.databind.node.ObjectNode) row;
            boolean chosen = decided.contains(row.path("id").asText());
            for (String box : List.of("isAccepted", "isRejected", "isDeleted")) {
                item.put(box, chosen && box.equals(decision));
            }
        }
        return mapper.writeValueAsString(form);
    }

    private int stagedCount(String... ids) {
        return new JdbcTemplate(dataSource).queryForObject(
                "SELECT count(*)::int FROM clinlims.analyzer_results WHERE id = ANY (?::numeric[])", Integer.class,
                "{" + String.join(",", ids) + "}");
    }

    private int storedResultCount(String accession) {
        return new JdbcTemplate(dataSource).queryForObject("SELECT count(*)::int FROM clinlims.result r JOIN"
                + " clinlims.analysis a ON r.analysis_id = a.id JOIN clinlims.sample_item si ON a.sampitem_id = si.id"
                + " JOIN clinlims.sample s ON si.samp_id = s.id WHERE s.accession_number = ?", Integer.class,
                accession);
    }

    private void stageMismatchedPatient() {
        orderWithPatientFor("ACC123456");
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET instrument_patient_id ="
                + " 'SOMEONE-ELSE', instrument_patient_name = 'Roe, Rick' WHERE id = 1001");
    }

    private void orderWithPatientFor(String accession) {
        orderFor(accession, 4001, true);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long person = jdbc.queryForObject("SELECT nextval('person_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.person (id, last_name, first_name, lastupdated)"
                + " VALUES (?, 'Doe', 'Jane', NOW())", person);
        long patient = jdbc.queryForObject("SELECT nextval('patient_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.patient (id, person_id, gender, birth_date, external_id, lastupdated)"
                + " VALUES (?, ?, 'F', '1990-01-01', 'EXT-REAL-1', NOW())", patient, person);
        long sample = jdbc.queryForObject("SELECT id FROM clinlims.sample WHERE accession_number = ?", Long.class,
                accession);
        jdbc.update("INSERT INTO clinlims.sample_human (id, patient_id, samp_id, lastupdated)"
                + " VALUES (nextval('sample_human_seq'), ?, ?, NOW())", patient, sample);
    }

    private long orderFor(String accession, long testId, boolean awaitingResult) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.status_of_sample (id, name, code, status_type, description, is_active,"
                + " lastupdated) VALUES (9001, 'Not Tested', 1, 'ANALYSIS', 'Not tested', 'Y', NOW()),"
                + " (9002, 'Technical Acceptance', 2, 'ANALYSIS', 'Accepted', 'Y', NOW())");
        org.openelisglobal.common.services.StatusService.getInstance().refreshCache();
        long sample = jdbc.queryForObject("SELECT nextval('sample_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.sample (id, accession_number, domain, entered_date, received_date,"
                        + " status_id, lastupdated) VALUES (?, ?, 'H', CURRENT_DATE, CURRENT_DATE, 7001, NOW())",
                sample, accession);
        long tube = jdbc.queryForObject("SELECT nextval('sample_item_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.sample_item (id, samp_id, sort_order, status_id, lastupdated)"
                + " VALUES (?, ?, 1, 7001, NOW())", tube, sample);
        long analysis = jdbc.queryForObject("SELECT nextval('analysis_seq')", Long.class);
        jdbc.update(
                "INSERT INTO clinlims.analysis (id, sampitem_id, test_id, status_id, analysis_type, revision,"
                        + " is_reportable, lastupdated) VALUES (?, ?, ?, ?, 'MANUAL', '0', 'Y', NOW())",
                analysis, tube, testId, awaitingResult ? 9001 : 9002);
        return analysis;
    }

    @Test
    public void showRestAnalyzerResults_RejectsUnrelatedAuthenticatedRole() throws Exception {
        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("RESULTS")).param("id", "2001"))
                .andExpect(status().isForbidden());
    }

    @Test
    public void showRestAnalyzerResults_AllowsEstablishedAnalyzerRole() throws Exception {
        mockMvc.perform(get("/rest/AnalyzerResults").with(user("admin").roles("ANALYSER_IMPORT")).param("id", "2001"))
                .andExpect(status().isOk());
    }

    /**
     * OGC-1417 — a reviewer who retypes an analyzer value into the critical range
     * acknowledges it before the batch is accepted; the refusal names the review
     * row so the page can mark it.
     */
    @Test
    public void acceptingARetypedCriticalValue_isRefusedUntilAcknowledged() throws Exception {
        seedGlucoseCriticalLimit();
        MockHttpSession session = new MockHttpSession();
        String loaded = mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        mockMvc.perform(post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(acceptRow(loaded, "1001", "35")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].rowId").value("1001"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].value").value("35"));
    }

    /**
     * OGC-1417 — a value the instrument sent and the reviewer left alone was not
     * entered by a person and owes nothing, even when it is critical; the same row
     * retyped to another critical value owes the acknowledgement.
     */
    @Test
    public void anUneditedCriticalInstrumentValue_owesNothing_butTheSameRowRetypedDoes() {
        seedGlucoseCriticalLimit();
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET result = '25' WHERE id = 1001");
        ResultEntryAcknowledgementService acknowledgementService = securityContext.getParent()
                .getBean(ResultEntryAcknowledgementService.class);

        AnalyzerResultItem unedited = new AnalyzerResultItem();
        unedited.setId("1001");
        unedited.setResult("25");
        unedited.setIsAccepted(true);
        org.junit.Assert.assertEquals(List.of(), acknowledgementService.alertsForAnalyzerItems(List.of(unedited)));

        AnalyzerResultItem retyped = new AnalyzerResultItem();
        retyped.setId("1001");
        retyped.setResult("30");
        retyped.setIsAccepted(true);
        List<ResultEntryAlert> owed = acknowledgementService.alertsForAnalyzerItems(List.of(retyped));
        org.junit.Assert.assertEquals(1, owed.size());
        org.junit.Assert.assertEquals(ResultEntryAlert.KIND_CRITICAL, owed.get(0).getKind());
        new JdbcTemplate(dataSource).update("UPDATE clinlims.analyzer_results SET result = '5.6' WHERE id = 1001");
    }

    @Test
    public void acceptingACodedRowChangedToACriticalAnswer_isRefusedUntilAcknowledged() throws Exception {
        String detected = codedAnswer("OGC1610 Detected", true);
        String notDetected = codedAnswer("OGC1610 Not detected", false);
        stageCodedAnswer(notDetected);
        MockHttpSession session = new MockHttpSession();
        String loaded = mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        mockMvc.perform(post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(acceptRow(loaded, "1001", detected)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.acknowledgementRequired[0].kind").value("CRITICAL"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].rowId").value("1001"))
                .andExpect(jsonPath("$.acknowledgementRequired[0].value").value("OGC1610 Detected"));
    }

    @Test
    public void acceptingACriticalCodedAnswer_raisesTheCriticalResultAlert() throws Exception {
        long analysis = orderFor("ACC123456", 4001, true);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long person = jdbc.queryForObject("SELECT nextval('person_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.person (id, last_name, first_name, lastupdated)"
                + " VALUES (?, 'Doe', 'Jane', NOW())", person);
        long patient = jdbc.queryForObject("SELECT nextval('patient_seq')", Long.class);
        jdbc.update("INSERT INTO clinlims.patient (id, person_id, gender, birth_date, lastupdated)"
                + " VALUES (?, ?, 'F', '1990-01-01', NOW())", patient, person);
        jdbc.update("INSERT INTO clinlims.sample_human (id, patient_id, samp_id, lastupdated) VALUES"
                + " (nextval('sample_human_seq'), ?, (SELECT id FROM clinlims.sample WHERE accession_number ="
                + " 'ACC123456'), NOW())", patient);
        String detected = codedAnswer("OGC1610 Detected", true);
        stageCodedAnswer(detected);
        MockHttpSession session = new MockHttpSession();
        String loaded = mockMvc.perform(
                get("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).param("id", "2001").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        mockMvc.perform(post("/rest/AnalyzerResults").with(user("admin").roles("ADMIN")).with(csrf()).session(session)
                .contentType(MediaType.APPLICATION_JSON).content(acceptRow(loaded, "1001", detected)))
                .andExpect(status().isOk());

        org.junit.Assert.assertEquals(Integer.valueOf(1),
                new JdbcTemplate(dataSource).queryForObject(
                        "SELECT count(*)::int FROM clinlims.alert WHERE alert_type = 'CRITICAL_RESULT'"
                                + " AND alert_entity_type = 'ANALYSIS' AND alert_entity_id = ?",
                        Integer.class, analysis));
    }

    @Test
    public void anUneditedCodedInstrumentAnswer_andANonCriticalOne_oweNothing() {
        String detected = codedAnswer("OGC1610 Detected", true);
        String notDetected = codedAnswer("OGC1610 Not detected", false);
        stageCodedAnswer(detected);
        ResultEntryAcknowledgementService acknowledgementService = securityContext.getParent()
                .getBean(ResultEntryAcknowledgementService.class);

        AnalyzerResultItem unedited = new AnalyzerResultItem();
        unedited.setId("1001");
        unedited.setResult(detected);
        unedited.setIsAccepted(true);
        org.junit.Assert.assertEquals(List.of(), acknowledgementService.alertsForAnalyzerItems(List.of(unedited)));

        AnalyzerResultItem changed = new AnalyzerResultItem();
        changed.setId("1001");
        changed.setResult(notDetected);
        changed.setIsAccepted(true);
        org.junit.Assert.assertEquals(List.of(), acknowledgementService.alertsForAnalyzerItems(List.of(changed)));
    }

    private String codedAnswer(String entry, boolean critical) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String id = jdbc.queryForObject("SELECT nextval('clinlims.dictionary_seq')::text", String.class);
        jdbc.update("INSERT INTO clinlims.dictionary (id, dict_entry, is_active, lastupdated) VALUES (?::numeric, ?,"
                + " 'Y', NOW())", id, entry);
        jdbc.update("INSERT INTO clinlims.test_result (id, test_id, tst_rslt_type, value, sort_order, is_active,"
                + " is_critical, lastupdated) VALUES (nextval('clinlims.test_result_seq'), 4001, 'D', ?, 1, true, ?,"
                + " NOW())", id, critical);
        return id;
    }

    private void stageCodedAnswer(String answer) {
        new JdbcTemplate(dataSource).update(
                "UPDATE clinlims.analyzer_results SET test_result_type = 'D', result = ? WHERE id = 1001", answer);
    }

    private void seedGlucoseCriticalLimit() {
        new JdbcTemplate(dataSource).update("INSERT INTO clinlims.result_limits (id, test_id, test_result_type_id,"
                + " min_age, max_age, low_normal, high_normal, low_valid, high_valid, low_reporting_range,"
                + " high_reporting_range, low_critical, high_critical, always_validate, lastupdated) VALUES (9601,"
                + " 4001, 4, 0, 'Infinity', 3, 7, '-Infinity', 'Infinity', '-Infinity', 'Infinity', 2, 20, false,"
                + " NOW()) ON CONFLICT (id) DO NOTHING");
    }

    private static String acceptRow(String loaded, String rowId, String value) throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.node.ObjectNode form = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(loaded);
        for (com.fasterxml.jackson.databind.JsonNode row : form.withArray("resultList")) {
            if (rowId.equals(row.path("id").asText())) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) row).put("result", value);
                ((com.fasterxml.jackson.databind.node.ObjectNode) row).put("isAccepted", true);
            }
        }
        return mapper.writeValueAsString(form);
    }

    private static String acceptRowWithNote(String loaded, String rowId, String note) throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.node.ObjectNode form = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(loaded);
        for (com.fasterxml.jackson.databind.JsonNode row : form.withArray("resultList")) {
            if (rowId.equals(row.path("id").asText())) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) row).put("isAccepted", true);
                ((com.fasterxml.jackson.databind.node.ObjectNode) row).put("note", note);
            }
        }
        return mapper.writeValueAsString(form);
    }
}
