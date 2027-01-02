package org.openelisglobal.shipment.service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.hibernate.Hibernate;
import org.openelisglobal.analysis.dao.AnalysisDAO;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.eqa.valueholder.EQAPanelSample;
import org.openelisglobal.referral.valueholder.Referral;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.shipment.dao.BoxSampleItemDAO;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.dto.ReferralTestDTO;
import org.openelisglobal.shipment.dto.SampleItemDTO;
import org.openelisglobal.shipment.valueholder.BoxSampleItem;
import org.openelisglobal.shipment.valueholder.ReceptionStatus;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service layer for box-sample item association operations.
 *
 * This service uses SampleItem (not Sample) as the correct granularity for
 * shipment operations.
 */
@Service
@Transactional
public class BoxSampleItemServiceImpl implements BoxSampleItemService {

    private static final Logger logger = LoggerFactory.getLogger(BoxSampleItemServiceImpl.class);

    @Autowired
    private BoxSampleItemDAO boxSampleItemDAO;

    @Autowired
    private ShippingBoxDAO shippingBoxDAO;

    @Autowired
    private org.openelisglobal.sampleitem.dao.SampleItemDAO sampleItemDAO;

    @Autowired
    private org.openelisglobal.referral.dao.ReferralDAO referralDAO;

    @Autowired
    private UnassignedSampleItemService unassignedSampleItemService;

    @Autowired
    private AnalysisDAO analysisDAO;

    @Autowired
    private IStatusService statusService;

    @Override
    @Transactional(readOnly = true)
    public BoxSampleItem getBoxSampleItemById(Integer id) {
        try {
            BoxSampleItem boxSampleItem = boxSampleItemDAO.get(id).orElse(null);
            if (boxSampleItem != null) {
                initializeAssociations(boxSampleItem);
            }
            return boxSampleItem;
        } catch (Exception e) {
            logger.error("Error getting box sample item by ID", e);
            throw new LIMSRuntimeException("Error getting box sample item by ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<BoxSampleItem> getBoxSampleItemsByShippingBoxId(Integer shippingBoxId) {
        try {
            List<BoxSampleItem> boxSampleItems = boxSampleItemDAO.findByShippingBoxId(shippingBoxId);
            for (BoxSampleItem boxSampleItem : boxSampleItems) {
                initializeAssociations(boxSampleItem);
            }
            return boxSampleItems;
        } catch (Exception e) {
            logger.error("Error getting box sample items by shipping box ID", e);
            throw new LIMSRuntimeException("Error getting box sample items by shipping box ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<SampleItemDTO> getBoxSampleItemDTOsByShippingBoxId(Integer shippingBoxId) {
        try {
            List<BoxSampleItem> boxSampleItems = boxSampleItemDAO.findByShippingBoxId(shippingBoxId);
            List<SampleItemDTO> dtos = new ArrayList<>();
            Set<String> carriedReferrals = referralDAO.getReferralsByBoxId(shippingBoxId).stream().map(Referral::getId)
                    .collect(Collectors.toSet());

            for (BoxSampleItem boxSampleItem : boxSampleItems) {
                initializeAssociations(boxSampleItem);

                SampleItem sampleItem = boxSampleItem.getSampleItem();
                if (sampleItem == null) {
                    // EQA panel material: it has no accession number and no referral, but
                    // it is what the box holds, so it renders in the same table rather than
                    // leaving the box reading as empty.
                    dtos.add(toPanelMaterialDTO(boxSampleItem, shippingBoxId));
                } else {
                    // Try referral-based lookup first; fall back to building directly from
                    // SampleItem
                    SampleItemDTO dto = unassignedSampleItemService.getSampleItemById(sampleItem.getId());
                    if (dto == null) {
                        dto = buildDTOFromSampleItem(sampleItem);
                    }
                    List<ReferralTestDTO> carriedTests = dto.getReferralTests().stream()
                            .filter(test -> carriedReferrals.contains(test.getReferralId())).toList();
                    // Samples in an inbound box carry no referral of this lab: keep every test.
                    if (!carriedTests.isEmpty()) {
                        dto.setReferralTests(carriedTests);
                    }
                    // Mark as assigned to this box
                    dto.setAssignedBoxId(shippingBoxId);
                    if (boxSampleItem.getShippingBox() != null) {
                        dto.setAssignedBoxName(boxSampleItem.getShippingBox().getBoxId());
                    }
                    // Include BoxSampleItem ID for reception status updates
                    dto.setBoxSampleItemId(boxSampleItem.getId());
                    // Include reception data
                    if (boxSampleItem.getReceptionStatus() != null) {
                        dto.setReceptionStatus(boxSampleItem.getReceptionStatus().name());
                    }
                    dto.setReceptionNotes(boxSampleItem.getReceptionNotes());
                    dtos.add(dto);
                }
            }

            return dtos;
        } catch (Exception e) {
            logger.error("Error getting box sample item DTOs by shipping box ID", e);
            throw new LIMSRuntimeException("Error getting box sample item DTOs by shipping box ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public BoxSampleItem getBoxSampleItemBySampleItemId(String sampleItemId) {
        try {
            BoxSampleItem boxSampleItem = boxSampleItemDAO.findBySampleItemId(sampleItemId);
            if (boxSampleItem != null) {
                initializeAssociations(boxSampleItem);
            }
            return boxSampleItem;
        } catch (Exception e) {
            logger.error("Error getting box sample item by sample item ID", e);
            throw new LIMSRuntimeException("Error getting box sample item by sample item ID", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<BoxSampleItem> getBoxSampleItemsByReceptionStatus(Integer shippingBoxId,
            ReceptionStatus receptionStatus) {
        try {
            List<BoxSampleItem> boxSampleItems = boxSampleItemDAO.findByShippingBoxIdAndReceptionStatus(shippingBoxId,
                    receptionStatus);
            for (BoxSampleItem boxSampleItem : boxSampleItems) {
                initializeAssociations(boxSampleItem);
            }
            return boxSampleItems;
        } catch (Exception e) {
            logger.error("Error getting box sample items by reception status", e);
            throw new LIMSRuntimeException("Error getting box sample items by reception status", e);
        }
    }

    /**
     * The contents row for EQA panel material, in the shape the box contents table
     * already renders: the panel sample's own code stands in for an accession
     * number and the panel's material type for the specimen type. Nothing here may
     * carry the sealed target value.
     */
    private SampleItemDTO toPanelMaterialDTO(BoxSampleItem boxSampleItem, Integer shippingBoxId) {
        EQAPanelSample panelSample = boxSampleItem.getEqaPanelSample();
        SampleItemDTO dto = new SampleItemDTO();
        dto.setAccessionNumber(panelSample == null ? null : panelSample.getSampleCode());
        if (panelSample != null && panelSample.getPanel() != null) {
            // The panel this material came out of. Not eqa_panel.panel_type: that holds
            // the scheme kind (international_pt, in_house), which under a "Sample type"
            // column would read as a specimen type it is not.
            dto.setTypeOfSample(panelSample.getPanel().getPanelName());
        }
        dto.setAssignedBoxId(shippingBoxId);
        if (boxSampleItem.getShippingBox() != null) {
            dto.setAssignedBoxName(boxSampleItem.getShippingBox().getBoxId());
        }
        dto.setBoxSampleItemId(boxSampleItem.getId());
        if (boxSampleItem.getReceptionStatus() != null) {
            dto.setReceptionStatus(boxSampleItem.getReceptionStatus().name());
        }
        dto.setReceptionNotes(boxSampleItem.getReceptionNotes());
        return dto;
    }

    /**
     * The contents row for a sample item no referral describes, built from the item
     * itself.
     */
    private SampleItemDTO buildDTOFromSampleItem(SampleItem sampleItem) {
        SampleItemDTO dto = new SampleItemDTO();
        dto.setSampleItemId(sampleItem.getId());
        if (sampleItem.getSample() != null) {
            dto.setAccessionNumber(sampleItem.getSample().getAccessionNumber());
            dto.setCollectionDate(sampleItem.getSample().getCollectionDate());
        }
        if (sampleItem.getTypeOfSample() != null) {
            dto.setTypeOfSample(sampleItem.getTypeOfSample().getDescription());
            dto.setTypeOfSampleId(sampleItem.getTypeOfSample().getId());
        }
        dto.setReferralTests(testsOf(sampleItem));
        return dto;
    }

    /**
     * The tests a sample item with no referral is for: those of its analyses, each
     * named once, cancelled ones left out. Such an item is usually a sample
     * received in an inbound box and entered here from the sender's order, and the
     * box contents list these where a referred item lists its referred tests.
     */
    private List<ReferralTestDTO> testsOf(SampleItem sampleItem) {
        String cancelled = statusService.getStatusID(AnalysisStatus.Canceled);
        List<ReferralTestDTO> tests = new ArrayList<>();
        for (Analysis analysis : analysisDAO.getAnalysesBySampleItem(sampleItem)) {
            if (analysis.getTest() == null || Objects.equals(cancelled, analysis.getStatusId())) {
                continue;
            }
            String name = analysis.getTest().getName();
            if (tests.stream().noneMatch(test -> Objects.equals(test.getTestName(), name))) {
                ReferralTestDTO test = new ReferralTestDTO();
                test.setTestName(name);
                tests.add(test);
            }
        }
        return tests;
    }

    /**
     * Initialize lazy loaded associations to prevent LazyInitializationException
     */
    private void initializeAssociations(BoxSampleItem boxSampleItem) {
        if (boxSampleItem.getEqaPanelSample() != null) {
            EQAPanelSample panelSample = boxSampleItem.getEqaPanelSample();
            panelSample.getSampleCode(); // Force initialization
            if (panelSample.getPanel() != null) {
                panelSample.getPanel().getPanelName(); // Force initialization
            }
        }
        Hibernate.initialize(boxSampleItem.getSampleItem());
        if (boxSampleItem.getSampleItem() != null) {
            SampleItem si = boxSampleItem.getSampleItem();
            Hibernate.initialize(si.getSample());
            if (si.getSample() != null) {
                si.getSample().getAccessionNumber(); // Access to confirm initialization
            }
            Hibernate.initialize(si.getTypeOfSample());
            if (si.getTypeOfSample() != null) {
                si.getTypeOfSample().getDescription(); // Access to confirm initialization
            }
        }
        Hibernate.initialize(boxSampleItem.getShippingBox());
    }

    /**
     * Puts a sample item in a box. A box packed here counts it; an inbound box
     * keeps the count the sender shipped, since Reception linking a sample entered
     * here is not one more specimen shipped (OGC-1239).
     */
    @Override
    public BoxSampleItem addSampleItemToBox(Integer shippingBoxId, String sampleItemId, Integer systemUserId) {
        try {
            // Check if sample item already in a box
            if (boxSampleItemDAO.existsBySampleItemId(sampleItemId)) {
                throw new IllegalStateException("Sample item is already assigned to a box");
            }

            // Get shipping box
            ShippingBox box = shippingBoxDAO.get(shippingBoxId).orElseThrow(
                    () -> new IllegalArgumentException("Shipping box not found with ID: " + shippingBoxId));

            // An EQA box carries panel material to another laboratory; a patient
            // specimen packed into it would leave this lab outside both the referral
            // workflow and the cycle's aliquot arithmetic.
            if (box.getEqaCycleId() != null) {
                throw new IllegalStateException(
                        "Box " + box.getBoxId() + " carries EQA panel material, so a patient sample cannot be added");
            }

            // Validate capacity
            if (box.getCapacity() != null && box.getCapacity() > 0) {
                int currentCount = boxSampleItemDAO.countByShippingBoxId(shippingBoxId);
                if (currentCount >= box.getCapacity()) {
                    throw new IllegalStateException(
                            "Box is at capacity (" + box.getCapacity() + "). Cannot add more samples.");
                }
            }

            // Get existing sample item from database
            SampleItem sampleItem = sampleItemDAO.get(sampleItemId)
                    .orElseThrow(() -> new IllegalArgumentException("Sample item not found with ID: " + sampleItemId));
            List<Referral> referrals = referralDAO.getReferralsBySampleItemId(sampleItemId);
            if (!Boolean.TRUE.equals(box.getInbound()) && !referrals.isEmpty()) {
                refuseUnlessTheBoxLabAwaitsIt(box, sampleItem, referrals);
            }

            // Create box sample item association
            BoxSampleItem boxSampleItem = new BoxSampleItem();
            boxSampleItem.setShippingBox(box);
            boxSampleItem.setSampleItem(sampleItem);
            boxSampleItem.setSystemUserId(systemUserId);
            boxSampleItem.setAddedDate(new Timestamp(System.currentTimeMillis()));
            boxSampleItem.setReceptionStatus(ReceptionStatus.PENDING);
            boxSampleItem.setLastupdated(new Timestamp(System.currentTimeMillis()));

            Integer id = boxSampleItemDAO.insert(boxSampleItem);
            logger.info("Added sample item {} to box {}", sampleItemId, shippingBoxId);

            // Adjusted in the database rather than read, set and saved back: Create Box
            // adds its samples concurrently, and a read-modify-write on this row loses
            // that race to its optimistic-lock version, refusing one of the samples the
            // operator staged. See ShippingBoxDAO.adjustSampleCount.
            if (!Boolean.TRUE.equals(box.getInbound())) {
                shippingBoxDAO.adjustSampleCount(shippingBoxId, 1);
            }

            for (Referral referral : referrals) {
                if (referral.getAssignedBox() == null && goesTo(box, referral)
                        && UnassignedSampleItemServiceImpl.stillNeedsTheSpecimen(referral)) {
                    referral.setAssignedBox(box);
                    referral.setLastupdated(new Timestamp(System.currentTimeMillis()));
                    referralDAO.update(referral);
                    logger.info("Assigned referral {} to box {}", referral.getId(), shippingBoxId);
                }
            }

            // Reload to get fully initialized entity
            BoxSampleItem savedBoxSampleItem = boxSampleItemDAO.get(id).orElse(null);

            // Initialize lazy loaded associations within transaction
            if (savedBoxSampleItem != null) {
                initializeAssociations(savedBoxSampleItem);
            }

            return savedBoxSampleItem;
        } catch (IllegalStateException | IllegalArgumentException e) {
            // A refusal the caller can act on — already boxed, at capacity, an EQA box —
            // reads as a 400 with its own sentence rather than a 500 that loses it.
            logger.error("Refused adding sample item to box: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Error adding sample item to box", e);
            throw new LIMSRuntimeException("Error adding sample item to box", e);
        }
    }

    private void refuseUnlessTheBoxLabAwaitsIt(ShippingBox box, SampleItem sampleItem, List<Referral> referrals) {
        String accessionNumber = sampleItem.getSample() == null ? sampleItem.getId()
                : sampleItem.getSample().getAccessionNumber();
        List<Referral> open = referrals.stream().filter(UnassignedSampleItemServiceImpl::stillNeedsTheSpecimen)
                .toList();
        if (open.isEmpty()) {
            throw new ShipmentRefusal("No referral of sample " + accessionNumber + " still waits for its specimen",
                    "shipment.error.referralNotShippable", Map.of("accessionNumber", accessionNumber));
        }
        if (open.stream().noneMatch(referral -> goesTo(box, referral))) {
            String boxLab = box.getDestinationFacility().getOrganizationName();
            String referralLabs = open.stream().map(referral -> referral.getOrganization().getOrganizationName())
                    .distinct().collect(Collectors.joining(", "));
            throw new ShipmentRefusal(
                    "Sample " + accessionNumber + " is referred to " + referralLabs + ", but box " + box.getBoxId()
                            + " goes to " + boxLab,
                    "shipment.error.referralDestinationMismatch",
                    Map.of("accessionNumber", accessionNumber, "boxLab", boxLab, "referralLab", referralLabs));
        }
    }

    private static boolean goesTo(ShippingBox box, Referral referral) {
        return box.getDestinationFacility() == null || referral.getOrganization() == null
                || Objects.equals(box.getDestinationFacility().getId(), referral.getOrganization().getId());
    }

    @Override
    public List<BoxSampleItem> addPanelSamplesToBox(Integer shippingBoxId, List<EQAPanelSample> panelSamples,
            Integer systemUserId) {
        if (panelSamples == null || panelSamples.isEmpty()) {
            throw new IllegalArgumentException("No panel material was given to pack into box " + shippingBoxId);
        }
        try {
            ShippingBox box = shippingBoxDAO.get(shippingBoxId).orElseThrow(
                    () -> new IllegalArgumentException("Shipping box not found with ID: " + shippingBoxId));

            Timestamp now = new Timestamp(System.currentTimeMillis());
            int position = boxSampleItemDAO.countByShippingBoxId(shippingBoxId);
            List<BoxSampleItem> packed = new ArrayList<>();
            for (EQAPanelSample panelSample : panelSamples) {
                BoxSampleItem contents = new BoxSampleItem();
                contents.setShippingBox(box);
                contents.setEqaPanelSample(panelSample);
                contents.setSystemUserId(systemUserId);
                contents.setAddedDate(now);
                contents.setPositionInBox(++position);
                contents.setReceptionStatus(ReceptionStatus.PENDING);
                contents.setLastupdated(now);
                packed.add(boxSampleItemDAO.get(boxSampleItemDAO.insert(contents)).orElse(contents));
            }

            box.setActualSampleCount(position);
            box.setLastupdated(now);
            shippingBoxDAO.update(box);
            logger.info("Packed {} panel samples into box {}", packed.size(), shippingBoxId);
            return packed;
        } catch (IllegalArgumentException e) {
            logger.error("Refused packing panel material: {}", e.getMessage());
            throw e;
        } catch (Exception e) {
            logger.error("Error packing panel material into box", e);
            throw new LIMSRuntimeException("Error packing panel material into box", e);
        }
    }

    /**
     * Takes a sample item out of its box. As on the way in, only a box packed here
     * counts it; an inbound box keeps the count the sender shipped.
     */
    @Override
    public void removeSampleItemFromBox(Integer boxSampleItemId, Integer systemUserId) {
        try {
            BoxSampleItem boxSampleItem = boxSampleItemDAO.get(boxSampleItemId).orElse(null);
            if (boxSampleItem == null) {
                throw new IllegalArgumentException("Box sample item not found with ID: " + boxSampleItemId);
            }

            // Get the sample item and shipping box before deletion
            SampleItem sampleItem = boxSampleItem.getSampleItem();
            ShippingBox shippingBox = boxSampleItem.getShippingBox();

            // Unassign all referrals for this sample item that are assigned to this box
            if (sampleItem != null && shippingBox != null) {
                List<Referral> referrals = referralDAO.getReferralsBySampleItemId(sampleItem.getId());

                for (Referral referral : referrals) {
                    // Check if this referral is assigned to this box
                    if (referral.getAssignedBox() != null
                            && referral.getAssignedBox().getId().equals(shippingBox.getId())) {
                        // Unassign the box from this referral
                        referral.setAssignedBox(null);
                        referral.setLastupdated(new Timestamp(System.currentTimeMillis()));
                        if (systemUserId != null) {
                            referral.setSysUserId(String.valueOf(systemUserId));
                        }
                        referralDAO.update(referral);
                        logger.info("Unassigned referral {} from box {} by user {}", referral.getId(),
                                shippingBox.getId(), systemUserId);
                    }
                }
            }

            // Now delete the box sample item
            Integer boxId = shippingBox != null ? shippingBox.getId() : null;
            boxSampleItemDAO.delete(boxSampleItem);
            logger.info("Removed box sample item with ID: {} by user: {}", boxSampleItemId, systemUserId);

            // Adjusted in the database, for the same reason the add path does it there.
            if (boxId != null && !Boolean.TRUE.equals(shippingBox.getInbound())) {
                shippingBoxDAO.adjustSampleCount(boxId, -1);
            }
        } catch (IllegalArgumentException e) {
            logger.error("Box sample item not found", e);
            throw e;
        } catch (Exception e) {
            logger.error("Error removing sample item from box", e);
            throw new LIMSRuntimeException("Error removing sample item from box", e);
        }
    }

    @Override
    @Transactional
    public BoxSampleItem updateReceptionStatus(Integer boxSampleItemId, ReceptionStatus receptionStatus, String notes,
            Integer systemUserId) {
        try {
            BoxSampleItem boxSampleItem = boxSampleItemDAO.get(boxSampleItemId).orElseThrow(
                    () -> new IllegalArgumentException("Box sample item not found with ID: " + boxSampleItemId));

            boxSampleItem.setReceptionStatus(receptionStatus);
            boxSampleItem.setReceptionNotes(notes);
            boxSampleItem.setLastupdated(new Timestamp(System.currentTimeMillis()));
            if (systemUserId != null) {
                boxSampleItem.setSystemUserId(systemUserId);
            }

            boxSampleItemDAO.update(boxSampleItem);
            logger.info("Updated reception status for box sample item {} to {} by user {}", boxSampleItemId,
                    receptionStatus, systemUserId);

            initializeAssociations(boxSampleItem);
            return boxSampleItem;
        } catch (Exception e) {
            logger.error("Error updating reception status", e);
            throw new LIMSRuntimeException("Error updating reception status", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isSampleItemInBox(String sampleItemId) {
        try {
            return boxSampleItemDAO.existsBySampleItemId(sampleItemId);
        } catch (Exception e) {
            logger.error("Error checking if sample item is in box", e);
            throw new LIMSRuntimeException("Error checking if sample item is in box", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public int countSampleItemsInBox(Integer shippingBoxId) {
        try {
            return boxSampleItemDAO.countByShippingBoxId(shippingBoxId);
        } catch (Exception e) {
            logger.error("Error counting sample items in box", e);
            throw new LIMSRuntimeException("Error counting sample items in box", e);
        }
    }
}
