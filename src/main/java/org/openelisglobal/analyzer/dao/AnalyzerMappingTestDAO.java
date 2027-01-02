package org.openelisglobal.analyzer.dao;

import java.util.List;
import org.openelisglobal.analyzer.service.AnalyzerTestCoverage;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingTest;
import org.openelisglobal.analyzer.valueholder.AnalyzerMappingTestPK;
import org.openelisglobal.common.dao.BaseDAO;

public interface AnalyzerMappingTestDAO extends BaseDAO<AnalyzerMappingTest, AnalyzerMappingTestPK> {

    List<AnalyzerMappingTest> findByMappingId(String mappingId);

    /**
     * The bound records of a test, in the mapping revisions instruments use, that
     * carry a number and a call: the number lands on the record's component or the
     * test's primary, the call on {@link AnalyzerMappingTest#getCallComponentId()}.
     */
    List<AnalyzerMappingTest> findNumberWithCallRecordsInForce(String testId);

    /**
     * The records that the analyzer's mapping in force binds to a test, once that
     * mapping is confirmed.
     */
    List<AnalyzerTestCoverage> findCoverageByAnalyzerId(String analyzerId);

    /** The records of every analyzer that such a mapping binds to the test. */
    List<AnalyzerTestCoverage> findCoverageByTestId(String testId);
}
