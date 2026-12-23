package org.openelisglobal.testmethod.dao;

import java.util.List;
import java.util.Optional;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.testmethod.valueholder.TestMethodRange;

public interface TestMethodRangeDAO extends BaseDAO<TestMethodRange, String> {

    List<TestMethodRange> getByTestId(String testId);

    Optional<TestMethodRange> getByTestAndMethod(String testId, String methodId);
}
