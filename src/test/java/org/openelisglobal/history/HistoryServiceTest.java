package org.openelisglobal.history;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.audittrail.valueholder.History;
import org.openelisglobal.history.service.HistoryService;
import org.openelisglobal.security.DaemonAuthenticationToken;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.context.SecurityContextHolder;

public class HistoryServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    private HistoryService historyService;

    @Autowired
    @Qualifier("daemonSysUserId")
    private String daemonSysUserId;

    @PersistenceContext
    private EntityManager entityManager;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/history.xml");
    }

    @Test
    public void insert_validHistory_shouldInsertRecord() {
        History newHistory = new History();
        newHistory.setSysUserId("1");
        newHistory.setReferenceId("11111");
        newHistory.setReferenceTable("5");
        newHistory.setTimestamp(Timestamp.from(Instant.now()));
        newHistory.setActivity("I");
        newHistory.setChanges("Test insert".getBytes());

        String insertedId = historyService.insert(newHistory);

        Assert.assertNotNull(insertedId);

        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("11111", "5");
        Assert.assertEquals(1, historyList.size());
    }

    @Test
    public void insert_missingSysUserId_isStampedFromContext() {
        // HistoryServiceImpl.insert bypasses super and writes straight to the DAO,
        // so the base guard must stamp sysUserId or the row lands unattributed.
        SecurityContextHolder.getContext().setAuthentication(new DaemonAuthenticationToken(daemonSysUserId));
        History history = new History();
        history.setReferenceId("56789");
        history.setReferenceTable("5");
        history.setTimestamp(Timestamp.from(Instant.now()));
        history.setActivity("I");
        history.setChanges("stamp test".getBytes());
        // deliberately no setSysUserId

        historyService.insert(history);

        List<History> persisted = historyService.getHistoryByRefIdAndRefTableId("56789", "5");
        Assert.assertEquals(1, persisted.size());
        Assert.assertEquals(daemonSysUserId, persisted.get(0).getSysUserId());
    }

    @Test
    public void updateHistory_shouldModifyAndReturnUpdatedRecord() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        Assert.assertFalse(historyList.isEmpty());

        History history = historyList.get(0);
        Timestamp newTimestamp = Timestamp.from(Instant.now());
        history.setTimestamp(newTimestamp);

        historyService.update(history);

        List<History> updatedHistoryList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        History updatedHistory = updatedHistoryList.get(0);

        Assert.assertNotNull(updatedHistory);
    }

    @Test
    public void update_validHistory_shouldUpdateRecord() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        Assert.assertFalse(historyList.isEmpty());

        History history = historyList.get(0);
        Timestamp newTimestamp = Timestamp.from(Instant.now());
        history.setTimestamp(newTimestamp);

        History updatedHistory = historyService.update(history);

        Assert.assertNotNull(updatedHistory);
        Assert.assertEquals(newTimestamp, updatedHistory.getTimestamp());
    }

    @Test
    public void update_historyWithNullLastupdated_shouldSetTimestampAndUpdate() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        Assert.assertEquals(2, historyList.size());

        History history = historyList.get(0);
        history.setLastupdated(null);
        historyService.update(history);
    }

    @Test
    public void update_historyWithLastupdated_shouldUpdateNormally() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "2");
        Assert.assertEquals(1, historyList.size());

        History history = historyList.get(0);
        Timestamp timestamp = Timestamp.from(Instant.now());
        history.setLastupdated(timestamp);
        history.setChanges("Updated changes".getBytes());

        // This triggers the non-null lastupdated branch
        historyService.update(history);
    }

    @Test(expected = IllegalArgumentException.class)
    public void deleteHistory_detachedEntity_shouldThrowException() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        History detachedHistory = historyList.get(0);

        entityManager.clear();
        historyService.delete(detachedHistory);
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_validInputs_shouldReturnRecords() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");

        Assert.assertFalse(historyList.isEmpty());
        Assert.assertEquals(2, historyList.size());
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_differentTableIds_shouldReturnCorrectRecords() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "2");

        Assert.assertFalse(historyList.isEmpty());
        Assert.assertEquals(1, historyList.size());
    }

    @Test
    public void getHistory_differentRefTables_shouldReturnCorrectCounts() {
        List<History> table1 = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        Assert.assertEquals(2, table1.size());

        List<History> table2 = historyService.getHistoryByRefIdAndRefTableId("67890", "2");
        Assert.assertEquals(1, table2.size());
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_shouldReturnSortedResults() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("67890", "1");
        Assert.assertFalse(historyList.isEmpty());

        for (int i = 1; i < historyList.size(); i++) {
            Timestamp previousTimestamp = historyList.get(i - 1).getTimestamp();
            Timestamp currentTimestamp = historyList.get(i).getTimestamp();
            Assert.assertTrue(previousTimestamp.compareTo(currentTimestamp) >= 0);
        }
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_existingData_shouldReturnRecords() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("99999", "99999");

        Assert.assertFalse(historyList.isEmpty());
        Assert.assertEquals(1, historyList.size());
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_noMatchingData_shouldReturnEmptyList() {
        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId("88888", "88888");

        Assert.assertTrue(historyList.isEmpty());
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_withHistoryObject_shouldReturnRecords() {
        History searchHistory = new History();
        searchHistory.setReferenceId("67890");
        searchHistory.setReferenceTable("1");

        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId(searchHistory);

        Assert.assertFalse(historyList.isEmpty());
        Assert.assertEquals(2, historyList.size());
    }

    @Test
    public void getHistoryByRefIdAndRefTableId_withHistoryObject_differentTable_shouldReturnCorrectRecords() {
        History searchHistory = new History();
        searchHistory.setReferenceId("67890");
        searchHistory.setReferenceTable("2");

        List<History> historyList = historyService.getHistoryByRefIdAndRefTableId(searchHistory);

        Assert.assertFalse(historyList.isEmpty());
        Assert.assertEquals(1, historyList.size());
    }

    @Test(expected = NumberFormatException.class)
    public void getHistoryByRefIdAndRefTableId_nonNumericTableId_isRejected() {
        historyService.getHistoryByRefIdAndRefTableId("nonexistent", "nonexistent");
    }

    @Test
    public void uuidReferencePersistsAndIsQueryableThroughEntityAndSystemHistory() {
        String referenceId = java.util.UUID.randomUUID().toString();
        History history = new History();
        history.setReferenceKey(referenceId);
        history.setReferenceTable("5");
        history.setSysUserId(TEST_SYS_USER_ID);
        history.setTimestamp(Timestamp.from(Instant.now()));
        history.setActivity("I");
        history.setChanges("UUID history".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String id = historyService.insert(history);

        History lookup = new History();
        lookup.setReferenceKey(referenceId);
        lookup.setReferenceTable("5");
        List<History> entityHistory = historyService.getHistoryByRefIdAndRefTableId(lookup);
        Assert.assertEquals(1, entityHistory.size());
        Assert.assertEquals(id, entityHistory.get(0).getId());
        Assert.assertEquals(referenceId, entityHistory.get(0).getReferenceKey());
        Assert.assertTrue(historyService.getHistoryByRefIdAndRefTableId(referenceId, "1").isEmpty());

        List<History> systemHistory = historyService.getSystemEventHistory(null, null, TEST_SYS_USER_ID, List.of("5"),
                "I", null, referenceId, 1, 10);
        Assert.assertEquals(List.of(id), systemHistory.stream().map(History::getId).toList());
        Assert.assertEquals(1L, historyService.getSystemEventHistoryCount(null, null, TEST_SYS_USER_ID, List.of("5"),
                "I", null, referenceId));
        Assert.assertEquals(0L, historyService.getSystemEventHistoryCount(null, null, TEST_SYS_USER_ID, List.of("1"),
                "I", null, referenceId));
    }

    private String insertHistoryRow(String refTableId, String refId, String refKey, Timestamp timestamp,
            String activity) {
        History history = new History();
        history.setReferenceTable(refTableId);
        history.setReferenceId(refId);
        history.setReferenceKey(refKey);
        history.setSysUserId(TEST_SYS_USER_ID);
        history.setTimestamp(timestamp);
        history.setActivity(activity);
        history.setChanges("target test".getBytes(StandardCharsets.UTF_8));
        return historyService.insert(history);
    }

    @Test
    public void getSystemEventHistory_targetsPagination_deterministicAcrossTiedTimestamps() {
        Timestamp t1 = Timestamp.from(Instant.parse("2026-06-01T10:00:00Z"));
        Timestamp t2 = Timestamp.from(Instant.parse("2026-06-01T11:00:00Z"));
        Timestamp t3 = Timestamp.from(Instant.parse("2026-06-01T12:00:00Z"));

        String idOldest = insertHistoryRow("91002", "6001", null, t1, "U");
        String idTie1 = insertHistoryRow("91001", "5001", null, t2, "U");
        String idTie2 = insertHistoryRow("91002", "6001", null, t2, "U");
        String idTie3 = insertHistoryRow("91001", "5001", null, t2, "U");
        String idNewest = insertHistoryRow("91002", "6001", null, t3, "U");

        // Distractor rows for another patient sharing timestamps and table IDs
        insertHistoryRow("91001", "5002", null, t2, "U");
        insertHistoryRow("91002", "6002", null, t3, "U");

        Map<String, String> targets = new LinkedHashMap<>();
        targets.put("91001", "5001");
        targets.put("91002", "6001");

        long total = historyService.getSystemEventHistoryCount(null, null, TEST_SYS_USER_ID, targets, "U", null);
        Assert.assertEquals(5L, total);

        List<String> tiedDescending = new ArrayList<>(List.of(idTie1, idTie2, idTie3));
        tiedDescending.sort((a, b) -> Integer.compare(Integer.parseInt(b), Integer.parseInt(a)));
        List<String> expectedOrder = List.of(idNewest, tiedDescending.get(0), tiedDescending.get(1),
                tiedDescending.get(2), idOldest);

        List<History> page1 = historyService.getSystemEventHistory(null, null, TEST_SYS_USER_ID, targets, "U", null, 1,
                2);
        List<History> page2 = historyService.getSystemEventHistory(null, null, TEST_SYS_USER_ID, targets, "U", null, 2,
                2);
        List<History> page3 = historyService.getSystemEventHistory(null, null, TEST_SYS_USER_ID, targets, "U", null, 3,
                2);
        List<History> page4 = historyService.getSystemEventHistory(null, null, TEST_SYS_USER_ID, targets, "U", null, 4,
                2);

        Assert.assertEquals(expectedOrder.subList(0, 2), page1.stream().map(History::getId).toList());
        Assert.assertEquals(expectedOrder.subList(2, 4), page2.stream().map(History::getId).toList());
        Assert.assertEquals(expectedOrder.subList(4, 5), page3.stream().map(History::getId).toList());
        Assert.assertTrue(page4.isEmpty());

        List<String> combined = new ArrayList<>();
        page1.forEach(h -> combined.add(h.getId()));
        page2.forEach(h -> combined.add(h.getId()));
        page3.forEach(h -> combined.add(h.getId()));
        Assert.assertEquals(5, new HashSet<>(combined).size());
        Assert.assertEquals(expectedOrder, combined);
    }

    @Test
    public void getSystemEventHistory_targetsWithSearchAndFilters_neverLeaksOtherPatient() {
        Timestamp t0 = Timestamp.from(Instant.parse("2026-06-01T09:00:00Z"));
        Timestamp t1 = Timestamp.from(Instant.parse("2026-06-01T10:00:00Z"));
        Timestamp t2 = Timestamp.from(Instant.parse("2026-06-01T11:00:00Z"));
        Timestamp t3 = Timestamp.from(Instant.parse("2026-06-01T12:00:00Z"));

        String matchNumeric = insertHistoryRow("91011", "7501", null, t2, "U");
        String matchUuid = insertHistoryRow("91013", null, "pat-uuid-7501", t2, "U");
        insertHistoryRow("91011", "7501", null, t2, "I");
        insertHistoryRow("91011", "7501", null, t0, "U");
        insertHistoryRow("91012", "8501", null, t2, "U");
        // Another patient whose referenceId also matches substring search "7501"
        String otherPatientRow = insertHistoryRow("91011", "75010", null, t2, "U");

        Map<String, String> targets = new LinkedHashMap<>();
        targets.put("91011", "7501");
        targets.put("91012", "8501");
        targets.put("91013", "pat-uuid-7501");

        long count = historyService.getSystemEventHistoryCount(t1, t3, TEST_SYS_USER_ID, targets, "U", "7501");
        List<History> results = historyService.getSystemEventHistory(t1, t3, TEST_SYS_USER_ID, targets, "U", "7501", 1,
                10);

        Assert.assertEquals(2L, count);
        Set<String> returnedIds = new HashSet<>(results.stream().map(History::getId).toList());
        Assert.assertEquals(Set.of(matchNumeric, matchUuid), returnedIds);
        Assert.assertFalse(returnedIds.contains(otherPatientRow));
    }

    @Test
    public void getSystemEventHistory_targetsInvalidOrEmptyGuards_shortCircuitWithoutError() {
        Map<String, String> invalidTargets = new LinkedHashMap<>();
        invalidTargets.put("not-an-int", "123");
        invalidTargets.put("91001", "999999999999999");
        invalidTargets.put("91002", "");

        Assert.assertTrue(historyService
                .getSystemEventHistory(null, null, null, (Map<String, String>) null, null, null, 1, 10).isEmpty());
        Assert.assertEquals(0L,
                historyService.getSystemEventHistoryCount(null, null, null, (Map<String, String>) null, null, null));

        Assert.assertTrue(historyService
                .getSystemEventHistory(null, null, null, Collections.emptyMap(), null, null, 1, 10).isEmpty());
        Assert.assertEquals(0L,
                historyService.getSystemEventHistoryCount(null, null, null, Collections.emptyMap(), null, null));

        Assert.assertTrue(
                historyService.getSystemEventHistory(null, null, null, invalidTargets, null, null, 1, 10).isEmpty());
        Assert.assertEquals(0L,
                historyService.getSystemEventHistoryCount(null, null, null, invalidTargets, null, null));

        Map<String, String> validTargets = Map.of("91001", "5001");
        Assert.assertTrue(historyService.getSystemEventHistory(null, null, "bad-user", validTargets, null, null, 1, 10)
                .isEmpty());
        Assert.assertEquals(0L,
                historyService.getSystemEventHistoryCount(null, null, "999999999999999", validTargets, null, null));
        Assert.assertTrue(historyService
                .getSystemEventHistory(null, null, null, validTargets, null, null, Integer.MAX_VALUE, 30).isEmpty());
    }
}
