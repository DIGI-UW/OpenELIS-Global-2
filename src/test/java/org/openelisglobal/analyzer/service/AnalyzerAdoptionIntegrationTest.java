package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyZeroInteractions;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Device;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.StringType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.analyzer.AnalyzerTestProfileCatalog;
import org.openelisglobal.analyzer.dao.AnalyzerDAO;
import org.openelisglobal.analyzer.form.AnalyzerInstanceRequest;
import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingOrigin;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingState;
import org.openelisglobal.analyzerimport.service.AnalyzerNormalizedResultImportService;
import org.openelisglobal.analyzerresults.service.AnalyzerResultsService;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Rule 7 through the real services: an analyzer on revision 1 adopts revision
 * 2, the operator confirms and applies it, and the analyzer keeps its identity
 * while OE2 and the Bridge both move to revision 2.
 */
public class AnalyzerAdoptionIntegrationTest extends BaseWebContextSensitiveTest {
    @Autowired
    private org.openelisglobal.analyzer.dao.AnalyzerBridgePairingDAO pairingDAO;
    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;
    private org.openelisglobal.analyzer.TestBridgeSender sender;

    @Before
    public void registerSender() {
        sender = new org.openelisglobal.analyzer.TestBridgeSender(pairingDAO, transactionManager);
    }

    @After
    public void removeSender() {
        if (sender != null)
            sender.close();
    }

    private static final String CONNECTION_ID = "bridge-connection-adoption";
    private static final String CONFIG_FINGERPRINT = "sha256:" + "c".repeat(64);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final FhirContext FHIR = FhirContext.forR4();
    private static final Path DELIVERY = Path.of("tools", "openelis-analyzer-bridge", "contracts", "analyzer", "v1",
            "fixtures", "normalized-unknown-test.fhir.json");
    private static final String EXTENSIONS = "https://openelis-global.org/fhir/StructureDefinition/";

    @Autowired
    private AnalyzerDAO analyzerDAO;
    @Autowired
    private AnalyzerMappingService mappingService;
    @Autowired
    private AnalyzerAdoptionService adoptionService;
    @Autowired
    private AnalyzerMappingConfirmationService confirmations;
    @Autowired
    private DataSource dataSource;

    @Autowired
    private AnalyzerResultsService results;
    @Autowired
    private AnalyzerInstanceService instances;
    @Autowired
    private AnalyzerActivationService activations;
    @Autowired
    private AnalyzerNormalizedResultImportService importService;

    private String analyzerId;
    private BridgeAnalyzerConnectionClient realBridge;
    /**
     * Active catalog tests of this class's own; other suites may leave the catalog
     * empty.
     */
    private final List<String> catalogTests = List.of("98201", "98202");

    @Before
    public void createCatalogTests() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        for (String id : catalogTests) {
            jdbc.update(
                    "INSERT INTO test (id, name, description, is_active, guid, domain, orderable, lastupdated)"
                            + " VALUES (?, ?, ?, 'Y', ?, 'CLINICAL', true, NOW())",
                    Long.valueOf(id), "Adoption IT " + id, "Adoption IT " + id, UUID.randomUUID().toString());
        }
    }

    @After
    public void deleteAnalyzer() {
        if (realBridge != null) {
            useBridge(realBridge);
        }
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        if (analyzerId != null) {
            deleteAnalyzerRows(jdbc, Long.valueOf(analyzerId));
        }
        for (String id : catalogTests) {
            jdbc.update("DELETE FROM test WHERE id = ?", Long.valueOf(id));
        }
    }

    private void deleteAnalyzerRows(JdbcTemplate jdbc, Long id) {
        jdbc.update("DELETE FROM analyzer_results WHERE analyzer_id = ?", id);
        jdbc.update("DELETE FROM analyzer_delivery_receipt WHERE connection_id = ?", CONNECTION_ID);
        jdbc.update("UPDATE analyzer SET latest_activation_record_id = NULL, mapping_id = NULL WHERE id = ?", id);
        jdbc.update("DELETE FROM analyzer_activation_record WHERE analyzer_id = ?", id);
        String mappingIds = "(SELECT id FROM analyzer_mapping WHERE analyzer_id = ?)";
        jdbc.update("DELETE FROM analyzer_mapping_confirmation WHERE mapping_id IN " + mappingIds, id);
        jdbc.update("DELETE FROM analyzer_mapping_result WHERE mapping_id IN " + mappingIds, id);
        jdbc.update("DELETE FROM analyzer_mapping_test WHERE mapping_id IN " + mappingIds, id);
        jdbc.update("UPDATE analyzer_mapping SET supersedes_mapping_id = NULL WHERE analyzer_id = ?", id);
        jdbc.update("DELETE FROM analyzer_mapping WHERE analyzer_id = ?", id);
        jdbc.update("DELETE FROM analyzer WHERE id = ?", id);
    }

    @Test
    public void anAnalyzerAdoptsANewerRevisionKeepingItsIdentityAndMovesTheBridgeWithIt() {
        Analyzer analyzer = analyzerOnRevisionOne();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        int activationRecords = jdbc.queryForObject(
                "SELECT count(*) FROM analyzer_activation_record WHERE analyzer_id = ?", Integer.class,
                Long.valueOf(analyzerId));

        AnalyzerAdoptionService.AdoptionPlan plan = adoptionService.prepareAdoption(analyzerId, 2);
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(), plan.proposals(),
                "1");
        confirm(adopted);
        BridgeAnalyzerConnectionClient bridge = bridgeOn(1);
        apply(adopted);

        Analyzer after = analyzerDAO.get(analyzerId).orElseThrow();
        assertEquals(analyzer.getName(), after.getName());
        assertEquals(analyzer.getTestUnitIds(), after.getTestUnitIds());
        assertEquals(CONNECTION_ID, after.getBridgeConnectionId());
        assertEquals(Integer.valueOf(activationRecords),
                jdbc.queryForObject("SELECT count(*) FROM analyzer_activation_record WHERE analyzer_id = ?",
                        Integer.class, Long.valueOf(analyzerId)));
        assertEquals("the adopted revision is in force", adopted.mapping().getId(), jdbc.queryForObject(
                "SELECT mapping_id FROM analyzer WHERE id = ?", String.class, Long.valueOf(analyzerId)));
        assertEquals(Integer.valueOf(2),
                jdbc.queryForObject(
                        "SELECT m.profile_revision FROM analyzer a JOIN analyzer_mapping m ON a.mapping_id = m.id"
                                + " WHERE a.id = ?",
                        Integer.class, Long.valueOf(analyzerId)));
        ArgumentCaptor<ObjectNode> repin = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridge).updateConnection(eq(CONNECTION_ID), repin.capture());
        assertEquals(2, repin.getValue().path("profileRef").path("revision").asInt());
    }

    @Test
    public void aRemovedCodeWithHeldResultsBlocksAdoptionAndTheRefusalNamesIt() {
        analyzerOnRevisionOne();
        hold("ADOPT-C", 1);

        AnalyzerAdoptionService.AdoptionPlan plan = adoptionService.prepareAdoption(analyzerId, 2);
        AnalyzerMappingAdoption.Row blocked = row(plan, "ADOPT-C");
        assertEquals(AnalyzerMappingAdoption.Bucket.BLOCKED, blocked.bucket());
        assertEquals(AnalyzerMappingAdoption.BlockReason.HELD_RESULTS, blocked.blockReason());

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> adoptionService.adopt(analyzerId, 2, loadedFingerprint(), plan.proposals(), "1"));
        assertTrue(refusal.getMessage(), refusal.getMessage().contains("ADOPT-C still has held results"));
        assertEquals("nothing was saved on revision 2", 1,
                mappingService.findLatestByAnalyzerId(analyzerId).orElseThrow().mapping().getProfileRevision());
    }

    @Test
    public void anOverrideOnATestNoLongerActiveBlocksUntilTheOperatorChangesIt() {
        Analyzer analyzer = analyzerOnRevisionOne();
        String retiredTest = overrideAdoptAOnAnotherTest(analyzer);
        deactivate(retiredTest);

        AnalyzerAdoptionService.AdoptionPlan plan = adoptionService.prepareAdoption(analyzerId, 2);
        AnalyzerMappingAdoption.Row blocked = row(plan, "ADOPT-A");
        assertEquals(AnalyzerMappingAdoption.Bucket.BLOCKED, blocked.bucket());
        assertEquals(AnalyzerMappingAdoption.BlockReason.INACTIVE_TEST, blocked.blockReason());

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> adoptionService.adopt(analyzerId, 2, loadedFingerprint(), plan.proposals(), "1"));
        assertTrue(refusal.getMessage(),
                refusal.getMessage().contains("ADOPT-A is mapped to a test that is no longer active"));
        assertEquals(1, mappingService.findLatestByAnalyzerId(analyzerId).orElseThrow().mapping().getProfileRevision());
    }

    @Test
    public void anActiveAnalyzerReceivesOnItsRevisionUntilApplyWhichMovesAndReactivatesTheConnection() {
        analyzerOnRevisionOne();
        String revisionOne = inForceMappingId();
        markActive();
        BridgeAnalyzerConnectionClient bridge = bridgeOn(1);

        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(),
                adoptionService.prepareAdoption(analyzerId, 2).proposals(), "1");
        confirm(adopted);
        verifyZeroInteractions(bridge);
        assertEquals("adopting and confirming leave revision 1 in force", revisionOne, inForceMappingId());

        apply(adopted);

        assertEquals(adopted.mapping().getId(), inForceMappingId());
        InOrder bridgeOrder = inOrder(bridge);
        bridgeOrder.verify(bridge).updateConnection(eq(CONNECTION_ID), any(ObjectNode.class));
        bridgeOrder.verify(bridge).applyRuntimeCommand(eq(CONNECTION_ID), anyInt(), eq("ACTIVATE"), anyString());
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertEquals("the connection is active on the adopted revision", adopted.mapping().getId(),
                jdbc.queryForObject(
                        "SELECT r.mapping_id FROM analyzer a JOIN analyzer_activation_record r"
                                + " ON a.latest_activation_record_id = r.id WHERE a.id = ?",
                        String.class, Long.valueOf(analyzerId)));
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM analyzer WHERE id = ?", String.class,
                Long.valueOf(analyzerId)));
    }

    @Test
    public void aBridgeThatCannotMoveTheConnectionLeavesTheAnalyzerOnItsRevision() {
        analyzerOnRevisionOne();
        String revisionOne = inForceMappingId();
        markActive();
        BridgeAnalyzerConnectionClient bridge = bridgeOn(1);
        when(bridge.updateConnection(eq(CONNECTION_ID), any(ObjectNode.class)))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(),
                adoptionService.prepareAdoption(analyzerId, 2).proposals(), "1");
        confirm(adopted);

        assertThrows(BridgeAnalyzerConnectionException.class, () -> apply(adopted));

        assertEquals(revisionOne, inForceMappingId());
        verify(bridge, never()).applyRuntimeCommand(anyString(), anyInt(), anyString(), anyString());
    }

    @Test
    public void aReactivationTheBridgeRefusesPutsThePinBackAndLeavesTheAnalyzerOnItsRevision() {
        analyzerOnRevisionOne();
        String revisionOne = inForceMappingId();
        markActive();
        BridgeAnalyzerConnectionClient bridge = bridgeOn(1);
        when(bridge.applyRuntimeCommand(eq(CONNECTION_ID), anyInt(), eq("ACTIVATE"), anyString()))
                .thenThrow(new BridgeAnalyzerConnectionException("analyzer.bridge.connection.unreachable"));
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(),
                adoptionService.prepareAdoption(analyzerId, 2).proposals(), "1");
        confirm(adopted);

        assertThrows(BridgeAnalyzerConnectionException.class, () -> apply(adopted));

        assertEquals(revisionOne, inForceMappingId());
        ArgumentCaptor<ObjectNode> pins = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridge, times(2)).updateConnection(eq(CONNECTION_ID), pins.capture());
        assertEquals("the connection is pinned back to revision 1", 1,
                pins.getAllValues().get(1).path("profileRef").path("revision").asInt());
    }

    @Test
    public void oldDeliveredValuesUseLocalMappingsWhileRemovedCodesStayHeld() throws Exception {
        analyzerOnRevisionOne();
        markActive();
        bindLocalTargetsOnRevisionOne();
        String testId = catalogTests.get(0);
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(),
                bind(adoptionService.prepareAdoption(analyzerId, 2).proposals(), "ADOPT-A", testId), "1");
        confirm(adopted);
        bridgeOn(1);
        apply(adopted);

        importService.importBundle(delivery(AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID, 1, "ADOPT-A", "ADOPT-C"),
                "1", sender.pin());

        AnalyzerResults fixed = staged("ADOPT-A");
        assertFalse("revision 2 only fixed ADOPT-A's LOINC", fixed.isReadOnly());
        assertEquals(testId, fixed.getTestId());
        assertEquals(Integer.valueOf(1), fixed.getSourceProfileRevision());
        AnalyzerResults dropped = staged("ADOPT-C");
        assertTrue(dropped.isReadOnly());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_TEST, dropped.getImportIssueReason());
        assertEquals(Integer.valueOf(1), dropped.getSourceProfileRevision());
    }

    @Test
    public void localMappingRecoveryDoesNotReinterpretOldValuesUsingNewProfileUnits() throws Exception {
        analyzerOnRevisionOne();
        markActive();
        bindLocalTargetsOnRevisionOne();
        importService.importBundle(delivery(AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID, 1, "ADOPT-A", "ADOPT-D"),
                "1", sender.pin());
        AnalyzerResults heldA = staged("ADOPT-A");
        assertTrue("the local mapping has not been confirmed", heldA.isReadOnly());
        assertTrue(staged("ADOPT-D").isReadOnly());
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(),
                bind(bind(adoptionService.prepareAdoption(analyzerId, 2).proposals(), "ADOPT-A", catalogTests.get(0)),
                        "ADOPT-D", catalogTests.get(1)),
                "1");
        confirm(adopted);
        bridgeOn(1);

        apply(adopted);

        AnalyzerResults recovered = staged("ADOPT-A");
        assertEquals(heldA.getId(), recovered.getId());
        assertFalse("only ADOPT-A's LOINC changed", recovered.isReadOnly());
        assertEquals(catalogTests.get(0), recovered.getTestId());
        assertEquals(Integer.valueOf(1), recovered.getSourceProfileRevision());
        AnalyzerResults otherUnit = staged("ADOPT-D");
        assertFalse("a later profile unit cannot change an already normalized result", otherUnit.isReadOnly());
        assertEquals(catalogTests.get(1), otherUnit.getTestId());
        assertEquals(Integer.valueOf(1), otherUnit.getSourceProfileRevision());
    }

    @Test
    public void aCanonicalOlderResultUsesTheConfirmedLocalTarget() throws Exception {
        analyzerOnRevisionOne();
        markActive();
        AnalyzerMappingSnapshot adopted = adoptionService.adopt(analyzerId, 2, loadedFingerprint(),
                bind(adoptionService.prepareAdoption(analyzerId, 2).proposals(), "ADOPT-A", catalogTests.get(0)), "1");
        confirm(adopted);
        bridgeOn(1);
        apply(adopted);
        importService.importBundle(delivery(AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID, 1, "ADOPT-A"), "1",
                sender.pin());
        assertFalse(staged("ADOPT-A").isReadOnly());
        assertEquals(catalogTests.get(0), staged("ADOPT-A").getTestId());
        assertEquals(Integer.valueOf(1), staged("ADOPT-A").getSourceProfileRevision());
    }

    private void bindLocalTargetsOnRevisionOne() {
        Analyzer analyzer = analyzerDAO.get(analyzerId).orElseThrow();
        AnalyzerMappingSnapshot first = mappingService.findLatestByAnalyzerId(analyzerId).orElseThrow();
        AnalyzerMappingDraft draft = bind(bind(AnalyzerMappingDraft.of(first), "ADOPT-A", catalogTests.get(0)),
                "ADOPT-D", catalogTests.get(1));
        AnalyzerMappingSnapshot mapped = mappingService.appendRevision(analyzer, draft, "1");
        new JdbcTemplate(dataSource).update("UPDATE analyzer SET mapping_id = ? WHERE id = ?",
                Long.valueOf(mapped.mapping().getId()), Long.valueOf(analyzerId));
    }

    @Test
    public void aResultFromAnotherProfileIsRetainedForLocalMapping() throws Exception {
        analyzerOnRevisionOne();
        markActive();

        importService.importBundle(delivery("test.other-analyzer", 1, "ADOPT-A"), "1", sender.pin());

        AnalyzerResults held = staged("ADOPT-A");
        assertTrue(held.isReadOnly());
        assertEquals(AnalyzerResults.IMPORT_ISSUE_UNKNOWN_TEST, held.getImportIssueReason());
        assertNull(held.getTestId());
        assertEquals("test.other-analyzer", held.getSourceProfileId());
    }

    private String overrideAdoptAOnAnotherTest(Analyzer analyzer) {
        AnalyzerMappingSnapshot first = mappingService.findLatestByAnalyzerId(analyzerId).orElseThrow();
        AnalyzerMappingDraft draft = AnalyzerMappingDraft.of(first);
        String inForce = draft.tests().stream().filter(test -> test.sourceRowKey().equals("ADOPT-A"))
                .map(AnalyzerMappingTestDraft::testId).filter(Objects::nonNull).findFirst().orElse(null);
        String other = catalogTests.stream().filter(id -> !id.equals(inForce)).findFirst().orElseThrow();
        List<AnalyzerMappingTestDraft> tests = draft.tests().stream()
                .map(test -> test.sourceRowKey().equals("ADOPT-A")
                        ? new AnalyzerMappingTestDraft(test.sourceRowKey(), AnalyzerMappingState.BOUND, other, null,
                                null, AnalyzerMappingOrigin.OVERRIDE, test.subIdentity(), null)
                        : test)
                .toList();
        mappingService.appendRevision(analyzer,
                new AnalyzerMappingDraft(tests,
                        draft.results().stream().filter(result -> !result.sourceRowKey().equals("ADOPT-A")).toList()),
                "1");
        return other;
    }

    private void deactivate(String testId) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE test SET is_active = 'N' WHERE id = ?", Long.valueOf(testId));
    }

    private void hold(String code, int revision) {
        AnalyzerResults held = new AnalyzerResults();
        held.setAnalyzerId(analyzerId);
        held.setAccessionNumber("ADOPT-HELD-1");
        held.setTestName(code);
        held.setResult("7.1");
        held.setIsControl(false);
        held.setRawTestCode(code);
        held.setSourceProfileId(AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID);
        held.setSourceProfileRevision(revision);
        held.setSourceConnectionId(CONNECTION_ID);
        held.setImportIssueReason(AnalyzerResults.IMPORT_ISSUE_TEST_MAPPING_NOT_READY);
        held.setReadOnly(true);
        results.insertAnalyzerResults(List.of(held), "1");
    }

    private static AnalyzerMappingDraft bind(AnalyzerMappingDraft decisions, String code, String testId) {
        return new AnalyzerMappingDraft(decisions.tests().stream()
                .map(test -> test.sourceRowKey().equals(code)
                        ? new AnalyzerMappingTestDraft(test.sourceRowKey(), AnalyzerMappingState.BOUND, testId, null,
                                null, AnalyzerMappingOrigin.OVERRIDE, test.subIdentity(), null)
                        : test)
                .toList(), decisions.results());
    }

    /** One delivery from the Bridge, stamped with a profile revision. */
    private Bundle delivery(String profileId, int revision, String... codes) throws Exception {
        Bundle bundle = FHIR.newJsonParser().parseResource(Bundle.class, Files.readString(DELIVERY));
        bundle.getIdentifier().setValue("adoption-delivery-" + profileId + "-" + revision);
        Device device = (Device) bundle.getEntry().get(0).getResource();
        device.getIdentifier().get(0).setValue(CONNECTION_ID);
        device.getIdentifier().get(1).setValue(analyzerId);
        device.getExtensionByUrl(EXTENSIONS + "analyzer-profile-id").setValue(new StringType(profileId));
        device.getExtensionByUrl(EXTENSIONS + "analyzer-profile-revision").setValue(new IntegerType(revision));
        Observation template = bundle.getEntry().stream().map(entry -> entry.getResource())
                .filter(Observation.class::isInstance).map(Observation.class::cast).findFirst().orElseThrow();
        template.getExtensionByUrl(EXTENSIONS + "analyzer-control-recognition")
                .getExtensionByUrl("recognitionFingerprint")
                .setValue(new StringType(AnalyzerTestProfileCatalog.ADOPTABLE_RECOGNITION_FINGERPRINT));
        template.getExtensionByUrl(EXTENSIONS + "analyzer-raw-value").setValue(new StringType("7.1"));
        template.setValue(new Quantity().setValue(new BigDecimal("7.1")).setUnit("mg/dL"));
        bundle.getEntry().removeIf(entry -> entry.getResource() instanceof Observation);
        for (String code : codes) {
            Observation record = template.copy();
            record.getCode().getCodingFirstRep().setCode(code).setDisplay(code);
            bundle.addEntry().setFullUrl("urn:uuid:adoption-" + code).setResource(record);
        }
        return bundle;
    }

    private AnalyzerResults staged(String code) {
        return results.getResultsbyAnalyzer(analyzerId).stream().filter(row -> code.equals(row.getRawTestCode()))
                .findFirst().orElseThrow(() -> new AssertionError("nothing staged for " + code));
    }

    /**
     * An active lab unit of this test's own; activation refuses an analyzer whose
     * lab units are all inactive or missing.
     */
    private String labUnit() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO clinlims.localization (id, description) SELECT 9851, 'Adoption bench section'"
                + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.localization WHERE id = 9851)");
        jdbc.update("INSERT INTO clinlims.test_section (id, name, description, is_external, is_active, sort_order,"
                + " name_localization_id) SELECT 9851, 'Adoption bench', 'Adoption bench section', 'N',"
                + " 'Y', 9851, 9851 WHERE NOT EXISTS (SELECT 1 FROM clinlims.test_section WHERE id = 9851)");
        return "9851";
    }

    private static AnalyzerMappingAdoption.Row row(AnalyzerAdoptionService.AdoptionPlan plan, String code) {
        return plan.rows().stream().filter(row -> row.key().equals(AnalyzerMappingRowKey.main(code))).findFirst()
                .orElseThrow(() -> new AssertionError("no adoption row for " + code));
    }

    /**
     * The upgrade path: changeset 124 leaves an analyzer inactive with no mapping
     * and its Bridge connection kept. The operator sets it up again on an available
     * type, the Bridge connection is pinned to it, and it activates.
     */
    @Test
    public void anAnalyzerTheUpgradeLeftWithoutAMappingIsSetUpAgainAndActivates() {
        Analyzer analyzer = new Analyzer();
        analyzer.ensureFhirUuid();
        analyzer.setName("Migrated bench");
        analyzer.setStatus(Analyzer.AnalyzerStatus.INACTIVE);
        analyzer.setActive(false);
        analyzer.setTestUnitIds(List.of(labUnit()));
        analyzer.setSysUserId("1");
        analyzerDAO.insert(analyzer);
        analyzerId = analyzer.getId();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE analyzer SET bridge_connection_id = ? WHERE id = ?", CONNECTION_ID,
                Long.valueOf(analyzerId));
        BridgeAnalyzerConnectionClient bridge = bridgeOn(1);
        when(bridge.getConnection(CONNECTION_ID)).thenReturn(connection(1));
        when(bridge.updateConnection(eq(CONNECTION_ID), any(ObjectNode.class))).thenReturn(connection(1));
        when(bridge.applyRuntimeCommand(eq(CONNECTION_ID), anyInt(), eq("ACTIVATE"), anyString()))
                .thenAnswer(call -> acknowledgement(call.getArgument(3), 1));

        AnalyzerInstanceRequest request = new AnalyzerInstanceRequest();
        request.setName("Migrated bench");
        request.setTestUnitIds(List.of(labUnit()));
        request.setProfileId(AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID);
        request.setProfileRevision(1);
        request.setConnectionValues(JSON.createObjectNode());
        instances.update(analyzerId, request, "1");

        ArgumentCaptor<ObjectNode> repin = ArgumentCaptor.forClass(ObjectNode.class);
        verify(bridge).updateConnection(eq(CONNECTION_ID), repin.capture());
        assertEquals(AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID,
                repin.getValue().path("profileRef").path("profileId").asText());
        Analyzer setUp = analyzerDAO.get(analyzerId).orElseThrow();
        assertEquals("Migrated bench", setUp.getName());
        assertEquals(CONNECTION_ID, setUp.getBridgeConnectionId());
        assertEquals(Analyzer.AnalyzerStatus.INACTIVE, setUp.getStatus());
        assertTrue("the analyzer has a mapping on the chosen type again",
                mappingService.findLatestByAnalyzerId(analyzerId).isPresent());

        confirm(mappingService.findLatestByAnalyzerId(analyzerId).orElseThrow());
        AnalyzerActivationResult result = activations.activate(analyzerId, "1");

        assertTrue("blockers: " + result.blockers(), result.activated());
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM analyzer WHERE id = ?", String.class,
                Long.valueOf(analyzerId)));
    }

    private Analyzer analyzerOnRevisionOne() {
        Analyzer analyzer = new Analyzer();
        analyzer.ensureFhirUuid();
        analyzer.setName("Adoption bench");
        analyzer.setStatus(Analyzer.AnalyzerStatus.SETUP);
        analyzer.setActive(false);
        analyzer.setTestUnitIds(List.of(labUnit()));
        analyzer.setSysUserId("1");
        analyzerDAO.insert(analyzer);
        analyzerId = analyzer.getId();
        AnalyzerMappingSnapshot first = mappingService.assignProfile(analyzer,
                AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID, 1, "1");
        new JdbcTemplate(dataSource).update("UPDATE analyzer SET mapping_id = ?, bridge_connection_id = ? WHERE id = ?",
                Long.valueOf(first.mapping().getId()), CONNECTION_ID, Long.valueOf(analyzerId));
        return analyzer;
    }

    private void confirm(AnalyzerMappingSnapshot adopted) {
        AnalyzerMappingSnapshot candidate = mappingService.findById(adopted.mapping().getId()).orElseThrow();
        assertEquals("a detached mapping snapshot includes the analyzer's connection", CONNECTION_ID,
                candidate.mapping().getAnalyzer().getBridgeConnectionId());
        List<AnalyzerMappingSourceRow> confirmed = candidate.tests().stream()
                .filter(row -> row.getMappingState() == AnalyzerMappingState.BOUND)
                .map(row -> new AnalyzerMappingSourceRow(row.getId().getSourceRowKey(), null,
                        row.getId().getSubIdentity()))
                .toList();
        confirmations.confirm(candidate, new AnalyzerMappingConfirmationRequest(
                candidate.mapping().getMappingFingerprint(), confirmed, List.of()), "1");
    }

    private void apply(AnalyzerMappingSnapshot adopted) {
        instances.applyMapping(analyzerId, adopted.mapping().getId(), adopted.mapping().getRevisionNumber(),
                adopted.mapping().getMappingFingerprint(), "1");
    }

    /** The fingerprint an adoption screen loaded with the plan sends back. */
    private String loadedFingerprint() {
        return adoptionService.prepareAdoption(analyzerId, 2).baseMappingFingerprint();
    }

    private String inForceMappingId() {
        return new JdbcTemplate(dataSource).queryForObject("SELECT mapping_id FROM analyzer WHERE id = ?", String.class,
                Long.valueOf(analyzerId));
    }

    private void markActive() {
        new JdbcTemplate(dataSource).update("UPDATE analyzer SET status = 'ACTIVE', is_active = true WHERE id = ?",
                Long.valueOf(analyzerId));
    }

    /**
     * Swaps the Bridge client inside the Spring beans so Apply runs through their
     * real transaction; the original is put back after each test.
     */
    private BridgeAnalyzerConnectionClient bridgeOn(int revision) {
        BridgeAnalyzerConnectionClient bridge = mock(BridgeAnalyzerConnectionClient.class);
        when(bridge.getConnection(CONNECTION_ID)).thenReturn(connection(revision), connection(2));
        when(bridge.updateConnection(eq(CONNECTION_ID), any(ObjectNode.class))).thenReturn(connection(2));
        when(bridge.applyRuntimeCommand(eq(CONNECTION_ID), anyInt(), eq("ACTIVATE"), anyString()))
                .thenAnswer(call -> acknowledgement(call.getArgument(3)));
        if (realBridge == null) {
            realBridge = (BridgeAnalyzerConnectionClient) ReflectionTestUtils
                    .getField(AopTestUtils.<Object>getUltimateTargetObject(instances), "bridgeClient");
        }
        useBridge(bridge);
        return bridge;
    }

    private void useBridge(BridgeAnalyzerConnectionClient bridge) {
        ReflectionTestUtils.setField(AopTestUtils.<Object>getUltimateTargetObject(instances), "bridgeClient", bridge);
        ReflectionTestUtils.setField(AopTestUtils.<Object>getUltimateTargetObject(activations), "bridgeClient", bridge);
    }

    private ObjectNode acknowledgement(String commandId) {
        return acknowledgement(commandId, 2);
    }

    private ObjectNode acknowledgement(String commandId, int revision) {
        ObjectNode acknowledgement = JSON.createObjectNode();
        acknowledgement.put("schemaVersion", "1.0");
        acknowledgement.put("commandId", commandId);
        acknowledgement.put("action", "ACTIVATE");
        acknowledgement.put("outcome", "APPLIED");
        acknowledgement.put("connectionId", CONNECTION_ID);
        acknowledgement.set("profileRef", connection(revision).path("profileRef"));
        acknowledgement.put("configRevision", 1);
        acknowledgement.put("configFingerprint", CONFIG_FINGERPRINT);
        acknowledgement.put("runtimeRevision", 2);
        acknowledgement.put("runtimeFingerprint", "sha256:" + "d".repeat(64));
        acknowledgement.put("desiredRuntimeState", "ACTIVE");
        acknowledgement.put("actualRuntimeState", "ACTIVE");
        acknowledgement.put("receptionPurpose", "ROUTINE");
        acknowledgement.putArray("blockers");
        acknowledgement.put("acknowledgedAt", "2026-10-06T12:00:00Z");
        return acknowledgement;
    }

    private ObjectNode connection(int revision) {
        ObjectNode connection = JSON.createObjectNode();
        connection.put("connectionId", CONNECTION_ID);
        connection.put("clientAnalyzerId", analyzerId);
        connection.putObject("profileRef").put("profileId", AnalyzerTestProfileCatalog.ADOPTABLE_PROFILE_ID)
                .put("revision", revision)
                .put("fingerprint", AnalyzerTestProfileCatalog.adoptableFingerprint(revision));
        connection.put("configRevision", 1);
        connection.put("configFingerprint", CONFIG_FINGERPRINT);
        connection.putObject("readiness").put("ready", true).putArray("blockers");
        return connection;
    }
}
