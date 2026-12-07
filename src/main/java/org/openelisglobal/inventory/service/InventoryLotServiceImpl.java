package org.openelisglobal.inventory.service;

import java.sql.Timestamp;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openelisglobal.common.exception.LocalizedValidationException;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.CodeGenerator;
import org.openelisglobal.inventory.dao.InventoryLotDAO;
import org.openelisglobal.inventory.valueholder.InventoryEnums.LotStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.QCStatus;
import org.openelisglobal.inventory.valueholder.InventoryEnums.TransactionType;
import org.openelisglobal.inventory.valueholder.InventoryItem;
import org.openelisglobal.inventory.valueholder.InventoryLot;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryLotServiceImpl extends AuditableBaseObjectServiceImpl<InventoryLot, Long>
        implements InventoryLotService {

    // Matches the inventory_lot.barcode column length.
    private static final int BARCODE_MAX_LENGTH = 100;

    @Autowired
    private InventoryLotDAO inventoryLotDAO;

    @Autowired
    private InventoryTransactionService transactionService;

    public InventoryLotServiceImpl() {
        super(InventoryLot.class);
    }

    @Override
    protected InventoryLotDAO getBaseObjectDAO() {
        return inventoryLotDAO;
    }

    @Override
    @Transactional
    public Long insert(InventoryLot lot) {
        lot.setBarcode(resolveBarcode(lot));
        return super.insert(lot);
    }

    // Minting a replacement here would orphan the label already printed.
    @Override
    @Transactional
    public InventoryLot update(InventoryLot lot) {
        normalizeBarcode(lot);
        return super.update(lot);
    }

    /**
     * The lot barcode is the lab's own scannable label, so insert mints one from
     * the item code and lot number when the user supplies none.
     */
    private String resolveBarcode(InventoryLot lot) {
        String supplied = lot.getBarcode();
        if (supplied == null || supplied.trim().isEmpty()) {
            return CodeGenerator.generateFromName(barcodeSeed(lot), BARCODE_MAX_LENGTH, "LOT", this::barcodeExists);
        }
        String barcode = CodeGenerator.normalize(supplied, BARCODE_MAX_LENGTH);
        rejectIfHeldByAnotherLot(barcode, lot.getId());
        return barcode;
    }

    // barcode is UNIQUE and nullable: '' would make barcode-less lots collide.
    private void normalizeBarcode(InventoryLot lot) {
        String barcode = lot.getBarcode() == null ? null : lot.getBarcode().trim();
        if (barcode == null || barcode.isEmpty()) {
            lot.setBarcode(null);
            return;
        }
        if (isFirstBarcode(lot)) {
            barcode = CodeGenerator.normalize(barcode, BARCODE_MAX_LENGTH);
        }
        lot.setBarcode(barcode);
        rejectIfHeldByAnotherLot(barcode, lot.getId());
    }

    /**
     * True when the stored row carries no barcode, so update reshapes a first
     * assignment the way insert does and leaves every later save alone.
     */
    private boolean isFirstBarcode(InventoryLot lot) {
        if (lot.getId() == null) {
            return true;
        }
        String stored = inventoryLotDAO.get(lot.getId()).map(InventoryLot::getBarcode).orElse(null);
        return stored == null || stored.trim().isEmpty();
    }

    private void rejectIfHeldByAnotherLot(String barcode, Long lotId) {
        InventoryLot holder = inventoryLotDAO.getByBarcode(barcode);
        if (holder != null && !holder.getId().equals(lotId)) {
            throw new LocalizedValidationException("inventory.lot.error.duplicateBarcode",
                    "Barcode " + barcode + " is already assigned to lot " + holder.getLotNumber(),
                    Map.of("barcode", barcode, "lotNumber", holder.getLotNumber()));
        }
    }

    @Override
    @Transactional
    public InventoryLot getForUpdate(Long lotId) {
        return inventoryLotDAO.getForUpdate(lotId);
    }

    @Override
    @Transactional
    public void refreshForUpdate(InventoryLot lot) {
        inventoryLotDAO.refreshForUpdate(lot);
    }

    /**
     * Item code plus lot number, so a human can still identify the lot when the
     * printed barcode is damaged; falls back to whichever half is present.
     */
    private String barcodeSeed(InventoryLot lot) {
        String itemCode = lot.getInventoryItem() != null ? lot.getInventoryItem().getCode() : null;
        String lotNumber = lot.getLotNumber();
        if (itemCode == null || itemCode.trim().isEmpty()) {
            return lotNumber;
        }
        if (lotNumber == null || lotNumber.trim().isEmpty()) {
            return itemCode;
        }
        // A lot number generated from the item code must not be prefixed again.
        if (toComparable(lotNumber).startsWith(toComparable(itemCode))) {
            return lotNumber;
        }
        return itemCode + "-" + lotNumber;
    }

    /**
     * Same shape CodeGenerator applies, so prefix check and lookup see final form.
     */
    private static String toComparable(String value) {
        return value.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    private boolean barcodeExists(String barcode) {
        return inventoryLotDAO.getByBarcode(barcode) != null;
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getAvailableLotsByItemFEFO(Long itemId) {
        return inventoryLotDAO.getAvailableLotsByItemFEFO(itemId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getByStatus(LotStatus status) {
        return inventoryLotDAO.getByStatus(status);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getByInventoryItemId(Long itemId) {
        return inventoryLotDAO.getByInventoryItemId(itemId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getExpiringLots(int daysFromNow) {
        return inventoryLotDAO.getExpiringLots(daysFromNow);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getExpiredActiveLots() {
        return inventoryLotDAO.getExpiredActiveLots();
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getStockedLotsExpiringWithin(int daysAhead) {
        return inventoryLotDAO.getStockedLotsExpiringWithin(daysAhead);
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryLot getByLotNumber(String lotNumber) {
        return inventoryLotDAO.getByLotNumber(lotNumber);
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryLot getByBarcode(String barcode) {
        if (barcode == null || barcode.trim().isEmpty()) {
            return null;
        }
        InventoryLot exact = inventoryLotDAO.getByBarcode(barcode.trim());
        if (exact != null) {
            return exact;
        }
        // Retry rather than replace: older rows need not be upper-kebab.
        String normalized = toComparable(barcode);
        return normalized.isEmpty() ? null : inventoryLotDAO.getByBarcode(normalized);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> getLotsByItemFIFO(Long itemId) {
        return inventoryLotDAO.getLotsByItemFIFO(itemId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventoryLot> searchLotsByLotNumber(String query, int limit) {
        return inventoryLotDAO.searchLotsByLotNumber(query, limit);
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryLot getByFhirUuid(String fhirUuid) {
        return inventoryLotDAO.getByFhirUuid(fhirUuid);
    }

    @Override
    @Transactional(readOnly = true)
    public Double getTotalCurrentQuantity(Long itemId) {
        Integer total = inventoryLotDAO.getTotalCurrentQuantity(itemId);
        return total != null ? total.doubleValue() : 0.0;
    }

    @Override
    @Transactional
    public InventoryLot openLot(Long lotId, Timestamp openedDate, String sysUserId) {
        InventoryLot lot = get(lotId);
        if (lot == null) {
            throw new IllegalArgumentException("Lot not found: " + lotId);
        }

        if (lot.getStatus() != LotStatus.ACTIVE) {
            throw new IllegalStateException("Can only open lots with ACTIVE status");
        }

        // Update status to IN_USE
        lot.setStatus(LotStatus.IN_USE);
        lot.setDateOpened(openedDate);

        InventoryItem item = lot.getInventoryItem();
        if (item != null && item.getStabilityAfterOpening() != null) {
            Calendar cal = Calendar.getInstance();
            cal.setTime(openedDate);
            cal.add(Calendar.DAY_OF_MONTH, item.getStabilityAfterOpening());
            lot.setCalculatedExpiryAfterOpening(new Timestamp(cal.getTimeInMillis()));
        }

        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
        update(lot);

        // Record transaction
        transactionService.recordTransaction(lotId, TransactionType.OPENING, 0.0, // No quantity change
                lot.getCurrentQuantity(), null, null, "Lot opened", sysUserId);

        return lot;
    }

    @Override
    @Transactional
    public InventoryLot updateQCStatus(Long lotId, QCStatus qcStatus, String notes, String sysUserId) {
        InventoryLot lot = get(lotId);
        if (lot == null) {
            throw new IllegalArgumentException("Lot not found: " + lotId);
        }

        QCStatus oldStatus = lot.getQcStatus();
        lot.setQcStatus(qcStatus);
        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
        update(lot);

        // Build transaction notes
        String transactionNotes = buildQCStatusNotes(oldStatus, qcStatus, notes);

        // Record transaction
        transactionService.recordTransaction(lotId, TransactionType.QC_TEST, 0.0, // No quantity change
                lot.getCurrentQuantity(), null, null, transactionNotes, sysUserId);

        return lot;
    }

    @Override
    @Transactional
    public InventoryLot updateLotStatus(Long lotId, LotStatus status, String sysUserId) {
        InventoryLot lot = get(lotId);
        if (lot == null) {
            throw new IllegalArgumentException("Lot not found: " + lotId);
        }

        refuseStatusThatMovesStock(lot, status);

        lot.setStatus(status);
        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
        update(lot);

        return lot;
    }

    @Override
    public void refuseStatusThatMovesStock(InventoryLot lot, LotStatus status) {
        // Dispose and adjust write the transaction; a bare status change would skip it.
        if (status == LotStatus.DISPOSED
                || (status == LotStatus.CONSUMED && lot.getCurrentQuantity() != null && lot.getCurrentQuantity() > 0)) {
            throw new IllegalStateException(
                    "Lot " + lot.getLotNumber() + " cannot be set to " + status + " here; use dispose or adjust");
        }
    }

    @Override
    @Transactional
    public InventoryLot adjustLotQuantity(Long lotId, Double newQuantity, String reason, String notes,
            String sysUserId) {
        InventoryLot lot = get(lotId);
        if (lot == null) {
            throw new IllegalArgumentException("Lot not found: " + lotId);
        }

        if (lot.getStatus() == LotStatus.DISPOSED || lot.getStatus() == LotStatus.CONSUMED) {
            throw new IllegalStateException("Cannot adjust a " + lot.getStatus() + " lot: " + lot.getLotNumber());
        }

        if (newQuantity < 0) {
            throw new IllegalArgumentException("Quantity cannot be negative");
        }

        Double oldQuantity = lot.getCurrentQuantity();
        Double quantityChange = newQuantity - oldQuantity;

        lot.setCurrentQuantity(newQuantity);
        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));

        // Update status based on quantity
        if (newQuantity == 0) {
            lot.setStatus(LotStatus.CONSUMED);
        }

        update(lot);

        // Record transaction
        String transactionNotes = notes == null || notes.trim().isEmpty()
                ? (reason != null ? reason : "Manual quantity adjustment")
                : buildReasonAndNotes(reason, notes);
        transactionService.recordTransaction(lotId, TransactionType.ADJUSTMENT, quantityChange, newQuantity, null, null,
                transactionNotes, sysUserId);

        return lot;
    }

    @Override
    @Transactional
    public InventoryLot disposeLot(Long lotId, String reason, String notes, String sysUserId) {
        InventoryLot lot = get(lotId);
        if (lot == null) {
            throw new IllegalArgumentException("Lot not found: " + lotId);
        }

        if (lot.getStatus() == LotStatus.DISPOSED) {
            throw new IllegalStateException("Lot already disposed: " + lot.getLotNumber());
        }

        Double quantityDisposed = lot.getCurrentQuantity();
        lot.setCurrentQuantity(0.0);
        lot.setStatus(LotStatus.DISPOSED);
        lot.setSysUserId(sysUserId);
        lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
        update(lot);

        // Record transaction with reason and notes
        String transactionNotes = buildReasonAndNotes(reason, notes);
        transactionService.recordTransaction(lotId, TransactionType.DISPOSAL, -quantityDisposed, 0.0, null, null,
                transactionNotes, sysUserId);

        return lot;
    }

    private String buildReasonAndNotes(String reason, String notes) {
        StringBuilder sb = new StringBuilder();
        if (reason != null && !reason.trim().isEmpty()) {
            sb.append("Reason: ").append(reason);
        }
        if (notes != null && !notes.trim().isEmpty()) {
            if (sb.length() > 0) {
                sb.append(". ");
            }
            sb.append("Notes: ").append(notes);
        }
        return sb.length() > 0 ? sb.toString() : "Lot disposed";
    }

    private String buildQCStatusNotes(QCStatus oldStatus, QCStatus newStatus, String notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("QC status changed from ").append(oldStatus).append(" to ").append(newStatus);
        if (notes != null && !notes.trim().isEmpty()) {
            sb.append(". Notes: ").append(notes);
        }
        return sb.toString();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isLotExpired(Long lotId) {
        InventoryLot lot = get(lotId);
        return lot != null && lot.isExpired();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isLotAvailable(Long lotId) {
        InventoryLot lot = get(lotId);
        return lot != null && lot.isAvailableForUse();
    }

    @Override
    @Transactional
    public int processExpiredLots() {
        List<InventoryLot> expiredLots = getExpiredActiveLots();
        int count = 0;

        for (InventoryLot lot : expiredLots) {
            lot.setStatus(LotStatus.EXPIRED);
            lot.setLastupdated(new Timestamp(System.currentTimeMillis()));
            update(lot);
            count++;

            // Record transaction
            transactionService.recordTransaction(lot.getId(), TransactionType.MANUAL, 0.0, lot.getCurrentQuantity(),
                    null, null, "Automatically marked as expired", "SYSTEM");
        }

        return count;
    }
}
