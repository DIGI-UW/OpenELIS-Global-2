package org.openelisglobal.microbiology.daoimpl;

import java.util.List;
import java.util.Optional;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.microbiology.dao.MicroAstRunAntibioticDAO;
import org.openelisglobal.microbiology.valueholder.MicroAstRunAntibiotic;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class MicroAstRunAntibioticDAOImpl extends BaseDAOImpl<MicroAstRunAntibiotic, String>
        implements MicroAstRunAntibioticDAO {

    public MicroAstRunAntibioticDAOImpl() {
        super(MicroAstRunAntibiotic.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstRunAntibiotic> getByRunId(String runId) {
        Query<MicroAstRunAntibiotic> query = entityManager.unwrap(Session.class).createQuery(
                "select r from MicroAstRunAntibiotic r, MicroAntibiotic a where a.id = r.antibioticId"
                        + " and r.astRunId = :runId order by r.displayOrder, a.displayName",
                MicroAstRunAntibiotic.class);
        query.setParameter("runId", runId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MicroAstRunAntibiotic> getByRunIdAndAntibioticId(String runId, String antibioticId) {
        Query<MicroAstRunAntibiotic> query = entityManager.unwrap(Session.class).createQuery(
                "from MicroAstRunAntibiotic r where r.astRunId = :runId and r.antibioticId = :antibioticId",
                MicroAstRunAntibiotic.class);
        query.setParameter("runId", runId);
        query.setParameter("antibioticId", antibioticId);
        return query.uniqueResultOptional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstRunAntibiotic> getByAntibioticIdForCasesNotFinalReleased(String antibioticId) {
        Query<MicroAstRunAntibiotic> query = entityManager.unwrap(Session.class)
                .createQuery("select o from MicroAstRunAntibiotic o, MicroAstRun r, MicroIsolate i, MicroCase c"
                        + " where o.astRunId = r.id and r.isolateId = i.id and i.caseId = c.id"
                        + " and o.antibioticId = :antibioticId"
                        + " and (c.finalReleaseState is null or c.finalReleaseState <> 'FINAL_RELEASED')"
                        + " order by o.id", MicroAstRunAntibiotic.class);
        query.setParameter("antibioticId", antibioticId);
        return query.list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MicroAstRunAntibiotic> getNotTestedByRunIds(List<String> runIds) {
        if (runIds.isEmpty())
            return List.of();
        return entityManager.createQuery(
                "from MicroAstRunAntibiotic r where r.astRunId in (:runIds)"
                        + " and r.notTestedReason is not null order by r.astRunId, r.displayOrder",
                MicroAstRunAntibiotic.class).setParameter("runIds", runIds).getResultList();
    }
}
