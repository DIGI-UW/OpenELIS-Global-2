package org.openelisglobal.resultrun.daoimpl;

import java.util.List;
import org.hibernate.Session;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.resultrun.dao.ResultRunPositionDAO;
import org.openelisglobal.resultrun.valueholder.ResultRunPosition;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class ResultRunPositionDAOImpl extends BaseDAOImpl<ResultRunPosition, Long> implements ResultRunPositionDAO {

    public ResultRunPositionDAOImpl() {
        super(ResultRunPosition.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ResultRunPosition> getPositions(Long runId) {
        if (runId == null) {
            return List.of();
        }
        try {
            return entityManager.unwrap(Session.class)
                    .createQuery("FROM ResultRunPosition p WHERE p.runId = :runId ORDER BY p.position, p.id",
                            ResultRunPosition.class)
                    .setParameter("runId", runId).list();
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting the planned positions of a run", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<String[]> getBatchSamples(Long runId, String cancelledStatusId) {
        if (runId == null) {
            return List.of();
        }
        try {
            List<Object[]> rows = entityManager.unwrap(Session.class)
                    .createNativeQuery("SELECT CAST(item.analysis_id AS VARCHAR), CAST(a.test_id AS VARCHAR)"
                            + " FROM clinlims.batch_workplan_item item"
                            + " JOIN clinlims.result_run run ON run.batch_workplan_id = item.batch_workplan_id"
                            + " JOIN clinlims.analysis a ON a.id = item.analysis_id"
                            + " WHERE run.id = :run AND CAST(a.status_id AS VARCHAR) <> :cancelled"
                            + " ORDER BY item.sort_order, item.id")
                    .setParameter("run", runId).setParameter("cancelled", String.valueOf(cancelledStatusId))
                    .getResultList();
            return rows.stream().map(row -> new String[] { String.valueOf(row[0]), String.valueOf(row[1]) }).toList();
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error getting the samples of a workplan run's batch", e);
        }
    }

    @Override
    public void deletePositions(Long runId) {
        try {
            entityManager.unwrap(Session.class).createQuery("DELETE FROM ResultRunPosition p WHERE p.runId = :runId")
                    .setParameter("runId", runId).executeUpdate();
        } catch (RuntimeException e) {
            throw new LIMSRuntimeException("Error removing the planned positions of a run", e);
        }
    }
}
