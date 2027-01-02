package org.openelisglobal.analyzer.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Which analyzers cover which tests, and with which method (#3481). */
public interface AnalyzerMethodCoverageService {

    /** An analyzer as the method lists show it. */
    record MethodAnalyzer(String id, String name, String status) {
    }

    /** What the analyzer's own confirmed mapping in force covers. */
    List<AnalyzerTestCoverage> ofAnalyzer(String analyzerId);

    /** What covers the test, retired analyzers included. */
    List<AnalyzerTestCoverage> ofTest(String testId);

    /**
     * The analyzer a link of the test to the model's method can name, other than
     * exceptAnalyzerId (null for none). One known to be of the model comes before
     * one whose model was never read, and one in use before a retired one.
     */
    Optional<String> findAnalyzerFor(String testId, String pluginId, String exceptAnalyzerId);

    /**
     * Whether an analyzer that is not retired runs the test, with its assay on, and
     * can be of the model.
     */
    boolean needsMethod(String testId, String pluginId);

    /** The analyzers of the model that cover the test, by name. */
    List<MethodAnalyzer> analyzersFor(String testId, String pluginId);

    /** The analyzers of each model, by name, by the plugin ID of its method. */
    Map<String, List<MethodAnalyzer>> analyzersByPluginId();
}
