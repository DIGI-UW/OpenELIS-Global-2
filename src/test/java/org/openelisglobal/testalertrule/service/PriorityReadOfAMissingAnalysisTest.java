package org.openelisglobal.testalertrule.service;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * OGC-1506 FR-E10: the reads of priority results run in their own transaction,
 * as a controller calls them before a save. An analysis id that names nothing
 * is left out and the read still commits; a failed lookup inside would mark
 * that transaction rollback-only and end the read with an
 * UnexpectedRollbackException, failing the save that asked. No test transaction
 * here, so the service's transaction is the outermost one.
 */
public class PriorityReadOfAMissingAnalysisTest extends BaseWebContextSensitiveTest {

    private static final String MISSING = "99999999";

    @Autowired
    private TestAlertEvaluationService alertEvaluationService;

    @Test
    public void raisedBeforeSave_leavesOutAnAnalysisThatIsNotThere() {
        assertEquals(Set.of(), alertEvaluationService.raisedBeforeSave(List.of(MISSING)));
    }

    @Test
    public void priorityAlertAnalysisIds_leavesOutAnAnalysisThatIsNotThere() {
        assertEquals(Set.of(), alertEvaluationService.priorityAlertAnalysisIds(List.of(MISSING)));
    }
}
