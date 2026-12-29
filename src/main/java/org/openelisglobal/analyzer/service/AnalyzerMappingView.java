package org.openelisglobal.analyzer.service;

import java.util.List;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingOrigin;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingState;
import org.openelisglobal.terminology.Coding;

/**
 * An analyzer's mapping as the editor shows it, or, with no analyzer, the
 * defaults a new analyzer on the profile revision would get.
 */
public record AnalyzerMappingView(String analyzerId, String profileId, int profileRevision, String profileFingerprint,
        String displayName, String protocol, String mappingId, int mappingRevision, String mappingFingerprint,
        List<TestRow> tests, BridgeProfileCatalog.ControlRecognitionSummary controlRecognition,
        AnalyzerMappingConfirmationView confirmation) {

    public AnalyzerMappingView {
        tests = tests == null ? List.of() : List.copyOf(tests);
        confirmation = confirmation == null ? AnalyzerMappingConfirmationView.unconfirmed() : confirmation;
    }

    /**
     * One record of the mapping. On a main record, {@code enabled} says whether
     * this instrument runs the assay. {@code declared} says whether the profile
     * declares the record; a code the analyzer sent or a saved row the profile no
     * longer has is not declared.
     */
    public record TestRow(String sourceRowKey, String rawCode, List<String> aliases, String testNameHint, String loinc,
            String unit, String resultType, List<Coding> codings, AnalyzerMappingState mappingState,
            AnalyzerMappingOrigin origin, String testId, String componentId,
            AnalyzerMappingCatalogService.TestOption selectedTest,
            AnalyzerMappingCatalogService.TestOption suggestedTest, AnalyzerUnresolvedReason unresolvedReason,
            List<ResultRow> results, String subIdentity, String callComponentId, String componentCode,
            String callComponentCode, boolean enabled, List<ReceivedValue> receivedValues, boolean declared) {

        public TestRow {
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
            codings = codings == null ? List.of() : List.copyOf(codings);
            results = results == null ? List.of() : List.copyOf(results);
            receivedValues = receivedValues == null ? List.of() : List.copyOf(receivedValues);
        }
    }

    /**
     * Retained delivery evidence, not a value inferred from current parser
     * settings.
     */
    public record ReceivedValue(String rawValue, String value, String kind, String unit) {
    }

    public record ResultRow(String rawValue, AnalyzerMappingState mappingState, AnalyzerMappingOrigin origin,
            String resultOptionId, AnalyzerMappingCatalogService.ResultOption selectedOption,
            AnalyzerMappingCatalogService.ResultOption suggestedOption, AnalyzerUnresolvedReason unresolvedReason,
            boolean observed) {
    }
}
