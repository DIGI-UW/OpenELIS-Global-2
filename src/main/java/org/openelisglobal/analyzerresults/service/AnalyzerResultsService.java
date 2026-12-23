package org.openelisglobal.analyzerresults.service;

import java.util.List;
import java.util.Map;
import org.openelisglobal.analyzerresults.valueholder.AnalyzerResults;
import org.openelisglobal.analyzerresults.valueholder.SampleGrouping;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.result.valueholder.Result;

public interface AnalyzerResultsService extends BaseObjectService<AnalyzerResults, String> {

    AnalyzerResults readAnalyzerResults(String idString);

    List<AnalyzerResults> getResultsbyAnalyzer(String analyzerId);

    void insertAnalyzerResults(List<AnalyzerResults> results, String sysUserId);

    /**
     * Whether this row is part of a later message that waits on a reading of the
     * same sample and test staged before it, so a decision on that reading settles
     * it (OGC-1667). A read-only row whose earlier reading has left review is not:
     * it is reviewed as a reading of its own.
     */
    boolean isCopyOfAStagedReading(AnalyzerResults row);

    /**
     * Whether this row of a later message waits on a reading of its sample and test
     * but carries a value that no reading staged before it has: the instrument
     * reported two different values, and the reviewer has to choose.
     */
    boolean differsFromEarlierReadings(AnalyzerResults row);

    /**
     * Takes these staged rows out of review with the later messages waiting on
     * them: a message that repeats the decided values leaves with them, the first
     * message with another value is reviewed as a reading of its own and the rest
     * wait on it (OGC-1667).
     */
    void removeFromReview(List<AnalyzerResults> rows, String sysUserId);

    /** @return the accepted results and the results calculations wrote from them */
    List<Result> persistAnalyzerResults(List<AnalyzerResults> deletableAnalyzerResults,
            List<SampleGrouping> sampleGroupList, String sysUserId);

    List<AnalyzerResults> findHeldMappingResultsByAnalyzer(String analyzerId);

    Map<String, Long> countHeldResultsByAnalyzerIds(List<String> analyzerIds);
}
