package org.openelisglobal.inventory.daoimpl;

import jakarta.persistence.LockModeType;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hibernate.Session;
import org.hibernate.query.Query;
import org.openelisglobal.common.daoimpl.BaseDAOImpl;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.inventory.dao.InventoryLotDAO;
import org.openelisglobal.inventory.valueholder.InventoryEnums.LotStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Transactional
public class InventoryLotDAOImpl extends BaseDAOImpl<InventoryLot, Long> implements InventoryLotDAO {

    public InventoryLotDAOImpl() {
        super(InventoryLot.class);
    }

    @Override
    public InventoryLot getForUpdate(Long lotId) throws LIMSRuntimeException {
        try {
            return entityManager.find(InventoryLot.class, lotId, LockModeType.PESSIMISTIC_WRITE);
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error locking inventory lot for update", e);
        }
    }

    @Override
    public void refreshForUpdate(InventoryLot lot) throws LIMSRuntimeException {
        try {
            entityManager.refresh(lot, LockModeType.PESSIMISTIC_WRITE);
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error locking inventory lot for update", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getByInventoryItemId(Long itemId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l WHERE l.inventoryItem.id = :itemId ORDER BY l.expirationDate";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("itemId", itemId);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lots by inventory item ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getAvailableLotsByItemFEFO(Long itemId) throws LIMSRuntimeException {
        try {
            // CRITICAL: FEFO (First Expired, First Out) query
            // Returns lots sorted by earliest expiration date first
            // Only includes lots that are:
            // - ACTIVE or IN_USE status
            // - QC status PASSED
            // - Have quantity available (currentQuantity > 0)
            // - Not past their effective expiry
            String hql = "FROM InventoryLot l " + "WHERE l.inventoryItem.id = :itemId "
                    + "AND (l.status = :activeStatus OR l.status = :inUseStatus) " + "AND l.qcStatus = :passedStatus "
                    + "AND l.currentQuantity > 0 " + "AND (l.expirationDate IS NULL OR l.expirationDate >= :now) "
                    + "AND (l.calculatedExpiryAfterOpening IS NULL OR l.calculatedExpiryAfterOpening >= :now) "
                    // Use the lowest of the printed expiration date and calculated
                    // expiration date, ignoring any null values
                    + "ORDER BY least(l.expirationDate, l.calculatedExpiryAfterOpening) ASC NULLS LAST";

            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("itemId", itemId);
            query.setParameter("activeStatus", LotStatus.ACTIVE);
            query.setParameter("inUseStatus", LotStatus.IN_USE);
            query.setParameter("passedStatus", QCStatus.PASSED);
            query.setParameter("now", new Timestamp(System.currentTimeMillis()));
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting available lots by item (FEFO)", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getExpiringLots(int daysAhead) throws LIMSRuntimeException {
        try {
            Timestamp futureDate = new Timestamp(System.currentTimeMillis() + ((long) daysAhead * 24 * 60 * 60 * 1000));
            Timestamp now = new Timestamp(System.currentTimeMillis());

            String hql = "FROM InventoryLot l " + "WHERE (l.status = :activeStatus OR l.status = :inUseStatus) "
                    + "AND (l.expirationDate BETWEEN :now AND :futureDate "
                    + "     OR l.calculatedExpiryAfterOpening BETWEEN :now AND :futureDate) "
                    + "ORDER BY l.expirationDate ASC NULLS LAST";

            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("activeStatus", LotStatus.ACTIVE);
            query.setParameter("inUseStatus", LotStatus.IN_USE);
            query.setParameter("now", now);
            query.setParameter("futureDate", futureDate);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting expiring lots", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getExpiredActiveLots() throws LIMSRuntimeException {
        try {
            Timestamp now = new Timestamp(System.currentTimeMillis());

            String hql = "FROM InventoryLot l " + "WHERE l.status = :activeStatus "
                    + "AND (l.expirationDate < :now OR l.calculatedExpiryAfterOpening < :now) "
                    + "ORDER BY l.expirationDate";

            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("activeStatus", LotStatus.ACTIVE);
            query.setParameter("now", now);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting expired active lots", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getStockedLotsExpiringWithin(int daysAhead) throws LIMSRuntimeException {
        try {
            Timestamp cutoff = new Timestamp(System.currentTimeMillis() + ((long) daysAhead * 24 * 60 * 60 * 1000));
            String hql = "FROM InventoryLot l WHERE l.status IN (:statuses) AND l.currentQuantity > 0"
                    + " AND coalesce(least(l.expirationDate, l.calculatedExpiryAfterOpening), l.expirationDate,"
                    + " l.calculatedExpiryAfterOpening) < :cutoff ORDER BY l.expirationDate";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameterList("statuses", List.of(LotStatus.ACTIVE, LotStatus.IN_USE));
            query.setParameter("cutoff", cutoff);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting stocked lots expiring within " + daysAhead + " days", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryLot getByLotNumber(String lotNumber) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l WHERE l.lotNumber = :lotNumber";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("lotNumber", lotNumber);
            query.setMaxResults(1);
            List<InventoryLot> results = query.list();
            return results.isEmpty() ? null : results.get(0);
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lot by lot number", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryLot getByBarcode(String barcode) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l WHERE l.barcode = :barcode";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("barcode", barcode);
            query.setMaxResults(1);
            List<InventoryLot> results = query.list();
            return results.isEmpty() ? null : results.get(0);
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lot by barcode", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getByQCStatus(QCStatus qcStatus) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l WHERE l.qcStatus = :qcStatus ORDER BY l.expirationDate";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("qcStatus", qcStatus);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lots by QC status", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getByStatus(LotStatus status) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l WHERE l.status = :status ORDER BY l.expirationDate";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("status", status);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lots by status", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Double getTotalCurrentQuantity(Long itemId) throws LIMSRuntimeException {
        try {
            String sql = "SELECT COALESCE(SUM(current_quantity), 0.0) FROM clinlims.inventory_lot "
                    + "WHERE inventory_item_id = ?1 " + "AND status IN ('ACTIVE', 'IN_USE')";

            Number result = (Number) entityManager.createNativeQuery(sql).setParameter(1, itemId).getSingleResult();

            return result != null ? result.doubleValue() : 0.0;
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting total current quantity", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Double> getAvailableQuantityByItem() throws LIMSRuntimeException {
        try {
            // Restates InventoryLot#countsAsAvailableStock(); change the two together.
            String hql = "SELECT l.inventoryItem.id, SUM(l.currentQuantity) FROM InventoryLot l"
                    + " WHERE l.status IN (:statuses) AND l.qcStatus IN (:qcStatuses) AND l.currentQuantity > 0"
                    + " AND (l.expirationDate IS NULL OR l.expirationDate >= :now)"
                    + " AND (l.calculatedExpiryAfterOpening IS NULL OR l.calculatedExpiryAfterOpening >= :now)"
                    + " GROUP BY l.inventoryItem.id";
            Query<Object[]> query = entityManager.unwrap(Session.class).createQuery(hql, Object[].class);
            query.setParameterList("statuses", List.of(LotStatus.ACTIVE, LotStatus.IN_USE));
            query.setParameterList("qcStatuses", List.of(QCStatus.PASSED, QCStatus.PENDING));
            query.setParameter("now", new Timestamp(System.currentTimeMillis()));

            Map<Long, Double> quantities = new HashMap<>();
            for (Object[] row : query.list()) {
                quantities.put((Long) row[0], (Double) row[1]);
            }
            return quantities;
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting available quantity by item", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getLotsByItemFIFO(Long itemId) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l JOIN FETCH l.inventoryItem " + "WHERE l.inventoryItem.id = :itemId "
                    + "AND l.status IN (:statuses) " + "ORDER BY l.receiptDate ASC NULLS LAST, l.id ASC";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("itemId", itemId);
            query.setParameterList("statuses", List.of(LotStatus.ACTIVE, LotStatus.IN_USE, LotStatus.EXPIRED));
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lots by item (FIFO)", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> searchLotsByLotNumber(String searchTerm, int limit) throws LIMSRuntimeException {
        if (searchTerm == null || searchTerm.isBlank() || limit <= 0) {
            return List.of();
        }
        try {
            String hql = "FROM InventoryLot l JOIN FETCH l.inventoryItem i " + "WHERE i.isActive = 'Y' "
                    + "AND l.status IN (:statuses) " + "AND LOWER(l.lotNumber) LIKE LOWER(:pattern) "
                    + "ORDER BY l.receiptDate ASC NULLS LAST, l.id ASC";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameterList("statuses", List.of(LotStatus.ACTIVE, LotStatus.IN_USE, LotStatus.EXPIRED));
            query.setParameter("pattern", "%" + searchTerm.trim() + "%");
            query.setMaxResults(limit);
            return query.list();
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error searching lots by lot number", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryLot getByFhirUuid(String fhirUuid) throws LIMSRuntimeException {
        try {
            String hql = "FROM InventoryLot l WHERE l.fhirUuid = :fhirUuid";
            Query<InventoryLot> query = entityManager.unwrap(Session.class).createQuery(hql, InventoryLot.class);
            query.setParameter("fhirUuid", java.util.UUID.fromString(fhirUuid));
            query.setMaxResults(1);
            List<InventoryLot> results = query.list();
            return results.isEmpty() ? null : results.get(0);
        } catch (Exception e) {
            throw new LIMSRuntimeException("Error getting lot by FHIR UUID", e);
        }
    }
}
