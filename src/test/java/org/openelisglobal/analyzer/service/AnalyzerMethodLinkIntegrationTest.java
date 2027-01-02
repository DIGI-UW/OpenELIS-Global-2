package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analyzer.AnalyzerTestProfileCatalog;
import org.openelisglobal.analyzer.dao.AnalyzerDAO;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingOrigin;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingState;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.rest.DisplayListController;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.method.service.MethodCatalogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * #3481: the methods analyzers bring to the tests their mappings cover, through
 * the real endpoints and database.
 */
public class AnalyzerMethodLinkIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String ANALYZERS = "/rest/analyzer/analyzers/";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String GLUCOSE = "98301";
    private static final String UREA = "98302";
    private static final String SODIUM = "98303";
    private static final String UNCOVERED = "98304";
    private static final List<String> TESTS = List.of(GLUCOSE, UREA, SODIUM, UNCOVERED);

    @Autowired
    private AnalyzerDAO analyzerDAO;
    @Autowired
    private AnalyzerMappingService mappingService;
    @Autowired
    private AnalyzerInstanceService instances;
    @Autowired
    private AnalyzerMethodLinkService linkService;
    @Autowired
    private MethodCatalogService methodCatalog;
    @Autowired
    private DisplayListService displayLists;

    private final List<String> analyzers = new ArrayList<>();
    private final Map<Object, List<String>> committedAtRefresh = new HashMap<>();
    private Set<Long> methodsBefore;

    @Before
    public void createTests() {
        // The shared test context mocks the cached lists, so what a refresh would read
        // is taken on a connection that sees only committed rows.
        committedAtRefresh.clear();
        doAnswer(refresh -> committedAtRefresh.put(refresh.getArgument(0),
                CompletableFuture.supplyAsync(() -> jdbcTemplate.queryForList(
                        "SELECT plugin_id || ' ' || is_active FROM clinlims.method" + " WHERE plugin_id IS NOT NULL",
                        String.class)).get(30, TimeUnit.SECONDS)))
                .when(displayLists).refreshList(any());
        methodsBefore = new TreeSet<>(jdbcTemplate.queryForList("SELECT id FROM clinlims.method", Long.class));
        for (String id : TESTS) {
            jdbcTemplate.update(
                    "INSERT INTO clinlims.test (id, name, description, is_active, guid, domain, orderable,"
                            + " lastupdated) VALUES (?, ?, ?, 'Y', ?, 'CLINICAL', true, NOW())",
                    Long.valueOf(id), "Method link IT " + id, "Method link IT " + id, UUID.randomUUID().toString());
        }
    }

    @After
    public void deleteRows() {
        for (String analyzerId : analyzers) {
            deleteAnalyzerRows(Long.valueOf(analyzerId));
        }
        for (String id : TESTS) {
            jdbcTemplate.update("DELETE FROM clinlims.test_method_range WHERE test_id = ?", Long.valueOf(id));
            jdbcTemplate.update("DELETE FROM clinlims.test_method WHERE test_id = ?", Long.valueOf(id));
            jdbcTemplate.update("DELETE FROM clinlims.test WHERE id = ?", Long.valueOf(id));
        }
        for (Long id : jdbcTemplate.queryForList("SELECT id FROM clinlims.method", Long.class)) {
            if (!methodsBefore.contains(id)) {
                jdbcTemplate.update("DELETE FROM clinlims.method WHERE id = ?", id);
            }
        }
        reset(displayLists);
    }

    private void deleteAnalyzerRows(Long id) {
        jdbcTemplate.update("UPDATE clinlims.analyzer SET mapping_id = NULL WHERE id = ?", id);
        String mappingIds = "(SELECT id FROM clinlims.analyzer_mapping WHERE analyzer_id = ?)";
        jdbcTemplate.update("DELETE FROM clinlims.analyzer_mapping_confirmation WHERE mapping_id IN " + mappingIds, id);
        jdbcTemplate.update("DELETE FROM clinlims.analyzer_mapping_result WHERE mapping_id IN " + mappingIds, id);
        jdbcTemplate.update("DELETE FROM clinlims.analyzer_mapping_test WHERE mapping_id IN " + mappingIds, id);
        jdbcTemplate.update("UPDATE clinlims.analyzer_mapping SET supersedes_mapping_id = NULL WHERE analyzer_id = ?",
                id);
        jdbcTemplate.update("DELETE FROM clinlims.analyzer_mapping WHERE analyzer_id = ?", id);
        jdbcTemplate.update("DELETE FROM clinlims.analyzer WHERE id = ?", id);
    }

    // ── what the tests do ────────────────────────────────────────────────────

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));
        return mockMvc.perform(request.sessionAttr(IActionConstants.USER_SESSION_DATA, user)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** An analyzer whose first mapping, with nothing decided, is in force. */
    private String analyzer(String name, String profileId) {
        Analyzer analyzer = new Analyzer();
        analyzer.ensureFhirUuid();
        analyzer.setName(name);
        analyzer.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        analyzer.setActive(false);
        analyzer.setTestUnitIds(List.of());
        analyzer.setSysUserId(TEST_SYS_USER_ID);
        analyzerDAO.insert(analyzer);
        analyzers.add(analyzer.getId());
        putInForce(analyzer.getId(), mappingService.assignProfile(analyzer, profileId, 1, TEST_SYS_USER_ID));
        return analyzer.getId();
    }

    private String analyzer(String name) {
        return analyzer(name, AnalyzerTestProfileCatalog.MODEL_PROFILE_ID);
    }

    private void putInForce(String analyzerId, AnalyzerMappingSnapshot mapping) {
        jdbcTemplate.update("UPDATE clinlims.analyzer SET mapping_id = ? WHERE id = ?",
                Long.valueOf(mapping.mapping().getId()), Long.valueOf(analyzerId));
    }

    /** Saves a mapping revision that binds the codes and leaves out every other. */
    private AnalyzerMappingSnapshot map(String analyzerId, Map<String, String> testByCode, Set<String> assaysOff) {
        AnalyzerMappingDraft latest = AnalyzerMappingDraft
                .of(mappingService.findLatestByAnalyzerId(analyzerId).orElseThrow());
        List<AnalyzerMappingTestDraft> tests = latest.tests().stream().map(row -> {
            String testId = testByCode.get(row.sourceRowKey());
            Boolean enabled = assaysOff.contains(row.sourceRowKey()) ? Boolean.FALSE : null;
            return new AnalyzerMappingTestDraft(row.sourceRowKey(),
                    testId == null ? AnalyzerMappingState.EXCLUDED : AnalyzerMappingState.BOUND, testId, null, null,
                    AnalyzerMappingOrigin.OVERRIDE, row.subIdentity(), null, enabled);
        }).toList();
        return mappingService.appendRevision(analyzerDAO.get(analyzerId).orElseThrow(),
                new AnalyzerMappingDraft(tests, List.of()), TEST_SYS_USER_ID);
    }

    private void confirm(String analyzerId, AnalyzerMappingSnapshot mapping) throws Exception {
        ObjectNode body = JSON.createObjectNode().put("baseMappingFingerprint",
                mapping.mapping().getMappingFingerprint());
        var confirmed = body.putArray("confirmedRows");
        var excluded = body.putArray("excludedRows");
        mapping.tests()
                .forEach(row -> (row.getMappingState() == AnalyzerMappingState.BOUND ? confirmed : excluded).addObject()
                        .put("sourceRowKey", row.getId().getSourceRowKey())
                        .put("subIdentity", row.getId().getSubIdentity()));
        send(post(ANALYZERS + analyzerId + "/mapping/confirm"), body.toString()).andExpect(status().isOk());
    }

    private ResultActions apply(String analyzerId, AnalyzerMappingSnapshot mapping) throws Exception {
        return send(put(ANALYZERS + analyzerId + "/mapping/apply"),
                JSON.createObjectNode().put("mappingId", mapping.mapping().getId())
                        .put("revision", mapping.mapping().getRevisionNumber())
                        .put("mappingFingerprint", mapping.mapping().getMappingFingerprint()).toString());
    }

    private AnalyzerMappingSnapshot use(String analyzerId, Map<String, String> testByCode, String... assaysOff)
            throws Exception {
        AnalyzerMappingSnapshot mapping = map(analyzerId, testByCode, Set.of(assaysOff));
        confirm(analyzerId, mapping);
        apply(analyzerId, mapping).andExpect(status().isOk());
        return mapping;
    }

    private String modelMethod() {
        List<String> ids = jdbcTemplate.queryForList("SELECT id FROM clinlims.method WHERE plugin_id = ?", String.class,
                AnalyzerTestProfileCatalog.MODEL.toLowerCase());
        assertEquals("one method per model", 1, ids.size());
        return ids.get(0);
    }

    private int modelMethods() {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM clinlims.method WHERE plugin_id IS NOT NULL",
                Integer.class);
    }

    private boolean isActive(String methodId) {
        return "Y".equals(jdbcTemplate.queryForObject("SELECT is_active FROM clinlims.method WHERE id = ?",
                String.class, Long.valueOf(methodId)));
    }

    /** Asserts that both cached method lists were last read with the method so. */
    private void assertListsReadWithModelMethod(String isActive) {
        List<String> expected = List.of(AnalyzerTestProfileCatalog.MODEL.toLowerCase() + " " + isActive);
        assertEquals(Map.of(DisplayListService.ListType.METHODS, expected, DisplayListService.ListType.METHODS_INACTIVE,
                expected), committedAtRefresh);
    }

    /** The test's active links as method, source and analyzer. */
    private List<String> links(String testId) {
        return jdbcTemplate.queryForList(
                "SELECT concat_ws(' ', method_id, source, analyzer_id) FROM clinlims.test_method"
                        + " WHERE test_id = ? AND is_active = 'Y' ORDER BY method_id",
                String.class, Long.valueOf(testId));
    }

    private String auto(String analyzerId) {
        return modelMethod() + " ANALYZER_AUTO " + analyzerId;
    }

    /** The choices endpoint; the shared test context leaves its controller out. */
    private DisplayListController.MethodsForTestResponse resultMethods(String testId) {
        return webApplicationContext.getAutowireCapableBeanFactory().createBean(DisplayListController.class)
                .getMethodsForTest(testId);
    }

    private String linkId(String testId, String methodId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM clinlims.test_method WHERE test_id = ? AND method_id = ? AND is_active = 'Y'",
                String.class, Long.valueOf(testId), Long.valueOf(methodId));
    }

    private int history(String table, String id) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM clinlims.history h JOIN clinlims.reference_tables t ON t.id = h.reference_table"
                        + " WHERE t.name ILIKE ? AND coalesce(h.reference_key, h.reference_id::text) = ? AND h.sys_user_id = ?",
                Integer.class, table, id, Long.valueOf(TEST_SYS_USER_ID));
    }

    private String ownMethod(String name, String code) {
        return methodCatalog.createUserMethod(name, null, code, true, TEST_SYS_USER_ID).getId();
    }

    private ResultActions link(String testId, String methodId, boolean isDefault) throws Exception {
        return send(post("/rest/test/" + testId + "/methods"), JSON.createObjectNode().put("methodId", methodId)
                .put("isDefault", isDefault).put("effectiveDate", "2026-12-31").toString());
    }

    private List<String> choices(String testId) {
        return resultMethods(testId).methods.stream().map(IdValuePair::getId).toList();
    }

    // ── Apply and Confirm ────────────────────────────────────────────────────

    @Test
    public void applyLinksTheModelsMethodToTheTestsTheAnalyzerRuns() throws Exception {
        String analyzer = analyzer("Bench 1");
        AnalyzerMappingSnapshot mapping = map(analyzer, Map.of("ADOPT-A", GLUCOSE, "ADOPT-D", UREA), Set.of("ADOPT-D"));
        confirm(analyzer, mapping);
        assertEquals("a newer revision changes nothing until it is applied", 0, modelMethods());

        apply(analyzer, mapping).andExpect(status().isOk());

        String method = modelMethod();
        assertEquals(List.of(auto(analyzer)), links(GLUCOSE));
        assertEquals("its assay is off", List.of(), links(UREA));
        String link = linkId(GLUCOSE, method);
        assertEquals("false", jdbcTemplate
                .queryForObject("SELECT is_default::text FROM clinlims.test_method WHERE id = ?", String.class, link));
        assertTrue(isActive(method));
        assertListsReadWithModelMethod("Y");
        assertEquals("the new link is audited under the user who applied", 1, history("TEST_METHOD", link));
        int methodHistory = history("METHOD", method);

        apply(analyzer, mapping).andExpect(status().isOk());

        assertEquals("applying again keeps the same link", link, linkId(GLUCOSE, method));
        assertEquals(1, history("TEST_METHOD", link));
        assertEquals(methodHistory, history("METHOD", method));
    }

    @Test
    public void aTestTheMappingDropsLosesItsLinkAndRange() throws Exception {
        String analyzer = analyzer("Bench 1");
        use(analyzer, Map.of("ADOPT-A", GLUCOSE, "ADOPT-D", UREA));
        String method = modelMethod();
        String dropped = linkId(GLUCOSE, method);
        jdbcTemplate.update("INSERT INTO clinlims.test_method_range (id, test_id, method_id) VALUES ('m3481-a', ?, ?)",
                Long.valueOf(GLUCOSE), Long.valueOf(method));
        jdbcTemplate.update("INSERT INTO clinlims.test_method_range (id, test_id, method_id) VALUES ('m3481-b', ?, ?)",
                Long.valueOf(UREA), Long.valueOf(method));

        use(analyzer, Map.of("ADOPT-D", UREA));

        assertEquals(List.of(), links(GLUCOSE));
        assertEquals(List.of(auto(analyzer)), links(UREA));
        assertEquals(List.of("m3481-b"), jdbcTemplate.queryForList(
                "SELECT id FROM clinlims.test_method_range WHERE method_id = ?", String.class, Long.valueOf(method)));
        assertEquals("added, then removed", 2, history("TEST_METHOD", dropped));
        assertTrue("another test still uses it", isActive(method));

        use(analyzer, Map.of());

        assertEquals(List.of(), links(UREA));
        assertFalse("nothing uses it", isActive(method));
        assertListsReadWithModelMethod("N");

        use(analyzer, Map.of("ADOPT-A", SODIUM));

        assertEquals(List.of(auto(analyzer)), links(SODIUM));
        assertTrue("the next link turns the same method on", isActive(method));
    }

    @Test
    public void turningAnAssayOffKeepsItsLink() throws Exception {
        String analyzer = analyzer("Bench 1");
        use(analyzer, Map.of("ADOPT-A", GLUCOSE));

        use(analyzer, Map.of("ADOPT-A", GLUCOSE), "ADOPT-A");

        assertEquals(List.of(auto(analyzer)), links(GLUCOSE));
    }

    @Test
    public void confirmingTheMappingInForceLinksAtOnce() throws Exception {
        String analyzer = analyzer("Bench 1");
        AnalyzerMappingSnapshot mapping = map(analyzer, Map.of("ADOPT-A", GLUCOSE), Set.of());
        putInForce(analyzer, mapping);

        confirm(analyzer, mapping);

        assertEquals(List.of(auto(analyzer)), links(GLUCOSE));
    }

    @Test
    public void twoAnalyzersOfAModelShareItsMethodUntilTheLastOneLeaves() throws Exception {
        String first = analyzer("Bench 1");
        String second = analyzer("Bench 2");
        use(first, Map.of("ADOPT-A", GLUCOSE));
        String link = linkId(GLUCOSE, modelMethod());
        use(second, Map.of("ADOPT-A", GLUCOSE));
        assertEquals("one link for both", List.of(auto(first)), links(GLUCOSE));

        use(first, Map.of("ADOPT-D", UREA));

        assertEquals("the other analyzer keeps it", List.of(auto(second)), links(GLUCOSE));
        assertEquals(link, linkId(GLUCOSE, modelMethod()));

        send(delete(ANALYZERS + second), "").andExpect(status().is2xxSuccessful());

        assertEquals("a deleted analyzer leaves no link", List.of(), links(GLUCOSE));
        assertEquals(List.of(auto(first)), links(UREA));
        assertTrue(isActive(modelMethod()));
    }

    @Test
    public void anAnalyzerSetUpWithAnotherProfileGivesUpItsOldLinksOnApply() throws Exception {
        String analyzer = analyzer("Bench 1");
        use(analyzer, Map.of("ADOPT-A", GLUCOSE));
        mappingService.assignProfile(analyzerDAO.get(analyzer).orElseThrow(),
                AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID, 1, TEST_SYS_USER_ID);
        assertEquals("a new profile alone removes nothing", 1, links(GLUCOSE).size());

        use(analyzer, Map.of("ADOPT-A", UREA));

        assertEquals("its profile names no model", List.of(), links(UREA));
        assertEquals(List.of(), links(GLUCOSE));
    }

    @Test
    public void aLabsOwnMethodWithTheModelsNameIsLinkedAndStaysOff() throws Exception {
        String own = ownMethod(AnalyzerTestProfileCatalog.MODEL, "OWN-1");
        jdbcTemplate.update("UPDATE clinlims.method SET is_active = 'N' WHERE id = ?", Long.valueOf(own));
        String analyzer = analyzer("Bench 1");

        use(analyzer, Map.of("ADOPT-A", GLUCOSE));

        assertEquals(own, modelMethod());
        assertEquals(List.of(own + " ANALYZER_AUTO " + analyzer), links(GLUCOSE));
        assertFalse("the lab turned it off", isActive(own));
    }

    @Test
    public void aLinkAUserMadeIsNeverChanged() throws Exception {
        String own = ownMethod(AnalyzerTestProfileCatalog.MODEL, "OWN-1");
        link(GLUCOSE, own, true).andExpect(status().isCreated());
        String analyzer = analyzer("Bench 1");

        use(analyzer, Map.of("ADOPT-A", GLUCOSE));
        assertEquals(List.of(own + " USER_ADDED"), links(GLUCOSE));

        use(analyzer, Map.of());
        assertEquals(List.of(own + " USER_ADDED"), links(GLUCOSE));
    }

    // ── older analyzers and failures ─────────────────────────────────────────

    @Test
    public void anOlderAnalyzerGetsItsMethodWhenItsMappingIsAppliedAgain() throws Exception {
        String analyzer = analyzer("Bench 1");
        AnalyzerMappingSnapshot mapping = map(analyzer, Map.of("ADOPT-A", GLUCOSE), Set.of());
        jdbcTemplate.update("UPDATE clinlims.analyzer_mapping SET model = NULL WHERE analyzer_id = ?",
                Long.valueOf(analyzer));
        putInForce(analyzer, mapping);
        confirm(analyzer, mapping);
        assertEquals("Confirm does not ask the Bridge", 0, modelMethods());

        apply(analyzer, mapping).andExpect(status().isOk());

        assertEquals(List.of(auto(analyzer)), links(GLUCOSE));
        assertEquals(AnalyzerTestProfileCatalog.MODEL,
                jdbcTemplate.queryForObject("SELECT model FROM clinlims.analyzer_mapping WHERE id = ?", String.class,
                        Long.valueOf(mapping.mapping().getId())));
    }

    @Test
    public void anUnreachableBridgeLeavesAnOlderAnalyzerWithoutAMethodButApplies() throws Exception {
        String analyzer = analyzer("Bench 1");
        AnalyzerMappingSnapshot mapping = map(analyzer, Map.of("ADOPT-A", GLUCOSE), Set.of());
        confirm(analyzer, mapping);
        jdbcTemplate.update("UPDATE clinlims.analyzer_mapping SET model = NULL WHERE analyzer_id = ?",
                Long.valueOf(analyzer));
        BridgeProfileCatalogService unreachable = mock(BridgeProfileCatalogService.class);
        when(unreachable.remote(anyString())).thenReturn(unreachable);
        when(unreachable.getProfile(anyString(), anyInt()))
                .thenThrow(new BridgeProfileCatalogException("the Bridge does not answer"));
        Object target = AopTestUtils.getUltimateTargetObject(mappingService);
        String field = java.util.Arrays.stream(target.getClass().getDeclaredFields())
                .filter(candidate -> candidate.getType() == BridgeProfileCatalogService.class).findFirst().orElseThrow()
                .getName();
        Object real = ReflectionTestUtils.getField(target, field);
        ReflectionTestUtils.setField(target, field, unreachable);
        try {
            apply(analyzer, mapping).andExpect(status().isOk());
        } finally {
            ReflectionTestUtils.setField(target, field, real);
        }

        assertEquals(0, modelMethods());
        assertEquals(mapping.mapping().getId(), jdbcTemplate.queryForObject(
                "SELECT mapping_id FROM clinlims.analyzer WHERE id = ?", String.class, Long.valueOf(analyzer)));
    }

    @Test
    public void aBridgeFailureDuringApplyUndoesTheLinksAndTheNewMethod() throws Exception {
        String analyzer = analyzer("Bench 1");
        AnalyzerMappingSnapshot mapping = map(analyzer, Map.of("ADOPT-A", GLUCOSE), Set.of());
        confirm(analyzer, mapping);
        jdbcTemplate.update("UPDATE clinlims.analyzer SET bridge_connection_id = 'method-link-it' WHERE id = ?",
                Long.valueOf(analyzer));
        BridgeAnalyzerConnectionClient failing = mock(BridgeAnalyzerConnectionClient.class);
        when(failing.getConnection(anyString()))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));
        Object target = AopTestUtils.getUltimateTargetObject(instances);
        Object real = ReflectionTestUtils.getField(target, "bridgeClient");
        ReflectionTestUtils.setField(target, "bridgeClient", failing);
        try {
            assertTrue(apply(analyzer, mapping).andReturn().getResponse().getStatus() >= 400);
        } finally {
            ReflectionTestUtils.setField(target, "bridgeClient", real);
        }

        assertEquals(0, modelMethods());
        assertEquals(List.of(), links(GLUCOSE));
    }

    @Test
    public void twoAnalyzersOfANewModelAppliedAtOnceEndWithOneMethodAndOneLink() throws Exception {
        List<String> both = List.of(analyzer("Bench 1"), analyzer("Bench 2"));
        for (String analyzer : both) {
            AnalyzerMappingSnapshot mapping = map(analyzer, Map.of("ADOPT-A", GLUCOSE), Set.of());
            confirm(analyzer, mapping);
            putInForce(analyzer, mapping);
        }
        CyclicBarrier together = new CyclicBarrier(2);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        List<Future<Throwable>> runs = new ArrayList<>();
        try {
            for (String analyzer : both) {
                runs.add(threads.submit(() -> {
                    together.await(10, TimeUnit.SECONDS);
                    try {
                        linkService.sync(analyzer, TEST_SYS_USER_ID);
                        return null;
                    } catch (RuntimeException refused) {
                        return refused;
                    }
                }));
            }
            for (int i = 0; i < runs.size(); i++) {
                Throwable refused = runs.get(i).get(60, TimeUnit.SECONDS);
                if (refused != null) {
                    assertTrue(refused.toString(), refused instanceof AnalyzerRequestException);
                    assertEquals("analyzer.mapping.error.methodTaken",
                            ((AnalyzerRequestException) refused).messageKey());
                    linkService.sync(both.get(i), TEST_SYS_USER_ID);
                }
            }
        } finally {
            threads.shutdownNow();
        }

        assertEquals(1, modelMethods());
        assertEquals(1, links(GLUCOSE).size());
    }

    // ── what an administrator can change ─────────────────────────────────────

    @Test
    public void onlyATestTheAnalyzerCoversCanGetItsMethod() throws Exception {
        String analyzer = analyzer("Bench 1");
        use(analyzer, Map.of("ADOPT-A", GLUCOSE, "ADOPT-D", UREA), "ADOPT-D");
        String method = modelMethod();

        link(UNCOVERED, method, false).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("ANALYZER_NOT_MAPPED"));
        assertEquals(List.of(), links(UNCOVERED));

        link(UREA, method, true).andExpect(status().isCreated()).andExpect(jsonPath("$.source").value("ANALYZER_AUTO"))
                .andExpect(jsonPath("$.analyzers[0].id").value(analyzer))
                .andExpect(jsonPath("$.analyzers[0].name").value("Bench 1"));
        assertEquals(List.of(auto(analyzer)), links(UREA));

        send(patch("/rest/test/" + UREA + "/methods/" + linkId(UREA, method)),
                "{\"isDefault\":false,\"effectiveDate\":\"2026-12-30\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("ANALYZER_AUTO"));
    }

    @Test
    public void aLinkAnAnalyzerInUseNeedsStaysUntilTheAnalyzerIsRetired() throws Exception {
        String analyzer = analyzer("Bench 1");
        use(analyzer, Map.of("ADOPT-A", GLUCOSE));
        String method = modelMethod();
        String link = "/rest/test/" + GLUCOSE + "/methods/" + linkId(GLUCOSE, method);

        send(delete(link), "").andExpect(status().isConflict())
                .andExpect(jsonPath("$.reason").value("ANALYZER_MAPPING_REQUIRED"));
        assertEquals(List.of(auto(analyzer)), links(GLUCOSE));

        send(post(ANALYZERS + analyzer + "/retire"), "").andExpect(status().is2xxSuccessful());
        assertEquals("retiring removes nothing", List.of(auto(analyzer)), links(GLUCOSE));
        send(delete(link), "").andExpect(status().isNoContent());
        assertEquals(List.of(), links(GLUCOSE));
        assertFalse("its last link is gone", isActive(method));
        assertListsReadWithModelMethod("N");

        send(post(ANALYZERS + analyzer + "/restore"), "").andExpect(status().is2xxSuccessful());
        assertEquals("a restored analyzer gets its links back", List.of(auto(analyzer)), links(GLUCOSE));
        assertTrue(isActive(method));
    }

    @Test
    public void anAnalyzerWhoseModelIsUnknownCountsAsCoveringItsTests() throws Exception {
        String known = analyzer("Bench 1");
        use(known, Map.of("ADOPT-A", GLUCOSE));
        String unknown = analyzer("Old bench");
        use(unknown, Map.of("ADOPT-A", UREA));
        jdbcTemplate.update("UPDATE clinlims.analyzer_mapping SET model = NULL WHERE analyzer_id = ?",
                Long.valueOf(unknown));
        String method = modelMethod();
        send(delete("/rest/test/" + UREA + "/methods/" + linkId(UREA, method)), "").andExpect(status().isConflict());
        jdbcTemplate.update("UPDATE clinlims.test_method SET is_active = 'N' WHERE test_id = ?", Long.valueOf(UREA));

        link(UREA, method, false).andExpect(status().isCreated());

        assertEquals(List.of(auto(unknown)), links(UREA));
    }

    @Test
    public void copyingATestsMethodsLeavesOutAnalyzerMethods() throws Exception {
        String own = ownMethod("Own assay", "OWN-1");
        link(GLUCOSE, own, false).andExpect(status().isCreated());
        use(analyzer("Bench 1"), Map.of("ADOPT-A", GLUCOSE));

        send(post("/rest/test/" + UNCOVERED + "/methods/copyFrom/" + GLUCOSE), "{}")
                .andExpect(status().is2xxSuccessful());

        assertEquals(List.of(own + " USER_ADDED"), links(UNCOVERED));
    }

    @Test
    public void anAnalyzerMethodCannotBeChangedOrDeletedByHand() throws Exception {
        use(analyzer("Bench 1"), Map.of("ADOPT-A", GLUCOSE));
        String method = modelMethod();
        String url = "/rest/method-catalog/" + method;

        for (MockHttpServletRequestBuilder request : List.of(patch(url), delete(url))) {
            send(request, "{\"nameEnglish\":\"Mine\"}").andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.reason").value("METHOD_READ_ONLY"));
        }
        String rename = "{\"methodId\":\"" + method + "\",\"nameEnglish\":\"Mine\",\"nameFrench\":\"Mien\"}";
        send(post("/rest/MethodRenameEntry"), rename).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("METHOD_READ_ONLY"));
        send(post("/MethodRenameEntry").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("methodId", method)
                .param("nameEnglish", "Mine").param("nameFrench", "Mien"), "").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("METHOD_READ_ONLY"));

        assertEquals(AnalyzerTestProfileCatalog.MODEL,
                jdbcTemplate.queryForObject(
                        "SELECT v.value FROM clinlims.method m JOIN clinlims.localization_value v"
                                + " ON v.localization_id = m.name_localization_id AND v.locale = 'en' WHERE m.id = ?",
                        String.class, Long.valueOf(method)));
    }

    // ── lists ────────────────────────────────────────────────────────────────

    @Test
    public void theMethodListsNameAMethodsAnalyzersAndFilterByThem() throws Exception {
        String second = analyzer("bench B");
        String first = analyzer("Bench A");
        String other = analyzer("Bench C", AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID);
        use(second, Map.of("ADOPT-A", GLUCOSE));
        use(first, Map.of("ADOPT-D", UREA));
        String method = modelMethod();

        send(get("/rest/method-catalog").param("analyzerId", first), "").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(method))
                .andExpect(jsonPath("$[0].source").value("PLUGIN")).andExpect(jsonPath("$[0].linkedTestCount").value(2))
                .andExpect(jsonPath("$[0].analyzers.length()").value(2))
                .andExpect(jsonPath("$[0].analyzers[0].name").value("Bench A"))
                .andExpect(jsonPath("$[0].analyzers[1].id").value(second));
        send(get("/rest/method-catalog").param("analyzerId", other), "").andExpect(jsonPath("$.length()").value(0));
        send(get("/rest/method-catalog").param("source", "PLUGIN"), "").andExpect(jsonPath("$.length()").value(1));

        send(get("/rest/test/" + UREA + "/methods"), "").andExpect(jsonPath("$[0].analyzers.length()").value(1))
                .andExpect(jsonPath("$[0].analyzers[0].id").value(first));
    }

    @Test
    public void analyzerLinksDoNotLimitWhatAResultCanHave() throws Exception {
        String own = ownMethod("Own assay", "OWN-1");
        String unlinked = ownMethod("Unlinked assay", "OWN-2");
        use(analyzer("Bench 1"), Map.of("ADOPT-A", GLUCOSE));
        String method = modelMethod();

        List<String> onlyAnalyzer = choices(GLUCOSE);
        assertTrue(onlyAnalyzer.containsAll(List.of(own, unlinked, method)));
        assertFalse("not run by the analyzer", choices(UNCOVERED).contains(method));
        assertTrue(choices(UNCOVERED).containsAll(List.of(own, unlinked)));
        assertNull(resultMethods(GLUCOSE).defaultMethodId);

        send(patch("/rest/test/" + GLUCOSE + "/methods/" + linkId(GLUCOSE, method)),
                "{\"isDefault\":true,\"effectiveDate\":\"2026-12-31\"}").andExpect(status().isOk());
        assertEquals("a user made it the default", method, resultMethods(GLUCOSE).defaultMethodId);

        link(GLUCOSE, own, false).andExpect(status().isCreated());
        List<String> limited = choices(GLUCOSE);
        assertTrue(limited.containsAll(List.of(own, method)));
        assertFalse("a user's link limits the list", limited.contains(unlinked));
    }

    @Test
    public void anUnconfirmedMappingInForceChangesNothing() {
        String analyzer = analyzer("Bench 1");
        putInForce(analyzer, map(analyzer, Map.of("ADOPT-A", GLUCOSE), Set.of()));

        linkService.sync(analyzer, TEST_SYS_USER_ID);

        assertEquals(0, modelMethods());
        assertThrows(IllegalArgumentException.class, () -> linkService.sync("-1", TEST_SYS_USER_ID));
    }
}
