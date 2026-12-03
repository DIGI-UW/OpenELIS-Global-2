package org.openelisglobal.microbiology.daoimpl;

import java.sql.Timestamp;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroCaseDAO;
import org.openelisglobal.microbiology.valueholder.MicroCase;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroCaseDAOImpl extends BaseDAOImpl<MicroCase, String> implements MicroCaseDAO {

    static final String FINALIZED_BY_COLLECTION_DATE_HQL = "select c from MicroCase c"
            + " join SampleItem sampleItem on sampleItem.id = c.sampleItemId"
            + " where c.finalReleaseState = :finalReleaseState" + " and sampleItem.collectionDate >= :fromInclusive"
            + " and sampleItem.collectionDate < :toExclusive order by sampleItem.collectionDate, c.createdAt";

    public MicroCaseDAOImpl() {
        super(MicroCase.class);
    }

    @Override
    public MicroCase getForUpdate(String caseId) {
        return entityManager.find(MicroCase.class, caseId, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    }

    @Override
    public void lockOrder(String sampleId) {
        if (entityManager.find(org.openelisglobal.sample.valueholder.Sample.class, sampleId,
                jakarta.persistence.LockModeType.PESSIMISTIC_WRITE) == null) {
            throw new IllegalArgumentException("Order not found");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCase> getByOrder(String sampleId) {
        return entityManager.unwrap(Session.class)
                .createQuery("from MicroCase c where c.sampleId = :sampleId order by c.createdAt, c.id",
                        MicroCase.class)
                .setParameter("sampleId", sampleId).list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCase> getBySampleItem(String sampleItemId) {
        Query<MicroCase> query = entityManager.unwrap(Session.class).createQuery(
                "from MicroCase c where c.sampleItemId = :sampleItemId or c.id in (select m.caseId from MicroCaseSample m where m.sampleItemId = :sampleItemId and m.splitOutAt is null)"
                        + " order by c.createdAt, c.id",
                MicroCase.class);
        query.setParameter("sampleItemId", sampleItemId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCase> getOpenCases() {
        Query<MicroCase> query = entityManager.unwrap(Session.class)
                .createQuery("from MicroCase c where c.closedAt is null order by c.createdAt", MicroCase.class);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCase> getFinalizedByCollectionDateRange(Timestamp fromInclusive, Timestamp toExclusive) {
        Query<MicroCase> query = entityManager.unwrap(Session.class).createQuery(FINALIZED_BY_COLLECTION_DATE_HQL,
                MicroCase.class);
        query.setParameter("finalReleaseState", "FINAL_RELEASED");
        query.setParameter("fromInclusive", fromInclusive);
        query.setParameter("toExclusive", toExclusive);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroCase> getClosedByCollectionDateRange(Timestamp fromInclusive, Timestamp toExclusive) {
        Query<MicroCase> query = entityManager.unwrap(Session.class)
                .createQuery("select c from MicroCase c"
                        + " join SampleItem sampleItem on sampleItem.id = c.sampleItemId where c.closedAt is not null"
                        + (fromInclusive == null ? "" : " and sampleItem.collectionDate >= :fromInclusive")
                        + (toExclusive == null ? "" : " and sampleItem.collectionDate < :toExclusive")
                        + " order by sampleItem.collectionDate, c.createdAt", MicroCase.class);
        if (fromInclusive != null)
            query.setParameter("fromInclusive", fromInclusive);
        if (toExclusive != null)
            query.setParameter("toExclusive", toExclusive);
        return query.list();
    }

}
