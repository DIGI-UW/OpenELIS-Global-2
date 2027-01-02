package org.openelisglobal.analyzer.dao;

import java.util.Collection;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.analyzer.valueholder.AnalyzerMaintenanceEvent;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class AnalyzerMaintenanceEventDAOImpl extends BaseDAOImpl<AnalyzerMaintenanceEvent, String>
        implements AnalyzerMaintenanceEventDAO {

    public AnalyzerMaintenanceEventDAOImpl() {
        super(AnalyzerMaintenanceEvent.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AnalyzerMaintenanceEvent> findEvents(Collection<String> analyzerIds, boolean includeArchived) {
        boolean scoped = analyzerIds != null && !analyzerIds.isEmpty();
        StringBuilder hql = new StringBuilder("SELECT e FROM AnalyzerMaintenanceEvent e WHERE 1 = 1");
        if (scoped) {
            hql.append(" AND e.analyzerId IN (:analyzerIds)");
        }
        if (!includeArchived) {
            hql.append(" AND e.archived = false");
        }
        hql.append(" ORDER BY e.performedDate DESC, e.id DESC");
        Query<AnalyzerMaintenanceEvent> query = entityManager.unwrap(Session.class).createQuery(hql.toString(),
                AnalyzerMaintenanceEvent.class);
        if (scoped) {
            query.setParameterList("analyzerIds", analyzerIds);
        }
        return query.getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<String> changesBy(String eventId, String userId) {
        return entityManager
                .createNativeQuery("SELECT convert_from(h.changes, 'UTF8') FROM clinlims.history h"
                        + " JOIN clinlims.reference_tables r ON r.id = h.reference_table"
                        + " WHERE lower(r.name) = 'analyzer_maintenance_event' AND h.activity = 'U'"
                        + " AND h.changes IS NOT NULL AND h.reference_id = CAST(:eventId AS numeric)"
                        + " AND h.sys_user_id = CAST(:userId AS numeric) ORDER BY h.id")
                .setParameter("eventId", eventId).setParameter("userId", userId).getResultList();
    }

    @Override
    public void lockAlerts() {
        entityManager.createNativeQuery("SELECT CAST(pg_advisory_xact_lock(1015, 1) AS text)").getSingleResult();
    }
}
