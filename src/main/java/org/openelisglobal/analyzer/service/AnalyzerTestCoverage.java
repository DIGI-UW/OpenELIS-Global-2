package org.openelisglobal.analyzer.service;

import org.openelisglobal.analyzer.valueholder.Analyzer;
import org.openelisglobal.method.valueholder.Method;

/**
 * One record of an analyzer that a confirmed mapping in force binds to a test.
 *
 * @param model   the model in the analyzer's profile: null when it was never
 *                read, empty when the profile names none
 * @param assayOn whether the instrument runs the assay
 */
public record AnalyzerTestCoverage(String analyzerId, Analyzer.AnalyzerStatus status, String analyzerName, String model,
        String testId, boolean assayOn) {

    /** Whether the analyzer is known to be of the method's model. */
    public boolean isOfModel(String pluginId) {
        return pluginId != null && pluginId.equals(Method.pluginIdOf(model));
    }

    /**
     * Whether the analyzer can be of the method's model. One whose model was never
     * read can be of any.
     */
    public boolean canBeOfModel(String pluginId) {
        return model == null || isOfModel(pluginId);
    }

    public boolean isRetired() {
        return status == Analyzer.AnalyzerStatus.RETIRED;
    }
}
