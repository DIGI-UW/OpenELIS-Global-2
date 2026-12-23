package org.openelisglobal.configuration.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.Test;
import org.openelisglobal.AppTestConfig;
import org.openelisglobal.BaseTestConfig;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.IsolatedDatabase;
import org.openelisglobal.analyzer.service.AnalyzerMappingDefaults;
import org.openelisglobal.analyzer.service.AnalyzerMappingDraft;
import org.openelisglobal.analyzer.service.BridgeAnalyzerProfile;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingState;
import org.openelisglobal.test.service.TestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * The analyzer harness loads only the configuration the analyzer stories use.
 * Loaded the way OpenELIS loads configuration at startup, it lets every
 * baseline profile the Bridge ships bind every test, record and value with no
 * operator work.
 */
@ContextConfiguration(inheritLocations = false, classes = { AppTestConfig.class,
        HarnessDictionaryIntegrationTest.TestConfig.class })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@IsolatedDatabase
public class HarnessDictionaryIntegrationTest extends BaseWebContextSensitiveTest {

    private static final Path DICTIONARY = Path.of("projects", "analyzer-harness", "dictionary");
    // Exercise a paired Bridge checkout before its merged revision can be pinned.
    private static final Path PROFILES = Path.of(
            System.getProperty("analyzer.bridge.dir", "tools/openelis-analyzer-bridge"), "src", "main", "resources",
            "analyzer-profiles");
    private static final Set<String> CATALOG_DOMAINS = Set.of("sample-types", "test-sections", "tests", "dictionaries",
            "result-components", "test-results", "result-limits", "answer-terminology");

    @Configuration
    public static class TestConfig extends BaseTestConfig {
        private final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:14.4");

        @Override
        protected PostgreSQLContainer<?> databaseContainer() {
            return database;
        }

        @PreDestroy
        public void stopDatabase() {
            database.stop();
        }
    }

    @Autowired
    private ConfigurationInitializationService configuration;

    @Autowired
    private AnalyzerMappingDefaults defaults;

    @Autowired
    private TestService tests;

    @Autowired
    private DataSource dataSource;

    @Test
    public void everyBaselineProfileBindsEveryTestRecordAndValue() throws Exception {
        loadHarnessDictionary();

        List<String> unbound = new ArrayList<>();
        for (Path file : shippedProfiles()) {
            String profileFile = file.getFileName().toString();
            JsonNode declared = new ObjectMapper().readTree(file.toFile());
            placeSharedAnswers(declared);
            // The Bridge derives this field when serving the authored file. This test
            // checks dictionary binding, not fingerprint derivation, so supply API-shaped
            // fixture metadata without restoring stamps to the shipped profile files.
            ((ObjectNode) declared.path("catalog")).put("revisionFingerprint", "sha256:" + "a".repeat(64));
            AnalyzerMappingDraft draft = defaults.resolve(BridgeAnalyzerProfile.from(declared));

            List<String> records = new ArrayList<>();
            Set<String> values = new HashSet<>();
            for (JsonNode test : declared.path("default_test_mappings")) {
                String code = test.path("test_code").asText();
                records.add(identity(code, null));
                test.path("values").forEach(value -> values.add(identity(code, null) + " = " + value.asText()));
                for (JsonNode component : test.path("components")) {
                    if (component.hasNonNull("sub_identity")) {
                        String record = identity(code, component.path("sub_identity").asText());
                        records.add(record);
                        component.path("values").forEach(value -> values.add(record + " = " + value.asText()));
                    }
                }
            }
            assertEquals(profileFile + " records", records,
                    draft.tests().stream().map(row -> identity(row.sourceRowKey(), row.subIdentity())).toList());
            Set<String> resolvedValues = new HashSet<>();
            draft.results().forEach(row -> resolvedValues
                    .add(identity(row.sourceRowKey(), row.subIdentity()) + " = " + row.rawValue()));
            values.removeAll(resolvedValues);
            assertEquals(profileFile + " values with no result row", Set.of(), values);

            draft.tests().stream().filter(row -> row.mappingState() != AnalyzerMappingState.BOUND)
                    .forEach(row -> unbound.add(profileFile + " " + row.sourceRowKey() + " " + row.subIdentity() + ": "
                            + row.unresolvedReason()));
            draft.results().stream().filter(row -> row.mappingState() != AnalyzerMappingState.BOUND)
                    .forEach(row -> unbound.add(profileFile + " " + row.sourceRowKey() + " " + row.subIdentity() + " = "
                            + row.rawValue() + ": " + row.unresolvedReason()));
        }

        assertEquals("rows a fresh setup would leave unresolved", List.of(), unbound);
    }

    /**
     * The analyzer codes are unambiguous: no two active tests carry one on the same
     * specimen.
     */
    @Test
    public void noTwoActiveTestsShareAnAnalyzerLoincOnASpecimenAndTheCovidReportFindsItsTest() throws Exception {
        loadHarnessDictionary();
        List<String> analyzerLoincs = new ArrayList<>();
        for (Path file : shippedProfiles()) {
            new ObjectMapper().readTree(file.toFile()).path("default_test_mappings")
                    .forEach(test -> analyzerLoincs.add(test.path("loinc").asText()));
        }

        List<String> shared = new JdbcTemplate(dataSource).queryForList(
                "SELECT t.loinc || ' on ' || s.description FROM clinlims.test t"
                        + " JOIN clinlims.sampletype_test st ON st.test_id = t.id"
                        + " JOIN clinlims.type_of_sample s ON s.id = st.sample_type_id"
                        + " WHERE t.is_active = 'Y' AND t.loinc = ANY (?)"
                        + " GROUP BY t.loinc, s.description HAVING count(*) > 1",
                String.class, (Object) analyzerLoincs.toArray(String[]::new));
        assertEquals(List.of(), shared);
        assertFalse(tests.getActiveTestsByLoinc(new String[] { "94547-7", "94500-6" }).isEmpty());
    }

    private static List<Path> shippedProfiles() throws IOException {
        try (Stream<Path> files = Files.list(PROFILES)) {
            List<Path> profiles = files.filter(file -> file.toString().endsWith(".json")).sorted().toList();
            assertFalse("no shipped profiles in " + PROFILES, profiles.isEmpty());
            return profiles;
        }
    }

    /**
     * A profile file may state an answer's codes and translations once, at its top.
     * The Bridge places them on every test and component that lists the answer and
     * has no entry of its own, and serves that to OpenELIS.
     */
    private static void placeSharedAnswers(JsonNode profile) {
        for (JsonNode test : profile.path("default_test_mappings")) {
            placeSharedAnswers(profile, (ObjectNode) test);
            test.path("components").forEach(component -> placeSharedAnswers(profile, (ObjectNode) component));
        }
    }

    private static void placeSharedAnswers(JsonNode profile, ObjectNode definition) {
        placeShared(profile, definition, "value_codes", "values");
        placeShared(profile, definition, "translations", "values");
        placeShared(profile, definition, "translations", "run_failure_values");
    }

    private static void placeShared(JsonNode profile, ObjectNode definition, String entries, String answers) {
        for (JsonNode answer : definition.path(answers)) {
            JsonNode shared = profile.path(entries).path(answer.asText());
            if (!shared.isMissingNode() && !definition.path(entries).has(answer.asText())) {
                ObjectNode own = definition.has(entries) ? (ObjectNode) definition.get(entries)
                        : definition.putObject(entries);
                own.set(answer.asText(), shared);
            }
        }
    }

    private static String identity(String code, String subIdentity) {
        return subIdentity == null || subIdentity.isEmpty() ? code : code + " " + subIdentity;
    }

    private void loadHarnessDictionary() throws IOException {
        Path copy = Files.createTempDirectory("harness-dictionary");
        try (Stream<Path> files = Files.walk(DICTIONARY)) {
            for (Path source : files.toList()) {
                Path target = copy.resolve(DICTIONARY.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                }
            }
        }
        ReflectionTestUtils.setField(configuration, "configurationBaseDir", copy.toString());
        ConfigurationReloadResult loaded = configuration.reload(new ConfigurationReloadOptions(CATALOG_DOMAINS, true));
        assertFalse("harness dictionary reload must have no file errors", loaded.hasErrors());
    }
}
