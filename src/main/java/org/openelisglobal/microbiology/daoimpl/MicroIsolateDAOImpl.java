package org.openelisglobal.microbiology.daoimpl;

import java.sql.Timestamp;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroIsolateDAO;
import org.openelisglobal.microbiology.valueholder.MicroIsolate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroIsolateDAOImpl extends BaseDAOImpl<MicroIsolate, String> implements MicroIsolateDAO {

    public MicroIsolateDAOImpl() {
        super(MicroIsolate.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroIsolate> getWorkspace(String caseId) {
        return entityManager.createQuery(
                "select distinct i from MicroIsolate i left join fetch i.sourceCulture left join fetch i.identificationHistory where i.caseId = :caseId and i.cancelledAt is null order by i.createdAt, i.id",
                MicroIsolate.class).setParameter("caseId", caseId).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroIsolate> getByCaseId(String caseId) {
        Query<MicroIsolate> query = entityManager.unwrap(Session.class).createQuery(
                "from MicroIsolate i where i.caseId = :caseId and i.cancelledAt is null order by length(i.isolateLabel), i.isolateLabel",
                MicroIsolate.class);
        query.setParameter("caseId", caseId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroIsolate> getByCaseIds(List<String> caseIds) {
        if (caseIds == null || caseIds.isEmpty()) {
            return List.of();
        }
        Query<MicroIsolate> query = entityManager.unwrap(Session.class)
                .createQuery("from MicroIsolate i where i.caseId in (:caseIds) and i.cancelledAt is null"
                        + " order by i.caseId, length(i.isolateLabel), i.isolateLabel", MicroIsolate.class);
        query.setParameterList("caseIds", caseIds);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroIsolate> getByAmendmentId(String amendmentId) {
        Query<MicroIsolate> query = entityManager.unwrap(Session.class)
                .createQuery("from MicroIsolate i where i.amendmentId = :amendmentId and i.cancelledAt is null"
                        + " order by length(i.isolateLabel), i.isolateLabel", MicroIsolate.class);
        query.setParameter("amendmentId", amendmentId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroIsolate> getReferredBetween(Timestamp from, Timestamp to) {
        return entityManager.createQuery(
                "select i from MicroIsolate i join MicroCase c on c.id = i.caseId"
                        + " join Sample s on s.id = c.sampleId where i.receivedFromOrganizationId is not null"
                        + " and i.cancelledAt is null and s.receivedTimestamp >= :from and s.receivedTimestamp < :to",
                MicroIsolate.class).setParameter("from", from).setParameter("to", to).getResultList();
    }
}
