package org.openelisglobal.testcalculated.dao;

import java.util.Collection;
import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.testcalculated.valueholder.Calculation;

public interface TestCalculationDAO extends BaseDAO<Calculation, Integer> {

    /** The ids of the operations the rule holds. */
    List<Integer> getOperationIds(Integer calculationId);

    /**
     * Deletes those of the given operations that no rule holds once pending changes
     * are written: the ones a save took off their rule.
     */
    void deleteOperationsOfNoRule(Collection<Integer> operationIds);
}
