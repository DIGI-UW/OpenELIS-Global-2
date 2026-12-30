package org.openelisglobal.audittrail.daoimpl;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.apache.commons.validator.GenericValidator;
import org.hibernate.HibernateException;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.audittrail.dao.HistoryDAO;
import org.openelisglobal.audittrail.valueholder.History;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class HistoryDAOImpl extends BaseDAOImpl<History, String> implements HistoryDAO {
    HistoryDAOImpl() {
        super(History.class);
    }

    @Override
    public List<History> getHistoryByRefIdAndRefTableId(String refId, String tableId) throws LIMSRuntimeException {
        History history = new History();
        history.setReferenceId(refId);
        history.setReferenceTable(tableId);
        return getHistoryByRefIdAndRefTableId(history);
    }

    @Override
    @Transactional(readOnly = true)
    public List<History> getHistoryByRefIdAndRefTableId(History history) throws LIMSRuntimeException {
        String refId = history.getReferenceKey() != null ? history.getReferenceKey() : history.getReferenceId();
        String tableId = history.getReferenceTable();
        List<History> list;

        try {
            String sql = "from History h where " + referenceProperty(refId)
                    + " = :refId and h.referenceTable = :tableId order by" + " h.timestamp desc, h.activity desc";
            Query<History> query = entityManager.unwrap(Session.class).createQuery(sql, History.class);
            query.setParameter("refId", refId);
            query.setParameter("tableId", tableId);
            list = query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in AuditTrail getHistoryByRefIdAndRefTableId()", e);
        }
        return list;
    }

    @Override
    @Transactional(readOnly = true)
    public List<History> getSystemEventHistory(Timestamp startDate, Timestamp endDate, String sysUserId,
            List<String> referenceTableIds, String activity, String search, String referenceId, int page, int pageSize)
            throws LIMSRuntimeException {
        // sysUserId binds through LIMSStringNumberUserType, which calls
        // Integer.parseInt during binding; short-circuit to an empty result for
        // non-numeric input so bad client filters don't surface as 500s.
        if (sysUserId != null && !sysUserId.isEmpty() && !GenericValidator.isInt(sysUserId)) {
            return Collections.emptyList();
        }
        try {
            StringBuilder hql = new StringBuilder("from History h where 1=1");
            appendFilters(hql, startDate, endDate, sysUserId, referenceTableIds, activity, search, referenceId);
            hql.append(" order by h.timestamp desc");

            Query<History> query = entityManager.unwrap(Session.class).createQuery(hql.toString(), History.class);
            setFilterParameters(query, startDate, endDate, sysUserId, referenceTableIds, activity, search, referenceId);
            query.setFirstResult((page - 1) * pageSize);
            query.setMaxResults(pageSize);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in HistoryDAOImpl getSystemEventHistory()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public long getSystemEventHistoryCount(Timestamp startDate, Timestamp endDate, String sysUserId,
            List<String> referenceTableIds, String activity, String search, String referenceId)
            throws LIMSRuntimeException {
        if (sysUserId != null && !sysUserId.isEmpty() && !GenericValidator.isInt(sysUserId)) {
            return 0L;
        }
        try {
            StringBuilder hql = new StringBuilder("select count(*) from History h where 1=1");
            appendFilters(hql, startDate, endDate, sysUserId, referenceTableIds, activity, search, referenceId);

            Query<Long> query = entityManager.unwrap(Session.class).createQuery(hql.toString(), Long.class);
            setFilterParameters(query, startDate, endDate, sysUserId, referenceTableIds, activity, search, referenceId);
            return query.uniqueResult();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in HistoryDAOImpl getSystemEventHistoryCount()", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<History> getSystemEventHistory(Timestamp startDate, Timestamp endDate, String sysUserId,
            Map<String, String> referenceTargets, String activity, String search, int page, int pageSize)
            throws LIMSRuntimeException {
        if (sysUserId != null && !sysUserId.isEmpty() && !GenericValidator.isInt(sysUserId)) {
            return Collections.emptyList();
        }
        List<Map.Entry<String, String>> validTargets = sanitizeTargets(referenceTargets);
        if (validTargets.isEmpty()) {
            return Collections.emptyList();
        }
        int safePage = Math.max(1, page);
        int safePageSize = Math.max(1, pageSize);
        long firstResult = (long) (safePage - 1) * safePageSize;
        if (firstResult > Integer.MAX_VALUE) {
            return Collections.emptyList();
        }
        try {
            StringBuilder hql = new StringBuilder("from History h where 1=1");
            appendTargetFilters(hql, validTargets);
            appendFilters(hql, startDate, endDate, sysUserId, null, activity, search, null);
            hql.append(" order by h.timestamp desc, h.id desc");

            Query<History> query = entityManager.unwrap(Session.class).createQuery(hql.toString(), History.class);
            setTargetParameters(query, validTargets);
            setFilterParameters(query, startDate, endDate, sysUserId, null, activity, search, null);
            query.setFirstResult((int) firstResult);
            query.setMaxResults(safePageSize);
            return query.list();
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in HistoryDAOImpl getSystemEventHistory(targets)", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public long getSystemEventHistoryCount(Timestamp startDate, Timestamp endDate, String sysUserId,
            Map<String, String> referenceTargets, String activity, String search) throws LIMSRuntimeException {
        if (sysUserId != null && !sysUserId.isEmpty() && !GenericValidator.isInt(sysUserId)) {
            return 0L;
        }
        List<Map.Entry<String, String>> validTargets = sanitizeTargets(referenceTargets);
        if (validTargets.isEmpty()) {
            return 0L;
        }
        try {
            StringBuilder hql = new StringBuilder("select count(*) from History h where 1=1");
            appendTargetFilters(hql, validTargets);
            appendFilters(hql, startDate, endDate, sysUserId, null, activity, search, null);

            Query<Long> query = entityManager.unwrap(Session.class).createQuery(hql.toString(), Long.class);
            setTargetParameters(query, validTargets);
            setFilterParameters(query, startDate, endDate, sysUserId, null, activity, search, null);
            Long count = query.uniqueResult();
            return count != null ? count : 0L;
        } catch (HibernateException e) {
            LogEvent.logError(e);
            throw new LIMSRuntimeException("Error in HistoryDAOImpl getSystemEventHistoryCount(targets)", e);
        }
    }

    private List<Map.Entry<String, String>> sanitizeTargets(Map<String, String> referenceTargets) {
        if (referenceTargets == null || referenceTargets.isEmpty()) {
            return Collections.emptyList();
        }
        List<Map.Entry<String, String>> valid = new ArrayList<>();
        for (Map.Entry<String, String> entry : referenceTargets.entrySet()) {
            String refTableId = entry.getKey();
            String refId = entry.getValue();
            if (refTableId == null || refTableId.isEmpty() || !GenericValidator.isInt(refTableId)) {
                continue;
            }
            if (refId == null || refId.isEmpty()) {
                continue;
            }
            if ("h.referenceId".equals(referenceProperty(refId)) && !GenericValidator.isInt(refId)) {
                continue;
            }
            valid.add(Map.entry(refTableId, refId));
        }
        return valid;
    }

    private void appendTargetFilters(StringBuilder hql, List<Map.Entry<String, String>> targets) {
        hql.append(" and (");
        for (int i = 0; i < targets.size(); i++) {
            if (i > 0) {
                hql.append(" or ");
            }
            hql.append("(h.referenceTable = :targetTable").append(i).append(" and ")
                    .append(referenceProperty(targets.get(i).getValue())).append(" = :targetId").append(i).append(")");
        }
        hql.append(")");
    }

    private void setTargetParameters(Query<?> query, List<Map.Entry<String, String>> targets) {
        for (int i = 0; i < targets.size(); i++) {
            query.setParameter("targetTable" + i, targets.get(i).getKey());
            query.setParameter("targetId" + i, targets.get(i).getValue());
        }
    }

    private String referenceProperty(String referenceId) {
        return referenceId == null || referenceId.matches("\\d+") ? "h.referenceId" : "h.referenceKey";
    }

    private void appendFilters(StringBuilder hql, Timestamp startDate, Timestamp endDate, String sysUserId,
            List<String> referenceTableIds, String activity, String search, String referenceId) {
        if (startDate != null) {
            hql.append(" and h.timestamp >= :startDate");
        }
        if (endDate != null) {
            hql.append(" and h.timestamp <= :endDate");
        }
        if (sysUserId != null && !sysUserId.isEmpty()) {
            hql.append(" and h.sysUserId = :sysUserId");
        }
        if (referenceTableIds != null && !referenceTableIds.isEmpty()) {
            hql.append(" and h.referenceTable in (:referenceTableIds)");
        }
        if (activity != null && !activity.isEmpty()) {
            hql.append(" and h.activity = :activity");
        }
        if (search != null && !search.isEmpty()) {
            hql.append(" and (cast(h.referenceId as string) like :search or h.referenceKey like :search)");
        }
        if (referenceId != null && !referenceId.isEmpty()) {
            hql.append(" and ").append(referenceProperty(referenceId)).append(" = :referenceId");
        }
    }

    private void setFilterParameters(Query<?> query, Timestamp startDate, Timestamp endDate, String sysUserId,
            List<String> referenceTableIds, String activity, String search, String referenceId) {
        if (startDate != null) {
            query.setParameter("startDate", startDate);
        }
        if (endDate != null) {
            query.setParameter("endDate", endDate);
        }
        if (sysUserId != null && !sysUserId.isEmpty()) {
            query.setParameter("sysUserId", sysUserId);
        }
        if (referenceTableIds != null && !referenceTableIds.isEmpty()) {
            query.setParameterList("referenceTableIds", referenceTableIds);
        }
        if (activity != null && !activity.isEmpty()) {
            query.setParameter("activity", activity);
        }
        if (search != null && !search.isEmpty()) {
            query.setParameter("search", "%" + search + "%");
        }
        if (referenceId != null && !referenceId.isEmpty()) {
            query.setParameter("referenceId", referenceId);
        }
    }
}
