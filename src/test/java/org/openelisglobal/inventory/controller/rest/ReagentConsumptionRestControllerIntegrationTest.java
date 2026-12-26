package org.openelisglobal.inventory.controller.rest;

import static org.hamcrest.CoreMatchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.inventory.service.ReagentConsumptionService;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReagentEntryInput;
import org.openelisglobal.inventory.service.ReagentConsumptionService.ReconcileRequest;
import org.openelisglobal.inventory.service.ReagentConsumptionService.UsageEventSummary;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;

/**
 * Web-context integration tests for {@link ReagentSearchRestController} and
 * {@link ReagentConsumptionEventRestController} against Testcontainers
 * PostgreSQL (#3530).
 */
public class ReagentConsumptionRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final long ITEM_ID = 8500L;
    private static final long LOT_OLDER_ID = 8501L;
    private static final long LOT_NEWER_ID = 8502L;
    private static final long LOT_EXPIRED_ID = 8503L;
    private static final long ANALYSIS_ID = 850900L;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ReagentConsumptionService reagentConsumptionService;

    private JdbcTemplate jdbcTemplate;
    private MockHttpSession session;

    @Before
    public void setUp() throws Exception {
        super.setUp();
        jdbcTemplate = new JdbcTemplate(dataSource);
        cleanSeedData();

        jdbcTemplate.update(
                "INSERT INTO clinlims.inventory_item (id, code, fhir_uuid, name, units, is_active, low_stock_threshold, last_updated) "
                        + "VALUES (?, ?, ?::uuid, ?, ?, 'Y', ?, NOW())",
                ITEM_ID, "REAG-3530-GLU", UUID.randomUUID().toString(), "Glucose Hexokinase 3530", "mL", 5);

        jdbcTemplate.update(
                "INSERT INTO clinlims.inventory_lot (id, fhir_uuid, inventory_item_id, lot_number, barcode, "
                        + "expiration_date, receipt_date, initial_quantity, current_quantity, qc_status, status, version, last_updated) "
                        + "VALUES (?, ?::uuid, ?, ?, ?, TIMESTAMP '2099-12-31 00:00:00', TIMESTAMP '2026-01-01 00:00:00', 10.0, 10.0, 'PASSED', 'ACTIVE', 0, NOW())",
                LOT_OLDER_ID, UUID.randomUUID().toString(), ITEM_ID, "LOT-3530-OLD", "BC-3530-OLD");

        jdbcTemplate.update(
                "INSERT INTO clinlims.inventory_lot (id, fhir_uuid, inventory_item_id, lot_number, barcode, "
                        + "expiration_date, receipt_date, initial_quantity, current_quantity, qc_status, status, version, last_updated) "
                        + "VALUES (?, ?::uuid, ?, ?, ?, TIMESTAMP '2099-12-31 00:00:00', TIMESTAMP '2026-02-01 00:00:00', 8.0, 8.0, 'PASSED', 'ACTIVE', 0, NOW())",
                LOT_NEWER_ID, UUID.randomUUID().toString(), ITEM_ID, "LOT-3530-NEW", "BC-3530-NEW");

        jdbcTemplate.update(
                "INSERT INTO clinlims.inventory_lot (id, fhir_uuid, inventory_item_id, lot_number, barcode, "
                        + "expiration_date, receipt_date, initial_quantity, current_quantity, qc_status, status, version, last_updated) "
                        + "VALUES (?, ?::uuid, ?, ?, ?, TIMESTAMP '2020-01-01 00:00:00', TIMESTAMP '2019-01-01 00:00:00', 5.0, 5.0, 'PASSED', 'ACTIVE', 0, NOW())",
                LOT_EXPIRED_ID, UUID.randomUUID().toString(), ITEM_ID, "LOT-3530-EXP", "BC-3530-EXP");

        session = new MockHttpSession();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
    }

    @After
    public void tearDown() {
        cleanSeedData();
    }

    private void cleanSeedData() {
        jdbcTemplate.update("DELETE FROM clinlims.inventory_usage WHERE lot_id IN (?, ?, ?) OR analysis_id = ?",
                LOT_OLDER_ID, LOT_NEWER_ID, LOT_EXPIRED_ID, ANALYSIS_ID);
        jdbcTemplate.update("DELETE FROM clinlims.inventory_transaction WHERE lot_id IN (?, ?, ?)", LOT_OLDER_ID,
                LOT_NEWER_ID, LOT_EXPIRED_ID);
        jdbcTemplate.update("DELETE FROM clinlims.inventory_lot WHERE id IN (?, ?, ?)", LOT_OLDER_ID, LOT_NEWER_ID,
                LOT_EXPIRED_ID);
        jdbcTemplate.update("DELETE FROM clinlims.inventory_item WHERE id = ?", ITEM_ID);
    }

    @Test
    public void searchAndFifoLots_returnLotAndNameMatchesWithOldestFirstOrdering() throws Exception {
        mockMvc.perform(get("/rest/inventory/reagents/search").param("q", "LOT-3530-OLD").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].matchType").value("LOT"))
                .andExpect(jsonPath("$[0].lotId").value((int) LOT_OLDER_ID))
                .andExpect(jsonPath("$[0].lotNumber").value("LOT-3530-OLD"))
                .andExpect(jsonPath("$[0].reagentName").value("Glucose Hexokinase 3530"))
                .andExpect(jsonPath("$[0].selectable").value(true));

        mockMvc.perform(get("/rest/inventory/reagents/search").param("q", "Glucose Hexokinase 3530").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].matchType").value("REAGENT"))
                .andExpect(jsonPath("$[0].reagentId").value((int) ITEM_ID))
                .andExpect(jsonPath("$[0].activeLotCount").value(2));

        mockMvc.perform(get("/rest/inventory/reagents/{reagentId}/lots/fifo", ITEM_ID).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].lotNumber").value("LOT-3530-EXP"))
                .andExpect(jsonPath("$[0].expired").value(true)).andExpect(jsonPath("$[0].selectable").value(false))
                .andExpect(jsonPath("$[1].lotNumber").value("LOT-3530-OLD"))
                .andExpect(jsonPath("$[1].fifoSuggested").value(true))
                .andExpect(jsonPath("$[1].selectable").value(true))
                .andExpect(jsonPath("$[2].lotNumber").value("LOT-3530-NEW"))
                .andExpect(jsonPath("$[2].fifoSuggested").value(false));
    }

    @Test
    public void recordEvent_decrementsAtomically_andReturns409WhenExceedingRemaining() throws Exception {
        String validPayload = String.format(
                "{\"reagentLotId\":%d,\"quantityUsed\":2.5,\"unit\":\"mL\",\"sourceType\":\"RESULT_ENTRY\",\"sourceAnalysisId\":%d,\"sourceTestId\":\"101\"}",
                LOT_OLDER_ID, ANALYSIS_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(validPayload)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.lotId").value((int) LOT_OLDER_ID))
                .andExpect(jsonPath("$.quantityUsed").value(2.5))
                .andExpect(jsonPath("$.sourceType").value("RESULT_ENTRY"))
                .andExpect(jsonPath("$.remainingQuantity").value(7.5));

        String overConsumePayload = String.format(
                "{\"reagentLotId\":%d,\"quantityUsed\":50.0,\"unit\":\"mL\",\"sourceType\":\"RESULT_ENTRY\",\"sourceAnalysisId\":%d,\"sourceTestId\":\"101\"}",
                LOT_OLDER_ID, ANALYSIS_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(overConsumePayload)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVENTORY_LOT_INSUFFICIENT_QUANTITY"))
                .andExpect(jsonPath("$.lotNumber").value("LOT-3530-OLD"))
                .andExpect(jsonPath("$.remainingQuantity").value(7.5))
                .andExpect(jsonPath("$.reconcileUrl").value(containsString("/inventory?lotId=" + LOT_OLDER_ID)));

        Double dbRemaining = jdbcTemplate.queryForObject(
                "SELECT current_quantity FROM clinlims.inventory_lot WHERE id = ?", Double.class, LOT_OLDER_ID);
        assertEquals(Double.valueOf(7.5), dbRemaining);
    }

    @Test
    public void reconcileAndVoid_persistAuditTrailAndRestoreLotQuantity() throws Exception {
        String initialReconcile = String.format(
                "{\"analysisId\":%d,\"testResultId\":901,\"testId\":\"101\",\"entries\":[{\"reagentLotId\":%d,\"quantityUsed\":2.5,\"unit\":\"mL\"}]}",
                ANALYSIS_ID, LOT_OLDER_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(initialReconcile)).andExpect(status().isOk())
                .andExpect(jsonPath("$.errors.length()").value(0))
                .andExpect(jsonPath("$.recordedEvents.length()").value(1))
                .andExpect(jsonPath("$.recordedEvents[0].sourceType").value("RESULT_ENTRY"))
                .andExpect(jsonPath("$.activeEntries.length()").value(1))
                .andExpect(jsonPath("$.activeEntries[0].quantityUsed").value(2.5));

        String downwardEdit = String.format(
                "{\"analysisId\":%d,\"testResultId\":901,\"testId\":\"101\",\"entries\":[{\"reagentLotId\":%d,\"quantityUsed\":1.0,\"unit\":\"mL\"}]}",
                ANALYSIS_ID, LOT_OLDER_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(downwardEdit)).andExpect(status().isOk())
                .andExpect(jsonPath("$.errors.length()").value(0))
                .andExpect(jsonPath("$.recordedEvents.length()").value(1))
                .andExpect(jsonPath("$.recordedEvents[0].sourceType").value("RESULT_EDIT"))
                .andExpect(jsonPath("$.recordedEvents[0].quantityUsed").value(-1.5))
                .andExpect(jsonPath("$.activeEntries[0].quantityUsed").value(1.0));

        String voidPayload = String.format("{\"analysisId\":%d,\"testResultId\":901,\"testId\":\"101\"}", ANALYSIS_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/void").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(voidPayload)).andExpect(status().isOk())
                .andExpect(jsonPath("$.credits.length()").value(1))
                .andExpect(jsonPath("$.credits[0].sourceType").value("RESULT_VOID"))
                .andExpect(jsonPath("$.credits[0].quantityUsed").value(-1.0));

        mockMvc.perform(
                get("/rest/inventory/reagent-consumption-events/analysis/{analysisId}", ANALYSIS_ID).session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activeEntries.length()").value(0))
                .andExpect(jsonPath("$.events.length()").value(3));

        Double dbRemaining = jdbcTemplate.queryForObject(
                "SELECT current_quantity FROM clinlims.inventory_lot WHERE id = ?", Double.class, LOT_OLDER_ID);
        assertEquals(Double.valueOf(10.0), dbRemaining);
    }

    @Test
    public void reconcileWithEmptyEntries_creditsAllPriorUsageAndRestoresLot() throws Exception {
        String initialReconcile = String.format(
                "{\"analysisId\":%d,\"testResultId\":901,\"testId\":\"101\",\"entries\":[{\"reagentLotId\":%d,\"quantityUsed\":2.5,\"unit\":\"mL\"}]}",
                ANALYSIS_ID, LOT_OLDER_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(initialReconcile)).andExpect(status().isOk())
                .andExpect(jsonPath("$.activeEntries.length()").value(1));

        String removeAllEntries = String
                .format("{\"analysisId\":%d,\"testResultId\":901,\"testId\":\"101\",\"entries\":[]}", ANALYSIS_ID);

        mockMvc.perform(post("/rest/inventory/reagent-consumption-events/reconcile-result").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(removeAllEntries)).andExpect(status().isOk())
                .andExpect(jsonPath("$.errors.length()").value(0))
                .andExpect(jsonPath("$.recordedEvents.length()").value(1))
                .andExpect(jsonPath("$.recordedEvents[0].sourceType").value("RESULT_EDIT"))
                .andExpect(jsonPath("$.recordedEvents[0].quantityUsed").value(-2.5))
                .andExpect(jsonPath("$.activeEntries.length()").value(0));

        Double dbRemaining = jdbcTemplate.queryForObject(
                "SELECT current_quantity FROM clinlims.inventory_lot WHERE id = ?", Double.class, LOT_OLDER_ID);
        assertEquals(Double.valueOf(10.0), dbRemaining);
    }

    @Test
    public void concurrentReconcileAndConcurrentVoid_serializePerAnalysisWithoutDoubleBookingOrOverCredit()
            throws Exception {
        reagentConsumptionService.reconcileAnalysisUsage(
                new ReconcileRequest(ANALYSIS_ID, 901L, "101", List.of(new ReagentEntryInput(LOT_OLDER_ID, 2.0, "mL"))),
                TEST_SYS_USER_ID);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch startReconcile = new CountDownLatch(1);
            List<Future<?>> reconcileFutures = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                reconcileFutures.add(pool.submit(() -> {
                    startReconcile.await();
                    return reagentConsumptionService.reconcileAnalysisUsage(new ReconcileRequest(ANALYSIS_ID, 901L,
                            "101", List.of(new ReagentEntryInput(LOT_OLDER_ID, 3.0, "mL"))), TEST_SYS_USER_ID);
                }));
            }
            startReconcile.countDown();
            for (Future<?> f : reconcileFutures) {
                f.get();
            }

            Double afterReconcile = jdbcTemplate.queryForObject(
                    "SELECT current_quantity FROM clinlims.inventory_lot WHERE id = ?", Double.class, LOT_OLDER_ID);
            assertEquals(Double.valueOf(7.0), afterReconcile);

            CountDownLatch startVoid = new CountDownLatch(1);
            List<Future<List<UsageEventSummary>>> voidFutures = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                voidFutures.add(pool.submit(() -> {
                    startVoid.await();
                    return reagentConsumptionService.voidForAnalysis(ANALYSIS_ID, 901L, "101", TEST_SYS_USER_ID);
                }));
            }
            startVoid.countDown();
            int totalVoidCredits = 0;
            for (Future<List<UsageEventSummary>> f : voidFutures) {
                totalVoidCredits += f.get().size();
            }
            assertEquals(1, totalVoidCredits);

            Double afterVoid = jdbcTemplate.queryForObject(
                    "SELECT current_quantity FROM clinlims.inventory_lot WHERE id = ?", Double.class, LOT_OLDER_ID);
            assertEquals(Double.valueOf(10.0), afterVoid);
        } finally {
            pool.shutdownNow();
        }
    }
}
