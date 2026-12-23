package org.openelisglobal.dataexchange.fhir.service;

import ca.uhn.fhir.rest.client.api.IGenericClient;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.r4.model.Address;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ResourceType;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.FhirUtil;
import org.openelisglobal.localization.service.LocalizationService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.ThisLaboratoryService;
import org.openelisglobal.security.DaemonContextExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * Implementation of FhirFacilityOrganizationService that creates and manages
 * the FHIR Organization resource representing this OpenELIS facility.
 *
 * <p>
 * The local OpenELIS DB is the source of truth for whether a facility
 * Organization already exists. The DB record is identified by the constant
 * short name {@code FACILITY_ORG}, which is stable across facility ID changes.
 * The FHIR UUID stored on that DB record is used for all FHIR PUT operations,
 * ensuring no duplicate FHIR resources are ever created.
 */
@Service
public class FhirFacilityOrganizationServiceImpl implements FhirFacilityOrganizationService {

    @Autowired
    private FhirConfig fhirConfig;

    @Autowired
    private FhirUtil fhirUtil;

    @Autowired
    private LocalizationService localizationService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private ThisLaboratoryService thisLaboratoryService;

    @Autowired
    private DaemonContextExecutor daemonContextExecutor;

    @Value("${org.openelisglobal.facility.country:}")
    private String facilityCountry;

    @Value("${org.openelisglobal.facility.state:}")
    private String facilityState;

    @Value("${org.openelisglobal.facility.district:}")
    private String facilityDistrict;

    @Value("${org.openelisglobal.facility.city:}")
    private String facilityCity;

    @Value("${org.openelisglobal.facility.postalcode:}")
    private String facilityPostalCode;

    @Value("${org.openelisglobal.facility.id:}")
    private String configuredFacilityId;

    /** Constant short name used to identify the facility org row in the DB. */
    private static final String SHORT_NAME = FACILITY_ORG_SHORT_NAME;

    /**
     * Immutable snapshot of the canonical facility Organization state so concurrent
     * readers always observe consistent id/uuid/organization/reference values.
     */
    public record FacilityState(Organization organization, String uuid, String id, Reference reference) {
    }

    enum SyncOutcome {
        SYNCED, SKIPPED, FAILED
    }

    private final AtomicReference<FacilityState> stateRef = new AtomicReference<>();

    private FacilityState ensureInitialized() {
        FacilityState current = stateRef.get();
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = stateRef.get();
            if (current == null) {
                initialize();
                current = stateRef.get();
            }
            return current;
        }
    }

    @Override
    public String getFacilityIdentifierSystem() {
        return fhirConfig.getOeFhirSystem() + "/facility_id";
    }

    @Override
    public String getFacilityId() {
        FacilityState state = ensureInitialized();
        return state == null ? null : state.id();
    }

    @Override
    public String getFacilityUuid() {
        FacilityState state = ensureInitialized();
        return state == null ? null : state.uuid();
    }

    @Override
    public Reference getFacilityOrganizationReference() {
        FacilityState state = ensureInitialized();
        if (state == null || state.reference() == null) {
            return null;
        }
        return state.reference().copy();
    }

    @Override
    public Optional<Organization> getFacilityOrganization() {
        FacilityState state = ensureInitialized();
        return state == null ? Optional.empty() : Optional.ofNullable(state.organization());
    }

    @Override
    public synchronized boolean refreshName() {
        FacilityState current = stateRef.get();
        if (current == null || current.organization() == null
                || resolveFacilityName().equals(current.organization().getName())) {
            return false;
        }
        initialize();
        return true;
    }

    /**
     * Resolves the facility display name from the BANNER_TEXT configuration
     * property, falling back to "OpenELIS Global" if not set.
     */
    private String resolveFacilityName() {
        String bannerTextId = ConfigurationProperties.getInstance().getPropertyValue(Property.BANNER_TEXT);
        if (StringUtils.isNotBlank(bannerTextId)) {
            String localizedName = localizationService.getLocalizedValueById(bannerTextId);
            if (StringUtils.isNotBlank(localizedName)) {
                return localizedName;
            }
        }
        return "OpenELIS Global";
    }

    /**
     * Builds the facility Address from configured properties.
     *
     * @return the Address, or null if no address fields are populated
     */
    private Address buildFacilityAddress() {
        Address address = new Address();
        address.setUse(Address.AddressUse.WORK);

        if (StringUtils.isNotBlank(facilityCity)) {
            address.setCity(facilityCity);
        }
        if (StringUtils.isNotBlank(facilityDistrict)) {
            address.setDistrict(facilityDistrict);
        }
        if (StringUtils.isNotBlank(facilityState)) {
            address.setState(facilityState);
        }
        if (StringUtils.isNotBlank(facilityPostalCode)) {
            address.setPostalCode(facilityPostalCode);
        }
        if (StringUtils.isNotBlank(facilityCountry)) {
            address.setCountry(facilityCountry);
        }

        if (!address.hasCity() && !address.hasDistrict() && !address.hasState() && !address.hasPostalCode()
                && !address.hasCountry()) {
            return null;
        }

        return address;
    }

    /**
     * Builds a FHIR Organization resource for the facility using the given UUID.
     *
     * @param uuid         the FHIR resource ID to assign
     * @param identifierId the value for the facility identifier
     * @param name         the facility display name
     * @return the constructed Organization
     */
    private Organization buildFhirOrganization(String uuid, String identifierId, String name) {
        Organization organization = new Organization();
        organization.setId(uuid);
        organization.setName(name);
        organization.setActive(true);

        Identifier identifier = new Identifier();
        identifier.setSystem(getFacilityIdentifierSystem());
        identifier.setValue(identifierId);
        identifier.setUse(Identifier.IdentifierUse.OFFICIAL);
        organization.addIdentifier(identifier);

        Address address = buildFacilityAddress();
        if (address != null) {
            organization.addAddress(address);
        }

        return organization;
    }

    /**
     * Public method that generates a fresh facility Organization resource with a
     * new random UUID. This does NOT consult the DB; callers who need the
     * persisted/canonical resource should use {@link #getFacilityOrganization()}.
     */
    @Override
    public Organization generateFacilityOrganization() {
        String facilityName = resolveFacilityName();
        String id = StringUtils.isNotBlank(configuredFacilityId) ? configuredFacilityId : facilityName;
        String uuid = UUID.randomUUID().toString();
        return buildFhirOrganization(uuid, id, facilityName);
    }

    @Override
    public void syncToLocalFhirServer() {
        syncToLocalFhirServer(stateRef.get());
    }

    SyncOutcome syncToLocalFhirServer(FacilityState state) {
        if (state == null || state.organization() == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "syncToLocalFhirServer",
                    "Facility Organization not initialized, cannot sync to local FHIR server");
            return SyncOutcome.SKIPPED;
        }

        String localFhirPath = fhirConfig.getLocalFhirStorePath();
        if (StringUtils.isBlank(localFhirPath)) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "syncToLocalFhirServer",
                    "Local FHIR server not configured, skipping sync");
            return SyncOutcome.SKIPPED;
        }

        try {
            IGenericClient localFhirClient = fhirUtil.getFhirClient(localFhirPath);
            localFhirClient.update().resource(state.organization()).execute();
            LogEvent.logInfo(this.getClass().getSimpleName(), "syncToLocalFhirServer",
                    "Successfully synced facility Organization to local FHIR server: " + state.uuid());
            return SyncOutcome.SYNCED;
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "syncToLocalFhirServer",
                    "Failed to sync facility Organization to local FHIR server: " + e.getMessage());
            LogEvent.logError(e);
            return SyncOutcome.FAILED;
        }
    }

    @Override
    public void syncToRemoteFhirServers() {
        syncToRemoteFhirServers(stateRef.get());
    }

    SyncOutcome syncToRemoteFhirServers(FacilityState state) {
        if (state == null || state.organization() == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "syncToRemoteFhirServers",
                    "Facility Organization not initialized, cannot sync to remote FHIR servers");
            return SyncOutcome.SKIPPED;
        }

        String[] remotePaths = fhirConfig.getRemoteStorePaths();
        if (remotePaths == null || remotePaths.length == 0) {
            LogEvent.logInfo(this.getClass().getSimpleName(), "syncToRemoteFhirServers",
                    "No remote FHIR servers configured, skipping sync");
            return SyncOutcome.SKIPPED;
        }

        int synced = 0;
        int failed = 0;
        for (String remotePath : remotePaths) {
            if (StringUtils.isBlank(remotePath)) {
                continue;
            }

            try {
                IGenericClient remoteFhirClient = fhirUtil.getFhirClient(remotePath);

                remoteFhirClient.update().resource(state.organization()).execute();
                synced++;
                LogEvent.logInfo(this.getClass().getSimpleName(), "syncToRemoteFhirServers",
                        "Successfully synced facility Organization to remote FHIR server: " + remotePath);
            } catch (Exception e) {
                failed++;
                LogEvent.logError(this.getClass().getSimpleName(), "syncToRemoteFhirServers",
                        "Failed to sync facility Organization to remote FHIR server " + remotePath + ": "
                                + e.getMessage());
                LogEvent.logError(e);
            }
        }

        if (failed > 0) {
            return SyncOutcome.FAILED;
        }
        return synced > 0 ? SyncOutcome.SYNCED : SyncOutcome.SKIPPED;
    }

    /**
     * Applies the configured facility address fields to an OpenELIS Organization.
     * Only non-blank values are set so existing data is not cleared by empty
     * config.
     */
    private void applyAddressToOeOrg(org.openelisglobal.organization.valueholder.Organization oeOrg) {
        if (StringUtils.isNotBlank(facilityCity)) {
            oeOrg.setCity(facilityCity);
        }
        if (StringUtils.isNotBlank(facilityState)) {
            oeOrg.setState(facilityState);
        }
        if (StringUtils.isNotBlank(facilityPostalCode)) {
            oeOrg.setZipCode(facilityPostalCode);
        }
        if (StringUtils.isNotBlank(facilityDistrict)) {
            oeOrg.setStreetAddress(facilityDistrict);
        }
    }

    /**
     * Creates or updates the facility row in the OpenELIS DB using the constant
     * short name {@code FACILITY_ORG} as the stable identifier.
     */
    SyncOutcome syncToOpenElisDb(FacilityState state) {
        if (state == null || state.organization() == null || state.uuid() == null) {
            LogEvent.logWarn(this.getClass().getSimpleName(), "syncToOpenElisDb",
                    "Facility Organization not initialized, skipping OpenELIS DB sync");
            return SyncOutcome.SKIPPED;
        }

        try {
            org.openelisglobal.organization.valueholder.Organization oeOrg = thisLaboratoryService.find();

            if (oeOrg == null) {
                oeOrg = new org.openelisglobal.organization.valueholder.Organization();
                oeOrg.setShortName(SHORT_NAME);
                oeOrg.setMlsLabFlag("N");
                oeOrg.setMlsSentinelLabFlag("N");
            }

            oeOrg.setOrganizationName(state.organization().getName());
            oeOrg.setIsActive("Y");
            oeOrg.setFhirUuid(UUID.fromString(state.uuid()));
            applyAddressToOeOrg(oeOrg);

            oeOrg = organizationService.save(oeOrg);
            thisLaboratoryService.record(oeOrg);
            LogEvent.logInfo(this.getClass().getSimpleName(), "syncToOpenElisDb",
                    "Synced OpenELIS Organization for facility: " + oeOrg.getId());
            return SyncOutcome.SYNCED;
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "syncToOpenElisDb",
                    "Failed to sync facility Organization to OpenELIS database: " + e.getMessage());
            LogEvent.logError(e);
            return SyncOutcome.FAILED;
        }
    }

    @Override
    @EventListener(ContextRefreshedEvent.class)
    @Order(100)
    public synchronized void initialize() {
        LogEvent.logInfo(this.getClass().getSimpleName(), "initialize", "Initializing facility Organization resource");

        try {
            // Resolve current facility name and ID from configuration
            String facilityName = resolveFacilityName();
            String resolvedId = StringUtils.isNotBlank(configuredFacilityId) ? configuredFacilityId : facilityName;

            // Look up the facility org in the local DB by the constant short name.
            // This is the source of truth and is stable even when the facility ID changes.
            org.openelisglobal.organization.valueholder.Organization dbOrg = thisLaboratoryService.find();

            String resolvedUuid;
            if (dbOrg != null && dbOrg.getFhirUuid() != null) {
                // Reuse the FHIR UUID from the DB record so we always PUT to the same resource
                resolvedUuid = dbOrg.getFhirUuid().toString();
                LogEvent.logInfo(this.getClass().getSimpleName(), "initialize",
                        "Found existing facility org in DB, reusing FHIR UUID: " + resolvedUuid);
            } else {
                // First time: generate a new UUID and it will be persisted to DB below
                resolvedUuid = UUID.randomUUID().toString();
                LogEvent.logInfo(this.getClass().getSimpleName(), "initialize",
                        "No existing facility org in DB, creating new one with UUID: " + resolvedUuid);
            }

            // Build the FHIR Organization and Reference, then publish atomically
            Organization builtOrganization = buildFhirOrganization(resolvedUuid, resolvedId, facilityName);
            Reference builtReference = new Reference();
            builtReference.setReference(ResourceType.Organization + "/" + resolvedUuid);
            builtReference.setDisplay(facilityName);
            FacilityState newState = new FacilityState(builtOrganization, resolvedUuid, resolvedId, builtReference);
            stateRef.set(newState);

            // PUT to FHIR servers — idempotent upsert, no duplicates since UUID is stable
            SyncOutcome localOutcome = syncToLocalFhirServer(newState);
            SyncOutcome remoteOutcome = syncToRemoteFhirServers(newState);

            // Persist / update the facility row in the OpenELIS DB.
            // Runs in daemon context — this is a system operation at startup
            // per the Daemon Eligibility Contract (Mechanism 2).
            AtomicReference<SyncOutcome> dbOutcome = new AtomicReference<>(SyncOutcome.SKIPPED);
            daemonContextExecutor.executeAsDaemon(() -> dbOutcome.set(syncToOpenElisDb(newState)));
            SyncOutcome persistedOutcome = dbOutcome.get();

            if (localOutcome == SyncOutcome.FAILED || remoteOutcome == SyncOutcome.FAILED
                    || persistedOutcome == SyncOutcome.FAILED) {
                LogEvent.logWarn(this.getClass().getSimpleName(), "initialize",
                        "Facility Organization initialized with sync failures (UUID: " + resolvedUuid + ", Name: "
                                + facilityName + ", localFhir=" + localOutcome + ", remoteFhir=" + remoteOutcome
                                + ", db=" + persistedOutcome + ")");
            } else {
                LogEvent.logInfo(this.getClass().getSimpleName(), "initialize",
                        "Facility Organization initialized successfully with UUID: " + resolvedUuid + ", Name: "
                                + facilityName + " (localFhir=" + localOutcome + ", remoteFhir=" + remoteOutcome
                                + ", db=" + persistedOutcome + ")");
            }
        } catch (Exception e) {
            LogEvent.logError(this.getClass().getSimpleName(), "initialize",
                    "Failed to initialize facility Organization: " + e.getMessage());
            LogEvent.logError(e);
        }
    }
}
