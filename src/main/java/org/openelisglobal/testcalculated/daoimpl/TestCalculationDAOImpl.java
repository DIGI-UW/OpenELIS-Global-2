package org.openelisglobal.testcalculated.daoimpl;

import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.testcalculated.dao.TestCalculationDAO;
import org.openelisglobal.testcalculated.valueholder.Calculation;
import org.springframework.stereotype.Component;

@Component
@Transactional
public class TestCalculationDAOImpl extends BaseDAOImpl<Calculation, Integer> implements TestCalculationDAO {

    public TestCalculationDAOImpl() {
        super(Calculation.class);
    }

    @Override
    public List<Integer> getOperationIds(Integer calculationId) {
        if (calculationId == null) {
            return new ArrayList<>();
        }
        List<?> ids = entityManager
                .createNativeQuery(
                        "SELECT id FROM clinlims.calculation_operation WHERE calculation_id = :calculationId")
                .setParameter("calculationId", calculationId).getResultList();
        List<Integer> operationIds = new ArrayList<>();
        ids.forEach(id -> operationIds.add(((Number) id).intValue()));
        return operationIds;
    }

    @Override
    public void deleteOperationsOfNoRule(Collection<Integer> operationIds) {
        if (operationIds == null || operationIds.isEmpty()) {
            return;
        }
        entityManager.flush();
        entityManager
                .createNativeQuery("DELETE FROM clinlims.calculation_operation"
                        + " WHERE calculation_id IS NULL AND id IN (:operationIds)")
                .setParameter("operationIds", operationIds).executeUpdate();
    }
}
