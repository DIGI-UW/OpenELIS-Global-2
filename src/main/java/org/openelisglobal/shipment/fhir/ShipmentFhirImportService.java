package org.openelisglobal.shipment.fhir;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.server.exceptions.ResourceGoneException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.r4.model.BaseDateTimeType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.SupplyDelivery;
import org.hl7.fhir.r4.model.SupplyDelivery.SupplyDeliveryStatus;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.openelisglobal.eqa.service.EQACycleService;
import org.openelisglobal.eqa.service.EQAShipmentService;
import org.openelisglobal.eqa.valueholder.EQACycle;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.shipment.dao.ShippingBoxDAO;
import org.openelisglobal.shipment.service.ShipmentRefusal;
import org.openelisglobal.shipment.service.ShipmentService;
import org.openelisglobal.shipment.service.ShippingBoxService;
import org.openelisglobal.shipment.valueholder.BoxState;
import org.openelisglobal.shipment.valueholder.Shipment;
import org.openelisglobal.shipment.valueholder.ShipmentStatus;
import org.openelisglobal.shipment.valueholder.ShippingBox;
import org.openelisglobal.siteinformation.service.SiteInformationService;
import org.openelisglobal.siteinformation.valueholder.SiteInformation;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service responsible for importing SupplyDelivery resources from remote FHIR
 * servers and creating/updating local ShippingBox entries for reception
 * reconciliation.
 *
 * Follows the same polling pattern as FhirApiWorkFlowServiceImpl for Task
 * resources — including status backflow: when this lab receives an imported
 * box, the origin store's SupplyDelivery is completed, and a sender polls its
 * own store to learn its consignments arrived. Both directions ride the same
 * {@code org.openelisglobal.remote.source.updateStatus} flag the Task workflow
 * honours, so switching it off restores strictly manual confirmation.
 */
@Service
public class ShipmentFhirImportService {

    private static final String OPENELIS_SHIPMENT_SYSTEM = "http://openelis.org/shipment";
    private static final String EXT_TEMPERATURE = "http://openelis.org/fhir/extension/shipment-temperature";
    private static final String EXT_CAPACITY = "http://openelis.org/fhir/extension/shipment-capacity";
    private static final String EXT_NOTES = "http://openelis.org/fhir/extension/shipment-notes";
    private static final String EXT_DESTINATION_ORG = "http://openelis.org/fhir/extension/shipment-destination-org";
    private static final String EXT_SOURCE_ORG = "http://openelis.org/fhir/extension/shipment-source-org";

    @Autowired
    private FhirConfig fhirConfig;

    @Autowired
    private FhirUtil fhirUtil;

    @Autowired
    private ShippingBoxDAO shippingBoxDAO;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private SystemUserService systemUserService;

    @Autowired
    private FhirPersistanceService fhirPersistanceService;

    @Autowired
    private SiteInformationService siteInformationService;

    @Value("${org.openelisglobal.remote.source.updateStatus:false}")
    private Optional<Boolean> remoteStoreUpdateStatus;

    /**
     * Consignments whose occurrence is older than this many days are not imported —
     * dedup is local-only, so a fresh install would otherwise resurrect
     * long-delivered consignments whose sender never advanced the status.
     */
    @Value("${org.openelisglobal.shipment.import.maxAgeDays:30}")
    private int importMaxAgeDays;

    /**
     * Off by default: the consignment import stays a button on the Reception screen
     * unless the deployment turns the poll on. It then runs on the same cadence as
     * the delivery reconcile below.
     */
    @Value("${org.openelisglobal.shipment.import.scheduled:false}")
    private boolean importScheduled;

    /**
     * The scheduled poll goes through the proxy so pollAndImportShipments keeps
     * its @Async and @Transactional behaviour; a plain self-call would bypass both.
     */
    @Autowired
    @Lazy
    private ShipmentFhirImportService self;

    private boolean statusBackflowEnabled() {
        return remoteStoreUpdateStatus.isPresent() && remoteStoreUpdateStatus.get();
    }

    /**
     * Poll all configured remote FHIR servers for SupplyDelivery resources with
     * status in-progress (SENT/IN_TRANSIT boxes). Import them as local ShippingBox
     * with state IN_TRANSIT for reception. Runs asynchronously.
     */
    @Async
    public void pollAndImportShipments() {
        importShipments();
    }

    /**
     * Synchronous variant of {@link #pollAndImportShipments()} returning the number
     * of boxes imported.
     */
    public ShipmentImportReport importShipments() {
        // With no site organization configured the addressed-to-us filter falls back
        // to remote.source.identifier. Said once per run so the log distinguishes
        // over-import from intent.
        boolean siteOrganizationMissing = getSiteOrganizationFhirUuid() == null;
        if (siteOrganizationMissing) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "importShipments",
                    "site organization not configured; consignments are matched to this site by"
                            + " remote.source.identifier only (set siteOrganizationFhirUuid on Shipment Settings)");
        }
        int totalImported = 0;
        List<ShipmentImportReport.Failure> failures = new ArrayList<>();
        String[] remoteStorePaths = fhirConfig.getRemoteStorePaths();
        for (String remoteStorePath : remoteStorePaths == null ? new String[0] : remoteStorePaths) {
            if (remoteStorePath == null || remoteStorePath.isBlank()) {
                continue;
            }
            try {
                ShipmentImportReport report = importFromRemote(remoteStorePath);
                totalImported += report.imported();
                failures.addAll(report.failures());
            } catch (Exception e) {
                LogEvent.logError(this.getClass().getSimpleName(), "importShipments",
                        "Error importing shipments from: " + remoteStorePath + " - " + e.getMessage());
            }
        }
        if (totalImported > 0) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "importShipments",
                    "Total shipments imported: " + totalImported);
        }
        return new ShipmentImportReport(totalImported, failures, siteOrganizationMissing);
    }

    /**
     * Import SupplyDelivery resources from a single remote FHIR server.
     */
    private ShipmentImportReport importFromRemote(String remoteStorePath) {
        IGenericClient fhirClient = fhirUtil.getFhirClient(remoteStorePath);

        // Search for SupplyDelivery with status=in-progress (SENT boxes)
        Bundle searchBundle = fhirClient.search().forResource(SupplyDelivery.class).returnBundle(Bundle.class)
                .where(SupplyDelivery.STATUS.exactly().code(SupplyDeliveryStatus.INPROGRESS.toCode())).execute();

        List<SupplyDelivery> allDeliveries = new ArrayList<>();
        extractSupplyDeliveries(searchBundle, allDeliveries);

        // Handle pagination
        while (searchBundle.getLink(IBaseBundle.LINK_NEXT) != null) {
            searchBundle = fhirClient.loadPage().next(searchBundle).execute();
            extractSupplyDeliveries(searchBundle, allDeliveries);
        }

        ShipmentImportReport report = importDeliveries(allDeliveries);

        // Always reported: a poll that finds consignments and imports none of them is
        // the failure mode that looks exactly like success from the outside.
        LogEvent.logInfo(this.getClass().getSimpleName(), "importFromRemote",
                "Polled " + remoteStorePath + ": " + allDeliveries.size() + " in-progress deliveries, "
                        + report.imported() + " imported, " + report.failures().size() + " refused");

        return report;
    }

    private void extractSupplyDeliveries(Bundle bundle, List<SupplyDelivery> target) {
        if (bundle == null || !bundle.hasEntry()) {
            return;
        }
        for (Bundle.BundleEntryComponent entry : bundle.getEntry()) {
            if (entry.hasResource() && entry.getResource() instanceof SupplyDelivery sd) {
                target.add(sd);
            }
        }
    }

    public ShipmentImportReport importDeliveries(List<SupplyDelivery> deliveries) {
        int imported = 0;
        List<ShipmentImportReport.Failure> failures = new ArrayList<>();
        for (SupplyDelivery delivery : deliveries) {
            String boxId = extractBoxId(delivery);
            try {
                if (self.importSupplyDelivery(delivery)) {
                    imported++;
                }
            } catch (ShipmentRefusal e) {
                failures.add(new ShipmentImportReport.Failure(boxId, e.messageKey(), e.messageArgs()));
            } catch (RuntimeException e) {
                String label = boxId == null ? delivery.getIdElement().getIdPart() : boxId;
                LogEvent.logError(this.getClass().getSimpleName(), "importDeliveries",
                        "Could not import box " + label + ": " + e.getMessage());
                failures.add(new ShipmentImportReport.Failure(boxId, "shipment.import.error.unexpected",
                        Map.of("boxId", String.valueOf(label))));
            }
        }
        return new ShipmentImportReport(imported, failures, false);
    }

    /**
     * Import a single SupplyDelivery resource as a local ShippingBox. Skips a box
     * already imported (matched by FHIR id); refuses one whose box ID is taken
     * here.
     *
     * @return true if a new box was created
     */
    @Transactional
    public boolean importSupplyDelivery(SupplyDelivery delivery) {
        try {
            // Extract box identifier
            String boxId = extractBoxId(delivery);
            String deliveryId = delivery.getIdElement().getIdPart();
            // Check if already imported — by FHIR UUID
            UUID fhirUuid = extractFhirUuid(delivery);
            if (fhirUuid != null) {
                ShippingBox existing = shippingBoxDAO.findByFhirUuid(fhirUuid);
                if (existing != null) {
                    return false; // Already imported
                }
            }

            // Staleness window. A consignment sent long ago whose status never
            // advanced is history, not an arrival — importing it as IN_TRANSIT invents
            // a ghost. No occurrence date means age is unknowable: imported as today,
            // matching prior behaviour.
            if (delivery.hasOccurrenceDateTimeType() && delivery.getOccurrenceDateTimeType().getValue() != null) {
                long ageDays = java.time.temporal.ChronoUnit.DAYS
                        .between(delivery.getOccurrenceDateTimeType().getValue().toInstant(), java.time.Instant.now());
                if (ageDays > importMaxAgeDays) {
                    LogEvent.logInfo(this.getClass().getSimpleName(), "importSupplyDelivery", "Box " + boxId
                            + " occurrence is " + ageDays + " days old, beyond the " + importMaxAgeDays
                            + "-day import window (org.openelisglobal.shipment.import.maxAgeDays); skipping (age)");
                    return false;
                }
            }

            // Create new local ShippingBox from SupplyDelivery
            ShippingBox box = new ShippingBox();
            box.setBoxId(boxId);
            if (fhirUuid != null) {
                box.setFhirUuid(fhirUuid);
                if (!fhirUuid.toString().equalsIgnoreCase(deliveryId)) {
                    box.setSenderFhirId(deliveryId);
                }
            }
            box.setState(BoxState.IN_TRANSIT);
            box.setCreatedDate(new Timestamp(System.currentTimeMillis()));
            box.setSystemUserId(getAutomatedImportUserId());

            // Temperature
            String temperature = extractExtensionString(delivery, EXT_TEMPERATURE);
            if (temperature != null) {
                box.setTemperatureRequirement(temperature);
            }

            // Capacity
            Integer capacity = extractExtensionInteger(delivery, EXT_CAPACITY);
            if (capacity != null) {
                box.setCapacity(capacity);
            }

            // Notes
            String notes = extractExtensionString(delivery, EXT_NOTES);
            if (notes != null) {
                box.setNotes(notes);
            }

            // Direction + origin
            box.setInbound(true);
            box.setOriginFacilityName(extractExtensionString(delivery, EXT_SOURCE_ORG));

            // Specimen count from supplied item quantity
            if (delivery.hasSuppliedItem() && delivery.getSuppliedItem().hasQuantity()) {
                box.setActualSampleCount(delivery.getSuppliedItem().getQuantity().getValue().intValue());
            }

            // The consignment's manifest. Contents rows cannot be created here
            // (their FKs name rows only the sender has), so what the payload says is
            // inside is kept read-side for BoxDetails to render.
            box.setImportedContents(extractImportedContents(delivery));

            // Sent date from occurrence
            if (delivery.hasOccurrenceDateTimeType()) {
                box.setSentDate(new Timestamp(delivery.getOccurrenceDateTimeType().getValue().getTime()));
            }

            // Destination facility. The sender writes the receiving laboratory as the
            // managingOrganization of the contained Location that destination points
            // at, because R4 types destination as Reference(Location) and a server
            // rejects an Organization there outright. A sender that still writes it as
            // an extension is read too, so nothing older is silently ignored.
            String destinationUuid = destinationOrganizationUuid(delivery);
            if (destinationUuid == null || destinationUuid.isBlank()) {
                destinationUuid = extractExtensionString(delivery, EXT_DESTINATION_ORG);
            }

            // Only accept boxes addressed to this laboratory. The Shipment Settings
            // site organization is the explicit answer when a site has one;
            // remote.source.identifier is the fallback for sites that never set it.
            String siteOrgUuid = getSiteOrganizationFhirUuid();
            if (siteOrgUuid != null && !siteOrgUuid.isBlank()) {
                if (destinationUuid == null || !destinationUuid.equalsIgnoreCase(siteOrgUuid)) {
                    // Said out loud, because a site that has its own organization
                    // configured wrongly cannot otherwise tell this apart from "the
                    // partner has sent nothing".
                    LogEvent.logInfo(this.getClass().getSimpleName(), "importSupplyDelivery",
                            "Box " + boxId + " is addressed to " + destinationUuid + ", not to this site ("
                                    + siteOrgUuid + "); skipping [destinationRef="
                                    + (delivery.hasDestination() ? delivery.getDestination().getReference() : "none")
                                    + ", contained=" + delivery.getContained().size() + "]");
                    return false;
                }
            } else if (destinationUuid != null && !destinationUuid.isBlank()) {
                List<String> selfIdentifiers = fhirConfig.getRemoteStoreIdentifier();
                if (!selfIdentifiers.isEmpty() && !matchesSelfIdentity(destinationUuid, selfIdentifiers)) {
                    return false; // not destined for this lab
                }
            }

            if (boxId == null || boxId.isBlank()) {
                throw new ShipmentRefusal("SupplyDelivery " + deliveryId + " has no box ID",
                        "shipment.import.error.noBoxId", Map.of("deliveryId", String.valueOf(deliveryId)));
            }
            refuseWhatDoesNotFit(delivery, boxId);

            ShippingBox existingByBoxId = shippingBoxDAO.findByBoxId(boxId);
            if (existingByBoxId != null) {
                throw new ShipmentRefusal("Box " + boxId + " already exists here", "shipment.import.error.boxIdTaken",
                        Map.of("boxId", boxId));
            }

            // Resolve the destination organization by shared UUID, materializing it if
            // absent so no manual provisioning is needed. A sender that publishes no
            // UUID at all still has to land, so fall back to the name it put on the
            // receiver or the destination reference.
            Organization destinationOrg = null;
            if (destinationUuid != null && !destinationUuid.isBlank()) {
                destinationOrg = organizationService.getOrganizationByFhirId(destinationUuid);
                if (destinationOrg == null) {
                    destinationOrg = createDestinationOrganization(destinationUuid,
                            delivery.hasDestination() ? delivery.getDestination().getDisplay() : null);
                }
            }
            if (destinationOrg == null) {
                String display = receiverDisplay(delivery);
                if (display == null && delivery.hasDestination()) {
                    display = delivery.getDestination().getDisplay();
                }
                if (display != null) {
                    Organization probe = new Organization();
                    probe.setOrganizationName(display);
                    destinationOrg = organizationService.getOrganizationByName(probe, true);
                }
            }
            if (destinationOrg == null) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "importSupplyDelivery",
                        "No matching local organization for box " + boxId + ", skipping import");
                return false;
            }
            box.setDestinationFacility(destinationOrg);

            linkParticipantCycle(box, delivery);

            shippingBoxDAO.insert(box);
            LogEvent.logInfo(this.getClass().getSimpleName(), "importSupplyDelivery",
                    "Imported shipment box: " + boxId + " with state IN_TRANSIT");

            // Store the SupplyDelivery locally so reception can read its EXT_SPECIMEN refs.
            persistSupplyDeliveryLocally(delivery, box);

            return true;
        } catch (RuntimeException e) {
            LogEvent.logError(this.getClass().getSimpleName(), "importSupplyDelivery",
                    "Error importing SupplyDelivery: " + e.getMessage());
            throw e;
        }
    }

    private void refuseWhatDoesNotFit(SupplyDelivery delivery, String boxId) {
        refuseIfLonger(boxId, 50, "shipment.import.error.boxIdTooLong", boxId);
        refuseIfLonger(extractExtensionString(delivery, EXT_TEMPERATURE), 50,
                "shipment.import.error.temperatureTooLong", boxId);
        refuseIfLonger(extractExtensionString(delivery, EXT_SOURCE_ORG), 255, "shipment.import.error.originTooLong",
                boxId);
    }

    private static void refuseIfLonger(String value, int max, String messageKey, String boxId) {
        if (value != null && value.length() > max) {
            throw new ShipmentRefusal("Box " + boxId + ": a value is longer than " + max + " characters", messageKey,
                    Map.of("boxId", boxId, "max", String.valueOf(max)));
        }
    }

    /**
     * The laboratory a consignment is addressed to. The sender writes it as the
     * managingOrganization of the contained Location destination points at (R4
     * types destination as Reference(Location)); a bare Organization reference is
     * still read so anything written by an older sender is not silently ignored.
     */
    private String destinationOrganizationUuid(SupplyDelivery delivery) {
        if (!delivery.hasDestination()) {
            return null;
        }
        Reference destination = delivery.getDestination();
        String reference = destination.getReference();
        if (reference != null && reference.startsWith("Organization/")) {
            return reference.substring("Organization/".length());
        }

        // The parser may hand back the contained Location already resolved onto the
        // reference, or leave it as a "#id" pointer into contained — accept either,
        // since which one you get depends on how the resource was parsed.
        Location destinationLocation = null;
        if (destination.getResource() instanceof Location resolved) {
            destinationLocation = resolved;
        } else if (reference != null && reference.startsWith("#")) {
            String containedId = reference.substring(1);
            for (Resource contained : delivery.getContained()) {
                if (contained instanceof Location location && containedId.equals(location.getIdElement().getIdPart())) {
                    destinationLocation = location;
                    break;
                }
            }
        }

        if (destinationLocation != null && destinationLocation.hasManagingOrganization()) {
            String managing = destinationLocation.getManagingOrganization().getReference();
            if (managing != null && managing.startsWith("Organization/")) {
                return managing.substring("Organization/".length());
            }
        }
        return null;
    }

    private String receiverDisplay(SupplyDelivery delivery) {
        for (var receiver : delivery.getReceiver()) {
            if (receiver.hasDisplay()) {
                return receiver.getDisplay();
            }
        }
        return null;
    }

    // ---: delivery-status backflow ----

    /**
     * Receiver side: this lab has taken delivery of a box, so the store it was
     * imported from should say {@code completed} — that is the only signal the
     * sender's monitor can see. The origin store is discovered rather than stored:
     * the box's FHIR UUID is the origin's resource id, so whichever configured
     * remote answers the read is where it came from. A box created locally exists
     * on no remote and every read misses, which is exactly the no-op it should be.
     */
    @Async
    public void completeRemoteSupplyDelivery(ShippingBox box) {
        if (!statusBackflowEnabled() || box == null || box.getFhirUuid() == null
                || fhirConfig.getRemoteStorePaths() == null) {
            return;
        }
        for (String remoteStorePath : fhirConfig.getRemoteStorePaths()) {
            if (remoteStorePath == null || remoteStorePath.isBlank()) {
                continue;
            }
            try {
                IGenericClient remoteClient = fhirUtil.getFhirClient(remoteStorePath);
                SupplyDelivery delivery = remoteClient.read().resource(SupplyDelivery.class)
                        .withId(box.getFhirResourceId()).execute();
                if (delivery.getStatus() == SupplyDeliveryStatus.COMPLETED) {
                    return;
                }
                delivery.setStatus(SupplyDeliveryStatus.COMPLETED);
                remoteClient.update().resource(delivery).execute();
                LogEvent.logInfo(this.getClass().getSimpleName(), "completeRemoteSupplyDelivery",
                        "Completed SupplyDelivery for box " + box.getBoxId() + " on " + remoteStorePath);
                return;
            } catch (ResourceNotFoundException | ResourceGoneException e) {
                // Not this remote's consignment — or not a consignment at all.
            } catch (Exception e) {
                LogEvent.logError(this.getClass().getSimpleName(), "completeRemoteSupplyDelivery",
                        "Could not complete SupplyDelivery for box " + box.getBoxId() + " on " + remoteStorePath + ": "
                                + e.getMessage());
            }
        }
    }

    /**
     * Sender side: a dispatched box whose own-store SupplyDelivery reads
     * {@code completed} was received by the partner (their backflow wrote it), so
     * delivery is recorded here without anyone clicking — an EQA box through the
     * same path the Receipt Monitor's manual confirm uses (cycle auto-advance and
     * audit included), any other box as box RECEIVED + shipment DELIVERED.
     *
     * <p>
     * Collaborators are fetched at call time, not injected: this service sits below
     * ShippingBoxService (which calls the backflow above on every RECEIVED), so
     * injecting them back up would be a bean cycle.
     *
     * <p>
     * Deliberately not atomic across boxes: each delivery is applied in its own
     * transaction, so a fault mid-loop keeps every box already applied and the next
     * run picks up the rest.
     */
    /**
     * Scheduled counterpart of the Reception screen's Import from FHIR button,
     * enabled by {@code org.openelisglobal.shipment.import.scheduled=true}. A
     * participant laboratory then sees a dispatched consignment within one poll
     * with nobody clicking; with the property unset nothing changes.
     */
    @Scheduled(initialDelay = 45 * 1000, fixedRateString = "${org.openelisglobal.remote.poll.frequency:120000}")
    public void importShipmentsOnSchedule() {
        if (!importScheduled) {
            return;
        }
        self.pollAndImportShipments();
    }

    @Scheduled(initialDelay = 30 * 1000, fixedRateString = "${org.openelisglobal.remote.poll.frequency:120000}")
    public void reconcileDeliveredShipments() {
        if (!statusBackflowEnabled() || StringUtils.isBlank(fhirConfig.getLocalFhirStorePath())) {
            return;
        }
        List<ShippingBox> inFlight = new ArrayList<>();
        inFlight.addAll(shippingBoxDAO.findByState(BoxState.SENT));
        inFlight.addAll(shippingBoxDAO.findByState(BoxState.IN_TRANSIT));
        if (inFlight.isEmpty()) {
            return;
        }

        int delivered = 0;
        IGenericClient ownStore = fhirUtil.getLocalFhirClient();
        for (ShippingBox box : inFlight) {
            if (box.getFhirUuid() == null) {
                continue;
            }
            try {
                SupplyDelivery delivery = ownStore.read().resource(SupplyDelivery.class)
                        .withId(box.getFhirUuidAsString()).execute();
                if (delivery.getStatus() != SupplyDeliveryStatus.COMPLETED) {
                    continue;
                }
                applyRemoteDelivery(box);
                delivered++;
            } catch (ResourceNotFoundException | ResourceGoneException e) {
                // Never exported (or imported-only) — nothing to reconcile against.
            } catch (Exception e) {
                LogEvent.logError(this.getClass().getSimpleName(), "reconcileDeliveredShipments",
                        "Could not reconcile box " + box.getBoxId() + ": " + e.getMessage());
            }
        }
        if (delivered > 0) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "reconcileDeliveredShipments",
                    delivered + " shipment(s) recorded as delivered from partner receipts");
        }
    }

    private void applyRemoteDelivery(ShippingBox box) {
        String sysUserId = String.valueOf(getAutomatedImportUserId());
        if (box.getEqaCycleId() != null) {
            SpringContext.getBean(EQAShipmentService.class).applyRemoteDelivery(box.getId(), sysUserId);
            return;
        }
        SpringContext.getBean(ShippingBoxService.class).changeBoxState(box.getId(), BoxState.RECEIVED,
                getAutomatedImportUserId());
        ShipmentService shipmentService = SpringContext.getBean(ShipmentService.class);
        Shipment shipment = shipmentService.getShipmentByShippingBoxId(box.getId());
        if (shipment != null && shipment.getStatus() != ShipmentStatus.DELIVERED) {
            shipmentService.updateShipmentStatus(shipment.getId(), ShipmentStatus.DELIVERED);
        }
    }

    /**
     * Store the SupplyDelivery locally (PUT under the box's UUID) so reception can
     * read EXT_SPECIMEN.
     */
    private void persistSupplyDeliveryLocally(SupplyDelivery delivery, ShippingBox box) {
        if (box.getFhirUuid() == null) {
            return;
        }
        try {
            SupplyDelivery copy = delivery.copy();
            copy.setId(box.getFhirUuidAsString());
            fhirPersistanceService.updateFhirResourcesInFhirStore(Map.of(box.getFhirUuidAsString(), copy));
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "persistSupplyDeliveryLocally",
                    "Could not persist SupplyDelivery to local store: " + e.getMessage());
        }
    }

    private String extractBoxId(SupplyDelivery delivery) {
        if (delivery.hasIdentifier()) {
            for (var identifier : delivery.getIdentifier()) {
                if (identifier.hasSystem() && identifier.getSystem().equals(OPENELIS_SHIPMENT_SYSTEM + "/box-id")) {
                    return identifier.getValue();
                }
            }
            // Fallback: first identifier value
            if (!delivery.getIdentifier().isEmpty()) {
                return delivery.getIdentifier().get(0).getValue();
            }
        }
        return null;
    }

    private UUID extractFhirUuid(SupplyDelivery delivery) {
        String id = delivery.getIdElement().getIdPart();
        if (id == null || id.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return UUID.nameUUIDFromBytes(
                    delivery.getIdElement().toVersionless().getValue().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Read the consignment's manifest off the SupplyDelivery as a JSON list of
     * {label, type}. Prefers the content-item extensions (nested label/type); falls
     * back to the bare specimen-reference displays an older sender writes, which
     * carry only a type. Null when the payload names nothing.
     */
    private String extractImportedContents(SupplyDelivery delivery) {
        List<Map<String, String>> items = new ArrayList<>();
        for (Extension ext : delivery.getExtensionsByUrl(ShippingBoxFhirTransform.EXT_CONTENT_ITEM)) {
            Map<String, String> item = new LinkedHashMap<>();
            Extension label = ext.getExtensionByUrl("label");
            if (label != null && label.getValue() instanceof StringType st) {
                item.put("label", st.getValue());
            }
            Extension type = ext.getExtensionByUrl("type");
            if (type != null && type.getValue() instanceof StringType st) {
                item.put("type", st.getValue());
            }
            if (!item.isEmpty()) {
                items.add(item);
            }
        }
        if (items.isEmpty()) {
            for (Extension ext : delivery.getExtensionsByUrl("http://openelis.org/fhir/extension/shipment-specimen")) {
                if (ext.getValue() instanceof Reference ref && ref.hasDisplay()) {
                    Map<String, String> item = new LinkedHashMap<>();
                    item.put("type", ref.getDisplay());
                    items.add(item);
                }
            }
        }
        if (items.isEmpty()) {
            return null;
        }
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(items);
        } catch (Exception e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "extractImportedContents",
                    "Could not serialise imported contents: " + e.getMessage());
            return null;
        }
    }

    /**
     * A consignment from an OpenELIS provider names the EQA cycle it belongs to.
     * Open (or find) the local cycle of the same scheme name and number and link
     * the box to it, so My Cycles offers "Receive panel" and the Add Order receipt
     * can point at this consignment. A lab that has no programme of that name gets
     * the box without a cycle, and a failure here never blocks the import.
     */
    private void linkParticipantCycle(ShippingBox box, SupplyDelivery delivery) {
        Extension ext = delivery.getExtensionByUrl(ShippingBoxFhirTransform.EXT_EQA_CYCLE);
        if (ext == null) {
            return;
        }
        try {
            String schemeName = subExtensionString(ext, "scheme");
            Integer number = subExtensionInteger(ext, "number");
            java.sql.Date distribution = subExtensionDate(ext, "distributionDate");
            java.sql.Date deadline = subExtensionDate(ext, "submissionDeadline");
            Optional<EQACycle> cycle = SpringContext.getBean(EQACycleService.class).ensureParticipantCycle(schemeName,
                    number, subExtensionString(ext, "name"), distribution, deadline,
                    String.valueOf(getAutomatedImportUserId()));
            if (cycle.isPresent()) {
                box.setEqaCycleId(cycle.get().getId());
                LogEvent.logInfo(this.getClass().getSimpleName(), "linkParticipantCycle", "Consignment "
                        + box.getBoxId() + " belongs to EQA cycle " + cycle.get().getId() + " (" + schemeName + ")");
            } else {
                LogEvent.logWarn(this.getClass().getSimpleName(), "linkParticipantCycle",
                        "Consignment " + box.getBoxId() + " names EQA programme '" + schemeName
                                + "' but this laboratory has no programme of that name — imported without a cycle");
            }
        } catch (Exception e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "linkParticipantCycle",
                    "Consignment " + box.getBoxId() + " imported without its EQA cycle: " + e.getMessage());
        }
    }

    private static String subExtensionString(Extension parent, String url) {
        Extension ext = parent.getExtensionByUrl(url);
        return ext != null && ext.getValue() instanceof StringType st ? st.getValue() : null;
    }

    private static Integer subExtensionInteger(Extension parent, String url) {
        Extension ext = parent.getExtensionByUrl(url);
        return ext != null && ext.getValue() instanceof IntegerType it ? it.getValue() : null;
    }

    private static java.sql.Date subExtensionDate(Extension parent, String url) {
        Extension ext = parent.getExtensionByUrl(url);
        return ext != null && ext.getValue() instanceof BaseDateTimeType dt && dt.getValue() != null
                ? new java.sql.Date(dt.getValue().getTime())
                : null;
    }

    private String extractExtensionString(SupplyDelivery delivery, String url) {
        Extension ext = delivery.getExtensionByUrl(url);
        if (ext != null && ext.hasValue() && ext.getValue() instanceof StringType st) {
            return st.getValue();
        }
        return null;
    }

    private Integer extractExtensionInteger(SupplyDelivery delivery, String url) {
        Extension ext = delivery.getExtensionByUrl(url);
        if (ext != null && ext.hasValue() && ext.getValue() instanceof IntegerType it) {
            return it.getValue();
        }
        return null;
    }

    /**
     * Create the destination org from the SupplyDelivery's shared UUID + display
     * name.
     */
    private Organization createDestinationOrganization(String fhirUuid, String displayName) {
        Organization org = new Organization();
        org.setOrganizationName(displayName != null && !displayName.isBlank() ? displayName : fhirUuid);
        org.setFhirUuid(UUID.fromString(fhirUuid));
        org.setIsActive(IActionConstants.YES);
        org.setMlsLabFlag(IActionConstants.NO);
        org.setMlsSentinelLabFlag(IActionConstants.NO);
        organizationService.save(org);
        LogEvent.logInfo(this.getClass().getSimpleName(), "createDestinationOrganization",
                "Materialized destination organization " + org.getOrganizationName() + " (" + fhirUuid + ")");
        return org;
    }

    /**
     * Resolve the system user ID for automated FHIR import operations. Looks up the
     * "admin" login user via SystemUserService. Falls back to user ID 1 if lookup
     * fails (consistent with other automated services in the codebase).
     */
    private Integer getAutomatedImportUserId() {
        try {
            SystemUser systemUser = systemUserService.getDataForLoginUser("admin");
            if (systemUser != null && systemUser.getId() != null) {
                return Integer.parseInt(systemUser.getId());
            }
        } catch (Exception e) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "getAutomatedImportUserId",
                    "Could not resolve system user for automated import, falling back to ID 1: " + e.getMessage());
        }
        return 1;
    }

    /**
     * True if the destination UUID matches a configured self-identity (id part of
     * remote.source.identifier).
     */
    private boolean matchesSelfIdentity(String destinationUuid, List<String> selfIdentifiers) {
        for (String identifier : selfIdentifiers) {
            if (identifier == null) {
                continue;
            }
            String idPart = identifier.contains("/") ? identifier.substring(identifier.lastIndexOf('/') + 1)
                    : identifier;
            if (idPart.equalsIgnoreCase(destinationUuid)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The FHIR Organization UUID this laboratory publishes itself as, from Shipment
     * Settings. Null when unset, which leaves the addressed-to-us filter to fall
     * back on remote.source.identifier.
     */
    private String getSiteOrganizationFhirUuid() {
        try {
            SiteInformation siteInfo = siteInformationService.getSiteInformationByName("siteOrganizationFhirUuid");
            if (siteInfo != null && siteInfo.getValue() != null && !siteInfo.getValue().isBlank()) {
                return siteInfo.getValue().trim();
            }
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "getSiteOrganizationFhirUuid",
                    "Error reading site organization UUID: " + e.getMessage());
        }
        return null;
    }
}
