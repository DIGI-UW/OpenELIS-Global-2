package org.openelisglobal.testreflex.dao;

import java.util.Collection;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.testreflex.action.bean.ReflexRule;

public interface ReflexRuleDAO extends BaseDAO<ReflexRule, Integer> {

    ReflexRule getReflexRuleByAnalyteId(String analyteId) throws LIMSRuntimeException;

    /**
     * Deletes those of the given conditions and actions that no rule holds once
     * pending changes are written: the ones a save took off their rule.
     */
    void deleteRowsOfNoRule(Collection<Integer> conditionIds, Collection<Integer> actionIds);
}
