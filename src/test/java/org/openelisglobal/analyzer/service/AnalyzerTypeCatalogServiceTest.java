package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyzer.dao.AnalyzerMappingDAO;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMapping;
import org.openelisglobal.terminology.Coding;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;

@RunWith(MockitoJUnitRunner.class)
public class AnalyzerTypeCatalogServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private AnalyzerMappingConfirmationService confirmationService;

    @Mock
    private BridgeProfileCatalogService bridgeCatalogService;

    @Mock
    private AnalyzerMappingDAO mappingDAO;

    @Mock
    private AnalyzerMappingCatalogService mappingCatalogService;

    @Mock
    private TestResultService testResultService;

    @Mock
    private AnalyzerMappingService mappingService;

    private AnalyzerTypeCatalogService service;

    @Test
    public void catalogReadsLocalTestsOnceForManyConfirmedAnalyzersAndRefreshesOnNextRequest() throws Exception {
        var confirmations = mock(org.openelisglobal.analyzer.dao.AnalyzerMappingConfirmationDAO.class);
        var realConfirmationService = new AnalyzerMappingConfirmationServiceImpl(confirmations,
                mock(org.openelisglobal.audittrail.dao.AuditTrailService.class),
                mock(org.openelisglobal.systemuser.service.SystemUserService.class), mappingCatalogService);
        service = new AnalyzerTypeCatalogServiceImpl(bridgeCatalogService, mappingDAO,
                new AnalyzerMappingDefaults(mappingCatalogService, testResultService), mappingCatalogService,
                realConfirmationService, mappingService);
        var analyzers = new java.util.ArrayList<Analyzer>();
        for (int i = 0; i < 30; i++) {
            Analyzer analyzer = analyzer("catalog-" + i, "Catalog bench " + i, 3, 1);
            AnalyzerMapping mapping = analyzer.getMapping();
            mapping.setId("mapping-" + i);
            mapping.setAnalyzer(analyzer);
            mapping.setMappingFingerprint("sha256:" + "a".repeat(64));
            mapping.setProfileFingerprint("sha256:" + "b".repeat(64));
            var row = new org.openelisglobal.analyzer.valueholder.AnalyzerMappingTest();
            row.setId(new org.openelisglobal.analyzer.valueholder.AnalyzerMappingTestPK(mapping.getId(), "WBC"));
            row.setMappingState(org.openelisglobal.analyzer.valueholder.AnalyzerMappingState.BOUND);
            row.setTestId("100");
            var snapshot = new AnalyzerMappingSnapshot(mapping, List.of(row), List.of());
            var confirmation = new org.openelisglobal.analyzer.valueholder.AnalyzerMappingConfirmation();
            confirmation.setMapping(mapping);
            confirmation.setProfileId(mapping.getProfileId());
            confirmation.setMappingFingerprint(mapping.getMappingFingerprint());
            confirmation.setConfirmedBy("17");
            confirmation.setConfirmedAt(java.sql.Timestamp.from(java.time.Instant.parse("2026-11-01T12:00:00Z")));
            confirmation.setAuditEventId("audit-" + i);
            confirmation.setConfirmedRowsJson("[{\"sourceRowKey\":\"WBC\",\"rawValue\":null,\"subIdentity\":\"\"}]");
            confirmation.setExcludedRowsJson("[]");
            when(confirmations.findByMappingId(mapping.getId())).thenReturn(Optional.of(confirmation));
            when(mappingService.findById(mapping.getId())).thenReturn(Optional.of(snapshot));
            analyzers.add(analyzer);
        }
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(analyzers);
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());

        var first = service.getCatalog().types().get(0);
        assertEquals(30, first.affectedAnalyzers().size());
        assertTrue(first.affectedAnalyzers().stream()
                .allMatch(AnalyzerTypeCatalogView.AffectedAnalyzer::mappingConfirmed));
        verify(mappingCatalogService, times(1)).searchActiveTests(null);

        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of());
        var refreshed = service.getCatalog().types().get(0);
        assertTrue(refreshed.affectedAnalyzers().stream()
                .noneMatch(AnalyzerTypeCatalogView.AffectedAnalyzer::mappingConfirmed));
        assertEquals(0, refreshed.testMappings().mapped());
        verify(mappingCatalogService, times(2)).searchActiveTests(null);
    }

    @Before
    public void setUp() {
        org.mockito.Mockito.lenient().when(bridgeCatalogService.isConfigured()).thenReturn(true);
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of(activeTest("100")));
        when(mappingCatalogService.getActiveResultOptions("100")).thenReturn(answers());
        when(testResultService.getActiveTestResultsByTest("100")).thenReturn(List.of(numericResult()));
        service = new AnalyzerTypeCatalogServiceImpl(bridgeCatalogService, mappingDAO,
                new AnalyzerMappingDefaults(mappingCatalogService, testResultService), mappingCatalogService,
                confirmationService, mappingService);
    }

    /**
     * OGC-1594: with no Bridge address there are no types to offer, and the page
     * says so; it used to answer 502 as if the Bridge had failed.
     */
    @Test
    public void withoutABridgeAddressTheCatalogIsEmptyAndSaysSo() {
        when(bridgeCatalogService.isConfigured()).thenReturn(false);

        AnalyzerTypeCatalogView result = service.getCatalog();

        assertEquals(false, result.bridgeConfigured());
        assertEquals(0, result.summary().total());
        assertEquals(List.of(), result.types());
        org.mockito.Mockito.verify(bridgeCatalogService, org.mockito.Mockito.never()).getCatalog();
    }

    /**
     * A Bridge that is not paired holds the types but cannot be asked for them
     * yet: the catalog is empty and says it is not paired, where it answered 502.
     */
    @Test
    public void withAnUnpairedBridgeTheCatalogIsEmptyAndSaysSo() {
        when(bridgeCatalogService.getCatalog()).thenThrow(BridgeProfileCatalogException
                .notPaired(new BridgeHttpClient.BridgeNotPairedException()));

        AnalyzerTypeCatalogView result = service.getCatalog();

        assertEquals(true, result.bridgeConfigured());
        assertEquals(false, result.bridgePaired());
        assertEquals(0, result.summary().total());
        assertEquals(List.of(), result.types());
    }

    @Test
    public void anUnreachableBridgeStillFailsTheCatalog() {
        when(bridgeCatalogService.getCatalog())
                .thenThrow(new BridgeProfileCatalogException("Bridge profile catalog request failed"));

        org.junit.Assert.assertThrows(BridgeProfileCatalogException.class, () -> service.getCatalog());
    }

    @Test
    public void getCatalogComposesPortableMetadataWithLocalUsageAndHonestCompleteness() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(
                List.of(analyzer("501", "Hematology - Main Lab", 3, 2), analyzer("502", "Hematology - Night Bench", 2, 1),
                        analyzer("503", "Hematology - Reference Lab", 1, 1)));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());

        AnalyzerTypeCatalogView result = service.getCatalog();

        assertEquals(true, result.bridgeConfigured());
        assertEquals(true, result.bridgePaired());
        assertEquals("1.0", result.schemaVersion());
        assertEquals(2, result.summary().total());
        assertEquals(1, result.summary().inUse());
        assertEquals(0, result.summary().needsAttention());
        assertEquals(1, result.summary().deactivated());

        AnalyzerTypeCatalogView.TypeSummary active = result.types().get(0);
        assertEquals("site.mock-hematology", active.profileId());
        assertEquals(3, active.revision());
        assertEquals("Mock Hematology", active.displayName());
        assertEquals("OpenELIS", active.manufacturer());
        assertEquals("Mock H", active.model());
        assertEquals("SHIPPED", active.source());
        assertEquals("ACTIVE", active.status());
        assertEquals("ASTM", active.protocol());
        JsonNode serializedActive = objectMapper.valueToTree(active);
        assertEquals("LIS2-A2", serializedActive.path("protocolVersion").asText());
        assertEquals("BOTH", serializedActive.path("communicationMode").asText());
        assertFalse(serializedActive.has("instanceDefaults"));
        assertFalse("A type no longer owns a mapping", serializedActive.has("mappingId"));
        assertEquals(2, active.testMappings().total());
        assertEquals(2, active.testMappings().mapped());
        assertEquals("COMPLETE", active.testMappings().state());
        assertEquals(2, active.resultMappings().total());
        assertEquals(2, active.resultMappings().mapped());
        assertEquals("COMPLETE", active.resultMappings().state());
        assertEquals(3L, active.usedBy());
        assertEquals(List.of("Hematology - Main Lab", "Hematology - Night Bench", "Hematology - Reference Lab"),
                active.affectedAnalyzers().stream().map(AnalyzerTypeCatalogView.AffectedAnalyzer::name).toList());
        assertEquals(List.of(false, true, true), active.affectedAnalyzers().stream()
                .map(AnalyzerTypeCatalogView.AffectedAnalyzer::newerProfileRevision).toList());
        assertEquals(List.of(false, false, false), active.affectedAnalyzers().stream()
                .map(AnalyzerTypeCatalogView.AffectedAnalyzer::newerMappingRevision).toList());
        assertEquals(List.of(3, 2, 1), active.affectedAnalyzers().stream()
                .map(AnalyzerTypeCatalogView.AffectedAnalyzer::pinnedProfileRevision).toList());
        assertEquals(List.of(2, 1, 1), active.affectedAnalyzers().stream()
                .map(AnalyzerTypeCatalogView.AffectedAnalyzer::pinnedMappingRevision).toList());
        assertEquals("READY", active.readiness());

        AnalyzerTypeCatalogView.TypeSummary inactive = result.types().get(1);
        assertEquals("site.retired-file", inactive.profileId());
        assertEquals("SITE", inactive.source());
        assertEquals("INACTIVE", inactive.status());
        assertEquals("DEACTIVATED", inactive.readiness());
        assertEquals("site.file-base", inactive.parentProfileId());
        assertEquals(Integer.valueOf(1), inactive.parentRevision());
        assertEquals("NOT_APPLICABLE", inactive.resultMappings().state());
        assertNull(active.parentProfileId());
    }

    @Test
    public void getCatalogKeepsRowsTheCatalogCannotResolveVisibleAsIncompleteAttention() throws Exception {
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of(activeTest("100", "6690-2")));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology"))
                .thenReturn(List.of(analyzer("501", "Hematology - Main Lab", 3, 1)));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());

        AnalyzerTypeCatalogView result = service.getCatalog();

        AnalyzerTypeCatalogView.TypeSummary active = result.types().get(0);
        assertEquals(1, result.summary().needsAttention());
        assertEquals(1, active.testMappings().mapped());
        assertEquals(2, active.testMappings().total());
        assertEquals("INCOMPLETE", active.testMappings().state());
        assertEquals(0, active.resultMappings().mapped());
        assertEquals(2, active.resultMappings().total());
        assertEquals("NOT_STARTED", active.resultMappings().state());
        assertEquals("NEEDS_LOCAL_MAPPING", active.readiness());
    }

    @Test
    public void getCatalogShowsTheProfilesTheBridgeSetAside() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(List.of());
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        BridgeProfileCatalog loaded = catalog();
        List<BridgeProfileCatalog.CatalogIssue> issues = List
                .of(new BridgeProfileCatalog.CatalogIssue("file [/app/analyzer-profiles/broken.json]", "Unexpected character"));
        when(bridgeCatalogService.getCatalog()).thenReturn(new BridgeProfileCatalog(loaded.schemaVersion(),
                loaded.catalogFingerprint(), loaded.profiles(), issues));
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of());

        AnalyzerTypeCatalogView view = service.getCatalog();

        assertEquals(2, view.types().size());
        assertEquals(issues, view.issues());
    }

    @Test
    public void getCatalogTreatsAProfileWithNoActiveTestsAsNotStarted() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology"))
                .thenReturn(List.of(analyzer("501", "Hematology - Main Lab", 3, 1)));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of());

        AnalyzerTypeCatalogView.TypeSummary active = service.getCatalog().types().get(0);

        assertEquals("NOT_STARTED", active.testMappings().state());
        assertEquals("NOT_STARTED", active.resultMappings().state());
        assertEquals("NEEDS_LOCAL_MAPPING", active.readiness());
    }

    @Test
    public void getCatalogTreatsATestThatCannotHoldTheProfilesAnswersAsIncomplete() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology"))
                .thenReturn(List.of(analyzer("501", "Hematology - Main Lab", 3, 1)));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());
        when(mappingCatalogService.getActiveResultOptions("100")).thenReturn(List.of());

        AnalyzerTypeCatalogView.TypeSummary active = service.getCatalog().types().get(0);

        assertEquals("INCOMPLETE", active.testMappings().state());
        assertEquals("NOT_STARTED", active.resultMappings().state());
        assertEquals("NEEDS_LOCAL_MAPPING", active.readiness());
    }

    @Test
    public void getCatalogDoesNotChooseBetweenTwoActiveTestsWithTheSameLoinc() throws Exception {
        when(mappingCatalogService.searchActiveTests(null))
                .thenReturn(List.of(activeTest("100"), activeTest("101")));
        when(mappingCatalogService.getActiveResultOptions("101")).thenReturn(answers());
        when(testResultService.getActiveTestResultsByTest("101")).thenReturn(List.of(numericResult()));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(List.of());
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());

        AnalyzerTypeCatalogView.TypeSummary active = service.getCatalog().types().get(0);

        assertEquals("NOT_STARTED", active.testMappings().state());
        assertEquals("NEEDS_LOCAL_MAPPING", active.readiness());
    }

    @Test
    public void getTypeComposesTheExactRequestedRevisionInsteadOfTheLatestRevision() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology"))
                .thenReturn(List.of(analyzer("501", "Hematology - Main Lab", 2, 1)));
        BridgeProfileCatalog.ProfileRevision revision = profileRevision(2, "Mock Hematology revision 2");
        when(bridgeCatalogService.getProfile("site.mock-hematology", 2)).thenReturn(revision);

        AnalyzerTypeCatalogView.TypeSummary result = service.getType("site.mock-hematology", 2, null);

        assertEquals("site.mock-hematology", result.profileId());
        assertEquals(2, result.revision());
        assertEquals("Mock Hematology revision 2", result.displayName());
        assertEquals("LIS2-A2", result.protocolVersion());
        assertEquals(1L, result.usedBy());
        assertEquals("Hematology - Main Lab", result.affectedAnalyzers().get(0).name());
        assertFalse(result.affectedAnalyzers().get(0).newerProfileRevision());
    }

    @Test
    public void aTypeOnALabBridgeIsReadFromThatBridgeAndCountsOnlyItsAnalyzers() throws Exception {
        Analyzer central = analyzer("501", "Hematology - Main Lab", 2, 1);
        Analyzer lab = analyzer("502", "Hematology - Lab East", 2, 1);
        lab.setBridgeId("2");
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(List.of(central, lab));
        BridgeProfileCatalogService labCatalog = org.mockito.Mockito.mock(BridgeProfileCatalogService.class);
        when(bridgeCatalogService.remote("2")).thenReturn(labCatalog);
        when(labCatalog.getProfile("site.mock-hematology", 2))
                .thenReturn(profileRevision(2, "Mock Hematology on Lab East"));

        AnalyzerTypeCatalogView.TypeSummary result = service.getType("site.mock-hematology", 2, "2");

        assertEquals("Mock Hematology on Lab East", result.displayName());
        assertEquals(1L, result.usedBy());
        assertEquals("Hematology - Lab East", result.affectedAnalyzers().get(0).name());
    }

    @Test
    public void aSavedRevisionNewerThanTheOneInForceIsReportedForVerification() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology"))
                .thenReturn(List.of(analyzer("501", "Hematology - Main Lab", 2, 1)));
        when(mappingDAO.findLatestByAnalyzerId("501")).thenReturn(Optional.of(mapping(2, 2)));
        when(bridgeCatalogService.getProfile("site.mock-hematology", 2))
                .thenReturn(profileRevision(2, "Mock Hematology revision 2"));

        AnalyzerTypeCatalogView.AffectedAnalyzer result = service.getType("site.mock-hematology", 2, null)
                .affectedAnalyzers().get(0);

        assertTrue(result.newerMappingRevision());
        assertFalse(result.newerProfileRevision());
    }

    @Test
    public void aSavedAdoptionOfThisRevisionAwaitsVerificationInsteadOfOfferingAdoptionAgain() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology"))
                .thenReturn(List.of(analyzer("501", "Hematology - Main Lab", 1, 1)));
        when(mappingDAO.findLatestByAnalyzerId("501")).thenReturn(Optional.of(mapping(2, 2)));
        when(bridgeCatalogService.getProfile("site.mock-hematology", 2))
                .thenReturn(profileRevision(2, "Mock Hematology revision 2"));

        AnalyzerTypeCatalogView.AffectedAnalyzer result = service.getType("site.mock-hematology", 2, null)
                .affectedAnalyzers().get(0);

        assertTrue(result.newerMappingRevision());
        assertFalse("revision 2 is already adopted and saved", result.newerProfileRevision());
    }

    @Test
    public void aTestsPartsCountOnBothSidesOfTheMappedFigures() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-panel")).thenReturn(List.of());
        JsonNode profile = objectMapper.readTree(
                """
                        {
                          "schemaVersion":"1.0",
                          "profileMeta":{"id":"site.mock-panel","version":"1.0.0","displayName":"Mock Panel","confidence":"VALIDATED"},
                          "protocol":{"name":"ASTM","version":"LIS2-A2"},
                          "default_test_mappings":[
                            {"test_code":"FLAG","loinc":"58410-2","result_type":"qualitative","values":["POS","NEG"],
                             "value_codes":{"POS":[{"system":"http://loinc.org","code":"LA6576-8"}],"NEG":[{"system":"http://loinc.org","code":"LA6577-6"}]},
                             "components":[
                               {"code":"CALL","label":"Call","result_type":"qualitative","sub_identity":"CALL","values":["POS","NEG"],
                                "value_codes":{"POS":[{"system":"http://loinc.org","code":"LA6576-8"}],"NEG":[{"system":"http://loinc.org","code":"LA6577-6"}]}},
                               {"code":"CALL Ct","label":"Call Ct","result_type":"quantitative","sub_identity":"CALL&Ct"}
                             ]}
                          ],
                          "catalog":{"revision":1,"revisionFingerprint":"sha256:4444444444444444444444444444444444444444444444444444444444444444","source":"SHIPPED","status":"ACTIVE"}
                        }
                        """);
        when(bridgeCatalogService.getProfile("site.mock-panel", 1)).thenReturn(new BridgeProfileCatalog.ProfileRevision(
                profile, objectMapper.createObjectNode().put("action", "CREATED")));

        AnalyzerTypeCatalogView.TypeSummary result = service.getType("site.mock-panel", 1, null);

        assertEquals("the test and each of its parts is a record to map", 3, result.testMappings().total());
        assertTrue(result.testMappings().mapped() <= result.testMappings().total());
        assertEquals("the test's answers and its part's answers", 4, result.resultMappings().total());
        assertTrue(result.resultMappings().mapped() <= result.resultMappings().total());
    }

    @Test
    public void eachAnalyzerOnTheTypeSaysWhetherItsMappingIsConfirmedAndCurrent() throws Exception {
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of(activeTest("100")));
        Analyzer confirmed = analyzer("501", "Hematology - Main Lab", 3, 1);
        confirmed.getMapping().setId("mapping-501");
        Analyzer behind = analyzer("502", "Hematology - Annex", 3, 1);
        behind.getMapping().setId("mapping-502");
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(List.of(confirmed, behind));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());
        var current = new AnalyzerMappingSnapshot(confirmed.getMapping(), List.of(), List.of());
        var stale = new AnalyzerMappingSnapshot(behind.getMapping(), List.of(), List.of());
        when(mappingService.findById("mapping-501")).thenReturn(Optional.of(current));
        when(mappingService.findById("mapping-502")).thenReturn(Optional.of(stale));
        var approval = new org.openelisglobal.analyzer.valueholder.AnalyzerMappingConfirmation();
        when(confirmationService.assessCurrent(org.mockito.ArgumentMatchers.eq(current), org.mockito.ArgumentMatchers.any(AnalyzerMappingCatalogState.class))).thenReturn(AnalyzerMappingVerificationAssessment.current(approval));
        when(confirmationService.assessCurrent(org.mockito.ArgumentMatchers.eq(stale), org.mockito.ArgumentMatchers.any(AnalyzerMappingCatalogState.class))).thenReturn(new AnalyzerMappingVerificationAssessment(false, approval));

        AnalyzerTypeCatalogView.TypeSummary type = service.getCatalog().types().get(0);

        assertTrue(type.affectedAnalyzers().get(0).mappingConfirmed());
        assertFalse(type.affectedAnalyzers().get(1).mappingConfirmed());
    }

    @Test
    public void localApprovalDoesNotFetchHistoricalBridgeProfiles() throws Exception {
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of(activeTest("100")));
        List<Analyzer> analyzers = List.of(analyzer("501", "Main", 3, 1), analyzer("502", "Annex", 3, 1),
                analyzer("503", "Night", 2, 1), analyzer("504", "Outreach", 2, 1));
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-hematology")).thenReturn(analyzers);
        when(mappingDAO.findAnalyzersInForceOnProfile("site.retired-file")).thenReturn(List.of());
        when(bridgeCatalogService.getCatalog()).thenReturn(catalog());

        service.getCatalog();

        org.mockito.Mockito.verify(bridgeCatalogService, org.mockito.Mockito.never())
                .getProfile("site.mock-hematology", 3);
        org.mockito.Mockito.verify(bridgeCatalogService, org.mockito.Mockito.never()).getProfile("site.mock-hematology", 2);
    }

    @Test
    public void codesTheProfileExcludesByDefaultCountAsDecidedAndTheTypeIsReady() throws Exception {
        when(mappingDAO.findAnalyzersInForceOnProfile("site.mock-epicenter")).thenReturn(List.of());
        when(mappingCatalogService.searchActiveTests(null)).thenReturn(List.of(activeTest("100", "58410-2")));
        when(mappingCatalogService.getActiveResultOptions("100")).thenReturn(answers());
        JsonNode profile = objectMapper.readTree(
                """
                        {
                          "schemaVersion":"1.0",
                          "profileMeta":{"id":"site.mock-epicenter","version":"1.0.0","displayName":"Mock EpiCenter","confidence":"VALIDATED"},
                          "protocol":{"name":"ASTM","version":"LIS2-A2"},
                          "default_test_mappings":[
                            {"test_code":"GROWTH","loinc":"58410-2","result_type":"qualitative","values":["POS","NEG","IN PROGRESS"],
                             "value_codes":{"POS":[{"system":"http://loinc.org","code":"LA6576-8"}],"NEG":[{"system":"http://loinc.org","code":"LA6577-6"}]},
                             "value_defaults":{"IN PROGRESS":"EXCLUDED"}},
                            {"test_code":"AMK","loinc":"18860-7","result_type":"text","default":"EXCLUDED"}
                          ],
                          "catalog":{"revision":1,"revisionFingerprint":"sha256:5555555555555555555555555555555555555555555555555555555555555555","source":"SHIPPED","status":"ACTIVE"}
                        }
                        """);
        when(bridgeCatalogService.getProfile("site.mock-epicenter", 1)).thenReturn(
                new BridgeProfileCatalog.ProfileRevision(profile, objectMapper.createObjectNode().put("action", "CREATED")));

        AnalyzerTypeCatalogView.TypeSummary result = service.getType("site.mock-epicenter", 1, null);

        assertEquals(1, result.testMappings().mapped());
        assertEquals(1, result.testMappings().excluded());
        assertEquals(2, result.testMappings().total());
        assertEquals("COMPLETE", result.testMappings().state());
        assertEquals(2, result.resultMappings().mapped());
        assertEquals(1, result.resultMappings().excluded());
        assertEquals("COMPLETE", result.resultMappings().state());
        assertEquals("READY", result.readiness());
    }

    private static AnalyzerMapping mapping(int revisionNumber, int profileRevision) {
        AnalyzerMapping mapping = new AnalyzerMapping();
        mapping.setRevisionNumber(revisionNumber);
        mapping.setProfileRevision(profileRevision);
        return mapping;
    }

    private static TestResult numericResult() {
        TestResult numeric = new TestResult();
        numeric.setTestResultType("N");
        return numeric;
    }

    private static AnalyzerMappingCatalogService.TestOption activeTest(String id) {
        return activeTest(id, "6690-2", "58410-2");
    }

    private static AnalyzerMappingCatalogService.TestOption activeTest(String id, String... loincCodes) {
        return new AnalyzerMappingCatalogService.TestOption(id, "Mock active Test " + id, "MOCK",
                java.util.Arrays.stream(loincCodes).map(Coding::loinc).toList());
    }

    private static List<AnalyzerMappingCatalogService.ResultOption> answers() {
        return List.of(new AnalyzerMappingCatalogService.ResultOption("200", "POS", "Positive", loinc("LA6576-8")),
                new AnalyzerMappingCatalogService.ResultOption("201", "NEG", "Negative", loinc("LA6577-6")));
    }

    private static Analyzer analyzer(String id, String name, int profileRevision, int mappingRevision) {
        AnalyzerMapping inForce = new AnalyzerMapping();
        inForce.setProfileId("site.mock-hematology");
        inForce.setProfileRevision(profileRevision);
        inForce.setRevisionNumber(mappingRevision);
        Analyzer analyzer = new Analyzer();
        analyzer.setId(id);
        analyzer.setName(name);
        analyzer.setActive(true);
        analyzer.setMapping(inForce);
        return analyzer;
    }

    private BridgeProfileCatalog catalog() throws Exception {
        JsonNode active = objectMapper.readTree(
                """
                        {
                          "schemaVersion":"1.0",
                          "profileMeta":{"id":"site.mock-hematology","version":"1.0.0","displayName":"Mock Hematology","confidence":"VALIDATED"},
                          "manufacturer":"OpenELIS",
                          "model":"Mock H",
                          "protocol":{"name":"ASTM","version":"LIS2-A2"},
                          "communication":{"mode":"BOTH","supports_lis_initiated":true},
                          "default_test_mappings":[
                            {"test_code":"WBC","loinc":"6690-2","result_type":"quantitative"},
                            {"test_code":"FLAG","loinc":"58410-2","result_type":"qualitative","values":["POS","NEG"],"value_codes":{"POS":[{"system":"http://loinc.org","code":"LA6576-8"}],"NEG":[{"system":"http://loinc.org","code":"LA6577-6"}]}}
                          ],
                          "configDefaults":{"connectionRole":"SERVER","transport":"TCP/IP","port":9100,"aggregationMode":"PER_MESSAGE"},
                          "catalog":{
                            "revision":3,
                            "revisionFingerprint":"sha256:1111111111111111111111111111111111111111111111111111111111111111",
                            "source":"SHIPPED",
                            "status":"ACTIVE"
                          }
                        }
                        """);
        JsonNode inactive = objectMapper.readTree(
                """
                        {
                          "schemaVersion":"1.0",
                          "profileMeta":{"id":"site.retired-file","version":"2.0.0","displayName":"Retired File Analyzer","confidence":"HIGH"},
                          "protocol":{"name":"FILE","format":"XLSX"},
                          "default_test_mappings":[{"test_code":"RESULT","loinc":"94500-6","result_type":"quantitative"}],
                          "catalog":{
                            "revision":2,
                            "revisionFingerprint":"sha256:2222222222222222222222222222222222222222222222222222222222222222",
                            "source":"SITE",
                            "status":"INACTIVE",
                            "lineage":{"parentProfileId":"site.file-base","parentRevision":1}
                          }
                        }
                        """);
        JsonNode publication = objectMapper.createObjectNode().put("action", "CREATED");
        return new BridgeProfileCatalog("1.0",
                "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                List.of(new BridgeProfileCatalog.ProfileRevision(active, publication),
                        new BridgeProfileCatalog.ProfileRevision(inactive, publication)));
    }

    private BridgeProfileCatalog.ProfileRevision profileRevision(int revision, String displayName) throws Exception {
        JsonNode profile = objectMapper.readTree(
                """
                        {
                          "schemaVersion":"1.0",
                          "profileMeta":{"id":"site.mock-hematology","version":"1.0.0","displayName":"%s","confidence":"VALIDATED"},
                          "manufacturer":"OpenELIS",
                          "model":"Mock H",
                          "protocol":{"name":"ASTM","version":"LIS2-A2"},
                          "communication":{"mode":"BOTH","supports_lis_initiated":true},
                          "default_test_mappings":[{"test_code":"WBC","loinc":"6690-2","result_type":"quantitative"}],
                          "configDefaults":{"connectionRole":"SERVER","transport":"TCP/IP","port":9200,"aggregationMode":"PER_MESSAGE"},
                          "catalog":{
                            "revision":%d,
                            "revisionFingerprint":"sha256:3333333333333333333333333333333333333333333333333333333333333333",
                            "source":"SITE",
                            "status":"ACTIVE"
                          }
                        }
                        """
                        .formatted(displayName, revision));
        JsonNode publication = objectMapper
                .readTree("{\"action\":\"PUBLISHED\",\"actor\":\"17\",\"markedAt\":\"2026-08-18T12:00:00Z\"}");
        return new BridgeProfileCatalog.ProfileRevision(profile, publication);
    }

    private static List<Coding> loinc(String code) {
        return List.of(new Coding("http://loinc.org", code));
    }
}
