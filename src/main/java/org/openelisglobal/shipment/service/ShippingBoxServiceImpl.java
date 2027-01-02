package org.openelisglobal.shipment.service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.referral.service.ReferralService;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.referral.valueholder.ReferralStatus;
import org.openelisglobal.shipment.dao.BoxSampleItemDAO;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.fhir.ShipmentFhirImportService;
import org.openelisglobal.shipment.fhir.ShippingBoxFhirTransform;
import org.openelisglobal.shipment.valueholder.BoxState;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service layer for shipping box operations Per Constitution V.4: Services
 * compile all DTOs within transaction to prevent LazyInitializationException
 */
@Service
@Transactional
public class ShippingBoxServiceImpl implements ShippingBoxService {

    private static final Logger logger = LoggerFactory.getLogger(ShippingBoxServiceImpl.class);

    @Autowired
    private ShippingBoxDAO shippingBoxDAO;

    @Autowired
    private BoxSampleItemDAO boxSampleItemDAO;

    @Autowired
    private ShippingBoxFhirTransform shippingBoxFhirTransform;

    @Autowired
    private ShipmentFhirImportService shipmentFhirImportService;

    @Autowired
    private ReferralService referralService;

    @Autowired
    private SystemUserService systemUserService;

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getAllActiveBoxes() {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findAllActive();
            // Initialize lazy-loaded associations
            boxes.forEach(this::initializeLazyAssociations);
            return boxes;
        } catch (Exception e) {
            logger.error("Error getting all active shipping boxes", e);
            throw new LIMSRuntimeException("Error getting all active shipping boxes", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getActiveOutboundBoxes() {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findActiveByInbound(false);
            boxes.forEach(this::initializeLazyAssociations);
            return boxes;
        } catch (Exception e) {
            logger.error("Error getting active outbound shipping boxes", e);
            throw new LIMSRuntimeException("Error getting active outbound shipping boxes", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getIncomingBoxes() {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findActiveByInbound(true);
            boxes.forEach(this::initializeLazyAssociations);
            return boxes;
        } catch (Exception e) {
            logger.error("Error getting incoming shipping boxes", e);
            throw new LIMSRuntimeException("Error getting incoming shipping boxes", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ShippingBox getBoxById(Integer id) {
        try {
            ShippingBox box = shippingBoxDAO.get(id).orElse(null);
            initializeLazyAssociations(box);
            return box;
        } catch (Exception e) {
            logger.error("Error getting shipping box by ID", e);
            throw new LIMSRuntimeException("Error getting shipping box by ID", e);
        }
    }

    /**
     * Initialize lazy-loaded associations to prevent LazyInitializationException
     */
    private void initializeLazyAssociations(ShippingBox box) {
        if (box != null) {
            // Force initialization of destinationFacility
            if (box.getDestinationFacility() != null) {
                box.getDestinationFacility().getOrganizationName();
            }
            // Force initialization of createdBy
            if (box.getCreatedBy() != null) {
                box.getCreatedBy().getNameForDisplay();
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ShippingBox getBoxByBoxId(String boxId) {
        try {
            ShippingBox box = shippingBoxDAO.findByBoxId(boxId);
            initializeLazyAssociations(box);
            return box;
        } catch (Exception e) {
            logger.error("Error getting shipping box by boxId", e);
            throw new LIMSRuntimeException("Error getting shipping box by boxId", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ShippingBox getBoxByFhirUuid(UUID fhirUuid) {
        try {
            ShippingBox box = shippingBoxDAO.findByFhirUuid(fhirUuid);
            initializeLazyAssociations(box);
            return box;
        } catch (Exception e) {
            logger.error("Error getting shipping box by FHIR UUID", e);
            throw new LIMSRuntimeException("Error getting shipping box by FHIR UUID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getBoxesByState(BoxState state) {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findByState(state);
            boxes.forEach(this::initializeLazyAssociations);
            return boxes;
        } catch (Exception e) {
            logger.error("Error getting shipping boxes by state", e);
            throw new LIMSRuntimeException("Error getting shipping boxes by state", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getBoxesByEqaCycle(Long eqaCycleId) {
        try {
            return shippingBoxDAO.findByEqaCycleId(eqaCycleId);
        } catch (Exception e) {
            logger.error("Error getting shipping boxes by EQA cycle", e);
            throw new LIMSRuntimeException("Error getting shipping boxes by EQA cycle", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getBoxesByDestinationFacility(Integer facilityId) {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findByDestinationFacilityId(facilityId);
            boxes.forEach(this::initializeLazyAssociations);
            return boxes;
        } catch (Exception e) {
            logger.error("Error getting shipping boxes by destination facility", e);
            throw new LIMSRuntimeException("Error getting shipping boxes by destination facility", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShippingBox> getBoxesByCreatedDateRange(Timestamp startDate, Timestamp endDate) {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findByCreatedDateRange(startDate, endDate);
            boxes.forEach(this::initializeLazyAssociations);
            return boxes;
        } catch (Exception e) {
            logger.error("Error getting shipping boxes by created date range", e);
            throw new LIMSRuntimeException("Error getting shipping boxes by created date range", e);
        }
    }

    @Override
    public ShippingBox createBox(ShippingBox box) {
        try {
            Timestamp now = new Timestamp(System.currentTimeMillis());
            box.setCreatedDate(now);
            box.setLastupdated(now);
            box.setState(BoxState.DRAFT);
            box.setArchived(false);
            // A new box is empty whatever the caller says it holds. The count belongs to
            // the samples that are actually added afterwards, each of which moves it by
            // one; taking a figure from the caller as well counts every sample twice.
            box.setActualSampleCount(0);
            if (box.getCreatedBy() == null && box.getSystemUserId() != null) {
                box.setCreatedBy(systemUserService.getUserById(String.valueOf(box.getSystemUserId())));
            }

            Integer id = shippingBoxDAO.insert(box);
            logger.info("Created shipping box with ID: {}", id);

            ShippingBox createdBox = shippingBoxDAO.get(id).orElse(null);
            // Initialize lazy-loaded associations before returning
            initializeLazyAssociations(createdBox);

            // Sync to FHIR server asynchronously
            if (createdBox != null) {
                shippingBoxFhirTransform.syncToFhir(createdBox, true);
            }

            return createdBox;
        } catch (Exception e) {
            logger.error("Error creating shipping box", e);
            throw new LIMSRuntimeException("Error creating shipping box", e);
        }
    }

    @Override
    public ShippingBox updateBox(ShippingBox box) {
        try {
            box.setLastupdated(new Timestamp(System.currentTimeMillis()));
            shippingBoxDAO.update(box);
            logger.info("Updated shipping box with ID: {}", box.getId());

            // Initialize lazy-loaded associations before returning
            initializeLazyAssociations(box);
            return box;
        } catch (Exception e) {
            logger.error("Error updating shipping box", e);
            throw new LIMSRuntimeException("Error updating shipping box", e);
        }
    }

    @Override
    public void deleteBox(Integer id, Integer systemUserId) {
        try {
            ShippingBox box = shippingBoxDAO.get(id).orElse(null);
            if (box != null) {
                box.setArchived(true);
                box.setArchivedDate(new Timestamp(System.currentTimeMillis()));
                box.setLastupdated(new Timestamp(System.currentTimeMillis()));
                if (systemUserId != null) {
                    box.setSystemUserId(systemUserId);
                }
                shippingBoxDAO.update(box);
                logger.info("Archived shipping box with ID: {} by user: {}", id, systemUserId);
            }
        } catch (Exception e) {
            logger.error("Error deleting shipping box", e);
            throw new LIMSRuntimeException("Error deleting shipping box", e);
        }
    }

    @Override
    public ShippingBox changeBoxState(Integer id, BoxState newState, Integer systemUserId) {
        try {
            ShippingBox box = shippingBoxDAO.get(id)
                    .orElseThrow(() -> new IllegalArgumentException("Box not found with ID: " + id));

            // Validate state transition
            BoxState currentState = box.getState();
            if (currentState != null && !currentState.canTransitionTo(newState)) {
                throw new IllegalStateException("Invalid state transition from " + currentState + " to " + newState
                        + ". Allowed transitions: " + currentState.getAllowedTransitions());
            }

            if (newState == BoxState.SENT) {
                refuseIfTheBoxHoldsAClosedReferral(box);
            }

            // OGC-807: cannot reconcile a box while any contained referral is still
            // awaiting its result (non-terminal, not lost).
            if (newState == BoxState.RECONCILED) {
                long blocking = referralService.countReferralsBlockingReconcile(id);
                if (blocking > 0) {
                    throw new IllegalStateException("Cannot reconcile box " + id + ": " + blocking
                            + " referral(s) still awaiting result reconciliation");
                }
            }

            box.setState(newState);
            box.setLastupdated(new Timestamp(System.currentTimeMillis()));
            if (systemUserId != null) {
                box.setSystemUserId(systemUserId);
            }

            // Update date fields based on state
            Timestamp now = new Timestamp(System.currentTimeMillis());
            if (newState == BoxState.SENT) {
                box.setSentDate(now);
                dispatchBoxReferrals(id, now, systemUserId);
            } else if (newState == BoxState.RECEIVED) {
                box.setReceivedDate(now);
            } else if (newState == BoxState.RECONCILED) {
                box.setReconciledDate(now);
            }

            shippingBoxDAO.update(box);
            logger.info("Changed box {} state to {} by user: {}", id, newState, systemUserId);

            // Initialize lazy-loaded associations before returning
            initializeLazyAssociations(box);

            // Sync state change to FHIR server asynchronously
            shippingBoxFhirTransform.syncToFhir(box, false);

            // Taking delivery of an imported box completes the origin store's
            // SupplyDelivery, so the sender's monitor learns it arrived. Async and
            // non-fatal, like the sync above; a locally-created box is a no-op there.
            // The catch is not decoration: without @EnableAsync the call runs inline,
            // and a backflow fault must never undo a completed state change.
            if (newState == BoxState.RECEIVED) {
                try {
                    shipmentFhirImportService.completeRemoteSupplyDelivery(box);
                } catch (Exception e) {
                    logger.error("Delivery recorded but the origin store was not updated for box {}", box.getBoxId(),
                            e);
                }
            }

            return box;
        } catch (IllegalStateException | IllegalArgumentException e) {
            logger.error("State transition error: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Error changing box state", e);
            throw new LIMSRuntimeException("Error changing box state", e);
        }
    }

    private void refuseIfTheBoxHoldsAClosedReferral(ShippingBox box) {
        List<String> accessionNumbers = referralService.getReferralsByBoxId(box.getId()).stream()
                .filter(referral -> !UnassignedSampleItemServiceImpl.stillNeedsTheSpecimen(referral))
                .map(referral -> referral.getAnalysis().getSampleItem().getSample().getAccessionNumber()).distinct()
                .toList();
        if (!accessionNumbers.isEmpty()) {
            String samples = String.join(", ", accessionNumbers);
            throw new ShipmentRefusal(
                    "Box " + box.getBoxId() + " holds referrals that no longer wait for a specimen: " + samples,
                    "shipment.error.boxHoldsUnshippableReferral", Map.of("accessionNumbers", samples));
        }
    }

    @Override
    public ShippingBox receiveBox(Integer id, Integer systemUserId) {
        ShippingBox box = shippingBoxDAO.get(id)
                .orElseThrow(() -> new IllegalArgumentException("Box not found with ID: " + id));
        if (!Boolean.TRUE.equals(box.getInbound())) {
            throw new ShipmentRefusal(
                    "Box " + box.getBoxId() + " was sent by this laboratory, so only its destination receives it",
                    "shipment.error.receiveOwnBox", Map.of("boxId", box.getBoxId()));
        }
        return changeBoxState(id, BoxState.RECEIVED, systemUserId);
    }

    @Override
    public ShippingBox confirmDelivery(Integer id, Integer systemUserId) {
        ShippingBox box = shippingBoxDAO.get(id)
                .orElseThrow(() -> new IllegalArgumentException("Box not found with ID: " + id));
        if (Boolean.TRUE.equals(box.getInbound()) || box.getEqaCycleId() != null) {
            throw new IllegalStateException("Only a referral box this laboratory sent is confirmed as delivered");
        }
        return changeBoxState(id, BoxState.RECEIVED, systemUserId);
    }

    // Sending the box dispatches its DRAFT referrals (DRAFT -> REQUESTED) using the
    // send time as handoff. Filter to DRAFT so the transition guard never throws
    // and
    // poisons this transaction; other statuses are already past dispatch.
    private void dispatchBoxReferrals(Integer boxId, Timestamp handoff, Integer systemUserId) {
        if (systemUserId == null) {
            return;
        }
        String actorUserId = String.valueOf(systemUserId);
        for (Referral referral : referralService.getReferralsByBoxId(boxId)) {
            if (referral.getStatus() == ReferralStatus.DRAFT) {
                referralService.dispatchReferral(referral.getId(), handoff, actorUserId, null);
            }
        }
    }

    @Override
    public ShippingBox markReadyToSend(Integer id, Integer systemUserId) {
        try {
            shippingBoxDAO.get(id).orElseThrow(() -> new IllegalArgumentException("Box not found with ID: " + id));

            // Validate box has at least one item of contents — a patient sample item or
            // EQA panel material.
            int contentsCount = boxSampleItemDAO.countByShippingBoxId(id);
            if (contentsCount == 0) {
                throw new IllegalStateException("Cannot mark empty box as ready to send");
            }

            return changeBoxState(id, BoxState.READY_TO_SEND, systemUserId);
        } catch (IllegalStateException | IllegalArgumentException e) {
            // The empty-box refusal is the whole point of this method, so it must reach
            // the caller as itself rather than as a wrapped runtime fault.
            logger.error("Refused marking box ready to send: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Error marking box as ready to send", e);
            throw new LIMSRuntimeException("Error marking box as ready to send", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getBoxesForDashboard() {
        try {
            List<ShippingBox> boxes = shippingBoxDAO.findActiveByInbound(false);
            List<Map<String, Object>> result = new ArrayList<>();

            // Compile all DTOs within transaction
            for (ShippingBox box : boxes) {
                Map<String, Object> boxData = new HashMap<>();
                boxData.put("id", box.getId());
                boxData.put("boxId", box.getBoxId());
                boxData.put("state", box.getState().name());
                boxData.put("createdDate", box.getCreatedDate());
                boxData.put("sampleCount", boxSampleItemDAO.countByShippingBoxId(box.getId()));

                // Eagerly fetch destination facility name within transaction
                if (box.getDestinationFacility() != null) {
                    boxData.put("destinationFacilityName", box.getDestinationFacility().getOrganizationName());
                }

                result.add(boxData);
            }

            return result;
        } catch (Exception e) {
            logger.error("Error getting boxes for dashboard", e);
            throw new LIMSRuntimeException("Error getting boxes for dashboard", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public int countBoxesByState(BoxState state) {
        try {
            return shippingBoxDAO.countByState(state);
        } catch (Exception e) {
            logger.error("Error counting boxes by state", e);
            throw new LIMSRuntimeException("Error counting boxes by state", e);
        }
    }
}
