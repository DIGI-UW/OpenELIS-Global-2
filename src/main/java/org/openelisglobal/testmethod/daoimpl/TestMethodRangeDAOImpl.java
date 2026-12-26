package org.openelisglobal.testmethod.daoimpl;

import java.util.List;
import java.util.Optional;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.testmethod.dao.TestMethodRangeDAO;
import org.openelisglobal.testmethod.valueholder.TestMethodRange;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class TestMethodRangeDAOImpl extends BaseDAOImpl<TestMethodRange, String> implements TestMethodRangeDAO {

    public TestMethodRangeDAOImpl() {
        super(TestMethodRange.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestMethodRange> getByTestId(String testId) {
        Query<TestMethodRange> query = entityManager.unwrap(Session.class)
                .createQuery("from TestMethodRange r where r.testId = :testId", TestMethodRange.class);
        query.setParameter("testId", testId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TestMethodRange> getByTestAndMethod(String testId, String methodId) {
        Query<TestMethodRange> query = entityManager.unwrap(Session.class).createQuery(
                "from TestMethodRange r where r.testId = :testId and r.methodId = :methodId", TestMethodRange.class);
        query.setParameter("testId", testId);
        query.setParameter("methodId", methodId);
        return query.uniqueResultOptional();
    }
}
