package org.openelisglobal.inventory.daoimpl;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.inventory.dao.InventoryUsageDAO;
import org.openelisglobal.inventory.valueholder.InventoryUsage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class InventoryUsageDAOImpl extends BaseDAOImpl<InventoryUsage, Long> implements InventoryUsageDAO {

    public InventoryUsageDAOImpl() {
        super(InventoryUsage.class);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByTestResultId(Long testResultId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryUsage u WHERE u.testResultId = :testResultId ORDER BY u.usageDate DESC";
            Query<InventoryUsage> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryUsage.class);
            query.setParameter("testResultId", testResultId);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting usage by test result ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByLotId(Long lotId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryUsage u WHERE u.lot.id = :lotId ORDER BY u.usageDate DESC";
            Query<InventoryUsage> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryUsage.class);
            query.setParameter("lotId", lotId);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting usage by lot ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByInventoryItemId(Long itemId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryUsage u WHERE u.inventoryItem.id = :itemId ORDER BY u.usageDate DESC";
            Query<InventoryUsage> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryUsage.class);
            query.setParameter("itemId", itemId);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting usage by inventory item ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByAnalysisId(Long analysisId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryUsage u WHERE u.analysisId = :analysisId ORDER BY u.usageDate DESC";
            Query<InventoryUsage> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryUsage.class);
            query.setParameter("analysisId", analysisId);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting usage by analysis ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByAnalysisIdChronological(Long analysisId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryUsage u JOIN FETCH u.inventoryItem JOIN FETCH u.lot"
                    + " WHERE u.analysisId = :analysisId ORDER BY u.usageDate ASC, u.id ASC";
            Query<InventoryUsage> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryUsage.class);
            query.setParameter("analysisId", analysisId);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting chronological usage by analysis ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryUsage> getByDateRange(Timestamp startDate, Timestamp endDate) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryUsage u JOIN FETCH u.inventoryItem JOIN FETCH u.lot"
                    + " WHERE u.usageDate >= :startDate AND u.usageDate < :endDate ORDER BY u.usageDate DESC";
            Query<InventoryUsage> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryUsage.class);
            query.setParameter("startDate", startDate);
            query.setParameter("endDate", endDate);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting usage by date range", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<DailyUsage> getDailyTotals(Timestamp startDate, Timestamp endDate) throws LIMSRuntimeException {
        try {
            String hql = "SELECT u.inventoryItem.id, cast(u.usageDate as date), SUM(u.quantityUsed)"
                    + " FROM InventoryUsage u WHERE u.usageDate >= :startDate AND u.usageDate < :endDate"
                    + " GROUP BY u.inventoryItem.id, cast(u.usageDate as date)";
            Query<Object[]> query = entityManager.unwrap(Session.class).createQuery(hql, Object[].class);
            query.setParameter("startDate", startDate);
            query.setParameter("endDate", endDate);
            List<DailyUsage> totals = new ArrayList<>();
            for (Object[] row : query.list()) {
                totals.add(new DailyUsage((Long) row[0], ((java.sql.Date) row[1]).toLocalDate(),
                        ((Number) row[2]).doubleValue()));
            }
            return totals;
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting daily usage totals", e);
        }
    }
}
