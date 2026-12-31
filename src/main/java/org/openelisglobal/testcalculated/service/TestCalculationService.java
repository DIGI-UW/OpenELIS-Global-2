package org.openelisglobal.testcalculated.service;

import java.util.Collection;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.testcalculated.valueholder.Calculation;

public interface TestCalculationService extends BaseObjectService<Calculation, Integer> {

    /**
     * Refuses a calculation that could not run safely: operations that are not a
     * bounded arithmetic or range expression, a name another rule already holds, no
     * final result test or sample type (OGC-1821: the save failed with a bare
     * server error), a final result or operand test its sample type does not offer,
     * a rule that reads the result it writes, and, when the rule is to be active, a
     * second active rule writing the same result or a loop through other active
     * rules.
     *
     * @param willBeActive whether the rule is active once saved or switched on
     * @throws CalculationRuleViolation naming what is in the way
     */
    void validateRule(Calculation calculation, boolean willBeActive);

    /**
     * Deletes those of the given operations that no rule holds once pending changes
     * are written (OGC-1821): a rule's operations taken off it were kept as rows of
     * no rule that nothing reads. A caller that hands a rule a new list of
     * operations passes the ids of the list it replaced.
     */
    void deleteOperationsOfNoRule(Collection<Integer> operationIds);
}
