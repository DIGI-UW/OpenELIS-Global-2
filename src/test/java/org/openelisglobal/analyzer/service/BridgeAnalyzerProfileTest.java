package org.openelisglobal.analyzer.service;

import static org.junit.Assert.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.analyzer.valueholder.AnalyzerMapping;
import org.openelisglobal.terminology.Coding;

public class BridgeAnalyzerProfileTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    public void preservesEveryEstablishedMappingFieldWithoutCollapsingSharedIdentity() throws Exception {
        JsonNode document = objectMapper.readTree("""
                {
                  "profileMeta":{"id":"site.mock-analyzer","displayName":"Mock Analyzer"},
                  "protocol":{"name":"ASTM","version":"LIS2-A2"},
                  "communication":{"mode":"ANALYZER_INITIATED","supports_lis_initiated":true},
                  "configDefaults":{"connectionRole":"SERVER"},
                  "catalog":{
                    "revision":2,
                    "revisionFingerprint":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "source":"SITE",
                    "status":"ACTIVE"
                  },
                  "default_test_mappings":[
                    {
                      "test_code":"RAW-A",
                      "aliases":["RAW-A1","RAW-A2"],
                      "test_name_hint":"First result",
                      "loinc":"94500-6",
                      "unit":"copies/mL",
                      "result_type":"qualitative",
                      "values":["POS","NEG"],
                      "value_codes":{
                        "POS":[{"system":"http://loinc.org","code":"LA6576-8","display":"Detected"}],
                        "NEG":[{"system":"http://loinc.org","code":"LA6577-6"}]
                      },
                      "codings":[
                        {"system":"http://loinc.org","code":"94500-6"},
                        {"system":"CPHL","code":"SARS2","display":"SARS-CoV-2 RNA"}
                      ]
                    },
                    {
                      "test_code":"RAW-B",
                      "test_name_hint":"Second result",
                      "loinc":"94500-6",
                      "unit":"copies/mL",
                      "result_type":"quantitative"
                    }
                  ]
                }
                """);

        BridgeAnalyzerProfile profile = BridgeAnalyzerProfile.from(document);

        assertEquals(2, profile.testDefinitions().size());
        BridgeAnalyzerProfile.TestDefinition first = profile.testDefinitions().get(0);
        assertEquals("RAW-A", first.analyzerCode());
        assertEquals(List.of("RAW-A1", "RAW-A2"), first.aliases());
        assertEquals("First result", first.testNameHint());
        assertEquals("94500-6", first.loinc());
        assertEquals("copies/mL", first.unit());
        assertEquals("qualitative", first.resultType());
        assertEquals(List.of("POS", "NEG"), first.resultValues());
        assertEquals("LA6576-8", first.valueCodes().get("POS").get(0).code());
        assertEquals("http://loinc.org", first.valueCodes().get("POS").get(0).system());
        assertEquals("Detected", first.valueCodes().get("POS").get(0).display());
        assertEquals("LA6577-6", first.valueCodes().get("NEG").get(0).code());
        assertEquals(java.util.Map.of(), profile.testDefinitions().get(1).valueCodes());
        assertEquals(List.of(Coding.loinc("94500-6"), new Coding("CPHL", "SARS2", "SARS-CoV-2 RNA")), first.codings());
        assertEquals(List.of(Coding.loinc("94500-6")), profile.testDefinitions().get(1).codings());
        assertEquals("RAW-B", profile.testDefinitions().get(1).analyzerCode());
        assertEquals("94500-6", profile.testDefinitions().get(1).loinc());
    }

    @Test
    public void aTestNamedOnlyInADistroSystemHasNoLoinc() throws Exception {
        BridgeAnalyzerProfile profile = BridgeAnalyzerProfile.from(objectMapper.readTree(withTest("""
                {"test_code":"VL","result_type":"quantitative","codings":[{"system":"CPHL","code":"VL-HIV"}]}
                """)));

        BridgeAnalyzerProfile.TestDefinition test = profile.testDefinitions().get(0);
        assertEquals(List.of(new Coding("CPHL", "VL-HIV")), test.codings());
        assertEquals(null, test.loinc());
    }

    @Test
    public void readsATestNamedByNoCodingWithNoCodings() throws Exception {
        BridgeAnalyzerProfile profile = BridgeAnalyzerProfile.from(objectMapper.readTree(withTest("""
                {"test_code":"VL","result_type":"quantitative"}
                """)));

        BridgeAnalyzerProfile.TestDefinition test = profile.testDefinitions().get(0);
        assertEquals("VL", test.analyzerCode());
        assertEquals(List.of(), test.codings());
        assertEquals(null, test.loinc());
    }

    @Test
    public void aTestNamedByNoCodingKeepsNoCodingInTheSavedMappingDefinition() throws Exception {
        BridgeAnalyzerProfile profile = BridgeAnalyzerProfile.from(objectMapper.readTree(withTest("""
                {"test_code":"VL","result_type":"quantitative"}
                """)));
        AnalyzerMapping mapping = new AnalyzerMapping();
        mapping.setSourceDefinitionJson(AnalyzerMappingDefinition.from(profile).toJson());

        BridgeAnalyzerProfile.TestDefinition saved = AnalyzerMappingDefinition.of(mapping).testDefinitions().get(0);

        assertEquals("VL", saved.analyzerCode());
        assertEquals(List.of(), saved.codings());
        assertEquals(null, saved.loinc());
    }

    private static String withTest(String test) {
        return """
                {"profileMeta":{"id":"fixture.codings","displayName":"Codings"},
                 "catalog":{"revision":1,"revisionFingerprint":"sha256:%s","source":"SITE","status":"ACTIVE"},
                 "protocol":{"name":"ASTM"},
                 "default_test_mappings":[%s]}
                """.formatted("d".repeat(64), test);
    }

    @Test
    public void readsTranslatedRunFailuresAndKeepsOnlyTheAnswersTranslations() throws Exception {
        BridgeAnalyzerProfile profile = BridgeAnalyzerProfile.from(objectMapper.readTree("""
                {
                  "profileMeta":{"id":"site.mock-analyzer","displayName":"Mock Analyzer"},
                  "protocol":{"name":"ASTM"},
                  "catalog":{
                    "revision":1,
                    "revisionFingerprint":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "source":"SITE",
                    "status":"ACTIVE"
                  },
                  "default_test_mappings":[
                    {
                      "test_code":"RAW-A",
                      "loinc":"94500-6",
                      "result_type":"qualitative",
                      "values":["POSITIVE"],
                      "run_failure_values":["NO RESULT"],
                      "translations":{"POSITIVE":["POSITIF"],"NO RESULT":["PAS DE RÉSULTAT"]},
                      "components":[
                        {"code":"SPC","sub_identity":"SPC","result_type":"qualitative","values":["PASS"],
                         "run_failure_values":["NO RESULT"],"translations":{"NO RESULT":["PAS DE RÉSULTAT"]}}
                      ]
                    }
                  ]
                }
                """));

        BridgeAnalyzerProfile.TestDefinition test = profile.testDefinitions().get(0);
        assertEquals(java.util.Map.of("POSITIVE", java.util.List.of("POSITIF")), test.translations());
        assertEquals(java.util.Map.of(), test.recordComponents().get(0).translations());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsATranslationOfAValueTheTestNeitherDeclaresNorFailsWith() throws Exception {
        BridgeAnalyzerProfile.from(objectMapper.readTree("""
                {
                  "profileMeta":{"id":"site.mock-analyzer","displayName":"Mock Analyzer"},
                  "protocol":{"name":"ASTM"},
                  "catalog":{
                    "revision":1,
                    "revisionFingerprint":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "source":"SITE",
                    "status":"ACTIVE"
                  },
                  "default_test_mappings":[
                    {
                      "test_code":"RAW-A",
                      "loinc":"94500-6",
                      "result_type":"qualitative",
                      "values":["POSITIVE"],
                      "translations":{"NEGATIVE":["NÉGATIF"]}
                    }
                  ]
                }
                """));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsAValueCodeForAValueTheTestDoesNotDeclare() throws Exception {
        BridgeAnalyzerProfile.from(objectMapper.readTree("""
                {
                  "profileMeta":{"id":"site.mock-analyzer","displayName":"Mock Analyzer"},
                  "protocol":{"name":"ASTM"},
                  "catalog":{
                    "revision":1,
                    "revisionFingerprint":"sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "source":"SITE",
                    "status":"ACTIVE"
                  },
                  "default_test_mappings":[
                    {
                      "test_code":"RAW-A",
                      "loinc":"94500-6",
                      "result_type":"qualitative",
                      "values":["POS"],
                      "value_codes":{"NEG":[{"system":"http://loinc.org","code":"LA6577-6"}]}
                    }
                  ]
                }
                """));
    }
}
