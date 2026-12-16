package org.openelisglobal.microbiology.daoimpl;

import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroAstReadingDAO;
import org.openelisglobal.microbiology.valueholder.MicroAstReading;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroAstReadingDAOImpl extends BaseDAOImpl<MicroAstReading, String> implements MicroAstReadingDAO {

    public MicroAstReadingDAOImpl() {
        super(MicroAstReading.class);
    }

    // A reading entered in error voids itself and every older reading of its drug.
    private static final String NOT_VOIDED = "not exists (from MicroAstReading v where v.astRunId = r.astRunId"
            + " and v.antibioticId = r.antibioticId and v.entrySequence >= r.entrySequence"
            + " and v.enteredInErrorAt is not null)";

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstReading> getByRunId(String runId) {
        Query<MicroAstReading> query = entityManager.unwrap(Session.class)
                .createQuery("from MicroAstReading r where r.astRunId = :runId and " + NOT_VOIDED
                        + " order by r.entrySequence, r.createdAt, r.id", MicroAstReading.class);
        query.setParameter("runId", runId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstReading> getSelectedByRunIds(List<String> runIds) {
        if (runIds == null || runIds.isEmpty())
            return List.of();
        return entityManager.createQuery(
                "select r from MicroAstReading r, MicroAstReportChoice c, MicroAstRun a, MicroIsolate i "
                        + "where c.readingId=r.id and c.antibioticId=r.antibioticId and c.isolateId=a.isolateId "
                        + "and a.id=r.astRunId and i.id=a.isolateId and i.cancelledAt is null and a.status='REVIEWED' "
                        + "and " + NOT_VOIDED + " and r.astRunId in (:runIds) order by r.astRunId,r.entrySequence",
                MicroAstReading.class).setParameter("runIds", runIds).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstReading> getAllByRunId(String runId) {
        return entityManager.unwrap(Session.class)
                .createQuery(
                        "from MicroAstReading r where r.astRunId = :runId order by r.entrySequence, r.createdAt, r.id",
                        MicroAstReading.class)
                .setParameter("runId", runId).list();
    }
}
