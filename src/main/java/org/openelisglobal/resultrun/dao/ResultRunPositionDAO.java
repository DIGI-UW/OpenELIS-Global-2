package org.openelisglobal.resultrun.dao;

import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.resultrun.valueholder.ResultRunPosition;

public interface ResultRunPositionDAO extends BaseDAO<ResultRunPosition, Long> {

    /** The planned positions of a run, in order. */
    List<ResultRunPosition> getPositions(Long runId);

    /** Removes every planned position of a run. */
    void deletePositions(Long runId);

    /**
     * The analyses of a workplan run's batch that are not closed, in batch order,
     * each as its analysis id and test id.
     */
    List<String[]> getBatchSamples(Long runId, List<String> closedStatusIds);
}
